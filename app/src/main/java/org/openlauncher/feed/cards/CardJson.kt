package org.openlauncher.feed.cards

import org.openlauncher.settings.backup.Json

/**
 * Card list <-> JSON (stored in SharedPreferences file [CardRepository.FILE]). Uses the
 * dependency-free [Json] so it runs in local unit tests. Unknown card types and malformed entries
 * are skipped rather than failing the whole list.
 */
object CardJson {
    const val VERSION = 1

    fun encode(cards: List<Card>): String = Json.stringify(
        linkedMapOf<String, Any?>("version" to VERSION, "cards" to cards.map { toMap(it) }),
        pretty = false,
    )

    /** Returns null when [text] is not a card list at all (callers then fall back to defaults). */
    fun decode(text: String?): List<Card>? {
        if (text.isNullOrBlank()) return null
        val root = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val list = root["cards"] as? List<*> ?: return null
        val seen = HashSet<String>()
        return list.mapNotNull { (it as? Map<*, *>)?.let(::fromMap) }.filter { seen.add(it.id) }
    }

    fun toMap(c: Card): Map<String, Any?> = linkedMapOf(
        "id" to c.id,
        "type" to c.type.id,
        "enabled" to c.enabled,
        "surfaces" to CardSurface.entries.filter { it in c.surfaces }.map { it.id },
        "conditions" to conditionsToMap(c.conditions),
        "settings" to LinkedHashMap(c.settings),
    )

    fun fromMap(m: Map<*, *>): Card? {
        val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val type = CardType.fromId(m["type"] as? String) ?: return null
        val surfaces = (m["surfaces"] as? List<*>).orEmpty().mapNotNull { CardSurface.fromId(it as? String) }.toSet()
        val settings = (m["settings"] as? Map<*, *>).orEmpty()
            .entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }.toMap(LinkedHashMap())
        return Card(
            id = id,
            type = type,
            surfaces = surfaces,
            conditions = (m["conditions"] as? Map<*, *>)?.let(::conditionsFromMap) ?: CardConditions(),
            settings = settings,
            enabled = m["enabled"] as? Boolean ?: true,
        )
    }

    private fun conditionsToMap(c: CardConditions): Map<String, Any?> = linkedMapOf(
        "schedule" to c.schedule?.let { s ->
            linkedMapOf(
                "days" to s.days.sorted(),
                "ranges" to s.ranges.map { listOf(it.start, it.end) },
            )
        },
        "requireMedia" to c.requireMedia,
        "excludedApps" to c.excludedApps.sorted(),
    )

    private fun conditionsFromMap(m: Map<*, *>): CardConditions {
        val schedule = (m["schedule"] as? Map<*, *>)?.let { s ->
            val days = (s["days"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.filter { it in 1..7 }.toSet()
            val ranges = (s["ranges"] as? List<*>).orEmpty().mapNotNull { r ->
                val pair = r as? List<*> ?: return@mapNotNull null
                val a = (pair.getOrNull(0) as? Number)?.toInt() ?: return@mapNotNull null
                val b = (pair.getOrNull(1) as? Number)?.toInt() ?: return@mapNotNull null
                runCatching { TimeRange(a, b) }.getOrNull()
            }
            Schedule(days, ranges)
        }
        return CardConditions(
            schedule = schedule,
            requireMedia = m["requireMedia"] as? Boolean ?: false,
            excludedApps = (m["excludedApps"] as? List<*>).orEmpty().mapNotNull { it as? String }.toSet(),
        )
    }
}

/** "Add card" templates and the defaults of a fresh install. */
object CardTemplates {

    /** Offered by the + button. Media controls only while no media card exists. */
    fun addable(existing: List<Card>): List<CardType> = buildList {
        if (existing.none { it.type == CardType.MEDIA }) add(CardType.MEDIA)
        add(CardType.GAMES)
        add(CardType.PHOTOS)
        add(CardType.SCREENSHOTS)
        add(CardType.MAP_LOCATIONS)
    }

    fun create(type: CardType, id: String): Card = when (type) {
        // Show in feed when media plays (on), show in drawer when media plays (off).
        CardType.MEDIA -> Card(
            id, type, setOf(CardSurface.FEED),
            CardConditions(requireMedia = true),
            linkedMapOf(Card.KEY_COMPACT to false, Card.KEY_SEARCH_BUTTON to true, Card.KEY_SHARE_BUTTON to true),
        )
        CardType.GAMES -> Card(id, type, setOf(CardSurface.FEED))
        CardType.PHOTOS, CardType.SCREENSHOTS ->
            Card(id, type, setOf(CardSurface.FEED), settings = linkedMapOf(Card.KEY_COUNT to Card.DEFAULT_IMAGE_COUNT))
        // Places are for the commute by default; the user edits the schedule on the gear page.
        CardType.MAP_LOCATIONS -> Card(
            id, type, setOf(CardSurface.FEED),
            CardConditions(schedule = Schedule(Schedule.WEEKDAYS, listOf(TimeRange.of(7, 0, 9, 30), TimeRange.of(16, 0, 19, 0)))),
            linkedMapOf(Card.KEY_PLACES to emptyList<Any?>()),
        )
    }

    fun defaults(): List<Card> = listOf(create(CardType.MEDIA, "media"))

    /** A short id not used by [existing]; [seed] (time-based in production) keeps it deterministic in tests. */
    fun newId(type: CardType, existing: Collection<Card>, seed: Long): String {
        val ids = existing.mapTo(HashSet()) { it.id }
        var n = seed
        while (true) {
            val id = "${type.id}_${java.lang.Long.toString(n and Long.MAX_VALUE, 36)}"
            if (id !in ids) return id
            n++
        }
    }
}
