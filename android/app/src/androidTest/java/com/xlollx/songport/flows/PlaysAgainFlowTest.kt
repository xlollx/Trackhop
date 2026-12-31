package com.xlollx.songport.flows

import android.app.NotificationManager
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaylistNoticesWorker
import com.xlollx.songport.sync.PlaysAgain
import com.xlollx.songport.sync.PlaysAgainWorker
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * The songs taken out or kept as they did not play, once the service plays them again: the question in "News about
 * your playlists" and on the notification, its yes and its no. Songs 1 and 3 of "Old Favourites" do not play.
 */
@RunWith(AndroidJUnit4::class)
class PlaysAgainFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm")
    /** The answers come from another thread. */
    override val drawnAsInTheApp = true

    private val env get() = AndroidEnv.of(app)
    private val old get() = FakeWorld.playlist("spotify", "Old Favourites")!!.tracks
    private fun ids() = old.map { it.id }
    private val spotify get() = Providers.byId("spotify")!!
    private val playlist = Playlist(FakeWorld.SPOTIFY_DEAD, "Old Favourites")
    private fun entry() = PlaylistNotices.entries(env).single { it.kind == PlaylistNotices.Kind.AGAIN }
    private fun ask(it: PlaylistNotices.Pair) = PlaysAgain.words(env, entry(), it)
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private fun posted() = nm.activeNotifications.filter { it.tag.orEmpty().startsWith("again|") }

    @After fun noNotificationsLeft() = nm.cancelAll()

    /** What the weekly look does, eight days later. */
    private fun look() = runBlocking { PlaysAgain.look(env, System.currentTimeMillis() + 8 * 24 * 3_600_000L); Unit }

    private fun takeOut(vararg at: Int) = runBlocking {
        val dead = spotify.unplayable(env, playlist.id).filter { it.index in at.toSet() }
        LibraryTools.applyUnplayable(env, spotify, playlist, emptyList(), dead)
        FakeWorld.offers = FakeWorld.offers + dead.associate { it.track.id to Offer.PLAYABLE }
    }

    private fun news() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
    }

    /** From the tool's page to the answer: one taken out, one kept. */
    @Test
    fun fromUnplayableTracksToTheYes() {
        val before = ids()
        val (gone, kept) = old[1] to old[3]
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_all_playlists))
        click(s(R.string.unplayable_scan))
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        click(kept.title, substring = true)
        waitText(s(R.string.unplayable_keep))
        click(s(R.string.unplayable_keep))
        waitText(plural(R.plurals.unplayable_apply, 1, 1))
        click(gone.title, substring = true)
        waitText(s(R.string.unplayable_remove_only))
        click(s(R.string.unplayable_remove_only))
        click(plural(R.plurals.unplayable_apply, 1, 1))
        waitText(s(R.string.unplayable_confirm_title))
        val buttons = compose.onAllNodes(hasClickAction() and hasText(plural(R.plurals.unplayable_apply, 1, 1)))
        tap(buttons[buttons.fetchSemanticsNodes().size - 1], "yes")
        waitText(s(R.string.unplayable_done, 0, 1), ms = 20_000)
        assertEquals(before - gone.id, ids())
        assertEquals(mapOf(gone.id to true, kept.id to false), PlaysAgain.songs(env).associate { it.track.id to it.removed })

        // Weeks later both play: the one kept is where it was, the other is asked about.
        FakeWorld.offers = mapOf(gone.id to Offer.PLAYABLE, kept.id to Offer.PLAYABLE)
        old[2] = kept.copy(available = true)
        look()
        news()
        waitText(ask(entry().pairs.first { it.was.id == gone.id }))
        compose.onNodeWithTag("again_plays_${kept.id}").fetchSemanticsNode()
        snapshot("again-1-news-en")
        assertEquals("nothing changes without a yes", before - gone.id, ids())
        tap(compose.onNodeWithTag("again_yes_${gone.id}"), "yes")
        waitFor("back in its place", 20_000) { ids() == before }
        waitText(s(R.string.notices_back_done, gone.title), ms = 20_000)
        snapshot("again-2-yes-en")
        click(s(R.string.unplayable_undo))
        waitFor("out again", 20_000) { ids() == before - gone.id }
        waitText(ask(entry().pairs.first { it.was.id == gone.id }))
    }

    @Test
    fun aNoHoldsUntilAskMeAgain() {
        setLocale("it")
        val before = ids()
        takeOut(1, 3)
        look()
        news()
        val e = entry()
        waitText(ask(e.pairs[0]))
        snapshot("again-3-two-it")
        tap(compose.onNodeWithTag("again_no_${before[1]}"), "no to one")
        waitFor("one question left") { entry().pairs.map { it.was.id } == listOf(before[3]) }
        tap(compose.onNodeWithTag("again_no_${before[3]}"), "no to the other")
        waitText(s(R.string.notices_none))
        waitText(s(R.string.again_refused, 2))
        snapshot("again-4-refused-it")
        look()
        assertTrue("a no holds", PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.AGAIN })
        tap(compose.onNodeWithTag("again_ask"), "ask me again")
        waitText(s(R.string.again_yes_all))
        assertEquals(3, ids().size)
        tap(compose.onNodeWithTag("again_yes_all_${entry().id}"), "yes to all")
        waitFor("both in their places", 20_000) { ids() == before }
        waitText(s(R.string.notices_none))
    }

    @Test
    fun theVersionThatPlaysTakesThePlaceOfTheOneKept() {
        store.update { it.copy(settings = it.settings.copy(themeMode = "DARK")) }
        val before = ids()
        val now = before[3].removeSuffix("x")
        runBlocking { LibraryTools.leaveUnplayable(env, spotify, playlist.id, spotify.unplayable(env, playlist.id).first { it.index == 3 }, playlist.name) }
        FakeWorld.offers = mapOf(before[3] to Offer.UNAVAILABLE, now to Offer.PLAYABLE)
        look()
        news()
        waitText(ask(entry().pairs.single()))
        waitText(PlaysAgain.version(env, entry().pairs.single()))
        snapshot("again-5-replace-dark")
        tap(compose.onNodeWithTag("again_yes_${before[3]}"), "yes")
        waitFor("in its place", 20_000) { ids() == before.map { if (it == before[3]) now else it } }
        // The switch, on the same page.
        waitText(s(R.string.again_switch))
        click(s(R.string.again_switch))
        waitFor("off") { !store.data.settings.playsAgain }
        assertFalse("the weekly look is another switch", store.data.settings.unplayableCheck)
    }

    @Test
    fun theNotificationAsksAndIsAnsweredThere() {
        val before = ids()
        takeOut(1, 3)
        look()
        val e = entry()
        val noon = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis
        PlaylistNoticesWorker.tell(app, noon)
        waitFor("the question posted") { posted().size == 1 }
        val n = posted().single().notification
        assertEquals(listOf(app.getString(R.string.yes), app.getString(R.string.no)), n.actions.map { it.title.toString() })
        PlaylistNoticesWorker.tell(app, noon + 24 * 3_600_000L)
        assertEquals("told once", 1, posted().size)
        // The yes runs as work with a connection, which the emulator has not: the same steps, here.
        runBlocking { assertTrue(PlaysAgainWorker.answer(app, "spotify", playlist.id, playlist.name, listOf(before[1]), again = false)) }
        assertEquals(before - before[3], ids())
        waitFor("what came of it, in its place") { posted().singleOrNull()?.notification?.extras?.getCharSequence("android.text")?.toString() == app.getString(R.string.notices_back_done, old[1].title) }
        Notifications.playsAgain(app, e.copy(pairs = e.pairs.filter { it.was.id == before[3] }))
        waitFor("the other question") { posted().singleOrNull()?.notification?.actions?.size == 2 }
        posted().single().notification.actions[1].actionIntent.send()
        waitFor("no") { PlaysAgain.refused(env).map { it.track.id } == listOf(before[3]) }
        waitFor("the notification goes") { posted().isEmpty() }
        assertEquals("a no changes nothing", before - before[3], ids())
    }
}
