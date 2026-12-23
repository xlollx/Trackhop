package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService

/**
 * The phones' door of Trackhop Desktop: listeners of their own, next to the one on 127.0.0.1 that
 * serves the computer and never changes. One per address of an approved home network, and one on
 * 127.0.0.1 for `tailscale serve`, only while "Use from your phone" is on. Each request passes the
 * gate ([gate]) before [Web] sees it, as a [PhoneExchange]. Off: no socket, no thread, no command.
 */
internal class PhoneDoor(
    private val web: Web, val access: PhoneAccess, private val firstPort: Int,
    private val look: NetworkLook = PhoneNetwork, private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {}, private val localName: () -> String? = { PhoneNetwork.localName },
    /** False in the tests, which turn the watch by hand ([tick]). */
    private val watching: Boolean = true,
    /** Who may knock on the home address; the tests, which have no home network, knock from loopback. */
    private val neighbour: (HomeNet, InetAddress) -> Boolean = PhoneNetwork::neighbour,
    /** How long a phone may keep a thread waiting (PagesServer.kt). */
    private val limits: PagesLimits = PagesLimits(),
    /** The links phones send, held to the internet (PhoneLinks.kt). */
    val links: PhoneLinks,
) {
    private class Open(val server: HttpServer, val pool: ExecutorService)
    private class Net(val net: HomeNet, val id: String?)

    private val open = LinkedHashMap<InetSocketAddress, Open>()
    /** What the last full look found, with the identity each network keeps while the router is briefly silent. */
    @Volatile private var nets: List<Net> = emptyList()
    /** Networks that cannot be recognised, allowed until something changes: never written down. */
    @Volatile private var forNow: Set<String> = emptySet()
    @Volatile private var seenSignature: String? = null
    @Volatile private var lookedAt = 0L
    @Volatile private var turnedAt = 0L
    private var silent = 0
    @Volatile private var watch: Thread? = null
    /** Why the door is not open where it should be ("port 8643 is used by another program"), or null. */
    @Volatile var trouble: String? = null; private set

    /** At Trackhop's start: opens again if it was on. */
    fun begin() { if (access.on) { tick(full = true); startWatch() } }

    // ------------------------------------------------------------------ the switch

    /** On, with [password], on the networks of [keys] ([around]). Null when done, else why not. */
    @Synchronized fun turnOn(password: String, keys: Set<String>): String? {
        access.passwordProblem(password)?.let { return it }
        tick(full = true)
        val port = freePort() ?: return "No free port between $firstPort and ${firstPort + 9}: close the program that uses them and try again."
        access.setPassword(password)
        access.turnOn(port)
        allow(keys)
        startWatch()
        return null
    }

    /** A look at the network when the last one is old. Of many requests waiting for it, one looks. */
    @Synchronized private fun freshLook() { if (clock() - lookedAt > STALE_MS) tick(full = true) }

    /** When a request last came in the router's own name, or through a proxy: refused, and said on the page. */
    @Volatile var strangeAt = 0L; private set

    @Synchronized fun turnOff() { access.turnOff(); forNow = emptySet(); reconcile() }

    /** A network this computer is on now. [known]: Trackhop can tell it from another with the same numbers. */
    class Around(val key: String, val label: String, val address: String, val known: Boolean, val allowed: Boolean)

    /** The networks of this moment, each once (cable and Wi-Fi to the same router are one). */
    fun around(fresh: Boolean = false): List<Around> {
        if (fresh) tick(full = true)
        return nets.map { Around(key(it), it.net.label, it.net.ip, it.id != null, allowed(it)) }.distinctBy { it.key }
    }

    private fun key(n: Net): String = n.id ?: PhoneNetwork.sha256(n.net.signature)

    /** The networks of [keys] are the person's: from now on, or, if they cannot be recognised, until something changes. */
    @Synchronized fun allow(keys: Set<String>) {
        if (!access.on) return
        for (n in nets) if (key(n) in keys) { if (n.id != null) access.allow(n.id, n.net.label) else forNow = forNow + n.net.signature }
        reconcile()
    }

    @Synchronized fun forgetNetwork(id: String) { access.forgetNetwork(id); forNow = emptySet(); reconcile() }

    @Synchronized fun setAway(on: Boolean, name: String?) { access.setAway(on, name); reconcile() }

    /** The addresses a phone can use at home right now ("192.168.1.20:8643"). */
    fun homeAddresses(): List<String> = nets.filter { allowed(it) && isOpen(it.net.address) }.map { "${it.net.ip}:${access.port}" }
    /** The computer's name on the home network, with the port, or null. */
    fun homeName(): String? = localName()?.takeIf { homeAddresses().isNotEmpty() }?.let { "$it:${access.port}" }
    val awayOpen: Boolean get() = isOpen(InetAddress.getLoopbackAddress())
    private fun isOpen(a: InetAddress) = synchronized(this) { open.keys.any { it.address == a } }

    // ------------------------------------------------------------------ the network

    private fun startWatch() {
        if (!watching || watch?.isAlive == true) return
        watch = Thread({
            while (access.on) {
                runCatching { Thread.sleep(TURN_MS) }
                if (access.on) runCatching { tick() }.onFailure { log("use from your phone: ${it.message}") }
            }
        }, "phone-door").apply { isDaemon = true; start() }
    }

    /** One turn of the watch: the addresses each time; the router when they changed, after a sleep, and every few minutes. */
    @Synchronized fun tick(full: Boolean = false) {
        val now = clock()
        val gap = turnedAt != 0L && (now - turnedAt > GAP_MS || now < turnedAt)
        turnedAt = now
        if (full || gap || now - lookedAt > (if (silent > 0) SILENT_MS else LOOK_MS) || look.signature() != seenSignature) fullLook(gap)
        reconcile()
    }

    private fun fullLook(gap: Boolean) {
        val signature = look.signature()
        val same = signature == seenSignature && !gap
        if (!same) forNow = emptySet()
        val before = nets.associateBy { it.net.signature }
        val found = look.networks()
        silent = if (same && found.any { it.id == null }) silent + 1 else 0
        // The router did not answer this time: the same address without a break is the same network, for a few minutes.
        nets = found.map { n -> Net(n, n.id ?: before[n.signature]?.id?.takeIf { same && silent <= SILENT_LOOKS }) }
        seenSignature = signature
        lookedAt = clock()
    }

    private fun allowed(n: Net): Boolean = if (n.id != null) access.networks.any { it.id == n.id } else n.net.signature in forNow

    /** Opens and closes sockets until they are the ones that should be there. */
    @Synchronized private fun reconcile() {
        val want = if (!access.on) emptyMap() else buildMap {
            nets.filter { allowed(it) }.forEach { put(InetSocketAddress(it.net.address, access.port), PhoneAccess.Side.HOME) }
            if (access.away) put(InetSocketAddress(InetAddress.getLoopbackAddress(), access.port), PhoneAccess.Side.AWAY)
        }
        for (gone in open.keys - want.keys) open.remove(gone)?.let { o ->
            o.server.stop(0); o.pool.shutdownNow()
            log("use from your phone: closed ${where(gone)}, port ${gone.port}")
        }
        var problem: String? = null
        for ((address, side) in want) if (address !in open) {
            try {
                // Few threads and a short queue: this is for the phones of one home, and past that connections are closed.
                val pool = PagesPool(16, waiting = 32, limits = limits)
                val server = PagesPool.server(address, pool) { ex -> answer(ex, side, address) }
                server.start()
                open[address] = Open(server, pool)
                log("use from your phone: open ${where(address)}, port ${address.port}")
            } catch (e: BindException) {
                problem = "Port ${access.port} is used by another program on this computer: phones cannot reach Trackhop until it is closed. Trackhop tries again every few seconds."
            } catch (e: Exception) {
                problem = "The phones' address could not be opened: ${e.message}"
            }
        }
        if (problem != null && problem != trouble) log("use from your phone: $problem")
        trouble = problem
    }

    private fun where(a: InetSocketAddress) = if (a.address.isLoopbackAddress) "for Tailscale" else "at home"

    /** The port it will most likely use, for the page to name before it is on. */
    val nextPort: Int get() = access.port.takeIf { it != 0 } ?: firstPort

    /** The port kept from before while it is free, else the first free of ten. */
    private fun freePort(): Int? = (listOf(access.port).filter { it != 0 } + (firstPort until firstPort + 10)).firstOrNull { p ->
        open.keys.any { it.port == p } || (nets.map { it.net.address } + InetAddress.getLoopbackAddress()).all { a ->
            // Asked the way HttpServer will open it: phones' connections just closed must not make the port look taken.
            runCatching { java.nio.channels.ServerSocketChannel.open().use { it.bind(InetSocketAddress(a, p)) } }.isSuccess
        }
    }

    // ------------------------------------------------------------------ the gate

    private fun answer(ex: HttpExchange, side: PhoneAccess.Side, at: InetSocketAddress) {
        try {
            // Nobody is answered on an old look at the network: a laptop just woken may be in a café.
            if (side == PhoneAccess.Side.HOME) { freshLook(); if (!isOpen(at.address)) return }
            gate(ex, side, at)
        } catch (e: Throwable) {
            log("${ex.requestMethod} ${ex.requestURI.path} from a phone: ${e.javaClass.simpleName}: ${e.message}")
            runCatching { web.send(ex, 500, "Something went wrong", "text/plain") }
        } finally {
            ex.close()
        }
    }

    private fun gate(ex: HttpExchange, side: PhoneAccess.Side, at: InetSocketAddress) {
        val head = ex.requestHeaders
        val peer = ex.remoteAddress?.address
        val net = nets.firstOrNull { it.net.address == at.address }?.net
        // A header sent twice is read as both its values, so it is never one of ours.
        val header = { name: String -> head[name]?.joinToString(", ") }
        val from = PhoneGate.from(side, peer, header) { a -> net != null && neighbour(net, a) }
        if (from == null) {
            val near = side == PhoneAccess.Side.HOME && net != null && peer != null && (neighbour(net, peer) || peer.hostAddress == net.gateway)
            if (near) {
                if (clock() - strangeAt > 3_600_000L) log("use from your phone: refused a request that came through the router or a proxy")
                strangeAt = clock()
            }
            // A neighbour behind a proxy of theirs gets a word; everybody else a closed connection.
            if (near && neighbour(net!!, peer!!)) web.send(ex, 403, "This address answers the phones of the home network directly, not through a proxy.", "text/plain")
            return
        }
        val host = PhoneGate.host(side, header, "${at.address.hostAddress}:${at.port}", localName()?.let { "$it:${at.port}" }, access.awayName)
            ?: return web.send(ex, 403, "Unknown host", "text/plain")
        val method = ex.requestMethod.uppercase()
        if (method != "GET" && method != "POST") return web.send(ex, 405, "Not allowed", "text/plain")
        val origin = (if (side == PhoneAccess.Side.AWAY) "https://" else "http://") + host
        if (!PhoneGate.sameSite(method, origin, header)) return web.send(ex, 403, "Cross-site request refused", "text/plain")
        ex.responseHeaders.set("Content-Security-Policy", "frame-ancestors 'none'; form-action 'self'; base-uri 'none'; object-src 'none'")
        ex.responseHeaders.set("X-Content-Type-Options", "nosniff")

        val path = web.subPath.strip(ex.requestURI.rawPath.orEmpty())
        // For the page's own "can I reach it?" (Html.linkWatch): nothing about Trackhop's state.
        if (path == "/health") return web.send(ex, 200, "ok", "text/plain")
        if (path == "/style.css") return web.send(ex, 200, Html.CSS, "text/css")
        val phone = access.phone(PhoneGate.session(head["Cookie"], side), side, from)
        if (path.startsWith("/phone/")) return web.phoneOwnPages(ex, this, method, path.removePrefix("/phone/"), side, from, phone)
        val icon = method == "GET" && path.removePrefix("/") in Pwa.files
        if (phone == null && !icon) {
            if (method == "GET") return web.redirect(ex, "/phone/in")
            return web.send(ex, 401, "This phone is signed out", "text/plain")
        }
        if (phone != null && access.renews(phone)) ex.responseHeaders.add("Set-Cookie", PhoneGate.cookie(PhoneGate.session(head["Cookie"], side)!!, side))
        web.handler().handle(PhoneExchange(ex, phone ?: NOBODY))
    }

    companion object {
        const val TURN_MS = 5_000L
        /** The router asked again (on Windows and macOS two small programs run); a phone's request asks sooner, [STALE_MS]. */
        const val LOOK_MS = 5 * 60_000L
        const val GAP_MS = 40_000L
        const val STALE_MS = 90_000L
        /** While the router does not answer, asked more often: [SILENT_LOOKS] of these and the network is no longer taken for home. */
        private const val SILENT_MS = 60_000L
        private const val SILENT_LOOKS = 5
        /** Who asks for the icons and the manifest before signing in: they are everybody's (Pwa.kt). */
        private val NOBODY = PhoneAccess.Phone("", "", PhoneAccess.Side.HOME, 0, 0, "", 0, emptyList())
    }
}

/** The door's questions about a request, on plain values, each on its own: see the table in docs-dev/phone-access.md. */
internal object PhoneGate {
    /** What a proxy or a tunnel adds: on the home address nothing should have passed through one. */
    private val FORWARDED = listOf("X-Forwarded-For", "X-Forwarded-Host", "X-Forwarded-Proto", "X-Real-IP", "Forwarded", "Via", "CF-Connecting-IP", "Tailscale-User-Login", "Tailscale-Funnel-Request")

    /**
     * Who asks, or null when nobody the door talks to. At home: a [neighbour], straight to us.
     * Away: Tailscale on this very computer, for a device of the tailnet, never for Funnel's internet.
     */
    fun from(side: PhoneAccess.Side, peer: InetAddress?, header: (String) -> String?, neighbour: (InetAddress) -> Boolean): String? = when (side) {
        PhoneAccess.Side.HOME -> peer?.takeIf { neighbour(it) && FORWARDED.none { h -> header(h) != null } }?.hostAddress
        PhoneAccess.Side.AWAY -> peer?.takeIf { it.isLoopbackAddress && header("Tailscale-Funnel-Request") == null && header("X-Forwarded-Proto") == "https" }
            ?.let { Tailnet.address(header("X-Forwarded-For"))?.hostAddress }
    }

    /** The Host asked for, when it is exactly one of ours: this listener's address, the computer's .local name, or the tailnet's name (any port). */
    fun host(side: PhoneAccess.Side, header: (String) -> String?, address: String, localName: String?, awayName: String?): String? {
        val h = header("Host")?.trim()?.lowercase() ?: return null
        val ours = when (side) {
            PhoneAccess.Side.HOME -> h == address || (localName != null && h == localName)
            PhoneAccess.Side.AWAY -> awayName != null && Regex(Regex.escape(awayName) + """(:\d{1,5})?""").matches(h)
        }
        return h.takeIf { ours }
    }

    /**
     * A change comes from the door's own pages: the POST's Origin is [origin], and one without Origin is
     * refused (every phone's browser sends it). A page of another site gets nothing but a page opened.
     */
    fun sameSite(method: String, origin: String, header: (String) -> String?): Boolean {
        if (method == "POST") return header("Origin")?.trim()?.lowercase()?.let { it == origin } == true
        header("Origin")?.let { if (it.trim().lowercase() != origin) return false }
        return header("Sec-Fetch-Site") != "cross-site" || header("Sec-Fetch-Mode") == "navigate" && header("Sec-Fetch-Dest") == "document"
    }

    private fun name(side: PhoneAccess.Side) = if (side == PhoneAccess.Side.AWAY) "__Host-trackhop_phone" else "trackhop_phone"

    fun session(cookies: List<String>?, side: PhoneAccess.Side): String? = cookies.orEmpty().flatMap { it.split(';') }.map { it.trim() }
        .firstOrNull { it.startsWith(name(side) + "=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

    fun cookie(session: String, side: PhoneAccess.Side): String = "${name(side)}=$session; Path=/; Max-Age=${PhoneAccess.IDLE_MS / 1000}; HttpOnly; SameSite=Strict" + if (side == PhoneAccess.Side.AWAY) "; Secure" else ""

    fun noCookie(side: PhoneAccess.Side): String = "${name(side)}=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict" + if (side == PhoneAccess.Side.AWAY) "; Secure" else ""
}
