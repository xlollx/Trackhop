package com.xlollx.songport.providers

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Listening

/**
 * Funkwhale (https://funkwhale.audio): a federated music server whose pods speak a subset of the
 * Subsonic API under `/rest` (docs.funkwhale.audio, "Subsonic access"), so it runs on the Subsonic
 * connector's code. Every answer names itself (`type: funkwhale`, `funkwhaleVersion`), which is how
 * the connection knows the server. What is its own, from the pod's source (api/funkwhale_api/subsonic):
 *  - the password is the separate "Subsonic password" of the user's settings, never the account one
 *    (and the pod's admin can switch the API off: the pod then answers 405);
 *  - `star`, `unstar` and `updatePlaylist` read one id (or one `songIndexToRemove`) per call: the
 *    last one of a repeated parameter wins, so they are sent one by one;
 *  - `createPlaylist` with a `playlistId` adds songs, it does not replace the list: no rewrite, no reorder;
 *  - a playlist with no song is neither listed nor readable (error 70), so it reads as empty;
 *  - no albums or artists to star, no ratings, no play counts, no public flag, no scan status.
 */
class FunkwhaleProvider(slot: String = "") : SubsonicProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "Funkwhale"
    override val brandColor = 0xFF009FE3
    override val noteName = "provider_note_funkwhale"
    // Written from Funkwhale's documentation and source; not yet used against a real pod.
    override val beta = true
    override val supportsAlbums = false
    override val supportsArtists = false
    override val matchesByMbid = false
    override val matchesByPath = false
    override val loginForm = LoginForm(needsUrl = true, needsUser = true, needsSecret = true, secretLabelName = "login_subsonic_password", hintName = "login_hint_funkwhale")
    override val canSetVisibility: Boolean get() = false
    override val canReorder: Boolean get() = false
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.NONE
    override val takesRatings: Boolean get() = false
    override val keepsMarks: Boolean get() = false

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        try {
            super.login(ctx, url, user.trim(), secret.trim())
        } catch (e: ProviderException) {
            // 40: wrong user or password; on Funkwhale almost always the account password, or no Subsonic password set yet.
            if (e.code == ERROR_WRONG_CREDENTIALS) throw ProviderException(ctx.text("funkwhale_signin_refused"), code = e.code)
            // 405: the pod's admin has switched the Subsonic API off.
            if (e.message?.endsWith("HTTP 405") == true) throw ProviderException(ctx.text("funkwhale_subsonic_off"), code = 405)
            throw e
        }
    }

    /** One id a call, as the pod reads only the last one. */
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.forEach { call(ctx, "star", listOf("id" to it.id)) }
            return
        }
        super.addTracks(ctx, playlistId, tracks)
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.forEach { call(ctx, "unstar", listOf("id" to it.id)) }
            return
        }
        if (MusicProvider.isLibrary(playlistId)) return
        if (tracks.none { it.itemId?.toIntOrNull() != null }) return
        // The pod numbers every song of the playlist but lists only those that have a file: with such a
        // gap the positions read here are not its own, and a removal would take another song.
        val list = call(ctx, "getPlaylist", listOf("id" to playlistId))["playlist"]
        val listed = list["entry"].arr.size
        val all = list["songCount"].int ?: listed
        if (all != listed) throw ProviderException(ctx.text("funkwhale_positions_unsure"))
        // Each song where it is now, not where the run read it (EntryPositions).
        val indexes = EntryPositions.now(list["entry"].arr.map { it["id"].str.orEmpty() }, tracks).sortedDescending()
        if (indexes.isEmpty()) return
        // Highest position first: each removal moves the ones after it up.
        indexes.forEach { call(ctx, "updatePlaylist", listOf("playlistId" to playlistId, "songIndexToRemove" to it.toString())) }
    }

    /** A playlist with no song is not found by the pod (error 70): it is empty, as a target just made is. */
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        try {
            super.tracks(ctx, playlistId)
        } catch (e: ProviderException) {
            if (e.code == SubsonicProvider.ERROR_NOT_FOUND && !MusicProvider.isLibrary(playlistId)) emptyList() else throw e
        }

    /** No rewrite of a whole list: `createPlaylist` with an id only adds. */
    override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean = false

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        throw ProviderException(ctx.text("error_manage_unsupported", displayName))
    }

    override suspend fun lastScan(ctx: Env): Long? = null
    override val canStartScan: Boolean get() = false
    override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted = Listening.Counted(emptyList(), all = true)
    override suspend fun playlistPlays(ctx: Env, playlistId: String): List<Listening.Play> = emptyList()

    companion object {
        const val SERVICE = "funkwhale"
        private const val ERROR_WRONG_CREDENTIALS = 40
    }
}
