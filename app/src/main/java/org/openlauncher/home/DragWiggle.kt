package org.openlauncher.home

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.IconShape
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.icons.IconShapes
import org.openlauncher.icons.IconsExtraPrefs
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.ui.IconView
import kotlin.math.PI
import kotlin.math.sin

/**
 * Look & feel → Adaptive icon animations: while an app icon is dragged, its adaptive icon's
 * foreground layer sways over the (still) background inside the icon shape. Icons whose layers
 * aren't available (legacy icons, icon packs, custom icons, shortcuts) wobble as a whole instead.
 *
 * The drag visual is a bitmap snapshot of the source view, so the moving icon is drawn as an
 * overlay over the snapshot's icon area, using [org.openlauncher.icons.IconRenderer]'s geometry.
 */
class DragWiggle private constructor(private val dragView: ImageView) {
    private var animator: ValueAnimator? = null
    private var overlay: LayerWiggleDrawable? = null
    private var load: Job? = null
    private var stopped = false

    /** Ends the animation and leaves the drag view exactly as it was created. */
    fun stop() {
        stopped = true
        load?.cancel()
        animator?.cancel()
        animator = null
        overlay?.let { dragView.overlay.remove(it) }
        overlay = null
        dragView.rotation = 0f
    }

    private fun startLayers(adaptive: AdaptiveIconDrawable, iconLeft: Int, iconTop: Int, iconSize: Int, shape: IconShape, radiusPct: Int) {
        val d = LayerWiggleDrawable(adaptive, shape, radiusPct)
        d.setBounds(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        dragView.overlay.add(d)
        overlay = d
        animator = loop { phase -> d.phase = phase; d.invalidateSelf() }
    }

    private fun startWobble() {
        animator = loop { phase -> dragView.rotation = WOBBLE_DEGREES * sin(phase) }
    }

    /** Repeats forever, reporting the phase in radians (one full turn per [PERIOD_MS]). */
    private fun loop(onPhase: (Float) -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = PERIOD_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { onPhase(it.animatedValue as Float) }
            start()
        }

    /** Background clipped to the icon shape with the foreground layer swaying on top of it. */
    private class LayerWiggleDrawable(
        private val icon: AdaptiveIconDrawable,
        private val shape: IconShape,
        private val radiusPct: Int,
    ) : Drawable() {
        var phase = 0f
        private var path: Path? = null
        private var pathSide = -1

        override fun draw(canvas: Canvas) {
            val b = bounds
            val side = b.width()
            if (side <= 0) return
            // Same insets as IconRenderer: 4% padding, layers extend a quarter beyond the shape.
            val inset = (side * 0.04f).toInt()
            val c = side - 2 * inset
            if (pathSide != side) {
                path = IconShapes.path(if (shape == IconShape.ADAPTIVE) IconShape.ROUND else shape, c.toFloat(), radiusPct)
                pathSide = side
            }
            val e = c / 4
            canvas.save()
            canvas.translate((b.left + inset).toFloat(), (b.top + inset).toFloat())
            canvas.clipPath(path!!)
            icon.background?.let { it.setBounds(-e, -e, c + e, c + e); it.draw(canvas) }
            icon.foreground?.let {
                canvas.translate(c * SWAY * sin(phase), c * SWAY * 0.5f * sin(2 * phase))
                canvas.rotate(LAYER_DEGREES * sin(phase + (PI / 2).toFloat()), c / 2f, c / 2f)
                it.setBounds(-e, -e, c + e, c + e)
                it.draw(canvas)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val PERIOD_MS = 700L
        private const val WOBBLE_DEGREES = 4f
        private const val LAYER_DEGREES = 6f
        /** Foreground sideways sway, as a fraction of the shape's side. */
        private const val SWAY = 0.035f

        /**
         * Starts the wiggle for an icon drag, or returns null when there's nothing to animate
         * (setting off, animations disabled, widgets, folders...).
         */
        fun start(launcher: Launcher, payload: DragPayload, source: View, dragView: ImageView, iconSized: Boolean): DragWiggle? {
            val prefs = launcher.app.prefs
            if (!iconSized || !prefs[Prefs.ICON_ADAPTIVE_ANIM] || prefs[Prefs.LF_DISABLE_ANIMATIONS]) return null
            val app: AppKey?
            val customIcon: Boolean
            when (payload) {
                is DragPayload.App -> { app = payload.app.key; customIcon = launcher.app.icons.overrides.icon(app) != null }
                is DragPayload.Existing -> when (payload.item.type) {
                    ItemType.APP -> { app = payload.item.appKey; customIcon = payload.item.customIcon != null }
                    ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT -> { app = null; customIcon = true }
                    else -> return null
                }
                is DragPayload.Shortcut -> { app = null; customIcon = true }
                else -> return null
            }
            val w = DragWiggle(dragView)
            val iv = source as? IconView
            // The overlay must line up with the snapshot's icon and cover nothing else on it.
            if (app == null || iv == null || customIcon || iv.badge != null || iv.width <= 0 || iv.iconSizePx <= 0 ||
                prefs[Prefs.ICON_PACK].isNotEmpty() || prefs[Prefs.ICON_LEGACY_71] ||
                app.userSerial != launcher.app.apps.serialFor(Process.myUserHandle())
            ) {
                w.startWobble()
                return w
            }
            val size = iv.iconSizePx
            val left = iv.paddingLeft + (iv.width - iv.paddingLeft - iv.paddingRight - size) / 2
            val top = iv.paddingTop
            val shape = prefs[Prefs.ICON_SHAPE]
            val radius = prefs[IconsExtraPrefs.CUSTOM_RADIUS]
            // Loading the raw icon means a LauncherApps lookup and resource decode: off the main thread.
            w.load = CoroutineScope(Dispatchers.Main.immediate).launch {
                val raw = withContext(Dispatchers.IO) { launcher.app.icons.rawIcon(app) }
                if (w.stopped) return@launch
                if (raw is AdaptiveIconDrawable) w.startLayers(raw, left, top, size, shape, radius) else w.startWobble()
            }
            return w
        }
    }
}
