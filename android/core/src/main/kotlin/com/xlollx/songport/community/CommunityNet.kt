package com.xlollx.songport.community

import com.xlollx.songport.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The client of Trackhop Community, used by nothing else and using nothing else's: https only, no cookies,
 * no header of the user's own servers, a redirect is a failure and is never followed, 4 s to connect and
 * 10 s in all, one try, no queue. It calls the three functions of [CommunityServer.target], by POST, and
 * reads the status file; there is no way to give it another address.
 */
internal class CommunityNet(private val target: CommunityServer.Target = CommunityServer.target, totalMs: Long = 10_000) {
    /** What came back. */
    sealed class Reply {
        class Answer(val body: JsonObject) : Reply()
        /** Nothing of the text left this device: no network, no such host, no connection. */
        object Offline : Reply()
        /** The service answered that it cannot take it (paused, down, refused, moved): nothing was kept. */
        object Unavailable : Reply()
        /** The text had left, and no answer that can be read came: it may have arrived. */
        object Unknown : Reply()
    }

    /** Whether the body of a call began to leave. */
    private class Left : AtomicBoolean()

    /** A body sent once: OkHttp itself would try again after a 503 with "Retry-After: 0". */
    private class Once(private val bytes: ByteArray) : RequestBody() {
        override fun contentType() = JSON
        override fun contentLength() = bytes.size.toLong()
        override fun isOneShot() = true
        override fun writeTo(sink: okio.BufferedSink) { sink.write(bytes) }
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(totalMs, TimeUnit.MILLISECONDS)
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .connectionSpecs(if (target.testing) listOf(ConnectionSpec.CLEARTEXT) else listOf(ConnectionSpec.MODERN_TLS))
        .eventListener(object : EventListener() {
            override fun requestBodyStart(call: Call) { call.request().tag(Left::class.java)?.set(true) }
        })
        .addInterceptor { chain -> Http.onRequest(chain.request().url.host); chain.proceed(chain.request()) }
        .build()

    /** Calls [function] (one of [FUNCTIONS]) with [body]. */
    suspend fun call(function: String, body: JsonObject): Reply {
        require(function in FUNCTIONS) { "not a function of the plugin" }
        if (!target.configured) return Reply.Unavailable
        val url = "${target.address}/rest/v1/rpc/$function".toHttpUrl()
        if (!allowed(url)) return Reply.Unavailable
        val left = Left()
        val request = Request.Builder().url(url)
            .header("apikey", target.key).header("User-Agent", AGENT)
            .post(Once(body.toString().toByteArray(Charsets.UTF_8)))
            .tag(Left::class.java, left).build()
        return try {
            read(request) { code, text ->
                when {
                    code == 200 -> (text?.let { runCatching { com.xlollx.songport.plugins.StrictJson.parse(it) as? JsonObject }.getOrNull() })?.let(Reply::Answer) ?: Reply.Unknown
                    // 5xx that say the database was not reached (Supabase's 540 is a paused project); the others may come after it kept the text.
                    code in 300..499 || code in NOT_REACHED -> Reply.Unavailable
                    else -> Reply.Unknown
                }
            }
        } catch (e: IOException) {
            if (left.get()) Reply.Unknown else Reply.Offline
        }
    }

    /** The status file's text, null when it cannot be had. It goes without the key: that is not its server. */
    suspend fun status(): String? {
        val url = runCatching { target.status.toHttpUrl() }.getOrNull()?.takeIf(::allowed) ?: return null
        return try {
            read(Request.Builder().url(url).header("User-Agent", AGENT).get().build()) { code, text -> text.takeIf { code == 200 } }
        } catch (e: IOException) { null }
    }

    private fun allowed(url: okhttp3.HttpUrl) = url.isHttps || target.testing && url.host in setOf("localhost", "127.0.0.1")

    /** [use] gets the status and the body, null when it is longer than any answer of ours. */
    private suspend fun <T> read(request: Request, use: (Int, String?) -> T): T = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { r ->
            val source = r.body?.source()
            val whole = source == null || !source.request(MAX_ANSWER + 1)
            use(r.code, if (whole) source?.buffer?.readUtf8().orEmpty() else null)
        }
    }

    companion object {
        const val SUBMIT = "community_report_submit"
        const val DELETE = "community_report_delete"
        const val STATUS = "community_report_status"
        val FUNCTIONS = setOf(SUBMIT, DELETE, STATUS)
        private const val AGENT = "Trackhop"
        private const val MAX_ANSWER = 4096L
        private val NOT_REACHED = setOf(503, 521, 522, 523, 525, 526, 530, 540)
        private val JSON = "application/json".toMediaType()
    }
}
