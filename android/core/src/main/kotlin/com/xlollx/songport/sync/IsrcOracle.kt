package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env

/**
 * L'ISRC di un brano che non ce l'ha, chiesto al catalogo pubblico di Deezer (nessuna chiave,
 * nessun account: la stessa ricerca che chiunque fa su deezer.com).
 *
 * Le strade web (Spotify web, YouTube Music, Amazon) e i file locali non portano l'ISRC, e senza
 * ISRC l'abbinamento va per titolo, artista e durata: bene quasi sempre, meno con remix, versioni
 * live e riedizioni. Con l'ISRC in mano, Spotify, Apple Music, TIDAL e Deezer rispondono con la
 * registrazione esatta al primo colpo; verso un server personale l'ISRC porta agli id MusicBrainz
 * (vedi [MusicBrainz]), che servono ai tag dei file, alla lista "Mancano sul mio server" e a Lidarr.
 *
 * Every sync asks it for the source tracks it is about to search ([enrichAll]), whatever the target:
 * the ISRC, and the album and length where the source left them out, stay on the track for the
 * whole run (matching, not found, the lists made from them). Such an ISRC is marked
 * [Track.isrcDerived]: it never replaces the service's own, and it proves a match only where the
 * lengths agree ([Matcher.idTrusted]). Asked once per track and remembered on the device (found for
 * months, not found for a week); Deezer's 50 calls per 5 seconds are kept with [pace]. It is a help,
 * never a step: unreachable, the sync runs as it always did.
 */
object IsrcOracle {
    private const val PREFS = "isrc_oracle"
    private const val TTL_MS = 180L * 24 * 3_600_000
    /** "Not in the catalogue" is asked again sooner, and so are entries saved before albums and lengths were kept. */
    private const val NEGATIVE_TTL_MS = 7L * 24 * 3_600_000
    private const val MAX = 20_000
    /** After this many failures in a row Deezer is left alone for [REST_MS]: a server without internet must not wait on each track. */
    private const val MAX_FAILURES = 3
    private const val REST_MS = 15L * 60_000

    /** What the catalogue says of a track: its ISRC, album and length (0 when not given). */
    data class Found(val isrc: String, val album: String, val durationMs: Long)

    /**
     * Whether a sync looks up the metadata of every run ([enrichAll], and the MusicBrainz ids of
     * what it did not find). Off in the test builds (system property `trackhop.catalogLookups=off`):
     * a test of the engine never asks the real catalogues; the tests of this lookup turn it on.
     */
    @Volatile var enabled = System.getProperty("trackhop.catalogLookups") != "off"

    /** Tests point it at a local server. */
    @Volatile internal var base = "https://api.deezer.com"
    /** Deezer allows 50 calls per 5 seconds: two calls per track, spaced. */
    @Volatile internal var pace = Pacer(120)
    @Volatile internal var now: () -> Long = { System.currentTimeMillis() }

    private val NONE = Found("", "", 0)
    private val memory = object : LinkedHashMap<String, Found>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Found>?) = size > 5_000
    }
    @Volatile private var failures = 0
    /** The same song asked by two syncs at once is one question. */
    private val turn = com.xlollx.songport.net.OnePerKey()
    @Volatile private var restUntil = 0L

    private fun key(t: Track): String = (Matcher.searchArtist(t.artists.firstOrNull() ?: "") + "|" + Matcher.searchTitle(t.title)).lowercase()

    /** L'ISRC, o null quando il catalogo non ha nulla di abbastanza vicino. Mai un'eccezione: e' un aiuto, non un passaggio. */
    suspend fun find(env: Env, t: Track): String? = details(env, t)?.isrc

    /** Deezer is resting after failures in a row: a run stops asking for the rest of its tracks. */
    val resting: Boolean get() = now() < restUntil

    /** The catalogue's ISRC, album and length for [t]; null when nothing fits or it could not be asked. Never throws. */
    suspend fun details(env: Env, t: Track): Found? = details(env, t) {}

    /** [asked]: told of a question sent to Deezer, not of an answer remembered: what [enrichAll]'s limit counts. */
    private suspend fun details(env: Env, t: Track, asked: () -> Unit): Found? {
        if (t.title.isBlank() || t.kind.isNotEmpty()) return null
        val k = key(t)
        synchronized(memory) { memory[k] }?.let { return it.takeIf { it.isrc.isNotEmpty() } }
        return turn.on(k) { ask(env, t, k, asked) }
    }

    private suspend fun ask(env: Env, t: Track, k: String, asked: () -> Unit): Found? {
        // Asked by another sync while this one waited for its turn.
        synchronized(memory) { memory[k] }?.let { return it.takeIf { it.isrc.isNotEmpty() } }
        val prefs = env.keyValues(PREFS)
        prefs[k]?.let { saved ->
            val parts = saved.split('|', limit = 4)
            val at = parts.getOrNull(1)?.toLongOrNull() ?: 0
            val found = Found(parts[0], parts.getOrNull(3).orEmpty(), parts.getOrNull(2)?.toLongOrNull() ?: 0)
            val ttl = if (found.isrc.isEmpty() || parts.size < 4) NEGATIVE_TTL_MS else TTL_MS
            if (now() - at < ttl) { synchronized(memory) { memory[k] = found }; return found.takeIf { it.isrc.isNotEmpty() } }
        }
        if (resting) return null
        asked()
        val found = try {
            lookup(t) ?: NONE
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // The scope ended: it is not a failed lookup, it is the end of the run.
        } catch (e: Exception) {
            env.log("isrc", "lookup failed for ${t.title.take(40)}: ${e.message?.take(80)}")
            if (++failures >= MAX_FAILURES) { failures = 0; restUntil = now() + REST_MS }
            return null // Not remembered: a network hiccup is not "no ISRC".
        }
        failures = 0
        synchronized(memory) { memory[k] = found }
        if (prefs.size >= MAX) prefs.clear()
        prefs[k] = "${found.isrc}|${now()}|${found.durationMs}|${found.album.replace('|', '/')}"
        return found.takeIf { it.isrc.isNotEmpty() }
    }

    /**
     * [t] with the catalogue's ISRC, marked [Track.isrcDerived], and its album and length where [t]
     * has none; [t] as it is when it has an ISRC of its own, nothing fits, or the catalogue's length
     * is another one than [t]'s (a remix, a live take, a radio edit: not the same recording).
     */
    suspend fun enrich(env: Env, t: Track): Track = enrich(env, t) {}

    private suspend fun enrich(env: Env, t: Track, asked: () -> Unit): Track {
        if (t.isrc != null || t.kind.isNotEmpty()) return t
        return applied(t, details(env, t, asked))
    }

    /**
     * [enrich] from what this device already asked, however long ago, and never a request: for the
     * lists made after the runs ("Missing on my server", its exports, Lidarr's), so an entry whose
     * run did not keep the catalogue's answer (a run stopped half way, an entry first seen before
     * the lookups existed) still gets the ISRC, album and length a later run found.
     */
    fun cached(env: Env, t: Track): Track {
        if (t.isrc != null || t.kind.isNotEmpty() || t.title.isBlank()) return t
        val k = key(t)
        val f = synchronized(memory) { memory[k] } ?: env.keyValues(PREFS)[k]?.let { saved ->
            val parts = saved.split('|', limit = 4)
            Found(parts[0], parts.getOrNull(3).orEmpty(), parts.getOrNull(2)?.toLongOrNull() ?: 0)
        }
        return applied(t, f?.takeIf { it.isrc.isNotEmpty() })
    }

    private fun applied(t: Track, f: Found?): Track {
        if (f == null) return t
        if (t.durationMs > 0 && f.durationMs > 0 && !Matcher.closeLength(t.durationMs, f.durationMs)) return t
        return t.copy(
            isrc = f.isrc, isrcDerived = true,
            album = t.album.ifBlank { f.album },
            durationMs = t.durationMs.takeIf { it > 0 } ?: f.durationMs,
        )
    }

    /**
     * [tracks] each through [enrich], in order, with one line in the log of what it gave. Stops
     * asking (the rest as they are) when Deezer stops answering, or after [limit] new questions (what
     * is remembered costs none): the rest wait for the next runs. Never throws but for cancellation.
     */
    suspend fun enrichAll(env: Env, tracks: List<Track>, limit: Int = Int.MAX_VALUE, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<Track> {
        val asked = tracks.count { it.isrc == null && it.kind.isEmpty() && it.title.isNotBlank() }
        if (asked == 0) return tracks
        var done = 0
        var gained = 0
        var stopped = false
        var capped = 0
        var sent = 0
        val out = tracks.map { t ->
            if (t.isrc != null || t.kind.isNotEmpty() || t.title.isBlank() || stopped) return@map t
            if (resting) { stopped = true; return@map t }
            if (sent >= limit) { capped++; return@map t }
            onProgress(done++, asked)
            val e = try { enrich(env, t) { sent++ } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { t }
            if (e.isrcDerived) gained++
            e
        }
        env.log("isrc", "$gained of $asked tracks without an ISRC got one from Deezer's catalogue" +
            (if (stopped) " (Deezer not answering: the others match by name, as before)" else "") +
            if (capped > 0) " ($capped left for the next runs)" else "")
        return out
    }

    /** A Deezer answer's body; null for "no such track" (800); throws when Deezer did not answer the question. */
    private suspend fun send(url: String): String? {
        val r = pace.paced { Http.send("GET", url, maxRateLimitRetries = 1, retryServerErrors = false) }
        if (!r.ok) throw IllegalStateException("Deezer ${r.code}")
        // Deezer says it is over its limit with a 200 and an error ("Quota limit exceeded"): not "no ISRC".
        val j = parseJson(r.body)
        j["error"]["message"].str?.let { if (j["error"]["code"].long == 800L) return null else throw IllegalStateException("Deezer: $it") }
        return r.body
    }

    private suspend fun lookup(t: Track): Found? {
        val artist = t.artists.firstOrNull()?.let { Matcher.searchArtist(it) }.orEmpty()
        val title = Matcher.searchTitle(t.title)
        // Deezer's artist:"…" filter answers nothing (#46): the title filtered, the artist as plain words.
        val q = if (artist.isBlank()) title else "track:\"$title\" $artist"
        val body = send("$base/search?limit=8&q=" + Http.enc(q)) ?: return null
        val candidates = parseJson(body)["data"].arr.mapNotNull { d ->
            val id = d["id"].long ?: return@mapNotNull null
            Track(
                id = id.toString(), title = d["title"].str ?: return@mapNotNull null,
                artists = listOfNotNull(d["artist"]["name"].str), album = d["album"]["title"].str ?: "",
                durationMs = (d["duration"].long ?: 0) * 1000,
            )
        }
        // The same bar as an accepted match: a loose neighbour's ISRC would point the search at the wrong recording.
        // Nor one the rules would ask about (a song of the album one word away, another version): its ISRC would make it sure.
        val best = Matcher.bestScored(t, candidates, 0.0)?.takeIf { it.score >= 0.80 && (it.rule == null || it.score >= Matcher.REVIEW_THRESHOLD) } ?: return null
        val page = send("$base/track/${best.track.id}") ?: return null
        val isrc = parseJson(page)["isrc"].str?.trim()?.uppercase()?.takeIf { it.length == 12 } ?: return null
        return Found(isrc, best.track.album, best.track.durationMs)
    }

    /** Tests: forgets what is in memory and any rest after failures. */
    internal fun reset() {
        synchronized(memory) { memory.clear() }
        failures = 0
        restUntil = 0
    }
}
