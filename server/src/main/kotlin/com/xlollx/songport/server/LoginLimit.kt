package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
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
 * The "known browser": a browser that gave the right password gets a cookie only this server can make,
 * tied to the account. From then on its tries count apart from its address's, so where everyone
 * arrives from one address with no proxy to name them (Docker Desktop, rootless Docker or Podman) a
 * client guessing passwords never keeps the owner's browser waiting. A cookie that does not check out
 * counts as none: that client is its address, limited as before.
 *
 * The cookie is signed with a random key kept in `browser-key`, not with the password as it was: whoever
 * read one on a plain http network could have tried passwords against it at home, at full speed. The
 * password is still part of what is signed, so a new one forgets every browser.
 */
internal class KnownBrowser(dataDir: File, private val password: String) {
    private val key: ByteArray = File(dataDir, FILE).let { f ->
        fun kept() = runCatching { Base64.getDecoder().decode(f.readText().trim()) }.getOrNull()?.takeIf { it.size == 32 }
        // A folder that cannot be written: a key for this run, and browsers are known until the restart.
        kept() ?: ByteArray(32).also { SecureRandom().nextBytes(it); runCatching { writePrivate(f, Base64.getEncoder().encodeToString(it)) } }
    }

    /** Who tries [account] for [LoginLimit]: this browser when its cookie is good for the account, else its address. */
    fun client(ex: HttpExchange, account: String): String =
        cookie(ex)?.takeIf { valid(it, account) }?.let { "browser " + it.substringBefore('.') } ?: ClientAddress.of(ex)

    /** After the right password: the Set-Cookie value for a browser without a good cookie yet, or null. */
    fun issue(ex: HttpExchange, account: String, https: Boolean): String? {
        if (cookie(ex)?.let { valid(it, account) } == true) return null
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return "$COOKIE=$nonce.${mac(nonce, account)}; Path=/; Max-Age=$MAX_AGE_S; HttpOnly; SameSite=Lax" + if (https) "; Secure" else ""
    }

    private fun valid(value: String, account: String): Boolean {
        val sig = value.substringAfter('.', "")
        return sig.isNotEmpty() && MessageDigest.isEqual(sig.toByteArray(), mac(value.substringBefore('.'), account).toByteArray())
    }

    private fun mac(nonce: String, account: String): String = javax.crypto.Mac.getInstance("HmacSHA256").run {
        init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"))
        doFinal("known browser\n$nonce\n${account.trim().lowercase()}\n$password".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun cookie(ex: HttpExchange): String? = ex.requestHeaders["Cookie"].orEmpty().flatMap { it.split(';') }
        .map { it.trim() }.firstOrNull { it.startsWith("$COOKIE=") }?.substringAfter('=')

    companion object {
        const val COOKIE = "trackhop_known"
        const val FILE = "browser-key"
        private const val MAX_AGE_S = 30 * 86_400L
    }
}

/**
 * Wrong passwords, in two layers. For one account from one client ([ClientAddress]): a few are free,
 * then each try waits longer than the one before (1 s, 2 s, 4 s… up to [MAX_WAIT_MS]), and while it
 * waits a try is refused unchecked. For the account whoever tries (a client that names itself anew
 * with each request, through a header it should not be trusted for): more are free, and the wait
 * stops at [ACCOUNT_MAX_WAIT_MS]; a client that signed in to the account well before skips it. So
 * nobody is locked out for good, and a client guessing never locks out the owner. The same wrong
 * password sent again (an old bookmark, a monitor with a stale password) is no new guess.
 */
internal class LoginLimit(private val clock: () -> Long = System::currentTimeMillis) {
    private class Entry(var count: Int, var last: Long, val tried: LinkedHashSet<String> = LinkedHashSet())

    /** Per client and account. */
    private val entries = ConcurrentHashMap<String, Entry>()
    /** Per existing account. */
    private val accounts = ConcurrentHashMap<String, Entry>()
    /** Client and account that signed in well, and when. */
    private val known = ConcurrentHashMap<String, Long>()
    private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }

    /** How long [client] must still wait before a try for [account] is checked; 0 when it may try now. */
    fun waitMs(client: String, account: String): Long {
        val now = clock()
        val own = wait(entries[key(client, account)], FREE, MAX_WAIT_MS, now)
        if (known[key(client, account)]?.let { now - it < KNOWN_MS } == true) return own
        return maxOf(own, wait(accounts[name(account)], ACCOUNT_FREE, ACCOUNT_MAX_WAIT_MS, now))
    }

    /** A wrong [password] for [account] from [client]; [accountExists] false for a name nobody has (not counted for it). */
    fun failed(client: String, account: String, password: String, accountExists: Boolean = true) {
        val now = clock()
        val guess = digest(password)
        count(entries, key(client, account), guess, now)
        if (accountExists) count(accounts, name(account), guess, now)
        // Many clients trying once each: the quiet ones go; a flood of new ones all go (the account's layer stays).
        if (entries.size > MAX_ENTRIES) {
            entries.entries.removeIf { now - it.value.last > QUIET_MS }
            if (entries.size > 10 * MAX_ENTRIES) entries.clear()
        }
    }

    /**
     * A try, counted before it is looked at: 0 when [password] may be compared now, else how long to wait.
     * Asked and counted in one step, so tries sent together do not all pass before the first is counted.
     * The right one is taken back by [succeeded]. For a comparison that takes no time, [checked].
     */
    @Synchronized fun attempt(client: String, account: String, password: String, accountExists: Boolean = true): Long {
        waitMs(client, account).takeIf { it > 0 }?.let { return it }
        failed(client, account, password, accountExists)
        return 0
    }

    /** [succeeded] for a password that went through [attempt]: it was no wrong try for the account either. */
    @Synchronized fun succeeded(client: String, account: String, password: String) {
        val guess = digest(password)
        accounts[name(account)]?.let { e -> synchronized(e) { if (e.tried.remove(guess)) e.count-- } }
        succeeded(client, account)
    }

    /** A try whose comparison, [right], takes no time: null while it has to wait, else what [right] said, counted. One at a time. */
    @Synchronized fun checked(client: String, account: String, password: String, right: () -> Boolean): Boolean? {
        if (waitMs(client, account) > 0) return null
        return right().also { if (it) succeeded(client, account) else failed(client, account, password) }
    }

    /** The right password: that client's count starts again, and it skips the account's wait from now on. */
    fun succeeded(client: String, account: String) {
        val now = clock()
        entries.remove(key(client, account))
        known[key(client, account)] = now
        if (known.size > MAX_ENTRIES) known.entries.removeIf { now - it.value > KNOWN_MS }
    }

    internal val size: Int get() = entries.size

    private fun count(map: ConcurrentHashMap<String, Entry>, key: String, guess: String, now: Long) {
        val e = map.computeIfAbsent(key) { Entry(0, now) }
        synchronized(e) {
            if (now - e.last > FORGET_MS) { e.count = 0; e.tried.clear() }
            if (e.tried.add(guess)) e.count++
            while (e.tried.size > REMEMBERED) e.tried.remove(e.tried.first())
            e.last = now
        }
    }

    private fun wait(e: Entry?, free: Int, max: Long, now: Long): Long {
        if (e == null) return 0
        synchronized(e) { return (e.last + delay(e.count, free, max) - now).coerceAtLeast(0) }
    }

    private fun name(account: String) = account.trim().lowercase()
    private fun key(client: String, account: String) = client + "\n" + name(account)

    private fun digest(password: String): String = MessageDigest.getInstance("SHA-256").run {
        update(salt)
        digest(password.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Wrong passwords from one client before the first wait. */
        const val FREE = 5
        const val MAX_WAIT_MS = 15 * 60_000L
        /** Wrong passwords for one account, from anywhere, before its first wait. */
        const val ACCOUNT_FREE = 20
        const val ACCOUNT_MAX_WAIT_MS = 60_000L
        /** Quiet that long, a client starts again from nothing. */
        private const val FORGET_MS = 24 * 3_600_000L
        private const val QUIET_MS = 15 * 60_000L
        private const val KNOWN_MS = 30 * 86_400_000L
        private const val MAX_ENTRIES = 1_000
        private const val REMEMBERED = 32

        fun delay(count: Int, free: Int = FREE, max: Long = MAX_WAIT_MS): Long = if (count < free) 0 else minOf(max, 1000L shl minOf(count - free, 20))
    }
}
