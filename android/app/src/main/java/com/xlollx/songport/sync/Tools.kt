package com.xlollx.songport.sync

import android.content.Context
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider

/**
 * The app's door to [LibraryTools] (core), which the server's web page shares: the same calls,
 * taking the app's Context.
 */
object Tools {
    suspend fun backupAll(ctx: Context, provider: MusicProvider, onProgress: (Progress) -> Unit = {}) =
        LibraryTools.backupAll(ctx.env, provider, onProgress)

    suspend fun findDuplicates(ctx: Context, provider: MusicProvider, playlistId: String): List<List<Track>> =
        LibraryTools.findDuplicates(ctx.env, provider, playlistId)

    suspend fun removeDuplicates(ctx: Context, provider: MusicProvider, playlistId: String, onProgress: (Progress) -> Unit = {}): Int =
        LibraryTools.removeDuplicates(ctx.env, provider, playlistId, onProgress)

    suspend fun untaggedSongs(ctx: Context, provider: MusicProvider, onProgress: (Int) -> Unit = {}) =
        LibraryTools.untaggedSongs(ctx.env, provider, onProgress)

    suspend fun scanUnplayable(ctx: Context, provider: MusicProvider, playlists: List<Playlist>, onProgress: (String) -> Unit = {}) =
        LibraryTools.scanUnplayable(ctx.env, provider, playlists, onProgress)

    suspend fun unplayableTargets(ctx: Context, provider: MusicProvider): List<Playlist> =
        LibraryTools.unplayableTargets(ctx.env, provider)

    suspend fun proposeReplacement(ctx: Context, provider: MusicProvider, entry: UnplayableEntry, policy: MatchPolicy = MatchPolicy()) =
        LibraryTools.proposeReplacement(ctx.env, provider, entry, policy)

    suspend fun applyUnplayable(
        ctx: Context, provider: MusicProvider, playlist: Playlist,
        replace: List<Pair<UnplayableEntry, Track>>, removeOnly: List<UnplayableEntry>,
        onProgress: (Progress) -> Unit = {}, offered: Map<String, String> = emptyMap(),
    ) = LibraryTools.applyUnplayable(ctx.env, provider, playlist, replace, removeOnly, offered = offered, onProgress = onProgress)

    /** The last fix made in [playlists], in all those it was asked for at once ([LibraryTools.lastFixes]). */
    fun lastFixes(ctx: Context, provider: MusicProvider, playlists: List<Playlist>): List<UnplayableFix> = LibraryTools.lastFixes(ctx.env, provider, playlists)

    fun lastUnplayableFix(ctx: Context, provider: MusicProvider, playlistId: String): UnplayableFix? =
        LibraryTools.lastUnplayableFix(ctx.env, provider, playlistId)

    fun halfMade(ctx: Context) = LibraryTools.halfMade(ctx.env)

    fun forgetHalfMade(ctx: Context, entry: Unfinished.HalfMade) = LibraryTools.forgetHalfMade(ctx.env, entry)

    suspend fun continueHalfMade(ctx: Context, entry: Unfinished.HalfMade, onProgress: (Progress) -> Unit = {}) =
        LibraryTools.continueHalfMade(ctx.env, entry, onProgress)

    suspend fun createWith(
        ctx: Context, provider: MusicProvider, name: String, description: String, tracks: List<Track>,
        onProgress: (Progress) -> Unit = {},
    ) = LibraryTools.createWith(ctx.env, provider, name, description, tracks, onProgress)
}
