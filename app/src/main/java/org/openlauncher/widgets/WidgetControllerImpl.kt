package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.WidgetController
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.search.SearchBarStyler
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.ui.SearchBarView
import org.openlauncher.util.AppActions
import java.lang.ref.WeakReference

/**
 * AppWidgetHost owner, widget sheet and hosted widget views.
 *
 * Beyond [WidgetController], integrators use (cast `launcher.widgets as WidgetControllerImpl`):
 *  - [createBuiltInItem] after a [org.openlauncher.DragPayload.BuiltIn] drop
 *  - [runInternalAction] for INTENT_SHORTCUT items whose intentUri parses with [InternalActionUri]
 *  - [showCustomColorSheet] / [setWidgetPadding] from the widget popup
 *  - [remapWidgetIds] after restoring a backup onto a new device
 */
class WidgetControllerImpl(private val launcher: Launcher) : WidgetController {

    private val app = launcher.app
    val host = LauncherWidgetHost(launcher)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val starter = LauncherResultStarter(launcher)
    private val bindFlow = WidgetBindFlow(host, starter)
    private val shortcuts = ShortcutItemFactory(launcher, starter)
    private val awm get() = AppWidgetManager.getInstance(launcher)
    private val dp = launcher.resources.displayMetrics.density

    private var sheet: WidgetSheet? = null

    /** Live hosted views → layout item id, so Custom color follows launcher theme changes. */
    private val liveViews = java.util.WeakHashMap<LauncherWidgetHostView, Long>()
    private var themeHandle: AutoCloseable? = null

    init {
        current = WeakReference(launcher)
        // Managed widgets take the launcher palette; re-apply whenever the theme changes.
        // setColorResources ignores an unchanged mapping, so this is cheap for the rest.
        themeHandle = org.openlauncher.theme.LauncherTheme.get(launcher).observe { reapplyColors() }
        launcher.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // Can throw (e.g. TransactionTooLarge with many widgets); widgets then just stay stale.
                runCatching { host.startListening() }
            }

            override fun onStop(owner: LifecycleOwner) {
                runCatching { host.stopListening() }
            }

            override fun onDestroy(owner: LifecycleOwner) {
                sheet?.let { launcher.overlayLayer.removeView(it.root) }
                sheet = null
                themeHandle?.close()
                themeHandle = null
                liveViews.clear()
                scope.cancel()
                if (current?.get() === launcher) current = null
            }
        })
    }

    // ---- sheet ----

    override fun showSheet() = showSheet(null)

    override fun showPicker(onPick: (AppWidgetProviderInfo) -> Unit) = showSheet(onPick)

    private fun showSheet(onPick: ((AppWidgetProviderInfo) -> Unit)?) {
        if (sheet != null) return
        val s = WidgetSheet(launcher, scope, onPick?.let { pick -> { info -> hideSheet(animate = true); pick(info) } })
        s.onHidden = { launcher.overlayLayer.removeView(s.root) }
        s.onDragStarted = { hideSheet(animate = false) }
        launcher.overlayLayer.addView(s.root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        sheet = s
        s.show()
    }

    override fun hideSheet() = hideSheet(animate = true)

    fun hideSheet(animate: Boolean) {
        val s = sheet ?: return
        sheet = null
        s.hide(animate)
    }

    override val isSheetShowing: Boolean get() = sheet != null

    // ---- hosted views ----

    override fun createWidgetView(item: LayoutItem): View = when (item.type) {
        // A pill of normal height centred in its cells, however tall the cells are.
        ItemType.SEARCH_WIDGET -> FrameLayout(launcher).apply {
            val bar = SearchBarView(launcher).apply {
                SearchBarStyler.apply(this, launcher)
                isLongClickable = true
            }
            addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, (56 * dp).toInt(), Gravity.CENTER_VERTICAL))
        }
        ItemType.WIDGET -> createHostView(item) ?: placeholder(item)
        else -> placeholder(item)
    }

    private fun createHostView(item: LayoutItem): View? {
        if (item.appWidgetId < 0) return null
        val info = runCatching { awm.getAppWidgetInfo(item.appWidgetId) }.getOrNull() ?: return null
        val view = runCatching { host.createView(launcher, item.appWidgetId, info) }.getOrNull() ?: return null
        (view as? LauncherWidgetHostView)?.let {
            it.cornerRadiusPx = app.prefs[Prefs.HOME_WIDGET_RADIUS] * dp
            it.paddingEnabled = WidgetExtras.paddingEnabled(item.extras)
            WidgetColorResources.apply(launcher, it, item.extras)
            liveViews[it] = item.id
        }
        return view
    }

    private fun reapplyColors() {
        if (!WidgetColorResources.supported) return
        for ((view, id) in liveViews.entries.toList()) {
            // Views home replaced (padding/colour edits recreate them) linger until GC; skip them.
            if (!view.isAttachedToWindow) continue
            val item = app.layout.get(id) ?: continue
            if (item.appWidgetId != view.appWidgetId) continue
            WidgetColorResources.apply(launcher, view, item.extras)
        }
    }

    /** Shown when the provider is gone or the id is unbound; tapping re-runs the bind/configure flow. */
    private fun placeholder(item: LayoutItem): View {
        val frame = FrameLayout(launcher).apply {
            background = GradientDrawable().apply {
                cornerRadius = app.prefs[Prefs.HOME_WIDGET_RADIUS] * dp
                setColor(0x66000000)
            }
            isClickable = true
            isLongClickable = true
            setOnClickListener { resetup(item) }
            contentDescription = launcher.getString(R.string.widgets_unavailable)
        }
        val text = TextView(launcher).apply {
            setText(R.string.widgets_unavailable_tap)
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val p = (8 * dp).toInt()
            setPadding(p, p, p, p)
        }
        frame.addView(text, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        return frame
    }

    private fun resetup(item: LayoutItem) {
        if (item.type != ItemType.WIDGET) return
        val key = item.appKey
        val user = key?.let { app.apps.userFor(it.userSerial) }
        val info = user?.let { u ->
            runCatching { awm.getInstalledProvidersForProfile(u) }.getOrNull()?.firstOrNull { it.provider == key.component }
        }
        if (info == null) {
            Toast.makeText(launcher, R.string.widgets_app_missing, Toast.LENGTH_SHORT).show()
            return
        }
        bindFlow.bindAndConfigure(info, GridMetrics.optionsFor(launcher, item)) { newId ->
            if (newId == null) return@bindAndConfigure
            val stored = app.layout.get(item.id) ?: run { host.deleteAppWidgetId(newId); return@bindAndConfigure }
            if (stored.appWidgetId >= 0 && stored.appWidgetId != newId) host.deleteAppWidgetId(stored.appWidgetId)
            app.layout.update(stored.copy(appWidgetId = newId))
        }
    }

    // ---- placing ----

    override fun bindDroppedWidget(info: AppWidgetProviderInfo, placement: LayoutItem, onResult: (LayoutItem?) -> Unit) =
        bind(info, ShortcutItems.at(placement, ItemType.WIDGET), GridMetrics.sizeOptions(launcher, placement.spanX, placement.spanY), onResult)

    override fun bindWidget(info: AppWidgetProviderInfo, template: LayoutItem, widthDp: Int, heightDp: Int, onResult: (LayoutItem?) -> Unit) =
        bind(info, template.copy(id = 0, type = ItemType.WIDGET), GridMetrics.sizeOptionsDp(widthDp, heightDp), onResult)

    /** Bind permission + configure, then stores [item] with the new id. */
    private fun bind(info: AppWidgetProviderInfo, item: LayoutItem, options: android.os.Bundle, onResult: (LayoutItem?) -> Unit) {
        bindFlow.bindAndConfigure(info, options) { id ->
            if (id == null) {
                onResult(null)
                return@bindAndConfigure
            }
            val serial = app.apps.serialFor(info.profile)
            onResult(app.layout.add(item.copy(appWidgetId = id, appKey = AppKey(info.provider, serial))))
        }
    }

    private fun providerOf(item: LayoutItem): AppWidgetProviderInfo? =
        if (item.type == ItemType.WIDGET && item.appWidgetId >= 0) runCatching { awm.getAppWidgetInfo(item.appWidgetId) }.getOrNull() else null

    override fun canReconfigure(item: LayoutItem): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 28) return false
        val info = providerOf(item) ?: return false
        return info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    override fun reconfigure(item: LayoutItem) {
        if (!canReconfigure(item)) return
        bindFlow.reconfigure(item.appWidgetId)
    }

    /**
     * Creates and stores the item for a [org.openlauncher.DragPayload.BuiltIn] drop at
     * [placement] (container/screen/cell/spans are copied). Search bar is stored immediately;
     * shortcut kinds open a picker first. [onResult] gets the stored item, or null if cancelled.
     */
    override fun createBuiltInItem(kind: String, placement: LayoutItem, onResult: (LayoutItem?) -> Unit) =
        shortcuts.create(kind, placement, onResult)

    override fun openIntentShortcut(item: LayoutItem, source: View?): Boolean {
        val uri = item.intentUri ?: return false
        InternalActionUri.parse(uri)?.let { return runInternalAction(it, source) }
        val intent = if (uri.contains("#Intent;")) runCatching { Intent.parseUri(uri, 0) }.getOrNull() else null
        // Items saved before the internal URI scheme stored the bare action value.
        if (intent == null) return launcher.actions.run(uri, source)
        AppActions.startIntent(launcher, intent, source)
        return true
    }

    override fun replaceSearchBar(searchItem: LayoutItem?) {
        val pm = launcher.packageManager
        val own = launcher.packageName
        val providers = launcher.getSystemService(android.content.pm.LauncherApps::class.java).profiles.flatMap { u ->
            runCatching { awm.getInstalledProvidersForProfile(u) }.getOrDefault(emptyList())
        }.filter { it.provider.packageName != own }
        val entries = providers.map { info ->
            val label = runCatching { info.loadLabel(pm) }.getOrNull()?.trim().orEmpty().ifEmpty { info.provider.shortClassName }
            val spans = GridMetrics.spansFor(launcher, info)
            PickerDialog.Entry(info, label, "${spans.spanX} × ${spans.spanY}") {
                runCatching { info.loadIcon(launcher, launcher.resources.displayMetrics.densityDpi) }.getOrNull()
            }
        }.sortedBy { it.label.lowercase() }
        PickerDialog.show(launcher, launcher.getString(R.string.widgets_select_widget), entries) { info ->
            if (info == null) return@show
            val spans = GridMetrics.spansFor(launcher, info)
            val layout = app.layout
            val oldPlacement = app.prefs[Prefs.HOME_SEARCH_PLACEMENT]
            // Free the bar's spot first so the widget can take it.
            if (searchItem != null) layout.remove(searchItem.id)
            else app.prefs.set(Prefs.HOME_SEARCH_PLACEMENT, org.openlauncher.data.SearchBarPlacement.NONE)
            val placement = launcher.home.findPlacement(spans.spanX, spans.spanY)
            val undo = {
                if (searchItem != null) layout.restore(listOf(searchItem))
                else app.prefs.set(Prefs.HOME_SEARCH_PLACEMENT, oldPlacement)
            }
            if (placement == null) { undo(); return@show }
            bindDroppedWidget(info, placement) { stored -> if (stored == null) undo() }
        }
    }

    override fun deleteWidget(item: LayoutItem) {
        if (item.type == ItemType.WIDGET && item.appWidgetId >= 0) runCatching { host.deleteAppWidgetId(item.appWidgetId) }
    }

    // ---- helpers for other packages ----

    /**
     * Runs a value parsed from an internal action URI ([InternalActionUri.parse]): "folder:<id>"
     * opens that folder, anything else goes to `launcher.actions.run`.
     */
    fun runInternalAction(value: String, source: View? = null): Boolean {
        if (value.startsWith(InternalActionUri.FOLDER_PREFIX)) {
            val id = value.removePrefix(InternalActionUri.FOLDER_PREFIX).toLongOrNull() ?: return false
            val folder = app.layout.get(id)?.takeIf { it.type == ItemType.FOLDER } ?: return false
            launcher.folders.open(folder, source ?: launcher.home.viewFor(id) ?: launcher.root)
            return true
        }
        return launcher.actions.run(value, source)
    }

    /** Toggles the widget's built-in padding (widget popup → Padding). */
    override fun setWidgetPadding(item: LayoutItem, enabled: Boolean) {
        val latest = app.layout.get(item.id) ?: item
        app.layout.update(latest.copy(extras = WidgetExtras.withPadding(latest.extras, enabled)))
    }

    override fun isPaddingEnabled(item: LayoutItem): Boolean = WidgetExtras.paddingEnabled(item.extras)

    /** Widget popup → Custom color. */
    override fun showCustomColorSheet(item: LayoutItem) = WidgetColorSheet.show(launcher, item)

    /** Updates layout items after widget ids changed (device restore). */
    fun remapWidgetIds(oldToNew: Map<Int, Int>) = WidgetRestore.remapWidgetIds(launcher, oldToNew)

    companion object {
        /** The live Launcher, for [ActionShortcutActivity] (internal action shortcuts started as intents). */
        @Volatile
        var current: WeakReference<Launcher>? = null
            private set
    }
}
