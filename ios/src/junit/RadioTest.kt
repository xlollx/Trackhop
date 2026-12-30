package com.xlollx.songport.ios.prova

import com.xlollx.songport.ios.instead
import com.xlollx.songport.ios.pretendServices
import com.xlollx.songport.net.Http
import com.xlollx.songport.sync.RadioSampler
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.lang.Thread
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A radio over https that never stops: made up here, its address taken by [pretendServices] as in the app's tests. */
class RadioTest {
    private fun <T> station(what: () -> T): T {
        val door = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        var on = true
        val t = Thread {
            while (on) {
                val s = runCatching { door.accept() }.getOrNull() ?: break
                Thread {
                    runCatching {
                        val i = s.getInputStream(); var ends = 0; val asked = StringBuilder()
                        while (ends < 2) { val c = i.read(); if (c < 0) break; asked.append(c.toChar()); if (c == 10) ends++ else if (c != 13) ends = 0 }
                        val o = s.getOutputStream()
                        if ("GET /moved" in asked) o.write("HTTP/1.0 302 Found\r\nLocation: https://radio.test/live\r\n\r\n".encodeToByteArray())
                        else {
                            o.write("HTTP/1.0 200 OK\r\nContent-Type: audio/mpeg\r\nicy-metaint: 4000\r\n\r\n".encodeToByteArray())
                            var n = 0
                            while (on) { // Never ends by itself.
                                val title = "StreamTitle='Nobody - Made-up ${++n}';".encodeToByteArray(); val block = ByteArray((title.size + 15) / 16 * 16); title.copyInto(block)
                                o.write(ByteArray(4000) { 7 }); o.write(byteArrayOf((block.size / 16).toByte())); o.write(block); o.flush(); Thread.sleep(50)
                            }
                        }
                    }
                    runCatching { s.close() }
                }.start()
            }
        }
        t.start()
        pretendServices("http://127.0.0.1:${door.localPort}")
        Http.dns = object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1")) } // The made-up name has no address.
        try { return what() } finally { on = false; instead = { it }; Http.dns = okhttp3.Dns.SYSTEM; runCatching { door.close() } }
    }

    @Test fun theTitleOnAirOverHttps() = station {
        assertTrue(runBlocking { RadioSampler.sample("https://radio.test/live") }.toString().contains("Made-up 1"))
        assertTrue(runBlocking { RadioSampler.sample("https://radio.test/moved") }.toString().contains("Made-up 1"))
    }

    @Test fun theStationListenedToForAWhile() = station {
        val c = URI("https://radio.test/moved").toURL().openConnection() as HttpURLConnection
        c.setRequestProperty("Icy-MetaData", "1")
        assertEquals(200, c.responseCode); assertEquals("4000", c.getHeaderField("icy-metaint"))
        val i = c.inputStream
        for (n in 1..3) {
            var left = 4000L; while (left > 0) left -= i.skip(left)
            val b = ByteArray(i.read() * 16); var at = 0; while (at < b.size) at += i.read(b, at, b.size - at)
            assertTrue(b.decodeToString().startsWith("StreamTitle='Nobody - Made-up $n'"))
        }
        c.disconnect()
    }
}
