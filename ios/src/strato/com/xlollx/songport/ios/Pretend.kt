package com.xlollx.songport.ios

import okhttp3.Request

/** The last word on where a request goes, just before it leaves: whoever sends it, also the web players' clients that have one of their own. */
@kotlin.concurrent.Volatile internal var instead: (Request) -> Request = { it }

/** Only for the tests: every service is [at] ("http://127.0.0.1:18080") instead of its own address; the path stays, the host goes in a header. */
fun pretendServices(at: String) {
    val (host, port) = at.substringAfter("://").split(':')
    instead = { r -> r.newBuilder().url(r.url.newBuilder().scheme("http").host(host).port(port.toInt()).build()).header("X-Host", r.url.host).build() }
}
