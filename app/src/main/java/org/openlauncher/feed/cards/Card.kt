package org.openlauncher.feed.cards

/**
 * Card definitions (DESIGN.md → Cards). Pure Kotlin: no Android types, so selection rules and
 * persistence are unit-tested.
 *
 * A card is a rule-driven panel shown in the feed, the app drawer or search. Where it appears is
 * [Card.surfaces]; when it appears is [Card.conditions]. Type-specific options live in
 * [Card.settings] (JSON-compatible values) and are read through the typed accessors below.
 */

/** Persisted ids: never change an [id], only add constants. */
enum class CardType(val id: String) {
    MEDIA("media"),
    GAMES("games"),
    PHOTOS("photos"),
    SCREENSHOTS("screenshots"),
    MAP_LOCATIONS("map_locations");

    companion object {
        fun fromId(id: String?): CardType? = entries.firstOrNull { it.id == id }
    }
}

/** Where a card can be shown. Persisted ids. */
enum class CardSurface(val id: String) {
    FEED("feed"),
    DRAWER("drawer"),
    SEARCH("search");

    companion object {
        fun fromId(id: String?): CardSurface? = entries.firstOrNull { it.id == id }
    }
}

/** A favourite place of a Map locations card. [query] is an address or "lat,lng". */
data class Place(val name: String, val query: String)

data class Card(
    val id: String,
    val type: CardType,
    val surfaces: Set<CardSurface>,
    val conditions: CardConditions = CardConditions(),
    val settings: Map<String, Any?> = emptyMap(),
    val enabled: Boolean = true,
) {
    fun bool(key: String, default: Boolean): Boolean = settings[key] as? Boolean ?: default
    fun int(key: String, default: Int): Int = (settings[key] as? Number)?.toInt() ?: default
    fun string(key: String): String? = settings[key] as? String

    fun with(key: String, value: Any?): Card = copy(settings = settings + (key to value))

    /** Map locations: the user's places, in order. */
    val places: List<Place>
        get() = (settings[KEY_PLACES] as? List<*>).orEmpty().mapNotNull { p ->
            val m = p as? Map<*, *> ?: return@mapNotNull null
            val q = (m["query"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Place((m["name"] as? String).orEmpty().ifBlank { q }, q)
        }

    fun withPlaces(places: List<Place>): Card =
        with(KEY_PLACES, places.map { linkedMapOf<String, Any?>("name" to it.name, "query" to it.query) })

    companion object {
        // Media controls
        const val KEY_COMPACT = "compact"
        const val KEY_SEARCH_BUTTON = "search_button"
        const val KEY_SHARE_BUTTON = "share_button"
        // Photos / Screenshots
        const val KEY_COUNT = "count"
        // Map locations
        const val KEY_PLACES = "places"
        /** Optional user title; the type's name is used when absent. */
        const val KEY_TITLE = "title"

        const val DEFAULT_IMAGE_COUNT = 10
    }
}
