package org.openlauncher.secondary

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeActivities
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.theme.ThemeViews
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.drawer.AppMatcher
import org.openlauncher.model.AppInfo
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.ui.IconView
import org.openlauncher.util.AppActions
import java.text.Collator

/**
 * Home screen for secondary displays (SECONDARY_HOME). The main [org.openlauncher.Launcher] is
 * singleTask and owns the default display's widgets and layout, so the system can't start it on
 * a second display; this lighter activity can run once per display. It shows every visible app
 * in a grid with a filter field (the drawer's matcher, hidden apps and label overrides), launches
 * apps onto its own display, and has no widgets, folders or layout of its own.
 */
class SecondaryLauncher : AppCompatActivity() {

    private val matcher = AppMatcher()
    private val collator = Collator.getInstance()
    private lateinit var field: EditText
    private lateinit var grid: RecyclerView
    private lateinit var layoutManager: GridLayoutManager
    private val adapter = Adapter()
    private var all: List<AppInfo> = emptyList()

    private val dp get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Theming engine: Style → Mode / palette, recreated when they change.
        ThemeActivities.attach(this, windowBackground = false)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // An app grid with a filter field: the App drawer and Drawer search bar colours apply.
        val theme = LauncherTheme.get(this)
        val drawer = theme.colors(ThemeSurface.DRAWER)
        val bar = theme.colors(ThemeSurface.SEARCHBAR_DRAWER)
        val onSurface = drawer.text
        val container = bar.background

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Overlay and virtual displays often have no wallpaper: keep labels legible either way
            // by never letting the drawer background drop below 90 % opacity here.
            val bg = drawer.background
            setBackgroundColor(ColorUtils.setAlphaComponent(bg, maxOf(android.graphics.Color.alpha(bg), 0xE6)))
        }
        ThemeViews.systemBarIcons(window, darkIcons = !drawer.isDark)
        field = EditText(this).apply {
            setHint(R.string.secondary_search_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(bar.text)
            setHintTextColor(bar.secondaryText)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                if (app.prefs[Prefs.SEARCH_PRIVATE_KEYBOARD]) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply { setColor(container); cornerRadius = dp(24).toFloat() }
            doAfterTextChanged { applyFilter() }
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId != EditorInfo.IME_ACTION_GO) return@setOnEditorActionListener false
                adapter.items.firstOrNull()?.let { launch(it, v) }
                true
            }
        }
        root.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(16), dp(12), dp(16), dp(8)) })

        layoutManager = GridLayoutManager(this, spanCount())
        grid = RecyclerView(this).apply {
            layoutManager = this@SecondaryLauncher.layoutManager
            adapter = this@SecondaryLauncher.adapter
            clipToPadding = false
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        adapter.textColor = onSurface
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            // A home screen has nothing to go back to; Back only clears the filter.
            override fun handleOnBackPressed() = reset()
        })

        val a = app
        lifecycleScope.launch {
            combine(a.apps.apps, a.hiddenApps.hidden, a.icons.version) { apps, hidden, _ ->
                apps.filter { it.key !in hidden }
                    .map { info -> a.icons.labelFor(info).let { if (it == info.label) info else info.copy(label = it) } }
                    .sortedWith { x, y -> collator.compare(x.label, y.label) }
            }.collect {
                all = it
                matcher.clearCache()
                applyFilter()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed on this display.
        reset()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layoutManager.spanCount = spanCount()
    }

    private fun reset() {
        if (field.text.isNotEmpty()) field.setText("")
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
        grid.scrollToPosition(0)
    }

    /** About one column per 96 dp of window width, at least four. */
    private fun spanCount(): Int = maxOf(4, resources.configuration.screenWidthDp / 96)

    private fun applyFilter() {
        val q = field.text?.toString().orEmpty()
        adapter.submit(if (q.isBlank()) all else matcher.filter(all, q) { it.label })
    }

    /** Starts the app on this activity's display (LauncherApps would otherwise pick the default one). */
    private fun launch(info: AppInfo, source: View) {
        val la = getSystemService(LauncherApps::class.java)
        val opts = AppActions.launchOptions(this, source) ?: ActivityOptions.makeBasic()
        val displayId = if (android.os.Build.VERSION.SDK_INT >= 30) display?.displayId
        else @Suppress("DEPRECATION") windowManager.defaultDisplay?.displayId
        displayId?.let { opts.setLaunchDisplayId(it) }
        try {
            la.startMainActivity(info.key.component, info.user, null, opts.toBundle())
            app.usage.recordLaunch(info.key)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.secondary_cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<AppInfo> = emptyList()
            private set
        var textColor = 0xFFFFFFFF.toInt()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<AppInfo>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = IconView(parent.context).apply {
                useSurfaceStyle(textColor)
                iconScalePercent = app.prefs[Prefs.DRAWER_ICON_SIZE].takeIf { it > 0 } ?: app.prefs[Prefs.HOME_ICON_SIZE]
                setPadding(dp(2), dp(10), dp(2), dp(10))
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                setOnClickListener { v -> (v.tag as? AppInfo)?.let { launch(it, v) } }
                isLongClickable = false
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val v = holder.itemView as IconView
            val info = items[position]
            v.tag = info
            v.bind(app.icons.get(info.key), info.label)
            BadgeBinder.bind(v, info.key)
        }
    }

}
