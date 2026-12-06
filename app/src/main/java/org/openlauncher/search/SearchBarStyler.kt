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
 * Applies the Search bars settings (DESIGN.md → Search → Search bars) to a [SearchBarView]:
 * corner radius and the right-hand icon (Voice search, Play Store, Google app, App drawer, Date or
 * none; there is no Assistant button). Home, drawer and feed call this after creating their bar and
 * again from reloadSettings().
 *
 * With [openSearchOnClick] the bar body also opens the search window; owners that need their own
 * click handling (e.g. the Google-app hand-off) pass false and set a listener themselves.
 */
object SearchBarStyler {
    private const val PKG_PLAY_STORE = "com.android.vending"
    private const val PKG_GOOGLE = "com.google.android.googlequicksearchbox"

    fun apply(bar: SearchBarView, launcher: Launcher, openSearchOnClick: Boolean = true) {
        val prefs = launcher.app.prefs
        val x = SettingsExtraPrefs
        val surface = StyleSurface.SEARCHBAR_DESKTOP
        bar.cornerRadiusDp = prefs[Prefs.SEARCHBAR_RADIUS]

        // Colours (Style → Desktop search bar); 0 = keep the system default look.
        val alpha = (255 * (100 - prefs[x.transparency(surface)].coerceIn(0, 100)) / 100f).toInt()
        val base = prefs[x.surfaceColor(surface)].takeIf { it != x.SYSTEM_COLOR } ?: DEFAULT_SURFACE
        val baseAlpha = (base ushr 24) * alpha / 255
        bar.surfaceColor = (baseAlpha shl 24) or (base and 0xFFFFFF)
        bar.hint.setTextColor(prefs[x.textColor(surface)].takeIf { it != x.SYSTEM_COLOR } ?: DEFAULT_TEXT)
        val accent = prefs[x.accentColor(surface)].takeIf { it != x.SYSTEM_COLOR }
            ?: MaterialColors.getColor(launcher, androidx.appcompat.R.attr.colorPrimary, DEFAULT_ICON)
        bar.iconColor = DEFAULT_ICON
        when (prefs[x.SEARCHBAR_DESKTOP_LOGO]) {
            SearchBarLogo.COLOR -> { bar.logo.visibility = View.VISIBLE; bar.logo.imageTintList = ColorStateList.valueOf(accent) }
            SearchBarLogo.MONOCHROME -> bar.logo.visibility = View.VISIBLE
            SearchBarLogo.NONE -> bar.logo.visibility = View.GONE
        }

        if (openSearchOnClick) {
            val google = prefs[x.SEARCHBAR_DESKTOP_INTERFACE] == SearchInterface.GOOGLE_APP
            bar.setOnClickListener { if (!(google && openGoogleSearch(launcher, bar))) launcher.search.open() }
        }
        applyRightIcon(bar, launcher, prefs[Prefs.SEARCHBAR_RIGHT_ICON])
    }

    private const val DEFAULT_SURFACE = 0xE6FFFFFF.toInt()
    private const val DEFAULT_TEXT = 0xFF444746.toInt()
    private const val DEFAULT_ICON = 0xFF5F6368.toInt()

    /** Search interface → Google app: hands the tap to the Google app's search screen. */
    private fun openGoogleSearch(launcher: Launcher, source: View): Boolean {
        val intent = Intent("android.search.action.GLOBAL_SEARCH").setPackage(PKG_GOOGLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(launcher.packageManager) == null) return false
        return AppActions.startIntent(launcher, intent, source)
    }

    private fun applyRightIcon(bar: SearchBarView, launcher: Launcher, choice: SearchBarRightIcon) {
        val icon = bar.rightIcon
        val dp = launcher.resources.displayMetrics.density
        val size = (24 * dp).toInt()
        icon.visibility = View.VISIBLE
        icon.setOnClickListener(null)
        icon.isClickable = true
        (icon.layoutParams as? LinearLayout.LayoutParams)?.let { it.width = size; it.height = size; icon.layoutParams = it }
        unregisterDateReceiver(bar)

        when (choice) {
            SearchBarRightIcon.VOICE -> {
                glyph(bar, R.drawable.search_ic_mic, launcher.getString(R.string.search_voice))
                icon.setOnClickListener { startVoiceSearch(launcher) }
            }
            SearchBarRightIcon.PLAY_STORE -> appIcon(bar, launcher, PKG_PLAY_STORE)
            SearchBarRightIcon.GOOGLE_APP -> appIcon(bar, launcher, PKG_GOOGLE)
            SearchBarRightIcon.APP_DRAWER -> {
                glyph(bar, R.drawable.search_ic_apps, null)
                icon.setOnClickListener { launcher.drawer.open() }
            }
            SearchBarRightIcon.DATE -> {
                showDate(bar, launcher)
                registerDateReceiver(bar, launcher)
                icon.setOnClickListener {
                    val cal = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
                    AppActions.startIntent(launcher, cal, icon)
                }
            }
            SearchBarRightIcon.NONE -> icon.visibility = View.GONE
        }
    }

    private fun glyph(bar: SearchBarView, res: Int, description: String?) {
        bar.rightIcon.setImageDrawable(ContextCompat.getDrawable(bar.context, res))
        bar.rightIcon.contentDescription = description
        bar.rightIconIsGlyph = true
    }

    private fun appIcon(bar: SearchBarView, launcher: Launcher, pkg: String) {
        val pm = launcher.packageManager
        val launch = pm.getLaunchIntentForPackage(pkg)
        val drawable = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
        if (launch == null || drawable == null) {
            bar.rightIcon.visibility = View.GONE
            return
        }
        bar.rightIcon.setImageDrawable(drawable)
        bar.rightIcon.contentDescription = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)) }.getOrNull()
        bar.rightIconIsGlyph = false
        bar.rightIcon.setOnClickListener { AppActions.startIntent(launcher, launch, bar.rightIcon) }
    }

    private fun showDate(bar: SearchBarView, launcher: Launcher) {
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, launcher.resources.displayMetrics)
        bar.rightIconIsGlyph = false
        bar.rightIcon.setImageDrawable(DateDrawable(bar.hint.currentTextColor, px))
        (bar.rightIcon.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.width = LinearLayout.LayoutParams.WRAP_CONTENT
            bar.rightIcon.layoutParams = it
        }
        bar.rightIcon.contentDescription = null
    }

    // The date label is static text; refresh it when the day or time zone changes while attached.
    private fun registerDateReceiver(bar: SearchBarView, launcher: Launcher) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = showDate(bar, launcher)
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
                showDate(bar, launcher)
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

    private fun unregisterDateReceiver(bar: SearchBarView) {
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
