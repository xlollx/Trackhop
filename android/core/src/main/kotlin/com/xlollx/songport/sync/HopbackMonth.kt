package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What a Hopback of listening has beyond its cards: its songs, to save as a playlist, and how its month
 * compares with the one before. The songs are kept apart from [Wrapped.Saved], which stays small and goes
 * wherever the settings go: these stay on this device or server.
 */
object HopbackMonth {
    /** Songs kept of a Hopback, the most played first: what the services give of a period ([Listening.TOP]). */
    const val SONGS = Listening.TOP

    private const val KV = "hopbacksongs"
    private const val ALL = "songs"
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Kept(
        @SerialName("t") val title: String, @SerialName("a") val artists: List<String> = emptyList(), @SerialName("l") val album: String = "",
        @SerialName("i") val isrc: String? = null, @SerialName("d") val ms: Long = 0,
    )

    @Serializable
    private data class One(val id: String, val songs: List<Kept>)

    private val list = ListSerializer(One.serializer())
    private val lock = Any()

    private fun all(env: Env): List<One> = env.keyValues(KV)[ALL]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(list, it) }.getOrNull() }.orEmpty()

    /** Keeps [report]'s songs with the Hopback [w] made of it; those of the Hopbacks no longer in the history go. Never fails the Hopback. */
    fun keep(env: Env, w: Wrapped.Saved, report: Listening.Report) {
        val songs = report.tracks.map { it.track }.filter { it.title.isNotBlank() && it.kind.isEmpty() }.distinctBy { Wrapped.key(it) }.take(SONGS)
            .map { Kept(it.title.trim(), it.artists, it.album, it.isrc.takeUnless { _ -> it.isrcDerived }, it.durationMs) }
        write(env) { old -> if (songs.isEmpty()) old else old.filter { it.id != w.id } + One(w.id, songs) }
    }

    /** The songs of the Hopbacks deleted from the history go too. */
    fun prune(env: Env) = write(env) { it }

    private fun write(env: Env, change: (List<One>) -> List<One>) {
        runCatching {
            synchronized(lock) {
                val old = all(env)
                val here = env.store.data.wrapped.mapTo(HashSet()) { it.id }
                val now = change(old).filter { it.id in here }
                if (now != old) env.keyValues(KV)[ALL] = json.encodeToString(list, now)
            }
        }.onFailure { env.log("hopback", "songs not kept: ${it.javaClass.simpleName}") }
    }

    /** The songs of the Hopback [id], the most played first; empty for one of libraries, or made before they were kept. */
    fun songs(env: Env, id: String): List<Track> = all(env).firstOrNull { it.id == id }?.songs.orEmpty()
        .map { CsvCodec.withStableId(Track(id = "", title = it.title, artists = it.artists, album = it.album, isrc = it.isrc, durationMs = it.ms)) }

    /** [w] could have songs to save (it is made of plays, and its service tells songs) and was made before they were kept. */
    fun tooOld(w: Wrapped.Saved, songs: List<Track>): Boolean = w.listening && w.topTracks.isNotEmpty() && songs.isEmpty()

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
}
