package okhttp3

import com.xlollx.songport.ios.daScrivere
import java.util.concurrent.TimeUnit
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource

/** The shape of OkHttp the engine uses, over NSURLSession: requests and answers here, addresses and the wire are IP1. */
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
        fun String.toRequestBody(type: MediaType? = null): RequestBody = Whole(encodeToByteArray(), type)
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
        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    }
}
class MultipartBody private constructor() : RequestBody() {
    override fun contentType(): MediaType? = daScrivere("multipart bodies")
    override fun writeTo(sink: BufferedSink): Unit = daScrivere("multipart bodies")
    class Builder { fun setType(t: MediaType) = this; fun addPart(b: RequestBody) = this; fun build(): MultipartBody = daScrivere("multipart bodies (YouTube's covers)") }
}

class HttpUrl private constructor(private val text: String) {
    val scheme: String get() = text.substringBefore(':')
    val host: String get() = daScrivere("the parts of an address")
    val port: Int get() = daScrivere("the parts of an address")
    val pathSegments: List<String> get() = daScrivere("the parts of an address")
    val queryParameterNames: Set<String> get() = daScrivere("the parts of an address")
    fun queryParameterValues(name: String): List<String?> = daScrivere("the parts of an address")
    fun queryParameter(name: String): String? = queryParameterValues(name).firstOrNull()
    fun resolve(link: String): HttpUrl? = daScrivere("a relative address")
    fun newBuilder(): Builder = Builder()
    override fun toString() = text
    class Builder {
        fun addPathSegment(s: String): Builder = daScrivere("building an address")
        fun addPathSegments(s: String): Builder = daScrivere("building an address")
        fun addQueryParameter(name: String, value: String?): Builder = daScrivere("building an address")
        fun setQueryParameter(name: String, value: String?): Builder = daScrivere("building an address")
        fun removeAllQueryParameters(name: String): Builder = daScrivere("building an address")
        fun build(): HttpUrl = daScrivere("building an address")
    }
    companion object {
        fun String.toHttpUrl(): HttpUrl = toHttpUrlOrNull() ?: throw IllegalArgumentException("not an address")
        fun String.toHttpUrlOrNull(): HttpUrl? = daScrivere("reading an address")
    }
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

class ResponseBody(private val b: Buffer) : AutoCloseable {
    fun string(): String = b.readUtf8()
    fun bytes(): ByteArray = b.readByteArray()
    fun source(): BufferedSource = b
    override fun close() {}
}
class Response(val request: Request, val code: Int, val headers: Headers, val body: ResponseBody?) : AutoCloseable {
    val isSuccessful: Boolean get() = code in 200..299
    fun header(name: String, default: String? = null): String? = headers[name] ?: default
    override fun close() {}
}
fun interface Interceptor {
    fun intercept(chain: Chain): Response
    interface Chain { fun request(): Request; fun proceed(request: Request): Response }
}
interface Call { fun execute(): Response; fun cancel() }

class OkHttpClient internal constructor(private val b: Builder) {
    constructor() : this(Builder())
    fun newBuilder(): Builder = b.copy()
    fun newCall(request: Request): Call = daScrivere("the wire (NSURLSession)")
    class Builder {
        private val first = ArrayList<Interceptor>()
        private val network = ArrayList<Interceptor>()
        private val ms = HashMap<String, Long>()
        private var redirects = true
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
}
