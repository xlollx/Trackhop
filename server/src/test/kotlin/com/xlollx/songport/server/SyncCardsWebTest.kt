package com.xlollx.songport.server

import com.xlollx.songport.model.SyncReport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The cards of the list of syncs as the app's: their size, the tiles, the last runs, the menu; no script needed. */
class SyncCardsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture

    @Before fun start() {
        f = PhoneFixture(tmp.newFolder("data")).settled()
    }
    @After fun stop() = f.close()

    private fun card(id: String, page: String = f.get("/").body()) = page.substringAfter("id=\"$id\"").substringBefore("<div class=\"card sy").let { page.substringBefore("id=\"$id\"").substringAfterLast("<div class=\"") + it }
    private fun settings() = f.env.store.data.settings

    @Test fun theSizeIsTheAppsOwnSetting() {
        assertTrue(card("sync-road").startsWith("card sy large\""))
        assertEquals(303, f.post("/settings", "action=cards&size=medium&history=dots").statusCode())
        assertEquals(Triple("medium", "dots", false), Triple(settings().cardSize, settings().runHistoryStyle, settings().minimalSyncs))
        assertTrue(card("sync-road").startsWith("card sy medium\""))
        // Small cards and tiles are the same everywhere: no other card for a wide window beside them.
        f.post("/settings", "action=cards&size=small&history=bars")
        card("sync-road").let { assertTrue(it, it.startsWith("card sy small all\"") && "class=\"wd\"" !in it) }
        f.post("/settings", "action=cards&size=small&history=bars&tiles=on")
        val home = f.get("/").body()
        assertTrue(settings().minimalSyncs && "<div class=\"tiles\">" in home)
        assertTrue(card("sync-road", home).startsWith("card sy tl all\""))
        // What no version knows is the default, as in the app.
        f.post("/settings", "action=cards&size=huge&history=nothing")
        assertEquals(Triple("large", "bars", false), Triple(settings().cardSize, settings().runHistoryStyle, settings().minimalSyncs))
    }

    /** The app's "Sync status on cards": the word beside the schedule, or a badge on the logos that says it and leads where it did. */
    @Test fun theStatusCanBeABadgeOnTheLogos() {
        assertTrue("class=\"sb " !in card("sync-road") && "class=\"mk " in card("sync-road"))
        assertEquals(303, f.post("/settings", "action=cards&size=large&history=bars&place=badge").statusCode())
        assertEquals("badge", settings().cardStatusPlace)
        card("sync-road").let { assertTrue(it, Regex("<a href=\"[^\"]+\" class=\"sb warn\" title=\"Not found: 1\">").containsMatchIn(it) && "class=\"mk " !in it && "class=\"st warn\"" !in it.substringAfter("class=\"cf\"") && "+4" in it) }
        // A form that does not say it leaves it as it is; one that says nonsense too.
        f.post("/settings", "action=cards&size=large&history=bars"); f.post("/settings", "action=cards&size=large&history=bars&place=roof")
        assertEquals("badge", settings().cardStatusPlace)
        f.post("/settings", "action=cards&size=large&history=bars&place=footer")
        assertEquals("footer", settings().cardStatusPlace)
    }

    @Test fun theListSwitchesToTilesAndBackWithItsFilters() {
        val page = f.get("/?status=error").body()
        assertTrue("Show as tiles" in page && """name="home" value="/?status=error"""" in page)
        val there = f.post("/settings", "action=view&tiles=on&home=" + java.net.URLEncoder.encode("/?status=error", "UTF-8"))
        assertEquals("/?status=error#syncs", there.headers().firstValue("Location").get())
        assertTrue("Show as cards" in f.get("/").body())
        f.post("/settings", "action=view&tiles=off&home=/")
        assertFalse(settings().minimalSyncs)
        // The size chosen before is as it was.
        assertEquals("large", settings().cardSize)
    }

    @Test fun aCardSaysWhatTheAppsDoes() {
        val road = card("sync-road")
        for (s in listOf("Not found: 1", "98% matched · 39 of 40", "<b class=\"plus\">+4</b> added", "last 6 runs · 1 failed", "1 not found · 1 to double-check", "Preview", "Run now")) assertTrue("$s\n$road", s in road)
        assertEquals("five done, one failed, four to come", Triple(5, 1, 4), road.substringAfter("class=\"cf\"").let { c -> Triple(Regex("<i class=\"on\">").findAll(c).count(), Regex("<i class=\"no\">").findAll(c).count(), Regex("<i></i>").findAll(c).count()) })
        assertTrue("Needs attention" in card("sync-week") && "Jellyfin did not answer" in card("sync-week"))
        assertTrue("Not run yet" in card("sync-fresh") && "Never run" in card("sync-fresh"))
    }

    /** Never "100%" while a song is not found, no share of a source smaller than the playlist, and 0 where nothing was found. */
    @Test fun theCardCountsWhatIsInThePlaylist() {
        fun last(change: (SyncReport) -> SyncReport): String {
            f.env.store.update { d -> d.copy(reports = d.reports.map { if (it.id == d.jobs.first { j -> j.id == "road" }.lastReportId) change(it) else it }) }
            return card("sync-road")
        }
        last { it.copy(sourceCount = 50, targetCount = 277, added = 4, removed = 0) }.let { assertTrue(it, "281 in playlist · Source 50" in it && "% matched" !in it) }
        val lost = List(12) { com.xlollx.songport.model.Track("l$it", "Lantern $it") }
        last { it.copy(sourceCount = 12, targetCount = 0, targetId = "new", added = 0, removed = 0, unmatched = lost.map { t -> "$t" }, unmatchedTracks = lost, reviewTracks = emptyList()) }
            .let { assertTrue(it, "0% matched · 0 of 12" in it && "<b class=\"\">0</b> in playlist" in it) }
    }

    /** Turned off it asks for nothing: no songs to fix on its card, nor under the filters; "Turn on" is there instead. */
    @Test fun aSyncTurnedOffAsksForNothing() {
        val fix = "1 not found · 1 to double-check"
        card("sync-road").let { assertTrue(it, fix in it && "Turn on" !in it) }
        f.env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == "road") it.copy(enabled = false) else it }) }
        card("sync-road").let { assertTrue(it, fix !in it && "Turn on" in it && "Disabled" in it && "/syncs/road/review/" in it) }
        assertFalse("id=\"sync-road\"" in f.get("/?status=needs_fix").body())
        assertEquals("/#sync-road", f.post("/syncs/road/toggle", "home=/").headers().firstValue("Location").get())
        assertTrue(f.env.store.job("road")!!.enabled && fix in card("sync-road"))
    }

    @Test fun theLastRunsInEachWay() {
        fun r(added: Int, removed: Int = 0, error: String? = null) = SyncReport("r", "j", "J", 1, 1, added = added, removed = removed, error = error)
        val runs = listOf(r(8), r(0), r(2, 2), r(0, error = "no"))
        assertEquals("", runHistory(runs.take(1), RunHistoryStyle.BARS))
        assertTrue("last 4 runs · 1 failed" in runHistory(runs, RunHistoryStyle.BARS))
        runHistory(runs, RunHistoryStyle.CHART).let { c -> assertTrue(c, "+10 −2 · last 4 runs" in c && Regex("height:(\\d+)px").findAll(c).map { it.groupValues[1].toInt() }.toList() == listOf(22, 3, 14, 22)) }
        assertEquals(listOf("+", "–", "+", "!"), Regex("<i[^>]*>(.)</i>").findAll(runHistory(runs, RunHistoryStyle.DOTS)).map { it.groupValues[1] }.toList())
        assertTrue("With changes: 2 · Nothing new: 1 · Failed: 1" in runHistory(runs, RunHistoryStyle.TEXT))
        assertEquals("ten at most", 10, Regex("<i").findAll(runHistory(List(10) { r(1) }, RunHistoryStyle.BARS)).count())
    }

    @Test fun theMenuActsAndComesBackToTheList() {
        val menu = card("sync-road").substringAfter("class=\"menu\"")
        for (s in listOf("Select", "Preview", "Edit", "See matches", "Disable", "Add to favourites", "Style", "Move to position…", "Delete")) assertTrue(s, ">$s</span>" in menu)
        fun go(what: String, home: String) = f.post("/syncs/road/$what", "home=" + java.net.URLEncoder.encode(home, "UTF-8")).headers().firstValue("Location").get()
        assertEquals("/?q=road#sync-road", go("favorite", "/?q=road"))
        assertTrue(f.env.store.job("road")!!.favorite && "Remove from favourites" in card("sync-road"))
        go("favorite", "/"); assertFalse(f.env.store.job("road")!!.favorite)
        assertEquals("/#sync-road", go("toggle", "/"))
        assertFalse(f.env.store.job("road")!!.enabled)
        assertTrue("Enable" in card("sync-road") && ">Disabled<" in card("sync-road"))
        // Only the list's own address: nothing else is a way back.
        for (bad in listOf("https://evil.invalid/", "//evil.invalid", "/connectors", "/?a\r\nX: y")) assertEquals("/syncs/road", go("toggle", bad))
        assertEquals("/#syncs", go("delete", "/")); assertNull(f.env.store.job("road"))
    }

    /** The star is both halves' of a two-way sync, as in the app. */
    @Test fun theStarIsTheWholePairs() {
        f.env.store.upsertJob(f.env.store.job("old")!!.copy(linkedJobId = "road"))
        f.env.store.upsertJob(f.env.store.job("road")!!.copy(linkedJobId = "old"))
        f.post("/syncs/old/favorite", "home=/")
        assertEquals(listOf(true, true, false), listOf("old", "road", "week").map { f.env.store.job(it)!!.favorite })
    }

    @Test fun selectFromACardTicksIt() {
        val page = f.get("/?select=1&pick=old").body()
        assertEquals(listOf("old"), Regex("name=\"job\" value=\"([^\"]+)\"[^>]* checked").findAll(page).map { it.groupValues[1] }.toList())
        assertEquals("one box a sync", 4, Regex("name=\"job\" value=").findAll(page).count())
    }

    /** A wide window's card has them beside "Run now", a phone's has Preview there and Edit in its menu. */
    @Test fun previewAndEditFromACard() {
        val road = card("sync-road")
        assertEquals(3, Regex("action=\"/syncs/road/preview\"").findAll(road).count())
        assertTrue("""<a class="button secondary" href="/syncs/road#edit">Edit</a>""" in road.substringBefore("class=\"cf\""))
        assertTrue("the form Edit leads to", """action="/syncs/road/schedule" class="card wd" id="edit"""" in f.get("/syncs/road").body())
        // On a phone it leads to the editor, a page of its own.
        assertTrue("href=\"/syncs/road/edit\"" in road.substringAfter("class=\"cf\""))
        // The sync's own page has them already, and no menu of the list.
        assertFalse("class=\"menu\"" in f.get("/syncs/road").body().substringBefore("id=\"edit\""))
        assertEquals(303, f.post("/syncs/road/preview", "home=/").statusCode())
    }

    private val group get() = f.env.store.data.groups.single().id
    private fun first() = f.env.store.data.let { d -> d.jobs.first { it.id == com.xlollx.songport.shared.Nway.anchors(d).keys.single() } }

    @Test fun aMultiSyncHasAColourAndAStar() {
        val page = f.get("/multi/$group").body()
        assertTrue("id=\"colour\"" in page && "action=\"/multi/$group/style\"" in page)
        assertEquals(303, f.post("/multi/$group/style", "color=teal&labelName=Evenings&favorite=on").statusCode())
        assertEquals(Triple("teal", "teal", true), first().let { Triple(it.color, it.label, it.favorite) })
        assertEquals("Evenings", f.env.store.data.settings.labels.single { it.id == "teal" }.name)
        val home = f.get("/").body()
        assertTrue("--job:#12A594" in card("multi-$group", home) && "★" in card("multi-$group", home))
        // Starred, it comes first; and its label is a chip that finds it.
        assertTrue(home.indexOf("id=\"multi-") < home.indexOf("id=\"sync-road\""))
        assertTrue("id=\"multi-$group\"" in f.get("/?label=teal").body() && "id=\"sync-road\"" !in f.get("/?label=teal").body())
        // A colour of one's own, and none.
        f.post("/multi/$group/style", "color=custom&customColor=%23abcdef")
        assertEquals(Triple("#ABCDEF", null, false), first().let { Triple(it.color, it.label, it.favorite) })
        f.post("/multi/$group/style", "color=")
        assertNull(first().color)
        f.post("/multi/$group/style", "color=%22%3E%3Cb%3E"); assertNull("only what the swatches hold", first().color)
    }

    @Test fun aMultiSyncsMenuActsOnAllOfIt() {
        val menu = card("multi-$group").substringAfter("class=\"menu\"")
        for (s in listOf("Open group", "Edit", "Disable", "Add to favourites", "Style", "Move to position…", "Delete")) assertTrue("$s\n$menu", ">$s</span>" in menu)
        assertEquals("/#multi-$group", f.post("/multi/$group/favorite", "home=/").headers().firstValue("Location").get())
        assertTrue(first().favorite)
        val mine = { com.xlollx.songport.shared.Nway.jobsOf(f.env.store.data, group) }
        f.post("/multi/$group/toggle", "home=/"); assertTrue(mine().size > 1 && mine().none { it.enabled })
        assertTrue(">Disabled<" in card("multi-$group"))
        f.post("/multi/$group/toggle", "home=/"); assertTrue(mine().all { it.enabled })
        // A star changes how it looks, never what it does.
        f.post("/multi/$group/favorite", "home=/")
        // "Style" has a page of its own, as in the app.
        assertTrue("action=\"/multi/$group/style\"" in f.get("/multi/$group/style").body())
    }

    /** Places are counted as the list shows them: a multi sync is one, whatever syncs it holds. */
    @Test fun placesAreThoseOfTheList() {
        fun order() = Regex("id=\"(?:sync-([a-z]+)|(multi)-)").findAll(f.get("/").body()).map { it.groupValues[1] + it.groupValues[2] }.toList()
        assertEquals(listOf("road", "old", "week", "fresh", "multi"), order())
        assertTrue("now 5 of 5" in f.get("/multi/$group").body())
        assertEquals("/#multi-$group", f.post("/syncs/${first().id}/move", "to=2").headers().firstValue("Location").get())
        assertEquals(listOf("road", "multi", "old", "week", "fresh"), order())
        f.post("/syncs/road/move", "to=99")
        assertEquals(listOf("multi", "old", "week", "fresh", "road"), order())
        f.post("/syncs/week/move", "to=up")
        assertEquals(listOf("multi", "week", "old", "fresh", "road"), order())
    }
}
