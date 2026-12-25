package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-click updates for Trackhop in Docker. Trackhop never updates itself and never gets the
 * Docker socket (that would be root on the host): the user runs an updater beside it, which has
 * the socket and is told, with a token, to pull the new image and recreate Trackhop's container.
 * This is the thin client for that updater's HTTP API (Watchtower's `POST /v1/update`): its
 * address and token, kept like the other secrets (`kv/updater.json`, readable by the owner only,
 * never sent to a page or the API, not in the backups), and the one call. Off until the admin sets
 * both; the page, the API and the command line all go through [Web.updateNow].
 */
internal object Updater {
    /** How long Trackhop waits to connect, and then for the answer; tests shorten them. */
    @Volatile internal var connectTimeoutMs = 5_000L
    @Volatile internal var answerTimeoutMs = 10_000L

    private const val MAX_URL = 300
    private const val MAX_TOKEN = 512
    private const val MAX_ANSWER = 4096L

    /** How long after a request the page keeps watching for Trackhop to come back. */
    internal const val WAIT_MS = 3 * 60 * 1000L

    /** What the one call can come to, and the HTTP status the API answers with. */
    enum class Kind(val http: Int) {
        STARTED(202), NOT_DOCKER(409), NOT_SET_UP(409), BUSY(409), REFUSED(502), NO_API(502), UNREACHABLE(502), FAILED(502), TIMEOUT(504)
    }

    class Outcome(val kind: Kind, val message: String) {
        val ok: Boolean get() = kind == Kind.STARTED
    }

    /** What is saved, without the token: its address, and whether there is one. */
    class State(val url: String, val tokenSet: Boolean) {
        val ready: Boolean get() = url.isNotEmpty() && tokenSet
    }

    /**
     * When the updater last took a request in this run of Trackhop (0: none). The restart that
     * follows an update forgets it, which is how a page can tell "asked and still waiting" from "done".
     */
    @Volatile var askedAt: Long = 0
        private set

    /** True for [WAIT_MS] after a request the updater took: the new Trackhop is on its way. */
    fun waiting(now: Long = System.currentTimeMillis()): Boolean = askedAt > 0 && now - askedAt < WAIT_MS

    private val lock = Any()
    private var cached: Pair<File, JsonKeyValues>? = null

    /** The saved address and token, in the server's data folder ([Updates.dataDir]); null before Updates is configured. */
    private fun store(): JsonKeyValues? = synchronized(lock) {
        val dir = Updates.dataDir ?: return null
        val file = File(File(dir, "kv"), "updater.json")
        cached?.takeIf { it.first == file }?.second ?: JsonKeyValues(file).also { cached = file to it }
    }

    fun state(): State = store()?.let { State(it["url"].orEmpty(), !it["token"].isNullOrEmpty()) } ?: State("", false)

    /**
     * Keeps the address and, when one is given, the token (none: the one saved stays, while the address
     * is the one it was given for). Returns why not, in words for the person, or null once kept.
     */
    fun save(rawUrl: String, rawToken: String?): String? {
        val kv = store() ?: return UpdaterTexts.NOT_HERE
        val url = try { address(rawUrl) } catch (e: IllegalArgumentException) { return e.message }
        val token = rawToken?.trim().orEmpty()
        if (token.isNotEmpty()) tokenProblem(token)?.let { return it }
        else if (kv["token"].isNullOrEmpty()) return UpdaterTexts.TOKEN_MISSING
        // Never sent to another server than its own because somebody changed the address: asked for again.
        else if (!sameServer(kv["url"].orEmpty(), url)) return UpdaterTexts.TOKEN_AGAIN
        // The token first: a stop between the two leaves an address with its token, never the other way round.
        if (token.isNotEmpty()) kv["token"] = token
        kv["url"] = url
        return null
    }

    /** Forgets the address and the token. */
    fun clear() {
        store()?.clear()
        askedAt = 0
    }

    /** Back to the start (tests). */
    internal fun reset() {
        synchronized(lock) { cached = null }
        askedAt = 0
        connectTimeoutMs = 5_000L
        answerTimeoutMs = 10_000L
    }

    private fun tokenProblem(t: String): String? = when {
        t.length > MAX_TOKEN -> UpdaterTexts.TOKEN_LONG
        // A header value: letters, digits and symbols only, never a space or a line break.
        t.any { it !in '!'..'~' } -> UpdaterTexts.TOKEN_BAD
        else -> null
    }

    /**
     * The updater's address as kept: http or https, a host (a compose service name such as
     * trackhop-updater too), a port if given, a path if the updater sits behind one. A pasted
     * ".../v1/update" is cut back to the updater's own address; a query is dropped; a token inside
     * the address is refused (it has its own field and must not end up in a log or a page).
     */
    internal fun address(raw: String): String {
        var s = raw.trim()
        require(s.isNotEmpty()) { UpdaterTexts.URL_EMPTY }
        require(s.length <= MAX_URL) { UpdaterTexts.URL_LONG }
        if (!s.contains("://")) s = "http://$s"
        val u = s.toHttpUrlOrNull() ?: throw IllegalArgumentException(UpdaterTexts.URL_BAD)
        require(u.username.isEmpty() && u.password.isEmpty()) { UpdaterTexts.URL_USERINFO }
        val path = u.encodedPath.trimEnd('/').removeSuffix("/v1/update").trimEnd('/')
        return u.newBuilder().encodedPath(path.ifEmpty { "/" }).query(null).fragment(null).build().toString().trimEnd('/')
    }

    /**
     * One client for all calls: no redirect is followed and no proxy is used (the token goes only where it
     * was set, straight there: the updater is a neighbour in the Docker network, and a proxy set for the
     * JVM is for the internet), no retry.
     */
    private val base: OkHttpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).proxy(Proxy.NO_PROXY).build()

    /**
     * Asks the updater to update now: `POST <address>/v1/update?async=true` with the token as a
     * bearer, answered at once (202) while the updater works in the background, because the
     * update stops this very Trackhop. No container or image is named: the updater updates what
     * it was set up to watch. Blocks for at most the two timeouts.
     */
    fun trigger(): Outcome {
        val kv = store()
        val url = kv?.get("url").orEmpty()
        val token = kv?.get("token").orEmpty()
        if (url.isEmpty() || token.isEmpty()) return Outcome(Kind.NOT_SET_UP, UpdaterTexts.NOT_SET_UP)
        val target = url.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("v1/update")?.addQueryParameter("async", "true")?.build()
            ?: return Outcome(Kind.FAILED, UpdaterTexts.ADDRESS_UNUSABLE)
        val request = try {
            Request.Builder().url(target).header("Authorization", "Bearer $token").header("User-Agent", "Trackhop").post(ByteArray(0).toRequestBody(null)).build()
        } catch (e: IllegalArgumentException) {
            return Outcome(Kind.FAILED, UpdaterTexts.TOKEN_UNSENDABLE)
        }
        // Told apart: no answer after connecting (the updater is busy) or no connection at all (it is not there).
        val connected = AtomicBoolean(false)
        val client = base.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(answerTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(answerTimeoutMs, TimeUnit.MILLISECONDS)
            .eventListener(object : EventListener() {
                override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) { connected.set(true) }
            })
            .build()
        val outcome = try {
            client.newCall(request).execute().use { answer(it.code, runCatching { it.peekBody(MAX_ANSWER).string() }.getOrDefault(""), it.header("Retry-After")) }
        } catch (e: javax.net.ssl.SSLException) {
            Outcome(Kind.FAILED, UpdaterTexts.TLS)
        } catch (e: java.io.InterruptedIOException) {
            if (connected.get()) Outcome(Kind.TIMEOUT, UpdaterTexts.TIMEOUT) else Outcome(Kind.UNREACHABLE, UpdaterTexts.unreachable(url))
        } catch (e: java.io.IOException) {
            // Refused, no such host, no route: nobody there. After connecting: the line was cut.
            if (connected.get()) Outcome(Kind.FAILED, UpdaterTexts.CUT) else Outcome(Kind.UNREACHABLE, UpdaterTexts.unreachable(url))
        } finally {
            base.connectionPool.evictAll()
        }
        if (outcome.ok) askedAt = System.currentTimeMillis()
        return outcome
    }

    /** What the updater's answer [code] means; [body] only lends a short reason to an unexpected one. */
    internal fun answer(code: Int, body: String, retryAfter: String?): Outcome = when (code) {
        200, 202 -> Outcome(Kind.STARTED, UpdaterTexts.STARTED)
        401, 403 -> Outcome(Kind.REFUSED, UpdaterTexts.refused(code))
        404, 405 -> Outcome(Kind.NO_API, UpdaterTexts.noApi(code))
        429 -> Outcome(Kind.BUSY, UpdaterTexts.busy(retryAfter?.trim()?.toIntOrNull()?.takeIf { it in 1..3600 }))
        else -> Outcome(Kind.FAILED, UpdaterTexts.answered(code, reason(body)))
    }

    /** The `error` of the updater's JSON answer, cut short and without control characters; null when it has none. */
    private fun reason(body: String): String? =
        runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?.filter { !it.isISOControl() }?.trim()?.take(200)?.takeIf { it.isNotEmpty() }
}

/** Two addresses of one server: what was given for one may go to the other ([Http.sameOrigin]). False for what is not an address. */
internal fun sameServer(from: String, to: String): Boolean {
    val a = from.trim().toHttpUrlOrNull() ?: return false
    val b = to.trim().toHttpUrlOrNull() ?: return false
    return com.xlollx.songport.net.Http.sameOrigin(a, b)
}
