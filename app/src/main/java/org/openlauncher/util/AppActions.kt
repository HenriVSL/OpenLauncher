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
import org.openlauncher.app
import org.openlauncher.model.AppKey

/** Starting apps and the standard per-app system screens. All launches go through here. */
object AppActions {

    /** Launches the app, animating from [source] when given, and records the launch for ranking. */
    fun launch(context: Context, key: AppKey, source: View? = null): Boolean {
        val la = context.getSystemService(LauncherApps::class.java)
        val user = context.app.apps.userFor(key.userSerial) ?: return false
        return try {
            la.startMainActivity(key.component, user, source?.let { boundsOf(it) }, source?.let { optionsFrom(it) })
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
        context.startActivity(intent, source?.let { optionsFrom(it) })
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

    private fun optionsFrom(v: View) =
        ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height).toBundle()
}
