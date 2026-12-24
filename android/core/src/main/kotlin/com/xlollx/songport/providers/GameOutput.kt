package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.CsvCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What a game connector keeps when it is a target (osu!, Beat Saber): a playlist is a name and the
 * songs chosen for it, remembered here (so a next sync adds only the new ones), and files written to
 * the games folder ([Env.gamesSink]) each time it changes. A file the app did not make is never
 * overwritten: a name already taken there gets "(2)".
 */
internal object GameOutput {
    const val PREFIX = "out:"
    private val json = Json { ignoreUnknownKeys = true }

    /** A list of its own ([PREFIX], or one still to be made) is written and never read back from the game; any other is only read. */
    fun limits(playlistId: String?): PlaylistLimits =
        if (playlistId == null || playlistId.startsWith(PREFIX)) PlaylistLimits(readBack = Why.CHANGES_NOT_READ_BACK) else PlaylistLimits(write = Why.LIST_NOT_WRITABLE)

    @Serializable class Saved(val name: String, val tracks: List<Track>)

    /** A file for the folder. */
    class OutFile(val name: String, val mime: String, val bytes: ByteArray)

    /** Kodi's playlists go to the folder of its own setting; the games to the games folder. */
    private fun sinkOf(ctx: Env, service: String) =
        if (service == "kodi") ctx.kodiSink() ?: throw ProviderException(ctx.text("kodi_folder_missing"))
        else ctx.gamesSink() ?: throw ProviderException(ctx.text("games_folder_missing"))

    private fun kv(ctx: Env, service: String) = ctx.keyValues("games_$service")
    private fun ids(ctx: Env, service: String): List<String> =
        kv(ctx, service)["list"]?.let { runCatching { json.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull() }.orEmpty()
    private fun saved(ctx: Env, service: String, id: String): Saved? =
        kv(ctx, service)["p:$id"]?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() }

    fun playlists(ctx: Env, service: String): List<Playlist> =
        ids(ctx, service).mapNotNull { id -> saved(ctx, service, id)?.let { Playlist(id, it.name, it.tracks.size) } }

    fun tracks(ctx: Env, service: String, id: String): List<Track> = saved(ctx, service, id)?.tracks.orEmpty()

    fun name(ctx: Env, service: String, id: String): String? = saved(ctx, service, id)?.name

    /** A new, empty playlist; fails up front when no folder is chosen, instead of after the searching. */
    fun create(ctx: Env, service: String, name: String, taken: (String) -> List<String>): Playlist {
        val sink = sinkOf(ctx, service)
        val there = sink.names()
        val known = ids(ctx, service)
        val base = CsvCodec.safeName(name)
        var candidate = base
        var n = 2
        // Free in our own list and in the folder, under every name the files would take.
        while (PREFIX + candidate in known || taken(candidate).any { it in there }) { candidate = "$base ($n)"; n++ }
        val id = PREFIX + candidate
        kv(ctx, service)["list"] = json.encodeToString(ListSerializer(String.serializer()), known + id)
        kv(ctx, service)["p:$id"] = json.encodeToString(Saved.serializer(), Saved(name.ifBlank { candidate }, emptyList()))
        return Playlist(id, name.ifBlank { candidate }, 0)
    }

    /** [tracks] as the playlist's songs (added to, or with the removed ones taken out), then the files again. */
    fun update(ctx: Env, service: String, id: String, files: (base: String, name: String, tracks: List<Track>) -> List<OutFile>, change: (List<Track>) -> List<Track>) {
        val old = saved(ctx, service, id) ?: throw ProviderException("$service: unknown playlist $id")
        val sink = sinkOf(ctx, service)
        val now = Saved(old.name, change(old.tracks))
        sink.names()
        files(id.removePrefix(PREFIX), now.name, now.tracks).forEach { sink.write(it.name, it.mime, it.bytes) }
        kv(ctx, service)["p:$id"] = json.encodeToString(Saved.serializer(), now)
    }
}
