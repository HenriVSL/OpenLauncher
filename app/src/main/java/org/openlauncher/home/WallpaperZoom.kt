package org.openlauncher.home

import android.animation.ValueAnimator
import android.app.WallpaperManager
import android.os.Build
import android.os.IBinder
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.lang.reflect.Method

/**
 * Wallpaper zoom effects (Home → Advanced): zooms the system wallpaper out while the drawer, edit
 * mode or an app launch is in front, via `WallpaperManager.setWallpaperZoomOut(IBinder, float)`.
 * That method is hidden; where the platform blocks it for this app the effect is silently off.
 *
 * Several sources can ask for zoom at once (drawer progress, edit mode, launch); the strongest
 * wins. [enabled] off resets the wallpaper to no zoom.
 */
class WallpaperZoom(private val view: View) {

    var enabled = true
        set(value) { field = value; if (!value) { anim?.cancel(); applyNow(0f) } else update(false) }
    var animationsEnabled = true

    private val sources = HashMap<String, Float>()
    private var current = 0f
    private var anim: ValueAnimator? = null
    private var animTarget = 0f

    /** Sets one source's zoom (0 = none, 1 = fully zoomed out) and moves towards the strongest. */
    fun set(source: String, zoom: Float, animate: Boolean = true) {
        val z = zoom.coerceIn(0f, 1f)
        if ((sources[source] ?: 0f) == z) return
        if (z == 0f) sources.remove(source) else sources[source] = z
        update(animate)
    }

    private val target: Float get() = if (enabled) sources.values.maxOrNull() ?: 0f else 0f

    private fun update(animate: Boolean) {
        val t = target
        if (anim?.isRunning == true && animTarget == t && animate) return
        anim?.cancel()
        if (!animate || !animationsEnabled || view.windowToken == null) { applyNow(t); return }
        if (t == current) return
        animTarget = t
        anim = ValueAnimator.ofFloat(current, t).apply {
            duration = 280
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyNow(it.animatedValue as Float) }
            start()
        }
    }

    /** Re-sends the current zoom (the wallpaper forgets it when the window is re-attached). */
    fun refresh() = applyNow(target.also { anim?.cancel() })

    private fun applyNow(z: Float) {
        current = z
        val token = view.windowToken ?: return
        val m = method ?: return
        runCatching { m.invoke(WallpaperManager.getInstance(view.context), token, z) }
            .onFailure { if (it is NoSuchMethodException || it is SecurityException) blocked = true }
    }

    companion object {
        @Volatile private var blocked = false
        private val methodLazy: Method? by lazy {
            if (Build.VERSION.SDK_INT < 30) null
            else runCatching {
                WallpaperManager::class.java.getMethod("setWallpaperZoomOut", IBinder::class.java, Float::class.javaPrimitiveType)
            }.getOrNull()
        }
        private val method: Method? get() = if (blocked) null else methodLazy

        /**
         * Whether the platform lets this app zoom the wallpaper. The call is a hidden API; from
         * Android 11 on it is blocked for third-party apps targeting recent SDKs, so the setting
         * can only say it is unavailable there.
         */
        val supported: Boolean get() = method != null
    }
}
