package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement

/**
 * 1001 Albums Generator (https://1001albumsgenerator.com): the project's public JSON,
 * `GET /api/v1/projects/<projectName>`, no account and no key. The albums the project has given the
 * user so far (its `history`, oldest first) are the one list, "Albums so far", of album entries
 * (see [MusicProvider.ALBUMS_ID]): a sync copies them to a service's saved albums or to an
 * album-kind target. Read only: nothing is ever written to the project.
 */
class AlbumsGeneratorProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "1001 Albums Generator"
    override val brandColor = 0xFF1B1B1B
    override val noteName = "provider_note_albums1001"
    override val category get() = ServiceCatalog.Category.LISTENING
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsAlbums = true
    override val supportsMultipleAccounts = true
    override val loginForm = LoginForm(needsUrl = false, needsUser = true, needsSecret = false, hintName = "login_hint_albums1001")

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val name = projectName(user) ?: throw ProviderException(ctx.text("albums1001_name_invalid"))
        val j = fetch(ctx, name)
        save(ctx, Tokens(accessToken = name, userId = name, userName = j["name"].str?.takeIf { it.isNotBlank() } ?: name))
    }

    private suspend fun fetch(ctx: Env, project: String): JsonElement {
        val resp = Http.send("GET", "$base/api/v1/projects/${Http.enc(project)}", mapOf("Accept" to "application/json"), retryServerErrors = true)
        if (resp.code == 404) throw ProviderException(ctx.text("albums1001_not_found", project))
        if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}")
        return runCatching { parseJson(resp.body) }.getOrNull() ?: throw ProviderException("$displayName: unexpected response")
    }

    /** The one list: [MusicProvider.libraryEntries] offers it as a source, [playlists] has none of its own. */
    override fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> =
        if (asTarget) emptyList() else listOf(Playlist(MusicProvider.ALBUMS_ID, ctx.text("albums1001_so_far"), ownedByMe = false))

    override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        if (playlistId == MusicProvider.ALBUMS_ID) albums(fetch(ctx, creds(ctx).userId)) else emptyList()

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    /** A source only: nothing to search for. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()

    companion object {
        const val SERVICE = "albums1001"
        @Volatile internal var base = "https://1001albumsgenerator.com"

        /** The project name in what the user typed: the name itself, or a link to the project's page (`1001albumsgenerator.com/<name>`). */
        fun projectName(input: String): String? {
            val s = input.trim().trimEnd('/')
            if (s.isEmpty()) return null
            val part = if (s.contains("1001albumsgenerator.", ignoreCase = true)) s.substringBefore('?').substringBefore('#').substringAfterLast('/') else s
            return part.takeIf { NAME.matches(it) && it.lowercase() !in setOf("shares", "albums", "api", "projects") }
        }

        private val NAME = Regex("""[A-Za-z0-9_.\-]{1,64}""")

        /** The albums the project gave, as [Track.KIND_ALBUM] entries, in the order given; one a project lists twice counts once. */
        fun albums(project: JsonElement): List<Track> = project["history"].arr.mapNotNull { h ->
            val a = h["album"]
            val title = a["name"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val id = a["uuid"].str ?: a["slug"].str ?: return@mapNotNull null
            Track(
                id = id, title = title, artists = listOfNotNull(a["artist"].str?.takeIf { it.isNotBlank() }),
                year = a["releaseDate"].str?.take(4)?.toIntOrNull() ?: 0, kind = Track.KIND_ALBUM,
                uri = a["spotifyId"].str?.takeIf { it.isNotBlank() }?.let { "spotify:album:$it" },
            )
        }.distinctBy { it.id }
    }
}
