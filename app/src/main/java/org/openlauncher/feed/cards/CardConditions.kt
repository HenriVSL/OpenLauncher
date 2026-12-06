package org.openlauncher.feed.cards

/**
 * Deterministic card triggers (DESIGN.md → Cards): a schedule, media playing and per-app
 * exclusions. No learned suggestions.
 */

/**
 * A time-of-day range in minutes after midnight, [start] inclusive, [end] exclusive.
 * `start > end` crosses midnight (22:00–02:00). `start == end` means the whole day.
 */
data class TimeRange(val start: Int, val end: Int) {
    init {
        require(start in 0 until MINUTES_PER_DAY && end in 0 until MINUTES_PER_DAY) { "minutes out of range: $start-$end" }
    }

    val crossesMidnight: Boolean get() = start > end
    val isAllDay: Boolean get() = start == end

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
        fun of(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) =
            TimeRange(startHour * 60 + startMinute, endHour * 60 + endMinute)
    }
}

/**
 * Days are ISO day numbers, 1 = Monday … 7 = Sunday. A range that crosses midnight belongs to the
 * day it starts on: "Fri 22:00–02:00" matches Friday 23:30 and Saturday 01:00, but not Friday
 * 01:00. No ranges means all day on the listed days.
 */
data class Schedule(val days: Set<Int> = ALL_DAYS, val ranges: List<TimeRange> = emptyList()) {

    fun matches(day: Int, minuteOfDay: Int): Boolean {
        if (ranges.isEmpty()) return day in days
        return ranges.any { r ->
            when {
                r.isAllDay -> day in days
                !r.crossesMidnight -> day in days && minuteOfDay >= r.start && minuteOfDay < r.end
                else -> (day in days && minuteOfDay >= r.start) || (previousDay(day) in days && minuteOfDay < r.end)
            }
        }
    }

    companion object {
        val ALL_DAYS: Set<Int> = (1..7).toSet()
        val WEEKDAYS: Set<Int> = (1..5).toSet()
        fun previousDay(day: Int) = if (day <= 1) 7 else day - 1
    }
}

/** The moment a card is evaluated for. [activeMediaPackage] is null when no media is playing. */
data class ConditionContext(
    val dayOfWeek: Int,
    val minuteOfDay: Int,
    val activeMediaPackage: String? = null,
)

data class CardConditions(
    /** Null: any time. */
    val schedule: Schedule? = null,
    /** Show only while media plays (from an app not in [excludedApps]). */
    val requireMedia: Boolean = false,
    /** Package names. Media from these apps does not count; list cards leave these apps out. */
    val excludedApps: Set<String> = emptySet(),
) {
    fun matches(ctx: ConditionContext): Boolean {
        if (schedule != null && !schedule.matches(ctx.dayOfWeek, ctx.minuteOfDay)) return false
        if (requireMedia && !mediaCounts(ctx.activeMediaPackage)) return false
        return true
    }

    fun mediaCounts(pkg: String?): Boolean = pkg != null && pkg !in excludedApps

    fun allowsApp(pkg: String): Boolean = pkg !in excludedApps
}

/** Selection of the cards to show on a surface, in the user's order. */
object CardSelector {
    fun cardsFor(cards: List<Card>, surface: CardSurface, ctx: ConditionContext): List<Card> =
        cards.filter { it.enabled && surface in it.surfaces && it.conditions.matches(ctx) }
}
