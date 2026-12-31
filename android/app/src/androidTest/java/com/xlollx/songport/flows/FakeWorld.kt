package com.xlollx.songport.flows

import com.xlollx.songport.Demo
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Matcher
import java.util.concurrent.ConcurrentHashMap

/**
 * The music services of the UI flow tests: no network, no account, all state in memory and
 * reset before each test. Each fake answers under a real service id, so the real logos, link
 * parsing, share sheet and editor logic apply; what a sync writes lands in [FakeWorld] and the
 * tests read it back from there.
 */
object FakeWorld {
    class FakePlaylist(val id: String, var name: String, val tracks: MutableList<Track>, val owned: Boolean = true)

    /** Provider id -> its playlists, in order. */
    val playlists = ConcurrentHashMap<String, MutableList<FakePlaylist>>()
    /** Public playlists reachable by link (not in anyone's library): provider id -> (playlist id -> playlist). */
    val public = ConcurrentHashMap<String, MutableMap<String, FakePlaylist>>()
    /** Provider ids that are signed in. */
    val connected: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Covers set on a playlist: (provider id, playlist id). */
    val coversSet: MutableList<Pair<String, String>> = java.util.Collections.synchronizedList(ArrayList())
    /** Titles each service's catalogue does not have (so a sync reports them "not found"). */
    val missing = ConcurrentHashMap<String, Set<String>>()
    /** Track ids that a playlist counts and does not list: a video made private, a page that did not come. */
    val hidden: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** What the services say of a song by its id; empty: they have no such lookup. */
    @Volatile var offers: Map<String, com.xlollx.songport.providers.Offer> = emptyMap()
    /** What is put in is listed as no longer playing. */
    @Volatile var deadOnceIn = false
    /** While set, reading a playlist's tracks waits for it (suspended, no thread held): syncs stay running until the test lets them go. */
    @Volatile var hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** The reads that wait on [hold] now: a sync shown at work may not have come to its read yet. */
    val heldReads = java.util.concurrent.atomic.AtomicInteger()
    /** While set, a run waits for it before its first step: the source's version is asked before anything else. */
    @Volatile var holdStart: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Songs a service still takes today; after them it asks for a pause. */
    @Volatile var addsLeft = Int.MAX_VALUE
    /** Searches YouTube's official API still answers today; after them it refuses until its day renews, as the real one does. */
    @Volatile var youtubeSearches = Int.MAX_VALUE
    /** YouTube and Spotify let a playlist's description be changed. */
    @Volatile var describes = false
    /** Spotify's saved albums (a list with id ALBUMS_ID in [playlists]): only the tests that turn it on see them. */
    @Volatile var savedAlbums = false
    /** Liked songs on Spotify and YouTube Music (a list with id LIKED_ID in [playlists]): only the tests that call [useLikes] see them. */
    @Volatile var likes = false

    /** The playlist Deezer keeps for the likes among the user's own, as Amazon Music does; null: none. */
    var likesList: String? = null

    /** Deezer lets no app take tracks out, as Apple Music's official API. */
    var keepsTracks = false

    /** Jellyfin can be asked to read its files again ("Complete" on Missing on my server); this account is no administrator there, so it answers at once. */
    @Volatile var scans = false

    /** The files of the personal server (Jellyfin), as its songs: one that is moved gets a new id and its lists lose it ([moveFile]). Null: it does not say, as in the seed. */
    @Volatile var files: MutableList<Track>? = null

    fun moveFile(id: String, how: (Track) -> Track = { it }) {
        val all = files!!
        val i = all.indexOfFirst { it.id == id }
        all[i] = how(all[i]).copy(id = "new-$id")
        playlists["jellyfin"].orEmpty().forEach { l -> l.tracks.removeAll { it.id == id } }
    }

    /** Spotify's and YouTube Music's Liked songs, read and written; YouTube Music's, as the real one, does not list every like. */
    fun useLikes() {
        likes = true
        playlists.getValue("spotify") += FakePlaylist(MusicProvider.LIKED_ID, "Liked songs", songs("spotify", 2 until 6))
        playlists.getValue("ytm") += FakePlaylist(MusicProvider.LIKED_ID, "Liked songs", songs("ytm", 10 until 12))
    }

    // ---- the seed every test starts from

    /** As long as Spotify's own ids: it can go in a universal link. */
    const val SPOTIFY_ROAD = "1RoadTrip2026FakeList1"
    const val SPOTIFY_CHILL = "2ChillEveningFakeList02"
    const val SPOTIFY_DEAD = "3DeadTracksFakeList0003"
    const val DEEZER_WORKOUT = "908622995"
    const val YT_MIX = "PLfakeMetalMix2026xyz"

    /** Public playlists the share and card tests open by link. */
    const val PUBLIC_SPOTIFY = "0FriendsRockFakeList00"
    const val PUBLIC_DEEZER = "1313131313"
    const val PUBLIC_YOUTUBE = "PLfakePublicRock2026ab"
    const val PUBLIC_SOUNDCLOUD = "nightdriver/sets/night-drive"

    /** The playlist the Shazam app fills on Spotify once connected to it in Shazam's settings ([addShazamTracks]). */
    const val SPOTIFY_SHAZAM = "4MyShazamTracksFakeList"
    const val SHAZAM_NAME = "My Shazam Tracks"

    /** Songs 5 and 6 of the road trip are not on Deezer: a sync to Deezer finds 6 of 8. */
    val DEEZER_MISSING = setOf(Demo.SONGS[5].title, Demo.SONGS[6].title)

    /** Songs a service has beside the ones all of them share, by provider id: found by title and, on the personal server, by artist. */
    val extra = ConcurrentHashMap<String, List<Track>>()

    /** What Jellyfin lists as its own songs (Tools > MusicBrainz tags, Synced lyrics); null: it gives none, and finds songs by title only. */
    @Volatile var library: List<com.xlollx.songport.providers.LyricsSong>? = null
    /** Who can open a playlist, by its id (true: everyone); empty: the services do not say and cannot change it, as in the seed. */
    val visible = ConcurrentHashMap<String, Boolean>()

    /** What a personal server counted ([FakeProvider.topPlays]). */
    @Volatile var plays: List<com.xlollx.songport.sync.Listening.Play> = emptyList()

    /** The folders Spotify's playlists are in, by playlist id; Deezer then makes folders, and [madeIn] says which each new playlist went in. */
    val folders = ConcurrentHashMap<String, List<com.xlollx.songport.model.PlaylistFolder>>()
    val madeIn = ConcurrentHashMap<String, List<String>>()

    /** Somebody's public profile on Deezer: the ids of its playlists, all in [public]. Empty: no profile is there to read. */
    val profile = java.util.concurrent.CopyOnWriteArrayList<String>()

    /** What the personal server says is playing now, and the songs Spotify keeps as played last (null: it keeps none). */
    @Volatile var playing: List<com.xlollx.songport.providers.Playing> = emptyList()
    @Volatile var recent: List<Track>? = null
    fun reset() {
        profile.clear()
        plays = emptyList(); playing = emptyList(); recent = null; extra.clear(); library = null; visible.clear(); offers = emptyMap()
        folders.clear(); madeIn.clear(); com.xlollx.songport.ui.FolderShelf.clear()
        playlists.clear(); public.clear(); connected.clear(); missing.clear(); hidden.clear(); coversSet.clear()
        hold?.complete(Unit); hold = null; deadOnceIn = false; holdStart?.complete(Unit); holdStart = null; addsLeft = Int.MAX_VALUE; youtubeSearches = Int.MAX_VALUE; describes = false; savedAlbums = false; likes = false; likesList = null; keepsTracks = false; scans = false; files = null
        playlists["spotify"] = mutableListOf(
            FakePlaylist(SPOTIFY_ROAD, "Road Trip", songs("spotify", 0 until 8)),
            FakePlaylist(SPOTIFY_CHILL, "Chill Evening", songs("spotify", 8 until 13)),
            // Three entries Spotify no longer plays, between playable ones.
            FakePlaylist(SPOTIFY_DEAD, "Old Favourites", (songs("spotify", 13 until 18)).mapIndexed { i, t ->
                if (i == 1 || i == 3) t.copy(id = t.id + "x", available = false) else t
            }.toMutableList()),
        )
        playlists["deezer"] = mutableListOf(FakePlaylist(DEEZER_WORKOUT, "Workout", songs("deezer", 15 until 18)))
        playlists["ytm"] = mutableListOf(FakePlaylist(YT_MIX, "Metal Mix", songs("ytm", 0 until 4)))
        playlists["youtube"] = mutableListOf()
        public["spotify"] = mutableMapOf(PUBLIC_SPOTIFY to FakePlaylist(PUBLIC_SPOTIFY, "Friday Night Rock", songs("spotify", 2 until 12), owned = false))
        public["deezer"] = mutableMapOf(PUBLIC_DEEZER to FakePlaylist(PUBLIC_DEEZER, "Deezer Hits", songs("deezer", 0 until 6), owned = false))
        public["youtube"] = mutableMapOf(PUBLIC_YOUTUBE to FakePlaylist(PUBLIC_YOUTUBE, "YouTube Rock", songs("youtube", 4 until 10), owned = false))
        public["ytm"] = public.getValue("youtube")
        public["soundcloud"] = mutableMapOf(PUBLIC_SOUNDCLOUD to FakePlaylist(PUBLIC_SOUNDCLOUD, "Night Drive", songs("soundcloud", 6 until 11), owned = false))
        missing["deezer"] = DEEZER_MISSING
    }

    /**
     * Shazam connected to the fake Spotify: its "My Shazam Tracks" with four songs. Not in the seed,
     * so the other tests' Spotify keeps its three playlists.
     */
    fun addShazamTracks() {
        playlists.getValue("spotify") += FakePlaylist(SPOTIFY_SHAZAM, SHAZAM_NAME, songs("spotify", 3 until 7))
    }

    fun songs(providerId: String, range: IntRange): MutableList<Track> = range.map { song(providerId, it) }.toMutableList()

    /** The same recording on every fake service: same title, artist, album, length and ISRC; the id is the service's. */
    fun song(providerId: String, i: Int): Track {
        val s = Demo.SONGS[i % Demo.SONGS.size]
        return Track(id = trackId(providerId, i), title = s.title, artists = listOf(s.artist), album = s.album, durationMs = s.seconds * 1000L, isrc = s.isrc)
    }

    fun trackId(providerId: String, i: Int): String = when (providerId.substringBefore('@')) {
        "deezer" -> (3_135_556L + i).toString()
        "ytm", "youtube" -> "Yt" + "%09d".format(i)
        else -> "4uLU6hMCjMI75M" + "%08d".format(i)
    }

    fun playlist(providerId: String, name: String): FakePlaylist? = playlists[providerId]?.firstOrNull { it.name == name }

    // ---- the services

    // Spotify takes playlist covers (as since 1.16); YouTube Music lists followed podcasts, a 1.18 offer (ReleaseSwitchFlowTest).
    val spotify = FakeProvider("spotify", "Spotify", 0xFF1DB954, "provider_note_spotify", detectsUnplayable = true, canReorder = true, covers = true)
    val deezer = FakeProvider("deezer", "Deezer", 0xFFA238FF, "provider_note_deezer", detectsUnplayable = true, canReorder = true)
    val ytm = FakeProvider("ytm", "YouTube Music", 0xFFFF0000, "provider_note_ytm", route = MusicProvider.Route.EASY, podcasts = true)
    val youtube = FakeProvider("youtube", "YouTube Music", 0xFFFF0000, "provider_note_youtube", route = MusicProvider.Route.OFFICIAL)
    val jellyfin: FakeProvider = FakeServer()
    val soundcloud = FakeProvider("soundcloud", "SoundCloud", 0xFFFF5500, "provider_note_soundcloud", linkOnly = true)

    /**
     * Installs the fakes in the place of the real connectors, in the same order and with the same
     * build rule as the app's own list (providers/Connectors.kt): SoundCloud's public links only in
     * the build that carries them.
     */
    fun install() {
        val f = listOf(spotify, ytm, youtube, deezer, jellyfin)
        Providers.install(
            f.map { p -> Providers.Factory(p.serviceId) { slot -> if (slot.isEmpty()) p else p.copyFor(slot) } } +
                // Radio stations and Shazam as accounts (2.2), the real ones: they read what the fakes and the File playlists hold.
                Providers.Factory(com.xlollx.songport.sync.RadioConnectors.SERVICE) { com.xlollx.songport.providers.RadioProvider(it) },
            singletons = listOfNotNull(LocalFilesProvider, com.xlollx.songport.providers.ShazamProvider, soundcloud.takeIf { com.xlollx.songport.providers.BuiltIn.available }),
        )
    }
}

/** The fake personal server, which says what is playing ([FakeWorld.playing]). */
private class FakeServer : FakeProvider("jellyfin", "Jellyfin", 0xFF00A4DC, "provider_note_jellyfin"), com.xlollx.songport.providers.NowPlaying {
    override suspend fun nowPlaying(ctx: Env) = FakeWorld.playing
}

/** One fake service (or a numbered extra account of one, [slot]). */
open class FakeProvider(
    override val serviceId: String,
    override val displayName: String,
    override val brandColor: Long,
    override val noteName: String,
    override val detectsUnplayable: Boolean = false,
    override val canReorder: Boolean = false,
    override val route: MusicProvider.Route? = null,
    override val linkOnly: Boolean = false,
    override val slot: String = "",
    /** Followed podcasts as a source, offered from 1.18 (as YouTube Music's). */
    private val podcasts: Boolean = false,
    /** Takes playlist covers (as Spotify's official API since 1.16). */
    private val covers: Boolean = false,
) : MusicProvider, com.xlollx.songport.providers.PlayCounts {
    override val supportsPodcasts: Boolean get() = podcasts
    override val supportsRecent: Boolean get() = serviceId == "spotify" && FakeWorld.recent != null
    override val canRemoveTracks: Boolean get() = !(FakeWorld.keepsTracks && serviceId == "deezer")
    override val hasVideos: Boolean get() = serviceId == "youtube" || serviceId == "ytm"
    override val canSetDescription: Boolean get() = FakeWorld.describes && (serviceId == "youtube" || serviceId == "spotify")
    override val canStartScan: Boolean get() = FakeWorld.scans && serviceId == "jellyfin"
    override val likesArePlaylist: Boolean get() = serviceId == "deezer" && FakeWorld.likesList != null
    override fun isLikes(playlistId: String?): Boolean =
        super.isLikes(playlistId) || playlistId != null && serviceId == "deezer" && playlistId == FakeWorld.likesList
    override val supportsAlbums: Boolean get() = FakeWorld.savedAlbums && serviceId == "spotify"
    override val supportsLikedSongs: Boolean get() = FakeWorld.likes && (serviceId == "spotify" || serviceId == "ytm") || movesFiles
    private val movesFiles: Boolean get() = serviceId == "jellyfin" && FakeWorld.files != null
    override val losesIds: Boolean get() = movesFiles
    override val supportsLikedTarget: Boolean get() = supportsLikedSongs
    override val listsEveryLike: Boolean get() = serviceId != "ytm"
    /** As the real ones: Spotify counts its likes. */
    override val likesComeWhole: Boolean get() = serviceId == "spotify"
    override fun supportsLibrary(playlistId: String?, asTarget: Boolean): Boolean =
        if (playlistId == MusicProvider.PODCASTS_ID && asTarget) false else super.supportsLibrary(playlistId, asTarget)
    override fun libraryIsV2(playlistId: String, asTarget: Boolean): Boolean = playlistId == MusicProvider.PODCASTS_ID
    override val readsFolders: Boolean get() = serviceId == "spotify" && FakeWorld.folders.isNotEmpty()
    override suspend fun playlistFolders(ctx: Env) = MusicProvider.FolderMap(FakeWorld.folders.toMap())
    override val makesFolders: Boolean get() = serviceId == "deezer" && FakeWorld.folders.isNotEmpty()
    override val canSetCover: Boolean get() = covers
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) { FakeWorld.coversSet += id to playlistId }
    private val library get() = FakeWorld.library.takeIf { serviceId == "jellyfin" }
    override val matchesByMbid: Boolean get() = library != null
    override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> = if (movesFiles) FakeWorld.files!!.toList() else library.orEmpty().map { it.track }
    override suspend fun lyricsSongs(ctx: Env, onProgress: (Int) -> Unit) = library.orEmpty()
    /** Jellyfin takes lyrics through its API (Tools › Synced lyrics, from 1.18). */
    override val lyricsSupport: com.xlollx.songport.providers.LyricsSupport
        get() = if (serviceId == "jellyfin") com.xlollx.songport.providers.LyricsSupport.SERVER_API else com.xlollx.songport.providers.LyricsSupport.NONE

    /** A personal server's play counts (Jellyfin's, for the Wrapped and the poster from 1.18): those a test sets, none at first. */
    override suspend fun playlistPlays(ctx: Env, playlistId: String): List<com.xlollx.songport.sync.Listening.Play> = emptyList()
    override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit) = com.xlollx.songport.sync.Listening.Counted(FakeWorld.plays, all = true)

    override val familyName: String get() = displayName
    override val requiresAuth: Boolean get() = !linkOnly
    override val canWrite: Boolean get() = !linkOnly
    override val canCreatePlaylists: Boolean get() = !linkOnly
    override val supportsMultipleAccounts: Boolean get() = !linkOnly

    fun copyFor(slot: String) = FakeProvider(serviceId, displayName, brandColor, noteName, detectsUnplayable, canReorder, route, linkOnly, slot, podcasts, covers)

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = id in FakeWorld.connected
    override fun canRead(ctx: Env, playlistId: String) = linkOnly || isConnected(ctx) || FakeWorld.public[serviceId]?.containsKey(playlistId) == true
    override fun readsProfiles(ctx: Env) = serviceId == "deezer" && FakeWorld.profile.isNotEmpty()
    override suspend fun publicProfile(ctx: Env, id: String) = com.xlollx.songport.sync.PublicProfile(id, "Some One", FakeWorld.profile.map { playlistInfo(ctx, it) })
    override fun accountName(ctx: Env): String? = if (isConnected(ctx)) "alex" else null
    /**
     * The sign-in "returns" at once, the way the loopback flow reports back: through AuthEvents. As every real
     * sign-in does when it writes its token (TokenStore), it drops the answer the editors keep about this service.
     */
    override fun startAuth(ctx: Env) {
        FakeWorld.connected += id
        com.xlollx.songport.ui.Connections.invalidate(id)
        com.xlollx.songport.auth.AuthEvents.post("$displayName: signed in (fake)")
    }
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {
        FakeWorld.connected += id
        com.xlollx.songport.ui.Connections.invalidate(id)
    }
    override fun disconnect(ctx: Env) { FakeWorld.connected -= id }

    private fun own(): MutableList<FakeWorld.FakePlaylist> = FakeWorld.playlists.getOrPut(id) { mutableListOf() }

    private fun find(playlistId: String): FakeWorld.FakePlaylist =
        own().firstOrNull { it.id == playlistId } ?: FakeWorld.public[serviceId]?.get(playlistId)
            ?: throw ProviderException("$displayName: no playlist $playlistId")

    override suspend fun playlists(ctx: Env): List<Playlist> = own().filter { !MusicProvider.isLibrary(it.id) }.map { Playlist(it.id, it.name, it.tracks.size, it.owned, isPublic = FakeWorld.visible[it.id]) }

    override val canSetVisibility: Boolean get() = FakeWorld.visible.isNotEmpty()
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) { FakeWorld.visible[playlistId] = public }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = find(playlistId).let { Playlist(it.id, it.name, it.tracks.size, it.owned) }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.RECENT_ID) return FakeWorld.recent.orEmpty()
        FakeWorld.hold?.let { h ->
            FakeWorld.heldReads.incrementAndGet()
            try { h.await() } finally { FakeWorld.heldReads.decrementAndGet() }
        }
        return synchronized(FakeWorld) { find(playlistId).tracks.filter { it.id !in FakeWorld.hidden } }
    }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? { FakeWorld.holdStart?.await(); return null }

    private fun catalogue(): List<Track> {
        if (movesFiles) return FakeWorld.files!!.toList()
        val gone = FakeWorld.missing[serviceId].orEmpty()
        return Demo.SONGS.indices.map { FakeWorld.song(id, it) }.filter { it.title !in gone } + FakeWorld.extra[serviceId].orEmpty()
    }

    override suspend fun track(ctx: Env, trackId: String): Track? = catalogue().firstOrNull { it.id == trackId }

    override suspend fun offers(ctx: Env, ids: Collection<String>) = FakeWorld.offers.takeIf { it.isNotEmpty() }?.let { o -> ids.associateWith { o[it] ?: com.xlollx.songport.providers.Offer.UNKNOWN } }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (serviceId == "youtube" && synchronized(FakeWorld) { FakeWorld.youtubeSearches-- } <= 0) {
            val renews = com.xlollx.songport.sync.QuotaMeter.renewsAt()
            throw ProviderException(ctx.text("yt_quota_used", displayName, renews), com.xlollx.songport.model.DailyLimit(renews), 403)
        }
        val wanted = Matcher.normalizeTitle(track.title)
        return catalogue().filter { Matcher.normalizeTitle(it.title) == wanted }
    }

    override val searchesTitleOnly: Boolean get() = serviceId == "jellyfin"
    override val scoresAllOfArtist: Boolean get() = serviceId == "jellyfin"
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> =
        if (serviceId == "jellyfin") FakeWorld.extra[serviceId].orEmpty().filter { Matcher.isBy(names, it) } else emptyList()

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val p = FakeWorld.FakePlaylist("new-" + System.nanoTime(), name, mutableListOf())
        synchronized(FakeWorld) { own() += p }
        FakeWorld.madeIn[name] = MusicProvider.folderToMakeIn()
        return Playlist(p.id, p.name, 0)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        synchronized(FakeWorld) {
            if (FakeWorld.addsLeft < tracks.size) throw com.xlollx.songport.model.AddsLimited(tracks.map { it.id }.toSet(), "$displayName: too many requests")
            FakeWorld.addsLeft -= tracks.size
            find(playlistId).tracks += if (FakeWorld.deadOnceIn) tracks.map { it.copy(available = false) } else tracks
        }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val ids = tracks.map { it.id }.toSet()
        synchronized(FakeWorld) { find(playlistId).tracks.removeAll { it.id in ids } }
    }

    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        synchronized(FakeWorld) { val p = find(playlistId); p.tracks.clear(); p.tracks += ordered }
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { find(playlistId).name = name }
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { synchronized(FakeWorld) { own().removeAll { it.id == playlistId } } }

    override fun webSearchUrl(ctx: Env, query: String): String? = null
}
