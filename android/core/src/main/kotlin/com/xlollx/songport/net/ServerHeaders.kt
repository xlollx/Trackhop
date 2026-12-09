package com.xlollx.songport.net

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Extra HTTP headers for a personal server behind an authenticating proxy (#135: Pangolin,
 * Cloudflare Access, Authelia / Authentik, a basic-auth proxy). The user writes them on the
 * connector, one per line (`Name: value`); the connector registers them here for its addresses
 * (home and away) and every request [Http] makes to those addresses carries them ([interceptor]):
 * API calls, pictures, the connection test. Kept with the connector's sign-in, never in a log.
 * In memory only: a connector registers again each time it reads its sign-in.
 */
object ServerHeaders {
    /** Headers the HTTP layer itself writes: never taken from the user's. */
    val TRANSPORT = setOf("host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer", "keep-alive", "proxy-connection")

    /** Why a line of the extra headers was refused, with its number (from 1). [name]: the header, for [Kind.RESERVED]. */
    class Invalid(val line: Int, val kind: Kind, val name: String = "") : IllegalArgumentException("extra headers, line $line: $kind")

    enum class Kind { FORMAT, RESERVED }

    // RFC 7230 token characters.
    private val token = Regex("""[!#$%&'*+.^_`|~0-9A-Za-z-]+""")

    /**
     * [text], one header per line, as name/value pairs. Blank lines are skipped. A name must be an
     * RFC 7230 token; a value is printable ASCII (tabs allowed), never a CR or LF; a name in [reserved]
     * (the connector's own sign-in headers, any case) or [TRANSPORT] is refused. Throws [Invalid].
     */
    fun parse(text: String?, reserved: Set<String> = emptySet()): List<Pair<String, String>> {
        if (text.isNullOrBlank()) return emptyList()
        val refused = (reserved.map { it.lowercase() } + TRANSPORT).toSet()
        return text.split('\n').mapIndexedNotNull { i, raw ->
            val l = raw.removeSuffix("\r")
            if (l.isBlank()) return@mapIndexedNotNull null
            val colon = l.indexOf(':')
            if (colon <= 0) throw Invalid(i + 1, Kind.FORMAT)
            val name = l.substring(0, colon).trim()
            val value = l.substring(colon + 1).trim()
            if (!token.matches(name)) throw Invalid(i + 1, Kind.FORMAT)
            if (value.any { c -> c != '\t' && (c < ' ' || c > '~') }) throw Invalid(i + 1, Kind.FORMAT)
            if (name.lowercase() in refused) throw Invalid(i + 1, Kind.RESERVED, name)
            name to value
        }
    }

    /** [headers] as the text they are kept in: one `Name: value` per line. */
    fun format(headers: List<Pair<String, String>>): String = headers.joinToString("\n") { (k, v) -> "$k: $v" }

    private val byBase = ConcurrentHashMap<String, List<Pair<String, String>>>()

    /** [base] as OkHttp writes it (host in lower case, no default port), no final slash. */
    private fun key(base: String): String =
        base.trim().let { b -> b.toHttpUrlOrNull()?.toString() ?: b }.trimEnd('/')

    /** Requests to [base] and below it carry [headers]; none takes them away. */
    fun register(base: String, headers: List<Pair<String, String>>) {
        val b = key(base)
        if (b.isEmpty()) return
        if (headers.isEmpty()) byBase.remove(b) else byBase[b] = headers
    }

    fun unregister(base: String) { byBase.remove(key(base)) }

    /** The headers registered for [base] itself (null: none). */
    fun of(base: String): List<Pair<String, String>>? = byBase[key(base)]

    /** The headers [url] gets: those of the longest registered address it is on, none on any other host or port. */
    fun forUrl(url: String): List<Pair<String, String>> = byBase.keys.filter { b ->
        url.startsWith(b) && (url.length == b.length || url[b.length] == '/' || url[b.length] == '?')
    }.maxByOrNull { it.length }?.let { byBase[it] }.orEmpty()

    /** Every registered value: what a report hides ([com.xlollx.songport.data.Redact]). */
    fun values(): Set<String> = byBase.values.flatMap { l -> l.map { it.second } }.toSet()

    /**
     * Adds the registered headers to each request on the wire (a network interceptor: the address
     * the request really goes to, after the home / away choice and any redirect, so a redirect to
     * another host never carries them). A header the connector set itself is kept as it is.
     */
    val interceptor = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val extra = if (byBase.isEmpty()) emptyList() else forUrl(req.url.toString())
        if (extra.isEmpty()) return@Interceptor chain.proceed(req)
        val own = req.headers.names().map { it.lowercase() }.toSet()
        chain.proceed(req.newBuilder().apply { extra.forEach { (k, v) -> if (k.lowercase() !in own) addHeader(k, v) } }.build())
    }

    /** Tests: forget every server's headers. */
    fun reset() = byBase.clear()
}
