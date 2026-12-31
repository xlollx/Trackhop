@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package okhttp3

import com.xlollx.songport.ios.Sockets
import com.xlollx.songport.ios.failure
import com.xlollx.songport.ios.strict
import com.xlollx.songport.ios.toBytes
import com.xlollx.songport.ios.toData
import platform.Foundation.NSCondition
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.addValue
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

/**
 * The network of an iPhone. The session keeps nothing (no cookies, no cache, no saved passwords), as OkHttp's client;
 * it opens gzip answers by itself. Proven on the simulator only.
 */
internal val wire: Wire = object : Wire {
    /** The engine follows redirects itself, to keep credentials to their own address: here they are answers like others. */
    private val noRedirects = object : NSObject(), NSURLSessionTaskDelegateProtocol {
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) = completionHandler(null)
    }
    private val session: NSURLSession = NSURLSession.sessionWithConfiguration(NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
        HTTPCookieStorage = null
        HTTPShouldSetCookies = false
        URLCache = null
        URLCredentialStorage = null
        requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        waitsForConnectivity = false
    }, noRedirects, null)

    /** A session of its own for each: it ends when who listens closes the answer. */
    override fun listen(request: Request, limits: Limits): Response {
        val r = NSMutableURLRequest.requestWithURL(NSURL.URLWithString(strict(request.url.toString())) ?: throw java.io.IOException("the system does not take this address"))
        r.setTimeoutInterval(if (limits.read == 0L) 60.0 else limits.read / 1000.0)
        for ((k, v) in request.headers) r.addValue(v, forHTTPHeaderField = k)
        val ear = Ear(request.url.host)
        val own = NSURLSession.sessionWithConfiguration(session.configuration, ear, null)
        ear.task = own.dataTaskWithRequest(r); ear.task!!.resume()
        ear.close = { ear.task!!.cancel(); own.finishTasksAndInvalidate() }
        val http = try { ear.answer(limits.connect + limits.read) } catch (e: java.io.IOException) { ear.close(); throw e }
        val headers = Headers.Builder()
        for ((k, v) in http.allHeaderFields) headers.add(k.toString(), v.toString().filter { it in ' '..'~' || it == '\t' })
        return Response(request, http.statusCode.toInt(), headers.build(), ResponseBody(okio.Buffer(), ear.stream))
    }

    override fun send(request: Request, body: ByteArray?, limits: Limits): Response {
        val url = request.url
        // Only where the engine asks for a short wait: elsewhere the session's own time will do.
        if (limits.connect in 1..8_000) Sockets.probe(url.host, url.port, limits.connect)
        val r = NSMutableURLRequest.requestWithURL(NSURL.URLWithString(strict(url.toString())) ?: throw java.io.IOException("the system does not take this address"))
        r.setHTTPMethod(request.method)
        r.setTimeoutInterval(if (limits.read == 0L) 7.0 * 24 * 3600 else limits.read / 1000.0) // Between one piece and the next.
        for ((k, v) in request.headers) r.addValue(v, forHTTPHeaderField = k)
        // The two the system adds by itself and OkHttp does not: at least nothing in them says who the person is.
        if (request.header("Accept") == null) r.addValue("*/*", forHTTPHeaderField = "Accept")
        if (request.header("Accept-Language") == null) r.addValue("*", forHTTPHeaderField = "Accept-Language")
        if (body != null) r.setHTTPBody(body.toData())

        var data: NSData? = null; var answer: NSURLResponse? = null; var error: NSError? = null
        val done = dispatch_semaphore_create(0)
        val task = session.dataTaskWithRequest(r) { d, a, e -> data = d; answer = a; error = e; dispatch_semaphore_signal(done) }
        task.resume()
        val until = if (limits.call == 0L) DISPATCH_TIME_FOREVER else dispatch_time(DISPATCH_TIME_NOW, limits.call * 1_000_000)
        if (dispatch_semaphore_wait(done, until) != 0L) { task.cancel(); throw java.io.InterruptedIOException("timeout") }
        error?.let { e ->
            Sockets.forget(url.host, url.port)
            throw if (e.domain == NSURLErrorDomain) failure(e.code, url.host) else java.io.IOException(e.localizedDescription)
        }
        val http = answer as? NSHTTPURLResponse ?: throw java.net.ProtocolException("not an http answer")
        val headers = Headers.Builder()
        // Headers written twice come joined by a comma, as the system gives them.
        for ((k, v) in http.allHeaderFields) headers.add(k.toString(), v.toString().filter { it in ' '..'~' || it == '\t' })
        return Response(request, http.statusCode.toInt(), headers.build(), ResponseBody(okio.Buffer().also { b -> data?.let { b.write(it.toBytes()) } }))
    }
}

/** How much of a radio is kept for who listens to it. */
private const val ROOM = 512 * 1024

/** What the system hands over of a radio, piece by piece, for the thread that reads it. */
private class Ear(private val host: String) : NSObject(), NSURLSessionDataDelegateProtocol {
    var task: NSURLSessionDataTask? = null
    var close: () -> Unit = {}
    private val turn = NSCondition()
    private var http: NSHTTPURLResponse? = null
    private var why: NSError? = null
    private var ended = false
    private val pieces = ArrayDeque<ByteArray>(); private var held = 0; private var paused = false

    private inline fun <T> now(what: () -> T): T { turn.lock(); try { return what().also { turn.broadcast() } } finally { turn.unlock() } }
    /** Waits, with the lock held, until [ready]; false when [ms] pass first. */
    private inline fun until(ms: Long, ready: () -> Boolean): Boolean { val end = NSDate.dateWithTimeIntervalSinceNow(ms / 1000.0); while (!ready()) if (!turn.waitUntilDate(end)) return ready(); return true }
    private fun failed(): java.io.IOException = why?.let { if (it.domain == NSURLErrorDomain) failure(it.code, host) else java.io.IOException(it.localizedDescription) } ?: java.io.IOException("unexpected end of stream on $host")

    fun answer(ms: Long): NSHTTPURLResponse {
        turn.lock()
        try { if (!until(ms) { http != null || ended }) throw java.net.SocketTimeoutException("timeout"); return http ?: throw failed() } finally { turn.unlock() }
    }

    val stream = object : java.io.InputStream() {
        private var piece = ByteArray(0); private var at = 0
        private fun more(): Boolean {
            if (at < piece.size) return true
            turn.lock()
            try {
                until(120_000) { pieces.isNotEmpty() || ended } // The system's own time limit between two pieces comes first.
                piece = pieces.removeFirstOrNull() ?: if (why != null) throw failed() else return false
                at = 0; held -= piece.size
                if (paused && held < ROOM / 4) { paused = false; task?.resume() }
                return true
            } finally { turn.unlock() }
        }
        override fun read(): Int = if (more()) piece[at++].toInt() and 0xFF else -1
        override fun read(into: ByteArray, at: Int, length: Int): Int {
            if (length == 0) return 0
            if (!more()) return -1
            val n = minOf(length, piece.size - this.at); piece.copyInto(into, at, this.at, this.at + n); this.at += n; return n
        }
        override fun close() { now { ended = true }; this@Ear.close() }
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) = completionHandler(null)
    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse, completionHandler: (NSURLSessionResponseDisposition) -> Unit) {
        now { http = didReceiveResponse as? NSHTTPURLResponse; if (http == null) ended = true }
        completionHandler(NSURLSessionResponseAllow)
    }
    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) = now {
        val b = didReceiveData.toBytes()
        if (b.isNotEmpty() && !ended) { pieces.addLast(b); held += b.size }
        // Who listens is slower than the station: the rest waits there, not in the phone's memory.
        if (held > ROOM && !paused) { paused = true; dataTask.suspend() }
    }
    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) = now { if (!ended) why = didCompleteWithError; ended = true }
}
