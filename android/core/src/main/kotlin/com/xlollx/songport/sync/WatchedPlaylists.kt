package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A playlist the user keeps an eye on: theirs, somebody else's, or one opened from a link. */
@Serializable
data class WatchedPlaylist(val provider: String, val playlistId: String, val name: String, val since: Long = 0) {
    val ref: Pair<String, String> get() = provider to playlistId
}

/**
 * "Keep an eye on it": at most [MAX] playlists, read once a day, and what came and went goes to the news
 * about playlists ([PlaylistNotices]), which gives one notice a day for all of them. Which ones is a
 * setting (it goes with the backups); how each was the last time is a file of this device.
 *
 * A list that renews itself is refused with the reason: it would be news every day about every song. So is one
 * this connection could never read, before anything is kept.
 */
object WatchedPlaylists {
    const val MAX = 20
    private const val DIR = "watched"
    private const val STATE = "state.json"
    private const val HOUR = 60 * 60_000L
    /** A day, less what the platform's clock may be early by. */
    private const val EVERY = 20 * HOUR

    fun list(env: Env): List<WatchedPlaylist> = env.store.data.settings.watched
    fun has(env: Env, provider: String, playlistId: String): Boolean = list(env).any { it.provider == provider && it.playlistId == playlistId }

    // ------------------------------------------------------------------ whether it can be

    /**
     * Why this playlist cannot be watched, in words; null when it can. Asks nobody: what a page shows
     * before the user chooses. [own]: whether it is the user's (null: not known); [owner]: whose it is, where known.
     */
    fun problem(env: Env, provider: String, playlistId: String, name: String, own: Boolean? = null, owner: String? = null): String? {
        val p = Providers.byId(provider) ?: return env.text("error_not_connected", provider)
        return when {
            has(env, provider, playlistId) -> env.text("watch_already", name)
            list(env).size >= MAX -> env.text("watch_full", MAX)
            playlistId in NOT_LISTS || p === RulesProvider || p is LocalFilesProvider || p.id == SharedProvider.ID || RadioConnectors.isRadio(p.id) -> env.text("watch_not_this")
            // A name alone may be the user's own list; made by the service, or not theirs, it is what it says.
            com.xlollx.songport.providers.SpotifyMade.isSpotifyMade(playlistId, owner) || (own != true && ChangingPlaylists.isSelfChanging(p.serviceId, name)) || ChangingPlaylists.isWeekly(p.serviceId, name) -> env.text("watch_renews", name)
            !p.canRead(env, playlistId) -> env.text("error_not_connected", p.label(env))
            // Spotify's rule for a personal key since February 2026: only one's own playlists.
            p.serviceId == SPOTIFY && own != true && !MusicProvider.isLibrary(playlistId) -> env.text("watch_spotify_key")
            else -> null
        }
    }

    /**
     * The connector to read a link's playlist with ([service] as [PlaylistLinks] names it): of the connected
     * routes to that service, one that reads playlists that are not the user's before one that may not.
     * Null when none is connected.
     */
    fun reader(env: Env, service: String, playlistId: String): MusicProvider? =
        Providers.connectors().filter { it.id == service || WrongSource.linkId(it.serviceId) == service }.filter { it.canRead(env, playlistId) }.minByOrNull { if (it.serviceId == SPOTIFY) 1 else 0 }

    private const val SPOTIFY = "spotify"

    /** What a page says before a playlist is chosen on [provider]; null when others' playlists can be read there. */
    fun limit(env: Env, provider: String): String? = if (Providers.byId(provider)?.serviceId == SPOTIFY) env.text("watch_spotify_key") else null

    private val NOT_LISTS = setOf(MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID, MusicProvider.PODCASTS_ID, MusicProvider.RECENT_ID)

    // ------------------------------------------------------------------ keeping them

    /**
     * Starts watching a playlist: it is read now, so that what cannot be read is said now, and so that
     * tomorrow's news are what changed since today. [name] blank: the service is asked (a link has none).
     */
    suspend fun add(env: Env, provider: String, playlistId: String, name: String = "", own: Boolean? = null, now: Long = System.currentTimeMillis()): WatchedPlaylist {
        val p = Providers.byId(provider) ?: throw ProviderException(env.text("error_not_connected", provider))
        // A link to one of the user's own: Spotify's key reads it, and only the list of theirs says it is.
        val own = own ?: if (p.serviceId == SPOTIFY && p.isConnected(env)) runCatching { p.playlists(env) }.getOrNull()?.any { it.id == playlistId && it.ownedByMe } else null
        problem(env, provider, playlistId, name, own)?.let { throw ProviderException(it) }
        val called = name.ifBlank { if (MusicProvider.isLibrary(playlistId)) env.text("liked_songs") else p.playlistInfo(env, playlistId).name }
        // By its link it had no name yet: a daylist says so only now.
        if (called != name) problem(env, provider, playlistId, called, own)?.let { throw ProviderException(it) }
        val read = read(env, p, playlistId)
        if (read.gone) throw ProviderException(env.text("finder_list_gone", called, p.label(env)))
        if (read.shortOf > 0) throw ProviderException(env.text("watch_short", p.label(env), read.tracks.size, read.shortOf))
        val w = WatchedPlaylist(provider, playlistId, called.take(200), now)
        synchronized(lock(env)) { keep(env, w, read.tracks, now); state(env) { it.filter { s -> s.ref != w.ref } + Look(provider, playlistId, at = now) } }
        env.store.updateSettings { s -> if (s.watched.any { it.ref == w.ref } || s.watched.size >= MAX) s else s.copy(watched = s.watched + w) }
        runCatching { PlaylistNotices.onPut?.invoke(env) }
        return w
    }

    /** Stops: what was kept of it goes, its news too. False when it was not watched. */
    fun remove(env: Env, provider: String, playlistId: String): Boolean {
        if (!has(env, provider, playlistId)) return false
        env.store.updateSettings { s -> s.copy(watched = s.watched.filter { it.provider != provider || it.playlistId != playlistId }) }
        synchronized(lock(env)) { file(env, provider, playlistId).delete(); state(env) { l -> l.filter { it.ref != provider to playlistId } } }
        PlaylistNotices.remove(env, PlaylistNotices.Kind.WATCHED, provider, playlistId)
        return true
    }

    // ------------------------------------------------------------------ the day's look

    /** How the last look at one went. [at]: the last time it was read; [failing]: since when it cannot be, [why] in words; [emptySince]: read empty where it had songs. */
    @Serializable
    data class Look(val provider: String, val playlistId: String, val at: Long = 0, val failing: Long = 0, val why: String = "", val emptySince: Long = 0, val tried: Long = at) {
        val ref: Pair<String, String> get() = provider to playlistId
    }

    fun looks(env: Env): List<Look> = synchronized(lock(env)) { states(env) }
    fun look(env: Env, w: WatchedPlaylist): Look? = looks(env).firstOrNull { it.ref == w.ref }

    /** Whether the day's look is due for any of them. */
    fun due(env: Env, now: Long = System.currentTimeMillis()): Boolean = waiting(env, now, false).isNotEmpty()

    private fun waiting(env: Env, now: Long, all: Boolean): List<WatchedPlaylist> {
        val at = looks(env).associate { it.ref to it.tried }
        return list(env).filter { all || now - (at[it.ref] ?: 0) >= EVERY }
    }

    /**
     * Reads each playlist not read today ([all]: every one, asked by hand) and puts what came and went among
     * the news. One that is not read whole, or is suddenly empty, changes nothing: it is looked at again the
     * next day. Never fails; returns how many had something new.
     */
    suspend fun look(env: Env, now: Long = System.currentTimeMillis(), all: Boolean = false, reads: LibraryReads = LibraryReads(env), onStep: (Int, Int) -> Unit = { _, _ -> }): Int {
        val todo = waiting(env, now, all)
        var news = 0
        for ((i, w) in todo.withIndex()) {
            onStep(i, todo.size)
            try {
                if (look(env, w, now, reads)) news++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("watch", "a watched playlist on ${Providers.byId(w.provider)?.displayName ?: "a service that is gone"} could not be read: ${e.javaClass.simpleName}")
                failed(env, w, e.message ?: e.javaClass.simpleName, now)
            }
        }
        return news
    }

    private suspend fun look(env: Env, w: WatchedPlaylist, now: Long, reads: LibraryReads): Boolean {
        val p = Providers.byId(w.provider)?.takeIf { it.canRead(env, w.playlistId) } ?: run { failed(env, w, env.text("error_not_connected", Providers.byId(w.provider)?.label(env) ?: w.provider), now); return false }
        val read = read(env, p, w.playlistId, reads)
        if (read.gone) { failed(env, w, env.text("finder_list_gone", w.name, p.label(env)), now); return false }
        if (read.shortOf > 0) { failed(env, w, env.text("watch_short", p.label(env), read.tracks.size, read.shortOf), now); return false }
        // Stopped being watched, or its name changed, while the service answered.
        if (!has(env, w.provider, w.playlistId)) return false
        val name = read.entry?.name?.ifBlank { null } ?: if (MusicProvider.isLibrary(w.playlistId)) w.name else runCatching { p.playlistInfo(env, w.playlistId).name }.getOrNull()?.takeIf { it.isNotBlank() && it != w.playlistId } ?: w.name
        val before = synchronized(lock(env)) { SongFile.read(file(env, w.provider, w.playlistId)) }?.second
        val was = look(env, w)
        if (read.tracks.isEmpty() && !before.isNullOrEmpty()) {
            val since = was?.emptySince?.takeIf { it > 0 } ?: now
            if (now - since < PlaylistHistory.EMPTY_BELIEVED_MS) { write(env, Look(w.provider, w.playlistId, at = now, emptySince = since)); return false }
        }
        val d = if (before == null) null else SongSet.difference(before, read.tracks)
        synchronized(lock(env)) { keep(env, w.copy(name = name), read.tracks, now) }
        write(env, Look(w.provider, w.playlistId, at = now))
        if (name != w.name) env.store.updateSettings { s -> s.copy(watched = s.watched.map { if (it.ref == w.ref) it.copy(name = name.take(200)) else it }) }
        if (d == null || d.none) return false
        PlaylistNotices.put(env, PlaylistNotices.Kind.WATCHED, w.provider, w.playlistId, name, came = d.came, went = d.went, now = now)
        return true
    }

    /** A service that lists nothing of its own (links only) is asked for the songs alone. */
    private suspend fun read(env: Env, p: MusicProvider, playlistId: String, reads: LibraryReads = LibraryReads(env)): WholeListing =
        (synchronized(lock(env)) { SongFile.head(file(env, p.id, playlistId)) }?.count ?: 0).let { known ->
            withContext(MusicProvider.FreshRead) { WholeListing.read(env, p, playlistId, known) { if (p.requiresAuth && !p.linkOnly) reads.playlists(p) else null } }
        }

    private fun failed(env: Env, w: WatchedPlaylist, why: String, now: Long) {
        val was = look(env, w)
        write(env, Look(w.provider, w.playlistId, at = was?.at ?: 0, failing = was?.failing?.takeIf { it > 0 } ?: now, why = why.take(300), emptySince = was?.emptySince ?: 0, tried = now))
    }

    // ------------------------------------------------------------------ the files

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    private fun dir(env: Env) = File(env.dataDir, DIR)
    private fun file(env: Env, provider: String, playlistId: String) = File(dir(env), PlaylistHistory.key(provider, playlistId) + ".txt")

    private fun keep(env: Env, w: WatchedPlaylist, tracks: List<Track>, now: Long) =
        SongFile.write(file(env, w.provider, w.playlistId), SongFile.Head(w.provider, w.playlistId, w.name, tracks.size, SongFile.sum(tracks)), tracks, now)

    private fun states(env: Env): List<Look> =
        runCatching { File(dir(env), STATE).takeIf { it.isFile }?.let { json.decodeFromString(ListSerializer(Look.serializer()), it.readText()) } }.getOrNull().orEmpty()

    private fun write(env: Env, l: Look) = state(env) { all -> all.filter { it.ref != l.ref } + l }

    private fun state(env: Env, f: (List<Look>) -> List<Look>) = synchronized(lock(env)) {
        val before = states(env)
        // Only of what is still watched, or is being added now.
        val next = f(before)
        if (next != before) runCatching { AtomicFiles.write(File(dir(env), STATE), json.encodeToString(ListSerializer(Look.serializer()), next)) }
        Unit
    }
}
