package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Redact
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Send the log to my server", the phone's side: the body, the call, the opt-in and the quiet failures, against a stand-in server. */
class LogsToServerTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() }; LogsToServer.reset() }
    @After fun tearDown() { server.shutdown(); com.xlollx.songport.net.ServerAddresses.reset() }

    private fun base() = server.url("/").toString().trimEnd('/')
    private fun envWithServer(on: Boolean): ContractEnv = ContractEnv().also { env ->
        ServerLocks.save(env, ServerLocks.Config(base(), "th_abcdefghijklmnopqrstuvwxyz"))
        env.store.updateSettings { it.copy(logsToServer = on) }
    }

    @Test fun sendsTheReportWithTheTokenToTheDeviceLogsCall() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"device":"abcd1234","size":12}"""))
        val r = LogsToServer.send(base(), "th_tok", "Trackhop 2.2\nLog:\n  line", "abcd1234", "Pixel 8", LogsToServer.Trigger.FAILED_SYNC)
        assertEquals(LogsToServer.Result.Sent(12), r)
        val req = server.takeRequest()
        assertEquals("POST /api/v1/device-logs", "${req.method} ${req.path}")
        assertEquals("Bearer th_tok", req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("abcd1234", body["device"]!!.jsonPrimitive.content)
        assertEquals("Pixel 8", body["name"]!!.jsonPrimitive.content)
        assertEquals("failed-sync", body["trigger"]!!.jsonPrimitive.content)
        assertEquals("Trackhop 2.2\nLog:\n  line", body["log"]!!.jsonPrimitive.content)
    }

    // The same cleaning as the report: the server's own address and token, even if a report let them through.
    @Test fun theSameRedactionAsTheReportIsAppliedBeforeAnythingLeaves() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val text = "GET ${base()}/api/v1/status failed, Authorization: Bearer th_abcdefghijklmnopqrstuvwxyz, user a.b@example.org, http://192.168.1.20:4533/rest?u=bob&t=abc123&s=salt"
        LogsToServer.send(base(), "th_abcdefghijklmnopqrstuvwxyz", text, "d", "P")
        val sent = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["log"]!!.jsonPrimitive.content
        assertEquals(Redact.text(text, listOf(base(), "th_abcdefghijklmnopqrstuvwxyz")), sent)
        assertFalse(sent, sent.contains("th_abc") || sent.contains("192.168") || sent.contains("a.b@example.org") || sent.contains(server.hostName + ":" + server.port))
    }

    @Test fun aLongReportKeepsItsStartAndItsNewestLines() {
        val head = "Trackhop 2.2\nConnectors:\n"
        val text = head + (1..60_000).joinToString("\n") { "2026-12-01 10:00:00 [engine] line $it" }
        val cut = LogsToServer.fit(text)
        assertTrue(cut.length <= LogsToServer.MAX_CHARS + 100)
        assertTrue(cut.startsWith("Trackhop 2.2"))
        assertTrue(cut.endsWith("line 60000"))
        assertTrue(cut.contains("characters left out"))
        assertEquals("short", LogsToServer.fit("short"))
    }

    @Test fun nothingIsSentUnlessTheOptionIsOnAndTheServerIsSetUp() = runBlocking {
        val off = envWithServer(false)
        assertNull(LogsToServer.afterFailedSync(off, off.store.data, "P", { error("not asked for") }))
        val none = ContractEnv().also { e -> e.store.updateSettings { it.copy(logsToServer = true) } }
        assertNull(LogsToServer.afterFailedSync(none, none.store.data, "P", { error("not asked for") }))
        assertEquals(0, server.requestCount)
    }

    @Test fun afterAFailedSyncItSendsOnceThenWaits() = runBlocking {
        val env = envWithServer(true)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"size":5}"""))
        assertTrue(LogsToServer.afterFailedSync(env, env.store.data, "P", { "report" }, now = 1_000_000L) is LogsToServer.Result.Sent)
        // The next failure of a batch, a minute later: held back.
        assertNull(LogsToServer.afterFailedSync(env, env.store.data, "P", { error("not asked for") }, now = 1_060_000L))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(LogsToServer.afterFailedSync(env, env.store.data, "P", { "report" }, now = 1_000_000L + LogsToServer.MIN_GAP_MS) is LogsToServer.Result.Sent)
        assertEquals(2, server.requestCount)
        assertEquals("failed-sync", Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["trigger"]!!.jsonPrimitive.content)
    }

    @Test fun onDemandNeedsNoOptionAndSaysManual() = runBlocking {
        val env = envWithServer(false)
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(LogsToServer.now(env, "report", "P") is LogsToServer.Result.Sent)
        assertEquals("manual", Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["trigger"]!!.jsonPrimitive.content)
        assertNull(LogsToServer.now(ContractEnv(), "report", "P"))
    }

    @Test fun failuresAreOneLogLineNeverAnError() = runBlocking {
        val env = envWithServer(true)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Send the API token"}"""))
        assertTrue(LogsToServer.afterFailedSync(env, env.store.data, "P", { "r" }, now = 5_000_000L) is LogsToServer.Result.Failed)
        assertTrue(env.logs.toString(), env.logs.any { it.startsWith("[server] log not sent: the token is not the server's") })
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue((LogsToServer.send(base(), "x", "r", "d") as LogsToServer.Result.Failed).why.contains("too old"))
        server.enqueue(MockResponse().setResponseCode(413).setBody("""{"error":"Too big"}"""))
        assertTrue((LogsToServer.send(base(), "x", "r", "d") as LogsToServer.Result.Failed).why.contains("Too big"))
        val url = base(); server.shutdown()
        assertTrue(LogsToServer.send(url, "x", "r", "d") is LogsToServer.Result.Failed)
    }
}
