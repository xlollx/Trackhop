package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What a Hopback of listening has beyond its cards: its songs, to save as a playlist; how its month compares with the one
 * before; what its figures cover. What the service told is kept apart from [Wrapped.Saved], which stays small and goes
 * wherever the settings go: it stays on this device or server, and the Hopback is made again from it when a song is left
 * out ([HopbackLeftOut]) or put back.
 */
object HopbackMonth {
    /** Songs and artists kept of a Hopback, the most played first: what the services give of a period ([Listening.TOP]). */
    const val SONGS = Listening.TOP

    private const val KV = "hopbacksongs"
    private const val ALL = "songs"
    /** The Hopbacks nothing more was kept of, as they were before something was left out of them. */
    private const val AS_MADE = "asmade"
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Kept(
        @SerialName("t") val title: String, @SerialName("a") val artists: List<String> = emptyList(), @SerialName("l") val album: String = "",
        @SerialName("i") val isrc: String? = null, @SerialName("d") val ms: Long = 0, @SerialName("y") val year: Int = 0,
        @SerialName("p") val plays: Int = 0, @SerialName("c") val cover: String? = null,
    ) {
        val track: Track get() = CsvCodec.withStableId(Track(id = "", title = title, artists = artists, album = album, isrc = isrc, durationMs = ms, year = year))
    }

    /** [heard]: heard in the period before too. */
    @Serializable
    private data class Artist(@SerialName("n") val name: String, @SerialName("p") val plays: Int = 0, @SerialName("h") val heard: Boolean = false)

    /** A [Listening.Report] with its first [SONGS]; [told]: the service tells the artists of the period before. */
    @Serializable
    private data class One(
        val id: String, val songs: List<Kept>, val artists: List<Artist> = emptyList(), val told: Boolean = false,
        val tracks: Int = 0, val names: Int = 0, val plays: Int = 0, val exact: Boolean = false, val counts: Boolean = false,
        val since: String = "", val before: Int = 0, val top: String = "",
    ) {
        fun report() = Listening.Report(
            songs.map { Listening.Play(it.track, it.plays, it.cover) }, artists.map { Listening.ArtistPlays(it.name, it.plays) }, tracks, names, plays,
            // Never empty where it is told: then nobody would be new.
            before = if (told) artists.filter { it.heard }.mapTo(hashSetOf(" ")) { Matcher.normalizeArtist(it.name) } else null,
            playsExact = exact, countsExact = counts, since = since, playsBefore = before, topBefore = top,
        )
    }

    private val ones = ListSerializer(One.serializer())
    private val hopbacks = ListSerializer(Wrapped.Saved.serializer())
    private val lock = Any()

    private fun <T> read(env: Env, key: String, of: KSerializer<List<T>>): List<T> =
        env.keyValues(KV)[key]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(of, it) }.getOrNull() }.orEmpty()

    private fun all(env: Env) = read(env, ALL, ones)

    /** Writes the list under [key] as [change] leaves it, without what is of no Hopback in the history. Never fails the Hopback. */
    private fun <T> write(env: Env, key: String, of: KSerializer<List<T>>, id: (T) -> String, change: (List<T>) -> List<T>) {
        runCatching {
            synchronized(lock) {
                val old = read(env, key, of)
                val here = env.store.data.wrapped.mapTo(HashSet()) { it.id }
                val now = change(old).filter { id(it) in here }
                if (now != old) env.keyValues(KV)[key] = json.encodeToString(of, now)
            }
        }.onFailure { env.log("hopback", "songs not kept: ${it.javaClass.simpleName}") }
    }

    /**
     * Keeps what [report] says (its years and covers found, nothing left out) with the Hopback [w] made of it, already in
     * the history; that of the Hopbacks no longer there goes.
     */
    fun keep(env: Env, w: Wrapped.Saved, report: Listening.Report) {
        val r = OneSong.of(report)
        val before = r.before?.takeIf { it.isNotEmpty() }
        val songs = r.tracks.filter { it.track.title.isNotBlank() && it.track.kind.isEmpty() }.take(SONGS)
            .map { p -> p.track.let { t -> Kept(t.title.trim(), t.artists, t.album, t.isrc.takeUnless { t.isrcDerived }, t.durationMs, t.year, p.plays, p.cover) } }
        write(env, ALL, ones, One::id) { old ->
            if (songs.isEmpty()) old else old.filter { it.id != w.id } + One(
                w.id, songs, r.artists.take(SONGS).map { a -> Artist(a.name, a.plays, before != null && Matcher.normalizeArtist(a.name).let { it.isEmpty() || it in before }) },
                before != null, r.totalTracks, r.totalArtists, r.totalPlays, r.playsExact, r.countsExact, r.since, r.playsBefore, r.topBefore,
            )
        }
    }

    /** What was kept of the Hopbacks deleted from the history goes too. */
    fun prune(env: Env) {
        write(env, ALL, ones, One::id) { it }
        write(env, AS_MADE, hopbacks, Wrapped.Saved::id) { it }
    }

    /**
     * The Hopbacks in the history as [HopbackLeftOut] says now: made again from what was kept of each; where nothing was
     * (one of playlists, or of an older version), without the rows left out, and as it was once nothing is.
     */
    fun redo(env: Env) {
        val rule = HopbackLeftOut.rule(env)
        val kept = all(env).associateBy { it.id }
        val asMade = read(env, AS_MADE, hopbacks).associateBy { it.id }
        val changed = ArrayList<Wrapped.Saved>()
        fun again(w: Wrapped.Saved): Wrapped.Saved {
            val one = kept[w.id]
            val period = Listening.Period.of(w.period)
            // Two services: the artists are not those of the songs' service (TIDAL's).
            val from = w.services.singleOrNull()
            if (one != null && period != null && from != null)
                return Wrapped.fromListening(HopbackLeftOut.report(one.report(), rule), from, period, w.year, w.madeAt, w.id)
            val first = asMade[w.id] ?: w
            return HopbackLeftOut.without(first, rule).also { if (it != first) changed += first }
        }
        val now = env.store.data.wrapped.associate { it.id to again(it) }
        write(env, AS_MADE, hopbacks, Wrapped.Saved::id) { changed.toList() }
        env.store.update { d -> d.copy(wrapped = d.wrapped.map { now[it.id] ?: it }) }
    }

    /** The songs of the Hopback [id], the most played first, without those left out; empty for one of libraries, or made before they were kept. */
    fun songs(env: Env, id: String): List<Track> {
        val rule = HopbackLeftOut.rule(env)
        return all(env).firstOrNull { it.id == id }?.songs.orEmpty().map { it.track }.filterNot(rule::song)
    }

    /** [w] could have songs to save (it is made of plays, and its service tells songs) and was made before they were kept. */
    fun tooOld(env: Env, w: Wrapped.Saved): Boolean = w.listening && w.topTracks.isNotEmpty() && all(env).none { it.id == w.id }

    // ------------------------------------------------------------------ the month before

    /** The [plays] of a month, those of the month before ([before]) and the artist played most then (null: not told). */
    data class Change(val plays: Int, val before: Int, val topBefore: String?) {
        val more: Int get() = plays - before
    }

    /** The sign said before a difference. */
    fun sign(n: Int): String = when { n > 0 -> "+"; n < 0 -> "−"; else -> "±" }

    /**
     * How [w]'s month compares with the one before; null unless its service counted every play of both (Last.fm's
     * API, ListenBrainz): nothing is guessed, and an empty month before is nothing to compare with.
     */
    fun change(w: Wrapped.Saved): Change? =
        if (w.period != Listening.Period.MONTH.key || !w.playsExact || w.plays <= 0 || w.playsBefore <= 0) null
        else Change(w.plays, w.playsBefore, w.topArtistBefore.ifBlank { null })

    // ------------------------------------------------------------------ what the figures cover

    enum class How { COUNTED, RANKED, LATEST }

    /**
     * What a Hopback's figures are of: the days ([from] null: from the start; both null: the service does not say which;
     * [about]: it says a span, not its days), and whether plays were counted.
     */
    data class Cover(val service: String, val from: LocalDate?, val to: LocalDate?, val about: Boolean, val how: How)

    /** What the figures of [w] cover, as its service counts a period; null for one of playlists, which says what it read. */
    fun cover(w: Wrapped.Saved, zone: ZoneId = ZoneId.systemDefault()): Cover? {
        val period = Listening.Period.of(w.period) ?: return null
        val service = w.services.firstOrNull() ?: return null
        val made = Instant.ofEpochMilli(w.madeAt).atZone(zone).toLocalDate()
        val how = when {
            period == Listening.Period.RECENT -> How.LATEST
            w.plays > 0 || w.topTracks.any { it.plays > 0 } || w.topArtists.any { it.plays > 0 } -> How.COUNTED
            else -> How.RANKED
        }
        fun cover(from: LocalDate?, to: LocalDate? = made, about: Boolean = false) = Cover(service.name, from, to, about, how)
        w.since.takeIf { it.isNotEmpty() }?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }?.let { return cover(it) }
        return when {
            period == Listening.Period.RECENT -> cover(null, null)
            period == Listening.Period.ALL -> cover(null)
            // The last calendar month, the last half year that ended, this year so far (Listening.listenBrainzRange).
            service.serviceId == Listening.Source.LISTENBRAINZ.serviceId -> made.withDayOfMonth(1).let { first ->
                when (period) {
                    Listening.Period.MONTH -> cover(first.minusMonths(1), first.minusDays(1))
                    Listening.Period.HALF_YEAR -> first.withMonth(if (made.monthValue <= 6) 1 else 7).let { cover(it.minusMonths(6), it.minusDays(1)) }
                    else -> cover(made.withDayOfYear(1))
                }
            }
            // The latest months it has data for: which ones is not kept.
            service.serviceId == Listening.Source.TIDAL.serviceId -> cover(null, null)
            else -> cover(made.minusDays(period.days.toLong()), about = service.serviceId != Listening.Source.LASTFM.serviceId)
        }
    }
}
