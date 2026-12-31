package com.xlollx.songport.sync

import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env

/**
 * The MusicBrainz recordings behind an ISRC, from the public MusicBrainz API (no key, no account):
 * `https://musicbrainz.org/ws/2/isrc/<ISRC>?fmt=json&inc=artist-credits`.
 *
 * A personal server (Navidrome, Jellyfin, Emby, Plex) whose files were tagged with MusicBrainz
 * Picard or beets knows each file's recording id. A track coming from Spotify, Apple Music, TIDAL
 * or Deezer carries an ISRC; MusicBrainz says which recordings that ISRC is, and the server's file
 * tagged with one of them is the same recording, whatever its title is written like (issue #57).
 *
 * MusicBrainz asks for at most one request a second per client and a User-Agent that names it:
 * every request of this app to MusicBrainz goes through [pace], and names itself as
 * [ArtistMixSource.userAgent] ("Trackhop/<version> ( https://trackhop.org )"). An answer is
 * remembered for months, "no recording" included. It is a help, never a step: when MusicBrainz is
 * unreachable or busy the sync matches by title, as it always did.
 *
 * With Settings › Exact recording via Deezer off ([mayLookUp]) nothing here asks: the syncs and the lists they
 * fill use what is remembered, however old. [get] alone goes on asking, for the pages opened to ask MusicBrainz.
 */
object MusicBrainz {
    /** One request a second, for the whole process: the sync engine's lookups and the artist mix share it. */
    @Volatile var pace = Pacer(1100)
        internal set

    private const val PREFS = "musicbrainz_isrc"
    /** The artists of those recordings, by the same ISRC: given by the same answer, for the "Missing on my server" list (see [Wanted]). */
    private const val ARTISTS = "musicbrainz_isrc_artists"
    private const val TTL_MS = 180L * 24 * 3_600_000
    /** "No recording" is asked again sooner: MusicBrainz gains ISRCs every day. */
    private const val NEGATIVE_TTL_MS = 30L * 24 * 3_600_000
    private const val MAX = 20_000
    /** After this many failures in a row MusicBrainz is left alone for [REST_MS]: a server without internet must not wait on each track. */
    private const val MAX_FAILURES = 3
    private const val REST_MS = 15L * 60_000

    /** Tests point it at a local server. */
    @Volatile internal var base = "https://musicbrainz.org/ws/2"
    @Volatile internal var now: () -> Long = { System.currentTimeMillis() }

    private val memory = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 5_000
    }
    @Volatile private var failures = 0
    @Volatile private var restUntil = 0L

    private val MBID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

    /** [s] as a MusicBrainz id (lowercase), or null when it is not one. */
    fun mbid(s: String?): String? = s?.trim()?.lowercase()?.takeIf { MBID.matches(it) }

    /**
     * One GET of the MusicBrainz API ([path] under ws/2), paced and named: the body, or null when
     * it did not answer (busy, offline). Concerts and keyless setlists ask this way.
     */
    suspend fun get(path: String): String? = answer(path)?.takeIf { it.first in 200..299 }?.second

    /** As [get], for who must tell "there is none" (404) from "it did not answer" (null): the code and the body, for a page that was found or is not there. */
    internal suspend fun answer(path: String): Pair<Int, String>? = try {
        pace.paced {
            // No retry inside: a second request right after a 503 would break the one-a-second rule.
            val r = Http.send(
                "GET", "$base/$path",
                mapOf("User-Agent" to ArtistMixSource.userAgent, "Accept" to "application/json"),
                maxRateLimitRetries = 0, retryServerErrors = false,
            )
            (r.code to r.body).takeIf { r.ok || r.code == 404 }
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    /** The user lets the syncs, and the lists they fill, look things up (`isrcLookup`): asked by everything here that takes an [Env]. */
    internal fun mayLookUp(env: Env): Boolean = env.store.data.settings.isrcLookup

    /** The recording ids MusicBrainz lists for [isrc]; empty when it knows none, or could not be asked. Never throws. */
    suspend fun recordings(env: Env, isrc: String): List<String> {
        val k = isrc.trim().uppercase().replace("-", "")
        if (!ISRC.matches(k)) return emptyList()
        synchronized(memory) { memory[k] }?.let { return it }
        return turn.on(k) { ask(env, k) }
    }

    /** The same recording asked by two syncs at once is one question. */
    private val turn = com.xlollx.songport.net.OnePerKey()

    private suspend fun ask(env: Env, k: String): List<String> {
        synchronized(memory) { memory[k] }?.let { return it }
        val prefs = env.keyValues(PREFS)
        prefs[k]?.let { saved ->
            val ids = saved.substringBefore('|').split(',').filter { it.isNotEmpty() }
            val at = saved.substringAfter('|', "0").toLongOrNull() ?: 0
            if (now() - at < (if (ids.isEmpty()) NEGATIVE_TTL_MS else TTL_MS)) { synchronized(memory) { memory[k] = ids }; return ids }
            if (!mayLookUp(env)) return ids
        }
        if (!mayLookUp(env) || now() < restUntil) return emptyList()
        val found = try {
            pace.paced { lookup(k) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // The run ended: not a failed lookup.
        } catch (e: Exception) {
            null
        }
        if (found == null) {
            // Not remembered: a busy MusicBrainz (503) or a network hiccup is not "no recording".
            if (++failures >= MAX_FAILURES) {
                failures = 0
                restUntil = now() + REST_MS
                env.log("musicbrainz", "not answering: matching by title for the next ${REST_MS / 60_000} minutes")
            }
            return emptyList()
        }
        failures = 0
        val (ids, artists) = found
        synchronized(memory) { memory[k] = ids }
        if (prefs.size >= MAX) prefs.clear()
        prefs[k] = "${ids.joinToString(",")}|${now()}"
        val artistPrefs = env.keyValues(ARTISTS)
        if (artistPrefs.size >= MAX) artistPrefs.clear()
        if (artists.isNotEmpty()) artistPrefs[k] = artists.joinToString(",")
        return ids
    }

    private const val TITLES = "musicbrainz_isrc_titles"

    /**
     * The other names of the piece recorded under [isrc]: the title of its MusicBrainz work and the
     * work's aliases ("Les Chants magnétiques, Part 4" → "Magnetic Fields, Part 4"). For a song a
     * service lists in another language than the library (#57, Spotify's China 1981 concert in
     * French). Two more requests the first time (the recording's work, then its names), remembered
     * like the recordings; empty when MusicBrainz knows none or did not answer. Never throws.
     */
    suspend fun otherTitles(env: Env, isrc: String): List<String> {
        val k = isrc.trim().uppercase().replace("-", "")
        if (!ISRC.matches(k)) return emptyList()
        val prefs = env.keyValues(TITLES)
        prefs[k]?.let { saved ->
            val titles = saved.substringBefore('|').split('\u001F').filter { it.isNotEmpty() }
            val at = saved.substringAfter('|', "0").toLongOrNull() ?: 0
            if (!mayLookUp(env) || now() - at < (if (titles.isEmpty()) NEGATIVE_TTL_MS else TTL_MS)) return titles
        }
        if (!mayLookUp(env) || now() < restUntil) return emptyList()
        val recording = recordings(env, k).firstOrNull() ?: return emptyList()
        val rec = get("recording/$recording?inc=work-rels&fmt=json") ?: return emptyList()
        val works = runCatching { parseJson(rec)["relations"].arr }.getOrDefault(emptyList())
            .filter { it["target-type"].str == "work" }.mapNotNull { mbid(it["work"]["id"].str) }.distinct().take(2)
        val titles = ArrayList<String>()
        for (w in works) {
            val body = get("work/$w?inc=aliases&fmt=json") ?: return emptyList()
            val j = runCatching { parseJson(body) }.getOrNull() ?: continue
            j["title"].str?.let { titles += it }
            j["aliases"].arr.mapNotNullTo(titles) { it["name"].str }
        }
        val found = titles.map { it.trim() }.filter { it.isNotEmpty() && '\u001F' !in it && '|' !in it }.distinct().take(8)
        if (prefs.size >= MAX) prefs.clear()
        prefs[k] = "${found.joinToString("\u001F")}|${now()}"
        return found
    }

    /** What this device already knows of an ISRC from earlier lookups: the recordings and their artists. */
    data class Known(val recordings: List<String>, val artists: List<String>)

    /**
     * What the cache holds for [isrc], however old; null when it was never asked. Never asks
     * MusicBrainz: the "Missing on my server" list reads only what the syncs already looked up.
     */
    fun known(env: Env, isrc: String?): Known? {
        val k = isrc?.trim()?.uppercase()?.replace("-", "")?.takeIf { ISRC.matches(it) } ?: return null
        val saved = synchronized(memory) { memory[k] }?.joinToString(",") ?: env.keyValues(PREFS)[k]?.substringBefore('|') ?: return null
        val artists = env.keyValues(ARTISTS)[k].orEmpty()
        return Known(saved.split(',').filter { it.isNotEmpty() }, artists.split(',').filter { it.isNotEmpty() })
    }

    /**
     * The recording ids and their artists' ids, empty when MusicBrainz does not know the ISRC (404),
     * null when it did not answer the question. The artists come with the same answer
     * (`inc=artist-credits`): no request of their own.
     */
    private suspend fun lookup(isrc: String): Pair<List<String>, List<String>>? {
        // No retry inside: a second request right after a 503 would break the one-a-second rule.
        val r = Http.send(
            "GET", "$base/isrc/$isrc?fmt=json&inc=artist-credits",
            mapOf("User-Agent" to ArtistMixSource.userAgent, "Accept" to "application/json"),
            maxRateLimitRetries = 0, retryServerErrors = false,
        )
        if (r.code == 404 || r.code == 400) return emptyList<String>() to emptyList()
        if (!r.ok) return null
        val recordings = parseJson(r.body)["recordings"].arr
        return recordings.mapNotNull { mbid(it["id"].str) }.distinct() to
            recordings.flatMap { rec -> rec["artist-credit"].arr.mapNotNull { mbid(it["artist"]["id"].str) } }.distinct()
    }

    private const val NAMES = "musicbrainz_artist_names"
    private const val RELEASES = "musicbrainz_artist_releases"

    /**
     * The MusicBrainz id of the artist called exactly [name] (letters, accents and case aside), for
     * Lidarr's list when no ISRC led to it. Several artists of that very name: the one with a
     * release group called like one of [albums], if exactly one has; none otherwise (a wrong artist in
     * Lidarr is worse than a missing one). Null too when MusicBrainz knows none or did not answer.
     * Remembered like the recordings. Never throws but for cancellation.
     */
    suspend fun artistByName(env: Env, name: String, albums: Collection<String> = emptyList()): String? {
        if (!mayLookUp(env)) return artistByNameKnown(env, name, albums)
        val n = Matcher.normalizeArtist(name)
        if (n.isBlank()) return null
        val prefs = env.keyValues(NAMES)
        val ids: List<String> = prefs[n]?.let { saved ->
            val ids = saved.substringBefore('|').split(',').filter { it.isNotEmpty() }
            val at = saved.substringAfter('|', "0").toLongOrNull() ?: 0
            ids.takeIf { now() - at < (if (ids.isEmpty()) NEGATIVE_TTL_MS else TTL_MS) }
        } ?: run {
            if (now() < restUntil) return null
            val body = get("artist?" + Http.query(mapOf("query" to "artist:\"${ArtistMixSource.escape(name)}\"", "fmt" to "json", "limit" to "10"))) ?: return null
            val found = runCatching { parseJson(body)["artists"].arr }.getOrDefault(emptyList())
                .filter { Matcher.normalizeArtist(it["name"].str.orEmpty()) == n }.mapNotNull { mbid(it["id"].str) }.distinct()
            if (prefs.size >= MAX) prefs.clear()
            prefs[n] = "${found.joinToString(",")}|${now()}"
            found
        }
        if (ids.size <= 1) return ids.singleOrNull()
        // Homonyms: told apart by an album of theirs, or not at all.
        val titles = albums.map { Matcher.normalizeAlbum(it) }.filter { it.isNotBlank() }.distinct().take(3)
        if (titles.isEmpty()) return null
        val withAlbum = ids.take(5).filter { id -> titles.any { hasReleaseGroup(env, id, it) == true } }
        return withAlbum.singleOrNull()
    }

    /**
     * What [artistByName] found before for [name], from the cache only (never a request): the id, or
     * null when it was never asked, MusicBrainz knows none, or homonyms were not told apart.
     */
    fun artistByNameKnown(env: Env, name: String, albums: Collection<String> = emptyList()): String? {
        val n = Matcher.normalizeArtist(name)
        if (n.isBlank()) return null
        val ids = env.keyValues(NAMES)[n]?.substringBefore('|')?.split(',')?.filter { it.isNotEmpty() } ?: return null
        if (ids.size <= 1) return ids.singleOrNull()
        val titles = albums.map { Matcher.normalizeAlbum(it) }.filter { it.isNotBlank() }.distinct().take(3)
        val releases = env.keyValues(RELEASES)
        return ids.take(5).filter { id -> titles.any { releases["$id|$it"]?.startsWith("1") == true } }.singleOrNull()
    }

    /** Whether the artist [id] has a release group called [album]; null when MusicBrainz did not answer. */
    private suspend fun hasReleaseGroup(env: Env, id: String, album: String): Boolean? {
        val k = "$id|$album"
        val prefs = env.keyValues(RELEASES)
        prefs[k]?.let { saved ->
            val at = saved.substringAfter('|', "0").toLongOrNull() ?: 0
            if (now() - at < NEGATIVE_TTL_MS) return saved.startsWith("1")
        }
        val body = get("release-group?" + Http.query(mapOf("query" to "releasegroup:\"${ArtistMixSource.escape(album)}\" AND arid:$id", "fmt" to "json", "limit" to "1"))) ?: return null
        val count = runCatching { parseJson(body)["count"].long }.getOrNull() ?: return null
        if (prefs.size >= MAX) prefs.clear()
        prefs[k] = "${if (count > 0) 1 else 0}|${now()}"
        return count > 0
    }

    /** Tests: forgets what is in memory and any rest after failures. */
    internal fun reset() {
        synchronized(memory) { memory.clear() }
        failures = 0
        restUntil = 0
    }

    /**
     * MusicBrainz's own page to add a recording, filled in with what is known of [t], for a song that is not there. A form
     * is seeded by the names of its fields in the address (musicbrainz.org/doc/Development/Seeding, "Add Standalone
     * Recording"; the names are those of its Form::Recording). The person reads it, signs in and sends it: nothing goes from here.
     */
    fun addLink(t: com.xlollx.songport.model.Track): String {
        val fields = listOfNotNull(
            "name" to t.title,
            t.artistLine.takeIf { it.isNotBlank() }?.let { "artist_credit.names.0.name" to it },
            t.durationMs.takeIf { it > 0 }?.let { "length" to "%d:%02d".format(java.util.Locale.ROOT, it / 60_000, it / 1000 % 60) },
        )
        return "https://musicbrainz.org/recording/create?" + fields.joinToString("&") { (k, v) -> "edit-recording.$k=" + java.net.URLEncoder.encode(v, "UTF-8") }
    }

    /** Where a song not found may be one MusicBrainz does not know: ListenBrainz takes MusicBrainz's recordings alone. */
    fun neededBy(provider: String): Boolean = provider.substringBefore('@') == com.xlollx.songport.providers.ListenBrainzProvider.SERVICE
}
