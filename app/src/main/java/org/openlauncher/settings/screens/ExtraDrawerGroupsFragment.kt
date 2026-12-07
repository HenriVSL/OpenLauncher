package org.openlauncher.settings.screens

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.BarPlacement
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.drawer.DrawerCategories
import org.openlauncher.drawer.DrawerCategory
import org.openlauncher.drawer.DrawerExtraPrefs
import org.openlauncher.drawer.DrawerGroup
import org.openlauncher.drawer.DrawerGroupStore
import org.openlauncher.model.AppInfo
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.selectableBackground
import org.openlauncher.settings.framework.themeColor

/**
 * Settings → App drawer → Groups: drawer tabs, drawer folders and category folders
 * (DESIGN.md → App drawer → Drawer groups). Backed by [DrawerGroupStore]; the drawer observes the
 * store and updates live.
 */
class ExtraDrawerGroupsFragment : Fragment() {

    private var scope: CoroutineScope? = null
    private lateinit var content: LinearLayout
    private val store get() = DrawerGroupStore.get(requireContext())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val scroll = NestedScrollView(ctx).apply {
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom + ctx.dp(16))
            insets
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch {
                combine(store.groups, store.categoryOverrides, ctx.app.apps.apps) { g, o, a -> Triple(g, o, a) }
                    .collect { (g, o, a) -> render(g, o, a) }
            }
        }
        return scroll
    }

    override fun onDestroyView() {
        scope?.cancel()
        scope = null
        super.onDestroyView()
    }

    private fun render(groups: List<DrawerGroup>, overrides: Map<String, DrawerCategory>, apps: List<AppInfo>) {
        val ctx = context ?: return
        val prefs = ctx.app.prefs
        content.removeAllViews()
        info(ctx, getString(R.string.extra_groups_info))

        // ---- Tabs ----
        header(ctx, R.string.extra_groups_tabs)
        row(ctx, getString(R.string.extra_groups_default_tab), getString(R.string.extra_groups_default_tab_summary), R.drawable.quickstart_ic_home)
        val tabs = groups.filter { it.kind == DrawerGroup.Kind.TAB }
        tabs.forEachIndexed { i, g -> groupRow(ctx, g, groups, apps, first = i == 0, last = i == tabs.size - 1) }
        if (tabs.isNotEmpty() && prefs[Prefs.DRAWER_TAB_PLACEMENT] == BarPlacement.NONE) {
            row(ctx, getString(R.string.extra_groups_tab_bar_hidden), getString(R.string.extra_groups_tab_bar_show), null) {
                prefs.set(Prefs.DRAWER_TAB_PLACEMENT, BarPlacement.TOP)
                render(store.groups.value, store.categoryOverrides.value, ctx.app.apps.apps.value)
            }
        }
        row(ctx, getString(R.string.extra_groups_new_tab), null, R.drawable.quickstart_ic_add) { create(ctx, DrawerGroup.Kind.TAB, groups, apps) }

        // ---- Folders ----
        header(ctx, R.string.extra_groups_folders)
        val folders = groups.filter { it.kind == DrawerGroup.Kind.FOLDER }
        if (folders.isEmpty()) info(ctx, getString(R.string.extra_groups_folders_empty))
        folders.forEachIndexed { i, g -> groupRow(ctx, g, groups, apps, first = i == 0, last = i == folders.size - 1) }
        row(ctx, getString(R.string.extra_groups_new_folder), null, R.drawable.quickstart_ic_add) { create(ctx, DrawerGroup.Kind.FOLDER, groups, apps) }

        // ---- Category folders ----
        header(ctx, R.string.extra_groups_categories)
        val on = prefs[DrawerExtraPrefs.DRAWER_CATEGORY_FOLDERS]
        val sw = MaterialSwitch(ctx).apply {
            text = getString(R.string.extra_groups_categories_switch)
            isChecked = on
            setPadding(ctx.dp(4), 0, 0, 0)
            setOnCheckedChangeListener { _, checked ->
                prefs.set(DrawerExtraPrefs.DRAWER_CATEGORY_FOLDERS, checked)
                content.post { render(store.groups.value, store.categoryOverrides.value, ctx.app.apps.apps.value) }
            }
        }
        content.addView(sw, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(4)) })
        info(ctx, getString(R.string.extra_groups_categories_info))
        val grouped = DrawerCategories.group(apps, { it.key.flatten() }, { it.category }, overrides).toMap()
        for (cat in DrawerCategory.entries) {
            val members = grouped[cat].orEmpty()
            val n = members.size
            val r = row(ctx, categoryName(ctx, cat), resources.getQuantityString(R.plurals.extra_groups_app_count, n, n), null) {
                editCategory(ctx, cat, apps, overrides)
            }
            r.alpha = if (on) 1f else 0.6f
        }
    }

    private fun groupRow(ctx: Context, g: DrawerGroup, all: List<DrawerGroup>, apps: List<AppInfo>, first: Boolean, last: Boolean) {
        val installed = apps.map { it.key.flatten() }.toSet()
        val n = g.members.count { it in installed }
        val r = row(ctx, g.name.ifEmpty { getString(R.string.extra_groups_unnamed) }, resources.getQuantityString(R.plurals.extra_groups_app_count, n, n), null) {
            chooseApps(ctx, g, apps)
        }
        r.addView(iconButton(ctx, R.drawable.quickstart_ic_arrow_up, R.string.extra_groups_move_up, enabled = !first) {
            store.reorder(ExtraGroupLogic.moveWithinKind(all, g.id, -1))
        })
        r.addView(iconButton(ctx, R.drawable.quickstart_ic_arrow_down, R.string.extra_groups_move_down, enabled = !last) {
            store.reorder(ExtraGroupLogic.moveWithinKind(all, g.id, 1))
        })
        val more = iconButton(ctx, R.drawable.quickstart_ic_more, R.string.extra_groups_more, enabled = true) {}
        more.setOnClickListener {
            PopupMenu(ctx, more).apply {
                menu.add(0, 1, 0, R.string.extra_groups_choose_apps)
                menu.add(0, 2, 1, R.string.extra_groups_rename)
                menu.add(0, 3, 2, R.string.extra_groups_delete)
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        1 -> chooseApps(ctx, g, apps)
                        2 -> nameDialog(ctx, R.string.extra_groups_rename, g.name) { name -> store.rename(g.id, name) }
                        3 -> MaterialAlertDialogBuilder(ctx)
                            .setTitle(getString(R.string.extra_groups_delete_confirm, g.name))
                            .setMessage(R.string.extra_groups_delete_message)
                            .setPositiveButton(R.string.extra_groups_delete) { _, _ -> store.delete(g.id) }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                    true
                }
            }.show()
        }
        r.addView(more)
    }

    private fun create(ctx: Context, kind: DrawerGroup.Kind, all: List<DrawerGroup>, apps: List<AppInfo>) {
        val base = getString(if (kind == DrawerGroup.Kind.TAB) R.string.extra_groups_default_tab_name else R.string.extra_groups_default_folder_name)
        nameDialog(ctx, if (kind == DrawerGroup.Kind.TAB) R.string.extra_groups_new_tab else R.string.extra_groups_new_folder, ExtraGroupLogic.uniqueName(base, all.map { it.name })) { name ->
            val g = store.create(name, kind)
            chooseApps(ctx, g, apps)
        }
    }

    private fun chooseApps(ctx: Context, g: DrawerGroup, apps: List<AppInfo>) {
        ExtraAppChecklist.show(ctx, getString(R.string.extra_groups_apps_in, g.name), apps, g.members.toSet()) { selected ->
            // Keep members that aren't installed right now (e.g. a work app while work is paused).
            val installed = apps.map { it.key.flatten() }.toSet()
            store.setMembers(g.id, g.members.filter { it !in installed || it in selected } + selected.filter { it !in g.members })
        }
    }

    private fun editCategory(ctx: Context, cat: DrawerCategory, apps: List<AppInfo>, overrides: Map<String, DrawerCategory>) {
        val manifest = apps.associate { it.key.flatten() to DrawerCategories.forAppCategory(it.category) }
        val current = apps.filter { (overrides[it.key.flatten()] ?: manifest.getValue(it.key.flatten())) == cat }.map { it.key.flatten() }.toSet()
        ExtraAppChecklist.show(ctx, categoryName(ctx, cat), apps, current) { selected ->
            for (a in apps) {
                val k = a.key.flatten()
                val was = k in current
                val now = k in selected
                if (was == now) continue
                val next = ExtraGroupLogic.overrideAfterToggle(manifest.getValue(k), overrides[k], cat, now)
                if (next != overrides[k]) store.setCategoryOverride(a.key, next)
            }
        }
    }

    private fun nameDialog(ctx: Context, title: Int, initial: String, onName: (String) -> Unit) {
        val layout = TextInputLayout(ctx).apply { setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), 0) }
        val edit = TextInputEditText(layout.context).apply {
            setText(initial)
            isSingleLine = true
            setSelectAllOnFocus(true)
        }
        layout.addView(edit)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = edit.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) onName(name)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        edit.requestFocus()
    }

    // ---- views ----

    private fun header(ctx: Context, text: Int) = content.addView(TextView(ctx).apply {
        setText(text)
        appearance(Attr.headerText)
        setTextColor(ctx.themeColor(Attr.primary))
        setPadding(ctx.dp(20), ctx.dp(20), ctx.dp(20), ctx.dp(4))
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun info(ctx: Context, text: CharSequence) = content.addView(TextView(ctx).apply {
        this.text = text
        appearance(Attr.summaryText)
        setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), ctx.dp(4))
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun row(ctx: Context, title: CharSequence, summary: CharSequence?, icon: Int?, onClick: (() -> Unit)? = null): LinearLayout {
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(56)
            setPadding(ctx.dp(20), ctx.dp(6), ctx.dp(8), ctx.dp(6))
            if (onClick != null) {
                selectableBackground()
                setOnClickListener { onClick() }
            }
        }
        if (icon != null) {
            r.addView(ImageView(ctx).apply {
                setImageDrawable(ContextCompat.getDrawable(ctx, icon)?.mutate()?.also { it.setTint(ctx.themeColor(Attr.onSurfaceVariant)) })
            }, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)).apply { marginEnd = ctx.dp(20) })
        }
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(ctx).apply { text = title; appearance(Attr.titleText) })
        if (summary != null) texts.addView(TextView(ctx).apply {
            text = summary
            appearance(Attr.summaryText)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        })
        r.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        content.addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return r
    }

    private fun iconButton(ctx: Context, icon: Int, description: Int, enabled: Boolean, onClick: () -> Unit) = ImageButton(ctx).apply {
        setImageDrawable(ContextCompat.getDrawable(ctx, icon)?.mutate()?.also { it.setTint(ctx.themeColor(Attr.onSurfaceVariant)) })
        contentDescription = ctx.getString(description)
        val tv = android.util.TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.3f
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44))
    }

    private fun categoryName(ctx: Context, c: DrawerCategory) = ctx.getString(
        when (c) {
            DrawerCategory.ENTERTAINMENT -> R.string.drawer_category_entertainment
            DrawerCategory.FINANCE -> R.string.drawer_category_finance
            DrawerCategory.FOOD -> R.string.drawer_category_food
            DrawerCategory.GAMES -> R.string.drawer_category_games
            DrawerCategory.SHOPPING -> R.string.drawer_category_shopping
            DrawerCategory.SOCIAL -> R.string.drawer_category_social
            DrawerCategory.TRAVEL -> R.string.drawer_category_travel
            DrawerCategory.OTHER -> R.string.drawer_category_other
        }
    )
}
