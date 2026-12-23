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
