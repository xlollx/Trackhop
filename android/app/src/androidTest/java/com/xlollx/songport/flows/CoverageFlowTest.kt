package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.Coverage
import com.xlollx.songport.ui.COVERAGE_SHARE_TAG
import com.xlollx.songport.ui.CoverageWork
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Tools > a service > How much of my music is there?: the share of its songs another service has, and the missing ones. */
@RunWith(AndroidJUnit4::class)
class CoverageFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "deezer")
    override val drawnAsInTheApp = true

    private fun clean() { CoverageWork.stop(); File(store.dir, "coverage").deleteRecursively() }
    @Before fun nothingKept() = clean()
    @After fun cleanUp() { shell("settings put system font_scale 1.0"); clean() }

    private fun last(): Coverage.Look? = Coverage.last(app.env, "spotify", "deezer")

    private fun open() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.cover_title))
        click(s(R.string.cover_title))
        waitText(s(R.string.cover_start))
    }
    private fun look() {
        click(s(R.string.cover_start))
        waitFor("the look to end", 30_000) { (last()?.ended ?: 0) > 0 && CoverageWork.running.value == null }
        waitNode("the share", hasTestTag(COVERAGE_SHARE_TAG) and hasText(s(R.string.cover_share, "${last()!!.percent}%", "Deezer")))
    }

    @Test
    fun theShareAndTheMissingSongs() {
        val before = FakeWorld.playlists.mapValues { (_, l) -> l.map { it.tracks.size } }
        open(); look()
        val l = last()!!
        assertEquals("8 + 5 + 5 songs, each once", 18, l.songs)
        assertEquals(FakeWorld.DEEZER_MISSING, l.missing.map { it.title }.toSet())
        assertTrue("88% or 89%: ${l.percent}", l.percent in 88..89)
        waitListed(s(R.string.cover_by_playlist)); waitListed("Road Trip"); waitListed(s(R.string.cover_of_list, 2, 8))
        FakeWorld.DEEZER_MISSING.forEach { t -> waitListed(l.missing.first { it.title == t }.title) }
        assertEquals("only read", before, FakeWorld.playlists.mapValues { (_, p) -> p.map { it.tracks.size } })
    }

    @Test
    fun theMissingSongsAreKeptAsAFilePlaylist() {
        open(); look()
        click(s(R.string.cover_save))
        waitText(s(R.string.cover_file_name, "Deezer"), ms = 20_000, substring = true)
    }

    @Test
    fun stoppedItGoesOn() {
        val hold = CompletableDeferred<Unit>()
        open()
        FakeWorld.hold = hold
        click(s(R.string.cover_start))
        waitText(s(R.string.sync_stop))
        click(s(R.string.sync_stop))
        waitFor("the look to stop", 20_000) { CoverageWork.running.value == null }
        FakeWorld.hold = null; hold.complete(Unit)
        waitText(s(if (last() == null) R.string.cover_start else R.string.connect_continue))
        click(s(if (last() == null) R.string.cover_start else R.string.connect_continue))
        waitFor("the look to end", 30_000) { (last()?.ended ?: 0) > 0 }
        assertEquals(18, last()!!.songs)
    }

    /** The pictures for people to look at: light, dark and with the largest text. */
    @Test
    fun pictures() {
        for (how in listOf("light", "dark", "large")) {
            clean()
            if (how == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (how == "dark") "DARK" else "LIGHT") }
            open()
            picture("coverage-$how-1-start")
            look()
            scrollTo(compose.onAllNodes(hasTestTag(COVERAGE_SHARE_TAG)).onFirst())
            picture("coverage-$how-2-share")
            shell("input swipe 500 1600 500 500 400")
            picture("coverage-$how-3-missing")
        }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
