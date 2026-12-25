package com.xlollx.songport.ytmbridge

import com.xlollx.songport.diycases.CasePlayer
import okhttp3.Interceptor
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The bench of the do-it-yourself connector is as good as its truth: here its case is played to the connector we wrote by hand. */
class DiyCasesTest {
    @Test fun youTubeMusic() {
        val case = CasePlayer("ytmusic", "X-Test-Original-Host", setOf("context"))
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = if (request.method == "GET" && request.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<script>ytcfg.set({"VISITOR_DATA":"CgtWSVNJVE9SX0lE","INNERTUBE_CLIENT_VERSION":"1.20251020.01.00"});</script>""") else case.answer(request)
        }
        server.start()
        try {
            val base = server.url("/")
            val client = YtmClient(object : YtmHost {
                override fun cookies() = "SAPISID=sapi-123; SID=sid; __Secure-3PAPISID=sapi-123"
                override val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0.0.0"
                override val interceptor = Interceptor { chain ->
                    val u = chain.request().url
                    chain.proceed(chain.request().newBuilder().url(u.newBuilder().scheme("http").host(base.host).port(base.port).build()).header("X-Test-Original-Host", u.host).build())
                }
                override val web: YtmWebTransport? = null
                override val verification = object : YtmVerificationStore {
                    override fun until() = 0L
                    override fun seen() = 0L
                    override fun level() = 0
                    override fun html(): String? = null
                    override fun save(until: Long, seen: Long, level: Int, html: String) {}
                    override fun clear() {}
                }
                override val signInAgain = "sign in again"
                override val blockedHint: String? = null
                override val channel: String? = null
                override fun log(message: String) {}
            })
            fun <T> read(what: () -> T): T = try { what() } catch (e: BridgeException) { throw AssertionError((case.unknown.distinct() + e.message).joinToString("\n")) }
            val lists = read { client.playlists() }.map { CasePlayer.Read(it.id, it.name, count = it.count) }
            val songs = read { client.tracks(case.opened) }.map { CasePlayer.Read(it.id, it.title, it.artists, it.durationMs.takeIf { ms -> ms > 0 }) }
            assertEquals("", case.check(lists, songs).joinToString("\n"))
        } finally { server.shutdown() }
    }
}
