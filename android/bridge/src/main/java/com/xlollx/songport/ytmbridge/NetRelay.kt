package com.xlollx.songport.ytmbridge

import android.os.Bundle
import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The requests Trackhop's Google Play build hands to the plugin: the public pages and APIs its
 * read-only link sources and TikTok lookups read (NetEase Cloud Music, QQ Music, Anghami, JioSaavn, Gaana, Tunefind, TikTok),
 * which that build does not reach by itself. Only those services' hosts, only what Trackhop asks.
 * A long answer goes back in pieces: a call through the plugin carries well under a megabyte.
 */
object NetRelay {
    /** The services whose public pages the relay reaches, and nothing else. */
    private val HOSTS = listOf("music.163.com", "qq.com", "anghami.com", "jiosaavn.com", "gaana.com", "tunefind.com", "tiktok.com")
    const val CHUNK = 200_000
    /** The longest answer the relay reads, in bytes: a longer one is an error, never the Bridge out of memory. */
    const val MAX_BYTES = 8_000_000L
    /** Redirects followed, each one checked against the services before it is asked. */
    const val MAX_REDIRECTS = 10
    /** How long a long answer waits for its pieces, and how many wait at most (the oldest go first). */
    const val PENDING_MS = 120_000L
    const val MAX_PENDING = 4

    // Redirects are followed here, not by OkHttp: one that leaves the services is never asked,
    // and Trackhop's headers never travel to it.
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).withHook().build()

    private class Held(val text: String, val at: Long)
    private val pending = ConcurrentHashMap<String, Held>()

    /** The long answers waiting for their pieces now (tests). */
    internal val pendingCount: Int get() = pending.size

    fun allowed(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        if (!url.startsWith("https://")) return false
        // Tunefind's robots.txt closes /api-request/ to crawlers: the relay never reaches it (the pages are open).
        if ((host == "tunefind.com" || host.endsWith(".tunefind.com")) && runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("").startsWith("/api-request")) return false
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun fetch(url: String, extras: Bundle?): Bundle {
        if (!allowed(url)) return Bundle().apply { putString("error", "not a host this relay reaches") }
        val method = extras?.getString("method") ?: "GET"
        val body = extras?.getString("body")?.toRequestBody(extras.getString("contentType")?.toMediaTypeOrNull())
        var req = Request.Builder().url(url).apply {
            extras?.getStringArray("headers")?.forEach { h -> h.split('\n', limit = 2).takeIf { it.size == 2 }?.let { (k, v) -> header(k, v) } }
            method(method, body ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody(null) else null)
        }.build()
        var hops = 0
        while (true) {
            val r = http.newCall(req).execute()
            val next = if (r.isRedirect && hops < MAX_REDIRECTS) r.header("Location")?.let { req.url.resolve(it) } else null
            if (next == null) return r.use { answer(it, req.url.toString(), read = true) }
            // A redirect that leaves the allowed services brings back only where it went: not asked, nothing read.
            if (!allowed(next.toString())) return r.use { answer(it, next.toString(), read = false) }
            r.close()
            req = follow(req, r.code, next)
            hops++
        }
    }

    /**
     * The request a redirect ([code]) to [next] asks, as OkHttp would make it (303 and the like turn a
     * POST into a GET). To another host Authorization stays behind; to another of the services (from
     * TikTok to Anghami, say) every header of Trackhop's but the harmless ones does too: a cookie or a
     * token is for the service it was given for.
     */
    private fun follow(req: Request, code: Int, next: okhttp3.HttpUrl): Request = req.newBuilder().url(next).apply {
        if (code != 307 && code != 308 && req.method != "GET" && req.method != "HEAD") {
            method("GET", null); removeHeader("Content-Type"); removeHeader("Content-Length"); removeHeader("Transfer-Encoding")
        }
        if (next.host != req.url.host) removeHeader("Authorization")
        if (service(next.host) != service(req.url.host)) req.headers.names().filter { it.lowercase() !in HARMLESS }.forEach { removeHeader(it) }
    }.build()

    /** The service of [HOSTS] that [host] belongs to; null for none. */
    private fun service(host: String): String? = host.lowercase().let { h -> HOSTS.firstOrNull { h == it || h.endsWith(".$it") } }

    /** Headers that go on to another service: none that can carry a credential. */
    private val HARMLESS = setOf("user-agent", "accept", "accept-language")

    private fun answer(r: okhttp3.Response, finalUrl: String, read: Boolean): Bundle {
        val text = if (!read) "" else r.body?.let { b ->
            // Over the limit: an error, before a byte more is kept (a chunked answer has no length to check first).
            if (b.source().request(MAX_BYTES + 1)) return Bundle().apply { putString("error", "the answer is too large for the relay (over ${MAX_BYTES / 1_000_000} MB)") }
            b.string()
        }.orEmpty()
        return Bundle().apply {
            putInt("code", r.code)
            putString("finalUrl", finalUrl)
            putStringArray("headers", r.headers.map { (k, v) -> "$k\n$v" }.toTypedArray())
            putInt("length", text.length)
            putString("chunk", text.take(CHUNK))
            if (text.length > CHUNK) {
                val now = System.currentTimeMillis()
                // Pieces never asked for (Trackhop stopped, or was closed) are not kept for the life of the process.
                pending.entries.removeIf { now - it.value.at > PENDING_MS }
                while (pending.size >= MAX_PENDING) pending.entries.minByOrNull { it.value.at }?.let { pending.remove(it.key) } ?: break
                val id = UUID.randomUUID().toString()
                pending[id] = Held(text, now)
                putString("id", id)
            }
        }
    }

    /** The piece of a long answer from [offset]; the answer is forgotten once its last piece is read. */
    fun chunk(id: String, offset: Int): Bundle {
        val held = pending[id]?.takeIf { System.currentTimeMillis() - it.at <= PENDING_MS }
            ?: return Bundle().apply { pending.remove(id); putString("error", "no such answer") }
        val text = held.text
        val end = minOf(text.length, offset + CHUNK)
        // Forgotten once its last piece is read; each piece read gives the rest the full wait again.
        if (end >= text.length) pending.remove(id) else pending[id] = Held(text, System.currentTimeMillis())
        return Bundle().apply { putString("chunk", text.substring(offset.coerceIn(0, text.length), end)) }
    }
}
