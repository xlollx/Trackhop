package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.ytmbridge.Shazam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * The song in a TikTok "original sound" on Docker, Desktop and the iPhone: the sound's MP3 downloaded,
 * about twelve seconds from its middle decoded ([Mp3]) and recognised by [Shazam]. Off with the official-only build (Microsoft Store), like TikTok itself.
 */
object ServerAudio {
    private const val MAX_BYTES = 25 * 1024 * 1024
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    val recognizer: suspend (String) -> Track? = { url -> withContext(Dispatchers.IO) { recognize(url) } }

    fun recognize(url: String): Track? {
        require(url.startsWith("https://")) { "not an https address" }
        val bytes = http.newCall(Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36")
            .header("Referer", "https://www.tiktok.com/").build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("the sound's file answered HTTP ${r.code}")
            val body = r.body ?: throw IllegalStateException("the sound's file is empty")
            if (body.contentLength() > MAX_BYTES) throw IllegalStateException("the sound's file is too large")
            body.bytes()
        }
        val pcm = Mp3.decodeMiddle(bytes, Shazam.SECONDS + 1)
        if (pcm.size < Shazam.SAMPLE_RATE * 3) return null
        val sig = Shazam.signature(Shazam.excerpt(pcm))
        val m = Shazam.recognize(sig)
        Log.add("shazam", "${pcm.size / Shazam.SAMPLE_RATE}s decoded, ${sig.peakCount} peaks: ${if (m != null) "recognised" else "no song found"}")
        return m?.let { Track(id = it.isrc ?: "shazam:${it.title}", title = it.title, artists = listOfNotNull(it.artist.ifBlank { null }), album = it.album.orEmpty(), isrc = it.isrc) }
    }
}
