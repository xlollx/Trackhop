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
                if (provider.leftOut(pl.id) == 0 && !answeredShort(pl.trackCount - provider.unlisted(pl.id), items.size)) PlaylistHistory.record(ctx, provider, pl.id, pl.name, items, now, own = pl.ownedByMe)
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
    data class UnplayableScan(val playlists: Int, val found: List<Unplayables>, val failed: List<Failure>) {
        val count: Int get() = found.sumOf { it.entries.size }
    }

    /**
     * Asks the service which entries of [playlists] it can no longer play. Nothing is changed. A
     * playlist it could not read is reported, not fatal.
     */
    suspend fun scanUnplayable(ctx: Env, provider: MusicProvider, playlists: List<Playlist>, onProgress: (String) -> Unit = {}): UnplayableScan {
        val found = ArrayList<Unplayables>()
        val failed = ArrayList<Failure>()
        for (pl in playlists) {
            onProgress(pl.name)
            try {
                val entries = provider.unplayable(ctx, pl.id)
                if (entries.isNotEmpty()) found += Unplayables(pl, entries)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                failed += Failure(pl.name, e.message ?: e.javaClass.simpleName)
            }
        }
        return UnplayableScan(playlists.size, found, failed)
    }

    /** The playlists the tool looks at: the user's own, and the liked songs where the service has them. */
    suspend fun unplayableTargets(ctx: Env, provider: MusicProvider): List<Playlist> =
        provider.libraryEntries(ctx, asTarget = true).filter { it.id == MusicProvider.LIKED_ID } + provider.playlists(ctx).filter { it.ownedByMe }

    /** What the service would play in place of [entry]: its own relink, else the best match found by searching it; nothing is searched for an entry with no name left. */
    suspend fun proposeReplacement(ctx: Env, provider: MusicProvider, entry: UnplayableEntry, policy: MatchPolicy = MatchPolicy()): Matcher.Scored? {
        Unplayable.relinked(entry, policy)?.let { return it }
        if (!entry.named) return null
        val candidates = runCatching { provider.search(ctx, entry.track) }.getOrDefault(emptyList())
        return Unplayable.proposal(entry, candidates, policy)
    }

    /** [atEnd]: the replacements are at the end of the playlist, not where the dead entries were. */
    data class UnplayableResult(val replaced: Int, val removed: Int, val fix: UnplayableFix?, val atEnd: Boolean = false)

    /**
     * Applies the decisions: each replacement is added, each dead entry removed (where the service
     * lets apps remove; otherwise the replacement is only added), and the replacements are moved to
     * the spots the dead entries had where the service can move tracks. What was done is kept, so
     * [undoUnplayable] can put it back. [remove] false: the old entries stay.
     */
    suspend fun applyUnplayable(
        ctx: Env, provider: MusicProvider, playlist: Playlist,
        replace: List<Pair<UnplayableEntry, Track>>, removeOnly: List<UnplayableEntry>, remove: Boolean = true,
        onProgress: (Progress) -> Unit = {},
    ): UnplayableResult {
        val total = replace.size + removeOnly.size
        if (total == 0) return UnplayableResult(0, 0, null)
        val swaps = ArrayList<UnplayableSwap>()
        var done = 0
        // Adds first, in playlist order, so a failure never leaves the playlist shorter than before.
        for ((entry, replacement) in replace.sortedBy { it.first.index }) {
            onProgress(Progress(Progress.Step.ADDING, done++, total))
            provider.addTracks(ctx, playlist.id, listOf(replacement))
            swaps += UnplayableSwap(entry.track, replacement, entry.index)
            SongSwaps.byTrackhop(ctx, provider.id, playlist.id, entry.track, replacement)
        }
        val dead = (replace.map { it.first } + removeOnly).map { it.track }
        var removed = 0
        if (remove && provider.canRemoveTracks && dead.isNotEmpty()) {
            onProgress(Progress(Progress.Step.REMOVING, done, total))
            provider.removeTracks(ctx, playlist.id, dead)
            removed = removeOnly.size
            removeOnly.forEach { swaps += UnplayableSwap(it.track, null, it.index) }
        }
        var atEnd = false
        var entries = emptyList<Track>()
        if (replace.isNotEmpty() && playlist.id != MusicProvider.LIKED_ID) {
            val placed = inPlace(ctx, provider, playlist.id, playlist.name, replace.map { it.second.id }) { Unplayable.orderAfter(it, replace, if (removed > 0) removeOnly else emptyList()) }
            atEnd = !placed.done
            // The entries they went in as, for the undo: a search result does not name one.
            entries = placed.listing
        }
        val left = entries.toMutableList()
        val kept = swaps.map { swap -> swap.added?.let { a -> left.lastOrNull { it.id == a.id } }?.let { left -= it; swap.copy(added = it) } ?: swap }
        val fix = UnplayableFix(provider.id, playlist.id, playlist.name, System.currentTimeMillis(), kept)
        fixes(ctx)[fixKey(provider.id, playlist.id)] = com.xlollx.songport.net.json.encodeToString(fix)
        ctx.log("unplayable", "${provider.displayName} / ${playlist.name}: ${replace.size} replaced, $removed removed")
        return UnplayableResult(replace.size, removed, fix, atEnd)
    }

    /** [listing]: the playlist as read before the moves, empty when it was not read. */
    private class Placed(val done: Boolean, val listing: List<Track> = emptyList())

    /** Where the new versions are, for the result of the tool: said only when they are at the end. "" otherwise. */
    fun atEndNote(ctx: Env, provider: MusicProvider, atEnd: Boolean): String = when {
        !atEnd -> ""
        provider.canReorder && provider.movesCostQuota -> ctx.text("unplayable_at_end_quota", provider.displayName)
        else -> ctx.text("unplayable_at_end")
    }

    /**
     * Puts the tracks this tool just added ([added], ids) where [order] wants them. Done when they are
     * there; not when they stay at the end: the service cannot move tracks, a move costs its daily
     * quota, its listing does not show them yet, or it refused. Never a failure of the fix itself.
     */
    private suspend fun inPlace(ctx: Env, provider: MusicProvider, playlistId: String, name: String, added: List<String>, order: (List<Track>) -> List<Track>): Placed {
        if (!provider.canReorder) return Placed(false)
        var current = emptyList<Track>()
        return try {
            current = provider.tracks(ctx, playlistId)
            val there = current.mapTo(HashSet()) { it.id }
            // Where the whole list is written, one that lacks a track just added would take it out again.
            if (!there.containsAll(added)) {
                ctx.log("unplayable", "$name: order left as it is, the listing does not show every track just added yet")
                return Placed(false, current)
            }
            val ordered = order(current)
            val done = when {
                ordered.indices.all { ordered[it] === current[it] } -> true
                provider.movesCostQuota -> false
                else -> {
                    // Inside OrderedAdds: these few moves are what the person asked for (TIDAL moves only then).
                    kotlinx.coroutines.withContext(MusicProvider.OrderedAdds) { provider.reorderTracks(ctx, playlistId, current, ordered) }
                    true
                }
            }
            Placed(done, current)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ctx.log("unplayable", "$name: order not restored: ${e.message}")
            Placed(false, current)
        }
    }

    /** The last fix made in this playlist, if it is still there to undo. */
    fun lastUnplayableFix(ctx: Env, provider: MusicProvider, playlistId: String): UnplayableFix? =
        fixes(ctx)[fixKey(provider.id, playlistId)]?.let { runCatching { com.xlollx.songport.net.json.decodeFromString<UnplayableFix>(it) }.getOrNull() }

    /** [back]: how many entries came back; [atEnd]: they are at the end of the playlist, not where they were. */
    data class UnplayableUndone(val back: Int, val atEnd: Boolean = false)

    /** Puts the dead entries back, where they were if the service can move tracks, and takes the replacements out again. */
    suspend fun undoUnplayable(ctx: Env, provider: MusicProvider, fix: UnplayableFix): UnplayableUndone {
        val back = fix.swaps.sortedBy { it.index }.map { it.removed }
        val added = fix.swaps.mapNotNull { it.added }
        val library = MusicProvider.isLibrary(fix.playlistId)
        if (provider.canRemoveTracks) {
            // Some services remove by the entry's id (TIDAL, YouTube), which a fix may lack: read first, so a
            // playlist that cannot be read is left as it is.
            val out = if (added.isEmpty() || library) added else entriesOf(provider.tracks(ctx, fix.playlistId), added)
            if (back.isNotEmpty()) provider.addTracks(ctx, fix.playlistId, back)
            if (out.isNotEmpty()) provider.removeTracks(ctx, fix.playlistId, out)
        }
        fix.swaps.forEach { s -> s.added?.let { SongSwaps.byTrackhop(ctx, provider.id, fix.playlistId, it, s.removed) } }
        fixes(ctx)[fixKey(provider.id, fix.playlistId)] = ""
        ctx.log("unplayable", "${provider.displayName} / ${fix.playlistName}: undone, ${back.size} entries back")
        if (!provider.canRemoveTracks || library || back.isEmpty()) return UnplayableUndone(back.size)
        // A fix of an older version does not say where the entries were.
        val placed = fix.swaps.all { it.index >= 0 } && inPlace(ctx, provider, fix.playlistId, fix.playlistName, back.map { it.id }) { now -> Unplayable.place(now, fix.swaps.map { it.index to it.removed.id }) }.done
        return UnplayableUndone(back.size, atEnd = !placed)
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

    private fun fixes(ctx: Env) = ctx.keyValues("unplayable_fixes")
    private fun fixKey(providerId: String, playlistId: String) = "$providerId|$playlistId"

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
        val (added, failed) = addInOrder(ctx, provider, pl.id, tracks, onProgress, emptyList())
        if (meant != null) runCatching { Unfinished.halfMade.change(ctx) { it - meant } }
        return Created(pl, added, failed)
    }

    /** The playlists a tool made and did not fill to the end, the latest first: each waits for [continueHalfMade] or [forgetHalfMade]. */
    fun halfMade(ctx: Env): List<Unfinished.HalfMade> = Unfinished.halfMade.read(ctx).sortedByDescending { it.at }

    /** The person does not want [entry] finished: it is no longer offered; the playlist stays as it is. */
    fun forgetHalfMade(ctx: Env, entry: Unfinished.HalfMade) = Unfinished.halfMade.change(ctx) { all -> all.filterNot { it.provider == entry.provider && it.playlistId == entry.playlistId } }

    /**
     * Adds to the playlist of [entry] the tracks it was meant to hold and does not list yet, in their
     * order; one it has is not added again, so continuing twice, or after the first try had in fact
     * finished, adds nothing. Stopped again, it stays on offer.
     */
    suspend fun continueHalfMade(ctx: Env, entry: Unfinished.HalfMade, onProgress: (Progress) -> Unit = {}): Created {
        val provider = Providers.byId(entry.provider) ?: throw ProviderException(ctx.text("error_not_connected", entry.provider))
        val listed = provider.tracks(ctx, entry.playlistId)
        val there = HashMap<String, Int>()
        for (t in listed) there.merge(t.id, 1, Int::plus)
        // As many copies as were meant: a song meant twice and there once is added once more.
        val missing = entry.tracks.filter { t -> (there[t.id] ?: 0).let { n -> if (n > 0) { there[t.id] = n - 1; false } else true } }
        val (added, failed) = addInOrder(ctx, provider, entry.playlistId, missing, onProgress, listed)
        runCatching { forgetHalfMade(ctx, entry) }
        return Created(Playlist(entry.playlistId, entry.name), added, failed)
    }

    /**
     * [tracks] added to [playlistId], which held [before], in blocks of 50; a block refused whole is tried
     * track by track. Returns how many went in, and the ones refused. A block whose answer was lost may have
     * gone in all the same: the playlist is read first, and only the songs it lacks are tried again; where it
     * cannot be read nothing more is added, for nobody knows what is there.
     */
    internal suspend fun addInOrder(ctx: Env, provider: MusicProvider, playlistId: String, tracks: List<Track>, onProgress: (Progress) -> Unit, before: List<Track>): Pair<Int, List<String>> {
        /** How many copies of each song the playlist holds as far as is known. */
        val holds = HashMap<String, Int>()
        before.forEach { holds.merge(it.id, 1, Int::plus) }
        var added = 0
        val failed = ArrayList<String>()
        var limited = false
        fun went(songs: List<Track>) { added += songs.size; songs.forEach { holds.merge(it.id, 1, Int::plus) } }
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
                val left = chunk.toMutableList()
                // Refused for what was asked (4xx), it is not there; one song at a time is tried once, and a like twice is one like.
                val refused = e is ProviderException && e.code in 400..499
                if (chunk.size > 1 && !refused && !MusicProvider.isLibrary(playlistId)) {
                    val now = try {
                        kotlinx.coroutines.delay(shrinkRereadMs)
                        kotlinx.coroutines.withContext(MusicProvider.FreshRead) { provider.tracks(ctx, playlistId) }.groupingBy { it.id }.eachCount()
                    } catch (e2: kotlinx.coroutines.CancellationException) {
                        throw e2
                    } catch (e2: Exception) {
                        (chunk + later()).mapTo(failed) { "$it (${e.message})" }
                        break
                    }
                    val landed = chunk.filter { t -> ((now[t.id] ?: 0) > (holds[t.id] ?: 0)).also { if (it) went(listOf(t)) } }
                    landed.forEach { left.remove(it) }
                }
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
        return added to failed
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
