package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Beat Saber, read only, from the public APIs of ScoreSaber (docs.scoresaber.com) and BeatLeader
 * (api.beatleader.xyz): a player's top and latest plays become playlists of song name and author.
 * Neither needs an account: the player is given by profile link or id (the Steam or Oculus id both
 * use). Only titles are read; no map and no audio is ever downloaded. The map's author is the song's
 * artist where the leaderboard has one; a custom map with no author simply has none (the matcher
 * then goes by title).
 *
 * As a target, each song is looked for on BeatSaver (public API, no account): the best map by the
 * matcher's score (a ranked or curated one, then the best rated, when several score alike), and the
 * playlist is a `.bplist` file in the games folder, which PlaylistManager reads. Nothing is
 * downloaded; the playlist's maps are fetched in the game's own tools.
 */
class BeatSaberProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Beat Saber"
    override val brandColor = 0xFFE5254F
    override val noteName = "provider_note_beatsaber"
    override val category get() = ServiceCatalog.Category.GAMES
    override val beta = true
    override val canRenamePlaylists = false
    override val canDeletePlaylists = false
    /** A playlist here is a file Trackhop writes and remembers ([GameOutput]): a change made in the game is not seen. */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits = GameOutput.limits(playlistId)
    override val searchParallelism = 1
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = false, hintName = "login_hint_beatsaber",
    )

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        // A BeatLeader profile link usually ends in the player's alias (beatleader.com/u/nsgolova, #180):
        // BeatLeader's API takes it in place of the id and answers with the id.
        val id = playerId(user) ?: beatLeaderAlias(user)?.let { alias ->
            runCatching { parseJson(fetch("$beatLeader/player/${Http.enc(alias)}"))["id"].str }.getOrNull()?.let(::playerId)
                ?: throw ProviderException(ctx.text("beatsaber_player_not_found", alias))
        } ?: throw ProviderException(ctx.text("beatsaber_id_invalid"))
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
    ) + GameOutput.playlists(ctx, SERVICE)

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId.startsWith(GameOutput.PREFIX)) return GameOutput.tracks(ctx, SERVICE, playlistId)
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

    /** The maps BeatSaver offers for the song, the likeliest first (ranked or curated ones, then the best rated); the matcher picks among them. */
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val q = (track.artists.firstOrNull().orEmpty() + " " + track.title).trim()
        if (q.isEmpty()) return emptyList()
        val resp = pace.paced { Http.send("GET", "$beatSaver/search/text/0?q=${Http.enc(q)}&sortOrder=Relevance", mapOf("Accept" to "application/json"), maxRateLimitRetries = 8) }
        if (!resp.ok) throw ProviderException("BeatSaver API ${resp.code}: ${resp.body.take(120)}")
        return maps(parseJson(resp.body))
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        GameOutput.create(ctx, SERVICE, name) { listOf("$it.bplist") }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) =
        GameOutput.update(ctx, SERVICE, playlistId, ::files) { old -> old + tracks.filter { t -> old.none { it.id == t.id } } }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) =
        GameOutput.update(ctx, SERVICE, playlistId, ::files) { old -> old.filter { t -> tracks.none { it.id == t.id } } }

    private fun files(base: String, name: String, tracks: List<Track>) =
        listOf(GameOutput.OutFile("$base.bplist", "application/json", bplist(name, tracks).toByteArray()))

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
        @Volatile internal var beatSaver = "https://api.beatsaver.com"
        @Volatile internal var pace = Pacer(400)

        /**
         * The id in what the user typed: a profile link of either site (the part after /u/, whatever
         * follows it), or the id itself (digits only).
         */
        fun playerId(input: String): String? {
            val s = input.trim().trimEnd('/')
            if (s.isEmpty()) return null
            val part = PROFILE.find(s)?.groupValues?.get(1) ?: s.substringAfterLast('/').substringBefore('?').substringBefore('#')
            return part.takeIf { it.length >= 5 && it.all(Char::isDigit) }
        }

        /** The alias in a BeatLeader profile link (beatleader.com/u/nsgolova), where there is no id. */
        fun beatLeaderAlias(input: String): String? {
            val s = input.trim()
            if (!s.contains("beatleader.", ignoreCase = true)) return null
            return PROFILE.find(s)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() && !it.all(Char::isDigit) && ALIAS.matches(it) }
        }

        private val PROFILE = Regex("""/u/([^/?#\s]+)""")
        private val ALIAS = Regex("""[A-Za-z0-9_.-]{1,64}""")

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

        /**
         * BeatSaver's maps as tracks, ranked or curated ones first, then by rating (a stable order: the
         * matcher keeps the first of equal scores). Id "bs:<hash>" as the leaderboards' songs have; the
         * map's key is in [Track.uri]. The newest published version of a map is the one named.
         */
        fun maps(j: JsonElement): List<Track> = j["docs"].arr.mapNotNull { d ->
            val v = d["versions"].arr.filter { it["state"].str == "Published" }.maxByOrNull { it["createdAt"].str.orEmpty() } ?: return@mapNotNull null
            val hash = v["hash"].str?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val m = d["metadata"]
            val name = m["songName"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val top = if (d["ranked"].bool == true || !d["curator"].isNullish) 0 else 1
            Triple(top, (d["stats"]["score"] as? JsonPrimitive)?.doubleOrNull ?: 0.0, Track(id = "bs:$hash", title = fullTitle(name, m["songSubName"].str.orEmpty()), artists = GameTitles.artists(m["songAuthorName"].str), uri = v["key"].str ?: d["id"].str))
        }.sortedWith(compareBy<Triple<Int, Double, Track>> { it.first }.thenByDescending { it.second }).map { it.third }

        /** The `.bplist` PlaylistManager reads: the hash (upper case, as BeatSaver's own playlists), the map's key (left out for a song matched on an earlier run: the hash is what counts) and the song's name. */
        fun bplist(name: String, tracks: List<Track>): String = buildJsonObject {
            put("playlistTitle", name)
            put("playlistAuthor", "Trackhop")
            put("songs", buildJsonArray {
                tracks.forEach { t -> add(buildJsonObject { put("hash", t.id.removePrefix("bs:").uppercase()); t.uri?.takeIf { it.isNotEmpty() }?.let { put("key", it) }; put("songName", t.title) }) }
            })
        }.toString()

        /** A sub-name that names a featured artist stays with the title. */
        private fun fullTitle(name: String, sub: String) =
            GameTitles.title(if (sub.trim().let { it.startsWith("(") || it.startsWith("[") || it.startsWith("feat", true) || it.startsWith("ft.", true) }) "$name ${sub.trim()}" else name)

        /** One track per song (a map is played on several difficulties), in order; a sub-name that names a featured artist stays with the title. */
        fun toTracks(songs: List<Song>): List<Track> {
            val seen = HashSet<String>()
            return songs.mapNotNull { s ->
                val title = fullTitle(s.name, s.sub)
                val key = s.hash.ifEmpty { "${title.lowercase()}|${s.author.lowercase()}" }
                if (!seen.add(key)) return@mapNotNull null
                Track(id = "bs:$key", title = title, artists = GameTitles.artists(s.author))
            }
        }
    }
}
