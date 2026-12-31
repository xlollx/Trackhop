package com.xlollx.songport.model

import kotlinx.serialization.Serializable

/** Un brano cosi' come lo vede un servizio. `id` e' l'identificativo nel servizio. */
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long = 0,
    val isrc: String? = null,
    /** URI nativo (es. spotify:track:xxx) quando il servizio lo richiede per aggiungere/rimuovere. */
    val uri: String? = null,
    /** Id dell'elemento dentro la playlist (YouTube playlistItem, TIDAL itemId): serve per rimuovere. */
    val itemId: String? = null,
    /**
     * Cosa rappresenta: "" un brano, [KIND_ALBUM] un album salvato (title = titolo dell'album, isrc = UPC),
     * [KIND_ARTIST] un artista seguito (title = nome). Album e artisti passano dalla stessa pipeline dei
     * brani: elenco, ricerca, abbinamento, revisione; i connettori guardano il tipo per cercare nel
     * catalogo giusto.
     */
    val kind: String = "",
    /** Testo esplicito, dove il servizio lo dice; null = non noto. */
    val explicit: Boolean? = null,
    /**
     * False when the service lists the track but can no longer play it (greyed out: pulled from the
     * catalogue, not licensed in the user's country, not in the plan); null where the service does
     * not say. Only the "Unplayable tracks" tool reads it; a sync treats such a track like any other.
     */
    val available: Boolean? = null,
    /** Anno di uscita (0 = non noto) e data di aggiunta alla playlist in epoch ms (0 = non nota): per gli ordinamenti. */
    val year: Int = 0,
    val addedAt: Long = 0,
    /**
     * MusicBrainz recording ids, lowercase: on a personal server's track the ones its file is tagged
     * with, on a source track the ones MusicBrainz lists for its ISRC (see sync/MusicBrainz). Two
     * tracks sharing one are the same recording. Only lives during a run: never saved.
     */
    @kotlinx.serialization.Transient val mbids: List<String> = emptyList(),
    /**
     * A followed podcast's RSS feed address, where it is known (an OPML file, Apple's podcast
     * directory): the surest way to tell one show from another (see sync/Podcasts). Null for songs.
     */
    val feedUrl: String? = null,
    /** Spotify artist ids of the track, where the listing gives them (see sync/AiArtists). Only lives during a run. */
    @kotlinx.serialization.Transient val artistIds: List<String> = emptyList(),
    /** A followed podcast's id in Apple's podcast directory (iTunes), where it is known. */
    val itunesId: String? = null,
    /**
     * The song's star rating, 0 = none, 1..5 stars: set by hand in iTunes (and kept in the playlist
     * file made from it), or the user's rating on a personal server (Subsonic's `userRating`).
     */
    val rating: Int = 0,
    /** The star rating of the song's album, as [rating]: 0 = none, 1..5 stars. */
    val albumRating: Int = 0,
    /**
     * Stars iTunes/Music worked out for a song nobody rated (#80): the album's stars, shown hollow
     * there (`Rating Computed`), or the album's own rating set by hand. 0 = none, or a [rating] set by
     * hand. Copied only by a sync with [SyncJob.copyComputedRatings]. Kept in Trackhop's own CSV; never in JSON.
     */
    @kotlinx.serialization.Transient val computedRating: Int = 0,
    /**
     * The service's id of the album the song is on, where its listing gives one (Subsonic's
     * `albumId`): the album whose rating a sync with [SyncJob.copyRatings] sets. Only lives during a run.
     */
    @kotlinx.serialization.Transient val albumId: String? = null,
    /**
     * In a playlist file exported from a service: that service and the song's exact id there, "spotify:4uLU6hMC…"
     * (the columns `service` and `track_id`), so the file brought back to it gives the very same songs. Kept in
     * Trackhop's own CSV; never in JSON.
     */
    @kotlinx.serialization.Transient val idOn: String? = null,
    /** Who added it to the playlist, as the service names them (Spotify's user id); for an export only. */
    @kotlinx.serialization.Transient val addedBy: String = "",
    /**
     * Where the song's file is, where the service says (#103): a library file's `Location` (iTunes,
     * rekordbox), an M3U/PLS/WPL entry, a personal server's own path (Subsonic `path`, Jellyfin/Emby
     * `Path`, Plex `Media.Part.file`). The same file on both sides is the same song, whatever its tags
     * say (see sync/PathMatch). Kept in Trackhop's own CSV; never in JSON.
     */
    @kotlinx.serialization.Transient val path: String? = null,
    /**
     * True when [isrc] is not the service's own but was looked up in Deezer's public catalogue
     * (see sync/IsrcOracle): a strong hint, never proof. It counts as the same recording only where
     * the lengths agree too (a remix or a live take must not pass for the studio one). Saved only when true.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val isrcDerived: Boolean = false,
    /**
     * Addresses of this very song on other services, where the source gives them (Tunefind's store
     * links to Spotify, Apple Music, Deezer...): a strong hint for the destination that is one of
     * them, which the engine asks for by id before it searches. Only lives during a run.
     */
    @kotlinx.serialization.Transient val links: List<String> = emptyList(),
    /**
     * The song's genre and composer, where the source says: an iTunes library or rekordbox collection,
     * a file name read by the user's own patterns ({genre}, {composer}, #92). Kept with the song and in
     * Trackhop's own CSV, for filters; never used to match. Saved only when set.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val genre: String = "",
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val composer: String = "",
    /**
     * The artist field as a playlist file wrote it, where [artists] joined with ", " would read otherwise
     * ("Drake & Future", "Daft Punk; Pharrell Williams"): [artistLine] shows it, and the exporters write it,
     * as long as [artists] are still the names it holds. Only the file readers set it
     * ([com.xlollx.songport.sync.CsvCodec.credited]); [artists] stay what matching compares. Saved only when set.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val artistCredit: String? = null,
    /**
     * Why a generator suggests the song, as a code ([com.xlollx.songport.ai.Diversity.likeReason]:
     * "like:<artist>"); the screens turn it into a short line under the song. Only lives during a run: never saved.
     */
    @kotlinx.serialization.Transient val reason: String = "",
    /**
     * The track's number on its album and the disc it is on, where the service's answer has them; 0 = not said. A server
     * leaves the disc out for a file without that tag. Only for matching ([com.xlollx.songport.sync.MatchRules]), and only
     * lives during a run: never saved.
     */
    @kotlinx.serialization.Transient val trackNo: Int = 0,
    @kotlinx.serialization.Transient val discNo: Int = 0,
    /** Whose album it is, where the service says ("" = not said): on a compilation another name than [artists]. As [trackNo]. */
    @kotlinx.serialization.Transient val albumArtist: String = "",
    /** Beats per minute, where the service's own listing says (TIDAL); 0 = not said. Only to put a playlist in order ([com.xlollx.songport.sync.PlaylistOrder]): never saved. */
    @kotlinx.serialization.Transient val bpm: Double = 0.0,
) {
    /** The artists as one line: the file's own [artistCredit] while it names [artists], otherwise their names joined with ", ". */
    val artistLine: String get() = artistCredit?.takeIf { lettersOf(it) == artists.joinToString("") { a -> lettersOf(a) } } ?: artists.joinToString(", ")
    val isrcNorm: String? get() = isrc?.trim()?.uppercase()?.takeIf { it.length >= 10 }
    override fun toString(): String = if (artists.isEmpty() || kind == KIND_ARTIST) title else "$artistLine – $title"

    companion object {
        const val KIND_ALBUM = "album"
        const val KIND_ARTIST = "artist"
        /** Un podcast seguito (title = nome dello show, artists = editore). */
        const val KIND_PODCAST = "podcast"

        /** The letters and digits of [s], in order: a credit and the names it holds have the same, whatever joins them. */
        private fun lettersOf(s: String): String = s.filter { it.isLetterOrDigit() }
    }
}

/** A folder of playlists on a service (a folder of a DJ library file, too): its own id there, and its name. */
@Serializable
data class PlaylistFolder(val id: String, val name: String)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val trackCount: Int = -1,
    val ownedByMe: Boolean = true,
    val description: String = "",
    /** The cover's address, when the service lists one cheaply: carried to a created target where allowed. */
    val imageUrl: String? = null,
    /** Public (on the profile, findable) or private; null when the service does not say in its listing. */
    val isPublic: Boolean? = null,
    /** Not public, but whoever has its address opens it ("unlisted"), where the service says so. */
    val byLink: Boolean = false,
    /**
     * The folders it sits in, the outermost first; empty at the top of the library, and wherever nobody asked:
     * a listing never fills it, [com.xlollx.songport.sync.PlaylistFolders.inFolders] does for the pages that show folders.
     */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val folders: List<PlaylistFolder> = emptyList(),
)

@Serializable
enum class Schedule(val minutes: Long) {
    MANUAL(0), HOURLY(60), EVERY_6H(360), DAILY(1440), WEEKLY(10080)
}

/** Riferimento a una playlist di un servizio. `playlistId` null = "da creare" (solo destinazione). */
@Serializable
data class PlaylistRef(
    val provider: String,
    val playlistId: String? = null,
    val playlistName: String = "",
    /** The pasted link this source came from: the editor then shows "From link" rather than the service. */
    val link: String? = null,
    /**
     * Of a target still to be made: the names of the folders to make it in, the outermost first, where the
     * service can ([com.xlollx.songport.providers.MusicProvider.makesFolders]). Only read when it is made.
     */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val folders: List<String> = emptyList(),
)

/** A sync's own choice for a filter that Settings also holds (the blocklist, "Skip known AI artists"): follow Settings, or always, or never. */
@Serializable
enum class FilterMode { FOLLOW, ON, OFF }

@Serializable
data class SyncJob(
    val id: String,
    val name: String,
    val source: PlaylistRef,
    val target: PlaylistRef,
    val schedule: Schedule = Schedule.MANUAL,
    /** A custom interval in minutes (60 to 10080), over [schedule]'s; null = [schedule]'s own. See sync/Timing. */
    val everyMinutes: Int? = null,
    /** The time of day ("07:30", the device's or server's zone) for runs a day or more apart, or on [days]. */
    val at: String? = null,
    /** Days of the week it runs on (1 = Monday … 7 = Sunday), at [at]; empty = by the interval. */
    val days: List<Int> = emptyList(),
    val mirrorRemovals: Boolean = false,
    /**
     * Copies the source's star ratings ([Track.rating], [Track.albumRating]) to the target, where it
     * takes them ([com.xlollx.songport.providers.RatingWriter]), for songs and albums rated by hand.
     * Unrated ones are left alone (never cleared); a rating is set only where it differs.
     */
    val copyRatings: Boolean = false,
    /**
     * With [copyRatings]: a song without stars of its own takes the ones iTunes/Music derived from
     * its album ([Track.computedRating], shown hollow there) (#80). Off by default.
     */
    val copyComputedRatings: Boolean = false,
    /**
     * Copies only the stars ([copyRatings]): no playlist is made, read or written on the target. Each
     * rated song of the source is looked for there (saved matches first, as in any sync) and gets its
     * stars. "Copy stars for the whole library" (#102) makes one from every File playlist
     * ([com.xlollx.songport.providers.LocalFilesProvider.ALL_ID]), see [com.xlollx.songport.sync.LibraryStars].
     */
    val starsOnly: Boolean = false,
    /**
     * The source replaces most of its tracks by itself (a Spotify daylist, Discover Weekly, Release
     * Radar): with [mirrorRemovals], large removals are expected and go through on scheduled runs too,
     * instead of waiting for a confirmation in the preview.
     */
    val followsChanges: Boolean = false,
    /**
     * Keep every track ever seen (an archive of a Discover Weekly, a Release Radar, a daylist or a
     * chart): the target only grows. Nothing is ever removed from it, whatever [mirrorRemovals] says,
     * and it is never put in the source's order ([keepOrder]): what is new goes at the end.
     */
    val archive: Boolean = false,
    val wifiOnly: Boolean = false,
    val enabled: Boolean = true,
    val lastRunEpoch: Long = 0,
    val lastReportId: String? = null,
    /** Brani dell'origine che l'utente ha scelto di ignorare (non piu' cercati ne' segnalati). */
    val ignoredSourceIds: List<String> = emptyList(),
    /** Sync gemella nella direzione opposta (bidirezionale). */
    val linkedJobId: String? = null,
    /**
     * In a two-way pair (both halves carry it): a track removed on one side is removed on the other
     * too. The engine tells a removal from an addition by what both sides held after the last
     * complete run ([com.xlollx.songport.data.PairState]); without it a pair only ever adds.
     */
    val twoWayRemovals: Boolean = false,
    /**
     * The device this sync's schedule runs on, when it came here with a configuration file written
     * elsewhere: it arrives turned off, so the same sync does not run from two devices at once (each
     * would add what is missing, twice). Turning it on here clears it.
     */
    val scheduledOn: String? = null,
    /** Playlist scritta dall'AI dell'utente: la descrizione data, per riconoscerla e per allungarla. */
    val aiPrompt: String? = null,
    /** Versioni (vedi MusicProvider.playlistVersion) viste all'ultimo giro riuscito: uguali = niente da fare. */
    val sourceVersion: String? = null,
    val targetVersion: String? = null,
    /**
     * What the last run that read the source whole ran under (the matching's revision and this sync's
     * rules, see SyncEngine.runKey), and when: a scheduled run skips an unchanged source only under
     * the same ones and for a day at most, so a new matching, a changed rule or an expired "not
     * found" is searched again.
     */
    val versionsKey: Int = 0,
    val fullRunEpoch: Long = 0,
    val policy: MatchPolicy = MatchPolicy(),
    /** After adding, put the target in the source's order (where the target service can move tracks). */
    val keepOrder: Boolean = false,
    /** This sync's blocklist (Settings › Blocklist): FOLLOW = as Settings has it, ON = always applied, OFF = never. */
    val blocklistMode: FilterMode = FilterMode.FOLLOW,
    /** This sync's "Skip known AI artists" (Settings): FOLLOW = as Settings has it, ON = always, OFF = never. */
    val aiFilterMode: FilterMode = FilterMode.FOLLOW,
    /** The card's colour, chosen by the user to tell syncs apart at a glance (a key like "teal"); null = the default look. */
    val color: String? = null,
    /** How the card wears [color] (a CardAccent key in the app); null = the style chosen in Settings. */
    val accentStyle: String? = null,
    /** The glow of the route's two brand colours on the card: null = as in Settings (cards with no colour), true/false = this card's own choice. */
    val routeGlow: Boolean? = null,
    /**
     * The "↔" half of a two-way pair, made by the editor from the sync [linkedJobId] names: it is
     * edited through that sync, and keeps its own name, ignore list and reports.
     */
    val twin: Boolean = false,
    /**
     * An exact copy of a multi sync's list, asked for by a script on a playlist that may hold songs of its
     * own: nobody has said yet that those may go. They wait for a confirmation, as a large removal does.
     */
    val unconfirmedExact: Boolean = false,
    /**
     * A radio sync: Trackhop listens to this station in its time window, notes the songs it plays in
     * the source (a File playlist) and syncs them to the target. Null for every other sync.
     */
    val radio: RadioSource? = null,
    /**
     * A Shazam sync: its source is the playlist the Shazam app fills on the user's Spotify or Apple
     * Music ("My Shazam Tracks", see [com.xlollx.songport.sync.ShazamLibrary]), so every song the user
     * Shazams reaches the target. Only a mark for the card and the editor; the run is a plain sync.
     */
    val shazam: Boolean = false,
    /** The source's cover last copied to the target (its address): a new one is copied again, where the target takes covers. */
    val sourceCover: String? = null,
    /** The source's cover goes to the target, at creation and when the source changes it, where the target takes one. On by default. */
    val copyCover: Boolean = true,
    /**
     * The user's own files in a Spotify playlist (local files) are looked for on the other service too
     * (sync/OwnFiles). Off unless asked for: a sync made before it goes on as it did. In a two-way pair
     * the first half's word counts for both ([com.xlollx.songport.sync.OwnFiles.on]).
     */
    val ownFiles: Boolean = false,
    /** The target's description goes on following the source's ([com.xlollx.songport.sync.DescriptionFollow]). Off unless asked for; in a two-way pair the first half's word counts. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val followDescription: Boolean = false,
    /**
     * When the source last took a new name: renamed again within days, it is one that names itself
     * (a Spotify daylist, several titles a day), and the sync keeps its own name from then on.
     */
    val sourceRenamedAt: Long? = null,
    /** Starred by the user: shown first in the list, and found by the "Favourites" filter. */
    val favorite: Boolean = false,
    /**
     * The sync's one label (a [Label.id]): the card wears the label's colour, kept in [color] too
     * so an older Trackhop still shows it. One of the ready colours is a label by its key ("teal");
     * null = no colour, or a colour of the user's own with no name. See sync/Labels.
     */
    val label: String? = null,
    /** The user's tags, key to value ("genre" to "metal"); the value may be empty (a key alone). */
    val tags: Map<String, String> = emptyMap(),
    /**
     * A one-off transfer (a setlist made a playlist, or added to one), run once: never shown or run
     * as a sync (the Syncs list and its counters, widgets, Sync all, schedules, stats, backups), kept
     * for its summary and review in Tools › Recent transfers, and deleted once reviewed or after a
     * week ([com.xlollx.songport.sync.OneOffs]).
     */
    val oneOff: Boolean = false,
    /** When a [oneOff] was made (epoch ms). */
    val createdEpoch: Long = 0,
    /**
     * The saved schedule ([SavedSchedule.id], Settings › Schedules) this sync is linked to: its timing
     * ([everyMinutes], [at], [days]) is that schedule's and follows it when the schedule is edited.
     * Null = a timing of its own, set by hand. See sync/Schedules.
     */
    val scheduleId: String? = null,
    /**
     * The connector this sync's source comes through when the songs are kept elsewhere: a radio
     * connector ("radio", "radio@2": one per station, see sync/RadioConnectors), whose songs heard
     * are noted in the File playlist [source]; or "shazam", whose songs are in the playlist the Shazam
     * app fills, [source]. Shown as the source in the app and on the server, and what "in use" means
     * for that connector; the run reads [source] as it always did. Null for every other sync.
     */
    val via: String? = null,
    /**
     * A sync at a time of day that never ran: since when that time counts (epoch ms), so its first run
     * comes at the first one after. Noted by the store ([com.xlollx.songport.sync.Timing.armed]) when
     * the sync is made, turned on or given another time, never taken from a file; 0 for every other sync.
     */
    val timedFrom: Long = 0,
)

/**
 * A radio connector's station (Settings.radioStations, by connector id): its name, its stream
 * (Icecast/Shoutcast, which send the title on air), and its site. See sync/RadioConnectors.
 */
@Serializable
data class RadioStation(
    val station: String,
    val stream: String,
    val homepage: String? = null,
    /** Where the radio directory says it is from, as shown when it was chosen ("Italy"); may be blank. */
    val country: String = "",
)

/**
 * A timing saved once and used by many syncs ("Morning refresh": daily at 07:30): how often, the
 * time of day, the days, as [SyncJob.everyMinutes], [SyncJob.at] and [SyncJob.days] hold them. Never
 * "manual only". [name] may be empty: it is then listed by its timing. See sync/Schedules.
 */
@Serializable
data class SavedSchedule(val id: String, val name: String = "", val everyMinutes: Int = 0, val at: String? = null, val days: List<Int> = emptyList())

/**
 * A colour with a name ("Gym", "From Spotify"), shared by the syncs that wear it: renaming or
 * recolouring it changes them all. [color] is a ready colour's key or "#RRGGBB". A ready colour
 * the user named has its key as [id].
 */
@Serializable
data class Label(val id: String, val color: String, val name: String = "")

/**
 * A radio station a sync listens to: its stream (Icecast/Shoutcast, which send the title of the
 * song on air with the audio), the days (1 = Monday … 7 = Sunday) and the daily window, in minutes
 * from midnight, local time. [startMinute] == [endMinute] means all day; an end before the start
 * runs past midnight.
 */
@Serializable
data class RadioSource(
    val station: String,
    val stream: String,
    val homepage: String? = null,
    val days: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    val startMinute: Int = 0,
    val endMinute: Int = 0,
)

/**
 * Come una sync sceglie fra i candidati. Le regole di base (ISRC, titolo, artista, durata, versioni)
 * valgono sempre; queste le stringono o le allargano per chi sa cosa vuole: chi ha una playlist di
 * versioni esplicite, chi non vuole mai un live al posto dello studio, chi preferisce meno "da
 * rivedere" e piu' abbinamenti automatici.
 */
@Serializable
data class MatchPolicy(
    /** -1 permissiva, 0 normale, 1 severa: sposta le soglie di accettazione e di riesame. */
    val strictness: Int = 0,
    /** -1 preferisci pulite, 0 indifferente, 1 preferisci esplicite (dove il servizio lo indica). */
    val explicit: Int = 0,
    /** Un album diverso pesa molto invece che poco. */
    val sameAlbum: Boolean = false,
    /** Mai una versione live/remix/acustica/karaoke al posto di una che non lo e'. */
    val studioOnly: Boolean = false,
    /**
     * "Artist names can differ" (#81): the same title (0.95) and length (3 s) with the same album is
     * the song even when the artists' names do not meet (周杰伦 on one service, Jay Chou on the other);
     * without an album to compare it is a song to check. Off by default.
     */
    val artistsMayDiffer: Boolean = false,
    /**
     * The candidates are a personal server's songs, whose titles may be their files' names ("06 In
     * the End", "13 - In the End"): see [com.xlollx.songport.sync.Matcher.fileTitles]. Set by the
     * engine for such a target, never saved.
     */
    @kotlinx.serialization.Transient val fileNames: Boolean = false,
    /**
     * With [explicit] set: only that version ("Only clean" / "Only explicit"), not just preferred. A
     * candidate the target marks as the other version is never chosen; a song the target has only in
     * the other version is skipped and listed ([SyncReport.noVersion]). A song the service does not
     * mark either way is taken. Off by default; nothing changes with [explicit] at 0.
     */
    val explicitOnly: Boolean = false,
    /**
     * Among candidates that are the same recording, which edition of the album is taken
     * ([com.xlollx.songport.sync.SameSong]): one of [EDITIONS], null = as in Settings
     * ([com.xlollx.songport.data.Settings.edition]). It never makes a candidate pass or fail, and a song matched before stays as it is.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val edition: String? = null,
    /** On YouTube, the song or its video: one of [MEDIA], null = as in Settings. As [edition]: only among candidates that are the same song. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val media: String? = null,
) {
    /** "Only clean" or "Only explicit" is on. */
    val versionOnly: Boolean get() = explicitOnly && explicit != 0

    val acceptThreshold: Double get() = 0.70 + 0.08 * strictness
    val reviewThreshold: Double get() = 0.86 + 0.05 * strictness

    companion object {
        /** "Whatever is found", for [edition] and [media]. */
        const val ANY = "any"
        const val ORIGINAL = "original"
        const val DELUXE = "deluxe"
        const val SONG = "song"
        const val VIDEO = "video"
        val EDITIONS = listOf(ANY, ORIGINAL, DELUXE)
        val MEDIA = listOf(ANY, SONG, VIDEO)
    }
}

/** Un abbinamento trovato con punteggio basso: giusto probabilmente, ma da far confermare. */
@Serializable
data class MatchReview(
    val source: Track, val chosen: Track, val score: Double,
    /** The song is several tracks there ([com.xlollx.songport.sync.SongParts]): all of them, in order, with a blank id for one its server no longer has. Empty for one track. */
    val parts: List<Track> = emptyList(),
)

/**
 * A song a run left out because the person had ignored it ([SyncReport.ignored]): its name, and the [service] whose
 * playlist it was ignored from when that was not this sync's own source (a multi sync's other playlist).
 */
@Serializable
data class KeptOutSong(val track: Track, val service: String? = null)

@Serializable
data class SyncReport(
    val id: String,
    val jobId: String,
    val jobName: String,
    val startedEpoch: Long,
    val durationMs: Long,
    val sourceCount: Int = 0,
    /** Tracks the target listed before this run (0 when not read, e.g. a target created now). */
    val targetCount: Int = 0,
    /** The target playlist this run read and wrote, for the next run's size check (null in older reports). */
    val targetId: String? = null,
    /**
     * Where this run read and wrote, as the sync was then (it may be turned to other playlists since): the two
     * services' ids and the playlists' names. Empty in the reports of before 2.6.0.
     */
    val sourceService: String = "",
    val sourceName: String = "",
    val targetService: String = "",
    val targetName: String = "",
    /** For a target every account has under one id (the liked songs): whose it was, as [com.xlollx.songport.sync.RunMoment.accountMark] has it, never the name. */
    val targetAccount: String = "",
    /**
     * Stopped before writing: the target listed far fewer tracks than the last run left there (that
     * size). The preview, or "Sync anyway" on the web page, runs it once regardless.
     */
    val targetShrunkFrom: Int = 0,
    /**
     * With [targetShrunkFrom]: the target is on a personal server whose ids change, and listed nothing
     * at all or lost entries after a scan of its library newer than the last run. Its library changed
     * (files moved, renamed, converted) and the playlist lost songs; running anyway rebuilds it, in
     * the source's order.
     */
    val targetEmptied: Boolean = false,
    /**
     * Stopped before writing: a big change, and the copy of the destination it needs first
     * (sync/DestinationCopies) could not be made. The preview, or "Sync anyway", goes ahead without it.
     * Only a run started by hand stops so: a scheduled one goes ahead and says it ([copyWarning]).
     */
    val copyFailed: Boolean = false,
    /**
     * A scheduled run that went ahead without the copy of its destination, which could not be made:
     * the line saying so (also among [notes]). The person is told: the bell, the server's
     * Notifications page, the notification channels that want it.
     */
    val copyWarning: String? = null,
    /** The source was read and listed nothing at all (no loved tracks yet, an emptied playlist). */
    val sourceEmpty: Boolean = false,
    val added: Int = 0,
    val removed: Int = 0,
    val unmatched: List<String> = emptyList(),
    /** Gli stessi brani non trovati, ma strutturati: servono per la risoluzione manuale. */
    val unmatchedTracks: List<Track> = emptyList(),
    /** Brani saltati perche' l'utente li ha messi fra gli ignorati. */
    val ignored: Int = 0,
    /** Those songs by name (the first 500; id, title and artists alone). Empty in the reports of before 2.6.0. */
    val keptOut: List<KeptOutSong> = emptyList(),
    /** Abbinamenti incerti da confermare o cambiare. */
    val reviewTracks: List<MatchReview> = emptyList(),
    /**
     * Among [reviewTracks], the source ids a recent run of this sync already asked about (an old
     * match that now reads as a live version, not settled yet): still listed, not announced again.
     */
    val reviewAsked: List<String> = emptyList(),
    /** Brani tolti dalla destinazione con "rispecchia rimozioni": si possono ripristinare. */
    val removedTracks: List<Track> = emptyList(),
    /** What this run added, for the list behind the "added" figure (the first 500). */
    val addedTracks: List<Track> = emptyList(),
    /** Avvisi non bloccanti (es. destinazione che non permette di rimuovere brani). */
    val notes: List<String> = emptyList(),
    val error: String? = null,
    /** True finche' la sync e' in corso: contiene gia' i brani da rivedere, il resto arriva alla fine. */
    val partial: Boolean = false,
    /** Among the not found, the source ids for which the target returned no candidate at all. */
    val absent: List<String> = emptyList(),
    /** Among the not found, the source ids the service lists but would not take: not offered in the account's country. */
    val unavailable: List<String> = emptyList(),
    /**
     * Per i non trovati, il candidato migliore rimasto sotto soglia (id del brano d'origine -> brano
     * della destinazione): una proposta da accettare con un tocco, senza rifare la ricerca.
     */
    val suggestions: Map<String, Track> = emptyMap(),
    /** Removals the safety cap held back: they wait for a confirmation in the preview. */
    val heldBack: Int = 0,
    /** Why songs of a multi sync wait, and what to do: said among [notes] by the run that found it, and here by every run while it is so. Empty where only their number held them back. */
    val heldWhy: List<String> = emptyList(),
    /** The search stopped early (limits of the service): the next run continues it. */
    val searchInterrupted: Boolean = false,
    /**
     * The run failed or stopped because of the connection, not the service ([com.xlollx.songport.net.NetError.Kind]'s
     * name: OFFLINE, TIMEOUT, UNREACHABLE); [error] then says it in plain words. Null otherwise and in older reports.
     */
    val netError: String? = null,
    /**
     * Matched tracks the target did not take this run (the service limited the requests, or refused
     * them): each as "Artist – Title", with the service's reason where it gave one per track. Never
     * counted among the not found ([unmatched]); the next run adds them.
     */
    val notAdded: List<String> = emptyList(),
    /** Songs that the target held and did not list this time: not added a second time while that may still be so (sync/TargetSongs). [notes] says why. */
    val addsWaiting: Int = 0,
    /** Star ratings this run set on the target's songs and albums ([SyncJob.copyRatings]). */
    val ratingsSet: Int = 0,
    /** Source tracks this run did not add because they are on the blocklist (sync/Blocklist). */
    val blocked: Int = 0,
    /**
     * With "Only clean" / "Only explicit" ([MatchPolicy.explicitOnly]): source tracks the target has
     * only in the other version, so not added. Not among the not found: searched again next run.
     */
    val noVersion: List<Track> = emptyList(),
    /**
     * Songs found on the target that its service refused when this run added them, with its answer
     * ("rejected by <service>: <answer>"), by the source track's id. Each is in [unmatchedTracks], to
     * fix in the review like a track not found, and never counted among the not found ([unmatched]).
     */
    val rejected: Map<String, String> = emptyMap(),
    /** The run stopped on a quota of the day ([DailyLimit]): whose, and when it renews. The sync goes on then (sync/DailyResume). */
    val dailyStop: DailyStop? = null,
    /** The person stopped its multi sync (shared/NwayStop), or all the syncs (sync/StopAll), before its turn came: it never started. Neither done nor failed. */
    val stopped: Boolean = false,
    /** With [stopped], of a multi sync: until then a start by the schedule still belongs to the run that was stopped. */
    val roundEnds: Long = 0,
) {
    /** It left songs for the next run (a limit of the service): not the end of the copy. */
    val unfinished: Boolean get() = searchInterrupted || notAdded.isNotEmpty() || dailyStop != null
    val ok: Boolean get() = error == null
    /**
     * The songs in the target after this run. One that read the target ([targetId]) says 0 when nothing is there; one that
     * did not count it (an older version's report, a run still at work, stars alone): the source's songs that it did not miss.
     */
    val inTarget: Int get() = when {
        targetCount > 0 || added > 0 || removed > 0 -> (targetCount + added - removed).coerceAtLeast(0)
        targetId != null -> 0
        else -> (sourceCount - missing).coerceAtLeast(0)
    }
    /** Not found, or found and refused: the list of songs, else the names (older or plain reports). */
    private val missing: Int get() = maxOf(unmatchedTracks.size, unmatched.size)
    /** What of the source the target holds; null when the source's size is not known. */
    val coverage: Coverage? get() = if (sourceCount > 0) Coverage(inTarget, sourceCount, missing) else null
    /**
     * Among [unmatchedTracks], the songs the target's service found and refused when this run added
     * them ([rejected], with its answer): to fix like the not found, and never said to be "not found".
     */
    val refusedTracks: List<Track> get() = if (rejected.isEmpty()) emptyList() else unmatchedTracks.filter { it.id in rejected }
    /** [unmatchedTracks] without the [refusedTracks]: the songs the target's service did not have. */
    val notFoundTracks: List<Track> get() = if (rejected.isEmpty()) unmatchedTracks else unmatchedTracks.filter { it.id !in rejected }
    /**
     * A run that read nothing and wrote nothing: skipped as unchanged, or because another device was
     * writing there. Its lists are empty because nothing was looked at, not because all is settled:
     * "To fix" and "Search again" keep reading the run before it (FileStore.listedReport).
     */
    val skipped: Boolean get() = !partial && error == null && sourceCount == 0 && !sourceEmpty && ignored == 0 &&
        added == 0 && removed == 0 && unmatchedTracks.isEmpty() && reviewTracks.isEmpty() && unmatched.isEmpty()
    /** Stopped because there was no internet: what it did stays, and it runs again once the connection is back. */
    val offline: Boolean get() = netError == "OFFLINE"

    /** With the playlists [job] has now: for a report made while it runs. */
    fun of(job: SyncJob): SyncReport = copy(sourceService = job.source.provider, sourceName = job.source.playlistName, targetService = job.target.provider, targetName = job.target.playlistName)
}

/**
 * The quota of the day of [service] ("youtube") that ran out, and when it renews (epoch ms). [next]: the
 * first song left to search, the one the run after the renewal asks for before it reads any list.
 */
@Serializable
data class DailyStop(val service: String, val renews: Long, val next: Track? = null)

/**
 * Cosa farebbe una sync, calcolato senza toccare nulla. Serve all'anteprima e come prima meta'
 * dell'esecuzione vera (che poi applica il piano).
 */
data class SyncPlan(
    val targetPlaylistId: String,
    val sourceCount: Int,
    val alreadyPresent: Int,
    val toAdd: List<Track>,
    val toRemove: List<Track>,
    val unmatched: List<Track>,
    val ignored: Int,
    /** Abbinamenti con punteggio sotto la soglia di fiducia: da mostrare per conferma. */
    val uncertain: List<MatchReview>,
    val notes: List<String>,
    /** Abbinamenti scoperti durante il piano, da salvare in cache quando si applica. */
    val newMatches: Map<String, String>,
    /** True se la destinazione e' stata creata adesso (il job e' gia' stato aggiornato). */
    val targetCreated: Boolean,
    /** The source's track ids in its order, for the order step. */
    val sourceOrder: List<String> = emptyList(),
    /** How many tracks the target listed: the scale a removal count is read against. */
    val targetCount: Int = 0,
    /** The ids it listed: none of them may be missing when this run writes the target's whole list. */
    val targetListed: Set<String> = emptySet(),
    /** What it listed, and how many songs more it counted: what a listing read after a failed addition is held against ([com.xlollx.songport.sync.WholeList.toAddTo]). Empty where that is not asked. */
    val targetTracks: List<Track> = emptyList(),
    val targetHides: Int = 0,
    /** The service did not say how many songs the target has: whether the listing is all of it, nobody can tell. */
    val targetUncounted: Boolean = false,
    /** A preview plan whose removals a normal run would hold back: they need the user's confirmation. */
    val removalsNeedConfirmation: Boolean = false,
    /** Removals held back by the safety cap in this (non-preview) plan. */
    val heldBackRemovals: Int = 0,
    /** [SyncReport.heldWhy]. */
    val heldWhy: List<String> = emptyList(),
    /** The target's songs that wait to be added again ([SyncReport.addsWaiting]), by their id there. */
    val addsWaiting: Set<String> = emptySet(),
    /** The search stopped before the end. */
    val searchInterrupted: Boolean = false,
    /**
     * The target listed far fewer tracks than the last run left there (the size then), 0 when not:
     * set only in the preview, where running anyway is a deliberate choice.
     */
    val targetShrunkFrom: Int = 0,
    /** With [targetShrunkFrom]: emptied, wholly or in part, by a change of its server's library ([SyncReport.targetEmptied]). */
    val targetEmptied: Boolean = false,
    /** Such a target let through by the user's confirmation: this run rebuilds it in the source's order. */
    val rebuild: Boolean = false,
    /** When the target was read (epoch ms, 0 = not read: created now) and its version just then, where the service has one. */
    val targetReadAt: Long = 0,
    val targetVersion: String? = null,
    /** Extra copies on the target of a track the source holds once: taken out by this run (see SyncEngine). */
    val duplicates: List<Track> = emptyList(),
    /** A two-way pair that follows removals: what this run knows of the pair's common state; null otherwise. */
    val twoWay: TwoWayPlan? = null,
    /** Among [uncertain], the source ids a recent run already asked about (see [SyncReport.reviewAsked]). */
    val reviewAsked: Set<String> = emptySet(),
    /**
     * With [SyncJob.copyRatings]: each rated source track with the target track it matches (already
     * there, or added by this run), for the ratings step after the additions.
     */
    val rated: List<Pair<Track, Track>> = emptyList(),
    /**
     * Entries of the target its server counts and no longer lists (#95: ids from before a rescan),
     * to take out before adding, by writing the target anew with what it lists; 0 = nothing to repair.
     */
    val unlistedToRepair: Int = 0,
    /** Each track to add (by its id) with the source track it was found for: searched again when the target does not show it after adding (#95). */
    val addSources: Map<String, Track> = emptyMap(),
    /** Source tracks left out because they are on the blocklist ([SyncReport.blocked]). */
    val blocked: Int = 0,
    /** Source tracks the target has only in the other version ([SyncReport.noVersion]). */
    val noVersion: List<Track> = emptyList(),
    /** [SyncReport.keptOut]. */
    val keptOut: List<KeptOutSong> = emptyList(),
    /** The search stopped on a quota of the day ([SyncReport.dailyStop]). */
    val dailyStop: DailyStop? = null,
    /** The songs of which this run adds several tracks that are one song together ([com.xlollx.songport.sync.SongParts]): all of them go in, or none stays. */
    val whole: List<WholeSong> = emptyList(),
)

/** A song of the [source] and the target's [tracks] that together are it, the ones this run adds. */
data class WholeSong(val source: Track, val tracks: List<String>)

/**
 * What one run of a half of a two-way pair with removals hands to its end, where the pair's common
 * state is written again. Ids are the source's on the left, the target's on the right.
 */
data class TwoWayPlan(
    /** Source track -> the target track it matches, for every track both sides list now. */
    val present: Map<String, String>,
    /** Source track -> the target track this run adds for it: common once the addition goes through. */
    val adding: Map<String, String>,
    /** Links of the last state still open: a removal that waits for the other half, or was held back. */
    val kept: List<Pair<String, String>>,
    /** Both listings were whole and the search finished: only then is the state written again. */
    val complete: Boolean,
    /** No state yet (the first run with the option, or the pair's playlists changed): this run only notes it. */
    val first: Boolean,
    /** Tracks of a multi sync's member that stay with it, for the state ([com.xlollx.songport.data.PairState.held]). */
    val held: Map<String, com.xlollx.songport.sync.Named> = emptyMap(),
    /** The source's tracks Trackhop put there that no listing has shown yet, this run's included ([com.xlollx.songport.data.PairState.unseen]). */
    val unseenSource: Set<String> = emptySet(),
    /** The target's tracks a listing has shown, this run's or an earlier one. */
    val seenTarget: Set<String> = emptySet(),
    /** How many songs more the source counts than it lists, where all it lists is known; -1 where it is not ([com.xlollx.songport.sync.ListingGap.gave]). */
    val givesBut: Int = -1,
    /** That is more than a service is usually off by ([com.xlollx.songport.sync.answeredShort]). */
    val givesShort: Boolean = false,
    /** For the state ([com.xlollx.songport.data.PairState.hidden]). */
    val hidden: com.xlollx.songport.sync.HiddenSongs = com.xlollx.songport.sync.HiddenSongs(),
    /** For the state ([com.xlollx.songport.data.PairState.lost]). */
    val lost: Map<String, Map<String, Boolean>> = emptyMap(),
    /** The links that [present] and [adding] have no room for: the further tracks of a song that is several there ([com.xlollx.songport.sync.SongParts]). */
    val parts: List<Pair<String, String>> = emptyList(),
    /** For the state ([com.xlollx.songport.data.PairState.partsTold]). */
    val partsTold: Set<String> = emptySet(),
)

/** Progresso di una sync in corso, mostrato nella UI. */
/**
 * Esito di una ricerca manuale sulla destinazione: tutti i risultati con punteggio e provenienza,
 * gia' ordinati dal piu' simile, e l'album del brano d'origine (trovato o no; null se il servizio non
 * riporta gli album e quindi non si puo' dire nulla).
 */
data class TargetSearch(
    val hits: List<Hit>, val album: String? = null, val albumFound: Boolean? = null,
    /** The hits are an album's songs, from its link pasted ([com.xlollx.songport.providers.MusicProvider.albumLink]). */
    val fromAlbumLink: Boolean = false,
    /** The songs to fix that album held, added with it ("Artist – Title"). */
    val added: List<String> = emptyList(),
) {
    /** Where a result came from: the song catalogue, the source track's album, or a wider catalogue (YouTube videos). */
    enum class Kind { SONG, ALBUM, VIDEO }
    /** [why]: what the matcher read in it against the song looked for; null for a search without one. */
    data class Hit(val track: Track, val score: Double, val kind: Kind, val why: com.xlollx.songport.sync.MatchExplain.Explained? = null)
    fun of(kind: Kind): List<Hit> = hits.filter { it.kind == kind }
}

data class Progress(
    val step: Step, val done: Int = 0, val total: Int = 0, val label: String? = null,
    /** NETWORK_RETRY: this try of [attempts]. */
    val attempt: Int = 0, val attempts: Int = 0,
) {
    /**
     * WAITING: il servizio limita le richieste; done/total = secondi trascorsi/da attendere.
     * NETWORK_RETRY: the connection to [label] (the service) failed; done/total as for WAITING, then
     * try [attempt] of [attempts].
     */
    enum class Step { FETCH_SOURCE, CREATE_TARGET, FETCH_TARGET, MATCHING, WAITING, NETWORK_RETRY, ADDING, REMOVING, BACKUP, DEDUPE,
        /** Each song moved to its place. */
        ORDERING,
        /** Another job of Trackhop writes to the same playlist: this one waits for it. */
        HELD,
    }
    /** A wait that passes by itself (the service's limit, or the connection): a pause lets it run on. */
    val isWait: Boolean get() = step == Step.WAITING || step == Step.NETWORK_RETRY
    /** Percentuale del passo corrente, quando il totale e' noto. */
    val percent: Int? get() = if (total > 0) (done * 100 / total).coerceIn(0, 100) else null
}

/** [code]: the HTTP status behind the message, when there is one (0 otherwise). */
class ProviderException(message: String, cause: Throwable? = null, val code: Int = 0) : Exception(message, cause)

/**
 * The cause of a [ProviderException] after which the service must not be asked again in this run
 * (Last.fm's website refusing a search, #239): the sync stops searching at once with its message,
 * keeps what was matched, and waits for no retry.
 */
open class NoRetry(message: String = "not to be asked again in this run") : Exception(message)

/**
 * A [NoRetry] for a quota counted by the day (YouTube's): used up until [renewsAt], a time of day where
 * the user is ([renews], the same moment in epoch ms). No wait helps before then; the sync says when its
 * search can go on, and goes on by itself then (sync/DailyResume).
 */
class DailyLimit(val renewsAt: String, val renews: Long = com.xlollx.songport.sync.QuotaMeter.renewal()) : NoRetry("the daily quota is used up until $renewsAt")

/**
 * An add of several tracks where the service refused some ([refused]: track id to the reason it
 * gave) and added the rest; [present] were already there. The sync lists the refused as not added
 * and does not try the others again (they would go in twice).
 */
class TracksRefused(val refused: Map<String, String>, val present: Set<String> = emptySet()) :
    Exception("${refused.size} track(s) refused: ${refused.values.firstOrNull().orEmpty()}")

/**
 * An add the service stopped part way, most often because it limited the requests (too many, a
 * quota): [notAdded] are the ids it did not take, [present] those already there, [why] its answer
 * in words (no ids, no tokens). The rest were added. A sync leaves [notAdded] for its next run:
 * matched, never "not found". [cause]: a [DailyLimit] when it was the quota of the day.
 */
class AddsLimited(val notAdded: Set<String>, val why: String, val present: Set<String> = emptySet(), cause: Throwable? = null) :
    Exception("${notAdded.size} track(s) not added: $why", cause)

/**
 * A playlist that is written again whole in more than one call, stopped part way: it holds [there] of
 * its [of] songs, and the connector puts the rest back before it is read next. Never a note under a
 * run that went well: the run fails with [message]. No cause on purpose (it goes to the log): a lost
 * connection would be said in its place.
 */
class PlaylistCut(val there: Int, val of: Int, message: String) : Exception(message)

/**
 * A removal the service stopped part way because it limited the requests: [left] are the ids it was
 * not asked for or did not take, [kept] those it refused to remove, [why] its answer in words. The
 * rest were removed. A sync leaves [left] for its next run.
 */
class RemovalsLimited(val left: Set<String>, val why: String, val kept: Set<String> = emptySet()) :
    Exception("${left.size} track(s) not removed: $why")

/** How much of a source of [source] songs, [notFound] of them not found, a playlist of [inTarget] songs holds: what a sync's card says of it. */
data class Coverage(val inTarget: Int, val source: Int, val notFound: Int) {
    /** The source's songs that are there: never one that was not found, never more than the playlist has. */
    val held: Int get() = minOf(inTarget, source - notFound).coerceAtLeast(0)
    val fraction: Float get() = if (source > 0) held.toFloat() / source else 0f
    /** 100 only when nothing is missing. */
    val percent: Int get() = Math.round(fraction * 100).coerceAtMost(if (held < source) 99 else 100)
    /** The playlist has songs of its own, or keeps what the source has let go: a share of the source says nothing of its size. */
    val holdsMore: Boolean get() = inTarget > source
}
