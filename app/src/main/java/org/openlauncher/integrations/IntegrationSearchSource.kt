package org.openlauncher.integrations

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.text.format.DateUtils
import android.view.View
import androidx.core.content.ContextCompat
import org.openlauncher.R
import org.openlauncher.util.AppActions

/** One integration hit for the search window's "Integrations" section. */
data class IntegrationResult(
    /** Stable key (for diffing and recent-result bookkeeping). */
    val key: String,
    val kind: Kind,
    val title: String,
    val subtitle: String?,
    val icon: Drawable?,
    val intent: Intent,
    /** Higher is better; the section is already sorted. */
    val score: Int,
) {
    enum class Kind { CALENDAR, SESAME }

    fun launch(context: Context, source: View? = null): Boolean = AppActions.startIntent(context, Intent(intent), source)
}

/**
 * Search API over the connected integrations (Calendar, Sesame shortcuts). App-published
 * ShortcutManager shortcuts are already searched by the search package (ShortcutSource) and are
 * not repeated here.
 *
 * ```
 * val hits = withContext(Dispatchers.IO) { IntegrationSearchSource.get(ctx).query(text) }
 * // show under getString(IntegrationSearchSource.SECTION_TITLE), click → hit.launch(ctx, view)
 * ```
 */
class IntegrationSearchSource private constructor(context: Context) {
    private val ctx = context.applicationContext
    private val calendar = CalendarIntegration.get(ctx)
    private val sesame = SesameIntegration.get(ctx)

    /** True when at least one integration is connected (skip the section otherwise). */
    val hasConnected: Boolean get() = calendar.isConnected || sesame.isEnabled

    /** Blocking (content providers): call from a background dispatcher. */
    fun query(query: String, limit: Int = 6): List<IntegrationResult> {
        val q = query.trim()
        if (q.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<IntegrationResult>()
        val now = System.currentTimeMillis()
        for ((e, score) in calendar.search(q, limit, now)) {
            out += IntegrationResult(
                key = "calendar:${e.eventId}:${e.begin}",
                kind = IntegrationResult.Kind.CALENDAR,
                title = e.title,
                subtitle = listOfNotNull(timeText(e), e.location).joinToString(" · "),
                icon = eventIcon(e.color),
                intent = calendar.intentFor(e),
                score = score,
            )
        }
        if (out.size < limit) {
            val sesameIcon = runCatching { ctx.packageManager.getApplicationIcon(SesameIntegration.PACKAGE) }.getOrNull()
            for (s in sesame.query(q, limit - out.size)) {
                out += IntegrationResult(
                    key = "sesame:${s.intent.toUri(0)}",
                    kind = IntegrationResult.Kind.SESAME,
                    title = s.title,
                    subtitle = s.subtitle,
                    icon = sesameIcon ?: ContextCompat.getDrawable(ctx, R.drawable.integrations_ic_link),
                    intent = s.intent,
                    score = IntegrationMatcher.score(q, s.title),
                )
            }
        }
        return out.sortedByDescending { it.score }.take(limit)
    }

    /**
     * Sesame shortcuts of app [packageName] for its long-press popup, launched like search hits
     * ([IntegrationResult.launch]). Empty unless the Sesame integration is enabled. Blocking but
     * short (one cached provider query).
     */
    fun forApp(packageName: String, limit: Int): List<IntegrationResult> {
        if (!sesame.isEnabled) return emptyList()
        val hits = sesame.forPackage(packageName, limit)
        if (hits.isEmpty()) return emptyList()
        val icon = runCatching { ctx.packageManager.getApplicationIcon(SesameIntegration.PACKAGE) }.getOrNull()
        return hits.map { s ->
            IntegrationResult(
                key = "sesame:${s.intent.toUri(0)}",
                kind = IntegrationResult.Kind.SESAME,
                title = s.title,
                subtitle = s.subtitle,
                icon = icon?.constantState?.newDrawable()?.mutate() ?: ContextCompat.getDrawable(ctx, R.drawable.integrations_ic_link),
                intent = s.intent,
                score = 0,
            )
        }
    }

    private fun timeText(e: CalendarEvent): String {
        var flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
        if (!e.allDay) flags = flags or DateUtils.FORMAT_SHOW_TIME
        // All-day instances are stored in UTC.
        return if (e.allDay) DateUtils.formatDateRange(ctx, java.util.Formatter(), e.begin, e.end - 1, flags, "UTC").toString()
        else DateUtils.formatDateRange(ctx, e.begin, e.end, flags)
    }

    private fun eventIcon(color: Int): Drawable? =
        ContextCompat.getDrawable(ctx, R.drawable.integrations_ic_event)?.mutate()?.apply {
            setTintList(ColorStateList.valueOf(if (color != 0) color or 0xFF000000.toInt() else 0xFF5F6368.toInt()))
        }

    companion object {
        /** Title of the search window section. */
        val SECTION_TITLE = R.string.integrations_search_section

        @Volatile private var instance: IntegrationSearchSource? = null
        fun get(context: Context): IntegrationSearchSource =
            instance ?: synchronized(this) { instance ?: IntegrationSearchSource(context).also { instance = it } }
    }
}
