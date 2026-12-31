package java.net

import java.io.IOException

open class SocketException(message: String? = null) : IOException(message)
open class ConnectException(message: String? = null) : SocketException(message)
class NoRouteToHostException(message: String? = null) : SocketException(message)
class PortUnreachableException(message: String? = null) : SocketException(message)
class SocketTimeoutException(message: String? = null) : java.io.InterruptedIOException(message)
class UnknownHostException(message: String? = null) : IOException(message)
open class ProtocolException(message: String? = null) : IOException(message)
class URISyntaxException(input: String, why: String) : Exception("$why: $input")

/** An address in its parts (RFC 3986, appendix B); throws on what Java refuses for certain: a space, a control character, a bad percent. */
class URI(private val text: String) {
    private val m = PARTS.matchEntire(text) ?: throw URISyntaxException(text, "not an address")
    init {
        if (text.any { it <= ' ' || it in "\"<>\\^`{|}" }) throw URISyntaxException(text, "illegal character")
        if (BAD_PERCENT.containsMatchIn(text)) throw URISyntaxException(text, "bad percent")
    }
    val scheme: String? = m.groups[1]?.value
    private val place: String? = m.groups[2]?.value
    /** As Java's, that is null for an address without one: who asks for it takes it as there, or looks inside a try. */
    val rawAuthority: String get() = place ?: throw NullPointerException("no authority in the address")
    val authority: String get() = rawAuthority
    val rawUserInfo: String? = place?.takeIf { '@' in it }?.substringBeforeLast('@')
    val rawPath: String? = m.groups[3]?.value
    val rawQuery: String? = m.groups[4]?.value
    val rawFragment: String? = m.groups[5]?.value
    private val hostPort = place?.substringAfterLast('@')
    val port: Int = hostPort?.let { PORT.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: -1
    val host: String? = hostPort?.replace(PORT, "")?.takeIf { it.isNotEmpty() && '_' !in it }
    val path: String? get() = rawPath?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    val query: String? get() = rawQuery?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    /** RFC 3986, 5.2. */
    fun resolve(to: String): URI {
        val r = URI(to)
        if (r.scheme != null) return r
        val head = scheme?.let { "$it:" }.orEmpty()
        val tail = r.rawQuery?.let { "?$it" }.orEmpty() + r.rawFragment?.let { "#$it" }.orEmpty()
        if (r.place != null) return URI(head + to)
        val p = r.rawPath.orEmpty()
        val at = head + place?.let { "//$it" }.orEmpty()
        if (p.isEmpty()) return URI(at + rawPath.orEmpty() + (if (r.rawQuery != null) tail else rawQuery?.let { "?$it" }.orEmpty() + tail))
        val whole = if (p.startsWith('/')) p else rawPath.orEmpty().substringBeforeLast('/', "") + "/" + p
        val out = ArrayList<String>(); val steps = whole.split('/')
        steps.forEachIndexed { i, s -> when (s) { "." -> if (i == steps.lastIndex) out += ""; ".." -> { if (out.size > 1) out.removeAt(out.lastIndex); if (i == steps.lastIndex) out += "" }; else -> out += s } }
        return URI(at + out.joinToString("/") + tail)
    }
    fun toURL(): URL = URL(text)
    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is URI && other.text == text
    override fun hashCode(): Int = text.hashCode()
    private companion object {
        val PARTS = Regex("(?:([A-Za-z][A-Za-z0-9+.-]*):)?(?://([^/?#]*))?([^?#]*)(?:\\?([^#]*))?(?:#(.*))?")
        val PORT = Regex(":(\\d*)$")
        val BAD_PERCENT = Regex("%(?![0-9A-Fa-f]{2})")
    }
}

object URLEncoder {
    fun encode(s: String, charset: java.nio.charset.Charset): String = encode(s, charset.name)
    fun encode(s: String, charset: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            when {
                c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
                c == ' ' -> append('+')
                else -> append('%').append(c.code.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }
}

object URLDecoder {
    fun decode(s: String, charset: java.nio.charset.Charset): String = decode(s, charset.name)
    fun decode(s: String, charset: String): String {
        val out = java.io.ByteArrayOutputStream(s.length); var i = 0
        while (i < s.length) when (val c = s[i]) {
            '+' -> { out.write(' '.code); i++ }
            '%' -> { out.write(s.substring(i + 1, minOf(i + 3, s.length)).takeIf { it.length == 2 }?.toIntOrNull(16) ?: throw IllegalArgumentException("bad percent")); i += 3 }
            else -> { val n = if (c.isHighSurrogate() && i + 1 < s.length) 2 else 1; out.write(s.substring(i, i + n).encodeToByteArray()); i += n }
        }
        return out.toByteArray().decodeToString()
    }
}

class Proxy private constructor() { companion object { val NO_PROXY = Proxy() } }
class MalformedURLException(message: String? = null) : IOException(message)

/** A connection of its own, without TLS: the radios that still stream over http, and "does this host answer at all". */
class Socket(through: Proxy = Proxy.NO_PROXY) : AutoCloseable {
    private var fd = -1
    /** One that came in ([ServerSocket]). */
    internal constructor(from: Int) : this() { fd = from }
    var tcpNoDelay = false
    fun shutdownOutput() { if (fd >= 0) platform.posix.shutdown(fd, platform.posix.SHUT_WR) }
    var soTimeout: Int = 0
    fun connect(to: InetSocketAddress, ms: Int) { fd = com.xlollx.songport.ios.Sockets.connect(to.hostName, to.port, ms.toLong()) }
    fun getOutputStream(): java.io.OutputStream = object : java.io.OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(bytes: ByteArray, at: Int, length: Int) = com.xlollx.songport.ios.Sockets.write(fd, bytes.copyOfRange(at, at + length), 15_000)
    }
    fun getInputStream(): java.io.InputStream = object : java.io.InputStream() {
        private var held = ByteArray(0); private var at = 0
        private fun more(): Boolean { if (at < held.size) return true; val b = ByteArray(8192); val n = com.xlollx.songport.ios.Sockets.read(fd, b, soTimeout.toLong()); if (n < 0) return false; held = b.copyOf(n); at = 0; return true }
        override fun read(): Int = if (more()) held[at++].toInt() and 0xFF else -1
        override fun read(into: ByteArray, at: Int, length: Int): Int {
            if (length == 0) return 0
            if (!more()) return -1
            val n = minOf(length, held.size - this.at); held.copyInto(into, at, this.at, this.at + n); this.at += n; return n
        }
    }
    override fun close() { if (fd >= 0) { com.xlollx.songport.ios.Sockets.close(fd); fd = -1 } }
}

/** Only on the phone's own address, whatever [at] says: the page a sign-in window opens first ([com.xlollx.songport.server.StartPage]). */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class ServerSocket(port: Int, waiting: Int, @Suppress("UNUSED_PARAMETER") at: InetAddress) : AutoCloseable {
    private val open = com.xlollx.songport.ios.Sockets.listen(port, waiting)
    constructor(port: Int) : this(port, 50, InetAddress.getLoopbackAddress())
    private val lock = com.xlollx.songport.ios.newLock()
    private inline fun <T> synchronized(what: () -> T): T { lock.lock(); try { return what() } finally { lock.unlock() } }
    @kotlin.concurrent.Volatile private var closed = false
    private var waited = false; private var gone = false
    val localPort: Int get() = open.second
    private fun end() { if (!gone) { gone = true; com.xlollx.songport.ios.Sockets.close(open.first) } }
    /** Closed by the one that waits, so that its number is nobody else's meanwhile. */
    fun accept(): Socket {
        synchronized { waited = true }
        try { return next() } finally { synchronized { waited = false; if (closed) end() } }
    }
    private fun next(): Socket {
        while (true) {
            if (closed) throw SocketException("Socket closed")
            if (!com.xlollx.songport.ios.Sockets.ready(open.first, platform.posix.POLLIN.toInt(), 200)) continue
            val c = platform.posix.accept(open.first, null, null)
            if (c >= 0) return Socket(c)
            platform.posix.usleep(20_000u)
        }
    }
    override fun close() = synchronized { closed = true; if (!waited) end() }
}

open class InetAddress(val address: ByteArray) {
    override fun equals(other: Any?): Boolean = other is InetAddress && other.address.contentEquals(address)
    override fun hashCode(): Int = address.contentHashCode()
    private fun at(i: Int) = address[i].toInt() and 0xFF
    private val v4 get() = address.size == 4
    val hostName: String get() = hostAddress
    val hostAddress: String get() = if (v4) address.indices.joinToString(".") { at(it).toString() } else (0 until 16 step 2).joinToString(":") { (at(it) * 256 + at(it + 1)).toString(16) }
    val isAnyLocalAddress: Boolean get() = address.all { it == 0.toByte() }
    val isMulticastAddress: Boolean get() = if (v4) at(0) and 0xF0 == 0xE0 else at(0) == 0xFF
    val isLinkLocalAddress: Boolean get() = if (v4) at(0) == 169 && at(1) == 254 else at(0) == 0xFE && at(1) and 0xC0 == 0x80
    val isLoopbackAddress: Boolean get() = if (v4) at(0) == 127 else (0..14).all { at(it) == 0 } && at(15) == 1
    val isSiteLocalAddress: Boolean get() = if (v4) at(0) == 10 || at(0) == 172 && at(1) and 0xF0 == 16 || at(0) == 192 && at(1) == 168 else at(0) == 0xFE && at(1) and 0xC0 == 0xC0
    companion object {
        /** Asked for only on a computer, for its name: the phone says "iPhone". */
        fun getLocalHost(): InetAddress = getLoopbackAddress()
        fun getLoopbackAddress(): InetAddress = Inet4Address(byteArrayOf(127, 0, 0, 1))
        fun getByAddress(b: ByteArray): InetAddress = if (b.size == 4) Inet4Address(b) else Inet6Address(b)
        fun getByAddress(name: String?, b: ByteArray): InetAddress = getByAddress(b)
        fun getByName(host: String): InetAddress = getAllByName(host).first()
        fun getAllByName(host: String): Array<InetAddress> = com.xlollx.songport.ios.Sockets.look(host).map { getByAddress(it) }.toTypedArray()
    }
}
class Inet4Address(address: ByteArray) : InetAddress(address)
class Inet6Address(address: ByteArray) : InetAddress(address) { companion object { fun getByAddress(name: String?, b: ByteArray, zone: Int): Inet6Address = Inet6Address(b) } }
class InetSocketAddress(val address: InetAddress?, val port: Int) {
    constructor(port: Int) : this(Inet4Address(ByteArray(4)), port)
    constructor(host: String, port: Int) : this(null, port) { name = host }
    private var name: String? = null
    val hostName: String get() = name ?: address?.hostAddress.orEmpty()
}
class BindException(message: String? = null) : SocketException(message)

/** A host's name in other alphabets, as it travels ("xn--…") and as it is read. A name that cannot be turned stays or throws, as Java's. */
object IDN {
    fun toASCII(host: String): String = okhttp3.HttpUrl.canonicalHost(host) ?: throw IllegalArgumentException("not a host")
    fun toUnicode(host: String): String = host.split('.').joinToString(".") { l ->
        if (l.startsWith("xn--", ignoreCase = true)) runCatching { decoded(l.drop(4).lowercase()) }.getOrDefault(l) else l
    }

    /** RFC 3492, 6.2. */
    private fun decoded(label: String): String {
        val out = ArrayList<Int>(); label.substringBeforeLast('-', "").forEach { out += it.code }
        var n = 128; var i = 0; var bias = 72; var first = true
        val rest = label.substringAfterLast('-'); var at = 0
        while (at < rest.length) {
            val old = i; var w = 1; var k = 36
            while (true) {
                val d = rest[at++].let { if (it in 'a'..'z') it - 'a' else it.digitToInt() + 26 }
                i += d * w
                val t = (k - bias).coerceIn(1, 26)
                if (d < t) break
                w *= 36 - t; k += 36
            }
            var d = if (first) (i - old) / 700 else (i - old) / 2
            first = false
            d += d / (out.size + 1); var kk = 0
            while (d > 455) { d /= 35; kk += 36 }
            bias = kk + 36 * d / (d + 38)
            n += i / (out.size + 1); i %= out.size + 1
            out.add(i++, n)
        }
        return out.joinToString("") { java.lang.Character.toChars(it).concatToString() }
    }
}
