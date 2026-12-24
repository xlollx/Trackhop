package com.xlollx.songport.ios

/** Only for the tests: every service is [at] ("http://127.0.0.1:18080") instead of its own address; the path stays, the host goes in a header. */
fun pretendServices(at: String) {
    val (host, port) = at.substringAfter("://").split(':')
    com.xlollx.songport.net.Http.rewrite = { r ->
        r.newBuilder().url(r.url.newBuilder().scheme("http").host(host).port(port.toInt()).build()).header("X-Host", r.url.host).build()
    }
}
