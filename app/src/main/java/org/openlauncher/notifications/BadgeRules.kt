package org.openlauncher.notifications

import org.openlauncher.data.BadgeSize
import org.openlauncher.data.BadgeStyle
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The facts about one posted notification that decide whether it badges its app. Extracted from
 * StatusBarNotification + Ranking by the listener so the rules below stay pure and testable.
 */
data class NotificationFacts(
    val isGroupSummary: Boolean,
    val isOngoing: Boolean,
    val isForegroundService: Boolean,
    /** Ranking.canShowBadge(): false when the channel has setShowBadge(false) or the app's badges are off. */
    val channelShowsBadge: Boolean,
    /** Notification.number (0 when unset). */
    val number: Int,
    /** True when the notification has neither a title nor text (nothing to show). */
    val isEmpty: Boolean = false,
)

/** Badge counting rules. Counts come from StatusBarNotification data only (DESIGN.md). */
object BadgeRules {

    /**
     * Whether a notification counts toward its app's badge (and appears in the popup's section).
     * Notification.getBadgeIconType() is deliberately ignored: BADGE_ICON_NONE is the default for
     * every notification whose app never called setBadgeIconType, i.e. nearly all of them (on a
     * real phone no app badged until this was dropped). It only says which icon to show.
     */
    fun countsTowardBadge(f: NotificationFacts): Boolean =
        !f.isGroupSummary && !f.isOngoing && !f.isForegroundService &&
            f.channelShowsBadge && !f.isEmpty

    /** The amount one counted notification adds: its number when the app set one, else 1. */
    fun weight(f: NotificationFacts): Int = if (f.number > 0) f.number else 1

    /** Sum of [weight] over the notifications that count. */
    fun count(all: Iterable<NotificationFacts>): Int =
        all.filter(::countsTowardBadge).sumOf(::weight)

    /** Text for a numeric badge: the count, capped at "99+". Empty for zero or less. */
    fun label(count: Int): String = when {
        count <= 0 -> ""
        count > 99 -> "99+"
        else -> count.toString()
    }

    /**
     * Roll-up for folders and the drawer button: sums each distinct key once, so two icons of the
     * same app inside a folder don't double its count.
     */
    fun <K> rollUp(keys: Iterable<K>, countOf: (K) -> Int): Int =
        keys.distinct().sumOf { max(0, countOf(it)) }
}

/** Badge geometry relative to the icon size, per Settings → Notification badges → Size. */
object BadgeSizing {

    /** Diameter (dots) or pill height (numeric) as a fraction of the icon size. */
    fun fraction(style: BadgeStyle, size: BadgeSize): Float {
        val base = when (size) {
            BadgeSize.LARGE -> 0.36f
            BadgeSize.MEDIUM -> 0.28f
            BadgeSize.SMALL -> 0.20f
        }
        return when (style) {
            // Avatars need room to be recognisable.
            BadgeStyle.DYNAMIC -> base * 1.35f
            // Plain dots read fine smaller (Android 8 dots are about a quarter of the icon).
            BadgeStyle.DOTS -> base * 0.85f
            BadgeStyle.NUMERIC -> base
        }
    }

    /** Badge height in px for an icon of [iconSizePx]; never below 4 px. */
    fun heightPx(iconSizePx: Int, style: BadgeStyle, size: BadgeSize): Int =
        max(4, (iconSizePx * fraction(style, size)).roundToInt())

    /**
     * Width of a numeric pill: a circle for one digit, then grows by [charWidthPx] per extra
     * character so "99+" stays readable.
     */
    fun pillWidthPx(heightPx: Int, label: String, charWidthPx: Float): Int {
        if (label.length <= 1) return heightPx
        return max(heightPx, (heightPx * 0.5f + charWidthPx * label.length + heightPx * 0.25f).roundToInt())
    }

    /** Ring thickness of a dynamic badge. */
    fun ringPx(heightPx: Int): Float = max(1f, heightPx * 0.08f)
}

/** Colour helpers for badge tints. Pure ARGB maths (android.graphics.Color is stubbed in unit tests). */
object BadgeColors {

    /**
     * The icon's dominant saturated colour: pixels are bucketed by hue (greys, near-black,
     * near-white and translucent pixels ignored), the heaviest bucket wins and its pixels are
     * averaged. Returns null when the icon is essentially monochrome.
     */
    fun dominant(pixels: IntArray): Int? {
        val buckets = 24
        val weight = FloatArray(buckets)
        val r = LongArray(buckets); val g = LongArray(buckets); val b = LongArray(buckets); val n = IntArray(buckets)
        var opaque = 0
        val hsv = FloatArray(3)
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            opaque++
            rgbToHsv(p, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
            val i = ((hsv[0] / 360f) * buckets).toInt().coerceIn(0, buckets - 1)
            weight[i] += hsv[1] * hsv[2]
            r[i] += (p shr 16) and 0xFF; g[i] += (p shr 8) and 0xFF; b[i] += p and 0xFF; n[i]++
        }
        if (opaque == 0) return null
        val best = weight.indices.maxByOrNull { weight[it] } ?: return null
        // A few coloured pixels in a grey icon aren't its colour.
        if (n[best] < max(1, opaque / 20)) return null
        return (0xFF shl 24) or ((r[best] / n[best]).toInt() shl 16) or ((g[best] / n[best]).toInt() shl 8) or (b[best] / n[best]).toInt()
    }

    /** Relative luminance 0..1 (sRGB approximation), for choosing text colour on a badge. */
    fun luminance(color: Int): Float {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /** White or near-black, whichever reads better on [background]. */
    fun onColor(background: Int): Int = if (luminance(background) > 0.6f) 0xFF1D1B20.toInt() else 0xFFFFFFFF.toInt()

    fun rgbToHsv(color: Int, out: FloatArray) {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        out[0] = if (h < 0) h + 360f else h
        out[1] = if (mx == 0f) 0f else d / mx
        out[2] = mx
    }
}
