package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Who is signing in, as far as the password limit can tell: the connection's address, or, when the
 * connection comes from this machine or a private network (a reverse proxy, Docker's gateway), the
 * client that proxy names in `X-Forwarded-For` (else `X-Real-IP`). A client on the internet that
 * sends those headers itself is not believed: its own address counts.
 */
internal object ClientAddress {
    fun of(ex: HttpExchange): String = of(ex.remoteAddress?.address, ex.requestHeaders.getFirst("X-Forwarded-For"), ex.requestHeaders.getFirst("X-Real-IP"))

    fun of(peer: InetAddress?, forwardedFor: String?, realIp: String?): String {
        val direct = peer?.hostAddress.orEmpty()
        if (peer == null || !private(peer)) return direct
        // Each proxy adds the address it got the request from at the end: the last one that is not a
        // proxy of this network is the client. All private (a client on the LAN): the last one.
        val chain = forwardedFor?.split(',')?.mapNotNull { literal(it.trim()) }.orEmpty()
        chain.lastOrNull { !private(it) }?.let { return it.hostAddress }
        chain.lastOrNull()?.let { return it.hostAddress }
        return realIp?.let { literal(it.trim()) }?.hostAddress ?: direct
    }

    /** Loopback, a private or link-local network, an IPv6 unique local one, or the shared range (100.64/10: Tailscale, carrier NAT). */
    fun private(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress) return true
        val b = a.address
        return if (a is Inet6Address) (b[0].toInt() and 0xfe) == 0xfc
        else b.size == 4 && (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
    }

    /** An IP address as written (never a name: nothing is looked up), or null. */
    private fun literal(s: String): InetAddress? {
        val t = s.removePrefix("[").substringBefore("]").let { if (it.count { c -> c == ':' } == 1) it.substringBefore(':') else it }
        val ok = if (':' in t) t.all { it.isDigit() || it in "abcdefABCDEF:." } else t.isNotEmpty() && t.all { it.isDigit() || it == '.' }
        if (!ok) return null
        return runCatching { InetAddress.getByName(t) }.getOrNull()
    }
}

/**
 * Wrong passwords, for one account from one client ([ClientAddress]): a few are free, then each
 * try waits longer than the one before (1 s, 2 s, 4 s… up to [MAX_WAIT_MS]), and while it waits a
 * try is refused unchecked. Nobody is locked out for good, and a client guessing never locks out
 * the account's owner signing in from elsewhere. The same wrong password sent again (an old bookmark,
 * a monitoring tool with a stale password) is no new guess and does not count again.
 */
internal class LoginLimit(private val clock: () -> Long = System::currentTimeMillis) {
    private class Entry(var count: Int, var last: Long, val tried: LinkedHashSet<String> = LinkedHashSet())

    private val entries = ConcurrentHashMap<String, Entry>()
    private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }

    /** How long [client] must still wait before a try for [account] is checked; 0 when it may try now. */
    fun waitMs(client: String, account: String): Long {
        val e = entries[key(client, account)] ?: return 0
        synchronized(e) {
            if (e.count < FREE) return 0
            return (e.last + delay(e.count) - clock()).coerceAtLeast(0)
        }
    }

    /** A wrong [password] for [account] from [client]. */
    fun failed(client: String, account: String, password: String) {
        val now = clock()
        val e = entries.computeIfAbsent(key(client, account)) { Entry(0, now) }
        synchronized(e) {
            if (now - e.last > FORGET_MS) { e.count = 0; e.tried.clear() }
            if (e.tried.add(digest(password))) e.count++
            while (e.tried.size > REMEMBERED) e.tried.remove(e.tried.first())
            e.last = now
        }
        // Many clients trying once each: the quiet ones go, the map never only grows.
        if (entries.size > MAX_ENTRIES) entries.entries.removeIf { now - it.value.last > QUIET_MS }
    }

    /** The right password: the count starts again. */
    fun succeeded(client: String, account: String) { entries.remove(key(client, account)) }

    internal val size: Int get() = entries.size

    private fun key(client: String, account: String) = client + "\n" + account.trim().lowercase()

    private fun digest(password: String): String = MessageDigest.getInstance("SHA-256").run {
        update(salt)
        digest(password.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Wrong passwords before the first wait. */
        const val FREE = 5
        const val MAX_WAIT_MS = 15 * 60_000L
        /** Quiet that long, a client starts again from nothing. */
        private const val FORGET_MS = 24 * 3_600_000L
        private const val QUIET_MS = 15 * 60_000L
        private const val MAX_ENTRIES = 1_000
        private const val REMEMBERED = 32

        fun delay(count: Int): Long = if (count < FREE) 0 else minOf(MAX_WAIT_MS, 1000L shl minOf(count - FREE, 20))
    }
}
