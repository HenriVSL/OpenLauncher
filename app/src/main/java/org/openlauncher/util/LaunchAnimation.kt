package org.openlauncher.util

import org.openlauncher.data.AppAnimation

/**
 * How an app opens from a launcher view (Look & feel → App animation), independent of
 * ActivityOptions so the mapping can be unit-tested. [AppActions] turns it into options.
 */
sealed class LaunchAnimation {
    /** No custom options: the platform's own app-open transition. */
    data object PlatformDefault : LaunchAnimation()

    /** Explicitly no transition (Disable animations). */
    data object None : LaunchAnimation()

    /** Window grows out of the source; [iconOnly] starts from the icon rather than the whole cell. */
    data class ScaleUp(val iconOnly: Boolean) : LaunchAnimation()

    /** Window is revealed by an expanding clip from the source; [iconOnly] as for [ScaleUp]. */
    data class ClipReveal(val iconOnly: Boolean) : LaunchAnimation()

    /** Window animations from res/anim (lf_*). */
    data class Custom(val kind: Kind) : LaunchAnimation()

    enum class Kind { SLIDE_UP, SLIDE_LEFT, BLINK }

    companion object {
        fun of(option: AppAnimation, animationsDisabled: Boolean): LaunchAnimation {
            if (animationsDisabled) return None
            return when (option) {
                AppAnimation.SYSTEM -> PlatformDefault
                AppAnimation.ADAPTIVE_ICON -> ScaleUp(iconOnly = true)
                AppAnimation.ZOOM -> ScaleUp(iconOnly = false)
                AppAnimation.CIRCLE -> ClipReveal(iconOnly = true)
                AppAnimation.REVEAL -> ClipReveal(iconOnly = false)
                AppAnimation.SLIDE_UP -> Custom(Kind.SLIDE_UP)
                AppAnimation.SLIDE_LEFT -> Custom(Kind.SLIDE_LEFT)
                AppAnimation.BLINK -> Custom(Kind.BLINK)
            }
        }

        /**
         * Rect (left, top, width, height) inside a source view of [viewWidth] to start from: for
         * icon-only animations the icon square of [iconSize] centred horizontally below
         * [paddingTop] (how IconView draws it), else the whole view. [iconSize] <= 0 = unknown.
         */
        fun sourceRect(iconOnly: Boolean, viewWidth: Int, viewHeight: Int, paddingLeft: Int, paddingRight: Int, paddingTop: Int, iconSize: Int): IntArray {
            if (!iconOnly || iconSize <= 0) return intArrayOf(0, 0, viewWidth, viewHeight)
            val s = minOf(iconSize, viewWidth, viewHeight)
            val left = paddingLeft + (viewWidth - paddingLeft - paddingRight - s) / 2
            return intArrayOf(left.coerceAtLeast(0), paddingTop.coerceIn(0, (viewHeight - s).coerceAtLeast(0)), s, s)
        }
    }
}
