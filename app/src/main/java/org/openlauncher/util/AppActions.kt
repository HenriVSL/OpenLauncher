package org.openlauncher.util

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.widget.Toast
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppKey
import org.openlauncher.ui.IconView

/** Starting apps and the standard per-app system screens. All launches go through here. */
object AppActions {

    /** Launches the app, animating from [source] when given, and records the launch for ranking. */
    fun launch(context: Context, key: AppKey, source: View? = null): Boolean {
        val la = context.getSystemService(LauncherApps::class.java)
        val user = context.app.apps.userFor(key.userSerial) ?: return false
        return try {
            la.startMainActivity(key.component, user, source?.let { boundsOf(it) }, launchOptions(context, source)?.toBundle())
            context.app.usage.recordLaunch(key)
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Can't open app", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun openAppInfo(context: Context, key: AppKey, source: View? = null) {
        val la = context.getSystemService(LauncherApps::class.java)
        val user = context.app.apps.userFor(key.userSerial) ?: return
        runCatching { la.startAppDetailsActivity(key.component, user, source?.let { boundsOf(it) }, null) }
    }

    fun uninstall(context: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openPlayStore(context: Context, packageName: String) {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(market)
        } catch (e: ActivityNotFoundException) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun startIntent(context: Context, intent: Intent, source: View? = null): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        source?.let { intent.sourceBounds = boundsOf(it) }
        context.startActivity(intent, launchOptions(context, source)?.toBundle())
        true
    } catch (e: Exception) {
        Toast.makeText(context, "Can't open", Toast.LENGTH_SHORT).show()
        false
    }

    fun boundsOf(v: View): Rect {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    /**
     * Options for opening an app or shortcut from [source], per Look & feel → App animation (and
     * Disable animations). Null means the platform default transition. Shortcut launches
     * (LauncherApps.startShortcut) should pass `launchOptions(..)?.toBundle()` too.
     */
    fun launchOptions(context: Context, source: View?): ActivityOptions? {
        val prefs = context.app.prefs
        return when (val anim = LaunchAnimation.of(prefs[Prefs.LF_APP_ANIMATION], prefs[Prefs.LF_DISABLE_ANIMATIONS])) {
            LaunchAnimation.PlatformDefault -> null
            LaunchAnimation.None -> ActivityOptions.makeCustomAnimation(context, 0, 0)
            is LaunchAnimation.Custom -> when (anim.kind) {
                LaunchAnimation.Kind.SLIDE_UP -> ActivityOptions.makeCustomAnimation(context, R.anim.lf_slide_up_enter, R.anim.lf_hold)
                LaunchAnimation.Kind.SLIDE_LEFT -> ActivityOptions.makeCustomAnimation(context, R.anim.lf_slide_left_enter, R.anim.lf_slide_left_exit)
                LaunchAnimation.Kind.BLINK -> ActivityOptions.makeCustomAnimation(context, R.anim.lf_blink_enter, R.anim.lf_blink_exit)
            }
            // Clip/scale transitions start from a view; without one fall back to the platform's.
            is LaunchAnimation.ScaleUp -> source?.let { v ->
                val r = sourceRect(v, anim.iconOnly)
                ActivityOptions.makeScaleUpAnimation(v, r[0], r[1], r[2], r[3])
            }
            is LaunchAnimation.ClipReveal -> source?.let { v ->
                val r = sourceRect(v, anim.iconOnly)
                ActivityOptions.makeClipRevealAnimation(v, r[0], r[1], r[2], r[3])
            }
        }
    }

    private fun sourceRect(v: View, iconOnly: Boolean): IntArray =
        LaunchAnimation.sourceRect(iconOnly, v.width, v.height, v.paddingLeft, v.paddingRight, v.paddingTop, (v as? IconView)?.iconSizePx ?: 0)
}
