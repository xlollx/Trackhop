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
        fun build() = Headers(l.toList())
    }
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
class MultipartBody private constructor() : RequestBody() {
    override fun contentType(): MediaType? = daScrivere("multipart bodies")
    override fun writeTo(sink: BufferedSink): Unit = daScrivere("multipart bodies")
    class Builder { fun setType(t: MediaType) = this; fun addPart(b: RequestBody) = this; fun build(): MultipartBody = daScrivere("multipart bodies (YouTube's covers)") }
}

class Request private constructor(val url: HttpUrl, val method: String, val headers: Headers, val body: RequestBody?) {
    fun header(name: String): String? = headers[name]
    fun newBuilder() = Builder(url, method, headers.newBuilder(), body)
    class Builder internal constructor(private var url: HttpUrl?, private var method: String, private val h: Headers.Builder, private var body: RequestBody?) {
        constructor() : this(null, "GET", Headers.Builder(), null)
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
        fun build() = Request(url ?: throw IllegalStateException("url == null"), method, h.build(), body)
    }
}

/** An answer's body, already here whole. */
class ResponseBody(private val b: Buffer) : AutoCloseable {
    fun string(): String = b.readUtf8()
    fun bytes(): ByteArray = b.readByteArray()
    fun source(): BufferedSource = b
    fun contentLength(): Long = b.size
    override fun close() {}
    companion object { fun create(type: MediaType?, text: String) = ResponseBody(Buffer().also { it.write(text.encodeToByteArray()) }) }
}
enum class Protocol { HTTP_1_1, HTTP_2 }
class Response(val request: Request, val code: Int, val headers: Headers, val body: ResponseBody?) : AutoCloseable {
    val isSuccessful: Boolean get() = code in 200..299
    fun header(name: String, default: String? = null): String? = headers[name] ?: default
    override fun close() {}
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
    interface Chain { fun request(): Request; fun proceed(request: Request): Response }
}
interface Call { fun execute(): Response }

/** How long each part of a call may take, in ms; 0: no limit. [read]: between one piece of the answer and the next. */
class Limits(val connect: Long, val read: Long, val write: Long, val call: Long)

/**
 * How one request leaves the phone and its answer comes back, whole, no redirect followed. A failure is the exception
 * OkHttp throws for it, because the engine tells "nothing was sent" from "no answer" by them ([java.net.ConnectException],
 * [java.net.UnknownHostException], [java.net.SocketTimeoutException] "connect …"). NSURLSession on an iPhone (src/ios),
 * sockets in the trial on Linux (src/prova-linux): `wire` there.
 */
interface Wire { fun send(request: Request, body: ByteArray?, limits: Limits): Response }

class OkHttpClient internal constructor(private val b: Builder) {
    constructor() : this(Builder())
    fun newBuilder(): Builder = b.copy()
    fun newCall(request: Request): Call = object : Call {
        override fun execute(): Response = through(b.first, request) { asked -> followed(asked) }
    }

    private fun through(steps: List<Interceptor>, request: Request, last: (Request) -> Response): Response =
        if (steps.isEmpty()) last(request) else steps.first().intercept(object : Interceptor.Chain {
            override fun request() = request
            override fun proceed(request: Request) = through(steps.drop(1), request, last)
        })

    /** Redirects, for the few calls that leave them to the client: 20 at most, Authorization only to its own address. */
    private fun followed(first: Request): Response {
        var req = first; var hops = 0
        while (true) {
            val r = through(b.network, dressed(req)) { wire.send(it, bytes(it), b.limits()) }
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
        internal fun limits() = Limits(ms["connect"] ?: 10_000, ms["read"] ?: 10_000, ms["write"] ?: 10_000, ms["call"] ?: 0)
        fun addInterceptor(i: Interceptor): Builder { first += i; return this }
        fun addNetworkInterceptor(i: Interceptor): Builder { network += i; return this }
        fun connectTimeout(n: Long, u: TimeUnit): Builder { ms["connect"] = u.toMillis(n); return this }
        fun readTimeout(n: Long, u: TimeUnit): Builder { ms["read"] = u.toMillis(n); return this }
        fun writeTimeout(n: Long, u: TimeUnit): Builder { ms["write"] = u.toMillis(n); return this }
        fun callTimeout(n: Long, u: TimeUnit): Builder { ms["call"] = u.toMillis(n); return this }
        fun followRedirects(yes: Boolean): Builder { redirects = yes; return this }
        fun followSslRedirects(yes: Boolean): Builder = this
        fun retryOnConnectionFailure(yes: Boolean): Builder = this
        fun build() = OkHttpClient(copy())
        internal fun copy() = Builder().also { it.first += first; it.network += network; it.ms += ms; it.redirects = redirects }
    }
    private companion object { val REDIRECTS = setOf(300, 301, 302, 303, 307, 308) }
}
