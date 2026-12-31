package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.WatchedPlaylists
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools › News about your playlists: a friend's playlist kept an eye on from its link, what came and went in it,
 * a new song added to a playlist on another service; and a playlist's menu, with the link for somebody on another
 * service. Kept when Android makes the activity anew; pictures of each screen (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class WatchedPlaylistsFlowTest : FlowTest() {
    /** Read and changed off the main thread: under the Compose rule's own clock a change can be missed. */
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)

    @Before @After fun nothingWatched() {
        WatchedPlaylists.list(env).forEach { WatchedPlaylists.remove(env, it.provider, it.playlistId) }
        PlaylistNotices.entries(env).forEach { PlaylistNotices.remove(env, it.id) }
    }

    private fun open(theme: String) {
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        compose.waitUntil(15_000) { exists(s(R.string.watch_desc)) }
    }

    private fun news(theme: String) {
        open(theme)
        snapshot("watch-1-start-${theme.lowercase()}")
        tap(compose.onNodeWithTag("watch_add"), "add one")
        waitText(s(R.string.watch_link))
        // Spotify's key reads only one's own: said here, before a playlist is chosen.
        waitText(s(R.string.watch_spotify_key))
        snapshot("watch-2-add-${theme.lowercase()}")
        compose.onNodeWithTag("watch_link").performTextReplacement("https://www.deezer.com/en/playlist/${FakeWorld.PUBLIC_DEEZER}")
        remade()
        waitText(s(R.string.watch_link))
        clickInDialog(s(R.string.watch_title))
        waitFor("the playlist watched", 30_000) { WatchedPlaylists.list(env).singleOrNull()?.name == "Deezer Hits" }
        waitText("Deezer Hits", ms = 30_000)

        // Two songs came, one went; the look by hand finds them.
        FakeWorld.public.getValue("deezer").getValue(FakeWorld.PUBLIC_DEEZER).tracks.let { it.removeAt(0); it += FakeWorld.songs("deezer", 8 until 10) }
        click(s(R.string.watch_look))
        waitText(s(R.string.notices_came_list), ms = 30_000)
        waitText(s(R.string.notices_went_list))
        scrollTo(compose.onNodeWithTag("notices_watched"))
        compose.waitForIdle()
        snapshot("watch-3-news-${theme.lowercase()}")
        assertEquals(2 to 1, PlaylistNotices.entries(env).single().counts.let { it.came to it.went })
    }

    @Test
    fun aFriendsPlaylistIsWatchedAndANewSongTaken() {
        news("LIGHT")
        remade()
        waitText(s(R.string.notices_came_list), ms = 30_000)
        val wanted = FakeWorld.song("deezer", 8).title
        store.updateSettings { it.copy(shareTarget = "spotify") }
        click(s(R.string.watch_add_song))
        waitText(s(R.string.share_sheet_title), ms = 30_000)
        waitText(s(R.string.share_sheet_add), ms = 30_000)
        snapshot("watch-4-take-light")
        click(s(R.string.share_sheet_add))
        waitText("Chill Evening", ms = 30_000)
        val before = FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size
        clickInDialog("Road Trip")
        waitFor("the song in Road Trip", 30_000) { FakeWorld.playlist("spotify", "Road Trip")!!.tracks.let { t -> t.size == before + 1 && t.last().title == wanted } }

        // Stopping takes its news away too.
        tap(compose.onAllNodes(hasClickAction() and hasContentDescription(s(R.string.watch_stop) + ": Deezer Hits"))[0], "stop")
        waitFor("nothing watched") { WatchedPlaylists.list(env).isEmpty() && PlaylistNotices.entries(env).isEmpty() }
    }

    @Test fun theNewsInTheDark() = news("DARK")

    /** Every playlist's menu: the link for somebody on another service, with what it does; and the eye. */
    @Test
    fun aPlaylistsMenuSendsItAndWatchesIt() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.send_title))
        waitText(s(R.string.watch_title))
        compose.waitForIdle()
        snapshot("send-1-menu-light")
        click(s(R.string.send_title))
        waitText(s(R.string.send_desc))
        waitText(s(R.string.discover_link_ready, 8), ms = 30_000)
        snapshot("send-2-link-light")
        remade()
        waitText(s(R.string.discover_link_ready, 8), ms = 30_000)
        clickInDialog(s(R.string.ai_done_close))
        waitGone(s(R.string.send_desc))
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.watch_title))
        click(s(R.string.watch_title))
        waitFor("Road Trip watched", 30_000) { WatchedPlaylists.has(env, "spotify", FakeWorld.SPOTIFY_ROAD) }
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.watch_stop))
        click(s(R.string.watch_stop))
        waitFor("no longer") { WatchedPlaylists.list(env).isEmpty() }
    }

    /** With Spotify's own connection, which cannot read Discover Weekly, that recipe is last and says why; the others are ready. */
    @Test
    fun theRecipeSpotifyCannotMakeIsLastAndSaysWhy() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.rules_label))
        click(s(R.string.rules_label))
        waitText(s(R.string.recipes_title))
        waitText(s(R.string.spotify_own_playlists_note), substring = true)
        val rows = screenTexts()
        assertTrue(rows.indexOfFirst { it.startsWith(s(R.string.recipe_together_title)) } in 0 until rows.indexOfFirst { it.startsWith(s(R.string.recipe_weekly_title, "Discover Weekly")) })
        scrollTo(compose.onNodeWithTag("recipe_weekly_new:spotify"))
        compose.waitForIdle()
        snapshot("recipes-1-list-light")
        // Two playlists of two services in one: chosen, kept when the activity is made anew, then what they give.
        click(s(R.string.recipe_together_title))
        waitText(s(R.string.recipe_ask_many))
        waitText("Chill Evening", ms = 30_000)
        click("Chill Evening")
        click("Deezer")
        waitText("Workout", ms = 30_000)
        click("Workout")
        waitText(s(R.string.recipe_chosen, 2), substring = true)
        remade()
        waitText(s(R.string.recipe_chosen, 2), ms = 30_000, substring = true)
        snapshot("recipes-2-choose-light")
        tap(compose.onNodeWithTag("recipe_show"), "see what comes out")
        waitText(s(R.string.time_machine_songs, 8), ms = 30_000)
        scrollTo(compose.onNodeWithTag("rules_songs"))
        compose.waitForIdle()
        snapshot("recipes-3-result-light")
        click(s(R.string.save))
        waitFor("the rules saved") { com.xlollx.songport.providers.RulesProvider.lists(env).singleOrNull()?.from?.map { it.provider } == listOf("spotify", "deezer") }
    }
}
