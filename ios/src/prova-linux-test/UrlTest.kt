package com.xlollx.songport.ios.prova

import kotlin.test.Test
import kotlin.test.assertEquals
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The layer's addresses against what OkHttp 4.12.0 itself answered on the JVM (Gold.java wrote okhttp-4.12-urls.txt). */
class UrlTest {
    private fun plain(s: String) = Regex("\\\\u([0-9a-f]{4})").replace(s) { it.groupValues[1].toInt(16).toChar().toString() }
    private fun seen(u: HttpUrl?): String = if (u == null) "null" else
        "$u ${u.scheme} ${u.host} ${u.port} ${u.encodedPath} ${u.pathSegments} ${u.encodedQuery} ${u.encodedFragment} ${u.username} ${u.password}" +
            u.queryParameterNames.joinToString("") { " $it=${u.queryParameterValues(it)}" }

    @Test fun addressesAreReadAndWrittenAsOkHttpDoes() {
        val wrong = ArrayList<String>(); var n = 0
        for (line in java.io.File("../../ios/src/prova-linux-test/okhttp-4.12-urls.txt").readText().lines().filter { it.isNotEmpty() }) {
            val f = line.split('|').map { plain(it) }
            val got = when (f[0]) {
                "P" -> seen(f[1].toHttpUrlOrNull())
                "R" -> seen(f[1].toHttpUrl().resolve(f[2]))
                "S" -> seen(f[1].toHttpUrl().newBuilder().addPathSegment(f[2]).build())
                "M" -> seen(f[1].toHttpUrl().newBuilder().addPathSegments(f[2]).build())
                "Q" -> seen("http://h/x?z=1".toHttpUrl().newBuilder().addQueryParameter(f[1], f[1]).setQueryParameter("z", f[1]).addQueryParameter("n", null).build())
                "F" -> FormBody.Builder().add(f[1], f[1]).build().let { b -> okio.Buffer().also { b.writeTo(it) }.readUtf8() + " " + b.contentType() }
                "D" -> continue
                else -> seen("https://api.x.org/v1?a=1".toHttpUrl().newBuilder().scheme("http").host("127.0.0.1").port(8080).build())
            }
            n++
            if (got != f.last()) wrong += "${f.dropLast(1)}\n   OkHttp: ${f.last()}\n   layer:  $got"
        }
        assertEquals("", wrong.joinToString("\n"), "of $n")
        assertEquals("http://h/x?b=2&%61=4&c", "http://h/x?a=1&b=2&a=3&%61=4&c".toHttpUrl().newBuilder().removeAllQueryParameters("a").build().toString())
        assertEquals("http://h/x", "http://h/x?a=1&a=3".toHttpUrl().newBuilder().removeAllQueryParameters("a").build().toString())
    }
}
