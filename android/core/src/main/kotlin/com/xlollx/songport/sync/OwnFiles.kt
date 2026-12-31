package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.shared.SharedProvider
import kotlinx.serialization.Serializable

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
    private val EXTENSION = Regex("""\.(mp3|m4a|mp4|aac|flac|ogg|opus|wav|wma|aiff?)$""", RegexOption.IGNORE_CASE)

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

    // ---- the sync's option

    /** Whether a sync between [src] and [dst] can have the option: the files are on Spotify's side, their songs go to the other. A multi sync or a shared playlist has none. */
    fun offered(src: String, dst: String, twoWay: Boolean): Boolean {
        if (src == SharedProvider.ID || dst == SharedProvider.ID) return false
        val from = FileStore.service(src) == "spotify"; val to = FileStore.service(dst) == "spotify"
        return from != to && (from || twoWay)
    }

    /** Whether [job] takes the files: its own word, or for the "↔" half of a pair that of the sync it was made from. */
    fun on(store: FileStore, job: SyncJob): Boolean = offered(job.source.provider, job.target.provider, job.linkedJobId != null) &&
        (if (job.twin) job.linkedJobId?.let { store.job(it) } else null).let { it ?: job }.ownFiles

    // ---- the target songs each sync's files put there (by sync id)

    /** The songs of the target that this sync holds for a file of the source, as its last run left them. */
    fun held(store: FileStore, jobId: String): Set<String> = store.data.ownFiles[jobId].orEmpty()

    fun hold(store: FileStore, jobId: String, ids: Set<String>) {
        if (ids != held(store, jobId)) store.update { d -> d.copy(ownFiles = if (ids.isEmpty()) d.ownFiles - jobId else d.ownFiles + (jobId to ids)) }
    }

    /** Whether [job], or the other half of its pair among [jobs], takes the files or still holds songs for them ([held], by sync id). */
    fun concerns(job: SyncJob, jobs: List<SyncJob>, held: Map<String, Set<String>>): Boolean =
        listOfNotNull(job, job.linkedJobId?.let { id -> jobs.firstOrNull { it.id == id } }).any { it.ownFiles || held[it.id].orEmpty().isNotEmpty() }

    // ---- what 2.5.0 and older read

    /** The removals a sync makes, written beside it where [forOlder] writes it as one that makes none. */
    @Serializable
    data class Removes(val mirror: Boolean = false, val twoWay: Boolean = false)

    /**
     * [jobs] as they are written down (the state, a set-up's file), and what goes beside them. 2.5.0 and older know
     * nothing of the files: a song that one brought is to them a song the source does not have, and a sync that removes
     * would take it off. So a sync that the files concern is written as one that only adds, and its real removals go
     * where only 2.6.0 and later look: [asChosen] puts them back. An older version thus removes nothing for it,
     * and its page says so.
     */
    fun forOlder(jobs: List<SyncJob>, held: Map<String, Set<String>>): Pair<List<SyncJob>, Map<String, Removes>> {
        val beside = LinkedHashMap<String, Removes>()
        if (held.isEmpty() && jobs.none { it.ownFiles }) return jobs to beside
        return jobs.map { j ->
            if (j.archive || !(j.mirrorRemovals || j.twoWayRemovals) || !concerns(j, jobs, held)) j
            else j.copy(mirrorRemovals = false, twoWayRemovals = false).also { beside[j.id] = Removes(j.mirrorRemovals, j.twoWayRemovals) }
        } to beside
    }

    /** [jobs], just read, with the removals [forOlder] put [beside] them. */
    fun asChosen(jobs: List<SyncJob>, beside: Map<String, Removes>): List<SyncJob> =
        if (beside.isEmpty()) jobs else jobs.map { j -> beside[j.id]?.let { j.copy(mirrorRemovals = it.mirror, twoWayRemovals = it.twoWay) } ?: j }
}
