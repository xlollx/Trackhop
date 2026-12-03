package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Official "what aired" feeds of stations that publish one, public and keyless, read instead of the
 * stream's metadata: the songs with their artist, album and time, no guessing from a title. Only
 * KEXP for now (https://api.kexp.org/v2/plays/). Radio France and Spinitron need an API key.
 */
object RadioFeeds {
    const val KEXP_API = "https://api.kexp.org"

    /** True when [stream] is KEXP's (its stream host is kexp.org or kexp.streamguys1.com). */
    fun isKexp(stream: String): Boolean {
        val host = runCatching { java.net.URI(stream.trim()).host }.getOrNull()?.lowercase() ?: return false
        return host == "kexp.org" || host.endsWith(".kexp.org") || host.startsWith("kexp") && host.contains("streamguys")
    }

    /** The KEXP plays feed address for the latest [limit] plays. */
    fun kexpUrl(limit: Int = 50, base: String = KEXP_API) = "$base/v2/plays/?format=json&limit=$limit"

    /** The songs of a KEXP plays answer, newest first as sent; air breaks and plays without a song or artist are skipped. */
    fun parseKexp(body: String): List<Track> {
        val results = (com.xlollx.songport.net.json.parseToJsonElement(body) as? JsonObject)?.get("results")
            ?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        return results.mapNotNull { e ->
            val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
            fun s(k: String) = runCatching { o[k]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty().trim()
            if (s("play_type") != "trackplay") return@mapNotNull null
            val song = s("song")
            val artist = s("artist")
            if (song.isEmpty() || artist.isEmpty()) return@mapNotNull null
            Track(id = "", title = song, artists = listOf(artist), album = s("album"))
        }
    }

    /** The latest songs KEXP aired, oldest first (so they are noted in the order they played). */
    suspend fun kexp(limit: Int = 50, base: String = KEXP_API): List<Track> {
        val r = Http.send("GET", kexpUrl(limit, base), headers = mapOf("User-Agent" to "Trackhop"), maxRateLimitRetries = 1)
        if (!r.ok) throw java.io.IOException("KEXP answered ${r.code}")
        return parseKexp(r.body).reversed()
    }
}
