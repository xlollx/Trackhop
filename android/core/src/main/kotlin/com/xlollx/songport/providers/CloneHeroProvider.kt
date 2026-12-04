package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import java.io.File

/**
 * Clone Hero and YARG as a read-only source: the songs folder (each song a folder with a `song.ini`)
 * becomes the playlist "Clone Hero songs", and one more per folder of the first level (a setlist),
 * so the songs a person plays can be synced to a streaming service. Only name, artist, album and
 * length are read from the `song.ini`; no chart and no audio is touched. The folder is the settings'
 * [com.xlollx.songport.data.Settings.cloneHeroFolder], read through [Env.songsSource].
 */
class CloneHeroProvider(override val slot: String = "") : MusicProvider {
    override val serviceId = SERVICE
    override val displayName = "Clone Hero / YARG"
    override val brandColor = 0xFFE8A317
    override val noteName = "provider_note_clonehero"
    override val category get() = ServiceCatalog.Category.GAMES
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1

    /** A song.ini found in the songs folder: [dir] is the song's folder relative to it ("Setlist/Artist - Song"). */
    class Entry(val dir: String, val ini: String)

    /** Where the songs are read from. */
    interface Source { fun songs(): List<Entry> }

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    private suspend fun read(ctx: Env): List<Pair<Entry, Track>> {
        val src = ctx.songsSource() ?: throw ProviderException(ctx.text("clonehero_folder_missing"))
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            src.songs().mapNotNull { e -> parse(e)?.let { e to it } }.distinctBy { it.second.id }
        }
    }

    private fun setlist(e: Entry) = e.dir.substringBefore('/', "").takeIf { e.dir.contains('/') }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val all = read(ctx)
        val sets = all.groupBy { setlist(it.first) }.filterKeys { it != null }.toSortedMap(compareBy { it!!.lowercase() })
        return listOf(Playlist(ALL, NAME, all.size, ownedByMe = false)) +
            sets.map { (k, v) -> Playlist("$SET$k", k!!, v.size, ownedByMe = false) }
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val all = read(ctx)
        return if (playlistId == ALL) all.map { it.second }
        else all.filter { setlist(it.first) == playlistId.removePrefix(SET) }.map { it.second }
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = throw ProviderException("Clone Hero is read-only.")
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("Clone Hero is read-only.")
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("Clone Hero is read-only.")

    companion object {
        const val SERVICE = "clonehero"
        const val NAME = "Clone Hero songs"
        const val ALL = "all"
        const val SET = "set:"

        private val tags = Regex("<[^>]*>")

        /** The song a `song.ini` describes; null without a name. Section name and key case do not matter; rich-text tags are dropped. */
        fun parse(e: Entry): Track? {
            val kv = HashMap<String, String>()
            var inSong = true
            for (raw in e.ini.removePrefix("﻿").lineSequence()) {
                val line = raw.trim()
                if (line.startsWith("[")) { inSong = line.equals("[song]", ignoreCase = true); continue }
                if (!inSong) continue
                val i = line.indexOf('=')
                if (i <= 0) continue
                kv.putIfAbsent(line.substring(0, i).trim().lowercase(), line.substring(i + 1).trim())
            }
            fun v(k: String) = kv[k]?.replace(tags, "")?.trim().orEmpty()
            val title = v("name").ifEmpty { return null }
            val artist = v("artist")
            return Track(
                id = "ch:${e.dir}", title = title, artists = listOfNotNull(artist.takeIf { it.isNotEmpty() }),
                album = v("album"), durationMs = kv["song_length"]?.trim()?.toLongOrNull()?.coerceAtLeast(0) ?: 0,
            )
        }

        /** The songs of a folder on disk (the server): every `song.ini` below it, however deep. */
        fun fromDir(root: File) = object : Source {
            override fun songs(): List<Entry> = root.walkTopDown().filter { it.isFile && it.name.equals("song.ini", true) }
                .sortedBy { it.path }
                .mapNotNull { f -> runCatching { Entry(f.parentFile.relativeTo(root).invariantSeparatorsPath.let { if (it == ".") "" else it }, f.readText()) }.getOrNull() }
                .toList()
        }
    }
}
