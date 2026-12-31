package com.xlollx.songport.flows

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.RulesProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A sync from Liked songs to Liked songs: under its options, what the service does with the day of a like, and
 * a playlist of all the likes by date made in one tap. Pictures, light and dark.
 */
@RunWith(AndroidJUnit4::class)
class LikesByDateFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart = listOf("spotify", "ytm")

    private fun options(theme: String) {
        FakeWorld.useLikes()
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        store.upsertJob(SyncJob("likes", "My likes", PlaylistRef("ytm", MusicProvider.LIKED_ID, "Liked songs"), PlaylistRef("spotify", MusicProvider.LIKED_ID, "Liked songs"), keepOrder = true))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("My likes")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        waitText(s(R.string.recipe_all_likes_title), ms = 30_000)
        waitText(s(R.string.likes_date_not_taken, "Spotify"))
        scrollTo(compose.onNodeWithTag("likes_by_date_make"))
        compose.waitForIdle()
        snapshot("likes-date-1-options-${theme.lowercase()}")
    }

    @Test
    fun allMyLikesInOneTap() {
        options("LIGHT")
        tap(compose.onNodeWithTag("likes_by_date_make"), "all my likes by date")
        val name = s(R.string.recipe_all_likes_name)
        waitFor("the playlist made by the first run", 60_000) { FakeWorld.playlist("spotify", name)?.tracks?.size == 6 }
        assertEquals(setOf("spotify", "ytm"), RulesProvider.lists(AndroidEnv.of(app)).single().from.map { it.provider }.toSet())
        assertEquals("the likes are only read", 4, FakeWorld.playlists.getValue("spotify").first { it.id == MusicProvider.LIKED_ID }.tracks.size)
        waitText(name)
        remade()
        waitText(name, ms = 30_000)
        scrollTo(compose.onNodeWithText("from the Liked songs of your services (2)", substring = true))
        compose.waitForIdle()
        snapshot("likes-date-2-made-light")
    }

    @Test fun theOptionsInTheDark() = options("DARK")
}
