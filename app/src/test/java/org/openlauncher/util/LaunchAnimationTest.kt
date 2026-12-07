package org.openlauncher.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.openlauncher.data.AppAnimation

class LaunchAnimationTest {

    @Test
    fun everyOptionMapsToItsAnimation() {
        val expected = mapOf(
            AppAnimation.SYSTEM to LaunchAnimation.PlatformDefault,
            AppAnimation.ADAPTIVE_ICON to LaunchAnimation.ScaleUp(iconOnly = true),
            AppAnimation.ZOOM to LaunchAnimation.ScaleUp(iconOnly = false),
            AppAnimation.CIRCLE to LaunchAnimation.ClipReveal(iconOnly = true),
            AppAnimation.REVEAL to LaunchAnimation.ClipReveal(iconOnly = false),
            AppAnimation.SLIDE_UP to LaunchAnimation.Custom(LaunchAnimation.Kind.SLIDE_UP),
            AppAnimation.SLIDE_LEFT to LaunchAnimation.Custom(LaunchAnimation.Kind.SLIDE_LEFT),
            AppAnimation.BLINK to LaunchAnimation.Custom(LaunchAnimation.Kind.BLINK),
        )
        assertEquals(AppAnimation.entries.toSet(), expected.keys)
        for ((option, anim) in expected) assertEquals(option.name, anim, LaunchAnimation.of(option, animationsDisabled = false))
    }

    @Test
    fun disableAnimationsWinsOverEveryOption() {
        for (option in AppAnimation.entries) assertEquals(LaunchAnimation.None, LaunchAnimation.of(option, animationsDisabled = true))
    }

    @Test
    fun wholeViewRectIgnoresTheIcon() {
        assertArrayEquals(intArrayOf(0, 0, 100, 140), LaunchAnimation.sourceRect(false, 100, 140, 4, 4, 10, 48))
    }

    @Test
    fun iconRectIsCentredBelowTheTopPadding() {
        // 100 wide, 4 px side padding: (92 - 48) / 2 + 4 = 26.
        assertArrayEquals(intArrayOf(26, 10, 48, 48), LaunchAnimation.sourceRect(true, 100, 140, 4, 4, 10, 48))
    }

    @Test
    fun unknownIconSizeFallsBackToTheWholeView() {
        assertArrayEquals(intArrayOf(0, 0, 60, 60), LaunchAnimation.sourceRect(true, 60, 60, 0, 0, 0, 0))
    }

    @Test
    fun iconRectNeverExceedsTheView() {
        val r = LaunchAnimation.sourceRect(true, 40, 30, 0, 0, 8, 64)
        assertArrayEquals(intArrayOf(5, 0, 30, 30), r)
    }
}
