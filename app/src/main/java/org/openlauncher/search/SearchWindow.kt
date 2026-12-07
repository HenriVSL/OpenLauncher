package org.openlauncher.search

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchMode
import org.openlauncher.data.WebSuggestions
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.feed.FeedColors
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardsHost
import org.openlauncher.integrations.IntegrationResult
import org.openlauncher.integrations.IntegrationSearchSource
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.search.logic.Matcher
import org.openlauncher.search.logic.Matcher.Ranked
import org.openlauncher.search.logic.Microresult
import org.openlauncher.search.logic.Microresults
import org.openlauncher.search.logic.RecentSearches
import org.openlauncher.search.logic.SearchProvider
import org.openlauncher.search.logic.SearchProviders
import org.openlauncher.search.logic.UnitConverter
import org.openlauncher.theme.SystemBars
import org.openlauncher.ui.IconView
import org.openlauncher.util.AppActions
import kotlin.math.hypot
import kotlin.math.max

/**
 * One open search window. Built in code on open and discarded on close; the controller keeps no
 * view state between sessions. Sections are separate containers, in DESIGN.md order, so each
 * source (local matching, contacts, web) re-renders only its own part when its results arrive.
 */
internal class SearchWindow(
    private val launcher: Launcher,
    private val container: FrameLayout,
    private val controller: SearchControllerImpl,
) {
    private val app = launcher.app
    private val prefs = app.prefs
    private val ui = SearchUi(launcher)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val immersive = prefs[Prefs.SEARCH_MODE] == SearchMode.IMMERSIVE
    private val animate = !prefs[Prefs.LF_DISABLE_ANIMATIONS]
    private val imm = launcher.getSystemService(InputMethodManager::class.java)
    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop * 2f

    // ---- settings and data snapshot for this session ----
    private val columns = prefs[Prefs.DRAWER_COLUMNS].coerceIn(3, 7)
    private val iconPercent = prefs[Prefs.DRAWER_ICON_SIZE].let { if (it > 0) it else prefs[Prefs.HOME_ICON_SIZE] }.coerceIn(50, 150)
    private val oneRow = prefs[Prefs.SEARCH_APPS_ONE_ROW]
    private val showFolders = prefs[Prefs.SEARCH_FOLDERS]
    private val showContacts = prefs[Prefs.SEARCH_CONTACTS]
    private val contactCards = prefs[Prefs.SEARCH_CONTACT_CARD]
    private val showMicro = prefs[Prefs.SEARCH_MICRORESULTS]
    private val webService = prefs[Prefs.SEARCH_WEB_SUGGESTIONS]
    private val recentShortcuts = prefs[Prefs.SEARCH_RECENT_SHORTCUTS]
    private val providers = SearchProviders.enabled(prefs[Prefs.SEARCH_PROVIDERS], SearchExtraPrefs.customProviders(prefs))
    private val webProvider = SearchProviders.builtIn(if (webService == WebSuggestions.DUCKDUCKGO) "duckduckgo" else "google")!!

    private val apps: List<AppInfo> = app.hiddenApps.hidden.value.let { hidden -> app.apps.apps.value.filter { it.key !in hidden } }
    private val usage: Map<AppKey, Double> = apps.associate { it.key to app.usage.score(it.key.flatten()) }
    private val appLabelByPackage: Map<String, String> = apps.associate { it.packageName to it.label }
    @Volatile private var shortcuts: List<ShortcutInfo> = emptyList()
    private var shortcutUsage: Map<String, Double> = emptyMap()
    private val shortcutIcons: MutableMap<String, Drawable?> = java.util.Collections.synchronizedMap(HashMap())

    // ---- views ----
    val root = FrameLayout(launcher)
    private val panel = LinearLayout(launcher)
    private val edit = EditText(launcher)
    private val ghost = TextView(launcher)
    private val clear = ui.iconButton(R.drawable.search_ic_close, launcher.getString(R.string.search_clear))
    private val scroll = ScrollView(launcher)
    private val results = LinearLayout(launcher)
    private val sTopHit = section()
    private val sApps = section()
    private val sFolders = section()
    private val sContacts = section()
    private val sShortcuts = section()
    private val sIntegrations = section()
    private val sMicro = section()
    private val sProviders = section()
    private val sRecent = section()
    private val sWeb = section()
    /** Cards with "Search" among their surfaces; shown while the query is empty. */
    private val cards = CardsHost(launcher, CardSurface.SEARCH, FeedColors.cardStyleFor(launcher))
    private val integrations = IntegrationSearchSource.get(launcher)

    // ---- state ----
    private var query = ""
    private var lastText = ""
    private var suppressCompletion = false
    private var topHit: AppInfo? = null
    private var micro: List<Microresult> = emptyList()
    private var localJob: Job? = null
    private var contactsJob: Job? = null
    private var integrationsJob: Job? = null
    private var webJob: Job? = null
    private var dismissed = false

    private fun section() = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }

    // =====================================================================================
    // Window
    // =====================================================================================

    fun show() {
        buildViews()
        container.addView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ViewCompat.getRootWindowInsets(container)?.let { applyInsets(it) }
        ViewCompat.requestApplyInsets(root)
        if (animate) {
            root.alpha = 0f
            panel.translationY = -ui.dpf(24f)
            root.animate().alpha(1f).setDuration(160).start()
            panel.animate().translationY(0f).setDuration(200).start()
        }
        if (immersive) matchSystemBarIcons()
        showKeyboard()
        loadShortcuts()
    }

    /** Immersive mode covers the wallpaper with the surface colour; keep status/nav icons legible. */
    private fun matchSystemBarIcons() = SystemBars.apply(launcher)

    /** Runs after the controller has dropped this window, so home's (or the drawer's) tint comes back. */
    private fun restoreSystemBarIcons() {
        if (immersive) launcher.window.decorView.post { SystemBars.apply(launcher) }
    }

    fun dismiss(animated: Boolean) {
        if (dismissed) return
        dismissed = true
        scope.cancel()
        hideKeyboard()
        restoreSystemBarIcons()
        if (animated && animate && root.isAttachedToWindow) {
            root.animate().alpha(0f).setDuration(120).withEndAction { container.removeView(root) }.start()
        } else {
            container.removeView(root)
        }
    }

    fun setQuery(text: String) {
        edit.setText(text)
        edit.setSelection(edit.text.length)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildViews() {
        root.isClickable = true
        root.isFocusable = false
        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true

        if (immersive) {
            root.setBackgroundColor(ui.surface)
            root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        } else {
            root.setBackgroundColor(0x99000000.toInt())
            root.setOnClickListener { controller.close() }
            panel.background = ui.rounded(ui.surface, 28)
            panel.elevation = ui.dpf(8f)
            panel.clipToOutline = true
            root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply {
                val m = ui.dp(12)
                setMargins(m, ui.dp(8), m, ui.dp(12))
            })
        }

        panel.addView(buildQueryBar(), LinearLayout.LayoutParams(MATCH_PARENT, ui.dp(56)).apply {
            if (immersive) setMargins(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(4))
        })
        if (!immersive) panel.addView(View(launcher).apply { setBackgroundColor(ui.outline) }, LinearLayout.LayoutParams(MATCH_PARENT, 1))

        results.orientation = LinearLayout.VERTICAL
        results.setPadding(0, ui.dp(4), 0, ui.dp(16))
        results.addView(cards.view, ui.matchParentWidth().apply {
            leftMargin = ui.dp(12); rightMargin = ui.dp(12); topMargin = ui.dp(8)
        })
        for (s in listOf(sTopHit, sApps, sFolders, sContacts, sShortcuts, sIntegrations, sMicro, sProviders, sRecent, sWeb)) {
            results.addView(s, ui.matchParentWidth())
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.addView(results, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // Scrolling the results means the user is reading, not typing: drop the keyboard. DOWN
        // usually goes to a result view, so the ScrollView only sees MOVEs once it intercepts.
        var dragging = false
        scroll.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> dragging = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
            }
            false
        }
        scroll.setOnScrollChangeListener { _, _, y, _, oldY -> if (dragging && y != oldY) hideKeyboard() }
        panel.addView(scroll, if (immersive) LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f) else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        buildProviderRow()

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets -> applyInsets(insets); insets }
        // The window is adjustNothing; follow the IME frame by frame so results stay above it.
        ViewCompat.setWindowInsetsAnimationCallback(root, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(insets: WindowInsetsCompat, running: MutableList<WindowInsetsAnimationCompat>): WindowInsetsCompat {
                applyInsets(insets)
                return insets
            }
        })
    }

    private fun applyInsets(insets: WindowInsetsCompat) {
        val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        root.setPadding(sys.left, sys.top, sys.right, max(sys.bottom, ime.bottom))
    }

    private fun buildQueryBar(): View {
        val bar = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
            if (immersive) background = ui.rounded(ui.container, 28)
        }
        val back = ui.iconButton(R.drawable.search_ic_back, launcher.getString(R.string.search_close), ui.onSurface)
        back.setOnClickListener { controller.close() }
        bar.addView(back)

        val field = FrameLayout(launcher)
        for (tv in listOf<TextView>(ghost, edit)) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            tv.background = null
            tv.setPadding(0, 0, 0, 0)
            tv.isSingleLine = true
            tv.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            field.addView(tv, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        }
        // The ghost must render glyph-for-glyph like the field or the completion drifts.
        ghost.typeface = edit.typeface
        ghost.letterSpacing = edit.letterSpacing
        ghost.fontFeatureSettings = edit.fontFeatureSettings
        ghost.includeFontPadding = edit.includeFontPadding
        ghost.setTextColor(ui.onSurfaceVariant)
        ghost.alpha = 0.7f
        ghost.isFocusable = false
        ghost.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        edit.setTextColor(ui.onSurface)
        edit.setHintTextColor(ui.onSurfaceVariant)
        edit.hint = launcher.getString(R.string.search_hint_window)
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
        var ime = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        if (prefs[Prefs.SEARCH_PRIVATE_KEYBOARD]) ime = ime or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        edit.imeOptions = ime
        edit.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) { submit(); true } else false
        }
        edit.doAfterTextChanged { onTextChanged(it?.toString().orEmpty()) }
        bar.addView(field, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = ui.dp(4) })

        clear.visibility = View.GONE
        clear.setOnClickListener {
            edit.setText("")
            showKeyboard()
        }
        bar.addView(clear)
        return bar
    }

    private fun showKeyboard() {
        edit.requestFocus()
        edit.post {
            if (dismissed) return@post
            WindowCompat.getInsetsController(launcher.window, edit).show(WindowInsetsCompat.Type.ime())
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(launcher.window, edit).hide(WindowInsetsCompat.Type.ime())
        imm?.hideSoftInputFromWindow(edit.windowToken, 0)
    }

    // =====================================================================================
    // Query pipeline
    // =====================================================================================

    private fun onTextChanged(text: String) {
        if (dismissed) return
        // Deleting must not re-complete what the user just removed ("cal|culator" + backspace).
        suppressCompletion = text.length < lastText.length && lastText.startsWith(text)
        lastText = text
        query = text
        clear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        // Keep the completion steady while typing through it; the new results confirm it shortly.
        setGhost(if (suppressCompletion) null else topHit?.let { Matcher.completion(text, it.label) })

        localJob?.cancel()
        contactsJob?.cancel()
        integrationsJob?.cancel()
        webJob?.cancel()
        cards.view.visibility = if (text.isBlank()) View.VISIBLE else View.GONE

        if (text.isBlank()) {
            showEmptyState()
            return
        }
        sProviders.visibility = if (providers.isEmpty()) View.GONE else View.VISIBLE
        runLocal(text)
        runContacts(text)
        runIntegrations(text)
        runWeb(text)
    }

    private data class Local(
        val apps: List<Ranked<AppInfo>>,
        val folders: List<Ranked<LayoutItem>>,
        val shortcuts: List<Ranked<ShortcutInfo>>,
        val micro: List<Microresult>,
        val recents: List<RecentSearches.Entry>,
    )

    private fun runLocal(q: String) {
        val folders = if (showFolders) app.layout.items.value.filter { it.type == ItemType.FOLDER && !it.title.isNullOrBlank() } else emptyList()
        val shortcutList = shortcuts
        val scUsage = shortcutUsage
        val recents = if (recentShortcuts) SearchExtraPrefs.recentSearches(prefs) else emptyList()
        localJob = scope.launch {
            val local = withContext(Dispatchers.Default) {
                val rankedApps = Matcher.rank(q, apps, { it.label }, { usage[it.key] ?: 0.0 })
                val rankedFolders = Matcher.rank(q, folders, { it.title.orEmpty() })
                val rankedShortcuts = Matcher.rank(q, shortcutList, { ShortcutSource.label(it) }, { scUsage[ShortcutSource.usageKey(it)] ?: 0.0 })
                    .filter { it.match.quality >= Matcher.Quality.SUBSTRING }
                    .take(MAX_SHORTCUTS)
                // Warm icons off the main thread; rendering then hits the cache.
                rankedApps.take(1 + columns * maxAppRows()).forEach { app.icons.get(it.item.key) }
                for (s in rankedShortcuts) {
                    val key = ShortcutSource.usageKey(s.item)
                    if (!shortcutIcons.containsKey(key)) shortcutIcons[key] = ShortcutSource.icon(launcher, s.item)
                }
                val m = if (showMicro) Microresults.compute(q) else emptyList()
                Local(rankedApps, rankedFolders, rankedShortcuts, m, RecentSearches.matching(recents, q))
            }
            if (q != query) return@launch
            renderLocal(q, local)
        }
    }

    private fun maxAppRows() = if (oneRow) 1 else MAX_APP_ROWS

    private fun renderLocal(q: String, r: Local) {
        topHit = r.apps.firstOrNull()?.item
        micro = r.micro
        renderTopHit(r.apps.firstOrNull())
        renderAppGrid(r.apps.drop(1).take(columns * maxAppRows()), header = null)
        renderFolders(r.folders)
        renderShortcuts(r.shortcuts)
        renderMicro(r.micro)
        renderRecents(r.recents, header = false)
        val completion = if (suppressCompletion) null else topHit?.let { Matcher.completion(q, it.label) }
        setGhost(completion ?: Microresults.ghost(r.micro))
    }

    private fun showEmptyState() {
        topHit = null
        micro = emptyList()
        for (s in listOf(sTopHit, sFolders, sContacts, sShortcuts, sIntegrations, sMicro, sWeb)) s.removeAllViews()
        sProviders.visibility = View.GONE
        val frequent = app.usage.top(columns * 2) { !it.startsWith("sc:") }
            .mapNotNull { AppKey.unflatten(it) }
            .mapNotNull { key -> apps.firstOrNull { it.key == key } }
            .take(columns)
        renderAppGrid(frequent.map { Ranked(it, Matcher.Match(Matcher.Quality.EXACT, emptyList())) }, header = launcher.getString(R.string.search_section_frequent))
        renderRecents(if (recentShortcuts) SearchExtraPrefs.recentSearches(prefs).take(5) else emptyList(), header = true)
    }

    private fun loadShortcuts() {
        scope.launch {
            // Shortcuts of hidden apps stay hidden too.
            val list = withContext(Dispatchers.IO) { ShortcutSource.loadAll(launcher) }
                .filter { it.`package` in appLabelByPackage }
            shortcutUsage = list.associate { ShortcutSource.usageKey(it) to app.usage.score(ShortcutSource.usageKey(it)) }
            shortcuts = list
            if (list.isNotEmpty() && query.isNotBlank()) runLocal(query)
        }
    }

    // Contacts and web rows stay until their replacements arrive, so they don't flicker per keystroke.
    private fun runContacts(q: String) {
        if (!showContacts) return
        if (!ContactsSource.hasPermission(launcher)) {
            sContacts.removeAllViews()
            // Never prompt while typing: the system dialog steals focus and eats keystrokes. The
            // inline row's Allow button (or the settings switch) asks for the permission.
            if (q.trim().length >= 2) renderContactsPermissionRow()
            return
        }
        contactsJob = scope.launch {
            delay(CONTACTS_DEBOUNCE_MS)
            val found = withContext(Dispatchers.IO) {
                ContactsSource.query(launcher, q).map { c -> c to loadAvatar(c) }
            }
            if (q == query) renderContacts(found, q)
        }
    }

    fun onContactsPermissionResult(granted: Boolean) {
        if (dismissed) return
        showKeyboard()
        if (query.isBlank()) return
        if (granted) runContacts(query) else {
            sContacts.removeAllViews()
            if (query.trim().length >= 2) renderContactsPermissionRow()
        }
    }

    /** Settings → Integrations (Calendar events, Sesame shortcuts); skipped when none is connected. */
    private fun runIntegrations(q: String) {
        if (!integrations.hasConnected) {
            sIntegrations.removeAllViews()
            return
        }
        integrationsJob = scope.launch {
            delay(CONTACTS_DEBOUNCE_MS)
            val hits = withContext(Dispatchers.IO) { runCatching { integrations.query(q) }.getOrDefault(emptyList()) }
            if (q == query) renderIntegrations(hits)
        }
    }

    private fun renderIntegrations(list: List<IntegrationResult>) {
        sIntegrations.removeAllViews()
        if (list.isEmpty()) return
        sIntegrations.addView(ui.header(launcher.getString(IntegrationSearchSource.SECTION_TITLE)))
        for (hit in list) {
            val row = ui.row(hit.icon, hit.title, hit.subtitle?.takeIf { it.isNotBlank() }, iconSizeDp = 32)
            row.setOnClickListener {
                if (hit.launch(launcher, row)) controller.closeNow()
                else Toast.makeText(launcher, R.string.search_cant_open, Toast.LENGTH_SHORT).show()
            }
            sIntegrations.addView(row, ui.matchParentWidth())
        }
    }

    private fun runWeb(q: String) {
        if (webService == WebSuggestions.NONE || q.trim().length < 2) {
            sWeb.removeAllViews()
            return
        }
        webJob = scope.launch {
            delay(WEB_DEBOUNCE_MS)
            val list = withContext(Dispatchers.IO) { WebSuggestionsClient.fetch(webService, q) }
            if (q == query) renderWeb(list.filterNot { it.equals(q.trim(), ignoreCase = true) })
        }
    }

    private fun setGhost(suffix: String?) {
        if (suffix.isNullOrEmpty() || query.isEmpty()) {
            ghost.text = ""
            return
        }
        val full = query + suffix
        // Don't draw ghost text over a field that has scrolled horizontally.
        if (edit.width > 0 && edit.paint.measureText(full) > edit.width) {
            ghost.text = ""
            return
        }
        ghost.text = SpannableString(full).apply {
            setSpan(ForegroundColorSpan(Color.TRANSPARENT), 0, query.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Enter key: open the top hit, else follow a tracking link, else search with the first provider. */
    private fun submit() {
        if (query.isBlank()) return
        // The top hit may lag one keystroke behind; only trust it if it still matches.
        topHit?.takeIf { Matcher.match(query, it.label) != null }?.let { launchApp(it, edit); return }
        (micro.firstOrNull() as? Microresult.Tracking)?.let { openUrl(it.tracking.url); return }
        providers.firstOrNull()?.let { runProvider(it, query) }
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    private fun renderTopHit(hit: Ranked<AppInfo>?) {
        sTopHit.removeAllViews()
        hit ?: return
        val a = hit.item
        val card = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(ui.container, 24)
            foreground = ui.ripple()
            setPadding(ui.dp(14), ui.dp(12), ui.dp(6), ui.dp(12))
        }
        val icon = ImageView(launcher).apply { setImageDrawable(ui.fresh(app.icons.get(a.key))) }
        card.addView(icon, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)).apply { marginEnd = ui.dp(16) })
        val texts = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(ui.text(SearchUi.bold(a.label, hit.match.indices), 20f, ui.onSurface))
        if (a.isWorkProfile) texts.addView(ui.text(launcher.getString(R.string.search_work), 13f, ui.onSurfaceVariant))
        card.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val gear = ui.iconButton(R.drawable.search_ic_settings, launcher.getString(R.string.search_app_info), ui.onSurfaceVariant, 48)
        gear.setOnClickListener { AppActions.openAppInfo(launcher, a.key, gear) }
        card.addView(gear)
        attachAppGestures(card, a)
        sTopHit.addView(card, ui.matchParentWidth().apply { setMargins(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(4)) })
    }

    private fun renderAppGrid(items: List<Ranked<AppInfo>>, header: String?) {
        sApps.removeAllViews()
        if (items.isEmpty()) return
        if (header != null) sApps.addView(ui.header(header))
        val cells = items.map { r ->
            iconCell(ui.fresh(app.icons.get(r.item.key)), SearchUi.bold(r.item.label, r.match.indices)).also {
                attachAppGestures(it, r.item)
                BadgeBinder.bind(it, r.item.key)
            }
        }
        addGrid(sApps, cells)
    }

    private fun renderFolders(folders: List<Ranked<LayoutItem>>) {
        sFolders.removeAllViews()
        if (folders.isEmpty()) return
        sFolders.addView(ui.header(launcher.getString(R.string.search_section_folders)))
        val cells = folders.take(columns).map { r ->
            val f = r.item
            val cell = iconCell(org.openlauncher.folder.FolderIcons.previewDrawable(launcher, f.id, ui.container), SearchUi.bold(f.title.orEmpty(), r.match.indices))
            cell.setOnClickListener {
                hideKeyboard()
                launcher.folders.open(f, cell)
            }
            cell
        }
        addGrid(sFolders, cells)
    }

    private fun iconCell(icon: Drawable, label: CharSequence) = IconView(launcher).apply {
        useSurfaceStyle(ui.onSurface)
        iconScalePercent = iconPercent
        setPadding(ui.dp(2), ui.dp(10), ui.dp(2), ui.dp(8))
        background = ui.ripple(borderless = true)
        bind(icon, label)
    }

    private fun addGrid(section: LinearLayout, cells: List<View>) {
        val grid = LinearLayout(launcher).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(8), 0, ui.dp(8), 0)
        }
        cells.chunked(columns).forEach { rowCells ->
            val row = LinearLayout(launcher).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in rowCells) row.addView(c, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            repeat(columns - rowCells.size) { row.addView(View(launcher), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row, ui.matchParentWidth())
        }
        section.addView(grid, ui.matchParentWidth())
    }

    private fun renderContactsPermissionRow() {
        sContacts.removeAllViews()
        sContacts.addView(ui.header(launcher.getString(R.string.search_section_contacts)))
        val allow = TextView(launcher).apply {
            text = launcher.getString(R.string.search_contacts_allow)
            setTextColor(ui.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
            background = ui.ripple()
            setOnClickListener { controller.requestContactsPermission() }
        }
        val row = ui.row(ui.icon(R.drawable.search_ic_call), launcher.getString(R.string.search_contacts_permission), trailing = listOf(allow))
        row.setOnClickListener { controller.requestContactsPermission() }
        sContacts.addView(row)
    }

    private fun loadAvatar(c: ContactsSource.Contact): Drawable? {
        val uri = c.photoUri ?: return null
        return try {
            launcher.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                RoundedBitmapDrawableFactory.create(launcher.resources, input).apply { isCircular = true }
                    .takeIf { it.bitmap != null }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun renderContacts(found: List<Pair<ContactsSource.Contact, Drawable?>>, q: String) {
        sContacts.removeAllViews()
        if (found.isEmpty()) return
        sContacts.addView(ui.header(launcher.getString(R.string.search_section_contacts)))
        for ((c, photo) in found) {
            val avatar = photo ?: LetterDrawable(c.name, ui.secondaryContainer, ui.onSecondaryContainer)
            val name = SearchUi.bold(c.name, Matcher.match(q, c.name)?.indices)
            val view = if (contactCards) contactCard(c, avatar, name) else contactRow(c, avatar, name)
            view.setOnClickListener { startAndClose(Intent(Intent.ACTION_VIEW, c.lookupUri()), view) }
        }
    }

    private fun contactRow(c: ContactsSource.Contact, avatar: Drawable, name: CharSequence): View {
        val trailing = ArrayList<View>()
        c.number?.let { number ->
            trailing += ui.iconButton(R.drawable.search_ic_call, launcher.getString(R.string.search_call), ui.primary).apply {
                setOnClickListener { startAndClose(dialIntent(number), this) }
            }
            trailing += ui.iconButton(R.drawable.search_ic_message, launcher.getString(R.string.search_message), ui.primary).apply {
                setOnClickListener { startAndClose(smsIntent(number), this) }
            }
        }
        val row = ui.row(avatar, name, c.number, iconSizeDp = 40, trailing = trailing)
        sContacts.addView(row, ui.matchParentWidth())
        return row
    }

    private fun contactCard(c: ContactsSource.Contact, avatar: Drawable, name: CharSequence): View {
        val card = LinearLayout(launcher).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.rounded(ui.container, 24)
            foreground = ui.ripple()
            isClickable = true
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }
        val top = LinearLayout(launcher).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(launcher).apply { setImageDrawable(avatar) }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply { marginEnd = ui.dp(16) })
        val texts = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(ui.text(name, 18f, ui.onSurface))
        c.number?.let { texts.addView(ui.text(it, 14f, ui.onSurfaceVariant)) }
        top.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        card.addView(top)
        c.number?.let { number ->
            val chips = LinearLayout(launcher).apply { orientation = LinearLayout.HORIZONTAL; setPadding(ui.dp(64), ui.dp(10), 0, 0) }
            val call = ui.chip(ui.icon(R.drawable.search_ic_call, ui.onSecondaryContainer), launcher.getString(R.string.search_call))
            call.setOnClickListener { startAndClose(dialIntent(number), call) }
            val msg = ui.chip(ui.icon(R.drawable.search_ic_message, ui.onSecondaryContainer), launcher.getString(R.string.search_message))
            msg.setOnClickListener { startAndClose(smsIntent(number), msg) }
            chips.addView(call, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ui.dp(8) })
            chips.addView(msg)
            card.addView(chips)
        }
        sContacts.addView(card, ui.matchParentWidth().apply { setMargins(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4)) })
        return card
    }

    private fun dialIntent(number: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    private fun smsIntent(number: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))

    private fun renderShortcuts(list: List<Ranked<ShortcutInfo>>) {
        sShortcuts.removeAllViews()
        if (list.isEmpty()) return
        sShortcuts.addView(ui.header(launcher.getString(R.string.search_section_shortcuts)))
        for (r in list) {
            val info = r.item
            val appLabel = appLabelByPackage[info.`package`] ?: info.`package`
            val label = ShortcutSource.label(info)
            val prefix = "$appLabel: "
            val title = SpannableString(prefix + label).apply {
                val idx = r.match.indices.filter { it in label.indices }.sorted()
                for (i in idx) setSpan(StyleSpan(android.graphics.Typeface.BOLD), prefix.length + i, prefix.length + i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val icon = shortcutIcons[ShortcutSource.usageKey(info)]
                ?: apps.firstOrNull { it.packageName == info.`package` }?.let { ui.fresh(app.icons.get(it.key)) }
            val row = ui.row(icon, title, iconSizeDp = 32)
            row.setOnClickListener {
                if (ShortcutSource.start(launcher, info, AppActions.boundsOf(row))) {
                    app.usage.recordLaunch(ShortcutSource.usageKey(info))
                    controller.closeNow()
                } else {
                    Toast.makeText(launcher, R.string.search_cant_open, Toast.LENGTH_SHORT).show()
                }
            }
            sShortcuts.addView(row, ui.matchParentWidth())
        }
    }

    private fun renderMicro(list: List<Microresult>) {
        sMicro.removeAllViews()
        for (m in list) {
            val row = when (m) {
                is Microresult.Calculation -> ui.row(ui.icon(R.drawable.search_ic_calculate, ui.primary), m.text, "${m.expression}  ·  ${launcher.getString(R.string.search_tap_to_copy)}", titleSizeSp = 20f).apply {
                    setOnClickListener { copy(m.plain) }
                }
                // A direct link: tap hands the conversion to the first Search with provider; long-press copies.
                is Microresult.Conversion -> ui.row(
                    ui.icon(R.drawable.search_ic_convert, ui.primary), m.conversion.display(),
                    launcher.getString(if (providers.isEmpty()) R.string.search_tap_to_copy else R.string.search_conversion_link),
                    titleSizeSp = 20f,
                ).apply {
                    setOnClickListener {
                        val p = providers.firstOrNull()
                        if (p != null) runProvider(p, query) else copy(UnitConverter.format(m.conversion.result))
                    }
                    setOnLongClickListener { copy(UnitConverter.format(m.conversion.result)); true }
                }
                is Microresult.Tracking -> ui.row(
                    ui.icon(R.drawable.search_ic_package, ui.primary),
                    launcher.getString(R.string.search_track_package, m.tracking.carrier.displayName),
                    m.tracking.number,
                    titleSizeSp = 18f,
                ).apply { setOnClickListener { openUrl(m.tracking.url) } }
            }
            sMicro.addView(row, ui.matchParentWidth())
        }
    }

    private fun buildProviderRow() {
        sProviders.visibility = View.GONE
        if (providers.isEmpty()) return
        sProviders.addView(ui.header(launcher.getString(R.string.search_with)))
        val strip = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(12), ui.dp(2), ui.dp(12), ui.dp(6))
        }
        for (p in providers) {
            val icon = ProviderLauncher.icon(launcher, p)?.let { ui.fresh(it) }
                ?: LetterDrawable(p.name, ui.primary, ui.surface)
            val chip = ui.chip(icon, p.name, iconSizeDp = 20)
            chip.setOnClickListener { if (query.isNotBlank()) runProvider(p, query) }
            strip.addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ui.dp(8) })
        }
        val hs = HorizontalScrollView(launcher).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        sProviders.addView(hs, ui.matchParentWidth())
    }

    private fun renderRecents(list: List<RecentSearches.Entry>, header: Boolean) {
        sRecent.removeAllViews()
        if (list.isEmpty()) return
        val byId = SearchProviders.all(SearchExtraPrefs.customProviders(prefs)).associateBy { it.id }
        val rows = list.mapNotNull { e -> byId[e.providerId]?.let { e to it } }
        if (rows.isEmpty()) return
        if (header) sRecent.addView(ui.header(launcher.getString(R.string.search_section_recent)))
        for ((e, p) in rows) {
            val row = ui.row(ui.icon(R.drawable.search_ic_history), launcher.getString(R.string.search_recent_label, p.name, e.query))
            row.setOnClickListener { runProvider(p, e.query) }
            sRecent.addView(row, ui.matchParentWidth())
        }
    }

    private fun renderWeb(list: List<String>) {
        sWeb.removeAllViews()
        if (list.isEmpty()) return
        sWeb.addView(ui.header(launcher.getString(R.string.search_section_suggestions)))
        val typed = query.trim()
        for (s in list) {
            // Like most suggestion UIs, bold what the service added rather than what was typed.
            val title = SpannableString(s).apply {
                val start = if (s.startsWith(typed, ignoreCase = true)) typed.length else 0
                if (start < s.length) setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val fill = ui.iconButton(R.drawable.search_ic_fill, launcher.getString(R.string.search_fill_in))
            fill.setOnClickListener {
                edit.setText(s)
                edit.setSelection(edit.text.length)
                showKeyboard()
            }
            val row = ui.row(ui.icon(R.drawable.search_ic_search), title, trailing = listOf(fill))
            row.setOnClickListener { runProvider(webProvider, s) }
            sWeb.addView(row, ui.matchParentWidth())
        }
    }

    // =====================================================================================
    // Actions
    // =====================================================================================

    /** Tap launches; long-press shows the app popup; long-press then drag hands off to home. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachAppGestures(view: View, a: AppInfo) {
        var longPressed = false
        var downX = 0f
        var downY = 0f
        view.isClickable = true
        view.isLongClickable = true
        view.setOnClickListener { launchApp(a, view) }
        view.setOnLongClickListener {
            longPressed = true
            hideKeyboard()
            launcher.popup.showForApp(a, view, Surface.SEARCH)
            true
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { longPressed = false; downX = e.rawX; downY = e.rawY }
                MotionEvent.ACTION_MOVE -> if (longPressed && hypot(e.rawX - downX, e.rawY - downY) > touchSlop) {
                    longPressed = false
                    launcher.popup.dismiss()
                    launcher.drag.startDrag(DragPayload.App(a), v, e.rawX, e.rawY, Surface.SEARCH)
                    controller.closeNow()
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> longPressed = false
            }
            false
        }
    }

    private fun launchApp(a: AppInfo, source: View) {
        if (AppActions.launch(launcher, a.key, source)) controller.closeNow()
    }

    private fun runProvider(p: SearchProvider, q: String) {
        if (q.isBlank()) return
        if (ProviderLauncher.search(launcher, p, q)) {
            if (recentShortcuts) SearchExtraPrefs.addRecentSearch(prefs, RecentSearches.Entry(p.id, q.trim()))
            controller.closeNow()
        }
    }

    private fun openUrl(url: String) {
        if (AppActions.startIntent(launcher, Intent(Intent.ACTION_VIEW, Uri.parse(url)))) controller.closeNow()
    }

    private fun startAndClose(intent: Intent, source: View) {
        if (AppActions.startIntent(launcher, intent, source)) controller.closeNow()
    }

    private fun copy(text: String) {
        val cm = launcher.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(text, text))
        // Android 13+ shows its own clipboard confirmation.
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(launcher, R.string.search_copied, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val MAX_APP_ROWS = 3
        private const val MAX_SHORTCUTS = 4
        private const val CONTACTS_DEBOUNCE_MS = 120L
        private const val WEB_DEBOUNCE_MS = 250L
    }
}
