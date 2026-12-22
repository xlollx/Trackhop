package com.xlollx.songport.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    val client: OkHttpClient = OkHttpClient.Builder()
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
    val noRedirects: OkHttpClient by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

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
     * kept to its own address ([redirect]). The last answer, open: the caller closes it.
     */
    fun open(request: Request, c: OkHttpClient = noRedirects): Response {
        var req = request
        var trusted = true
        var hops = 0
        while (true) {
            val resp = c.newCall(req).execute()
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
    ): HttpResponse = withContext(Dispatchers.IO) {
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
            fun clientFor(to: String) = if (!paired) noRedirects
                else ServerAddresses.connectTimeoutMs(to)?.let { noRedirects.newBuilder().connectTimeout(it, TimeUnit.MILLISECONDS).build() } ?: noRedirects
            val first = clientFor(target)
            val caller = if (method == "GET" || method == "HEAD" || !paired) first
                else first.newBuilder().addNetworkInterceptor { ch -> ch.proceed(ch.request()).also { answered.set(true) } }.build()
            val resp = try {
                open(request(target), caller)
            } catch (e: java.io.IOException) {
                if (answered.get()) throw e
                val other = ServerAddresses.failover(target, e) ?: throw e
                val tried = target
                target = other
                try {
                    open(request(target), clientFor(target))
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
                val asked = (out.header("Retry-After") ?: out.header("X-RateLimit-Reset-In"))?.trim()?.toLongOrNull()
                if (asked != null && asked > MAX_SILENT_WAIT_S) return@withContext out
                pause((asked?.coerceAtLeast(1) ?: (2L * (attempt + 1))) * 1000)
                continue
            }
            // 502/503/504: quasi sempre un singhiozzo del servizio, un secondo tentativo basta.
            if (retryServerErrors && out.code in listOf(502, 503, 504) && attempt < 1) {
                pause(1500)
                continue
            }
            return@withContext out
        }
        last!!
    }

    fun form(params: Map<String, String>): RequestBody =
        FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()

    fun jsonBody(text: String, mediaType: String = "application/json"): RequestBody =
        text.toRequestBody(mediaType.toMediaType())

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun query(params: Map<String, String?>): String =
        params.filterValues { it != null }.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v!!)}" }
}
