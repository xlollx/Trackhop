package com.xlollx.songport.net

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Two addresses for one personal server (2.2): the one at home and the one away from home
 * (Navidrome, Jellyfin, Plex… reached on the home network by its local address, outside by a
 * domain or a tunnel). Every request [Http] makes to either goes to the one chosen now ([route]);
 * when that one does not answer at all, the same request goes to the other ([failover]), which is
 * then remembered as the one that works on this kind of network.
 *
 * The first choice on a network: on Wi-Fi the home address, on mobile data the away one; where the
 * kind of network is not known (Desktop, Docker) the home address. Afterwards, the last that worked.
 *
 * An address on the home network or a VPN (a private IP, Tailscale's 100.64/10, `.local`) answers at
 * once or not at all: it is given [LOCAL_CONNECT_MS] to connect, not the 20 s a domain gets, so a
 * try of both addresses lasts seconds. When neither answers the failure is a [BothAddressesDown].
 */
object ServerAddresses {
    /** Each registered address to its other one (both ways). */
    private val other = ConcurrentHashMap<String, String>()
    /** The home address of each pair. */
    private val home = ConcurrentHashMap<String, String>()
    /** The address that worked last, by home address and kind of network. */
    private val worked = ConcurrentHashMap<String, String>()
    /** The address that answered last, by home address, whatever the network: what the "at home / away" line says. */
    private val lastAnswered = ConcurrentHashMap<String, String>()
    /** The server's name, by home address, for the message when neither address answers. */
    private val names = ConcurrentHashMap<String, String>()

    /** Connection time an address on the home network or a VPN gets (see [isLocal]). */
    const val LOCAL_CONNECT_MS = 4_000L

    /** Connection time a domain gets when both addresses are tried on request (see [tryBoth]). */
    const val PROBE_REMOTE_CONNECT_MS = 8_000L

    /** Where the failures of both addresses are written (the app's and the server's log). */
    @Volatile var log: (String) -> Unit = {}

    /** True on Wi-Fi (or Ethernet), false on mobile data, null where it is not known (servers). The app sets it. */
    @Volatile var onWifi: () -> Boolean? = { null }

    /**
     * [homeBase] and [awayBase] (no final slash) are the two addresses of one server. A new away
     * address replaces the one before, with what was remembered of it; the same pair again keeps it.
     */
    fun register(homeBase: String, awayBase: String, name: String? = null) {
        val h = homeBase.trimEnd('/'); val a = awayBase.trimEnd('/')
        if (h.isEmpty() || a.isEmpty() || h == a) return
        if (home[h] == h && other[h] != a) unregister(h)
        if (!name.isNullOrBlank()) names[h] = name
        other[h] = a; other[a] = h
        home[h] = h; home[a] = h
    }

    /** The away address registered for [homeBase], or null. */
    fun awayOf(homeBase: String): String? = homeBase.trimEnd('/').let { h -> other[h]?.takeIf { home[h] == h } }

    /** Forgets a server's pair (its second address taken away). */
    fun unregister(homeBase: String) {
        val h = homeBase.trimEnd('/')
        val a = other.remove(h) ?: return
        other.remove(a); home.remove(h); home.remove(a); lastAnswered.remove(h)
        worked.keys.removeIf { it.startsWith("$h|") }
    }

    private fun network(): String = runCatching { onWifi() }.getOrNull()?.let { if (it) "wifi" else "mobile" } ?: "any"

    /** The address of [homeBase]'s server to use now. */
    fun current(homeBase: String): String {
        val h = homeBase.trimEnd('/')
        val away = other[h] ?: return h
        val net = network()
        return worked["$h|$net"] ?: if (net == "mobile") away else h
    }

    /** The registered address [url] starts with, or null. */
    private fun baseOf(url: String): String? = other.keys.filter { b ->
        url.startsWith(b) && (url.length == b.length || url[b.length] == '/' || url[b.length] == '?')
    }.maxByOrNull { it.length }

    /** True when [url] is on a server with two addresses (it can fail over). */
    fun paired(url: String): Boolean = baseOf(url) != null

    /** [url] sent to the address chosen now for its server; any other url as it is. */
    fun route(url: String): String {
        val b = baseOf(url) ?: return url
        val now = current(home[b] ?: return url)
        return if (now == b) url else now + url.substring(b.length)
    }

    /** [url] (already routed) answered: its address is the one that works here. */
    fun answered(url: String) {
        val b = baseOf(url) ?: return
        val h = home[b] ?: return
        worked["$h|${network()}"] = b
        lastAnswered[h] = b
    }

    /** The address of [homeBase]'s server that answered last; null when none has yet, or the last try reached neither. */
    fun answeredLast(homeBase: String): String? = lastAnswered[homeBase.trimEnd('/')]

    /**
     * Both addresses of [url]'s server failed ([first] at [url], [second] at [otherUrl]): written to
     * the log, each with its own failure, and answered as one [BothAddressesDown].
     */
    fun bothDown(url: String, first: IOException, otherUrl: String, second: IOException): BothAddressesDown {
        val b = baseOf(url)
        val h = b?.let { home[it] } ?: url
        val a = other[h] ?: otherUrl
        lastAnswered.remove(h)
        val atHome = if (b == h) first else second
        val away = if (b == h) second else first
        val hw = whyOf(atHome); val aw = whyOf(away)
        // The kind of failure, not its text: that names the address in full (the log keeps no server address).
        fun logWhy(e: IOException, w: Why) = if (w == Why.TIMEOUT) "no connection in time" else e.javaClass.simpleName
        val line = "home ${short(hostOf(h))} no answer (${logWhy(atHome, hw)}), away ${short(hostOf(a))} no answer (${logWhy(away, aw)})"
        runCatching { log(line) }
        return BothAddressesDown(names[h] ?: hostOf(h), line, second, hostPort(h), hw, hostPort(a), aw).also { it.addSuppressed(first) }
    }

    /** Why an address did not answer, in the few words a person can act on. */
    enum class Why(val textName: String) {
        TIMEOUT("server_why_timeout"), REFUSED("server_why_refused"), UNKNOWN("server_why_unknown"), CERTIFICATE("server_why_certificate"), OTHER("server_why_other")
    }

    fun whyOf(e: Throwable?): Why = when {
        e is java.net.SocketTimeoutException || e is java.io.InterruptedIOException -> Why.TIMEOUT
        e is java.net.ConnectException -> Why.REFUSED
        e is java.net.UnknownHostException -> Why.UNKNOWN
        OwnCerts.refused(e) -> Why.CERTIFICATE
        else -> Why.OTHER
    }

    /** What one address answered when tried on its own ([Http]-free: see [tryBoth]). [why] is null when it answered. */
    class Attempt(val home: Boolean, val address: String, val ok: Boolean, val ms: Long, val why: Why?)

    /**
     * Tries both addresses of [homeBase]'s server, one after the other, whatever the first does, and
     * says what each did. Any HTTP answer counts (the server is there). An address that answered is
     * remembered as the one that works here. Blocking: call it off the main thread.
     */
    fun tryBoth(client: okhttp3.OkHttpClient, homeBase: String): List<Attempt> {
        val h = homeBase.trimEnd('/')
        val a = other[h]?.takeIf { home[h] == h } ?: return emptyList()
        return listOf(h to true, a to false).map { (base, isHome) ->
            val c = client.newBuilder().connectTimeout(connectTimeoutMs(base) ?: PROBE_REMOTE_CONNECT_MS, java.util.concurrent.TimeUnit.MILLISECONDS).build()
            val t0 = System.nanoTime()
            try {
                okhttp3.Request.Builder().url("$base/").build().let { OwnCerts.client(c, it.url).newCall(it) }.execute().use { }
                answered(base)
                Attempt(isHome, hostPort(base), true, (System.nanoTime() - t0) / 1_000_000, null)
            } catch (e: IOException) {
                Attempt(isHome, hostPort(base), false, (System.nanoTime() - t0) / 1_000_000, whyOf(e))
            }
        }.also { r -> if (r.none { it.ok }) { lastAnswered.remove(h); runCatching { log("try both: " + r.joinToString(", ") { (if (it.home) "home " else "away ") + short(it.address.substringBefore(':')) + " " + it.why }) } } }
    }

    /** "At home (192.168.1.5:8096): answered in 120 ms" / "Away (100.70.1.2:8096): no answer in time", in the app's words. */
    fun line(a: Attempt, text: (String, Array<Any>) -> String): String {
        val result = if (a.ok) text("server_try_ok", arrayOf(a.ms)) else text((a.why ?: Why.OTHER).textName, emptyArray())
        return text(if (a.home) "server_try_home" else "server_try_away", arrayOf(a.address, result))
    }

    /** The two addresses of a [BothAddressesDown] with what each did, two lines. */
    fun explain(d: BothAddressesDown, text: (String, Array<Any>) -> String): String =
        text("server_try_home", arrayOf(d.homeHost, text(d.homeWhy.textName, emptyArray()))) + "\n" +
            text("server_try_away", arrayOf(d.awayHost, text(d.awayWhy.textName, emptyArray())))

    private fun hostPort(url: String): String = runCatching { java.net.URI(url).let { u -> if (u.port > 0) "${u.host}:${u.port}" else u.host } }.getOrNull() ?: url

    /** Connection time for [url]: short on the home network or a VPN, null (the client's own) for a domain. */
    fun connectTimeoutMs(url: String): Long? = if (isLocal(hostOf(url))) LOCAL_CONNECT_MS else null

    /** The start of an address, enough to tell home from away in the log: "192.168…", "music.…". */
    private fun short(host: String): String {
        val parts = host.split('.')
        return if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } }) "${parts[0]}.${parts[1]}…" else parts.first().take(12) + "…"
    }

    private fun hostOf(url: String): String = runCatching { java.net.URI(url).host }.getOrNull() ?: url

    /**
     * A host on the home network or a VPN: localhost, `.local`, `.lan`, `.home.arpa`, private IPv4
     * (10/8, 172.16/12, 192.168/16, 127/8), Tailscale's 100.64/10, IPv6 loopback and private (fc00::/7, fe80::/10).
     */
    fun isLocal(host: String?): Boolean {
        val h = host?.trim()?.lowercase()?.removePrefix("[")?.removeSuffix("]")?.trimEnd('.') ?: return false
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } }) {
            val v4 = parts.map { it.toIntOrNull() ?: 999 }
            if (v4.any { it !in 0..255 }) return false
            val a = v4[0]; val b = v4[1]
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127)
        }
        if (':' in h) return h == "::1" || h.startsWith("fc") || h.startsWith("fd") || Regex("^fe[89ab]").containsMatchIn(h)
        return false
    }

    /**
     * [url] could not reach its server ([e]): the same request for the other address, or null when
     * there is none or the failure is not one where nothing was sent (a refused connection, an
     * unknown name, no route, a connection or TLS handshake that timed out or failed).
     */
    fun failover(url: String, e: IOException): String? {
        if (!unreachable(e)) return null
        val b = baseOf(url) ?: return null
        val o = other[b] ?: return null
        return o + url.substring(b.length)
    }

    /** The request never left: safe to send it again elsewhere, a POST too. */
    fun unreachable(e: IOException): Boolean = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> true
        is javax.net.ssl.SSLHandshakeException -> true
        is java.net.SocketTimeoutException -> e.message?.contains("connect", ignoreCase = true) == true
        else -> false
    }

    /**
     * [req] of [client] sent as [Http.send] sends a personal server's: to the address chosen now, and
     * to the other when that one cannot be reached at all (nothing was sent, so a POST is safe too).
     * Neither answering: one [BothAddressesDown]. A request to an address with no pair goes as it is.
     */
    fun execute(client: okhttp3.OkHttpClient, req: okhttp3.Request): okhttp3.Response {
        val url = req.url.toString()
        var target = route(url)
        val paired = paired(target)
        fun at(u: String) = if (u == url) req else req.newBuilder().url(u).build()
        fun clientFor(u: String) = if (!paired) client
            else connectTimeoutMs(u)?.let { client.newBuilder().connectTimeout(it, java.util.concurrent.TimeUnit.MILLISECONDS).build() } ?: client
        fun sent(u: String) = at(u).let { r -> try { OwnCerts.client(clientFor(u), r.url).newCall(r).execute() } catch (e: IOException) { throw OwnCerts.said(e, r.url) } }
        val resp = try {
            sent(target)
        } catch (e: IOException) {
            val other = failover(target, e) ?: throw e
            val tried = target
            target = other
            try {
                sent(target)
            } catch (e2: IOException) {
                throw if (unreachable(e2)) bothDown(tried, e, target, e2) else e2
            }
        }
        answered(target)
        return resp
    }

    /** Tests: forget every pair. */
    fun reset() { other.clear(); home.clear(); worked.clear(); lastAnswered.clear(); names.clear(); onWifi = { null }; log = {} }
}

/**
 * Neither address of a personal server answered ([server]: its name): the server is off, or the VPN
 * that reaches it from away is not connected. [detail] says both tries, for the log.
 */
class BothAddressesDown(
    val server: String, val detail: String, cause: Throwable,
    val homeHost: String = "", val homeWhy: ServerAddresses.Why = ServerAddresses.Why.OTHER,
    val awayHost: String = "", val awayWhy: ServerAddresses.Why = ServerAddresses.Why.OTHER,
) : java.net.ConnectException(detail) {
    init { initCause(cause) }
}
