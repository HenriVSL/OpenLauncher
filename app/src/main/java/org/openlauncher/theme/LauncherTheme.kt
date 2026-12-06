package org.openlauncher.theme

import android.annotation.SuppressLint
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.data.PaletteSource
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.settings.SettingsExtraPrefs
import java.util.Calendar

/**
 * The theming engine (DESIGN.md → Style tab). Process-wide; get it with [LauncherTheme.get].
 *
 * [state] is recomputed when a Style pref (any `style_*` key), Feed → Theme or Look & feel →
 * Dark icons changes, when the system configuration changes (dark mode, Material You palette),
 * when the wallpaper colours change (API 27+), when the clock/time zone changes, and at Style →
 * Mode → Schedule boundaries. Listeners are registered only while [state] has collectors; without
 * collectors [current] recomputes on demand, so one-off reads are still fresh.
 *
 * All methods are main-thread only.
 */
class LauncherTheme private constructor(context: Context) {

    private val app: Context = context.applicationContext
    private val prefs: SharedPreferences = Prefs.sp(app)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var observing = false
    private var wallpaperCache: WallpaperColors? = null
    private var wallpaperReadAt = 0L
    private var paletteKey: Any? = null
    private var paletteCache: CorePalette? = null

    private val _state = MutableStateFlow(compute())

    /** The current theme; collect it to get updates (collecting also arms the change listeners). */
    val state: StateFlow<ThemeState> = _state.asStateFlow()

    init {
        scope.launch {
            _state.subscriptionCount.map { it > 0 }.distinctUntilChanged().collect { active ->
                if (active) startObserving() else stopObserving()
            }
        }
    }

    /**
     * Calls [listener] with the current theme now and on every change, until the returned handle
     * is closed. For view code without a coroutine scope (e.g. Launcher.onCreate / onDestroy).
     */
    @MainThread
    fun observe(listener: (ThemeState) -> Unit): AutoCloseable {
        val job = scope.launch { _state.collect { listener(it) } }
        return AutoCloseable { job.cancel() }
    }

    /** The theme now: the live value while observed, otherwise a fresh recomputation. */
    @MainThread
    fun current(): ThemeState = if (observing) _state.value else refresh()

    /** Shorthand for `current().colors(surface)`. */
    @MainThread
    fun colors(surface: ThemeSurface): SurfaceColors = current().colors(surface)

    /** Forces a recomputation (e.g. from Launcher.onConfigurationChanged) and publishes it. */
    @MainThread
    fun refresh(): ThemeState {
        val s = compute()
        _state.value = s
        if (observing) scheduleBoundary()
        return s
    }

    // ---- computing ----

    private fun compute(): ThemeState {
        val source = prefs[Prefs.STYLE_PALETTE]
        val wallpaper = wallpaperColors()
        val wallpaperLight = PaletteSources.wallpaperLight(wallpaper)
        val (seed, palettes) = palettes(source, wallpaper)
        val cal = Calendar.getInstance()
        val overrides = ThemeSurface.entries.associateWith { s ->
            SurfaceOverrides(
                surface = prefs[SettingsExtraPrefs.surfaceColor(s)],
                text = prefs[SettingsExtraPrefs.textColor(s)],
                accent = prefs[SettingsExtraPrefs.accentColor(s)],
                transparency = prefs[SettingsExtraPrefs.transparency(s)],
            )
        }
        return ThemeState.compute(
            ThemeInputs(
                source = source,
                seed = seed,
                palettes = palettes,
                mode = prefs[Prefs.STYLE_MODE],
                systemDark = systemDark(),
                wallpaperLight = wallpaperLight,
                nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE),
                darkStart = prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START],
                darkEnd = prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END],
                feedTheme = prefs[SettingsExtraPrefs.FEED_THEME],
                darkIconsChoice = prefs[Prefs.LF_DARK_ICONS],
                overrides = overrides,
            ),
        )
    }

    /** Palettes are cached per source+seed so unchanged inputs give equal (deduplicated) states. */
    private fun palettes(source: PaletteSource, wallpaper: WallpaperColors?): Pair<Int, CorePalette> {
        val system = if (source == PaletteSource.SYSTEM) PaletteSources.systemPalettes(app) else null
        val seed = when (source) {
            PaletteSource.SYSTEM -> system?.primary?.tone(40) ?: CorePalette.DEFAULT_SEED
            PaletteSource.WALLPAPER -> PaletteSources.wallpaperSeed(wallpaper) ?: CorePalette.DEFAULT_SEED
            PaletteSource.CUSTOM -> prefs[Prefs.STYLE_SEED_COLOR]
        }
        // System palettes are keyed by their key tones so a Material You change is noticed.
        val key: Any = if (system != null) listOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 95, 99, 100).flatMap { t ->
            listOf(system.primary.tone(t), system.secondary.tone(t), system.tertiary.tone(t), system.neutral.tone(t), system.neutralVariant.tone(t))
        } else seed
        paletteCache?.takeIf { key == paletteKey }?.let { return seed to it }
        val p = system ?: CorePalette.fromSeed(seed)
        paletteKey = key
        paletteCache = p
        return seed to p
    }

    private fun systemDark(): Boolean =
        (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Wallpaper colours are an IPC: cached while observed (the listener keeps them fresh), else briefly. */
    private fun wallpaperColors(): WallpaperColors? {
        val now = SystemClock.uptimeMillis()
        if (observing || now - wallpaperReadAt < WALLPAPER_TTL_MS) return wallpaperCache
        wallpaperCache = PaletteSources.wallpaperColors(app)
        wallpaperReadAt = now
        return wallpaperCache
    }

    // ---- observing ----

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("style_") || key == Prefs.LF_DARK_ICONS.key || key == SettingsExtraPrefs.FEED_THEME.key) refresh()
    }

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) { refresh() }
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {}
    }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refresh() }
    }

    private var wallpaperListener: Any? = null

    @RequiresApi(27)
    private fun registerWallpaper() {
        val l = WallpaperManager.OnColorsChangedListener { colors, which ->
            if ((which and WallpaperManager.FLAG_SYSTEM) != 0) {
                wallpaperCache = colors
                wallpaperReadAt = SystemClock.uptimeMillis()
                refresh()
            }
        }
        runCatching { WallpaperManager.getInstance(app).addOnColorsChangedListener(l, main) }.onSuccess { wallpaperListener = l }
    }

    @RequiresApi(27)
    private fun unregisterWallpaper() {
        val l = wallpaperListener as? WallpaperManager.OnColorsChangedListener ?: return
        runCatching { WallpaperManager.getInstance(app).removeOnColorsChangedListener(l) }
        wallpaperListener = null
    }

    private val boundaryRunnable = Runnable { refresh() }

    private fun startObserving() {
        if (observing) return
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        app.registerComponentCallbacks(configCallbacks)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(app, timeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 27) registerWallpaper()
        // Inputs may have changed while nobody listened: read the wallpaper once, then trust the listener.
        wallpaperCache = PaletteSources.wallpaperColors(app)
        wallpaperReadAt = SystemClock.uptimeMillis()
        observing = true
        refresh()
    }

    private fun stopObserving() {
        if (!observing) return
        observing = false
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        app.unregisterComponentCallbacks(configCallbacks)
        runCatching { app.unregisterReceiver(timeReceiver) }
        if (Build.VERSION.SDK_INT >= 27) unregisterWallpaper()
        main.removeCallbacks(boundaryRunnable)
        wallpaperReadAt = 0L
    }

    /** Posts one delayed recompute at the next Schedule boundary (only in Schedule mode). */
    private fun scheduleBoundary() {
        main.removeCallbacks(boundaryRunnable)
        if (prefs[Prefs.STYLE_MODE] != org.openlauncher.data.ThemeMode.SCHEDULE) return
        val cal = Calendar.getInstance()
        val msOfDay = ((cal.get(Calendar.HOUR_OF_DAY) * 60L + cal.get(Calendar.MINUTE)) * 60 + cal.get(Calendar.SECOND)) * 1000 + cal.get(Calendar.MILLISECOND)
        val delay = ThemeModeLogic.millisToNextBoundary(
            msOfDay, prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START], prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END],
        ) ?: return
        main.postDelayed(boundaryRunnable, delay + BOUNDARY_SLACK_MS)
    }

    companion object {
        private const val WALLPAPER_TTL_MS = 1000L
        private const val BOUNDARY_SLACK_MS = 250L

        // Holds only the application context, so the static reference can't leak an Activity.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: LauncherTheme? = null

        fun get(context: Context): LauncherTheme =
            instance ?: synchronized(this) { instance ?: LauncherTheme(context.applicationContext).also { instance = it } }
    }
}
