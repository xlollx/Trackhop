package com.xlollx.songport.providers

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import java.io.File
import java.io.InputStream

/**
 * A game that keeps its songs in a folder, one folder a song, as a read-only source: all of them are one
 * playlist ([allName]) and each folder of songs ([group]) is one more, so what a person plays can be synced
 * to a streaming service. Only the start of the files that describe a song is read; no chart, no audio.
 * The folder is the person's choice, kept in the settings ([folder]) and read through [Env.songsSource].
 */
abstract class SongsFolderProvider(override val slot: String) : MusicProvider {
    override val category get() = ServiceCatalog.Category.GAMES
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1

    /** A file that describes a song: [dir] is its folder relative to the songs folder ("Setlist/Artist - Song"), [file] its name, [text] its start. */
    class Entry(val dir: String, val file: String, val text: String)

    /** Where the songs are read from. */
    interface Source { fun songs(): List<Entry> }

    /** The playlist of every song. */
    abstract val allName: String
    /** The folder in [s] the songs are read from; blank = none. */
    abstract fun folder(s: Settings): String
    abstract fun withFolder(s: Settings, folder: String): Settings
    /** The texts of the account page: what to pick, and what is said when nothing can be read. */
    abstract val folderDesc: String
    abstract val folderMissing: String
    /** Whether the file called [name] describes a song. */
    abstract fun wanted(name: String): Boolean
    /** Which of the [folders] directly in the chosen one are looked into. */
    open fun inside(folders: List<String>): List<String> = folders
    protected abstract fun songs(entries: List<Entry>): List<Pair<Entry, Track>>
    /** The playlist besides [allName] a song belongs to, by its folder. */
    protected abstract fun group(e: Entry): String?
    /** More playlists the game itself keeps in its folder: id, name, songs. */
    protected open fun lists(entries: List<Entry>, songs: List<Pair<Entry, Track>>): List<Triple<String, String, List<Track>>> = emptyList()

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    /** Every playlist of the folder: id, name, songs. */
    private suspend fun read(ctx: Env): List<Triple<String, String, List<Track>>> {
        val src = ctx.songsSource(this) ?: throw ProviderException(ctx.text(folderMissing))
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val entries = src.songs()
            val all = songs(entries).distinctBy { it.second.id }
            val sets = all.groupBy { group(it.first) }.filterKeys { it != null }.toSortedMap(compareBy { it!!.lowercase() })
            listOf(Triple(ALL, allName, all.map { it.second })) + sets.map { (k, v) -> Triple("$SET$k", k!!, v.map { it.second }) } + lists(entries, all)
        }
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = read(ctx).map { (id, name, songs) -> Playlist(id, name, songs.size, ownedByMe = false) }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = read(ctx).firstOrNull { it.first == playlistId }?.third.orEmpty()

    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = throw ProviderException("$displayName is read-only.")
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("$displayName is read-only.")
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("$displayName is read-only.")

    /** The songs of a folder on disk (the server), however deep. */
    fun fromDir(root: File) = object : Source {
        override fun songs(): List<Entry> {
            val top = root.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }
            val skipped = top - inside(top).toSet()
            return root.walkTopDown().onEnter { !(it.parentFile == root && it.name in skipped) }
                .filter { it.isFile && wanted(it.name) }.sortedBy { it.path }
                .mapNotNull { f -> runCatching { Entry(f.parentFile.relativeTo(root).invariantSeparatorsPath.let { if (it == ".") "" else it }, f.name, f.inputStream().use(::start)) }.getOrNull() }
                .toList()
        }
    }

    companion object {
        const val ALL = "all"
        const val SET = "set:"
        /** What is read of a file: the notes of a song come after what describes it, and can be megabytes. */
        private const val START = 128 * 1024

        /** The start of a file as text: UTF-8, or the Windows encoding of the older ones. */
        fun start(from: InputStream): String {
            val buf = ByteArray(START)
            var n = 0
            while (n < START) { val r = from.read(buf, n, START - n); if (r < 0) break; n += r }
            // The cut may fall inside a letter.
            val s = String(buf, 0, n, Charsets.UTF_8).trimEnd('\uFFFD')
            return (if ('\uFFFD' in s) String(buf, 0, n, charset("windows-1252")) else s).removePrefix("\uFEFF")
        }
    }
}
