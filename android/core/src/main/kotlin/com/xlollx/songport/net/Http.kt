package com.xlollx.songport.net

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** [url]: where the answer came from after redirects (null when not known). */
class HttpResponse(val code: Int, val body: String, val headers: Headers, val url: String? = null) {
    val ok: Boolean get() = code in 200..299
    fun header(name: String): String? = headers[name]

    /** The pause the service asks for in Retry-After, in seconds: it may be a number or the date it ends. Null when it says none. */
    fun retryAfterSeconds(now: Long = System.currentTimeMillis()): Long? = ShopPacer.retryAfterMs(header("Retry-After"), now)?.let { (it + 999) / 1000 }
}

/** Client HTTP condiviso. Gestisce da solo i 429 (rate limit) con attesa e ripetizione. */
object Http {
    /**
     * Called with the host of every request this client makes. The Android app records it in its
     * connections log (HostLog); elsewhere it stays a no-op.
     */
    @Volatile var onRequest: (host: String) -> Unit = {}

    /**
     * Tests only: rewrites each request just before it leaves (the contract tests send every host to
     * a local mock server). Null in the app and on the server, where requests go where addressed.
     */
    @Volatile internal var rewrite: ((Request) -> Request)? = null

    /** How [send] waits before a retry. Tests record the waits instead of sleeping through them. */
    @Volatile internal var pause: suspend (Long) -> Unit = { delay(it) }

    /** The interceptor that reports each request to [onRequest]: for every OkHttp client of the app. */
    val hostInterceptor = okhttp3.Interceptor { chain ->
        onRequest(chain.request().url.host)
        chain.proceed(rewrite?.invoke(chain.request()) ?: chain.request())
    }

    /** Longest Retry-After (seconds) honoured silently inside [send]; anything longer is returned as is. */
    const val MAX_SILENT_WAIT_S = 15L
    /** How a name becomes an address: the system's way. A test sets its own. */
    @Volatile internal var dns: okhttp3.Dns = okhttp3.Dns.SYSTEM

    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(object : okhttp3.Dns { override fun lookup(hostname: String) = dns.lookup(hostname) })
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(hostInterceptor)
        // A personal server behind an authenticating proxy: the user's extra headers (#135).
        .addNetworkInterceptor(ServerHeaders.interceptor)
        .build()

    /**
     * [client] without its own redirects: [send] and [open] follow them here ([MAX_REDIRECTS]), so
     * that a redirect to another address never carries the caller's credentials. OkHttp, left to
     * itself, drops only Authorization on another host: X-Emby-Token, X-Plex-Token, X-Api-Key, a
     * cookie, a token in the address (Subsonic's u, t and s) went along.
     */
    val noRedirects: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(MAX_CALL_MIN, TimeUnit.MINUTES).build()
    }

    /**
     * The longest one call may last, its whole answer read. The read timeout counts between two bytes
     * only: a service that sends one now and then held a sync for good. Far above any real answer (a
     * library of tens of thousands of songs from a server at home over a slow line).
     */
    const val MAX_CALL_MIN = 10L

    /**
     * [noRedirects] for what must not reach a service twice (a song added, a playlist made). OkHttp sends
     * a request again by itself when the connection fails, also after the request went out and only its
     * answer was lost: not here ([once]). Before anything went out (another address of the host, a
     * refused connection) it still tries as ever, and a connection the server closed while it was idle,
     * what that second try was mostly for, is seen before the request goes out ([closed]).
     * The price: a connection forgotten on the way (a router, a firewall) answers the write with a reset,
     * and that write fails where it was sent again before: from here it cannot be told from one that
     * arrived. A sync's additions are read back and completed in the same run, the rest at the next one.
     */
    val writes: OkHttpClient by lazy {
        noRedirects.newBuilder().addInterceptor(okhttp3.Interceptor { chain ->
            // Each closed connection is left for the next one; there are never more than a few.
            repeat(MAX_CLOSED) { try { return@Interceptor chain.proceed(chain.request()) } catch (_: Closed) {} catch (e: WentOut) { throw e.why } }
            throw java.io.IOException("connection closed")
        }).addNetworkInterceptor(once).build()
    }
    private const val MAX_CLOSED = 20

    /** A failure after the request went out, in the one shape OkHttp never tries again. */
    private class WentOut(val why: java.io.IOException) : java.net.ProtocolException(why.message)

    /** The connection had been closed by the server; nothing was sent. */
    private class Closed : java.net.ProtocolException()

    private val once = okhttp3.Interceptor { chain ->
        if (chain.connection()?.let(::closed) == true) throw Closed()
        try { chain.proceed(chain.request()) } catch (e: java.io.IOException) { throw if (neverTaken(e)) e else WentOut(e) }
    }

    /**
     * The server has closed [c], which waits for a request: its end can be read, as OkHttp itself looks,
     * but only after ten seconds idle and never for a GET. HTTP/2 connections are always being read.
     */
    private fun closed(c: okhttp3.Connection): Boolean {
        if (c.protocol() == okhttp3.Protocol.HTTP_2 || c.protocol() == okhttp3.Protocol.H2_PRIOR_KNOWLEDGE) return false
        val socket = c.socket()
        return try {
            val before = socket.soTimeout
            try {
                socket.soTimeout = 1
                // Its end, or bytes no one asked for: either way not one to send on.
                socket.getInputStream().read()
                true
            } finally { socket.soTimeout = before }
        } catch (_: java.net.SocketTimeoutException) { false } catch (_: java.io.IOException) { true }
    }

    /** HTTP/2's own word that a request was not looked at: the connection was closing, or the stream refused. */
    private fun neverTaken(e: java.io.IOException): Boolean = e is okhttp3.internal.http2.ConnectionShutdownException ||
        (e is okhttp3.internal.http2.StreamResetException && e.errorCode == okhttp3.internal.http2.ErrorCode.REFUSED_STREAM)

    /** Redirects followed by [send] and [open]; one more is an error, as OkHttp's own limit. */
    const val MAX_REDIRECTS = 5

    /** The caller's headers a redirect to another address keeps: none that can carry a credential. */
    private val CROSS_ORIGIN_HEADERS = setOf("user-agent", "accept", "accept-language")

    /**
     * Query parameters that carry a credential in the connectors' calls (Subsonic's u, t, s, p and
     * apiKey; Plex's X-Plex-Token; Jellyfin's and Emby's api_key; Last.fm's api_key, sk and api_sig;
     * Deezer's access_token; Lidarr's apikey; Maloja's and Gemini's key, and the like), compared
     * without case. On a redirect to another address the ones the first request carried are taken
     * out of the new address (a proxy that sends the whole address on, query and all).
     */
    val CREDENTIAL_PARAMS: Set<String> = setOf(
        "u", "t", "s", "p", "apikey", "api_key", "x-plex-token", "x-emby-token", "x-mediabrowser-token",
        "token", "access_token", "refresh_token", "id_token", "sk", "api_sig", "key", "auth", "password", "secret", "sid", "jwt",
    )

    /**
     * [to] is the same address as [from] for credentials: the same scheme, host and port, or the
     * same host moving from http to https on any port (a proxy that upgrades, 80 to 443, or
     * Jellyfin's and Emby's "Require HTTPS", 8096 to 8920): the first request already sent the
     * credentials to that host in clear text. Never the other way: https to http sends nothing.
     */
    fun sameOrigin(from: HttpUrl, to: HttpUrl): Boolean {
        if (!from.host.equals(to.host, ignoreCase = true)) return false
        if (from.scheme == to.scheme) return from.port == to.port
        return from.scheme == "http" && to.scheme == "https"
    }

    /**
     * The request a redirect ([code], [location]) of [req] asks for, or null when it is not followed
     * (no redirect, no address to go to, or a body that cannot go: to another address, or sent once
     * only). [first]: the request the caller made, whose credentials go only to its own address:
     * on another one ([sameOrigin], from [first] and from every step since, [trusted]) only the
     * harmless headers stay and the credential parameters [first] carried leave the address.
     * 301, 302 and 303 turn a request with a body into a GET (as browsers do); 307 and 308 keep the
     * method and the body (to the same address only).
     */
    internal fun redirect(first: Request, req: Request, code: Int, location: String?, trusted: Boolean): Pair<Request, Boolean>? {
        if (code !in REDIRECTS) return null
        val to = location?.let { req.url.resolve(it) } ?: return null
        val keep = trusted && sameOrigin(first.url, to)
        val b = req.newBuilder()
        if (code == 307 || code == 308) {
            val body = req.body
            if (body != null && (!keep || body.isOneShot())) return null
        } else if (req.method != "GET" && req.method != "HEAD") {
            b.method("GET", null)
            b.removeHeader("Content-Type"); b.removeHeader("Content-Length"); b.removeHeader("Transfer-Encoding")
        }
        if (keep) return b.url(to).build() to true
        req.headers.names().filter { it.lowercase() !in CROSS_ORIGIN_HEADERS }.forEach { b.removeHeader(it) }
        return b.url(withoutCredentials(to, first.url)).build() to false
    }

    /** [to] without the credential parameters [first] carried (by name, without case) nor any parameter with one of their values. */
    internal fun withoutCredentials(to: HttpUrl, first: HttpUrl): HttpUrl {
        val names = first.queryParameterNames.filter { it.lowercase() in CREDENTIAL_PARAMS }
        if (names.isEmpty()) return to
        val lower = names.map { it.lowercase() }.toSet()
        val secrets = names.flatMap { first.queryParameterValues(it) }.filterNotNull().filter { it.length >= 6 }.toSet()
        val drop = to.queryParameterNames.filter { n -> n.lowercase() in lower || to.queryParameterValues(n).any { it in secrets } }
        if (drop.isEmpty()) return to
        return to.newBuilder().apply { drop.forEach { removeAllQueryParameters(it) } }.build()
    }

    private val REDIRECTS = setOf(301, 302, 303, 307, 308)

    /**
     * [request] sent with [c] (a client that does not follow redirects itself: [noRedirects] or one
     * made from it), its redirects followed here, [MAX_REDIRECTS] at most, the caller's credentials
     * kept to its own address ([redirect]). The last answer, open: the caller closes it. [onCall]: told
     * each call as it starts, to cancel it.
     */
    fun open(request: Request, c: OkHttpClient = noRedirects, onCall: (Call) -> Unit = {}): Response {
        var req = request
        var trusted = true
        var hops = 0
        while (true) {
            // A home server with a certificate of its own the person trusted: for that host and port only, so asked at every step.
            val resp = try { OwnCerts.client(c, req.url).newCall(req).also(onCall).execute() } catch (e: java.io.IOException) { throw OwnCerts.said(e, req.url) }
            val next = redirect(request, req, resp.code, resp.header("Location"), trusted) ?: return resp
            resp.close()
            if (++hops > MAX_REDIRECTS) throw java.net.ProtocolException("Too many redirects: $hops")
            req = next.first
            trusted = next.second
        }
    }

    class Landing(val url: String, val code: Int, val page: String)

    const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    /** Where [url] lands after redirects, with the status and the page there (short share links open this way). */
    suspend fun follow(url: String, userAgent: String = DESKTOP_UA): Landing = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "en-US,en;q=0.8").build()
        client.newCall(req).execute().use { r -> Landing(r.request.url.toString(), r.code, r.body?.string()?.take(400_000) ?: "") }
    }

    suspend fun send(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        maxRateLimitRetries: Int = 3,
        // A 502/503/504 is tried once more only where repeating cannot do harm. A POST (adding tracks
        // to a playlist, creating one) may have been applied before the error: sent twice it can add
        // the same tracks twice (#42, idea of BjoernHa). Reads sent as POST opt in.
        retryServerErrors: Boolean = method != "POST" && method != "PATCH",
        // Must reach the service once at most, whatever happens to the connection ([writes]). A GET that
        // writes (Subsonic's) says so.
        once: Boolean = !retryServerErrors && method != "GET" && method != "HEAD",
    ): HttpResponse = withContext(Dispatchers.IO) {
        // A stop cuts a read at once instead of waiting for its answer; a write goes to its end, so that
        // none is left half known.
        val going = java.util.concurrent.atomic.AtomicReference<Call?>()
        val onCall = { c: Call -> going.set(c); if (!isActive) c.cancel() }
        val stop = if (once || method != "GET" && method != "HEAD") null
            else launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { going.get()?.cancel() } }
        try {
            exchange(method, url, headers, body, maxRateLimitRetries, retryServerErrors, if (once) writes else noRedirects, if (stop == null) ({}) else onCall)
        } catch (e: java.io.IOException) {
            if (stop != null) ensureActive()
            throw e
        } finally {
            going.set(null)
            stop?.cancel()
        }
    }

    private suspend fun exchange(
        method: String, url: String, headers: Map<String, String>, body: RequestBody?,
        maxRateLimitRetries: Int, retryServerErrors: Boolean, base: OkHttpClient, onCall: (Call) -> Unit,
    ): HttpResponse {
        var last: HttpResponse? = null
        // A personal server with two addresses (home and away): sent to the one chosen now, and to
        // the other when that one cannot be reached at all (see ServerAddresses).
        var target = ServerAddresses.route(url)
        for (attempt in 0..maxRateLimitRetries) {
            fun request(to: String) = Request.Builder().url(to).apply {
                headers.forEach { (k, v) -> header(k, v) }
                val b = body ?: if (method == "POST" || method == "PUT" || method == "PATCH") ByteArray(0).toRequestBody(null) else null
                method(method, b)
            }.build()
            // A request that changes something and got an answer (a redirect) before the failure was
            // received there: never sent again to the other address.
            val answered = java.util.concurrent.atomic.AtomicBoolean(false)
            val paired = ServerAddresses.paired(target)
            // A server's address at home or on a VPN answers at once or not at all: a short wait to connect.
            // Without OkHttp's own redirects: [open] follows them, the credentials kept to the address they are for.
            fun clientFor(to: String) = if (!paired) base
                else ServerAddresses.connectTimeoutMs(to)?.let { base.newBuilder().connectTimeout(it, TimeUnit.MILLISECONDS).build() } ?: base
            val first = clientFor(target)
            val caller = if (method == "GET" || method == "HEAD" || !paired) first
                else first.newBuilder().addNetworkInterceptor { ch -> ch.proceed(ch.request()).also { answered.set(true) } }.build()
            val resp = try {
                open(request(target), caller, onCall)
            } catch (e: java.io.IOException) {
                if (answered.get()) throw e
                val other = ServerAddresses.failover(target, e) ?: throw e
                val tried = target
                target = other
                try {
                    open(request(target), clientFor(target), onCall)
                } catch (e2: java.io.IOException) {
                    // Neither answered: one failure that says both, so the run can say "is it on? is the VPN on?".
                    throw if (ServerAddresses.unreachable(e2)) ServerAddresses.bothDown(tried, e, target, e2) else e2
                }
            }
            ServerAddresses.answered(target)
            val text = resp.body?.string() ?: ""
            val out = HttpResponse(resp.code, text, resp.headers, resp.request.url.toString())
            last = out
            if (out.code == 429 && attempt < maxRateLimitRetries) {
                // A short pause is absorbed here. A long one (Spotify can ask for hours) is not: the
                // caller gets the 429 at once, with Retry-After, and says so instead of showing a
                // spinner for minutes; the sync engine waits on its own terms, visibly.
                // Retry-After, or the window's reset of services that pace by window (ListenBrainz).
                val asked = out.retryAfterSeconds() ?: out.header("X-RateLimit-Reset-In")?.trim()?.toLongOrNull()
                if (asked != null && asked > MAX_SILENT_WAIT_S) return out
                pause((asked?.coerceAtLeast(1) ?: (2L * (attempt + 1))) * 1000)
                continue
            }
            // 502/503/504: quasi sempre un singhiozzo del servizio, un secondo tentativo basta.
            if (retryServerErrors && out.code in listOf(502, 503, 504) && attempt < 1) {
                pause(1500)
                continue
            }
            return out
        }
        return last!!
    }

    fun form(params: Map<String, String>): RequestBody =
        FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()

    fun jsonBody(text: String, mediaType: String = "application/json"): RequestBody =
        text.toRequestBody(mediaType.toMediaType())

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun query(params: Map<String, String?>): String =
        params.filterValues { it != null }.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v!!)}" }
}
