package org.openlauncher.search

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.speech.RecognizerIntent
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchBarRightIcon
import org.openlauncher.data.get
import org.openlauncher.settings.SearchBarLogo
import org.openlauncher.settings.SearchInterface
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.StyleSurface
import com.google.android.material.color.MaterialColors
import org.openlauncher.ui.SearchBarView
import org.openlauncher.util.AppActions

/**
 * Applies the Search bars settings (DESIGN.md → Search → Search bars) to a search bar: corner
 * radius, colours, logo, the right-hand icon (Voice search, Play Store, Google app, App drawer,
 * Date or none; there is no Assistant button) and the search interface. Each of the three bars
 * ([Bar]) reads its own settings keys. Home and feed call [apply] after creating their
 * [SearchBarView] and again from reloadSettings(); the drawer's own field uses [styleFor],
 * [applyRightIcon] and [handOff].
 *
 * With [openSearchOnClick] the bar body also opens the search window; owners that need their own
 * click handling pass false and set a listener themselves.
 */
object SearchBarStyler {
    private const val PKG_PLAY_STORE = "com.android.vending"
    private const val PKG_GOOGLE = "com.google.android.googlequicksearchbox"

    /** The three independently styled bars. */
    enum class Bar(val surface: StyleSurface) {
        DESKTOP(StyleSurface.SEARCHBAR_DESKTOP),
        DRAWER(StyleSurface.SEARCHBAR_DRAWER),
        FEED(StyleSurface.SEARCHBAR_FEED),
    }

    /**
     * One bar's settings. Colours are null where the user kept the system colour, so each owner
     * can fall back to its own surface's palette. [surfaceAlpha] (0–255) is the bar transparency.
     */
    data class BarStyle(
        val radiusDp: Int,
        val rightIcon: SearchBarRightIcon,
        val logo: SearchBarLogo,
        val searchInterface: SearchInterface,
        val surfaceColor: Int?,
        val textColor: Int?,
        val accentColor: Int?,
        val surfaceAlpha: Int,
    ) {
        /** [base] with this bar's transparency applied. */
        fun withAlpha(base: Int): Int = (((base ushr 24) * surfaceAlpha / 255) shl 24) or (base and 0xFFFFFF)
    }

    fun styleFor(prefs: android.content.SharedPreferences, which: Bar): BarStyle {
        val x = SettingsExtraPrefs
        val s = which.surface
        fun custom(p: org.openlauncher.data.IntPref) = prefs[p].takeIf { it != x.SYSTEM_COLOR }
        return BarStyle(
            radiusDp = prefs[when (which) { Bar.DESKTOP -> Prefs.SEARCHBAR_RADIUS; Bar.DRAWER -> x.SEARCHBAR_DRAWER_RADIUS; Bar.FEED -> x.SEARCHBAR_FEED_RADIUS }],
            rightIcon = prefs[when (which) { Bar.DESKTOP -> Prefs.SEARCHBAR_RIGHT_ICON; Bar.DRAWER -> x.SEARCHBAR_DRAWER_RIGHT_ICON; Bar.FEED -> x.SEARCHBAR_FEED_RIGHT_ICON }],
            logo = prefs[when (which) { Bar.DESKTOP -> x.SEARCHBAR_DESKTOP_LOGO; Bar.DRAWER -> x.SEARCHBAR_DRAWER_LOGO; Bar.FEED -> x.SEARCHBAR_FEED_LOGO }],
            searchInterface = prefs[when (which) { Bar.DESKTOP -> x.SEARCHBAR_DESKTOP_INTERFACE; Bar.DRAWER -> x.SEARCHBAR_DRAWER_INTERFACE; Bar.FEED -> x.SEARCHBAR_FEED_INTERFACE }],
            surfaceColor = custom(x.surfaceColor(s)),
            textColor = custom(x.textColor(s)),
            accentColor = custom(x.accentColor(s)),
            surfaceAlpha = (255 * (100 - prefs[x.transparency(s)].coerceIn(0, 100)) / 100f).toInt(),
        )
    }

    /**
     * Styles [bar] as [which]. With [colors] false the owner has already set surface, hint and icon
     * colours from its own palette (the feed follows its light/dark theme); the colour logo and the
     * right-hand icon are still applied on top.
     */
    fun apply(bar: SearchBarView, launcher: Launcher, which: Bar = Bar.DESKTOP, openSearchOnClick: Boolean = true, colors: Boolean = true) {
        val st = styleFor(launcher.app.prefs, which)
        bar.cornerRadiusDp = st.radiusDp

        // Colours (Style → <bar> search bar); null = keep the system default look.
        if (colors) {
            bar.surfaceColor = st.withAlpha(st.surfaceColor ?: DEFAULT_SURFACE)
            bar.hint.setTextColor(st.textColor ?: DEFAULT_TEXT)
            bar.iconColor = DEFAULT_ICON
        }
        val accent = st.accentColor ?: MaterialColors.getColor(launcher, androidx.appcompat.R.attr.colorPrimary, DEFAULT_ICON)
        bar.logo.imageTintList = ColorStateList.valueOf(bar.iconColor)
        when (st.logo) {
            SearchBarLogo.COLOR -> { bar.logo.visibility = View.VISIBLE; bar.logo.imageTintList = ColorStateList.valueOf(accent) }
            SearchBarLogo.MONOCHROME -> bar.logo.visibility = View.VISIBLE
            SearchBarLogo.NONE -> bar.logo.visibility = View.GONE
        }

        if (openSearchOnClick) {
            bar.setOnClickListener { handOff(launcher, bar, which, "") }
        }
        applyRightIcon(bar.rightIcon, bar, launcher, st.rightIcon, bar.hint.currentTextColor) { bar.rightIconIsGlyph = it }
    }

    /**
     * Opens search for [which] bar's Search interface: the Google app's search screen when chosen
     * and installed, else the OpenLauncher search window with [query].
     */
    fun handOff(launcher: Launcher, source: View, which: Bar, query: String) {
        val google = styleFor(launcher.app.prefs, which).searchInterface == SearchInterface.GOOGLE_APP
        if (google && openGoogleSearch(launcher, source, query)) return
        if (query.isEmpty()) launcher.search.open() else launcher.search.open(query)
    }

    private const val DEFAULT_SURFACE = 0xE6FFFFFF.toInt()
    private const val DEFAULT_TEXT = 0xFF444746.toInt()
    private const val DEFAULT_ICON = 0xFF5F6368.toInt()

    /** Search interface → Google app: hands the tap to the Google app's search screen. */
    private fun openGoogleSearch(launcher: Launcher, source: View, query: String): Boolean {
        val intent = Intent("android.search.action.GLOBAL_SEARCH").setPackage(PKG_GOOGLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (query.isNotEmpty()) intent.putExtra(android.app.SearchManager.QUERY, query)
        if (intent.resolveActivity(launcher.packageManager) == null) return false
        return AppActions.startIntent(launcher, intent, source)
    }

    /**
     * Sets up a right-hand [icon] for [choice]. [host] carries the Date receiver while attached,
     * [textColor] colours the date, and [setGlyph] tells the owner whether to tint the icon
     * (monochrome glyph) or leave it (app icon, date).
     */
    fun applyRightIcon(icon: ImageView, host: View, launcher: Launcher, choice: SearchBarRightIcon, textColor: Int, setGlyph: (Boolean) -> Unit) {
        val dp = launcher.resources.displayMetrics.density
        val size = (24 * dp).toInt()
        icon.visibility = View.VISIBLE
        icon.setOnClickListener(null)
        icon.isClickable = true
        (icon.layoutParams as? LinearLayout.LayoutParams)?.let { it.width = size; it.height = size; icon.layoutParams = it }
        unregisterDateReceiver(host)

        when (choice) {
            SearchBarRightIcon.VOICE -> {
                glyph(icon, R.drawable.search_ic_mic, launcher.getString(R.string.search_voice), setGlyph)
                icon.setOnClickListener { startVoiceSearch(launcher) }
            }
            SearchBarRightIcon.PLAY_STORE -> appIcon(icon, launcher, PKG_PLAY_STORE, setGlyph)
            SearchBarRightIcon.GOOGLE_APP -> appIcon(icon, launcher, PKG_GOOGLE, setGlyph)
            SearchBarRightIcon.APP_DRAWER -> {
                glyph(icon, R.drawable.search_ic_apps, null, setGlyph)
                icon.setOnClickListener { launcher.drawer.open() }
            }
            SearchBarRightIcon.DATE -> {
                showDate(icon, launcher, textColor, setGlyph)
                registerDateReceiver(icon, host, launcher, textColor, setGlyph)
                icon.setOnClickListener {
                    val cal = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
                    AppActions.startIntent(launcher, cal, icon)
                }
            }
            SearchBarRightIcon.NONE -> icon.visibility = View.GONE
        }
    }

    private fun glyph(icon: ImageView, res: Int, description: String?, setGlyph: (Boolean) -> Unit) {
        icon.setImageDrawable(ContextCompat.getDrawable(icon.context, res))
        icon.contentDescription = description
        setGlyph(true)
    }

    private fun appIcon(icon: ImageView, launcher: Launcher, pkg: String, setGlyph: (Boolean) -> Unit) {
        val pm = launcher.packageManager
        val launch = pm.getLaunchIntentForPackage(pkg)
        val drawable = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
        if (launch == null || drawable == null) {
            icon.visibility = View.GONE
            return
        }
        icon.setImageDrawable(drawable)
        icon.contentDescription = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)) }.getOrNull()
        setGlyph(false)
        icon.setOnClickListener { AppActions.startIntent(launcher, launch, icon) }
    }

    private fun showDate(icon: ImageView, launcher: Launcher, textColor: Int, setGlyph: (Boolean) -> Unit) {
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, launcher.resources.displayMetrics)
        setGlyph(false)
        icon.setImageDrawable(DateDrawable(textColor, px))
        (icon.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.width = LinearLayout.LayoutParams.WRAP_CONTENT
            icon.layoutParams = it
        }
        icon.contentDescription = null
    }

    // The date label is static text; refresh it when the day or time zone changes while attached.
    private fun registerDateReceiver(icon: ImageView, bar: View, launcher: Launcher, textColor: Int, setGlyph: (Boolean) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = showDate(icon, launcher, textColor, setGlyph)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        val listener = object : View.OnAttachStateChangeListener {
            var registered = false
            override fun onViewAttachedToWindow(v: View) {
                if (registered) return
                ContextCompat.registerReceiver(v.context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                registered = true
                showDate(icon, launcher, textColor, setGlyph)
            }
            override fun onViewDetachedFromWindow(v: View) {
                if (!registered) return
                runCatching { v.context.unregisterReceiver(receiver) }
                registered = false
            }
        }
        bar.addOnAttachStateChangeListener(listener)
        bar.setTag(R.id.search_bar_date_listener, listener)
        if (bar.isAttachedToWindow) listener.onViewAttachedToWindow(bar)
    }

    private fun unregisterDateReceiver(bar: View) {
        val listener = bar.getTag(R.id.search_bar_date_listener) as? View.OnAttachStateChangeListener ?: return
        listener.onViewDetachedFromWindow(bar)
        bar.removeOnAttachStateChangeListener(listener)
        bar.setTag(R.id.search_bar_date_listener, null)
    }

    /**
     * Voice search: recognise speech and put the text into the OpenLauncher search window; falls
     * back to the system voice command screen when no recogniser is installed.
     */
    fun startVoiceSearch(launcher: Launcher) {
        val recognize = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (recognize.resolveActivity(launcher.packageManager) != null) {
            try {
                launcher.startForResult(recognize) { code, data ->
                    if (code != Activity.RESULT_OK) return@startForResult
                    val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                    if (!text.isNullOrBlank()) launcher.search.open(text)
                }
                return
            } catch (e: Exception) {
                // fall through to the voice command screen
            }
        }
        val voice = Intent(Intent.ACTION_VOICE_COMMAND)
        if (voice.resolveActivity(launcher.packageManager) != null) {
            AppActions.startIntent(launcher, voice)
        } else {
            Toast.makeText(launcher, R.string.search_cant_open, Toast.LENGTH_SHORT).show()
        }
    }
}
