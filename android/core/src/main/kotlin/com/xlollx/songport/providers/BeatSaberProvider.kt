package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement

/**
 * Beat Saber, read only, from the public APIs of ScoreSaber (docs.scoresaber.com) and BeatLeader
 * (api.beatleader.xyz): a player's top and latest plays become playlists of song name and author.
 * Neither needs an account: the player is given by profile link or id (the Steam or Oculus id both
 * use). Only titles are read; no map, no audio and no .bplist is ever downloaded or made. The
 * map's author is the song's artist where the leaderboard has one; a custom map with no author
 * simply has none (the matcher then goes by title).
 */
class BeatSaberProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Beat Saber"
    override val brandColor = 0xFFE5254F
    override val noteName = "provider_note_beatsaber"
    override val category get() = ServiceCatalog.Category.GAMES
    override val alpha = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = false, hintName = "login_hint_beatsaber",
    )

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val id = playerId(user) ?: throw ProviderException(ctx.text("beatsaber_id_invalid"))
        // The name comes from ScoreSaber's profile; BeatLeader alone is enough if ScoreSaber does not know the player.
        val name = runCatching { parseJson(fetch("$scoreSaber/api/player/$id/basic"))["name"].str }.getOrNull()
            ?: runCatching { parseJson(fetch("$beatLeader/player/$id"))["name"].str }.getOrNull()
            ?: throw ProviderException(ctx.text("beatsaber_player_not_found", id))
        save(ctx, Tokens(accessToken = id, userId = id, userName = name))
    }

    private suspend fun fetch(url: String): String {
        val resp = pace.paced { Http.send("GET", url, mapOf("Accept" to "application/json"), maxRateLimitRetries = 8) }
        if (!resp.ok) throw ProviderException("$displayName API ${resp.code}: ${resp.body.take(120)}")
        return resp.body
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(SS_TOP, ctx.text("beatsaber_scoresaber_top"), ownedByMe = false),
        Playlist(SS_RECENT, ctx.text("beatsaber_scoresaber_recent"), ownedByMe = false),
        Playlist(BL_TOP, ctx.text("beatsaber_beatleader_top"), ownedByMe = false),
        Playlist(BL_RECENT, ctx.text("beatsaber_beatleader_recent"), ownedByMe = false),
    )

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val id = creds(ctx).userId
        val songs = ArrayList<Song>()
        for (page in 1..MAX_PAGES) {
            val (batch, total) = when (playlistId) {
                SS_TOP, SS_RECENT -> {
                    val j = parseJson(fetch("$scoreSaber/api/player/$id/scores?limit=$PAGE&sort=${if (playlistId == SS_TOP) "top" else "recent"}&page=$page"))
                    scoreSaberSongs(j) to j["metadata"]["total"].long
                }
                BL_TOP, BL_RECENT -> {
                    val sort = if (playlistId == BL_TOP) "sortBy=pp&order=desc" else "sortBy=date&order=desc"
                    val j = parseJson(fetch("$beatLeader/player/$id/scores?$sort&page=$page&count=$PAGE"))
                    beatLeaderSongs(j) to j["metadata"]["total"].long
                }
                else -> throw ProviderException("$displayName: unknown list $playlistId")
            }
            songs += batch
            if (batch.isEmpty() || page.toLong() * PAGE >= (total ?: 0)) break
        }
        return toTracks(songs)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = throw ProviderException("Beat Saber is read-only.")
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("Beat Saber is read-only.")
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("Beat Saber is read-only.")

    /** A song as a leaderboard names it, before its difficulties are merged. */
    class Song(val hash: String, val name: String, val sub: String, val author: String)

    companion object {
        const val SERVICE = "beatsaber"
        const val SS_TOP = "scoresaber_top"
        const val SS_RECENT = "scoresaber_recent"
        const val BL_TOP = "beatleader_top"
        const val BL_RECENT = "beatleader_recent"
        private const val PAGE = 50
        private const val MAX_PAGES = 10
        @Volatile internal var scoreSaber = "https://scoresaber.com"
        @Volatile internal var beatLeader = "https://api.beatleader.xyz"
        @Volatile internal var pace = Pacer(400)

        /** The id in what the user typed: a profile link of either site, or the id itself (digits only). */
        fun playerId(input: String): String? {
            val s = input.trim().trimEnd('/')
            if (s.isEmpty()) return null
            val last = s.substringAfterLast('/').substringBefore('?').substringBefore('#')
            return last.takeIf { it.length >= 5 && it.all(Char::isDigit) }
        }

        fun scoreSaberSongs(j: JsonElement): List<Song> = j["playerScores"].arr.mapNotNull { p ->
            val l = p["leaderboard"]
            val name = l["songName"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Song(l["songHash"].str.orEmpty().lowercase(), name, l["songSubName"].str.orEmpty(), l["songAuthorName"].str.orEmpty())
        }

        fun beatLeaderSongs(j: JsonElement): List<Song> = j["data"].arr.mapNotNull { p ->
            val s = p["leaderboard"]["song"]
            val name = s["name"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Song(s["hash"].str.orEmpty().lowercase(), name, s["subName"].str.orEmpty(), s["author"].str.orEmpty())
        }

        /** One track per song (a map is played on several difficulties), in order; a sub-name that names a featured artist stays with the title. */
        fun toTracks(songs: List<Song>): List<Track> {
            val seen = HashSet<String>()
            return songs.mapNotNull { s ->
                val title = GameTitles.title(if (s.sub.trim().let { it.startsWith("(") || it.startsWith("[") || it.startsWith("feat", true) || it.startsWith("ft.", true) }) "${s.name} ${s.sub.trim()}" else s.name)
                val key = s.hash.ifEmpty { "${title.lowercase()}|${s.author.lowercase()}" }
                if (!seen.add(key)) return@mapNotNull null
                Track(id = "bs:$key", title = title, artists = GameTitles.artists(s.author))
            }
        }
    }
}
