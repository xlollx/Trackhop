package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.IBroadcastProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.NewWrites
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SongMarks
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.ui.Connections
import com.xlollx.songport.ui.MarksKept
import com.xlollx.songport.ui.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Stars and plays from one home server to another (Tools), and iBroadcast's writing that is off until turned on (Accounts). */
@RunWith(AndroidJUnit4::class)
class HomeServersFlowTest : FlowTest() {
    private val written = java.util.Collections.synchronizedList(ArrayList<String>())

    private fun song(id: String, title: String, artist: String, stars: Int, plays: Int) = SongMarks.Marked(Track(id, title, listOf(artist), "Ferries", 200_000), stars, plays)

    private inner class From : SubsonicProvider() {
        val songs = listOf(song("1", "Slow Harbour", "Velmora", 4, 9), song("2", "Two Lanterns", "Paper Owls", 5, 6), song("3", "Nowhere Else", "Mira Tolle", 3, 1))
        override suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit) = songs
        override suspend fun markedAlbums(ctx: Env) = emptyList<SongMarks.Marked>()
    }

    private inner class To : JellyfinProvider() {
        val songs = listOf(song("j1", "Slow Harbour", "Velmora", 0, 0), song("j2", "Two Lanterns", "Paper Owls", 2, 1))
        override suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit) = songs
        override suspend fun markedAlbums(ctx: Env) = emptyList<SongMarks.Marked>()
        override suspend fun marked(ctx: Env, id: String, album: Boolean) = songs.first { it.track.id == id }
        override suspend fun markStars(ctx: Env, id: String, stars: Int) { written += "$id $stars stars" }
        override suspend fun markPlays(ctx: Env, id: String, plays: Int) { written += "$id $plays plays" }
    }

    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf("subsonic", "jellyfin", "ibroadcast") + it.connectors) }

    @Before fun servers() {
        MarksKept.clear()
        written.clear()
        val from = From(); val to = To()
        Providers.install(
            listOf(FakeWorld.spotify, FakeWorld.deezer).map { p -> Providers.Factory(p.serviceId) { slot -> if (slot.isEmpty()) p else p.copyFor(slot) } } +
                listOf(Providers.Factory("subsonic") { from }, Providers.Factory("jellyfin") { to }, Providers.Factory("ibroadcast") { IBroadcastProvider(it) }),
        )
        for (id in listOf("subsonic", "jellyfin")) app.env.tokens.set(id, Tokens("t", userId = "u", userName = "me", extra = mapOf("url" to "https://music.example.org")))
        app.env.tokens.set("ibroadcast", Tokens("t", refreshToken = "r", expiresAt = Long.MAX_VALUE, userName = "me"))
        NewWrites.allow(app.env, IBroadcastProvider(), false)
        Connections.invalidate()
    }

    @After fun signedOut() {
        listOf("subsonic", "jellyfin", "ibroadcast").forEach { app.env.tokens.clear(it) }
        NewWrites.allow(app.env, IBroadcastProvider(), false)
        MarksKept.clear()
    }

    private fun look(l: ThemeMode) { store.update { it.copy(settings = it.settings.copy(themeMode = l.name)) }; store.flush() }

    private fun openMarks() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.marks_title))
        waitText(s(R.string.marks_own))
    }

    @Test fun thePreviewComesFirstAndOnlyItsSongsAreWritten() {
        openMarks()
        waitText(s(R.string.marks_stars_unseen, "Jellyfin"))
        tap(scrollTo(compose.onNode(hasTestTag("marks_plays"))), "Play counts")
        click(s(R.string.marks_look))
        waitText(s(R.string.marks_would, "Jellyfin", 2))
        assertTrue("written by a preview: $written", written.isEmpty())
        assertTrue(exists("Velmora", substring = true))
        tap(scrollTo(compose.onNode(hasTestTag("marks_write"))), "Write")
        waitText(s(R.string.marks_done, "Jellyfin", 2))
        assertEquals("Two Lanterns has its own", listOf("j1 4 stars", "j1 9 plays"), written.toList())
    }

    @Test fun withOneServerTheToolIsNotThere() {
        app.env.tokens.clear("subsonic")
        Connections.invalidate()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        assertFalse(exists(s(R.string.marks_title)))
    }

    private fun writing() = compose.onNode(isToggleable() and hasText(s(R.string.new_writes_title, "iBroadcast")))

    private fun openAccount() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitListed(s(R.string.new_writes_title, "iBroadcast"))
    }

    @Test fun iBroadcastIsWrittenToOnlyOnceTurnedOn() {
        openAccount()
        scrollTo(writing()).assertIsOff()
        tap(writing(), "Write likes and stars")
        waitFor("turned on") { NewWrites.allowed(app.env, IBroadcastProvider()) }
        writing().assertIsOn()
    }

    private fun shots(l: ThemeMode) {
        val n = l.name.lowercase()
        look(l)
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        scrollTo(compose.onNode(hasText(s(R.string.marks_title))))
        Thread.sleep(500); snapshot("marks-1-tools-$n")
        click(s(R.string.marks_title))
        waitText(s(R.string.marks_own))
        Thread.sleep(500); snapshot("marks-2-page-$n")
        tap(scrollTo(compose.onNode(hasTestTag("marks_plays"))), "Play counts")
        click(s(R.string.marks_look))
        waitText(s(R.string.marks_would, "Jellyfin", 2))
        scrollTo(compose.onNode(hasTestTag("marks_write")))
        Thread.sleep(500); snapshot("marks-3-preview-$n")
        tap(compose.onNode(hasTestTag("marks_write")), "Write")
        waitText(s(R.string.marks_done, "Jellyfin", 2))
        scrollTo(compose.onNode(hasText(s(R.string.marks_done, "Jellyfin", 2))))
        Thread.sleep(500); snapshot("marks-4-done-$n")
        openAccount()
        scrollTo(writing())
        Thread.sleep(500); snapshot("marks-5-ibroadcast-$n")
    }

    @Test fun light() = shots(ThemeMode.LIGHT)
    @Test fun dark() = shots(ThemeMode.DARK)
}
