package com.xlollx.songport.flows

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.PairState
import com.xlollx.songport.model.KeptOutSong
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedProvider
import com.xlollx.songport.ui.CardSize
import com.xlollx.songport.ui.GROUP_LAST_TAG
import com.xlollx.songport.ui.GROUP_RUN_CHIP_TAG
import com.xlollx.songport.ui.GROUP_SCHEDULE_ROW_TAG
import com.xlollx.songport.ui.JOB_CARD_TAG
import com.xlollx.songport.ui.JOB_TILE_TAG
import com.xlollx.songport.ui.LAST_CHANGE_TAG
import com.xlollx.songport.ui.NWAY_LAST_BEFORE_TAG
import com.xlollx.songport.ui.NWAY_LAST_SHEET_TAG
import com.xlollx.songport.ui.NWAY_LET_IN_TAG
import com.xlollx.songport.ui.NWAY_SHOW_ALL_TAG
import com.xlollx.songport.ui.groupNeedTag
import com.xlollx.songport.ui.groupRowTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the last sync did (2.6.0): a song put on several services is one song on the multi sync's card, the
 * compact cards say it too, and the group's page says it for each service, with the songs behind a tap. Its
 * snapshots ("changed-<look>-<screen>") are for a person to look at. Songs and playlists are invented.
 */
@RunWith(AndroidJUnit4::class)
class GroupWhatChangedFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm", "youtube", "jellyfin")

    private lateinit var group: SharedGroup
    private fun down(p: String) = Nway.members(app.env, group).first { it.playlist.provider == p }.down
    private val hour = 3_600_000L
    private fun song(id: String, artist: String, title: String) = Track(id, title, listOf(artist))
    private val tram = song("s1", "The Paper Lanterns", "Slow Tram")
    private val kettle = song("s2", "Mira Holt", "Blue Kettle")
    private val harbour = song("s3", "Oslo Hours", "Quiet Harbour")

    /** Five playlists kept equal, three runs of them: the last put one song on four services and took one off YouTube Music. [needs]: something waits too. */
    private fun seed(minimal: Boolean, needs: Boolean = false, size: CardSize = CardSize.LARGE) {
        val on = listOf("spotify" to "Rainy evening", "deezer" to "Rain songs", "ytm" to "Rainy evening", "youtube" to "Rainy evening", "jellyfin" to "Rainy evening")
        group = Nway.create(app.env, "Rainy evening", on.map { (p, n) -> PlaylistRef(p, "rain-$p", n) to true })
        // The songs the group holds.
        runBlocking { SharedGroups.add(app.env, group, listOf(tram, harbour) + (1..21).map { song("x$it", "Northern Attic", "Window Seat $it") }) }
        val now = System.currentTimeMillis()
        val ids = Nway.order(app.env, group).map { it.id }
        val reports = listOf(50 * hour, 26 * hour, hour / 10).flatMapIndexed { run, ago ->
            ids.mapIndexed { i, id ->
                val to = Nway.members(app.env, group).firstOrNull { it.down.id == id }?.playlist?.provider
                val last = run == 2
                val added = if (to == null) emptyList() else if (last && to != "spotify") listOf(tram) else if (run == 0) listOf(kettle, harbour) else emptyList()
                val removed = if (last && to == "ytm") listOf(kettle) else emptyList()
                val lost = if (needs && last && to == "jellyfin") listOf(harbour) else emptyList()
                SyncReport(
                    "g$run-$i", id, id, now - ago + i * 1_000L, 900, sourceCount = 23, targetCount = 23 - added.size + removed.size,
                    added = added.size, addedTracks = added, removed = removed.size, removedTracks = removed,
                    unmatched = lost.map { "$it" }, unmatchedTracks = lost,
                    heldBack = if (needs && last && to == "deezer") 3 else 0,
                    heldWhy = if (needs && last && to == "deezer") listOf("Deezer lists 20 songs and counts 23: nothing is removed until it lists them all.") else emptyList(),
                    error = if (needs && last && to == "youtube") "Signed out" else null,
                )
            }
        }
        fun plain(id: String, name: String, added: Int, removed: Int) = SyncJob(id, name, PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, name), PlaylistRef("deezer", "d-$id", name)) to
            SyncReport("r-$id", id, name, now - 2 * hour, 900, sourceCount = 40, targetCount = 40, added = added, removed = removed)
        val plains = listOf(plain("p1", "Road songs", 4, 2), plain("p2", "Old favourites", 0, 0), plain("p3", "New this week", 0, 1))
        val all = reports + plains.map { it.second }
        val lastOf = all.groupBy { it.jobId }.mapValues { (_, r) -> r.maxBy { it.startedEpoch } }
        store.update { d ->
            d.copy(
                jobs = (d.jobs + plains.map { it.first }).map { j -> lastOf[j.id]?.let { j.copy(lastReportId = it.id, lastRunEpoch = it.startedEpoch, everyMinutes = 1440, at = "09:00") } ?: j },
                reports = all.sortedByDescending { it.startedEpoch },
                settings = d.settings.copy(minimalSyncs = minimal, cardSize = size.key),
            )
        }
        store.flush()
    }

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun nodes(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)
    private fun mode(mode: String) = instr.runOnMainSync { store.updateSettings { it.copy(themeMode = mode) } }
    private fun said(id: Int, n: Int, sign: String = "") = plural(id, n, "$sign$n")
    // On its name: the middle of a large card is its row of logos, each of which opens its own playlist.
    private fun page() { tap(compose.onAllNodes(hasText("Rainy evening"), useUnmergedTree = true).onFirst(), "Rainy evening"); waitFor("the page") { nodes(groupRowTag(null, "ytm")).isNotEmpty() } }
    private fun onRow(p: String, text: String) = compose.onAllNodes(hasTestTag(groupRowTag(null, p)) and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theLargeCardCountsASongOnce() {
        seed(minimal = false)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        val added = said(R.plurals.songs_added_n, 1, "+") + " " + plural(R.plurals.on_services_n, 4, 4)
        waitText(added)
        waitText(said(R.plurals.songs_removed_n, 1, "−") + " " + plural(R.plurals.from_services_n, 1, 1))
        click(added)
        waitText("$tram")
        waitText(plural(R.plurals.nway_added_to_all, 4, 4))
    }

    @Test
    fun theCompactCardsSayWhatTheLastRunChanged() {
        seed(minimal = true)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitFor("four tiles") { nodes(JOB_TILE_TAG).size == 4 }
        // Read as words; the sync that changed nothing has no mark.
        fun heard(tag: String) {
            for (words in listOf(said(R.plurals.songs_added_n, 1) + ", " + said(R.plurals.songs_removed_n, 1), said(R.plurals.songs_added_n, 4) + ", " + said(R.plurals.songs_removed_n, 2), said(R.plurals.songs_removed_n, 1)))
                waitFor("\"$words\" on a $tag") { compose.onAllNodes(hasTestTag(LAST_CHANGE_TAG) and hasContentDescription(words), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(3, nodes(LAST_CHANGE_TAG).size)
        }
        heard("tile")
        instr.runOnMainSync { store.updateSettings { it.copy(minimalSyncs = false, cardSize = CardSize.SMALL.key) } }
        waitFor("four cards") { nodes(JOB_CARD_TAG).size == 4 }
        heard("small card")
        // The next run changed nothing: said no more.
        instr.runOnMainSync {
            store.addReport(SyncReport("r-next", "p1", "Road songs", System.currentTimeMillis(), 900, sourceCount = 40, targetCount = 42))
        }
        waitFor("two left") { nodes(LAST_CHANGE_TAG).size == 2 }
    }

    @Test
    fun eachServiceSaysWhatItGotAndOpensItsSongs() {
        seed(minimal = true)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Rainy evening")
        page()
        waitFor("the last run on top") { nodes(GROUP_LAST_TAG).isNotEmpty() }
        assertTrue(onRow("ytm", said(R.plurals.songs_added_n, 1, "+") + " · " + said(R.plurals.songs_removed_n, 1, "−")))
        assertTrue("nothing changed there", onRow("spotify", s(R.string.pill_ok)))
        // The playlist's name only where it is another one than the group's.
        assertTrue(onRow("deezer", "Rain songs"))
        assertFalse(onRow("ytm", "Rainy evening"))
        assertFalse("nothing needs the person", exists(s(R.string.nway_needs_you)))
        assertEquals(3, nodes(GROUP_RUN_CHIP_TAG).size)

        tap(compose.onNode(hasTestTag(groupRowTag(null, "ytm"))), "YouTube Music's row")
        waitText(s(R.string.nway_last_title))
        waitText("$tram"); waitText("$kettle")
        assertEquals(2, nodes(NWAY_LAST_BEFORE_TAG).size)
        assertFalse(exists("$harbour"))
        remade()
        waitText("$tram")
        tap(compose.onAllNodes(hasTestTag(NWAY_LAST_BEFORE_TAG))[1], "the first run")
        waitText("$harbour")
        Espresso.pressBack()
        waitGone(s(R.string.nway_last_title))

        // A run of the whole, from the line of the last ones: the oldest.
        val chip = compose.onAllNodes(hasTestTag(GROUP_RUN_CHIP_TAG))[2]
        chip.performScrollTo()
        tap(chip, "the first run of all")
        waitText("$harbour")
        waitText(plural(R.plurals.nway_added_to_all, 5, 5))
        Espresso.pressBack()

        // Also in the playlist's own menu.
        clickDesc(s(R.string.more_actions) + " · " + com.xlollx.songport.providers.Providers.byId("deezer")!!.label(app.env))
        click(s(R.string.nway_last_title))
        waitText("$tram")
    }

    @Test
    fun whatNeedsThePersonIsAboveTheServicesEachWithItsButton() {
        seed(minimal = true, needs = true)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Rainy evening")
        page()
        waitText(s(R.string.nway_needs_you))
        val tags = listOf(groupNeedTag("held", "deezer"), groupRowTag(null, "youtube", pinned = true), groupNeedTag("review", "jellyfin"))
        val first = nodes(groupRowTag(null, "spotify")).first().positionInRoot.y
        for (t in tags) { assertEquals(t, 1, nodes(t).size); assertTrue("$t above the services", nodes(t).first().positionInRoot.y < first) }
        waitText("Deezer lists 20 songs and counts 23", substring = true)
        // The row still opens what the last sync did; the need opens the review.
        tap(compose.onNode(hasTestTag(groupRowTag(null, "jellyfin"))), "Jellyfin's row")
        waitText(s(R.string.nway_last_title))
        waitText("$harbour")
        Espresso.pressBack()
        waitGone(s(R.string.nway_last_title))
        tap(compose.onNode(hasTestTag(groupNeedTag("review", "jellyfin"))), "Jellyfin's song not found")
        waitText(s(R.string.review_section_unmatched, 1))
    }

    /** Jellyfin leaves [n] songs out: the first ignored on the group's own list, the others in the sync from Spotify, 21 not found before them. */
    private fun keptOut(n: Int) {
        val d = down("jellyfin")
        val names = listOf("Quiet Ferry", "Blue Kettle", "Window Seat", "Paper Harbour", "Lamp Six")
        val songs = (0 until n).map { i -> song("k$i", listOf("The Paper Lanterns", "Mira Holt", "Northern Attic")[i % 3], names.getOrNull(i) ?: "Quiet Street $i") }
        // The same songs as Spotify's playlist calls them, as the group's common state has them.
        val up = Nway.members(app.env, group).first { it.playlist.provider == "spotify" }
        val state = FileStore.pairKey(up.down.id, up.up!!.id)
        val hub = FileStore.sideKey(SharedProvider.ID, group.id)
        instr.runOnMainSync {
            store.update { x ->
                x.copy(
                    pairStates = x.pairStates + (state to PairState(a = hub, b = FileStore.sideKey("spotify", up.playlist.playlistId), links = songs.associate { it.id to "sp-" + it.id })),
                    ignoredTracks = x.ignoredTracks + FileStore.cacheKey(SharedProvider.ID, songs[0].id, "jellyfin") + songs.drop(1).map { FileStore.cacheKey("spotify", "sp-" + it.id, "jellyfin") },
                    reports = x.reports.map { r -> if (r.id != store.job(d.id)!!.lastReportId) r else r.copy(
                        ignored = n, keptOut = songs.mapIndexed { i, t -> KeptOutSong(t, if (i == 0) null else "spotify") },
                        unmatched = (1..21).map { "Oslo Hours – Lost Song $it" }, unmatchedTracks = (1..21).map { song("l$it", "Oslo Hours", "Lost Song $it") },
                    ) },
                )
            }
        }
        store.flush()
    }

    private fun toKeptOut() { tap(compose.onNode(hasTestTag(groupNeedTag("kept-out", "jellyfin"))), "Details"); waitText(s(R.string.nway_last_title)) }

    @Test
    fun theSongsKeptOutAreListedAndLetInAgain() {
        seed(minimal = true)
        keptOut(42)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Rainy evening")
        page()
        // From "Needs you": their list first, twenty of them and the rest a tap away.
        toKeptOut()
        waitText(said(R.plurals.songs_kept_out_n, 42))
        waitText("The Paper Lanterns – Quiet Ferry")
        waitText(s(R.string.saved_matches_tag_ignored))
        waitText(s(R.string.kept_out_from, com.xlollx.songport.providers.Providers.byId("spotify")!!.label(app.env)))
        val list = compose.onNode(hasTestTag(NWAY_LAST_SHEET_TAG))
        list.performScrollToNode(hasTestTag(NWAY_SHOW_ALL_TAG))
        tap(compose.onAllNodes(hasTestTag(NWAY_SHOW_ALL_TAG)).onFirst(), "Show all")
        list.performScrollToNode(hasText("Quiet Street 41", substring = true))
        // The way back: the choice goes where it was made, and the row says what comes next.
        list.performScrollToNode(hasText("Blue Kettle", substring = true))
        val key = FileStore.cacheKey("spotify", "sp-k1", "jellyfin")
        assertTrue(key in store.data.ignoredTracks)
        val again = hasTestTag(NWAY_LET_IN_TAG) and hasContentDescription("Blue Kettle", substring = true)
        waitFor("the way back") { compose.onAllNodes(again).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onNode(again), "Let in again")
        waitFor("the choice taken back") { key !in store.data.ignoredTracks }
        waitText(s(R.string.kept_out_done))
        assertTrue("the others stay", store.data.ignoredTracks.size == 41)
        Espresso.pressBack()
        waitGone(s(R.string.nway_last_title))
        // The row leads there too, with what the run did in its usual order.
        tap(compose.onNode(hasTestTag(groupRowTag(null, "jellyfin"))), "Jellyfin's row")
        waitText(s(R.string.nway_last_title))
        compose.onNode(hasTestTag(NWAY_LAST_SHEET_TAG)).performScrollToNode(hasText(said(R.plurals.songs_kept_out_n, 42)))
    }

    private fun keptShot(look: String) {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Rainy evening")
        page()
        compose.waitForIdle(); Thread.sleep(500); snapshot("kept-$look-page")
        toKeptOut()
        waitFor("the way back") { nodes(NWAY_LET_IN_TAG).isNotEmpty() }
        tap(compose.onAllNodes(hasTestTag(NWAY_LET_IN_TAG))[1], "the second")
        waitText(s(R.string.kept_out_done))
        compose.waitForIdle(); Thread.sleep(500); snapshot("kept-$look-sheet")
    }
    @Test fun keptOutPicturesDark() { seed(minimal = true); keptOut(5); mode("DARK"); setLocale("en"); keptShot("en-dark") }
    @Test fun keptOutPicturesLight() { seed(minimal = true); keptOut(42); mode("LIGHT"); setLocale("en"); keptShot("en-light") }
    @Test fun keptOutPicturesItalian() { seed(minimal = true); keptOut(5); mode("DARK"); setLocale("it"); keptShot("it-dark") }

    private fun shots(look: String, also: (String) -> Unit = {}) {
        fun shot(name: String) { compose.waitForIdle(); Thread.sleep(500); snapshot("changed-$look-$name"); also(name) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Rainy evening")
        shot("cards")
        page()
        shot("page")
        compose.onNode(hasTestTag(GROUP_SCHEDULE_ROW_TAG)).performScrollTo()
        shot("page-end")
        compose.onNode(hasTestTag(groupRowTag(null, "ytm"))).performScrollTo()
        tap(compose.onNode(hasTestTag(groupRowTag(null, "ytm"))), "a row")
        waitText(s(R.string.nway_last_title))
        shot("sheet")
        Espresso.pressBack()
    }

    @Test fun picturesDark() { seed(minimal = true); mode("DARK"); setLocale("en"); shots("en-dark") }
    @Test fun picturesLight() { seed(minimal = true, needs = true); mode("LIGHT"); setLocale("en"); shots("en-light-needs") }
    @Test fun picturesItalian() { seed(minimal = false); mode("LIGHT"); setLocale("it"); shots("it-light-large") }
    @Test fun picturesDarkLargeCards() { seed(minimal = false, needs = true); mode("DARK"); setLocale("en"); shots("en-dark-large-needs") }

    /** 360 dp and twice the text: the page is longer, nothing is cut, and the buttons are still there to press. */
    @Test
    fun atTwiceTheTextOnANarrowPhoneThePageHolds() {
        seed(minimal = true, needs = true)
        mode("DARK")
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
        shell("settings put system font_scale 2.0")
        Thread.sleep(1500)
        val broken = ArrayList<String>()
        for (tag in listOf("en", "de", "it")) {
            setLocale(tag)
            shots("$tag-200") { broken += brokenWords("$tag, $it") }
            val width = compose.onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().fetchSemanticsNode().boundsInRoot.right
            for (t in listOf(groupNeedTag("held", "deezer"), groupRowTag(null, "ytm"))) nodes(t).first().boundsInRoot.let { b -> assertTrue("$tag: $t is ${b.left} to ${b.right} of $width", b.left >= 0 && b.right <= width) }
            compose.onNode(hasTestTag(groupNeedTag("held", "deezer"))).performScrollTo()
            waitText(s(R.string.preview))
        }
        assertEquals("", broken.joinToString("\n"))
    }
}
