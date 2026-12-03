package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Chrome DevTools Protocol over one WebSocket (java.net.http, nothing added): commands with an id
 * and their answers, and the browser's events queued in [events] for the caller's thread. Answers are
 * never awaited on the socket's own thread, so a caller reading [events] can send commands freely.
 */
internal class Cdp internal constructor() : AutoCloseable {
    class Event(val method: String, val params: JsonObject, val session: String?)
    class CdpException(message: String) : Exception(message)

    private lateinit var socket: WebSocket
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
    private val sendLock = Any()
    /** The events, in the order the browser sent them. */
    val events = LinkedBlockingQueue<Event>()
    @Volatile var closed = false
        private set

    /** [method] with [params], on [session] (a page attached with flatten) or the browser; its result. */
    fun call(method: String, params: JsonObject = EMPTY, session: String? = null, timeoutMs: Long = 30_000): JsonObject {
        if (closed) throw CdpException("the browser is gone")
        val id = nextId.getAndIncrement()
        val f = CompletableFuture<JsonObject>()
        pending[id] = f
        val msg = buildJsonObject {
            put("id", id); put("method", method); put("params", params)
            if (session != null) put("sessionId", session)
        }
        // One send at a time: the socket refuses a send while the previous one is still going out.
        try {
            synchronized(sendLock) { socket.sendText(msg.toString(), true).get(10, TimeUnit.SECONDS) }
        } catch (e: Exception) {
            pending.remove(id)
            throw CdpException("$method: could not reach the browser (${e.message})")
        }
        return try {
            f.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        } catch (e: java.util.concurrent.TimeoutException) {
            throw CdpException("$method: no answer from the browser in ${timeoutMs / 1000} s")
        } finally {
            pending.remove(id)
        }
    }

    /** One message from the browser: an answer completes its command, anything else is an event. */
    internal fun received(text: String) {
        val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val id = (o["id"] as? JsonPrimitive)?.intOrNull
        if (id != null) {
            val f = pending[id] ?: return
            val err = o["error"] as? JsonObject
            if (err != null) f.completeExceptionally(CdpException((err["message"] as? JsonPrimitive)?.contentOrNull ?: err.toString()))
            else f.complete(o["result"] as? JsonObject ?: EMPTY)
            return
        }
        val method = (o["method"] as? JsonPrimitive)?.contentOrNull ?: return
        events.add(Event(method, o["params"] as? JsonObject ?: EMPTY, (o["sessionId"] as? JsonPrimitive)?.contentOrNull))
    }

    private fun gone() {
        closed = true
        pending.values.forEach { it.completeExceptionally(CdpException("the browser is gone")) }
        events.add(Event(GONE, EMPTY, null))
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(2, TimeUnit.SECONDS) }
        runCatching { socket.abort() }
    }

    companion object {
        val EMPTY = JsonObject(emptyMap())
        /** The event queued when the connection ends. */
        const val GONE = "Trackhop.gone"

        fun connect(wsUrl: String): Cdp {
            val c = Cdp()
            val text = StringBuilder()
            val listener = object : WebSocket.Listener {
                override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                    text.append(data)
                    if (last) { val t = text.toString(); text.setLength(0); c.received(t) }
                    ws.request(1)
                    return null
                }
                override fun onClose(ws: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? { c.gone(); return null }
                override fun onError(ws: WebSocket, error: Throwable) = c.gone()
            }
            c.socket = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                .newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URI(wsUrl), listener).get(15, TimeUnit.SECONDS)
            return c
        }
    }
}

/** The object at [key], or null. */
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.mapNotNull { (k, v) ->
    val e: JsonElement = when (v) {
        null -> return@mapNotNull null
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }
    k to e
}.toMap())
