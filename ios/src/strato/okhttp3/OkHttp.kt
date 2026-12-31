package okhttp3

import com.xlollx.songport.ios.daScrivere
import java.util.concurrent.TimeUnit
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource

/** The shape of OkHttp the engine uses: requests, answers and the order things happen in; how a request leaves is [Wire], addresses are in HttpUrl.kt. */
class Headers private constructor(private val all: List<Pair<String, String>>) : Iterable<Pair<String, String>> {
    operator fun get(name: String): String? = all.lastOrNull { it.first.equals(name, true) }?.second
    fun names(): Set<String> = all.map { it.first }.distinctBy { it.lowercase() }.toSet()
    fun values(name: String): List<String> = all.filter { it.first.equals(name, true) }.map { it.second }
    val size: Int get() = all.size
    override fun iterator() = all.iterator()
    fun newBuilder() = Builder().also { b -> all.forEach { b.add(it.first, it.second) } }
    class Builder {
        private val l = ArrayList<Pair<String, String>>()
        fun add(name: String, value: String): Builder {
            require(name.isNotEmpty() && name.all { it in '!'..'~' }) { "header name" }
            require(value.all { it == '\t' || it in ' '..'~' }) { "header value" }
            l += name to value.trim(); return this
        }
        operator fun set(name: String, value: String): Builder { removeAll(name); return add(name, value) }
        fun removeAll(name: String): Builder { l.removeAll { it.first.equals(name, true) }; return this }
        internal fun clear() = l.clear()
        fun build() = Headers(l.toList())
    }
    companion object { fun headersOf(vararg pairs: String): Headers = Builder().also { b -> for (i in pairs.indices step 2) b.add(pairs[i], pairs[i + 1]) }.build() }
}

class MediaType private constructor(private val text: String) {
    override fun toString() = text
    companion object {
        fun String.toMediaType(): MediaType = MediaType(this)
        fun String.toMediaTypeOrNull(): MediaType? = MediaType(this)
    }
}

abstract class RequestBody {
    abstract fun contentType(): MediaType?
    abstract fun writeTo(sink: BufferedSink)
    open fun contentLength(): Long = -1
    open fun isOneShot(): Boolean = false
    companion object {
        private class Whole(val b: ByteArray, val t: MediaType?) : RequestBody() {
            override fun contentType() = t
            override fun writeTo(sink: BufferedSink) { sink.write(b) }
        }
        /** As OkHttp: a text whose type names no charset is sent as "…; charset=utf-8". */
        fun String.toRequestBody(type: MediaType? = null): RequestBody =
            Whole(encodeToByteArray(), if (type == null || "charset=" in type.toString().lowercase()) type else with(MediaType) { "$type; charset=utf-8".toMediaType() })
        fun ByteArray.toRequestBody(type: MediaType? = null): RequestBody = Whole(this, type)
        fun create(type: MediaType?, b: ByteArray): RequestBody = Whole(b, type)
    }
}
class FormBody private constructor(private val text: String) : RequestBody() {
    override fun contentType(): MediaType = with(MediaType) { "application/x-www-form-urlencoded".toMediaType() }
    override fun writeTo(sink: BufferedSink) { sink.write(text.encodeToByteArray()) }
    class Builder {
        private val l = ArrayList<String>()
        fun add(name: String, value: String): Builder { l += enc(name) + "=" + enc(value); return this }
        fun build() = FormBody(l.joinToString("&"))
        private fun enc(s: String) = HttpUrl.encoded(s, HttpUrl.COMPONENT, false, plusToo = true)
    }
}
/** Several bodies in one, as OkHttp writes them: each with its headers, between lines with the same mark. */
class MultipartBody private constructor(private val type: String, private val mark: String, private val parts: List<Part>) : RequestBody() {
    class Part internal constructor(val headers: List<Pair<String, String>>, val body: RequestBody) {
        companion object {
            fun createFormData(name: String, value: String): Part = Part(listOf("Content-Disposition" to "form-data; name=\"${quoted(name)}\""), Plain(value))
            fun createFormData(name: String, file: String?, body: RequestBody): Part =
                Part(listOf("Content-Disposition" to "form-data; name=\"${quoted(name)}\"" + file?.let { "; filename=\"${quoted(it)}\"" }.orEmpty()), body)
            private fun quoted(s: String) = s.replace("\n", "%0A").replace("\r", "%0D").replace("\"", "%22")
            private class Plain(val s: String) : RequestBody() { override fun contentType(): MediaType? = null; override fun writeTo(sink: BufferedSink) { sink.write(s.encodeToByteArray()) } }
        }
    }
    override fun contentType(): MediaType? = with(MediaType) { "$type; boundary=$mark".toMediaType() }
    override fun writeTo(sink: BufferedSink) {
        fun line(s: String) { sink.write((s + "\r\n").encodeToByteArray()) }
        for (p in parts) {
            line("--$mark"); p.headers.forEach { line("${it.first}: ${it.second}") }
            p.body.contentType()?.let { line("Content-Type: $it") }
            val b = Buffer().also { p.body.writeTo(it) }.readByteArray()
            line("Content-Length: ${b.size}"); line(""); sink.write(b); line("")
        }
        line("--$mark--")
    }
    class Builder(private val mark: String = java.util.UUID.randomUUID().toString()) {
        private var type = "multipart/mixed"; private val parts = ArrayList<Part>()
        fun setType(t: MediaType): Builder { type = t.toString(); return this }
        fun addPart(b: RequestBody): Builder { parts += Part(emptyList(), b); return this }
        fun addPart(p: Part): Builder { parts += p; return this }
        fun addPart(h: Headers?, b: RequestBody): Builder { parts += Part(h?.toList().orEmpty(), b); return this }
        fun addFormDataPart(name: String, value: String): Builder = addPart(Part.createFormData(name, value))
        fun addFormDataPart(name: String, file: String?, b: RequestBody): Builder = addPart(Part.createFormData(name, file, b))
        fun build() = MultipartBody(type, mark, parts.toList())
    }
    companion object { val FORM: MediaType = with(MediaType) { "multipart/form-data".toMediaType() }; val MIXED: MediaType = with(MediaType) { "multipart/mixed".toMediaType() } }
}

class Request private constructor(val url: HttpUrl, val method: String, val headers: Headers, val body: RequestBody?, private val tags: Map<String, Any>) {
    fun <T : Any> tag(kind: com.xlollx.songport.ios.JvmClass<T>): T? { @Suppress("UNCHECKED_CAST") return tags[kind.name] as T? }
    fun tag(): Any? = tags[""]
    fun header(name: String): String? = headers[name]
    fun newBuilder() = Builder(url, method, headers.newBuilder(), body, HashMap(tags))
    class Builder internal constructor(private var url: HttpUrl?, private var method: String, private val h: Headers.Builder, private var body: RequestBody?, private val tags: HashMap<String, Any>) {
        constructor() : this(null, "GET", Headers.Builder(), null, HashMap())
        fun tag(kind: com.xlollx.songport.ios.JvmClass<*>, t: Any?): Builder { if (t == null) tags.remove(kind.name) else tags[kind.name] = t; return this }
        fun tag(t: Any?): Builder { if (t == null) tags.remove("") else tags[""] = t; return this }
        fun headers(all: Headers): Builder { h.clear(); for ((k, v) in all) h.add(k, v); return this }
        fun url(u: String): Builder = url(with(HttpUrl) { u.toHttpUrl() })
        fun url(u: HttpUrl): Builder { url = u; return this }
        fun header(name: String, value: String): Builder { h[name] = value; return this }
        fun addHeader(name: String, value: String): Builder { h.add(name, value); return this }
        fun removeHeader(name: String): Builder { h.removeAll(name); return this }
        fun method(m: String, b: RequestBody?): Builder { method = m; body = b; return this }
        fun get() = method("GET", null)
        fun post(b: RequestBody) = method("POST", b)
        fun put(b: RequestBody) = method("PUT", b)
        fun delete(b: RequestBody? = null) = method("DELETE", b)
        fun build() = Request(url ?: throw IllegalStateException("url == null"), method, h.build(), body, tags.toMap())
    }
}

/** An answer's body, already here whole; or [live], read while it comes ([Wire.listen]). */
class ResponseBody internal constructor(private val b: Buffer, private val live: java.io.InputStream?) : AutoCloseable {
    constructor(b: Buffer) : this(b, null)
    internal fun peek(max: Long): ResponseBody = ResponseBody(Buffer().also { it.write(b.clone().readByteArray().let { all -> if (all.size > max) all.copyOf(max.toInt()) else all }) })
    fun string(): String = b.readUtf8()
    fun bytes(): ByteArray = b.readByteArray()
    fun source(): BufferedSource = b
    fun byteStream(): java.io.InputStream = live ?: b.inputStream()
    fun charStream(): java.io.Reader = b.readUtf8().let { java.io.StringReader(it) }
    fun contentLength(): Long = b.size
    override fun close() { live?.close() }
    companion object { fun create(type: MediaType?, text: String) = ResponseBody(Buffer().also { it.write(text.encodeToByteArray()) }) }
}
enum class Protocol { HTTP_1_1, HTTP_2, H2_PRIOR_KNOWLEDGE }
/** Never there: NSURLSession keeps its connections to itself, and looks at them itself before it writes on one. */
class Connection private constructor() { fun protocol(): Protocol = Protocol.HTTP_1_1; fun socket(): java.net.Socket = java.net.Socket() }
class ConnectionSpec private constructor() { companion object { val CLEARTEXT = ConnectionSpec(); val MODERN_TLS = ConnectionSpec(); val COMPATIBLE_TLS = ConnectionSpec() } }
class CookieJar private constructor() { companion object { val NO_COOKIES = CookieJar() } }
/** Told only of what [Wire] can know: that a body is about to leave. */
abstract class EventListener { open fun connectEnd(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy, protocol: Protocol?) {}; open fun requestBodyStart(call: Call) {}; open fun callStart(call: Call) {}; open fun callEnd(call: Call) {} }
fun interface Dns {
    fun lookup(hostname: String): List<java.net.InetAddress>
    companion object { val SYSTEM: Dns = Dns { java.net.InetAddress.getAllByName(it).toList() } }
}
class Response(val request: Request, val code: Int, val headers: Headers, val body: ResponseBody?) : AutoCloseable {
    val isSuccessful: Boolean get() = code in 200..299
    fun header(name: String, default: String? = null): String? = headers[name] ?: default
    fun headers(name: String): List<String> = headers.values(name)
    fun peekBody(max: Long): ResponseBody = body?.peek(max) ?: ResponseBody(Buffer())
    override fun close() { body?.close() }
    class Builder {
        private var request: Request? = null; private var code = -1; private var body: ResponseBody? = null
        private val h = Headers.Builder()
        fun request(r: Request): Builder { request = r; return this }
        fun protocol(p: Protocol): Builder = this
        fun code(c: Int): Builder { code = c; return this }
        fun message(m: String): Builder = this
        fun header(name: String, value: String): Builder { h[name] = value; return this }
        fun body(b: ResponseBody?): Builder { body = b; return this }
        fun build() = Response(checkNotNull(request) { "request == null" }, code, h.build(), body)
    }
}
fun interface Interceptor {
    fun intercept(chain: Chain): Response
    interface Chain { fun request(): Request; fun proceed(request: Request): Response; fun connection(): Connection? = null }
}
class CallTimeout internal constructor() { internal var ms = 0L; fun timeout(n: Long, u: TimeUnit): CallTimeout { ms = u.toMillis(n); return this } }
interface Call {
    fun execute(): Response; fun request(): Request; fun timeout(): CallTimeout; fun cancel()
    /** On a thread of its own. */
    fun enqueue(answer: Callback) { java.lang.Thread({ val r = try { execute() } catch (e: java.io.IOException) { null.also { answer.onFailure(this, e) } }; if (r != null) answer.onResponse(this, r) }).start() }
}
interface Callback { fun onFailure(call: Call, e: java.io.IOException); fun onResponse(call: Call, response: Response) }

/** How long each part of a call may take, in ms; 0: no limit. [read]: between one piece of the answer and the next. */
class Limits(val connect: Long, val read: Long, val write: Long, val call: Long)

/**
 * How one request leaves the phone and its answer comes back, whole, no redirect followed. A failure is the exception
 * OkHttp throws for it, because the engine tells "nothing was sent" from "no answer" by them ([java.net.ConnectException],
 * [java.net.UnknownHostException], [java.net.SocketTimeoutException] "connect …"). NSURLSession on an iPhone (src/ios),
 * sockets in the trial on Linux (src/prova-linux): `wire` there.
 */
interface Wire {
    fun send(request: Request, body: ByteArray?, limits: Limits): Response
    /** The same for an answer that never ends, a radio's: back as soon as its headers are here, its body read while it comes, until it is closed. */
    fun listen(request: Request, limits: Limits): Response
}
/** Who asks for a radio's titles gets the sound with them, for as long as it listens. */
internal val Request.isRadio: Boolean get() = header("Icy-MetaData") != null

object ConnectionPool { fun evictAll() {} }
class OkHttpClient internal constructor(private val b: Builder) {
    constructor() : this(Builder())
    fun newBuilder(): Builder = b.copy()
    /** NSURLSession keeps its connections to itself. */
    val connectionPool: ConnectionPool get() = ConnectionPool
    fun newCall(request: Request): Call = object : Call {
        private val limit = CallTimeout()
        override fun request() = request
        override fun timeout() = limit
        override fun cancel() = Unit
        override fun execute(): Response = through(b.first, request) { asked -> followed(asked, this) }
    }

    private fun through(steps: List<Interceptor>, request: Request, last: (Request) -> Response): Response =
        if (steps.isEmpty()) last(request) else steps.first().intercept(object : Interceptor.Chain {
            override fun request() = request
            override fun proceed(request: Request) = through(steps.drop(1), request, last)
        })

    /** Redirects, for the few calls that leave them to the client: 20 at most, Authorization only to its own address. */
    private fun followed(first: Request, call: Call): Response {
        var req = first; var hops = 0
        while (true) {
            // A client with its own word on addresses (the plugins': nothing at home) has it before anything leaves.
            b.names?.lookup(req.url.host)
            val r = through(b.network, dressed(req)) { r ->
                val body = bytes(r)
                if (body != null) b.listener?.requestBodyStart(call)
                sent(com.xlollx.songport.ios.instead(r), body, b.limits().let { l -> if (call.timeout().ms > 0) Limits(l.connect, l.read, l.write, call.timeout().ms) else l })
            }
            val answer = Response(req, r.code, r.headers, r.body)
            val to = if (b.redirects && r.code in REDIRECTS) r.header("Location")?.let { req.url.resolve(it) } else null
            if (to == null) return answer
            if (++hops > 20) throw java.net.ProtocolException("Too many follow-up requests: $hops")
            val next = req.newBuilder().url(to)
            if (req.method != "GET" && req.method != "HEAD") {
                val same = r.code == 307 || r.code == 308
                next.method(if (same) req.method else "GET", if (same) req.body else null)
                if (!same) { next.removeHeader("Transfer-Encoding"); next.removeHeader("Content-Length"); next.removeHeader("Content-Type") }
            }
            if (to.scheme != req.url.scheme || to.host != req.url.host || to.port != req.url.port) next.removeHeader("Authorization")
            req = next.build()
        }
    }

    /** A question that was open while the phone kept the app asleep is asked again: only one that changes nothing, whatever was heard of it. */
    private fun sent(r: Request, body: ByteArray?, limits: Limits): Response {
        while (true) {
            val from = java.lang.System.currentTimeMillis()
            try { return if (r.isRadio) wire.listen(r, limits) else wire.send(r, body, limits) } catch (e: java.io.IOException) {
                if (r.method != "GET" && r.method != "HEAD" || !com.xlollx.songport.ios.Naps.since(from)) throw e
                java.lang.Thread.sleep(500) // The network wakes up too.
            }
        }
    }

    /** The headers OkHttp adds by itself, so that a server sees the same request from an iPhone. */
    private fun dressed(r: Request): Request = r.newBuilder().apply {
        r.body?.contentType()?.let { header("Content-Type", it.toString()) }
        if (r.header("User-Agent") == null) header("User-Agent", "okhttp/4.12.0")
    }.build()

    private fun bytes(r: Request): ByteArray? = r.body?.let { b -> Buffer().also { b.writeTo(it) }.readByteArray() }

    class Builder {
        internal val first = ArrayList<Interceptor>()
        internal val network = ArrayList<Interceptor>()
        private val ms = HashMap<String, Long>()
        internal var redirects = true
        internal var names: Dns? = null
        internal var listener: EventListener? = null
        fun dns(d: Dns): Builder { names = d.takeIf { it !== Dns.SYSTEM }; return this }
        fun eventListener(l: EventListener): Builder { listener = l; return this }
        fun proxy(p: java.net.Proxy?): Builder = this
        fun cookieJar(j: CookieJar): Builder = this
        fun connectionSpecs(l: List<ConnectionSpec>): Builder = this
        internal fun limits() = Limits(ms["connect"] ?: 10_000, ms["read"] ?: 10_000, ms["write"] ?: 10_000, ms["call"] ?: 0)
        fun addInterceptor(i: Interceptor): Builder { first += i; return this }
        fun interceptors(): MutableList<Interceptor> = first
        fun networkInterceptors(): MutableList<Interceptor> = network
        fun addNetworkInterceptor(i: Interceptor): Builder { network += i; return this }
        fun connectTimeout(n: Long, u: TimeUnit): Builder { ms["connect"] = u.toMillis(n); return this }
        fun readTimeout(n: Long, u: TimeUnit): Builder { ms["read"] = u.toMillis(n); return this }
        fun writeTimeout(n: Long, u: TimeUnit): Builder { ms["write"] = u.toMillis(n); return this }
        fun callTimeout(n: Long, u: TimeUnit): Builder { ms["call"] = u.toMillis(n); return this }
        fun followRedirects(yes: Boolean): Builder { redirects = yes; return this }
        fun followSslRedirects(yes: Boolean): Builder = this
        fun retryOnConnectionFailure(yes: Boolean): Builder = this
        fun build() = OkHttpClient(copy())
        internal fun copy() = Builder().also { it.first += first; it.network += network; it.ms += ms; it.redirects = redirects; it.names = names; it.listener = listener }
    }
    private companion object { val REDIRECTS = setOf(300, 301, 302, 303, 307, 308) }
}
