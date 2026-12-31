package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.RatingWriter

/**
 * "Copy stars for the whole library" (#102): the stars of every rated song in the File playlists
 * (an iTunes library imported whole or as its playlists) go to a service that takes ratings, with
 * no playlist made there. It is a sync of its own ([SyncJob.starsOnly]) from every file
 * ([LocalFilesProvider.ALL_ID]), so it runs, reports and is reviewed like any other, with the same
 * matching, saved matches and pauses; one per target service, so asking again runs the same one.
 * The app and the server (Desktop/Docker) both make it here.
 */
object LibraryStars {
    /** The id of the stars-only sync towards [target]: the same every time it is asked. */
    fun jobId(target: String): String = "library-stars-" + target.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** The services the stars can go to: signed in and taking ratings (Navidrome and the other Subsonic servers). */
    fun targets(env: Env, connectors: List<MusicProvider>): List<MusicProvider> =
        connectors.filter { RatingWriter.of(it) != null && com.xlollx.songport.providers.NewWrites.allowed(env, it) && it.id != LocalFilesProvider.id && runCatching { it.isConnected(env) }.getOrDefault(false) }

    /** Whether there is anything to copy from: at least one File playlist. */
    fun hasFiles(env: Env): Boolean =
        LocalFilesProvider.dir(env).listFiles { f -> f.extension == "csv" }.orEmpty().isNotEmpty()

    /**
     * The stars-only sync to [target]: [existing] (the one made last time, [jobId]) with this choice
     * of [computed] stars, or a new one, run by hand. [name] names the sync, [sourceName] the whole
     * library as its source and [targetName] what it writes, in the person's language.
     */
    fun job(existing: SyncJob?, target: MusicProvider, computed: Boolean, name: String, sourceName: String, targetName: String): SyncJob {
        val source = PlaylistRef(LocalFilesProvider.id, LocalFilesProvider.ALL_ID, sourceName)
        val to = PlaylistRef(target.id, null, targetName)
        return (existing ?: SyncJob(id = jobId(target.id), name = name, source = source, target = to)).copy(
            source = source, target = to, starsOnly = true, copyRatings = true, copyComputedRatings = computed,
            mirrorRemovals = false, archive = false, keepOrder = false, linkedJobId = null, enabled = true,
        )
    }

    /** [job] is a stars-only sync from the whole library, as [job] makes them. */
    fun isWholeLibrary(job: SyncJob): Boolean = job.starsOnly && job.source.playlistId == LocalFilesProvider.ALL_ID && job.source.provider == LocalFilesProvider.id
}
