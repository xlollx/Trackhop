package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.sync.QuotaMeter
import com.xlollx.songport.sync.Signature
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Reading a playlist's description and changing it, per service (the sentence "Synced with Trackhop"
 * is put on after what is there, see sync/Signature): what is asked, what is sent, and that an empty
 * description really goes out.
 */
class SpotifyDescriptionContractTest : ContractTest() {
    private val sp = SpotifyProvider()
    private val api = "api.spotify.com"

    @Before fun signIn() {
        BuildDefaults.values = mapOf("SPOTIFY_CLIENT_ID" to "cid123")
        env.tokens.set("spotify", Tokens(accessToken = "AT1", refreshToken = "RT1", userId = "me_user", userName = "Me"))
    }

    @Test fun theDescriptionIsReadAsSpotifyEscapesItAndWrittenBackAsTheTextWas() = runBlocking {
        assertTrue(sp.canSetDescription)
        json("""{"name":"Road trip","description":"Rock &amp; Roll &#x27;n&#x27; roll &#x2F; more"}""")
        json("{}")
        val raw = sp.playlistDescription(env, "PL1")
        assertEquals("Rock &amp; Roll &#x27;n&#x27; roll &#x2F; more", raw)
        val text = Signature.sign(sp.writableDescription(raw!!)!!)
        sp.setDescription(env, "PL1", text)
        val g = next()
        assertCall(g, "GET", api, "/v1/playlists/PL1")
        assertEquals("name,description", g.query("fields"))
        val p = next()
        assertCall(p, "PUT", api, "/v1/playlists/PL1")
        // Not escaped a second time, and nothing else sent.
        assertEquals("""{"description":${q("Rock & Roll 'n' roll / more\n\nSynced with Trackhop")}}""", p.bodyText())
        noMoreRequests()
    }

    @Test fun noDescriptionIsAnEmptyOneWhenThePlaylistWasRead() = runBlocking {
        json("""{"name":"Road trip","description":null}""")
        assertEquals("", sp.playlistDescription(env, "PL1"))
    }

    @Test fun aReplyThatDoesNotNameThePlaylistIsNoDescription() = runBlocking {
        json("""{"description":"Something"}""")
        assertNull(sp.playlistDescription(env, "PL1"))
    }

    @Test fun anEmptyDescriptionIsSentNotLeftOut() = runBlocking {
        json("{}")
        sp.setDescription(env, "PL1", "")
        val p = next()
        assertCall(p, "PUT", api, "/v1/playlists/PL1")
        assertEquals("""{"description":""}""", p.bodyText())
    }

    @Test fun aRefusalIsAnError() = runBlocking {
        json("""{"error":{"status":403,"message":"You cannot edit this playlist"}}""", 403)
        try { sp.setDescription(env, "PL1", "x"); fail() } catch (e: ProviderException) { assertEquals(403, e.code) }
    }
}

class YouTubeDescriptionContractTest : ContractTest() {
    private val yt = YouTubeProvider()
    private val api = "www.googleapis.com"

    @Before fun signIn() {
        BuildDefaults.values = mapOf("GOOGLE_CLIENT_ID" to "gcid.apps.googleusercontent.com")
        env.tokens.set("youtube", Tokens("YA1", "YR1", userId = "UCme", userName = "Me"))
    }

    private val current = """{"items":[{"kind":"youtube#playlist","id":"PL1","snippet":{"title":"Old","description":"My mix","defaultLanguage":"it",
        "tags":["a","b"],"channelId":"UCme","thumbnails":{}},"status":{"privacyStatus":"private"}}]}"""

    @Test fun theDescriptionIsReadForOneUnitOfQuota() = runBlocking {
        assertTrue(yt.canSetDescription)
        json(current)
        assertEquals("My mix", yt.playlistDescription(env, "PL1"))
        val g = next()
        assertCall(g, "GET", api, "/youtube/v3/playlists")
        assertEquals("snippet", g.query("part")); assertEquals("PL1", g.query("id"))
        assertEquals(1L, QuotaMeter.used(env.store.data, "youtube"))
    }

    @Test fun aListWithNoItemIsNoDescription() = runBlocking {
        json("""{"items":[]}""")
        assertNull(yt.playlistDescription(env, "PLgone"))
    }

    @Test fun theWriteKeepsTheTitleTheLanguageAndTheTags() = runBlocking {
        json(current); json("""{"id":"PL1"}""")
        yt.setDescription(env, "PL1", "My mix\n\nSynced with Trackhop")
        next()
        val p = next()
        assertCall(p, "PUT", api, "/youtube/v3/playlists")
        assertEquals("snippet", p.query("part"))
        val s = p.jsonBody()["snippet"]
        assertEquals("Old", s["title"].str)
        assertEquals("My mix\n\nSynced with Trackhop", s["description"].str)
        assertEquals("it", s["defaultLanguage"].str)
        assertEquals("""["a","b"]""", s["tags"].toString())
        assertEquals("PL1", p.jsonBody()["id"].str)
        assertEquals("a read and a write", 1L + 50L, QuotaMeter.used(env.store.data, "youtube"))
    }

    @Test fun anEmptyDescriptionIsSentNotLeftOut() = runBlocking {
        json(current); json("""{"id":"PL1"}""")
        yt.setDescription(env, "PL1", "")
        next()
        val s = next().jsonBody()["snippet"]
        assertEquals("", s["description"].str)
        assertEquals("Old", s["title"].str)
    }

    @Test fun theSentenceWaitsOnceAQuarterOfTheDaysQuotaIsGone() = runBlocking {
        QuotaMeter.add(env, "youtube", 2_450)
        try { yt.playlistDescription(env, "PL1"); fail() } catch (e: ProviderException) { assertEquals(0, e.code) }
        try { yt.setDescription(env, "PL1", "x"); fail() } catch (e: ProviderException) { assertEquals(0, e.code) }
        noMoreRequests()
        assertEquals("nothing was counted", 2_450L, QuotaMeter.used(env.store.data, "youtube"))
    }

    @Test fun theSentenceGoesWhileTheQuotaHasRoom() = runBlocking {
        QuotaMeter.add(env, "youtube", 2_000)
        json(current)
        assertNotNull(yt.playlistDescription(env, "PL1"))
    }
}

class TidalDescriptionContractTest : ContractTest() {
    private val td = TidalProvider()
    private val api = "openapi.tidal.com"

    @Before fun signIn() {
        TidalProvider.clearCaches()
        BuildDefaults.values = mapOf("TIDAL_CLIENT_ID" to "tcid")
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
    }

    @Test fun theDescriptionIsReadFromTheAttributes() = runBlocking {
        assertTrue(td.canSetDescription)
        json("""{"data":{"id":"P","type":"playlists","attributes":{"name":"Road","description":"Mine"}}}""")
        assertEquals("Mine", td.playlistDescription(env, "P"))
        val g = next()
        assertCall(g, "GET", api, "/v2/playlists/P")
        assertEquals("IT", g.query("countryCode"))
    }

    @Test fun aReplyWithNoNameIsNoDescription() = runBlocking {
        json("""{"data":{"id":"P","type":"playlists","attributes":{}}}""")
        assertNull(td.playlistDescription(env, "P"))
        json("""{"data":{"id":"P","type":"playlists","attributes":{"name":"Road"}}}""")
        assertEquals("", td.playlistDescription(env, "P"))
    }

    @Test fun theWriteSendsTheDescriptionAlone() = runBlocking {
        repeat(2) { server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(204)) }
        td.setDescription(env, "P", "Mine\n\nSynced with Trackhop")
        td.setDescription(env, "P", "")
        val a = next()
        assertCall(a, "PATCH", api, "/v2/playlists/P")
        assertEquals("P", a.jsonBody()["data"]["id"].str)
        assertEquals("playlists", a.jsonBody()["data"]["type"].str)
        assertEquals("Mine\n\nSynced with Trackhop", a.jsonBody()["data"]["attributes"]["description"].str)
        assertNull("the name is not in it", a.jsonBody()["data"]["attributes"]["name"].str)
        assertEquals("empty goes out", "", next().jsonBody()["data"]["attributes"]["description"].str)
    }
}

class DeezerDescriptionContractTest : ContractTest() {
    private val dz = DeezerProvider()
    private val api = "api.deezer.com"

    @Before fun signIn() {
        env.tokens.set("deezer", Tokens(accessToken = "DZTOKEN", userId = "42", userName = "Me"))
    }

    @Test fun theDescriptionIsReadFromThePlaylist() = runBlocking {
        assertTrue(dz.canSetDescription)
        json("""{"id":9,"title":"Road","description":"Mine"}""")
        assertEquals("Mine", dz.playlistDescription(env, "9"))
        assertCall(next(), "GET", api, "/playlist/9")
        json("""{"id":9,"title":"Road"}""")
        assertEquals("", dz.playlistDescription(env, "9"))
        json("""{"id":9}""")
        assertNull("no title: not the playlist", dz.playlistDescription(env, "9"))
    }

    @Test fun theWriteSendsTheDescriptionAsAParameter() = runBlocking {
        json("true"); json("true")
        dz.setDescription(env, "9", "Mine\n\nSynced with Trackhop")
        dz.setDescription(env, "9", "")
        val a = next()
        assertCall(a, "POST", api, "/playlist/9")
        assertEquals("Mine\n\nSynced with Trackhop", a.query("description"))
        val b = next()
        assertEquals("empty goes out", "", b.query("description"))
        assertEquals("the key is there", listOf(""), b.queryAll("description"))
    }

    @Test fun aNewPlaylistGetsItsDescriptionInASecondCall() = runBlocking {
        json("""{"id":908622995}"""); json("true")
        assertEquals("908622995", dz.createPlaylist(env, "Road", "Mine\n\nSynced with Trackhop").id)
        assertEquals("Road", next().query("title"))
        val d = next()
        assertCall(d, "POST", api, "/playlist/908622995")
        assertEquals("Mine\n\nSynced with Trackhop", d.query("description"))
    }

    @Test fun aNewPlaylistWithNoDescriptionAsksForNothingMore() = runBlocking {
        json("""{"id":908622995}""")
        dz.createPlaylist(env, "Road", "")
        next()
        noMoreRequests()
    }

    @Test fun aDescriptionTheServiceRefusesDoesNotLoseThePlaylist() = runBlocking {
        json("""{"id":908622995}""")
        json("""{"error":{"type":"DataException","message":"no data","code":800}}""")
        assertEquals("908622995", dz.createPlaylist(env, "Road", "Mine").id)
        assertTrue(env.logs.any { "description not set" in it })
    }
}

class PlexDescriptionContractTest : ContractTest() {
    private val plex = PlexProvider()
    private val host = "plex.lan"

    @Before fun signIn() {
        env.tokens.set("plex", Tokens("OWNER", userName = "plex.lan:32400", extra = mapOf("url" to "https://plex.lan:32400", "machine" to "MACH")))
    }

    @Test fun theSummaryIsTheDescription() = runBlocking {
        assertTrue(plex.canSetDescription)
        json("""{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"7","title":"Road","summary":"Mine"}]}}""")
        assertEquals("Mine", plex.playlistDescription(env, "7"))
        assertCall(next(), "GET", host, "/playlists/7")
        json("""{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"7","title":"Road"}]}}""")
        assertEquals("", plex.playlistDescription(env, "7"))
        json("""{"MediaContainer":{"size":0}}""")
        assertNull("no playlist in the reply", plex.playlistDescription(env, "7"))
    }

    @Test fun theWriteSetsTheSummary() = runBlocking {
        repeat(2) { json("""{"MediaContainer":{"size":0}}""") }
        plex.setDescription(env, "7", "Mine\n\nSynced with Trackhop")
        plex.setDescription(env, "7", "")
        val a = next()
        assertCall(a, "PUT", host, "/playlists/7")
        assertEquals("Mine\n\nSynced with Trackhop", a.query("summary"))
        assertEquals("empty goes out", listOf(""), next().queryAll("summary"))
        assertFalse(env.logs.any { "OWNER" in it })
    }
}
