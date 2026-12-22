package java.net

import com.xlollx.songport.ios.daScrivere
import java.io.IOException

open class SocketException(message: String? = null) : IOException(message)
open class ConnectException(message: String? = null) : SocketException(message)
class NoRouteToHostException(message: String? = null) : SocketException(message)
class PortUnreachableException(message: String? = null) : SocketException(message)
class SocketTimeoutException(message: String? = null) : java.io.InterruptedIOException(message)
class UnknownHostException(message: String? = null) : IOException(message)
class ProtocolException(message: String? = null) : IOException(message)
class URISyntaxException(input: String, why: String) : Exception("$why: $input")

/** An address in its parts (RFC 3986, appendix B); throws on what Java refuses for certain: a space, a control character, a bad percent. */
class URI(private val text: String) {
    private val m = PARTS.matchEntire(text) ?: throw URISyntaxException(text, "not an address")
    init {
        if (text.any { it <= ' ' || it in "\"<>\\^`{|}" }) throw URISyntaxException(text, "illegal character")
        if (BAD_PERCENT.containsMatchIn(text)) throw URISyntaxException(text, "bad percent")
    }
    val scheme: String? = m.groups[1]?.value
    val rawAuthority: String? = m.groups[2]?.value
    val rawPath: String? = m.groups[3]?.value
    val rawQuery: String? = m.groups[4]?.value
    val rawFragment: String? = m.groups[5]?.value
    private val hostPort = rawAuthority?.substringAfterLast('@')
    val port: Int = hostPort?.let { PORT.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: -1
    val host: String? = hostPort?.replace(PORT, "")?.takeIf { it.isNotEmpty() && '_' !in it }
    val path: String? get() = rawPath?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    val query: String? get() = rawQuery?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    fun resolve(to: String): URI = daScrivere("a relative address")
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

open class InetAddress(val address: ByteArray) {
    val hostAddress: String? get() = daScrivere("the text of an address")
    val isAnyLocalAddress: Boolean get() = daScrivere("what kind of address")
    val isLinkLocalAddress: Boolean get() = daScrivere("what kind of address")
    val isLoopbackAddress: Boolean get() = daScrivere("what kind of address")
    val isSiteLocalAddress: Boolean get() = daScrivere("what kind of address")
    companion object { fun getAllByName(host: String): Array<InetAddress> = daScrivere("asking the DNS") }
}
class Inet6Address(address: ByteArray) : InetAddress(address)
