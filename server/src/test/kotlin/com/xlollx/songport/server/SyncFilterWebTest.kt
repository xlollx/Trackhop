package com.xlollx.songport.server

import com.xlollx.songport.sync.SyncFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The filter chips over the list of syncs, as the app's: by how they stand, by service, by colour; plain links, no script. */
class SyncFilterWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture

    @Before fun start() {
        f = PhoneFixture(tmp.newFolder("data")).settled()
    }
    @After fun stop() = f.close()

    private fun cards(page: String) = Regex("class=\"card[^\"]*\" id=\"(sync-[^\"]+|multi-)").findAll(page).map { it.groupValues[1].removePrefix("sync-") }.toList()
    private fun chips(page: String) = Regex("(?s)<a class=\"chip( on)?\" href=\"([^\"]*)\"[^>]*>(.*?)</a>").findAll(page)
        .map { Triple(it.groupValues[3].replace(Regex("(?s)<svg.*?</svg>|<[^>]*>"), "").trim(), it.groupValues[2].replace("&amp;", "&"), it.groupValues[1].isNotEmpty()) }.toList()

    @Test fun eachStatusHasItsChipWithItsCount() {
        val home = f.get("/").body()
        assertEquals(5, cards(home).size)
        val words = chips(home).map { it.first }
        // The app's order: all, the statuses some sync is in, the services.
        assertEquals(listOf("All · 5", "Up to date · 2", "Errors · 1", "To fix · 1", "Never run · 1", "Spotify", "Deezer", "TIDAL", "Jellyfin"), words.filter { it.isNotEmpty() })
        assertEquals("All · 5", chips(home).single { it.third }.first)
        fun behind(chip: String) = cards(f.get(chips(home).first { it.first.startsWith(chip) }.second).body())
        assertEquals(listOf("week"), behind("Errors"))
        assertEquals(listOf("road"), behind("To fix"))
        assertEquals(listOf("fresh"), behind("Never run"))
        assertEquals(listOf("old", "multi-"), behind("Up to date"))
        // A multi sync is found by each of its services, not only by its source.
        assertEquals(listOf("road", "old", "multi-"), behind("Deezer"))
    }

    @Test fun chipsAddUpAndComeOffAgain() {
        val two = f.get("/?status=error,needs_fix").body()
        assertEquals(listOf("road", "week"), cards(two))
        assertTrue("2 of 5 syncs" in two && """<a href="/">Clear filters</a>""" in two)
        // A second tap takes a chip off; the search keeps the others.
        assertEquals("/?status=needs_fix", chips(two).first { it.first.startsWith("Errors") }.second)
        assertTrue("""<input type="hidden" name="status" value="error,needs_fix">""" in two)
        assertEquals(listOf("road"), cards(f.get("/?status=error,needs_fix&on=spotify").body()))
        assertEquals(listOf("week"), cards(f.get("/?status=error,needs_fix&q=week").body()))
        // Selecting several goes on with the same syncs.
        assertTrue("""href="/?status=error%2Cneeds_fix&amp;select=1"""" in two)
        // What no sync has, or no version knows, hides nothing for good.
        assertEquals(5, cards(f.get("/?status=nonsense&on=nowhere").body()).size)
        assertTrue("No sync matches" in f.get("/?status=disabled").body())
    }

    @Test fun thePhonesLineSaysWhatIsWrongAndShowsIt() {
        val line = Regex("(?s)<a class=\"ph stand bad\" href=\"([^\"]*)\"[^>]*>.*?<b>(.*?)</b>")
        val home = line.find(f.get("/").body())!!
        assertEquals("1 failed · 1 to fix", home.groupValues[2])
        val there = home.groupValues[1].replace("&amp;", "&")
        assertEquals(listOf("road", "week"), cards(f.get(there).body()))
        assertEquals("/", line.find(f.get(there).body())!!.groupValues[1])
    }

    /** One "to fix" in that line, as in the app, not a second one for the songs: on a phone they are a tab of Saved matches, there and back. */
    @Test fun thePhoneSaysToFixOnceAndTheSongsHaveTheirTab() {
        val home = f.get("/").body()
        assertEquals(listOf("hero-link", "hero-link wd"), Regex("class=\"(hero-link[^\"]*)\" href=\"(?:/tools/stats|/tofix)\"").findAll(home).map { it.groupValues[1] }.toList())
        fun tabs(at: String) = f.get(at).body().substringAfter("<div class=\"ph\"><nav class=\"nway-choice kind\"").substringBefore("</nav>")
        tabs("/tofix").let { assertTrue(it, "<b class=\"on\" aria-current=\"page\">To fix <span" in it && "<a href=\"/tools/matches\">Saved</a>" in it) }
        tabs("/tools/matches").let { assertTrue(it, "<a href=\"/tofix\">To fix <span" in it && "<b class=\"on\" aria-current=\"page\">Saved</b>" in it) }
        assertTrue("/tools/matches" in f.get("/tools").body())
    }

    /** On the iPhone what iOS stopped is counted as paused, not as failed, in the line and in the chips; elsewhere it is the failed run it always was. */
    @Test fun aSyncThatIOSStoppedIsPausedNotFailed() {
        val line = Regex("(?s)<(?:a|p) class=\"ph stand([^\"]*)\"(?: href=\"([^\"]*)\")?[^>]*>.*?<b>(.*?)</b>")
        fun line(page: String) = line.find(page)!!.destructured.let { (face, to, words) -> Triple(face.trim(), to.replace("&amp;", "&"), words) }
        fun chip(page: String, word: String) = chips(page).firstOrNull { it.first.startsWith(word) }
        f.env.marks.begin(RunMarks.SYNC, "old", "Old favourites")
        f.env.marks.progress(RunMarks.SYNC, "old", 12, 40)
        RunMarks.afterRestart(f.env)
        try {
            assertEquals("2 failed · 1 to fix", line(f.get("/").body()).third)
            assertEquals(null, chip(f.get("/").body(), "Paused"))
            Auth.appRedirect = "songport://callback"
            f.cookie = LocalOwner.redeem(LocalOwner.openUrl("").substringAfter("c="))!!.substringBefore(';')
            val home = f.get("/").body()
            assertEquals("1 failed · 1 to fix · 1 paused", line(home).third)
            assertEquals(listOf("road", "old", "week"), cards(f.get(line(home).second).body()))
            assertEquals("/", line(f.get(line(home).second).body()).second)
            assertEquals(listOf("Up to date · 1", "Errors · 1", "Paused · 1"), listOf("Up to date", "Errors", "Paused").map { chip(home, it)?.first })
            assertEquals(listOf("week"), cards(f.get(chip(home, "Errors")!!.second).body()))
            val paused = f.get(chip(home, "Paused")!!.second).body()
            assertEquals(listOf("old"), cards(paused))
            assertTrue(chip(paused, "Paused")!!.third)
            assertEquals("/", chip(paused, "Paused")!!.second)
            // Alone, it is the whole line, and nothing is red.
            listOf("week", "road").forEach { f.post("/syncs/$it/delete", "") }
            val alone = f.get("/").body()
            assertEquals("" to "1 paused", line(alone).let { it.first to it.third })
            assertEquals(listOf("old"), cards(f.get(line(alone).second).body()))
            // Run again, or its notice put away, it is no longer paused.
            f.env.marks.end(RunMarks.SYNC, "old")
            assertFalse("paused" in line(f.get("/").body()).third)
        } finally { Auth.appRedirect = null }
    }

    @Test fun fewSyncsNeedNoChips() {
        listOf("fresh", "week").forEach { f.post("/syncs/$it/delete", "") }
        assertEquals(3, cards(f.get("/").body()).size)
        assertEquals(emptyList<String>(), chips(f.get("/").body()).map { it.first })
    }

    @Test fun theAddressSaysTheWholeFilter() {
        val all = SyncFilter("a b", SyncFilter.Status.entries.toSet(), setOf("spotify@2"), setOf("blue"), true, mapOf("genre" to setOf("metal"), "gym" to emptySet()), setOf("x"))
        val back = homeFilter(homeLink(all).substringAfter('?').split('&').associate { p -> p.substringBefore('=') to java.net.URLDecoder.decode(p.substringAfter('='), "UTF-8") })
        assertEquals(all, back)
        assertFalse("?" in homeLink(SyncFilter()))
    }
}
