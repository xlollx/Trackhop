package com.xlollx.songport.providers

import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.RemovalsLimited
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Matcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Amazon Music with the user's account, through its web player's interface: the library's playlists
 * (read, create, add, remove, rename, delete), search, the saved albums, the followed artists and the
 * purchased music. Amazon has no open API and its official one is reserved to approved partners. The
 * same on the phone and on Desktop and Docker; how a call is made is each one's (the functions at the end).
 */
abstract class AmazonAccountProvider(override val slot: String = "") : MusicProvider {
    override val serviceId = SERVICE
    override val displayName = "Amazon Music"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web_only"
    override val brandColor = 0xFF1AB0D6
    override val noteName = "provider_note_amazon"
    override val supportsMultipleAccounts = false
    override val authDomain = "amazon.com"
    override val searchParallelism = 1

    /** Whether the saved albums, the followed artists, the purchased music and renaming are there (an old Bridge app lacks them). */
    protected abstract val knowsLibrary: Boolean
    override val canRenamePlaylists: Boolean get() = knowsLibrary
    override val canSetVisibility: Boolean get() = false
    /** Saved albums (the albums the user "liked" in the player) and followed artists. */
    override val supportsAlbums: Boolean get() = knowsLibrary
    override val supportsArtists: Boolean get() = knowsLibrary

    override val likesArePlaylist: Boolean get() = true
    override fun isLikes(playlistId: String?): Boolean = super.isLikes(playlistId) || isMyLikes(playlistId)

    override suspend fun playlists(ctx: Env): List<Playlist> = withContext(Dispatchers.IO) { listed(ctx) }
        .sortedByDescending { isLikes(it.id) } + // Amazon lists the last changed first; the likes stay on top, as on the other services
        listOfNotNull(purchased(ctx))

    /**
     * The purchased music, after the playlists: read only (not the user's own to write to), and only
     * where it is read for this account and something was bought ([purchasedOffered]).
     */
    private suspend fun purchased(ctx: Env): Playlist? {
        // Offered from Trackhop 1.18 ([com.xlollx.songport.Features]); a sync that reads it goes on reading it.
        if (!com.xlollx.songport.Features.v2 || !knowsLibrary) return null
        val count = withContext(Dispatchers.IO) { purchasedOffered(purchasedCheck) { runCatching { purchasedCount(ctx) }.getOrNull() } }
        return if (count > 0) Playlist(PURCHASED_ID, ctx.text("amazon_purchased"), ownedByMe = false) else null
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) { entries(ctx, playlistId) }

    override fun trackUrl(ctx: Env, trackId: String): String = "https://${site(ctx)}/tracks/$trackId"

    override fun webSearchUrl(ctx: Env, query: String): String {
        // A slash in a title ("n/A") would read as a path separator and land on "page not found".
        val q = query.replace(Regex("""[/\\]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        return "https://${site(ctx)}/search/" + Http.enc(q)
    }

    /**
     * Songs, as the player's search lists them; an album among albums (the player's albums search).
     * The target is not known here: an album row is taken for the saved albums, where it goes when
     * there are some ([searchedKind]), an artist row for the followed artists. A sync says the target
     * through [searchFor].
     */
    override suspend fun search(ctx: Env, track: Track): List<Track> =
        searchFor(ctx, track, when (track.kind) { Track.KIND_ALBUM -> MusicProvider.ALBUMS_ID; Track.KIND_ARTIST -> MusicProvider.ARTISTS_ID; else -> null })

    /**
     * An album is looked for among albums only on its way to the saved albums, an artist among artists
     * only on its way to the followed artists: a playlist takes songs only (an album or artist id
     * there would fail), so such rows synced into an Amazon playlist are searched as songs, as before
     * there were saved albums and followed artists here. A Bridge app older than these searches
     * answers them with songs, which are left out: nothing found rather than a wrong proposal.
     */
    override suspend fun searchFor(ctx: Env, track: Track, playlistId: String?): List<Track> = withContext(Dispatchers.IO) {
        when (searchedKind(track, supportsAlbums, playlistId)) {
            Track.KIND_ALBUM -> find(ctx, (track.artists.take(1).map { Matcher.searchArtist(it) } + Matcher.searchTitle(track.title)).joinToString(" "), "album").filter { it.kind == Track.KIND_ALBUM }
            Track.KIND_ARTIST -> find(ctx, track.title.trim(), "artist").filter { it.kind == Track.KIND_ARTIST }
            else -> find(ctx, (track.artists.take(2) + track.title).joinToString(" "), null)
        }
    }

    /** An error as the user reads it: most name the service already, said once. */
    fun named(error: String) = if (error.startsWith("Amazon Music")) error else "Amazon Music: $error"

    /** The playlist of liked songs is Amazon's own: never renamed or deleted, whatever the connector knows. */
    private fun ownList(ctx: Env, playlistId: String) {
        if (isMyLikes(playlistId)) throw ProviderException(ctx.text("error_manage_unsupported", displayName))
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { ownList(ctx, playlistId); withContext(Dispatchers.IO) { rename(ctx, playlistId, name) } }
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { ownList(ctx, playlistId); withContext(Dispatchers.IO) { delete(ctx, playlistId) } }
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) = withContext(Dispatchers.IO) { setPublic(ctx, playlistId, public) }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        Playlist(withContext(Dispatchers.IO) { create(ctx, name) } ?: throw ProviderException("Amazon Music: playlist not created"), name, 0)

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { addTracksReportingPresent(ctx, playlistId, tracks) }

    /**
     * The tracks Amazon refused as already in the playlist (DUPLICATE_TRACK): present, not added. A
     * Bridge app older than this answer reports none.
     *
     * Into the playlist of liked songs each song is liked. What Amazon refused ends as [TracksRefused],
     * what was left once it limited the requests as [AddsLimited]: the rest was liked and is not asked
     * again. An older Bridge app adds them as to any playlist, which Amazon refuses, as before.
     */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> =
        if (tracks.isEmpty()) emptySet() else withContext(Dispatchers.IO) { inBlocks(tracks) { add(ctx, playlistId, it) } }

    /** What one addition did: [present] already, [refused] with Amazon's answer, [left] by a limit ([why]). */
    class Added(val present: List<String> = emptyList(), val refused: Map<String, String> = emptyMap(), val left: List<String> = emptyList(), val why: String? = null)

    /** Adds [tracks] with [add], 25 at a time (one web call per track: a failure is reported precisely); nothing more is asked after a limit. */
    fun inBlocks(tracks: List<Track>, add: (List<Track>) -> Added): Set<String> {
        val present = HashSet<String>()
        val refused = LinkedHashMap<String, String>()
        val blocks = tracks.chunked(25)
        blocks.forEachIndexed { n, block ->
            val done = add(block)
            present += done.present
            refused += done.refused
            // The songs refused before the limit wait with the rest: the next run tries them again.
            if (done.left.isNotEmpty()) throw AddsLimited(done.left.toSet() + refused.keys + blocks.drop(n + 1).flatten().map { it.id }, done.why ?: "not added", present)
        }
        if (refused.isNotEmpty()) throw TracksRefused(refused, present)
        return present
    }

    /** Entries Amazon describes only in part come by id, without a title (see AmazonClient.playlistTracks). */
    override val listsUntitledEntries: Boolean get() = true

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { removeTracksReportingKept(ctx, playlistId, tracks) }

    /** What one removal left: [kept], still listed after Amazon answered; [left] by a limit ([why]). */
    class Removed(val kept: Set<String> = emptySet(), val left: Set<String> = emptySet(), val why: String? = null)

    /**
     * The tracks the playlist still lists after Amazon answered their removal (it is read again): not
     * removed. Of the liked songs, those left once Amazon limited the requests end as [RemovalsLimited].
     */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        if (tracks.isEmpty()) return emptySet()
        val done = withContext(Dispatchers.IO) { remove(ctx, playlistId, tracks) }
        if (done.left.isNotEmpty()) throw RemovalsLimited(done.left, done.why ?: "not removed", done.kept)
        return done.kept
    }

    // ---- how a call is made; on the I/O thread, a failure as a ProviderException in the user's words

    /** The regional site the account signed in to (music.amazon.it...), where its links then work. */
    protected abstract fun site(ctx: Env): String
    protected abstract fun listed(ctx: Env): List<Playlist>
    protected abstract fun entries(ctx: Env, playlistId: String): List<Track>
    /** [kind]: "album", "artist", or null for songs. */
    protected abstract fun find(ctx: Env, query: String, kind: String?): List<Track>
    /** Tracks on the purchased music's first page; null when it cannot be read. */
    protected abstract fun purchasedCount(ctx: Env): Int?
    protected abstract fun create(ctx: Env, name: String): String?
    protected abstract fun rename(ctx: Env, playlistId: String, name: String)
    protected abstract fun delete(ctx: Env, playlistId: String)
    protected abstract fun setPublic(ctx: Env, playlistId: String, public: Boolean)
    protected abstract fun add(ctx: Env, playlistId: String, tracks: List<Track>): Added
    protected abstract fun remove(ctx: Env, playlistId: String, tracks: List<Track>): Removed

    companion object {
        const val SERVICE = "amazon"
        /** The purchased music (the connector's own id for it): listed like a playlist, read only. */
        const val PURCHASED_ID = "__purchased__"

        /**
         * The playlist Amazon keeps for the songs liked with its heart ("My Likes", "I miei brani
         * preferiti": the name is in the account's language). The player tells it by its id, 32 letters
         * and digits; a playlist of the user's own has a UUID with its dashes.
         */
        fun isMyLikes(playlistId: String?): Boolean = playlistId != null && MY_LIKES.matches(playlistId)
        private val MY_LIKES = Regex("[a-z0-9]{32}")

        /**
         * What [track] is looked for as on its way to [targetId]: an album in the saved albums, an
         * artist in the followed artists (where there are some, [library]); null: songs.
         */
        fun searchedKind(track: Track, library: Boolean, targetId: String?): String? = when {
            !library -> null
            track.kind == Track.KIND_ALBUM && targetId == MusicProvider.ALBUMS_ID -> Track.KIND_ALBUM
            track.kind == Track.KIND_ARTIST && targetId == MusicProvider.ARTISTS_ID -> Track.KIND_ARTIST
            else -> null
        }

        /** The last look at the purchased music: when, and the tracks on its first page (-1: not readable). */
        @Volatile private var purchasedCheck: Pair<Long, Int>? = null

        /**
         * The tracks on the purchased music's first page, from [last] while it is fresh (six hours, one
         * when it could not be read), else from [ask] (null: not readable, an older Bridge app or the
         * skill API). Above 0: offered.
         */
        fun purchasedOffered(last: Pair<Long, Int>?, now: Long = System.currentTimeMillis(), ask: () -> Int?): Int {
            if (last != null && now - last.first < if (last.second >= 0) 6 * 3_600_000L else 3_600_000L) return last.second
            val count = ask() ?: -1
            purchasedCheck = now to count
            return count
        }
    }
}
