@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package okhttp3

import com.xlollx.songport.ios.Sockets
import com.xlollx.songport.ios.failure
import com.xlollx.songport.ios.strict
import com.xlollx.songport.ios.toBytes
import com.xlollx.songport.ios.toData
import platform.Foundation.NSData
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
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.addValue
import platform.Foundation.dataTaskWithRequest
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
