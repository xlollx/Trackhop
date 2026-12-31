package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Songs that disappear or are swapped by their service: offered once after the first sync that went
 * well; on Tools › News about your playlists the two versions side by side with the two answers; and
 * on the playlist's own page. Each screen is kept as a picture (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class GoneSongsFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm")
    /** The news comes from another thread. */
    override val drawnAsInTheApp = true

    private val env get() = AndroidEnv.of(app)
    private val road get() = FakeWorld.playlist("spotify", "Road Trip")!!.tracks
    private fun titles() = road.map { it.id }

    /** Songs 2 and 5 of the road trip are not the ones that were chosen, song 5 perhaps by the person's own hand; two of Old Favourites no longer play. */
    private fun swapped() {
        fun swap(i: Int, version: String, ms: Long, why: String): PlaylistNotices.Pair {
            val was = road[i]
            val now = was.copy(id = was.id + "L", title = "${was.title} ($version)", album = "$version sessions", durationMs = was.durationMs + ms, isrc = null)
            road[i] = now
            return PlaylistNotices.Pair(was, now, i, why)
        }
        PlaylistNotices.put(env, PlaylistNotices.Kind.SWAPPED, "spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip", pairs = listOf(swap(2, "Live", 47_000, SongSwaps.DATE), swap(5, "Acoustic", -31_000, SongSwaps.UNSURE)))
        PlaylistNotices.put(env, PlaylistNotices.Kind.GONE, "spotify", FakeWorld.SPOTIFY_DEAD, "Old Favourites", went = FakeWorld.playlist("spotify", "Old Favourites")!!.tracks.filter { it.available == false })
    }

    private fun news(lang: String = "en", theme: String = "LIGHT") {
        if (lang != "en") setLocale(lang)
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        swapped()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.notices_yours))
    }

    private fun afterASync() {
        env.keyValues("unplayable_weekly").clear()
        store.upsertJob(SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("ytm", FakeWorld.YT_MIX, "Metal Mix")))
        store.addReport(SyncReport("r1", "road", "Road Trip", System.currentTimeMillis() - 60_000, 8, added = 8))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.notices_offer_title))
    }

    @Test
    fun offeredOnceAndNoThanksLasts() {
        afterASync()
        snapshot("gone-1-offer-en")
        click(s(R.string.notices_offer_no))
        waitGone(s(R.string.notices_offer_title))
        remade()
        waitText(s(R.string.tab_syncs))
        assertFalse("not asked again", exists(s(R.string.notices_offer_title)))
        assertFalse(store.data.settings.unplayableCheck)
    }

    @Test
    fun oneTapTurnsItOn() {
        setLocale("it")
        afterASync()
        snapshot("gone-1-offer-it")
        click(s(R.string.notices_offer_yes))
        waitGone(s(R.string.notices_offer_title))
        waitFor("on") { store.data.settings.unplayableCheck }
        waitText(s(R.string.notices_title), substring = true)
        snapshot("gone-2-on-it")
    }

    @Test
    fun mineIsPutBackAndUndone() {
        val before = titles()
        news()
        snapshot("gone-3-news-en")
        waitText(s(R.string.notices_unsure, "Spotify"))
        remade()
        waitText(s(R.string.notices_yours))
        tap(compose.onNodeWithTag("swap_back_${before[2]}"), "put mine back")
        waitFor("my version in its place", 20_000) { titles().let { it[2] == before[2] && it.size == before.size } }
        waitFor("the answered row gone") { compose.onAllNodesWithText(s(R.string.notices_yours)).fetchSemanticsNodes().size == 1 }
        waitText(s(R.string.unplayable_undo))
        click(s(R.string.unplayable_undo))
        waitText(plural(R.plurals.unplayable_undone, 1, 1), ms = 20_000)
        assertEquals(before[2] + "L", titles()[2])
    }

    @Test
    fun fineLikeThisIsNotAskedAgain() {
        news("it")
        snapshot("gone-3-news-it")
        val now = titles()
        for (tag in listOf("swap_fine_" + now[2].removeSuffix("L"), "swap_fine_" + now[5].removeSuffix("L"))) tap(compose.onNodeWithTag(tag), tag)
        waitGone(s(R.string.notices_yours))
        assertEquals("nothing touched", now, titles())
        FakeWorld.playlist("spotify", "Old Favourites")!!.tracks.filter { it.available == false }.forEach { tap(compose.onNodeWithTag("gone_fine_${it.id}"), "fine") }
        waitText(s(R.string.notices_none))
        // The switches are on the same page, also with nothing to tell.
        waitText(s(R.string.notices_switch))
        snapshot("gone-4-empty-it")
        assertTrue(PlaylistNotices.entries(env).isEmpty())
    }

    @Test
    fun theOnesThatNoLongerPlayAreReplacedOnTheirTool() {
        news(theme = "DARK")
        val e = PlaylistNotices.entries(env).first { it.kind == PlaylistNotices.Kind.GONE }
        scrollTo(compose.onNodeWithTag("gone_replace_${e.id}"))
        snapshot("gone-5-gone-dark")
        tap(compose.onNodeWithTag("gone_replace_${e.id}"), "replace")
        // That playlist, looked through at once.
        waitText(s(R.string.unplayable_title, "Spotify"))
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        click(plural(R.plurals.unplayable_apply, 2, 2))
        waitText(s(R.string.unplayable_confirm_title))
        val buttons = compose.onAllNodes(hasClickAction() and hasText(plural(R.plurals.unplayable_apply, 2, 2)))
        tap(buttons[buttons.fetchSemanticsNodes().size - 1], "yes")
        waitText(s(R.string.unplayable_done, 2, 0), ms = 20_000)
        back()
        // Dealt with: the news about the other playlist is all there is left.
        waitText(s(R.string.notices_yours))
        waitFor("its card is gone") { compose.onAllNodesWithText("Old Favourites", substring = true).fetchSemanticsNodes().isEmpty() }
        assertTrue(PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.GONE })
    }

    @Test
    fun onThePlaylistsOwnPage() {
        swapped()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip")
        click("Road Trip")
        waitText(s(R.string.notices_switch))
        waitText(s(R.string.notices_yours))
        snapshot("gone-6-playlist-en")
        val chosen = titles()[2].removeSuffix("L")
        tap(compose.onNodeWithTag("swap_back_$chosen"), "put mine back")
        waitFor("my version in its place", 20_000) { titles()[2] == chosen }
        back()
        waitText("Chill Evening")
        click("Chill Evening")
        waitText(s(R.string.notices_switch))
        click(s(R.string.notices_switch))
        waitFor("on from here too") { store.data.settings.unplayableCheck }
    }

    @Test
    fun theIdeaTurnsItOn() {
        setLocale("it")
        store.update { it.copy(settings = it.settings.copy(connectors = listOf("spotify"))) }
        FakeWorld.connected -= "ytm"
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.ideas_title, "Spotify"))
        scrollTo(compose.onNodeWithTag("idea_GONE"))
        snapshot("gone-7-idea-it")
        tap(compose.onNodeWithTag("idea_GONE"), "the idea")
        waitText(s(R.string.notices_switch))
        waitFor("on") { store.data.settings.unplayableCheck }
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.notices_switch)))[0].assertIsOn()
    }
}
