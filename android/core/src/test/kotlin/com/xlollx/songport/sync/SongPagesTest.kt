package com.xlollx.songport.sync

import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The link to the source's song in the review (#266): the song's own page, else the service's search for it, else none. */
class SongPagesTest {
    private val env = TestEnv()
    private val song = Track(id = "77", title = "Tall Grass", artists = listOf("Paper Owls"))

    @Before fun install() = Providers.install(Providers.engineFactories(), listOf(LocalFilesProvider, RulesProvider))
    @After fun clean() { env.dataDir.deleteRecursively() }

    private fun job(source: String, playlist: String = "p") = SyncJob("j", "J", PlaylistRef(source, playlist, "P"), PlaylistRef("tidal", "t", "T"))

    @Test fun theSongsOwnPage() {
        val page = SongPages.ofSource(env, job("spotify"), song.copy(id = "4abc"))!!
        assertEquals("https://open.spotify.com/track/4abc", page.url)
        assertEquals(true, page.exact)
        assertEquals(Providers.byId("spotify")!!.displayName, page.service)
        // Known by its id alone: the page needs nothing else.
        assertEquals("https://www.deezer.com/track/77", SongPages.of(env, Providers.byId("deezer"), Track("77", ""))!!.url)
    }

    @Test fun noPageAndNoSearchNoLink() {
        assertNull(SongPages.ofSource(env, job("local"), song))
        assertNull(SongPages.of(env, PlexProvider(), song))
        assertNull(SongPages.of(env, null, song))
        // The user's own file in a playlist is not on the service.
        assertNull(SongPages.of(env, Providers.byId("spotify"), song.copy(id = "spotify:local:Paper+Owls::Tall+Grass:200")))
    }

    @Test fun aServiceWithoutSongPagesIsSearched() {
        val jellyfin = JellyfinProvider()
        assertNull("not connected: no address", SongPages.of(env, jellyfin, song))
        env.tokens.set(jellyfin.id, Tokens(accessToken = "x", userName = "me", extra = mapOf("url" to "https://jf.lan")))
        val page = SongPages.of(env, jellyfin, song)!!
        assertEquals("https://jf.lan/web/#/search?query=Paper%20Owls%20Tall%20Grass", page.url)
        assertEquals(false, page.exact)
        assertNull("nothing to search for", SongPages.of(env, jellyfin, Track("77", "")))
    }

    @Test fun anAlbumIsNotOpenedAsASong() {
        val page = SongPages.of(env, Providers.byId("deezer"), song.copy(kind = Track.KIND_ALBUM))!!
        assertEquals(false, page.exact)
        assertEquals("https://www.deezer.com/search/Paper%20Owls%20Tall%20Grass", page.url)
    }

    @Test fun aFileOfAnAppleLibraryHasNoPage() {
        assertEquals("https://music.apple.com/song/1440857781", TrackLinks.url("apple", "1440857781"))
        assertNull(TrackLinks.url("apple", "i.abcDEF123"))
        assertEquals(false, SongPages.of(env, Providers.byId("apple"), song.copy(id = "i.abcDEF123"))!!.exact)
    }

    @Test fun aSongOfAListMadeByRulesOpensWhereItCameFrom() {
        val page = SongPages.of(env, RulesProvider, song.copy(id = "deezer|77"))!!
        assertEquals("https://www.deezer.com/track/77", page.url)
        assertEquals("Deezer", page.service)
    }

    /** The hub's ids are no service's: the song is searched on the service the group's songs come from. */
    @Test fun aMultiSyncsSongIsSearchedOnTheGroupsSource() {
        env.store.update { d ->
            d.copy(
                groups = listOf(SharedGroup("g", "Mix", "k", "k", "", transport = Invite.LOCAL, jobId = "d-deezer", twinId = "u-deezer")),
                jobs = listOf(
                    SyncJob("d-deezer", "Mix", PlaylistRef(SharedProvider.ID, "g", "Mix"), PlaylistRef("deezer", "1", "Mix"), linkedJobId = "u-deezer"),
                    SyncJob("u-deezer", "Mix", PlaylistRef("deezer", "1", "Mix"), PlaylistRef(SharedProvider.ID, "g", "Mix"), linkedJobId = "d-deezer"),
                    SyncJob("d-tidal", "Mix", PlaylistRef(SharedProvider.ID, "g", "Mix"), PlaylistRef("tidal", "2", "Mix")),
                ),
            )
        }
        val page = SongPages.ofSource(env, env.store.job("d-tidal")!!, song.copy(id = "t:paper owls|tall grass"))!!
        assertEquals("https://www.deezer.com/search/Paper%20Owls%20Tall%20Grass", page.url)
        assertEquals("Deezer", page.service)
        assertNull("a hub with no group", SongPages.ofSource(env, job(SharedProvider.ID, "gone"), song))
    }
}
