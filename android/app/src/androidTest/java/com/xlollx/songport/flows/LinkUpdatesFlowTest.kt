package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.LinkUpdates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** "Update by message" (#268): the choice under a playlist's link, the message among the news, and the link opened by who receives it. Pictures: ui-out/failures/preview-linkup-*.png. */
@RunWith(AndroidJUnit4::class)
class LinkUpdatesFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    private val env get() = app.env
    private fun songs(n: IntRange) = FakeWorld.songs("spotify", n)

    /** What somebody else's Trackhop would send: a playlist of theirs, made up here under an id of its own. */
    private fun sent(tracks: List<Track>): String {
        val s = LinkUpdates.of(env, "spotify", "theirs") ?: LinkUpdates.start(env, "spotify", "theirs", "Road trip")
        return LinkUpdates.prepare(env, s, tracks)!!.also { LinkUpdates.commit(env, it) }.texts().single()
    }

    @Test
    fun itIsOffUntilTurnedOnUnderThePlaylistsLink() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.send_title))
        click(s(R.string.send_title))
        waitText(s(R.string.linkup_switch), ms = 30_000)
        assertEquals(emptyList<Any>(), LinkUpdates.list(env))
        compose.onNodeWithTag("link_update").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { LinkUpdates.list(env).singleOrNull()?.number == 1 }
        snapshot("linkup-1-choice-light")
    }

    /** A service that gives half of what it counts: a link of that would tell everybody that the other songs left. */
    @Test
    fun noLinkOfAPlaylistThatDidNotComeWhole() {
        LinkUpdates.start(env, "spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip")
        FakeWorld.hidden += songs(0 until 4).map { it.id }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.send_title))
        click(s(R.string.send_title))
        waitText(s(R.string.linkup_not_whole, "Spotify"), ms = 30_000)
        assertEquals(0, LinkUpdates.list(env).single().number)
        snapshot("linkup-5-not-whole-light")
        FakeWorld.hidden.clear()
        click(s(R.string.artists_retry))
        compose.waitUntil(30_000) { LinkUpdates.list(env).single().number == 1 }
    }

    @Test
    fun theNewsHaveTheMessageReady() {
        store.updateSettings { it.copy(themeMode = "DARK") }
        sent(songs(0 until 4))
        LinkUpdates.note(env, "spotify", "theirs", "Road trip", songs(1 until 7))
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.linkup_kind), ms = 30_000)
        waitText(s(R.string.linkup_tell), substring = true)
        snapshot("linkup-2-news-dark")
    }

    @Test
    fun aLinkThatWasSentMakesACopyAndTheNextOneUpdatesIt() {
        val first = sent(songs(0 until 4))
        launch(shareIntent(first))
        waitText(s(R.string.linkup_new_desc, 4), ms = 30_000)
        snapshot("linkup-3-copy-light")
        assertNull("nothing before a yes", LinkUpdates.copies(env).firstOrNull())
        // The copy itself, without a service: its file and its syncs are what the update needs.
        val got = LinkUpdates.read(env, first) as LinkUpdates.Got.New
        LinkUpdates.keep(env, got, com.xlollx.songport.model.PlaylistRef("spotify", "mine", "Road trip"))
        assertNotNull(LinkUpdates.copies(env).single())
        androidx.test.espresso.Espresso.pressBack()
        launch(shareIntent(sent(songs(1 until 6))))
        waitText(s(R.string.linkup_update_title, "Road trip"), ms = 30_000)
        waitText(s(R.string.linkup_update_count, 2, 1))
        snapshot("linkup-4-update-light")
        launch(shareIntent(first))
        waitText(s(R.string.linkup_same, "Road trip"), ms = 30_000)
    }
}
