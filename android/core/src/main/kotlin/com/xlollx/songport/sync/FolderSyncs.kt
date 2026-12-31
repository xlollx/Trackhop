package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** What is kept: a folder of the account's playlists, somebody's public profile ([PublicProfiles]), or all the playlists of the account ([WholeAccount]). */
@Serializable
enum class KeptKind { FOLDER, PROFILE, ACCOUNT }

/**
 * A folder of [provider] kept in sync to [target]. [folder]: its path, itself last; it is known by its id, so a new
 * name or place is followed. A profile is one folder, of its id and its name. [known]: the playlists already seen to, which never get a sync from here again: a sync
 * the person deleted does not come back.
 *
 * Of a whole account: [removals], its playlists' syncs take out what is taken out here; [made], the syncs it made, and [copies], the playlists
 * their runs made there ([WholeAccount.noteMade]), for taking it all back.
 */
@Serializable
data class KeptFolder(
    val id: String,
    val provider: String,
    val folder: List<PlaylistFolder>,
    val target: String,
    val schedule: Schedule = Schedule.DAILY,
    val placing: FolderPlacing = FolderPlacing.NONE,
    val known: List<String> = emptyList(),
    val since: Long = 0,
    val kind: KeptKind = KeptKind.FOLDER,
    val removals: Boolean = false,
    val made: List<String> = emptyList(),
    val copies: List<String> = emptyList(),
) {
    val folderId: String get() = folder.lastOrNull()?.id.orEmpty()
    val name: String get() = PlaylistFolders.path(folder)
    /** One folder to one service, once. */
    val key: List<String> get() = listOf(kind.name, provider, folderId, target)
}

/**
 * "Keep the folder in sync", "Follow this profile" and "The whole account": once a day each is read, and a playlist that came to it, or to a folder inside it,
 * gets a sync like the others', to a new playlist of its own; the person is told ([PlaylistNotices.Kind.FOLDER]).
 * More than [ASK_OVER] at once are not started: they wait for a yes. Nothing is ever removed from here, no playlist
 * and no sync, whatever leaves the folder or however it reads.
 *
 * Which folders is a setting (it goes with the backups); how the last look went is a file of this device.
 * No name of a folder or of a playlist goes to the log.
 */
object FolderSyncs {
    const val MAX = 20
    /** The most syncs one look makes without asking: more is a folder moved in whole, or a wrong answer. */
    const val ASK_OVER = 10
    const val FILE = "kept-folders.json"
    /** A day, less what the platform's clock may be early by. */
    private const val EVERY = 20 * 60 * 60_000L

    fun list(env: Env): List<KeptFolder> = env.store.data.settings.keptFolders
    fun of(env: Env, id: String): KeptFolder? = list(env).firstOrNull { it.id == id }

    /**
     * Keeps [folder] in sync from now on. [handled]: the playlists that have their sync, or that the person left out
     * with the folder in front of them: only what comes later is new. One kept to [target] already stays the one it is, with these ways.
     * Null when there are [MAX] already.
     */
    fun keep(env: Env, provider: String, folder: List<PlaylistFolder>, target: String, schedule: Schedule, placing: FolderPlacing, handled: Collection<String>, now: Long = System.currentTimeMillis(), kind: KeptKind = KeptKind.FOLDER, removals: Boolean = false, made: List<String> = emptyList()): KeptFolder? {
        require(folder.isNotEmpty() && provider != target)
        var kept: KeptFolder? = null
        env.store.updateSettings { s ->
            val new = KeptFolder(UUID.randomUUID().toString().take(13), provider, folder, target, schedule, placing, handled.distinct(), now, kind, removals, made)
            val old = s.keptFolders.firstOrNull { it.key == new.key }
            kept = when {
                old != null -> new.copy(id = old.id, known = (old.known + handled).distinct(), since = old.since, made = (old.made + made).distinct(), copies = old.copies)
                s.keptFolders.size >= MAX -> null
                else -> new
            }
            kept?.let { k -> s.copy(keptFolders = if (old != null) s.keptFolders.map { if (it.id == k.id) k else it } else s.keptFolders + k) } ?: s
        }
        kept?.let { k ->
            // Read a moment ago, by the page it was chosen on.
            state(env) { l -> l.filter { it.id != k.id } + Look(k.id, at = now, tried = now, size = handled.size) }
            runCatching { PlaylistNotices.onPut?.invoke(env) }
        }
        return kept
    }

    /** Stops: the syncs it made stay, as any other. False when it was not kept. */
    fun stop(env: Env, id: String): Boolean {
        val k = of(env, id) ?: return false
        env.store.updateSettings { s -> s.copy(keptFolders = s.keptFolders.filter { it.id != id }) }
        state(env) { l -> l.filter { it.id != id } }
        // Kept to another service too, that one's question stays.
        if (looks(env).none { l -> l.waiting.isNotEmpty() && of(env, l.id)?.folderId == k.folderId }) PlaylistNotices.remove(env, PlaylistNotices.Kind.FOLDER_ASK, k.provider, k.folderId)
        return true
    }

    // ------------------------------------------------------------------ the day's look

    /**
     * How the last look at one went. [at]: the last time it was read; [failing]: since when it cannot be, [why] in words;
     * [size]: how many playlists it had; [short]: how many a reading that was not believed had, since [shortAt];
     * [waiting]: the new ones that need a yes.
     */
    @Serializable
    data class Look(
        val id: String, val at: Long = 0, val tried: Long = 0, val failing: Long = 0, val why: String = "",
        val size: Int = 0, val short: Int = 0, val shortAt: Long = 0, val waiting: List<Waiting> = emptyList(),
    )

    /** Of the playlists that wait, the names shown before "and 6 more" is opened: the two answers stay in sight. */
    const val NAMES = 5

    @Serializable
    data class Waiting(val id: String, val name: String)

    fun looks(env: Env): List<Look> = synchronized(lock(env)) { states(env) }
    fun look(env: Env, k: KeptFolder): Look? = looks(env).firstOrNull { it.id == k.id }

    /** What a look asked by hand is told to have found: the [made] syncs, the playlists that wait for an answer, a folder that could not be read; that nothing changed only where it is so. */
    fun found(env: Env, made: Int): String {
        val looks = looks(env)
        val waiting = looks.sumOf { it.waiting.size }
        return listOfNotNull(
            if (made > 0) env.plural("folder_new", made, made) else null,
            if (waiting > 0) env.plural("folder_wait", waiting, waiting) else null,
            looks.firstOrNull { it.failing > 0 }?.why?.takeIf { it.isNotBlank() },
        ).joinToString("\n").ifEmpty { env.text("watch_nothing") }
    }

    fun due(env: Env, now: Long = System.currentTimeMillis()): Boolean = todo(env, now, false).isNotEmpty()

    private fun todo(env: Env, now: Long, all: Boolean): List<KeptFolder> {
        val at = looks(env).associate { it.id to it.tried }
        return list(env).filter { all || now - (at[it.id] ?: 0) >= EVERY }
    }

    /**
     * Reads each folder not read today ([all]: every one, asked by hand; [only]: this one). Returns the syncs it made, kept in the store:
     * the platform sets their schedule and starts them. Never fails.
     */
    suspend fun look(env: Env, now: Long = System.currentTimeMillis(), all: Boolean = false, reads: LibraryReads = LibraryReads(env), only: String? = null): List<SyncJob> = one(env).withLock {
        (if (only != null) listOfNotNull(of(env, only)) else todo(env, now, all)).flatMap { k ->
            try {
                look(env, k, now, reads)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("folders", "a folder kept in sync on ${Providers.byId(k.provider)?.displayName ?: "a service that is gone"} could not be read: ${e.javaClass.simpleName}")
                failed(env, k, e.message ?: e.javaClass.simpleName, now)
                emptyList()
            }
        }
    }

    private suspend fun look(env: Env, k: KeptFolder, now: Long, reads: LibraryReads): List<SyncJob> {
        for (id in listOf(k.provider, k.target)) {
            val p = Providers.byId(id)
            // A public profile may be read with no account.
            if (p == null || !(if (id == k.provider && k.kind == KeptKind.PROFILE) p.readsProfiles(env) else p.isConnected(env))) { failed(env, k, env.text("error_not_connected", p?.label(env) ?: id), now); return emptyList() }
        }
        val p = Providers.byId(k.provider)!!
        val held = held(env, k, p, reads)
        val was = look(env, k) ?: Look(k.id)
        // Empty, or with less than half of what it had, is a reading gone wrong before it is a folder emptied: nothing
        // is concluded from it, unless a look of another day says the same number.
        val size = held.ids.size
        val shrunk = size == 0 || size * 2 < was.size
        val again = size > 0 && was.short == size && was.shortAt > 0 && now - was.shortAt >= EVERY
        if (!held.whole || (shrunk && !again)) {
            failed(env, k, env.text("folder_unread", p.label(env)), now, short = if (held.whole) size else 0)
            return emptyList()
        }
        val path = held.path
        val fresh = held.ids - k.known.toSet()
        // The names, only when there is something to name. One the library does not list yet is new tomorrow.
        val named = if (fresh.isEmpty()) emptyList() else held.lists().filter { it.id in fresh && !coming(env, k.provider, it) }
        // Stopped, while the service answered.
        if (of(env, k.id) == null) return emptyList()
        val (had, new) = named.partition { hasSync(env, k, it.id) }
        val ask = new.size > ASK_OVER
        val made = if (ask) emptyList() else make(env, k, new)
        change(env, k.id) { it.copy(folder = path, known = it.known + (had + if (ask) emptyList() else new).map { l -> l.id }).with(made) }
        state(env) { l -> l.filter { it.id != k.id } + Look(k.id, at = now, tried = now, size = size, waiting = if (ask) new.map { Waiting(it.id, it.name) } else emptyList()) }
        val kind = if (ask) PlaylistNotices.Kind.FOLDER_ASK else PlaylistNotices.Kind.FOLDER
        if (!ask && was.waiting.isNotEmpty()) PlaylistNotices.remove(env, PlaylistNotices.Kind.FOLDER_ASK, k.provider, k.folderId)
        PlaylistNotices.put(env, kind, k.provider, k.folderId, PlaylistFolders.path(path), came = new.map { Track(id = it.id, title = it.name, artists = emptyList()) }, now = now)
        if (new.isNotEmpty()) env.log("folders", "${new.size} new playlists in a folder kept in sync on ${p.displayName}: ${if (ask) "too many to start without asking" else "a sync each"}")
        return made
    }

    /** What is in it now. [whole] false: the service gave a part, or cannot say. [lists]: with the folders each is in; asked for only when one is new. */
    private class Held(val ids: Set<String>, val path: List<PlaylistFolder>, val whole: Boolean = true, val lists: suspend () -> List<Playlist>)

    private suspend fun held(env: Env, k: KeptFolder, p: MusicProvider, reads: LibraryReads): Held = when (k.kind) {
        KeptKind.FOLDER -> {
            val map = reads.folders(p)
            val inside = map?.of?.filterValues { path -> path.any { it.id == k.folderId } }.orEmpty()
            val path = inside.values.firstOrNull()?.let { l -> l.take(l.indexOfFirst { it.id == k.folderId } + 1) } ?: k.folder
            Held(inside.keys, path, map?.whole == true) { reads.playlists(p).mapNotNull { l -> inside[l.id]?.let { l.copy(folders = it) } } }
        }
        KeptKind.ACCOUNT -> WholeAccount.own(p, reads.playlists(p)).let { l ->
            Held(l.mapTo(LinkedHashSet()) { it.id }, WholeAccount.shelf(env, p)) { if (k.placing == FolderPlacing.NONE) l else reads.folders(p)?.of.orEmpty().let { of -> l.map { it.copy(folders = of[it.id].orEmpty()) } } }
        }
        KeptKind.PROFILE -> reads.profile(p, k.folderId).let { f -> Held(f.playlists.mapTo(LinkedHashSet()) { it.id }, if (f.name == f.id) k.folder else f.shelf) { f.playlists } }
    }

    /**
     * The answer to the playlists that wait: with [yes] each gets its sync (returned, as [look] does), else they are
     * left alone for good. Read again first, for the folders they are in now; one no longer there is dropped.
     */
    suspend fun answer(env: Env, id: String, yes: Boolean): List<SyncJob> = one(env).withLock {
        val k = of(env, id) ?: return@withLock emptyList()
        val waiting = look(env, k)?.waiting.orEmpty()
        val made = if (!yes || waiting.isEmpty()) emptyList() else {
            val of = if (k.kind != KeptKind.PROFILE) Providers.byId(k.provider)?.playlistFolders(env)?.of.orEmpty() else emptyMap()
            make(env, k, waiting.filter { !hasSync(env, k, it.id) }.map { w -> Playlist(w.id, w.name, folders = of[w.id] ?: if (k.kind == KeptKind.ACCOUNT) emptyList() else k.folder) })
        }
        change(env, id) { it.copy(known = (it.known + waiting.map { w -> w.id }).distinct()).with(made) }
        state(env) { l -> l.map { if (it.id == id) it.copy(waiting = emptyList()) else it } }
        PlaylistNotices.remove(env, PlaylistNotices.Kind.FOLDER_ASK, k.provider, k.folderId)
        made
    }

    /** The playlists that wait in this folder, for whatever service, are left alone for good. */
    suspend fun leave(env: Env, provider: String, folderId: String) = list(env).filter { it.provider == provider && it.folderId == folderId }.forEach { answer(env, it.id, false) }

    /** The playlist goes to that service already, or a sync of ours writes it: a copy of a copy would never end. */
    private fun hasSync(env: Env, k: KeptFolder, playlistId: String): Boolean = hasSync(env, k.provider, k.target, playlistId)

    internal fun hasSync(env: Env, from: String, to: String, playlistId: String): Boolean = env.store.data.jobs.any { j ->
        (j.source.provider == from && j.source.playlistId == playlistId && j.target.provider == to) || (j.target.provider == from && j.target.playlistId == playlistId)
    }

    /** Of the name of a copy that a sync of ours has still to make there, or is making: whose it is, the next look can tell. */
    internal fun coming(env: Env, provider: String, l: Playlist): Boolean = env.store.data.jobs.any { j -> j.target.provider == provider && j.target.playlistId == null && j.target.playlistName == l.name }

    private fun KeptFolder.with(jobs: List<SyncJob>) = if (kind == KeptKind.ACCOUNT) copy(made = made + jobs.map { it.id }) else this

    /** One sync each, always to a playlist still to be made: one of the same name that is there already is never written. */
    private fun make(env: Env, k: KeptFolder, playlists: List<Playlist>): List<SyncJob> {
        val to = Providers.byId(k.target) ?: return emptyList()
        return playlists.map { l ->
            SyncJob(UUID.randomUUID().toString(), l.name, PlaylistRef(k.provider, l.id, l.name), PlaylistFolders.target(to, l, k.placing), schedule = k.schedule, mirrorRemovals = k.removals).also(env.store::upsertJob)
        }
    }

    private fun failed(env: Env, k: KeptFolder, why: String, now: Long, short: Int = 0) = state(env) { l ->
        val was = l.firstOrNull { it.id == k.id } ?: Look(k.id)
        val same = short > 0 && short == was.short
        l.filter { it.id != k.id } + was.copy(
            tried = now, failing = was.failing.takeIf { it > 0 } ?: now, why = why.take(300),
            short = short, shortAt = if (same) was.shortAt else if (short > 0) now else 0,
        )
    }

    private fun change(env: Env, id: String, f: (KeptFolder) -> KeptFolder) =
        env.store.updateSettings { s -> s.copy(keptFolders = s.keptFolders.map { if (it.id == id) f(it) else it }) }

    // ------------------------------------------------------------------ the file

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    /** One look, or one answer, at a time: two would make the same sync twice. */
    private fun one(env: Env): Mutex = mutexes.computeIfAbsent(env.dataDir.path) { Mutex() }

    private fun states(env: Env): List<Look> =
        runCatching { File(env.dataDir, FILE).takeIf { it.isFile }?.let { json.decodeFromString(ListSerializer(Look.serializer()), it.readText()) } }.getOrNull().orEmpty()

    private fun state(env: Env, f: (List<Look>) -> List<Look>) = synchronized(lock(env)) {
        val before = states(env)
        val next = f(before)
        if (next != before) runCatching { AtomicFiles.write(File(env.dataDir, FILE), json.encodeToString(ListSerializer(Look.serializer()), next)) }
        Unit
    }
}

/** The day's one look at what the user keeps an eye on: playlists, then folders, with one reading of each library for both. */
object DailyLook {
    fun has(env: Env): Boolean = WatchedPlaylists.list(env).isNotEmpty() || FolderSyncs.list(env).isNotEmpty()

    /** The syncs [FolderSyncs.look] made, for the platform to schedule and start. */
    suspend fun run(env: Env, now: Long = System.currentTimeMillis()): List<SyncJob> {
        val reads = LibraryReads(env)
        WatchedPlaylists.look(env, now, reads = reads)
        return FolderSyncs.look(env, now, reads = reads)
    }
}
