package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Redact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The technical report with Android's own regular expressions (ICU), which are not the JVM's the other tests run on. */
@RunWith(AndroidJUnit4::class)
class ReportFlowTest {
    private val private = """
        2026-12-22 09:00:00 [subsonic] Failed to connect to music.rossi-casa.example.org/93.41.12.7:4533
        2026-12-22 09:00:00 [net] Hostname jf.rossi-casa.example.org not verified: certificate: sha256/AbCdEfGhIjKlMnOpQrStUvWxYz0123456789abcdefg= DN: CN=nas.rossi-casa.example.org, O=Rossi subjectAltNames: [nas.rossi-casa.example.org, foto.rossi-casa.example.org]
        2026-12-22 09:00:00 [lastfm] GET https://ws.audioscrobbler.com/2.0/?method=user.getInfo&user=mariorossi&sk=Zq9Zq9Zq9Zq9&api_sig=0123456789abcdef -> 403 (account mari…)
        2026-12-22 09:00:00 [plex] {"user":{"id":1,"name":"Mario Rossi"},"authToken":"abcDEF123456","email":"mario@rossi.example"} from 2001:b07:a5c:1234::1
        2026-12-22 09:00:00 [files] /storage/1A2B-3C4D/Musica di Mario/x.m3u, C:\Users\Mario Rossi\Music\list.csv, \\nas-rossi\musica\a.flac, content://com.android.externalstorage.documents/tree/primary%3AMario, +39 333 123 4567, mario%40rossi.example
        2026-12-22 09:00:00 [ytm] cookie: SID=abc; SAPISIDHASH 1766396400_0123456789abcdef0123 Bearer abcdefghijklmnopqrst
    """.trimIndent()

    @Test fun aReportIsCleanedOnAPhoneToo() {
        val out = Redact.text(private, listOf("http://music.rossi-casa.example.org:4533"), listOf("secret-1"), listOf("Mario Rossi"))
        for (p in listOf("rossi", "93.41", "Zq9", "0123456789", "mari…", "Mario", "abcDEF", "2001:b07", "1A2B", "333 123", "SID=abc", "abcdefghij")) assertFalse("$p in:\n$out", out.contains(p, ignoreCase = true))
        val readable = "2026-12-22 09:00:00 [spotify] GET https://api.spotify.com/v1/playlists/5AbCdEfGhIjKlMnOpQrStU/tracks?limit=100 -> 429 @ SpotifyProvider.playlists:212, Chrome/128.0.0.0"
        assertEquals(readable, Redact.text(readable))
        assertEquals(out, Redact.text(out))
    }

    @Test fun theWholeReportIsMadeAndALongLogTakesSeconds() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(Diagnostics.report(ctx).contains("Connectors:"))
        val log = buildString { while (length < 3_000_000) append(private).append('\n') }
        val at = System.nanoTime()
        Redact.text(log, listOf("http://music.rossi-casa.example.org:4533"))
        val ms = (System.nanoTime() - at) / 1_000_000
        android.util.Log.i("ReportFlowTest", "3 MB cleaned in $ms ms")
        println("3 MB cleaned in $ms ms")
        assertTrue("3 MB cleaned in $ms ms", ms < 60_000)
    }
}
