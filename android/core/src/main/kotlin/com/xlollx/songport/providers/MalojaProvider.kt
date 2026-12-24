package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Maloja (https://github.com/krateng/maloja): a personal scrobble server, read through its native API
 * (API.md, `/apis/mlj_1`). The scrobbles and the most played tracks are sources: the latest 200
 * scrobbles ([MusicProvider.RECENT_ID]) and the charts of all time and of the month. An address (with a
 * second one for away from home, like the other personal servers) and, if you have one, an API key:
 * Maloja reads without it, and the key is only checked (`/test?key=`) so a wrong one says so at once.
 *
 * Maloja also takes scrobbles over the ListenBrainz and Audioscrobbler APIs (the address followed by
 * /apis/listenbrainz, /apis/audioscrobbler), with any of its API keys as the token or the password;
 * writing to it is not offered here yet: a source only.
 */
class MalojaProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Maloja"
    override val brandColor = 0xFF6F42C1
    override val noteName = "provider_note_maloja"
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsRecent = true
    override val loginForm = LoginForm(
        needsUrl = true, needsUser = false, needsSecret = true, secretLabelName = "login_apikey_maloja",
        hintName = "login_hint_maloja", secretOptional = true,
    )
    /** Maloja is read without a password: one that asks for it sits behind a proxy. */
    override val offersExtraHeaders: Boolean get() = true
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.UNSUPPORTED

    /** The server's address as given ("http://host:42010/", or its /apis/... or /api_explorer page): the server's root. */
    private fun root(url: String): String = normalizeUrl(url).substringBefore("/apis").substringBefore("/api_explorer").trimEnd('/')

    private suspend fun api(ctx: Env, base: String, path: String, params: Map<String, String> = emptyMap()): JsonElement {
        val q = if (params.isEmpty()) "" else "?" + Http.query(params)
        val resp = Http.send("GET", "$base/apis/mlj_1/$path$q", mapOf("Accept" to "application/json"), retryServerErrors = true)
        checkProxy(ctx, resp)
        if (resp.code == 401) throw ProviderException(ctx.text("error_proxy_refused", displayName), code = 401)
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        if (resp.code == 403) throw ProviderException(ctx.text("maloja_bad_key"), code = 403)
        if (!resp.ok || j == null) throw ProviderException("$displayName: HTTP ${resp.code}")
        (j["error"] as? JsonObject)?.let { e -> throw ProviderException("$displayName: ${e["desc"].str ?: j["desc"].str ?: "error"}") }
        return j
    }

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = root(url)
        val key = secret.trim()
        // Maloja answers /test with {"status":"ok"}; with a key, 403 when it is not one of its keys.
        val j = try {
            api(ctx, base, "test", if (key.isEmpty()) emptyMap() else mapOf("key" to key))
        } catch (e: ProviderException) {
            if (e.code == 401 || e.code == 403) throw e
            throw ProviderException(ctx.text("error_maloja_not_found"), e)
        }
        if (j["status"].str != "ok") throw ProviderException(ctx.text("error_maloja_not_found"))
        save(ctx, Tokens(accessToken = "", extra = buildMap { put("url", base); if (key.isNotEmpty()) put("key", key) }))
    }

    override fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> =
        if (asTarget) emptyList() else listOf(Playlist(MusicProvider.RECENT_ID, ctx.text("recently_played"), description = ctx.text("maloja_recent_desc")))

    /** The charts: what was played most, all time and this month. */
    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(TOP_ALL_ID, ctx.text("maloja_top_all"), ownedByMe = false, description = ctx.text("maloja_top_all_desc")),
        Playlist(TOP_MONTH_ID, ctx.text("maloja_top_month"), ownedByMe = false, description = ctx.text("maloja_top_month_desc")),
    )

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    /** A source only: nothing to search for. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val base = creds(ctx).extra["url"].orEmpty()
        return when (playlistId) {
            MusicProvider.RECENT_ID -> {
                val j = api(ctx, base, "scrobbles", mapOf("perpage" to "200", "page" to "0"))
                parseScrobbles(j)
            }
            TOP_ALL_ID -> parseCharts(api(ctx, base, "charts/tracks"))
            TOP_MONTH_ID -> parseCharts(api(ctx, base, "charts/tracks", mapOf("in" to "thismonth")))
            else -> emptyList()
        }
    }

    companion object {
        const val SERVICE = "maloja"
        /** The most played tracks of all time (charts/tracks). */
        const val TOP_ALL_ID = "maloja:top:all"
        /** The most played tracks of the month (charts/tracks?in=thismonth). */
        const val TOP_MONTH_ID = "maloja:top:month"
        /** The charts keep their first 100. */
        private const val TOP = 100

        /** A track as Maloja names it: its artists and title, the album (an object with albumtitle, or a name in older servers) and length in seconds. */
        internal fun track(t: JsonElement?, at: Long = 0): Track? {
            val title = t["title"].str?.takeIf { it.isNotBlank() } ?: return null
            val artists = t["artists"].arr.mapNotNull { it.str?.takeIf { n -> n.isNotBlank() } }
            val album = t["album"]
            return Track(
                id = "$title|${artists.joinToString(",")}", title = title, artists = artists,
                album = album["albumtitle"].str ?: album.str.orEmpty(),
                durationMs = (t["length"].long ?: 0) * 1000, addedAt = at,
            )
        }

        /** /scrobbles: the plays, newest first, each once ([Track.addedAt] is the latest play). */
        fun parseScrobbles(j: JsonElement): List<Track> =
            j["list"].arr.mapNotNull { s -> track(s["track"], (s["time"].long ?: 0) * 1000) }.distinctBy { it.id }

        /** /charts/tracks: the most played first. */
        fun parseCharts(j: JsonElement): List<Track> =
            j["list"].arr.mapNotNull { track(it["track"]) }.distinctBy { it.id }.take(TOP)
    }
}
