package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Who the browser of a session says it is: the headers it sends with every request. Kept beside the
 * session (Tokens.extra) so that the calls Trackhop makes with it carry the same ones: a session born
 * in one browser and used by a client that names another is what services refuse most. Always what the
 * browser itself sent, never made up; a browser that sends no client hints (Firefox, Safari) leaves none.
 */
data class BrowserIdentity(
    val userAgent: String,
    /** sec-ch-ua, sec-ch-ua-mobile, sec-ch-ua-platform, as sent. */
    val brands: String? = null, val mobile: String? = null, val platform: String? = null,
    val language: String? = null,
    /** The browser's version mark ([BrowserPlace.version]) when it was written down; null for a pasted session. */
    val version: String? = null,
    /** "Europe/Rome": the clock of the user who signed in, where the browser is not on their own computer. In no header. */
    val zone: String? = null,
    /** "500x800x2": the window of the sign-in and how sharp it was ([WindowStart.look]), where the browser is not on their own computer. In no header. */
    val look: String? = null,
) {
    /** For Tokens.extra; [UA] is the key pasted sessions have always had. */
    fun extra(): Map<String, String> = listOfNotNull(
        UA to userAgent, brands?.let { BRANDS to it }, mobile?.let { MOBILE to it }, platform?.let { PLATFORM to it }, language?.let { LANGUAGE to it }, version?.let { VERSION to it }, zone?.let { ZONE to it }, look?.let { LOOK to it },
    ).toMap()

    /**
     * The same browser on a Windows computer: for Amazon's player only, which does not start on Linux,
     * and only after its user said yes ([AmazonNotice]).
     */
    fun asWindows(): BrowserIdentity = copy(userAgent = userAgent.replaceFirst(Regex("\\([^)]*\\)"), "(Windows NT 10.0; Win64; x64)"), platform = platform?.let { "\"Windows\"" })

    companion object {
        const val UA = "userAgent"
        private const val BRANDS = "browserBrands"
        private const val MOBILE = "browserMobile"
        private const val PLATFORM = "browserPlatform"
        private const val LANGUAGE = "browserLanguage"
        const val VERSION = "browserVersion"
        private const val ZONE = "browserZone"
        private const val LOOK = "browserLook"
        private val KEYS = setOf(UA, BRANDS, MOBILE, PLATFORM, LANGUAGE, VERSION, ZONE, LOOK)

        /**
         * How a window that nobody looks at starts for the session that said [who]: in the container with the
         * language, the clock and the size of the sign-in, so that the same browser does not come back as somebody from
         * elsewhere; on the user's own computer both are the computer's.
         */
        internal fun unseen(place: BrowserPlace, who: BrowserIdentity?, url: String, site: WebSite? = null): WindowStart {
            if (!place.shown) return WindowStart(url, hidden = true, site = site)
            val (w, h, scale) = who?.look?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: listOf(0, 0, 1)
            return WindowStart(url, w, h, scale, hidden = true, language = who?.language?.substringBefore(',')?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }, timeZone = who?.zone)
        }

        /**
         * The headers a session's calls carry besides the ones each client sets. Empty for a session
         * whose browser is not known, or known by its user agent only (every one from before this):
         * its calls stay exactly as they were.
         */
        fun headers(extra: Map<String, String>?): Map<String, String> {
            val ua = extra?.get(UA) ?: return emptyMap()
            if (extra[LANGUAGE] == null && extra[BRANDS] == null) return emptyMap()
            return listOfNotNull(
                "User-Agent" to ua, extra[BRANDS]?.let { "sec-ch-ua" to it }, extra[MOBILE]?.let { "sec-ch-ua-mobile" to it },
                extra[PLATFORM]?.let { "sec-ch-ua-platform" to it }, extra[LANGUAGE]?.let { "Accept-Language" to it },
            ).toMap()
        }

        /** What [extra] and [into] kept; null when no browser is known. */
        fun from(extra: Map<String, String>?): BrowserIdentity? =
            extra?.get(UA)?.let { BrowserIdentity(it, extra[BRANDS], extra[MOBILE], extra[PLATFORM], extra[LANGUAGE], extra[VERSION], extra[ZONE], extra[LOOK]) }

        /** [tokens] with this identity in place of the one it had; the clock and the window, which no request says, stay. */
        fun into(tokens: Tokens, identity: BrowserIdentity): Tokens =
            tokens.copy(extra = tokens.extra.filterKeys { it !in KEYS } + identity.copy(zone = identity.zone ?: tokens.extra[ZONE], look = identity.look ?: tokens.extra[LOOK]).extra())

        /** From the headers of a request the browser made; null when it is not a browser's. */
        fun of(header: (String) -> String?, version: String? = null): BrowserIdentity? {
            val ua = clean(header("User-Agent"), 400)?.takeIf { it.startsWith("Mozilla/") } ?: return null
            return BrowserIdentity(ua, clean(header("sec-ch-ua"), 300), clean(header("sec-ch-ua-mobile"), 8), clean(header("sec-ch-ua-platform"), 40), clean(header("Accept-Language"), 200), version)
        }

        /** A pasted session with the user agent typed beside it, or none. */
        fun pasted(userAgent: String?): BrowserIdentity? = clean(userAgent, 400)?.takeIf { it.startsWith("Mozilla/") }?.let { BrowserIdentity(it) }

        /** One line of printable ASCII: these end in a request's headers. */
        private fun clean(value: String?, max: Int): String? = value?.trim()?.takeIf { it.isNotEmpty() && it.length <= max && it.all { c -> c in ' '..'~' } }
    }
}

/**
 * The first address a window opens: it writes down what the browser says of itself ([identity]) and
 * sends it on to [next], the service's sign-in page (or, with none, shows an empty page). On Desktop it
 * listens on this computer for that one request; in the container the gate answers in its place
 * ([BrowserGate]). It asks nothing and runs nothing in the page.
 */
internal class StartPage(private val next: String?) : AutoCloseable {
    init { require(next == null || next.all { it in '!'..'~' }) { "not an address" } } // It ends in a header's line.
    private val path = "/" + java.math.BigInteger(130, java.security.SecureRandom()).toString(36)
    private val seen = CompletableFuture<BrowserIdentity>()
    private var socket: ServerSocket? = null
    @Volatile var url: String = "http://$GATE_HOST$path"
        private set

    /** Null when no browser came within [timeoutMs]. */
    fun identity(timeoutMs: Long): BrowserIdentity? = runCatching { seen.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrNull()

    fun listenHere() {
        val s = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        socket = s
        url = "http://127.0.0.1:${s.localPort}$path"
        Thread({
            // A few requests at most: the window's own, and the site icon it may ask for.
            runCatching { repeat(20) { s.accept().use { c -> c.soTimeout = 5_000; serve(c) } } }
        }, "browser-start").apply { isDaemon = true }.start()
    }

    private fun serve(c: Socket) = runCatching {
        val head = HttpHead.read(c.getInputStream()) ?: return@runCatching
        c.getOutputStream().write(answer(head)); c.getOutputStream().flush()
    }

    /** The answer to [head], whose address is without its host. */
    fun answer(head: HttpHead): ByteArray {
        if (head.method != "GET" || head.target != path) return "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
        BrowserIdentity.of({ head.header(it) })?.let { seen.complete(it) }
        return (if (next != null) "HTTP/1.1 302 Found\r\nLocation: $next\r\n" else "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n").plus("Referrer-Policy: no-referrer\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").toByteArray()
    }

    override fun close() { runCatching { socket?.close() } }

    companion object {
        /** A name that can only mean the machine itself, so nothing outside is ever asked for it; the gate knows it. */
        const val GATE_HOST = "trackhop-start.localhost"
    }
}

/** The first lines of an HTTP request, read without taking a byte more than them. */
internal class HttpHead(val method: String, val target: String, val headers: List<Pair<String, String>>) {
    fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second

    companion object {
        private const val MAX = 64 * 1024

        /** Null when the other side left, or what came is not a request. */
        fun read(input: InputStream): HttpHead? {
            val b = java.io.ByteArrayOutputStream()
            var last4 = 0
            while (true) {
                val c = input.read()
                if (c < 0 || b.size() >= MAX) return null
                b.write(c)
                last4 = (last4 shl 8) or c
                if (last4 == 0x0d0a0d0a) break
            }
            val lines = b.toString(Charsets.ISO_8859_1).split("\r\n").filter { it.isNotEmpty() }
            val first = lines.firstOrNull()?.split(' ') ?: return null
            if (first.size != 3 || !first[2].startsWith("HTTP/1.")) return null
            val headers = lines.drop(1).map { l -> val i = l.indexOf(':'); if (i <= 0) return null else l.substring(0, i) to l.substring(i + 1).trim() }
            return HttpHead(first[0], first[1], headers)
        }

        /** Everything from [from] to [to], until one of them ends. */
        fun copy(from: InputStream, to: OutputStream) {
            val buf = ByteArray(16 * 1024)
            while (true) { val n = from.read(buf); if (n < 0) return; to.write(buf, 0, n); to.flush() }
        }
    }
}
