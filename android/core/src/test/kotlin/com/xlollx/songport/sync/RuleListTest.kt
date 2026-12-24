package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.RuleList.Missing
import com.xlollx.songport.sync.RuleList.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules alone: what passes, what does not, and what could not be judged. */
class RuleListTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_800_000_000_000L
    private fun t(id: String, title: String = "Title $id", artist: String = "Artist $id", year: Int = 0, genre: String = "", added: Long = 0, explicit: Boolean? = null, isrc: String? = null) =
        Track(id = id, title = title, artists = listOf(artist).filter { it.isNotEmpty() }, year = year, genre = genre, addedAt = added, explicit = explicit, isrc = isrc, durationMs = 200_000)
    private val rules = RuleList(id = "r", name = "R", from = listOf(RuleInput("a", "1")))
    private fun RuleList.ids(vararg lists: List<Track>, minus: List<Track> = emptyList()) = of(lists.toList(), listOf(minus), now).tracks.map { it.id }
    private fun RuleList.open(vararg lists: List<Track>) = of(lists.toList(), emptyList(), now).unjudged.associate { it.track.id to it.missing }

    @Test fun listsTogetherLessOthersEachSongOnce() {
        val a = listOf(t("a1"), t("a2"), t("a3"))
        val b = listOf(t("b1"), t("b2", title = "Title a2", artist = "Artist a2"))
        assertEquals(listOf("a1", "a2", "a3", "b1"), rules.ids(a, b))
        assertEquals(listOf("a2", "a3", "b1"), rules.ids(a, b, minus = listOf(t("z", title = "Title a1", artist = "Artist a1"))))
        assertEquals(listOf("a2"), rules.copy(inAll = true).ids(a, b))
        assertEquals("a live take is another song", listOf("a1"), rules.ids(listOf(t("a1")), minus = listOf(t("z", title = "Title a1 (Live)", artist = "Artist a1"))))
    }

    @Test fun oneCopyKnowsWhatTheOtherLacks() {
        val r = rules.copy(yearFrom = 1990, yearTo = 1999).of(listOf(listOf(t("a", "S", "B")), listOf(t("b", "S", "B", year = 1994, genre = "Rock", added = 5))), emptyList(), now)
        assertEquals(listOf("a"), r.tracks.map { it.id })
        assertEquals(1994, r.tracks.single().year)
        assertEquals("Rock", r.tracks.single().genre)
        assertTrue(r.unjudged.isEmpty())
    }

    @Test fun decadesArtistsGenresAndWords() {
        val songs = listOf(
            t("1", year = 1989, artist = "Queen", genre = "Rock"), t("2", year = 1990, artist = "Air", genre = "Alternative Rock"),
            t("3", year = 1999, artist = "Airbourne", genre = "Rocksteady"), t("4", year = 2000, artist = "Queen", genre = "Pop/Rock"),
        )
        assertEquals(listOf("2", "3"), rules.copy(yearFrom = 1990, yearTo = 1999).ids(songs))
        assertEquals(listOf("1", "2"), rules.copy(yearTo = 1990).ids(songs))
        assertEquals(listOf("1", "4"), rules.copy(artists = listOf("queen")).ids(songs))
        assertEquals(listOf("2"), rules.copy(artists = listOf("AIR")).ids(songs))
        assertEquals(listOf("2", "3"), rules.copy(notArtists = listOf("Queen")).ids(songs))
        assertEquals(listOf("1", "2", "4"), rules.copy(genres = listOf("rock")).ids(songs))
        assertEquals(listOf("4"), rules.copy(genres = listOf("Pop", "Jazz")).ids(songs))
    }

    @Test fun whatIsNotKnownIsNamedAndNeverGuessed() {
        val songs = listOf(t("known", year = 1995, explicit = false), t("noYear", explicit = false), t("noWord", year = 1995), t("nothing"), t("old", year = 1970), t("loud", explicit = true))
        val nineties = rules.copy(yearFrom = 1990, yearTo = 1999, explicit = false)
        assertEquals(listOf("known"), nineties.ids(songs))
        // One rule that fails for sure settles it: "old" and "loud" are out, not in doubt.
        assertEquals(mapOf("noYear" to setOf(Missing.YEAR), "noWord" to setOf(Missing.EXPLICIT), "nothing" to setOf(Missing.YEAR, Missing.EXPLICIT)), nineties.open(songs))
        val kept = nineties.copy(keepUnjudged = true)
        assertEquals(listOf("known", "noYear", "noWord", "nothing"), kept.ids(songs))
        assertEquals("kept, and still named", 3, kept.open(songs).size)
        assertEquals(setOf(Missing.GENRE), rules.copy(genres = listOf("Jazz")).open(listOf(t("x")))["x"])
        assertEquals(setOf(Missing.ARTIST), rules.copy(notArtists = listOf("Queen")).open(listOf(t("x", artist = "")))["x"])
    }

    @Test fun theLastDaysAreWholeDays() {
        val week = rules.copy(addedDays = 7)
        val songs = listOf(t("new", added = now - 2 * day), t("old", added = now - 9 * day), t("none"))
        assertEquals(listOf("new"), week.ids(songs))
        assertEquals(mapOf("none" to setOf(Missing.ADDED)), week.open(songs))
        assertEquals("two runs of one day agree", week.since(now), week.since(week.since(now) + 7 * day + 1))
        // No date, but known to be there before the week began: a no. Known only from within it: not known.
        fun open(since: Long) = week.of(listOf(songs), emptyList(), now, mapOf("none" to since)).unjudged.map { it.track.id }
        assertEquals(emptyList<String>(), open(now - 30 * day))
        assertEquals(listOf("none"), open(now - day))
    }

    @Test fun orderThenLimitAndTheSongsWithNoPlaceInIt() {
        val songs = listOf(t("a", year = 2001), t("b"), t("c", year = 1980), t("d", year = 2020))
        assertEquals(listOf("d", "a", "c", "b"), rules.copy(order = Order.YEAR_NEW).ids(songs))
        assertEquals(listOf("c", "a", "d", "b"), rules.copy(order = Order.YEAR_OLD).ids(songs))
        val two = rules.copy(order = Order.YEAR_NEW, limit = 2)
        assertEquals(listOf("d", "a"), two.ids(songs))
        assertEquals("left out for want of a year", mapOf("b" to setOf(Missing.YEAR)), two.open(songs))
        assertEquals("cut by the limit alone: nothing to say", emptyMap<String, Set<Missing>>(), rules.copy(limit = 2).open(songs))
        val dates = listOf(t("x", added = 3), t("y"), t("z", added = 9))
        assertEquals(listOf("z", "x", "y"), rules.copy(order = Order.ADDED_NEW).ids(dates))
    }

    @Test fun whatIsWrongIsSaid() {
        assertNull(rules.problem())
        assertEquals("rules_error_name", rules.copy(name = " ").problem())
        assertEquals("rules_error_no_list", rules.copy(from = emptyList()).problem())
        assertEquals("rules_error_years", rules.copy(yearFrom = 2000, yearTo = 1990).problem())
        assertEquals("rules_error_number", rules.copy(limit = -1).problem())
        assertEquals("rules_error_both", rules.copy(minus = rules.from).problem())
        assertEquals("rules_error_not_songs", rules.copy(from = listOf(RuleInput("a", "__albums__"))).problem())
        assertEquals("rules_error_too_many", rules.copy(from = (1..21).map { RuleInput("a", "$it") }).problem())
        assertEquals(listOf("Queen"), rules.copy(artists = listOf(" Queen ", "queen", "")).clean().artists)
    }
}
