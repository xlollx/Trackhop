package okhttp3.mockwebserver

import com.xlollx.songport.ios.prova.Given
import com.xlollx.songport.ios.prova.SmallServer
import java.util.concurrent.TimeUnit
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer

class MockResponse {
    internal var code = 200
    internal var body = ByteArray(0)
    internal var delayMs = 0L
    internal val headers = Headers.Builder()
    fun clone(): MockResponse = MockResponse().also { n -> n.code = code; n.body = body; n.delayMs = delayMs; n.policy = policy; headers.build().forEach { (k, v) -> n.headers.add(k, v) } }
    /** In pieces of [n] bytes on the JVM; here in one, with its length known. */
    fun setChunkedBody(s: String, n: Int): MockResponse = setBody(s)
    fun setResponseCode(c: Int): MockResponse { code = c; return this }
    fun setBody(s: String): MockResponse { body = s.encodeToByteArray(); return this }
    fun getBody(): Buffer? = Buffer().also { it.write(body) }
    fun setBody(b: Buffer): MockResponse { body = b.clone().readByteArray(); return this }
    fun setHeader(name: String, value: Any): MockResponse { headers[name] = value.toString(); return this }
    fun addHeader(name: String, value: Any): MockResponse { headers.add(name, value.toString()); return this }
    internal var policy = SocketPolicy.KEEP_OPEN
    fun setSocketPolicy(p: SocketPolicy): MockResponse { policy = p; return this }
    fun setBodyDelay(n: Long, u: TimeUnit): MockResponse { delayMs = u.toMillis(n); return this }
}
enum class SocketPolicy { KEEP_OPEN, DISCONNECT_AT_START, DISCONNECT_AFTER_REQUEST }
class RecordedRequest(val method: String?, val path: String?, val headers: Headers, val body: Buffer, val requestUrl: HttpUrl?) {
    val bodySize: Long = body.size
    fun getHeader(name: String): String? = headers[name]
}
abstract class Dispatcher { abstract fun dispatch(request: RecordedRequest): MockResponse }
class QueueDispatcher : Dispatcher() {
    internal val queue: MutableList<MockResponse> = java.util.Collections.synchronizedList(ArrayList())
    private var failFast = false
    fun setFailFast(yes: Boolean) { failFast = yes }
    override fun dispatch(request: RecordedRequest): MockResponse {
        while (true) {
            queue.removeFirstOrNull()?.let { return it }
            if (failFast) return MockResponse().setResponseCode(404)
            java.lang.Thread.sleep(5)
        }
    }
}
class MockWebServer : AutoCloseable {
    override fun close() = shutdown()
    var dispatcher: Dispatcher = QueueDispatcher()
    private val seen: MutableList<RecordedRequest> = java.util.Collections.synchronizedList(ArrayList())
    private val count = java.util.concurrent.atomic.AtomicInteger()
    val requestCount: Int get() = count.get()
    private var up: SmallServer? = null
    private fun running(): SmallServer = up ?: SmallServer(0, inTurn = false) { a ->
        val h = Headers.Builder().apply { a.headers.forEach { add(it.first, it.second) } }.build()
        val r = RecordedRequest(a.method, a.target, h, Buffer().also { it.write(a.body) }, "http://${a.host}${a.target}".toHttpUrl())
        count.incrementAndGet(); seen += r
        dispatcher.dispatch(r).let { if (it.delayMs > 0) java.lang.Thread.sleep(it.delayMs); Given(it.code, it.headers.build().toList(), it.body.takeIf { _ -> it.policy == SocketPolicy.KEEP_OPEN }) }
    }.also { up = it; it.start() }
    fun start() { running() }
    fun shutdown() { up?.stop() }
    val hostName: String get() = "localhost"
    val port: Int get() = running().port
    fun url(path: String): HttpUrl = "http://$hostName:$port/${path.removePrefix("/")}".toHttpUrl()
    fun enqueue(r: MockResponse) { (dispatcher as QueueDispatcher).queue += r }
    fun takeRequest(): RecordedRequest = takeRequest(60, TimeUnit.SECONDS) ?: throw AssertionError("no request")
    fun takeRequest(n: Long, u: TimeUnit): RecordedRequest? {
        val end = java.lang.System.nanoTime() + u.toMillis(n) * 1_000_000
        while (true) { seen.removeFirstOrNull()?.let { return it }; if (java.lang.System.nanoTime() > end) return null; java.lang.Thread.sleep(2) }
    }
}
