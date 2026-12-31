package com.xlollx.songport.sync

import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncPlan
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A copy of the destination before a big change (roadmap 2.3): before a sync that adds or removes
 * many songs ([BIG_CHANGES] or more), the first run of a new multi sync, or the first runs of several
 * syncs made at once (Tools › Transfer), the destination service's playlists and library (liked songs,
 * saved albums, followed artists, where the service has them) are saved as they are, each list in its
 * order, in one dated local file. Tools › Backup lists them; "Restore" only adds: the songs missing
 * from a library section go back, a playlist gone or changed since is made again as a private copy
 * with the copy's songs in the copy's order. Nothing is ever removed.
 *
 * The lists are read as the full backup reads them ([LibraryTools.backupAll]), and kept with the
 * service's own ids, so putting them back needs no search. A copy of the same account made in the
 * last [REUSE_MS] (the first sync of a batch) stands for the next ones of the batch: the library as it
 * was before the batch is the one to go back to. The last [Settings.destinationCopies] copies of each
 * account are kept (0: no copies at all).
 *
 * A copy that cannot be made stops a run started by hand before anything is written, unless the person
 * said to go ahead without one ([confirmWithoutCopy], from the preview or "Sync anyway"): one such run.
 * A scheduled run, with nobody there to ask, goes ahead without it and tells the person
 * ([com.xlollx.songport.model.SyncReport.copyWarning]: a line of the report, the bell, the channels).
 */
object DestinationCopies {
    /** Songs added and removed by one run from which the destination is copied first. */
    const val BIG_CHANGES = 100
    const val DEFAULT_KEEP = 5
    /** The choices offered for how many copies of each account are kept; 0 turns the copies off. */
    val KEEP_CHOICES = listOf(0, 3, 5, 10)
    /** A copy this recent of the same account stands for a new one (the batch's first). */
    const val REUSE_MS = 6 * 60 * 60_000L
    /** How long a "go ahead without a copy" waits for its run. */
    private const val CONFIRMATION_TTL_MS = 24 * 60 * 60_000L
    private const val DIR = "destination-copies"

    /** One list of the copy: a playlist, or a library section ([MusicProvider.LIKED_ID]…), with its songs in order. */
    @Serializable
    data class Part(val id: String, val name: String, val tracks: List<Track>)

    /** What the list of copies shows, kept beside the copy so the list never reads the songs. */
    @Serializable
    data class Summary(
        val id: String,
        /** The account the copy is of ([MusicProvider.id]) and its name then. */
        val provider: String,
        val service: String,
        val takenAt: Long,
        /** The sync that asked for it. */
        val reason: String,
        val lists: Int,
        val tracks: Int,
        /** The lists the service would not hand over (name and its reason): not in the copy. */
        val unread: List<String> = emptyList(),
    )

    @Serializable
    data class Copy(val summary: Summary, val parts: List<Part>)

    /** The run stopped before writing: the copy could not be made, and nobody said to go ahead without it. */
    class Failed(message: String) : Exception(message)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun dir(env: Env): File = File(env.dataDir, DIR)
    private fun summaryFile(env: Env, id: String) = File(dir(env), "$id.json")
    private fun copyFile(env: Env, id: String) = File(dir(env), "$id.json.gz")

    fun keep(env: Env): Int = env.store.data.settings.destinationCopies.coerceAtLeast(0)

    /** How many are kept from now on, one of [KEEP_CHOICES]; 0 also deletes the copies made before each sync ([RunCopies]). */
    fun setKeep(env: Env, n: Int) {
        env.store.updateSettings { it.copy(destinationCopies = n) }
        if (n == 0) RunCopies.clearSyncs(env)
    }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    /**
     * One copy of an account at a time: the syncs of a batch started together wait for the first one's
     * copy, which then stands for theirs ([recent]). Without it they all copied at once, into the same
     * dated file, and all but one failed (a run by hand then stopped before writing).
     */
    fun lock(providerId: String): kotlinx.coroutines.sync.Mutex = locks.getOrPut(providerId) { kotlinx.coroutines.sync.Mutex() }

    /** Every copy, the newest first; one whose songs are gone is left out. */
    fun list(env: Env): List<Summary> =
        dir(env).listFiles { f -> f.isFile && f.name.endsWith(".json") && !f.name.startsWith(".") }.orEmpty()
            .mapNotNull { f -> runCatching { json.decodeFromString(Summary.serializer(), f.readText()) }.getOrNull() }
            .filter { copyFile(env, it.id).isFile }
            .sortedByDescending { it.takenAt }

    fun load(env: Env, id: String): Copy? {
        if (!validId(id)) return null
        val f = copyFile(env, id).takeIf { it.isFile } ?: return null
        return runCatching { GZIPInputStream(f.inputStream()).use { json.decodeFromString(Copy.serializer(), it.readBytes().toString(Charsets.UTF_8)) } }.getOrNull()
    }

    fun delete(env: Env, id: String): Boolean {
        if (!validId(id)) return false
        val had = copyFile(env, id).exists()
        copyFile(env, id).delete(); summaryFile(env, id).delete()
        return had
    }

    private fun validId(id: String) = id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** A destination a copy is made of: a service of the person's, not File playlists nor a multi sync's hub. */
    fun copyable(dst: MusicProvider): Boolean =
        dst !is LocalFilesProvider && dst.id != SharedProvider.ID && !dst.linkOnly && dst.canWrite

    /**
     * Whether [plan] is a big change of [job]'s destination: [BIG_CHANGES] songs or more added and
     * removed, or the first run of a new multi sync or of several syncs to one account made together
     * (a transfer of many playlists), with something to write.
     */
    fun needed(env: Env, job: SyncJob, plan: SyncPlan, dst: MusicProvider): Boolean {
        if (keep(env) == 0 || !copyable(dst)) return false
        val changes = plan.toAdd.size + plan.toRemove.size + plan.duplicates.size
        if (changes == 0) return false
        return changes >= BIG_CHANGES || firstOfMany(env, job)
    }

    private fun firstOfMany(env: Env, job: SyncJob): Boolean {
        if (job.lastReportId != null) return false
        if (runCatching { Nway.isHub(env, job.source) }.getOrDefault(false)) return true
        return env.store.data.jobs.any { it.id != job.id && it.lastReportId == null && it.target.provider == job.target.provider }
    }

    /** The newest copy of [providerId] made less than [REUSE_MS] before [now], if any. */
    fun recent(env: Env, providerId: String, now: Long = System.currentTimeMillis()): Summary? =
        list(env).firstOrNull { it.provider == providerId && now - it.takenAt in 0 until REUSE_MS }

    /**
     * Saves [provider]'s playlists and library as they are now, then keeps its newest [keep] copies.
     * Lists the service will not hand over are named in the copy; none at all handed over (with some
     * to read) is a failure, thrown.
     */
    suspend fun take(env: Env, provider: MusicProvider, reason: String, now: Long = System.currentTimeMillis(), onProgress: (Progress) -> Unit = {}): Summary {
        val unread = ArrayList<String>()
        // The library sections by their names in the person's language: a section that cannot be named is
        // not a reason to leave the playlists without their copy.
        val library = runCatching { provider.libraryEntries(env, asTarget = false).filter { it.id != MusicProvider.RECENT_ID } }
            .getOrElse { unread += "library (${it.message ?: it.javaClass.simpleName})"; emptyList() }
        val lists = (library + provider.playlists(env)).distinctBy { it.id }
        val parts = ArrayList<Part>()
        var lastError: Exception? = null
        lists.forEachIndexed { i, pl ->
            onProgress(Progress(Progress.Step.BACKUP, i, lists.size))
            try {
                val songs = provider.tracks(env, pl.id)
                parts += Part(pl.id, pl.name, songs)
                if (provider.leftOut(pl.id) == 0 && !answeredShort(pl.trackCount - provider.unlisted(pl.id), songs.size)) PlaylistHistory.record(env, provider, pl.id, pl.name, songs, now, own = pl.ownedByMe,
                    unread = pl.trackCount - provider.unlisted(pl.id) - songs.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                unread += "${pl.name} (${e.message ?: e.javaClass.simpleName})"
            }
        }
        if (lists.isNotEmpty() && parts.isEmpty()) throw lastError ?: IllegalStateException("nothing read")
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date(now))
        val base = provider.id.replace(Regex("[^A-Za-z0-9]"), "_") + "-" + stamp
        var id = base
        var n = 2
        while (summaryFile(env, id).exists() || copyFile(env, id).exists()) { id = "$base-$n"; n++ }
        val summary = Summary(id, provider.id, provider.label(env), now, reason, parts.size, parts.sumOf { it.tracks.size }, unread)
        val bytes = java.io.ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(json.encodeToString(Copy.serializer(), Copy(summary, parts)).toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        // The songs first, then the line the list shows: a copy is listed only once it is whole.
        com.xlollx.songport.data.AtomicFiles.write(copyFile(env, id), bytes)
        com.xlollx.songport.data.AtomicFiles.write(summaryFile(env, id), json.encodeToString(Summary.serializer(), summary))
        trim(env, provider.id)
        return summary
    }

    /** Keeps the newest [keep] copies of [providerId]. */
    internal fun trim(env: Env, providerId: String) {
        val n = keep(env).coerceAtLeast(1)
        list(env).filter { it.provider == providerId }.drop(n).forEach { delete(env, it.id) }
    }

    // ------------------------------------------------------------------ "go ahead without a copy"

    private fun confirmations(env: Env) = env.keyValues("destination_copy_ok")

    /** The person said, after a copy failed, that the next run of [jobId] started by hand may go ahead without one. */
    fun confirmWithoutCopy(env: Env, jobId: String) { confirmations(env)[jobId] = System.currentTimeMillis().toString() }

    /** True once after [confirmWithoutCopy], within a day. */
    fun takeConfirmation(env: Env, jobId: String): Boolean {
        val kv = confirmations(env)
        val at = kv[jobId]?.toLongOrNull()?.takeIf { it > 0 } ?: return false
        kv[jobId] = "0"
        return System.currentTimeMillis() - at < CONFIRMATION_TTL_MS
    }

    // ------------------------------------------------------------------ restore

    enum class Action {
        /** A library section: the songs it had and lacks now are added back. */
        ADD_MISSING,
        /** A playlist no longer there: made again, private, with the copy's songs in its order. */
        RECREATE,
        /** A playlist changed since: a private copy of it as it was, beside it. */
        COPY,
        /** As it was: nothing to do. */
        SAME,
    }

    /** One list of the copy and what restoring it would do: [count] songs added ([missing] for a library section). */
    data class Item(val id: String, val name: String, val action: Action, val count: Int, val newName: String = name, internal val missing: List<Track> = emptyList())

    data class Restored(val lists: Int, val tracks: Int, val failed: List<String>)

    /** The playlist name a changed playlist's copy takes: its name, with the copy's day. */
    fun copyName(name: String, takenAt: Long): String =
        "$name (" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(takenAt)) + ")"

    /**
     * What restoring [copy] onto [provider] would do, list by list, from what the service holds now:
     * the restore's preview. Lists left empty in the copy have nothing to give back and are left out.
     */
    suspend fun preview(env: Env, provider: MusicProvider, copy: Copy, onProgress: (Progress) -> Unit = {}): List<Item> {
        val present = provider.playlists(env).mapTo(HashSet()) { it.id }
        val parts = copy.parts.filter { it.tracks.isNotEmpty() }
        return parts.mapIndexedNotNull { i, part ->
            onProgress(Progress(Progress.Step.FETCH_TARGET, i, parts.size))
            if (MusicProvider.isLibrary(part.id)) {
                if (!provider.supportsLibrary(part.id, asTarget = true)) return@mapIndexedNotNull null
                val now = runCatching { provider.tracks(env, part.id) }.getOrNull()?.mapTo(HashSet()) { it.id }
                    ?: return@mapIndexedNotNull Item(part.id, part.name, Action.ADD_MISSING, part.tracks.size, missing = part.tracks)
                val missing = part.tracks.filter { it.id !in now }
                Item(part.id, part.name, if (missing.isEmpty()) Action.SAME else Action.ADD_MISSING, missing.size, missing = missing)
            } else if (part.id !in present) {
                Item(part.id, part.name, Action.RECREATE, part.tracks.size)
            } else {
                val now = runCatching { provider.tracks(env, part.id) }.getOrNull()
                if (now != null && now.map { it.id } == part.tracks.map { it.id }) Item(part.id, part.name, Action.SAME, 0)
                else Item(part.id, part.name, Action.COPY, part.tracks.size, newName = copyName(part.name, copy.summary.takenAt))
            }
        }
    }

    /**
     * Puts back the [chosen] items of [preview] (their ids): only additions. A list that fails is
     * named and the others go on.
     */
    suspend fun restore(env: Env, provider: MusicProvider, copy: Copy, preview: List<Item>, chosen: Set<String>, onProgress: (Progress) -> Unit = {}): Restored {
        val byId = copy.parts.associateBy { it.id }
        val todo = preview.filter { it.id in chosen && it.action != Action.SAME }
        var lists = 0
        var tracks = 0
        val failed = ArrayList<String>()
        val total = todo.sumOf { it.count }
        for (item in todo) {
            val part = byId[item.id] ?: continue
            try {
                when (item.action) {
                    Action.ADD_MISSING -> {
                        // Newest on top in a library section: added from the last, as a sync adds them.
                        add(env, provider, item.id, item.missing.map { provider.rehydrate(it) }.asReversed()) { onProgress(Progress(Progress.Step.ADDING, tracks + it, total, item.name)) }
                        tracks += item.missing.size
                    }
                    Action.RECREATE, Action.COPY -> {
                        val made = provider.createPlaylist(env, item.newName, "Restored with " + env.text("app_name"))
                        if (provider.canSetVisibility) runCatching { provider.setPlaylistVisibility(env, made.id, public = false) }
                        kotlinx.coroutines.withContext(MusicProvider.OrderedAdds) {
                            add(env, provider, made.id, part.tracks.map { provider.rehydrate(it) }) { onProgress(Progress(Progress.Step.ADDING, tracks + it, total, item.newName)) }
                        }
                        tracks += part.tracks.size
                    }
                    Action.SAME -> {}
                }
                lists++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += "${item.name} (${e.message ?: e.javaClass.simpleName})"
            }
        }
        env.log("copies", "${copy.summary.service}: copy of ${copy.summary.takenAt} restored, $lists lists, $tracks songs" + if (failed.isNotEmpty()) ", ${failed.size} failed" else "")
        return Restored(lists, tracks, failed)
    }

    private suspend fun add(env: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>, onDone: (Int) -> Unit) {
        var done = 0
        for (chunk in tracks.chunked(50)) {
            onDone(done)
            provider.addTracks(env, playlistId, chunk)
            done += chunk.size
        }
    }
}
