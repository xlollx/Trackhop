package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiArtistsTest {
    private val list = AiArtists.parse(
        """{"updated":"2026-12-01","sources":[],"artists":[
          {"spotify":"id1","name":"Velvet Echoes","src":["cennoxx"]},
          {"spotify":"id2","name":"Nox","src":["cennoxx"]},
          {"spotify":"id5","name":"Nightbloomers","src":["cennoxx"]},
          {"spotify":"id3","name":"Twin Name","src":["cennoxx"]},
          {"spotify":"id4","name":"twin name!","src":["loved"]}]}""",
    )!!

    private fun t(vararg artists: String, ids: List<String> = emptyList()) = Track("1", "Song", artists.toList(), artistIds = ids)

    @Test fun parsesTheFile() {
        assertEquals(5, list.size)
        assertEquals("2026-12-01", list.updated)
        assertNull(AiArtists.parse("not json"))
    }

    @Test fun idMatchesExactly() {
        assertEquals("Velvet Echoes", list.find(t("Whoever", ids = listOf("x", "id1")), emptySet())?.name)
        // A known id that is not on the list is not matched by name, even when the name is the same.
        assertNull(list.find(t("Velvet Echoes", ids = listOf("other")), emptySet()))
        // A short name is matched by id all the same.
        assertNotNull(list.find(t("Nox", ids = listOf("id2")), emptySet()))
    }

    @Test fun aLongUniqueNameMatchesWithoutId() {
        assertNotNull(list.find(t("The Velvet Echoes"), emptySet()))
        assertNotNull(list.find(t("velvet  echoes"), emptySet()))
    }

    @Test fun shortOrDoubledNamesAreNotMatchedByName() {
        assertNull(list.find(t("Nox"), emptySet()))
        assertNull(list.find(t("Twin Name"), emptySet()))
    }

    /** Without an artist id a name of one word is somebody else's too often: not blocked, by the main artist nor by a guest, as in the tool ([AiSongs.judge]). */
    @Test fun aNameOfOneWordIsNotMatchedByName() {
        assertNull(list.find(t("Nightbloomers"), emptySet()))
        assertNull(list.find(t("Somebody Else", "Nightbloomers"), emptySet()))
        assertFalse(Blocklist.Checker(emptyList(), list, emptySet()).blocks(t("Nightbloomers")))
        assertNotNull(list.find(t("Nightbloomers", ids = listOf("id5")), emptySet()))
        assertNotNull(list.find(t("Somebody Else", "Velvet Echoes"), emptySet()))
    }

    @Test fun notAiWins() {
        val ex = setOf(AiArtists.key("Velvet Echoes"))
        assertNull(list.find(t("Velvet Echoes"), ex))
        assertNull(list.find(t("x", ids = listOf("id1")), ex))
    }

    @Test fun theCheckerAppliesItOnlyWhenOn() {
        val off = Blocklist.checker(Settings())
        assertTrue(off.isEmpty)
        val on = Blocklist.Checker(emptyList(), list, emptySet())
        assertFalse(on.isEmpty)
        assertTrue(on.blocks(t("Velvet Echoes")))
        assertFalse(on.blocks(t("Somebody Else")))
        assertFalse(Blocklist.Checker(emptyList(), list, setOf(AiArtists.key("Velvet Echoes"))).blocks(t("Velvet Echoes")))
        // The user's own blocklist still works beside it.
        assertTrue(Blocklist.Checker(listOf(Blocklist.Entry("Somebody Else")), list, emptySet()).blocks(t("Somebody Else")))
    }

    @Test fun theBundledListLoads() {
        assertTrue(AiArtists.current.size > 1000)
    }

    @Test fun refreshesAtMostOnceAWeekAndOnlyWhenOn() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        assertFalse(AiArtists.due(Settings(skipAiArtists = false), now))
        assertTrue(AiArtists.due(Settings(skipAiArtists = true, aiListAt = 0), now))
        assertFalse(AiArtists.due(Settings(skipAiArtists = true, aiListAt = now - 6 * day), now))
        assertTrue(AiArtists.due(Settings(skipAiArtists = true, aiListAt = now - 7 * day), now))
    }

    @Test fun theReportLinkIsPrefilled() {
        val u = AiArtists.reportUrl("A & B", "abc")
        assertTrue(u.startsWith(AiArtists.REPORT_URL + "&title="))
        assertTrue(u.contains("A%20%26%20B"))
        assertTrue(u.contains("open.spotify.com%2Fartist%2Fabc"))
    }

    @Test fun twoArtistsInOneFieldAreNotAnArtistWithBothNames() {
        val luna = AiArtists.parse("""{"updated":"1","artists":[{"spotify":"l","name":"Luna Nova"},{"spotify":"m","name":"Amber, Slate & Co"}]}""")!!
        for (two in listOf("Luna, Nova", "Luna & Nova", "Luna; Nova")) assertNull(two, luna.find(t(two), emptySet()))
        assertNotNull(luna.find(t("Luna Nova"), emptySet()))
        assertNotNull(luna.find(t("Somebody", "Luna Nova"), emptySet()))
        assertNotNull(luna.find(t("Somebody feat. Luna Nova"), emptySet()))
        assertNotNull("a name that has the comma itself", luna.find(t("amber, slate & co"), emptySet()))
    }

    @Test fun aDownloadThatCannotBeRightIsNotTaken() {
        fun text(size: Int, updated: String = "2026-12-20") = """{"updated":"$updated","artists":[""" + (1..size).joinToString(",") { """{"name":"Invented Artist $it"}""" } + "]}"
        fun taken(text: String, inUse: AiArtists.Listing) = AiArtists.accept(okio.Buffer().writeUtf8(text), inUse)?.second?.size
        val now = AiArtists.parse(text(1500, "2026-12-10"))!!
        assertEquals(2000, taken(text(2000), now))
        assertEquals("the same day", 1500, taken(text(1500, "2026-12-10"), now))
        assertNull("an older one", taken(text(2000, "2026-12-09"), now))
        assertNull("no date", taken(text(2000, ""), now))
        assertEquals(4500, taken(text(4500), now))
        assertNull("more than three times the one in use", taken(text(4501), now))
        assertEquals("nothing in use yet", 4501, taken(text(4501), AiArtists.Listing("", emptyList())))
        assertNull("too few", taken(text(999), now))
        assertNull("cut short", taken(text(2000).dropLast(9), now))
        assertNull("more than 20 MB", taken(text(2000) + " ".repeat(20 * 1024 * 1024), now))
    }
}
