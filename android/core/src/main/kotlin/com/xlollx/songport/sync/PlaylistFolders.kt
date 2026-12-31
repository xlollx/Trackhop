package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Where the copy of a playlist that sits in a folder goes: where every copy did before, in folders of the same names, or with their names before its own. */
@Serializable
enum class FolderPlacing { NONE, FOLDER, PREFIX;
    companion object { fun of(word: String?): FolderPlacing? = entries.firstOrNull { it.name.equals(word, ignoreCase = true) } }
}

/** The folders playlists sit in, for the pages where playlists are chosen. */
object PlaylistFolders {
    private const val BETWEEN = " / "

    /** "Rock / 90s", as it is shown and as [FolderPlacing.PREFIX] writes it before the playlist's own name. */
    fun path(folders: List<PlaylistFolder>): String = folders.joinToString(BETWEEN) { it.name }

    /** [lists] of [p], each with the folders it is in. What cannot be read leaves them as they are: a page never fails for its folders. */
    suspend fun inFolders(env: Env, p: MusicProvider, lists: List<Playlist>): List<Playlist> {
        if (!p.readsFolders || lists.none { !MusicProvider.isLibrary(it.id) }) return lists
        val of = try {
            p.playlistFolders(env)?.of
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log(p.id, "the folders of the playlists could not be read: ${e.javaClass.simpleName}")
            null
        }
        return if (of.isNullOrEmpty()) lists else lists.map { l -> of[l.id]?.let { l.copy(folders = it) } ?: l }
    }

    /** One folder with everything in it, the folders inside too ([path] is its own, the outermost first). */
    data class Group(val path: List<PlaylistFolder>, val playlists: List<Playlist>) {
        val id: String get() = path.last().id
        val name: String get() = path(path)
        /** Its name as a heading in the list: under the heading of the folder it is in ([under]) its own is enough. */
        fun heading(under: Boolean): String = if (under) path.last().name else name
        /** Whether some of them are in a folder inside this one. */
        val nested: Boolean get() = playlists.any { it.folders.size > path.size }
    }

    /** Every folder of [lists], in their order, a folder before the ones inside it. */
    fun groups(lists: List<Playlist>): List<Group> {
        val paths = LinkedHashMap<String, List<PlaylistFolder>>()
        lists.forEach { l -> l.folders.indices.forEach { i -> paths.putIfAbsent(l.folders[i].id, l.folders.take(i + 1)) } }
        return paths.map { (id, path) -> Group(path, lists.filter { l -> l.folders.any { it.id == id } }) }
            .sortedWith { a, b -> order(a, b, paths.keys.toList()) }
    }

    /** By where the outermost folder comes first in the list, then level by level: the ones inside right after their own. */
    private fun order(a: Group, b: Group, ids: List<String>): Int {
        for (i in 0 until minOf(a.path.size, b.path.size)) if (a.path[i].id != b.path[i].id) return ids.indexOf(a.path[i].id).compareTo(ids.indexOf(b.path[i].id))
        return a.path.size.compareTo(b.path.size)
    }

    /** [lists] as a page shows them: the ones in no folder first, then folder after folder ([Group.path]), each with what is right inside it. */
    fun shelves(lists: List<Playlist>): List<Pair<Group?, List<Playlist>>> =
        listOf<Pair<Group?, List<Playlist>>>(null to lists.filter { it.folders.isEmpty() }).filter { it.second.isNotEmpty() } +
            groups(lists).map { g -> g to g.playlists.filter { it.folders.size == g.path.size } }

    /** The target, still to be made, of a copy of [playlist] on [to]. */
    fun target(to: MusicProvider, playlist: Playlist, placing: FolderPlacing): PlaylistRef = when {
        playlist.folders.isEmpty() || placing == FolderPlacing.NONE -> PlaylistRef(to.id, playlistName = playlist.name)
        placing == FolderPlacing.PREFIX -> PlaylistRef(to.id, playlistName = path(playlist.folders) + BETWEEN + playlist.name)
        to.makesFolders -> PlaylistRef(to.id, playlistName = playlist.name, folders = playlist.folders.map { it.name })
        else -> PlaylistRef(to.id, playlistName = playlist.name)
    }
}

/**
 * What one look at the services reads once and everybody in it shares: the account's playlists, and their folders,
 * each fresh. A read that fails is not kept: the next one to ask tries again.
 */
class LibraryReads(private val env: Env) {
    private val lists = HashMap<String, List<Playlist>>()
    private val folders = HashMap<String, MusicProvider.FolderMap?>()
    private val profiles = HashMap<Pair<String, String>, PublicProfile>()

    suspend fun playlists(p: MusicProvider): List<Playlist> = lists[p.id] ?: withContext(MusicProvider.FreshRead) { p.playlists(env) }.also { lists[p.id] = it }

    suspend fun profile(p: MusicProvider, id: String): PublicProfile =
        profiles[p.id to id] ?: withContext(MusicProvider.FreshRead) { p.publicProfile(env, id) }.onShelf().also { profiles[p.id to id] = it; profiles[p.id to it.id] = it }

    /** Null where the connector has no way to say. */
    suspend fun folders(p: MusicProvider): MusicProvider.FolderMap? =
        if (p.id in folders) folders[p.id] else withContext(MusicProvider.FreshRead) { p.playlistFolders(env) }.also { folders[p.id] = it }
}
