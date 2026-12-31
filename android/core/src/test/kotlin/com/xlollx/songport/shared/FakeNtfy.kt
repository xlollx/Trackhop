package com.xlollx.songport.shared

import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest

/**
 * An ntfy server in memory, as much of it as a group uses: publishing a message to a topic (4 KB at
 * most) and polling a topic since a time or from the start, with messages kept [retentionS] seconds
 * on [now]'s clock (ntfy.sh: 12 hours).
 */
class FakeNtfy(private val now: () -> Long, private val retentionS: Long = 12 * 3600) : Dispatcher() {
    data class Msg(val id: String, val time: Long, val topic: String, val text: String)

    val messages: MutableList<Msg> = java.util.Collections.synchronizedList(ArrayList())
    @Volatile var published = 0
    private var next = 0

    /** Puts [text] on [topic] as anyone could (garbage, a replay). */
    fun inject(topic: String, text: String) = synchronized(messages) { messages += Msg("x${++next}", now() / 1000, topic, text) }

    fun topics(): Set<String> = synchronized(messages) { messages.mapTo(HashSet()) { it.topic } }

    /** A protected server: only these Authorization headers get in (null: anyone). */
    @Volatile var signIns: Set<String>? = null
    /** Messages taken in one UTC day (ntfy.sh: 250); null: any number. Each refusal carries [retryAfter] when set. */
    @Volatile var perDay: Int? = null
    @Volatile var retryAfter: Long? = null
    /** So many of the next requests are refused as too many at once. */
    @Volatile var tooFast = 0
    @Volatile var refusals = 0
    private var day = 0L
    private var today = 0

    private fun refuse(code: Int, what: String): MockResponse {
        refusals++
        return MockResponse().setResponseCode(429).setBody("""{"code":$code,"http":429,"error":"limit reached: $what"}""").apply { retryAfter?.let { setHeader("Retry-After", it) } }
    }

    /** Every Authorization header received, in order. */
    val headers: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())

    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
        request.getHeader("Authorization")?.let { headers += it }
        signIns?.let { ok -> if (request.getHeader("Authorization") !in ok) return MockResponse().setResponseCode(if (request.getHeader("Authorization") == null) 401 else 403) }
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        val t = now() / 1000
        synchronized(messages) {
            messages.removeAll { it.time <= t - retentionS }
            if (tooFast > 0) { tooFast--; return refuse(42901, "too many requests") }
            if (request.method == "POST" && segments.size == 1) {
                val body = request.body.readUtf8()
                if (body.toByteArray().size > 4096) return MockResponse().setResponseCode(413)
                if (t / 86_400 != day) { day = t / 86_400; today = 0 }
                if (perDay?.let { today >= it } == true) return refuse(42908, "daily message quota reached")
                today++
                val m = Msg("m${++next}", t, segments[0], body)
                messages += m
                published++
                return MockResponse().setBody("""{"id":"${m.id}","time":$t,"expires":${t + retentionS},"event":"message","topic":"${m.topic}","message":${JsonPrimitive(body)}}""")
            }
            if (request.method == "GET" && segments.size == 2 && segments[1] == "json" && url.queryParameter("poll") == "1") {
                val since = url.queryParameter("since")
                val from = if (since == null || since == "all") 0 else since.toLongOrNull() ?: return MockResponse().setResponseCode(400)
                val lines = messages.filter { it.topic == segments[0] && it.time >= from }.joinToString("") {
                    """{"id":"${it.id}","time":${it.time},"expires":${it.time + retentionS},"event":"message","topic":"${it.topic}","message":${JsonPrimitive(it.text)}}""" + "\n"
                }
                return MockResponse().setBody(lines)
            }
        }
        return MockResponse().setResponseCode(404)
    }
}
