package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Where a music link that arrives opens, on the service the person picked once. Every host is a small server here. */
class OpenOnTest {
    private val env = ContractEnv()
    private val server = MockWebServer()
    private val asked = ArrayList<String>()
    /** What song.link answers; null: it does not know the song. */
    private var odesli: String? = null

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val host = request.getHeader("X-Was").orEmpty()
                synchronized(asked) { asked += host }
                return when (host) {
                    "api.song.link" -> odesli?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                    "api.deezer.com" -> MockResponse().setBody("""{"id":7,"title":"Blue Kettle","duration":200,"artist":{"name":"Mira Holt"},"album":{"title":"Steam"}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val to = server.url("/")
        Http.rewrite = { r -> r.newBuilder().header("X-Was", r.url.host).url(r.url.newBuilder().scheme("http").host(to.host).port(to.port).build()).build() }
    }

    @After fun stop() { Http.rewrite = null; Providers.testDoubles = emptyList(); server.shutdown() }

    private fun find(text: String, service: String) = runBlocking { OpenOn.find(env, text, service) }

    @Test fun aLinkOfThatServiceOpensAsItIsAndAsksNobody() {
        assertEquals(OpenOn.Place("https://open.spotify.com/track/abc123?si=x", OpenOn.How.SAME), find("Listen: https://open.spotify.com/track/abc123?si=x", "spotify"))
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk", find("https://youtu.be/abcdefghijk", "ytm")?.url)
        assertEquals("https://music.apple.com/it/album/steam/12?i=34", find("https://music.apple.com/it/album/steam/12?i=34", "apple")?.url)
        assertEquals("https://www.deezer.com/en/playlist/55", find("https://www.deezer.com/en/playlist/55", "deezer")?.url)
        assertTrue(asked.isEmpty())
    }

    @Test fun anAddressThatOnlyMentionsTheServiceIsNotOpened() {
        assertEquals("https://open.spotify.com/track/abc123", find("https://bad.example/?u=open.spotify.com/track/abc123", "spotify")?.url)
        assertEquals("https://www.deezer.com/playlist/55", find("https://bad.example/deezer.com/playlist/55", "deezer")?.url)
    }

    @Test fun theVerySongWhereSongLinkKnowsIt() {
        odesli = """{"linksByPlatform":{"tidal":{"url":"https://listen.tidal.com/track/987"}}}"""
        assertEquals(OpenOn.Place("https://tidal.com/browse/track/987", OpenOn.How.SONG), find("https://www.deezer.com/track/7", "tidal"))
    }

    @Test fun elseTheSearchWithItsNameNeverAnotherSong() {
        val p = find("https://www.deezer.com/track/7", "bandcamp")!!
        assertEquals(OpenOn.How.SEARCH, p.how)
        assertEquals("Mira Holt Blue Kettle", p.url.toHttpUrl().queryParameter("q"))
        assertEquals("Blue Kettle", p.song?.title)
    }

    @Test fun theAccountOfThatServiceIsAskedBeforeTheSearchPage() {
        val tidal = object : MusicProvider by MemoryService("tidal") {
            override val requiresAuth = true
            override suspend fun search(ctx: Env, track: Track) = listOf(Track("1", "Another Kettle", listOf("Mira Holt"), "Steam", 90_000), Track("42", "Blue Kettle", listOf("Mira Holt"), "Steam", 200_000))
            override fun trackUrl(ctx: Env, trackId: String) = "https://tidal.com/browse/track/$trackId"
        }
        Providers.testDoubles = listOf(tidal)
        val p = find("https://www.deezer.com/track/7", "tidal")!!
        assertEquals("https://tidal.com/browse/track/42" to OpenOn.How.SONG, p.url to p.how)
    }

    @Test fun aPlaylistOpensThereOnlyIfASyncKeepsItThere() {
        val there = "37i9dQZF1DX0000000000A"
        val job = SyncJob(id = "j", name = "Mix", source = PlaylistRef("deezer", "55"), target = PlaylistRef("spotify_bridge", there), enabled = true, lastRunEpoch = 1)
        val ref = PlaylistLinks.Ref("deezer", "55")
        assertEquals(OpenOn.Place("https://open.spotify.com/playlist/$there", OpenOn.How.PLAYLIST), OpenOn.playlist(StoreData(jobs = listOf(job)), "https://www.deezer.com/playlist/55", ref, "spotify"))
        assertNull(OpenOn.playlist(StoreData(jobs = listOf(job)), "https://www.deezer.com/playlist/55", ref, "tidal"))
        assertNull(find("https://www.deezer.com/playlist/55", "spotify"))
        // Not there: the link goes on as if no service had been picked.
        assertTrue(OpenOn.takes(StoreData(jobs = listOf(job)), "https://www.deezer.com/playlist/55", "spotify"))
        assertFalse(OpenOn.takes(StoreData(jobs = listOf(job)), "https://www.deezer.com/playlist/55", "tidal"))
        assertFalse(OpenOn.takes(StoreData(), "https://www.deezer.com/track/7", ""))
        assertTrue(asked.isEmpty())
    }

    @Test fun nothingWithoutAChoiceOrALink() {
        assertNull(find("https://www.deezer.com/track/7", ""))
        assertNull(find("https://www.deezer.com/track/7", "nope"))
        assertNull(find("just words", "spotify"))
        assertTrue(asked.isEmpty())
    }

    /** Every service that can be picked has a name and a search page, once. */
    @Test fun theChoices() {
        assertEquals(OpenOn.CHOICES.size, OpenOn.CHOICES.distinctBy { it.id }.size)
        assertEquals("Spotify", OpenOn.choice("spotify")?.name)
    }
}
