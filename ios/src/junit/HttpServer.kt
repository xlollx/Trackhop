package com.sun.net.httpserver

import com.xlollx.songport.ios.prova.Asked
import com.xlollx.songport.ios.prova.Given
import com.xlollx.songport.ios.prova.SmallServer
import java.net.InetSocketAddress

class Headers {
    private val all = ArrayList<Pair<String, String>>()
    fun add(name: String, value: String) { all += name to value }
    operator fun set(name: String, value: String) { all.removeAll { it.first.equals(name, true) }; add(name, value) }
    fun getFirst(name: String): String? = all.firstOrNull { it.first.equals(name, true) }?.second
    operator fun get(name: String): List<String>? = all.filter { it.first.equals(name, true) }.map { it.second }.ifEmpty { null }
    internal fun list(): List<Pair<String, String>> = all
}
class HttpExchange internal constructor(private val a: Asked) {
    val requestMethod: String = a.method
    val requestURI = RequestUri(java.net.URI(a.target))
    val requestHeaders: Headers = Headers().also { h -> a.headers.forEach { h.add(it.first, it.second) } }
    val requestBody: java.io.InputStream = java.io.ByteArrayInputStream(a.body)
    val responseHeaders: Headers = Headers()
    val responseBody = java.io.ByteArrayOutputStream()
    internal var code = 0
    fun sendResponseHeaders(c: Int, size: Long) { code = c }
    fun close() {}
}
/** For Kotlin the JDK's texts may or may not be null: here a part that is missing is an empty text. */
class RequestUri(u: java.net.URI) {
    val path: String = u.path.orEmpty(); val rawPath: String = u.rawPath.orEmpty(); val query: String = u.query.orEmpty(); val rawQuery: String = u.rawQuery.orEmpty()
    private val whole = u.toString()
    override fun toString() = whole
}
fun interface HttpHandler { fun handle(ex: HttpExchange) }
class HttpServer private constructor(at: InetSocketAddress) {
    private val doors = ArrayList<Pair<String, HttpHandler>>()
    private val server = SmallServer(at.port, inTurn = true) { a ->
        val h = doors.filter { a.target.substringBefore('?').startsWith(it.first) }.maxByOrNull { it.first.length }?.second
        val ex = HttpExchange(a)
        if (h == null) Given(404, emptyList(), ByteArray(0)) else { h.handle(ex); if (ex.code == 0) Given(0, emptyList(), null) else Given(ex.code, ex.responseHeaders.list(), ex.responseBody.toByteArray()) }
    }
    val address = InetSocketAddress(at.hostName, server.port)
    fun createContext(path: String, h: HttpHandler) { doors += path to h }
    fun start() = server.start()
    fun stop(seconds: Int) = server.stop()
    companion object { fun create(at: InetSocketAddress, waiting: Int) = HttpServer(at) }
}
