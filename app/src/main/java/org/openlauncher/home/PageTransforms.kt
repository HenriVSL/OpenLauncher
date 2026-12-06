package org.openlauncher.home

import org.openlauncher.data.PageTransition
import kotlin.math.abs

/**
 * View properties for one page during a swipe. [translationX] is the extra shift on top of the
 * page's normal slide position; pivots and clips are fractions of the page size.
 */
data class PageTransform(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val rotation: Float = 0f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val alpha: Float = 1f,
    val pivotX: Float = 0.5f,
    val pivotY: Float = 0.5f,
    /** Visible horizontal range as fractions of the width, for wipe-style effects. */
    val clipLeft: Float = 0f,
    val clipRight: Float = 1f,
)

/**
 * Page transition effects. Each maps a page's offset from the centre of the screen
 * (-1 = one page to the left, 0 = centred, +1 = one page to the right) to a [PageTransform].
 * Adding an effect means adding one branch here.
 */
object PageTransforms {

    fun of(effect: PageTransition, offset: Float, width: Float, height: Float): PageTransform {
        val o = offset.coerceIn(-1f, 1f)
        val a = abs(o)
        // Shift that cancels the page's slide, keeping it in place on screen.
        val stay = -o * width
        return when (effect) {
            PageTransition.NONE, PageTransition.SIMPLE -> PageTransform()
            PageTransition.CUBE -> PageTransform(
                rotationY = 90f * o, pivotX = if (o < 0) 1f else 0f,
            )
            PageTransition.CARD_STACK ->
                if (o <= 0f) PageTransform()
                else PageTransform(translationX = stay, scaleX = 1f - 0.2f * a, scaleY = 1f - 0.2f * a, alpha = 1f - a)
            PageTransition.TABLET -> PageTransform(rotationY = -35f * o)
            PageTransition.REVOLVING_DOOR -> PageTransform(
                rotationY = -90f * o, pivotX = if (o < 0) 0f else 1f,
            )
            PageTransition.FLIP -> PageTransform(
                translationX = stay, rotationY = 180f * o, alpha = if (a > 0.5f) 0f else 1f,
            )
            PageTransition.FLIP_VERTICAL -> PageTransform(
                translationX = stay, rotationX = -180f * o, alpha = if (a > 0.5f) 0f else 1f,
            )
            PageTransition.IN_AND_OUT -> PageTransform(scaleX = 1f - a, scaleY = 1f - a)
            PageTransition.ACCORDION -> PageTransform(
                scaleX = 1f - a, pivotX = if (o < 0) 1f else 0f,
            )
            PageTransition.GLASS -> PageTransform(translationX = stay, alpha = 1f - a)
            PageTransition.WIPE ->
                if (o <= 0f) PageTransform(translationX = stay, clipRight = 1f - a)
                else PageTransform(translationX = stay, alpha = if (a >= 1f) 0f else 1f)
            PageTransition.ZOOM_FADE -> PageTransform(
                translationX = stay * 0.5f, scaleX = 1f - 0.4f * a, scaleY = 1f - 0.4f * a, alpha = 1f - a,
            )
            PageTransition.THROW -> PageTransform(
                rotation = 30f * o, translationY = a * height * 0.15f, pivotY = 1f,
                alpha = 1f - a * 0.5f,
            )
        }
    }

    /** Whether the effect needs the outgoing page drawn on top of the incoming one. */
    fun leavingOnTop(effect: PageTransition) =
        effect == PageTransition.CARD_STACK || effect == PageTransition.WIPE
}
