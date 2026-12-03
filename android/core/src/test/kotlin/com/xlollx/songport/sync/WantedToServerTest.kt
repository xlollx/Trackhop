package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Send to my Trackhop server", the phone's side: the body, the call and failures that stay quiet, against a stand-in server. */
class WantedToServerTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown(); com.xlollx.songport.net.ServerAddresses.reset() }

    private fun data() = StoreData(
        jobs = listOf(SyncJob("a", "Jelly", PlaylistRef("spotify", "p", "P"), PlaylistRef("jellyfin", "t", "T"))),
        reports = listOf(SyncReport("r", "a", "Jelly", 1_780_000_000_000L, 1000, sourceCount = 3, unmatched = listOf("x"),
            unmatchedTracks = listOf(Track("sp1", "Hey Jude", listOf("The Beatles"), "Past Masters", 431000, "GBUM71029601"), Track("sp2", "Karma Police", listOf("Radiohead"))))),
        settings = Settings(wantedSendToServer = true),
    )

    private fun base() = server.url("/").toString()

    @Test fun sendsTheMissingEntriesWithTheTokenToTheImportCall() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"origin":"app","received":2,"kept":2}"""))
        val r = WantedToServer.send(base(), "th_tok", Wanted.list(data()))
        assertEquals(WantedToServer.Result.Sent(2), r)
        val req = server.takeRequest()
        assertEquals("POST /api/v1/wanted/import", "${req.method} ${req.path}")
        assertEquals("Bearer th_tok", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("\"title\":\"Hey Jude\"") && body.contains("\"isrc\":\"GBUM71029601\"") && body.contains("Karma Police"))
    }

    @Test fun whatWasTickedAsGotIsNotSent() {
        val wants = Wanted.list(data()).map { if (it.title == "Hey Jude") it.copy(got = true) else it }
        val body = WantedToServer.body(wants).toString()
        assertTrue(body, !body.contains("Hey Jude") && body.contains("Karma Police"))
    }

    @Test fun neverMoreThanTheServerTakes() {
        val many = (0 until Wanted.MAX_IMPORT + 10).map { i -> Wanted.list(data()).first().copy(title = "t$i") }
        val tracks = WantedToServer.body(many)["tracks"] as kotlinx.serialization.json.JsonArray
        assertEquals(Wanted.MAX_IMPORT, tracks.size)
    }

    @Test fun refusalsAndAnUnreachableServerAreFailuresNotErrors() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Send the API token"}"""))
        assertTrue(WantedToServer.send(base(), "x", emptyList()) is WantedToServer.Result.Failed)
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue((WantedToServer.send(base(), "x", emptyList()) as WantedToServer.Result.Failed).why.contains("too old"))
        server.enqueue(MockResponse().setResponseCode(413).setBody("""{"error":"Too many tracks"}"""))
        assertTrue((WantedToServer.send(base(), "x", emptyList()) as WantedToServer.Result.Failed).why.contains("Too many"))
        val url = base(); server.shutdown()
        assertTrue(WantedToServer.send(url, "x", emptyList()) is WantedToServer.Result.Failed)
    }

    /** 3/12: "Send this list to a folder on your server" sends now, to the server of "Coordinate with my server"; not linked, it says so (null). */
    @Test fun sendNowGoesToTheLinkedServerAndSaysWhetherItHasAFolder() = runBlocking {
        val env = com.xlollx.songport.contract.ContractEnv()
        env.store.update { data() }
        assertEquals(null, WantedToServer.sendNow(env, env.store.data))
        assertEquals(0, server.requestCount)
        ServerLocks.save(env, ServerLocks.Config(base(), "th_tok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"origin":"app:x","received":2,"kept":2,"folder":false}"""))
        assertEquals(WantedToServer.Result.Sent(2, folder = false), WantedToServer.sendNow(env, env.store.data))
        val req = server.takeRequest()
        assertEquals("POST /api/v1/wanted/import", "${req.method} ${req.path}")
        assertEquals("Bearer th_tok", req.getHeader("Authorization"))
        assertTrue(req.body.readUtf8().contains("Karma Police"))
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(WantedToServer.Kind.TOKEN, (WantedToServer.sendNow(env, env.store.data) as WantedToServer.Result.Failed).kind)
    }
}
