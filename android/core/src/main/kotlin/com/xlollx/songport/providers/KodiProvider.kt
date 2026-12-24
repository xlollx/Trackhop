package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.long
import com.xlollx.songport.net.obj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.Matcher
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/**
 * Kodi (https://kodi.tv): the media centre. Its official JSON-RPC API
 * (https://kodi.wiki/view/JSON-RPC_API) is spoken over HTTP: POST /jsonrpc, with the web server
 * ("Allow remote control via HTTP") on and, if the user set them, HTTP Basic credentials.
 *
 * Read: the saved music playlists (`Files.GetDirectory` on `special://musicplaylists/`: the .m3u,
 * .m3u8, .pls and smart .xsp files, each read by listing it as a directory), and the songs of the
 * library rated [LIKED_FROM] or more (`userrating`, 0 to 10) as the liked songs.
 *
 * Write: the liked songs are `AudioLibrary.SetSongDetails` (`userrating` 10 to like, 0 to take
 * back). Kodi's JSON-RPC has no method that writes or changes a saved playlist file (`Playlist.*`
 * acts on the running playlists only), so a playlist made here is an .m3u file of the songs' paths
 * ([GameOutput]) written to the folder the user shares with this device: Kodi's playlists/music
 * folder, which Kodi lists at once. A playlist Kodi already had is read, never rewritten.
 */
class KodiProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Kodi"
    override val brandColor = 0xFF1F9FD4
    override val noteName = "provider_note_kodi"
    override val beta = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val loginForm = LoginForm(
        needsUrl = true, needsUser = true, needsSecret = true, hintName = "login_hint_kodi",
        secretOptional = true, userOptional = true,
    )
    // Kodi's song model has no lyrics field a client can write.
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.UNSUPPORTED
    // A playlist is a file Trackhop wrote, named after the playlist.
    override val canRenamePlaylists: Boolean get() = false
    override val canDeletePlaylists: Boolean get() = false
    /** Its own playlists are only read; those Trackhop makes are files it remembers ([GameOutput]). The ratings (Liked songs) are Kodi's own, both ways. */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits =
        if (playlistId == MusicProvider.LIKED_ID) PlaylistLimits.NONE else GameOutput.limits(playlistId)

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val t = Tokens(accessToken = secret, userName = user.trim(), extra = mapOf("url" to address(url)))
        val version = try {
            rpc(ctx, t, "JSONRPC.Version", read = true).obj?.get("version")
        } catch (e: ProviderException) {
            if (e.message == ctx.text("error_kodi_password")) throw e
            null
        } catch (e: Exception) { null }
        if (version == null) throw ProviderException(ctx.text("error_kodi_not_found"))
        save(ctx, t)
    }

    /** What the user typed as an address: scheme (http by default, Kodi's web server has no TLS of its own), without /jsonrpc. */
    private fun address(url: String): String {
        val u = url.trim().trimEnd('/')
        return (if (u.startsWith("http://") || u.startsWith("https://")) u else "http://$u").removeSuffix("/jsonrpc")
    }

    private suspend fun rpc(ctx: Env, t: Tokens, method: String, params: JsonObject? = null, read: Boolean = false): JsonElement? {
        val body = JsonObject(buildMap {
            put("jsonrpc", JsonPrimitive("2.0")); put("id", JsonPrimitive(1)); put("method", JsonPrimitive(method))
            params?.let { put("params", it) }
        })
        val headers = buildMap {
            put("Accept", "application/json")
            if (t.userName.isNotBlank()) {
                put("Authorization", "Basic " + Base64.getEncoder().encodeToString("${t.userName}:${t.accessToken}".toByteArray(Charsets.UTF_8)))
            }
        }
        val resp = Http.send("POST", "${t.extra["url"]}/jsonrpc", headers, Http.jsonBody(body.toString()), retryServerErrors = read)
        if (resp.code == 401) throw ProviderException(ctx.text("error_kodi_password"))
        if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}")
        val j = runCatching { parseJson(resp.body) }.getOrNull() ?: throw ProviderException("$displayName: unexpected response")
        j["error"].obj?.let { e -> throw ProviderException("$displayName: ${e["message"].str ?: "error ${e["code"].int}"}") }
        return j["result"]
    }

    private suspend fun read(ctx: Env, method: String, params: JsonObject? = null) = rpc(ctx, creds(ctx), method, params, read = true)
    private suspend fun write(ctx: Env, method: String, params: JsonObject? = null) = rpc(ctx, creds(ctx), method, params)

    private fun props(vararg extra: String) = JsonArray((SONG_PROPS + extra).map { JsonPrimitive(it) })

    /** A song of the library (`songid`) or an item of a playlist listing (`id` when Kodi knows it, `file` always). */
    private fun toTrack(s: JsonElement?, index: Int? = null): Track? {
        val file = s["file"].str?.takeIf { it.isNotBlank() }
        val libraryId = (s["songid"].long ?: s["id"].long)?.takeIf { it > 0 && (s["type"].str ?: "song") == "song" }
        val id = libraryId?.toString() ?: file ?: return null
        val title = s["title"].str?.takeIf { it.isNotBlank() } ?: s["label"].str.orEmpty()
        return Track(
            id = id,
            title = title,
            artists = (s["artist"].arr.mapNotNull { it.str?.takeIf { n -> n.isNotBlank() } }).ifEmpty { listOfNotNull(s["artist"].str?.takeIf { n -> n.isNotBlank() }) },
            album = s["album"].str.orEmpty(),
            // Seconds.
            durationMs = (s["duration"].long ?: 0) * 1000,
            uri = file,
            itemId = index?.toString(),
            year = s["year"].int ?: 0,
        )
    }

    private suspend fun songs(ctx: Env, filter: JsonObject?, max: Int = Int.MAX_VALUE): List<Track> {
        val out = ArrayList<Track>()
        var start = 0
        while (out.size < max) {
            val end = minOf(start + PAGE, start + (max - out.size))
            val r = read(ctx, "AudioLibrary.GetSongs", JsonObject(buildMap {
                put("properties", props()); put("limits", jsonObj("start" to start, "end" to end))
                filter?.let { put("filter", it) }
            }))
            val page = r["songs"].arr
            out += page.mapNotNull { toTrack(it) }
            val total = r["limits"]["total"].int ?: (start + page.size)
            start += page.size
            if (page.isEmpty() || start >= total) break
        }
        return out
    }

    private fun rule(field: String, operator: String, value: String) = jsonObj("field" to field, "operator" to operator, "value" to value)

    /** The saved playlist files Kodi lists, by file. */
    private suspend fun listed(ctx: Env): List<Playlist> =
        read(ctx, "Files.GetDirectory", jsonObj("directory" to DIR, "media" to "music"))["files"].arr.mapNotNull { f ->
            val file = f["file"].str ?: return@mapNotNull null
            if (f["filetype"].str == "directory" || PLAYLIST_EXT.none { file.lowercase().endsWith(it) }) return@mapNotNull null
            val stem = file.substringAfterLast('/').substringBeforeLast('.')
            Playlist(file, f["label"].str?.takeIf { it.isNotBlank() } ?: stem, ownedByMe = false)
        }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val made = GameOutput.playlists(ctx, SERVICE)
        // A playlist made here is in Kodi's folder too, once the file is there: listed once.
        val madeFiles = made.map { it.id.removePrefix(GameOutput.PREFIX).lowercase() }.toSet()
        val kodis = runCatching { listed(ctx) }.getOrElse { if (made.isEmpty()) throw it else emptyList() }
            .filter { it.id.substringAfterLast('/').substringBeforeLast('.').lowercase() !in madeFiles }
        return kodis + made
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) return songs(ctx, rule("userrating", "greaterthan", (LIKED_FROM - 1).toString()))
        if (playlistId.startsWith(GameOutput.PREFIX)) return GameOutput.tracks(ctx, SERVICE, playlistId)
        val items = ArrayList<JsonElement>()
        var start = 0
        while (true) {
            val r = read(ctx, "Files.GetDirectory", JsonObject(mapOf(
                "directory" to JsonPrimitive(playlistId), "media" to JsonPrimitive("music"), "properties" to props(),
                "limits" to jsonObj("start" to start, "end" to start + PAGE),
            )))
            val page = r["files"].arr
            items += page
            val total = r["limits"]["total"].int ?: (start + page.size)
            start += page.size
            if (page.isEmpty() || start >= total) break
        }
        return items.filter { it["filetype"].str != "directory" }.mapIndexedNotNull { i, s -> toTrack(s, i) }
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        // Albums and artists are not something a Kodi playlist holds.
        if (track.kind.isNotEmpty()) return emptyList()
        suspend fun find(title: String, artist: String? = null): List<Track> {
            val rules = listOfNotNull(rule("title", "contains", title), artist?.let { rule("artist", "contains", it) })
            val filter = if (rules.size == 1) rules[0] else jsonObj("and" to JsonArray(rules))
            return songs(ctx, filter, max = 25).distinctBy { it.id }
        }
        val plain = Matcher.plainTitle(track.title)
        val artist = track.artists.firstOrNull()?.takeIf { it.isNotBlank() }
        val withArtist = artist?.let { find(plain, it) }.orEmpty()
        val found = Matcher.searchByTitles(track, listOf(plain) + Matcher.titleTerms(track.title), withArtist) { find(it) }
        return Matcher.byArtist(track, found).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(5)
    }

    /** One read: the artists whose name holds its plainest word (`AudioLibrary.GetSongs`, artist contains), the wanted one kept here. */
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> {
        val word = Matcher.plainWord(names.firstOrNull() ?: return emptyList()) ?: return emptyList()
        return songs(ctx, rule("artist", "contains", word), max = ARTIST_SONGS).filter { Matcher.isBy(names, it) }.distinctBy { it.id }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val taken = playlists(ctx).any { it.name.trim().equals(name.trim(), ignoreCase = true) }
        if (taken) throw ProviderException(ctx.text("error_server_name_taken", name))
        return GameOutput.create(ctx, SERVICE, name) { listOf("$it.m3u", "$it.m3u8", "$it.xsp", "$it.pls") }
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) { rate(ctx, tracks, LIKED_RATING); return }
        notKodis(ctx, playlistId)
        GameOutput.update(ctx, SERVICE, playlistId, ::files) { old -> old + tracks.filter { t -> t.uri != null && old.none { it.id == t.id } } }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) { rate(ctx, tracks, 0); return }
        notKodis(ctx, playlistId)
        GameOutput.update(ctx, SERVICE, playlistId, ::files) { old -> old.filter { t -> tracks.none { it.id == t.id } } }
    }

    /** `userrating`: Kodi rates a song from 0 (none) to 10; only a library song (a numeric id) can be rated. */
    private suspend fun rate(ctx: Env, tracks: List<Track>, rating: Int) {
        tracks.mapNotNull { it.id.toIntOrNull() }.distinct().forEach { id ->
            write(ctx, "AudioLibrary.SetSongDetails", jsonObj("songid" to id, "userrating" to rating))
        }
    }

    private fun notKodis(ctx: Env, playlistId: String) {
        if (!playlistId.startsWith(GameOutput.PREFIX)) throw ProviderException(ctx.text("error_kodi_playlist_read_only"))
    }

    private fun files(base: String, name: String, tracks: List<Track>) =
        listOf(GameOutput.OutFile("${CsvCodec.safeName(base)}.m3u", "audio/x-mpegurl", m3u(tracks).toByteArray()))

    companion object {
        const val SERVICE = "kodi"
        /** Where Kodi keeps the saved music playlists. */
        const val DIR = "special://musicplaylists/"
        /** A song rated this much or more (of 10) is a liked one; liking sets [LIKED_RATING]. */
        const val LIKED_FROM = 8
        const val LIKED_RATING = 10
        private const val PAGE = 500
        /** An artist's songs looked through at most. */
        private const val ARTIST_SONGS = 2000
        private val PLAYLIST_EXT = listOf(".m3u", ".m3u8", ".pls", ".xsp")
        private val SONG_PROPS = listOf("title", "artist", "album", "duration", "file", "year", "userrating")

        /** The songs as an extended .m3u: each song's file path as Kodi has it, with its length, artist and title. */
        fun m3u(tracks: List<Track>): String = buildString {
            append("#EXTM3U\n")
            tracks.forEach { t ->
                val path = t.uri ?: return@forEach
                append("#EXTINF:").append(if (t.durationMs > 0) t.durationMs / 1000 else -1).append(',')
                if (t.artists.isNotEmpty()) append(t.artists.joinToString(", ")).append(" - ")
                append(t.title).append('\n').append(path).append('\n')
            }
        }
    }
}
