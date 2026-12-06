package org.openlauncher.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.feed.cards.Card
import org.openlauncher.feed.cards.CardConditions
import org.openlauncher.feed.cards.CardJson
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardTemplates
import org.openlauncher.feed.cards.CardType
import org.openlauncher.feed.cards.Place
import org.openlauncher.feed.cards.Schedule
import org.openlauncher.feed.cards.TimeRange

class CardJsonTest {

    @Test fun roundTripsEveryField() {
        val cards = listOf(
            CardTemplates.create(CardType.MEDIA, "media").copy(
                surfaces = setOf(CardSurface.FEED, CardSurface.DRAWER),
                conditions = CardConditions(requireMedia = true, excludedApps = setOf("b.pkg", "a.pkg")),
            ).with(Card.KEY_COMPACT, true),
            Card(
                "places_1", CardType.MAP_LOCATIONS, setOf(CardSurface.SEARCH),
                CardConditions(Schedule(setOf(1, 3, 5), listOf(TimeRange.of(22, 0, 2, 0), TimeRange(0, 0)))),
                enabled = false,
            ).withPlaces(listOf(Place("Home", "Main St 1, Springfield"), Place("Office", "60.17,24.94"))),
            CardTemplates.create(CardType.PHOTOS, "p").with(Card.KEY_TITLE, "Holiday \"pics\""),
        )
        val back = CardJson.decode(CardJson.encode(cards))!!
        assertEquals(cards.size, back.size)
        assertEquals(cards.map { it.id }, back.map { it.id })
        assertEquals(cards.map { it.surfaces }, back.map { it.surfaces })
        assertEquals(cards.map { it.conditions }, back.map { it.conditions })
        assertEquals(cards.map { it.enabled }, back.map { it.enabled })
        assertTrue(back[0].bool(Card.KEY_COMPACT, false))
        assertEquals(listOf(Place("Home", "Main St 1, Springfield"), Place("Office", "60.17,24.94")), back[1].places)
        assertEquals(10, back[2].int(Card.KEY_COUNT, 0))
        assertEquals("Holiday \"pics\"", back[2].string(Card.KEY_TITLE))
    }

    @Test fun notACardListReturnsNull() {
        assertNull(CardJson.decode(null))
        assertNull(CardJson.decode(""))
        assertNull(CardJson.decode("{oops"))
        assertNull(CardJson.decode("[1,2]"))
        assertNull(CardJson.decode("""{"version":1}"""))
    }

    @Test fun skipsMalformedUnknownAndDuplicateEntries() {
        val json = """{"version":1,"cards":[
            {"id":"a","type":"games","surfaces":["feed","moon"]},
            {"id":"b","type":"weather","surfaces":["feed"]},
            {"type":"games"},
            {"id":"a","type":"photos","surfaces":["feed"]},
            {"id":"c","type":"media","conditions":{"schedule":{"days":[1,9],"ranges":[[0,60],[5,99999],"x"]}}},
            7
        ]}"""
        val cards = CardJson.decode(json)!!
        assertEquals(listOf("a", "c"), cards.map { it.id })
        assertEquals(setOf(CardSurface.FEED), cards[0].surfaces)
        assertEquals(CardType.GAMES, cards[0].type)
        assertTrue(cards[0].enabled)
        assertEquals(Schedule(setOf(1), listOf(TimeRange(0, 60))), cards[1].conditions.schedule)
        assertEquals(emptySet<CardSurface>(), cards[1].surfaces)
    }

    @Test fun templatesFollowDesignDefaults() {
        val media = CardTemplates.create(CardType.MEDIA, "m")
        assertEquals(setOf(CardSurface.FEED), media.surfaces) // feed on, drawer off
        assertTrue(media.conditions.requireMedia)
        assertFalse(media.bool(Card.KEY_COMPACT, true))
        assertTrue(media.bool(Card.KEY_SEARCH_BUTTON, false))
        assertTrue(media.bool(Card.KEY_SHARE_BUTTON, false))
        val places = CardTemplates.create(CardType.MAP_LOCATIONS, "p")
        assertEquals(Schedule.WEEKDAYS, places.conditions.schedule!!.days)
        assertTrue(places.places.isEmpty())
        assertEquals(listOf(CardType.MEDIA), CardTemplates.defaults().map { it.type })
    }

    @Test fun addableOffersMediaOnlyOnce() {
        assertFalse(CardType.MEDIA in CardTemplates.addable(CardTemplates.defaults()))
        assertTrue(CardType.MEDIA in CardTemplates.addable(emptyList()))
        assertEquals(4, CardTemplates.addable(CardTemplates.defaults()).size)
    }

    @Test fun newIdAvoidsCollisions() {
        val first = CardTemplates.newId(CardType.GAMES, emptyList(), 100)
        val existing = listOf(Card(first, CardType.GAMES, emptySet()))
        val second = CardTemplates.newId(CardType.GAMES, existing, 100)
        assertNotEquals(first, second)
        assertTrue(second.startsWith("games_"))
    }

    @Test fun placesIgnoreBlankQueriesAndDefaultNameToQuery() {
        val c = Card("x", CardType.MAP_LOCATIONS, emptySet(), settings = mapOf(
            Card.KEY_PLACES to listOf(mapOf("name" to "", "query" to "Station"), mapOf("name" to "Nope", "query" to " "), "junk"),
        ))
        assertEquals(listOf(Place("Station", "Station")), c.places)
    }
}
