// The JDK's own web client, as the server's pages use it for pictures and the webhook: the engine's one underneath.
package java.net.http

import java.net.URI
import java.time.Duration
import okhttp3.RequestBody.Companion.toRequestBody

class HttpRequest private constructor(internal val whole: okhttp3.Request, internal val wait: Duration?) {
    class Builder internal constructor(uri: URI) {
        private val r = okhttp3.Request.Builder().url(uri.toString()); private var wait: Duration? = null
        fun timeout(d: Duration): Builder { wait = d; return this }
        fun header(name: String, value: String): Builder { r.addHeader(name, value); return this }
        fun GET(): Builder { r.get(); return this }
        fun method(name: String, b: BodyPublisher): Builder { r.method(name, if (name == "GET" || b.bytes.isEmpty() && name != "POST" && name != "PUT") null else b.bytes.toRequestBody()); return this }
        fun POST(b: BodyPublisher): Builder { r.post(b.bytes.toRequestBody()); return this }
        fun build() = HttpRequest(r.build(), wait)
    }
    class BodyPublisher internal constructor(internal val bytes: ByteArray)
    object BodyPublishers { fun ofString(s: String) = BodyPublisher(s.encodeToByteArray()); fun ofByteArray(b: ByteArray) = BodyPublisher(b); fun ofFile(p: java.nio.file.Path) = BodyPublisher(p.file.readBytes()); fun noBody() = BodyPublisher(ByteArray(0)) }
    companion object { fun newBuilder(uri: URI) = Builder(uri) }
}
class HttpResponse<T> internal constructor(private val code: Int, private val body: T, private val given: HttpHeaders) {
    fun statusCode(): Int = code
    fun body(): T = body
    fun headers(): HttpHeaders = given
    fun interface BodyHandler<T> { fun of(b: ByteArray): T }
    object BodyHandlers {
        fun ofString() = BodyHandler { it.decodeToString() }
        fun ofByteArray() = BodyHandler { it }
        fun ofInputStream() = BodyHandler<java.io.InputStream> { java.io.ByteArrayInputStream(it) }
        fun discarding() = BodyHandler { }
    }
}
class HttpHeaders internal constructor(private val h: okhttp3.Headers) { fun firstValue(name: String): java.util.Optional<String> = java.util.Optional(h[name]) }
class HttpClient private constructor(private val b: Builder) {
    enum class Redirect { NEVER, NORMAL, ALWAYS }
    class Builder internal constructor() {
        internal var connect: Duration? = null; internal var redirects = false
        fun connectTimeout(d: Duration): Builder { connect = d; return this }
        fun followRedirects(r: Redirect): Builder { redirects = r != Redirect.NEVER; return this }
        fun proxy(p: java.net.Proxy): Builder = this
        fun build() = HttpClient(this)
        companion object { val NO_PROXY = java.net.Proxy.NO_PROXY }
    }
    fun <T> send(r: HttpRequest, how: HttpResponse.BodyHandler<T>): HttpResponse<T> {
        val ms = java.util.concurrent.TimeUnit.MILLISECONDS
        val c = okhttp3.OkHttpClient.Builder().followRedirects(b.redirects).followSslRedirects(b.redirects).connectTimeout(b.connect?.toMillis() ?: 10_000, ms).readTimeout(r.wait?.toMillis() ?: 30_000, ms).callTimeout(r.wait?.toMillis() ?: 0, ms).build()
        return c.newCall(r.whole).execute().use { a -> HttpResponse(a.code, how.of(a.body?.bytes() ?: ByteArray(0)), HttpHeaders(a.headers)) }
    }
    /** Only for a browser on the same computer, which an iPhone has not. */
    fun newWebSocketBuilder() = WebSocket.Builder()
    /** On a thread of its own; nobody here waits for the answer. */
    fun <T> sendAsync(r: HttpRequest, how: HttpResponse.BodyHandler<T>) = java.util.concurrent.CompletableFuture.supplyAsync { send(r, how) }
    companion object { fun newBuilder() = Builder(); fun newHttpClient() = Builder().build() }
}
interface WebSocket {
    fun request(n: Long)
    fun sendText(text: CharSequence, last: Boolean): java.util.concurrent.CompletableFuture<WebSocket>
    fun sendClose(code: Int, why: String): java.util.concurrent.CompletableFuture<WebSocket>
    fun abort()
    interface Listener {
        fun onText(ws: WebSocket, data: CharSequence, last: Boolean): java.util.concurrent.CompletionStage<*>?
        fun onClose(ws: WebSocket, statusCode: Int, reason: String): java.util.concurrent.CompletionStage<*>?
        fun onError(ws: WebSocket, error: Throwable)
    }
    class Builder internal constructor() {
        fun connectTimeout(d: Duration): Builder = this
        fun buildAsync(to: URI, listener: Listener): java.util.concurrent.CompletableFuture<WebSocket> = throw java.io.IOException("no web sockets on an iPhone")
    }
    companion object { const val NORMAL_CLOSURE = 1000 }
}
