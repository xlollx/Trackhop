package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.providers.*
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.LastWrites
import com.xlollx.songport.net.NetError
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import com.xlollx.songport.model.DailyLimit
import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.KeptOutSong
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncPlan
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.TwoWayPlan
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import com.xlollx.songport.providers.Providers
import java.util.UUID

/**
 * Esegue una sincronizzazione origine -> destinazione in due tempi:
 *
 *  **plan()** legge origine e destinazione, riconosce i brani gia' presenti (cache abbinamenti,
 *  ISRC, titolo+artista+durata), cerca i mancanti e decide cosa aggiungere e cosa togliere.
 *  Non scrive nulla: e' quello che mostra l'anteprima.
 *
 *  **apply()** esegue il piano: aggiunte a blocchi, rimozioni, cache, report.
 *
 * Ogni abbinamento riuscito finisce nella cache, cosi' le sync successive non ripetono le ricerche.
 * I brani che l'utente ha messo fra gli "ignorati" del job non vengono ne' cercati ne' segnalati.
 */
/**
 * Attese visibili quando il servizio limita le richieste: brevi e crescenti. Il contatore si azzera
 * dopo un tratto di ricerche riuscite, cosi' una playlist lunga con limiti intermittenti arriva in
 * fondo; solo una serie di rifiuti senza progressi fa fermare con quanto trovato.
 */
private val WAIT_SECONDS = intArrayOf(10, 20, 40, 60, 120)
/** Quante attese dichiarate dal servizio (blocco dell'indirizzo) si accettano prima di fermarsi con quanto fatto. */
private const val MAX_BLOCK_WAITS = 8
/** Longer than this, a declared pause stops the sync with its end time instead of waiting it out. */
private const val LONG_PAUSE_SECONDS = 1800
/** How long to suggest waiting after a long block with no declared end (Apple web: about an hour). */
private const val LONG_BLOCK_SECONDS = 3600L
/** The longest gap between two searches after a service refused them: long enough to get an answer. */
private const val MAX_SEARCH_SPACING_MS = 10_000L
/** Stars-only songs known by a saved match alone from which the target's whole listing is read once (see SyncEngine.applyStars). */
private const val STARS_LISTING_FROM = 50
/** Additions from which a slow, one-at-a-time target (see MusicProvider.addSpacingMs) is worth a note. */
private const val SLOW_ADD_NOTE_FROM = 60
/** How many added tracks a report keeps for its list: enough to read, small enough for a stored report. */
private const val MAX_LISTED = 500
/** How many of a sync's last runs count as "already asked" for an old match that now reads as live: a failed run in between does not make it news again. */
private const val RECENT_RUNS = 3
private const val RESET_AFTER_CHUNKS = 15
/** Punteggio fittizio di un "non trovato" preso dalla cache dei fallimenti, mai mostrato. */
private const val MISS_SCORE = -1.0
/** [com.xlollx.songport.platform.KeyValues]: by sync and target, the server's last library scan the sync saw (#95). */
internal const val LIBRARY_SCANS = "library_scans"
/** [com.xlollx.songport.platform.KeyValues]: by playlist, by how many songs its count and its listing disagreed after a second reading too ([SyncEngine.agreed]). */
internal const val KNOWN_GAPS = "known_gaps"
/** A song not searched because the service said to stop searching (see SyncEngine's searchMissing): left for the next run. */
private const val UNSEARCHED_SCORE = -2.0
/** Searches with a MusicBrainz id in hand and no tagged file among the candidates, after which a server's library counts as untagged. */
private const val MBID_PROBE = 20
/** New MusicBrainz lookups for the tracks a run did not find: at one a second, two minutes at most after a run. */
private const val MB_PER_RUN = 120
/** How long a run to a personal server asks MusicBrainz for the artists of Lidarr's list by name: the rest on the next runs. */
private const val LIDARR_NAMES_MS = 20_000L
/** New questions to Deezer's catalogue before a run's matching (two calls a track, about 2 minutes): the rest on the next runs, or asked one by one where the target searches by ISRC. */
private const val ISRC_PER_RUN = 500
/**
 * Attese crescenti quando la rete non risponde. Una sync programmata parte spesso mentre il telefono
 * si sta svegliando: WorkManager la lancia appena il sistema dichiara la rete "connessa", ma il DNS
 * puo' arrivare qualche decina di secondi dopo. Quindici secondi di tentativi non bastavano.
 */
internal var NETWORK_RETRY_SECONDS = intArrayOf(5, 15, 30, 60, 120)

/** Tries of a call to a personal server that answers at neither address before the run ends as offline. */
internal const val DNS_ATTEMPTS = 2

/**
 * Waits before each new try of a call whose name does not resolve while the device says it is online
 * (DNS back a few seconds after the network is reported up): ~30 s in all, then the run ends.
 */
internal var DNS_RETRY_SECONDS = intArrayOf(5, 10, 15)

/** One tick of a visible network wait, in ms; tests set it to 0 so they do not sleep. */
internal var RETRY_TICK_MS = 1000L

/**
 * "The network changed" (Android: ConnectivityManager's onAvailable / onCapabilitiesChanged): a
 * running network wait ends at once and the call is tried again. A counter, so a wait only has to
 * remember what it saw when it began.
 */
object NetworkChanged {
    @Volatile var version = 0L
        private set
    fun signal() { version++ }
}

/** Errori di trasporto che passano da soli: risoluzione del nome, connessione rifiutata o caduta, timeout. */
fun isTransientNetwork(msg: String?): Boolean {
    val m = msg ?: return false
    return m.contains("Unable to resolve host", true) || m.contains("unreachable", true) || m.contains("Failed to connect", true) ||
        m.contains("timeout", true) || m.contains("timed out", true) || m.contains("connection abort", true) || m.contains("reset by peer", true) ||
        // A TLS handshake cut short ("connection closed") or a reply cut off: the line dropped, as above.
        m.contains("connection closed", true) || m.contains("unexpected end of stream", true)
}

/** Below the match threshold but close enough to be worth proposing in the review. */
private const val HINT_THRESHOLD = 0.45
/** [SyncEngine.savedDoubt]: a saved match with nothing to ask about it. */
private const val NOTHING_TO_ASK = -1.0
/** Artists whose songs on a home server a run keeps at once. */
private const val ARTISTS_KEPT = 64
/** The songs of the wanted artist a search by hand lists, and what a title like the typed one counts among them. */
private const val ARTIST_HITS = 20
private const val TYPED_WEIGHT = 0.6
/** A scheduled run skips an unchanged source for a day at most: then it reads it whole once (see SyncEngine.skippable). */
private const val FULL_RUN_MS = 24L * 3_600_000
/** A run stopped by the target's size check ([SyncReport.targetShrunkFrom]): [expected] is what the last run left. */
class TargetShrunkException(message: String, val expected: Int, val emptied: Boolean = false) : Exception(message)

/** From this many tracks on the target, a listing under half of what the last run left is held suspect. */
private const val SHRINK_MIN = 20
/** Older than this when the additions start, the target's listing is checked again first (see apply). */
internal var rereadAfterMs = 120_000L
/** The pause before reading a suspect target again. */
internal var shrinkRereadMs = 3_000L
/** Songs gone from Liked songs looked up by id in one run at most (see SyncEngine.goneLikes); the others wait for the next. */
internal var goneLookupsPerRun = 30

/**
 * Whether a source that counts [declared] tracks and listed [listed] answered short. Services count
 * entries the connector never lists (YouTube's private and deleted videos, Spotify's local files):
 * a gap of a couple of tracks, or 2%, is a normal playlist, not a page left out.
 */
fun answeredShort(declared: Int, listed: Int): Boolean = declared - listed > maxOf(2, declared / 50)
/** Above this many tracks the order step is skipped: too many single moves for one run. */
private const val MAX_REORDER = 1500

class SyncEngine(
    private val env: Env,
    /** When a run starts and ends (epoch ms); replaced in tests that let days pass. */
    private val clock: () -> Long = System::currentTimeMillis,
    /** User-facing texts by their strings.xml name, [env]'s when null; replaced in tests, which check the names. */
    private val texts: ((String, Array<out Any>) -> String)? = null,
) {
    private val store = env.store
    /** Another engine like this one: what a run remembers is its own, so runs side by side take one each. */
    internal fun another() = SyncEngine(env, clock, texts)
    private fun str(name: String, vararg args: Any): String = texts?.invoke(name, args) ?: env.text(name, *args)
    private fun plural(name: String, count: Int, vararg args: Any): String = texts?.invoke(name, args) ?: env.plural(name, count, *args)

    /** Where the matching says something else than the one before it, for the log ([RuleChanges]). */
    private val ruleChanges = RuleChanges { env.log("matching", it) }

    /** Best candidate under the threshold per source track searched in this run: the review's proposals. */
    private val hints = java.util.concurrent.ConcurrentHashMap<String, Track>()
    /** Source ids whose searches on the target returned nothing at all: not there, nothing to review. */
    private val absent: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /**
     * Source ids whose song the target's service lists but would not take (its id refused at write,
     * no other id or edition found, [searchLostAgain]): there, but not offered in the account's
     * country. Never a personal server's ids lost to a scan ([MusicProvider.losesIds]).
     */
    private val unavailable: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Personal servers whose search results carried a MusicBrainz tag, and per server the searches that showed none: see [withMbids]. */
    private val mbidTagged: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val mbidBlind = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    /**
     * "Only clean" / "Only explicit" ([MatchPolicy.versionOnly]): per source track searched, the match
     * the target has only in the other version (so not taken); and the targets whose candidates
     * were looked at, and those among them that mark any song explicit or clean.
     */
    private val otherVersionOnly = java.util.concurrent.ConcurrentHashMap<String, Track>()
    /** The key of [otherVersionOnly]: the source track on one target service (two syncs may run at once). */
    private fun versionKey(dst: MusicProvider, s: Track) = dst.id + "|" + s.id
    private fun onlyOtherVersion(dst: MusicProvider, s: Track, policy: MatchPolicy) = policy.versionOnly && otherVersionOnly.containsKey(versionKey(dst, s))
    /** By [versionKey]: what a song not found is as several tracks there (no tracks: looked for, it is not), and the longer songs met whose title has its own as a part. */
    private val splitSongs = java.util.concurrent.ConcurrentHashMap<String, SplitSong.Split>()
    private val joinedSongs = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()
    private val versionLooked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val versionMarked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The artists' songs read from home servers ([songsBy]), each once in a run: the last [ARTISTS_KEPT] of them. */
    private class ArtistRead { val lock = kotlinx.coroutines.sync.Mutex(); var songs: List<Track>? = null }
    private val artistReads = object : LinkedHashMap<String, ArtistRead>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ArtistRead>?) = size > ARTISTS_KEPT
    }

    /** The tracks the last [run] put on the "Missing on my server" list for the first time (see [Wanted]): the server's webhook tells them. */
    @Volatile var wantedAdded: List<Wanted.Want> = emptyList()
        private set

    suspend fun run(job: SyncJob, unattended: Boolean = false, onProgress: (Progress) -> Unit = {}): SyncReport {
        val started = clock()
        val reportId = UUID.randomUUID().toString()
        if (com.xlollx.songport.shared.Nway.onlyRead(env, job)) return onlyRead(job, started, reportId).also { store.addReport(it) }
        // "Skip known AI artists": the list is refreshed at most once a week, and only when the switch is on.
        AiArtists.ensure(store)
        // The source's version before anything is read: a change during the run is seen next time.
        val (src0, dst0) = runCatching { providers(job) }.getOrNull() ?: (null to null)
        val sourceVersion = job.source.playlistId?.let { id -> src0?.let { runCatching { it.playlistVersion(env, id) }.getOrNull() } }
        if (unattended && sourceVersion != null && sourceVersion == job.sourceVersion && skippable(job, started)) {
            // A target without a version: an add-only sync one way has nothing to do while its source is as it was.
            val targetVersion = if (job.targetVersion == null) null else job.target.playlistId?.let { id -> dst0?.let { runCatching { it.playlistVersion(env, id) }.getOrNull() } }
            if (if (job.targetVersion != null) targetVersion == job.targetVersion else addsOnly(job)) {
                env.log("engine", "${job.name}: unchanged ${if (job.targetVersion != null) "on both sides" else "source"}, skipped")
                val report = SyncReport(reportId, job.id, job.name, started, clock() - started, notes = listOf(str("note_unchanged")))
                store.addReport(report)
                return report
            }
        }
        // A two-way pair that follows removals runs one half at a time: both read the pair's common
        // state, and a half that planned on a listing the other was changing could add back what the
        // other had just removed.
        val partner = job.linkedJobId?.let { store.job(it) }
        if (partner != null && !(job.twoWayRemovals && partner.twoWayRemovals)) store.dropPairState(job)
        val pairLock = if (partner != null && job.twoWayRemovals) pairLocks.getOrPut(FileStore.pairKey(job.id, partner.id)) { kotlinx.coroutines.sync.Mutex() } else null
        if (pairLock?.isLocked == true) env.log("engine", "${job.name}: waiting for the other half of its two-way pair")
        running.merge(job.id, 1, Int::plus)
        try {
            return if (pairLock != null) pairLock.withLock { runLocked(job, partner, unattended, onProgress, started, reportId, sourceVersion, dst0) }
            else runLocked(job, partner, unattended, onProgress, started, reportId, sourceVersion, dst0)
        } finally {
            running.computeIfPresent(job.id) { _, n -> (n - 1).takeIf { it > 0 } }
        }
    }

    /** The playlist a multi sync only copies from ([com.xlollx.songport.shared.Nway.onlyRead]): nothing to do on it, neither read here nor written; its size as its other half read it. */
    private fun onlyRead(job: SyncJob, started: Long, reportId: String): SyncReport {
        val size = job.linkedJobId?.let { store.job(it) }?.lastReportId?.let { store.report(it) }?.takeIf { it.error == null }?.sourceCount ?: 0
        return SyncReport(reportId, job.id, job.name, started, clock() - started, sourceCount = size, targetCount = size, targetId = job.target.playlistId)
    }

    /** The playlist a choice made in the review of [job] is written to at once; null where it is only remembered: a sync of the stars alone, and a playlist a multi sync only copies from. */
    private fun written(job: SyncJob): String? =
        if (com.xlollx.songport.shared.Nway.onlyRead(env, job)) null else job.target.playlistId ?: if (job.starsOnly) null else throw ProviderException("No target playlist")

    /**
     * A scheduled run may skip an unchanged source: the last whole run was under this matching and
     * these rules (a new one searches the songs not found again) and less than [FULL_RUN_MS] ago (the songs not found
     * whose month is over are searched again, a deleted target is noticed). Never after a run that left songs for the next one.
     */
    private fun skippable(job: SyncJob, now: Long): Boolean =
        FileStore.listedReport(store.data, job)?.unfinished != true &&
        // #169: a service's version (a count, a timestamp) need not change when the tracks only change places,
        // so a sync that keeps the source's order always reads the source: a reorder-only change is then aligned.
        !job.keepOrder && job.versionsKey == runKey(job) &&
        // Songs that wait to be added again ([TargetSongs]) are looked at a few times a day.
        now - job.fullRunEpoch in 0 until if ((FileStore.listedReport(store.data, job)?.addsWaiting ?: 0) > 0) ListingGap.SETTLES_MS else FULL_RUN_MS

    /** The matching's revision and what of [job] changes a run's outcome: another one, and an unchanged source is read anyway. */
    internal fun runKey(job: SyncJob): Int = listOf(
        Matcher.REVISION, policyKey(job.policy), job.source.provider, job.source.playlistId, job.target.provider, job.target.playlistId,
        job.mirrorRemovals, job.archive, job.followsChanges, job.copyRatings, job.keepOrder, job.ignoredSourceIds.toSet(), job.linkedJobId,
    ).let { if (job.copyComputedRatings) it + "computedRatings" else it }
        .let { if (job.starsOnly) it + "starsOnly" else it }
        // Added only when on, so the key of every other sync stays what it was.
        .let { if (job.policy.explicitOnly) it + "explicitOnly" else it }
        .let { if (OwnFiles.on(store, job)) it + "ownFiles" else it }
        .let { k -> Blocklist.signature(Blocklist.entriesFor(store.data.settings, job)).let { b -> if (b != 0) k + "blocklist:$b" else k } }
        .let { k -> store.data.settings.let { if (Blocklist.aiFor(it, job)) k + "aiArtists:${AiArtists.current.updated}:${it.aiNotAi.hashCode()}" else k } }
        .hashCode().let { if (it == 0) 1 else it }

    /**
     * [p]'s hash as [MatchPolicy] had it before [MatchPolicy.explicitOnly] (its first six fields, the
     * same arithmetic as a data class): a new field would otherwise change every sync's [runKey] and
     * read every unchanged source again once. The new field counts in [runKey] only when on.
     */
    internal fun policyKey(p: MatchPolicy): Int {
        var h = p.strictness.hashCode()
        h = h * 31 + p.explicit.hashCode()
        h = h * 31 + p.sameAlbum.hashCode()
        h = h * 31 + p.studioOnly.hashCode()
        h = h * 31 + p.artistsMayDiffer.hashCode()
        h = h * 31 + p.fileNames.hashCode()
        return h
    }

    /**
     * Only adds, one way: no removals, not a half of a two-way pair, not a radio, and its last run
     * went through whole. Unchanged, its source has nothing to add, whatever the target holds now.
     */
    private fun addsOnly(job: SyncJob): Boolean {
        if (job.mirrorRemovals && !job.archive) return false
        if (job.linkedJobId != null || job.radio != null || job.copyRatings || job.keepOrder) return false
        val last = job.lastReportId?.let { store.report(it) } ?: return false
        return last.error == null && !last.partial
    }

    /** A run that did not write because another device ([holder]) was writing there: a note, no error; the next run tries again. */
    private fun skippedFor(job: SyncJob, holder: String, started: Long, reportId: String): SyncReport {
        env.log("engine", "${job.name}: running on $holder, skipped")
        return SyncReport(reportId, job.id, job.name, started, clock() - started, notes = listOf(str("note_running_elsewhere", holder)))
            .also { store.addReport(it) }
    }

    private suspend fun runLocked(
        job: SyncJob, partner: SyncJob?, unattended: Boolean, onProgress: (Progress) -> Unit,
        started: Long, reportId: String, sourceVersion: String?, dst0: MusicProvider?,
    ): SyncReport {
        // Two syncs writing to the same playlist run one after the other: at once they could both add
        // what is missing, twice. The second waits for the first. A half of a two-way pair holds the
        // other half's target too, which it reads. Another device writing there (a reservation on this
        // server, or on the server this app coordinates with): this run is skipped, without an error.
        // The lists behind a playlist by rules, read by this run: never while another one is half way through writing them.
        val behind = job.source.playlistId?.takeIf { job.source.provider == com.xlollx.songport.providers.RulesProvider.SERVICE }
            ?.let { com.xlollx.songport.providers.RulesProvider.readsFrom(env, it) }.orEmpty().mapNotNullTo(HashSet()) { TargetLocks.key(it) }
        val keys = (TargetLocks.keys(job, partner) + behind).distinct().sorted()
        // A multi sync's own list is only read by a sync from it: its targets run together (ParallelRuns),
        // and each waits only for a sync that writes the list, a one-way target too. It is on this device alone: nothing to reserve elsewhere.
        val read = (if (com.xlollx.songport.shared.Nway.isHub(env, job.source)) setOfNotNull(TargetLocks.key(job.source)) else emptySet()) + (behind - TargetLocks.keys(job, partner).toSet())
        // Sorted, as [TargetLocks.keys]: runs that take several never wait for each other in a circle.
        val held = (keys + read).distinct().sorted()
        if (TargetLocks.busyHere(held, read)) env.log("engine", "${job.name}: waiting for another sync writing to the same playlist")
        TargetLocks.lockRun(held, read)?.let { return skippedFor(job, it.holder, started, reportId) }
        // Turned off while it waited (its playlist was put back as it was, [AfterPutBack]): it does not go on after all.
        if (job.enabled && store.job(job.id)?.enabled == false) {
            TargetLocks.unlockRun(held, read)
            env.log("engine", "${job.name}: turned off while it waited, not run")
            return SyncReport(reportId, job.id, job.name, started, clock() - started, notes = listOf(str("note_turned_off_waiting"))).also { store.addReport(it) }
        }
        val report = try {
            val coordinator = env.targetCoordinator
            if (coordinator == null) runChecked(job, unattended, onProgress, started, reportId)
            else coordinator.holding(keys - read) { runChecked(job, unattended, onProgress, started, reportId) }
        } catch (e: TargetBusyException) {
            return skippedFor(job, e.holder, started, reportId)
        } finally {
            TargetLocks.unlockRun(held, read)
        }
        store.addReport(report)
        // Asked to stop while the day's limit was ending it: it does not go on by itself either.
        if (job.id in SyncState.stopping.value) store.update { DailyResume.stopped(it, job.id) }
        // A run towards the user's own server: its not found join the shopping list, dated today when new.
        if (report.ok && Wanted.isServer(job.target.provider)) wantedAdded = runCatching { Wanted.refresh(store) { MusicBrainz.known(env, it) } }.getOrDefault(emptyList())
        if (report.error == null && dst0 != null) {
            // The target's version after our own writes: the next scheduled run compares against it.
            val targetId = (store.job(job.id) ?: job).target.playlistId
            val targetVersion = targetId?.let { id -> runCatching { dst0.playlistVersion(env, id) }.getOrNull() }
            // What the review checks the entries this run read against: anything written since, by anyone, changes it.
            targetId?.let { TargetEntries.setVersion(entriesKey(dst0, it), targetVersion) }
            // A source that came in part ([MusicProvider.givesInParts]) is read again, its version the same or not.
            val inPart = Providers.byId(job.source.provider)?.let { it.givesInParts && it.leftOut(job.source.playlistId.orEmpty()) > 0 } == true
            // A run that read the source whole and left nothing for the next: what the scheduled ones compare against.
            val whole = report.ok && !report.partial && !report.unfinished && !inPart
            // On the job as it is stored now, after the call above: an edit saved while the service
            // answered (a schedule, the removals turned off) is not written over by a copy read before it.
            changeJob(job) { latest ->
                if (sourceVersion != latest.sourceVersion || targetVersion != latest.targetVersion || (whole && sourceVersion != null) || ((report.unfinished || inPart) && latest.versionsKey != 0))
                    latest.copy(
                        sourceVersion = sourceVersion, targetVersion = targetVersion,
                        // Only the settings this run went by (with the target it made, when it had none): changed
                        // meanwhile (the matching rules, another target), nothing is certified and the next run goes whole.
                        versionsKey = if (whole) runKey(latest).takeIf { it == runKey(if (job.target.playlistId != null) job else job.copy(target = job.target.copy(playlistId = latest.target.playlistId))) } ?: 0
                            // Songs left for the next run: an unchanged source is no reason to skip it.
                            else if (report.unfinished || inPart) 0 else latest.versionsKey,
                        fullRunEpoch = if (whole) report.startedEpoch else latest.fullRunEpoch,
                    )
                else latest
            }
        }
        return report
    }

    /** [job], an exact copy that a script asked for, is one the user has agreed to ([SyncJob.unconfirmedExact]). */
    private fun confirmedExact(job: SyncJob) = changeJob(job) { it.copy(unconfirmedExact = false) }

    /** [FileStore.changeJob] for [job]; a sync the store does not hold is saved as [job] with the change, as before. */
    private fun changeJob(job: SyncJob, change: (SyncJob) -> SyncJob) {
        if (!store.changeJob(job.id, change)) change(job).let { if (it != job) store.upsertJob(it) }
    }

    /**
     * After a run that went through: "Synced with Trackhop" on the target's description (see [Signature]),
     * where the target is one this sync writes to and the service lets a client change it. Of the
     * stored job, which knows the target a run that made one has just made. Never fails the run.
     */
    private suspend fun signTarget(job: SyncJob) {
        val latest = store.job(job.id) ?: job
        val dst = Providers.byId(latest.target.provider) ?: return
        Signature.signTarget(env, latest, dst)
    }

    /** The run itself, with its failure as the report's error. */
    private suspend fun runChecked(job: SyncJob, unattended: Boolean, onProgress: (Progress) -> Unit, started: Long, reportId: String): SyncReport =
        try {
            // A playlist Spotify makes (daylist, Discover Weekly…) is only ever read: a sync writing to
            // it (one made before the editor knew, or the way back of a two-way) stops here, clearly.
            if (job.target.provider in SPOTIFY_IDS && com.xlollx.songport.providers.SpotifyMade.isSpotifyMade(job.target.playlistId)) {
                throw ProviderException(str("error_read_only", job.target.playlistName.ifBlank { job.target.playlistId.orEmpty() }))
            }
            stillUsedUp(job, started)?.let { (stop, note) ->
                env.log("engine", "${job.name}: the day's limit is used up already, nothing read: $note")
                return SyncReport(reportId, job.id, job.name, started, clock() - started, notes = listOf(note), dailyStop = stop)
            }
            // A scheduled run whose copy could not be made goes ahead: the line saying so, for the report and the notice.
            var copyWarning: String? = null
            // Stars only (#102): no playlist to make on the target, nothing added to one.
            val plan = plan(job, onProgress, createTarget = !job.starsOnly, unattended = unattended).let { p ->
                copyDestination(job, p, unattended, onProgress)?.let { (note, missed) -> if (missed) copyWarning = note; p.copy(notes = p.notes + note) } ?: p
            }
            // The first few of what was not found and of what to review, by name: a count alone says nothing of which.
            env.log("engine", "${job.name}: plan ready in ${(clock() - started) / 1000}s: source ${plan.sourceCount}, " +
                "not found ${plan.unmatched.size}${few(plan.unmatched.map { it.toString() })}, " +
                "to review ${plan.uncertain.size}${few(plan.uncertain.map { "${it.source} → ${it.chosen} ${Math.round(it.score * 100)}%" })}, " +
                "removals held back ${plan.heldBackRemovals}" +
                (if (plan.ignored > 0) ", kept out by an earlier choice ${plan.ignored}" else "") +
                if (plan.searchInterrupted) ", search interrupted" else "")
            // La ricerca e' finita: i brani non trovati e gli abbinamenti incerti si possono gia'
            // sistemare mentre l'aggiunta procede. Un report provvisorio li rende raggiungibili.
            if (plan.unmatched.isNotEmpty() || plan.uncertain.isNotEmpty()) {
                store.addReport(
                    SyncReport(
                        reportId, job.id, job.name, started, clock() - started,
                        sourceCount = plan.sourceCount, unmatched = plan.unmatched.map { it.toString() }, unmatchedTracks = plan.unmatched,
                        ignored = plan.ignored, reviewTracks = plan.uncertain, notes = plan.notes, partial = true,
                        heldBack = plan.heldBackRemovals, searchInterrupted = plan.searchInterrupted, dailyStop = plan.dailyStop,
                        suggestions = suggestionsFor(plan.unmatched), absent = plan.unmatched.filter { it.id in absent }.map { it.id },
                        unavailable = plan.unmatched.filter { it.id in unavailable }.map { it.id },
                    ),
                )
            }
            (if (job.starsOnly) applyStars(job, plan, started, reportId, onProgress) else apply(job, plan, started, reportId, onProgress))
                .let { r -> copyWarning?.let { r.copy(copyWarning = it) } ?: r }
                .also { if (it.error == null) lookUpUnmatched(job, it.unmatchedTracks) }
                .also { if (it.error == null && !job.starsOnly) signTarget(job) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Il sistema ha fermato il worker (cambio di rete, limiti): non e' un esito della sync e
            // WorkManager la fara' ripartire; gli abbinamenti fatti finora sono gia' in cache.
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: ${describe(e)}")
            // Stopped by the person: what was to go on by itself waits for them now.
            if (e is SyncStoppedException) store.update { DailyResume.stopped(it, job.id) }
            // The connection, not the service: said in plain words (the technical line is in the log
            // just above), and marked so the run is tried again once the connection is back.
            val net = NetError.kind(e)
            // A personal server at neither of its addresses: said with its name, and what to check.
            val bothDown = NetError.bothDown(e)?.let { str("server_both_down", it.server) + "\n" + com.xlollx.songport.net.ServerAddresses.explain(it) { n, a -> str(n, *a) } }
            SyncReport(reportId, job.id, job.name, started, clock() - started,
                error = bothDown ?: netText(net) ?: e.message ?: e.javaClass.simpleName, targetShrunkFrom = (e as? TargetShrunkException)?.expected ?: 0,
                targetEmptied = (e as? TargetShrunkException)?.emptied == true,
                copyFailed = e is DestinationCopies.Failed,
                netError = net.takeIf { it != NetError.Kind.NONE }?.name,
                dailyStop = dailyLimit(e)?.let { dailyStop(job, it) })
        }

    /**
     * A run that goes on after the limit of the day ([DailyResume]) asks one thing before it reads any list:
     * on a key many people share, the new day's quota can be gone already. The first song it has to search,
     * whose answer the search then uses ([askedFirst]: no search is spent for this), or, with none left,
     * one line about the playlist. Answers the limit and the service's words, or null to go ahead: any
     * other failure is for the run itself to meet and to say.
     */
    private suspend fun stillUsedUp(job: SyncJob, started: Long): Pair<DailyStop, String>? {
        askedFirst = null
        val plan = DailyResume.active(store.data, job.id)?.takeIf { it.at <= started } ?: return null
        val (src, dst) = providers(job)
        val next = plan.next?.takeIf { DailyResume.connector(dst.id) == plan.service && store.cachedMatch(src.id, it.id, FileStore.matchTarget(dst.id, job.target.playlistId)) == null }
        return try {
            if (next != null) askedFirst = versionKey(dst, next) to searchScored(dst, job.target.playlistId, next, job.policy, exclude = store.notTheSong(job.source.provider, next.id, dst.id))
            else (if (DailyResume.connector(dst.id) == plan.service) dst to job.target.playlistId else src to job.source.playlistId)
                .let { (service, list) -> if (list != null) service.playlistInfo(env, list) }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            dailyLimit(e)?.let { dailyStop(job, it, next) to e.message.orEmpty() }
        }
    }

    /** The song [stillUsedUp] searched and what it found (null: nothing), until the search comes to it. */
    @Volatile private var askedFirst: Pair<String, Matcher.Scored?>? = null

    /** The quota of the day behind [e] ([com.xlollx.songport.model.DailyLimit]), or null: another failure. */
    private fun dailyLimit(e: Throwable): DailyLimit? =
        generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(8).firstNotNullOfOrNull { it as? DailyLimit }

    /** [limit] for the report: only YouTube has one, so it is the source's when the source is YouTube and the target is not. */
    private fun dailyStop(job: SyncJob, limit: DailyLimit, next: Track? = null): DailyStop {
        val source = DailyResume.connector(job.source.provider)
        return DailyStop(if (source == DailyResume.YOUTUBE) source else DailyResume.connector(job.target.provider), limit.renews, next)
    }

    /**
     * Before a big change of the destination ([DestinationCopies.needed]): its playlists and library
     * saved as they are, or a copy of the last hours kept for it (a batch's first). Answers the note
     * for the report, and whether it says the copy is missing. A copy that cannot be made:
     * - on a scheduled run ([unattended]), nobody there to ask: the run goes ahead, and its note says
     *   no copy could be made (the person is told: [SyncReport.copyWarning]);
     * - on a run started by hand, the run stops before any write ([DestinationCopies.Failed]), unless the
     *   person said to go ahead without one: then one log line, and the run as ever.
     */
    private suspend fun copyDestination(job: SyncJob, plan: SyncPlan, unattended: Boolean, onProgress: (Progress) -> Unit): Pair<String, Boolean>? {
        val dst = runCatching { providers(job).second }.getOrNull() ?: return null
        if (!DestinationCopies.needed(env, job, plan, dst)) return null
        // A "go ahead without a copy" serves the next run started by hand, whatever its copy's fate.
        val withoutCopy = !unattended && runCatching { DestinationCopies.takeConfirmation(env, job.id) }.getOrDefault(false)
        // Syncs to one account started together: the first copies, the others wait and take its copy.
        DestinationCopies.lock(dst.id).withLock { return copyDestinationLocked(job, plan, dst, unattended, withoutCopy, onProgress) }
    }

    private suspend fun copyDestinationLocked(job: SyncJob, plan: SyncPlan, dst: MusicProvider, unattended: Boolean, withoutCopy: Boolean, onProgress: (Progress) -> Unit): Pair<String, Boolean>? {
        DestinationCopies.recent(env, dst.id)?.let { kept ->
            env.log("engine", "${job.name}: ${dst.displayName} was copied ${(System.currentTimeMillis() - kept.takenAt) / 60_000} min ago (before ${kept.reason}): that copy stands")
            return str("note_destination_copy", dst.displayName, formatTime(kept.takenAt)) to false
        }
        val changes = plan.toAdd.size + plan.toRemove.size + plan.duplicates.size
        return try {
            val copy = DestinationCopies.take(env, dst, job.name, onProgress = onProgress)
            env.log("engine", "${job.name}: $changes changes ahead, ${dst.displayName} copied first: ${copy.lists} lists, ${copy.tracks} tracks" +
                if (copy.unread.isNotEmpty()) ", not read: ${copy.unread.joinToString(", ").take(200)}" else "")
            str("note_destination_copy", dst.displayName, formatTime(copy.takenAt)) to false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            if (withoutCopy) {
                env.log("engine", "${job.name}: the copy of ${dst.displayName} failed ($why): going ahead without it, as confirmed")
                return null
            }
            if (unattended) {
                env.log("engine", "${job.name}: the copy of ${dst.displayName} failed ($why): scheduled run, going ahead without it")
                return str("note_destination_copy_missed", dst.displayName, why) to true
            }
            env.log("engine", "${job.name}: the copy of ${dst.displayName} failed ($why): stopped before writing")
            throw DestinationCopies.Failed(str("error_destination_copy", dst.displayName, why))
        }
    }

    private fun formatTime(epoch: Long): String =
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(epoch))

    /**
     * The MusicBrainz recordings, and their artists, of the tracks a run did not find that have an
     * ISRC (their own or the catalogue's): "Missing on my server", its exports and Lidarr's list read
     * them from the cache ([MusicBrainz.known]). At most [MB_PER_RUN] new lookups a run, one a
     * second; the rest on the next runs. Never a reason to fail the run.
     */
    private suspend fun lookUpUnmatched(job: SyncJob, unmatched: List<Track>) {
        if (!IsrcOracle.enabled || !store.data.settings.isrcLookup) return
        try {
            // A run to a personal server also brings the rest of "Missing on my server" up to date: the
            // entries whose run kept no ISRC but the catalogue gave one since, then the artists Lidarr's
            // list finds by name (remembered, so the folder's list has them too).
            val server = Wanted.isServer(job.target.provider)
            val wants = if (server) Wanted.list(env, store.data) else emptyList()
            val todo = (unmatched.mapNotNull { it.isrcNorm } + wants.mapNotNull { it.isrc }).distinct().filter { MusicBrainz.known(env, it) == null }
            if (todo.isNotEmpty()) {
                var known = 0
                for (isrc in todo.take(MB_PER_RUN)) if (MusicBrainz.recordings(env, isrc).isNotEmpty()) known++
                env.log("musicbrainz", "${job.name}: $known of ${minOf(todo.size, MB_PER_RUN)} tracks not found known to MusicBrainz" +
                    if (todo.size > MB_PER_RUN) ", ${todo.size - MB_PER_RUN} on the next runs" else "")
            }
            if (server && wants.isNotEmpty()) Wanted.lidarr(env, Wanted.list(env, store.data), budgetMs = LIDARR_NAMES_MS, log = false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("musicbrainz", "${job.name}: not found tracks not looked up (${e.message?.take(120)})")
        }
    }

    /** What a run stopped by [kind] says; null when it is not the connection. */
    private fun netText(kind: NetError.Kind): String? = when (kind) {
        NetError.Kind.NONE -> null
        NetError.Kind.OFFLINE -> str(if (env.onServer) "report_stopped_offline_server" else "report_stopped_offline")
        else -> NetError.textName(kind, env.onServer)?.let { str(it) }
    }

    /** Whether the playlists read in this run are the person's own, as their service listed them ([checkStillThere]), by [FileStore.sideKey]; not here: nobody said. */
    private val ownLists = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * The playlist is still in the user's library. Library slots (liked, albums…) and files always
     * are; a source that is not listed may be someone else's public playlist, so it passes when the
     * service still describes it. A target must be the user's own: listed, or gone. Answers how many
     * tracks the service says the playlist holds, -1 where it does not say.
     */
    private suspend fun checkStillThere(p: MusicProvider, playlistId: String, name: String, isSource: Boolean): Int {
        if (MusicProvider.isLibrary(playlistId) || !p.requiresAuth) return -1
        val lists = runCatching { p.playlists(env) }.getOrNull() ?: return -1
        val side = FileStore.sideKey(p.id, playlistId)
        lists.firstOrNull { it.id == playlistId }?.let { ownLists[side] = it.ownedByMe; if (it.ownedByMe) notMine -= side else notMine += side; byLink -= side; return it.trackCount }
        if (isSource) runCatching { p.playlistInfo(env, playlistId) }.getOrNull()?.let { notMine += side; byLink += side; return it.trackCount }
        throw ProviderException(str(if (isSource) "error_source_gone" else "error_target_gone", name.ifBlank { playlistId }, p.label(env)))
    }

    /** The playlists read by this engine that are someone else's, as their services listed them ([checkStillThere]), by [FileStore.sideKey]. */
    private val notMine: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Those of [notMine] that are not even listed among the user's (opened by their link): what counts their
     * tracks is their own page, which often counts some that nobody can play here. A gap there says nothing by itself.
     */
    private val byLink: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** [declaredCount], and no less than the [listed] entries with those the listing itself left out ([MusicProvider.leftOut]). */
    private suspend fun counted(p: MusicProvider, playlistId: String, known: Int, listed: Int): Int =
        maxOf(declaredCount(p, playlistId, known), p.leftOut(playlistId).let { if (it > 0) listed + it else -1 })

    /** [known] (see [checkStillThere]), asked of a service without sign-in (files) that was not asked yet. */
    private suspend fun declaredCount(p: MusicProvider, playlistId: String, known: Int): Int =
        if (known >= 0 || p.requiresAuth || MusicProvider.isLibrary(playlistId)) known
        else runCatching { p.playlists(env).firstOrNull { it.id == playlistId }?.trackCount }.getOrNull() ?: -1

    /**
     * An error for the log. A [ProviderException] is said by its message alone: its class name is
     * not ours to show, and in a release build R8 shortens it to a letter ("Liked songs: c: …").
     */
    /**
     * An error as the log says it. Our own exceptions carry a message written for people; a class
     * name helps only for the platform's own (IOException, SocketTimeoutException…), as a release
     * build shrinks the app's class names to letters ("h: Stopped by you").
     */
    private fun describe(e: Exception): String {
        val msg = e.message
        val platform = e.javaClass.name.let { it.startsWith("java.") || it.startsWith("javax.") || it.startsWith("kotlin.") || it.startsWith("android.") }
        return when {
            e is ProviderException -> msg ?: "error"
            platform -> "${e.javaClass.simpleName}: $msg"
            else -> msg ?: "error"
        }
    }

    /** A track as the log names it: artist and title, never an id alone (an untitled entry says so). */
    private fun named(tracks: Collection<Track>, max: Int = 20): String =
        tracks.take(max).joinToString("; ") { it.toString().ifBlank { "an entry listed without a title" } } + if (tracks.size > max) "; …" else ""

    private fun tracksWord(n: Int) = if (n == 1) "track" else "tracks"

    /** A service's answer to an addition it refused, on one line, as the report and the log give it. */
    private fun answer(e: Exception): String = describe(e).replace(Regex("\\s+"), " ").trim().take(160)

    /** The first [max] of [names] for a log line, each cut at [chars]: " (a; b; …)", nothing when there are none. */
    private fun few(names: List<String>, max: Int = 5, chars: Int = 100): String =
        if (names.isEmpty()) "" else names.take(max).joinToString("; ", " (", if (names.size > max) "; …)" else ")") {
            val name = it.ifBlank { "an entry listed without a title" }
            if (name.length > chars) name.take(chars - 1) + "…" else name
        }

    /** Below this many removals a scheduled run proceeds whatever the share of the target they are. */
    private val REMOVAL_CAP_MIN = 10

    /**
     * Two-way from Liked songs: past this many songs gone from the list since the last run and not
     * confirmed as unlikes, their removal on the other side waits for a confirmation, whatever their
     * share. A service can stop listing a liked song it no longer offers. Where it gives both a count
     * of its Liked songs (a listing that left a page out is caught) and a lookup of a song by id (one
     * no longer offered is told from one unliked: see [goneLikes]), every gone song is confirmed or
     * kept, and only the quarter of the pair's state still asks; elsewhere, this bound.
     */
    private val LIKES_GONE_CAP = 5

    /** [p]'s count of its Liked songs ([MusicProvider.likedCount]); null where it has none or could not give it. */
    private suspend fun likedCount(p: MusicProvider): com.xlollx.songport.providers.LikedCount? = try {
        p.likedCount(env)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        env.log("engine", "${p.displayName}: Liked songs not counted (${describe(e)})")
        null
    }

    /**
     * Two-way from Liked songs: of [extra] (the target's songs whose like left [src]'s list since the
     * last run, [gone] giving the ids that left), the ones to unlike, how many of those are not
     * confirmed (see [LIKES_GONE_CAP]), and the ones no longer offered. A like the listing gave and could not read ([skipped]) is no
     * unlike. The others are looked up on [src] by the id that left ([MusicProvider.offer]), at most
     * [goneLookupsPerRun] a run, spaced as its searches: one there and playing was unliked, confirmed
     * where [src] also counted its list ([counted]); one no longer offered (not found, withdrawn,
     * blocked in the country) is no unlike: it stays on both sides, its link in the pair's state, and
     * is not looked up again for a month ([FileStore.putKeptOnRemoval]). A lookup that fails waits for
     * the next run: alone, or with every song after it when the failure would repeat ([endsLookups]:
     * the network, the session, a limit, the service down). Where [src] has no lookup, or does not say
     * whether a song plays, the songs go on as they are, unconfirmed.
     */
    private suspend fun goneLikes(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, listedId: String, extra: List<Track>,
        gone: (Track) -> List<String>, skipped: Set<String>, counted: Boolean,
    ): Triple<List<Track>, Int, List<Track>> {
        val unlikes = ArrayList<Track>()
        var unconfirmed = 0
        val unreadable = ArrayList<Track>()
        val unavailable = ArrayList<Track>()
        // Not looked up in this run: the lookups ended, or their bound was reached.
        val waiting = ArrayList<Track>()
        // Their own lookup failed (an answer about that song alone): they wait, the next songs are looked up.
        val refused = ArrayList<Pair<Track, String>>()
        var lookups = 0
        var noLookup = false
        var failed: String? = null
        for (d in extra) {
            val ids = gone(d)
            if (ids.any { it in skipped }) { unreadable += d; continue }
            if (noLookup) { unlikes += d; unconfirmed++; continue }
            if (failed != null || lookups + ids.size > goneLookupsPerRun) { waiting += d; continue }
            var verdict: Offer? = Offer.PLAYABLE
            var error: String? = null
            for (id in ids) {
                if (lookups > 0 && src.searchSpacingMs > 0) kotlinx.coroutines.delay(src.searchSpacingMs)
                lookups++
                val o = try {
                    src.offer(env, id)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = describe(e)
                    if (endsLookups(e)) failed = error
                    break
                }
                if (o == null) { noLookup = true; break }
                if (o == Offer.UNAVAILABLE) { verdict = o; break }
                if (o == Offer.UNKNOWN) verdict = o
            }
            when {
                noLookup -> { unlikes += d; unconfirmed++ }
                failed != null -> waiting += d
                error != null -> refused += d to error
                verdict == Offer.UNAVAILABLE -> unavailable += d
                verdict == Offer.PLAYABLE && counted -> unlikes += d
                else -> { unlikes += d; unconfirmed++ }
            }
        }
        if (unreadable.isNotEmpty()) env.log("engine", "${job.name}: ${unreadable.size} liked ${tracksWord(unreadable.size)} ${src.displayName} lists but cannot read, not unliked on ${dst.displayName}: ${named(unreadable)}")
        if (unavailable.isNotEmpty()) {
            store.putKeptOnRemoval(dst.id, listedId, unavailable.map { it.id })
            env.log("engine", "${job.name}: ${unavailable.size} liked ${tracksWord(unavailable.size)} no longer available on ${src.displayName} (gone from its list, not unliked), kept on ${dst.displayName}: ${named(unavailable)}")
        }
        if (refused.isNotEmpty()) env.log("engine", "${job.name}: ${refused.size} ${tracksWord(refused.size)} gone from ${src.displayName}'s Liked songs could not be looked up, " +
            "not unliked on ${dst.displayName} before the next run: " + refused.take(10).joinToString("; ") { (t, why) -> "$t ($why)" } + if (refused.size > 10) "; …" else "")
        if (waiting.isNotEmpty()) env.log("engine", "${job.name}: ${waiting.size} ${tracksWord(waiting.size)} gone from ${src.displayName}'s Liked songs not checked yet " +
            "(${failed?.let { "the lookup failed: $it" } ?: "more than $goneLookupsPerRun lookups in a run"}), not unliked on ${dst.displayName} before the next run: ${named(waiting)}")
        if (lookups > 0 && !noLookup) env.log("engine", "${job.name}: $lookups ${if (lookups == 1) "song" else "songs"} gone from ${src.displayName}'s Liked songs looked up: " +
            "${unlikes.size - unconfirmed} unliked, ${unavailable.size} no longer available, ${waiting.size + refused.size} waiting" + if (unconfirmed > 0) ", $unconfirmed not confirmed" else "")
        return Triple(unlikes, unconfirmed, unavailable)
    }

    /**
     * A failed lookup after which the next ones would fail as well: the network, the session (401), a
     * limit (429), the service itself (5xx), or a service not to be asked again in this run. Any other
     * failure is about that song alone.
     */
    private fun endsLookups(e: Exception): Boolean {
        val code = (e as? ProviderException)?.code ?: 0
        return code == 401 || code == 429 || code >= 500 || e.cause is com.xlollx.songport.model.NoRetry ||
            NetError.isNetwork(e) || isTransientNetwork(e.message)
    }

    /**
     * Source and target are the same connector (the same account): a source track's id is valid on
     * the target as it is, so it is neither searched nor matched by name. Files are left out: a file
     * playlist's ids are its own lines, not a catalogue's.
     */
    private fun sameAccount(job: SyncJob, src: MusicProvider, dst: MusicProvider): Boolean =
        (src.id == dst.id || sameCatalogue(src, dst) || spotifyChartIntoSpotify(job, src, dst)) && dst.serviceId != LocalFilesProvider.serviceId &&
            // Liked songs into saved albums asks for albums, not the same ids.
            MusicProvider.libraryKind(job.source.playlistId) == MusicProvider.libraryKind(job.target.playlistId)

    /**
     * Two accounts of one service whose ids are the service's own, the same for every account (a
     * Spotify track id, a YouTube video id): from one account to the other a track is its own match,
     * as on one account. Not a server of one's own (two Jellyfin servers number their tracks each
     * their own way), nor Apple Music, whose library ids belong to the account.
     */
    private fun sameCatalogue(src: MusicProvider, dst: MusicProvider): Boolean =
        src.serviceId == dst.serviceId && src.serviceId in GLOBAL_IDS

    /** A Spotify chart carries Spotify's own track ids (trackUri): into a Spotify account each is its own match. */
    private fun spotifyChartIntoSpotify(job: SyncJob, src: MusicProvider, dst: MusicProvider): Boolean =
        src.serviceId == com.xlollx.songport.providers.ChartsProvider.SERVICE &&
            job.source.playlistId?.let { com.xlollx.songport.providers.SpotifyCharts.isChart(it) } == true &&
            dst.serviceId in setOf("spotify", "spotify_bridge")

    /**
     * What a song of a playlist by rules, or of a chat, is on [dst], known without a search: itself, when
     * it comes from the same catalogue (or its link was written in the chat), or what another sync from its
     * own service matched it to. Null: to be searched.
     */
    private fun knownMatch(src: MusicProvider, s: Track, dst: MusicProvider, dstKey: String, kind: String?): String? {
        if (!src.worksOutItsList) return null
        val (service, id) = com.xlollx.songport.providers.RulesProvider.origin(s.id) ?: return null
        val own = Providers.byId(service)
        val same = kind == null && dst.serviceId != LocalFilesProvider.serviceId && (service == dst.id || (own != null && sameCatalogue(own, dst)) ||
            (src === com.xlollx.songport.providers.ChatProvider && TrackLinks.matches(service, dst.serviceId)))
        return if (same) id else store.cachedMatch(service, id, dstKey)
    }

    /** [knownMatch] of each of [tracks], saved as this source's own matches; the user's own choices stay theirs. */
    private fun knownMatches(src: MusicProvider, tracks: List<Track>, dst: MusicProvider, dstKey: String, kind: String?) {
        if (!src.worksOutItsList) return
        val known = tracks.filter { store.cachedMatch(src.id, it.id, dstKey) == null }.mapNotNull { s -> knownMatch(src, s, dst, dstKey, kind)?.let { s to it } }
        val (chosen, found) = known.partition { (s, _) -> com.xlollx.songport.providers.RulesProvider.origin(s.id)!!.let { (p, id) -> store.hasDecision(p, id, dstKey) } }
        store.putMatches(chosen.associate { (s, id) -> FileStore.cacheKey(src.id, s.id, dstKey) to id })
        store.putMatches(found.associate { (s, id) -> FileStore.cacheKey(src.id, s.id, dstKey) to id }, auto = true)
    }

    private val GLOBAL_IDS = setOf("spotify", "spotify_bridge", "ytm", "youtube", "deezer", "deezer_bridge", "tidal", "qobuz_web")

    private fun providers(job: SyncJob): Pair<MusicProvider, MusicProvider> {
        val src = Providers.byId(job.source.provider) ?: throw ProviderException("Unknown service: ${job.source.provider}")
        val dst = Providers.byId(job.target.provider) ?: throw ProviderException("Unknown service: ${job.target.provider}")
        return src to dst
    }

    /** Calcola cosa farebbe la sync senza modificare nulla (a parte creare la destinazione se manca). */
    /**
     * [interactive]: the plan is for the preview, where the user sees every removal before applying it.
     * Any other run (scheduled or started with a tap) holds back removals that would take a large
     * part of the target: a source the service listed only partly looks exactly like a source that
     * lost most of its tracks, and only a person can tell the two apart. The person says so in the
     * preview ([FileStore.confirmRemovals]): the next run started by hand then removes them, provided
     * it removes nothing the user did not see. A scheduled run ([unattended]) never does.
     */
    /**
     * A source that renames itself (a Spotify daylist gets a new title every few hours, issue #32):
     * the target takes the new name when it still carries the source's old one, i.e. the user has
     * not given it a name of their own; so does the sync, when it is named after the source. A
     * target renamed by the user keeps its name. A new cover is copied too, where the target takes
     * covers ([MusicProvider.canSetCover]); a sync made before covers were followed only notes the current one, so a
     * cover the user chose is not replaced until the source changes its own. Never fails the run.
     */
    private val SYSTEMIC_ADD_FAILURES = 5
    /** Refusals in a row, one by one, once some tracks went in, that stop adding until the next run. */
    private val SYSTEMIC_REFUSALS_AFTER_ADDS = 20
    private val SELF_NAMING_WINDOW_MS = 3L * 24 * 3600 * 1000

    private suspend fun followSource(job: SyncJob, src: MusicProvider, srcId: String, dst: MusicProvider, targetId: String) {
        if (MusicProvider.isLibrary(srcId) || MusicProvider.isLibrary(targetId)) return
        val info = runCatching { src.playlistInfo(env, srcId) }.getOrNull() ?: return
        val latest = store.job(job.id) ?: job
        // What this step learns, written at its end on the job as it is stored then ([changeJob]): the
        // calls below take their time, and an edit saved meanwhile stays (a sync renamed by hand keeps
        // that name; one given another source or target takes nothing learnt about these two).
        val learnt = ArrayList<(SyncJob) -> SyncJob>()
        val old = latest.source.playlistName.trim()
        val now = info.name.trim().takeIf { it.isNotEmpty() && it != srcId }
        if (old.isNotEmpty() && now != null && now != old) {
            val at = System.currentTimeMillis()
            // Renamed again within days: a playlist that names itself, whose titles would rename the
            // sync several times a day. The sync keeps the name it has; the target still follows.
            val selfNaming = latest.sourceRenamedAt?.let { at - it < SELF_NAMING_WINDOW_MS } == true
            val takesName = latest.name.trim() == old && !selfNaming
            learnt += { it.copy(source = it.source.copy(playlistName = now), sourceRenamedAt = at) }
            if (takesName) learnt += { if (it.name.trim() == old) it.copy(name = now) else it }
            env.log("engine", "${job.name}: the source playlist is now called \"$now\"" +
                when { takesName -> ", the sync takes its name"; selfNaming -> ", it renames itself often: the sync keeps its name"; else -> "" })
            var followed = false
            if (dst.canRenamePlaylists && !dst.isLikes(targetId)) {
                val current = runCatching { dst.playlistInfo(env, targetId).name.trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() && it != targetId } ?: latest.target.playlistName.trim()
                if (current == old) {
                    runCatching { dst.renamePlaylist(env, targetId, now) }
                        .onSuccess { followed = true; learnt += { it.copy(target = it.target.copy(playlistName = now)) }; env.log("engine", "${job.name}: the source is now \"$now\", the target follows") }
                        .onFailure { env.log("engine", "${job.name}: target not renamed: ${it.message?.take(120)}") }
                }
            }
            renamedForPartner(latest, targetId, old, now, followed, if (takesName) now else null)
        }
        val cover = info.imageUrl?.takeIf { it.isNotBlank() }
        if (cover != null && cover != latest.sourceCover) {
            if (latest.sourceCover == null || !latest.copyCover || !com.xlollx.songport.Features.coversOn(dst)) learnt += { it.copy(sourceCover = cover) }
            else runCatching { Covers.fetchJpeg(env, cover)?.let { dst.setPlaylistCover(env, targetId, it) } ?: error("no image") }
                .onSuccess { learnt += { it.copy(sourceCover = cover) }; env.log("engine", "${job.name}: new cover copied") }
                .onFailure { env.log("engine", "${job.name}: cover not copied: ${it.message?.take(120)}") }
        }
        if (learnt.isNotEmpty()) changeJob(latest) { j ->
            if (j.source.playlistId != latest.source.playlistId || j.target.playlistId != latest.target.playlistId) j
            else learnt.fold(j) { made, step -> step(made) }
        }
    }

    /**
     * The other half of a two-way pair, after [job]'s source was renamed from [old] to [now]: that half
     * writes to this source and reads this target ([followed]: renamed to [now] too). Its stored names
     * are brought up to date at once, so its next run sees nothing renamed: it neither renames anything
     * back nor counts the change as its source renaming itself. Its name follows where it carried the
     * old one; the twin named after this sync ("Name ↔") follows [syncName], this sync's new name.
     * Only the half that is this sync's exact reverse; nothing else is touched.
     */
    private fun renamedForPartner(job: SyncJob, targetId: String, old: String, now: String, followed: Boolean, syncName: String?) {
        val p = job.linkedJobId?.let { store.job(it) } ?: return
        if (p.source.provider != job.target.provider || p.source.playlistId != targetId ||
            p.target.provider != job.source.provider || p.target.playlistId != job.source.playlistId) return
        var q = p.copy(target = p.target.copy(playlistName = now))
        if (followed && p.source.playlistName.trim() == old) q = q.copy(source = q.source.copy(playlistName = now))
        when {
            followed && p.name.trim() == old -> q = q.copy(name = now)
            syncName != null && p.twin && p.name == "${job.name} ↔" -> q = q.copy(name = "$syncName ↔")
        }
        if (q != p) store.upsertJob(q)
    }

    /** [onWait]: the sync whose read this one waits behind, on a connector that reads one playlist at a time; null once it is this one's turn. */
    suspend fun plan(
        job: SyncJob, onProgress: (Progress) -> Unit = {}, createTarget: Boolean = true, unattended: Boolean = false, interactive: Boolean = false,
        onWait: (ServiceReads.Reader?) -> Unit = {},
    ): SyncPlan {
        // What this run finds, on the disk song by song, for a process that is ended half way ([com.xlollx.songport.data.SearchTrail]).
        val trail = com.xlollx.songport.data.SearchTrail(store)
        // The whole store is written at the end of it: away from the screen's own thread, and also when the person leaves.
        suspend fun end(last: com.xlollx.songport.data.SearchTrail.() -> Unit) { if (trail.used) withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) { trail.last() } }
        val plan = try {
            planned(job, trail, onProgress, createTarget, unattended, interactive, onWait)
        } catch (e: Throwable) {
            end { settle() }
            throw e
        }
        end { done() }
        return plan
    }

    /** [plan] itself; what it finds goes into [trail] as it is found, and into the store before it answers. */
    private suspend fun planned(
        job: SyncJob, trail: com.xlollx.songport.data.SearchTrail, onProgress: (Progress) -> Unit, createTarget: Boolean, unattended: Boolean, interactive: Boolean,
        onWait: (ServiceReads.Reader?) -> Unit,
    ): SyncPlan {
        val (src, dst) = providers(job)
        val srcPlaylistId = job.source.playlistId ?: throw ProviderException("No source playlist selected")
        // The preview of the playlist a multi sync only copies from: nothing would change there.
        if (com.xlollx.songport.shared.Nway.onlyRead(env, job)) return SyncPlan(job.target.playlistId.orEmpty(), 0, 0, emptyList(), emptyList(), emptyList(), 0, emptyList(), emptyList(), emptyMap(), false)
        // L'origine puo' essere una playlist pubblica leggibile senza login (catalogo Apple Music).
        if (!src.canRead(env, srcPlaylistId)) throw ProviderException(str("error_not_connected", src.displayName))
        if (!dst.isConnected(env)) throw ProviderException(str("error_not_connected", dst.displayName))

        // Source and target on the same account are fine (Discover Weekly kept in a playlist of the same
        // Spotify), as long as they are two playlists: one playlist synced onto itself has nothing to do.
        if (src.id == dst.id && job.target.playlistId == srcPlaylistId) throw ProviderException(str("error_same_playlist"))
        // A playlist by rules that reads the very playlist it would write: what it gives changes with every run.
        if (src.worksOutItsList) com.xlollx.songport.providers.RulesProvider.circle(env, job)?.let { throw ProviderException(it) }
        val notes = ArrayList<String>()

        onProgress(Progress(Progress.Step.FETCH_SOURCE))
        // A playlist deleted on the service (or unfollowed on Spotify, whose API keeps answering for
        // it) must stop the sync with its name, not feed a ghost. One list call per side, per run.
        val srcCount = checkStillThere(src, srcPlaylistId, job.source.playlistName, isSource = true)
        val dstCount = job.target.playlistId?.let { checkStillThere(dst, it, job.target.playlistName, isSource = false) } ?: -1
        // The user's own files in the playlist (Spotify's local files) are songs to look for on another
        // service. Never into the same one: it takes none, and its catalogue's song is not the user's file.
        // Only in a sync told to: left out, the listing and its counts are what they always were.
        val couldTake = FileStore.service(src.id) != FileStore.service(dst.id) && MusicProvider.libraryKind(job.target.playlistId) == null
        val takesFiles = couldTake && OwnFiles.on(store, job)
        fun withFiles(listed: List<Track>) = if (takesFiles) OwnFiles.among(listed, src.ownFiles(srcPlaylistId)) else listed
        // Half of a pair that follows removals, a multi sync's too: what is not listed may be taken for removed, and what is new there goes to the others only once
        // it is listed. Where the count and the listing do not agree, whatever kept the older of the two, that side is read once more.
        val follows = !job.archive && job.twoWayRemovals && (job.linkedJobId?.let { store.job(it) }?.twoWayRemovals == true || com.xlollx.songport.shared.Nway.keepsMine(env, job))
        val read = readSource(job, src, srcPlaylistId, srcCount, follows, interactive, onWait, onProgress)
        val srcDeclared = read.declared
        // As the source gave it to this run: what the rules behind it could not say goes with it.
        val given = withFiles(read.tracks)
        // What the service counts and does not list, and whether that is to be trusted yet ([ListingGap]).
        // A sync that already ran without it (2.4.6) goes on as it did, once; one opened by its link was never held to a count.
        val srcSide = FileStore.sideKey(src.id, srcPlaylistId)
        val linked = srcSide in byLink
        val gapKnown = store.listingGap(job.id)
        val gapBefore = gapKnown?.takeIf { it.side == srcSide }
        fun gapLasts(gap: Int) = gap <= 0 || (gapBefore?.lasts(gap) ?: (gapKnown == null && !linked && job.lastRunEpoch > 0))
        val whole = if (job.mirrorRemovals && !job.archive) sourceWhole(job, src, srcPlaylistId, read, given, linked, ::gapLasts, ::withFiles, interactive, onWait, onProgress) else SourceWhole(given, srcDeclared)
        val allSource = whole.tracks
        val srcCounted = whole.counted
        val sourceShortOf = whole.shortOf
        fun listedNow() = listedOf(srcPlaylistId, allSource)
        notes += src.readNotes(env, given)
        // How the playlist is now, for the time machine: a listing known to be short is not.
        if (!interactive && sourceShortOf == 0 && src.leftOut(srcPlaylistId) == 0 && !answeredShort(srcDeclared - src.unlisted(srcPlaylistId), allSource.count { !OwnFiles.isOwn(it.id) })) {
            PlaylistHistory.record(env, src, srcPlaylistId, job.source.playlistName, allSource, own = ownLists[FileStore.sideKey(src.id, srcPlaylistId)],
                unread = srcDeclared - src.unlisted(srcPlaylistId) - allSource.count { !OwnFiles.isOwn(it.id) })
        }
        // What such a source lists and could not say (a song that came as a code alone): told in any sync, not only where it holds a removal back.
        if (src.removalsAsk) src.leftOut(srcPlaylistId).let { if (it > 0) notes += str("diy_note_left_out", it, src.label(env)) }
        // A list that came in part is never passed off as the whole one: how many of how many, and that the others are looked for again.
        if (src.givesInParts) src.leftOut(srcPlaylistId).let { if (it > 0) notes += str("note_source_in_part", src.displayName, listedNow(), listedNow() + it) }
        var gap = if (srcCounted < 0) -1 else (srcCounted - listedNow()).coerceAtLeast(0)
        // Ignored in this sync, or declared absent from this destination service by any sync.
        val ignoredIds = job.ignoredSourceIds.toHashSet()
        // Verso "album salvati" o "artisti seguiti" (anche da un file) si cercano album o artisti, non brani.
        val kind = MusicProvider.libraryKind(job.target.playlistId)
        // Matches, misses and ignored rows are kept per target kind: a song for a playlist, an album for the saved albums.
        val dstKey = side(dst.id, job)
        val srcTracks = allSource.filter { it.id !in ignoredIds && !store.isIgnored(src.id, it.id, dstKey) }
            .map { if (kind != null && it.kind.isEmpty()) it.copy(kind = kind) else it }
        val ignored = allSource.size - srcTracks.size
        // Into a member of a multi sync: what the user chose before for the same songs of the group's other playlists.
        val ignoredElsewhere = com.xlollx.songport.shared.HubChoices.take(env, job, srcTracks, dstKey)
        knownMatches(src, srcTracks, dst, dstKey, kind)
        val parts = PartsPlan.of(env, job, src.id, dst.id, dstKey, srcTracks, allSource.mapTo(HashSet()) { it.id }, lostOn(src))
        // Settings › Blocklist: never added here, whatever the source holds (one already on the target stays).
        val block = Blocklist.checker(store.data.settings, job)
        versionLooked -= dst.id; versionMarked -= dst.id

        var targetId = job.target.playlistId
        var targetCreated = false
        if (targetId == null) {
            if (!createTarget) {
                // Anteprima senza destinazione: tutto cio' che si abbina verrebbe aggiunto.
                parts.heal(emptyMap(), job.policy.on(dst))
                return previewWithoutTarget(job, src, dst, srcTracks, ignored, notes, onProgress, block, trail, parts)
            }
            targetId = makeTarget(job, src, srcPlaylistId, dst, onProgress)
            targetCreated = true
        }

        if (!targetCreated && createTarget && !interactive) followSource(job, src, srcPlaylistId, dst, targetId)

        if (dst.serviceId == LocalFilesProvider.serviceId) notes += str("note_file_target")
        // Fewer songs than the person sees liked there: said, or it looks like a fault.
        src.notSongs(env, srcPlaylistId).let { if (it > 0) notes += str("note_likes_not_songs", it) }
        // The files are there and this sync leaves them out: said once, with where to ask for them.
        val filesLeft = if (takesFiles || !couldTake || job.oneOff || job.id in store.data.ownFilesTold || !OwnFiles.offered(src.id, dst.id, job.linkedJobId != null)) 0 else src.ownFiles(srcPlaylistId).size
        if (filesLeft > 0) {
            notes += str("note_own_files_off", filesLeft, src.displayName, dst.displayName)
            if (!interactive) store.update { it.copy(ownFilesTold = it.ownFilesTold + job.id) }
        }

        onProgress(Progress(Progress.Step.FETCH_TARGET))
        // A playlist created a moment ago is empty: skip the fetch (saves quota, and YouTube's Data API
        // may not even know the playlist yet).
        val check = TargetCheck()
        val target = readTargetWhole(job, dst, targetId, dstCount, targetCreated, follows, unattended, interactive, notes, check, onWait, onProgress) { lacking(src, dst, dstKey, targetId, srcTracks, job.policy.on(dst), it) }
        val dstTracks = target.tracks
        val dstDeclared = target.declared
        val there = target.songs
        if (!targetCreated) keepEntries(dst, targetId, dstTracks)
        if (!targetCreated && !interactive && dst.leftOut(targetId) == 0 && !answeredShort(dstDeclared - dst.unlisted(targetId), dstTracks.size)) {
            PlaylistHistory.record(env, dst, targetId, job.target.playlistName, dstTracks, own = ownLists[FileStore.sideKey(dst.id, targetId)], unread = dstDeclared - dst.unlisted(targetId) - dstTracks.size)
        }
        val targetReadAt = if (targetCreated) 0L else System.currentTimeMillis()
        // Not where the server counts the entries it no longer lists (#95): those are repaired, not a page left out.
        val shrunkFrom = if (interactive && !targetCreated && !(dst.losesIds && dstDeclared > dstTracks.size)) shrunkFrom(job, targetId, dstTracks.size) else 0
        val targetEmptied = shrunkFrom > 0 && check.libraryChanged
        val dstById = dstTracks.associateBy { it.id }
        val standing = StandingPairs(store, job, src.id, dst.id, Matcher.TrackIndex(dstTracks), job.policy.on(dst)) { s, d -> ruleChanges.held(job.name, s, d, job.policy.on(dst)) }
        // The user's own files on the target (Spotify): there, never written, never taken off.
        val dstFiles = if (targetCreated || !couldTake) emptyList() else dst.ownFiles(targetId).map { it.track }
        val dstFileIds = dstFiles.mapTo(HashSet()) { it.id }
        val srcFileIds = if (couldTake) src.ownFiles(srcPlaylistId).mapTo(HashSet()) { it.track.id } else emptySet()
        // "Only clean" / "Only explicit" decides what is added, not what counts as already there:
        // a song on the target in the other version is present, as before (nothing is removed for it).
        val matchPolicy = job.policy.on(dst).copy(explicitOnly = false)
        parts.heal(dstById, matchPolicy)

        // Half of a two-way pair that follows removals (the option is on both halves): the pair's
        // common state tells a track removed on one side from one added on the other.
        // So does a follower of an N-way group that keeps its additions, with no other half: its
        // state is what the group gave it, the only tracks a removal in the group takes from it.
        val pairOn = !targetCreated && follows
        val pair = (if (pairOn) store.pairState(job) else null)?.takeIf { st ->
            // A side that lists tracks, none of them known to the state: the service gave them new
            // ids (a personal server's library scanned again). The state says nothing any more and
            // this run notes a new one, as a first run does.
            val known = st.pairs.flatMapTo(HashSet()) { listOf(it.first, it.second) }
            val renumbered = listOf(allSource, if (takesFiles) dstTracks + dstFiles else dstTracks).any { side -> side.isNotEmpty() && side.none { it.id in known } }
            if (renumbered && st.links.isNotEmpty()) env.log("engine", "${job.name}: one side lists none of the tracks of the last two-way state: starting from a new one")
            !renumbered || st.links.isEmpty()
        }
        // Missing from a playlist this app left short while it wrote it again: nobody removed them.
        val srcNever = src.neverWritten(env, srcPlaylistId)
        val dstNever = if (targetCreated) emptySet() else dst.neverWritten(env, targetId)
        // The state's links as this half reads them: the source's id on the left, the target's on the right.
        // One with a song never written back is over: what the other side holds is added again.
        val links: List<Pair<String, String>> = when {
            pair == null -> emptyList()
            pair.a == FileStore.sideKey(job.source.provider, srcPlaylistId) -> pair.pairs
            else -> pair.pairs.map { (a, b) -> b to a }
        }.filter { (s, d) -> s !in srcNever && d !in dstNever }
        val linkedFromSrc = links.groupBy({ it.first }, { it.second })
        val linkedFromDst = links.groupBy({ it.second }, { it.first })
        val allSourceIds = allSource.mapTo(HashSet()) { it.id }
        // Added after the state was written, the service says: new there, whatever the state holds.
        fun addedSince(t: Track) = pair != null && pair.at > 0 && t.addedAt > pair.at
        // A main member of a multi sync whose service never removes: what only it holds may be what was
        // removed elsewhere, and is not passed on when it starts anew ([NwayRestart]). Its songs, by id.
        val toHub = job.target.provider == com.xlollx.songport.shared.SharedProvider.ID
        val member = if (toHub) src to srcPlaylistId else dst to targetId
        val hold = if (!pairOn) null else com.xlollx.songport.shared.NwayRestart.of(env, job, pair, if (FileStore.sideKey(member.first.id, member.second) in notMine) false else null)
        val held = LinkedHashMap<String, Named>()
        fun holds(t: Track) = hold != null && !addedSince(t) && hold.keeps(t, matchPolicy)
        // One its service was asked to remove and kept ([FileStore.putKeptOnRemoval]) was removed elsewhere: starting anew, it goes back to waiting as it did.
        val stayed = LinkedHashMap<String, String>()
        val anew = pairOn && pair == null && com.xlollx.songport.shared.NwayRestart.amongOthers(env, job)
        fun stayed(t: Track) = anew && store.isKeptOnRemoval(member.first.id, member.second, t.id)
        // What Trackhop put on one of the two sides and no listing has shown yet ([com.xlollx.songport.data.PairState.unseen]):
        // not there now is no removal. A state of before 2.5.0 does not say: then what the last run wrote there.
        fun unseen(side: PlaylistRef, id: String, writes: LastWrites?, listed: (String) -> Boolean): Set<String> = when {
            pair == null || side.provider == com.xlollx.songport.shared.SharedProvider.ID -> emptySet()
            else -> (pair.unseen[FileStore.sideKey(side.provider, id)] ?: writes?.takeIf { it.targetId == id }?.added.orEmpty()).filterNotTo(HashSet(), listed)
        }
        val counts = if (!pairOn) PairCounts(gap = gap) else pairCounts(
            job, src, dst, srcPlaylistId, targetId, toHub, linked, hold == null, srcDeclared, listedNow(), dstDeclared, dstTracks.size, if (takesFiles) dstFiles.size else 0, gap,
        )
        gap = counts.gap
        val bySong = counts.bySong
        val listedShort = counts.short
        val srcSkipped = counts.srcLikes?.skipped?.mapNotNullTo(HashSet()) { it.id.takeIf(String::isNotBlank) }.orEmpty()
        val dstSkipped = counts.dstLikes?.skipped?.mapNotNullTo(HashSet()) { it.id.takeIf(String::isNotBlank) }.orEmpty()
        val srcUnseen = unseen(job.source, srcPlaylistId, job.linkedJobId?.let { store.lastWrites(it) }) { it in allSourceIds || it in srcFileIds || it in srcSkipped }
        val dstUnseen = unseen(job.target, targetId, store.lastWrites(job.id)) { it in dstById || it in dstFileIds || it in dstSkipped }
        // The songs of the pair that the member's playlist hides, with those that may be.
        val hiddenBefore = pair?.hidden ?: HiddenSongs()
        val nowhere = if (bySong) member.first.stillCounted(member.second) else emptyList()
        val hidden = if (!pairOn) hiddenBefore else {
            // The user's own files of the pair that are there, too: also when this run does not take them, they have not left the playlist.
            val listed = if (toHub) allSourceIds + srcFileIds.filter { it in linkedFromSrc }
                else dstById.keys + if (takesFiles) dstFileIds else dstFileIds.filter { it in linkedFromDst }
            hiddenNow(hiddenBefore, links.map { (s, d) -> if (toHub) s to d else d to s }, listed, if (toHub) srcUnseen else dstUnseen, bySong, counts.memberGap, nowhere)
        }
        val presentLinks = HashMap<String, String>()
        val addingLinks = HashMap<String, String>()
        // In the state and no longer on the target: removed there. Not added again; the other half
        // of the pair takes them off this side.
        val awaitingRemoval = ArrayList<Track>()
        // Source tracks the blocklist keeps off the target: found so in the source, or once matched (the target's names).
        val blockedSource = LinkedHashSet<String>()
        val blockedFound = LinkedHashSet<String>()
        // Source tracks whose song the person took out of the target as it did not play: back there only by a yes of theirs (see PlaysAgain).
        val takenOut = PlaysAgain.takenOut(env, dst.id, targetId)
        val leftOut = LinkedHashMap<String, String>()
        // Not on the target and ignored for its service before the target joined the multi sync: neither searched nor asked about.
        val keptOut = HashSet<String>()
        // "Only clean" / "Only explicit": source tracks the target has only in the other version.
        val noVersion = LinkedHashMap<String, Track>()

        val matchedDstIds = HashSet<String>()
        val newCache = HashMap<String, String>()
        val toSearch = ArrayList<Track>()
        // The same song twice in the source (common in long playlists) is searched once, and is one
        // entry of what was not found: the review lists each song once (issue #24).
        val queued = HashSet<String>()
        // A match the preview is unsure about is not remembered: the run searches it again and puts
        // it in its own review, unless the user settled it in the preview (which remembers it).
        val unsure = HashSet<String>()
        /** The match under [key] is asked about: a process ended before the person sees the question searches it again, and asks. */
        fun doubt(key: String) { if (interactive) unsure += key; trail.dropped(key) }

        // A track the service said it holds although its listing leaves it out (Amazon Music's
        // DUPLICATE_TRACK): present, so it is not added, and so not counted as added, on every run.
        val listedId: String = targetId
        if (!interactive && !targetCreated) store.shownListed(dst.id, listedId, dstById.keys)
        fun unlistedPresent(trackId: String) = !targetCreated && trackId !in dstNever && store.isPresentUnlisted(dst.id, listedId, trackId)
        // What this sync wrote on this target in its last run: an id it added then that the listing
        // still leaves out is on the target but not shown (YouTube's Liked music leaves out a liked
        // video); one it removed then that is listed again is one the service does not let go.
        val last = if (targetCreated) null else store.lastWrites(job.id)?.takeIf { it.targetId == listedId }
        val unlistedAfterAdd = LinkedHashMap<String, Track>()
        // Those the target is known to hold and does not list: not added again for now ([TargetSongs]).
        val addsWaiting = LinkedHashMap<String, Track>()

        val direct = sameAccount(job, src, dst)
        // Matches remembered from before the rules knew a concert ("SING" found as "SING (iTunes
        // Festival '11)"): asked about in the review, where Change swaps it and OK keeps it for good.
        // Nothing leaves the target by itself.
        val liveSuspects = ArrayList<MatchReview>()
        // Matches the engine found under an older matching that the current one still finds good: noted under it.
        val checked = LinkedHashMap<String, String>()
        val uncertain = ArrayList<MatchReview>()
        // #94: the source track that holds each target song. Two different songs of the source never
        // share one (YouTube Music has a song as several videos, and both may find the same one): the
        // better match keeps it, a choice of the user always; the other takes the next best song
        // nobody holds, or goes to the review. The same song twice in the source shares it, as ever.
        val holders = HashMap<String, Track>()
        val contested = ArrayList<Pair<Track, Track>>()
        fun sameSong(a: Track, b: Track) = a.id == b.id || (a.isrcNorm != null && a.isrcNorm == b.isrcNorm && Matcher.idTrusted(a, b)) || Wanted.titleKey(a) == Wanted.titleKey(b)
        // Source tracks matched to the song the target already holds for them, where the search was
        // unsure or found nothing (see relinkFor), each with that song; and the review's choices made
        // for an old id that follow the song to its new one (see decidedRelink), by cache key.
        val relinked = ArrayList<Pair<Track, Track>>()
        val carried = LinkedHashMap<String, ReviewDecision>()
        fun chosen(t: Track) = store.hasDecision(src.id, t.id, dstKey) || FileStore.cacheKey(src.id, t.id, dstKey) in carried
        /** What [t] was given so far, taken back: another source track holds its song now. */
        fun release(t: Track) {
            val key = FileStore.cacheKey(src.id, t.id, dstKey)
            newCache.remove(key); unsure.remove(key); checked.remove(key); trail.dropped(key)
            presentLinks.remove(t.id); addingLinks.remove(t.id)
            liveSuspects.removeAll { it.source.id == t.id }; uncertain.removeAll { it.source.id == t.id }
            relinked.removeAll { it.first.id == t.id }
        }
        /** [s] takes the target's [song]; false when another song of the source keeps it ([s] is then [contested]). */
        fun claim(s: Track, song: Track): Boolean {
            val holder = holders[song.id]
            if (holder == null || direct || parts.shares(song.id) || sameSong(holder, s)) { holders.putIfAbsent(song.id, s); return true }
            val mine = chosen(s); val theirs = chosen(holder)
            if (mine && theirs) return true
            // One of the user's own files never takes a song from a track of the catalogue.
            val fileLoses = OwnFiles.isOwn(s.id) && !OwnFiles.isOwn(holder.id)
            val fileYields = OwnFiles.isOwn(holder.id) && !OwnFiles.isOwn(s.id)
            if (!mine && (theirs || fileLoses || !fileYields && Matcher.score(holder, song, matchPolicy) >= Matcher.score(s, song, matchPolicy))) { contested += s to song; return false }
            release(holder)
            contested += holder to song
            holders[song.id] = s
            return true
        }
        // A source track back under another id (a re-release, an id its service or a multi sync's list
        // changed: the owner's log, 12/12) finds no saved match. Its song, still on the target, was then
        // asked about again, or not found and taken off by Mirror. The target entries matched before
        // to source tracks no longer listed tell where it is; all of it read only when a track needs it.
        // The saved matches are those of every sync between the two services: a song another playlist
        // matched counts as well. That only widens what may be kept or asked about, never what is removed.
        val formerSources: Map<String, Set<String>> by lazy {
            val out = HashMap<String, MutableSet<String>>()
            // The keys as [FileStore.cacheKey] writes them, and as they were before they were per family.
            val shapes = listOf(FileStore.family(src.id) + ":" to ">" + FileStore.family(dstKey), src.id + ":" to ">" + dstKey)
            for ((k, v) in store.data.matchCache) {
                if (v !in dstById) continue
                val (p, x) = shapes.firstOrNull { (p, x) -> k.length > p.length + x.length && k.startsWith(p) && k.endsWith(x) } ?: continue
                out.getOrPut(v) { HashSet() } += k.substring(p.length, k.length - x.length)
            }
            for ((d, ids) in linkedFromDst) if (d in dstById) out.getOrPut(d) { HashSet() } += ids
            out
        }
        /** [d] was matched before (here, by the way back, or a pair's link), and to none of the tracks the source lists now. */
        fun gone(d: Track): Boolean {
            val before = formerSources[d.id].orEmpty() + listOfNotNull(store.cachedMatch(dst.id, d.id, FileStore.matchTarget(src.id, srcPlaylistId)))
            return before.isNotEmpty() && before.none { it in allSourceIds }
        }
        /** Target entries the user chose in the review for a source track no longer listed, each with that choice. */
        val decidedGone: List<Pair<Track, ReviewDecision>> by lazy {
            formerSources.mapNotNull { (id, before) ->
                val d = dstById[id]?.takeIf { it.title.isNotBlank() && it.kind.isEmpty() && gone(it) } ?: return@mapNotNull null
                before.firstNotNullOfOrNull { o ->
                    store.data.reviewDecisions[FileStore.cacheKey(src.id, o, dstKey)]?.takeIf { it.kind != DecisionKind.IGNORE && it.track == d.id && it.source != null }
                }?.let { d to it }
            }
        }
        /**
         * The song the user chose in the review for a source track that is now [s] under another id (the
         * choice was made for the very same artist, title and version): that song, with the choice, which
         * is [s]'s from now on. Null for none, or when [s] has a choice of its own.
         */
        fun decidedRelink(s: Track): Track? {
            if (direct || s.kind.isNotEmpty() || s.title.isBlank() || decidedGone.isEmpty() || chosen(s)) return null
            val key = Wanted.titleKey(Track(s.id, s.title, listOf(s.artistLine)))
            val (d, choice) = decidedGone.firstOrNull { (d, c) -> d.id !in matchedDstIds && Wanted.titleKey(c.source!!.track(s.id)) == key } ?: return null
            carried[FileStore.cacheKey(src.id, s.id, dstKey)] = choice.copy(track = d.id, source = Named.of(s), chosen = choice.chosen ?: Named.of(d))
            relinked += s to d
            return d
        }
        /**
         * Until 2.4.5 the accounts of a server of one's own shared their keys (sync/ServerKeys): the song
         * the user chose in the review for [s] on a second server of its kind lies under the first one's.
         * It is taken here when the choice names [s] and this target lists the chosen song under that id
         * by its name: two servers number their songs each their own way, so the id alone says nothing.
         * The choice is this server's from now on. Null for none, and on every other service.
         */
        fun sharedChoice(s: Track, key: String): Track? {
            val old = FileStore.sharedKey(src.id, s.id, dstKey)
            if (old == key || direct) return null
            val choice = store.data.reviewDecisions[old]?.takeIf { it.kind != DecisionKind.IGNORE && it.source != null && it.chosen != null } ?: return null
            val d = choice.track?.let { dstById[it] }?.takeIf { it.id !in matchedDstIds } ?: return null
            fun named(n: Named, t: Track) = Wanted.titleKey(n.track(t.id)) == Wanted.titleKey(Track(t.id, t.title, listOf(t.artistLine)))
            if (!named(choice.source!!, s) || !named(choice.chosen!!, d)) return null
            carried[key] = choice
            return d
        }
        // Each track's names folded once, by the track itself (a source id may be a target id of another service).
        val norms = java.util.IdentityHashMap<Track, Matcher.Norm>()
        val titleWords = java.util.IdentityHashMap<Track, Set<String>>()
        fun normOf(t: Track): Matcher.Norm = norms.getOrPut(t) { Matcher.norm(t) }
        fun words(t: Track): Set<String> = titleWords.getOrPut(t) { normOf(t).title.split(' ').filterTo(HashSet()) { it.length > 1 } }
        val byTitleKey by lazy { dstTracks.filter { it.title.isNotBlank() && it.kind.isEmpty() }.groupBy { Wanted.titleKey(it) } }
        val byIsrc by lazy { dstTracks.filter { it.isrcNorm != null && it.kind.isEmpty() }.groupBy { it.isrcNorm!! } }
        val goneEntries by lazy { formerSources.keys.mapNotNull { dstById[it] }.filter { it.title.isNotBlank() && it.kind.isEmpty() && gone(it) }.associateWith { words(it) } }
        /** The very song: one ISRC (one to trust), or the same artist, title and version, of the same length. */
        fun sameSongAs(s: Track, d: Track) = (s.isrcNorm != null && s.isrcNorm == d.isrcNorm && Matcher.idTrusted(s, d)) ||
            (Wanted.titleKey(s) == Wanted.titleKey(d) && Matcher.closeLength(s.durationMs, d.durationMs))
        /**
         * The target entry that is [s], for a source track the search found only unsure (at [score]) or
         * not at all (null), that no other source track holds: the very same song ([sameSongAs]), or one
         * matched before to a source track no longer listed ([gone]) that [s] matches at least as well as
         * what the search found, and well enough for a match. Null: none, and the search's answer stands.
         */
        fun relinkFor(s: Track, score: Double?): Track? {
            if (direct || s.kind.isNotEmpty() || s.title.isBlank() || dstTracks.isEmpty()) return null
            val mine = words(s)
            val pool = LinkedHashSet<Track>()
            byTitleKey[Wanted.titleKey(s)]?.let { pool += it }
            s.isrcNorm?.let { byIsrc[it] }?.let { pool += it }
            for ((d, w) in goneEntries) if (w.any { it in mine }) pool += d
            val bar = maxOf(job.policy.acceptThreshold, score ?: 0.0)
            var best: Track? = null
            var bestScore = -1.0
            for (d in pool) {
                if (d.id in matchedDstIds) continue
                val sc = Matcher.scoreN(normOf(s), normOf(d), matchPolicy)
                if (sc > bestScore && (sameSongAs(s, d) || (sc >= bar && gone(d)))) { best = d; bestScore = sc }
            }
            return best
        }
        // A song that came from one of the user's own files on the target (a match saved the other way), or
        // in a two-way pair one that a file there is by its names: on the target already, as that file.
        val fileByMatch by lazy {
            val back = FileStore.matchTarget(src.id, srcPlaylistId)
            dstFiles.mapNotNull { f -> store.cachedMatch(dst.id, f.id, back)?.let { it to f } }.toMap()
        }
        val fileIndex by lazy { Matcher.TrackIndex(dstFiles) }
        // Turned off after it was on: the songs the other half took from the files are still theirs.
        val fromFilesThere = job.linkedJobId?.let { OwnFiles.held(store, it) }.orEmpty()
        fun fileFor(s: Track): Track? = if (dstFiles.isEmpty()) null else fileByMatch[s.id] ?: if (job.linkedJobId != null && (takesFiles || s.id in fromFilesThere)) fileIndex.either(s, policy = matchPolicy) else null
        // The songs of the pair that one of its services no longer has ([GoneSongs]), as the runs before found them; each side's own ids.
        val srcSideKey = FileStore.sideKey(job.source.provider, srcPlaylistId)
        val dstSideKey = FileStore.sideKey(job.target.provider, targetId)
        val srcLost = pair?.lost?.get(srcSideKey).orEmpty().filterKeys { it in linkedFromSrc && it !in allSourceIds }.toMutableMap()
        val dstLost = pair?.lost?.get(dstSideKey).orEmpty().filterKeys { it in linkedFromDst && it !in dstById }.toMutableMap()
        /** Noted at once: a run that ends badly must not leave them to be taken for removed when the service has them again. */
        fun noteLost() { if (pair != null && !interactive) store.pairState(job)?.let { store.putPairState(job, it.copy(lost = mapOf(srcSideKey to srcLost.toMap(), dstSideKey to dstLost.toMap()))) } }
        renewParts(parts, dst, targetId, dstTracks, job.policy) { it in dstById || it in dstSkipped || it in dstFileIds }
        // On a personal server they are looked for again, to be back in its playlist once their files are: under the id they had, or a new one (#95).
        val lookAgain = HashSet<String>()
        var goneNow = emptyMap<String, GoneSongs.Word>()
        if (pairOn && !direct && dst.losesIds && listedShort == null) {
            val off = srcTracks.filter { s -> s.id in linkedFromSrc && !addedSince(s) && linkedFromSrc.getValue(s.id).none { it in dstById || it in dstSkipped || it in dstUnseen } }.distinctBy { it.id }
            if (off.isNotEmpty()) {
                val (again, words) = lookedForAgain(job, src, dst, dstKey, off, linkedFromSrc, dstLost)
                lookAgain += again
                goneNow = words
                noteLost()
            }
        }
        // 1) brani gia' presenti nella destinazione
        for (s in srcTracks) {
            val key = FileStore.cacheKey(src.id, s.id, dstKey)
            // A library target's key carries its kind since 2.0. A match under the old key (the bare
            // service) still counts when this target lists that very id: one chosen by hand is not found
            // again by a search, and a mirror would then unsave it. A song id is never in an album listing.
            val cachedId = parts.first(s.id) { it in dstById } ?: store.cachedMatch(src.id, s.id, dstKey)
                ?: (if (dstKey != dst.id) store.cachedMatch(src.id, s.id, dst.id)?.takeIf { it in dstById } else null)
                // The user's own choice for it, when its saved match is gone (the oldest saved matches
                // make room past a bound, the choices are kept apart) and the target still lists it.
                ?: store.data.reviewDecisions[key]?.takeIf { it.kind != DecisionKind.IGNORE }?.track?.takeIf { it in dstById }
            if (cachedId != null && cachedId !in dstById && (unlistedPresent(cachedId) || cachedId in dstSkipped)) {
                matchedDstIds += cachedId
                newCache[key] = cachedId
                presentLinks[s.id] = cachedId
                continue
            }
            // On the same account a source track is already a target track: its own id, if the target has it.
            // The song the user chose for the same names under an old id comes before what the names find alone.
            // Before what they find comes the song of the target that this one is a part of ([PartsPlan]).
            val whole = parts.whole(s.id) { it in dstById }
            val found = cachedId?.let { dstById[it] } ?: if (whole != null) null else (if (direct) dstById[s.id] else null) ?: sharedChoice(s, key) ?: decidedRelink(s) ?: standing.present(s)
            // The other half of the pair matched these two and the target still lists its one: present.
            val linked = whole ?: if (found == null) linkedFromSrc[s.id]?.let { l -> l.firstOrNull { it in dstById } ?: l.firstOrNull { it in dstSkipped || it in dstFileIds } } ?: fileFor(s)?.id else null
            if (found != null && !claim(s, found)) continue
            if (found != null) {
                matchedDstIds += found.id
                newCache[key] = found.id
                presentLinks[s.id] = found.id
                if (cachedId == found.id && !store.hasDecision(src.id, s.id, dstKey)) {
                    // Found by an older matching: the current one checks it. One it no longer finds sure is
                    // asked about in the review, never removed by itself; the user's own choices are never asked.
                    val score = savedDoubt(job, key, s, found, matchPolicy)
                    if (score == null) checked[key] = found.id else if (score >= 0) liveSuspects += MatchReview(s, found, score)
                } else if (cachedId != found.id && !direct && !chosen(s)) standing.question(s, found)?.let {
                    liveSuspects += it
                    if (interactive) unsure += key
                }
            } else if (linked != null) {
                matchedDstIds += linked
                presentLinks[s.id] = linked
            } else if (s.id in linkedFromSrc && s.id !in lookAgain && !addedSince(s)) {
                // Put there by Trackhop and never listed: nobody removed it. Present, as what the target does
                // not show; a month later ([unlistedPresent]) it is tried once more, like any other of those.
                val hidden = linkedFromSrc.getValue(s.id).filter { it in dstUnseen }
                when {
                    hidden.size < linkedFromSrc.getValue(s.id).size -> awaitingRemoval += s
                    hidden.any { last != null && it in last.added } || hidden.any(::unlistedPresent) -> {
                        presentLinks[s.id] = hidden.first()
                        hidden.filterNot(::unlistedPresent).forEach { unlistedAfterAdd[it] = s.copy(id = it) }
                    }
                    queued.add(s.id) -> toSearch += s
                }
            } else if (toHub && stayed(s)) {
                stayed[s.id] = com.xlollx.songport.shared.SharedEvent.keyOf(s)
            } else if (toHub && holds(s)) {
                held[s.id] = Named(s.title, s.artistLine)
            } else if (block.blocks(s)) {
                // On the blocklist and not on the target: not searched, not added.
                blockedSource += s.id
            } else if (s.id in ignoredElsewhere) {
                keptOut += s.id
            } else if (queued.add(s.id)) toSearch += s
        }
        if (awaitingRemoval.isNotEmpty()) {
            // The other half of the pair found these no longer offered on the target's service (see goneLikes): not unlikes.
            val unavailable = if (targetId != MusicProvider.LIKED_ID) emptyList() else awaitingRemoval.filter { store.isKeptOnRemoval(src.id, srcPlaylistId, it.id) }
            val removed = awaitingRemoval.filter { it !in unavailable }
            if (removed.isNotEmpty()) env.log("engine", "${job.name}: ${removed.size} ${tracksWord(removed.size)} removed on ${dst.displayName} since the last run, not added again: ${named(removed)}")
            if (unavailable.isNotEmpty()) env.log("engine", "${job.name}: ${unavailable.size} ${tracksWord(unavailable.size)} no longer available on ${dst.displayName}, kept here and not added again: ${named(unavailable)}")
        }
        store.markChecked(checked)
        val partsWaiting = parts.takeOff(toSearch)

        // #95: a personal server whose library was scanned anew gives its songs new ids. Entries it
        // counts and no longer lists lead to no song (Navidrome keeps them: the playlist shows nothing),
        // and the saved matches about to be added may point to songs it no longer has: checked
        // before use (a few once a day; every one when the target has such entries, or when the server
        // scanned its library since this sync last looked), the lost ones forgotten and searched again
        // in this run, and the target written anew with what it lists.
        val unlisted = if (!targetCreated && dst.losesIds && !MusicProvider.isLibrary(targetId) && dstDeclared > dstTracks.size) dstDeclared - dstTracks.size else 0
        val lostSaved = HashSet<String>()
        // The server's last scan of its library, when read here: searchMissing asks no second time.
        var scanned: Long? = null
        if (!direct && dst.losesIds) scanned = lostSavedMatches(job, src, dst, dstKey, targetId, toSearch, lookAgain, dstLost, goneNow, unlisted, dstTracks, matchPolicy, lostSaved)
        if (lostSaved.isNotEmpty()) notes += str("note_lost_matches", dst.displayName, lostSaved.size)
        var refound = 0

        // The target's version as it was read, where the service has one, asked only when a search
        // (the slow part) follows: adding much later, one light call says whether anyone wrote to
        // the playlist meanwhile (see apply).
        val targetVersion = if (targetCreated || interactive || toSearch.isEmpty()) null else runCatching { dst.playlistVersion(env, targetId) }.getOrNull()

        // 2) ricerca dei mancanti
        val toAdd = LinkedHashMap<String, Track>()
        val unmatched = ArrayList<Track>()
        uncertain.addAll(liveSuspects)
        // A suspect one of this sync's last runs already listed and the user has not settled: listed
        // again, but it is no news (no "to review" message on every run).
        val reviewAsked = if (liveSuspects.isEmpty()) emptySet() else {
            val before = store.data.reports.filter { it.jobId == job.id && !it.partial }.sortedByDescending { it.startedEpoch }.take(RECENT_RUNS)
                .flatMapTo(HashSet()) { r -> r.reviewTracks.map { it.source.id } }
            liveSuspects.mapNotNullTo(HashSet()) { it.source.id.takeIf { id -> id in before } }
        }
        var searched = 0
        /** To be added: a song that is not on the target, unless it is known to be there and not listed. */
        fun put(t: Track) = when {
            last != null && t.id in last.added && t.id !in dstNever -> unlistedAfterAdd[t.id] = t
            there?.waits(t.id, clock()) == true -> if (!there.named(t.id)) addsWaiting[t.id] = t else Unit
            else -> toAdd[t.id] = t
        }
        /**
         * [s] matched [found] (null: not found) with [score] (null: remembered); [contest]: unless another
         * song of the source holds it. [alike]: a target entry like [found] counts as it (not for the
         * other video a song takes because another song holds the first, #94).
         */
        fun take(s: Track, found: Track?, score: Double?, contest: Boolean = true, alike: Boolean = true) {
            if (found != null && standing.refused(s, found, score)) return take(s, null, null, contest, alike)
            // The song the target holds for it in another version stays the one, and is asked about ([StandingPairs]).
            if (contest && !direct && (found == null || found.id !in dstById)) standing.instead(s, found) { it in matchedDstIds }?.let { d ->
                relinked += s to d
                take(s, d, null, alike = false)
                if (presentLinks[s.id] == d.id && !chosen(s)) standing.question(s, d, instead = true)?.let {
                    uncertain += it
                    doubt(FileStore.cacheKey(src.id, s.id, dstKey))
                }
                return
            }
            // Unsure, or not found: the song the target already holds for it, when it is there (see
            // relinkFor). Not added a second time, not taken off by Mirror, and asked about only when it
            // is another version.
            if (contest && (found == null || (score != null && score < job.policy.reviewThreshold))) {
                relinkFor(s, if (found == null) null else score)?.let { d ->
                    relinked += s to d
                    take(s, d, null, alike = false)
                    // Kept for what it held before, but another version than the source's now (the original
                    // for a remix the target lacks): it stays, and the review asks about it.
                    val sc = Matcher.scoreN(normOf(s), normOf(d), matchPolicy)
                    if (sc < job.policy.reviewThreshold && presentLinks[s.id] == d.id && !chosen(s) && !sameSongAs(s, d) && Wanted.titleKey(s) != Wanted.titleKey(d)) {
                        uncertain += MatchReview(s, d, sc)
                        doubt(FileStore.cacheKey(src.id, s.id, dstKey))
                    }
                    return
                }
            }
            if (found != null) {
                // The target may hold the same recording under another id (a remaster, the single
                // edition): by ISRC or by name it counts as present, and nothing is added twice.
                val present = dstById[found.id] ?: if (found.id in matchedDstIds || unlistedPresent(found.id)) found else if (alike) standing.alike(s, found) else null
                val target = present ?: found
                if (present == null && block.blocks(found)) {
                    // Not remembered as a match: a remembered one comes back with the source's names only
                    // (rehydrate), and the target's names that made it blocked would be lost next run.
                    blockedFound += s.id
                    return
                }
                if (present == null && takenOut?.invoke(found) == true) { leftOut[s.id] = found.id; return }
                // Same account, or a match of before: the version it is decides, unless the user chose it.
                if (present == null && Matcher.otherVersion(found, job.policy) && !chosen(s)) { noVersion[s.id] = s; return }
                if (contest && !claim(s, target)) return
                // Added by the last run and still not listed: the service took it and shows it
                // elsewhere, or not at all. Present, not added again (and not counted) on every run.
                if (present == null) put(found)
                if (found.id in toAdd) addingLinks[s.id] = found.id else presentLinks[s.id] = target.id
                matchedDstIds += target.id
                newCache[FileStore.cacheKey(src.id, s.id, dstKey)] = target.id
                if (s.id in lostSaved) refound++
                if (score != null && score < job.policy.reviewThreshold) {
                    // The entry the playlist holds, where it is that song under another id: what the answer is about.
                    uncertain += MatchReview(s, target, score)
                    doubt(FileStore.cacheKey(src.id, s.id, dstKey))
                } else trail.found(FileStore.cacheKey(src.id, s.id, dstKey), target.id)
                // Salvataggio progressivo: un errore a meta' strada non butta via le ricerche fatte.
                if (newCache.size % 100 == 0) standing.save(newCache - unsure)
            } else if (onlyOtherVersion(dst, s, job.policy)) noVersion[s.id] = s else unmatched += s
        }
        if (!direct) addMetadata(job, src, dst, dstKey, toSearch, onProgress)
        toSearch.forEach { otherVersionOnly.remove(versionKey(dst, it)) }
        // What an earlier run's search saw of them is not known to hold now: its tracks may have other ids since.
        srcTracks.forEach { versionKey(dst, it).let { k -> splitSongs.remove(k); joinedSongs.remove(k) } }
        var daily: DailyStop? = null
        var limitTime = ""
        val interrupted = searchMissing(src, dst, targetId, toSearch, job.policy, onProgress, direct, scanned, { limit, next -> daily = dailyStop(job, limit, next); limitTime = limit.renewsAt }, trail) { s, found, score ->
            searched++
            val before = relinked.size
            take(s, found, score)
            // Matched to the song the target holds for it: shown as that song, sure unless it is another version.
            val held = relinked.takeIf { it.size > before }?.last()?.second
            SyncState.item(
                job.id,
                SyncState.LiveItem(
                    source = listOfNotNull(s.artists.firstOrNull(), s.title).joinToString(" – "),
                    result = (held ?: found)?.let { listOfNotNull(it.artists.firstOrNull(), it.title).joinToString(" – ") },
                    outcome = when {
                        held != null -> SyncState.Outcome.FOUND
                        found == null -> SyncState.Outcome.NOT_FOUND
                        score == null -> SyncState.Outcome.CACHED
                        else -> SyncState.Outcome.FOUND
                    },
                    track = s,
                    uncertain = if (held != null) uncertain.lastOrNull()?.source?.id == s.id else found != null && score != null && score < job.policy.reviewThreshold,
                ),
            )
        }
        // #94: a song of the source whose match another one holds: the next best song nobody holds,
        // searched once; none (or a search that stopped), it keeps that match as before and is asked
        // about in the review, so it is never left out without a word.
        val retried = HashSet<String>()
        var ci = 0
        while (ci < contested.size) {
            val (s, song) = contested[ci++]
            if (s.id in presentLinks || s.id in addingLinks) continue
            val alt = if (interrupted != null || !retried.add(s.id)) null else try {
                searchScored(dst, targetId, s, job.policy, exclude = holders.keys + store.notTheSong(src.id, s.id, dst.id))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (alt != null) {
                env.log("engine", "${job.name}: \"$s\" found the same song as \"${holders[song.id] ?: "another track"}\" on ${dst.displayName}: took \"${alt.track}\" instead")
                take(s, alt.track, alt.score, alike = false)
            } else {
                take(s, song, null, contest = false)
                val key = FileStore.cacheKey(src.id, s.id, dstKey)
                uncertain.removeAll { it.source.id == s.id }
                uncertain += MatchReview(s, song, minOf(Matcher.score(s, song, matchPolicy), job.policy.reviewThreshold - 0.01))
                doubt(key)
                env.log("engine", "${job.name}: \"$s\" found only the song \"${holders[song.id] ?: "another track"}\" holds on ${dst.displayName}: to review")
            }
        }
        if (relinked.isNotEmpty()) {
            val asked = relinked.count { (s, _) -> uncertain.any { it.source.id == s.id } }
            env.log("engine", "${job.name}: ${relinked.size} ${tracksWord(relinked.size)} of the source back under another id (or found unsure), " +
                "matched to the song ${dst.displayName} already holds for them, nothing added, ${if (asked == 0) "nothing asked" else "$asked to review (another version)"}: " +
                relinked.take(10).joinToString("; ") { (s, d) -> "$s → $d" } + (if (relinked.size > 10) "; …" else "") +
                if (carried.isEmpty()) "" else "; the choice made in the review kept for ${carried.size}")
        }
        val partsRun = PartsPlan.Run(presentLinks, addingLinks, matchedDstIds, newCache, toAdd,
            listed = { it in dstById || it in dstSkipped || it in dstUnseen || unlistedPresent(it) },
            linked = { s, id -> !addedSince(s) && linkedFromSrc[s.id]?.contains(id) == true }, told = pair?.partsTold.orEmpty(), put = { put(it) }, blocks = { block.blocks(it) },
            // A page that did not come is no track taken off: said once a run sees all the playlist counts.
            whole = listedShort == null && interrupted == null && dstDeclared <= dstTracks.size + dstSkipped.size + dstFiles.size, out = takenOut, leftOut = leftOut)
        placeParts(job, parts, partsRun, partsWaiting, dst, blockedFound, unmatched, uncertain, liveSuspects, notes)
        // The list of a multi sync keeps no place on the album: told for the syncs that read the list after this one.
        if (toHub) com.xlollx.songport.shared.SharedGroups.tellPlaces(env, targetId, srcTracks.mapNotNull { s ->
            (presentLinks[s.id]?.let { dstById[it] } ?: addingLinks[s.id]?.let { toAdd[it] })?.let { s to it }
        }, src.likeDates(env, srcPlaylistId, srcTracks))
        // #94: two songs of the source that end as one song of the target leave it one shorter than the
        // source ("42 of 50"): said, not left to be found out. (Different songs never share one, see above.)
        val shared = (presentLinks.toList() + addingLinks.toList()).filterNot { parts.shares(it.second) }.let { l -> l.size - l.mapTo(HashSet()) { it.second }.size }
        if (shared > 0) {
            notes += str("note_shared_songs", shared, dst.displayName)
            env.log("engine", "${job.name}: $shared ${tracksWord(shared)} of the source share a song with another one on ${dst.displayName}")
        }
        // Il servizio ha smesso di rispondere (limiti, sessione): si applica quanto trovato finora e
        // la prossima esecuzione riparte dalla cache, senza rifare le ricerche.
        // A quota of the day renews at a known time: "in a few minutes" would send the user to the same refusal.
        if (interrupted != null) notes += daily?.let { str("note_search_daily", searched, toSearch.size, limitTime) }
            ?: str("note_search_interrupted", searched, toSearch.size, interrupted)
        val blocked = blockedSource.size + (blockedFound - blockedSource).size
        notes += filterNotes(job, dst, blocked, noVersion.values)
        if (leftOut.isNotEmpty()) {
            notes += str("note_taken_out", leftOut.size)
            env.log("engine", "${job.name}: ${leftOut.size} ${tracksWord(leftOut.size)} taken out of the target as they did not play, not added again: ${leftOut.values.take(10).joinToString(", ")}")
        }
        if (unlistedAfterAdd.isNotEmpty()) {
            // Remembered as the tracks the service refuses as duplicates are: for a month, then tried
            // once more, so one the user removed on the target in the meantime comes back.
            store.putPresentUnlisted(dst.id, listedId, unlistedAfterAdd.keys)
            env.log("engine", "${job.name}: ${unlistedAfterAdd.size} ${tracksWord(unlistedAfterAdd.size)} added before but not shown by ${dst.displayName}: ${named(unlistedAfterAdd.values)}")
        }

        if (addsWaiting.isNotEmpty()) notes += waitsNote(job, dst, addsWaiting.values, dstTracks.size, dstDeclared)

        // The target's songs this sync holds for the user's own files alone, for the runs to come: those of
        // before still there, and those of this one, without any a track of the catalogue is matched to.
        val heldForFiles = OwnFiles.held(store, job.id)
        if (!interactive && (heldForFiles.isNotEmpty() || allSource.any { OwnFiles.isOwn(it.id) })) {
            val (files, tracks) = (presentLinks.toList() + addingLinks.toList()).partition { OwnFiles.isOwn(it.first) }
            OwnFiles.hold(store, job.id, heldForFiles.filterTo(HashSet()) { it in dstById } + files.map { it.second } - tracks.map { it.second }.toSet())
        }

        // Missing from the source while its gap is not one to trust (see below), and those of them left on the target for that: for the next run to know.
        // A pair's gap stopped every removal before 2.5.0: nothing says that it was there already.
        var gapTrusted = if (bySong) gap <= 0 || gapBefore?.lasts(gap) == true else gapLasts(gap)
        var gapMissing: Set<String> = emptySet()
        var gapWaits: Set<String> = emptySet()
        // 3) rimozioni: solo cio' che nella destinazione non corrisponde a nulla dell'origine
        var toRemove: List<Track> = emptyList()
        var needsConfirmation = false
        var heldBack = 0
        var heldWhy: List<String> = emptyList()
        // Half of a two-way pair: the other half copies back what was added on this target, and a
        // removal here could come first. Removals are never made in a pair.
        val paired = job.linkedJobId?.let { store.job(it) } != null
        // Another sync writes to this playlist too: what matches none of this source may be its.
        // Not in an N-way group: every main member's sync writes to the group's list, and a two-way
        // removal only ever takes what this member's own pair held (see shared/Nway).
        // The same for a shared playlist a member follows on several services (shared/Collections).
        val sharing = if (pairOn && job.target.provider == com.xlollx.songport.shared.SharedProvider.ID) emptyList() else JobConflicts.sharingTarget(store.data.syncs, job)
        // An archive keeps every track it was ever given: nothing goes, whatever the switches say.
        if ((job.mirrorRemovals || pairOn) && !job.archive) {
            // An entry the service lists by id alone cannot be told apart from one of the source's
            // under another id: it stays (see MusicProvider.listsUntitledEntries).
            val untitled = if (dst.listsUntitledEntries) dstTracks.count { it.id !in matchedDstIds && it.title.isBlank() } else 0
            if (untitled > 0) env.log("engine", "${job.name}: $untitled entries of the target listed without a title on ${dst.displayName}, matching no source track: not removed")
            val unmatchedOnTarget = dstTracks.filter { it.id !in matchedDstIds && !(dst.listsUntitledEntries && it.title.isBlank()) }
                // Two-way: only a track both sides held after the last complete run, whose own track
                // on the source is no longer listed there (ignored ones count as listed), and that the
                // target did not get again since. Anything else on the target is an addition.
                // Nor one the review matched since to a source track still listed (a match replaced by hand).
                .filter { d ->
                    !pairOn || (linkedFromDst[d.id]?.none { it in allSourceIds } == true && !addedSince(d) &&
                        store.cachedMatch(dst.id, d.id, FileStore.matchTarget(src.id, job.source.playlistId))?.let { it in allSourceIds } != true)
                }
                .let { gone ->
                    // Every link of it is to a track Trackhop put on the source and the source never listed: still on its way there, not removed.
                    // Where the source hides likes nothing is removed below, and the note there counts these too.
                    val (waiting, removed) = gone.partition { d -> pairOn && !MusicProvider.hidesLikes(src, srcPlaylistId) && linkedFromDst[d.id].orEmpty().let { l -> l.isNotEmpty() && l.all { it in srcUnseen } } }
                    if (waiting.isNotEmpty()) env.log("engine", "${job.name}: ${waiting.size} ${tracksWord(waiting.size)} added to ${src.displayName} before and not listed there yet: not taken for removed: ${named(waiting)}")
                    removed
                }
            // Removed by the last run and listed again now: the service answered the removal without
            // taking the entry away (or it came back). Removing it again would only repeat that on every
            // run: it stays, said once, and is left alone for a month, like a track the service keeps
            // after a removal it reported ([MusicProvider.removeTracksReportingKept]).
            // Not the ones the source's service no longer has: those wait below, for the preview to let them go.
            // By their songs alone: a file of the user's own is nothing its service can tell about, and those that came from one are held below.
            fun asSongs(d: Track) = linkedFromDst[d.id].orEmpty().filterNot(OwnFiles::isOwn)
            fun lostBefore(d: Track) = asSongs(d).let { l -> l.isNotEmpty() && l.all { it in srcLost } }
            val keptBefore = unmatchedOnTarget.filter { store.isKeptOnRemoval(dst.id, listedId, it.id) && !lostBefore(it) }.map { it.id }.toHashSet()
            val back = unmatchedOnTarget.filter { last != null && it.id in last.removed && it.id !in keptBefore }
            if (back.isNotEmpty()) {
                store.putKeptOnRemoval(dst.id, listedId, back.map { it.id })
                env.log("engine", "${job.name}: ${dst.displayName} keeps ${back.size} ${tracksWord(back.size)} that removing does not take away: ${named(back)}")
            }
            // The target's copies of songs the source lacks only because it was left short (see srcNever).
            // A pair has them out of its links already.
            val unwritten = if (srcNever.isEmpty()) emptySet() else {
                val copies = srcNever.mapNotNullTo(HashSet()) { store.cachedMatch(src.id, it, dstKey) ?: if (direct) it else null }
                unmatchedOnTarget.mapNotNull { d -> d.id.takeIf { it in copies } }.toSet()
            }
            if (unwritten.isNotEmpty()) env.log("engine", "${job.name}: ${unwritten.size} ${tracksWord(unwritten.size)} missing on ${src.displayName} since its playlist was left short, not removed from ${dst.displayName}")
            // The songs the user's own files put there, whose file the source no longer lists: a file is
            // never the cause of a removal (it may be out of reach, or listed another way). They stay, said so.
            // Of a pair, its own links say it, also where another playlist matched the same song to a track of the catalogue.
            val fromFiles = unmatchedOnTarget.filter { d -> d.id in heldForFiles || d.id in linkedFromDst && asSongs(d).isEmpty() || formerSources[d.id].orEmpty().let { b -> b.isNotEmpty() && b.all(OwnFiles::isOwn) } }.mapTo(HashSet()) { it.id }
            // Only where this run could remove at all.
            if (fromFiles.isNotEmpty() && dst.canRemoveTracks && sharing.isEmpty() && (pairOn || !paired)) {
                notes += plural("note_own_files_kept", fromFiles.size, fromFiles.size, dst.displayName, src.displayName)
                env.log("engine", "${job.name}: ${fromFiles.size} ${tracksWord(fromFiles.size)} that came from the user's own files on ${src.displayName}, no longer listed there, not removed from ${dst.displayName}: ${named(dstTracks.filter { it.id in fromFiles })}")
            }
            // Songs the source could not judge (a playlist by rules: no year, no genre): nobody said they should go.
            val unsaid = src.undecided(given).let { open ->
                if (open.isEmpty()) emptySet() else {
                    val alike = SongSet(open, ids = false)
                    val copies = open.mapNotNullTo(HashSet()) { knownMatch(src, it, dst, dstKey, kind) }
                    unmatchedOnTarget.filter { it.id in copies || it in alike }.mapTo(HashSet()) { it.id }
                }
            }
            if (unsaid.isNotEmpty()) notes += plural("rules_note_kept", unsaid.size, unsaid.size, dst.displayName)
            val stays = keptBefore + back.map { it.id } + unwritten + fromFiles + unsaid
            // A target song like a source track this run did not find, or is unsure of (the same song
            // under another id, an edition the search no longer gives: the owner's log, 12/12), is not
            // taken off for it. One not found is asked about in the review as that track's match (OK
            // there, and it is not asked again); one unsure stays while the review asks about it.
            // Only where this run could remove at all, songs only.
            val lookalikes = LinkedHashMap<String, Track>()
            val removable = unmatchedOnTarget.filter { it.id !in stays && it.title.isNotBlank() && it.kind.isEmpty() }
            val doubtful = (unmatched + uncertain.map { it.source }).filter { it.kind.isEmpty() && it.title.isNotBlank() }.distinctBy { it.id }
            if (doubtful.isNotEmpty() && removable.isNotEmpty() && !direct && kind == null && dst.canRemoveTracks && sharing.isEmpty() &&
                !(paired && !pairOn) && !(pairOn && MusicProvider.hidesLikes(src, srcPlaylistId))) {
                for ((s, d, sc) in lookAlikes(doubtful, removable, job.policy, matchPolicy, ::words, ::normOf, standing::two)) {
                    lookalikes[d.id] = s
                    if (unmatched.removeAll { it.id == s.id }) {
                        val key = FileStore.cacheKey(src.id, s.id, dstKey)
                        holders[d.id] = s
                        matchedDstIds += d.id
                        presentLinks[s.id] = d.id
                        newCache[key] = d.id
                        if (interactive) unsure += key
                        uncertain += MatchReview(s, d, minOf(sc, job.policy.reviewThreshold - 0.01))
                    }
                }
            }
            if (lookalikes.isNotEmpty()) {
                notes += str("note_removals_kept_lookalike", lookalikes.size, dst.displayName)
                env.log("engine", "${job.name}: ${lookalikes.size} ${tracksWord(lookalikes.size)} not removed from ${dst.displayName}, each like a source track " +
                    "not found or unsure in this run (the same song under another id?), to review: " +
                    lookalikes.entries.take(10).joinToString("; ") { (d, s) -> "${dstById[d] ?: d} for $s" } + if (lookalikes.size > 10) "; …" else "")
            }
            var extra = unmatchedOnTarget.filter { it.id !in stays && it.id !in lookalikes }
            // An exact copy of a multi sync's list: a song that the list lacks only because a member holds it back was removed by nobody.
            // Nor was one it lacks while a main playlist has not given its songs: that one waits for them, or for the user ([waitsWhy]).
            var waits = emptySet<String>()
            val waitsWhy = ArrayList<String>()
            // Said by an earlier run, and still so: for the page that shows what waits, and no news.
            var stillWhy: String? = null
            // The source counts more than it lists, and not as it always does: what is missing may be the songs it did not send.
            // Song by song, those that earlier runs found missing too are past that ([ListingGap]).
            if (gapTrusted && extra.isNotEmpty() && gapBefore?.swapped(gap, toAdd.size) == true) gapTrusted = false
            // A multi sync's own playlist: what its service says that it hides is never removed; what it may be hiding stays too, and the preview asks.
            // Of those, the ones whose entry has left the playlist since. And the missing ones of a run that got no count.
            var doubt = emptySet<String>()
            var left = emptySet<String>()
            var uncounted = emptySet<String>()
            var asks = false
            if (pairOn && toHub) {
                fun why(d: Track) = linkedFromDst[d.id].orEmpty().mapNotNull { hidden.why(it, clock()) }
                val (counted, gone) = extra.partition { HiddenSongs.Why.NAMED in why(it) }
                if (counted.isNotEmpty()) env.log("engine", "${job.name}: ${counted.size} ${tracksWord(counted.size)} that ${src.displayName} counts and nobody can play there any more, not taken for removed: ${named(counted)}")
                extra = gone
                // Not those that runs with a count have been missing for hours.
                val longGone = gapBefore?.waited(gap, false, clock()).orEmpty()
                uncounted = extra.filter { HiddenSongs.Why.UNCOUNTED in why(it) && it.id !in longGone }.mapTo(HashSet()) { it.id }
                left = extra.filter { HiddenSongs.Why.GONE in why(it) }.mapTo(HashSet()) { it.id }
                doubt = extra.filter { d -> why(d).any { it != HiddenSongs.Why.UNCOUNTED } }.mapTo(HashSet()) { it.id }
                val open = hidden.songs.values.filter { it.why == HiddenSongs.Why.OPEN }
                asks = open.any { !it.told } && hidden.mixed(counts.memberGap, nowhere)
                // A hidden song is back and the gap is as it was: another one may be behind it now, so what is missing waits as with a new gap.
                if (gap > 0 && (open.isNotEmpty() || hiddenBefore.songs.any { (id, m) -> (m.why == HiddenSongs.Why.OPEN || m.why == HiddenSongs.Why.SETTLED) && id in allSourceIds })) gapTrusted = false
            }
            if ((!pairOn || linked || bySong) && sourceShortOf == 0 && !gapTrusted && extra.isNotEmpty()) {
                val seen = gapBefore?.waited(gap, answeredShort(srcCounted, listedNow()), clock()).orEmpty()
                // Those in doubt for good are part of the gap by now; those still open keep it from being taken for a lasting one.
                gapMissing = extra.map { it.id }.filterNotTo(HashSet()) { id -> id in doubt && linkedFromDst[id].orEmpty().none { hidden.songs[it]?.why == HiddenSongs.Why.OPEN } }
                gapWaits = gapMissing.filterTo(HashSet()) { it !in seen || it in doubt }
                waits = gapWaits - doubt
                if (waits.isNotEmpty()) waitsWhy += str("note_removals_wait_listing", waits.size, src.displayName, listedNow(), srcCounted)
            }
            if (doubt.isNotEmpty()) {
                waits = waits + doubt
                // Said by the run that finds them, and in every preview, as that is where the user can let them go.
                fun said(why: HiddenSongs.Why) = !interactive && hidden.songs.values.none { it.why == why && !it.told }
                if (doubt.size > left.size) str("note_multi_hidden", doubt.size - left.size, src.displayName, listedNow(), srcCounted).let {
                    if (!said(HiddenSongs.Why.OPEN)) waitsWhy += it else if (hidden.songs.values.any { m -> m.why == HiddenSongs.Why.OPEN }) stillWhy = it
                }
                if (left.isNotEmpty() && !said(HiddenSongs.Why.GONE)) waitsWhy += str("note_multi_hidden_gone", left.size, src.displayName)
            }
            if (uncounted.isNotEmpty()) {
                waits = waits + uncounted
                waitsWhy += str("note_multi_uncounted", uncounted.size, src.displayName)
            }
            if (!pairOn) com.xlollx.songport.shared.SharedGroups.sharedSide(job)?.let { gid ->
                val bare = !interactive && interrupted == null && dstTracks.isNotEmpty() && unmatchedOnTarget.isEmpty() && untitled == 0 && uncertain.none { it.chosen.id in dstById }
                val (go, waiting) = exactCopy(job, dst, targetId, gid, extra, matchPolicy, bare, dstDeclared, dstTracks.size, waitsWhy)
                extra = go
                if (waiting != null) waits = waiting
            }
            // Whatever such a source lacks, only the user can say it is gone ([MusicProvider.removalsAsk]).
            if (src.removalsAsk && extra.isNotEmpty()) {
                waits = extra.mapTo(HashSet()) { it.id }
                waitsWhy += str("diy_note_removals_wait", waits.size, src.label(env))
            }
            // Two-way from Liked songs: a song gone from the list is an unlike only when the service
            // still offers it (see goneLikes). Only where this run could remove at all.
            // Of a pair, a song that is no longer in the playlist because its service no longer has it was taken out by nobody
            // ([GoneSongs]): it stays on the other side until the preview lets it go. So does one that a personal server cannot tell about.
            val couldRemove = pairOn && listedShort == null && interrupted == null &&
                dst.canRemoveTracks && sharing.isEmpty() && !MusicProvider.hidesLikes(src, srcPlaylistId) && !srcTracks.all { OwnFiles.isOwn(it.id) }
            val told = if (couldRemove) goneFromService(job, src, dst, listedId, extra, waits, ::asSongs, allSourceIds, ::lostBefore, srcLost, counts.srcLikes, srcSkipped) else GoneTold(extra, emptyList(), 0, extra.size)
            extra = told.extra
            if (told.notAsked > 0) notes += str("note_gone_not_asked", told.notAsked, src.displayName)
            val goneThere = told.gone
            val goneTold = told.before
            val unconfirmed = told.unconfirmed
            var goneWhy: String? = null
            if (goneThere.isNotEmpty()) {
                noteLost()
                waits = waits + goneThere.map { it.id }
                // Said by the run that finds them, in every preview, and where the page shows what waits.
                goneWhy = str("note_gone_from_service", goneThere.size, src.displayName)
                if (interactive || goneThere.size > goneTold) waitsWhy += goneWhy
            }
            // Un quarto o piu' della destinazione (playlist svuotata per sbaglio, account cambiato, o un
            // elenco letto a meta' dal servizio): solo una persona puo' dire se va tolto davvero.
            // Two-way: a quarter or more of what the two sides had in common, whatever the size. From
            // Liked songs, more than a few unconfirmed ones too: a service may stop listing songs it no
            // longer offers (TIDAL leaves out a like whose track it no longer sends), and where it cannot
            // be asked (or its listing cannot be counted) those look like unlikes.
            fun large(extra: List<Track>) = if (pairOn) parts.songs(extra) > 1 && (parts.songs(extra) * 4 >= parts.common(links) || (srcPlaylistId == MusicProvider.LIKED_ID && unconfirmed > LIKES_GONE_CAP))
                else extra.size > REMOVAL_CAP_MIN && extra.size * 4 > dstTracks.size
            // A list made by rules that gives under half of what the target holds: a rule changed, or a list
            // behind it emptied. Asked about whatever the size, and by "the source renews itself" too, which
            // is for songs that change places with others, not for a list that shrinks.
            fun collapsed(extra: List<Track>) = src.worksOutItsList && extra.size > 1 && srcTracks.size * 2 < dstTracks.size
            fun mustAsk(extra: List<Track>) = collapsed(extra) || large(extra) && (pairOn || !job.followsChanges)
            when {
                pairOn && extra.isEmpty() -> {}
                // A half of a pair that reads Liked songs where the service leaves some likes out (YouTube
                // Music's Liked music, without the liked videos): a song missing there may still be liked,
                // so nothing is removed from the other side on that listing. Additions go on as ever.
                pairOn && MusicProvider.hidesLikes(src, srcPlaylistId) -> {
                    notes += str("note_two_way_likes_hidden", src.displayName, extra.size)
                    env.log("engine", "${job.name}: ${src.displayName} does not list every liked song: ${extra.size} ${tracksWord(extra.size)} missing there not removed from ${dst.displayName}")
                }
                paired && !pairOn -> if (extra.isNotEmpty()) notes += str("note_two_way_no_removals", extra.size)
                sharing.isNotEmpty() -> if (extra.isNotEmpty()) notes += str("note_shared_target_no_removals", extra.size, sharing.joinToString(", ") { it.name })
                // Ricerca non completata: un brano della destinazione puo' corrispondere a uno
                // dell'origine non ancora cercato. Nulla si toglie finche' non si sa.
                interrupted != null -> if (extra.isNotEmpty()) notes += str("note_removals_deferred", extra.size)
                listedShort != null -> notes += listedShort
                !dst.canRemoveTracks -> if (extra.isNotEmpty()) notes += str("note_no_removals", dst.displayName, extra.size)
                // Origine vuota: quasi certamente un errore, non svuotiamo la destinazione.
                // The user's own files alone are no more: before them, such a playlist listed nothing.
                srcTracks.all { OwnFiles.isOwn(it.id) } -> notes += str("error_source_empty")
                // The source answered with fewer tracks than it counts, twice: the ones it left out would
                // be removed. The preview says it and asks; a run stops here, before anything is written (or only
                // holds them, see shortHolds), unless the person saw these removals in the preview and confirmed them.
                sourceShortOf > 0 && !pairOn && extra.isNotEmpty() -> {
                    val said = str("error_listed_short", src.displayName, allSource.size, sourceShortOf)
                    val confirmed = if (interactive || unattended) null else store.takeRemovalConfirmation(job.id)
                    when {
                        interactive -> { toRemove = extra; needsConfirmation = true; notes += said }
                        confirmed != null && extra.all { it.id in confirmed } -> {
                            toRemove = extra
                            env.log("engine", "${job.name}: ${src.displayName} gave ${allSource.size} of $sourceShortOf tracks; ${extra.size} removals confirmed in the preview")
                        }
                        whole.holds -> {
                            heldBack = extra.size
                            notes += said
                            env.log("engine", "${job.name}: removals held back, ${src.displayName} gave ${allSource.size} of $sourceShortOf tracks and ${extra.size} would be removed; the rest goes on")
                        }
                        else -> {
                            env.log("engine", "${job.name}: stopped, ${src.displayName} gave ${allSource.size} of the $sourceShortOf tracks it counts and ${extra.size} would be removed; nothing written")
                            throw ProviderException(said)
                        }
                    }
                }
                waits.isNotEmpty() -> {
                    val confirmed = if (interactive || unattended) null else store.takeRemovalConfirmation(job.id)
                    when {
                        interactive -> { toRemove = extra; needsConfirmation = true; notes += waitsWhy }
                        confirmed != null && extra.all { it.id in confirmed } -> {
                            toRemove = extra
                            if (job.unconfirmedExact) confirmedExact(job)
                            env.log("engine", "${job.name}: ${extra.size} removals confirmed in the preview, ${waits.size} of them were waiting")
                        }
                        else -> {
                            val known = extra.filter { it.id !in waits }
                            if (!large(known) && !collapsed(known)) toRemove = known
                            else notes += if (pairOn) str("note_two_way_removals_held", known.size, links.size) else str("note_removals_capped", known.size, dstTracks.size)
                            // Songs that a service hides are no removals on hold, unless the user has to say which of them are.
                            // Nor those a run has already told of that their service no longer has.
                            heldBack = extra.size - toRemove.size - goneTold - if (asks) left.size else doubt.size
                            notes += waitsWhy
                            heldWhy = (waitsWhy + listOfNotNull(stillWhy, goneWhy)).distinct()
                            env.log("engine", "${job.name}: ${waits.size} ${tracksWord(waits.size)} not removed yet: ${named(extra.filter { it.id in waits })} (${waitsWhy.joinToString("; ")})")
                        }
                    }
                }
                interactive -> { toRemove = extra; needsConfirmation = mustAsk(extra) }
                !mustAsk(extra) -> toRemove = extra
                else -> {
                    // A confirmation serves one run started by hand, used or not; a scheduled run leaves it.
                    val confirmed = if (unattended) null else store.takeRemovalConfirmation(job.id)
                    if (confirmed != null && extra.all { it.id in confirmed }) {
                        toRemove = extra
                        env.log("engine", "${job.name}: ${extra.size} removals confirmed in the preview")
                    } else {
                        heldBack = extra.size
                        // Towards Liked songs a removal is an unlike: the note says so, as the preview does.
                        notes += if (pairOn) str("note_two_way_removals_held", extra.size, links.size)
                            else str(if (targetId == MusicProvider.LIKED_ID) "note_unlikes_capped" else "note_removals_capped", extra.size, dstTracks.size)
                        env.log("engine", "${job.name}: removals held back, ${extra.size} of ${if (pairOn) "the ${links.size} the pair had in common left the source" else "${dstTracks.size} in the target matched none of the ${srcTracks.size} source tracks"}" +
                            if (confirmed != null) "; the confirmation did not cover them" else "")
                    }
                }
            }
        }

        // 4) self-repair: a track the target lists twice and the source holds once (the same sync run
        // from two devices at once, each adding it). The later copy goes, only where the service can
        // take out one entry by its own id and the two copies have different ones; never when the
        // source has the track twice too, in an archive, or on a playlist another sync also fills; and
        // not in a run that removes other tracks (where entries are named by position, a removal moves them).
        // Only for a sync that may remove (mirror, or a two-way pair): an add-only one never deletes
        // anything, a second copy kept on purpose included.
        val duplicates = if ((job.mirrorRemovals || pairOn) && !src.removalsAsk && !interactive && !targetCreated && !job.archive && toRemove.isEmpty() && dst.canRemoveTracks && dst.removesSingleEntry && sharing.isEmpty() && interrupted == null && !MusicProvider.isLibrary(targetId))
            secondCopies(job, srcTracks, presentLinks, dstTracks) else emptyList()

        // Gli abbinamenti sono fatti, non intenzioni: salvarli ora evita di ripetere le ricerche
        // (e la quota YouTube) se l'utente esegue dopo l'anteprima.
        standing.save(newCache - unsure)
        // The review's choices that followed a song to its new id: kept as the user's, as the review keeps them.
        store.recordDecisions(carried.filterKeys { it !in unsure && newCache[it] == carried.getValue(it).track } + parts.carriedNow(newCache))
        // A service that saves one track at a time to keep the order (Spotify's liked songs): a big
        // first sync takes a while, and the person should know it's expected.
        val spacing = if (job.keepOrder) dst.addSpacingMs(targetId) else 0
        if (spacing > 0 && toAdd.size >= SLOW_ADD_NOTE_FROM) {
            notes += str("note_slow_ordered_adds", dst.displayName, toAdd.size, ((toAdd.size * spacing + 59_999) / 60_000).toInt())
        }
        if ((hold != null || anew) && !toHub) for (d in dstTracks) if (d.id !in matchedDstIds && d.id !in linkedFromDst) {
            if (stayed(d)) stayed[com.xlollx.songport.shared.SharedEvent.keyOf(d)] = d.id else if (holds(d)) held[d.id] = Named(d.title, d.artistLine)
        }
        if (held.isNotEmpty() && pair == null) {
            notes += str("note_multi_held", held.size, member.first.displayName)
            env.log("engine", "${job.name}: starting anew, ${held.size} ${tracksWord(held.size)} only on ${member.first.displayName}, which never removes, not passed on: ${held.values.take(10).joinToString("; ") { "${it.artist} — ${it.title}" }}")
        }
        // Not where a run stops for the gap, or holds everything for it: that one is never taken for a lasting one.
        // Only a run that looked for what is missing learns from it: not one that never removes, nor a pair outside a
        // multi sync, where no removal passes with any gap at all.
        if (!interactive && gap >= 0 && sourceShortOf == 0) {
            val was = gapBefore ?: com.xlollx.songport.sync.ListingGap(srcSide)
            val looked = !job.archive && if (pairOn) linked || bySong else job.mirrorRemovals
            // With its search cut, a track that matches none yet may well be in the source: none is newly missing.
            val missing = if (interrupted == null) gapMissing else gapMissing intersect was.missing.keys
            val after = if (looked) was.next(gap, gapTrusted, clock(), missing, if (interrupted == null) gapWaits else gapMissing) else was
            if (after != gapBefore) store.putListingGap(job.id, after)
        }
        val twoWay = if (!pairOn) null else TwoWayPlan(
            present = presentLinks, adding = addingLinks,
            // Still open: one side lists its track. A track that came back since the state (see
            // addedSince) is no longer the pair's: it is an addition, and its old link goes.
            kept = links.filter { (s, d) ->
                val onSource = s in allSourceIds
                val onTarget = d in dstById || d in dstFileIds
                // Looked for again and found: its new link takes the place of the one to the song that went.
                if (d in parts.replaced || s in parts.gone || s in lookAgain && (s in presentLinks || s in addingLinks)) return@filter false
                (onSource && onTarget) || (onSource && !onTarget && !allSource.any { it.id == s && addedSince(it) }) ||
                    (onTarget && !onSource && dstById[d]?.let { addedSince(it) } != true) ||
                    // Removed from the others while its page was missing here: listed again, it is to go, and is no new song. With its entry gone from here too, it is.
                    (!onSource && !onTarget && hidden.why(if (toHub) s else d, clock()).let { it != null && it != HiddenSongs.Why.GONE })
            } + stayed.toList(),
            hidden = if (toHub) hidden.told() else hidden,
            lost = mapOf(srcSideKey to srcLost, dstSideKey to dstLost),
            parts = parts.present + parts.adding, partsTold = parts.toldAfter(pair?.partsTold.orEmpty(), partsRun.whole),
            // A target far smaller than the last run left it, run anyway: not a listing to trust either.
            complete = interrupted == null && listedShort == null && shrunkFrom(job, targetId, dstTracks.size) == 0,
            first = pair == null,
            givesBut = if (interrupted == null) counts.givesBut else -1, givesShort = counts.givesShort,
            held = held,
            unseenSource = srcUnseen,
            seenTarget = dstById.keys + dstFileIds + dstSkipped + linkedFromDst.keys.filterNot { it in dstUnseen },
        )
        if (twoWay != null && twoWay.first && twoWay.complete) notes += str("note_two_way_started")
        // Copying ratings: each rated source song with the target track it matches, listed or about to be added.
        val rated = if (!job.copyRatings || RatingWriter.of(dst) == null) emptyList() else srcTracks.mapNotNull { t ->
            val s = withComputedRating(job, t)
            if (s.kind.isNotEmpty() || (s.rating <= 0 && s.albumRating <= 0)) return@mapNotNull null
            val id = presentLinks[s.id] ?: addingLinks[s.id] ?: return@mapNotNull null
            (dstById[id] ?: toAdd[id])?.let { s to it }
        }
        // The entries that lead nowhere go when this run found songs again for lost matches: a library
        // only out of reach for a while (a drive not mounted) finds nothing, and its entries are left.
        val repair = if (unlisted > 0 && refound > 0 && interrupted == null) unlisted else 0
        if (unlisted > 0 && repair == 0) env.log("engine", "${job.name}: the $unlisted entries of the target that lead to no song are left as they are: no song found again for them")
        val srcById = srcTracks.associateBy { it.id }
        return SyncPlan(
            unlistedToRepair = repair,
            // Not of a song that is several tracks: one its server lost is found by its own name, by the next run.
            addSources = addingLinks.entries.mapNotNull { (sid, tid) -> srcById[sid]?.takeIf { !parts.has(sid) }?.let { tid to it } }.toMap(),
            whole = parts.added(partsRun),
            rated = rated,
            twoWay = twoWay, targetReadAt = targetReadAt, targetVersion = targetVersion, duplicates = duplicates, reviewAsked = reviewAsked,
            targetPlaylistId = targetId,
            sourceCount = srcTracks.count { it.id !in keptOut },
            alreadyPresent = srcTracks.count { it.id !in keptOut } - srcTracks.count { it.id in queued } - awaitingRemoval.size - srcTracks.count { it.id in blockedSource },
            toAdd = toAdd.values.toList(),
            toRemove = toRemove,
            unmatched = unmatched,
            ignored = ignored + srcTracks.count { it.id in keptOut },
            keptOut = keptOutSongs(allSource, srcTracks, keptOut, ignoredElsewhere),
            uncertain = uncertain,
            notes = notes,
            newMatches = newCache - unsure,
            targetCreated = targetCreated,
            sourceOrder = srcTracks.map { it.id },
            targetCount = dstTracks.size,
            targetListed = dstById.keys,
            targetTracks = dstTracks,
            targetHides = (dstDeclared - dstTracks.size).coerceAtLeast(0),
            targetUncounted = !targetCreated && dstDeclared < 0,
            removalsNeedConfirmation = needsConfirmation,
            heldBackRemovals = heldBack,
            heldWhy = heldWhy,
            addsWaiting = addsWaiting.keys,
            searchInterrupted = interrupted != null,
            dailyStop = daily,
            targetShrunkFrom = shrunkFrom,
            targetEmptied = targetEmptied,
            rebuild = check.rebuild,
            blocked = blocked,
            noVersion = noVersion.values.toList(),
        )
    }

    /** The entries of [tracks] that count as listed. Liked songs: a file is among the entries skipped, which are counted beside the listed ones. */
    private fun listedOf(playlistId: String, tracks: List<Track>): Int = if (playlistId == MusicProvider.LIKED_ID) tracks.count { !OwnFiles.isOwn(it.id) } else tracks.size

    /**
     * The source of a sync that removes, as [sourceWhole] leaves it: its songs, what its service counts, and with [shortOf] over 0 how many
     * there should be. [holds]: known short by the count of the liked songs or by the connector's own word, neither of which 2.4.5
     * looked at: some services count for good a few likes they never list. The removals wait, the rest goes on.
     */
    private class SourceWhole(val tracks: List<Track>, val counted: Int, val shortOf: Int = 0, val holds: Boolean = false)

    /**
     * A sync that removes (mirror): a source that answers well with fewer tracks than the service
     * itself counts for the playlist (a page it did not send) would have every track it left out
     * taken off the target. Read once more; still short, the removals of this run do not happen
     * (see where they are planned). Beside the other nets (an empty source, a quarter of the
     * target, the target's own size), not in their place.
     */
    private suspend fun sourceWhole(
        job: SyncJob, src: MusicProvider, srcPlaylistId: String, read: Side, given: List<Track>, linked: Boolean, gapLasts: (Int) -> Boolean, withFiles: (List<Track>) -> List<Track>,
        interactive: Boolean, onWait: (ServiceReads.Reader?) -> Unit, onProgress: (Progress) -> Unit,
    ): SourceWhole {
        var allSource = given
        fun listedNow() = listedOf(srcPlaylistId, allSource)
        var sourceShortOf = 0
        var shortHolds = false
        // Liked songs are not among the playlists: the service's own count of them, where it gives one
        // (a two-way pair has its own check of it, below).
        suspend fun likes(): Int? = if (srcPlaylistId == MusicProvider.LIKED_ID && !job.twoWayRemovals) likedCount(src)?.let { it.total - it.skipped.size } else null
        val likes = likes()
        val declared = likes ?: declaredCount(src, srcPlaylistId, read.declared)
        var srcCounted = declared
        if (answeredShort(declared, listedNow()) && !(linked && gapLasts(declared - listedNow()))) {
            // Once in a run.
            val again = if (read.again) allSource else {
                env.log("engine", "${job.name}: ${src.displayName} gave ${listedNow()} of the $declared tracks it counts: reading it again")
                kotlinx.coroutines.delay(shrinkRereadMs)
                listing(job, src, interactive, onWait) { patient(onProgress, src) { withContext(MusicProvider.FreshRead) { withFiles(src.tracks(env, srcPlaylistId)) } } }
            }
            // The count may have changed meanwhile (a track taken out by the person): asked again too.
            val declaredNow = likes() ?: runCatching { if (linked) src.playlistInfo(env, srcPlaylistId).trackCount else src.playlists(env).firstOrNull { it.id == srcPlaylistId }?.trackCount }.getOrNull()?.takeIf { it >= 0 } ?: declared
            if (again.size >= allSource.size || again.size >= declaredNow) allSource = again
            srcCounted = declaredNow
            if (!linked && answeredShort(declaredNow, listedNow())) { sourceShortOf = declaredNow; shortHolds = likes != null }
        }
        // The same for a listing the connector itself knows short ([MusicProvider.leftOut]: rows of
        // a page it could not read, a page that came back empty in the middle). To the row: each
        // one is a song the source holds, and a Mirror would take it off the target.
        val leftOut = src.leftOut(srcPlaylistId)
        if (sourceShortOf == 0 && leftOut > 0) {
            sourceShortOf = allSource.size + leftOut
            shortHolds = true
            env.log("engine", "${job.name}: ${src.displayName} listed ${allSource.size} tracks and left $leftOut out that it could not read: nothing they would remove is removed")
        }
        return SourceWhole(allSource, srcCounted, sourceShortOf, shortHolds)
    }

    /**
     * What the services of the two sides of a pair that follows removals count ([pairCounts]).
     * [short]: a listing shorter than the service's own count hides entries (a page not sent, tracks it no
     * longer plays and leaves out): which ones cannot be told, so nothing is removed on this run, and this says it.
     * [srcLikes], [dstLikes]: liked songs, where the service counts them ([MusicProvider.likedCount]): the count, and the
     * entries its listing gave and could not read. Those are liked all the same: part of the count,
     * present on a target, and never an unlike on a source.
     * [bySong]: a multi sync's playlist, but for one opened by its link and for Liked songs: a gap of it does not stop every removal. A song that
     * its service goes on counting was removed by nobody ([HiddenSongs]), any other may go; and where songs arrive a gap says nothing.
     * Nor one that holds songs back from the others: those have to be all known, or one listed later would be passed on as new.
     * [givesBut]: how many songs a main playlist of a multi sync counts beyond those it lists, where it gives all it lists: what two of its runs list is all it has to give ([ListingGap.given]).
     */
    private class PairCounts(
        val gap: Int, val short: String? = null, val bySong: Boolean = false, val memberGap: Int = -1, val givesBut: Int = -1, val givesShort: Boolean = false,
        val srcLikes: com.xlollx.songport.providers.LikedCount? = null, val dstLikes: com.xlollx.songport.providers.LikedCount? = null,
    )

    /** [srcListed], [dstListed]: how many songs each side lists, [dstFiles] the user's own files on the target; [gap]: the source's, as it is without a pair. */
    private suspend fun pairCounts(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, srcPlaylistId: String, targetId: String, toHub: Boolean, linked: Boolean, passesAll: Boolean,
        srcDeclared: Int, srcListed: Int, dstDeclared: Int, dstListed: Int, dstFiles: Int, gap: Int,
    ): PairCounts {
        val srcLikes = if (srcPlaylistId == MusicProvider.LIKED_ID) likedCount(src) else null
        val dstLikes = if (targetId == MusicProvider.LIKED_ID) likedCount(dst) else null
        val (member, memberList) = if (toHub) src to srcPlaylistId else dst to targetId
        val bySong = !linked && passesAll && !MusicProvider.isLibrary(memberList) && member.leftOut(memberList) == 0 &&
            com.xlollx.songport.shared.SharedGroups.groupOf(env, job)?.let { com.xlollx.songport.shared.Nway.isGroup(it) } == true
        // The count of one opened by its link does not stop every removal, it holds back the songs it may speak of (see where
        // they are planned): where it grows on every run, none would ever be made.
        val srcOwn = if (linked) -1 else srcDeclared
        val counts = listOf(
            srcLikes?.let { Triple(src, it.total, srcListed + it.skipped.size) }
                ?: Triple(src, counted(src, srcPlaylistId, srcOwn, srcListed), srcListed),
            dstLikes?.let { Triple(dst, it.total, dstListed + it.skipped.size) } ?: (dstListed + if (targetId == MusicProvider.LIKED_ID) 0 else dstFiles).let { Triple(dst, counted(dst, targetId, dstDeclared, it), it) },
        )
        val short = counts.filterIndexed { i, _ -> !bySong || (i == 0) != toHub }.firstOrNull { (_, declared, listed) -> declared > listed }?.let { (p, declared, listed) ->
            env.log("engine", "${job.name}: ${p.displayName} lists $listed of the $declared tracks it counts: two-way removals wait for a whole listing")
            str("note_two_way_listed_short", p.displayName, listed, declared)
        }
        val (_, declared, listed) = counts.first()
        val now = if (declared >= 0) (declared - listed).coerceAtLeast(0) else gap
        return PairCounts(
            gap = now, short = short, bySong = bySong,
            memberGap = (if (toHub) counts.first() else counts.last()).let { (_, all, there) -> if (all < 0) -1 else (all - there).coerceAtLeast(0) },
            givesBut = if (toHub && now >= 0 && (linked || bySong || !answeredShort(declared, listed)) && src.leftOut(srcPlaylistId) == 0) now else -1,
            givesShort = !linked && answeredShort(declared, listed),
            srcLikes = srcLikes, dstLikes = dstLikes,
        )
    }

    /** [before] after this run: the songs of a pair that its member's playlist hides. [shared]: the pair's links, the member's id first; [listed], [late]: what the member lists, and what was put there and is not listed yet. */
    private fun hiddenNow(before: HiddenSongs, shared: List<Pair<String, String>>, listed: Set<String>, late: Set<String>, bySong: Boolean, gap: Int, nowhere: List<String>): HiddenSongs {
        // One that is there under another id is not missing.
        val there = shared.mapNotNullTo(HashSet()) { (m, h) -> h.takeIf { m in listed } }
        val gone = shared.mapNotNullTo(HashSet()) { (m, h) -> m.takeIf { it !in listed && it !in late && h !in there } }
        val known = shared.mapTo(HashSet()) { it.first }
        // Where a gap has other rules today, what is known of its songs is kept, and nothing is learnt.
        return if (bySong) before.next(gap, nowhere, listed, gone, listed.count { it !in known }, clock()) else before.copy(songs = before.songs.filterKeys { it in gone })
    }

    /**
     * The metadata of every run, whatever the target: the tracks about to be searched that carry
     * no ISRC get the catalogue's (with album and length where missing), kept on them for the
     * matching, the not found and every list made from those. Failing, the run goes on as before.
     * Not from one personal server to another (titles of one's own files stay off Deezer), nor for a
     * library's file going to a server that finds it by its path (the file is the song).
     */
    private suspend fun addMetadata(job: SyncJob, src: MusicProvider, dst: MusicProvider, dstKey: String, toSearch: MutableList<Track>, onProgress: (Progress) -> Unit) {
        if (IsrcOracle.enabled && store.data.settings.isrcLookup && !(Wanted.isServer(src.id) && Wanted.isServer(dst.id))) {
            val need = toSearch.indices.filter { i ->
                toSearch[i].isrc == null && toSearch[i].kind.isEmpty() && store.cachedMatch(src.id, toSearch[i].id, dstKey) == null &&
                    !(dst.matchesByPath && toSearch[i].path != null)
            }
            if (need.isNotEmpty()) try {
                IsrcOracle.enrichAll(env, need.map { toSearch[it] }, ISRC_PER_RUN) { d, t -> onProgress(Progress(Progress.Step.MATCHING, d, t)) }
                    .forEachIndexed { j, t -> toSearch[need[j]] = t }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("isrc", "${job.name}: no metadata from Deezer's catalogue (${e.message?.take(120)}): matching by name")
            }
        }
    }

    /**
     * What an exact copy of the multi sync [gid] may take off [dst], of [all], and which of those wait, if any do ([why] says it).
     * [bare]: this run found nothing there that the list has not.
     */
    private suspend fun exactCopy(
        job: SyncJob, dst: MusicProvider, targetId: String, gid: String, all: List<Track>, matchPolicy: MatchPolicy, bare: Boolean, declared: Int, listed: Int, why: MutableList<String>,
    ): Pair<List<Track>, Set<String>?> {
        var extra = all
        var waits: Set<String>? = null
        if (extra.isNotEmpty()) {
            val index = Matcher.TrackIndex(com.xlollx.songport.shared.NwayRestart.held(env, gid, matchPolicy))
            val (kept, go) = extra.partition { index.either(it, policy = matchPolicy) != null }
            if (kept.isNotEmpty()) env.log("engine", "${job.name}: ${kept.size} ${tracksWord(kept.size)} only on a service of this multi sync that never removes, kept: ${named(kept)}")
            extra = go
        }
        val silent = com.xlollx.songport.shared.NwayRestart.unanswered(env, gid)
        if ((silent.isNotEmpty() || job.unconfirmedExact) && extra.isNotEmpty()) {
            val known = com.xlollx.songport.shared.NwayRestart.knownRemoved(env, gid, job.target, extra, matchPolicy).mapTo(HashSet()) { it.id }
            val unsure = extra.mapNotNullTo(HashSet()) { t -> t.id.takeIf { it !in known } }
            waits = unsure
            if (silent.isNotEmpty()) why += str("note_multi_list_not_whole", unsure.size, silent.joinToString(", ") { Providers.byId(it.playlist.provider)?.displayName ?: it.playlist.provider })
            if (job.unconfirmedExact) why += str("note_multi_exact_unconfirmed", unsure.size, dst.displayName)
        }
        // Nothing of its own there, with the whole list known: from now on it is an exact copy like any other. Not when its own
        // songs are only out of [all] by another rule of this run (to review, kept by the service), or when it came back empty, or
        // when it counts more than it listed: the rest may be its own songs.
        if (bare && job.unconfirmedExact && silent.isEmpty() &&
            HiddenSongs.unnamed(counted(dst, targetId, declared, listed) - listed, dst.stillCounted(targetId)) == 0) confirmedExact(job)
        return extra to waits
    }

    /**
     * #95, before the search: of the saved matches of [toSearch] about to be added on [dst], a personal server, the ones it no longer has are
     * forgotten, their source ids go into [lostSaved], and the review's choices for them follow their songs. The server's last scan when it was read here, or null.
     */
    private suspend fun lostSavedMatches(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, dstKey: String, targetId: String, toSearch: List<Track>, lookAgain: Set<String>,
        dstLost: Map<String, Boolean>, goneNow: Map<String, GoneSongs.Word>, unlisted: Int, dstTracks: List<Track>, matchPolicy: MatchPolicy, lostSaved: MutableSet<String>,
    ): Long? {
        var scanned: Long? = null
        val saved = toSearch.mapNotNull { s -> store.cachedMatch(src.id, s.id, dstKey)?.let { s to it } }
        // Of those looked for again ([lookAgain]) it is known already which ids are gone.
        val knownLost = saved.filter { (s, id) -> s.id in lookAgain && id in dstLost && goneNow[id] == GoneSongs.Word.LOST }.mapTo(HashSet()) { it.second }
        val scans = if (saved.isEmpty()) null else runCatching { env.keyValues(LIBRARY_SCANS) }.getOrNull()
        val scanKey = "${job.id}>$dstKey"
        val seen = scans?.get(scanKey)?.toLongOrNull() ?: 0L
        val scan = if (scans == null) 0L else lastScan(dst).also { scanned = it }
        val found = if (scan > 0 && seen > 0 && scan != seen) {
            env.log("engine", "${job.name}: ${dst.displayName} scanned its library since this sync last looked: the ${saved.size} saved " +
                "${if (saved.size == 1) "match" else "matches"} about to be added checked one by one")
            LostMatches.lostAmong(env, dst, saved.map { it.second })?.let { lost ->
                if (lost.isEmpty()) store.putIdCheck(dst.id)
                LostMatches.Found(lost, false, minOf(saved.size, LostMatches.MAX_CHECKED))
            }.also { if (it != null) scans?.set(scanKey, scan.toString()) }
        } else {
            // The first look at this server's scans: noted, the next scan then counts.
            if (scan > 0 && seen == 0L) scans?.set(scanKey, scan.toString())
            LostMatches.check(env, dst, saved.map { it.second } - knownLost, force = unlisted > 0)
        }.let { f -> if (knownLost.isEmpty() || f?.reimported == true) f else LostMatches.Found(f?.lost.orEmpty() + knownLost, false, (f?.checked ?: 0) + knownLost.size) }
        if (found != null && found.lost.isNotEmpty()) {
            val gone = saved.filter { found.reimported || it.second in found.lost }
            // The user's choices in the review for those songs, read before they are forgotten with
            // them: each follows its song to the id the server gives it now ([carryChoices]).
            val choices = gone.mapNotNull { (s, id) -> choiceFor(job, src, dst, s)?.let { Triple(s, it, id) } }
            LostMatches.forget(env, dst, found)
            gone.mapTo(lostSaved) { it.first.id }
            carryChoices(job, src, dst, targetId, choices, dstTracks, found.lost, matchPolicy)
        }
        return scanned
    }

    /** Of the ids given, those that [p] has no more; null for a service that never gives its songs new ones. */
    private fun lostOn(p: MusicProvider): (suspend (List<String>) -> Set<String>?)? = if (p.losesIds) { ids -> LostMatches.lostAmong(env, p, ids) } else null

    /** The songs that are several tracks on [dst] ([PartsPlan]): those that it does not list, under the id they have now. */
    private suspend fun renewParts(parts: PartsPlan, dst: MusicProvider, targetId: String?, dstTracks: List<Track>, policy: MatchPolicy, listed: (String) -> Boolean) {
        parts.renew(dstTracks, listed, lostOn(dst)) { p ->
            val wanted = p.track()
            try {
                chosenAgain(dst, targetId, wanted, ReviewDecision(DecisionKind.MATCH, null, 0, chosen = Named(p.title, p.artist)), emptyList(), emptySet(), policy)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log("engine", "${dst.displayName}: \"${p.artist} – ${p.title}\", one of the tracks of a song, not looked for (${e.message?.take(120)})"); null
            }
        }
    }

    /** After the search: the songs that are several tracks take their place in the run, and what is to be said of them is said. */
    private fun placeParts(
        job: SyncJob, parts: PartsPlan, run: PartsPlan.Run, waiting: List<Track>, dst: MusicProvider,
        blocked: MutableSet<String>, unmatched: MutableList<Track>, uncertain: MutableList<MatchReview>, asked: MutableList<MatchReview>, notes: MutableList<String>,
    ) {
        val own = byThemselves(job, parts, run, dst, unmatched, notes)
        val before = unmatched.toList()
        if (!parts.none) placeKnown(job, parts, run, waiting + own, dst, blocked, unmatched, uncertain, asked, notes)
        noteOffers(job, dst, before, run.matched + run.presentLinks.values + run.addingLinks.values, run.out)
    }

    /**
     * The songs not found that are several tracks on the person's own server with every proof there ([PartsOffers.byItself]): taken
     * off [unmatched] and given to [parts], which adds what is missing of them with the rest of this run. Each is listed with an undo.
     */
    private fun byThemselves(job: SyncJob, parts: PartsPlan, run: PartsPlan.Run, dst: MusicProvider, unmatched: MutableList<Track>, notes: MutableList<String>): List<Track> {
        if (splitSongs.isEmpty() || !SongParts.offered(job)) return emptyList()
        val held = (run.matched + run.presentLinks.values + run.addingLinks.values + parts.taken()).toHashSet()
        val now = System.currentTimeMillis()
        val done = LinkedHashMap<String, PartsOffer>()
        val songs = ArrayList<Track>()
        for (s in unmatched.filter { it.kind.isEmpty() }.distinctBy { it.id }) {
            val split = splitSongs[versionKey(dst, s)]?.takeIf { PartsOffers.byItself(store.data.settings, dst.id, it) } ?: continue
            val key = FileStore.cacheKey(job.source.provider, s.id, side(dst.id, job))
            if (store.data.partsOffers[key]?.refused == true || store.hasDecision(job.source.provider, s.id, side(dst.id, job)) || split.tracks.any { it.id in held || run.blocks(it) || run.out?.invoke(it) == true }) continue
            held += split.tracks.map { it.id }
            val tracks = split.tracks.map(SongPart::of)
            parts.byItself(s, tracks, now)
            done[key] = PartsOffer(SongPart.of(s), tracks, split.tracks.map { it.trackNo }, now)
            songs += s
            env.log("engine", "${job.name}: \"$s\" is ${tracks.size} tracks on ${dst.displayName} (${tracks.joinToString(", ") { it.title }}, tracks ${split.tracks.joinToString(", ") { "${it.trackNo}" }} of \"${tracks.first().album}\"): every proof holds, put together by itself")
        }
        if (songs.isEmpty()) return songs
        val ids = songs.mapTo(HashSet()) { it.id }
        unmatched.removeAll { it.id in ids }
        store.appliedOffers(done, now)
        notes += ownNote(dst, songs)
        return songs
    }

    private fun placeKnown(
        job: SyncJob, parts: PartsPlan, run: PartsPlan.Run, waiting: List<Track>, dst: MusicProvider,
        blocked: MutableSet<String>, unmatched: MutableList<Track>, uncertain: MutableList<MatchReview>, asked: MutableList<MatchReview>, notes: MutableList<String>,
    ) {
        val left = parts.place(run, waiting) { dst.rehydrate(it) }
        left.blocked.mapTo(blocked) { it.id }
        for ((s, tracks) in left.gone) {
            val away = tracks.filter { it.id.isBlank() }
            env.log("engine", "${job.name}: \"$s\" is ${tracks.size} tracks on ${dst.displayName}, which no longer has ${away.joinToString(", ") { "\"${it.title}\"" }}: nothing added or removed for it")
            notes += str("note_parts_gone", s.title, away.joinToString(", ") { it.title }, dst.displayName)
            val main = run.presentLinks[s.id]
            if (main == null) unmatched += s else {
                val review = MatchReview(s, tracks.first { it.id == main }.track(), job.policy.reviewThreshold - 0.01, tracks.map { it.track() })
                uncertain.removeAll { it.source.id == s.id }
                uncertain += review
                asked += review
            }
        }
        if (run.whole) for ((id, off) in parts.takenOff) if (id !in run.told && parts.replaced.none { (old, now) -> now == id && old in run.told }) {
            notes += str("note_parts_taken_off", off.first.title.ifBlank { id }, dst.displayName, off.second.title)
            env.log("engine", "${job.name}: \"${off.first.title}\" was taken off ${dst.displayName}, the other tracks of \"${off.second}\" are there: the song stays, that track is not put back")
        }
        val (songs, tracks) = parts.counted(run)
        if (songs > 0) notes += str("note_parts_counted", dst.displayName, songs, tracks)
    }

    /** Makes the playlist [job] is to write to, which has none yet, with the source's name, text and cover: its id. */
    private suspend fun makeTarget(job: SyncJob, src: MusicProvider, srcPlaylistId: String, dst: MusicProvider, onProgress: (Progress) -> Unit): String {
        onProgress(Progress(Progress.Step.CREATE_TARGET))
        // The source's own name, description and cover travel with the playlist, where the source has them to give.
        val info = if (MusicProvider.isLibrary(srcPlaylistId)) null else runCatching { src.playlistInfo(env, srcPlaylistId) }.getOrNull()
        val srcName = job.source.playlistName.ifBlank { info?.name.orEmpty() }
        // No name given for the new playlist: the shared one's own name, read now (a link pasted
        // without a name resolves here), then whatever the sync is called.
        val name = job.target.playlistName.ifBlank { info?.name?.takeIf { it.isNotBlank() } ?: srcName.ifBlank { job.name } }
        // The source's text, without a sentence of ours it carries, and "Synced with Trackhop" after it (see Signature).
        val description = Signature.forNewTarget(env, dst, info?.description)
        val created = createOnce(dst, name, description, onProgress)
        Signature.noteCreated(env, dst, created.id, description)
        // From the stored job, not the one this run started with: whatever was changed meanwhile
        // (the card's colour, its schedule) stays; only what this step learnt is written.
        val stored = store.job(job.id) ?: job
        store.upsertJob(stored.copy(
            name = stored.name.ifBlank { name },
            source = stored.source.copy(playlistName = srcName),
            target = stored.target.copy(playlistId = created.id, playlistName = created.name),
            sourceCover = info?.imageUrl,
        ))
        // On the disk at once, not at the store's next write: a process closed right now would
        // forget the playlist it has just made, and the next run would make a second one.
        store.flush()
        // Covers on the services added in 1.18 wait for it (Features).
        val covers = job.copyCover && com.xlollx.songport.Features.coversOn(dst)
        val cover = info?.imageUrl ?: (if (covers) runCatching { src.playlists(env).firstOrNull { it.id == srcPlaylistId }?.imageUrl }.getOrNull() else null)
        if (covers && cover != null) runCatching { Covers.fetchJpeg(env, cover)?.let { dst.setPlaylistCover(env, created.id, it) } }
            .onFailure { env.log("engine", "cover not set: ${it.message?.take(120)}") }
        return created.id
    }

    /**
     * A song that is several tracks goes in whole or not at all: where the service refused one of its tracks ([rejected]), those this
     * run [added] for it are taken out again, where they can be, and the song itself is what was refused. Answers how many were taken out.
     */
    private suspend fun halfSongsOut(job: SyncJob, dst: MusicProvider, targetId: String, songs: List<com.xlollx.songport.model.WholeSong>, rejected: MutableMap<Track, String>, added: MutableList<Track>, alone: Set<String>): Int {
        var out = 0
        val all = LinkedHashMap(rejected)
        for (song in songs) {
            val refused = all.keys.filter { it.id in song.tracks }.ifEmpty { null } ?: continue
            val why = all.getValue(refused.first())
            // Still refused for the song that is that one track.
            refused.forEach { if (it.id !in alone) rejected.remove(it) }
            rejected[song.source] = why
            // One that another song needs stays.
            val half = added.filter { t -> t.id in song.tracks && store.sourcesMatchedTo(job.source.provider, side(dst.id, job), t.id).all { it == song.source.id } }
            val gone = if (half.isEmpty() || !dst.canRemoveTracks) emptyList() else try { removeEntries(dst, targetId, half) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log("engine", "${job.name}: ${named(half)} left on ${dst.displayName}, not removed: ${describe(e)}"); emptyList()
            }
            val ids = gone.mapTo(HashSet()) { it.id }
            added.removeAll { it.id in ids }
            out += ids.size
            env.log("engine", "${job.name}: ${dst.displayName} refused ${named(refused)}, one of the tracks of \"${song.source}\": the song is not added${if (ids.isEmpty()) "" else ", ${ids.size} taken out again"}")
        }
        return out
    }

    /** What was really [added] for songs done by themselves ([PartsOffer.added]), and the note of one that an earlier preview had found. */
    private fun ownAdded(job: SyncJob, dst: MusicProvider, targetId: String, songs: List<com.xlollx.songport.model.WholeSong>, added: List<Track>, started: Long, notes: MutableList<String>) {
        if (songs.isEmpty() || added.isEmpty()) return
        val ids = added.mapTo(HashSet()) { it.id }
        val mine = songs.mapNotNull { w -> w.tracks.filter { it in ids }.ifEmpty { null }?.let { w.source to it } }.associateBy { FileStore.cacheKey(job.source.provider, it.first.id, side(dst.id, job)) }
        val offers = store.data.partsOffers
        val first = mine.filterKeys { k -> offers[k]?.let { it.applied in 1 until started && targetId !in it.added } == true }.values.map { it.first }
        if (first.isNotEmpty()) ownNote(dst, first).let { if (it !in notes) notes += it }
        store.addedForOffers(targetId, mine.mapValues { it.value.second })
    }

    private fun ownNote(dst: MusicProvider, songs: List<Track>) =
        str("note_parts_by_itself", dst.displayName, songs.take(3).joinToString(", ") { it.title } + if (songs.size > 3) "…" else "", songs.size)

    /** The later copies of the tracks that the target lists twice and the source holds once ([present]: the target's track of each source one). */
    private fun secondCopies(job: SyncJob, srcTracks: List<Track>, present: Map<String, String>, dstTracks: List<Track>): List<Track> {
        val duplicates = ArrayList<Track>()
        val sourceCopies = HashMap<String, Int>()
        for (s in srcTracks) present[s.id]?.let { sourceCopies.merge(it, 1, Int::plus) }
        for ((id, copies) in dstTracks.groupBy { it.id }) {
            val keep = copies.first()
            if (copies.size < 2 || sourceCopies[id] != 1 || keep.itemId == null) continue
            duplicates += copies.drop(1).filter { it.itemId != null && it.itemId != keep.itemId }.distinctBy { it.itemId }
        }
        // A target that is mostly "duplicates" is a listing gone wrong (a page sent twice), not a playlist to repair.
        if (duplicates.size > 1 && duplicates.size * 4 >= dstTracks.size) {
            env.log("engine", "${job.name}: ${duplicates.size} of the ${dstTracks.size} entries of the target look like duplicates: left alone")
            duplicates.clear()
        }
        return duplicates
    }

    /** Of [removable], the ones like a track of [doubtful] (the same recording, name or a score that [policy] takes): each with the track it is most like, and how much. */
    private fun lookAlikes(
        doubtful: List<Track>, removable: List<Track>, policy: MatchPolicy, matchPolicy: MatchPolicy, words: (Track) -> Set<String>, normOf: (Track) -> Matcher.Norm, two: (Track, Track) -> Boolean,
    ): List<Triple<Track, Track, Double>> {
        val keys = removable.associate { it.id to Wanted.titleKey(it) }
        val alike = ArrayList<Triple<Track, Track, Double>>()
        for (s in doubtful) {
            val key = Wanted.titleKey(s)
            val mine = words(s)
            for (d in removable) {
                val sameIsrc = s.isrcNorm != null && s.isrcNorm == d.isrcNorm && Matcher.idTrusted(s, d)
                val sameName = keys[d.id] == key
                if (!sameIsrc && !sameName && words(d).none { it in mine }) continue
                if (two(s, d)) continue
                val sc = Matcher.scoreN(normOf(s), normOf(d), matchPolicy)
                if (sameIsrc || sameName || maxOf(sc, Matcher.weigh(normOf(s), normOf(d), matchPolicy)) >= policy.acceptThreshold) alike += Triple(s, d, sc)
            }
        }
        // One song for each source track, the closest first.
        val taken = HashSet<String>()
        val given = HashSet<String>()
        val out = ArrayList<Triple<Track, Track, Double>>()
        for ((s, d, sc) in alike.sortedByDescending { it.third }) {
            if (d.id in given || s.id in taken) continue
            taken += s.id
            given += d.id
            out += Triple(s, d, sc)
        }
        return out
    }

    /**
     * Of [off], the pair's songs that left the playlist of [dst], a personal server, the ones it no longer has or has again (their
     * source ids), to be looked for there once more, and what it says of each song. Those it lost go into [dstLost].
     */
    private suspend fun lookedForAgain(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, dstKey: String, off: List<Track>, linkedFromSrc: Map<String, List<String>>, dstLost: MutableMap<String, Boolean>,
    ): Pair<Set<String>, Map<String, GoneSongs.Word>> {
        val lookAgain = HashSet<String>()
        val words = GoneSongs.ask(env, dst, off.flatMap { linkedFromSrc.getValue(it.id) }, ::endsLookups)
        for (s in off) {
            val ids = linkedFromSrc.getValue(s.id)
            val word = GoneSongs.of(ids, words)
            if (word == GoneSongs.Word.LOST) for (id in ids) dstLost.putIfAbsent(id, false)
            val back = word == GoneSongs.Word.HAS && ids.all { it in dstLost }
            if (word == GoneSongs.Word.LOST || back) lookAgain += s.id
            // Back under the id it had: that match again, forgotten when it went.
            if (back) ids.first { words[it] == GoneSongs.Word.HAS }.let { store.putMatches(mapOf(FileStore.cacheKey(src.id, s.id, dstKey) to it), auto = true) }
        }
        if (lookAgain.isNotEmpty()) env.log("engine", "${job.name}: ${lookAgain.size} ${tracksWord(lookAgain.size)} gone from the playlist with its song on ${dst.displayName}, not removed by anybody: looked for there again")
        return lookAgain to words
    }

    /**
     * What a pair's run learnt of the target's songs that left the source: the ones still to remove or to ask about ([extra]), of
     * those the ones the source's service no longer has ([gone]; [before], how many of them an earlier run told of), and how many are not confirmed.
     * [notAsked]: left where they are, as the question failed.
     */
    private class GoneTold(val extra: List<Track>, val gone: List<Track>, val before: Int, val unconfirmed: Int, val notAsked: Int = 0)

    /** Asks [src] about the songs of [all] that left it ([asSongs]: the source ids of each; those of [waits] wait already). The ones it no longer has go into [srcLost]. */
    private suspend fun goneFromService(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, listedId: String, all: List<Track>, waits: Set<String>, asSongs: (Track) -> List<String>, allSourceIds: Set<String>,
        lostBefore: (Track) -> Boolean, srcLost: MutableMap<String, Boolean>, srcLikes: com.xlollx.songport.providers.LikedCount?, srcSkipped: Set<String>,
    ): GoneTold {
        var extra = all
        var unconfirmed = extra.size
        var goneThere = emptyList<Track>()
        var goneTold = 0
        var notAsked = 0
        val likes = job.source.playlistId == MusicProvider.LIKED_ID
        if (src.id != com.xlollx.songport.shared.SharedProvider.ID && extra.isNotEmpty()) {
            val (before, others) = extra.filter { it.id !in waits }.partition(lostBefore)
            goneTold = before.count { d -> asSongs(d).all { srcLost[it] == true } }
            fun left(d: Track) = asSongs(d).filter { it !in allSourceIds }
            // A streaming service's likes are looked up below, each by itself.
            val words = if (others.isEmpty() || likes && !GoneSongs.isServer(src)) emptyMap() else GoneSongs.ask(env, src, others.flatMap(::left), ::endsLookups)
            val word = if (words.isEmpty()) emptyMap() else others.associate { it.id to GoneSongs.of(left(it), words) }
            val lost = others.filter { word[it.id] == GoneSongs.Word.LOST }
            (before + lost).flatMap(::left).associateWithTo(srcLost) { true }
            val silent = if (GoneSongs.isServer(src)) others.filter { word[it.id] == GoneSongs.Word.UNSAID } else emptyList()
            goneThere = before + lost + silent
            val later = others.filter { word[it.id] == GoneSongs.Word.LATER }
            if (later.isNotEmpty()) {
                extra = extra - later.toSet()
                env.log("engine", "${job.name}: ${later.size} ${tracksWord(later.size)} gone from ${src.displayName}'s playlist not looked up yet (more than ${GoneSongs.ASKED_PER_RUN} in a run), not removed from ${dst.displayName} before the next run: ${named(later)}")
            }
            val silentNow = others.filter { word[it.id] == GoneSongs.Word.FAILED }
            if (silentNow.isNotEmpty()) {
                notAsked = silentNow.size
                extra = extra - silentNow.toSet()
                env.log("engine", "${job.name}: ${silentNow.size} ${tracksWord(silentNow.size)} gone from ${src.displayName}'s playlist, and the question whether it still has them failed: not removed from ${dst.displayName}, asked again by the next run: ${named(silentNow)}")
            }
            unconfirmed = extra.size
        }
        if (likes && extra.size > goneThere.size) {
            // An entry counted with no id could be any of the gone songs: then none is confirmed.
            val counted = srcLikes != null && srcLikes.skipped.none { it.id.isBlank() }
            val checked = goneLikes(job, src, dst, listedId, extra - goneThere.toSet(), { d -> asSongs(d).filter { it !in allSourceIds } }, srcSkipped, counted)
            checked.third.flatMap { d -> asSongs(d).filter { it !in allSourceIds } }.associateWithTo(srcLost) { true }
            goneThere = goneThere + checked.third
            extra = checked.first + goneThere
            unconfirmed = checked.second
        }
        return GoneTold(extra, goneThere, goneTold, unconfirmed, notAsked)
    }

    /**
     * The lines a run says about what the blocklist kept out ([blocked]) and, with "Only clean" /
     * "Only explicit", about the songs the target has only in the other version ([noVersion]) or a
     * target that marks no song either way.
     */
    private fun filterNotes(job: SyncJob, dst: MusicProvider, blocked: Int, noVersion: Collection<Track>): List<String> {
        val out = ArrayList<String>()
        if (blocked > 0) {
            out += str("note_blocked", blocked)
            env.log("engine", "${job.name}: $blocked ${tracksWord(blocked)} on the blocklist, not added")
        }
        if (noVersion.isNotEmpty()) {
            out += str(if (job.policy.explicit > 0) "note_no_explicit_version" else "note_no_clean_version", noVersion.size, dst.displayName, named(noVersion, 5))
            env.log("engine", "${job.name}: ${noVersion.size} ${tracksWord(noVersion.size)} only in the other version on ${dst.displayName}: ${named(noVersion)}")
        }
        if (job.policy.versionOnly && dst.id in versionLooked && dst.id !in versionMarked) out += str("note_version_unmarked", dst.displayName)
        return out
    }

    /**
     * How many tracks the last good run of [job] left on [targetId], when [now] is far below it (under
     * half, from [SHRINK_MIN] tracks up); 0 otherwise. A listing read in part (a page the service did
     * not send, an answer in a new layout) looks like an emptied playlist: every source track would
     * be added again, thousands of writes the service may hold against the account.
     */
    private fun shrunkFrom(job: SyncJob, targetId: String, now: Int): Int {
        val last = lastGoodRun(job, targetId) ?: return 0
        val expected = last.targetCount + last.added - last.removed
        return if (expected >= SHRINK_MIN && now * 2 < expected) expected else 0
    }

    /** The last run of [job] that wrote [targetId] and ended well, the scale of the size check. */
    private fun lastGoodRun(job: SyncJob, targetId: String): SyncReport? =
        store.data.reports.firstOrNull { it.jobId == job.id && !it.partial && it.error == null && it.targetId == targetId }

    /** What [readTarget] made of a target far smaller than the last run left it. */
    private class TargetCheck {
        /** Its server's library changed: the playlist lost entries with their songs' old ids ([libraryChanged]). */
        var libraryChanged = false
        /** Such a playlist let through by the user's confirmation: the run rebuilds it in the source's order. */
        var rebuild = false
        /** It was read a second time already. */
        var again = false
        /** Far smaller, and the user said to run anyway (or is asked to, in the preview): what is missing is added. */
        var anyway = false
    }

    /** One side as this run goes by it: what it lists, how many songs its service counts (-1: not known), whether it was read twice, and what a target is known to hold ([TargetSongs]). */
    private class Side(val tracks: List<Track>, val declared: Int, val again: Boolean, val songs: TargetSongs? = null)

    private suspend fun readSource(
        job: SyncJob, src: MusicProvider, playlistId: String, declared: Int, follows: Boolean, interactive: Boolean,
        onWait: (ServiceReads.Reader?) -> Unit, onProgress: (Progress) -> Unit,
    ): Side {
        val first = listing(job, src, interactive, onWait) { patient(onProgress, src) { src.tracks(env, playlistId) } }
        return if (follows) agreed(job, src, playlistId, first, declared, interactive, onWait, onProgress) else Side(first, declared, false)
    }

    /** [first], or where it does not agree with the count [declared] one more reading, unless that one disagrees more. */
    private suspend fun agreed(
        job: SyncJob, p: MusicProvider, playlistId: String, first: List<Track>, declared: Int, interactive: Boolean,
        onWait: (ServiceReads.Reader?) -> Unit, onProgress: (Progress) -> Unit,
    ): Side {
        val by = disagrees(p, playlistId, declared, first)
        // Read twice before, and it was off by as many: that is how the playlist is, until it is off by another number.
        val known = env.keyValues(KNOWN_GAPS)
        val key = FileStore.sideKey(p.id, playlistId)
        fun note(off: Int) { if (!interactive && (known[key]?.toIntOrNull() ?: 0) != off) known[key] = off.toString() }
        if (by == 0) return Side(first, declared, false).also { note(0) }
        if (known[key] == by.toString()) return Side(first, declared, false)
        val why = "lists ${first.size} ${tracksWord(first.size)} and counts ${first.size + by}"
        val (again, now) = readAgain(job, p, playlistId, declared >= 0, why, interactive, onWait, onProgress) ?: return Side(first, declared, true)
        val count = if (now < 0) declared else now
        val left = disagrees(p, playlistId, count, again)
        note(left)
        return Side(if (kotlin.math.abs(left) <= kotlin.math.abs(by)) again else first, count, true)
    }

    /** What a run would add by a listing of its target: songs matched before ([matched], their ids there), and whether there are any never matched nor searched in vain. */
    private class Lacking(val matched: Set<String>, val others: Boolean)

    private fun lacking(src: MusicProvider, dst: MusicProvider, dstKey: String, targetId: String, srcTracks: List<Track>, policy: MatchPolicy, listed: List<Track>): Lacking {
        val ids = listed.mapTo(HashSet()) { it.id }
        // There under another id, or known to be there and never listed: not to be added.
        val index by lazy { Matcher.TrackIndex(listed) }
        val off = srcTracks.map { it to store.cachedMatch(src.id, it.id, dstKey) }
            .filter { (s, id) -> id !in ids && (id == null || !store.isPresentUnlisted(dst.id, targetId, id)) && index.either(s, policy = policy.copy(explicitOnly = false)) == null }
        return Lacking(off.mapNotNullTo(HashSet()) { it.second }, off.any { (s, id) -> id == null && !store.cachedMiss(src.id, s.id, dstKey) })
    }

    /** The target of [job], read once more where its listing cannot be all of it and that can change what is added. */
    private suspend fun readTargetWhole(
        job: SyncJob, dst: MusicProvider, targetId: String, count: Int, created: Boolean, follows: Boolean, unattended: Boolean, interactive: Boolean,
        notes: MutableList<String>, check: TargetCheck, onWait: (ServiceReads.Reader?) -> Unit, onProgress: (Progress) -> Unit,
        lacking: (List<Track>) -> Lacking,
    ): Side {
        val side = FileStore.sideKey(dst.id, targetId)
        val remembers = remembers(job, dst, targetId)
        if (created) {
            if (remembers && !interactive) store.putTargetSongs(job.id, TargetSongs(side))
            return Side(emptyList(), count, false)
        }
        val first = listing(job, dst, interactive, onWait) { readTarget(job, dst, targetId, onProgress, unattended, interactive, notes, count, check) }
        if (follows && !check.again) return agreed(job, dst, targetId, first, count, interactive, onWait, onProgress)
        if (!remembers) return Side(first, count, check.again)
        var tracks = first
        var declared = count
        fun more(): Int {
            val all = maxOf(declared, dst.leftOut(targetId).let { if (it > 0) tracks.size + it else -1 })
            // A count behind the listing says nothing of what the listing lacks.
            return if (all < 0) -1 else (all - dst.ownFiles(targetId).size - tracks.size).coerceAtLeast(-1)
        }
        fun ids() = tracks.mapTo(HashSet()) { it.id }
        val lacks = lacking(first)
        var known = store.targetSongs(job.id)?.takeIf { it.side == side } ?: TargetSongs(
            side, unsure = true,
            ids = PlaylistHistory.versions(env, dst.id, targetId).lastOrNull()?.second?.mapTo(HashSet()) { it.id }
                // A sync of before 2.6.0 most likely put there what its songs are matched to. Not where its last run left songs for the next one.
                ?: if (job.lastRunEpoch == 0L || FileStore.listedReport(store.data, job)?.unfinished != false) emptySet() else ids() + lacks.matched,
        )
        // Those this app left out while it wrote the playlist again are not there.
        dst.neverWritten(env, targetId).let { if (it.isNotEmpty()) known = known.without(it) }
        val gone = known.missed(lacks.matched)
        val short = HiddenSongs.unnamed(more(), dst.stillCounted(targetId))
        // Only where it can change what is added: a listing that lacks nothing the source has is long enough.
        if (!check.again && (gone > 0 || short > known.hidden.gap && (lacks.matched.isNotEmpty() || lacks.others))) {
            val why = "lists ${first.size} ${tracksWord(first.size)}" + (if (count < 0) "" else " and counts $count") +
                if (gone > 0) ", without $gone ${tracksWord(gone)} of the source that ${if (gone == 1) "was" else "were"} there before" else ""
            readAgain(job, dst, targetId, count >= 0, why, interactive, onWait, onProgress)?.let { (again, now) ->
                // Two readings may lack two different pages: what either of them has is there.
                val (most, other) = if (again.size >= first.size) again to first else first to again
                val has = most.mapTo(HashSet()) { it.id }
                tracks = most + other.filter { it.id !in has }
                if (now >= 0) declared = now
            }
        }
        val songs = known.read(more(), dst.stillCounted(targetId), ids(), clock())
        if (!interactive) store.putTargetSongs(job.id, songs)
        // Not where the user saw that it lists far fewer songs, and runs it anyway: then what is missing is added.
        return Side(tracks, declared, true, songs.takeIf { !check.anyway })
    }

    private fun waitsNote(job: SyncJob, dst: MusicProvider, songs: Collection<Track>, listed: Int, declared: Int): String {
        env.log("engine", "${job.name}: ${songs.size} ${tracksWord(songs.size)} that ${dst.displayName} held and does not list now (it lists $listed, " +
            "${if (declared < 0) "gives no count" else "counts $declared"}): not added again yet: ${named(songs)}")
        return if (declared > listed) str("note_adds_wait_listing", songs.size, dst.displayName, listed, declared) else str("note_adds_wait_uncounted", songs.size, dst.displayName)
    }

    /** By how many songs [declared] is off from [listed], beside those the connector itself says it left out; 0 where there is no count. */
    private suspend fun disagrees(p: MusicProvider, playlistId: String, declared: Int, listed: List<Track>): Int {
        val songs = listed.count { !OwnFiles.isOwn(it.id) }
        if (playlistId == MusicProvider.LIKED_ID) return likedCount(p)?.let { it.total - it.skipped.size - songs } ?: 0
        return if (declared < 0) 0 else declared - songs - p.leftOut(playlistId) - p.unlisted(playlistId)
    }

    /**
     * [playlistId] once more, as its service gives it now and not as a connector kept it, with its count (-1: none).
     * Null when that reading fails: the first one stands. [why]: what the first one was like, for the log.
     */
    private suspend fun readAgain(
        job: SyncJob, p: MusicProvider, playlistId: String, counts: Boolean, why: String, interactive: Boolean,
        onWait: (ServiceReads.Reader?) -> Unit, onProgress: (Progress) -> Unit,
    ): Pair<List<Track>, Int>? {
        env.log("engine", "${job.name}: ${p.displayName} $why: reading it again")
        kotlinx.coroutines.delay(shrinkRereadMs)
        return try {
            withContext(MusicProvider.FreshRead) {
                val count = if (!counts || MusicProvider.isLibrary(playlistId)) -1 else p.playlists(env).firstOrNull { it.id == playlistId }?.trackCount ?: -1
                listing(job, p, interactive, onWait) { patient(onProgress, p) { p.tracks(env, playlistId) } } to count
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: ${p.displayName} not read again: ${e.message?.take(120)}")
            null
        }
    }

    /**
     * Whether what [job]'s target holds is remembered ([TargetSongs]): a playlist of a service with an account, for a sync that has no
     * common state of its own ([com.xlollx.songport.data.PairState]): an exact copy of a multi sync has none. Not a server whose songs change ids, where one not listed is looked for again
     * (#95), nor the liked songs and the like, which take a song once.
     */
    private fun remembers(job: SyncJob, dst: MusicProvider, targetId: String): Boolean =
        dst.requiresAuth && !dst.losesIds && !job.starsOnly && !MusicProvider.isLibrary(targetId) && !dst.isLikes(targetId) &&
            !(!job.archive && job.twoWayRemovals && (job.linkedJobId?.let { store.job(it) }?.twoWayRemovals == true || com.xlollx.songport.shared.Nway.keepsMine(env, job)))

    /**
     * The target's tracks, read once more when the listing is far smaller than the last run left it
     * ([shrunkFrom]). Still that small, a run stops before writing anything, unless the user saw it in
     * the preview and ran anyway; the preview itself goes on and says it ([SyncPlan.targetShrunkFrom]).
     */
    private suspend fun readTarget(
        job: SyncJob, dst: MusicProvider, targetId: String, onProgress: (Progress) -> Unit,
        unattended: Boolean, interactive: Boolean, notes: MutableList<String>, declared: Int = -1,
        check: TargetCheck = TargetCheck(),
    ): List<Track> {
        val first = patient(onProgress, dst) { dst.tracks(env, targetId) }
        val expected = shrunkFrom(job, targetId, first.size)
        if (expected == 0) return first
        env.log("engine", "${job.name}: ${dst.displayName} lists ${first.size} tracks, the last run left $expected: reading it again")
        kotlinx.coroutines.delay(shrinkRereadMs)
        check.again = true
        val second = patient(onProgress, dst) { withContext(MusicProvider.FreshRead) { dst.tracks(env, targetId) } }
        val best = if (second.size >= first.size) second else first
        if (shrunkFrom(job, targetId, best.size) == 0) return best
        // A server whose ids change (#95) counts entries that lead to no song since a rescan and lists
        // only the others: the listing is whole, the rest are entries to repair, not a page left out.
        if (dst.losesIds && declared > best.size) {
            env.log("engine", "${job.name}: ${dst.displayName} counts $declared entries and lists ${best.size}: the others lead to no song any more")
            return best
        }
        // Not a page left out: the server's library changed (files moved, renamed, converted) and the
        // playlist's entries went with the old ids. Said so; running anyway rebuilds it.
        val changed = libraryChanged(job, dst, targetId, best.size)
        check.libraryChanged = changed
        // All gone, or in part (some left): the words differ, the rebuild is the same. At least
        // SHRINK_MIN / 2 are gone here, so the count is never one.
        val changedText = if (best.isEmpty()) str("error_target_library_changed", dst.displayName)
            else str("error_target_library_changed_part", dst.displayName, expected - best.size)
        check.anyway = true
        if (interactive) {
            notes += if (changed) changedText else str("note_target_shrunk", dst.displayName, best.size, expected)
            return best
        }
        if (!unattended && store.takeTargetShrinkConfirmation(job.id)) {
            env.log("engine", "${job.name}: ${best.size} tracks on ${dst.displayName} instead of $expected, run anyway as confirmed in the preview" +
                if (changed) ": rebuilt in the source's order" else "")
            check.rebuild = changed
            return best
        }
        env.log("engine", "${job.name}: stopped, ${dst.displayName} lists ${best.size} tracks twice, the last run left $expected; nothing written")
        if (changed) throw TargetShrunkException(changedText, expected, emptied = true)
        throw TargetShrunkException(str("error_target_shrunk", dst.displayName, best.size, expected), expected)
    }

    /**
     * A personal server whose ids change, listing far fewer of the playlist's entries than the last
     * run left: its library changed and the entries went with the songs' old ids, when it lists none
     * at all, or when it says it scanned its library ([MusicProvider.lastScan]) after that run started
     * (files converted, renamed, moved). Without a newer scan a short listing stays a suspect answer.
     */
    private suspend fun libraryChanged(job: SyncJob, dst: MusicProvider, targetId: String, listed: Int): Boolean {
        if (!dst.losesIds) return false
        if (listed == 0) return true
        val since = lastGoodRun(job, targetId)?.startedEpoch ?: return false
        return lastScan(dst) > since
    }

    /**
     * A whole listing on [p], noted in [ServiceReads] when its connector reads one playlist at a time:
     * a wait behind another sync's read is passed to [onWait] and logged once.
     */
    private suspend fun <T> listing(job: SyncJob, p: MusicProvider, interactive: Boolean, onWait: (ServiceReads.Reader?) -> Unit, block: suspend () -> T): T {
        var logged = false
        val me = ServiceReads.Reader(job.id, job.name, p.displayName, System.currentTimeMillis())
        return ServiceReads.reading(p.readGate, me, { r ->
            if (r != null && !logged) {
                logged = true
                val secs = (System.currentTimeMillis() - r.since) / 1000
                env.log("engine", "${if (interactive) "preview of " else ""}${job.name}: waiting for \"${r.jobName}\", reading ${r.service} for ${secs}s (one read at a time there)")
            }
            onWait(r)
        }, block)
    }

    /** The songs [SyncPlan.ignored] counts, by name: those of [all] that never reached [searched], then those [here] ignored [from] another playlist of the group. */
    private fun keptOutSongs(all: List<Track>, searched: List<Track>, here: Set<String>, from: Map<String, String>): List<KeptOutSong> {
        val ids = searched.mapTo(HashSet()) { it.id }
        fun named(t: Track) = Track(id = t.id, title = t.title, artists = t.artists, artistCredit = t.artistCredit)
        return (all.asSequence().filter { it.id !in ids }.map { KeptOutSong(named(it)) } + searched.asSequence().filter { it.id in here }.map { KeptOutSong(named(it), from[it.id]) })
            .take(MAX_LISTED).toList()
    }

    /** Anteprima quando la destinazione non esiste ancora: si cerca tutto, non si crea niente. */
    private suspend fun previewWithoutTarget(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, srcTracks: List<Track>,
        ignored: Int, notes: List<String>, onProgress: (Progress) -> Unit, block: Blocklist.Checker, trail: com.xlollx.songport.data.SearchTrail, parts: PartsPlan,
    ): SyncPlan {
        val toAdd = LinkedHashMap<String, Track>()
        val unmatched = ArrayList<Track>()
        val blocked = LinkedHashSet<String>()
        val noVersion = LinkedHashMap<String, Track>()
        // Stars only (#102): the rated songs are the ones to look for, each with the match its stars go to.
        val rated = ArrayList<Pair<Track, Track>>()
        val looked = if (!job.starsOnly) srcTracks else srcTracks.map { withComputedRating(job, it) }
            .filter { it.kind.isEmpty() && (it.rating > 0 || it.albumRating > 0) }
        val wanted = looked.filterTo(ArrayList()) { s -> !block.blocks(s).also { if (it) blocked += s.id } }
        if (!job.starsOnly) renewParts(parts, dst, null, emptyList(), job.policy) { false }
        val several = if (job.starsOnly) emptyList() else parts.takeOff(wanted)
        val addingLinks = HashMap<String, String>()
        wanted.forEach { otherVersionOnly.remove(versionKey(dst, it)) }
        val uncertain = ArrayList<MatchReview>()
        val newCache = HashMap<String, String>()
        val quota = ArrayList<String>()
        var daily: DailyStop? = null
        // Kept as it goes and when the preview is left half way: the sync then starts from what was found.
        try {
            val stopped = searchMissing(src, dst, null, wanted, job.policy, onProgress, sameAccount(job, src, dst), onDailyLimit = { limit, next -> daily = dailyStop(job, limit, next) }, trail = trail) { s, found, score ->
                if (found != null && block.blocks(found)) blocked += s.id
                else if (found != null && Matcher.otherVersion(found, job.policy) && !store.hasDecision(src.id, s.id, dst.id)) noVersion[s.id] = s
                else if (found != null) {
                    if (job.starsOnly) rated += s to found else { toAdd[found.id] = found; addingLinks[s.id] = found.id }
                    // Unsure matches stay out of the cache: the run reviews them unless the preview settles them.
                    if (score != null && score < job.policy.reviewThreshold) uncertain += MatchReview(s, found, score)
                    else {
                        newCache[FileStore.cacheKey(src.id, s.id, dst.id)] = found.id
                        trail.found(FileStore.cacheKey(src.id, s.id, dst.id), found.id)
                        if (newCache.size % 25 == 0) store.putMatches(HashMap(newCache), auto = true)
                    }
                } else if (onlyOtherVersion(dst, s, job.policy)) noVersion[s.id] = s else unmatched += s
            }
            // The day's quota ran out: said in the preview, and the whole answer when nothing was looked up.
            if (stopped != null && daily != null) {
                if (toAdd.isEmpty() && rated.isEmpty() && unmatched.isEmpty()) throw ProviderException(stopped)
                quota += stopped
            }
        } finally {
            store.putMatches(newCache, auto = true)
        }
        val said = ArrayList<String>()
        placeParts(job, parts, PartsPlan.Run(HashMap(), addingLinks, HashSet(), newCache, toAdd, { false }, { _, _ -> false }, emptySet(), { toAdd[it.id] = it }, { block.blocks(it) }), several, dst, blocked, unmatched, uncertain, ArrayList(), said)
        return SyncPlan(
            targetPlaylistId = "", sourceCount = looked.size, alreadyPresent = 0, rated = rated,
            toAdd = toAdd.values.toList(), toRemove = emptyList(), unmatched = unmatched,
            ignored = ignored, uncertain = uncertain, notes = notes + said + quota + filterNotes(job, dst, blocked.size, noVersion.values),
            newMatches = newCache, targetCreated = false,
            blocked = blocked.size, noVersion = noVersion.values.toList(), dailyStop = daily,
        )
    }

    /**
     * Cerca sulla destinazione i brani mancanti, usando la cache quando c'e'. Le ricerche vanno in
     * parallelo dove il servizio lo tollera (vedi [MusicProvider.searchParallelism]); i risultati
     * sono consegnati nell'ordine di origine.
     *
     * @return null se ha finito, altrimenti il motivo per cui si e' fermata prima (errore sistemico:
     * limiti di richieste, sessione scaduta). I brani non cercati non vengono consegnati.
     */
    /** Un semaforo per servizio di destinazione, condiviso da tutte le istanze del motore nel processo. */
    private companion object {
        val SPOTIFY_IDS = setOf("spotify", "spotify_bridge")
        val searchSlots = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Semaphore>()
        /** One half at a time per two-way pair with removals ([FileStore.pairKey]). */
        val pairLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
        /** The syncs with a run going on in this process, and how many: an undo ([undoOffer]) waits for none of them. */
        val running = java.util.concurrent.ConcurrentHashMap<String, Int>()
        /** Target listings being read ahead for a review ([prefetchEntries]). */
        val prefetching: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }

    /**
     * [s]'s id on [dst] when the file it comes from was exported from that service ([Track.idOn]). Never for a
     * server of one's own: the same number is another song on another server, or on this one after its library was
     * made anew. Nor where the version matters ("Only clean"): the id says nothing of it.
     */
    private fun exactId(s: Track, dst: MusicProvider, targetId: String?, policy: MatchPolicy): String? {
        val on = s.idOn ?: return null
        val service = FileStore.family(dst.id)
        if (Wanted.isServer(dst.id) || s.kind.isNotEmpty() || MusicProvider.libraryKind(targetId) != null || policy.versionOnly) return null
        return on.substringAfter(':').takeIf { it.isNotBlank() && on.substringBefore(':') == service }
    }

    private suspend fun searchMissing(
        src: MusicProvider, dst: MusicProvider,
        /** Where the tracks go ([MusicProvider.searchFor]); null for a playlist still to be made. */
        targetId: String?,
        toSearch: List<Track>, policy: MatchPolicy,
        onProgress: (Progress) -> Unit,
        /** Source and target on the same account ([sameAccount]): each track is its own match. */
        direct: Boolean = false,
        /** The server's last library scan ([lastScan]) when the caller read it already: not asked again. */
        scanned: Long? = null,
        /** Told when it stopped on a quota of the day, with the first song left. */
        onDailyLimit: (DailyLimit, Track) -> Unit = { _, _ -> },
        /** Told of each song missed, as it is missed. */
        trail: com.xlollx.songport.data.SearchTrail? = null,
        onResult: (Track, Track?, Double?) -> Unit,
    ): String? {
        val parallel = dst.searchParallelism.coerceIn(1, 8)
        val dstKey = FileStore.matchTarget(dst.id, targetId)
        var consecutiveErrors = 0
        var errors = 0
        var searchedHere = 0
        var done = 0
        var waits = 0
        var blockWaits = 0
        var sinceWait = 0
        // The pace the service tolerates. A service that answers 429 gets its own pace: the wait
        // alone is not enough, because the next attempt at the same speed gets the same answer.
        // So the gap grows on every refusal and relaxes again as the service answers.
        val baseSpacing = dst.searchSpacingMs
        val spacing = java.util.concurrent.atomic.AtomicLong(baseSpacing)
        val chunks = toSearch.chunked(parallel)
        var ci = 0
        val startedAt = System.currentTimeMillis()
        var searched = 0
        var takenAsIs = 0
        // Ricerche finite senza esito in questa esecuzione: ricordate, cosi' una ripresa o il giro di
        // domani non le ripetono (le "non trovate" altrimenti si ricercavano ogni volta).
        val misses = ArrayList<String>()
        fun saveMisses() { store.putMisses(misses); misses.clear() }
        // A personal server that scanned its library since a song was missed there may have it now
        // (#103): asked once, only when something was missed before; a failure keeps the misses.
        val scannedAt = if (!direct && Wanted.isServer(dst.id) && toSearch.any { store.cachedMiss(src.id, it.id, dstKey) }) scanned ?: lastScan(dst) else 0L
        // How each track found its match, for one line of the log when the search ends or stops.
        val tally = MatchTally()
        fun logTally() { tally.line()?.let { env.log("engine", "${dst.displayName}: $it") }; ruleChanges.close(dst.displayName) }
        // The service said not to ask again ([com.xlollx.songport.model.NoRetry], #2311): no more searches
        // in this run, but the songs matched before (saved matches, the same account) still go on, and
        // the ones left unsearched wait for the next run (never "not found").
        var stoppedBy: String? = null
        var leftUnsearched = 0
        while (ci < chunks.size) {
            val chunk = chunks[ci]
            // The phone says the internet is gone (the system, not a guess): no more searches that could
            // only fail one by one; nothing has been changed yet, the run stops as offline and starts again.
            if (NetError.knownOffline() && dst.serviceId != LocalFilesProvider.serviceId) {
                saveMisses()
                throw java.net.UnknownHostException("no internet connection")
            }
            // Cosa si sta cercando adesso: la scheda e la notifica lo mostrano, cosi' non sembra fermo.
            onProgress(Progress(Progress.Step.MATCHING, done, toSearch.size, chunk.first().let { listOfNotNull(it.artists.firstOrNull(), it.title).joinToString(" – ") }))
            // Esito per brano: (trovato, punteggio); punteggio null = preso dalla cache, mai "incerto".
            val results: List<Result<Pair<Track?, Double?>>> = coroutineScope {
                chunk.map { s ->
                    async {
                        // "Only clean" / "Only explicit": a match of before may be the other version (a cached id
                        // says nothing of it), so it is searched again; one the user chose stays theirs.
                        val cached = store.cachedMatch(src.id, s.id, dstKey)?.takeUnless { store.autoRevision(FileStore.cacheKey(src.id, s.id, dstKey)) == Matcher.OPEN_REVISION || policy.versionOnly && !store.hasDecision(src.id, s.id, dstKey) }
                        if (direct && s.id.isNotBlank()) {
                            // Source and target on the same account: the track is the source's own, nothing to search.
                            Result.success<Pair<Track?, Double?>>(s.copy(itemId = null) to null)
                        } else if (cached != null) {
                            // Abbinato in passato (o confermato a mano): lo aggiungiamo senza ripetere la ricerca.
                            Result.success<Pair<Track?, Double?>>(dst.rehydrate(s.copy(id = cached, uri = null, itemId = null)) to null)
                        } else if (exactId(s, dst, targetId, policy) != null) {
                            // A playlist file exported from this very service: it says which song it is, nothing to search.
                            Result.success<Pair<Track?, Double?>>(dst.rehydrate(s.copy(id = exactId(s, dst, targetId, policy)!!, uri = null, itemId = null)) to null)
                        } else if (store.cachedMiss(src.id, s.id, dstKey, scannedAt)) {
                            // Cercato da poco senza esito: resta "non trovato" senza interrogare il servizio.
                            Result.success<Pair<Track?, Double?>>(null to MISS_SCORE)
                        } else if (stoppedBy != null) {
                            Result.success<Pair<Track?, Double?>>(null to UNSEARCHED_SCORE)
                        } else {
                            // Slot condivisi fra le sync in corso verso lo stesso servizio: due sync insieme
                            // non raddoppiano la pressione, se la dividono.
                            val slots = searchSlots.getOrPut(dst.id) { kotlinx.coroutines.sync.Semaphore(parallel) }
                            slots.withPermit {
                                runCatching {
                                    val first = askedFirst?.takeIf { it.first == versionKey(dst, s) }
                                    if (first != null) { askedFirst = null; first.second } else searchScored(dst, targetId, s, policy, exclude = store.notTheSong(src.id, s.id, dst.id))
                                }.map { it?.track to it?.score }
                                    .also { val gap = spacing.get(); if (gap > 0) kotlinx.coroutines.delay(gap) }
                            }
                        }
                    }
                }.awaitAll()
            }
            // Il servizio chiede una pausa (403/429 dopo molte ricerche): e' un limite suo, non un
            // guasto. Si aspetta in modo visibile, sempre piu' a lungo, e si riprova lo stesso gruppo.
            val noRetry = results.firstNotNullOfOrNull { r -> (r.exceptionOrNull() as? ProviderException)?.takeIf { it.cause is com.xlollx.songport.model.NoRetry } }
            val throttled = if (noRetry != null) null else results.firstNotNullOfOrNull { r -> (r.exceptionOrNull() as? ProviderException)?.takeIf { isThrottle(it.message) } }
            // Un blocco dichiarato dal servizio ("retry in N s") si rispetta alla lettera: e' l'unico
            // modo perche' scada. Le altre pause seguono la scala crescente.
            val asked = declaredWait(throttled?.message)
            // A pause of hours (Spotify on a first big sync): waiting it out in 30-minute rounds looked
            // stuck. The sync stops now and says until when; what was matched so far is kept.
            val askedRaw = declaredSeconds(throttled?.message)
            // Apple's web backend answers a long run of searches with 429 "Request is forbidden" and
            // keeps refusing for an hour or more (#46, #47): no short wait gets past it. Stop at once and
            // say it is the service's limit; what was matched so far is kept.
            // A refusal the service said not to retry (Last.fm's website, #239): stopped at once with its
            // plain message, no wait and no second try; what was matched so far is kept.
            if (noRetry != null && stoppedBy == null) {
                val why = noRetry.message ?: ""
                stoppedBy = why
                (noRetry.cause as? DailyLimit)?.let { limit -> onDailyLimit(limit, chunk[results.indexOfFirst { it.exceptionOrNull() === noRetry }]) }
                env.log("engine", "${dst.displayName}: search stopped after $searchedHere searches, not tried again: ${why.take(200)}; the songs matched before still go on, the rest waits for the next run")
            }
            if (throttled != null && isLongBlock(throttled.message)) {
                saveMisses()
                val until = java.time.LocalTime.now().plusSeconds(LONG_BLOCK_SECONDS).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                val msg = env.text("service_search_limit", dst.displayName, until)
                env.log("engine", "${dst.displayName} refuses searches for a while (${throttled.message?.take(120)}): sync stopped, try after $until")
                if (done <= 0) throw ProviderException(msg)
                return msg
            }
            if (throttled != null && askedRaw != null && askedRaw > LONG_PAUSE_SECONDS) {
                saveMisses()
                val until = java.time.LocalTime.now().plusSeconds(askedRaw.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                val msg = env.text("service_pause_until", dst.displayName, until)
                env.log("engine", "${dst.displayName} asks for a pause of ${askedRaw}s (until $until): sync stopped")
                if (done <= 0) throw ProviderException(msg)
                return msg
            }
            if (throttled != null && asked != null && blockWaits < MAX_BLOCK_WAITS) {
                blockWaits++
                env.log("engine", "${dst.displayName} is blocked: ${throttled.message?.take(200)}; waiting ${asked}s")
                waitVisible(asked, onProgress)
                continue
            }
            if (throttled != null && asked == null && waits < WAIT_SECONDS.size) {
                val seconds = WAIT_SECONDS[waits++]
                // The wait alone changes nothing: the same speed gets the same refusal. The gap
                // between the searches grows, so the next attempt asks less at once.
                val gap = minOf(MAX_SEARCH_SPACING_MS, maxOf(baseSpacing * 3, spacing.get() * 3, baseSpacing + 500))
                spacing.set(gap)
                env.log("engine", "${dst.displayName} is throttling: ${throttled.message?.take(200)}; waiting ${seconds}s, then ${gap} ms between searches")
                sinceWait = 0
                for (s in 1..seconds) {
                    onProgress(Progress(Progress.Step.WAITING, s, seconds))
                    kotlinx.coroutines.delay(1000)
                }
                continue
            }
            if (throttled == null) {
                // The service answers again: relax the pace, slowly, back to what it tolerates.
                val gap = spacing.get()
                if (gap > baseSpacing) spacing.set(maxOf(baseSpacing, gap * 3 / 4))
            }
            if (throttled == null && ++sinceWait >= RESET_AFTER_CHUNKS) { waits = 0; sinceWait = 0 }
            ci++
            chunk.forEachIndexed { i, s ->
                done++
                onProgress(Progress(Progress.Step.MATCHING, done, toSearch.size))
                val r = results[i]
                val e = r.exceptionOrNull()
                // Not searched (the service said to stop): left for the next run, neither found nor missing.
                if ((e as? ProviderException)?.cause is com.xlollx.songport.model.NoRetry || r.getOrNull()?.second == UNSEARCHED_SCORE) {
                    leftUnsearched++
                    return@forEachIndexed
                }
                if (e != null) {
                    if (e !is ProviderException) throw e
                    consecutiveErrors++
                    errors++
                    val msg = e.message ?: ""
                    // Said in the log, the first few of a run: a search that fails is otherwise only a
                    // "not found", and a service refusing every search looked like a catalogue without the songs.
                    if (errors <= 5) env.log("engine", "${dst.displayName}: search failed for \"${listOfNotNull(s.artists.firstOrNull(), s.title).joinToString(" – ")}\": ${msg.take(200)}")
                    // Errori sistemici (quota, limiti, sessione scaduta): inutile insistere. Se non e'
                    // stato trovato ancora nulla l'errore e' dell'intera sync; altrimenti ci si ferma qui.
                    // Also when failures are a good share of the real searches, even if not in a row:
                    // songs remembered from earlier runs, answered in between, used to hide them.
                    // No internet (a connector that passes the line's text on, the Bridge): nothing more can be searched.
                    val offline = NetError.isOffline(e)
                    val systemic = consecutiveErrors >= 3 || (errors >= 10 && errors * 3 > searchedHere + errors) ||
                        msg.contains("quota", true) || msg.contains("reconnect", true) ||
                        msg.contains("sign in again", true) || isThrottle(msg) || offline
                    tally.failed()
                    if (systemic) {
                        saveMisses()
                        logTally()
                        env.log("engine", "${dst.displayName}: search stopped after $searchedHere searches and $errors failures: ${msg.take(200)}")
                        if (done - chunk.size + i <= 0) throw e
                        return if (offline) NetError.textName(NetError.Kind.OFFLINE, env.onServer)?.let { str(it) } ?: msg else msg
                    }
                    onResult(s, null, null)
                } else {
                    val (found, score) = r.getOrThrow()
                    // Only a search the service answered clears the run of failures: a song remembered
                    // from earlier runs (or a recent miss) asked nothing of it.
                    val remembered = (found != null && score == null) || score == MISS_SCORE
                    if (!remembered) { consecutiveErrors = 0; searchedHere++ }
                    // Same account or same catalogue: taken as it is, not a search (the log said "1328 searches in 0s").
                    if (direct && s.id.isNotBlank()) takenAsIs++
                    else if (score != MISS_SCORE && store.cachedMatch(src.id, s.id, dstKey) == null) searched++
                    when {
                        direct && s.id.isNotBlank() -> tally.direct()
                        score == MISS_SCORE -> tally.searchedBefore()
                        found != null && score == null -> tally.saved()
                        else -> tally.searched(s, found)
                    }
                    // Only the other version found is not a miss: the song is there, another sync may want it.
                    if (found == null && score != MISS_SCORE && !onlyOtherVersion(dst, s, policy)) FileStore.cacheKey(src.id, s.id, dstKey).let { misses += it; trail?.missed(it) }
                    if (misses.size >= 50) saveMisses()
                    onResult(s, found, if (score == MISS_SCORE) null else score)
                }
            }
        }
        saveMisses()
        logTally()
        if (stoppedBy != null) {
            env.log("engine", "${dst.displayName}: $leftUnsearched ${tracksWord(leftUnsearched)} not searched, left for the next run")
            return stoppedBy
        }
        if (takenAsIs > 0) env.log("engine", "${dst.displayName}: $takenAsIs ${tracksWord(takenAsIs)} taken as they are, no search")
        if (searched > 0) {
            val secs = (System.currentTimeMillis() - startedAt) / 1000
            env.log("engine", "${dst.displayName}: $searched searches in ${secs}s (${if (searched > 0) secs * 1000 / searched else 0} ms each), $waits waits" + if (errors > 0) ", $errors failed" else "")
        }
        return null
    }

    /**
     * Cerca [s] sulla destinazione e ne tiene il miglior candidato sopra soglia. La prima query e' quella
     * del servizio (artisti e titolo cosi' come sono); se non basta si riprova con il titolo pulito e il
     * primo artista, poi con il solo titolo: alcuni cataloghi rispondono meglio a query corte, e i
     * candidati sono comunque valutati contro l'artista originale, quindi un omonimo non passa.
     */
    /**
     * The target in the source's order: each source track maps to the target track the cache holds
     * for it, in source order; what the target has beyond the source stays at the end. One read of
     * the target, then the service's own moves. Where the order is written as the whole list, only from
     * a listing known to be whole, with every song of [known] (ids this run saw there or added) and none of
     * [gone] (ids it took out): else the order is left for the next run. A failure is a note, never a failed sync.
     */
    private suspend fun alignOrder(src: MusicProvider, srcId: String?, dst: MusicProvider, targetId: String, sourceOrder: List<String>, known: Set<String>, gone: Set<String>, notes: MutableList<String>, onProgress: (Progress) -> Unit) {
        try {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            var current = dst.tracks(env, targetId)
            // Read after this run's additions: the review finds the tracks it added here.
            keepEntries(dst, targetId, current)
            if (current.size > MAX_REORDER) { notes += str("note_order_failed", "${current.size} > $MAX_REORDER"); return }
            val side = FileStore.matchTarget(dst.id, targetId)
            // Songs that are several tracks there, and tracks that together are one song there ([SongParts]).
            val several = SongParts.between(store.data, src.id, side).mapValues { (_, l) -> l.map { it.id } }
            val wholes = SongParts.between(store.data, dst.id, FileStore.matchTarget(src.id, srcId)).flatMap { (w, l) -> l.map { it.id to w } }.toMap()
            fun inOrder(current: List<Track>): List<Track> {
                val byId = current.groupBy { it.id }
                val seen = HashSet<String>()
                val wanted = ArrayList<Track>()
                for (sid in sourceOrder) for (tid in several[sid] ?: listOfNotNull(store.cachedMatch(src.id, sid, side)?.takeIf { it in byId || sid !in wholes } ?: wholes[sid])) {
                    if (!seen.add(tid)) continue
                    byId[tid]?.firstOrNull()?.let { wanted += it }
                }
                return wanted + current.filter { it.id !in seen }
            }
            fun asItIs(wanted: List<Track>) = wanted.size != current.size || wanted.map { it.id } == current.map { it.id }
            var wanted = inOrder(current)
            val ids = current.mapTo(HashSet()) { it.id }
            if (dst.reorderWritesWhole && (!ids.containsAll(known) || !asItIs(wanted) && (dst.orderDropsUnlisted(current) || ids.any { it in gone }))) {
                current = WholeList.read(env, dst, targetId, known, gone)
                keepEntries(dst, targetId, current)
                wanted = inOrder(current)
            }
            if (asItIs(wanted)) return
            // Inside OrderedAdds: the user asked for the source's order (TIDAL and YouTube move only then).
            kotlinx.coroutines.withContext(MusicProvider.OrderedAdds) { dst.reorderTracks(env, targetId, current, wanted) }
            notes += str("note_order_aligned")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Reorder.Skipped) {
            // The service left the order as it was (not enough quota, a refusal): as without the option.
            env.log("engine", "${dst.displayName}: order not kept: ${e.message}")
        } catch (e: com.xlollx.songport.model.PlaylistCut) { throw e } catch (e: Exception) {
            notes += str("note_order_failed", e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * [s] with the MusicBrainz recordings of its ISRC, for a personal server whose files may be
     * tagged with them (see [MusicBrainz]); [s] as it is for every other target, without an ISRC, or
     * once the server's library has shown no tag at all in this engine's searches.
     */
    private suspend fun withMbids(dst: MusicProvider, s: Track): Track {
        if (!dst.matchesByMbid || s.kind.isNotEmpty() || s.mbids.isNotEmpty()) return s
        val isrc = s.isrcNorm ?: return s
        if (dst.id !in mbidTagged && (mbidBlind[dst.id]?.get() ?: 0) >= MBID_PROBE) return s
        val ids = MusicBrainz.recordings(env, isrc)
        return if (ids.isEmpty()) s else s.copy(mbids = ids)
    }

    /** [dst]'s last library scan ([MusicProvider.lastScan]), 0 when it cannot tell or the call fails. */
    private suspend fun lastScan(dst: MusicProvider): Long = try {
        dst.lastScan(env)?.also { env.log("engine", "${dst.displayName}: library last scanned ${java.time.Instant.ofEpochMilli(it)}") } ?: 0L
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        env.log("engine", "${dst.displayName}: last library scan not read (${e.message?.take(120)}): songs missed before stay missed")
        0L
    }

    /** [this] for matching on [dst]: a personal server's titles may be its files' names ([MatchPolicy.fileNames]). */
    private fun MatchPolicy.on(dst: MusicProvider): MatchPolicy = if (Wanted.isServer(dst.id)) copy(fileNames = true) else this

    /**
     * What the matching now says of [found], saved under [key] as [s]'s match and not the user's choice: the score
     * to ask about it with ([Matcher.asksAgain]), null for one made under an older revision and good
     * under this one (to be noted so), [NOTHING_TO_ASK] for any other.
     */
    private fun savedDoubt(job: SyncJob, key: String, s: Track, found: Track, policy: MatchPolicy): Double? {
        val revision = store.autoRevision(key)
        when (if (revision == null || revision >= Matcher.REVISION) StandingPairs.Half.NONE else StandingPairs.otherHalf(store, job, job.source.provider, job.target.provider, s, found)) {
            StandingPairs.Half.ANSWERED -> return null
            StandingPairs.Half.ASKS -> return NOTHING_TO_ASK
            StandingPairs.Half.NONE -> {}
        }
        val score = Matcher.asksAgain(s, found, policy, revision) ?: return if (revision != null && revision < Matcher.REVISION) null else NOTHING_TO_ASK
        if (revision != null && revision < Matcher.REVISION && !Matcher.liveInPlaceOf(s, found)) ruleChanges.held(job.name, s, found, policy)
        return score
    }

    /** The destination's own track for a link of [s] to its service (exact id: score 1.0), or null. */
    private suspend fun byLink(dst: MusicProvider, s: Track): Matcher.Scored? {
        if (s.links.isEmpty() || s.kind.isNotEmpty()) return null
        for (link in s.links) {
            val ref = TrackLinks.parse(link)?.takeIf { TrackLinks.matches(it.service, dst.serviceId) } ?: continue
            val t = try { dst.track(env, ref.trackId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } ?: continue
            return Matcher.Scored(t, 1.0)
        }
        return null
    }

    /**
     * All [dst] has by [artist] ([MusicProvider.artistSongs]), read once for all the songs of a run that
     * need it, or again when [fresh] (a search by hand, after the library changed). Empty where the
     * server has no such artist, or refuses: only a lost connection is an error, as for any search.
     */
    private suspend fun songsBy(dst: MusicProvider, artist: String?, fresh: Boolean = false): List<Track> {
        val names = Matcher.artistNames(artist ?: return emptyList()).ifEmpty { return emptyList() }
        val read = synchronized(artistReads) { artistReads.getOrPut(dst.id + "|" + Matcher.normalizeArtist(names.first())) { ArtistRead() } }
        return read.lock.withLock {
            read.songs?.takeIf { !fresh } ?: try {
                dst.artistSongs(env, names)
            } catch (e: ProviderException) {
                if (NetError.isNetwork(e) || isTransientNetwork(e.message)) throw e
                env.log("engine", "${dst.displayName}: the songs of $artist not read: ${e.message?.take(120)}")
                emptyList()
            }.also { read.songs = it }
        }
    }

    private suspend fun searchScored(dst: MusicProvider, targetId: String?, source: Track, given: MatchPolicy, exclude: Set<String> = emptySet()): Matcher.Scored? {
        val policy = given.on(dst)
        // A show known by its feed (an OPML file) gets its publisher from Apple's directory: the target's shows of one name tell apart by it.
        val s = withMbids(dst, if (source.kind == Track.KIND_PODCAST && dst.serviceId != LocalFilesProvider.serviceId) Podcasts.enrich(env, source) else source)
        // A source that names the very song on the destination's service (Tunefind's store links):
        // asked by id, an exact match; when it is not there, the search goes on as for any track.
        byLink(dst, s)?.let { return it }
        var runnerUp: Matcher.Scored? = null
        var sawCandidates = false
        var sawTags = false
        // All the searches brought so far, songs another track holds included: whether an album holds one track of a title is told by all of it.
        val seen = LinkedHashMap<String, Track>()
        val asked = RuleChanges.Asked(s, policy).takeIf { exclude.isEmpty() }
        fun consider(all: List<Track>, against: Track = s): Matcher.Scored? {
            all.forEach { seen.putIfAbsent(it.id, it) }
            asked?.read(all)
            // Songs another track of the source took already (#94): the next best one, if any.
            val found = if (exclude.isEmpty()) all else all.filter { it.id !in exclude }
            if (found.isNotEmpty()) sawCandidates = true
            if (found.any { it.mbids.isNotEmpty() }) sawTags = true
            if (policy.versionOnly && found.isNotEmpty()) {
                versionLooked += dst.id
                if (found.any { Matcher.explicitOf(it) != null }) versionMarked += dst.id
            }
            val best = Matcher.bestScored(against, found, 0.0, policy, seen.values.toList())
            if (best != null && best.score >= policy.acceptThreshold) return best.also {
                otherVersionOnly.remove(versionKey(dst, s))
                asked?.let { a -> ruleChanges.compare(dst.displayName, s, a.before, best, policy, seen.values.toList()) }
            }
            // "Only clean" / "Only explicit": the song is there, in the other version only. Not a miss, and not taken.
            if (policy.versionOnly) Matcher.bestScored(against, found, policy.acceptThreshold, policy.copy(explicitOnly = false))
                ?.takeIf { Matcher.otherVersion(it.track, policy) }?.let { otherVersionOnly[versionKey(dst, s)] = it.track }
            if (best == null) return null
            if (best.score > (runnerUp?.score ?: 0.0)) runnerUp = best
            return null
        }
        try {
            // No ISRC on the source (web routes, files) but a target that searches by it: ask the
            // catalogue oracle once, and the first search asks for the exact recording.
            // Most tracks come here with it already (see plan); marked as looked up, never the service's own.
            val withIsrc = if (s.isrc == null && s.kind.isEmpty() && dst.searchesByIsrc && dst.serviceId != "deezer" && store.data.settings.isrcLookup)
                IsrcOracle.enrich(env, s) else s
            // An artist written in another script than Latin, or met so in what comes back: their other
            // names from MusicBrainz, so 周杰倫 and Jay Chou are one artist (#81). Once per artist.
            suspend fun learned(found: List<Track>): List<Track> { if (Features.v2) ArtistAliases.learnFor(env, s, found); return found }
            if (Features.v2) ArtistAliases.learnFor(env, s)
            consider(learned(dst.searchFor(env, withIsrc, targetId)))?.let { return it }
            // A server that searches by title alone asked every form of the title already: another
            // artist would only repeat those requests.
            fun key(t: Track) = if (dst.searchesTitleOnly) t.kind + "|" + Matcher.searchTitle(t.title) else query(t)
            val tried = hashSetOf(key(s))
            // A library's file on the server that holds it (#103): its tags may be empty there, the
            // song then named after the file ("[BYT2mp3.info] - Never Grow Up (256kbps)"). The file's
            // name is asked once, before the other forms of the title; the same path is the song.
            if (dst.matchesByPath && s.kind.isEmpty()) PathMatch.stem(s.path)?.let { stem ->
                val byFile = s.copy(title = stem, artists = emptyList(), album = "", isrc = null, mbids = emptyList())
                if (tried.add(key(byFile))) consider(dst.searchFor(env, byFile, targetId))?.let { return it }
            }
            val title = Matcher.searchTitle(s.title)
            val first = s.artists.firstOrNull()?.let { Matcher.searchArtist(it) }?.takeIf { it.isNotBlank() }
            // "Calvin Harris, Dua Lipa" in one artist field: the first name alone, before the title alone.
            val primary = s.artists.firstOrNull()?.let { Matcher.primaryArtist(it) }?.let { Matcher.searchArtist(it) }?.takeIf { it.isNotBlank() }
            // The artist's name in Latin letters, from MusicBrainz, for a catalogue that lists it so (Jay Chou for 周杰倫).
            val alias = s.artists.firstOrNull()?.takeIf { Translit.foreign(it) }?.let { a -> ArtistAliases.namesOf(a).firstOrNull { !Translit.foreign(it) } }
            // Title and album, without the artist, when names in another script may be written otherwise there (#81).
            val album = Matcher.normalizeAlbum(s.album).takeIf { it.isNotBlank() && s.kind.isEmpty() && Features.v2 && !dst.searchesTitleOnly && (Translit.foreign(s.title) || s.artists.any { Translit.foreign(it) }) }
            val variants = listOfNotNull(
                s.copy(title = title, artists = listOfNotNull(first), isrc = null),
                // "p a r a d 0 x 1 c": its letters joined, for a catalogue that writes it so ("Parad0x1c").
                // A server that searches by title alone asked it already (Matcher.titleTerms).
                Matcher.spacedLetters(s.title)?.takeIf { !dst.searchesTitleOnly }?.let { s.copy(title = it, artists = listOfNotNull(first), isrc = null) },
                primary?.let { s.copy(title = title, artists = listOf(it), isrc = null) },
                alias?.let { s.copy(title = title, artists = listOf(Matcher.searchArtist(it)), isrc = null) },
                s.copy(title = title, artists = emptyList(), isrc = null),
                album?.let { s.copy(title = "$title $it", artists = emptyList(), isrc = null) },
                // A title in another script, in Latin letters: for a catalogue that lists it so and does
                // not find it by the original. What comes back is scored against the source as ever.
                Translit.latin(s.title)?.takeIf { Features.v2 && Translit.foreign(s.title) && !Translit.abjad(s.title) }?.let { t ->
                    s.copy(title = Matcher.searchTitle(t), artists = listOfNotNull(s.artists.firstOrNull()?.let { Translit.latin(it) }?.let { Matcher.searchArtist(it) }), isrc = null)
                },
                // By title only from here: the search by MusicBrainz id was the first one.
            ).map { it.copy(mbids = emptyList()) }
            for (v in variants) {
                if (!tried.add(key(v))) continue
                consider(learned(dst.searchFor(env, v, targetId)))?.let { return it }
            }
            // A home server that has the song and did not give it: its search takes an apostrophe or a
            // bracket as written, or stops at the first of many songs with a common word (#220). The
            // artist's own songs, then, compared here: those the title's search should have brought.
            val byArtist = if (s.kind.isEmpty()) songsBy(dst, s.artists.firstOrNull()) else emptyList()
            if (byArtist.isNotEmpty()) consider(if (dst.scoresAllOfArtist) byArtist else byArtist.filter(Matcher.wouldFind(s.title)))?.let { return it }
            // The piece under another of its names, on a personal server: the source lists it in another
            // language than the library ("Chants Magnetiques, Pt. 4 - Live" for "Magnetic Fields, Part 4",
            // #57). Asked of MusicBrainz by the ISRC, each name keeps the source's subtitle ("- Live").
            // Stricter than a search by the source's own title, never instead of it: only after every one
            // of those found nothing; a name must say the same part as the source; the file must be by
            // the same artist and, where both lengths are known, within a fifth of it; and what comes
            // close but not enough is not offered either.
            val isrc = s.isrcNorm
            if (s.kind.isEmpty() && dst.matchesByMbid && isrc != null) {
                val own = Matcher.normalizeTitle(s.title)
                val sub = Matcher.subtitleOf(s.title)
                val part = Matcher.partNumber(s.title)
                val names = MusicBrainz.otherTitles(env, isrc)
                    .filter { Matcher.normalizeTitle(it) != own && Matcher.partNumber(it) == part }.take(4)
                for (name in names) {
                    val other = s.copy(title = name + sub, isrc = null, mbids = emptyList())
                    if (!tried.add(key(other))) continue
                    val byName = dst.searchFor(env, other, targetId)
                    val found = (if (dst.scoresAllOfArtist) (byName + byArtist).distinctBy { it.id } else byName).filter { it.id !in exclude }
                    if (found.isNotEmpty()) sawCandidates = true
                    val best = Matcher.bestScored(other.copy(isrc = s.isrc, mbids = s.mbids), found, 0.0, policy) ?: continue
                    val sameArtist = Matcher.artistScore(s.artists, best.track.artists) >= 0.9
                    val sameLength = s.durationMs <= 0 || best.track.durationMs <= 0 ||
                        kotlin.math.abs(s.durationMs - best.track.durationMs) * 5 <= maxOf(s.durationMs, best.track.durationMs)
                    if (best.score >= policy.acceptThreshold && sameArtist && sameLength) return best
                }
            }
            // Last resort, where the service has one: a wider catalogue (YouTube videos for YouTube Music).
            if (s.kind.isEmpty()) consider(dst.searchWide(env, s))?.let { return it }
            asked?.let { ruleChanges.compare(dst.displayName, s, it.before, null, policy, seen.values.toList()) }
            lookForParts(dst, targetId, s, (seen.values + byArtist).distinctBy { it.id }, exclude, policy)
            return null
        } finally {
            // Not found, but something came close: the review offers it as a one-tap proposal.
            runnerUp?.takeIf { it.score >= HINT_THRESHOLD }?.let { hints[s.id] = it.track }
            if (!sawCandidates) absent += s.id else absent -= s.id
            unavailable -= s.id
            // A library whose files show no MusicBrainz tag search after search: asking MusicBrainz
            // (a second per track) would only slow the sync down, so it stops after a few.
            if (s.mbids.isNotEmpty() && sawCandidates) {
                if (sawTags) mbidTagged += dst.id
                else mbidBlind.getOrPut(dst.id) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
            }
        }
    }

    /**
     * [s], not found on [dst], as several tracks of it, or as a part of a longer one ([SplitSong]): noted for the review
     * ([noteOffers]). [had]: what its searches brought. Each part of a title "A / B" is searched once, unless those are there already.
     */
    private suspend fun lookForParts(dst: MusicProvider, targetId: String?, s: Track, had: List<Track>, exclude: Set<String>, policy: MatchPolicy) {
        // Videos have no album: nothing could be proven, and each search is dear there.
        if (s.kind.isNotEmpty() || dst.serviceId == "youtube") return
        fun fit(l: Collection<Track>) = l.filter { it.id !in exclude && !Matcher.otherVersion(it, policy) }
        joinedSongs[versionKey(dst, s)] = fit(had).filter { SplitSong.isPart(s, it) }
        val titles = SplitSong.titles(s.title)
        if (titles.isEmpty() || s.durationMs <= 0) return
        val found = SplitSong.of(s, fit(had)) ?: LinkedHashMap<String, Track>().let { all ->
            had.forEach { all[it.id] = it }
            for (t in titles.distinct()) dst.searchFor(env, s.copy(title = t, isrc = null, mbids = emptyList(), path = null, durationMs = 0), targetId).forEach { all.putIfAbsent(it.id, it) }
            SplitSong.of(s, fit(all.values))
        }
        splitSongs[versionKey(dst, s)] = found ?: SplitSong.Split(emptyList(), false)
    }

    /**
     * After a search: which of the songs not found are several tracks there, or together one of its songs, kept for the review
     * ([PartsOffers]). Nothing is added by itself; the log says which had every proof. [held]: the target's songs that other songs of this run are.
     */
    private fun noteOffers(job: SyncJob, dst: MusicProvider, unmatched: List<Track>, held: Set<String>, takenOut: ((Track) -> Boolean)?) {
        if (!SongParts.offered(job) || splitSongs.isEmpty() && joinedSongs.isEmpty()) return
        val srcId = job.source.provider
        val open = unmatched.filter { it.kind.isEmpty() }.distinctBy { it.id }
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, PartsOffer?>()
        fun offer(one: Track, split: SplitSong.Split) = PartsOffer(SongPart.of(one), split.tracks.map(SongPart::of), if (split.numbered) split.tracks.map { it.trackNo } else emptyList(), now)
        for (s in open) splitSongs[versionKey(dst, s)]?.let { split ->
            val free = split.tracks.isNotEmpty() && split.tracks.none { it.id in held || takenOut?.invoke(it) == true }
            out[FileStore.cacheKey(srcId, s.id, side(dst.id, job))] = if (free) offer(s, split) else null
            if (free) env.log("engine", "${job.name}: \"$s\" is ${split.tracks.size} tracks on ${dst.displayName} (${split.tracks.joinToString(", ") { it.title }}): offered in the review" +
                if (split.numbered && Wanted.isServer(dst.id)) ", every proof holds: it could have been added by itself" else "")
        }
        val back = FileStore.matchTarget(srcId, job.source.playlistId)
        for (w in open.flatMap { joinedSongs[versionKey(dst, it)].orEmpty() }.distinctBy { it.id }) {
            val split = SplitSong.of(w, open)?.takeIf { l -> w.id !in held && takenOut?.invoke(w) != true && l.tracks.none { w.id in store.notTheSong(srcId, it.id, dst.id) } }
            out[FileStore.cacheKey(dst.id, w.id, back)] = split?.let { offer(w, it) }
            if (split != null) env.log("engine", "${job.name}: ${split.tracks.joinToString(", ") { "\"$it\"" }} are one song on ${dst.displayName} (${w.title}): offered in the review")
        }
        if (out.isNotEmpty()) store.offerParts(out)
    }

    /**
     * "Add both" ([PartsOffers]): the tracks of the offer [key] are one song from now on, added to the target, in the run
     * [reportId] and in every other sync whose last run waits for the same. False when it is no longer offered.
     */
    suspend fun takeOffer(key: String, reportId: String? = null): Boolean {
        val d = store.data
        val asked = reportId?.let { store.report(it) }?.let { r -> store.job(r.jobId)?.let { it to r } }
        val places = (listOfNotNull(asked) + ToFix.lastReports(d)).distinctBy { it.second.id }.mapNotNull { (j, r) -> PartsOffers.of(d, j, r).firstOrNull { it.key == key }?.let { Triple(j, r, it) } }
        for ((job, report, was) in places) {
            val (src, dst) = providers(job)
            val o = asNow(job, dst, was) ?: run {
                // Not there any more as it was offered: searched afresh by the next run.
                store.settleOffer(key, refused = false)
                store.forgetMisses(job, if (was.merge) was.parts.map { it.id } else listOf(was.one.id))
                return false
            }
            if (o.merge) withContext(kotlinx.coroutines.Dispatchers.IO) {
                written(job)?.let { addWhole(dst, it, listOf(dst.rehydrate(o.one))) }
                keepAs(dst.id, FileStore.matchTarget(src.id, job.source.playlistId), o.one, o.parts)
                dropUnmatched(report.id, o.parts)
            } else resolveManually(job, report.id, o.one, o.parts.map { dst.rehydrate(it) })
        }
        if (places.isNotEmpty()) store.settleOffer(key, refused = false)
        return places.isNotEmpty()
    }

    /**
     * Undoes what a run did by itself ([PartsOffers.applied]): the song is one of its own again, not found and not proposed any more, and
     * the tracks that runs added for it leave the playlists, unless another song is matched to them. Answers how many tracks left.
     * Nothing changes, and it fails, while one of its syncs runs (that run would write back what this forgets) or where a playlist
     * can't be read: a link forgotten with its tracks left there would bring them back to the source as songs of their own.
     */
    suspend fun undoOffer(key: String): Int = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val o = store.data.partsOffers[key]?.takeIf { it.applied > 0 } ?: return@withContext 0
        val jobs = store.data.jobs.filter { it.target.playlistId != null && FileStore.cacheKey(it.source.provider, o.one.id, FileStore.matchTarget(it.target.provider, it.target.playlistId)) == key }
        val ids = jobs.flatMapTo(LinkedHashSet()) { listOfNotNull(it.id, it.linkedJobId) }
        if (ids.any(running::containsKey)) throw IllegalStateException(str("parts_own_busy"))
        val places = o.added.mapNotNull { (targetId, tracks) -> jobs.firstOrNull { it.target.playlistId == targetId && written(it) != null }?.let { Triple(targetId, it, tracks) } }
        for ((targetId, job, _) in places) providers(job).second.let { if (it.canRemoveTracks) it.tracks(env, targetId) }
        val before = store.data
        store.undoneOffer(key)
        store.flush()
        var removed = 0
        for ((targetId, job, tracks) in places) {
            val (src, dst) = providers(job)
            val out = o.parts.filter { p -> p.id in tracks && store.sourcesMatchedTo(src.id, side(dst.id, job), p.id).isEmpty() }.map { it.track() }
            try {
                if (dst.canRemoveTracks && out.isNotEmpty()) removed += removeEntries(dst, targetId, out).size
            } catch (e: Exception) {
                if (removed == 0) store.redoneOffer(key, before)
                throw e
            }
        }
        for ((job, r) in ToFix.lastReports(store.data)) if (jobs.any { it.id == job.id } && job.target.playlistId in o.added && r.unmatchedTracks.none { it.id == o.one.id })
            store.updateReport(r.id) { x -> o.one.track().let { t -> x.copy(unmatchedTracks = x.unmatchedTracks + t, unmatched = x.unmatched + t.toString()) } }
        env.log("engine", "\"${o.one.artist} – ${o.one.title}\", put together by itself, was undone: $removed ${tracksWord(removed)} taken out")
        removed
    }

    /** [o] with its tracks on [dst] under the ids they have now, where its server numbered them anew since; null when they are not all there any more. */
    private suspend fun asNow(job: SyncJob, dst: MusicProvider, o: PartsOffers.Shown): PartsOffers.Shown? {
        val there = if (o.merge) listOf(o.one) else o.parts
        val lost = lostOn(dst)?.invoke(there.map { it.id }).orEmpty()
        if (lost.isEmpty()) return o
        val now = there.map { t ->
            if (t.id !in lost) t else chosenAgain(dst, written(job), t, ReviewDecision(DecisionKind.MATCH, null, 0, chosen = Named.of(t)), emptyList(), lost, job.policy)
                ?.takeIf { SplitSong.addUp(it.durationMs, listOf(t.durationMs)) } ?: return null
        }
        return if (now.distinctBy { it.id }.size < now.size) null else if (o.merge) o.copy(one = now.single()) else o.copy(parts = now)
    }

    /** "Not this": the offer [key] is never made again. */
    fun refuseOffer(key: String) = store.settleOffer(key, refused = true)

    /**
     * The review's proposals. Not for a song the service lists but will not give this account
     * ([unavailable]) by another artist: the right song is there, only not offered, and another
     * one is no fix ("Spit out the bone" by Stoneload for Architects' "spit the bone", 18/12/2026).
     */
    private fun suggestionsFor(unmatched: List<Track>): Map<String, Track> =
        unmatched.mapNotNull { t ->
            hints[t.id]?.takeUnless { t.id in unavailable && Matcher.otherArtist(t.artists, it.artists) }?.let { t.id to it }
        }.toMap()

    private fun query(t: Track): String = (t.artists.take(2) + t.title).joinToString(" ").lowercase().trim()

    /**
     * Esegue una chiamata al servizio rispettando i blocchi che dichiara ("Retry in N s"): aspetta il
     * tempo detto, visibilmente, e riprova, fino al limite; ogni altro errore passa oltre subito.
     */
    private suspend fun <T> patient(onProgress: (Progress) -> Unit, service: MusicProvider? = null, block: suspend () -> T): T {
        var blockWaits = 0
        var networkRetries = 0
        // A name that does not resolve is rarely a blip: after a few tries the run ends as offline, and
        // the queue (the app's, WorkManager's, the server's retry) starts it again with the connection.
        // So does a personal server that answers at neither of its addresses (off, or the VPN not on).
        var dnsFailures = 0
        var dnsRetries = 0
        while (true) {
            try {
                return block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val asked = declaredWait(e.message)
                when {
                    asked != null && blockWaits < MAX_BLOCK_WAITS -> {
                        blockWaits++
                        env.log("engine", "blocked: ${e.message?.take(160)}; waiting ${asked}s")
                        waitVisible(asked, onProgress)
                    }
                    // Rete assente per un attimo (risveglio programmato, cambio Wi-Fi/dati): non e' il
                    // servizio, si riprova con attese crescenti.
                    // Not when the device knows it is offline: the run stops at once, and starts again
                    // when the connection is back (the app's queue, WorkManager's or the server's retry).
                    (isTransientNetwork(e.message) || NetError.isNetwork(e)) && !NetError.knownOffline() && when {
                        NetError.bothDown(e) != null -> ++dnsFailures < DNS_ATTEMPTS
                        isUnresolved(e) -> dnsRetries < DNS_RETRY_SECONDS.size
                        else -> networkRetries < NETWORK_RETRY_SECONDS.size
                    } -> {
                        val both = NetError.bothDown(e) != null
                        val dns = !both && isUnresolved(e)
                        val seconds = if (dns) DNS_RETRY_SECONDS[dnsRetries++] else NETWORK_RETRY_SECONDS.getOrElse(networkRetries++) { 0 }
                        val attempts = when { both -> DNS_ATTEMPTS; dns -> DNS_RETRY_SECONDS.size + 1; else -> NETWORK_RETRY_SECONDS.size + 1 }
                        val attempt = when { both -> dnsFailures + 1; dns -> dnsRetries + 1; else -> networkRetries + 1 }
                        env.log("engine", "network hiccup: ${e.message?.take(120)}; retrying in ${seconds}s (attempt $attempt of $attempts)")
                        val name = service?.displayName.orEmpty()
                        // The network changing meanwhile (a new Wi-Fi, data back) cuts the wait short.
                        val seen = NetworkChanged.version
                        for (s in 1..seconds) {
                            if (NetworkChanged.version != seen) { env.log("engine", "network changed: retrying now"); break }
                            onProgress(Progress(Progress.Step.NETWORK_RETRY, s, seconds, name, attempt, attempts))
                            kotlinx.coroutines.delay(RETRY_TICK_MS)
                        }
                    }
                    else -> throw e
                }
            }
        }
    }

    /**
     * Makes the playlist [name] on [dst], once. Making one cannot be asked twice without harm: a
     * reply lost after the service had made it (a timeout) and tried again would leave two. So the
     * playlists there are read first, and before trying again they are read anew: one that was not
     * there, with this name and nothing in it, is the one this run made, and is taken as it is.
     * Where the list cannot be read beforehand the creation is tried again as any other call.
     */
    private suspend fun createOnce(dst: MusicProvider, name: String, description: String, onProgress: (Progress) -> Unit): Playlist {
        val before = try {
            patient(onProgress, dst) { dst.playlists(env) }.mapTo(HashSet()) { it.id }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "playlists not read before making one: ${e.message?.take(120)}")
            null
        }
        var asked = false
        return patient(onProgress, dst) {
            if (asked && before != null) {
                dst.playlists(env).firstOrNull { it.id !in before && it.name.trim() == name.trim() && it.trackCount <= 0 }?.let {
                    env.log("engine", "the playlist was made before the reply was lost: taken, not made again")
                    return@patient it
                }
            }
            asked = true
            dst.createPlaylist(env, name, description)
        }
    }

    /** "Artista – Titolo", come nella vista dal vivo della fase di ricerca. */
    private fun Track.live(): String = listOfNotNull(artists.firstOrNull(), title).joinToString(" – ")

    /** The wait the service declared ("retry in N s"), as it is; null if it says none. */
    private fun declaredSeconds(msg: String?): Int? =
        Regex("retry in (\\d+) s", RegexOption.IGNORE_CASE).find(msg ?: "")?.groupValues?.get(1)?.toIntOrNull()

    /** Secondi di attesa dichiarati dal servizio ("Retry in N s"), entro limiti ragionevoli; null se non li dichiara. */
    private fun declaredWait(msg: String?): Int? =
        Regex("retry in (\\d+) s", RegexOption.IGNORE_CASE).find(msg ?: "")?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 1800)


    /** The service's name did not resolve (no DNS: the connection is not there yet, or gone). */
    private fun isUnresolved(e: Throwable): Boolean {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth++ < 8) {
            if (t is java.net.UnknownHostException) return true
            val m = t.message.orEmpty()
            if (m.contains("Unable to resolve host", true) || m.contains("UnknownHostException", true) ||
                m.contains("No address associated with hostname", true) || m.contains("Temporary failure in name resolution", true) ||
                m.contains("ERR_NAME_NOT_RESOLVED", true) || m.contains("ERR_INTERNET_DISCONNECTED", true) || m.contains("ERR_ADDRESS_UNREACHABLE", true)) return true
            if (t.cause === t) break
            t = t.cause
        }
        return false
    }

    /** Attesa mostrata all'utente secondo per secondo; lo stop la interrompe, la pausa no. */
    private suspend fun waitVisible(seconds: Int, onProgress: (Progress) -> Unit) {
        for (s in 1..seconds) {
            onProgress(Progress(Progress.Step.WAITING, s, seconds))
            kotlinx.coroutines.delay(1000)
        }
    }

    /** A refusal that lasts an hour or more (Apple's web backend: 429 "Request is forbidden"). */
    private fun isLongBlock(msg: String?): Boolean = msg?.contains("Request is forbidden", ignoreCase = true) == true

    /**
     * An add the service refused for the pace of the requests, not for the track: a 429, a quota,
     * "too many requests", "slow down". A 403 alone is not one: on adding it is most often a closed
     * path or a missing scope (issue #34), which stops the run with its answer.
     */
    private fun isAddLimit(e: Exception): Boolean {
        if (e is com.xlollx.songport.model.AddsLimited || e.cause is DailyLimit) return true
        val m = e.message ?: return false
        return m.contains("429") || m.contains("too many", true) || m.contains("rate limit", true) ||
            m.contains("quota", true) || m.contains("slow down", true)
    }

    /** Il servizio sta limitando le richieste (non un errore dell'app). */
    private fun isThrottle(msg: String?): Boolean {
        val m = msg ?: return false
        return m.contains("403") || m.contains("429") || m.contains("too many", true) || m.contains("rate limit", true) ||
            m.contains("refused the request", true)
    }

    /** Applica un piano: aggiunte, rimozioni, cache e report. */
    suspend fun apply(job: SyncJob, plan: SyncPlan, started: Long, reportId: String, onProgress: (Progress) -> Unit = {}): SyncReport {
        if (com.xlollx.songport.shared.Nway.onlyRead(env, job)) return onlyRead(job, started, reportId)
        val (src, dst) = providers(job)
        val targetId = plan.targetPlaylistId.ifEmpty { throw ProviderException("No target playlist") }
        val unmatched = ArrayList(plan.unmatched)
        // What the service refused at write time, each track tried with the service's answer: a song to
        // fix too (To fix, "Da rivedere", the export, as its source track), said as rejected by the
        // service, never as not found (the report's rejected).
        val rejected = LinkedHashMap<Track, String>()
        // The source track of each target track tried: the plan's, and those found again in this run (#95).
        val sources = HashMap(plan.addSources)
        val inWhole = plan.whole.flatMapTo(HashSet()) { it.tracks }
        // #95: ids the target's server refused and no longer has (saved before a scan of its library),
        // the matches found again in their place (cache key -> new id), the songs found so but unsure
        // (asked about in the review) and the source tracks not found again.
        val lostAtWrite = LinkedHashSet<String>()
        val foundAgain = LinkedHashMap<String, String>()
        val unsureAgain = ArrayList<MatchReview>()
        val notFoundAgain = ArrayList<Track>()
        // The ids found again in place of lost ones (lost id -> new id), and those the target listed already:
        // the pair's two-way state links each song to the id it has now.
        val replacedAtWrite = HashMap<String, String>()
        val presentAgain = HashSet<String>()
        val blockedAtWrite = LinkedHashSet<String>()
        val notes = ArrayList(plan.notes)

        var added = 0
        val addedList = ArrayList<Track>()
        // Refused by the service as already in the playlist (its listing left them out): present, not added.
        val alreadyThere = ArrayList<Track>()
        // Every addition refused, one by one, from the start (a path the service closed, a scope the
        // sign-in lacks): the service, not the tracks. Adding stops and the run fails with its answer,
        // instead of listing every track as not found (issue #34).
        var addStopped: String? = null
        var singleFails = 0
        // Of blocks that failed, with no listing to say what went in: known to be there for all this run can tell ([TargetSongs]).
        val maybeIn = HashSet<String>()
        // The service limited the requests part way (Deezer's likes: a quota, "too many requests"):
        // adding stops cleanly, the service's reason is logged, and what is left is "not added this
        // time", for the next run. Matched tracks: never counted as not found (2.1.4).
        var limitedWhy: String? = null
        val notAdded = ArrayList<Track>()
        // The quota of the day that ran out while writing: nothing more goes through today, the removals included.
        var daily: DailyLimit? = null
        // The internet went away while writing: the run stops where it is. What was added stays; nothing
        // more is written (no removals, no repairs, no reordering) until a run that can read and write again.
        var offline = false
        // Read long ago (a long search in between): another device running the same sync may have
        // added the same tracks meanwhile. One look before writing, only when there is something to
        // add: the service's version where it has one, the whole listing when that changed or is unknown.
        var toAdd = plan.toAdd
        // #95: entries the target's server counts and no longer lists (see plan) go first, the target
        // written anew with what it lists, in its order; this run's additions then follow as ever.
        if (plan.unlistedToRepair > 0) RunCopies.before(env, job, dst, plan, reportId, started)
        // The target as read a second time just now, where it was.
        var readAgain: List<Track>? = null
        if (plan.unlistedToRepair > 0) repairUnlisted(job, dst, targetId, plan, notes, onProgress)
        if (toAdd.isNotEmpty() && plan.targetReadAt > 0 && System.currentTimeMillis() - plan.targetReadAt > rereadAfterMs) {
            val unchanged = plan.targetVersion != null && runCatching { dst.playlistVersion(env, targetId) }.getOrNull() == plan.targetVersion
            if (!unchanged) {
                onProgress(Progress(Progress.Step.FETCH_TARGET))
                runCatching { patient(onProgress, dst) { dst.tracks(env, targetId) } }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; env.log("engine", "${job.name}: target not read again before adding: ${it.message?.take(120)}") }
                    .onSuccess { fresh ->
                        keepEntries(dst, targetId, fresh)
                        readAgain = fresh
                        val ids = fresh.mapTo(HashSet()) { it.id }
                        val index = Matcher.TrackIndex(fresh)
                        val (there, missing) = toAdd.partition { it.id in ids || index.either(it) != null }
                        if (there.isNotEmpty()) {
                            env.log("engine", "${job.name}: ${there.size} ${tracksWord(there.size)} reached ${dst.displayName} while this run was searching (the same sync on another device?), not added again: ${named(there)}")
                            toAdd = missing
                        }
                    }
            }
        }
        // Its way back: the playlist as last read before this run writes.
        if (plan.unlistedToRepair == 0) RunCopies.before(env, job, dst, plan, reportId, started, readAgain)
        // Songs the last run removed and this one puts in again: no longer noted as removed from here on, on disk
        // too. A run killed while it adds would else leave them to be taken for entries that the service keeps
        // after a removal, and left on the target for a month (see plan).
        store.lastWrites(job.id)?.let { w ->
            val again = toAdd.mapNotNullTo(HashSet()) { t -> t.id.takeIf { it in w.removed } }
            if (again.isNotEmpty()) { store.putLastWrites(job.id, w.copy(removed = w.removed - again)); store.flush() }
        }
        // #95: [missing], tracks of a block the target's server failed ([listed]: the target as read just
        // after). The ids it no longer has (matches saved before a scan of its library) are not songs it
        // refused: each is forgotten and its source track searched again ([searchLostAgain]), the song
        // found tried in its place, or left where the target lists it already. Answers what to try one
        // by one: the rest as they were, the songs found in place of the lost ones.
        suspend fun againAtWrite(missing: List<Track>, listed: List<Track>): List<Track> {
            // Not the tracks of a song that is several: one of those lost is found by its own name, by the next run ([PartsPlan]).
            val lost = LostMatches.lostAmong(env, dst, missing.map { it.id }.filter { it !in inWhole })?.takeIf { it.isNotEmpty() } ?: return missing
            val block = Blocklist.checker(store.data.settings, job)
            lostAtWrite += lost
            val bySource = LinkedHashMap<String, Track>()
            for (id in lost) sources[id]?.let { bySource[id] = it }
            // An id no source track of this run leads to: forgotten, its song planned again by the next run.
            val orphans = missing.filter { it.id in lost && it.id !in bySource }
            if (orphans.isNotEmpty()) { store.forgetMatchesTo(dst.id, orphans.mapTo(HashSet()) { it.id }); notAdded += orphans }
            // On the target: listed or written by this run. There: on it, or a planned addition still to be
            // tried in a later block (never one the target already refused or that was left for the next run).
            val onTarget = listed.mapTo(HashSet()) { it.id } + addedList.map { it.id } + alreadyThere.map { it.id }
            val tried = rejected.keys.mapTo(HashSet()) { it.id } + notAdded.map { it.id }
            val there = onTarget + toAdd.map { it.id }.filter { it !in tried }
            val refused = { t: Track -> t.id !in there && block.blocks(t) }
            val outcomes = if (bySource.isEmpty()) emptyList() else searchLostAgain(job, src, dst, targetId, bySource, listed, refused)
            val instead = HashMap<String, Track>()
            val present = ArrayList<Track>()
            val blocked = ArrayList<Track>()
            val notFound = ArrayList<Track>()
            val unsearched = ArrayList<Track>()
            for (a in outcomes) {
                val t = a.found
                when {
                    a.failed != null -> { unsearched += a.source; notAdded += a.source }
                    t == null -> {
                        notFound += a.source
                        notFoundAgain += a.source
                        // Listed by the service, only not for this account: not "no results at all".
                        if (!dst.losesIds) { absent -= a.source.id; unavailable += a.source.id }
                        SyncState.item(job.id, SyncState.LiveItem(a.source.live(), null, SyncState.Outcome.NOT_FOUND, track = a.source))
                    }
                    // Found under a name the blocklist refuses (a guest the source does not credit): not added
                    // nor remembered, as when planning; the next run searches it and leaves it out.
                    refused(t) -> { blocked += a.source; blockedAtWrite += a.source.id }
                    else -> {
                        foundAgain[FileStore.cacheKey(src.id, a.source.id, side(dst.id, job))] = t.id
                        replacedAtWrite[a.lostId] = t.id
                        sources.putIfAbsent(t.id, a.source)
                        if (a.score != null && a.score < job.policy.reviewThreshold) unsureAgain += MatchReview(a.source, t, a.score)
                        // Listed already (or added by this run in another block): there, not added again.
                        if (t.id in there) {
                            present += t
                            // Only what is on the target counts as there for two-way: a planned addition
                            // counts once written (addedList), never if the target then refuses it.
                            if (t.id in onTarget) presentAgain += t.id
                            SyncState.item(job.id, SyncState.LiveItem(a.source.live(), t.live(), SyncState.Outcome.CACHED, track = a.source))
                        } else instead[a.lostId] = t
                    }
                }
            }
            env.log("engine", "${job.name}: ${dst.displayName} no longer has ${lost.size} of the ${missing.size} ${tracksWord(missing.size)} it did not take " +
                (if (dst.losesIds) "(ids from before a scan of its library)" else "(ids it no longer offers: released again under new ones?)") + ", searched again: ${instead.size} found under a new id${few(instead.values.map { it.toString() })}" +
                (if (present.isEmpty()) "" else ", ${present.size} there already${few(present.map { it.toString() })}") +
                (if (notFound.isEmpty()) "" else ", ${notFound.size} not found${few(notFound.map { it.toString() })}") +
                (if (blocked.isEmpty()) "" else ", ${blocked.size} found under a name the blocklist refuses, left out${few(blocked.map { it.toString() })}") +
                (if (unsearched.isEmpty()) "" else ", ${unsearched.size} not searched (${outcomes.first { it.failed != null }.failed?.take(120)}), left for the next run${few(unsearched.map { it.toString() })}") +
                if (orphans.isEmpty()) "" else ", ${orphans.size} left for the next run${few(orphans.map { it.toString() })}")
            return missing.mapNotNull { t -> if (t.id in lost) instead[t.id] else t }.distinctBy { it.id }
        }
        if (toAdd.isNotEmpty()) {
            onProgress(Progress(Progress.Step.ADDING, 0, toAdd.size))
            // Verso una playlist un blocco di 50 e' una chiamata sola. Verso i "brani preferiti" ogni
            // brano e' una chiamata a parte: blocchi piccoli, cosi' l'avanzamento si muove ogni pochi
            // brani invece di restare fermo per minuti.
            val oneByOne = if (MusicProvider.isLibrary(targetId)) job.keepOrder else dst.isLikes(targetId)
            val chunkSize = if (oneByOne) 10 else 50
            var blockWaits = 0
            // I "brani preferiti" mostrano per primo l'ultimo aggiunto: si aggiunge dall'ultimo al primo,
            // cosi' l'ordine dell'origine (il piu' recente in cima) si ritrova uguale nella destinazione.
            // Likes by the day they were liked: see LikeOrder.
            val additions = LikeOrder.additions(env, job, src, dst, targetId, toAdd, sources, plan.sourceOrder)
            // Keeping the order, a service that orders by the second of saving (Spotify's liked songs)
            // saves one track at a time; without it, in batches at full speed (MusicProvider.addsInOrder).
            kotlinx.coroutines.withContext(if (job.keepOrder) MusicProvider.OrderedAdds else kotlin.coroutines.EmptyCoroutineContext) {
            for (chunk in additions.chunked(chunkSize)) {
                // Stopped or limited: the rest waits for the next run, not one more request now.
                if (addStopped != null || limitedWhy != null) { notAdded += chunk; continue }
                if (offline) break
                // The internet gone, known to the phone: stop here; what was added stays, nothing is removed.
                if (NetError.knownOffline() && dst.serviceId != LocalFilesProvider.serviceId) { offline = true; break }
                // Cosa si sta aggiungendo adesso, in scheda e nella vista dal vivo, come per la ricerca.
                onProgress(Progress(Progress.Step.ADDING, added + alreadyThere.size, toAdd.size, chunk.first().live()))
                while (true) {
                    try {
                        val present = dst.addTracksReportingPresent(env, targetId, chunk)
                        val (there, fresh) = chunk.partition { it.id in present }
                        added += fresh.size
                        addedList += fresh
                        alreadyThere += there
                        fresh.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), null, SyncState.Outcome.ADDED)) }
                        there.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), it.live(), SyncState.Outcome.CACHED)) }
                        break
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // Stopped by the system (the worker's time is up, the app closed), not refused by
                        // the service: the run ends here and starts again later. Taken for a failed block
                        // it would be tried track by track, each one listed as not added.
                        throw e
                    } catch (e: com.xlollx.songport.model.TracksRefused) {
                        // The service took the block but for some tracks, which it named: those are not
                        // added, the rest are. Nothing is tried again (the added would go in twice).
                        val (refused, rest) = chunk.partition { it.id in e.refused }
                        val (there, fresh) = rest.partition { it.id in e.present }
                        added += fresh.size
                        addedList += fresh
                        alreadyThere += there
                        fresh.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), null, SyncState.Outcome.ADDED)) }
                        there.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), it.live(), SyncState.Outcome.CACHED)) }
                        refused.forEach { t ->
                            val why = e.refused[t.id].orEmpty()
                            rejected[t] = why
                            SyncState.item(job.id, SyncState.LiveItem(t.live(), why.take(80), SyncState.Outcome.ADD_FAILED))
                        }
                        env.log("engine", "${job.name}: ${dst.displayName} refused ${refused.size} of ${chunk.size} tracks and took the rest")
                        break
                    } catch (e: com.xlollx.songport.model.AddsLimited) {
                        // The service took part of the block and stopped (its limit): what it took is
                        // added, the rest is left for the next run, and nothing more is asked now.
                        val (left, rest) = chunk.partition { it.id in e.notAdded }
                        val (there, fresh) = rest.partition { it.id in e.present }
                        added += fresh.size
                        addedList += fresh
                        alreadyThere += there
                        fresh.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), null, SyncState.Outcome.ADDED)) }
                        there.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), it.live(), SyncState.Outcome.CACHED)) }
                        notAdded += left
                        limitedWhy = e.why
                        daily = daily ?: dailyLimit(e)
                        break
                    } catch (e: Exception) {
                        // Il servizio ha bloccato l'indirizzo e dice quanto aspettare: si aspetta, come
                        // nella ricerca, invece di dare per falliti brani che sono solo in attesa.
                        val asked = declaredWait(e.message)
                        if (asked != null && blockWaits < MAX_BLOCK_WAITS) {
                            blockWaits++
                            env.log("engine", "${dst.displayName} is blocked while adding: ${e.message?.take(160)}; waiting ${asked}s")
                            waitVisible(asked, onProgress)
                            continue
                        }
                        // No internet: not the tracks' fault, and trying them one by one would only list
                        // each as failed. The run stops here.
                        if (NetError.isOffline(e)) {
                            offline = true
                            env.log("engine", "${job.name}: connection lost while adding to ${dst.displayName} (${describe(e)}): stopped, $added added so far")
                            break
                        }
                        // The service limits the requests (an older connector says so as an error): trying
                        // the block track by track would only hammer it and list each as failed. Stop here.
                        if (isAddLimit(e)) {
                            notAdded += chunk
                            limitedWhy = e.message ?: e.javaClass.simpleName
                            daily = daily ?: dailyLimit(e)
                            break
                        }
                        // Un blocco fallito (id non piu' valido, ecc.): riprova brano per brano. The service
                        // may have taken part of the block, or all of it, before the error (YouTube one by one,
                        // TIDAL by 20, a timeout or a 5xx after the write): the target is read first and only
                        // what it does not hold is tried. Not read: nothing is tried, the block waits for the
                        // next run, which reads the target anyway.
                        var listedNow: List<Track> = emptyList()
                        val missing = try {
                            // Where a song goes in twice, a listing that lacks what is known to be there says nothing of the block either.
                            val fresh = if (!remembers(job, dst, targetId)) patient(onProgress, dst) { withContext(MusicProvider.FreshRead) { dst.tracks(env, targetId) } }
                                else patient(onProgress, dst) { WholeList.toAddTo(env, dst, targetId, plan.targetTracks + addedList, plan.targetHides) }.listing
                            listedNow = fresh
                            val ids = fresh.mapTo(HashSet()) { it.id }
                            val index = Matcher.TrackIndex(fresh)
                            val (took, missing) = chunk.partition { it.id in ids || index.either(it) != null }
                            if (took.isNotEmpty()) {
                                env.log("engine", "${job.name}: ${dst.displayName} failed a block of ${chunk.size} (${describe(e)}) after taking ${took.size}: not added again")
                                added += took.size
                                addedList += took
                                took.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), null, SyncState.Outcome.ADDED)) }
                            }
                            missing
                        } catch (e2: kotlinx.coroutines.CancellationException) {
                            throw e2
                        } catch (e2: Exception) {
                            env.log("engine", "${job.name}: a block of ${chunk.size} failed on ${dst.displayName} (${describe(e)}) and the target could not be read again (${describe(e2)}): left for the next run")
                            chunk.mapTo(maybeIn) { it.id }
                            if (NetError.isOffline(e2)) offline = true else notAdded += chunk
                            break
                        }
                        // #95: a server whose ids change. An id of the block it no longer has (a match saved
                        // before a scan of its library: Jellyfin answers 404 and the block fails with it) is
                        // not a song it refused: it is searched again in this run, and what is found is tried
                        // in its place. The rest go one by one as ever, no longer taken down with it. The
                        // server's answer about the ids decides, never the 404 alone (a playlist deleted
                        // meanwhile answers that too).
                        val retry = if (dst.checksIdsAtWrite && missing.isNotEmpty()) againAtWrite(missing, listedNow) else missing
                        for ((i, t) in retry.withIndex()) {
                            if (addStopped != null || offline) break
                            if (limitedWhy != null) { notAdded += retry.subList(i, retry.size); break }
                            try {
                                if (t.id in dst.addTracksReportingPresent(env, targetId, listOf(t))) {
                                    alreadyThere += t
                                    SyncState.item(job.id, SyncState.LiveItem(t.live(), t.live(), SyncState.Outcome.CACHED))
                                } else {
                                    added++; addedList += t
                                    SyncState.item(job.id, SyncState.LiveItem(t.live(), null, SyncState.Outcome.ADDED))
                                }
                                singleFails = 0
                            } catch (e2: kotlinx.coroutines.CancellationException) {
                                throw e2
                            } catch (e2: Exception) {
                                if (NetError.isOffline(e2)) {
                                    offline = true
                                    env.log("engine", "${job.name}: connection lost while adding to ${dst.displayName} (${describe(e2)}): stopped, $added added so far")
                                    break
                                }
                                if (e2 is com.xlollx.songport.model.AddsLimited || isAddLimit(e2)) {
                                    notAdded += retry.subList(i, retry.size)
                                    limitedWhy = (e2 as? com.xlollx.songport.model.AddsLimited)?.why ?: e2.message ?: e2.javaClass.simpleName
                                    daily = daily ?: dailyLimit(e2)
                                    break
                                }
                                rejected[t] = answer(e2)
                                SyncState.item(job.id, SyncState.LiveItem(t.live(), e2.message?.take(80), SyncState.Outcome.ADD_FAILED))
                                singleFails++
                                if (singleFails >= SYSTEMIC_ADD_FAILURES && added == 0 && alreadyThere.isEmpty()) {
                                    addStopped = e2.message ?: e2.javaClass.simpleName
                                    env.log("engine", "${job.name}: adding stopped, ${dst.displayName} refused the first $singleFails tracks one by one: ${addStopped?.take(300)}")
                                } else if (singleFails >= SYSTEMIC_REFUSALS_AFTER_ADDS) {
                                    // Refused one after another after some went in: the service, not the tracks
                                    // (a session gone mid-run; a few bad ids in a row are not that many). Adding
                                    // stops with its answer as the run's error; what was not tried is left over.
                                    addStopped = e2.message ?: e2.javaClass.simpleName
                                    notAdded += retry.subList(i + 1, retry.size)
                                    env.log("engine", "${job.name}: adding stopped, ${dst.displayName} refused $singleFails tracks in a row: ${addStopped?.take(300)}")
                                }
                            }
                        }
                        break
                    }
                }
                onProgress(Progress(Progress.Step.ADDING, added + alreadyThere.size, toAdd.size))
            }
            }
        }
        // #95: what this run added and the target does not show is an id its server no longer has (a
        // saved match from before a rescan, taken by the server as an entry that leads nowhere).
        // The ids found lost while adding are no match to save again (the plan's matches name them),
        // the songs found in their place are.
        var newMatches = plan.newMatches.filterValues { it !in lostAtWrite } + foundAgain
        var lostSeen = lostAtWrite.size
        var cut: com.xlollx.songport.model.PlaylistCut? = null
        if (plan.whole.isNotEmpty() && rejected.isNotEmpty() && !offline) added -= halfSongsOut(job, dst, targetId, plan.whole, rejected, addedList, sources.keys)
        if (dst.losesIds && addedList.any { it.id !in inWhole } && !offline && !MusicProvider.isLibrary(targetId)) {
            val checked = checkAdded(job, src, dst, targetId, addedList.filter { it.id !in inWhole }, sources, plan, onProgress)
            cut = checked?.cut
            if (checked != null) {
                val (lost, refound, present) = checked
                addedList.removeAll { it.id in lost }
                addedList += refound.values
                added += refound.size - lost.size
                lostSeen += lost.size
                val lostKeys = newMatches.filterValues { it in lost }.keys
                newMatches = newMatches - lostKeys + (refound + present).map { (s, t) -> FileStore.cacheKey(src.id, s.id, side(dst.id, job)) to t.id }
                val foundFor = (refound.keys + present.keys).mapTo(HashSet()) { it.id }
                unmatched += sources.filterKeys { it in lost }.values.filter { it.id !in foundFor }.distinctBy { it.id }
            }
        }
        if (blockedAtWrite.isNotEmpty()) {
            notes.remove(str("note_blocked", plan.blocked))
            notes += str("note_blocked", plan.blocked + blockedAtWrite.size)
        }
        if (lostSeen > 0) notes += str(if (dst.losesIds) "note_lost_matches" else "note_lost_matches_catalogue", dst.displayName, lostSeen)
        // Not found again in place of an id lost while adding: not found, like any other (#95).
        unmatched += notFoundAgain.filter { s -> unmatched.none { it.id == s.id } }
        // What the service refused, with its answer: one line per answer, each song named, and a note.
        val refused = rejected.entries.map { (t, why) -> (sources[t.id] ?: t) to why.ifBlank { "no reason given" } }.distinctBy { it.first.id }
        if (refused.isNotEmpty()) {
            for ((why, songs) in refused.groupBy({ it.second }, { it.first })) {
                env.log("engine", "${job.name}: ${dst.displayName} rejected ${songs.size} ${tracksWord(songs.size)} when added (\"$why\"): ${named(songs)}")
            }
            notes += str("note_rejected_adds", refused.size, dst.displayName, refused.take(3).joinToString("; ") { (s, why) -> "$s: $why" } + if (refused.size > 3) "; …" else "")
        }
        if (limitedWhy != null) {
            env.log("engine", "${job.name}: adding stopped, ${dst.displayName} limited the requests: ${limitedWhy?.take(300)}; " +
                "$added added, ${notAdded.size} ${tracksWord(notAdded.size)} left for the next run")
        }
        if (limitedWhy != null && notAdded.isNotEmpty()) notes += str("note_not_added_limited", notAdded.size, dst.displayName)
        if (alreadyThere.isNotEmpty()) {
            store.putPresentUnlisted(dst.id, targetId, alreadyThere.map { it.id })
            env.log("engine", "${job.name}: ${alreadyThere.size} tracks already on ${dst.displayName} but missing from its playlist listing: " +
                alreadyThere.take(20).joinToString("; ") + if (alreadyThere.size > 20) "; …" else "")
        }

        // What went in and what was found is kept before anything is removed: a removal the service
        // refuses fails the run, and the next one would not know what this one added.
        store.putLastWrites(job.id, LastWrites(targetId, addedList.map { it.id }.toSet(), emptySet(), System.currentTimeMillis()))
        store.putMatches(newMatches, auto = true)
        ownAdded(job, dst, targetId, plan.whole, addedList, started, notes)
        if (remembers(job, dst, targetId)) store.targetSongs(job.id)?.let { store.putTargetSongs(job.id, it.wrote(addedList.mapTo(HashSet()) { t -> t.id }, clock()).let { t -> t.copy(ids = t.ids + maybeIn) }) }
        cut?.let { throw it }

        var removed = 0
        var removedList: List<Track> = emptyList()
        val kept = HashSet<String>()
        // The removals the service answered: all of them in one call, but for a playlist of likes, which
        // takes one request per song: ten at a time there, so that Stop and Pause act in between.
        val asked = ArrayList<Track>()
        var removalsLimited: String? = null
        val removals = if (dst.isLikes(targetId) && !MusicProvider.isLibrary(targetId)) plan.toRemove.chunked(10) else listOf(plan.toRemove)
        if (plan.toRemove.isNotEmpty() && !offline && daily == null) for (block in removals) {
            if (offline || daily != null || removalsLimited != null) break
            onProgress(Progress(Progress.Step.REMOVING, asked.size, plan.toRemove.size, block.first().live()))
            var blockWaits = 0
            while (true) {
                try {
                    kept += dst.removeTracksReportingKept(env, targetId, block)
                    asked += block
                    break
                }
                catch (e: com.xlollx.songport.model.RemovalsLimited) {
                    // What it took is removed; the rest was not refused: the next run asks for it again.
                    kept += e.kept
                    asked += block.filter { it.id !in e.left }
                    removalsLimited = e.why
                    break
                }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    val wait = declaredWait(e.message)
                    if (wait != null && blockWaits < MAX_BLOCK_WAITS) { blockWaits++; waitVisible(wait, onProgress); continue }
                    // The internet went away: the run stops with what it added, said as such, instead of
                    // failing as a whole. The removals are planned again by the next run, on fresh listings.
                    if (NetError.isOffline(e)) {
                        offline = true
                        env.log("engine", "${job.name}: connection lost while removing from ${dst.displayName} (${describe(e)}): stopped")
                        break
                    }
                    // The quota of the day: the same, and what is left to remove is planned again after it renews.
                    daily = dailyLimit(e)
                    if (daily != null) {
                        env.log("engine", "${job.name}: the day's limit ran out while removing from ${dst.displayName}: the rest waits for the next run")
                        break
                    }
                    throw e
                }
            }
        }
        if (asked.isNotEmpty()) {
            val (stayed, gone) = asked.partition { it.id in kept }
            gone.forEach { SyncState.item(job.id, SyncState.LiveItem(it.live(), null, SyncState.Outcome.REMOVED)) }
            removedList = gone
            removed = gone.size
            TargetEntries.drop(entriesKey(dst, targetId), gone, dst.removesSingleEntry)
            if (gone.isNotEmpty()) env.log("engine", "${job.name}: ${gone.size} ${tracksWord(gone.size)} removed from ${dst.displayName}: ${named(gone)}")
            if (stayed.isNotEmpty()) {
                // Still listed after a removal the service answered: counted as nothing removed, and left alone for a while.
                store.putKeptOnRemoval(dst.id, targetId, stayed.map { it.id })
                env.log("engine", "${job.name}: ${dst.displayName} keeps ${stayed.size} ${tracksWord(stayed.size)} that removing does not take away: ${named(stayed)}")
            }
        }
        removalsLimited?.let { why ->
            val left = plan.toRemove.size - asked.size
            env.log("engine", "${job.name}: removing stopped, ${dst.displayName} limited the requests: ${why.take(300)}; $removed removed, $left ${tracksWord(left)} left for the next run")
            notes += str("note_not_removed_limited", left, dst.displayName)
        }
        // The extra copies of tracks the source holds once (see plan): never a reason to fail the run.
        if (plan.duplicates.isNotEmpty() && !offline && removalsLimited == null) {
            try {
                dst.removeTracks(env, targetId, plan.duplicates)
                TargetEntries.drop(entriesKey(dst, targetId), plan.duplicates, dst.removesSingleEntry)
                notes += str("note_duplicates_repaired", plan.duplicates.size)
                env.log("engine", "${job.name}: ${plan.duplicates.size} duplicate ${if (plan.duplicates.size == 1) "copy" else "copies"} removed from ${dst.displayName}: ${named(plan.duplicates)}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log("engine", "${job.name}: duplicates not removed from ${dst.displayName}: ${e.message?.take(120)}")
            }
        }
        // What this run wrote, for the next one to check against the target's listing.
        store.putLastWrites(job.id, LastWrites(targetId, addedList.map { it.id }.toSet(), removedList.map { it.id }.toSet(), System.currentTimeMillis()))

        if (removedList.isNotEmpty()) store.targetSongs(job.id)?.let { store.putTargetSongs(job.id, it.without(removedList.mapTo(HashSet()) { t -> t.id })) }

        // Before the state, which by itself says that this playlist has given its songs ([com.xlollx.songport.shared.NwayRestart.unanswered]).
        plan.twoWay?.takeIf { it.givesBut >= 0 && addStopped == null && !offline }?.let { tw ->
            store.listingGap(job.id)?.let { g ->
                val after = g.gave(tw.givesBut, tw.first, clock())
                // All it has to give, and far less than it counts: what only an exact copy holds may be the rest of it, so the user says once more that it may go.
                if (after.given && !g.given && tw.givesShort) com.xlollx.songport.shared.SharedGroups.sharedSide(job)?.let { com.xlollx.songport.shared.SharedGroups.group(env, it) }?.let { group ->
                    com.xlollx.songport.shared.Nway.members(env, group).filter { !it.main && !it.keepMine }.forEach { m -> changeJob(m.down) { it.copy(unconfirmedExact = true) } }
                }
                if (after != g) store.putListingGap(job.id, after)
            }
        }

        // The pair's common state, written again only by a run that read both sides whole, finished
        // its search and was not stopped while adding: anything less leaves the last one in place.
        plan.twoWay?.takeIf { it.complete && addStopped == null && !offline }?.let { tw ->
            val onTarget = addedList.mapTo(HashSet()) { it.id } + alreadyThere.map { it.id } + presentAgain
            val hub = job.target.provider == com.xlollx.songport.shared.SharedProvider.ID
            // The service's word is not its listing: what it added may show later or never, what it removed may stay.
            // Read once more, so that a song the user takes out before the next run is told from one that never showed.
            val written = addedList + removedList
            val listedNow = if (hub || written.isEmpty()) emptySet() else listedAfter(job, dst, targetId, written)
            // The link of a removed song goes when the song has gone; until then it is a removal still to be carried out.
            val gone = removedList.mapNotNullTo(HashSet()) { t -> t.id.takeIf { listedNow != null && it !in listedNow } }
            val adding = tw.adding.mapValues { (_, d) -> replacedAtWrite[d] ?: d }
            val now = tw.kept.filter { it.second !in gone } + tw.present.toList() + adding.filterValues { it in onTarget }.toList() + tw.parts.filter { (_, d) -> d in onTarget || d in tw.seenTarget }
            val srcSide = FileStore.sideKey(job.source.provider, job.source.playlistId)
            val dstSide = FileStore.sideKey(job.target.provider, targetId)
            // Kept in the order the pair first wrote it, whichever half writes now, unless that order
            // loses links: a song one side holds twice (the album's, the single's) has two on the other's
            // one, and must be on the left. A copy without its link would come back after its removal.
            val fromSrc = now.toMap()
            val fromDst = now.associate { (s, d) -> d to s }
            val flipped = if (fromSrc.size == fromDst.size) store.pairState(job)?.a == dstSide else fromDst.size > fromSrc.size
            val links = if (flipped) fromDst else fromSrc
            val linked = now.flatMapTo(HashSet()) { (s, d) -> listOf(s, d) }
            val unseen = if (hub) emptySet() else now.mapNotNullTo(HashSet()) { (_, d) -> d.takeIf { it !in tw.seenTarget && listedNow?.contains(it) != true } }
            store.putPairState(job, com.xlollx.songport.data.PairState(
                a = if (flipped) dstSide else srcSide, b = if (flipped) srcSide else dstSide, links = links, at = System.currentTimeMillis(), held = tw.held, hidden = tw.hidden,
                lost = tw.lost.mapValues { (_, ids) -> ids.filterKeys { it in linked } }.filterValues { it.isNotEmpty() },
                more = if (tw.parts.isEmpty() && store.pairState(job)?.more.isNullOrEmpty()) emptyMap() else now.map { (s, d) -> if (flipped) d to s else s to d }.distinct().filter { (x, y) -> links[x] != y }.groupBy({ it.first }, { it.second }),
                partsTold = tw.partsTold,
                unseen = mapOf(srcSide to now.mapNotNullTo(HashSet()) { (s, _) -> s.takeIf { it in tw.unseenSource } }, dstSide to unseen),
            ))
            env.log("engine", "${job.name}: two-way state ${if (tw.first) "noted" else "updated"}, ${links.size} ${tracksWord(links.size)} on both sides")
        }

        // Quanto l'utente ha gia' sistemato dal report provvisorio non deve ricomparire.
        val provisional = store.report(reportId)?.takeIf { it.partial }
        if (provisional != null) {
            val stillOpen = provisional.unmatchedTracks.map { it.id }.toHashSet()
            // Only what the provisional report listed can have been fixed from it: a song found missing
            // while adding (#95) came after it, and stays.
            val listedThen = plan.unmatched.mapTo(HashSet()) { it.id }
            unmatched.retainAll { it.id in stillOpen || it.id !in listedThen }
        }
        // The source's star ratings, on the tracks now on the target: never a reason to fail the run.
        val writer = RatingWriter.of(dst)
        var ratingsSet = 0
        if (job.copyRatings && writer != null && !offline && plan.rated.isNotEmpty()) {
            val adding = plan.toAdd.mapTo(HashSet()) { it.id }
            val onTarget = addedList.mapTo(HashSet()) { it.id } + alreadyThere.map { it.id }
            ratingsSet = copyRatings(job, writer, dst, plan.rated.filter { (_, d) -> d.id !in adding || d.id in onTarget }, notes, onProgress)
        }
        // A playlist rebuilt after its server's library changed goes back in the source's order, the
        // option or not: the songs found again would otherwise sit after the entries that were left.
        if (!offline && (plan.rebuild || job.keepOrder && !job.archive) && com.xlollx.songport.Features.reorderOn(dst) && !MusicProvider.isLibrary(targetId) && plan.sourceOrder.isNotEmpty()) {
            val out = removedList.mapTo(HashSet()) { it.id }
            val known = plan.targetListed - out + (addedList + alreadyThere).map { it.id } + plan.addsWaiting
            alignOrder(src, job.source.playlistId, dst, targetId, plan.sourceOrder, known, out - known, notes, onProgress)
        }
        // Found unsure in place of an id lost while adding (#95): asked about in the review like the plan's.
        val reviews = (provisional?.reviewTracks ?: plan.uncertain).let { base ->
            base + unsureAgain.filter { u -> base.none { it.source.id == u.source.id } }
        }
        return SyncReport(
            id = reportId, jobId = job.id, jobName = job.name, startedEpoch = started,
            durationMs = clock() - started,
            sourceCount = plan.sourceCount, targetCount = plan.targetCount, targetId = plan.targetPlaylistId, added = added, removed = removed,
            sourceService = job.source.provider, sourceName = job.source.playlistName, targetService = job.target.provider, targetName = job.target.playlistName,
            targetAccount = if (MusicProvider.isLibrary(plan.targetPlaylistId)) RunMoment.accountMark(runCatching { dst.accountName(env) }.getOrNull()) else "",
            // Not found only: a song the service refused when added was found (rejected, with its
            // answer); one it limited, or never asked once adding stopped, is not added (notAdded).
            unmatched = unmatched.map { it.toString() },
            // The refused too, as their source tracks: to fix in the review (another version) like the not found.
            unmatchedTracks = (unmatched + refused.map { it.first }).distinctBy { it.id },
            rejected = refused.associate { (s, why) -> s.id to why },
            ignored = plan.ignored,
            keptOut = plan.keptOut,
            reviewTracks = reviews,
            reviewAsked = reviews.map { it.source.id }.filter { it in plan.reviewAsked },
            removedTracks = removedList,
            // Favourites are added last-first: listed back in the source's order.
            addedTracks = (if (MusicProvider.isLibrary(targetId)) addedList.asReversed() else addedList).take(MAX_LISTED),
            notes = notes,
            error = if (offline) netText(NetError.Kind.OFFLINE) else addStopped?.let { if (it.startsWith(dst.displayName)) it else "${dst.displayName}: $it" },
            netError = if (offline) NetError.Kind.OFFLINE.name else null,
            suggestions = suggestionsFor(unmatched),
            absent = unmatched.filter { it.id in absent }.map { it.id },
            unavailable = unmatched.filter { it.id in unavailable }.map { it.id },
            heldBack = plan.heldBackRemovals,
            heldWhy = plan.heldWhy,
            searchInterrupted = plan.searchInterrupted,
            sourceEmpty = plan.sourceCount == 0 && plan.ignored == 0,
            notAdded = notAdded.map { it.toString() },
            addsWaiting = plan.addsWaiting.size,
            ratingsSet = ratingsSet,
            blocked = plan.blocked + blockedAtWrite.size,
            noVersion = plan.noVersion,
            dailyStop = daily?.let { dailyStop(job, it, plan.dailyStop?.next) } ?: plan.dailyStop,
        )
    }

    /**
     * Writes [targetId] anew with the entries its server lists (#95): those it counts and no longer
     * lists lead to no song and go, and no other. Never a reason to fail the run.
     */
    private suspend fun repairUnlisted(job: SyncJob, dst: MusicProvider, targetId: String, plan: SyncPlan, notes: MutableList<String>, onProgress: (Progress) -> Unit) {
        val unlisted = plan.unlistedToRepair
        try {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            val listed = patient(onProgress, dst) { WholeList.read(env, dst, targetId, plan.targetListed, lost = unlisted) }
            if (!dst.replaceTracks(env, targetId, listed)) return
            keepEntries(dst, targetId, listed)
            notes += str("note_unlisted_repaired", unlisted, dst.displayName)
            env.log("engine", "${job.name}: $unlisted ${if (unlisted == 1) "entry" else "entries"} that led to no song taken out of the target on ${dst.displayName}, ${listed.size} kept")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: com.xlollx.songport.model.PlaylistCut) { throw e } catch (e: Exception) {
            env.log("engine", "${job.name}: entries that lead to no song not taken out on ${dst.displayName}: ${e.message?.take(160)}")
        }
    }

    /**
     * Those of [tracks], just added or removed, that [targetId] lists now: read once, the quick way where
     * the service has one. Null when it cannot be read. Never a reason to fail the run.
     */
    private suspend fun listedAfter(job: SyncJob, dst: MusicProvider, targetId: String, tracks: List<Track>): Set<String>? =
        try {
            listing(job, dst, false, {}) { withContext(MusicProvider.FreshRead) { dst.findEntries(env, targetId, tracks) } }.mapTo(HashSet()) { it.id }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: ${dst.displayName} not read again after writing: ${e.message?.take(120)}")
            null
        }

    /**
     * What [checkAdded] found: the ids lost, and by source track the songs written in their place and those
     * the target already lists. [cut]: the target was left short meanwhile, the run's error once what it
     * added and matched is kept.
     */
    private data class Checked(val lost: Set<String>, val refound: Map<Track, Track>, val present: Map<Track, Track>, val cut: com.xlollx.songport.model.PlaylistCut? = null)

    /**
     * The target read again after adding (#95): an added id it does not list is a song its server no
     * longer has. Each such id is forgotten and its source track searched once more (one the user
     * chose in the review by that song's own names, see [chosenAgain]); what is found is written
     * with the target's listing in one go (the entries that lead nowhere go), where the server can and
     * lists the target whole, else added; one the target lists already is there. Null when every addition is listed.
     * Never a reason to fail the run.
     */
    private suspend fun checkAdded(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, targetId: String, added: List<Track>, sources: Map<String, Track>,
        plan: SyncPlan, onProgress: (Progress) -> Unit,
    ): Checked? {
        try {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            val listed = patient(onProgress, dst) { dst.tracks(env, targetId) }
            val ids = listed.mapTo(HashSet()) { it.id }
            val unlisted = added.map { it.id }.filterTo(LinkedHashSet()) { it !in ids }
            if (unlisted.isEmpty()) return null
            // Each searched once more: found again under the same id, the song is there (a listing behind
            // the write), not lost; under another id, that one replaces it. The user's choices are read
            // before the lost matches are forgotten (their choices with them), to follow their songs.
            val choices = unlisted.mapNotNull { id -> sources[id]?.let { s -> choiceFor(job, src, dst, s)?.let { s.id to it } } }.toMap()
            val lost = LinkedHashSet<String>()
            val refound = LinkedHashMap<Track, Track>()
            val present = LinkedHashMap<Track, Track>()
            val unsearched = LinkedHashMap<Track, String>()
            // On the target though its listing leaves them out: found again under the same id, or not known to be lost.
            val hidden = LinkedHashSet<String>()
            for (id in unlisted) {
                val s = sources[id]
                val choice = s?.let { choices[it.id] }
                val found = if (s == null) null else try {
                    if (choice?.chosen != null) chosenAgain(dst, targetId, s, choice, listed, emptySet(), job.policy)
                    else searchScored(dst, targetId, s, job.policy)?.track
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { unsearched[s] = id; null }
                if (found?.id == id) { hidden += id; continue }
                lost += id
                if (s != null && found != null && found.id !in unlisted) { if (found.id in ids) present[s] = found else refound[s] = found }
            }
            // Not searched (the service failed): the server itself may say whether it still has the id.
            if (unsearched.isNotEmpty()) {
                val asked = unsearched.values.toSet()
                val gone = try { dst.lostIds(env, asked) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                hidden += if (gone == null) asked else asked - gone
                if (gone != null) { lost -= asked - gone; unsearched.values.retainAll(gone) }
            }
            if (lost.isEmpty()) return null
            env.log("engine", "${job.name}: ${dst.displayName} does not show ${lost.size} of the ${added.size} tracks just added: ids it no longer has (its library was rescanned); searched again")
            store.forgetMatchesTo(dst.id, lost)
            for ((s, t) in refound + present) choices[s.id]?.let { keepChoice(job, src, dst, s, it, t) }
            for ((s, id) in unsearched) choices[s.id]?.let { keepChoice(job, src, dst, s, it, null, id) }
            // The songs the listing left out are written with it: anew from the listing alone, the target
            // would lose them; only added to, it would keep the entries that lead nowhere for good. Any
            // other song it lacks (seen before the additions, or counted) means it is not one to write.
            val whole = if (refound.isEmpty()) null else try {
                WholeList.read(env, dst, targetId, plan.targetListed + (ids - unlisted), lost = unlisted.size + plan.unlistedToRepair)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log("engine", "${job.name}: the songs found again are added, the entries that lead to no song stay: ${e.message?.take(160)}"); null
            }
            val shown = whole ?: listed
            val all = shown + added.filter { a -> a.id in hidden && shown.none { it.id == a.id } }.distinctBy { it.id } + refound.values
            var cut: com.xlollx.songport.model.PlaylistCut? = null
            val anew = whole != null && try { dst.replaceTracks(env, targetId, all) } catch (e: com.xlollx.songport.model.PlaylistCut) { cut = e; true }
            if (refound.isNotEmpty() && !anew) dst.addTracks(env, targetId, refound.values.toList())
            if (refound.isNotEmpty()) keepEntries(dst, targetId, all)
            env.log("engine", "${job.name}: ${refound.size} of the ${lost.size} found again on ${dst.displayName}" + (if (anew) ", the target written anew" else "") +
                if (present.isEmpty()) "" else ", ${present.size} already there under a new id${few(present.values.map { it.toString() })}")
            return Checked(lost, refound, present, cut)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: com.xlollx.songport.model.PlaylistCut) {
            return Checked(emptySet(), emptyMap(), emptyMap(), e)
        } catch (e: Exception) {
            env.log("engine", "${job.name}: additions not checked on ${dst.displayName}: ${e.message?.take(160)}")
            return null
        }
    }

    /** The user's own choice in the review for [s] on [job]'s target (a song chosen, or a match kept); null when none, or "Ignore". */
    private fun choiceFor(job: SyncJob, src: MusicProvider, dst: MusicProvider, s: Track): ReviewDecision? =
        store.data.reviewDecisions[FileStore.cacheKey(src.id, s.id, side(dst.id, job))]?.takeIf { it.kind != DecisionKind.IGNORE }

    /**
     * #95: the song the user chose in the review for [s] ([choice]), after its id was lost (the
     * server scanned its library anew and gave it another): in [listed] (the target as read) first,
     * else by a search for that song's own names. Only that very song (the same artist, title and
     * version), the closest to [s] where the library holds it more than once, never one of [gone]. A
     * search by the source's names may well miss it: that is why it was chosen by hand ("s!r!").
     * Null when the choice names no song, or the server holds none so. A search that fails throws.
     */
    private suspend fun chosenAgain(
        dst: MusicProvider, targetId: String?, s: Track, choice: ReviewDecision, listed: Collection<Track>, gone: Set<String>, policy: MatchPolicy,
    ): Track? {
        val named = choice.chosen?.takeIf { it.title.isNotBlank() } ?: return null
        val wanted = named.track("").copy(kind = s.kind)
        val key = Wanted.titleKey(wanted)
        fun pick(found: Collection<Track>) = found
            .filter { it.id !in gone && it.kind == s.kind && Wanted.titleKey(Track(it.id, it.title, listOf(it.artistLine))) == key }
            .maxByOrNull { Matcher.score(s, it, policy) }
        return pick(listed) ?: pick(dst.searchFor(env, wanted, targetId))
            // Chosen by hand because the server's search does not give it: among its artist's songs (#220).
            ?: if (wanted.kind.isEmpty()) pick(songsBy(dst, named.artist)) else null
    }

    /**
     * The user's [choice] for [s] follows its song to [now], the id the server gives it after a scan
     * of its library: the saved match and the choice, both still the user's (when it was made too).
     * [now] null: the song could not be searched again ([lostId] stays, with the choice, for the next
     * run to try again: forgotten, the choice would be lost, and the track searched by its own names).
     */
    private fun keepChoice(job: SyncJob, src: MusicProvider, dst: MusicProvider, s: Track, choice: ReviewDecision, now: Track?, lostId: String? = null) {
        val key = FileStore.cacheKey(src.id, s.id, side(dst.id, job))
        val id = now?.id ?: lostId ?: return
        store.putMatches(mapOf(key to id))
        store.recordDecisions(mapOf(key to if (now == null) choice else choice.copy(track = now.id, chosen = Named.of(now) ?: choice.chosen, tracks = if (choice.tracks.size == 1) SongParts.said(listOf(now)) else choice.tracks)))
    }

    /**
     * #95, before the search: the user's [choices] in the review (each source track with its choice
     * and the id lost) for saved matches the server no longer has follow their songs, each to the one
     * the target lists or the server holds by that song's own names ([chosenAgain]): the saved match
     * and the choice point there, so the run finds it on the target or adds it. One the server holds
     * no more goes, its track searched by its own names; one not searched (an error) stays as it was.
     */
    private suspend fun carryChoices(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, targetId: String?, choices: List<Triple<Track, ReviewDecision, String>>,
        listed: Collection<Track>, gone: Set<String>, policy: MatchPolicy,
    ) {
        if (choices.isEmpty()) return
        val found = ArrayList<Track>()
        for ((s, choice, lostId) in choices) {
            try {
                val now = chosenAgain(dst, targetId, s, choice, listed, gone, policy) ?: continue
                keepChoice(job, src, dst, s, choice, now)
                found += now
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                keepChoice(job, src, dst, s, choice, null, lostId)
            }
        }
        env.log("engine", "${job.name}: ${found.size} of the ${choices.size} songs chosen in the review among them found again on ${dst.displayName} under a new id${few(found.map { it.toString() })}")
    }

    /** A source track whose match on the target is an id its server no longer has, searched again at write time ([searchLostAgain]). */
    private class Again(val lostId: String, val source: Track, val found: Track?, val score: Double?, val failed: String?)

    /**
     * #95, at write time: [lost], ids the target's server refused and no longer has, each with its
     * source track. Each track is searched again: one the user settled in the review only as the song
     * they chose ([chosenAgain]; their choice follows it), any other as a search finds it. The lost
     * matches are forgotten. [listed]: the target as read now. Answers each one's outcome, in order
     * ([Again.score] null: the user's own song; [Again.failed]: the search's error).
     */
    private suspend fun searchLostAgain(
        job: SyncJob, src: MusicProvider, dst: MusicProvider, targetId: String, lost: Map<String, Track>, listed: Collection<Track>,
        refused: (Track) -> Boolean = { false },
    ): List<Again> {
        val choices = lost.values.mapNotNull { s -> choiceFor(job, src, dst, s)?.let { s.id to it } }.toMap()
        val out = lost.map { (id, s) ->
            val choice = choices[s.id]
            try {
                // The user's own song, found again or on another edition of its album (never another
                // recording of the source's); any other song as a search finds it, else on another edition.
                if (choice?.chosen != null) Again(id, s, chosenAgain(dst, targetId, s, choice, listed, lost.keys, job.policy) ?: chosenElsewhere(job, dst, s, choice, id, lost.keys), null, null)
                else (searchScored(dst, targetId, s, job.policy, exclude = lost.keys) ?: otherEdition(job, dst, s, id, lost.keys))
                    .let { Again(id, s, it?.track, it?.score, null) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Again(id, s, null, null, describe(e))
            }
        }
        store.forgetMatchesTo(dst.id, lost.keys)
        // A song found under a name the blocklist refuses keeps no match: its choice follows nothing.
        for (a in out) choices[a.source.id]?.let { keepChoice(job, src, dst, a.source, it, a.found?.takeUnless(refused), a.lostId.takeIf { a.failed != null }) }
        return out
    }

    /**
     * A song whose id the target refused and no search finds under another one: the same song on
     * another edition of its album, where the target can list those ([MusicProvider.otherEditions];
     * Qobuz, 18/12/2026: an edition kept out of the account's country is all its search gives).
     * Scored as a search's results, at the run's own threshold; [exclude]d ids never. Its failure is
     * logged and the song stays not found, as before.
     */
    private suspend fun otherEdition(job: SyncJob, dst: MusicProvider, source: Track, lostId: String, exclude: Set<String>, sameAs: String? = null): Matcher.Scored? {
        if (source.kind.isNotEmpty()) return null
        if (source.album.isBlank()) {
            if (dst.checksIdsAtWrite) env.log("engine", "${job.name}: $source not looked for on another edition on ${dst.displayName}: the song has no album")
            return null
        }
        val found = try {
            dst.otherEditions(env, source, lostId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: other editions of ${source.album} not read on ${dst.displayName}: ${e.message?.take(120)}")
            return null
        }
        if (found.said.isEmpty() && found.songs.isEmpty()) return null
        val policy = job.policy.on(dst)
        // [sameAs]: only that very recording (a live take stays live), ranked among its kind only.
        val best = Matcher.bestScored(source, found.songs.filter { it.id !in exclude && it.available != false && (sameAs == null || keyOf(it) == sameAs) }, 0.0, policy)
        if (best == null || best.score < policy.acceptThreshold) {
            // One line for each song not taken: which step left it out, or how close the nearest came.
            val title = Matcher.normalizeTitle(source.title)
            val why = when {
                found.unplayable.any { Matcher.normalizeTitle(it.title) == title } -> "on the album, but ${dst.displayName} does not stream it there"
                best != null -> "nearest ${best.track.title} (id ${best.track.id}) at ${Math.round(best.score * 100)}%, ${Math.round(policy.acceptThreshold * 100)}% needed"
                else -> "no song of that title on the albums read"
            }
            env.log("engine", "${job.name}: $source not found on another edition on ${dst.displayName}: ${found.said}; $why")
            return null
        }
        env.log("engine", "${job.name}: $source found on another edition of its album on ${dst.displayName} (${best.track.album.ifBlank { "?" }}, id ${best.track.id})")
        return best
    }

    /**
     * The song the user chose for [s] ([choice]), its id [lostId] gone: the same song (its title and
     * artist as chosen, so a live take stays a live take) on another edition of [s]'s album
     * ([otherEdition]). Null where none has that very title, or the album is not known.
     */
    private suspend fun chosenElsewhere(job: SyncJob, dst: MusicProvider, s: Track, choice: ReviewDecision, lostId: String, gone: Set<String>): Track? {
        val named = choice.chosen?.takeIf { it.title.isNotBlank() } ?: return null
        val wanted = named.track("").copy(album = s.album, kind = s.kind)
        val key = Wanted.titleKey(wanted)
        return otherEdition(job, dst, wanted, lostId, gone, sameAs = key)?.track?.takeIf { keyOf(it) == key }
    }

    /** A song's title and artist as [Wanted.titleKey] reads them, its artists on one line. */
    private fun keyOf(t: Track): String = Wanted.titleKey(Track(t.id, t.title, listOf(t.artistLine)))

    /**
     * [SyncJob.copyRatings]: the source's stars on the target tracks they match ([SyncPlan.rated]). A
     * song's rating is set where it differs from the one the target listed; an album's (the first
     * album rating among the source's songs on it) where it differs from the one the service gives,
     * read once per album. Unrated songs and albums are never touched. A rating the service refuses
     * is noted, never the run's failure; refused from the start several times, the rest is left.
     * Returns how many ratings were set.
     */
    private suspend fun copyRatings(
        job: SyncJob, writer: RatingWriter, dst: MusicProvider, rated: List<Pair<Track, Track>>,
        notes: MutableList<String>, onProgress: (Progress) -> Unit,
    ): Int {
        var set = 0
        var failures = 0
        var why: String? = null
        suspend fun attempt(block: suspend () -> Unit): Boolean {
            if (failures >= SYSTEMIC_ADD_FAILURES && set == 0) { failures++; return false }
            return try {
                patient(onProgress, dst) { block() }
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (why == null) why = e.message ?: e.javaClass.simpleName
                false
            }
        }
        // A target track known only by id (a saved match, not listed or searched this run) has no album
        // id nor rating: asked once, so its album's stars are set now rather than on the next run.
        val asked = HashMap<String, Track?>()
        val rated = rated.map { (s, d) ->
            if (d.albumId != null || (s.rating <= 0 && s.albumRating <= 0)) return@map s to d
            val now = asked.getOrPut(d.id) {
                try { patient(onProgress, dst) { writer.song(env, d.id) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            }
            s to (now?.let { d.copy(albumId = it.albumId, rating = it.rating) } ?: d)
        }
        val songs = HashSet<String>()
        for ((s, d) in rated) {
            if (s.rating <= 0 || !songs.add(d.id) || s.rating == d.rating) continue
            var changed = false; if (attempt { changed = writer.setSongRating(env, d.id, s.rating) } && changed) set++
        }
        val albums = LinkedHashMap<String, Int>()
        for ((s, d) in rated) if (s.albumRating > 0) d.albumId?.let { albums.putIfAbsent(it, s.albumRating) }
        for ((albumId, stars) in albums) {
            var current = 0
            if (!attempt { current = writer.albumRating(env, albumId) } || current == stars) continue
            var changed = false; if (attempt { changed = writer.setAlbumRating(env, albumId, stars) } && changed) set++
        }
        if (set > 0) env.log("engine", "${job.name}: $set star ${if (set == 1) "rating" else "ratings"} set on ${dst.displayName}")
        if (failures > 0) {
            notes += str("note_ratings_failed", failures, dst.displayName)
            env.log("engine", "${job.name}: $failures star ${if (failures == 1) "rating" else "ratings"} not set on ${dst.displayName}: ${why?.take(200)}")
        }
        return set
    }

    /**
     * The run of a stars-only sync ([SyncJob.starsOnly], #102): no playlist is touched; the stars of
     * the rated songs the plan found go on the target as [copyRatings] sets them. Songs known only
     * by a saved match take their album and current stars from the server's whole listing, read
     * once where it gives one, rather than from a call per song.
     */
    private suspend fun applyStars(job: SyncJob, plan: SyncPlan, started: Long, reportId: String, onProgress: (Progress) -> Unit): SyncReport {
        val dst = providers(job).second
        val notes = ArrayList(plan.notes)
        val writer = RatingWriter.of(dst)
        var set = 0
        if (writer != null && plan.rated.isNotEmpty()) {
            val listed = if (plan.rated.count { it.second.albumId == null } < STARS_LISTING_FROM) emptyMap() else try {
                patient(onProgress, dst) { dst.librarySongs(env) }.associateBy { it.id }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log("engine", "${job.name}: ${dst.displayName}'s songs not listed (${e.message?.take(120)}): asked one by one"); emptyMap()
            }
            set = copyRatings(job, writer, dst, plan.rated.map { (s, d) -> s to (if (d.albumId == null) listed[d.id] ?: d else d) }, notes, onProgress)
        }
        // What the person already settled from the provisional report does not come back.
        val unmatched = ArrayList(plan.unmatched)
        val provisional = store.report(reportId)?.takeIf { it.partial }
        if (provisional != null) provisional.unmatchedTracks.map { it.id }.toHashSet().let { open -> unmatched.retainAll { it.id in open } }
        val reviews = provisional?.reviewTracks ?: plan.uncertain
        return SyncReport(
            id = reportId, jobId = job.id, jobName = job.name, startedEpoch = started, durationMs = clock() - started,
            sourceCount = plan.sourceCount, unmatched = unmatched.map { it.toString() }, unmatchedTracks = unmatched, ignored = plan.ignored, keptOut = plan.keptOut,
            reviewTracks = reviews, notes = notes, suggestions = suggestionsFor(unmatched), absent = unmatched.filter { it.id in absent }.map { it.id },
            unavailable = unmatched.filter { it.id in unavailable }.map { it.id },
            searchInterrupted = plan.searchInterrupted, ratingsSet = set, blocked = plan.blocked, noVersion = plan.noVersion,
            dailyStop = plan.dailyStop,
        )
    }

    /** A stars-only sync's song settled by hand ([SyncJob.starsOnly]): its stars now, not at the next run. Never an error. */
    private suspend fun starsNow(job: SyncJob, dst: MusicProvider, source: Track, chosen: Track) {
        val stars = withComputedRating(job, source).rating
        val writer = RatingWriter.of(dst) ?: return
        if (!job.starsOnly || stars <= 0) return
        try { writer.setSongRating(env, chosen.id, stars) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("engine", "${job.name}: stars not set on ${dst.displayName} now (${e.message?.take(120)}): on the next run")
        }
    }

    // ------------------------------------------------------------------ revisione abbinamenti

    /** L'abbinamento incerto va bene: resta in cache, sparisce dalla lista da rivedere. */
    fun confirmMatch(reportId: String, review: MatchReview) = confirmMatches(reportId, listOf(review))

    /** [confirmMatch] for several uncertain matches at once. */
    fun confirmMatches(reportId: String, reviews: Collection<MatchReview>) {
        if (reviews.isEmpty()) return
        store.report(reportId)?.let { store.job(it.jobId) }?.let { job ->
            // A song of several tracks with one that its server no longer has: right as it is now, with the others.
            val (left, whole) = reviews.partition { r -> r.parts.any { it.id.isBlank() } }
            decided(job.source.provider, side(job.target.provider, job), whole.associate { it.source.id to ReviewDecision(DecisionKind.KEEP, it.chosen.id, System.currentTimeMillis(), Named.of(it.source), Named.of(it.chosen)) })
            for (r in left) keepAs(job.source.provider, side(job.target.provider, job), r.source, r.parts.filter { it.id.isNotBlank() }.ifEmpty { listOf(r.chosen) })
        }
        dropReviews(reportId, reviews)
    }

    /**
     * The two songs of each of [reviews] are two, not one in two versions: remembered for both ways
     * ([FileStore.putTwoSongs]). Nothing is written to a playlist now: the next run looks for the source's
     * song on its own, and the target's is one more song there (an exact copy takes it off, as any the source lacks).
     */
    fun twoSongs(job: SyncJob, reviews: Collection<MatchReview>) {
        store.putTwoSongs(job.source.provider, job.target.provider, reviews.map { it.source.id to it.chosen.id })
        store.forgetMisses(job, reviews.map { it.source.id })
    }

    /** [twoSongs] from the list of every sync ([ToFix]): of [item] and the song proposed for it, in each sync that matched them. */
    fun twoSongs(item: ToFix.Item) = item.places.forEach { p ->
        // The song that the row shows: another sync may have matched another one, which nobody was asked about here.
        val chosen = p.chosen?.takeIf { it.id == item.suggestion?.id } ?: return@forEach
        store.job(p.jobId)?.let { twoSongs(it, listOf(MatchReview(item.track, chosen, p.score))) }
    }

    /**
     * The syncs between the two services of [job], either way, that make an exact copy: once two songs are told
     * apart ([twoSongs]) they are for all of them, and the next run of these takes off the one its source lacks.
     * To be named before the person answers.
     */
    fun copiesBetween(job: SyncJob): List<SyncJob> {
        fun sides(j: SyncJob) = FileStore.family(j.source.provider) to FileStore.family(j.target.provider)
        val (from, to) = sides(job)
        return store.data.syncs.filter { j -> j.mirrorRemovals && !j.archive && sides(j).let { it == (from to to) || it == (to to from) } }
    }

    /** [tracks], one or several that together are it ([SongParts]), are [source] for every sync between the two services: the person's choice. */
    private fun keepAs(srcProvider: String, dstProvider: String, source: Track, tracks: List<Track>) {
        val key = FileStore.cacheKey(srcProvider, source.id, dstProvider)
        store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, tracks.first().id, System.currentTimeMillis(), Named.of(source), Named.of(tracks.first()), SongParts.said(tracks))))
        store.putMatches(mapOf(key to tracks.first().id))
    }

    /** The tracks that [review]'s song is on the target now: its match, or all those of a song that is several ([SongParts]). */
    private fun tracksOf(job: SyncJob, dst: MusicProvider, review: MatchReview): List<Track> =
        (listOf(review.chosen) + review.parts + store.partsOf(job.source.provider, review.source.id, side(dst.id, job)).map { it.track() }).filter { it.id.isNotBlank() }.distinctBy { it.id }

    /** The ticked results of a search, in the order they were ticked: two to [SongParts.MAX] different ones. */
    private fun ticked(tracks: List<Track>, job: SyncJob? = null): List<Track> = tracks.distinctBy { it.id }.also {
        if (it.isEmpty() || it.size > (if (job == null || SongParts.offered(job)) SongParts.MAX else 1)) throw ProviderException(str("error_parts_count", SongParts.MAX))
    }

    /**
     * [tracks], that together are one song, on the playlist [targetId]: those it lacks added in one go, in order. Refused one,
     * what went in for it is taken out again and the refusal thrown: never half a song.
     */
    private suspend fun addWhole(dst: MusicProvider, targetId: String, tracks: List<Track>) {
        val before = dst.tracks(env, targetId).mapTo(HashSet()) { it.id }
        val missing = tracks.filter { it.id !in before }
        if (missing.isEmpty()) return
        try {
            dst.addTracks(env, targetId, missing)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (dst.canRemoveTracks) try {
                val now = withContext(MusicProvider.FreshRead) { dst.tracks(env, targetId) }.mapTo(HashSet()) { it.id }
                missing.filter { it.id in now }.let { if (it.isNotEmpty()) removeEntries(dst, targetId, it) }
            } catch (e2: kotlinx.coroutines.CancellationException) { throw e2 } catch (e2: Exception) {
                env.log("engine", "${dst.displayName}: a part of a song may be left on the playlist: ${e2.message?.take(120)}")
            }
            throw if (e is ProviderException) e else ProviderException("${dst.displayName}: ${answer(e)}")
        }
        wroteTo(dst, targetId)
    }

    /** Out of the run's to-check list, without saying the match was right. */
    private fun dropReviews(reportId: String, reviews: Collection<MatchReview>) {
        val ids = reviews.map { it.source.id }.toHashSet()
        if (ids.isEmpty()) return
        store.updateReport(reportId) { r -> r.copy(reviewTracks = r.reviewTracks.filter { it.source.id !in ids }) }
    }

    /** The target side of [job]'s cache keys ([FileStore.matchTarget]): the service, with the kind of a library target. */
    private fun side(dstId: String, job: SyncJob) = FileStore.matchTarget(dstId, job.target.playlistId)

    /** The review's choices, by source track id, kept with their time for the user's own server (ReviewDecisions). */
    private fun decided(srcProvider: String, dstProvider: String, choices: Map<String, ReviewDecision>) =
        store.recordDecisions(choices.mapKeys { FileStore.cacheKey(srcProvider, it.key, dstProvider) })

    /**
     * Uncertain matches that are wrong, with no replacement wanted: the chosen tracks leave the
     * target (where its API allows removals) and the source tracks stay out of every future sync
     * to that service, as "Ignore" does for a track that was not found. A target track that another
     * source track still matches stays. Returns how many tracks were taken off the target.
     */
    suspend fun discardMatches(job: SyncJob, reportId: String?, reviews: Collection<MatchReview>): Int {
        if (reviews.isEmpty()) return 0
        val (src, dst) = providers(job)
        val targetId = written(job)
        val leaving = reviews.map { it.source.id }.toHashSet()
        var removed = 0
        if (dst.canRemoveTracks && targetId != null) {
            val theirs = reviews.flatMap { tracksOf(job, dst, it) }.distinctBy { it.id }
            val wrong = theirs.filter { t -> store.sourcesMatchedTo(src.id, side(dst.id, job), t.id).all { it in leaving } }
            if (wrong.isNotEmpty()) removed = removeEntries(dst, targetId, wrong).size
        }
        ignoreAll(job, src.id, dst.id, leaving)
        if (reportId != null) dropReviews(reportId, reviews)
        return removed
    }

    /**
     * L'abbinamento era sbagliato: aggiunge il brano scelto, corregge la cache per le sync future e
     * toglie il brano errato dalla destinazione (dove l'API lo permette).
     * The chosen song is added and saved before the wrong one leaves: a removal with no addition
     * after it (the service refused the song, the network went) reads in a two-way pair as the user
     * taking the song off, and the pair's next run took it off the source too. A removal that fails
     * leaves the wrong song next to the right one, as on a service that removes nothing. The wrong
     * song stays when another source track is still matched to it (as in [discardMatches]), and
     * nothing is written when the song chosen is the one already there.
     */
    suspend fun replaceMatch(job: SyncJob, reportId: String?, review: MatchReview, chosen: Track) {
        val (src, dst) = providers(job)
        val targetId = written(job)
            ?.takeIf { chosen.id != review.chosen.id }
        if (targetId != null) {
            dst.addTracks(env, targetId, listOf(chosen))
            wroteTo(dst, targetId)
        }
        starsNow(job, dst, review.source, chosen)
        val shared = store.sourcesMatchedTo(src.id, side(dst.id, job), review.chosen.id).any { it != review.source.id }
        store.putMatches(mapOf(FileStore.cacheKey(src.id, review.source.id, side(dst.id, job)) to chosen.id))
        decided(src.id, side(dst.id, job), mapOf(review.source.id to ReviewDecision(DecisionKind.MATCH, chosen.id, System.currentTimeMillis(), Named.of(review.source), Named.of(chosen), SongParts.said(listOf(chosen)))))
        if (reportId != null) dropReviews(reportId, listOf(review))
        if (targetId != null && dst.canRemoveTracks && !shared) removeEntries(dst, targetId, listOf(review.chosen))
    }

    /**
     * [replaceMatch] with several tracks that together are the song ([SongParts]), in order; or with one where the song was several.
     * All of them are there and saved before the ones it no longer is leave.
     */
    suspend fun replaceMatch(job: SyncJob, reportId: String?, review: MatchReview, chosen: List<Track>) {
        val tracks = ticked(chosen, job)
        val (src, dst) = providers(job)
        val before = tracksOf(job, dst, review)
        if (tracks.size == 1 && before.size == 1) return replaceMatch(job, reportId, review, tracks.first())
        val targetId = written(job)
        if (targetId != null) addWhole(dst, targetId, tracks)
        starsNow(job, dst, review.source, tracks.first())
        keepAs(src.id, side(dst.id, job), review.source, tracks)
        if (reportId != null) dropReviews(reportId, listOf(review))
        val wrong = before.filter { b -> tracks.none { it.id == b.id } && store.sourcesMatchedTo(src.id, side(dst.id, job), b.id).isEmpty() }
        if (targetId != null && dst.canRemoveTracks && wrong.isNotEmpty()) removeEntries(dst, targetId, wrong)
    }

    /**
     * The To fix list's "Accept" and "Use this" ([ToFix]): [chosen] is the song for [item], in every
     * sync that lists it. The saved match is written first, in one write, with the track out of
     * those syncs' lists: stopped after that, nothing is lost, each sync adds the song at its next
     * run. Then each target playlist gets it now, once (two syncs writing to one playlist add it
     * once; a playlist that holds it as its uncertain match is left alone, another uncertain match
     * leaves it). A playlist that fails is named in the outcome, never retried here: the next run
     * of its sync compares with what the playlist holds, so nothing is added twice.
     */
    suspend fun fixEverywhere(item: ToFix.Item, chosen: Track): ToFix.Outcome = fixEverywhere(item, listOf(chosen))

    /** [fixEverywhere] with several tracks that together are the song ([SongParts]), in order. */
    suspend fun fixEverywhere(item: ToFix.Item, tracks: List<Track>): ToFix.Outcome {
        val all = ticked(tracks).also { if (it.size > 1 && '#' in item.target) throw ProviderException(str("error_parts_count", 1)) }
        val chosen = all.first()
        val before = SongParts.of(store.data, item.key).map { it.track() }.filter { it.id.isNotBlank() }
        val places = ToFix.settle(store, item, chosen.id, chosen = chosen, tracks = all)
        return applied(places) { job, dst, targetId, place ->
            if (all.size > 1 || before.isNotEmpty()) {
                addWhole(dst, targetId, all)
                val wrong = (listOfNotNull(place.chosen) + before).distinctBy { it.id }.filter { b -> all.none { it.id == b.id } && store.sourcesMatchedTo(job.source.provider, side(dst.id, job), b.id).isEmpty() }
                if (dst.canRemoveTracks && wrong.isNotEmpty()) removeEntries(dst, targetId, wrong)
                return@applied
            }
            if (place.chosen?.id == chosen.id) return@applied
            // The song chosen first, as in replaceMatch: the old match never leaves with nothing in its place.
            dst.addTracks(env, targetId, listOf(chosen))
            wroteTo(dst, targetId)
            // The old match leaves the playlist only when no other source track is matched to it (as in ignoreEverywhere).
            val old = place.chosen
            if (old != null && dst.canRemoveTracks && store.sourcesMatchedTo(job.source.provider, side(dst.id, job), old.id).isEmpty()) removeEntries(dst, targetId, listOf(old))
        }
    }

    /**
     * The To fix list's "Ignore this track": [item] is not on the target service, for every sync
     * (written first, as in [fixEverywhere]). An uncertain match then leaves the playlists that
     * hold it, where the service allows removals and no other source track matches it.
     */
    suspend fun ignoreEverywhere(item: ToFix.Item): ToFix.Outcome {
        val before = SongParts.of(store.data, item.key).map { it.track() }.filter { it.id.isNotBlank() }
        val places = ToFix.settle(store, item, null)
        return applied(places) { job, dst, targetId, place ->
            val wrong = (listOfNotNull(place.chosen) + before).distinctBy { it.id }.filter { store.sourcesMatchedTo(job.source.provider, side(dst.id, job), it.id).isEmpty() }
            if (!dst.canRemoveTracks || wrong.isEmpty()) return@applied
            removeEntries(dst, targetId, wrong)
        }
    }

    /** [write] once per target playlist of [places]; the syncs whose playlist could not be written are named. */
    private suspend fun applied(places: List<ToFix.Place>, write: suspend (SyncJob, MusicProvider, String, ToFix.Place) -> Unit): ToFix.Outcome {
        val failed = ArrayList<String>()
        val seen = HashSet<String>()
        for (place in places) {
            val job = store.job(place.jobId) ?: continue
            try {
                val (_, dst) = providers(job)
                // A stars-only sync has no playlist: the saved match gives its song the stars at its next run.
                val targetId = written(job) ?: continue
                if (!seen.add(dst.id + "|" + targetId)) continue
                write(job, dst, targetId, place)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("engine", "${job.name}: to fix, not written now (${e.message?.take(160)}): left to its next run")
                failed += job.name
            }
        }
        return ToFix.Outcome(places.map { it.jobName }.distinct(), failed)
    }

    private fun entriesKey(dst: MusicProvider, targetId: String) = TargetEntries.key(env.dataDir.path, dst.id, targetId)

    /** A listing of the target just read, kept a few minutes for the review ([TargetEntries]). */
    private fun keepEntries(dst: MusicProvider, targetId: String, entries: List<Track>) {
        if (dst.keepsEntryIds && !MusicProvider.isLibrary(targetId)) TargetEntries.put(entriesKey(dst, targetId), entries)
    }

    /**
     * Takes [wanted] off the target, one entry each (the first one listed), where the target holds
     * it; answers the entries removed. A search result has no entry id: the entries the last sync
     * read come first, while the playlist's version says nothing changed since; the others are
     * looked for on the service ([MusicProvider.findEntries]). A kept entry the service refuses (gone
     * meanwhile) means reading the playlist again.
     */
    private suspend fun removeEntries(dst: MusicProvider, targetId: String, wanted: List<Track>): List<Track> {
        val key = entriesKey(dst, targetId)
        val kept = if (dst.keepsEntryIds) validEntries(dst, targetId, key) else null
        val fromKept = wanted.mapNotNull { w -> kept?.firstOrNull { it.id == w.id } }
        val rest = wanted.filter { w -> fromKept.none { it.id == w.id } }
        val present = fromKept + if (rest.isEmpty()) emptyList() else findEntries(dst, targetId, rest, key)
        if (present.isEmpty()) return emptyList()
        if (fromKept.isNotEmpty()) env.log("engine", "${dst.displayName}: ${fromKept.size} of ${wanted.size} entries to remove known from the last read")
        val removed = try {
            dst.removeTracks(env, targetId, present)
            present
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (fromKept.isEmpty()) throw e
            env.log("engine", "${dst.displayName}: removal with the entries read before refused (${e.message?.take(120)}): reading the playlist again")
            TargetEntries.forget(key)
            val again = findEntries(dst, targetId, wanted, key)
            if (again.isNotEmpty()) dst.removeTracks(env, targetId, again)
            again
        }
        TargetEntries.drop(key, removed, dst.removesSingleEntry)
        wroteTo(dst, targetId)
        return removed
    }

    /**
     * While the review is open: reads the target's entries into the few minutes' memory the removals
     * use first, so taking a wrong match off is instant even for a track the run added after its own
     * read. Only for services whose entries keep their id, only when what is kept lacks one of
     * [tracks], one read at a time per playlist. Cancelled with the screen; a failure is only logged.
     */
    suspend fun prefetchEntries(job: SyncJob, tracks: List<Track>) {
        val dst = runCatching { providers(job).second }.getOrNull() ?: return
        val targetId = job.target.playlistId ?: return
        if (tracks.isEmpty() || !dst.keepsEntryIds || !dst.canRemoveTracks || MusicProvider.isLibrary(targetId)) return
        val key = entriesKey(dst, targetId)
        val kept = TargetEntries.get(key)?.first
        if (kept != null && tracks.all { t -> kept.any { it.id == t.id } }) return
        if (!prefetching.add(key)) return
        try {
            val since = TargetEntries.mark(key)
            val version = runCatching { dst.playlistVersion(env, targetId) }.getOrNull()
            val listing = dst.tracks(env, targetId)
            if (TargetEntries.put(key, listing, since)) TargetEntries.setVersion(key, version)
            env.log("engine", "${job.name}: ${listing.size} entries of ${dst.displayName} read ahead for the review")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: entries not read ahead for the review: ${e.message?.take(120)}")
        } finally {
            prefetching.remove(key)
        }
    }

    /** The first entry of each of [tracks] the service lists; what it reads on the way is kept. */
    private suspend fun findEntries(dst: MusicProvider, targetId: String, tracks: List<Track>, key: String): List<Track> {
        val ids = tracks.mapTo(HashSet()) { it.id }
        val keep = dst.keepsEntryIds && !MusicProvider.isLibrary(targetId)
        return dst.findEntries(env, targetId, tracks) { if (keep) TargetEntries.merge(key, it) }.filter { it.id in ids }.distinctBy { it.id }
    }

    /** The kept entries, while the playlist's version (where the service has one) is still the one they go with. */
    private suspend fun validEntries(dst: MusicProvider, targetId: String, key: String): List<Track>? {
        val (entries, version) = TargetEntries.get(key) ?: return null
        if (version == null) return entries
        val now = runCatching { dst.playlistVersion(env, targetId) }.getOrNull()
        if (now == version) return entries
        env.log("engine", "${dst.displayName}: the playlist changed since it was read, reading it again")
        TargetEntries.forget(key)
        return null
    }

    /** After the review wrote to the target: the kept entries go with its new version. */
    private suspend fun wroteTo(dst: MusicProvider, targetId: String) {
        val key = entriesKey(dst, targetId)
        val (_, version) = TargetEntries.get(key) ?: return
        if (version == null) return
        val now = runCatching { dst.playlistVersion(env, targetId) }.getOrNull()
        if (now == null) TargetEntries.forget(key) else TargetEntries.setVersion(key, now)
    }

    /** In anteprima non e' stato ancora scritto nulla: basta correggere la cache. */
    fun rematchInPlan(job: SyncJob, review: MatchReview, chosen: Track) = rematchInPlan(job, review, listOf(chosen))

    /** [rematchInPlan] with several tracks that together are the song ([SongParts]): kept as the person's choice, the only place that can say so. */
    fun rematchInPlan(job: SyncJob, review: MatchReview, tracks: List<Track>) {
        val (src, dst) = providers(job)
        val chosen = ticked(tracks, job).first()
        if (tracks.size > 1 || store.partsOf(src.id, review.source.id, side(dst.id, job)).isNotEmpty()) return keepAs(src.id, side(dst.id, job), review.source, ticked(tracks))
        store.putMatches(mapOf(FileStore.cacheKey(src.id, review.source.id, side(dst.id, job)) to chosen.id))
    }

    /** Why the songs a run of [job] removed cannot be put back: its target is now the playlist a multi sync only copies from. Null when they can. */
    fun cannotRestore(job: SyncJob): String? =
        if (com.xlollx.songport.shared.Nway.onlyRead(env, job)) str("error_undo_only_copied_from", job.target.playlistName.ifBlank { job.target.playlistId.orEmpty() }) else null

    /** Rimette nella destinazione i brani tolti da una sync a specchio. */
    suspend fun restoreRemoved(job: SyncJob, report: SyncReport) {
        cannotRestore(job)?.let { throw ProviderException(it) }
        val (_, dst) = providers(job)
        val targetId = job.target.playlistId ?: throw ProviderException("No target playlist")
        if (report.removedTracks.isEmpty()) return
        dst.addTracks(env, targetId, report.removedTracks)
        // Put back by the user: not a track the service kept after a removal (see plan()).
        val back = report.removedTracks.map { it.id }.toSet()
        // Nor one a two-way pair still has to take away: it is an addition again, for the other side too.
        store.pairState(job)?.let { st ->
            val sourceFirst = st.a == FileStore.sideKey(job.source.provider, job.source.playlistId)
            val left = st.only { a, b -> (if (sourceFirst) b else a) !in back }
            if (left != st) store.putPairState(job, left)
        }
        store.lastWrites(job.id)?.let { w -> if (w.removed.any { it in back }) store.putLastWrites(job.id, w.copy(removed = w.removed - back)) }
        store.updateReport(report.id) { r ->
            r.copy(removedTracks = emptyList(), notes = r.notes + str("restored_note", report.removedTracks.size))
        }
    }

    // ------------------------------------------------------------------ risoluzione manuale

    /**
     * Ricerca manuale sulla destinazione per una query libera ("Artista - Titolo", solo titolo, o un link).
     * Con il brano d'origine [source] ogni risultato ha un punteggio di somiglianza (titolo, artista,
     * durata) e una provenienza: il catalogo dei brani, l'album del brano d'origine (una seconda
     * ricerca "artista album", quando l'album e' noto), o il catalogo largo (i video di YouTube), che
     * si interroga solo se i brani non hanno dato nulla di convincente. Le edizioni ripetute di uno
     * stesso brano compaiono una volta sola.
     */
    /**
     * The policy [job]'s runs match with on its target ([on]): what "Why wasn't it matched?" scores
     * with too, so the explanation and the run never disagree (a personal server's file names).
     */
    fun matchPolicy(job: SyncJob): MatchPolicy = Providers.byId(job.target.provider)?.let { job.policy.on(it) } ?: job.policy

    /**
     * [reportId]: the review the search is made from. An album's link only the target reads, pasted
     * there, also adds every song still to fix that the album holds ([resolveFromAlbum];
     * [TargetSearch.added] names them).
     */
    suspend fun searchOnTarget(job: SyncJob, query: String, source: Track? = null, reportId: String? = null): TargetSearch = withContext(kotlinx.coroutines.Dispatchers.IO) {
        searchOnTargetHere(job, query, source, reportId)
    }

    // Off the main thread: the screens call it from theirs, and the log it may write is a file.
    private suspend fun searchOnTargetHere(job: SyncJob, query: String, source: Track?, reportId: String?): TargetSearch {
        val (_, dst) = providers(job)
        val found = searchOn(dst, job.target.playlistId, job.policy, query, source)
            .let { heldSaid(job, dst, it, source) }
        if (reportId != null && found.fromAlbumLink) {
            val added = resolveFromAlbum(job, reportId, found.hits.map { it.track })
            if (added.isNotEmpty()) return found.copy(added = added.map { it.first.toString() })
        }
        // Found here above the run's threshold: a miss the runs keep for a month (a song that reached
        // the library after it, with no newer scan to tell) is forgotten, so the next run searches
        // again and agrees with what was just shown ("Why wasn't it matched?", 05/12).
        if (source != null && source.id.isNotBlank() && found.hits.any { it.score >= matchPolicy(job).acceptThreshold } &&
            store.cachedMiss(job.source.provider, source.id, side(dst.id, job))) {
            store.forgetMisses(job, listOf(source.id))
            env.log("engine", "${job.name}: a song missed before is found on ${dst.displayName} now: searched again on the next run")
        }
        return found
    }

    /** [found] with the results [job]'s target playlist has already for another song said so ([HeldSongs]). */
    private suspend fun heldSaid(job: SyncJob, dst: MusicProvider, found: TargetSearch, source: Track?): TargetSearch {
        if (source == null || source.kind.isNotEmpty() || job.target.playlistId == null) return found
        val others = HeldSongs.others(store.data, job, found.hits.mapTo(HashSet()) { it.track.id }, source)
        val listed = if (others.isEmpty()) return found else playlistIds(job, dst) ?: return found
        val policy = matchPolicy(job)
        return found.copy(hits = found.hits.map { h ->
            if (h.why == null || h.track.id !in others || h.track.id !in listed) return@map h
            // Another song without a name, and a result that is surely this one: the same song under another id, most likely.
            val held = HeldSongs.note(others[h.track.id], h.track, h.score, policy, unnamed = h.score < policy.reviewThreshold) ?: return@map h
            h.copy(why = h.why.copy(notes = listOf(held) + h.why.notes))
        })
    }

    /**
     * The ids on [job]'s target playlist, as they are known: the listing kept for the review, or the
     * two-way pair's links. Only a personal server is asked when neither says; null when it is not known.
     */
    private suspend fun playlistIds(job: SyncJob, dst: MusicProvider): Set<String>? {
        val targetId = job.target.playlistId ?: return null
        TargetEntries.get(entriesKey(dst, targetId))?.let { (kept, _) -> return kept.mapTo(HashSet()) { it.id } }
        store.pairState(job)?.let { st ->
            val sourceFirst = st.a == FileStore.sideKey(job.source.provider, job.source.playlistId)
            return st.pairs.mapTo(HashSet()) { (a, b) -> if (sourceFirst) b else a }
        }
        if (!Wanted.isServer(dst.id)) return null
        return try {
            dst.tracks(env, targetId).also { keepEntries(dst, targetId, it) }.mapTo(HashSet()) { it.id }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("engine", "${job.name}: the playlist on ${dst.displayName} not read for the search: ${e.message?.take(120)}")
            null
        }
    }

    /**
     * The same search on any service [dst], for a playlist [playlistId] (its kind decides what is
     * searched) under [given], scored as a run scores on [dst] (a personal server's file names).
     */
    suspend fun searchOn(dst: MusicProvider, playlistId: String?, given: MatchPolicy, query: String, source: Track? = null): TargetSearch {
        val policy = given.on(dst)
        // All the search brought, repeated editions included: an album's only track of a title is told by all of it.
        val seenSongs = LinkedHashMap<String, Track>()
        fun hit(t: Track, kind: TargetSearch.Kind): TargetSearch.Hit {
            if (source == null || source.kind.isNotEmpty()) return TargetSearch.Hit(t, if (source != null) Matcher.score(source, t, policy) else 0.0, kind)
            val why = MatchExplain.explain(source, t, policy, seenSongs.values.toList().ifEmpty { null })
            return TargetSearch.Hit(t, why.score, kind, why)
        }
        // A Shazam share names the song but lives on no service: search for what it names.
        if (ShazamShare.isShazam(query)) ShazamShare.track(query)?.let { return searchOn(dst, playlistId, policy, ShazamShare.query(it), source) }
        // A TikTok video: the song its page names. The creator's own sound names none.
        if (TikTokShare.isTikTok(query)) {
            return when (val sound = TikTokShare.sound(query)) {
                is TikTokShare.Sound.Song -> searchOn(dst, playlistId, policy, TikTokShare.query(sound.track), source ?: sound.track)
                is TikTokShare.Sound.Original -> throw ProviderException(str("tiktok_original_sound"))
                TikTokShare.Sound.Unknown -> throw ProviderException(str("tiktok_unreadable"))
            }
        }
        // Il link del brano incollato: si aggiunge quello, letto dal servizio quando possibile. I link
        // brevi delle app (amzn.eu, spotify.link...) si seguono fino all'indirizzo vero.
        val kind = source?.kind?.ifEmpty { null } ?: MusicProvider.libraryKind(playlistId).orEmpty()
        // An album's link only the target reads (Qobuz's): its songs, the likeliest first.
        if (kind.isEmpty()) dst.albumLink(query)?.let { albumId ->
            val songs = dst.albumTracks(env, albumId).filter { it.kind.isEmpty() }
            if (songs.isEmpty()) throw ProviderException(str("link_album_empty", dst.label(env)))
            songs.forEach { seenSongs.putIfAbsent(it.id, it) }
            val hits = songs.map { hit(it, TargetSearch.Kind.ALBUM) }
            return TargetSearch(if (source != null) hits.sortedByDescending { it.score } else hits, songs.firstNotNullOfOrNull { it.album.ifBlank { null } }, true, fromAlbumLink = true)
        }
        // A song's link only the target reads (Qobuz's, from its app's Share): that song, by its id.
        if (kind.isEmpty()) TrackLinks.ownLink(dst.serviceId, query)?.let { id ->
            val t = runCatching { dst.track(env, id) }.getOrNull()
            return TargetSearch(listOf(hit(t ?: dst.rehydrate(Track(id = id, title = str("link_track_unknown"), album = id)), TargetSearch.Kind.SONG)))
        }
        (TrackLinks.parse(query) ?: TrackLinks.followShort(query)?.let { TrackLinks.parse(it) })?.let { ref0 ->
            // A song's link on an album or artist row (saved albums, followed artists): the song is
            // not what goes there, its album or its artist is. They are looked up by name on the
            // target; adding the song's own id as an album failed on the service (YouTube Music: 400).
            if (kind == Track.KIND_ALBUM || kind == Track.KIND_ARTIST) {
                val song = (if (TrackLinks.matches(ref0.service, dst.serviceId)) runCatching { dst.track(env, ref0.trackId) }.getOrNull() else null)
                    ?: TrackLookup.describe(ref0, query)
                    ?: throw ProviderException(str("link_song_not_album", dst.label(env)))
                val wanted = if (kind == Track.KIND_ARTIST) Track(id = "", title = song.artists.firstOrNull().orEmpty(), kind = kind)
                    else Track(id = "", title = song.album.ifBlank { song.title }, artists = song.artists.take(1), kind = kind)
                if (wanted.title.isBlank()) throw ProviderException(str("link_song_not_album", dst.label(env)))
                val found = runCatching { dst.searchFor(env, wanted, playlistId) }.getOrDefault(emptyList())
                if (found.isEmpty()) throw ProviderException(str("link_song_not_album", dst.label(env)))
                return TargetSearch(dedupe(found).map { hit(it, TargetSearch.Kind.SONG) })
            }
            // A link from another service: song.link knows the same recording on the target service.
            val ref = if (TrackLinks.matches(ref0.service, dst.serviceId)) ref0
                else TrackLinks.viaOdesli(query, dst.serviceId)
                    ?: throw ProviderException(str("link_other_service", dst.label(env)))
            val t = runCatching { dst.track(env, ref.trackId) }.getOrNull()
            return TargetSearch(listOf(hit(t ?: dst.rehydrate(Track(id = ref.trackId, title = str("link_track_unknown"), album = ref.trackId)), TargetSearch.Kind.SONG)))
        }
        // An artist is searched by name alone: "Artist - Title" splitting would cut a name with a dash.
        val (artists, title) = if (kind == Track.KIND_ARTIST) emptyList<String>() to query.trim() else PlaylistFiles.splitArtistTitle(query)
        var songs = dst.searchFor(env, Track(id = "", title = title, artists = artists, kind = kind), playlistId)
        // "Artista - Titolo" senza un candidato convincente: il solo titolo a volte lo trova.
        // Not on a server that searches by title alone: it was asked just that.
        fun convincing() = source == null || Matcher.bestScored(source, songs, policy = policy) != null
        if (artists.isNotEmpty() && !dst.searchesTitleOnly && (songs.isEmpty() || !convincing())) {
            songs = (songs + dst.searchFor(env, Track(id = "", title = title, kind = kind), playlistId)).distinctBy { it.id }
        }
        // A home server without a sure result: what it has by the artist typed and by the wanted one, whatever
        // was typed (a word, the title pasted from the server's own page, #220).
        val own = if (source == null || kind.isNotEmpty() || Matcher.bestScored(source, songs, Matcher.REVIEW_THRESHOLD, policy) != null) emptyList()
            else listOfNotNull(artists.firstOrNull(), source.artists.firstOrNull()).distinctBy { Matcher.normalizeArtist(it) }.flatMap { a ->
                try { songsBy(dst, a, fresh = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }.distinctBy { it.id }
        // The likeliest of them, by the song looked for or by what was typed.
        songs = (songs + own.sortedByDescending { maxOf(Matcher.score(source!!, it, policy), Matcher.titleSimilarity(title, it.title) * TYPED_WEIGHT) }.take(ARTIST_HITS)).distinctBy { it.id }
        (songs + own).forEach { seenSongs.putIfAbsent(it.id, it) }
        val hits = ArrayList<TargetSearch.Hit>()
        val seen = HashSet<String>()
        // Of the editions of one song, the one closest to the song looked for is the one shown.
        fun add(tracks: List<Track>, kind: TargetSearch.Kind) = dedupe(if (source != null) tracks.sortedByDescending { Matcher.score(source, it, policy) } else tracks).filter { seen.add(it.id) }.forEach { hits += hit(it, kind) }
        var album: String? = null
        var albumFound: Boolean? = null
        if (source != null && kind.isEmpty()) {
            source.album.trim().takeIf { it.isNotEmpty() }?.let { name ->
                // The artist's songs, where read, say it better than a search for songs named like the album.
                val byAlbum = own.ifEmpty { runCatching { dst.searchFor(env, Track(id = "", title = name, artists = source.artists.take(1)), playlistId) }.getOrDefault(emptyList()) }
                // Un servizio che non riporta l'album nei risultati non permette di dire se il disco c'e'.
                byAlbum.forEach { seenSongs.putIfAbsent(it.id, it) }
                if ((byAlbum + songs).any { it.album.isNotBlank() }) {
                    val wanted = Matcher.normalizeTitle(name)
                    val ofAlbum = (byAlbum + songs).filter {
                        it.album.isNotBlank() && Matcher.similarity(Matcher.normalizeTitle(it.album), wanted) >= 0.8 &&
                            (source.artists.isEmpty() || Matcher.artistScore(source.artists, it.artists) >= 0.7)
                    }
                    album = name
                    albumFound = ofAlbum.isNotEmpty()
                    add(ofAlbum, TargetSearch.Kind.ALBUM)
                }
            }
        }
        add(songs, TargetSearch.Kind.SONG)
        if (source != null && kind.isEmpty() && !convincing()) {
            val wide = runCatching { dst.searchWide(env, source.copy(title = title, artists = artists.ifEmpty { source.artists })) }.getOrDefault(emptyList())
            add(wide, TargetSearch.Kind.VIDEO)
        }
        if (source == null) return TargetSearch(hits, album, albumFound)
        // A match first, then the same title by the same artist in another version or length, then the
        // wanted artist's other songs, then the others': each group the closest first.
        fun group(h: TargetSearch.Hit) = when {
            h.score >= policy.acceptThreshold -> 0
            h.kind == TargetSearch.Kind.VIDEO || source.artists.isEmpty() -> 3
            h.why?.sameSong == true -> 1
            Matcher.isBy(source.artists, h.track) -> 2
            else -> 3
        }
        return TargetSearch(hits.sortedWith(compareBy<TargetSearch.Hit> { group(it) }.thenByDescending { it.score }), album, albumFound)
    }

    /** Una riga per titolo e artisti: le edizioni ripetute di uno stesso brano non aiutano a scegliere. */
    private fun dedupe(tracks: List<Track>): List<Track> {
        val seen = HashSet<String>()
        return tracks.filter { seen.add(Matcher.normalizeTitle(it.title) + "|" + it.artists.map { a -> Matcher.normalizeArtist(a) }.sorted().joinToString(",")) }
    }

    /**
     * L'utente ha scelto a mano il brano giusto: lo aggiunge alla destinazione, lo mette in cache
     * (cosi' le sync future lo riconoscono) e lo toglie dai non trovati del report.
     */
    suspend fun resolveManually(job: SyncJob, reportId: String, sourceTrack: Track, picked: Track) = withContext(kotlinx.coroutines.Dispatchers.IO) {
        resolveManuallyHere(job, reportId, sourceTrack, picked)
    }

    /** [resolveManually] with several tracks that together are the song ([SongParts]), in order: all of them are added, or none. */
    suspend fun resolveManually(job: SyncJob, reportId: String, sourceTrack: Track, picked: List<Track>) = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val tracks = ticked(picked, job)
        val (src, dst) = providers(job)
        if (tracks.size == 1 && store.partsOf(src.id, sourceTrack.id, side(dst.id, job)).isEmpty()) return@withContext resolveManuallyHere(job, reportId, sourceTrack, tracks.first())
        val targetId = written(job)
        if (targetId != null) addWhole(dst, targetId, tracks) else starsNow(job, dst, sourceTrack, tracks.first())
        keepAs(src.id, side(dst.id, job), sourceTrack, tracks)
        dropUnmatched(reportId, sourceTrack)
    }

    private suspend fun resolveManuallyHere(job: SyncJob, reportId: String, sourceTrack: Track, picked: Track) {
        val (src, dst) = providers(job)
        val targetId = written(job)
        var chosen = picked
        if (targetId != null) {
            try {
                dst.addTracks(env, targetId, listOf(chosen))
            } catch (e: ProviderException) {
                // Refused, and an id the target no longer offers (an edition kept out of the account's
                // country, Qobuz 18/12/2026): the same song from another edition of its album, if any.
                chosen = editionInstead(job, dst, sourceTrack, chosen) ?: throw e
                dst.addTracks(env, targetId, listOf(chosen))
                env.log("engine", "${job.name}: ${dst.displayName} no longer offers $picked (id ${picked.id}): the same song from another edition added instead (${chosen.album}, id ${chosen.id})")
            }
        } else starsNow(job, dst, sourceTrack, chosen)
        store.putMatches(mapOf(FileStore.cacheKey(src.id, sourceTrack.id, side(dst.id, job)) to chosen.id))
        decided(src.id, side(dst.id, job), mapOf(sourceTrack.id to ReviewDecision(DecisionKind.MATCH, chosen.id, System.currentTimeMillis(), Named.of(sourceTrack), Named.of(chosen), SongParts.said(listOf(chosen)))))
        dropUnmatched(reportId, sourceTrack)
    }

    /**
     * [chosen], refused by the target: where the target says it no longer offers that id
     * ([MusicProvider.lostIds]), the same song on another edition of its album
     * ([MusicProvider.otherEditions]), as sure a match of [chosen] as a run's. Null otherwise, or
     * when the look fails: the refusal then stands.
     */
    private suspend fun editionInstead(job: SyncJob, dst: MusicProvider, source: Track, chosen: Track): Track? {
        if (!dst.checksIdsAtWrite) return null
        val lost = try {
            dst.lostIds(env, listOf(chosen.id))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("engine", "${job.name}: $chosen refused by ${dst.displayName}, not looked up: ${e.message?.take(120)}")
            return null
        }
        if (lost == null || chosen.id !in lost) {
            env.log("engine", "${job.name}: $chosen refused by ${dst.displayName}, which still offers it: not looked for on another edition")
            return null
        }
        val like = chosen.copy(album = chosen.album.ifBlank { source.album }, artists = chosen.artists.ifEmpty { source.artists })
        // As a run does after a refusal, with the same line in the log when nothing is taken; only
        // the recording picked (its title and artist), never another take of it.
        return otherEdition(job, dst, like, chosen.id, setOf(chosen.id), sameAs = keyOf(like))?.track
    }

    /**
     * An album's link pasted in the review ([MusicProvider.albumLink]), its songs [album]: every song
     * still to fix in [reportId] that one of them matches as surely as a run would is added and
     * remembered, as if chosen by hand, in one write. Each album song goes to one song at most, the
     * surest first. Answers the songs added (source, album song).
     */
    suspend fun resolveFromAlbum(job: SyncJob, reportId: String, album: List<Track>): List<Pair<Track, Track>> {
        val report = store.report(reportId) ?: return emptyList()
        val targetId = job.target.playlistId?.takeIf { !com.xlollx.songport.shared.Nway.onlyRead(env, job) } ?: return emptyList()
        val (src, dst) = providers(job)
        val policy = matchPolicy(job)
        val songs = album.filter { it.kind.isEmpty() && it.available != false }
        if (songs.isEmpty()) return emptyList()
        val scored = report.unmatchedTracks.filter { it.kind.isEmpty() }.flatMap { s ->
            songs.map { t -> Triple(s, t, Matcher.score(s, t, policy)) }.filter { it.third >= policy.acceptThreshold }
        }.sortedByDescending { it.third }
        val usedSources = HashSet<String>()
        val usedSongs = HashSet<String>()
        var pairs = scored.filter { (s, t, _) -> s.id !in usedSources && t.id !in usedSongs && usedSources.add(s.id) && usedSongs.add(t.id) }.map { it.first to it.second }
        if (pairs.isEmpty()) return emptyList()
        // Written on the service, then remembered here, as one step: leaving the screen meanwhile does
        // not leave songs added there and still listed to fix here.
        withContext(kotlinx.coroutines.NonCancellable) {
            // A song ignored, or fixed another way, since the album was read stays as decided.
            val open = store.report(reportId)?.unmatchedTracks?.map { it.id }?.toHashSet() ?: emptySet()
            val ignored = (store.job(job.id) ?: job).ignoredSourceIds.toHashSet()
            pairs = pairs.filter { it.first.id in open && it.first.id !in ignored }
            if (pairs.isEmpty()) return@withContext
            dst.addTracks(env, targetId, pairs.map { it.second })
            val side = side(dst.id, job)
            store.putMatches(pairs.associate { (s, t) -> FileStore.cacheKey(src.id, s.id, side) to t.id })
            val now = System.currentTimeMillis()
            decided(src.id, side, pairs.associate { (s, t) -> s.id to ReviewDecision(DecisionKind.MATCH, t.id, now, Named.of(s), Named.of(t), SongParts.said(listOf(t))) })
            dropUnmatched(reportId, pairs.map { it.first })
        }
        if (pairs.isEmpty()) return emptyList()
        env.log("engine", "${job.name}: ${pairs.size} of the songs to fix found on the album pasted, added to ${dst.displayName}${few(pairs.map { it.first.toString() })}")
        return pairs
    }

    /**
     * L'utente non vuole piu' vedere questo brano: e' assente dalla destinazione, e lo resta per ogni
     * sync verso quel servizio, non solo per questa (come gli abbinamenti scelti a mano).
     */
    fun ignore(job: SyncJob, reportId: String, sourceTrack: Track) = ignore(job, reportId, listOf(sourceTrack))

    /** [ignore] for several tracks that were not found, at once. */
    fun ignore(job: SyncJob, reportId: String, sourceTracks: Collection<Track>) {
        if (sourceTracks.isEmpty()) return
        val ids = sourceTracks.map { it.id }.toHashSet()
        val (src, dst) = runCatching { providers(job) }.getOrNull() ?: (null to null)
        ignoreAll(job, src?.id, dst?.id, ids)
        dropUnmatched(reportId, sourceTracks)
    }

    /** Out of every future sync of [job] (and, with the services known, of every sync between them). */
    private fun ignoreAll(job: SyncJob, srcId: String?, dstId: String?, ids: Set<String>) {
        // The job as stored now: the caller's copy may be older than another change.
        val current = store.job(job.id) ?: job
        store.upsertJob(current.copy(ignoredSourceIds = (current.ignoredSourceIds + ids).distinct()))
        if (srcId != null && dstId != null) store.putIgnored(srcId, ids, side(dstId, job))
        val now = System.currentTimeMillis()
        decided(srcId ?: job.source.provider, side(dstId ?: job.target.provider, job), ids.associateWith { ReviewDecision(DecisionKind.IGNORE, null, now) })
    }

    private fun dropUnmatched(reportId: String, tracks: Collection<Track>) {
        val ids = tracks.map { it.id }.toHashSet()
        val names = tracks.map { it.toString() }.toHashSet()
        store.updateReport(reportId) { r ->
            r.copy(
                unmatchedTracks = r.unmatchedTracks.filter { it.id !in ids },
                unmatched = r.unmatched.filter { it !in names },
                suggestions = r.suggestions - ids,
            )
        }
    }

    private fun dropUnmatched(reportId: String, track: Track) = dropUnmatched(reportId, listOf(track))
}

/**
 * [t] with the stars iTunes derived for it ([Track.computedRating]) as its own, when [job] copies
 * those too ([SyncJob.copyComputedRatings], #80) and nobody rated it by hand.
 */
internal fun withComputedRating(job: SyncJob, t: Track): Track =
    if (job.copyComputedRatings && t.rating <= 0 && t.computedRating > 0) t.copy(rating = t.computedRating) else t
