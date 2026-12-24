package com.xlollx.songport.ytmbridge

import okhttp3.MediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

/**
 * This request, never sent a second time by OkHttp itself. When a connection it had already used drops,
 * OkHttp sends the request again below the client, which only sees the last answer: a playlist made
 * twice, songs added twice. With a body that says it goes once, the failure reaches the client
 * instead; a connection that could not be made at all is still tried elsewhere, as ever.
 */
fun Request.once(): Request = body?.takeIf { !it.isOneShot() }?.let { b ->
    newBuilder().method(method, object : RequestBody() {
        override fun contentType(): MediaType? = b.contentType()
        override fun contentLength(): Long = b.contentLength()
        override fun isOneShot(): Boolean = true
        override fun writeTo(sink: BufferedSink) = b.writeTo(sink)
    }).build()
} ?: this

/** The request behind [e] never left: no address for the host, no connection to it. After any other failure the service may have taken it. */
fun neverSent(e: java.io.IOException): Boolean =
    e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.NoRouteToHostException

/** [e], a client's error over a network failure, came after its request went out: the service may have done what it asked. */
fun lostAnswer(e: Exception): Boolean = (e.cause as? java.io.IOException)?.let { !neverSent(it) } == true
