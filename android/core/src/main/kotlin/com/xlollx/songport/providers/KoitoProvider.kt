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
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.MusicBrainz
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Koito (https://github.com/gabehf/Koito, docs at koito.io): a personal scrobble server, read through the API its own
 * page uses (`/apis/web/v1`): the latest 200 listens ([MusicProvider.RECENT_ID]) and the most played songs, of all time
 * and of the last month. It answers without a key unless it was set to ask for a sign-in (KOITO_LOGIN_GATE); then an API
 * key goes with every request (`Authorization: Token …`). A key given is checked at once with the ListenBrainz way in
 * (`/apis/listenbrainz/1/validate-token`), so a wrong one says so. A source only.
 *
 * Koito answers an address it does not have with its own page and 200: what is no JSON is "not a Koito", or an older one.
 */
class KoitoProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Koito"
    override val brandColor = 0xFFB5651D
    override val noteName = "provider_note_koito"
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsRecent = true
    override val loginForm = LoginForm(
        needsUrl = true, needsUser = false, needsSecret = true, secretLabelName = "login_apikey_maloja",
        hintName = "login_hint_koito", secretOptional = true,
    )
    override val offersExtraHeaders: Boolean get() = true
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.UNSUPPORTED

    /** The server's address as given ("http://host:4110/", or its /apis/... address): the server's root. */
    private fun root(url: String): String = normalizeUrl(url).substringBefore("/apis").trimEnd('/')

    /** The answer, or null where this Koito has no such address. */
    private suspend fun ask(ctx: Env, base: String, path: String, key: String, params: Map<String, String> = emptyMap()): JsonElement? {
        val q = if (params.isEmpty()) "" else "?" + Http.query(params)
        val headers = mapOf("Accept" to "application/json") + if (key.isEmpty()) emptyMap() else mapOf("Authorization" to "Token $key")
        val resp = Http.send("GET", "$base/apis/$path$q", headers, retryServerErrors = true)
        checkProxy(ctx, resp)
        val j = runCatching { parseJson(resp.body) }.getOrNull()?.takeIf { it is JsonObject || it is JsonArray }
        if (resp.code == 401 || resp.code == 403) {
            // Koito's own refusal is JSON; anything else is what stands in front of it.
            if (j == null) throw ProviderException(ctx.text("error_proxy_refused", displayName), code = resp.code)
            throw ProviderException(ctx.text(if (key.isEmpty()) "koito_needs_key" else "koito_bad_key"), code = resp.code)
        }
        if (resp.code == 404 || resp.ok && j == null) return null
        if (!resp.ok) throw ProviderException("$displayName: ${j["error"].str ?: "HTTP ${resp.code}"}")
        return j
    }

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = root(url)
        val key = secret.trim()
        try {
            if (key.isNotEmpty()) {
                val v = ask(ctx, base, "listenbrainz/1/validate-token", key) ?: throw ProviderException(ctx.text("error_koito_not_found"))
                if ((v["valid"].str ?: "true") == "false") throw ProviderException(ctx.text("koito_bad_key"), code = 401)
            }
            // The very question a sync asks: what other servers do not answer, and what a closed one refuses.
            if (listens(ctx, base, key, 1)["items"] !is JsonArray) throw ProviderException(ctx.text("error_koito_not_found"))
        } catch (e: ProviderException) {
            if (e.code == 401 || e.code == 403) throw e
            throw ProviderException(ctx.text("error_koito_not_found"), e)
        }
        save(ctx, Tokens(accessToken = "", extra = buildMap { put("url", base); if (key.isNotEmpty()) put("key", key) }))
    }

    override fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> =
        if (asTarget) emptyList() else listOf(Playlist(MusicProvider.RECENT_ID, ctx.text("recently_played"), description = ctx.text("koito_recent_desc")))

    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(TOP_ALL_ID, ctx.text("maloja_top_all"), ownedByMe = false, description = ctx.text("koito_top_all_desc")),
        Playlist(TOP_MONTH_ID, ctx.text("koito_top_month"), ownedByMe = false, description = ctx.text("koito_top_month_desc")),
    )

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    /** A source only: nothing to search for. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()

    /** Without a period Koito gives the last day alone. */
    private suspend fun listens(ctx: Env, base: String, key: String, n: Int): JsonElement =
        ask(ctx, base, "web/v1/listens", key, mapOf("limit" to "$n", "page" to "1", "period" to "all_time")) ?: throw ProviderException(ctx.text("error_koito_not_found"))

    private suspend fun top(ctx: Env, base: String, key: String, period: String): List<Track> {
        val p = mapOf("limit" to "$TOP", "page" to "1", "period" to period)
        // "top/tracks" since 0.3.0, "top-tracks" before.
        return parseTop(ask(ctx, base, "web/v1/top/tracks", key, p) ?: ask(ctx, base, "web/v1/top-tracks", key, p) ?: throw ProviderException(ctx.text("error_koito_not_found")))
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val c = creds(ctx).extra
        val base = c["url"].orEmpty()
        val key = c["key"].orEmpty()
        return when (playlistId) {
            MusicProvider.RECENT_ID -> parseListens(listens(ctx, base, key, 200))
            TOP_ALL_ID -> top(ctx, base, key, "all_time")
            TOP_MONTH_ID -> top(ctx, base, key, "month")
            else -> emptyList()
        }
    }

    companion object {
        const val SERVICE = "koito"
        /** The most played songs of all time. */
        const val TOP_ALL_ID = "koito:top:all"
        /** The most played songs of the last month, counted back from now. */
        const val TOP_MONTH_ID = "koito:top:month"
        private const val TOP = 100

        /** A song as Koito names it: title, artists, and in the lists of the most played the length in seconds and the MusicBrainz recording id, where known. */
        internal fun track(t: JsonElement?, at: Long = 0): Track? {
            val title = t["title"].str?.takeIf { it.isNotBlank() } ?: return null
            val artists = t["artists"].arr.mapNotNull { it["name"].str?.takeIf { n -> n.isNotBlank() } }
            return Track(
                id = "$title|${artists.joinToString(",")}", title = title, artists = artists,
                durationMs = (t["duration"].long ?: 0).coerceAtLeast(0) * 1000, addedAt = at, mbids = listOfNotNull(MusicBrainz.mbid(t["musicbrainz_id"].str)),
            )
        }

        /** /listens: newest first, each song once ([Track.addedAt] is its latest play). */
        fun parseListens(j: JsonElement): List<Track> =
            j["items"].arr.mapNotNull { l -> track(l["track"], Durations.parseInstant(l["time"].str)) }.distinctBy { it.id }

        /** /top/tracks: the most played first; each is {item, rank}, or the song itself in older ones. */
        fun parseTop(j: JsonElement): List<Track> =
            j["items"].arr.mapNotNull { track(it["item"] ?: it) }.distinctBy { it.id }.take(TOP)
    }
}
