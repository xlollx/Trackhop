package com.xlollx.songport.ytmbridge

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Follows the redirects of a client that carries a session, in OkHttp's place: OkHttp drops only Authorization on another
 * host, and a cookie, a service's own token header or a body went along to wherever the answer pointed. Here they go on only
 * to the service's own site: the same registrable domain ("www.example.com" to "api.example.com"), or a host [own] says yes to.
 * To any other site go the harmless headers alone, as core's Http does for the services it reaches.
 */
class SessionRedirects(private val own: (String) -> Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val first = chain.request()
        var req = first
        var trusted = true
        var hops = 0
        while (true) {
            val answer = chain.proceed(req)
            val to = answer.takeIf { it.code in REDIRECTS }?.header("Location")?.let { req.url.resolve(it) } ?: return answer
            // Once on another site, what was left behind does not come back.
            trusted = trusted && sameSite(first.url, to)
            val next = next(first, req, answer.code, to, trusted) ?: return answer
            answer.close()
            if (++hops > MAX_REDIRECTS) throw java.net.ProtocolException("Too many redirects: $hops")
            req = next
        }
    }

    /** The request the redirect [code] of [req] to [to] asks for; null when its body cannot go there: to another site, or a second time. */
    private fun next(first: Request, req: Request, code: Int, to: HttpUrl, trusted: Boolean): Request? {
        val b = req.newBuilder()
        if (code == 307 || code == 308) {
            req.body?.let { if (!trusted || it.isOneShot()) return null }
        } else if (req.method != "GET" && req.method != "HEAD") {
            b.method("GET", null)
            listOf("Content-Type", "Content-Length", "Transfer-Encoding").forEach { b.removeHeader(it) }
        }
        if (trusted) {
            // As OkHttp does, on the service's other hosts too.
            if (to.host != req.url.host) b.removeHeader("Authorization")
            return b.url(to).build()
        }
        req.headers.names().filter { it.lowercase() !in HARMLESS }.forEach { b.removeHeader(it) }
        return b.url(withoutValuesOf(first.url, to)).build()
    }

    /** [to] is the service that [from] is: over https as [from] was, its own site or a host it uses. */
    private fun sameSite(from: HttpUrl, to: HttpUrl): Boolean {
        if (from.scheme != to.scheme || from.port != to.port) return false
        return from.host == to.host || site(from).let { it != null && it == site(to) } || own(from.host) && own(to.host)
    }

    /** The registrable domain of [url]; null for an address, or where OkHttp's list of public suffixes is missing. */
    private fun site(url: HttpUrl): String? = runCatching { url.topPrivateDomain() }.getOrNull()

    /** [to] without the parameters that repeat a long value of [first]'s own address: some services take the session there. */
    private fun withoutValuesOf(first: HttpUrl, to: HttpUrl): HttpUrl {
        val long = first.queryParameterNames.flatMap { first.queryParameterValues(it) }.filterNotNull().filter { it.length >= MIN_SECRET }.toSet()
        val drop = to.queryParameterNames.filter { n -> to.queryParameterValues(n).any { it in long } }
        return if (drop.isEmpty()) to else to.newBuilder().apply { drop.forEach { removeAllQueryParameters(it) } }.build()
    }

    companion object {
        private val REDIRECTS = setOf(300, 301, 302, 303, 307, 308)
        /** As many as OkHttp follows. */
        private const val MAX_REDIRECTS = 20
        /** Shorter values (a language, a page number) are not a session's. */
        private const val MIN_SECRET = 16
        private val HARMLESS = setOf("user-agent", "accept", "accept-language")

        /** This client's redirects followed by [SessionRedirects]; [own]: the hosts of the service outside the site of a call. */
        fun OkHttpClient.Builder.sessionRedirects(own: (String) -> Boolean = { false }): OkHttpClient.Builder =
            followRedirects(false).followSslRedirects(false).addInterceptor(SessionRedirects(own))
    }
}
