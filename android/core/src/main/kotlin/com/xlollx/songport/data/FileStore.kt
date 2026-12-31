package com.xlollx.songport.data

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.json
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Serializable
data class Settings(
    val notifyOnSync: Boolean = true,
    /** "N new songs missing on <server>" after a scheduled run grows the Missing on my server list (needs [notifyOnSync] too). */
    val notifyWanted: Boolean = true,
    /** Strumenti per chi sviluppa o segnala: log delle connessioni, rapporto tecnico, cattura traffico. */
    val developerOptions: Boolean = false,
    /** Commands from automation apps (Tasker, MacroDroid…) and the end-of-sync event: off until turned on. */
    val automation: Boolean = false,
    /** The traffic captures (a development aid that records what is done on a site): shown only after 7 taps on the version. */
    val captureUnlocked: Boolean = false,
    /** Chiedere al catalogo Deezer l'ISRC dei brani che non lo portano (vedi IsrcOracle). */
    val isrcLookup: Boolean = true,
    /**
     * "Synced with Trackhop" on the last line of the description of the playlists a sync writes to,
     * never over what is written there (see sync/Signature). On unless turned off.
     */
    val descriptionSignature: Boolean = true,
    /**
     * "Always ask me" about one song that is several tracks on a personal server ([com.xlollx.songport.sync.PartsOffers.byItself]).
     * Off: the tracks are put together by themselves where title, artist, album, places and lengths all agree.
     */
    val askParts: Boolean = false,
    /** Pictures in Discover (Ticketmaster's concert images, Discogs' record covers); [discoverImagesWifiOnly]: only off mobile data. */
    val discoverImages: Boolean = true,
    val discoverImagesWifiOnly: Boolean = false,
    /** Client ID inseriti dall'utente, per servizio (vuoto = usa quello della build). */
    val clientIds: Map<String, String> = emptyMap(),
    /**
     * Client secret, solo per i flussi "installed app" che lo richiedono (Google).
     * Non e' un vero segreto: Google stesso dichiara che nelle app installate non e' confidenziale,
     * ed e' l'utente a incollare il proprio. Resta comunque sul dispositivo.
     */
    val clientSecrets: Map<String, String> = emptyMap(),
    val deezerRedirectUrl: String = "",
    /** Account aggiuntivi per servizio: "spotify" -> ["2", "3"]. */
    val extraAccounts: Map<String, List<String>> = emptyMap(),
    /** Connectors shown in Accounts, in order: provider ids ("spotify", "spotify@2", "csv"). */
    val connectors: List<String> = emptyList(),
    /** User-given connector names, by provider id. */
    val connectorNames: Map<String, String> = emptyMap(),
    /** The colour each connector wears as a ring round its logo, by provider id: an [AccountColors] key; absent = none. */
    val connectorColors: Map<String, String> = emptyMap(),
    /**
     * The station of each radio connector, by connector id ("radio", "radio@2"): one connector per
     * station, as many as wanted (sync/RadioConnectors). Absent for every other connector.
     */
    val radioStations: Map<String, com.xlollx.songport.model.RadioStation> = emptyMap(),
    /** True once existing connections have been turned into connectors (one-time migration). */
    val connectorsInit: Boolean = false,
    /** Richiedi impronta/PIN all'apertura dell'app. */
    val appLock: Boolean = false,
    /** Schermata di benvenuto gia' vista. */
    val onboardingDone: Boolean = false,
    /** Cartella (URI ad albero del selettore di sistema) dove copiare i backup; vuoto = nessuna. */
    val backupFolder: String = "",
    /** Desktop and Docker: the copies in [backupFolder] older than this many days are deleted ([OldBackups]); 0, the default, keeps them all. */
    val backupKeepDays: Int = 0,
    /**
     * "Missing on my server" saved to a folder after every sync (sync/WantedFolder): the folder (the
     * system picker's tree URI on the phone, a path on the server); blank = off.
     */
    val wantedFolder: String = "",
    /** Where the game connectors (osu!, Beat Saber) write the playlists they are the target of (the phone's picker tree URI, a path on the server); blank = none. */
    val gamesFolder: String = "",
    /** The Clone Hero / YARG songs folder, read only (the phone's picker tree URI, a path on the server); blank = none. */
    val cloneHeroFolder: String = "",
    /** Kodi's playlists/music folder, where its playlists are written as .m3u (the phone's picker tree URI, a path on the server); blank = none. */
    val kodiFolder: String = "",
    /** The folder whose playlist files become File playlists and are followed (sync/FolderWatch), read only (the phone's picker tree URI, a path on the server); blank = off. */
    val watchedFolder: String = "",
    /** The formats written there: [com.xlollx.songport.sync.Wanted.Format] names, lower case, comma separated. */
    val wantedFolderFormats: String = "csv",
    /** Also one file per sync (each sync's own list), besides the whole list. */
    val wantedFolderPerSync: Boolean = false,
    /** Phone: after each sync to a personal server, also send its own missing list to the Trackhop server ("Coordinate with my server" on). */
    val wantedSendToServer: Boolean = false,
    /** Phone: after a failed sync, send the app's log to the Trackhop server ("Coordinate with my server" on); the Log's button sends it on demand. */
    val logsToServer: Boolean = false,
    /** Server: how many days the logs the phones sent are kept (sync/DeviceLogs). */
    val deviceLogDays: Int = 14,
    /**
     * How many copies of each service are kept from before a big sync (sync/DestinationCopies): the
     * service's playlists and library saved before a run that changes much of it. 0: no copies.
     */
    val destinationCopies: Int = com.xlollx.songport.sync.DestinationCopies.DEFAULT_KEEP,
    /** How many days back the playlists' versions go (sync/PlaylistHistory, the time machine); 0: none are kept. */
    val historyDays: Int = com.xlollx.songport.sync.PlaylistHistory.DEFAULT_DAYS,
    /** The playlists by rules (sync/RuleList), the sources of syncs that keep themselves up to date. */
    val ruleLists: List<com.xlollx.songport.sync.RuleList> = emptyList(),
    /** The Telegram chats used for music (chat/MusicChats), each by its notification channel: no token, chat id or name. */
    val musicChats: List<com.xlollx.songport.chat.MusicChat> = emptyList(),
    /** Ogni quanto copiare i backup nella cartella; MANUAL = solo a richiesta. */
    val backupSchedule: com.xlollx.songport.model.Schedule = com.xlollx.songport.model.Schedule.MANUAL,
    /** How imported M3U, PLS and text files read "A - B - C" names: a PlaylistFiles.NameLayout name (#49). */
    val fileNameLayout: String = "AUTO",
    /** The user's patterns for CUSTOM, one per entry, tried in order (sync.NamePatterns). */
    val fileNamePatterns: List<String> = emptyList(),
    /** Once a week, look through the playlists for tracks the services no longer play, and say so; never change anything. */
    val unplayableCheck: Boolean = false,
    /** Once a day, say what came and went in the playlists kept an eye on (sync/PlaylistNotices). */
    val watchNotices: Boolean = true,
    /** Look, now and then, whether a song that did not play and that the person kept or took out plays again, and ask (sync/PlaysAgain). */
    val playsAgain: Boolean = true,
    /** The playlists the user keeps an eye on (sync/WatchedPlaylists), theirs or somebody else's. */
    val watched: List<com.xlollx.songport.sync.WatchedPlaylist> = emptyList(),
    /** The copies of playlists that came by link, for their next links to update (sync/LinkUpdates). */
    val linkCopies: List<com.xlollx.songport.sync.LinkCopy> = emptyList(),
    /** The folders of playlists kept in sync (sync/FolderSyncs): a playlist added to one gets its sync too. */
    val keptFolders: List<com.xlollx.songport.sync.KeptFolder> = emptyList(),
    /** By a File playlist's name, the folders it was in where it came from, the outermost first (LocalFilesProvider). */
    val fileFolders: Map<String, List<String>> = emptyMap(),
    /** Sync che ha fatto scattare la richiesta di contributo, finche' l'utente non risponde. */
    val supportPromptReport: String? = null,
    /** Richiesta di contributo gia' mostrata e chiusa: non torna piu'. */
    val supportPromptDone: Boolean = false,
    /** Times the app was opened (one per process start): every tenth open shows the coffee card once. */
    val appOpens: Int = 0,
    /** The open count at which the coffee card was last answered, so it is not shown twice in the same open. */
    val supportNudgeSeen: Int = 0,
    /** Where a shared track link went last (provider id): the sheet opens on it next time. */
    val shareTarget: String = "",
    /** Light or dark: "SYSTEM" (follow the phone), "LIGHT" or "DARK". */
    val themeMode: String = "SYSTEM",
    /**
     * The old brand theme's Material You switch, read only to carry it over ([Looks.migrated]): on there,
     * it becomes [wallpaperAccents]. Always false once the settings are loaded.
     */
    val dynamicColor: Boolean = false,
    /** The wallpaper's colours (Material You, Android 12+) on the style's accents: buttons, selections, links, Vinyl's record. */
    val wallpaperAccents: Boolean = false,
    /**
     * The look beside light/dark: a [Looks] key, Vinyl unless another style is chosen. Absent (a state
     * from before the styles), the old default's key, which [Looks.migrated] turns into Vinyl.
     */
    val themeStyle: String = Looks.OLD_DEFAULT,
    /** The style's material (brushed metal, grooves, wood grain) drawn; off: its flat colours only. */
    val themeTexture: Boolean = true,
    /** The style the home-screen widgets' colours follow, when not the app's ([themeStyle]): chosen in the style's "Apply to" dialog. */
    val widgetStyle: String? = null,
    /** A sync's colour washes its whole card; null: the style's own way (an accent). */
    val themeFillCards: Boolean? = null,
    /** How coloured sync cards wear their colour (CardAccent key) unless a sync chooses its own. */
    val cardAccent: String = "classic",
    /** How the last runs show under a card's figures (RunHistoryStyle key). */
    val runHistoryStyle: String = "bars",
    /** Where a sync card shows its status: "badge" on the services' logos, or "footer" as a pill by the schedule. */
    val cardStatusPlace: String = "footer",
    /**
     * Which cards glow with their two services' brand colours: "plain" (those with no colour of their
     * own), "all", or "off". A card's own choice (SyncJob.routeGlow) comes first.
     */
    val routeGlowMode: String = "plain",
    /** Syncs whose removals Discover › Vanished songs leaves out: marked there as a playlist that changes by itself. */
    val vanishedHiddenSyncs: Set<String> = emptySet(),
    /** The refreshed sync cards (big numbers, run history): on unless turned off in Appearance. */
    val newLook: Boolean = true,
    /** How big the sync cards are (CardSize key: "large", "medium", "small"); a phone on its side caps it. */
    val cardSize: String = "large",
    /** Syncs as small tiles in a grid (name, services, status) instead of full cards. */
    val minimalSyncs: Boolean = false,
    /** Starred syncs shown first, dragged among themselves only; off: they go anywhere in the order. */
    val favoritesOnTop: Boolean = true,
    /** The small "?" beside options (ui/Help.kt): on unless turned off in Appearance; the guides stay in Settings › Help › How to. */
    val helpButtons: Boolean = true,
    /** The Discover tab's cards in the user's order, by id (sync/DiscoverOrder); empty = the default order. */
    val discoverOrder: List<String> = emptyList(),
    /** The guided first sync was finished or skipped: it is no longer offered on the empty Syncs tab. */
    val tourDone: Boolean = false,
    /**
     * The newest release whose "What's new" this device has seen ("1.4"), so it opens once per
     * release with one; "" = none yet (an update from before the sheet, or a fresh install still in
     * the welcome, which marks it when it ends). Per device: a configuration file leaves it out.
     */
    val whatsNewSeen: String = "",
    /**
     * Settings › Developer options › Preview upcoming features: this device shows the features of Trackhop
     * 1.18 in a build where they are still hidden ([com.xlollx.songport.Features]). Per device: a
     * configuration file leaves it out.
     */
    val preview2: Boolean = false,
    /** Connectors (provider ids) the user left out of the Wrapped: the chips start from this choice next time. */
    val wrappedSkipped: Set<String> = emptySet(),
    /**
     * What the Wrapped reads: a listening service's id, "libraries" ([hopbackLibraries]), "" for the best one connected;
     * once also "playlists" (the services not in [wrappedSkipped]) and "library:<connector>" (one service's library).
     */
    val wrappedSource: String = "",
    /**
     * The libraries last chosen for a Hopback of libraries ([wrappedSource] = "libraries"): per connector, every playlist
     * (a flag: new ones join by themselves) or those picked, and the liked songs or not.
     */
    val hopbackLibraries: List<com.xlollx.songport.sync.Wrapped.LibraryPick> = emptyList(),
    /** The period last chosen for a Wrapped of listening ([com.xlollx.songport.sync.Listening.Period.key]); "" = a month. */
    val wrappedPeriod: String = "",
    /** The songs and artists left out of Hopback and of the lifetime stats' lists ([com.xlollx.songport.sync.HopbackLeftOut]). */
    val hopbackLeftOut: List<com.xlollx.songport.sync.HopbackLeftOut.Entry> = emptyList(),
    /** Hopback's label (the picture shared) on a dark ground, not the paper. */
    val hopbackLabelDark: Boolean = false,
    /** The colour of Hopback's label, by its key (the app's HopbackLabel.INKS); "" = the press's crimson. */
    val hopbackLabelInk: String = "",
    /** Hopback's last picture shows the top songs as a cassette, not the record of the top artists (when it has 3 songs or more). */
    val hopbackLabelSongs: Boolean = false,
    /** The cassette's style, by its key (the app's HopbackCassette.Style); "" = the clear cassette. */
    val hopbackLabelTape: String = "",
    /** The "Did you know?" pill on Syncs (widgets, shortcuts, automation) was closed or opened: not shown again. */
    val tipsPillDismissed: Boolean = false,
    /**
     * This installation's own id, made the first time a configuration file is written or read: a
     * file from another id is another device's. Per device: a configuration file leaves it out of
     * the settings and names it beside them.
     */
    val deviceId: String = "",
    /** The Roast's last level ([com.xlollx.songport.ai.AiRoast.Level] by name); blank = the default. */
    val roastLevel: String = "",
    /** The user confirmed once being 18 or older, for the Roast's explicit language. */
    val roastAdultConfirmed: Boolean = false,
    /** The named colours the syncs can wear (SyncJob.label); see sync/Labels. */
    val labels: List<com.xlollx.songport.model.Label> = emptyList(),
    /** The saved schedules the syncs can be linked to (SyncJob.scheduleId); see sync/Schedules. */
    val savedSchedules: List<com.xlollx.songport.model.SavedSchedule> = emptyList(),
    /** The artists followed in Discover, and what to be told about each (sync/ArtistAlerts). */
    val followedArtists: List<com.xlollx.songport.sync.ArtistAlerts.Followed> = emptyList(),
    /** Alerts for the artists followed: the background look on or off, once a week instead of a day, Wi-Fi only. */
    val artistAlerts: Boolean = true,
    val artistAlertsWeekly: Boolean = false,
    val artistAlertsWifiOnly: Boolean = false,
    /** What an artist followed from now on is checked for. */
    val artistAlertKinds: com.xlollx.songport.sync.ArtistAlerts.Kinds = com.xlollx.songport.sync.ArtistAlerts.Kinds(),
    /** The alerts on the records of the Discogs wantlist, by release id (sync/Discogs): looked at with the artists followed. */
    val discogsWantAlerts: Map<String, com.xlollx.songport.sync.Discogs.WantAlert> = emptyMap(),
    /** The venues followed in Discover › Concerts, and the city typed for "Concerts near you" (sync/Venues). */
    val followedVenues: List<com.xlollx.songport.sync.Venues.Venue> = emptyList(),
    val concertCity: String = "",
    /** Settings › Notifications › Concerts: which ticket and date alerts are wanted (sync/ConcertAlerts). */
    val concertAlerts: com.xlollx.songport.sync.ConcertAlerts.Kinds = com.xlollx.songport.sync.ConcertAlerts.Kinds(),
    /** Settings › Blocklist: artists and songs never added anywhere (sync/Blocklist); empty = off. */
    val blocklist: List<com.xlollx.songport.sync.Blocklist.Entry> = emptyList(),
    /** "Skip known AI artists" (sync/AiArtists): the switch (off by default), the artists the user said are not AI (by AiArtists.key), and when the list was last downloaded. */
    val skipAiArtists: Boolean = false,
    val aiNotAi: List<String> = emptyList(),
    val aiListAt: Long = 0,
    /** The warning that writing to Synology Audio Station is experimental, confirmed once in the sync editor. */
    val synologyWriteAck: Boolean = false,
    /** A copy a month of the play counts of the personal servers, kept here (sync/PlayHistory). */
    val playHistory: Boolean = true,
    /** The sets of options kept under a name, to give to any sync (sync/SyncProfiles). */
    val syncProfiles: List<com.xlollx.songport.sync.SyncProfile> = emptyList(),
    /** The Plex accounts (connector ids) whose own star ratings a sync that copies stars may change; the others keep theirs (RatingWriter.replaces). */
    val starsReplace: Set<String> = emptySet(),
)

/** Unita' di quota consumate in un giorno (chiave = data nel fuso del servizio). */
@Serializable
data class QuotaDay(val day: String, val units: Long)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class StoreData(
    /** Every job, the one-off transfers ([SyncJob.oneOff]) included: what the user calls syncs are [syncs]. */
    val jobs: List<SyncJob> = emptyList(),
    /** Ultimi report, dal piu' recente. */
    val reports: List<SyncReport> = emptyList(),
    /** Tracks added by finished runs that fell off [reports] (kept to [FileStore.MAX_REPORTS]): "Tracks moved" never goes down. */
    val droppedAdded: Int = 0,
    /** Cache abbinamenti: "srcProvider:trackId>dstProvider" -> id brano sulla destinazione. */
    val matchCache: Map<String, String> = emptyMap(),
    /**
     * The matches of [matchCache] the engine found by itself, same key -> "<Matcher.REVISION>|<target id>":
     * a later matching checks them again (see [FileStore.autoRevision]). One chosen or confirmed by
     * the user has none, nor has one saved before 2.2: both stay as they are.
     */
    val autoMatches: Map<String, String> = emptyMap(),
    /**
     * When each match of [matchCache] was last used by a plan, same key -> the day ([FileStore.day]):
     * past [FileStore.MAX_MATCHES] the least recently used go first ([FileStore.leastUsedOut]), so the
     * matches every run needs stay however many others come after them. A match with no mark (saved
     * before the marks were kept, or brought by a configuration file) counts as the least recently
     * used, the oldest saved first among those. Stays on the device: a configuration file leaves it out.
     */
    val matchUsed: Map<String, Int> = emptyMap(),
    /** Ricerche senza esito, stessa chiave -> quando (epoch ms): non si ripetono per un mese ([FileStore.MISS_TTL_MS]). */
    val missCache: Map<String, Long> = emptyMap(),
    /** The [Matcher.REVISION] the misses were found under: another one searches them again. */
    val missRevision: Int = 0,
    /** The [Matcher.SERVER_REVISION] the misses on personal servers were found under: another one searches those again. */
    val serverMissRevision: Int = 0,
    /**
     * Tracks a service said a playlist holds although its listing leaves them out (Amazon Music
     * answering DUPLICATE_TRACK), key [FileStore.presentKey] -> when (epoch ms): present, not to be
     * added again on every run.
     */
    val presentUnlisted: Map<String, Long> = emptyMap(),
    /**
     * Target entries a Mirror sync removed and found again on its next run (Amazon Music answering
     * the removal without taking the entry away), same keys as [presentUnlisted] -> when (epoch ms):
     * left alone instead of removed again on every run, until the memory expires.
     */
    val keptOnRemoval: Map<String, Long> = emptyMap(),
    /** What each sync added to and removed from its target in its last run, by job id: the next run checks it. */
    val lastWrites: Map<String, LastWrites> = emptyMap(),
    /** Source tracks the user declared absent from a destination service (same keys as the caches). */
    val ignoredTracks: Set<String> = emptySet(),
    val settings: Settings = Settings(),
    /** Quota API stimata per servizio (oggi YouTube). */
    val quota: Map<String, QuotaDay> = emptyMap(),
    /** Large removals the user confirmed in a preview, by job id: one use, by the next run started by hand. */
    val removalConfirmations: Map<String, RemovalConfirmation> = emptyMap(),
    /** Syncs whose much smaller target the user agreed, in the preview, to sync anyway, and when. */
    val shrinkConfirmations: Map<String, Long> = emptyMap(),
    /** The Wrapped made, the newest first (figures only, no tracks): at most [Wrapped.MAX_HISTORY]. */
    val wrapped: List<Wrapped.Saved> = emptyList(),
    /** What the two sides of a two-way pair with removals both held after its last complete run, by [FileStore.pairKey]. */
    val pairStates: Map<String, PairState> = emptyMap(),
    /** What each sync's source counted and did not list, by job id: a removal is made only on a gap that lasts. */
    val listingGaps: Map<String, com.xlollx.songport.sync.ListingGap> = emptyMap(),
    /** What each sync's target is known to hold, by job id: a song of it that is not listed is not added again at once. */
    val targetSongs: Map<String, com.xlollx.songport.sync.TargetSongs> = emptyMap(),
    /** The "Missing on my server" list's memory, by entry id (see sync/Wanted): when each was first seen, and the ones ticked. */
    val wanted: Map<String, WantedMark> = emptyMap(),
    /** When that list was first worked out (0 = never yet): what it held then is not news for the webhook. */
    val wantedSince: Long = 0,
    /** Entries other devices sent to this list (the phone's own "missing", POST /api/v1/wanted/import); see [com.xlollx.songport.sync.Wanted.importFrom]. */
    val wantedImports: List<WantedImport> = emptyList(),
    /**
     * The review's choices (ignored, matched by hand, kept), with when each was made, by the match
     * caches' key: what is shared with the user's own server (sync/ReviewDecisions), the newest one winning.
     */
    val reviewDecisions: Map<String, com.xlollx.songport.sync.ReviewDecision> = emptyMap(),
    /** Songs that a search recognised as several tracks on the other service, offered in the review (sync/PartsOffers). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val partsOffers: Map<String, com.xlollx.songport.sync.PartsOffer> = emptyMap(),
    /**
     * Pairs of songs of two services that read alike and are two, by the person's word ([FileStore.twoKey]), with when it was
     * said (epoch ms): never matched to each other, either way, unless the person chose one for the other since.
     */
    val twoSongs: Map<String, Long> = emptyMap(),
    /** Syncs handed over to the user's own server, by job id (sync/ServerSyncs): this device no longer runs them. */
    val handedOver: Map<String, com.xlollx.songport.sync.HandedOver> = emptyMap(),
    /**
     * Syncs of this device the user paired with the same sync on their server, by job id -> the
     * server's sync id: their review choices are exchanged too (only those the user chose).
     */
    val serverPairs: Map<String, String> = emptyMap(),
    /** The shared playlists this device takes part in (see shared/SharedGroups); their logs live in files of their own. */
    val groups: List<com.xlollx.songport.shared.SharedGroup> = emptyList(),
    /** The collections of shared playlists this device takes part in (see shared/Collections): each one's playlists are [groups]. */
    val collections: List<com.xlollx.songport.shared.SharedCollection> = emptyList(),
    /**
     * The playlists whose description the sentence (see sync/Signature) was dealt with in, by
     * [FileStore.signedKey]: a positive figure is when it was settled, for good (added, already there,
     * or taken away by hand: never added again); a negative one is a failed try, minus the time (epoch
     * ms) it may be made again. The device's own memory: a configuration file leaves it out.
     */
    val signed: Map<String, Long> = emptyMap(),
    /**
     * "Later" in the To fix list (sync/ToFix): report id -> the source tracks set aside in it. A run
     * writes a new report, so a track comes back at the next run of its sync; reports no sync ends
     * with any more are dropped at the next write. Stays on the device: a configuration file leaves it out.
     */
    val toFixLater: Map<String, Set<String>> = emptyMap(),
    /**
     * Syncs a restore brought here without the plugin they need: their scheduled runs wait until it is
     * here ([com.xlollx.songport.plugins.PluginNeeds.waits]). Stays on the device; not written while there is none.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val pluginWaits: Set<String> = emptySet(),
    /**
     * When the saved matches to each account of a server whose ids can change were last found good
     * (see sync/LostMatches), by connector id: checked again a day later, not on every run.
     */
    val idChecks: Map<String, Long> = emptyMap(),
    /**
     * The open offer to keep a sync up to date on its own (the app's ScheduleOffer): the id of the
     * report of the first clean run by hand it was made after, shown as a card on the Syncs list until
     * it is answered. Stays on the device: a configuration file leaves it out.
     */
    val scheduleOffer: String? = null,
    /** The syncs that were offered that, by job id: each is asked once, never twice. Stays on the device too. */
    val scheduleOffered: Set<String> = emptySet(),
    /** The syncs a quota of the day stopped, by job id, and when each goes on by itself (sync/DailyResume). Stays on the device too. */
    val dailyResume: Map<String, com.xlollx.songport.sync.DailyResume.Plan> = emptyMap(),
    /** The syncs turned off to put a playlist back as it was, until each is on again or the person says to leave them so (sync/AfterPutBack). Stays on the device too. */
    val undoPauses: List<com.xlollx.songport.sync.AfterPutBack.Paused> = emptyList(),
    /** The target songs each sync holds for the user's own files, by job id (sync/OwnFiles): never removed for a file gone. */
    val ownFiles: Map<String, Set<String>> = emptyMap(),
    /** The syncs that said, once, that they leave the user's own files out, by job id. */
    val ownFilesTold: Set<String> = emptySet(),
    /** Only in the file, never here: the removals of the syncs it holds as adding only, for a version before 2.6.0 ([com.xlollx.songport.sync.OwnFiles.forOlder]). Not written while there are none. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val ownFilesRemovals: Map<String, com.xlollx.songport.sync.OwnFiles.Removes> = emptyMap(),
    /** The [com.xlollx.songport.sync.ServerKeys.REVISION] the caches' keys are written under: 0, a state from before each server of one's own had its keys. */
    val serverKeys: Int = 0,
) {
    /** The user's syncs: [jobs] without the one-off transfers ([SyncJob.oneOff]), which never show or run as syncs. */
    val syncs: List<SyncJob> get() = jobs.filterNot { it.oneOff }
}

/** One track another device (origin "app": the phone) says it misses on its server; the newest send of an origin replaces its older one. */
@Serializable
data class WantedImport(
    val origin: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long = 0,
    val isrc: String? = null,
    val at: Long = 0,
)

/**
 * One entry of the "Missing on my server" list as this device remembers it: when it first showed up,
 * and whether the user ticked it (got it: hidden). A backup carries the ticked ones ([ConfigBackup.Snapshot.got]).
 */
@Serializable
data class WantedMark(
    val firstSeen: Long,
    val got: Boolean = false,
    /** For one a backup brought: kept until then though no run here has found its song missing yet; 0 for the others. */
    val until: Long = 0,
)

/**
 * The common state of a two-way pair: the tracks both playlists held after the last complete run
 * of either half. The next run reads a track against it: on one side and not here, it was added
 * there and is copied; here and gone from one side, it was removed there and leaves the other too.
 * Like [LastWrites] it belongs to the device that ran the syncs: a configuration file leaves it
 * out, so a pair imported elsewhere starts by noting the state, and removes nothing on that run.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PairState(
    /** The two playlists ("service|playlist"), [a] on the left of [links] and [b] on the right. */
    val a: String,
    val b: String,
    /** Track id on [a] -> the id of the same track on [b]. */
    val links: Map<String, String> = emptyMap(),
    /** When it was written: a track a service says was added after it is new, whatever the links say. */
    val at: Long = 0,
    /**
     * Tracks that only the playlist of a multi sync's member holds and that it does not pass on to the
     * others, by their id there ([com.xlollx.songport.shared.NwayRestart]): its service never removes a
     * song, so they may well be ones removed elsewhere. Read by 2.5.0 and up; 2.4.6 leaves it out.
     */
    val held: Map<String, com.xlollx.songport.sync.Named> = emptyMap(),
    /**
     * By side (as [a] and [b]), the tracks of [links] that Trackhop put there and no listing has shown
     * yet: a service that answers "added" and lists the song hours later, or never. Not listed is not
     * removed for these, until they have been listed once. A side that is not in the map is not known:
     * the state is of a version before 2.5.0.
     */
    val unseen: Map<String, Set<String>> = emptyMap(),
    /** Of a multi sync: the songs of [links] that the member's playlist counts and no longer lists. No state was written with any before 2.5.0. */
    val hidden: com.xlollx.songport.sync.HiddenSongs = com.xlollx.songport.sync.HiddenSongs(),
    /**
     * By side, the tracks of [links] that left its playlist because its service no longer has them
     * ([com.xlollx.songport.sync.GoneSongs]): removed by nobody, also once the service has them again,
     * until they are back in the playlist or the user lets them go. Each with whether a run has said it.
     */
    val lost: Map<String, Map<String, Boolean>> = emptyMap(),
    /**
     * Links that [links] has no room for: a song of [a] that is several tracks on [b] ([com.xlollx.songport.sync.SongParts]) while another of
     * [b] is several on [a]. Only then: one alone turns the two sides round, and [links] holds them all.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val more: Map<String, List<String>> = emptyMap(),
    /** The tracks of such songs that were taken off one side, the song staying on the other: a run has said it of these. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val partsTold: Set<String> = emptySet(),
) {
    /** Every link, [a]'s track first. */
    val pairs: List<Pair<String, String>> get() = if (more.isEmpty()) links.toList() else links.toList() + more.flatMap { (x, all) -> all.map { x to it } }

    /** Only the links that [keep] says (of [a]'s track and [b]'s). */
    fun only(keep: (String, String) -> Boolean): PairState = copy(
        links = links.filter { (x, y) -> keep(x, y) },
        more = if (more.isEmpty()) more else more.mapValues { (x, all) -> all.filter { keep(x, it) } }.filterValues { it.isNotEmpty() },
    )
}

/**
 * The target ids one run of a sync added and removed on [targetId]. The next run compares them with
 * the target's listing: an id added a moment ago that the listing still leaves out is on the target
 * but unlisted (YouTube's Liked music keeps out a liked video), an id removed a moment ago that is
 * still listed is one the service does not let go.
 */
@Serializable
data class LastWrites(val targetId: String, val added: Set<String> = emptySet(), val removed: Set<String> = emptySet(), val at: Long = 0)

/** The target track ids the user saw in the preview and agreed to remove, and when. */
@Serializable
data class RemovalConfirmation(val trackIds: Set<String>, val at: Long)

/**
 * Stato persistente dell'app: un unico file JSON (piccolo), esposto come StateFlow alla UI.
 * Le scritture sono serializzate su un thread dedicato e atomiche (tmp + rename).
 */
open class FileStore(val dir: File) {
    private val file = File(dir, "store.json")

    /**
     * Set when the saved state was there but could not be read (cut short by a power cut, written by
     * a newer version): the copy of it kept aside, untouched. The store starts empty, and whoever
     * runs it says so (the app with a notice, the server in its log) instead of quietly forgetting
     * every sync; the copy is what a restore by hand starts from.
     */
    var damagedCopy: File? = null
        private set

    /**
     * Set when the saved state could be read only leniently ([lenient]): written by a newer version
     * (an option this one does not know), its file kept aside as it was. Null otherwise.
     */
    var readLenientlyCopy: File? = null
        private set

    private val _unsaved = MutableStateFlow<String?>(null)
    /** Why the last write of the state failed (a full disk, a folder that went away), for whoever shows it; null once one succeeds. */
    val unsaved: StateFlow<String?> get() = _unsaved
    /** [unsaved] now. */
    val writeError: String? get() = _unsaved.value
    private val writer = Executors.newSingleThreadScheduledExecutor()
    private var pendingWrite: java.util.concurrent.ScheduledFuture<*>? = null
    private val lock = Any()

    /**
     * The last good copy of the state (`store.json.bak`): what a start read well, then what was saved
     * well since, written whole ([AtomicFiles]) and no more than once every [GOOD_COPY_EVERY_MS]. One
     * file. When a start finds the state unreadable, the copy stops being renewed ([goodCopyOffer], a
     * marker beside it that survives the next starts): it is what the person is offered to go back to,
     * and the empty state the app started with must not take its place.
     */
    private val goodCopy = File(dir, GOOD_COPY)
    private val goodCopyOffer = File(dir, "$GOOD_COPY.offer")
    @Volatile private var goodCopyAt = 0L

    /**
     * What this start read well, until it is the last good copy: written a moment after the start
     * ([START_COPY_DELAY_MS]), so nobody waits for it, and always before anything is written over
     * the state ([write]). A start cut short in between leaves the state as it was read, and the
     * next start makes the copy.
     */
    private var startCopy: String? = null

    private val _state = MutableStateFlow(load().also { Providers.configure(it.settings.extraAccounts, it.settings.connectorNames, it.settings.connectors) })
    val state: StateFlow<StoreData> get() = _state
    val data: StoreData get() = _state.value

    /**
     * What is wrong with the saved state, for a card where the person looks (the app's Syncs tab):
     * [damaged] the state could not be read at this start and the app began empty; [goodCopyAt] when
     * the last good copy was written, if there is one to go back to ([restoreGoodCopy]). Null when
     * all is well, and once the person restored the copy or said to go on without it.
     */
    data class Notice(val damaged: Boolean, val goodCopyAt: Long?)

    private val _notice = MutableStateFlow(
        (if (goodCopyOffer.exists() && goodCopy.exists()) goodCopy.lastModified() else null).let { at -> if (damagedCopy != null || at != null) Notice(damagedCopy != null, at) else null },
    )
    val notice: StateFlow<Notice?> get() = _notice

    /**
     * The last good copy put in place of the state, because the person asked: never by itself, since a
     * sync deleted after the copy was made would run again. What the state held until now is kept
     * beside it (`store.json.before-restore`). False, and nothing changed, when the copy cannot be read or saved.
     */
    fun restoreGoodCopy(): Boolean {
        keepStartCopy()
        val restored = runCatching { read(json.decodeFromString<StoreData>(goodCopy.readText())) }.getOrNull() ?: return false
        flush()
        runCatching { if (file.exists()) AtomicFiles.copy(file, File(file.parentFile, BEFORE_RESTORE)) }
        val before = synchronized(lock) { _state.value.also { _state.value = restored } }
        Providers.configure(restored.settings.extraAccounts, restored.settings.connectorNames, restored.settings.connectors)
        flush()
        if (writeError != null) {
            // Not saved: the state the app shows stays the one on the disk, the copy still on offer.
            synchronized(lock) { _state.value = before }
            Providers.configure(before.settings.extraAccounts, before.settings.connectorNames, before.settings.connectors)
            return false
        }
        goodCopyOffer.delete()
        damagedCopy = null
        _notice.value = null
        return true
    }

    /** The person goes on with the state as it is: the notice goes, and the copy is renewed again from now on. */
    fun dismissNotice() {
        goodCopyOffer.delete()
        _notice.value = null
    }

    /** [text], just read or written well, becomes the last good copy; not while one is on offer, and not too often. */
    private fun keepGoodCopy(text: String, now: Long = System.currentTimeMillis()) {
        if (now - goodCopyAt < GOOD_COPY_EVERY_MS || goodCopyOffer.exists()) return
        goodCopyAt = now
        // Never failing a load or a save: the copy is a help, not the state.
        runCatching { AtomicFiles.write(goodCopy, text) }
    }

    /**
     * A state just read, as this version keeps it: radio and Shazam syncs on their connectors, labels,
     * schedules and styles tidy, and the caches' keys per server of one's own (sync/ServerKeys).
     */
    private fun read(d: StoreData): StoreData =
        Looks.normalized(com.xlollx.songport.sync.RadioConnectors.normalized(com.xlollx.songport.sync.Schedules.normalized(null, com.xlollx.songport.sync.Labels.normalized(com.xlollx.songport.sync.ServerKeys.normalized(chosen(d))))))

    private fun chosen(d: StoreData) =
        if (d.ownFilesRemovals.isEmpty()) d else d.copy(jobs = com.xlollx.songport.sync.OwnFiles.asChosen(d.jobs, d.ownFilesRemovals), ownFilesRemovals = emptyMap())

    private fun load(): StoreData {
        if (!file.exists()) return read(StoreData())
        var text: String? = null
        return try {
            text = file.readText()
            // Radio and Shazam syncs from before their connectors are brought to them (sync/RadioConnectors).
            read(json.decodeFromString<StoreData>(text)).also { startCopy = text }
        } catch (e: Exception) {
            // Fallback, after the usual read: a newer version's state (the person went back a version)
            // read with what this one does not know left at its defaults, rather than an empty start.
            // The file as it was is kept aside first, never written over.
            val lenientRead = text?.let { t -> runCatching { read(lenient.decodeFromString<StoreData>(t)) }.getOrNull() }
            val aside = lenientRead?.let { runCatching { File(file.parentFile, "$NEWER_PREFIX${System.currentTimeMillis()}").also { file.copyTo(it, overwrite = true) } }.getOrNull() }
            if (lenientRead != null && aside != null) {
                readLenientlyCopy = aside
                file.parentFile?.listFiles { f -> f.name.startsWith(NEWER_PREFIX) }?.sortedByDescending { it.name }?.drop(MAX_DAMAGED)?.forEach { it.delete() }
                return lenientRead
            }
            // The last good copy is kept as it is from here on, until the person decides.
            if (goodCopy.exists()) runCatching { goodCopyOffer.createNewFile() }
            // Not readable: kept aside before anything is written over it, then an empty start.
            damagedCopy = runCatching {
                val keep = File(file.parentFile, "$DAMAGED_PREFIX${System.currentTimeMillis()}")
                file.copyTo(keep, overwrite = true)
                // A few at most: the newest are the ones worth looking at.
                file.parentFile?.listFiles { f -> f.name.startsWith(DAMAGED_PREFIX) }?.sortedByDescending { it.name }?.drop(MAX_DAMAGED)?.forEach { it.delete() }
                keep
            }.getOrNull()
            read(StoreData())
        }
    }

    /** The time as [update] notes it; a test sets its own. */
    var clock: () -> Long = System::currentTimeMillis

    /**
     * The syncs at a time of day that never ran and do not say since when that time counts (saved by a
     * version that did not note it, or noted by a clock since set back) count from now. Asked by whoever starts
     * the scheduled runs, before it looks for the ones due; nothing is written when there is none.
     */
    fun armTimed() {
        val jobs = data.jobs
        if (com.xlollx.songport.sync.Timing.armed(jobs, jobs, clock()) !== jobs) update { it.copy(jobs = it.jobs.toList()) }
    }

    fun update(fn: (StoreData) -> StoreData) {
        val next: StoreData
        synchronized(lock) {
            val before = _state.value
            val made = fn(before)
            // Whatever wrote the syncs or the labels, they are kept as Labels.normalized has them: a
            // label gives its colour to the card, a ready colour is its own label, tags are tidy.
            val labelled = if (made.jobs !== before.jobs || made.settings.labels !== before.settings.labels) com.xlollx.songport.sync.Labels.normalized(made) else made
            // And the syncs linked to a saved schedule follow it, whatever wrote either (sync/Schedules).
            val scheduled = if (labelled.jobs !== before.jobs || labelled.settings.savedSchedules !== before.settings.savedSchedules) com.xlollx.songport.sync.Schedules.normalized(before, labelled) else labelled
            // And a radio or Shazam sync is on its connector, however it was written (a configuration
            // file, a backup, an older form of the API): sync/RadioConnectors.
            val radio = if (scheduled.jobs !== before.jobs || scheduled.settings.radioStations !== before.settings.radioStations) com.xlollx.songport.sync.RadioConnectors.normalized(scheduled) else scheduled
            // And a sync at a time of day that never ran says since when its time counts (sync/Timing).
            val armed = if (radio.jobs !== before.jobs) com.xlollx.songport.sync.Timing.armed(before.jobs, radio.jobs, clock()).let { if (it === radio.jobs) radio else radio.copy(jobs = it) } else radio
            // And the style keys are this version's, whatever wrote them (a backup from before Vinyl was the default): Looks.
            val looks = if (armed.settings !== before.settings) Looks.normalized(armed) else armed
            // And a sync turned on again, by whatever way, is no longer one paused to put a playlist back.
            next = if (looks.undoPauses.isNotEmpty()) com.xlollx.songport.sync.AfterPutBack.normalized(looks) else looks
            _state.value = next
            // Nothing changed (given an equal state, the flow keeps the one it had): nothing to write, as
            // when a run puts again the matches it used the same day. A write that failed is tried again.
            if (_state.value === before && writeError == null) return
        }
        Providers.configure(next.settings.extraAccounts, next.settings.connectorNames, next.settings.connectors)
        scheduleWrite()
    }

    /**
     * [fn] as one change that is on disk before this answers: a change to many syncs at once (a saved
     * schedule edited, several syncs changed or deleted together) reaches all of them or none. False:
     * the file could not be written, and the store is as it was before, in memory too.
     */
    fun commit(fn: (StoreData) -> StoreData): Boolean {
        synchronized(lock) {
            val before = _state.value
            update(fn)
            if (_state.value === before) return true
            pendingWrite?.cancel(false); pendingWrite = null
            if (write()) return true
            _state.value = before
            // What was waiting to be written before this change still is.
            scheduleWrite()
        }
        Providers.configure(data.settings.extraAccounts, data.settings.connectorNames, data.settings.connectors)
        return false
    }

    /**
     * Le scritture si accumulano per mezzo secondo e poi si scrive l'ultimo stato: digitare nelle
     * impostazioni o aggiornare la cache brano per brano non riscrive il file a ogni tocco.
     */
    private fun scheduleWrite() {
        synchronized(lock) {
            // Closed: the state changes in memory only, for whoever still reads it.
            if (writer.isShutdown) return
            pendingWrite?.cancel(false)
            pendingWrite = writer.schedule({ writeNow() }, WRITE_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun writeNow() { if (!write()) tryAgainLater() }

    /** What could not be written is tried again by itself, also when nothing changes any more: the disk may have room by then. A write already waiting comes first. */
    private fun tryAgainLater() {
        synchronized(lock) {
            if (writer.isShutdown || (pendingWrite?.getDelay(TimeUnit.MILLISECONDS) ?: 0) > 0) return
            pendingWrite = writer.schedule({ writeNow() }, retryMs, TimeUnit.MILLISECONDS)
        }
    }

    /** Lets a test make the disk fail: what [commit] does then. */
    @Volatile internal var failWrites = false
    /** How long after a failed write the next try is; a test shortens it. */
    internal var retryMs = RETRY_MS
    private val writeLock = Any()

    /**
     * The state as it is now, to the file, whole or not at all ([AtomicFiles]): whether it got there. One write at a time,
     * each taking the state once it holds the lock, so an older state never lands over a newer one.
     */
    private fun write(): Boolean = synchronized(writeLock) {
        // Closed: the file is another store's now, and nothing here is written over it.
        if (closed) return false
        // What the start read is safe in its copy before the first write over it.
        keepStartCopy()
        val snapshot = _state.value
        // Whole or not at all (AtomicFiles): a write cut short leaves the last state saved in place.
        try {
            if (failWrites) throw java.io.IOException("write failed")
            val (jobs, removals) = com.xlollx.songport.sync.OwnFiles.forOlder(snapshot.jobs, snapshot.ownFiles)
            val text = json.encodeToString(if (removals.isEmpty()) snapshot else snapshot.copy(jobs = jobs, ownFilesRemovals = removals))
            AtomicFiles.write(file, text)
            _unsaved.value = null
            keepGoodCopy(text)
            true
        } catch (e: Exception) {
            _unsaved.value = e.message ?: e.javaClass.simpleName
            false
        }
    }

    /** What the start read well becomes the last good copy, once. */
    private fun keepStartCopy() = synchronized(writeLock) {
        startCopy?.let { startCopy = null; keepGoodCopy(it) }
        Unit
    }

    /** Scrive subito (es. prima che il processo venga fermato). */
    fun flush() { written() }

    /** [flush], saying whether the file has it now: not when the disk refused it, nor when this store is closed. */
    internal fun written(): Boolean {
        synchronized(lock) { pendingWrite?.cancel(false); pendingWrite = null }
        return write().also { if (!it) tryAgainLater() }
    }

    @Volatile private var closed = false

    /** How many songs' searches this start found that a process ended half way had not saved ([SearchTrail]). */
    val searchesFound: Int = SearchTrail.restore(this)

    // Here, with everything the copy needs made already.
    private val startCopyTask = if (startCopy == null) null else writer.schedule({ keepStartCopy() }, START_COPY_DELAY_MS, TimeUnit.MILLISECONDS)

    /**
     * The last state to the file, then nothing more, for good: no write waiting, no thread left, and
     * whatever still changes this store afterwards (a sync winding down) changes it in memory only,
     * with [commit] answering false. For a store that stops while the process goes on and another
     * opens the same folder: a server for several people restarting one person's Trackhop, where the
     * old store written again later (at the end of the process, weeks on) took the folder back to the
     * day it stopped. The app never closes its store, nor does a server for one person.
     */
    fun close() {
        synchronized(lock) { pendingWrite?.cancel(false); pendingWrite = null; startCopyTask?.cancel(false); writer.shutdown() }
        // Under the lock every write holds: one under way ends first, and none starts after this one.
        synchronized(writeLock) { write(); closed = true }
    }

    // --- helper di comodo ---

    fun job(id: String): SyncJob? = data.jobs.firstOrNull { it.id == id }

    fun upsertJob(job: SyncJob) = update { d ->
        // Turned on here: from now on this is the device that schedules it.
        val saved = if (job.enabled && job.scheduledOn != null) job.copy(scheduledOn = null) else job
        val old = d.jobs.firstOrNull { it.id == saved.id }
        if (old != null) d.copy(jobs = d.jobs.map { if (it.id == saved.id) saved else it }, listingGaps = gapsAfter(d, old, saved))
        else d.copy(jobs = d.jobs + saved)
    }

    /** The gaps of [d] with [old] changed to [now]: of another source nothing is known yet, although the sync has already run. */
    private fun gapsAfter(d: StoreData, old: SyncJob, now: SyncJob) =
        if (sideOf(old) == sideOf(now) || (now.id !in d.listingGaps && old.lastRunEpoch == 0L)) d.listingGaps
        else d.listingGaps + (now.id to com.xlollx.songport.sync.ListingGap(sideOf(now)))
    private fun sideOf(job: SyncJob) = sideKey(job.source.provider, job.source.playlistId)

    /**
     * [change] made to the sync [id] as it is stored at this very moment, in one step: what a copy
     * read earlier (before a call to a service, say) would put back over an edit made meanwhile is
     * left as the edit made it. False when no such sync is stored.
     */
    fun changeJob(id: String, change: (SyncJob) -> SyncJob): Boolean {
        var found = false
        update { d ->
            val old = d.jobs.firstOrNull { it.id == id } ?: return@update d
            found = true
            val now = change(old).let { if (it.enabled && it.scheduledOn != null) it.copy(scheduledOn = null) else it }
            if (now == old) d else d.copy(jobs = d.jobs.map { if (it.id == id) now else it }, listingGaps = gapsAfter(d, old, now))
        }
        return found
    }

    /**
     * Puts a sync at [toIndex] in the list (clamped): the order of the Syncs list, Sync all and the
     * widgets. The other syncs keep their order.
     */
    fun moveJob(id: String, toIndex: Int) = update { d ->
        val job = d.jobs.firstOrNull { it.id == id } ?: return@update d
        val rest = d.jobs.filter { it.id != id }
        val at = toIndex.coerceIn(0, rest.size)
        d.copy(jobs = rest.take(at) + job + rest.drop(at))
    }

    fun deleteJob(id: String) = update { d -> withoutJob(d, id) }

    /** Deletes several syncs as one change ([commit]): all of them or none. False: nothing was deleted. */
    fun deleteJobs(ids: Collection<String>): Boolean = commit { d -> ids.fold(d) { acc, id -> withoutJob(acc, id) } }

    /** [deleteJobs], and the groups [groups] (their syncs are among [ids]) with them: all of it or nothing. */
    fun deleteJobs(ids: Collection<String>, groups: Set<String>): Boolean =
        commit { d -> ids.fold(d) { acc, id -> withoutJob(acc, id) }.let { n -> if (groups.isEmpty()) n else n.copy(groups = n.groups.filter { it.id !in groups }) } }

    /** Deletes the one-off transfers over ([com.xlollx.songport.sync.OneOffs.over]); their target playlists are not touched. */
    fun dropOldOneOffs(now: Long = System.currentTimeMillis()) {
        if (com.xlollx.songport.sync.OneOffs.over(data, now).isEmpty()) return
        update { d -> com.xlollx.songport.sync.OneOffs.over(d, now).fold(d) { acc, id -> withoutJob(acc, id) } }
    }

    /**
     * The common state of the pair [job] is half of, when it is still about [job]'s two playlists; null otherwise.
     * A sync with no other half keeps one under its own id alone: a follower of an N-way group that
     * keeps its additions (shared/Nway) remembers this way what the group gave it.
     */
    fun pairState(job: SyncJob): PairState? = pairState(data, job)

    /** Writes the pair's common state; states of pairs that no longer exist go. */
    fun putPairState(job: SyncJob, state: PairState) {
        val key = pairKey(job.id, job.linkedJobId ?: job.id)
        update { d ->
            val jobs = d.jobs.map { it.id }.toHashSet()
            d.copy(pairStates = d.pairStates.filterKeys { k -> k.split('|').all { it in jobs } } + (key to state))
        }
    }

    fun listingGap(jobId: String): com.xlollx.songport.sync.ListingGap? = data.listingGaps[jobId]

    /** Writes what [jobId]'s source counted and did not list; those of syncs that no longer exist go. */
    fun putListingGap(jobId: String, gap: com.xlollx.songport.sync.ListingGap) = update { d ->
        val jobs = d.jobs.map { it.id }.toHashSet()
        d.copy(listingGaps = (d.listingGaps + (jobId to gap)).filterKeys { it in jobs })
    }

    fun targetSongs(jobId: String): com.xlollx.songport.sync.TargetSongs? = data.targetSongs[jobId]

    /** Writes what the target of [jobId] holds; those of syncs that no longer exist go. */
    fun putTargetSongs(jobId: String, songs: com.xlollx.songport.sync.TargetSongs) {
        if (data.targetSongs[jobId] != songs) update { d ->
            val jobs = d.jobs.map { it.id }.toHashSet()
            d.copy(targetSongs = (d.targetSongs + (jobId to songs)).filterKeys { it in jobs })
        }
    }

    /** Forgets the pair's state (the option was turned off): turned on again, it starts from a new one. */
    fun dropPairState(job: SyncJob) {
        val key = pairKey(job.id, job.linkedJobId ?: job.id)
        if (key in data.pairStates) update { d -> d.copy(pairStates = d.pairStates - key) }
    }

    /** The user saw, in the preview, that the target of [jobId] lists far fewer tracks than before, and runs it anyway. */
    fun confirmTargetShrink(jobId: String) = update { d -> d.copy(shrinkConfirmations = d.shrinkConfirmations + (jobId to System.currentTimeMillis())) }

    /** True once after [confirmTargetShrink] (within the confirmation's lifetime): a confirmation serves one run. */
    fun takeTargetShrinkConfirmation(jobId: String): Boolean {
        val at = data.shrinkConfirmations[jobId] ?: return false
        update { d -> d.copy(shrinkConfirmations = d.shrinkConfirmations - jobId) }
        return System.currentTimeMillis() - at < CONFIRMATION_TTL_MS
    }

    /** The user confirmed, in the preview, the removal of these target tracks by the next run of [jobId]. */
    fun confirmRemovals(jobId: String, trackIds: Collection<String>) = update { d ->
        d.copy(removalConfirmations = d.removalConfirmations + (jobId to RemovalConfirmation(trackIds.toSet(), System.currentTimeMillis())))
    }

    /** The confirmed track ids of [jobId], removed from the store: a confirmation serves one run. Null when none, or too old. */
    fun takeRemovalConfirmation(jobId: String): Set<String>? {
        if (jobId !in data.removalConfirmations) return null
        var taken: RemovalConfirmation? = null
        update { d -> taken = d.removalConfirmations[jobId]; d.copy(removalConfirmations = d.removalConfirmations - jobId) }
        return taken?.takeIf { System.currentTimeMillis() - it.at < CONFIRMATION_TTL_MS }?.trackIds
    }

    /** Aggiunge il report o, se un provvisorio con lo stesso id esiste gia', lo sostituisce al suo posto. */
    fun addReport(done: SyncReport) = update { d ->
        // Which playlists it was about, for the runs that say it nowhere themselves (one that failed, or was skipped).
        val report = if (done.targetService.isNotEmpty()) done else d.jobs.firstOrNull { it.id == done.jobId }?.let(done::of) ?: done
        val replaced = d.reports.any { it.id == report.id }
        // A skipped run right after another skipped run of the same sync takes its place: a day of
        // hourly "unchanged" runs never pushes the runs that listed something out of the history.
        val before = if (!replaced && report.skipped) d.reports.firstOrNull { it.jobId == report.jobId }?.takeIf { it.skipped && it.stopped == report.stopped }
            ?.let { prev -> d.reports.filter { it.id != prev.id } } ?: d.reports else d.reports
        val all = if (replaced) d.reports.map { if (it.id == report.id) report else it } else listOf(report) + before
        val reports = if (replaced) all else all.take(MAX_REPORTS)
        d.copy(
            reports = reports,
            droppedAdded = d.droppedAdded + all.drop(reports.size).filter { !it.partial }.sumOf { it.added },
            jobs = d.jobs.map { if (it.id == report.jobId) it.copy(
                lastRunEpoch = report.startedEpoch,
                // Stopped before its turn: that turn has passed, and what its last real run left still stands.
                lastReportId = if (report.stopped) it.lastReportId else report.id,
            ) else it },
            // Its first run, also one that failed: from here on it is no sync of before 2.5.0, which has no such line ([com.xlollx.songport.sync.ListingGap]).
            listingGaps = d.jobs.firstOrNull { it.id == report.jobId && it.lastRunEpoch == 0L && it.id !in d.listingGaps }
                ?.let { d.listingGaps + (it.id to com.xlollx.songport.sync.ListingGap(sideOf(it))) } ?: d.listingGaps,
        ).let { n -> n.copy(dailyResume = com.xlollx.songport.sync.DailyResume.after(n, report)) }
    }

    fun report(id: String): SyncReport? = data.reports.firstOrNull { it.id == id }

    fun updateReport(id: String, fn: (SyncReport) -> SyncReport) = update { d ->
        val before = d.reports.firstOrNull { it.id == id }
        val next = d.copy(reports = d.reports.map { if (it.id == id) fn(it) else it })
        val after = next.reports.firstOrNull { it.id == id }
        // A one-off transfer whose review is done (nothing left to review) goes: its report stays in the log.
        if (before != null && after != null && com.xlollx.songport.sync.OneOffs.reviewed(before, after) && !after.unfinished && next.jobs.any { it.id == after.jobId && it.oneOff }) withoutJob(next, after.jobId)
        else next
    }

    fun updateSettings(fn: (Settings) -> Settings) = update { d -> d.copy(settings = fn(d.settings)) }

    fun cachedMatch(srcProvider: String, srcTrackId: String, dstProvider: String): String? =
        data.matchCache[cacheKey(srcProvider, srcTrackId, dstProvider)]
            // Entries written before the key was per family, under the exact connector id.
            ?: data.matchCache["$srcProvider:$srcTrackId>$dstProvider"]

    /** "Ignore" in the review: this source track is not on that service, whichever sync meets it. */
    fun isIgnored(srcProvider: String, srcTrackId: String, dstProvider: String): Boolean =
        cacheKey(srcProvider, srcTrackId, dstProvider) in data.ignoredTracks || "$srcProvider:$srcTrackId>$dstProvider" in data.ignoredTracks

    fun putIgnored(srcProvider: String, srcTrackId: String, dstProvider: String) =
        update { d -> d.copy(ignoredTracks = d.ignoredTracks + cacheKey(srcProvider, srcTrackId, dstProvider)) }

    /** [putIgnored] for several tracks in one write. */
    fun putIgnored(srcProvider: String, srcTrackIds: Collection<String>, dstProvider: String) {
        if (srcTrackIds.isEmpty()) return
        update { d -> d.copy(ignoredTracks = d.ignoredTracks + srcTrackIds.map { cacheKey(srcProvider, it, dstProvider) }) }
    }

    /** Review choices made now, by cache key ([cacheKey]): kept for the server, the oldest dropped past a bound. */
    fun recordDecisions(entries: Map<String, com.xlollx.songport.sync.ReviewDecision>) {
        if (entries.isEmpty()) return
        update { d -> d.copy(reviewDecisions = com.xlollx.songport.sync.ReviewDecisions.bounded(d.reviewDecisions + entries.mapValues { (k, c) -> com.xlollx.songport.sync.SongParts.after(d.reviewDecisions[k], c) })) }
    }

    /** The user settled this match in the review (kept it, or chose another): it is theirs. */
    fun hasDecision(srcProvider: String, srcTrackId: String, dstProvider: String): Boolean =
        data.reviewDecisions.containsKey(cacheKey(srcProvider, srcTrackId, dstProvider))

    /** The source tracks (of [srcProvider]) whose match on [dstProvider] is [dstTrackId], or has it among its tracks. */
    fun sourcesMatchedTo(srcProvider: String, dstProvider: String, dstTrackId: String): List<String> {
        val prefix = family(srcProvider) + ":"
        val suffix = ">" + family(dstProvider)
        val d = data
        val several = com.xlollx.songport.sync.SongParts.between(d, srcProvider, dstProvider).filterValues { l -> l.any { it.id == dstTrackId } }.keys
        return (d.matchCache.entries
            .filter { (k, v) -> v == dstTrackId && k.startsWith(prefix) && k.endsWith(suffix) }
            .map { it.key.substring(prefix.length, it.key.length - suffix.length) } + several).distinct()
    }

    /** The tracks that [srcTrackId] is on [dstProvider], in order, where it is several ([com.xlollx.songport.sync.SongParts]). */
    fun partsOf(srcProvider: String, srcTrackId: String, dstProvider: String): List<com.xlollx.songport.sync.SongPart> =
        com.xlollx.songport.sync.SongParts.of(data, cacheKey(srcProvider, srcTrackId, dstProvider))

    /** The songs under these keys are still the tracks the person chose, which their server now has under these ids and names. */
    fun offerParts(found: Map<String, com.xlollx.songport.sync.PartsOffer?>) {
        if (found.all { (k, o) -> data.partsOffers[k].let { was -> was?.refused == true || was?.copy(at = 0) == o?.copy(at = 0) } }) return
        update { d -> d.copy(partsOffers = com.xlollx.songport.sync.PartsOffers.with(d.partsOffers, found)) }
    }

    /** The offer [key] is settled: taken, or ([refused]) not to be made again. */
    fun settleOffer(key: String, refused: Boolean) = update { d ->
        val o = d.partsOffers[key] ?: return@update d
        d.copy(partsOffers = if (refused) d.partsOffers + (key to o.copy(refused = true)) else d.partsOffers - key)
    }

    /** The runs' own doing, before anything is written: [found] as done by themselves at [now]. */
    fun appliedOffers(found: Map<String, com.xlollx.songport.sync.PartsOffer>, now: Long) {
        if (found.isNotEmpty()) update { d -> d.copy(partsOffers = com.xlollx.songport.sync.PartsOffers.with(d.partsOffers, found.mapValues { (k, o) -> o.copy(applied = now, added = d.partsOffers[k]?.added.orEmpty()) })) }
    }

    /** [ids] by key, put on the playlist [targetId] for songs done by themselves ([com.xlollx.songport.sync.PartsOffer.added]). */
    fun addedForOffers(targetId: String, ids: Map<String, List<String>>) {
        val mine = ids.filterKeys { (data.partsOffers[it]?.applied ?: 0) > 0 }
        if (mine.isNotEmpty()) update { d ->
            d.copy(partsOffers = d.partsOffers + mine.mapNotNull { (k, l) -> d.partsOffers[k]?.let { o -> k to o.copy(added = o.added + (targetId to (o.added[targetId].orEmpty() + l).distinct())) } })
        }
    }

    /**
     * The song under [key], done by itself, is one of its own again, and is not proposed any more. The pairs forget the link too:
     * taking its tracks out of the target afterwards then is nobody's removal, and never takes the song off its own side.
     */
    fun undoneOffer(key: String) = update { d ->
        val o = d.partsOffers[key] ?: return@update d
        val ids = o.parts.mapTo(HashSet()) { it.id }
        val sides = setOf(key.substringBefore(':'), family(key.substringAfterLast('>')))
        d.copy(
            partsOffers = d.partsOffers + (key to o.copy(refused = true, applied = 0, added = emptyMap())),
            matchCache = d.matchCache - key, autoMatches = d.autoMatches - key, matchUsed = d.matchUsed - key, reviewDecisions = d.reviewDecisions - key,
            pairStates = d.pairStates.mapValues { (_, st) ->
                if (setOf(family(st.a.substringBefore('|')), family(st.b.substringBefore('|'))) != sides) st
                else st.only { a, b -> !(a == o.one.id && b in ids || b == o.one.id && a in ids) }.let { n -> n.partsTold.filterTo(HashSet()) { it.removePrefix(com.xlollx.songport.sync.PartsPlan.UNSAID) !in ids }.let { told -> if (told.size == n.partsTold.size) n else n.copy(partsTold = told) } }
            },
        )
    }

    /** [undoneOffer] taken back, as it was in [before]: its tracks could not be taken out. */
    fun redoneOffer(key: String, before: StoreData) = update { d ->
        d.copy(
            partsOffers = d.partsOffers + before.partsOffers.filterKeys { it == key }, matchCache = d.matchCache + before.matchCache.filterKeys { it == key },
            matchUsed = d.matchUsed + before.matchUsed.filterKeys { it == key }, autoMatches = d.autoMatches + before.autoMatches.filterKeys { it == key },
            reviewDecisions = d.reviewDecisions + before.reviewDecisions.filterKeys { it == key },
            pairStates = d.pairStates.mapValues { (k, st) -> before.pairStates[k]?.takeIf { it.at == st.at } ?: st },
        )
    }

    fun renewParts(tracks: Map<String, List<com.xlollx.songport.sync.SongPart>>) {
        if (tracks.isEmpty()) return
        update { d ->
            val now = tracks.filter { (k, l) -> d.reviewDecisions[k]?.tracks?.size == l.size }
            val first = now.mapValues { it.value.first().id }
            d.copy(
                reviewDecisions = d.reviewDecisions + now.mapValues { (k, l) -> d.reviewDecisions.getValue(k).copy(track = l.first().id, tracks = l) },
                matchCache = d.matchCache - first.filterValues { it.isBlank() }.keys + first.filterValues { it.isNotBlank() },
                autoMatches = d.autoMatches - first.keys, missCache = d.missCache - first.keys,
            )
        }
    }

    /**
     * Remembers matches. [auto]: found by the engine itself, noted with the matching's revision (a
     * match it only found again, unchanged, keeps what it was: a choice of the user stays theirs).
     * Otherwise chosen by the user: never checked again by a later matching.
     * Each one is marked as used on the day of [now] ([StoreData.matchUsed]): a plan puts again every
     * match it used, so past [MAX_MATCHES] the ones no run needs any more go first ([leastUsedOut]).
     * Put again unchanged on the same day, they change nothing, and nothing is written.
     */
    fun putMatches(entries: Map<String, String>, auto: Boolean = false, now: Long = System.currentTimeMillis()) {
        if (entries.isEmpty()) return
        val given = entries
        update { d ->
            val entries = com.xlollx.songport.sync.SongParts.firsts(d, given)
            val merged = d.matchCache + entries
            val (cache, used) = leastUsedOut(merged, markedUsed(d.matchUsed, entries.keys, day(now)))
            var autos = if (auto) d.autoMatches + entries.filter { (k, v) -> d.matchCache[k] != v }.mapValues { (_, v) -> "${Matcher.REVISION}|$v" }
                else d.autoMatches - entries.keys
            if (autos.size > cache.size || cache !== merged) autos = autos.filterKeys { it in cache }
            // Un abbinamento trovato (o scelto a mano) cancella il ricordo della ricerca fallita.
            d.copy(matchCache = cache, autoMatches = autos, matchUsed = used, missCache = d.missCache - entries.keys)
        }
    }

    /** A match and a choice kept for a song under another key: [auto] as [StoreData.autoMatches] has it there. */
    class TakenOver(val track: String?, val auto: String?, val decision: com.xlollx.songport.sync.ReviewDecision?)

    /** Matches and choices of the same songs under other keys, now kept under these too, each what it was: the user's, or found by the engine. */
    fun takeOver(entries: Map<String, TakenOver>, now: Long = System.currentTimeMillis()) = update { d ->
        val matches = entries.mapNotNull { (k, e) -> e.track?.let { k to it } }.toMap()
        val merged = d.matchCache + matches
        val (cache, used) = leastUsedOut(merged, markedUsed(d.matchUsed, matches.keys, day(now)))
        val autos = d.autoMatches - matches.keys + entries.mapNotNull { (k, e) -> e.auto?.takeIf { e.track != null }?.let { k to it } }
        d.copy(
            matchCache = cache, matchUsed = used, autoMatches = if (cache !== merged) autos.filterKeys { it in cache } else autos,
            missCache = d.missCache - matches.keys,
            reviewDecisions = com.xlollx.songport.sync.ReviewDecisions.bounded(d.reviewDecisions + entries.mapNotNull { (k, e) -> e.decision?.let { k to it } }),
        )
    }

    /**
     * The [Matcher.REVISION] the engine found the match under [key] with, or null for one chosen by
     * the user, one saved before revisions were noted, or one changed by hand since.
     */
    fun autoRevision(key: String): Int? {
        val d = data
        val (rev, id) = d.autoMatches[key]?.split('|', limit = 2)?.takeIf { it.size == 2 } ?: return null
        return rev.toIntOrNull()?.takeIf { d.matchCache[key] == id }
    }

    /**
     * Matches found under an older revision that the current matching finds as good ([checked]: each
     * key with the target the engine checked): noted under it, only while the cache still holds that
     * target (one picked by hand meanwhile gets no engine's mark).
     */
    fun markChecked(checked: Map<String, String>) {
        if (checked.isEmpty()) return
        update { d ->
            d.copy(autoMatches = d.autoMatches + checked.mapNotNull { (k, id) -> if (d.matchCache[k] == id) k to "${Matcher.REVISION}|$id" else null })
        }
    }

    /** Matches the engine keeps while the review asks about them ([entries]: each key with its target): checked again, and asked, until the person answers. */
    fun markOpen(entries: Map<String, String>) {
        if (entries.isEmpty()) return
        update { d -> d.copy(autoMatches = d.autoMatches + entries.filter { (k, id) -> d.matchCache[k] == id }.mapValues { (_, id) -> "${Matcher.OPEN_REVISION}|$id" }) }
    }

    fun areTwoSongs(serviceA: String, idA: String, serviceB: String, idB: String): Boolean =
        data.twoSongs.isNotEmpty() && twoKey(serviceA, idA, serviceB, idB).let { k -> data.twoSongs[k]?.let { said -> !chosenSince(data, k, said) } == true }

    /** The songs of [dstProvider] the person said are not [srcTrackId]. */
    fun notTheSong(srcProvider: String, srcTrackId: String, dstProvider: String): Set<String> {
        val all = data.twoSongs.ifEmpty { return emptySet() }
        val mine = "${family(srcProvider)}:$srcTrackId"
        val theirs = "${family(dstProvider)}:"
        return all.entries.mapNotNullTo(HashSet()) { (k, said) ->
            val (a, b) = sidesOf(k) ?: return@mapNotNullTo null
            (if (a == mine) b else if (b == mine) a else null)?.takeIf { it.startsWith(theirs) && !chosenSince(data, k, said) }?.removePrefix(theirs)
        }
    }

    /**
     * [pairs] (a song of [srcProvider], one of [dstProvider], by id) are two songs: said by the person. What
     * made each pair one is forgotten both ways: the saved matches, the choices, the links of a two-way
     * pair. The next run looks for each song on its own.
     */
    fun putTwoSongs(srcProvider: String, dstProvider: String, pairs: Collection<Pair<String, String>>, now: Long = System.currentTimeMillis()) {
        if (pairs.isEmpty()) return
        val sides = setOf(family(srcProvider), family(dstProvider))
        update { d ->
            val gone = pairs.flatMap { (s, t) -> listOf(cacheKey(srcProvider, s, dstProvider) to t, cacheKey(dstProvider, t, srcProvider) to s) }
                .filter { (k, id) -> d.matchCache[k] == id || d.reviewDecisions[k]?.let { c -> c.track == id || c.tracks.any { it.id == id } } == true }.mapTo(HashSet()) { it.first }
            fun one(a: String, b: String) = pairs.any { (s, t) -> (a == s && b == t) || (a == t && b == s) }
            d.copy(
                twoSongs = bounded(d.twoSongs + pairs.map { (s, t) -> twoKey(srcProvider, s, dstProvider, t) to now }),
                matchCache = d.matchCache - gone, autoMatches = d.autoMatches - gone, matchUsed = d.matchUsed - gone, reviewDecisions = d.reviewDecisions - gone,
                pairStates = d.pairStates.mapValues { (_, st) ->
                    if (setOf(family(st.a.substringBefore('|')), family(st.b.substringBefore('|'))) != sides) st else st.only { a, b -> !one(a, b) }
                },
                reports = d.reports.map { r -> if (r.reviewTracks.none { one(it.source.id, it.chosen.id) }) r else r.copy(reviewTracks = r.reviewTracks.filterNot { one(it.source.id, it.chosen.id) }) },
            )
        }
    }

    /**
     * True se questa ricerca e' fallita da poco: inutile ripeterla a ogni esecuzione o ripresa.
     * [scannedAt]: when the target, a personal server, last scanned its library (epoch ms, 0 when
     * not known): a song missed before that may be there now (#103).
     */
    fun cachedMiss(srcProvider: String, srcTrackId: String, dstProvider: String, scannedAt: Long = 0): Boolean {
        val d = data
        // Missed by an older matching: the new one may find it (#57, the misses kept the fix from showing).
        if (d.missRevision != Matcher.REVISION) return false
        val key = cacheKey(srcProvider, srcTrackId, dstProvider)
        if (!missValid(d, key)) return false
        val at = d.missCache[key] ?: d.missCache["$srcProvider:$srcTrackId>$dstProvider"] ?: return false
        return System.currentTimeMillis() - at < MISS_TTL_MS && at >= scannedAt
    }

    /** "Try again" on songs not found: [srcTrackIds] of [job] are searched afresh on its next run. */
    fun forgetMisses(job: com.xlollx.songport.model.SyncJob, srcTrackIds: Collection<String>) {
        if (srcTrackIds.isEmpty()) return
        val dst = matchTarget(job.target.provider, job.target.playlistId)
        val keys = srcTrackIds.flatMap { listOf(cacheKey(job.source.provider, it, dst), "${job.source.provider}:$it>$dst") }.toSet()
        update { d -> d.copy(missCache = d.missCache - keys) }
    }

    /**
     * "Search again the N not found" (#103): the songs [job]'s last finished run did not find are
     * searched afresh on its next run, instead of waiting a month. Returns how many.
     */
    fun forgetLastMisses(job: com.xlollx.songport.model.SyncJob): Int {
        val ids = lastNotFound(job)
        forgetMisses(job, ids)
        return ids.size
    }

    /** The source ids of the songs [job]'s last finished run did not find (a run skipped as unchanged looked at none). */
    fun lastNotFound(job: com.xlollx.songport.model.SyncJob): List<String> =
        data.reports.filter { it.jobId == job.id && !it.partial && !it.skipped }.maxByOrNull { it.startedEpoch }?.unmatchedTracks?.map { it.id }.orEmpty()

    fun putMisses(keys: Collection<String>, at: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        val now = System.currentTimeMillis()
        update { d ->
            val kept = if (d.missRevision == Matcher.REVISION) d.missCache.filter { (k, at) -> now - at < MISS_TTL_MS && missValid(d, k) } else emptyMap()
            var cache = kept + keys.associateWith { maxOf(at, kept[it] ?: 0L) }
            if (cache.size > MAX_CACHE) cache = cache.entries.drop(cache.size - MAX_CACHE).associate { it.key to it.value }
            d.copy(missCache = cache, missRevision = Matcher.REVISION, serverMissRevision = Matcher.SERVER_REVISION)
        }
    }

    /**
     * The service said [playlistId] holds [trackId] although its listing does not show it. After a
     * month the track is tried again: a service that still has it refuses it again, and the answer
     * is remembered anew; one where the user removed it since gets it back.
     */
    fun isPresentUnlisted(dstProvider: String, playlistId: String, trackId: String): Boolean {
        val at = data.presentUnlisted[presentKey(dstProvider, playlistId, trackId)] ?: return false
        return System.currentTimeMillis() - at < PRESENT_TTL_MS
    }

    fun putPresentUnlisted(dstProvider: String, playlistId: String, trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        val now = System.currentTimeMillis()
        update { d ->
            var m = d.presentUnlisted.filterValues { now - it < PRESENT_TTL_MS } + trackIds.associate { presentKey(dstProvider, playlistId, it) to now }
            if (m.size > MAX_CACHE) m = m.entries.drop(m.size - MAX_CACHE).associate { it.key to it.value }
            d.copy(presentUnlisted = m)
        }
    }

    /** [playlistId] lists [trackIds] now: gone from there later, they were removed, and may be added again. */
    fun shownListed(dstProvider: String, playlistId: String, trackIds: Collection<String>) {
        if (data.presentUnlisted.isEmpty()) return
        val shown = trackIds.mapNotNullTo(HashSet()) { id -> presentKey(dstProvider, playlistId, id).takeIf { it in data.presentUnlisted } }
        if (shown.isNotEmpty()) update { d -> d.copy(presentUnlisted = d.presentUnlisted - shown) }
    }

    /**
     * The service did not take [trackId] out of [playlistId] when asked: Mirror leaves it there for a
     * month instead of removing it again on every run, then tries once more.
     */
    fun isKeptOnRemoval(dstProvider: String, playlistId: String, trackId: String): Boolean {
        val at = data.keptOnRemoval[presentKey(dstProvider, playlistId, trackId)] ?: return false
        return System.currentTimeMillis() - at < PRESENT_TTL_MS
    }

    fun putKeptOnRemoval(dstProvider: String, playlistId: String, trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        val now = System.currentTimeMillis()
        update { d ->
            var m = d.keptOnRemoval.filterValues { now - it < PRESENT_TTL_MS } + trackIds.associate { presentKey(dstProvider, playlistId, it) to now }
            if (m.size > MAX_CACHE) m = m.entries.drop(m.size - MAX_CACHE).associate { it.key to it.value }
            d.copy(keptOnRemoval = m)
        }
    }

    /** What the last run of [jobId] wrote on its target; null before the first run that recorded it. */
    /**
     * Forgets the matches to [dstProvider]'s service (every kind of target) that point to [lostIds],
     * or every one when null, with what the engine and the review noted about them, and the songs
     * not found there when every match goes: a server whose library was imported anew gives its
     * songs new ids, and the next sync searches them again. Songs ignored there stay ignored.
     * Returns how many matches went.
     */
    fun forgetMatchesTo(dstProvider: String, lostIds: Set<String>?): Int {
        val service = family(dstProvider).substringBefore('#')
        fun to(key: String) = family(key.substringAfterLast('>', "")).substringBefore('#') == service
        var gone = 0
        update { d ->
            val keys = d.matchCache.filter { (k, v) -> to(k) && (lostIds == null || v in lostIds) }.keys
            val chosen = d.reviewDecisions.filter { (k, v) -> to(k) && v.kind != com.xlollx.songport.sync.DecisionKind.IGNORE }
            // A song that is several tracks stays so, without the ids that went: the next run looks for those tracks by their own names.
            val several = chosen.filter { (_, v) -> v.tracks.size > 1 && (lostIds == null || v.tracks.any { it.id in lostIds }) }
                .mapValues { (_, v) -> com.xlollx.songport.sync.SongParts.without(v, lostIds) }
            val decisions = chosen.filter { (k, v) -> v.tracks.size < 2 && (lostIds == null || k in keys || v.track in lostIds) }.keys
            gone = keys.size
            if (keys.isEmpty() && decisions.isEmpty() && several.isEmpty() && (lostIds != null || d.missCache.keys.none(::to))) return@update d
            d.copy(
                matchCache = d.matchCache - keys, autoMatches = d.autoMatches - keys, matchUsed = d.matchUsed - keys, reviewDecisions = d.reviewDecisions - decisions + several,
                missCache = if (lostIds == null) d.missCache.filterKeys { !to(it) } else d.missCache,
                idChecks = if (lostIds == null) d.idChecks.filterKeys { family(it) != service } else d.idChecks,
            )
        }
        return gone
    }

    /** The saved matches to [providerId] were found good now: the next check waits a day (see sync/LostMatches). */
    fun putIdCheck(providerId: String, at: Long = System.currentTimeMillis()) = update { d -> d.copy(idChecks = d.idChecks + (providerId to at)) }

    /** What [StoreData.signed] says of [playlistId] on [providerId]: 0 = nothing yet, > 0 settled, < 0 a failed try (at the figure's absolute value). */
    fun signedState(providerId: String, playlistId: String): Long = data.signed[signedKey(providerId, playlistId)] ?: 0L

    /** Notes the outcome for [playlistId] on [providerId] in [StoreData.signed]; [at] negative for a failed try. */
    fun putSigned(providerId: String, playlistId: String, at: Long) = update { d -> d.copy(signed = d.signed + (signedKey(providerId, playlistId) to at)) }

    /** Takes the notes of [keys] away (the sentence was removed on purpose: they are fair game again if it is turned back on). */
    fun forgetSigned(keys: Collection<String>) {
        if (keys.none { it in data.signed }) return
        update { d -> d.copy(signed = d.signed - keys.toSet()) }
    }

    fun lastWrites(jobId: String): LastWrites? = data.lastWrites[jobId]

    /** Replaces what [jobId] wrote last; entries of syncs that no longer exist go. */
    fun putLastWrites(jobId: String, writes: LastWrites) {
        if (writes.added.isEmpty() && writes.removed.isEmpty() && jobId !in data.lastWrites) return
        update { d ->
            val jobs = d.jobs.map { it.id }.toHashSet()
            d.copy(lastWrites = d.lastWrites.filterKeys { it in jobs } + (jobId to writes))
        }
    }

    companion object {
        /**
         * The report whose lists stand for [job]: its last one ([SyncJob.lastReportId]), or, when that
         * run was skipped ([SyncReport.skipped]: unchanged, or written by another device), the last one
         * before it that was not. Null when there is none.
         */
        fun listedReport(d: StoreData, job: com.xlollx.songport.model.SyncJob): SyncReport? {
            val last = job.lastReportId?.let { id -> d.reports.firstOrNull { it.id == id } } ?: return null
            if (!last.skipped) return last
            return d.reports.firstOrNull { it.jobId == job.id && !it.partial && !it.skipped && it.startedEpoch <= last.startedEpoch }
        }

        const val MAX_REPORTS = 200
        /** The name an unreadable store.json is kept under, followed by when it was found. */
        const val DAMAGED_PREFIX = "store.json.damaged-"
        /** The state as a newer version wrote it, kept aside when this one read it leniently. */
        const val NEWER_PREFIX = "store.json.newer-"
        /** The usual reading, and values this version does not know (a newer one's option) taken as their default. */
        private val lenient = kotlinx.serialization.json.Json(json) { coerceInputValues = true }
        const val GOOD_COPY = "store.json.bak"
        const val BEFORE_RESTORE = "store.json.before-restore"
        /** How often at most the last good copy is renewed after a save (a start always renews it). */
        internal var GOOD_COPY_EVERY_MS = 60 * 60_000L
        /** How long after a start the state it read is copied: past the first screen. */
        internal var START_COPY_DELAY_MS = 3_000L
        private const val MAX_DAMAGED = 3
        /** How long a track a service said it holds, though unlisted, counts as present without asking again. */
        private const val PRESENT_TTL_MS = 30L * 24 * 3_600_000
        private const val WRITE_DELAY_MS = 500L
        /** A state that could not be written is tried again after this long. */
        private const val RETRY_MS = 30_000L
        /** The bound of the misses and of the other memories of tracks (not of the matches: [MAX_MATCHES]). */
        private const val MAX_CACHE = 20_000
        /**
         * Saved matches kept at most ([StoreData.matchCache]): past it the least recently used go
         * ([leastUsedOut]). Every sync needs one per song of its source, a two-way pair one per song
         * of each side and a multi sync two per song of each member (to the shared playlist and back),
         * all used again on each run; a weekly or monthly sync's look unused in between. With all those
         * past the bound, each run would push out matches another run needs and search them again. At
         * 50,000 the state is about 8 MB (matches, the engine's notes and the marks), written only
         * when something changed.
         */
        const val MAX_MATCHES = 50_000

        /** The day of [now] (epoch ms) as [StoreData.matchUsed] keeps it: days since 1 January 1970, UTC. */
        fun day(now: Long): Int = Math.floorDiv(now, DAY_MS).toInt()
        private const val DAY_MS = 24L * 3_600_000

        /** [used] with [keys] marked as used on [day]; the same map when none moves, so a run the same day changes nothing. */
        fun markedUsed(used: Map<String, Int>, keys: Collection<String>, day: Int): Map<String, Int> {
            var out: HashMap<String, Int>? = null
            for (k in keys) if (used[k] != day) {
                if (out == null) out = HashMap(used)
                out[k] = day
            }
            return out ?: used
        }

        /**
         * [cache] within [max] matches, with its marks [used] ([StoreData.matchUsed]): past it the least
         * recently used go, a match without a mark before any marked one, the oldest saved first among
         * those of the same day. The order of the others stays (the saved matches list the newest
         * first), and so do the maps themselves when nothing goes; the marks of matches no longer
         * saved go with them.
         */
        fun leastUsedOut(cache: Map<String, String>, used: Map<String, Int>, max: Int = MAX_MATCHES): Pair<Map<String, String>, Map<String, Int>> {
            if (cache.size <= max) return cache to (if (used.size > cache.size) used.filterKeys { it in cache } else used)
            // How many go of each day, the oldest day first: all of the days before [cut], the first [left] saved of the day [cut].
            val perDay = java.util.TreeMap<Int, Int>()
            for (k in cache.keys) perDay.merge(used[k] ?: Int.MIN_VALUE, 1) { a, b -> a + b }
            var left = cache.size - max
            var cut = Int.MIN_VALUE
            for ((d, n) in perDay) {
                cut = d
                if (left <= n) break
                left -= n
            }
            val kept = LinkedHashMap<String, String>(max * 4 / 3 + 1)
            for ((k, v) in cache) {
                val d = used[k] ?: Int.MIN_VALUE
                if (d < cut || (d == cut && left-- > 0)) continue
                kept[k] = v
            }
            return kept to used.filterKeys { it in kept }
        }
        /** Una ricerca fallita si ripete dopo una settimana: i cataloghi cambiano, ma non ogni giorno. */
        /** A track not found is searched again after a month, or at once when the matching changes ([Matcher.REVISION]). */
        const val MISS_TTL_MS = 30L * 24 * 3_600_000
        /** A removal confirmation not used within this time is dropped: it was meant for the run started then. */
        const val CONFIRMATION_TTL_MS = 12L * 3_600_000

        private const val TWO = " | "
        private const val MAX_TWO = 20_000

        /** Key of [StoreData.twoSongs], the same whichever side comes first; a "|" of an id is written so that it is not the key's own. */
        fun twoKey(serviceA: String, idA: String, serviceB: String, idB: String): String =
            listOf("${family(serviceA)}:$idA", "${family(serviceB)}:$idB").map { it.replace("%", "%25").replace("|", "%7C") }.sorted().joinToString(TWO)

        /** The two sides of a [twoKey], each "service:id". */
        private fun sidesOf(key: String): Pair<String, String>? =
            key.split(TWO).takeIf { it.size == 2 }?.map { it.replace("%7C", "|").replace("%25", "%") }?.let { (a, b) -> a to b }

        /** The cache keys of the pair [key], each with the song that would make the two one. */
        private fun asMatches(key: String): List<Pair<String, String>> {
            val (a, b) = sidesOf(key) ?: return emptyList()
            return listOf("$a>${b.substringBefore(':')}" to b.substringAfter(':'), "$b>${a.substringBefore(':')}" to a.substringAfter(':'))
        }

        private fun chosenSince(d: StoreData, key: String, said: Long): Boolean = asMatches(key).any { (k, id) -> d.reviewDecisions[k]?.let { it.track == id && it.at > said } == true }

        private fun bounded(two: Map<String, Long>): Map<String, Long> = if (two.size <= MAX_TWO) two else two.entries.sortedBy { it.value }.takeLast(MAX_TWO).associate { it.key to it.value }

        /**
         * [d] once other matches and choices were brought into it (a configuration file, the user's own server),
         * with [two] said there: of "two songs" and a choice of one for the other the newest stands, and a match
         * the engine made never stands against the person's word.
         */
        fun settled(d: StoreData, two: Map<String, Long> = emptyMap()): StoreData {
            val all = d.twoSongs + two.filter { (k, at) -> at > (d.twoSongs[k] ?: 0) }
            if (all.isEmpty()) return d
            val stands = all.filter { (k, said) -> !chosenSince(d, k, said) }
            val gone = stands.keys.flatMap(::asMatches).filter { (k, id) -> d.matchCache[k] == id || d.reviewDecisions[k]?.track == id }.mapTo(HashSet()) { it.first }
            return d.copy(twoSongs = bounded(stands), matchCache = d.matchCache - gone, autoMatches = d.autoMatches - gone, matchUsed = d.matchUsed - gone, reviewDecisions = d.reviewDecisions - gone)
        }

        fun cacheKey(srcProvider: String, srcTrackId: String, dstProvider: String) = "${family(srcProvider)}:$srcTrackId>${family(dstProvider)}"

        /**
         * A miss under [key] still says something: one on a personal server found under another
         * [Matcher.SERVER_REVISION] does not (the other services' misses only follow [Matcher.REVISION]).
         */
        fun missValid(d: StoreData, key: String): Boolean =
            d.serverMissRevision == Matcher.SERVER_REVISION || !com.xlollx.songport.sync.Wanted.isServer(family(key.substringAfterLast('>', "")).substringBefore('#'))

        /**
         * The target side of a match, the `dstProvider` of [cacheKey]: the service for a playlist or
         * liked songs (keys as they always were), the service and the kind for a library of albums,
         * artists or podcasts ("amazon#album"). One source row may match a song in a playlist and an
         * album in the saved albums (Amazon Music searches an album row as songs for a playlist): the
         * one is never taken for the other. Entries for a library written before the kind was in the
         * key are not read for it; the row is searched once more.
         */
        fun matchTarget(dstProvider: String, targetPlaylistId: String?): String =
            com.xlollx.songport.providers.MusicProvider.libraryKind(targetPlaylistId)?.let { "$dstProvider#$it" } ?: dstProvider

        /** [d] without the sync [id] and what was kept about it. */
        fun withoutJob(d: StoreData, id: String) =
            d.copy(
                jobs = d.jobs.filter { it.id != id }, removalConfirmations = d.removalConfirmations - id, shrinkConfirmations = d.shrinkConfirmations - id,
                pairStates = d.pairStates.filterKeys { id !in it.split('|') },
                listingGaps = d.listingGaps - id, targetSongs = d.targetSongs - id,
                // Handed over: the card goes, the sync stays on the server (deleted there on its page).
                handedOver = d.handedOver - id,
                serverPairs = d.serverPairs - id,
                // The offer to schedule it goes with it, open or answered.
                scheduleOffer = d.scheduleOffer?.takeIf { r -> d.reports.firstOrNull { it.id == r }?.jobId != id },
                scheduleOffered = d.scheduleOffered - id,
                dailyResume = d.dailyResume - id,
                ownFiles = d.ownFiles - id, ownFilesTold = d.ownFilesTold - id,
            )

        /** [FileStore.pairState] in [d]. */
        fun pairState(d: StoreData, job: SyncJob): PairState? {
            val state = d.pairStates[pairKey(job.id, job.linkedJobId ?: job.id)] ?: return null
            val sides = setOf(sideKey(job.source.provider, job.source.playlistId), sideKey(job.target.provider, job.target.playlistId))
            return state.takeIf { sides.size == 2 && setOf(it.a, it.b) == sides }
        }

        /** Key of [StoreData.pairStates]: the two halves' ids, the same whichever half asks. */
        fun pairKey(jobId: String, otherId: String) = listOf(jobId, otherId).sorted().joinToString("|")

        /** A side of a pair in [PairState]: the connector and its playlist. */
        fun sideKey(provider: String, playlistId: String?) = "$provider|${playlistId.orEmpty()}"

        /** Key of [StoreData.signed]: the connector and its playlist. */
        fun signedKey(providerId: String, playlistId: String) = "$providerId|$playlistId"

        /** Key of [StoreData.presentUnlisted]: the service, the playlist and the track there. */
        fun presentKey(dstProvider: String, playlistId: String, trackId: String) = "${family(dstProvider)}:$playlistId>$trackId"

        /**
         * Track ids are the service's, not the route's or the account's: a match found through the
         * official Spotify route serves the web route and a second account alike. Files keep their id.
         * A server of one's own numbers its songs its own way (two Plex servers each have a song 4711,
         * and not the same one): each account of it is a family of its own, "plex" and "plex@2", with its
         * own matches, ignored tracks and choices (up to 2.4.5 they shared them, see sync/ServerKeys).
         */
        fun family(providerId: String): String {
            val service = service(providerId)
            val slot = providerId.substringBefore('#').substringAfter('@', "")
            val base = service.substringBefore('#')
            return if (slot.isEmpty() || !com.xlollx.songport.sync.Wanted.isServer(base)) service else "$base@$slot${service.substring(base.length)}"
        }

        /**
         * The service behind a connector, whichever its account or route: what tells one service from
         * another where the accounts' numbers mean nothing (a phone's second Jellyfin may be the
         * server's first), and the families as they were until 2.4.5.
         */
        fun service(providerId: String): String {
            val kind = providerId.substringAfter('#', "")
            val service = when (val base = providerId.substringBefore('#').substringBefore('@')) {
                "spotify_bridge" -> "spotify"
                "apple_bridge" -> "apple"
                "deezer_bridge" -> "deezer"
                "ytm" -> "youtube"
                else -> base
            }
            // The kind of a library target ([matchTarget]) stays with the family.
            return if (kind.isEmpty()) service else "$service#$kind"
        }

        /** [cacheKey] as it was until 2.4.5, the same for every account of a server: where an older state keeps a second server's choices. */
        fun sharedKey(srcProvider: String, srcTrackId: String, dstProvider: String) = "${service(srcProvider)}:$srcTrackId>${service(dstProvider)}"

        @Volatile private var instance: FileStore? = null

        /** The one store of this process, on [dir]; the first call decides the folder. */
        fun get(dir: File): FileStore = instance ?: synchronized(this) {
            instance ?: FileStore(dir).also { instance = it }
        }

        /** Installs a store built elsewhere (the Android app's subclass), so both names reach it. */
        fun install(store: FileStore) { synchronized(this) { instance = store } }

        fun current(): FileStore? = instance
    }
}
