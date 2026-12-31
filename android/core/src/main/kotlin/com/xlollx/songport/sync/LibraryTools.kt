package com.xlollx.songport.sync

import com.xlollx.songport.providers.*
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.model.UnplayableSwap
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider

/**
 * Utilita' che i concorrenti tengono dietro un abbonamento o non hanno affatto: backup completo di
 * un servizio in file locali, pulizia dei brani doppi, brani non piu' riproducibili, playlist nuove
 * da una lista. Senza Android: le usano l'app (sync/Tools.kt) e la pagina web del server.
 */
object LibraryTools {

    /** A playlist the backup could not read, and the service's own explanation. */
    data class Failure(val name: String, val reason: String)

    data class BackupResult(val playlists: Int, val tracks: Int, val failures: List<Failure>, val unchanged: Int = 0) {
        val failed: List<String> get() = failures.map { "${it.name} (${it.reason})" }
    }

    /**
     * Salva tutte le playlist (e i preferiti, se il servizio li espone) come file CSV locali,
     * esportabili dalla scheda File. Non tocca nulla sul servizio.
     */
    suspend fun backupAll(ctx: Env, provider: MusicProvider, onProgress: (Progress) -> Unit = {}): BackupResult {
        // Liked songs, saved albums and followed artists come first: they are the library itself.
        val lists = (provider.libraryEntries(ctx, asTarget = false).filter { it.id != MusicProvider.RECENT_ID } + provider.playlists(ctx)).toMutableList()
        var tracks = 0
        var done = 0
        var unchanged = 0
        val failed = ArrayList<Failure>()
        val inUse = LocalFilesProvider.protectedIds(ctx)
        val now = System.currentTimeMillis()
        val service = backupService(provider)
        for (pl in lists) {
            onProgress(Progress(Progress.Step.BACKUP, done, lists.size))
            try {
                val items = provider.tracks(ctx, pl.id)
                if (provider.leftOut(pl.id) == 0 && !answeredShort(pl.trackCount - provider.unlisted(pl.id), items.size)) PlaylistHistory.record(ctx, provider, pl.id, pl.name, items, now, own = pl.ownedByMe,
                    unread = pl.trackCount - provider.unlisted(pl.id) - items.size)
                // One dated version per run; a playlist that has not changed since the last backup
                // is not written again, so the Files screen holds versions, not copies.
                if (LocalFilesProvider.writeBackup(ctx, service, pl.name, items, inUse, now) != LocalFilesProvider.BackupOutcome.WRITTEN) unchanged++
                tracks += items.size
            } catch (e: Exception) {
                failed += Failure(pl.name, e.message ?: e.javaClass.simpleName)
            }
            done++
        }
        return BackupResult(lists.size - failed.size, tracks, failed, unchanged)
    }

    /**
     * The name a connector's backup files go under: the service's, and for another account of it
     * its slot too ("YouTube Music (2)"). Two accounts written under one name became versions of
     * each other, and the second account's library read as the first one's losing it all.
     */
    fun backupService(provider: MusicProvider): String =
        if (provider.slot.isEmpty()) provider.displayName else "${provider.displayName} (${provider.slot})"

    /** Brani doppi in una playlist, raggruppati (il primo di ogni gruppo e' quello da tenere). */
    suspend fun findDuplicates(ctx: Env, provider: MusicProvider, playlistId: String): List<List<Track>> =
        Duplicates.groups(provider.tracks(ctx, playlistId))

    /**
     * Toglie i doppi lasciando la prima occorrenza. Su servizi che rimuovono per id (Spotify,
     * Deezer) togliere un id elimina TUTTE le sue copie: in quel caso si toglie e si riaggiunge
     * una volta. Dove la rimozione e' per elemento di playlist (YouTube, TIDAL) basta l'itemId.
     */
    suspend fun removeDuplicates(ctx: Env, provider: MusicProvider, playlistId: String, onProgress: (Progress) -> Unit = {}): Int {
        if (!provider.canRemoveTracks) throw ProviderException(ctx.text("error_no_removals", provider.displayName))
        val groups = Duplicates.groups(provider.tracks(ctx, playlistId))
        var removed = 0
        groups.forEachIndexed { i, group ->
            onProgress(Progress(Progress.Step.DEDUPE, i, groups.size))
            val keep = group.first()
            val extras = group.drop(1)
            val byItem = extras.filter { it.itemId != null }
            val byId = extras.filter { it.itemId == null }
            if (byItem.isNotEmpty()) provider.removeTracks(ctx, playlistId, byItem)
            if (byId.isNotEmpty()) {
                // Rimozione per id: le copie con lo stesso id del "da tenere" spariscono tutte, poi se ne rimette una.
                // The two steps are one: a page left or a run stopped between them would take the song
                // out of the playlist altogether. Not stopped here, the copy put back is tried again when
                // the connection drops, and a song that could not be put back is named, to add by hand.
                // A process killed between them cannot be held back: the song to put back is written down
                // first ([Unfinished.putBacks]) and crossed out once it is back; what is still written at
                // the next start is put back then ([resumePutBacks]).
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    val back = if (byId.any { it.id == keep.id }) Unfinished.PutBack(provider.id, playlistId, keep, System.currentTimeMillis()) else null
                    if (back != null) Unfinished.putBacks.change(ctx) { it + back }
                    // A removal that fails leaves the note: whether the copies went is not known, and the
                    // next start looks (a song still listed is only crossed out).
                    provider.removeTracks(ctx, playlistId, byId)
                    if (back != null) {
                        putBack(ctx, provider, playlistId, keep)
                        runCatching { Unfinished.putBacks.change(ctx) { it - back } }
                    }
                }
            }
            removed += extras.size
        }
        return removed
    }

    /** How long [putBack] waits before each new try (milliseconds); tests set it to nothing. */
    @Volatile internal var PUT_BACK_WAITS_MS = longArrayOf(1_000, 3_000, 8_000)

    /** [keep] added again after its copies were all removed; when every try fails, the song is named. */
    private suspend fun putBack(ctx: Env, provider: MusicProvider, playlistId: String, keep: Track) {
        var attempt = 0
        while (true) {
            try {
                provider.addTracks(ctx, playlistId, listOf(keep))
                return
            } catch (e: Exception) {
                val wait = PUT_BACK_WAITS_MS.getOrNull(attempt++)
                if (wait == null) {
                    ctx.log("tools", "duplicates: $keep removed from $playlistId on ${provider.displayName} and not put back: ${e.message?.take(160)}")
                    throw ProviderException(ctx.text("tools_dedupe_not_put_back", songName(keep)))
                }
                kotlinx.coroutines.delay(wait)
            }
        }
    }

    /** What [resumePutBacks] did: the songs back in their playlists, and those still to put back (tried again at the next start). */
    data class PutBacks(val back: List<Track>, val waiting: List<Track>)

    /**
     * At the start of the app or the server: the songs "Remove duplicates" had taken out and not yet
     * put back when it was cut short (the process killed, the phone off). Each is added again unless
     * its playlist lists it already (put back by hand meanwhile), and crossed out; one that cannot
     * be reached now stays written for the next start. Safe to run any number of times.
     */
    suspend fun resumePutBacks(ctx: Env): PutBacks {
        val entries = Unfinished.putBacks.read(ctx)
        val back = ArrayList<Track>()
        val waiting = ArrayList<Track>()
        for (e in entries) {
            val provider = Providers.byId(e.provider)
            if (provider == null) { waiting += e.track; continue }
            try {
                val there = provider.tracks(ctx, e.playlistId).any { it.id == e.track.id }
                if (!there) provider.addTracks(ctx, e.playlistId, listOf(e.track))
                Unfinished.putBacks.change(ctx) { it - e }
                if (!there) {
                    back += e.track
                    ctx.log("tools", "duplicates: ${e.track} put back in ${e.playlistId} on ${provider.displayName} (removing duplicates had been cut short)")
                }
            } catch (x: kotlinx.coroutines.CancellationException) {
                throw x
            } catch (x: Exception) {
                waiting += e.track
                ctx.log("tools", "duplicates: ${e.track} still to put back in ${e.playlistId} on ${provider.displayName}: ${x.message?.take(160)}")
            }
        }
        return PutBacks(back, waiting)
    }

    /** A song as people name it: "Artist – Title". */
    fun songName(t: Track): String = listOfNotNull(t.artists.firstOrNull(), t.title).joinToString(" – ")

    // ---------------------------------------------------------------- unplayable tracks

    /** One playlist's unplayable entries, as the scan found them. */
    data class Unplayables(val playlist: Playlist, val entries: List<UnplayableEntry>)
    /** [fine]: the entries the person said are fine as they are: counted, not offered again until they ask ([askAgain]). */
    data class UnplayableScan(val playlists: Int, val found: List<Unplayables>, val failed: List<Failure>, val fine: List<Unplayables> = emptyList()) {
        val count: Int get() = found.sumOf { it.entries.size }
    }

    /**
     * Asks the service which entries of [playlists] it can no longer play. Nothing is changed. A
     * playlist it could not read is reported, not fatal. A playlist the tool is writing to is read once that is done.
     */
    suspend fun scanUnplayable(ctx: Env, provider: MusicProvider, playlists: List<Playlist>, onProgress: (String) -> Unit = {}): UnplayableScan {
        val found = ArrayList<Unplayables>()
        val failed = ArrayList<Failure>()
        val fine = ArrayList<Unplayables>()
        for (pl in playlists) {
            onProgress(pl.name)
            try {
                val entries = toolLock(ctx, provider, pl.id).withLock { provider.unplayable(ctx, pl.id) }
                SongSwaps.settleGone(ctx, provider.id, pl.id, entries.mapTo(HashSet()) { it.track.id })
                val again = entries.filter { PutIn.unplayable(ctx, provider.id, it.track.id) }
                if (again.isNotEmpty()) ctx.log("unplayable", "${provider.displayName}: listed as unplayable, and put in by Trackhop itself: ${ids(again.map { it.track })}")
                val (accepted, ask) = entries.partition { SongSwaps.acceptedGone(ctx, provider.id, pl.id, it.track.id) }
                if (ask.isNotEmpty()) found += Unplayables(pl, ask)
                if (accepted.isNotEmpty()) fine += Unplayables(pl, accepted)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                failed += Failure(pl.name, e.message ?: e.javaClass.simpleName)
            }
        }
        return UnplayableScan(playlists.size, found, failed, fine)
    }

    private fun ids(tracks: List<Track>): String = tracks.take(10).joinToString(", ") { it.id } + if (tracks.size > 10) ", …" else ""

    /** Whether [entry] is a version this tool put in itself, that does not play either. */
    fun putInByTrackhop(ctx: Env, provider: MusicProvider, entry: UnplayableEntry): Boolean = PutIn.has(ctx, provider.id, entry.track.id)

    /**
     * "Keep it, don't ask again": [entry] stays as it is and is not offered again, unless it plays again one day
     * ([PlaysAgain]). [name]: the playlist's; [offered]: the version that was offered for it, and declined.
     */
    fun leaveUnplayable(ctx: Env, provider: MusicProvider, playlistId: String, entry: UnplayableEntry, name: String = "", offered: Track? = null) {
        PlaysAgain.remember(ctx, provider.id, playlistId, name, listOf(named(ctx, provider, playlistId, entry) to entry.index), removed = false, known = mapOf(entry.track.id to listOfNotNull(offered?.id, entry.relinked?.id)))
        SongSwaps.quietGone(ctx, provider.id, playlistId, entry.track.id)
    }

    /** The song of [entry], named as an earlier reading named it where the service has no name left for it; without a name, blank. */
    private fun named(ctx: Env, provider: MusicProvider, playlistId: String, entry: UnplayableEntry): Track =
        if (entry.named) entry.track else runCatching { PlaylistHistory.songs(ctx, provider.id, playlistId, setOf(entry.track.id))[entry.track.id] }.getOrNull() ?: entry.track.copy(title = "", artists = emptyList())

    /** The entries the person had said are fine ([UnplayableScan.fine]), offered again. */
    fun askAgain(ctx: Env, provider: MusicProvider, fine: List<Unplayables>) =
        fine.forEach { u ->
            u.entries.forEach { SongSwaps.askAgain(ctx, provider.id, u.playlist.id, it.track.id) }
            PlaysAgain.forget(ctx, provider.id, u.playlist.id, u.entries.map { it.track.id })
        }

    // One job of this tool at a time on a playlist: a scan, a fix and an undo that cross read and write a playlist half done.
    private val toolLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private fun toolLock(ctx: Env, provider: MusicProvider, playlistId: String) = toolLocks.computeIfAbsent("${ctx.dataDir.path}|${provider.id}|$playlistId") { Mutex() }

    /**
     * [block], which writes to [playlistId], once nothing else of Trackhop does: neither this tool nor a sync, here or
     * on the devices that agree through the server.
     */
    internal suspend fun <T> writing(ctx: Env, provider: MusicProvider, playlistId: String, onProgress: (Progress) -> Unit, block: suspend () -> T): T {
        val lock = toolLock(ctx, provider, playlistId)
        val keys = listOfNotNull(TargetLocks.key(com.xlollx.songport.model.PlaylistRef(provider.id, playlistId)))
        if (lock.isLocked || TargetLocks.busyHere(keys)) onProgress(Progress(Progress.Step.HELD))
        return lock.withLock {
            TargetLocks.lockRun(keys)?.let { throw ProviderException(ctx.text("note_running_elsewhere", it.holder)) }
            try {
                val coordinator = ctx.targetCoordinator
                if (coordinator == null) block() else coordinator.holding(keys, block)
            } finally {
                TargetLocks.unlockRun(keys)
            }
        }
    }

    /** The playlists the tool looks at: the user's own, and the liked songs where the service has them. */
    suspend fun unplayableTargets(ctx: Env, provider: MusicProvider): List<Playlist> =
        provider.libraryEntries(ctx, asTarget = true).filter { it.id == MusicProvider.LIKED_ID } + provider.playlists(ctx).filter { it.ownedByMe }

    /** A version to put in the place of an entry, as sure as it matches it. [sure]: good enough to be chosen for the person beforehand. */
    data class Proposal(val track: Track, val score: Double, val sure: Boolean)

    /**
     * What the service would play in place of [entry]: its own relink, else the best match found by searching it; nothing
     * is searched for an entry with no name left. Never a version the tool put in before and that did not play either
     * ([PutIn]). Where the service can be asked about one song ([MusicProvider.offer]), one it does not play is passed
     * over, and only one it plays is [Proposal.sure].
     */
    suspend fun proposeReplacement(ctx: Env, provider: MusicProvider, entry: UnplayableEntry, policy: MatchPolicy = MatchPolicy()): Proposal? {
        val spent = PutIn.spent(ctx, provider.id, entry.track.id)
        // What was put in and did not play, or was taken out again: what comes now is the person's to choose.
        val again = PutIn.has(ctx, provider.id, entry.track.id)
        val out = PutIn.outAgain(ctx, provider.id, entry.track.id)
        fun proposal(s: Matcher.Scored, plays: Boolean) = Proposal(s.track, s.score, plays && !again && s.track.id !in out && Unplayable.confident(s, policy))
        Unplayable.relinked(entry, policy)?.takeIf { it.track.id !in spent }?.let { return proposal(it, true) }
        if (!entry.named) return null
        suspend fun ranked(track: Track): List<Matcher.Scored> = try {
            Unplayable.ranked(entry.track, provider.search(ctx, track).filter { it.id !in spent }, policy)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        suspend fun first(candidates: List<Matcher.Scored>): Proposal? {
            for (c in candidates.take(MOST_ASKED)) {
                // Not answered (the network, a limit): offered, and left to the person.
                val offer = try { provider.offer(ctx, c.track.id) ?: return proposal(c, true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { com.xlollx.songport.providers.Offer.UNKNOWN }
                ctx.log("unplayable", "${provider.displayName}: ${entry.track.id} listed as ${plays(entry.track)}; for it ${c.track.id}, found as ${plays(c.track)}, read by its id: ${offer.name.lowercase()}")
                if (offer != com.xlollx.songport.providers.Offer.UNAVAILABLE) return proposal(c, offer == com.xlollx.songport.providers.Offer.PLAYABLE)
            }
            return null
        }
        first(ranked(entry.track))?.let { return it }
        // Every one under the same recording code is spent or does not play: the song may be there under another code.
        return if (provider.searchesByIsrc && entry.track.isrcNorm != null) first(ranked(entry.track.copy(isrc = null))) else null
    }

    /** Candidates asked about one by one at most, for one entry. */
    private const val MOST_ASKED = 3

    /** What a listing says of [t], for the log. */
    private fun plays(t: Track): String = when (t.available) { true -> "playing"; false -> "not playing"; null -> "nothing said" }

    /**
     * [atEnd]: the replacements are at the end of the playlist, not where the dead entries were.
     * When the service did not take it all, [why] is its answer, and what was asked is in one of three:
     * [left], not touched because it had stopped (a limit, no network): the same choice can be applied again;
     * [refused], whose new version it does not take: to be chosen again; [stays], whose new version is in
     * while the old entry could not be taken out: only that is left to do, never the add again.
     */
    data class UnplayableResult(
        val replaced: Int, val removed: Int, val fix: UnplayableFix?, val atEnd: Boolean = false,
        val left: List<UnplayableEntry> = emptyList(), val refused: List<UnplayableEntry> = emptyList(), val stays: List<UnplayableEntry> = emptyList(),
        val why: Exception? = null,
        /** It stopped answering as asked: another playlist would only meet the same. */
        val stopped: Boolean = false,
        /** The versions just put in that the playlist, read again, lists as unplayable too: entries to choose for. */
        val unplayable: List<UnplayableEntry> = emptyList(),
    ) {
        /** How many of the entries asked are still to do. */
        val toDo: Int get() = left.size + refused.size + stays.size
    }

    /**
     * Applies the decisions: each replacement is added, each dead entry removed (where the service
     * lets apps remove; otherwise the replacement is only added), and the replacements are moved to
     * the spots the dead entries had where the service can move tracks. What was done is kept, so
     * [undoUnplayable] can put it back. [remove] false: the old entries stay, on purpose.
     *
     * Stopped part way (a limit, no network, the page closed), it finishes what went in, keeps it for the
     * undo and says what is left ([UnplayableResult]): never a new version in twice, never one without its
     * undo. With nothing done at all it fails with the service's answer.
     *
     * The songs of [removeOnly] are remembered, to say it should they play again ([PlaysAgain]); [offered]: the version
     * that was offered for each (by the entry's song id), and declined.
     */
    suspend fun applyUnplayable(
        ctx: Env, provider: MusicProvider, playlist: Playlist,
        replace: List<Pair<UnplayableEntry, Track>>, removeOnly: List<UnplayableEntry>, remove: Boolean = true,
        offered: Map<String, String> = emptyMap(), onProgress: (Progress) -> Unit = {},
    ): UnplayableResult {
        if (replace.isEmpty() && removeOnly.isEmpty()) return UnplayableResult(0, 0, null)
        val r = writing(ctx, provider, playlist.id, onProgress) { applyHeld(ctx, provider, playlist, replace, removeOnly, remove, putIn = true, offered = offered, onProgress = onProgress) }
        val out = r.fix?.swaps.orEmpty().filter { it.added == null }.map { it.removed.id }
        if (out.isNotEmpty()) PlaysAgain.firstWord(ctx, provider, playlist.id, out)
        return r
    }

    /**
     * [applyUnplayable] for whoever holds the playlist already. [putIn]: the new versions stand in for songs that do not
     * play, and are remembered as such. [back]: songs that had left the playlist and only come in, each at its entry's place.
     */
    internal suspend fun applyHeld(
        ctx: Env, provider: MusicProvider, playlist: Playlist,
        replace: List<Pair<UnplayableEntry, Track>>, removeOnly: List<UnplayableEntry>, remove: Boolean, putIn: Boolean,
        back: List<Pair<UnplayableEntry, Track>> = emptyList(), offered: Map<String, String> = emptyMap(),
        tool: String = "", onProgress: (Progress) -> Unit = {},
    ): UnplayableResult {
        val total = replace.size + back.size + removeOnly.size
        val applied = ArrayList<Pair<UnplayableEntry, Track>>()
        val refused = ArrayList<UnplayableEntry>()
        var why: Exception? = null
        var stopped = false
        // Adds first, in playlist order, so a failure never leaves the playlist shorter than before.
        val adds = replace.sortedBy { it.first.index } + back.sortedBy { it.first.index }
        for ((i, pair) in adds.withIndex()) {
            onProgress(Progress(Progress.Step.ADDING, i, total))
            try {
                withContext(MusicProvider.EachAdded) { provider.addTracks(ctx, playlist.id, listOf(pair.second)) }
                applied += pair
                SongSwaps.byTrackhop(ctx, provider.id, playlist.id, pair.first.track, pair.second)
                if (putIn) PutIn.put(ctx, provider.id, pair.first.track.id, pair.second.id)
            } catch (e: Exception) {
                why = e
                // That one song it does not take: its entry stays as it is, the others go on.
                if (e is com.xlollx.songport.model.TracksRefused && pair.second.id in e.refused) { refused += pair.first; continue }
                stopped = true
                break
            }
        }
        // Stopped, the ones only to remove wait with the rest: nothing is taken out after a "not now".
        val removing = if (stopped) emptyList() else removeOnly
        why?.let { if (applied.isEmpty() && removing.isEmpty()) throw it }
        val left = if (stopped) adds.map { it.first }.drop(applied.size + refused.size) + removeOnly else emptyList()
        // Whatever happens from here, the page closed too, ends with what was done written down.
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            finishUnplayable(ctx, provider, playlist, applied, removing, back.mapTo(HashSet()) { it.first }, offered, remove && provider.canRemoveTracks, tool, onProgress).let { r ->
                r.copy(left = left, refused = refused, why = (why ?: r.why)?.let(::inWords), stopped = stopped || r.stopped)
            }
        }
        why?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return result
    }

    /** [e] with the service's answer alone as its words: how many songs it was about, the result says by itself. */
    private fun inWords(e: Exception): Exception = when (e) {
        is com.xlollx.songport.model.AddsLimited -> e.why
        is com.xlollx.songport.model.RemovalsLimited -> e.why
        is com.xlollx.songport.model.TracksRefused -> e.refused.values.firstOrNull()
        else -> null
    }?.takeIf { it.isNotBlank() }?.let { ProviderException(it, e) } ?: e

    /** The second half of [applyUnplayable]: the dead entries out, the new versions ([applied], in already) in their places, all of it kept for the undo. */
    private suspend fun finishUnplayable(
        ctx: Env, provider: MusicProvider, playlist: Playlist,
        applied: List<Pair<UnplayableEntry, Track>>, removeOnly: List<UnplayableEntry>,
        back: Set<UnplayableEntry>, offered: Map<String, String>, remove: Boolean, tool: String, onProgress: (Progress) -> Unit,
    ): UnplayableResult {
        val (came, swapped) = applied.partition { it.first in back }
        val dead = swapped.map { it.first } + removeOnly
        var why: Exception? = null
        var stopped = false
        // The ids still in the playlist after the removal.
        var stay = emptySet<String>()
        if (remove && dead.isNotEmpty()) {
            onProgress(Progress(Progress.Step.REMOVING, applied.size, dead.size))
            try {
                stay = provider.removeTracksReportingKept(ctx, playlist.id, dead.map { it.track })
                if (stay.isNotEmpty()) why = ProviderException(ctx.text("error_no_removals", provider.displayName))
            } catch (e: Exception) {
                why = e; stopped = true
                stay = if (e is com.xlollx.songport.model.RemovalsLimited) e.left + e.kept else stillThere(ctx, provider, playlist.id, dead)
            }
        }
        val stays = dead.filter { it.track.id in stay }
        // Left there on purpose: nothing is still to do, and the undo has only the new versions to take out.
        if (!remove && provider.canRemoveTracks) stay = dead.mapTo(HashSet()) { it.track.id }
        val gone = if (remove) removeOnly.filter { it.track.id !in stay } else emptyList()
        why?.let { if (applied.isEmpty() && gone.isEmpty()) throw it }
        var atEnd = false
        var entries = emptyList<Track>()
        var order = emptyList<Track>()
        // The new versions the playlist lists under another id than the one they were asked for with.
        val listedAs = HashMap<String, String>()
        fun idOf(new: Track) = listedAs[new.id] ?: new.id
        if (applied.isNotEmpty() && playlist.id != MusicProvider.LIKED_ID) {
            // Where one entry is taken out at a time, another copy of the song may rightly still be there.
            val out = if (remove && !provider.removesSingleEntry) dead.map { it.track.id } - stay else emptyList()
            val placed = inPlace(ctx, provider, playlist.id, playlist.name, applied.map { it.second.id }, out, onProgress = onProgress, songs = applied.map { it.second }, not = dead.mapTo(HashSet()) { it.track.id }, listedAs = listedAs) { now ->
                Unplayable.orderAfter(now, swapped.map { (e, t) -> e to t.copy(id = idOf(t)) }, gone, swapped.map { it.first }.filter { it.track.id in stay }).let { l -> if (came.isEmpty()) l else Unplayable.place(l, came.map { (e, t) -> e.index to idOf(t) }) }
            }
            atEnd = !placed.done
            order = placed.order
            // The entries they went in as, for the undo: a search result does not name one.
            entries = placed.listing
        }
        if (listedAs.isNotEmpty()) ctx.log("unplayable", "${provider.displayName}: listed under another id than the one put in: " + listedAs.entries.take(20).joinToString(", ") { "${it.key} as ${it.value}" })
        for ((entry, new) in applied) listedAs[new.id]?.let { id ->
            SongSwaps.byTrackhop(ctx, provider.id, playlist.id, entry.track, new.copy(id = id))
            SongSwaps.byTrackhop(ctx, provider.id, playlist.id, new, new.copy(id = id))
            if (PutIn.has(ctx, provider.id, new.id)) PutIn.put(ctx, provider.id, entry.track.id, id)
        }
        val listed = entries.toMutableList()
        val swaps = (applied.map { (entry, new) ->
            val added = listed.lastOrNull { it.id == idOf(new) }?.also { listed -= it } ?: new
            UnplayableSwap(entry.track, added, entry.index, stays = entry in back || entry.track.id in stay, cameBack = entry in back)
        } + gone.map { UnplayableSwap(it.track, null, it.index) }).map { it.copy(noted = SongSwaps.notedGone(ctx, provider.id, playlist.id, it.removed.id)) }
        val fix = UnplayableFix(provider.id, playlist.id, playlist.name, fixTime(ctx, provider.id, playlist.id, tool), swaps, tool)
        keepFix(ctx, fix)
        ctx.log(tool.substringBefore(':').ifEmpty { "unplayable" }, "${provider.displayName} / ${playlist.name}: ${applied.size} replaced, ${gone.size} removed" +
            if (why != null) ", ${stays.size} still there: ${why.message?.take(160)}" else "")
        // Put right: the playlists' news has nothing more to say of it, unless another copy is still there.
        for (s in swaps) {
            val id = s.removed.id
            when {
                s.cameBack -> Unit
                !provider.canRemoveTracks -> SongSwaps.quietGone(ctx, provider.id, playlist.id, id)
                s.stays || entries.any { it.id == id && it.available == false && (s.removed.itemId == null || it.itemId != s.removed.itemId) } -> Unit
                else -> PlaylistNotices.drop(ctx, PlaylistNotices.Kind.GONE, provider.id, playlist.id, id)
            }
        }
        // Replaced, there is nothing left to look for; only taken out, it may play again one day. Another tool takes out songs that play.
        PlaysAgain.forget(ctx, provider.id, playlist.id, swapped.map { it.first.track.id })
        if (tool.isEmpty()) PlaysAgain.remember(ctx, provider.id, playlist.id, playlist.name, gone.map { named(ctx, provider, playlist.id, it) to it.index }, removed = true, known = gone.associate { it.track.id to listOfNotNull(offered[it.track.id], it.relinked?.id) })
        // The playlist was read again: whether the new versions play there.
        val put = applied.mapTo(HashSet()) { idOf(it.second) }
        if (order.isNotEmpty()) ctx.log("unplayable", "${provider.displayName}: put in, as the playlist lists them now: " + order.filter { it.id in put }.take(20).joinToString(", ") { "${it.id} ${plays(it)}" })
        val still = order.withIndex().filter { (_, t) -> t.id in put && t.available == false }.map { (i, t) -> UnplayableEntry(t, i) }
        still.forEach { PutIn.unplayable(ctx, provider.id, it.track.id) }
        if (swaps.any { it.noted }) PlaylistNotices.restore(ctx, PlaylistNotices.Kind.GONE, provider.id, playlist.id, playlist.name, still.map { it.track })
        return UnplayableResult(applied.size, gone.size, fix, atEnd, stays = stays, why = why, stopped = stopped, unplayable = still)
    }

    /**
     * Which of [dead] the playlist still holds after a removal that failed without saying: those it lists, as
     * songs or as unplayable ones. All of them when it cannot be read: an undo then puts none back twice.
     */
    private suspend fun stillThere(ctx: Env, provider: MusicProvider, playlistId: String, dead: List<UnplayableEntry>): Set<String> {
        val ids = dead.mapTo(HashSet()) { it.track.id }
        val listed = runCatching {
            kotlinx.coroutines.withContext(MusicProvider.FreshRead) { provider.tracks(ctx, playlistId).map { it.id } + provider.unplayable(ctx, playlistId).map { it.track.id } }
        }.getOrNull() ?: return ids
        return ids.intersect(listed.toSet())
    }

    private fun keepFix(ctx: Env, fix: UnplayableFix) { fixes(ctx)[fixKey(fix.provider, fix.playlistId, fix.tool)] = com.xlollx.songport.net.json.encodeToString(fix) }

    /** [listing]: the playlist as read before the moves, empty when it was not read; [order]: as it is after them. */
    private class Placed(val done: Boolean, val listing: List<Track> = emptyList(), val order: List<Track> = listing)

    /** What a yes does, before it: how many get a new version, how many go. A number that is 0 is not named. */
    fun askUnplayable(ctx: Env, replaced: Int, removed: Int): String = listOfNotNull(
        if (replaced > 0) ctx.plural("unplayable_confirm_replace", replaced, replaced) else null,
        if (removed > 0) ctx.plural("unplayable_confirm_remove", removed, removed) else null,
        ctx.text("unplayable_confirm_log"),
    ).joinToString(" ")

    /** Where the new versions are, for the result of the tool: said only when they are at the end. "" otherwise. */
    fun atEndNote(ctx: Env, provider: MusicProvider, atEnd: Boolean): String = when {
        !atEnd -> ""
        provider.canReorder && provider.movesCostQuota -> ctx.text("unplayable_at_end_quota", provider.displayName)
        else -> ctx.text("unplayable_at_end")
    }

    /**
     * Puts the tracks this tool just added ([added], ids) where [order] wants them. Done when they are
     * there; not when they stay at the end: the service cannot move tracks, a move costs its daily
     * quota, its listing does not show them yet, or it refused; nor where the order is written as the
     * whole list and the listing lacks a song: one the service counts, or one of [seen] (ids the tool
     * read there before); or still shows one the tool took [out]. Never a failure of the fix itself.
     * [listedAs]: filled with the ids the listing has for those of [songs] it holds under another one.
     */
    private suspend fun inPlace(ctx: Env, provider: MusicProvider, playlistId: String, name: String, asked: List<String>, out: Collection<String>, seen: Set<String> = emptySet(), onProgress: (Progress) -> Unit = {}, songs: List<Track> = emptyList(), not: Set<String> = emptySet(), listedAs: MutableMap<String, String> = HashMap(), order: (List<Track>) -> List<Track>): Placed {
        if (!provider.canReorder) return Placed(false)
        var current = emptyList<Track>()
        return try {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            current = provider.tracks(ctx, playlistId)
            fun asItIs(ordered: List<Track>) = ordered.indices.all { ordered[it] === current[it] }
            listedAs += underAnotherId(current, songs, not)
            val added = asked.map { listedAs[it] ?: it }
            val ids = current.mapTo(HashSet()) { it.id }
            val lacks = !ids.containsAll(added)
            val gone = out.toSet() - added.toSet()
            if (provider.reorderWritesWhole && !provider.movesCostQuota && (lacks || !asItIs(order(current)) && (provider.orderDropsUnlisted(current) || ids.any { it in gone }))) {
                current = WholeList.read(ctx, provider, playlistId, seen - gone + added, gone)
            } else if (lacks) {
                ctx.log("unplayable", "$name: order left as it is, the listing does not show every track just added yet")
                return Placed(false, current)
            }
            val ordered = order(current)
            val done = when {
                asItIs(ordered) -> true
                provider.movesCostQuota -> false
                else -> {
                    onProgress(Progress(Progress.Step.ORDERING))
                    // Inside OrderedAdds: these few moves are what the person asked for (TIDAL moves only then).
                    kotlinx.coroutines.withContext(MusicProvider.OrderedAdds) { provider.reorderTracks(ctx, playlistId, current, ordered) }
                    true
                }
            }
            Placed(done, current, if (done) ordered else current)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ctx.log("unplayable", "$name: order not restored: ${e.message}")
            Placed(false, current)
        }
    }

    /**
     * The songs just [added] that [listing] holds under another id, by the id they were asked for with: TIDAL may list
     * the version it plays today in the place of the one it was given. Only among the songs that came last, and only the
     * same recording; never one of [not], the entries that do not play.
     */
    private fun underAnotherId(listing: List<Track>, added: List<Track>, not: Set<String>): Map<String, String> {
        val ids = listing.mapTo(HashSet()) { it.id }
        val lost = added.filter { it.id !in ids }.ifEmpty { return emptyMap() }
        val here = added.mapTo(HashSet()) { it.id }
        val last = listing.takeLast(added.size).filterTo(ArrayList()) { it.id !in here && it.id !in not }
        return lost.mapNotNull { a -> last.firstOrNull { PlaysAgain.sureSame(a, it) }?.let { last -= it; a.id to it.id } }.toMap()
    }

    /** The last fix made in this playlist, if it is still there to undo; each [tool] has its own ([UnplayableFix.tool]). */
    fun lastUnplayableFix(ctx: Env, provider: MusicProvider, playlistId: String, tool: String = ""): UnplayableFix? =
        fixes(ctx)[fixKey(provider.id, playlistId, tool)]?.let { runCatching { com.xlollx.songport.net.json.decodeFromString<UnplayableFix>(it) }.getOrNull() }

    /** [fixes], one for each playlist, were asked with one press: undone with one too ([lastFixes]). */
    fun oneFix(ctx: Env, fixes: List<UnplayableFix>) {
        fixes.groupBy { it.provider }.forEach { (p, l) -> fixes(ctx)[lastKey(p)] = com.xlollx.songport.net.json.encodeToString(l.associate { it.playlistId to it.at }) }
    }

    /** The last fix made in [playlists] that is still there to undo: in one of them, or in all those it was asked for at once. */
    fun lastFixes(ctx: Env, provider: MusicProvider, playlists: List<Playlist>): List<UnplayableFix> {
        val all = playlists.mapNotNull { lastUnplayableFix(ctx, provider, it.id) }.filter { it.swaps.isNotEmpty() }
        val last = all.maxByOrNull { it.at } ?: return emptyList()
        val together = fixes(ctx)[lastKey(provider.id)]?.let { runCatching { com.xlollx.songport.net.json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
        return if (together[last.playlistId] == last.at) all.filter { together[it.playlistId] == it.at } else listOf(last)
    }
    /** For the tests. */
    internal var fixClock: () -> Long = System::currentTimeMillis
    /** When a fix is made: after every one made on that service before, whatever the clock says, as [lastFixes] and the undo tell them apart by it. */
    private fun fixTime(ctx: Env, providerId: String, playlistId: String, tool: String): Long = synchronized(toolLocks) {
        val all = fixes(ctx)
        // Of a version that did not count them, the playlist's own.
        val own = all[fixKey(providerId, playlistId, tool)]?.let { runCatching { com.xlollx.songport.net.json.decodeFromString<UnplayableFix>(it).at }.getOrNull() } ?: 0
        maxOf(fixClock(), own + 1, (all["at:$providerId"]?.toLongOrNull() ?: 0) + 1).also { all["at:$providerId"] = "$it" }
    }
    private fun lastKey(providerId: String) = "last:$providerId"

    /** [back]: how many entries came back, 0 when it was undone already; [atEnd]: they are at the end of the playlist, not where they were. */
    data class UnplayableUndone(val back: Int, val atEnd: Boolean = false)

    /**
     * Puts the dead entries back, where they were if the service can move tracks, and takes the replacements out
     * again. Stopped between the two, what is left to undo is kept: asked again, no entry comes back twice. Once it has
     * begun to write it goes on to its end, whoever asked for it gone or not.
     */
    suspend fun undoUnplayable(ctx: Env, provider: MusicProvider, fix: UnplayableFix, onProgress: (Progress) -> Unit = {}): UnplayableUndone =
        writing(ctx, provider, fix.playlistId, onProgress) {
            val key = fixKey(provider.id, fix.playlistId, fix.tool)
            // Undone while this one waited; what an undo stopped half way left is what there is to undo.
            if (fixes(ctx)[key]?.isEmpty() == true) return@writing UnplayableUndone(0)
            undoHeld(ctx, provider, lastUnplayableFix(ctx, provider, fix.playlistId, fix.tool)?.takeIf { it.at == fix.at } ?: fix, onProgress)
        }

    private suspend fun undoHeld(ctx: Env, provider: MusicProvider, fix: UnplayableFix, onProgress: (Progress) -> Unit): UnplayableUndone {
        val added = fix.swaps.sortedBy { it.index }.mapNotNull { it.added }
        val library = MusicProvider.isLibrary(fix.playlistId)
        var seen = emptySet<String>()
        // The new versions that no longer have an entry in the playlist once these are out.
        var gone = emptyList<String>()
        // Some services remove by the entry's id (TIDAL, YouTube), which a fix may lack: read first, so a
        // playlist that cannot be read is left as it is.
        val out = if (!provider.canRemoveTracks || added.isEmpty() || library) added else {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            val listed = provider.tracks(ctx, fix.playlistId)
            entriesOf(listed, added).also { out ->
                seen = listed.mapTo(HashSet()) { it.id } - out.mapTo(HashSet()) { it.id }
                gone = out.map { it.id } - WholeList.pair(listed, out).entries.mapTo(HashSet()) { it.id }
            }
        }
        return withContext(NonCancellable) { undoWrite(ctx, provider, fix, out, gone, seen, onProgress) }
    }

    /** The way back of [tool]'s last change to [playlistId] is given up. */
    internal fun forgetFix(ctx: Env, provider: MusicProvider, playlistId: String, tool: String) { fixes(ctx)[fixKey(provider.id, playlistId, tool)] = "" }

    /** What [undoUnplayable] writes, once it knows the entries to take [out]. */
    private suspend fun undoWrite(ctx: Env, provider: MusicProvider, fix: UnplayableFix, out: List<Track>, gone: List<String>, seen: Set<String>, onProgress: (Progress) -> Unit): UnplayableUndone {
        val swaps = fix.swaps.sortedBy { it.index }
        // Those that never left the playlist are there already.
        val back = swaps.filter { !it.stays }.map { it.removed }
        if (provider.canRemoveTracks) {
            if (back.isNotEmpty()) try {
                onProgress(Progress(Progress.Step.ADDING, 0, back.size))
                withContext(MusicProvider.EachAdded) { provider.addTracks(ctx, fix.playlistId, back) }
            } catch (e: com.xlollx.songport.model.TracksRefused) {
                // An old entry the service does not take back: its new version stays, or the song would be lost. The others go on.
                val (no, yes) = fix.swaps.partition { !it.stays && it.removed.id in e.refused }
                if (yes.isNotEmpty()) {
                    val mine = yes.mapNotNullTo(ArrayList()) { it.added }
                    val theirs = out.filter { o -> mine.indexOfFirst { it.itemId != null && it.itemId == o.itemId || it.id == o.id }.also { if (it >= 0) mine.removeAt(it) } >= 0 }
                    undoWrite(ctx, provider, fix.copy(swaps = yes.map { it.copy(stays = true) }), theirs, gone.filter { id -> no.none { it.added?.id == id } }, seen, onProgress)
                }
                keepFix(ctx, fix.copy(swaps = no))
                throw inWords(e)
            } catch (e: Exception) {
                val not = when (e) {
                    is com.xlollx.songport.model.AddsLimited -> e.notAdded
                    else -> null
                }
                if (not != null) keepFix(ctx, fix.copy(swaps = fix.swaps.map { if (it.removed.id in not) it else it.copy(stays = true) }))
                throw e
            }
            if (out.isNotEmpty()) try {
                onProgress(Progress(Progress.Step.REMOVING, 0, out.size))
                provider.removeTracks(ctx, fix.playlistId, out)
            } catch (e: Exception) {
                // The old entries are back: only the new versions still in are left to take out.
                val still = (e as? com.xlollx.songport.model.RemovalsLimited)?.let { it.left + it.kept }
                keepFix(ctx, fix.copy(swaps = fix.swaps.map { s -> s.copy(stays = true, added = s.added?.takeIf { still == null || it.id in still }) }))
                throw e
            }
        }
        fix.swaps.forEach { s -> s.added?.let { SongSwaps.byTrackhop(ctx, provider.id, fix.playlistId, it, s.removed) } }
        // A later fix keeps its own way back.
        if (lastUnplayableFix(ctx, provider, fix.playlistId, fix.tool)?.let { it.at != fix.at } != true) fixes(ctx)[fixKey(provider.id, fix.playlistId, fix.tool)] = ""
        // The songs are back as they were, and so is what the news said of them.
        fix.swaps.forEach { s ->
            s.added?.let { PutIn.takenOut(ctx, provider.id, s.removed.id, it.id) }
            s.added?.let { PlaylistNotices.drop(ctx, PlaylistNotices.Kind.GONE, provider.id, fix.playlistId, it.id) }
            if (!provider.canRemoveTracks) SongSwaps.askAgain(ctx, provider.id, fix.playlistId, s.removed.id)
        }
        // Taken out, and in the playlist again as it was: nothing to look for. Put back as it plays again, and out: asked about once more.
        PlaysAgain.forget(ctx, provider.id, fix.playlistId, fix.swaps.filter { it.added == null }.map { it.removed.id })
        PlaysAgain.undone(ctx, fix)
        PlaylistNotices.restore(ctx, PlaylistNotices.Kind.GONE, provider.id, fix.playlistId, fix.playlistName, fix.swaps.filter { it.noted }.map { it.removed })
        ctx.log("unplayable", "${provider.displayName} / ${fix.playlistName}: undone, ${swaps.size} entries back")
        if (!provider.canRemoveTracks || MusicProvider.isLibrary(fix.playlistId) || swaps.isEmpty()) return UnplayableUndone(swaps.size)
        // What only came in has no entry to put in its place.
        val old = swaps.filter { !it.cameBack }
        if (old.isEmpty()) return UnplayableUndone(swaps.size)
        // A fix of an older version does not say where the entries were.
        val placed = old.all { it.index >= 0 } && inPlace(ctx, provider, fix.playlistId, fix.playlistName, old.map { it.removed.id }, gone, seen, onProgress) { now -> Unplayable.place(now, old.map { it.index to it.removed.id }) }.done
        return UnplayableUndone(swaps.size, atEnd = !placed)
    }

    /**
     * [added] as [listing] holds them: the very entry when the fix kept its id, else the last copy
     * (where an older version left it). One that is no longer there is not looked for elsewhere.
     */
    private fun entriesOf(listing: List<Track>, added: List<Track>): List<Track> {
        val left = listing.toMutableList()
        return added.mapNotNull { a ->
            val entry = left.firstOrNull { a.itemId != null && it.itemId == a.itemId } ?: left.lastOrNull { it.id == a.id }
            if (entry != null) entry.also { left -= it } else a.takeIf { it.itemId == null }
        }
    }

    /**
     * Every entry of [playlist] with one of [ids] taken out, for another [tool]: read again first, so that a playlist
     * changed since is not gone by. Kept for [undoUnplayable] under the tool's own name. Null: none of them is there any more.
     */
    internal suspend fun takeOut(ctx: Env, provider: MusicProvider, playlist: Playlist, ids: Set<String>, tool: String, onProgress: (Progress) -> Unit = {}): UnplayableResult? {
        if (!provider.canRemoveTracks) throw ProviderException(ctx.text("error_no_removals", provider.displayName))
        return writing(ctx, provider, playlist.id, onProgress) {
            val entries = withContext(MusicProvider.FreshRead) { provider.tracks(ctx, playlist.id) }
                .mapIndexedNotNull { i, t -> if (t.id in ids) UnplayableEntry(t, i) else null }
            if (entries.isEmpty()) null else applyHeld(ctx, provider, playlist, emptyList(), entries, remove = true, putIn = false, tool = tool, onProgress = onProgress)
        }
    }

    /** [tracks] added to [playlist], those it has already left as they are: what went in, and the ids that are in it now. */
    internal suspend fun putInto(ctx: Env, provider: MusicProvider, playlist: Playlist, tracks: List<Track>, onProgress: (Progress) -> Unit = {}): PutInto =
        writing(ctx, provider, playlist.id, onProgress) {
            val there = WholeList.toAddTo(ctx, provider, playlist.id)
            val missing = WholeList.pair(there.listing, tracks).songs
            val filled = addInOrder(ctx, provider, playlist.id, missing, onProgress, there.listing, there.hidden)
            wentIn(ctx, provider, playlist.id, tracks, missing, filled.failed, filled.sure)
        }

    /** [added]: the songs that were not there before; [there]: the ids of all that are now; [failed]: the others, each with why; [unseen]: the playlist could not be read back, so what went in is not known. */
    internal class PutInto(val added: List<Track>, val there: Set<String>, val failed: List<String>, val unseen: Boolean = false)

    /** After an add of [missing]: with a failure in it, only what the playlist lists now is in; where that is not known, nothing is. */
    internal suspend fun wentIn(ctx: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>, missing: List<Track>, failed: List<String>, sure: Boolean): PutInto {
        val seen = if (sure) notListed(ctx, provider, playlistId, missing) else missing
        val absent = when {
            seen == null -> missing
            sure && failed.isNotEmpty() -> seen.ifEmpty { missing }
            else -> seen
        }.mapTo(HashSet()) { it.id }
        return PutInto(missing.filter { it.id !in absent }, tracks.mapNotNullTo(LinkedHashSet()) { t -> t.id.takeIf { it !in absent } }, failed, unseen = seen == null)
    }

    /** One entry of each of [tracks] taken out of [playlistId] again, for the undo of an add; those no longer there are not looked for. */
    internal suspend fun takeBack(ctx: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>, onProgress: (Progress) -> Unit = {}) {
        if (tracks.isEmpty()) return
        writing(ctx, provider, playlistId, onProgress) {
            val left = withContext(MusicProvider.FreshRead) { provider.tracks(ctx, playlistId) }.toMutableList()
            val out = tracks.mapNotNull { t -> left.lastOrNull { it.id == t.id }?.also { e -> left.removeAt(left.indexOfLast { it === e }) } }
            if (out.isNotEmpty()) provider.removeTracks(ctx, playlistId, out)
        }
    }

    private fun fixes(ctx: Env) = ctx.keyValues("unplayable_fixes")
    private fun fixKey(providerId: String, playlistId: String, tool: String) = "$providerId|$playlistId" + if (tool.isEmpty()) "" else "|$tool"

    data class Created(val playlist: com.xlollx.songport.model.Playlist, val added: Int, val failed: List<String>)

    /**
     * Crea una playlist nuova sul servizio e ci mette [tracks] nell'ordine dato. Blocchi da 50 come
     * nella sync; un blocco rifiutato si ritenta brano per brano, cosi' un id non piu' valido non
     * fa perdere gli altri 49.
     */
    suspend fun createWith(
        ctx: Env, provider: MusicProvider, name: String, description: String, tracks: List<Track>,
        onProgress: (Progress) -> Unit = {},
    ): Created {
        if (!provider.canWrite || !provider.canCreatePlaylists) {
            throw ProviderException(ctx.text("tools_make_cannot_create", provider.displayName))
        }
        val pl = provider.createPlaylist(ctx, name, description)
        // With the sentence ([Signature]): noted, so "Remove the sentence from my playlists" finds it.
        Signature.noteCreated(ctx, provider, pl.id, description)
        // What it is meant to hold, written down before the first track goes in: stopped half way (the
        // page left, the app closed, the server restarted), the playlist is on the service part filled,
        // and "Continue" adds what is missing ([continueHalfMade]). Crossed out once it is whole.
        val meant = if (tracks.isEmpty()) null else Unfinished.HalfMade(provider.id, pl.id, pl.name.ifBlank { name }, tracks, System.currentTimeMillis())
        if (meant != null) runCatching { Unfinished.halfMade.change(ctx) { it + meant } }
        val (added, failed, sure) = addInOrder(ctx, provider, pl.id, tracks, onProgress, emptyList())
        val absent = if (sure && failed.isEmpty()) notListed(ctx, provider, pl.id, tracks).orEmpty() else emptyList()
        if (meant != null && sure && absent.isEmpty()) runCatching { Unfinished.halfMade.change(ctx) { it - meant } }
        return Created(pl, added - absent.size, failed + absent.map { "$it (${ctx.text("tools_make_not_listed", provider.displayName)})" })
    }

    /**
     * Of [tracks], just added to the new playlist [playlistId] with a yes for each, those the service does not list: some
     * answer "done" and leave a song out. A sync finds out at its next run; a playlist made once has none, so it is read
     * back here, and again after a moment where the listing is late. Still absent, the playlist stays among the half made
     * and "Continue" adds them. Null: the playlist cannot be read, and that says nothing.
     */
    private suspend fun notListed(ctx: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>): List<Track>? {
        if (tracks.isEmpty() || provider.serviceId == LocalFilesProvider.serviceId) return emptyList()
        // Once each: a service may keep one copy of a song.
        val once = tracks.distinctBy { it.id }
        var absent = emptyList<Track>()
        try {
            kotlinx.coroutines.withContext(MusicProvider.FreshRead) {
                for (n in 0 until 3) {
                    if (n > 0) kotlinx.coroutines.delay(shrinkRereadMs)
                    absent = WholeList.pair(provider.tracks(ctx, playlistId), once).songs
                    if (absent.isEmpty()) break
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ctx.log("tools", "${provider.displayName}: the new playlist could not be read back (${e.message?.take(160)})")
            return null
        }
        if (absent.isNotEmpty()) ctx.log("tools", "${provider.displayName}: ${absent.size} of ${once.size} songs added to a new playlist are not listed there")
        return absent
    }

    /** The playlists a tool made and did not fill to the end, the latest first: each waits for [continueHalfMade] or [forgetHalfMade]. */
    fun halfMade(ctx: Env): List<Unfinished.HalfMade> = Unfinished.halfMade.read(ctx).sortedByDescending { it.at }

    /** The person does not want [entry] finished: it is no longer offered; the playlist stays as it is. */
    fun forgetHalfMade(ctx: Env, entry: Unfinished.HalfMade) = Unfinished.halfMade.change(ctx) { all -> all.filterNot { it.provider == entry.provider && it.playlistId == entry.playlistId } }

    /**
     * Adds to the playlist of [entry] the tracks it was meant to hold and does not list yet, in their
     * order; one it has, under whatever id the service lists it, is not added again, so continuing twice, or
     * after the first try had in fact finished, adds nothing. Stopped again, or with a listing not known to
     * be whole, it stays on offer: an error then names the service (error_list_not_whole).
     */
    suspend fun continueHalfMade(ctx: Env, entry: Unfinished.HalfMade, onProgress: (Progress) -> Unit = {}): Created {
        val provider = Providers.byId(entry.provider) ?: throw ProviderException(ctx.text("error_not_connected", entry.provider))
        // What a short listing lacks would go in a second time.
        val there = WholeList.toAddTo(ctx, provider, entry.playlistId)
        // As many copies as were meant: a song meant twice and there once is added once more.
        val missing = WholeList.pair(there.listing, entry.tracks).songs
        val (added, failed, sure) = addInOrder(ctx, provider, entry.playlistId, missing, onProgress, there.listing, there.hidden)
        if (sure) runCatching { forgetHalfMade(ctx, entry) }
        return Created(Playlist(entry.playlistId, entry.name), added, failed)
    }

    /** What [addInOrder] did: how many songs went in, the ones that did not, each with why, and whether that is known ([sure]) of all of them. */
    internal data class Filled(val added: Int, val failed: List<String>, val sure: Boolean)

    /**
     * [tracks] added to [playlistId], which held [before] and [hidden] more, in blocks of 50. A block that fails is tried
     * track by track, so that a song the service refuses is the only one left out; but part of the block may
     * be in, whatever the error (YouTube takes one song at a time, TIDAL twenty; an answer may be lost). So
     * the playlist is read first, and only the songs it lacks are added. Where it cannot be read, or not
     * whole, nobody knows what is there: nothing more is added.
     */
    internal suspend fun addInOrder(ctx: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>, onProgress: (Progress) -> Unit, before: List<Track>, hidden: Int = 0): Filled {
        /** What the playlist holds, as far as is known. */
        val held = ArrayList(before)
        /** How many songs in it the service did not show when it was last read. */
        var unseen = hidden
        var added = 0
        val failed = ArrayList<String>()
        var limited = false
        fun went(songs: List<Track>) { added += songs.size; held += songs }
        /** One request, and what the service took of it when it says so; any other failure is the caller's. */
        suspend fun add(some: List<Track>, after: () -> List<Track>) {
            try {
                provider.addTracks(ctx, playlistId, some); went(some)
            } catch (e: com.xlollx.songport.model.TracksRefused) {
                // The others of the block are in: tried again one by one they would go in twice.
                went(some.filter { it.id !in e.refused && it.id !in e.present })
                some.filter { it.id in e.refused }.mapTo(failed) { "$it (${e.refused[it.id]})" }
            } catch (e: com.xlollx.songport.model.AddsLimited) {
                // The service wants a pause: asking on for every song left only makes it longer.
                went(some.filter { it.id !in e.notAdded && it.id !in e.present })
                (some.filter { it.id in e.notAdded } + after()).mapTo(failed) { "$it (${e.why})" }
                limited = true
            }
        }
        val chunks = tracks.chunked(50)
        for ((i, chunk) in chunks.withIndex()) {
            onProgress(Progress(Progress.Step.ADDING, added, tracks.size))
            val later = { chunks.drop(i + 1).flatten() }
            try {
                add(chunk, later)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Stopped (the page left, the app closed), not refused: it ends here, instead of trying
                // every track left by itself and listing each as failed.
                throw e
            } catch (e: Exception) {
                // A song liked twice is liked once: only a playlist can hold it two times.
                val left = if (MusicProvider.isLibrary(playlistId)) chunk else try {
                    val now = WholeList.toAddTo(ctx, provider, playlistId, held, unseen)
                    unseen = now.hidden
                    WholeList.pair(WholeList.pair(now.listing, held).entries, chunk).songs
                } catch (e2: kotlinx.coroutines.CancellationException) {
                    throw e2
                } catch (e2: Exception) {
                    ctx.log("tools", "${provider.displayName}: ${chunk.size} songs failed (${e.message?.take(160)}) and what went in is not known (${e2.message?.take(160)}): stopped")
                    (chunk + later()).mapTo(failed) { "$it (${e.message})" }
                    return Filled(added, failed, sure = false)
                }
                went(chunk.toMutableList().also { all -> left.forEach { all.remove(it) } })
                for ((n, t) in left.withIndex()) {
                    try { add(listOf(t)) { left.drop(n + 1) + later() } }
                    catch (e2: kotlinx.coroutines.CancellationException) { throw e2 }
                    catch (e2: Exception) { failed += "$t (${e2.message})" }
                    if (limited) break
                }
            }
            if (limited) break
        }
        onProgress(Progress(Progress.Step.ADDING, added, tracks.size))
        return Filled(added, failed, sure = true)
    }

    /** A personal server's library: how many songs it has, and the ones whose file carries no MusicBrainz tag. */
    data class MbidTags(val total: Int, val untagged: List<Track>)

    /** MusicBrainz Picard's own quick start: the program that writes the tags (Trackhop never touches a file). */
    const val PICARD_GUIDE = "https://picard.musicbrainz.org/quick-start/"

    /**
     * The songs of [provider]'s library without a MusicBrainz tag: those a sync can only match by
     * title. Read-only; [onProgress] gets the songs read so far.
     */
    suspend fun untaggedSongs(ctx: Env, provider: MusicProvider, onProgress: (Int) -> Unit = {}): MbidTags {
        val songs = provider.librarySongs(ctx, onProgress)
        return MbidTags(songs.size, songs.filter { it.mbids.isEmpty() })
    }
}
