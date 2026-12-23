package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** One of the account owner's own audio files in a playlist: the song it says it is, and how many of the listed tracks come [before] it. */
data class OwnFile(val track: Track, val before: Int)

/**
 * The user's own audio files inside a Spotify playlist ("local files"): no catalogue song, no id,
 * only what the file's tags say. Read, never written: they are songs to look for by title, artist
 * and album on another service. A connector gives them beside its listing
 * ([com.xlollx.songport.providers.MusicProvider.ownFiles]), never in it, so that no tool that
 * changes a playlist ever holds one. The engine alone puts them among a sync's source tracks, and
 * keeps two rules (SyncEngine.plan):
 *
 * - no song leaves a target because a file left the source, or could not be read this time: a song
 *   a file put there stays, and the run says so;
 * - a song that came from a file is not brought back to the playlist that holds the file.
 */
object OwnFiles {
    private const val PREFIX = "spotify:local:"
    private const val STORE = "own_files"
    private val EXTENSION = Regex("""\.(mp3|m4a|mp4|aac|flac|ogg|opus|wav|wma|aiff?)$""", RegexOption.IGNORE_CASE)
    private val IDS = ListSerializer(String.serializer())

    /** The id a file goes by in Trackhop is its address, which names artist, album, title and length: the same file, the same id. */
    fun isOwn(trackId: String): Boolean = trackId.startsWith(PREFIX)

    /**
     * The file at [uri] (spotify:local:artist:album:title:seconds, each part form-encoded) as a song to
     * look for, with what the listing says of it first and the address for the rest. A file without tags
     * has its file name for title: "Artist - Title" is then read as such. Null when nothing names it.
     */
    fun track(uri: String, title: String?, artists: List<String>, album: String?, durationMs: Long, addedAt: Long = 0): Track? {
        if (!isOwn(uri)) return null
        val parts = uri.removePrefix(PREFIX).split(':')
        fun part(i: Int) = parts.getOrNull(i)?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }?.trim().orEmpty()
        var name = title?.trim().orEmpty().ifEmpty { part(2) }.replace(EXTENSION, "").trim()
        var by = artists.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(part(0)).filter { it.isNotEmpty() } }
        if (by.isEmpty()) {
            val cut = name.indexOf(" - ")
            if (cut > 0 && cut + 3 < name.length) { by = listOf(name.substring(0, cut).trim()); name = name.substring(cut + 3).trim() }
        }
        if (name.isEmpty()) return null
        return Track(
            // '>' parts a saved match's key in two.
            id = uri.replace(">", "%3E"), title = name, artists = by, album = album?.trim().orEmpty().ifEmpty { part(1) },
            durationMs = durationMs.takeIf { it > 0 } ?: ((part(3).toLongOrNull() ?: 0) * 1000), uri = uri, addedAt = addedAt,
        )
    }

    /** [listed] with [files] in the places they have in the playlist. */
    fun among(listed: List<Track>, files: List<OwnFile>): List<Track> {
        if (files.isEmpty()) return listed
        val out = ArrayList<Track>(listed.size + files.size)
        val left = ArrayDeque(files.sortedBy { it.before })
        for ((i, t) in listed.withIndex()) {
            while (left.isNotEmpty() && left.first().before <= i) out += left.removeFirst().track
            out += t
        }
        left.mapTo(out) { it.track }
        return out
    }

    /** Before anything is written to Spotify: a file has no id its API takes, and must never be asked for. */
    fun refuse(tracks: List<Track>, service: String) {
        val file = tracks.firstOrNull { isOwn(it.id) || it.uri?.let(::isOwn) == true } ?: return
        throw ProviderException("$service: \"$file\" is one of your own files, which Trackhop only reads")
    }

    // ---- the target songs each sync's files put there (by sync id)

    /** The songs of the target that this sync holds for a file of the source, as its last run left them. */
    fun held(env: Env, jobId: String): Set<String> =
        runCatching { env.keyValues(STORE).get(jobId)?.let { Json.decodeFromString(IDS, it) } }.getOrNull().orEmpty().toSet()

    fun hold(env: Env, jobId: String, ids: Set<String>) {
        if (ids == held(env, jobId)) return
        runCatching { env.keyValues(STORE).set(jobId, Json.encodeToString(IDS, ids.sorted())) }
    }
}
