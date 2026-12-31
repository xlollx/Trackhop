package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Settings › Blocklist › "Skip known AI artists": a community list of artists reported or reviewed as
 * AI-generated (trackhop.org/data/ai-artists.json, built by scripts/ai_artists.py; sources and
 * licenses in docs/ai-artists-sources.md). No service gives an AI label, so this is a judgment of
 * other people, not a guarantee. It rides on the [Blocklist] hook: where the blocklist applies, so does this.
 *
 * Matching: the exact Spotify artist id when the track carries one ([Track.artistIds]); otherwise the
 * normalised name, only when it is of two words or more, at least [MIN_NAME] characters long, and names one
 * artist of the list (a name of one word, short or doubled is too often somebody else's: [AiSongs.Why.SAME_NAME]). "Not AI" exceptions ([Settings.aiNotAi])
 * win over both.
 */
object AiArtists {
    const val URL = "https://trackhop.org/data/ai-artists.json"
    const val SOURCES_URL = "https://trackhop.org/ai-artists-sources"
    /** The upstream list's form for a new artist ("Report as AI"); title and body are prefilled. */
    const val REPORT_URL = "https://github.com/CennoxX/spotify-ai-blocker/issues/new?template=ai-artist.yml"
    const val MIN_NAME = 6
    const val REFRESH_MS = 7L * 24 * 60 * 60 * 1000
    private const val CACHE = "ai-artists.json"
    private const val RESOURCE = "/ai-artists.json"

    @Serializable
    data class Item(val spotify: String? = null, val name: String, val src: List<String> = emptyList())

    @Serializable
    private data class Doc(val updated: String = "", val artists: List<Item> = emptyList())

    class Listing(val updated: String, val artists: List<Item>) {
        val size: Int get() = artists.size
        private val byId = HashMap<String, Item>()
        private val byName: Map<String, Item>

        init {
            val names = HashMap<String, MutableList<Item>>()
            for (a in artists) {
                a.spotify?.let { byId.putIfAbsent(it, a) }
                Blocklist.artistKey(a.name).takeIf { it.length >= MIN_NAME }?.let { names.getOrPut(it) { ArrayList(1) } += a }
            }
            byName = names.filterValues { it.size == 1 }.mapValues { it.value[0] }
        }

        /** The entry with this Spotify artist id. */
        internal fun byId(id: String): Item? = byId[id]

        /** The one entry with this normalised name ([key]); null for a short name, or one several entries have. */
        internal fun byKey(key: String): Item? = byName[key]

        /**
         * The one entry whose name is the whole of [field], an artist as the service writes it. "Luna, Nova" are two people and not
         * the one called "Luna Nova": a field that holds a sign that parts names is only the entry written with the same sign.
         */
        internal fun byField(field: String): Item? =
            byKey(Blocklist.artistKey(field))?.takeIf { !Matcher.partsNames(field) || it.name.trim().equals(field.trim(), ignoreCase = true) }

        /** The list's entry [t] is by (a guest too), unless the user said it is not AI; null if none. */
        fun find(t: Track, notAi: Set<String>): Item? {
            val item = if (t.artistIds.isNotEmpty()) t.artistIds.firstNotNullOfOrNull { byId[it] }
            else (t.artists.map(::byField) + (Matcher.people(t) - t.artists.map(Blocklist::artistKey).toSet()).map(::byKey)).firstOrNull { it != null && ' ' in key(it.name) }
            return item?.takeIf { Blocklist.artistKey(it.name) !in notAi }
        }
    }

    fun parse(json: String): Listing? = runCatching {
        Json { ignoreUnknownKeys = true }.decodeFromString<Doc>(json).let { Listing(it.updated, it.artists) }
    }.getOrNull()

    /** The list in use: the copy bundled with this build until a newer one is downloaded (see [ensure]). */
    @Volatile var current: Listing = AiArtists::class.java.getResourceAsStream(RESOURCE)?.use { parse(String(it.readBytes())) } ?: Listing("", emptyList())
        private set
    @Volatile private var cacheLoaded = false

    /** Another list in use from now on: for the tests and their pictures, whose artists are invented. */
    fun use(list: Listing) { cacheLoaded = true; current = list }

    /** The key a "Not AI" exception is kept under for [name]. */
    fun key(name: String): String = Blocklist.artistKey(name)

    /** True when the switch is on and the list was last downloaded a week or more ago. */
    fun due(s: Settings, now: Long): Boolean = s.skipAiArtists && old(s, now)

    private fun old(s: Settings, now: Long) = now - s.aiListAt >= REFRESH_MS

    /**
     * With the switch on: uses the copy downloaded earlier (once per start) and, at most once a
     * week, downloads a newer one. Off, it does nothing, unless it is [asked] for (the tool "AI-made
     * songs"). A failed download keeps what is in use.
     */
    suspend fun ensure(store: FileStore, now: Long = System.currentTimeMillis(), asked: Boolean = false) {
        if (!asked && !store.data.settings.skipAiArtists) return
        val cache = File(store.dir, CACHE)
        if (!cacheLoaded) {
            cacheLoaded = true
            runCatching { if (cache.exists()) parse(cache.readText())?.takeIf { it.updated >= current.updated && it.size > 0 }?.let { current = it } }
        }
        if (!old(store.data.settings, now)) return
        val r = runCatching { Http.send("GET", URL) }.getOrNull()?.takeIf { it.ok } ?: return
        val l = parse(r.body)?.takeIf { it.size >= MIN_LIST } ?: return
        runCatching { AtomicFiles.write(cache, r.body) }
        current = l
        store.updateSettings { it.copy(aiListAt = now) }
    }

    /** A list smaller than this is a broken download, not a list. */
    private const val MIN_LIST = 1000

    /** The form of the upstream list, prefilled with the artist (and its Spotify id when known). */
    fun reportUrl(artist: String, spotifyId: String? = null): String {
        val body = "Artist: $artist" + (spotifyId?.let { "\nhttps://open.spotify.com/artist/$it" } ?: "") + "\n\nReported from Trackhop."
        return REPORT_URL + "&title=" + Http.enc("AI artist: $artist") + "&body=" + Http.enc(body)
    }
}
