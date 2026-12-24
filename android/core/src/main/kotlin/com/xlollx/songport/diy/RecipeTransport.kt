package com.xlollx.songport.diy

import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.plugins.PluginNet
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

/** Why a recipe could not read. [message]: for the log, without the site's name, its address or anything it answered. */
class RecipeException(val kind: Kind, message: String, val status: Int = 0) : Exception(message) {
    enum class Kind {
        /** The site wants the user to sign in again. */
        SIGN_IN,
        /** The site wants to see that a person is there (a CAPTCHA, a check of the browser): it is for the user to answer, never for Trackhop. */
        CHECK,
        /** An answer of another shape than the recipe's: never taken for an empty list. */
        CHANGED,
        /** More pages, rows or bytes than are read: never a shorter list. */
        TOO_LONG,
        /** All the calls of the hour are made. */
        LIMIT,
        /** Left alone for a while after failing three times in a row. */
        PAUSED,
        /** The site answered with an error of its own. */
        REFUSED,
        /** An address the recipe may not reach. */
        ADDRESS,
        /** The service was taken away here. */
        GONE,
    }
}

/** One call, with everything in its place: its address is one of [hosts], and so must be wherever its answer comes from. */
class RecipeCall(
    /** Whose sign-in it goes with: `custom.1`, or [DiyServices.TRIAL]. */
    val service: String,
    val hosts: Set<String>,
    val method: String,
    val url: String,
    val body: String? = null,
    val contentType: String? = null,
    /** With the site's cookies. */
    val cookies: Boolean = true,
    /** The names of the headers whose values the transport adds, as the site's own page sends them now. */
    val headers: List<String> = emptyList(),
    /** The site as a computer sees it. */
    val desktop: Boolean = false,
    val maxBytes: Long = RecipeLimits.ANSWER_BYTES,
    val timeoutMs: Long = 30_000,
    /** The site's page the recipe starts from ([Recipe.Site.start]): what a transport that is a browser opens before it calls. */
    val start: String = "",
)

/** [url]: where the answer came from. [checks]: the site's guard answered in its place (Cloudflare's `cf-mitigated: challenge`), where the transport can tell. */
class RecipeAnswer(val code: Int, val text: String, val url: String, val checks: Boolean = false)

/**
 * What makes a recipe's calls with the user's sign-in: on Android a hidden page of the site itself (the
 * Bridge's WebEngine), on Desktop and Docker [HttpRecipeTransport]. It sends one call and tells what came back: no second
 * try, no other address, nothing of an answer run, opened or followed.
 *
 * - No redirect is followed to a host that is not in [RecipeCall.hosts]; the simplest is to follow none and answer with its 3xx.
 * - No more than [RecipeCall.maxBytes] are read: [RecipeException.Kind.TOO_LONG] past them.
 * - No answer at all is an [IOException], whose message names neither the site nor its address: the engine waits for the connection.
 * - The values of the headers and the cookies stay in it: not in an error, not in the log.
 */
interface RecipeTransport {
    /** Whether the sign-in of [service] is here, as far as this device knows; nobody is asked. */
    fun signedIn(service: String): Boolean

    suspend fun send(call: RecipeCall): RecipeAnswer

    /** The sign-in of [from] is [to]'s from now on: a trial that became a service. */
    fun move(from: String, to: String)

    /** Forgets the sign-in of [service]: it was taken away. */
    fun forget(service: String)
}

/**
 * A sign-in kept in the vault, for the devices with no browser of their own: the `Cookie` line and the headers the
 * user's browser sent, each for the one host it was sent to, as a HAR file has them.
 */
data class RecipeSession(val cookies: Map<String, String> = emptyMap(), val headers: Map<String, Map<String, String>> = emptyMap(), val userAgent: String = "") {
    fun toTokens() = Tokens(
        accessToken = "",
        extra = cookies.mapKeys { "cookie ${it.key}" } + headers.flatMap { (host, h) -> h.map { (n, v) -> "header $host ${n.lowercase()}" to v } } + if (userAgent.isEmpty()) emptyMap() else mapOf("userAgent" to userAgent),
    )

    companion object {
        fun of(t: Tokens): RecipeSession {
            val cookies = LinkedHashMap<String, String>()
            val headers = LinkedHashMap<String, LinkedHashMap<String, String>>()
            for ((k, v) in t.extra) {
                val w = k.split(' ')
                if (w[0] == "cookie" && w.size == 2) cookies[w[1]] = v
                if (w[0] == "header" && w.size == 3) headers.getOrPut(w[1]) { LinkedHashMap() }[w[2]] = v
            }
            return RecipeSession(cookies, headers, t.extra["userAgent"].orEmpty())
        }
    }
}

/**
 * The calls of Desktop and Docker: with the [RecipeSession] of the vault, through [PluginNet], which follows no
 * redirect and refuses a name that leads to a home or private address at the moment of connecting, whatever it led to before.
 */
class HttpRecipeTransport(private val vault: TokenVault, private val net: PluginNet = PluginNet.shared) : RecipeTransport {
    override fun signedIn(service: String): Boolean = vault.get(service) != null

    override suspend fun send(call: RecipeCall): RecipeAnswer {
        val host = call.url.toHttpUrlOrNull()?.takeIf { it.isHttps || net.testing }?.host
        if (host == null || host !in call.hosts) throw RecipeException(RecipeException.Kind.ADDRESS, "a call to a host that is not the recipe's")
        val s = RecipeSession.of(vault.get(call.service) ?: throw RecipeException(RecipeException.Kind.SIGN_IN, "no sign-in here"))
        val headers = LinkedHashMap<String, String>()
        if (s.userAgent.isNotEmpty()) headers["User-Agent"] = s.userAgent
        if (call.cookies) s.cookies[host]?.let { headers["Cookie"] = it }
        call.headers.forEach { n -> s.headers[host]?.get(n)?.let { headers[n] = it } }
        // A value with a line's end in it would be a header of its own, and OkHttp's error would say it.
        if (headers.values.any { v -> v.any { it.code < 0x20 && it != '\t' || it.code >= 0x7F } }) throw RecipeException(RecipeException.Kind.SIGN_IN, "a sign-in that cannot be sent")
        val a = try {
            if (call.body != null) net.post(call.url, PluginNet.Reach.PUBLIC, call.body, headers, call.maxBytes, call.timeoutMs, call.contentType ?: "application/json")
            else net.get(call.url, PluginNet.Reach.PUBLIC, headers, call.maxBytes, call.timeoutMs)
        } catch (e: PluginNet.Failure) {
            throw when (e.kind) {
                PluginNet.Kind.ADDRESS -> RecipeException(RecipeException.Kind.ADDRESS, "an address that is not on the internet")
                PluginNet.Kind.TOO_LARGE -> RecipeException(RecipeException.Kind.TOO_LONG, "an answer of more than ${call.maxBytes / 1024} KB")
                // An API that sends its caller elsewhere sends them to sign in.
                PluginNet.Kind.REDIRECT -> RecipeException(RecipeException.Kind.SIGN_IN, "sent to another page")
                PluginNet.Kind.TIMEOUT -> SocketTimeoutException("timeout")
                PluginNet.Kind.UNREACHABLE -> if (e.unknownHost) java.net.UnknownHostException("Unable to resolve host") else ConnectException("Failed to connect")
            }
        }
        return RecipeAnswer(a.code, a.text, call.url, checks = a.headers["cf-mitigated"] == "challenge")
    }

    override fun move(from: String, to: String) { vault.get(from)?.let { vault.set(to, it); vault.clear(from) } }

    override fun forget(service: String) = vault.clear(service)
}
