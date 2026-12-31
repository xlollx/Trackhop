package java.net

import java.io.IOException

class URL internal constructor(private val text: String) {
    private var file: java.io.File? = null
    internal constructor(packed: java.io.File) : this("file:" + packed.path) { file = packed }
    fun openStream(): java.io.InputStream = file?.inputStream() ?: HttpURLConnection(text).inputStream
    fun openConnection(): URLConnection = HttpURLConnection(text)
    override fun toString(): String = text
}
abstract class URLConnection

/**
 * A stream that does not end (a radio with its titles between the sound): over a socket of its own with http, because old
 * stations answer in words only they use ("ICY 200 OK"); with https as every other request.
 */
class HttpURLConnection internal constructor(private val first: String) : URLConnection() {
    var connectTimeout = 15_000; var readTimeout = 60_000; var instanceFollowRedirects = true
    private val asked = LinkedHashMap<String, String>()
    private var socket: Socket? = null
    private var given: Map<String, String> = emptyMap()
    private var code = 0
    private var stream: java.io.InputStream? = null
    fun setRequestProperty(name: String, value: String) { asked[name] = value }

    private fun line(i: java.io.InputStream): String = buildString { while (true) { val c = i.read(); if (c < 0 || c == 10) break; if (c != 13) append(c.toChar()); if (length > 16_384) throw IOException("headers too long") } }
    private fun open(address: String) {
        val u = URI(address)
        if (u.scheme?.lowercase() == "https") {
            val r = okhttp3.Request.Builder().url(address).apply { asked.forEach { (k, v) -> header(k, v) } }.build()
            val a = okhttp3.wire.listen(com.xlollx.songport.ios.instead(r), okhttp3.Limits(connectTimeout.toLong(), readTimeout.toLong(), readTimeout.toLong(), 0))
            code = a.code; given = a.headers.associate { (k, v) -> k.lowercase() to v }; stream = a.body!!.byteStream()
            return
        }
        if (u.scheme?.lowercase() != "http") throw IOException("not an address of a station: $address")
        val host = u.host ?: throw IOException("no host in $address")
        val s = Socket().also { socket = it; it.soTimeout = readTimeout; it.connect(InetSocketAddress(host, if (u.port > 0) u.port else 80), connectTimeout) }
        val path = u.rawPath.orEmpty().ifEmpty { "/" } + u.rawQuery?.let { "?$it" }.orEmpty()
        val head = "GET $path HTTP/1.0\r\nHost: ${u.rawAuthority.substringAfterLast('@')}\r\n" + asked.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
        s.getOutputStream().write(head.encodeToByteArray())
        val i = s.getInputStream()
        // "HTTP/1.0 200 OK", or "ICY 200 OK" of the old stations.
        code = line(i).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an answer of a web server")
        val h = HashMap<String, String>()
        while (true) { val l = line(i); if (l.isEmpty()) break; if (':' in l) h[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        given = h; stream = i
    }
    private fun connected() {
        if (stream != null) return
        var at = first
        repeat(6) {
            open(at)
            val to = given["location"]
            if (!instanceFollowRedirects || code !in 301..308 || to == null) return
            disconnect(); at = URI(at).resolve(to).toString()
        }
        throw IOException("too many redirects")
    }
    val responseCode: Int get() { connected(); return code }
    fun getHeaderField(name: String): String? { connected(); return given[name.lowercase()] }
    val inputStream: java.io.InputStream get() { connected(); return stream!! }
    fun disconnect() { socket?.close(); socket = null; stream?.close(); stream = null }
}

/** iOS says by itself whether there is a network (the app asks it): nothing to list here, and who asks goes on as if there were one. */
class NetworkInterface private constructor(val isUp: Boolean, val isLoopback: Boolean) {
    fun inetAddresses(): java.util.stream.Stream<InetAddress> = java.util.stream.Stream(emptyList())
    companion object { fun networkInterfaces(): java.util.stream.Stream<NetworkInterface> = throw IOException("not listed on an iPhone") }
}
