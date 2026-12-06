package org.openlauncher.actions

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppInfo
import org.openlauncher.settings.SettingsTheme
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor

/**
 * Full-screen action picker with Apps, Launcher and Shortcuts tabs.
 *
 * Contract: start it for a result; on success it returns RESULT_OK with
 * [EXTRA_VALUE] = an action value as documented on [LauncherAction] and [EXTRA_LABEL] = a
 * human-readable label. Pass [EXTRA_TITLE] to set the screen title.
 */
class ActionPickerActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var content: FrameLayout
    private val tabViews = arrayOfNulls<View>(3)
    private var shortcutsLoaded = false
    private lateinit var shortcutsAdapter: PickerAdapter

    private val createShortcut = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.let { onLegacyShortcutResult(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        SettingsTheme.applyTo(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(Activity.RESULT_CANCELED)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = MaterialToolbar(this)
        root.addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setSupportActionBar(toolbar)
        supportActionBar?.apply {
            title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.actions_picker_title)
            setDisplayHomeAsUpEnabled(true)
        }
        val tabs = TabLayout(this).apply {
            tabMode = TabLayout.MODE_FIXED
            addTab(newTab().setText(R.string.actions_tab_apps))
            addTab(newTab().setText(R.string.actions_tab_launcher))
            addTab(newTab().setText(R.string.actions_tab_shortcuts))
        }
        root.addView(tabs, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        val start = savedInstanceState?.getInt(STATE_TAB) ?: 0
        tabs.getTabAt(start)?.select()
        showTab(start)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tabViews.indexOfFirst { it?.visibility == View.VISIBLE }.coerceAtLeast(0))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun showTab(position: Int) {
        if (tabViews[position] == null) {
            val v = when (position) {
                0 -> buildAppsTab()
                1 -> buildLauncherTab()
                else -> buildShortcutsTab()
            }
            tabViews[position] = v
            content.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        tabViews.forEachIndexed { i, v -> v?.visibility = if (i == position) View.VISIBLE else View.GONE }
        if (position == 2 && !shortcutsLoaded) loadShortcuts()
    }

    private fun finishWith(value: String, label: String) {
        ActionLabels.remember(this, value, label)
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_VALUE, value).putExtra(EXTRA_LABEL, label))
        finish()
    }

    // ---- Apps ----

    private fun buildAppsTab(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = TextInputLayout(this).apply {
            hint = getString(R.string.actions_search_apps)
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        val edit = TextInputEditText(field.context).apply { isSingleLine = true }
        field.addView(edit)
        box.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val adapter = PickerAdapter()
        val list = recycler(adapter)
        box.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        fun refresh() {
            val q = edit.text?.toString()?.trim().orEmpty()
            val apps = app.apps.apps.value.filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }
            adapter.submit(apps.map { a -> appEntry(a) })
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()
        if (app.apps.apps.value.isEmpty()) scope.launch { app.apps.apps.collect { refresh() } }
        return box
    }

    private fun appEntry(a: AppInfo): PickerItem.Entry {
        val label = if (a.isWorkProfile) getString(R.string.actions_work_app, a.label) else a.label
        return PickerItem.Entry(label, null, { app.icons.get(a.key).copy() }) {
            finishWith(ActionValue.app(a.key.flatten()), a.label)
        }
    }

    // ---- Launcher actions ----

    private fun buildLauncherTab(): View {
        val adapter = PickerAdapter()
        adapter.submit(GestureBindings.PICKER_ORDER.map { action ->
            val label = getString(ActionLabels.labelRes(action))
            PickerItem.Entry(label, null, null) {
                if (action == LauncherAction.JUMP_TO_PAGE) askPage() else finishWith(action.id, label)
            }
        })
        return recycler(adapter)
    }

    private fun askPage() {
        val picker = NumberPicker(this).apply {
            minValue = 1
            maxValue = maxOf(app.prefs[Prefs.HOME_PAGE_COUNT], 10)
            value = 1
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.actions_jump_to_page_ask)
            .setView(FrameLayout(this).apply { addView(picker, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, android.view.Gravity.CENTER)) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val page = picker.value - 1
                finishWith(ActionValue.jumpToPage(page), getString(R.string.actions_jump_to_page_n, picker.value))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- Shortcuts ----

    private fun buildShortcutsTab(): View {
        shortcutsAdapter = PickerAdapter()
        shortcutsAdapter.submit(listOf(PickerItem.Header(getString(R.string.actions_loading))))
        return recycler(shortcutsAdapter)
    }

    private fun loadShortcuts() {
        shortcutsLoaded = true
        scope.launch {
            val items = withContext(Dispatchers.IO) { queryShortcutItems() }
            shortcutsAdapter.submit(items)
        }
    }

    private fun queryShortcutItems(): List<PickerItem> {
        val out = ArrayList<PickerItem>()
        val la = getSystemService(LauncherApps::class.java)
        val density = resources.displayMetrics.densityDpi
        var denied = false
        val apps = app.apps.apps.value
        val seen = HashSet<Pair<String, Long>>()
        for (a in apps) {
            if (!seen.add(a.packageName to a.key.userSerial)) continue
            val shortcuts: List<ShortcutInfo> = try {
                val q = LauncherApps.ShortcutQuery().setPackage(a.packageName)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
                la.getShortcuts(q, a.user).orEmpty()
            } catch (e: SecurityException) {
                denied = true
                break
            } catch (e: Exception) {
                emptyList()
            }
            if (shortcuts.isEmpty()) continue
            out += PickerItem.Header(a.label)
            for (s in shortcuts.sortedBy { it.rank }) {
                val label = (s.shortLabel ?: s.longLabel ?: s.id).toString()
                val serial = app.apps.serialFor(s.userHandle)
                out += PickerItem.Entry(label, a.label, { runCatching { la.getShortcutIconDrawable(s, density) }.getOrNull() }) {
                    finishWith(ActionValue.shortcut(s.`package`, s.id, serial), label)
                }
            }
        }
        if (denied) {
            out.clear()
            out += PickerItem.Header(getString(R.string.actions_shortcuts_need_default))
        }

        val pm = packageManager
        val legacy = pm.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
        if (legacy.isNotEmpty()) {
            out += PickerItem.Header(getString(R.string.actions_legacy_shortcuts))
            for (ri in legacy) {
                val label = ri.loadLabel(pm).toString()
                val ai = ri.activityInfo
                out += PickerItem.Entry(label, ai.applicationInfo.loadLabel(pm).toString(), { ri.loadIcon(pm) }) {
                    val intent = Intent(Intent.ACTION_CREATE_SHORTCUT).setClassName(ai.packageName, ai.name)
                    runCatching { createShortcut.launch(intent) }
                }
            }
        }
        if (out.isEmpty()) out += PickerItem.Header(getString(R.string.actions_no_shortcuts))
        return out
    }

    @Suppress("DEPRECATION")
    private fun onLegacyShortcutResult(data: Intent) {
        // Apps targeting O+ answer with a pin request instead of the legacy extras.
        val req = runCatching { getSystemService(LauncherApps::class.java).getPinItemRequest(data) }.getOrNull()
        val info = req?.takeIf { it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo
        if (req != null && info != null) {
            runCatching { req.accept() }
            val label = (info.shortLabel ?: info.id).toString()
            finishWith(ActionValue.shortcut(info.`package`, info.id, app.apps.serialFor(info.userHandle)), label)
            return
        }
        val target = data.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return
        val name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: getString(R.string.actions_tab_shortcuts)
        finishWith(ActionValue.intent(target.toUri(0)), name)
    }

    private fun recycler(adapter: PickerAdapter) = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@ActionPickerActivity)
        this.adapter = adapter
        clipToPadding = false
    }

    // ---- List ----

    sealed class PickerItem {
        data class Header(val text: String) : PickerItem()
        class Entry(val label: String, val sub: String?, val icon: (() -> Drawable?)?, val onClick: () -> Unit) : PickerItem()
    }

    private inner class PickerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<PickerItem> = emptyList()

        fun submit(list: List<PickerItem>) {
            items = list
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is PickerItem.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            if (viewType == 0) {
                val tv = TextView(ctx).apply {
                    appearance(com.google.android.material.R.attr.textAppearanceLabelLarge)
                    setTextColor(ctx.themeColor(androidx.appcompat.R.attr.colorPrimary))
                    setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(4))
                    layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                }
                return object : RecyclerView.ViewHolder(tv) {}
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(56)
                setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
                val tv = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            val icon = ImageView(ctx).apply { id = R.id.actions_row_icon }
            row.addView(icon, LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)).apply { marginEnd = ctx.dp(16) })
            val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(ctx).apply { id = R.id.actions_row_title; appearance(com.google.android.material.R.attr.textAppearanceBodyLarge) })
            texts.addView(TextView(ctx).apply {
                id = R.id.actions_row_summary
                appearance(com.google.android.material.R.attr.textAppearanceBodySmall)
                setTextColor(ctx.themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            })
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is PickerItem.Header -> (holder.itemView as TextView).text = item.text
                is PickerItem.Entry -> {
                    val v = holder.itemView
                    v.findViewById<TextView>(R.id.actions_row_title).text = item.label
                    v.findViewById<TextView>(R.id.actions_row_summary).apply {
                        text = item.sub
                        visibility = if (item.sub == null) View.GONE else View.VISIBLE
                    }
                    v.findViewById<ImageView>(R.id.actions_row_icon).apply {
                        val d = item.icon?.invoke()
                        setImageDrawable(d)
                        visibility = if (item.icon == null) View.GONE else View.VISIBLE
                    }
                    v.setOnClickListener { item.onClick() }
                }
            }
        }
    }

    companion object {
        const val EXTRA_VALUE = "org.openlauncher.extra.ACTION_VALUE"
        const val EXTRA_LABEL = "org.openlauncher.extra.ACTION_LABEL"
        const val EXTRA_TITLE = "org.openlauncher.extra.TITLE"
        private const val STATE_TAB = "tab"
    }
}
