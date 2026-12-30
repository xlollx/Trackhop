package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.net.NetError
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistNotices.Kind
import com.xlollx.songport.sync.PlaylistNotices.Pair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * "It plays again": the songs that did not play and that the person KEPT in a playlist or took out of it
 * ("Unplayable tracks", the playlists' news) are remembered, and looked for again now and then. When the
 * service plays one again, the person is asked ([PlaylistNotices.Kind.AGAIN]): put it back, or put it in place
 * of the one that does not play. Nothing is ever changed without that yes ([yes]); a no is for good, until
 * "Ask me again" ([askAgain]).
 *
 * It must cost little: each song once a week at most, at most [MAX_LOOK] songs of a service in one look (those not
 * looked at for longest first), asked by their ids together where the service can, and searched only when their own
 * id does not play. A service that says "too many requests" is left alone until the next week. At most [MAX]
 * songs, [KEEP_DAYS] days each.
 *
 * Silence is never a yes: only what the service says plainly it plays counts. No name goes to the log: ids only.
 */
object PlaysAgain {
    const val FILE = "plays-again.json"
    private const val DAY = 24 * 3_600_000L
    /** A weekly job that starts a little early still finds its songs due. */
    const val EVERY_MS = 7 * DAY - 6 * 3_600_000L
    const val MAX = 500
    const val KEEP_DAYS = 365
    const val MAX_LOOK = 50
    /** Where a search comes out of a small daily allowance (YouTube, a hundred a day). */
    const val MAX_SEARCHES_QUOTA = 10
    /** Candidates of one search asked about. */
    private const val MOST_ASKED = 3
    /** How long an answer is waited for when a choice is made: nobody is kept waiting for it. */
    private const val FIRST_WORD_MS = 8_000L
    internal var pauseMs = 1_500L

    /** [Pair.why] of this kind's songs: taken out by the person; kept, with another version that plays; kept, and it plays again by itself. */
    const val REMOVED = "removed"
    const val KEPT = "kept"
    const val PLAYS = "plays"

    /** [NO]: never asked again. [DONE]: put back; kept a while for its undo. */
    enum class State { WAITING, ASKED, NO, DONE }

    /**
     * One song of [playlistId] ([name]) with the person's choice about it: [removed], or kept there. [index]: the place it
     * had (-1: not known). [account]: whose it was, for the liked songs. [known]: versions that are no news, for they were
     * offered and declined, or the service said it played them while the playlist did not. [found]: what plays now.
     * [fixAt]: the fix that put it back.
     */
    @Serializable
    data class Song(
        val provider: String, val playlistId: String, val name: String, val track: Track, val removed: Boolean, val at: Long,
        val index: Int = -1, val looked: Long = at, val searched: Long = 0, val account: String = "", val known: List<String> = emptyList(),
        val found: Track? = null, val state: State = State.WAITING, val fixAt: Long = 0,
    ) {
        fun of(provider: String, playlistId: String, id: String) = this.provider == provider && this.playlistId == playlistId && track.id == id
        internal val pair: Pair? get() = found?.let { Pair(track, it, index, if (removed) REMOVED else KEPT) }
    }

    @Serializable
    private data class Kept(val at: Long = 0, val songs: List<Song> = emptyList())

    /** Songs are remembered now: the platform sees to it that the weekly look is there. */
    @Volatile var onKept: ((Env) -> Unit)? = null

    fun on(env: Env): Boolean = env.store.data.settings.playsAgain

    // ------------------------------------------------------------------ what is remembered

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    private fun file(env: Env) = File(env.dataDir, FILE)
    private fun load(env: Env): Kept = runCatching { file(env).takeIf { it.isFile }?.let { json.decodeFromString(Kept.serializer(), it.readText()) } }.getOrNull() ?: Kept()

    /** Reads a file: not on the main thread. */
    fun songs(env: Env): List<Song> = synchronized(lock(env)) { load(env).songs }

    private fun change(env: Env, now: Long = System.currentTimeMillis(), at: Long? = null, f: (List<Song>) -> List<Song>) = synchronized(lock(env)) {
        val was = load(env)
        val next = Kept(at ?: was.at, f(was.songs).filter { now - it.at < KEEP_DAYS * DAY }.sortedByDescending { it.at }.take(MAX))
        if (next == was) return@synchronized
        runCatching { if (next.songs.isEmpty()) file(env).delete() else AtomicFiles.write(file(env), json.encodeToString(Kept.serializer(), next)) }
            .onFailure { env.log("unplayable", "songs to look for again could not be saved: ${it.javaClass.simpleName}") }
    }

    private fun edit(env: Env, provider: String, playlistId: String, ids: Collection<String>, f: (Song) -> Song?) =
        change(env) { all -> all.mapNotNull { if (it.provider == provider && it.playlistId == playlistId && it.track.id in ids) f(it) else it } }

    /** The person's choice about [track]: it takes the place of what was remembered of it there. A song with no name can only be asked about by its id. */
    internal fun remember(env: Env, provider: String, playlistId: String, name: String, tracks: List<kotlin.Pair<Track, Int>>, removed: Boolean, known: Map<String, List<String>> = emptyMap(), now: Long = System.currentTimeMillis()) {
        if (tracks.isEmpty()) return
        val account = runCatching { Providers.byId(provider)?.accountName(env) }.getOrNull().orEmpty()
        val new = tracks.distinctBy { it.first.id }.filter { it.first.id.isNotEmpty() && it.first.kind.isEmpty() }
            .map { (t, i) -> Song(provider, playlistId, name, PlaylistNotices.slim(t), removed, now, i, account = account, known = known[t.id].orEmpty().distinct()) }
        val ids = new.mapTo(HashSet()) { it.track.id }
        change(env, now) { all ->
            val (here, others) = all.partition { it.provider == provider && it.playlistId == playlistId }
            // After every choice made there before, whatever the clock says: [places] goes by that order.
            val at = maxOf(now, (here.maxOfOrNull { it.at } ?: 0) + 1)
            new.map { it.copy(at = at) } + here.filterNot { it.track.id in ids } + others
        }
        ids.forEach { PlaylistNotices.drop(env, Kind.AGAIN, provider, playlistId, it) }
        env.log("unplayable", "$provider: ${if (removed) "taken out" else "kept"}, to be looked for again: ${ids.take(10).joinToString(", ")}")
        runCatching { onKept?.invoke(env) }
    }

    /** Nothing more to look for: the song was replaced, put back by hand or by an undo, or is asked about like any other. */
    internal fun forget(env: Env, provider: String, playlistId: String, ids: Collection<String>) {
        if (songs(env).none { it.provider == provider && it.playlistId == playlistId && it.track.id in ids }) return
        edit(env, provider, playlistId, ids) { null }
        ids.forEach { PlaylistNotices.drop(env, Kind.AGAIN, provider, playlistId, it) }
    }

    /**
     * What the service says by its id of the songs just taken out of [playlistId]. One it says it plays, while the
     * playlist said it did not: its word on that id proves nothing until it has said no once.
     */
    internal suspend fun firstWord(env: Env, p: MusicProvider, playlistId: String, ids: Collection<String>) = withContext(NonCancellable) {
        val words = withTimeoutOrNull(FIRST_WORD_MS) { runCatching { said(env, p, ids.take(MAX_LOOK), pause = 0) }.getOrNull() }.orEmpty()
        val odd = words.filterValues { it == Offer.PLAYABLE }.keys
        if (odd.isNotEmpty()) edit(env, p.id, playlistId, odd) { it.copy(known = (it.known + it.track.id).distinct()) }
    }

    // ------------------------------------------------------------------ the look

    /** Whether there is a song to look for, now or later. No file is read. */
    fun needed(env: Env): Boolean = on(env) && file(env).length() > 0

    private fun Song.isDue(now: Long) = (state == State.WAITING || state == State.ASKED) && now - looked >= EVERY_MS

    /** Whether it is time for a look: a week since the last one, and a song not looked at for a week. */
    fun due(env: Env, now: Long = System.currentTimeMillis()): Boolean = needed(env) && synchronized(lock(env)) { load(env) }.let { k -> now - k.at >= EVERY_MS && k.songs.any { it.isDue(now) } }

    /** [looked]: how many songs; [found]: how many of them play again; [failed]: why the others could not be asked about. */
    data class Look(val looked: Int, val found: Int, val failed: List<Exception>) {
        val nothingRead: Boolean get() = looked == 0 && failed.isNotEmpty()
    }

    private val looks = ConcurrentHashMap<String, Mutex>()

    /** Looks for the songs that are due. Without the general weekly look too: the person made a choice about these. */
    suspend fun look(env: Env, now: Long = System.currentTimeMillis()): Look = looks.computeIfAbsent(env.dataDir.path) { Mutex() }.withLock {
        if (!needed(env)) return@withLock Look(0, 0, emptyList())
        val due = songs(env).filter { it.isDue(now) }.groupBy { it.provider }
        var looked = 0
        var found = 0
        val failed = ArrayList<Exception>()
        for ((id, songs) in due) {
            val p = (Providers.testDoubles + Providers.connectors()).firstOrNull { it.id == id }?.takeIf { it.isConnected(env) } ?: continue
            try {
                Looking(env, p, now).run(songs).let { looked += it.first; found += it.second }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failed += e
                env.log("unplayable", "${p.displayName}: songs to look for again left for the next look: ${if (slowDown(e)) "it asks to slow down" else e.javaClass.simpleName + " " + ((e as? ProviderException)?.code ?: "")}")
            }
        }
        val r = Look(looked, found, failed)
        if (due.isEmpty()) return@withLock r
        if (!r.nothingRead) change(env, now, at = now) { it }
        env.log("unplayable", "songs to look for again: $looked looked at in ${due.size} services, $found play again")
        r
    }

    /** "Too many requests": the service is left alone until the next look. */
    private fun slowDown(e: Exception) = e is ProviderException && (e.code == 429 || e.cause is NoRetry || TOO_MANY in e.message.orEmpty())
    /** Where a connector has it in words only. */
    private val TOO_MANY = Regex("""(?i)\b429\b|too many requests|quota limit exceeded""")
    /** One song or one playlist that cannot be read leaves the others; a limit or no network ends the look at that service. */
    private fun ends(e: Exception) = slowDown(e) || NetError.isNetwork(e)

    /** What [p] says of [ids] by their ids. One it has no word for is not among them. */
    private suspend fun said(env: Env, p: MusicProvider, ids: List<String>, pause: Long = pauseMs): Map<String, Offer> {
        if (ids.isEmpty()) return emptyMap()
        p.offers(env, ids)?.let { return it }
        val out = HashMap<String, Offer>()
        for ((i, id) in ids.withIndex()) {
            if (i > 0) delay(pause)
            try {
                val o = p.offer(env, id) ?: p.track(env, id)?.available?.let { if (it) Offer.PLAYABLE else Offer.UNAVAILABLE }
                if (o != null) out[id] = o
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (ends(e)) throw e }
        }
        return out
    }

    private class Looking(val env: Env, val p: MusicProvider, val now: Long) {
        private var asked = false
        private suspend fun pause() { if (asked) delay(pauseMs); asked = true }

        /** How many songs were looked at, and how many of them play again. */
        suspend fun run(all: List<Song>): kotlin.Pair<Int, Int> {
            val lists = p.playlists(env)
            fun there(s: Song) = when {
                // The liked songs of another account are not these.
                MusicProvider.isLibrary(s.playlistId) -> s.playlistId == MusicProvider.LIKED_ID && p.accountName(env).orEmpty().let { it.isEmpty() || s.account.isEmpty() || it == s.account }
                else -> lists.any { it.id == s.playlistId && it.ownedByMe }
            }
            // A playlist that is not there now: its songs wait, and cost nothing.
            val (mine, away) = all.partition(::there)
            if (away.isNotEmpty()) looked(away)
            val songs = mine.sortedBy { it.looked }.take(MAX_LOOK)
            if (songs.isEmpty()) return 0 to 0
            pause()
            val words = said(env, p, songs.map { it.found?.id ?: it.track.id }.distinct())
            val searching = songs.sortedBy { it.searched }.take(if (p.movesCostQuota) MAX_SEARCHES_QUOTA else MAX_LOOK).toSet()
            var found = 0
            for ((playlistId, of) in songs.groupBy { it.playlistId }) {
                val plays = ArrayList<Song>()
                for (s in of) {
                    try { one(s, words, s in searching)?.let { plays += it } } catch (e: CancellationException) { throw e } catch (e: Exception) { if (ends(e)) throw e }
                }
                val (asked, new) = plays.partition { it.state == State.ASKED }
                // Still so, and no news.
                asked.forEach(::note)
                if (new.isNotEmpty()) try { found += seen(playlistId, new, lists) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (ends(e)) throw e }
                looked(of)
            }
            return songs.size to found
        }

        private fun looked(songs: List<Song>) = songs.groupBy { it.playlistId }.forEach { (pl, l) -> edit(env, p.id, pl, l.map { it.track.id }) { it.copy(looked = now) } }

        private fun note(s: Song) = PlaylistNotices.put(env, Kind.AGAIN, s.provider, s.playlistId, s.name, pairs = listOfNotNull(s.pair), now = now)

        /** [s] with the version of it that plays now ([Song.found]); null when none surely does. */
        private suspend fun one(s: Song, words: Map<String, Offer>, search: Boolean): Song? {
            val id = s.track.id
            if (s.state == State.ASKED) {
                if (words[s.found!!.id] != Offer.UNAVAILABLE) return s
                // Gone again before an answer: nothing to ask, and looked for as before.
                edit(env, s.provider, s.playlistId, listOf(id)) { it.copy(state = State.WAITING, found = null) }
                PlaylistNotices.drop(env, Kind.AGAIN, s.provider, s.playlistId, id)
                return null
            }
            if (words[id] == Offer.PLAYABLE && id !in s.known) return s.copy(found = s.track)
            // It said no: from now on its yes is news.
            if (words[id] == Offer.UNAVAILABLE && id in s.known) edit(env, s.provider, s.playlistId, listOf(id)) { it.copy(known = it.known - id) }
            if (!search || s.track.title.isBlank()) return null
            pause()
            edit(env, s.provider, s.playlistId, listOf(id)) { it.copy(searched = now) }
            val hits = p.searchFor(env, s.track, s.playlistId)
            // A service without a lookup by id: its own search shows the very song, and says it plays.
            if (id !in words && id !in s.known) hits.firstOrNull { it.id == id && it.available == true }?.let { return s.copy(found = s.track) }
            val spent = PutIn.spent(env, p.id, id) + s.known
            val policy = MatchPolicy()
            val others = Unplayable.ranked(s.track, hits.filter { it.id !in spent }, policy)
                .filter { Unplayable.confident(it, policy) && SongSwaps.sameRecording(s.track, it.track) }.take(MOST_ASKED).map { it.track }
            if (others.isEmpty()) return null
            val said = said(env, p, others.map { it.id })
            return others.firstOrNull { t -> said[t.id]?.let { it == Offer.PLAYABLE } ?: (t.available == true) }?.let { s.copy(found = PlaylistNotices.slim(it)) }
        }

        /** The songs of a playlist that seem to play again, against the playlist as it is now: what is left to ask is asked. */
        private suspend fun seen(playlistId: String, songs: List<Song>, lists: List<Playlist>): Int {
            pause()
            val read = WholeListing.read(env, p, playlistId, PlaylistHistory.head(env, p.id, playlistId)?.newest?.count ?: 0) { lists }
            if (read.gone) return 0
            val kept = songs.filter { !it.removed }
            val dead = when {
                kept.isEmpty() -> emptySet()
                p.listsUnplayable(playlistId) -> read.tracks.filter { it.available == false }.flatMapTo(HashSet()) { listOfNotNull(it.id, it.itemId) }
                else -> { pause(); p.unplayable(env, playlistId).mapTo(HashSet()) { it.track.id } }
            }
            var n = 0
            for (s in songs) {
                val id = s.track.id
                val found = s.found!!
                val entry = read.tracks.firstOrNull { holds(it, s) }
                val other = read.tracks.firstOrNull { it.id == found.id || it !== entry && it.available != false && sureSame(s.track, it) }
                when {
                    s.removed -> if (entry != null || other != null) forget(env, p.id, playlistId, listOf(id)) else { ask(s); n++ }
                    // Taken out by hand since: that is the person's own answer.
                    entry == null -> if (read.whole) forget(env, p.id, playlistId, listOf(id))
                    id !in dead -> if (found.id == id || entry.available == true) { playsAgain(env, p.id, playlistId, s.name, listOf(s), now); n++ }
                    // The service plays it and the playlist does not: that word proves nothing.
                    found.id == id -> edit(env, p.id, playlistId, listOf(id)) { it.copy(known = it.known + id) }
                    other != null -> edit(env, p.id, playlistId, listOf(id)) { it.copy(known = it.known + other.id) }
                    else -> { ask(s); n++ }
                }
            }
            return n
        }

        private fun ask(s: Song) {
            edit(env, s.provider, s.playlistId, listOf(s.track.id)) { it.copy(state = State.ASKED, found = s.found) }
            // Asked once about another version: that one is no more.
            PlaylistNotices.drop(env, Kind.AGAIN, s.provider, s.playlistId, s.track.id)
            note(s)
            env.log("unplayable", "${p.displayName}: ${s.track.id} plays again as ${s.found?.id}: the person is asked")
        }
    }

    /** An entry of the playlist: by its song, or by its own id (Apple gives a song that plays again its catalogue id). */
    private fun holds(t: Track, s: Song) = t.id == s.track.id || t.itemId != null && t.itemId == s.track.id
    internal fun sureSame(a: Track, b: Track) = a.isrcNorm != null && a.isrcNorm == b.isrcNorm && Matcher.idTrusted(a, b) ||
        SongSwaps.sameSong(a, b) && SongSwaps.sameRecording(a, b) && a.durationMs > 0 && b.durationMs > 0

    /** Songs the person kept that play again where they are: one line of information, and nothing to look for any more. */
    private fun playsAgain(env: Env, provider: String, playlistId: String, name: String, songs: List<Song>, now: Long) {
        songs.forEach { s ->
            forget(env, provider, playlistId, listOf(s.track.id))
            // Should it stop playing once more, that is news.
            SongSwaps.askAgain(env, provider, playlistId, s.track.id)
        }
        PlaylistNotices.put(env, Kind.AGAIN, provider, playlistId, name, pairs = songs.map { Pair(it.track, it.track, it.index, PLAYS) }, now = now)
        env.log("unplayable", "$provider: kept, and playing again: ${songs.take(10).joinToString(", ") { it.track.id }}")
    }

    /** A playlist read for another reason, by a service whose listing says what plays: the kept songs it now plays are seen without a request. */
    internal fun listed(env: Env, provider: String, playlistId: String, name: String, tracks: List<Track>, now: Long) {
        if (!needed(env)) return
        val kept = songs(env).filter { it.provider == provider && it.playlistId == playlistId && !it.removed && it.state != State.DONE }.ifEmpty { return }
        val back = kept.filter { s -> tracks.filter { holds(it, s) }.let { l -> l.isNotEmpty() && l.all { it.available == true } } }
        if (back.isNotEmpty()) playsAgain(env, provider, playlistId, name, back, now)
    }

    // ------------------------------------------------------------------ the answers

    /** "No": never asked again about these songs of the playlist, until [askAgain]. The information among them has been read. */
    fun no(env: Env, provider: String, playlistId: String, ids: Collection<String>) {
        edit(env, provider, playlistId, ids) { if (it.state == State.ASKED) it.copy(state = State.NO) else it }
        ids.forEach { PlaylistNotices.drop(env, Kind.AGAIN, provider, playlistId, it) }
    }

    /** The songs the person said no to. */
    fun refused(env: Env): List<Song> = songs(env).filter { it.state == State.NO }

    /** "Ask me again": the questions answered with a no are back in the news, told to nobody: the person is looking at them. */
    fun askAgain(env: Env) = refused(env).groupBy { it.provider to it.playlistId }.forEach { (of, l) -> back(env, of.first, of.second, l) }

    private fun back(env: Env, provider: String, playlistId: String, songs: List<Song>) {
        val asked = songs.filter { it.found != null }.ifEmpty { return }
        edit(env, provider, playlistId, asked.map { it.track.id }) { it.copy(state = State.ASKED, fixAt = 0) }
        PlaylistNotices.restore(env, Kind.AGAIN, provider, playlistId, asked[0].name, emptyList(), pairs = asked.mapNotNull { it.pair })
    }

    /** [fix] was undone: what it had put back is out again, and the question is open as it was. */
    internal fun undone(env: Env, fix: UnplayableFix) =
        back(env, fix.provider, fix.playlistId, songs(env).filter { it.provider == fix.provider && it.playlistId == fix.playlistId && it.state == State.DONE && it.fixAt == fix.at })

    enum class Outcome {
        /** In the playlist now. */
        DONE,
        /** Nothing to do any more: it is there already, or the one that did not play is gone. */
        NOTHING,
        /** The service does not play it any more: looked for as before. */
        NOT_NOW,
    }

    /** What came of each song of a yes. [atEnd], [fix], [why] as in [LibraryTools.UnplayableResult]; [still]: in, and listed as not playing either; [toDo]: not done, for [why]. */
    data class Result(val songs: Map<String, Outcome>, val titles: List<String>, val atEnd: String = "", val fix: UnplayableFix? = null, val still: Int = 0, val toDo: Int = 0, val why: Exception? = null) {
        /** In words; [said]: the app says an answer of the service in its own way. */
        fun words(env: Env, service: String, said: (Exception) -> String = { it.message.orEmpty() }): String {
            val done = songs.values.count { it == Outcome.DONE }
            return listOf(
                when {
                    done == 0 -> ""
                    done > 1 -> env.text("again_done", done)
                    atEnd.isNotEmpty() -> env.text("notices_back_end", titles.first())
                    else -> env.text("notices_back_done", titles.first())
                },
                if (done > 1) atEnd else "",
                if (still > 0) env.text("unplayable_still", service, still) else "",
                if (songs.values.any { it == Outcome.NOT_NOW }) env.text("again_not_now", service) else "",
                if (toDo > 0) env.text("unplayable_to_do", toDo, why?.let(said).orEmpty()) else "",
                if (done == 0 && toDo == 0 && songs.values.none { it == Outcome.NOT_NOW }) env.text("notices_back_nothing") else "",
            ).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        }
    }

    /**
     * "Yes" for the songs [ids] of a playlist, as they were asked about. The playlist and the songs are read again first:
     * nothing goes in twice, nor where it cannot be written. A song taken out goes back to the place it had, one kept gives
     * its place to the version that plays; where the service cannot move songs, at the end. [LibraryTools.undoUnplayable] undoes it.
     */
    suspend fun yes(env: Env, provider: MusicProvider, playlistId: String, ids: Collection<String>): Result =
        LibraryTools.writing(env, provider, playlistId, {}) { answer(env, provider, playlistId, songs(env).filter { it.provider == provider.id && it.playlistId == playlistId && it.track.id in ids && it.state == State.ASKED }) }

    private suspend fun answer(env: Env, p: MusicProvider, playlistId: String, songs: List<Song>): Result {
        val out = LinkedHashMap<String, Outcome>()
        if (songs.isEmpty()) return Result(out, emptyList())
        val library = MusicProvider.isLibrary(playlistId)
        val newest = PlaylistHistory.head(env, p.id, playlistId)?.newest?.count
        val read = WholeListing.read(env, p, playlistId, newest ?: 0, certain = true)
        val account = p.accountName(env).orEmpty()
        if (read.gone || !p.canWrite || (!library && read.entry?.ownedByMe != true) || library && songs.any { it.account.isNotEmpty() && account.isNotEmpty() && it.account != account }) throw ProviderException(env.text("time_machine_cannot"))
        // Not read whole: a song it did not list would go in a second time.
        if (read.unsure && newest != 0) throw ProviderException(env.text("time_machine_unsure", p.label(env)))
        if (read.shortOf > 0) throw ProviderException(env.text("time_machine_short", p.label(env), read.tracks.size, read.shortOf))
        val words = said(env, p, songs.map { it.found!!.id }.distinct(), pause = 0)
        val dead = if (songs.all { it.removed } || p.listsUnplayable(playlistId)) null else p.unplayable(env, playlistId).mapTo(HashSet()) { it.track.id }

        val replace = ArrayList<kotlin.Pair<UnplayableEntry, Track>>()
        val back = ArrayList<kotlin.Pair<UnplayableEntry, Track>>()
        val places = places(songs(env).filter { it.provider == p.id && it.playlistId == playlistId }, songs.mapTo(HashSet()) { it.track.id })
        for (s in songs) {
            val new = s.found!!
            val at = read.tracks.indexOfFirst { holds(it, s) }
            val entry = read.tracks.getOrNull(at)
            // Another version of it that plays is there: put in by hand, or by a sync.
            val there = read.tracks.any { it.id == new.id && it !== entry || it !== entry && it.available != false && sureSame(s.track, it) }
            val plays = entry != null && (entry.available == true || dead != null && s.track.id !in dead)
            when {
                words[new.id] == Offer.UNAVAILABLE -> out[s.track.id] = Outcome.NOT_NOW
                there || plays || s.removed && entry != null || !s.removed && entry == null -> out[s.track.id] = Outcome.NOTHING
                s.removed -> back += UnplayableEntry(s.track, places.getValue(s.track.id)) to p.rehydrate(new)
                else -> replace += UnplayableEntry(entry!!, at) to p.rehydrate(new)
            }
        }
        out.filterValues { it == Outcome.NOTHING }.keys.let { if (it.isNotEmpty()) forget(env, p.id, playlistId, it) }
        out.filterValues { it == Outcome.NOT_NOW }.keys.forEach { id ->
            edit(env, p.id, playlistId, listOf(id)) { it.copy(state = State.WAITING, found = null) }
            PlaylistNotices.drop(env, Kind.AGAIN, p.id, playlistId, id)
        }
        if (replace.isEmpty() && back.isEmpty()) return Result(out, emptyList())
        // What it was is on the disk before a song goes.
        PlaylistHistory.settle()
        // Where songs are taken out by their id every copy would go: then the one that does not play stays.
        val single = p.removesSingleEntry || replace.all { (e, _) -> read.tracks.count { it.id == e.track.id } == 1 }
        val playlist = read.entry ?: Playlist(playlistId, songs[0].name)
        val r = LibraryTools.applyHeld(env, p, playlist, replace, emptyList(), remove = single, putIn = true, back = back)
        val left = (r.left + r.refused).mapTo(HashSet()) { it.track.id }
        val done = songs.filter { s -> s.track.id !in out && s.track.id !in left }
        done.forEach { out[it.track.id] = Outcome.DONE }
        val ids = done.map { it.track.id }
        TimeMachine.forgetRemovals(env, p.id, playlistId, done.mapTo(HashSet()) { it.found!!.id } + r.fix?.swaps.orEmpty().mapNotNull { it.added?.id })
        // Kept for the undo, also the ones that made room, which are no longer remembered.
        change(env) { all -> done.map { it.copy(state = State.DONE, fixAt = r.fix?.at ?: 0) } + all.filterNot { it.provider == p.id && it.playlistId == playlistId && it.track.id in ids } }
        ids.forEach { PlaylistNotices.drop(env, Kind.AGAIN, p.id, playlistId, it) }
        env.log("unplayable", "${p.displayName}: put back as they play again: ${done.take(10).joinToString(", ") { it.found!!.id }}")
        return Result(out, done.map { it.track.title }, LibraryTools.atEndNote(env, p, r.atEnd), r.fix, r.unplayable.size, left.size + r.stays.size, r.why)
    }

    /**
     * The places in a playlist, once those of [now] are back in it, of the songs of [all] taken out of it. The place a song
     * had counts neither the ones taken out before it nor what has moved since: first where each was before any of them
     * went, then without the ones still out.
     */
    internal fun places(all: List<Song>, now: Set<String>): Map<String, Int> {
        val rounds = all.filter { it.removed && it.index >= 0 }.groupBy { it.at }.toSortedMap().values.toList()
        val first = HashMap<String, Int>()
        for ((n, round) in rounds.withIndex()) for (s in round) {
            var at = s.index
            for (before in rounds.subList(0, n).asReversed()) for (o in before.sortedBy { it.index }) if (o.index <= at) at++
            first[s.track.id] = at
        }
        val out = all.filter { it.removed && it.state != State.DONE && it.track.id !in now }.mapNotNull { first[it.track.id] }
        return all.associate { s -> s.track.id to (first[s.track.id]?.let { at -> at - out.count { it < at } } ?: Int.MAX_VALUE) }
    }

    /**
     * Whether a song a sync is about to add to the playlist is one the person took out of it as it did not play, by its id
     * or as the same recording: it goes back by their yes alone. Null when there is none. With the look turned off
     * nobody would ask about another version: then the very song only.
     */
    internal fun takenOut(env: Env, provider: String, playlistId: String): ((Track) -> Boolean)? {
        if (playlistId.isEmpty() || file(env).length() == 0L) return null
        val out = songs(env).filter { it.provider == provider && it.playlistId == playlistId && it.removed && it.state != State.DONE }.ifEmpty { return null }
        val ids = out.mapTo(HashSet()) { it.track.id }
        val same = on(env)
        return { t -> t.id in ids || same && out.any { sureSame(it.track, t) } }
    }

    // ------------------------------------------------------------------ the words

    /** Whether [p] is a question, and not a line of information. */
    fun asks(p: Pair): Boolean = p.why != PLAYS

    private fun song(env: Env, t: Track): String = if (t.artistLine.isBlank()) t.title else env.text("again_song", t.title, t.artistLine)

    /** Which version plays now, where it is not the one that was there; "" otherwise. */
    fun version(env: Env, p: Pair): String = if (p.now.id == p.was.id) "" else env.text("again_version", listOf(p.now.title, p.now.artistLine, p.now.album).filter { it.isNotBlank() }.joinToString(" · "))

    /** One song: what plays again, and what is asked. */
    fun words(env: Env, e: PlaylistNotices.Entry, p: Pair): String {
        val service = Providers.byId(e.provider)?.label(env) ?: e.provider
        return env.text(when (p.why) { PLAYS -> "again_plays"; REMOVED -> "again_put_back"; else -> "again_replace" }, song(env, p.was), service, e.name)
    }

    /** Several songs of one playlist in one question, the rest in a line each kind: the notice's text. */
    fun words(env: Env, e: PlaylistNotices.Entry, pairs: List<Pair>): List<String> {
        val service = Providers.byId(e.provider)?.label(env) ?: e.provider
        fun names(l: List<Pair>) = l.take(MAX_NAMES).joinToString(", ") { song(env, it.was) } + if (l.size > MAX_NAMES) " " + env.text("notices_more", l.size - MAX_NAMES) else ""
        val (asked, plays) = pairs.partition(::asks)
        return listOfNotNull(
            when (asked.size) { 0 -> null; 1 -> words(env, e, asked[0]); else -> env.text("again_many", e.name, service, names(asked)) },
            when (plays.size) { 0 -> null; 1 -> words(env, e, plays[0]); else -> env.text("again_plays_many", e.name, service, names(plays)) },
        )
    }

    private const val MAX_NAMES = 3

    // ------------------------------------------------------------------ the backup

    /** What a backup holds of them: the choices, without the questions of this device. */
    internal fun forBackup(env: Env): List<Song> = songs(env).filter { it.state != State.DONE }

    /** A backup's songs join the ones here, whose own choice stays. The first look comes a week later. */
    internal fun restore(env: Env, songs: List<Song>, now: Long = System.currentTimeMillis()) {
        if (songs.isEmpty()) return
        change(env, now) { here ->
            here + songs.filter { s -> here.none { it.of(s.provider, s.playlistId, s.track.id) } }
                .map { if (it.state == State.ASKED) it.copy(state = State.WAITING, found = null, looked = now) else it.copy(looked = now) }
        }
        runCatching { onKept?.invoke(env) }
    }
}
