package org.openlauncher.feed.cards

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar

/**
 * The user's card list, persisted as JSON in its own SharedPreferences file [FILE] (include it in
 * full backups). Process-wide: get it with [CardRepository.get]. The launcher (feed, drawer,
 * search) and the cards settings screen share the same instance and [cards] flow.
 */
class CardRepository private constructor(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _cards = MutableStateFlow(read())
    val cards: StateFlow<List<Card>> = _cards

    // A backup restore rewrites the file underneath us.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_CARDS) {
            val now = read()
            if (now != _cards.value) _cards.value = now
        }
    }

    init {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun read(): List<Card> = CardJson.decode(sp.getString(KEY_CARDS, null)) ?: CardTemplates.defaults()

    private fun write(list: List<Card>) {
        _cards.value = list
        sp.edit().putString(KEY_CARDS, CardJson.encode(list)).apply()
    }

    fun find(id: String): Card? = _cards.value.firstOrNull { it.id == id }

    /** Creates a card from its template, appends it and returns it. */
    fun add(type: CardType): Card {
        val card = CardTemplates.create(type, CardTemplates.newId(type, _cards.value, System.currentTimeMillis()))
        write(_cards.value + card)
        return card
    }

    fun update(card: Card) {
        write(_cards.value.map { if (it.id == card.id) card else it })
    }

    fun remove(id: String) {
        write(_cards.value.filterNot { it.id == id })
    }

    fun move(id: String, delta: Int) {
        val list = _cards.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        write(list)
    }

    /** Cards to show on [surface] right now. */
    fun cardsFor(surface: CardSurface, activeMediaPackage: String?, now: Calendar = Calendar.getInstance()): List<Card> =
        CardSelector.cardsFor(_cards.value, surface, contextFor(now, activeMediaPackage))

    companion object {
        /** SharedPreferences file name; add to backup. */
        const val FILE = "openlauncher_cards"
        const val KEY_CARDS = "cards"

        @Volatile private var instance: CardRepository? = null

        fun get(context: Context): CardRepository =
            instance ?: synchronized(this) { instance ?: CardRepository(context).also { instance = it } }

        fun contextFor(now: Calendar, activeMediaPackage: String?): ConditionContext {
            // Calendar.DAY_OF_WEEK is 1 = Sunday … 7 = Saturday; cards use ISO 1 = Monday … 7 = Sunday.
            val iso = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            return ConditionContext(iso, now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), activeMediaPackage)
        }
    }
}
