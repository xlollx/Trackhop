package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.sync.Wanted
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools > Missing on my server: the songs first, each once under its sync or by album, ticked at a tap; "Complete" in a
 * bar that hides no song; "Where the list goes" a row away; what it says when there is nothing. Snapshots "wanted-…".
 */
@RunWith(AndroidJUnit4::class)
class WantedPageFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "jellyfin")

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun narrow() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
    }

    private fun song(title: String, artist: String, album: String) = Track("m-$title", title, listOf(artist), album = album)
    private val shared = song("Hey Jude", "The Beatles", "1967-1970")
    private val long = song("Several Species of Small Furry Animals Gathered Together in a Cave and Grooving with a Pict", "Pink Floyd", "Ummagumma (2011 Remastered Version, Deluxe Edition)")
    private val liked = listOf(song("Paranoid", "Black Sabbath", "Paranoid"), song("Iron Man", "Black Sabbath", "Paranoid"), shared, long) +
        (1..8).map { song("Track $it", "Zed $it", "Album $it") }

    /** Two syncs to Jellyfin, one song missing from both. */
    private fun seed(on: Boolean = true, songs: List<Track> = liked) {
        fun job(id: String, name: String) = SyncJob(id, name, PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("jellyfin", "t-$id", name), lastReportId = "r-$id", enabled = on)
        fun report(id: String, ts: List<Track>) = SyncReport(id = "r-$id", jobId = id, jobName = id, startedEpoch = System.currentTimeMillis(), durationMs = 1, sourceCount = ts.size + 1, unmatched = ts.map { it.toString() }, unmatchedTracks = ts)
        FakeWorld.scans = true
        instr.runOnMainSync {
            store.update { d -> d.copy(jobs = listOf(job("a", "Liked songs"), job("b", "Dance hits")), reports = listOf(report("a", songs), report("b", listOf(shared, song("Around the World", "Daft Punk", "Homework"))))) }
        }
    }

    private fun mode(mode: String) = instr.runOnMainSync { store.updateSettings { it.copy(themeMode = mode) } }
    private fun open(sync: String? = null) { launch(mainIntent().putExtra(MainActivity.EXTRA_TARGET, NotifTarget.Wanted(sync).encode())); waitText(s(R.string.tools_wanted_title)) }
    private fun tagged(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun tapTag(tag: String) { waitFor(tag) { tagged(tag) }; tap(compose.onAllNodes(hasTestTag(tag)).onFirst(), tag) }
    private fun row(title: String) = compose.onAllNodes(hasClickAction() and hasText(title)).onFirst()
    private fun state(title: String) = row(title).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState)
    private fun got() = Wanted.list(store.data, filter = Wanted.Filter(withGot = true)).filter { it.got }.map { it.title }.toSet()

    /** To the last song: what is above the songs (the numbers, where the list goes, the chips), then each heading and its songs. */
    private fun end(byAlbum: Boolean = false) {
        val songs = Wanted.list(store.data, filter = Wanted.Filter(withGot = true))
        val index = 3 + Wanted.sections(songs, store.data, byAlbum).size + songs.size - 1
        // The view asked for a moment ago may still be on its way: an index past the end of the one shown is refused.
        waitFor("the end of the list", ms = 30_000) {
            try { compose.onAllNodes(hasTestTag("wanted_list")).onFirst().performScrollToIndex(index); true } catch (e: IllegalArgumentException) { false }
        }
        compose.waitForIdle()
    }

    @Test
    fun theSongsAreUnderTheirSyncAndATickStaysWhereItIs() {
        seed(); mode("LIGHT"); narrow(); open()
        waitText(s(R.string.wanted_chip_open, 13))
        // The sync's name is said once, on its heading; the song of two syncs is there once, and says so.
        waitText(s(R.string.wanted_from, "Liked songs"))
        assertEquals(1, compose.onAllNodes(hasClickAction() and hasText("Hey Jude")).fetchSemanticsNodes().size)
        waitText("The Beatles · 1967-1970 · " + s(R.string.wanted_also, "Dance hits"))
        snapshot("wanted-page")
        assertFalse("nothing ticked: no bar", tagged("wanted_rescan"))
        assertEquals(ToggleableState.Off, state("Iron Man"))
        tap(row("Iron Man"), "Iron Man")
        waitText(s(R.string.wanted_chip_open, 12))
        waitText(s(R.string.wanted_chip_got, 1))
        waitFor("the tick saved") { got() == setOf("Iron Man") }
        waitFor("the bar") { tagged("wanted_rescan") }
        assertEquals("still in its place, ticked", ToggleableState.On, state("Iron Man"))
        waitText(plural(R.plurals.wanted_ticked, 1, 1))
        snapshot("wanted-page-ticked")
        // A tap more takes it back, and the bar goes.
        tap(row("Iron Man"), "Iron Man")
        waitFor("no tick") { got().isEmpty() }
        waitFor("no bar") { !tagged("wanted_rescan") }
        // The Got list holds what was ticked, and gives it back.
        tap(row("Paranoid"), "Paranoid")
        waitFor("Paranoid saved") { got() == setOf("Paranoid") }
        tapTag("wanted_got")
        waitGone("Iron Man")
        waitText("Paranoid")
        tap(row("Paranoid"), "Paranoid")
        waitFor("given back") { got().isEmpty() }
        tapTag("wanted_open")
        waitText("Paranoid")
    }

    @Test
    fun byAlbumAndAWholeGroupAtOnce() {
        seed(); mode("LIGHT"); open()
        waitText(s(R.string.wanted_from, "Liked songs"))
        click(s(R.string.tools_wanted_by_album))
        waitText("Black Sabbath — Paranoid")
        // A song of two syncs names both.
        waitText(s(R.string.wanted_from, "Liked songs, Dance hits"))
        snapshot("wanted-page-albums")
        remade()
        waitText("Black Sabbath — Paranoid")
        click(s(R.string.review_select_all))
        waitFor("the album's two songs") { got() == setOf("Paranoid", "Iron Man") }
        click(s(R.string.review_clear_selection))
        waitFor("none") { got().isEmpty() }
    }

    /** The bar must live with the app's bottom bar and leave the last song in reach; "Complete" does what the text button did. */
    @Test
    fun theBarHidesNoSongAndCompletes() {
        seed(); mode("DARK"); narrow(); open()
        waitText("Paranoid")
        tap(row("Paranoid"), "Paranoid")
        waitFor("the bar") { tagged("wanted_rescan") }
        end()
        waitText("Around the World")
        val last = row("Around the World").fetchSemanticsNode().boundsInRoot
        val bar = compose.onAllNodes(hasTestTag("wanted_rescan")).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("the last song (${last.bottom}) is under the bar (${bar.top})", last.bottom <= bar.top)
        snapshot("wanted-page-end")
        // Under the bar is the app's own, still in reach.
        compose.onAllNodes(hasTestTag("wanted_rescan")).onFirst().assertIsDisplayed()
        tapTag("wanted_rescan")
        waitText(app.getString(R.string.wanted_rescan_admin, "Jellyfin").substringBefore(':'), substring = true, ms = 30_000)
        waitText(s(R.string.tools_wanted_title))
    }

    @Test
    fun whereTheListGoesIsAPageOfItsOwn() {
        seed(); mode("LIGHT"); open("b")
        waitText(s(R.string.tools_wanted_only_sync, "Dance hits"))
        waitText(s(R.string.wanted_not_set))
        tapTag("wanted_where")
        waitText(s(R.string.wanted_where_server))
        waitText(s(R.string.wanted_where_phone))
        waitGone("Around the World")
        remade()
        waitText(s(R.string.wanted_where_phone))
        snapshot("wanted-where")
        back()
        // The songs again, still of that sync alone.
        waitText("Around the World")
        waitText(s(R.string.tools_wanted_only_sync, "Dance hits"))
        waitGone("Iron Man")
    }

    @Test
    fun withNothingToShowItSaysWhyAndWhatToDo() {
        mode("LIGHT")
        instr.runOnMainSync { store.update { it.copy(jobs = emptyList(), reports = emptyList()) } }
        open()
        waitText(s(R.string.wanted_none_title))
        snapshot("wanted-empty-none")
        seed(on = false)
        open()
        waitText(s(R.string.wanted_off_title))
        assertFalse(exists("Paranoid"))
        snapshot("wanted-empty-off")
        click(s(R.string.wanted_go_syncs))
        waitListed("Liked songs")
        // Opened from the sync that is off, its songs are there, and a tick is kept.
        open("a")
        waitText("Iron Man")
        tap(row("Iron Man"), "Iron Man")
        waitFor("kept") { store.data.wanted.values.count { it.got } == 1 }
        // All got: nothing missing.
        instr.runOnMainSync { store.update { d -> d.copy(jobs = d.jobs.map { it.copy(enabled = true) }, reports = d.reports.map { it.copy(unmatched = emptyList(), unmatchedTracks = emptyList()) }) } }
        open()
        waitText(s(R.string.tools_wanted_empty))
        snapshot("wanted-empty-nothing")
    }

    /** Thousands of songs: laid out off the main thread, scrolled to the end, no two rows with one key. */
    @Test
    fun aListOfThousandsOpensAndScrolls() {
        seed(songs = (1..4000).map { song("Song $it", "Artist ${it % 7}", "Album ${it / 9}") } + song("song 1", "ARTIST 1", "album 0"))
        open()
        waitText(s(R.string.wanted_chip_open, 4002), ms = 30_000)
        end()
        waitText("Around the World")
        tap(row("Around the World"), "Around the World")
        // The memory itself: laying out thousands at every look would take the emulator's own.
        waitFor("ticked", ms = 30_000) { store.data.wanted.values.count { it.got } == 1 }
        compose.onAllNodes(hasTestTag("wanted_list")).onFirst().performScrollToIndex(0)
        click(s(R.string.tools_wanted_by_album))
        end(byAlbum = true)
    }

    /** At 200% on a 360 dp phone the words around the songs are read whole, in the longest languages. */
    @Test
    fun withTheLargestTextTheWordsReadWhole() {
        seed(); mode("LIGHT"); narrow()
        shell("settings put system font_scale 2.0")
        Thread.sleep(1500)
        val problems = ArrayList<String>()
        for (tag in listOf("en", "de", "ru", "it")) {
            setLocale(tag)
            open()
            waitText(s(R.string.wanted_chip_open, 13))
            problems += cut("$tag, the top", listOf(plural(R.plurals.wanted_hero, 13, 0), s(R.string.csv_export), s(R.string.wanted_where_title), s(R.string.wanted_not_set), s(R.string.wanted_chip_open, 13), s(R.string.wanted_chip_got, 0), s(R.string.tools_wanted_by_album)))
            snapshot("wanted-large-$tag")
            compose.onAllNodes(hasTestTag("wanted_list")).onFirst().performScrollToIndex(5)
            tap(row("Paranoid"), "Paranoid")
            waitFor("the bar") { tagged("wanted_rescan") }
            problems += cut("$tag, the bar", listOf(plural(R.plurals.wanted_ticked, 1, 1), s(R.string.wanted_complete), s(R.string.wanted_complete_desc)))
            snapshot("wanted-large-$tag-bar")
            tap(row("Paranoid"), "Paranoid")
            waitFor("untick") { got().isEmpty() }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** For a person to compare: every style, light and dark. */
    @Test
    fun inEveryStyle() {
        seed()
        for (style in com.xlollx.songport.data.Looks.KEYS) for (mode in listOf("light", "dark")) {
            instr.runOnMainSync { store.updateSettings { it.copy(themeStyle = style) } }
            mode(mode.uppercase())
            if (got().isEmpty()) Wanted.mark(store, Wanted.list(store.data).take(1).map { it.id }, got = true)
            open()
            waitText("Paranoid")
            waitFor("the bar") { tagged("wanted_rescan") }
            Thread.sleep(400)
            snapshot("wanted-style-$style-$mode")
        }
    }

    /** Those of [labels] that are not on screen, or cut off where they are drawn. */
    private fun cut(where: String, labels: List<String>): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text in labels } == true }
        val there = nodes.flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }.toSet()
        return labels.filter { it !in there }.map { "$where: \"$it\" is not on screen" } + nodes.mapNotNull { n ->
            val r = ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.first()
            if (r.multiParagraph.didExceedMaxLines || r.lineCount > 0 && r.getLineBottom(r.lineCount - 1) > r.size.height + 1) "$where: \"${r.layoutInput.text.text}\" is cut off" else null
        }
    }
}
