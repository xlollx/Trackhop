package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry

/**
 * Un servizio musicale. Tutte le operazioni ricevono l'Env della piattaforma (Android o server)
 * per leggere token e impostazioni. Le implementazioni non hanno stato: lo stato vive nell'Env.
 */
interface MusicProvider {
    /** Servizio ("spotify"): le credenziali dell'app e le impostazioni sono per servizio. */
    val serviceId: String
    /** Account: "" = principale, "2", "3"… per gli account aggiuntivi dello stesso servizio. */
    val slot: String get() = ""
    /** Identificativo dell'istanza: token, cache abbinamenti e job puntano a questo. */
    val id: String get() = if (slot.isEmpty()) serviceId else "$serviceId@$slot"
    val displayName: String
    /** Colore ARGB per la UI (chip/badge). */
    val brandColor: Long
    /** Nome della stringa con una breve nota mostrata nella scheda Account. */
    val noteName: String
    /** Se il servizio espone i "brani preferiti" come origine (id speciale LIKED_ID). */
    val supportsLikedSongs: Boolean get() = false
    /** Se si puo' anche scrivere nei "brani preferiti" (sync preferiti -> preferiti). */
    val supportsLikedTarget: Boolean get() = false
    /**
     * The liked songs list every song this app likes there. False where the list leaves some out
     * (YouTube Music lists the songs, not a liked video): read back by a two-way sync, a like it does
     * not list looks like an unlike. A multi sync then takes Liked songs here only as a target that
     * follows (shared/NwayEdit), never as a playlist whose changes reach the others.
     */
    val listsEveryLike: Boolean get() = true
    /**
     * A list of the liked songs that the service cut short shows as such: the service counts them
     * ([likedCount]), the connector itself holds the listing to the server's count, or they all come in
     * one answer. Where neither is so a page left out looks like a few likes taken back, and those pass the
     * engine's own bounds: Liked songs there give and receive in a multi sync, and are not kept equal ([roleOf]).
     */
    val likesComeWhole: Boolean get() = false
    /**
     * [playlistId] is where this service keeps the songs its user likes: [LIKED_ID], or a playlist of its
     * own among the others (Amazon Music). The app marks it with a heart and offers no rename, no delete and
     * no change of visibility there, as the service keeps it; everything else treats it as listed.
     */
    fun isLikes(playlistId: String?): Boolean = playlistId == LIKED_ID
    /** True where the liked songs are one of the service's playlists ([isLikes]), not [LIKED_ID]: another one may bear their name (see [LikesList]). */
    val likesArePlaylist: Boolean get() = false
    /** Album salvati (id speciale ALBUMS_ID) e artisti seguiti (ARTISTS_ID), in lettura e scrittura. */
    val supportsAlbums: Boolean get() = false
    val supportsArtists: Boolean get() = false
    /** Podcast seguiti (PODCASTS_ID), in lettura e scrittura. */
    val supportsPodcasts: Boolean get() = false
    /** Ascolti recenti (RECENT_ID), solo come origine: gli ultimi brani ascoltati, dal piu' recente, senza ripetizioni. */
    val supportsRecent: Boolean get() = false

    /** Se questo id speciale (preferiti, album, artisti) e' disponibile qui, come origine o destinazione. */
    fun supportsLibrary(playlistId: String?, asTarget: Boolean): Boolean = when (playlistId) {
        LIKED_ID -> if (asTarget) supportsLikedTarget else supportsLikedSongs
        ALBUMS_ID -> supportsAlbums
        ARTISTS_ID -> supportsArtists
        PODCASTS_ID -> supportsPodcasts
        RECENT_ID -> !asTarget && supportsRecent
        else -> true
    }

    /**
     * A library list of this service that came with Trackhop 1.18 (TIDAL's liked tracks, Apple Music's
     * favorites and recent plays, YouTube Music's podcasts): [libraryEntries] offers it only with
     * [com.xlollx.songport.Features.v2]. A sync that already uses it reads and writes it as ever.
     */
    fun libraryIsV2(playlistId: String, asTarget: Boolean): Boolean = false

    /** Le voci speciali da mostrare accanto alle playlist. */
    fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> = listOfNotNull(
        Playlist(LIKED_ID, ctx.text("liked_songs")).takeIf { supportsLibrary(LIKED_ID, asTarget) },
        Playlist(ALBUMS_ID, ctx.text("saved_albums")).takeIf { supportsAlbums },
        Playlist(ARTISTS_ID, ctx.text("followed_artists")).takeIf { supportsArtists },
        Playlist(PODCASTS_ID, ctx.text("followed_podcasts")).takeIf { supportsLibrary(PODCASTS_ID, asTarget) },
        Playlist(RECENT_ID, ctx.text("recently_played")).takeIf { !asTarget && supportsRecent },
    ).filter { com.xlollx.songport.Features.libraryOffered(this, it.id, asTarget) }
    /** False per sorgenti locali (file) che non richiedono login. */
    val requiresAuth: Boolean get() = true
    /**
     * Connettore in beta: scritto sulle API documentate del servizio e funzionante nei test, ma
     * usato da poche persone, quindi con piu' probabilita' di incontrare un caso non previsto.
     * La UI lo dichiara e invita a segnalare, invece di lasciarlo scoprire all'utente.
     */
    val beta: Boolean get() = false

    /**
     * Alpha connector: written and covered by offline tests, but not yet tried against real
     * accounts. The UI shows "alpha" where it would show "beta", with a note asking to try it on a
     * test playlist first and to report problems. Takes the place of [beta] where both are set.
     */
    val alpha: Boolean get() = false

    /**
     * Experimental connector: it talks to a service through an interface its maker does not document
     * (Synology Audio Station), so its writing in particular may not work on every setup. The UI says
     * "Experimental" where it would say "alpha" or "beta", with a note. Takes the place of both.
     */
    val experimental: Boolean get() = false
    /** Not on a public API of the service, though its sign-in is not a web page's: said, and listed, with the web connectors. */
    val unofficial: Boolean get() = false
    /** Name of the string that says what [experimental] means for this service, where it is shown. */
    val experimentalNoteName: String get() = "experimental_note"

    /**
     * Quale strada verso il servizio e' questa, quando ce n'e' piu' d'una: la piu' semplice (accesso
     * sul sito, nessuna chiave, interfaccia non ufficiale) o quella ufficiale (API con chiave propria).
     * Null = c'e' una strada sola e non serve dirlo.
     */
    val route: Route? get() = null
    /** Una riga che spiega la strada, mostrata nella scelta del servizio. */
    val routeNoteName: String? get() = null
    /** Le varianti dello stesso servizio (API e web) si raggruppano sotto questo nome. */
    val familyName: String get() = displayName
    /** Its chip in "Which service?" (see [ServiceCatalog]): override here, or add a line there. */
    val category: ServiceCatalog.Category get() = catalogInfo.category
    /** Other names the chooser's search finds it by ("Navidrome" for Subsonic, "Plexamp" for Plex). */
    val aliases: List<String> get() = catalogInfo.aliases
    /** What "Which service?" knows of it: its line in [ServiceCatalog], or its own where a build without the connector must not name it. */
    val catalogInfo: ServiceCatalog.Info get() = ServiceCatalog.info(serviceId)

    enum class Route { EASY, OFFICIAL }

    /** False per le sorgenti in sola lettura (Last.fm, ListenBrainz): mai come destinazione. */
    val canWrite: Boolean get() = true
    /** False where a new playlist cannot be made through the API: read-only sources (ListenBrainz, SoundCloud). */
    val canCreatePlaylists: Boolean get() = true
    /** True se ha senso collegare piu' account dello stesso servizio. */
    val supportsMultipleAccounts: Boolean get() = requiresAuth

    /**
     * Milliseconds the service needs between two tracks added to [playlistId], when it adds them one
     * at a time on purpose when the job keeps the source order (Spotify's liked songs, see
     * [MusicProvider.OrderedAdds]): the editor and the engine warn that a big first sync is slow.
     * 0 for a normal target.
     */
    fun addSpacingMs(playlistId: String): Long = 0
    /**
     * When each of [tracks], songs of [playlistId] as [MusicProvider.tracks] lists them, was liked, by id: only
     * where the service says so of a like. The day a file came to the library, or a song into a playlist, is
     * another day: such a song is not in the answer.
     */
    fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>): Map<String, Long> = emptyMap()

    /**
     * Above 0 where [addTracks] into Liked songs hands the service the day a song was liked ([Track.addedAt]):
     * the milliseconds two likes need between them to keep their order there. 0: the service takes no day, or
     * refused it once ([LikeDates]).
     */
    fun likeDateStep(ctx: Env): Long = 0
    /** The service is known to put a like at its day, for this account: what the options say. */
    fun takesLikeDates(ctx: Env): Boolean = likeDateStep(ctx) > 0
    /** Dominio su cui l'utente fara' davvero il login (mostrato prima di aprire il browser). */
    val authDomain: String? get() = null
    /** Pagina del servizio dove revocare l'accesso all'app. */
    val revokeUrl: String? get() = null

    /**
     * False se l'API del servizio non permette di togliere brani da una playlist
     * (es. Apple Music: si possono solo aggiungere). Le sync con "rispecchia rimozioni"
     * verso questi servizi aggiungono soltanto, e lo segnalano nel report.
     */
    val canRemoveTracks: Boolean get() = true

    /**
     * What keeps [playlistId] (null: a playlist still to be made) from being written, emptied of a song
     * or read back, for this account, beyond the flags above: see [roleOf], the only one to read it.
     * From what is kept on the device; the service is never asked.
     */
    fun limits(ctx: Env, playlistId: String?): PlaylistLimits = PlaylistLimits.NONE

    /**
     * True when the service says which entries of a playlist it can no longer play (Spotify, Deezer,
     * TIDAL, Apple Music library, YouTube, YouTube Music): the "Unplayable tracks" tool works here.
     * Personal servers and Amazon Music do not say, and the tool says so instead of guessing.
     */
    val detectsUnplayable: Boolean get() = false

    /**
     * The entries of [playlistId] the service cannot play now, in playlist order with their
     * position. Default: whatever [tracks] marked with [Track.available] false. A service that
     * offers its own playable version in place of a dead entry (Spotify's relinking) hands it over
     * in [UnplayableEntry.relinked].
     */
    suspend fun unplayable(ctx: Env, playlistId: String): List<UnplayableEntry> =
        tracks(ctx, playlistId).withIndex().filter { it.value.available == false }.map { UnplayableEntry(it.value, it.index) }

    /** [tracks] itself marks the songs of [playlistId] that no longer play: whoever reads it knows, and [unplayable] has nothing to ask. */
    fun listsUnplayable(playlistId: String): Boolean = detectsUnplayable

    /** What a listing says that tells a song the service changed inside an entry from one a person took out and put in (sync/SongSwaps). */
    enum class EntryProof {
        /** [Track.itemId] is the entry's own, and stays when the song in it changes. */
        ENTRY_ID,
        /** [Track.addedAt] is when the song was put in this playlist, and Trackhop itself never writes an older one. */
        ADDED_DATE,
        /** Neither: nobody can tell. */
        NONE,
    }
    fun entryProof(playlistId: String): EntryProof = EntryProof.NONE

    /** Putting a playlist's tracks in a given order, where the API has a move: Spotify, YouTube Music, Deezer. */
    val canReorder: Boolean get() = false
    /** The moves came with Trackhop 1.18 (TIDAL, YouTube): offered only with [com.xlollx.songport.Features.v2]. */
    val reorderIsV2: Boolean get() = false
    /**
     * True where [reorderTracks] may send the playlist's whole list of songs instead of moving each one:
     * a song missing from its lists would leave the playlist, so it is only called with a listing known
     * to be whole ([com.xlollx.songport.sync.WholeList]).
     */
    val reorderWritesWhole: Boolean get() = false
    /** With [reorderWritesWhole]: whether that holds for a playlist listed as [current] (else each song is moved, or the connector itself keeps what the listing lacks). */
    fun orderDropsUnlisted(current: List<Track>): Boolean = reorderWritesWhole
    /**
     * With [reorderWritesWhole]: the one call carries the order alone (Deezer, iBroadcast), on a playlist that keeps
     * the songs it has: the service is not asked to put songs in or take them out. Where this is false the call is the
     * playlist written again, and a tool does not do that only to change its order (sync/PlaylistOrder).
     */
    val ordersAlone: Boolean get() = false
    /** True where every move takes a good part of a daily limit (YouTube, 50 units each): a tool then leaves its tracks at the end, and says so. */
    val movesCostQuota: Boolean get() = false
    /** [current] as the playlist lists it now, [ordered] the same tracks in the wanted order (ids and item ids as listed). */
    suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {}

    /**
     * Putting a picture on a playlist of one's own, where the service lets a client do it: Spotify
     * (both routes), YouTube (Data API), YouTube Music, SoundCloud, TIDAL (likely refused: see
     * [TidalProvider.setPlaylistCover]), Jellyfin, Emby, Plex.
     */
    val canSetCover: Boolean get() = false
    /** Covers here came with Trackhop 1.18: a sync sets them only with [com.xlollx.songport.Features.v2]. */
    val coverIsV2: Boolean get() = false
    /**
     * [jpeg]: square, 360 to 640 px, at most 190 KB ([com.xlollx.songport.sync.Covers]), which every
     * service above takes. A failure throws: the caller logs it and goes on, a cover never fails a sync.
     */
    suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) {}

    /** Rinominare ed eliminare le proprie playlist: dove l'API lo permette (Apple Music e Amazon no). */
    val canRenamePlaylists: Boolean get() = canWrite && canCreatePlaylists
    val canDeletePlaylists: Boolean get() = canRenamePlaylists
    /** Making a playlist public or private, where the service has the notion and lets a client set it. */
    val canSetVisibility: Boolean get() = false
    /** The service has a third state, neither public nor private: only whoever has the address opens it ([openPlaylistByLink]). */
    val canOpenByLink: Boolean get() = false

    /**
     * Reading and changing the description of a playlist that already exists: [playlistDescription]
     * and [setDescription] both work. Only these services get "Synced with Trackhop" added to a
     * playlist the sync did not make (see [com.xlollx.songport.sync.Signature]): Spotify, YouTube,
     * TIDAL, Deezer, Plex. The others take a description only when the playlist is made, or not at all.
     */
    val canSetDescription: Boolean get() = false

    /** The longest description the service takes, in characters; 300 where it does not say (Spotify's own limit, and the safe one). */
    val descriptionLimit: Int get() = 300

    /**
     * Whether [text] is a description the service takes whole. A text that does not fit is never
     * shortened: the sentence is not added instead (see [com.xlollx.songport.sync.Signature]).
     */
    fun takesDescription(text: String): Boolean = text.length <= descriptionLimit

    /**
     * The description [playlistId] has now, as the service gives it; null when it cannot be told (the
     * playlist could not be read, the answer was not the playlist's): never "", which is a playlist
     * with none. A description is only ever written over one that was read.
     */
    suspend fun playlistDescription(ctx: Env, playlistId: String): String? = null

    /**
     * [raw], as [playlistDescription] gave it, as the text the person wrote, to put back whole with a
     * line after it; null where it cannot be told apart from markup (the playlist is then left as it is).
     */
    fun writableDescription(raw: String): String? = raw

    /** Replaces the description of [playlistId] with [description] ("" takes it away). Failures throw. */
    suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        throw com.xlollx.songport.model.ProviderException(ctx.text("error_manage_unsupported", displayName))
    }

    /**
     * Istruzioni per far usare all'utente le proprie credenziali. Null = non applicabile
     * (il ponte a file non ha nulla da configurare).
     */
    val setupGuide: SetupGuide? get() = null

    /** Servizi che passano da un'app compagna: dove scaricarla quando manca (null = non applicabile). */
    val installUrl: String? get() = null
    /** Testo mostrato al posto del generico "serve una chiave" quando il servizio non e' configurato. */
    val notConfiguredName: String? get() = null
    /** True se [search] usa l'ISRC del brano quando c'e' (Spotify, Apple Music, TIDAL, Deezer): vale la pena procurarglielo. */
    val searchesByIsrc: Boolean get() = false
    /**
     * True for a personal server whose files can carry MusicBrainz tags (Navidrome and other Subsonic
     * servers, Jellyfin, Emby, Plex): [search] then takes a track's [Track.mbids] and answers with the
     * file tagged with one of them, and the candidates it lists carry their own.
     */
    val matchesByMbid: Boolean get() = false
    /**
     * True when [search] asks the service for the title alone and leaves the artists to the scoring
     * (Jellyfin, Emby, Plex): asking again with other artists would only repeat the same requests.
     */
    val searchesTitleOnly: Boolean get() = false
    /**
     * Every song the server has by the artist called one of [names] (the likeliest first), whatever its
     * title, songs on others' albums included where the server tells them: what a sync and the manual
     * search look through when a search by title brings nothing close (#220). The caller reads an
     * artist once in a run. Empty where the service has no such list, or no such artist.
     */
    suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = emptyList()
    /**
     * True where a sync scores every one of the [artistSongs] (Jellyfin and Emby, whose search has done
     * so since #57), not only those a search by title would bring ([com.xlollx.songport.sync.Matcher.wouldFind]).
     */
    val scoresAllOfArtist: Boolean get() = false
    /**
     * True for a personal server whose search answers carry each song's file path ([Track.path]:
     * Subsonic, Jellyfin, Emby, Plex): a source song with a path of its own (an iTunes library) is
     * then also looked for by its file's name, and the same file is the song (#103, sync/PathMatch).
     */
    val matchesByPath: Boolean get() = false

    /**
     * Every song of the server's library, each with the MusicBrainz recording ids its file is tagged
     * with ([Track.mbids]): for the "songs without MusicBrainz tags" report. [onProgress] gets the
     * songs read so far. Only where [matchesByMbid]; nothing is ever written.
     */
    suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit = {}): List<Track> = emptyList()

    /** What the server lets Trackhop do with lyrics (Tools › Synced lyrics, 1.18): see [LyricsSupport]. */
    val lyricsSupport: LyricsSupport get() = LyricsSupport.NONE

    /**
     * Every song of the server's library, each with whether the server has lyrics for it and its file's
     * path where the server reports one: for the "songs without lyrics" report. Read only; only where
     * [lyricsSupport] is REPORT_ONLY, SERVER_API or SIDECAR. [onProgress] gets the songs read so far.
     */
    suspend fun lyricsSongs(ctx: Env, onProgress: (Int) -> Unit = {}): List<LyricsSong> = emptyList()

    /**
     * Hands [text] to the server as [track]'s lyrics, synced (LRC) or plain: only where [lyricsSupport]
     * is SERVER_API. Asks first whether the song has lyrics now: then nothing is written and the answer
     * is false. Never replaces or deletes lyrics.
     */
    suspend fun saveLyrics(ctx: Env, track: Track, text: String, synced: Boolean): Boolean =
        throw com.xlollx.songport.model.ProviderException("$displayName: lyrics cannot be added through its API")

    /** Ricerche in parallelo tollerate dal servizio (1 per le interfacce web non ufficiali, che bloccano le raffiche). */
    val searchParallelism: Int get() = 4
    /**
     * The lock the connector holds while it lists a whole playlist, shared by the connectors that name
     * the same one: two such reads run one after the other, the second waiting for the first (see
     * [com.xlollx.songport.sync.ServiceReads], which says who holds it). Null: reads run side by side.
     */
    val readGate: String? get() = null
    /**
     * True when many syncs reaching the service at once can be turned away (the services that take
     * searches one or two at a time): the Syncs screen suggests spreading their times (issue #56).
     */
    val spreadSchedules: Boolean get() = searchParallelism < 4
    /** Pause after each real search (ms): for services that block a burst of searches for hours. */
    val searchSpacingMs: Long get() = 0
    /** True se il servizio passa da un'app plugin installata a parte (vedi BridgePlugin). */
    val pluginBased: Boolean get() = false
    /**
     * True for a source reached only through a pasted public link (SoundCloud): nothing to add or
     * sign in to, so it stays out of the service list and appears where a link is pasted.
     */
    val linkOnly: Boolean get() = false

    /** True se questa build (o le impostazioni utente) hanno le credenziali per il servizio. */
    fun isConfigured(ctx: Env): Boolean

    /** True se le credenziali in uso sono quelle inserite dall'utente e non quelle della build. */
    fun usesOwnCredentials(ctx: Env): Boolean = false
    fun isConnected(ctx: Env): Boolean
    fun accountName(ctx: Env): String?

    /** Nome da mostrare: quello scelto dall'utente per il connettore, altrimenti il servizio (e l'account). */
    fun label(ctx: Env): String =
        Providers.customName(id) ?: if (slot.isEmpty()) displayName else "$displayName · ${accountName(ctx) ?: slot}"

    /**
     * Avvia il login. Default: OAuth nel browser (vedi OAuthProvider); Apple Music usa una
     * schermata dedicata con MusicKit JS.
     */
    fun startAuth(ctx: Env)

    /**
     * Renews this account's session now, so it stays in use (the twice-daily keep-alive, "Reconnect"):
     * see [KeepAlive]. Null for a connector with no session to keep (a link source, a local server
     * signed in with a password, a connector whose renewal runs elsewhere).
     */
    suspend fun keepAlive(ctx: Env): KeepAlive? = null
    /** Completa il login con i parametri del redirect (query + fragment). Solo per i flussi browser. */
    suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String)
    fun disconnect(ctx: Env)

    suspend fun playlists(ctx: Env): List<Playlist>
    suspend fun tracks(ctx: Env, playlistId: String): List<Track>
    /** Candidati per un brano di un altro servizio: prima per ISRC (se supportato), poi per testo. */
    suspend fun search(ctx: Env, track: Track): List<Track>
    /**
     * [search] for [track] on its way to [playlistId] here (null: a playlist still to be made). The
     * same as [search] unless the service searches another catalogue for another target: on Amazon
     * Music an album is looked for among albums only for the saved albums, as a playlist takes songs.
     */
    suspend fun searchFor(ctx: Env, track: Track, playlistId: String?): List<Track> = search(ctx, track)
    suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist
    suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>)

    /**
     * [addTracks], answering which of [tracks] the service did not add because, it says, the
     * playlist already holds them. Amazon Music refuses such a track (DUPLICATE_TRACK) even when its
     * playlist listing leaves the entry out: the sync then counts it as present, not added, and
     * remembers it, instead of adding it again on every run. Default: every track added, none reported.
     */
    suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        addTracks(ctx, playlistId, tracks)
        return emptySet()
    }

    /**
     * True where [tracks] can list an entry by its id alone, with an empty title (Amazon Music, for
     * a track it describes only in part). A Mirror sync matches such an entry by id and never
     * removes it on a guess: what it is cannot be told.
     */
    val listsUntitledEntries: Boolean get() = false
    suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>)
    /** How many entries of [playlistId], as last read by [tracks], are not songs and were left out; 0 where the service keeps no such things among them. */
    fun notSongs(ctx: Env, playlistId: String): Int = 0

    /**
     * True where [removeTracks] takes out the one entry a track names by its [Track.itemId] and
     * leaves the other copies of the same track in place (YouTube, TIDAL, Plex, Subsonic). Where a
     * removal is by track id every copy goes: a sync then never removes a duplicate by itself.
     */
    val removesSingleEntry: Boolean get() = false

    /**
     * The entries of [playlistId] that hold [tracks] (by id), as [tracks] lists them: with the entry
     * id a removal needs, which a search result lacks. Every entry read on the way also goes to
     * [seen], for the caller to remember. Default: the whole playlist. A service that reads in pages
     * stops as soon as each of [tracks] has turned up, so further copies may be left out.
     */
    suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit = {}): List<Track> {
        val ids = tracks.mapTo(HashSet()) { it.id }
        return tracks(ctx, playlistId).also(seen).filter { it.id in ids }
    }

    /**
     * True where an entry read a few minutes ago still names that same entry or one that is gone,
     * never another: removal by a lasting entry id (YouTube, TIDAL, Qobuz) or by the track itself
     * (Spotify, Deezer). The review screen may then remove with the entries the last sync read,
     * without reading the playlist again. False where an entry is a position, which moves when the
     * playlist changes (Subsonic, Lyrion).
     */
    val keepsEntryIds: Boolean get() = false

    /**
     * [removeTracks], answering which of [tracks] (by id) the playlist still lists after the
     * removal the service said it made. Amazon Music answers a removal by cursor with the playlist's
     * id whether or not the entry went: the sync then counts such a track as not removed and leaves
     * it alone for a while, instead of "removing" it again on every run. Default: every track removed.
     */
    suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        removeTracks(ctx, playlistId, tracks)
        return emptySet()
    }
    suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        throw com.xlollx.songport.model.ProviderException(ctx.text("error_manage_unsupported", displayName))
    }
    suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        throw com.xlollx.songport.model.ProviderException(ctx.text("error_manage_unsupported", displayName))
    }
    suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        throw com.xlollx.songport.model.ProviderException(ctx.text("error_manage_unsupported", displayName))
    }
    /** Lets whoever has [playlistId]'s address open it, without listing it anywhere ([canOpenByLink]). */
    suspend fun openPlaylistByLink(ctx: Env, playlistId: String) {
        throw com.xlollx.songport.model.ProviderException(ctx.text("error_manage_unsupported", displayName))
    }
    /** [playlistId] with who can open it ([Playlist.isPublic], [Playlist.byLink]) as the service says now; null when it does not list it. */
    suspend fun playlistReach(ctx: Env, playlistId: String): Playlist? = playlists(ctx).firstOrNull { it.id == playlistId }

    /**
     * La pagina di ricerca del servizio per [query], nel suo sito o nella sua app (i link si aprono
     * nell'app quando e' installata): dalla revisione l'utente cerca il brano li', ne copia il link e
     * lo incolla. Null per i servizi senza una ricerca pubblica (server personali, file).
     */
    fun webSearchUrl(ctx: Env, query: String): String? = null

    /**
     * Whether [webSearchUrl] leads anywhere for this account: screens decide up front whether to offer
     * "Open in <service>", so a personal server without a web search shows no button that does nothing.
     */
    fun hasWebSearch(ctx: Env): Boolean = webSearchUrl(ctx, "x") != null

    /**
     * The public page of a track on this service, for "open it there": built from the id, no
     * request. Null where there is no such page (personal servers, files).
     */
    fun trackUrl(ctx: Env, trackId: String): String? = com.xlollx.songport.sync.TrackLinks.url(serviceId, trackId)

    /**
     * Ricerca su un catalogo piu' largo del servizio (per YouTube Music i video di YouTube, che una
     * playlist accetta comunque). Usata solo quando [search] non ha dato nulla di accettabile; vuota
     * per i servizi che non hanno un catalogo del genere.
     */
    suspend fun searchWide(ctx: Env, track: Track): List<Track> = emptyList()

    /** A song and its video are two entries of this catalogue, and [ofMedia] tells them apart: a sync to it may prefer one ([com.xlollx.songport.model.MatchPolicy.media]). */
    val hasVideos: Boolean get() = false

    /**
     * The videos, or with [video] false the songs, that this service has for [track], where [found] is what
     * [search] brought for it. It may ask the service once more. Only read to choose between entries of the same song.
     */
    suspend fun ofMedia(ctx: Env, track: Track, found: List<Track>, video: Boolean): List<Track> = emptyList()

    /**
     * Un brano di cui si conosce solo l'id (da un link incollato nella revisione), con titolo e
     * artisti se il servizio permette di leggerli; null quando non li puo' leggere: il brano si
     * aggiunge comunque, e' l'id che serve.
     */
    suspend fun track(ctx: Env, trackId: String): Track? = null

    /**
     * Liked songs as the service counted them when [tracks] last listed them ([LIKED_ID]) in this
     * process: the total it gives, and the entries of that listing the connector could not read
     * ([LikedCount]). Null where it gives no total, or they were not listed yet. A two-way sync takes
     * a song gone from that list for an unlike only when the songs listed and the skipped entries make
     * the total: a shorter listing left a page out (see SyncEngine).
     */
    suspend fun likedCount(ctx: Env): LikedCount? = null

    /**
     * The entries the last [tracks] of [playlistId] in this process found and could not give: rows a
     * page shows that the connector cannot read, and those of the pages after one that came back with
     * none (Last.fm's public pages). 0 for a whole listing, and wherever the connector cannot tell.
     * A sync that removes takes a source short of them for one that answered short of its count
     * (SyncEngine, sourceShortOf): the songs left out are on the service, and are not taken off the
     * target. A sync that only adds goes on with what was listed.
     */
    fun leftOut(playlistId: String): Int = 0

    /**
     * True for a service that may give a list in parts, another part at each reading (Anghami): what a sync
     * did not get this time ([leftOut]) it may get the next, and the person is told so, in a sync that only adds too.
     */
    val givesInParts: Boolean get() = false

    /**
     * The account owner's own audio files among the entries the last [tracks] of [playlistId] in this
     * process read (Spotify's "local files"), each with its place. Never part of [tracks]: only a sync
     * from this playlist to another service takes them, as songs to look for there (see
     * [com.xlollx.songport.sync.OwnFiles]). Empty wherever a service has none.
     */
    fun ownFiles(playlistId: String): List<com.xlollx.songport.sync.OwnFile> = emptyList()

    /**
     * True for a source nobody at Trackhop has tried (a do-it-yourself service): what it no longer lists is taken off a target only once the
     * user saw it in a preview and said so, in a Mirror too. The engine holds such removals like the others it cannot confirm.
     */
    val removalsAsk: Boolean get() = false

    /**
     * The entries of [playlistId] that the last [tracks] in this process left out because nobody can play
     * them any more, and that its count still holds: their track ids, one for each entry. Empty where there
     * are none, or the service does not say which they are. In a multi sync no such song is taken for removed.
     */
    fun stillCounted(playlistId: String): List<String> = emptyList()

    /**
     * As the last [tracks] left them: entries of [playlistId] the service counts and that are no songs of
     * its catalogue (the user's own files on Spotify), or that nobody can play any more ([stillCounted]).
     * They are not missing from a listing without them. None for the liked songs, whose count
     * ([likedCount]) is taken without the entries skipped.
     */
    fun unlisted(playlistId: String): Int = stillCounted(playlistId).size + if (playlistId == LIKED_ID) 0 else ownFiles(playlistId).size

    /**
     * The list is worked out here, from rules over other lists ([RulesProvider]): a rule changed, or a list
     * behind it emptied, makes it short at once. A sync that removes asks first, however small the target.
     */
    val worksOutItsList: Boolean get() = false

    /** The playlists [playlistId] is made from, for a source that [worksOutItsList]; empty for every other. */
    fun readsFrom(ctx: Env, playlistId: String): List<com.xlollx.songport.model.PlaylistRef> = emptyList()

    /** The songs that may belong to the playlist [listed] (what [tracks] gave this very run: another may read it meanwhile) and it could not say. Never added, never a reason to remove one. */
    fun undecided(listed: List<Track>): List<Track> = emptyList()

    /** What the person should know of [listed], as [tracks] gave it: lines for the run's report. */
    fun readNotes(ctx: Env, listed: List<Track>): List<String> = emptyList()

    /**
     * Songs [playlistId] held and lacks because this app wrote it again and never got to them, as the
     * last [tracks] left it: nobody took them off. A sync adds them again and removes nothing for them.
     * Each goes from here once it is listed again or added.
     */
    fun neverWritten(ctx: Env, playlistId: String): Set<String> = emptySet()

    /**
     * What the service says now of the song [trackId], asked by its own single-track lookup ([Offer]);
     * null where it has none. Throws when it could not be asked (the network, a limit): nothing follows
     * from that. A song gone from Liked songs is taken for an unlike only when the service still offers
     * it: one it no longer offers may simply have left the list (see SyncEngine).
     */
    suspend fun offer(ctx: Env, trackId: String): Offer? = null

    /**
     * The same of several songs, where the service can be asked about them together or has another way to say whether a
     * song plays (sync/PlaysAgain): each of [ids] with its word, [Offer.UNKNOWN] where it says nothing of it. Null: no
     * such way, and [offer] or [track] is asked one by one. Throws when it could not be asked.
     */
    suspend fun offers(ctx: Env, ids: Collection<String>): Map<String, Offer>? = null

    /** Nome (e conteggio) di una playlist di cui si conosce solo l'id, es. da un link incollato. */
    suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = Playlist(playlistId, playlistId)

    /**
     * Un segno che cambia quando cambia il contenuto (lo snapshot id di Spotify, il checksum di
     * Deezer, una data di modifica; per i preferiti il totale e l'ultimo aggiunto), o null dove il
     * servizio non ne offre uno affidabile. Le sync programmate saltano il giro quando nessuno dei
     * due lati e' cambiato dall'ultima volta: una chiamata al posto di decine.
     */
    suspend fun playlistVersion(ctx: Env, playlistId: String): String? = null

    /**
     * True se questa playlist e' leggibile adesso. Di default richiede l'account collegato;
     * le playlist pubbliche del catalogo Apple Music si leggono anche senza login.
     */
    fun canRead(ctx: Env, playlistId: String): Boolean = isConnected(ctx)

    /** Ricostruisce i campi nativi (es. URI) di un brano noto solo per id (dalla cache abbinamenti). */
    fun rehydrate(track: Track): Track = track

    /**
     * A personal server whose song ids change under us: a library scanned again or imported anew
     * gives its songs new ids (Navidrome, Jellyfin, Plex), and the matches saved before point to
     * songs it no longer has. The engine checks them before use ([lostIds]) and after adding (#95).
     */
    val losesIds: Boolean get() = false

    /**
     * Of [ids], songs this account gave before, the ones it no longer knows; null where the service
     * cannot tell. Asked of a [losesIds] service only, a few ids at a time.
     */
    suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? = null

    /**
     * The ids of an addition this service refused may be songs it no longer has under them: every
     * [losesIds] server, and a catalogue that gives an album released again new track ids while the
     * old ones go (Qobuz, log of 18/12/2026: "You must pass at least one parameter when using an
     * IN() condition" for each song of such an album, all saved matches). Those ids are asked about
     * ([lostIds]), the gone ones forgotten and their songs searched again in the same run. Unlike
     * [losesIds], nothing is checked before adding and the target is never written anew.
     */
    val checksIdsAtWrite: Boolean get() = losesIds

    /**
     * After an addition refused for an id this service no longer offers ([checksIdsAtWrite]), and a
     * search that finds [source] under no other id: the songs of the other editions of [source]'s
     * album, as this service lists them ([lostId]: the refused track's id, which tells its own
     * edition). For a catalogue that keeps one edition out of a country while its search still gives
     * only that one (Qobuz, 18/12/2026). Asked at write time only, never while planning: what comes
     * back is scored against [source] as a search's results are, with what each step gave for the
     * log. Nothing where the service cannot tell.
     */
    suspend fun otherEditions(ctx: Env, source: Track, lostId: String): com.xlollx.songport.sync.OtherEditions.Found = com.xlollx.songport.sync.OtherEditions.Found.NONE

    /**
     * An album's id in a link only this service's connector reads ([albumTracks] lists it), pasted
     * in the review: its songs are matched against every song still to fix. Null when [text] is none.
     */
    fun albumLink(text: String): String? = null

    /** The tracks of the album [albumId] ([albumLink]); empty where the service cannot list one. */
    suspend fun albumTracks(ctx: Env, albumId: String): List<Track> = emptyList()

    /**
     * [lostIds] from the service's own look at each track ([offer]): the ones it says it no longer
     * offers. Null when it cannot tell (no lookup). A failed lookup fails the whole answer.
     */
    suspend fun lostByOffer(ctx: Env, ids: Collection<String>): Set<String>? {
        val out = LinkedHashSet<String>()
        for (id in ids) if ((offer(ctx, id) ?: return null) == Offer.UNAVAILABLE) out += id
        return out
    }

    /**
     * When a personal server last scanned its library or took in new songs (epoch ms), where its API
     * says so in one light call; null where it cannot tell. A song missed there before that is
     * searched again (#103). May throw: the engine then keeps its misses as they are.
     */
    suspend fun lastScan(ctx: Env): Long? = null

    /** A personal server that can be asked to read its files again ([startScan]); the songs just put there are listed after it. */
    val canStartScan: Boolean get() = false

    /** Asks the server to read its files again; false when it takes this from an administrator only. */
    suspend fun startScan(ctx: Env): Boolean = false

    /** Whether the server is reading its files now; null where it cannot tell. */
    suspend fun scanRunning(ctx: Env): Boolean? = null

    /**
     * Writes [playlistId] anew with [tracks] alone, in their order: entries that lead to no song any
     * more (a [losesIds] server's old ids) go with it. False where the service cannot.
     */
    suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean = false

    /**
     * In the coroutine context while a sync job that keeps the source order adds tracks: a service
     * that lists by the second of saving (Spotify's liked songs) then saves one track a second, in
     * order. Without it, the same tracks go in batches at full speed, in no guaranteed order. The
     * engine also moves a target into the source's order inside it ([reorderTracks]): the services
     * whose moves cost (TIDAL one request each, YouTube quota) move only then. "Unplayable tracks" asks
     * for its few moves inside it too, but not where they cost quota ([movesCostQuota]).
     */
    object OrderedAdds : kotlin.coroutines.CoroutineContext.Element {
        object Key : kotlin.coroutines.CoroutineContext.Key<OrderedAdds>
        override val key: kotlin.coroutines.CoroutineContext.Key<*> get() = Key
    }

    /**
     * A read that wants the playlist as it is now: a connector that keeps listings for a while (the
     * Bridge's, two minutes) reads it again instead. Run [tracks] inside it ("Start over" on the poster).
     */
    object FreshRead : kotlin.coroutines.CoroutineContext.Element {
        object Key : kotlin.coroutines.CoroutineContext.Key<FreshRead>
        override val key: kotlin.coroutines.CoroutineContext.Key<*> get() = Key
    }

    /**
     * An add that takes something else out once it is in ("Unplayable tracks"): a service that answers yes and names
     * the tracks it passed over (TIDAL) then fails with them ([com.xlollx.songport.model.TracksRefused]).
     */
    object EachAdded : kotlin.coroutines.CoroutineContext.Element {
        object Key : kotlin.coroutines.CoroutineContext.Key<EachAdded>
        override val key: kotlin.coroutines.CoroutineContext.Key<*> get() = Key
    }

    /** Whether this connector can say which folder each playlist is in ([playlistFolders]). */
    val readsFolders: Boolean get() = false

    /**
     * The folders of the account's playlists. Asked for by the pages that show them and by the folders kept in
     * sync, never by [playlists]: no sync depends on it. Null where the connector has no way to say (a Bridge older than it).
     */
    suspend fun playlistFolders(ctx: Env): FolderMap? = null

    /** [of]: by the playlist's id, the folders it is in, the outermost first; not there: it is in none. [whole] false: the service gave a part. */
    class FolderMap(val of: Map<String, List<com.xlollx.songport.model.PlaylistFolder>>, val whole: Boolean = true)

    /** Whether this connector can list the playlists of anybody's public profile now ([publicProfile]). */
    fun readsProfiles(ctx: Env): Boolean = false

    /**
     * The public playlists the profile [id] made, not those it follows of others. [id]: as a link of it says it
     * ([com.xlollx.songport.sync.PublicProfiles]) or as this gave it back. Only a call the service documents, or one a
     * connector of ours uses already, is behind it.
     */
    suspend fun publicProfile(ctx: Env, id: String): com.xlollx.songport.sync.PublicProfile = throw com.xlollx.songport.model.ProviderException("$displayName: its profiles cannot be read")

    /** Whether [createPlaylist] can make the playlist inside a folder ([InFolder]), making the folder where it is missing. */
    val makesFolders: Boolean get() = false

    /**
     * In the coroutine context of a run whose target may still have to be made: the folders to make it in, by name,
     * the outermost first. A service without folders does not look, and one that refuses makes the playlist outside them.
     */
    class InFolder(val names: List<String>) : kotlin.coroutines.CoroutineContext.Element {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<InFolder>
        override val key: kotlin.coroutines.CoroutineContext.Key<*> get() = Key
    }

    companion object {
        /** The folders to make a playlist in; empty: at the top of the library. */
        suspend fun folderToMakeIn(): List<String> = kotlin.coroutines.coroutineContext[InFolder]?.names.orEmpty()

        /** Runs [block], a run of [job], so that a playlist it makes goes in the folder the job names. */
        suspend fun <T> madeWhere(job: com.xlollx.songport.model.SyncJob, block: suspend () -> T): T =
            if (job.target.folders.isEmpty() || job.target.playlistId != null) block()
            else kotlinx.coroutines.withContext(InFolder(job.target.folders)) { block() }

        /** True inside [EachAdded]. */
        suspend fun wantsEachAdded(): Boolean = kotlin.coroutines.coroutineContext[EachAdded.Key] != null

        /** True inside [OrderedAdds]. */
        suspend fun addsInOrder(): Boolean = kotlin.coroutines.coroutineContext[OrderedAdds.Key] != null

        /** True inside [FreshRead]. */
        suspend fun readsFresh(): Boolean = kotlin.coroutines.coroutineContext[FreshRead.Key] != null

        /**
         * [findEntries] for a playlist read by offset, [size] entries a page ([page] answers one page
         * and the playlist's total): the first page, then from the last page back, where a sync adds
         * its tracks. Stops as soon as each of [tracks] has turned up.
         */
        suspend fun entriesByOffset(
            tracks: List<Track>, size: Int, seen: (List<Track>) -> Unit,
            page: suspend (offset: Int) -> Pair<List<Track>, Int>,
        ): List<Track> {
            val ids = tracks.mapTo(HashSet()) { it.id }
            val missing = HashSet(ids)
            val out = ArrayList<Track>()
            suspend fun read(offset: Int): Int {
                val (entries, total) = page(offset)
                seen(entries)
                entries.filter { it.id in ids }.forEach { out += it; missing -= it.id }
                return total
            }
            val total = read(0)
            var offset = (total - 1) / size * size
            while (missing.isNotEmpty() && offset >= size) {
                read(offset)
                offset -= size
            }
            return out
        }

        /**
         * [find], a quick route that may be missing (an older Bridge does not know it) or fail: then
         * [whole], the whole playlist read as before. Never a failed removal because of the quick route.
         */
        suspend fun entriesOrWhole(ctx: Env, tag: String, find: suspend () -> List<Track>, whole: suspend () -> List<Track>): List<Track> =
            try {
                find()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ctx.log(tag, "entries not found the quick way (${e.message?.take(120)}): reading the whole playlist")
                whole()
            }

        /** [findEntries] for a playlist read page after page: [next] answers a page (null: the first) and the next one's key, null at the end. */
        suspend fun entriesInPages(
            tracks: List<Track>, seen: (List<Track>) -> Unit,
            next: suspend (key: String?) -> Pair<List<Track>, String?>,
        ): List<Track> {
            val ids = tracks.mapTo(HashSet()) { it.id }
            val missing = HashSet(ids)
            val out = ArrayList<Track>()
            var key: String? = null
            do {
                val (entries, following) = next(key)
                seen(entries)
                entries.filter { it.id in ids }.forEach { out += it; missing -= it.id }
                key = following
            } while (key != null && missing.isNotEmpty())
            return out
        }

        /** [likeDates] of a service whose listing of Liked songs has the day of each like in [Track.addedAt]. */
        fun datesOf(playlistId: String, tracks: List<Track>): Map<String, Long> =
            if (playlistId != LIKED_ID) emptyMap() else tracks.filter { it.addedAt > 0 }.associate { it.id to it.addedAt }

        const val LIKED_ID = "__liked__"
        const val ALBUMS_ID = "__albums__"
        const val ARTISTS_ID = "__artists__"
        const val PODCASTS_ID = "__podcasts__"
        const val RECENT_ID = "__recent__"

        /**
         * [playlistId] is [p]'s Liked songs and [p] leaves some likes out of that list ([listsEveryLike]):
         * a song missing there may still be liked, so a two-way sync reading it removes nothing on its listing.
         */
        fun hidesLikes(p: MusicProvider?, playlistId: String?): Boolean = playlistId == LIKED_ID && p != null && !p.listsEveryLike

        fun isLibrary(playlistId: String?): Boolean =
            playlistId == LIKED_ID || playlistId == ALBUMS_ID || playlistId == ARTISTS_ID || playlistId == PODCASTS_ID || playlistId == RECENT_ID

        /** Il tipo di elemento che un id speciale contiene: album, artista, o null per brani. */
        fun libraryKind(playlistId: String?): String? = when (playlistId) {
            ALBUMS_ID -> Track.KIND_ALBUM
            ARTISTS_ID -> Track.KIND_ARTIST
            PODCASTS_ID -> Track.KIND_PODCAST
            else -> null
        }
        /** Description of the playlists this app creates, from the app name (R.string.app_name): "Trackhop" on Google Play. */
        fun description(appName: String) = "Synced with $appName"

        /**
         * A source playlist's description made safe to copy: Spotify writes some as HTML (a daylist links
         * its moods with <a href=…> tags) and YouTube refuses a description with "<" or ">" (HTTP 400).
         * Tags go, entities are read, what is left is plain text of at most [max] characters.
         */
        fun plainDescription(raw: String?, max: Int = 300): String {
            if (raw.isNullOrBlank()) return ""
            val text = raw.replace(Regex("<[^>]*>"), "")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
                .replace("&lt;", "").replace("&gt;", "").replace("&amp;", "&")
                .replace("<", "").replace(">", "")
                .replace(Regex("\\s+"), " ").trim()
            return text.take(max).trim()
        }
    }
}

object Providers {
    @Volatile private var extraAccounts: Map<String, List<String>> = emptyMap()
    @Volatile private var names: Map<String, String> = emptyMap()
    @Volatile private var connectorIds: List<String> = emptyList()
    @Volatile private var cached: List<MusicProvider> = emptyList()

    /** One entry per service, in display order: its id and how to build an account of it ("" = main). */
    class Factory(val service: String, val create: (slot: String) -> MusicProvider)

    @Volatile private var factories: List<Factory> = emptyList()
    @Volatile private var singletons: List<MusicProvider> = emptyList()

    /**
     * The connectors this build offers, in display order: the platform installs them at start (the
     * Android app adds its web connectors to the ones of the engine, the server only these).
     */
    fun install(factories: List<Factory>, singletons: List<MusicProvider> = listOf(LocalFilesProvider)) {
        this.factories = factories
        this.singletons = singletons
        cached = build()
    }

    /** The connectors of the engine, without any web connector: what a platform without a browser offers. */
    fun engineFactories(): List<Factory> = listOf(
        Factory(SpotifyProvider.SERVICE) { SpotifyProvider(it) },
        Factory(AppleMusicProvider.SERVICE) { AppleMusicProvider(it) },
        Factory(YouTubeProvider.SERVICE) { YouTubeProvider(it) },
        Factory(TidalProvider.SERVICE) { TidalProvider(it) },
        Factory(IBroadcastProvider.SERVICE) { IBroadcastProvider(it) },
        Factory(DeezerProvider.SERVICE) { DeezerProvider(it) },
        Factory(JamendoProvider.SERVICE) { JamendoProvider(it) },
        Factory(AudiusProvider.SERVICE) { AudiusProvider(it) },
        Factory(SubsonicProvider.SERVICE) { SubsonicProvider(it) },
        Factory(KoelProvider.SERVICE) { KoelProvider(it) },
        Factory(FunkwhaleProvider.SERVICE) { FunkwhaleProvider(it) },
        Factory(SynologyProvider.SERVICE) { SynologyProvider(it) },
        Factory(JellyfinProvider.SERVICE) { JellyfinProvider(it) },
        Factory(EmbyProvider.SERVICE) { EmbyProvider(it) },
        Factory(PlexProvider.SERVICE) { PlexProvider(it) },
        Factory(LyrionProvider.SERVICE) { LyrionProvider(it) },
        Factory(MopidyProvider.SERVICE) { MopidyProvider(it) },
        Factory(KodiProvider.SERVICE) { KodiProvider(it) },
        Factory(MalojaProvider.SERVICE) { MalojaProvider(it) },
        Factory(LastFmProvider.SERVICE) { LastFmProvider(it) },
        Factory(LibreFmProvider.SERVICE) { LibreFmProvider(it) },
        Factory(ListenBrainzProvider.SERVICE) { ListenBrainzProvider(it) },
        Factory(AlbumsGeneratorProvider.SERVICE) { AlbumsGeneratorProvider(it) },
        // Games: official or public read-only APIs, so in every build (2.3).
        Factory(OsuProvider.SERVICE) { OsuProvider(it) },
        Factory(BeatSaberProvider.SERVICE) { BeatSaberProvider(it) },
        Factory(CloneHeroProvider.SERVICE) { CloneHeroProvider(it) },
        Factory(KkboxProvider.SERVICE) { KkboxProvider(it) },
        Factory(com.xlollx.songport.sync.RadioConnectors.SERVICE) { RadioProvider(it) },
    )

    /** Chiamato dallo Store quando cambiano i connettori scelti, gli account aggiuntivi o i loro nomi. */
    fun configure(extra: Map<String, List<String>>, connectorNames: Map<String, String> = names, connectors: List<String> = connectorIds) {
        names = connectorNames
        connectorIds = connectors
        if (extra != extraAccounts) {
            extraAccounts = extra
            cached = build()
        }
    }

    /** Nome scelto dall'utente per un connettore, se c'e'. */
    fun customName(id: String): String? = names[id]?.trim()?.takeIf { it.isNotEmpty() }

    private fun build(): List<MusicProvider> {
        val out = ArrayList<MusicProvider>()
        for (f in factories) {
            out += f.create("")
            extraAccounts[f.service].orEmpty().forEach { out += f.create(it) }
        }
        out += singletons
        return out
    }

    /** Providers registered by tests, looked up before the real ones. */
    @Volatile var testDoubles: List<MusicProvider> = emptyList()

    fun all(): List<MusicProvider> = testDoubles + cached

    /**
     * I connettori aggiunti dall'utente, nell'ordine in cui li ha aggiunti. E' questo l'elenco che la
     * UI deve mostrare: un servizio tolto dalla scheda Account non deve piu' comparire altrove, anche
     * se il token o la sessione nell'app plugin sono ancora validi.
     */
    fun connectors(): List<MusicProvider> = connectorIds.mapNotNull { id -> cached.firstOrNull { it.id == id } }
    /** The connector [id] names; also the "New releases" source and the shared playlists, which every build has and no list shows. */
    fun byId(id: String): MusicProvider? = testDoubles.firstOrNull { it.id == id } ?: cached.firstOrNull { it.id == id }
        ?: NewReleasesProvider.takeIf { id == it.id } ?: com.xlollx.songport.shared.SharedProvider.takeIf { id == it.id }
        ?: DiscoverSource.takeIf { id == it.id } ?: RulesProvider.takeIf { id == it.id } ?: ChatProvider.takeIf { id == it.id }
        ?: plugins()?.byId(id) ?: diy()?.byId(id)

    /** The installed web plugins, set by the platform at start; asked only while plugins are shown. */
    @Volatile var pluginSources: (() -> com.xlollx.songport.plugins.PluginSources)? = null

    /** Null while plugins are switched off: then no id is a plugin's and no source comes from one. */
    fun plugins(): com.xlollx.songport.plugins.PluginSources? = if (com.xlollx.songport.plugins.PluginsSwitch.shown) pluginSources?.invoke() else null

    /** The web plugins a sync can read from, for the lists of sources (never of targets, nor of services). */
    fun pluginSourcesOffered(): List<MusicProvider> = plugins()?.offered().orEmpty()

    /** The do-it-yourself services, set by the platform at start, never in the builds of the stores. */
    @Volatile var diyServices: (() -> com.xlollx.songport.diy.DiyServices)? = null

    /** Null while the do-it-yourself connector is switched off: then no id is one of its services' and no source comes from one. */
    fun diy(): com.xlollx.songport.diy.DiyServices? = if (com.xlollx.songport.diy.DiySwitch.shown) diyServices?.invoke() else null

    /** The do-it-yourself services a sync can read from, for the lists of sources (never of targets). */
    fun diySourcesOffered(): List<MusicProvider> = diy()?.offered().orEmpty()
    /** Un'istanza per servizio (account principale). */
    fun services(): List<MusicProvider> = cached.filter { it.slot.isEmpty() }
    /** Tutte le istanze (account) di un servizio. */
    fun accountsOf(serviceId: String): List<MusicProvider> = cached.filter { it.serviceId == serviceId }
}

/**
 * Whether a listing was cut before its end, against the [total] its server counts for it: a page
 * came back empty (or repeated) at [emptyAt], the entries asked for before it, with more than a
 * couple still counted after it (a lost page, even where it is under 2% of a long list); or, every
 * page having come, the [seen] entries are short of the total by the engine's own measure
 * ([com.xlollx.songport.sync.answeredShort]). A count a little above what comes is no lost page:
 * refused for an entry the server counts and never sends, that listing would never be read again.
 */
internal fun listingCut(total: Int, seen: Int, emptyAt: Int? = null): Boolean =
    (emptyAt != null && total - emptyAt > 2) || com.xlollx.songport.sync.answeredShort(total, seen)

/** A reading that reached its upper stop with [seen] of [total] entries (null: no count): the little that is left is read all the same, so that a list cut there is always one the engine sees as short. */
internal fun nearlyAll(total: Int?, seen: Int): Boolean = total != null && total > seen && !com.xlollx.songport.sync.answeredShort(total, seen)

/**
 * Liked songs as a service counted them ([MusicProvider.likedCount]): [total], the songs it counts;
 * [skipped], the entries its listing gave that the connector could not read (no id or no title, a
 * track the service no longer sends), each with its id where it had one and whatever name came with
 * it. Those are liked all the same: never taken for unlikes.
 */
data class LikedCount(val total: Int, val skipped: List<Track> = emptyList()) {
    /** The [listed] songs and the skipped entries make the total: no page was left out. */
    fun whole(listed: Int): Boolean = listed + skipped.size >= total

    companion object {
        /** A [skipped] entry named with what it came with, for the log: "Artist – Title (no id)", "an entry without a title by…, from…, id…". */
        fun named(t: Track): String {
            if (t.title.isNotBlank()) return "$t (no id)"
            val known = listOfNotNull(t.artists.firstOrNull()?.let { "by $it" }, t.album.takeIf { it.isNotBlank() }?.let { "from $it" }, t.id.takeIf { it.isNotBlank() }?.let { "id $it" })
            return if (known.isEmpty()) "an entry with nothing to name it" else "an entry without a title " + known.joinToString(", ")
        }
    }
}

/** A song as a service's own lookup finds it ([MusicProvider.offer]). */
enum class Offer {
    /** There, and it plays: gone from Liked songs, it was unliked. */
    PLAYABLE,
    /** Not found, withdrawn, or blocked in the account's country: gone from Liked songs, it is no unlike. */
    UNAVAILABLE,
    /** There, but the service does not say whether it plays. */
    UNKNOWN,
}
