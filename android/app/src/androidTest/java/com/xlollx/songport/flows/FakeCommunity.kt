package com.xlollx.songport.flows

import com.xlollx.songport.community.CommunityServer
import com.xlollx.songport.community.ReportText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The reports' database on this phone, with the shapes of the real schema (core's CommunityDatabaseTest runs that one). Trackhop is pointed at it by reflection: only a test can. */
internal class FakeCommunity : AutoCloseable {
    class Call(val function: String, val body: JsonObject)

    val calls = CopyOnWriteArrayList<Call>()
    /** Answers in place of the usual ones, by function; an empty one hangs up without a word. */
    val answers = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile var open = true
    /** Does what is asked, and the answer never arrives. */
    @Volatile var lost = false
    private val kept = HashMap<String, String>()
    private var sha = ""
    /** As the schema: with an empty code the key alone says which. */
    private fun named(o: JsonObject) = text(o, "code").ifEmpty { kept.entries.firstOrNull { it.value == ReportText.sha256(text(o, "delete_key")) }?.key.orEmpty() }
    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))

    init {
        thread(isDaemon = true, name = "fake-community") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
        val base = "http://127.0.0.1:${socket.localPort}"
        point(CommunityServer.Target::class.java.declaredConstructors.first { it.parameterCount == 4 }.apply { isAccessible = true }.newInstance(base, "sb_publishable_test", "$base/status.json", true))
    }

    private fun point(t: Any?) = CommunityServer::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, t)

    private fun serve(s: Socket) {
        val input = s.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val name = line().split(' ').getOrElse(1) { "" }.substringBefore('?').substringAfterLast('/')
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(':').trim().toInt() }
        val body = ByteArray(length).also { b -> var at = 0; while (at < length) { val n = input.read(b, at, length - at); if (n < 0) break; at += n } }.toString(Charsets.UTF_8)
        val out = if (name == "status.json") """{"v":1,"report":$open,"at":"${Instant.now()}"}""" else {
            val o = Json.parseToJsonElement(body).jsonObject
            calls += Call(name, o)
            if (lost) answer(name, o).let { "" } else answers[name] ?: answer(name, o)
        }
        if (out.isEmpty()) return
        val bytes = out.toByteArray()
        s.getOutputStream().run {
            write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush()
        }
    }

    private fun text(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()

    @Synchronized private fun answer(name: String, o: JsonObject): String = when (name) {
        "community_report_submit" -> {
            kept[CODE] = text(o, "delete_hash")
            sha = ReportText.sha256(text(o, "report"))
            """{"ok":true,"code":"$CODE","expires":"${LocalDate.now().plusDays(29)}","sha256":"$sha"}"""
        }
        "community_report_delete" -> """{"deleted":${kept[named(o)] == ReportText.sha256(text(o, "delete_key")) && kept.remove(named(o)) != null}}"""
        else -> if (kept[named(o)] == ReportText.sha256(text(o, "delete_key"))) """{"found":true,"state":"received"${if (text(o, "code").isEmpty()) ""","code":"$CODE","sha256":"$sha","expires":"${LocalDate.now().plusDays(29)}"""" else ""}}""" else """{"found":false}"""
    }

    override fun close() { point(null); runCatching { socket.close() } }

    companion object {
        const val CODE = "K7QM2XFD"
        const val SHOWN = "K7QM-2XFD"
    }
}
