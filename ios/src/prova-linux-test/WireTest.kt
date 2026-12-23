package com.xlollx.songport.ios.prova

import com.xlollx.songport.ios.Sockets
import com.xlollx.songport.ios.failure
import com.xlollx.songport.net.NetError
import com.xlollx.songport.net.ServerAddresses
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

/** What the engine expects of a call: headers, limits of time, and the failure that says whether anything was sent. */
class WireTest {
    private fun <T> server(block: (MockWebServer) -> T): T { val s = MockWebServer(); s.start(); try { return block(s) } finally { s.shutdown() } }
    private fun ms(block: () -> Unit): Long { val t = java.lang.System.nanoTime(); block(); return (java.lang.System.nanoTime() - t) / 1_000_000 }

    @Test fun theServerSeesTheHeadersOkHttpSends() = server { s ->
        s.enqueue(MockResponse().setBody("è"))
        val r = OkHttpClient().newCall(Request.Builder().url(s.url("/a")).post("{}".toRequestBody("application/json".toMediaType())).build()).execute()
        assertEquals("è", r.body!!.string())
        val q = s.takeRequest()
        assertEquals(listOf("okhttp/4.12.0", "application/json; charset=utf-8", "2", "gzip", "localhost:${s.port}"),
            listOf("User-Agent", "Content-Type", "Content-Length", "Accept-Encoding", "Host").map { q.getHeader(it) })
        assertEquals("{}", q.body.readUtf8())
    }

    @Test fun aGzipAnswerIsOpened() = server { s ->
        val packed = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write("ciao".repeat(9000).encodeToByteArray()) } }.toByteArray()
        s.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(okio.Buffer().also { it.write(packed) }))
        val r = OkHttpClient().newCall(Request.Builder().url(s.url("/")).build()).execute()
        assertEquals("ciao".repeat(9000), r.body!!.string())
        assertEquals(null, r.header("Content-Encoding"))
    }

    @Test fun aSlowAnswerIsATimeoutThatIsNotSentElsewhere() = server { s ->
        s.enqueue(MockResponse().setBody("late").setBodyDelay(3, TimeUnit.SECONDS))
        val c = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        val took = ms {
            val e = assertFailsWith<java.net.SocketTimeoutException> { c.newCall(Request.Builder().url(s.url("/")).build()).execute() }
            assertFalse(ServerAddresses.unreachable(e))
        }
        assertTrue(took in 250..2_000, "$took ms")
    }

    @Test fun aRefusedConnectionAndAnUnknownNameSentNothing() {
        for (u in listOf("http://127.0.0.1:1/", "http://no-such-name.invalid/")) {
            val e = assertFailsWith<java.io.IOException> { OkHttpClient().newCall(Request.Builder().url(u).build()).execute() }
            assertTrue(ServerAddresses.unreachable(e), "$u: $e")
        }
        assertFailsWith<java.net.ConnectException> { Sockets.probe("127.0.0.1", 1, 500) }
    }

    /** A server that takes no more connections: the system answers nothing, as an address at home does from outside. */
    @Test fun anAddressThatDoesNotAnswerGivesUpInTheTimeGiven() {
        val s = FullServer()
        try {
            val took = ms {
                val e = assertFailsWith<java.net.SocketTimeoutException> { Sockets.probe("127.0.0.1", s.port, 400) }
                assertTrue(ServerAddresses.unreachable(e))
            }
            assertTrue(took in 350..2_000, "$took ms")
        } finally { s.close() }
    }

    @Test fun theSystemsErrorsAreTheOnesTheEngineKnows() {
        val nothingSent = mapOf(-1003L to true, -1004L to true, -1006L to true, -1009L to true, -1200L to true, -1202L to true, -1001L to false, -1005L to false, -999L to false, -1022L to false)
        for ((code, yes) in nothingSent) assertEquals(yes, ServerAddresses.unreachable(failure(code, "x")), "$code")
        assertEquals(NetError.Kind.TIMEOUT, NetError.kind(failure(-1001, "x")))
        assertEquals(NetError.Kind.OFFLINE, NetError.kind(failure(-1009, "x")))
        assertEquals(NetError.Kind.UNREACHABLE, NetError.kind(failure(-1004, "x")))
        assertEquals(ServerAddresses.Why.TIMEOUT, ServerAddresses.whyOf(failure(-1001, "x")))
        assertEquals(ServerAddresses.Why.REFUSED, ServerAddresses.whyOf(failure(-1004, "x")))
    }
}
