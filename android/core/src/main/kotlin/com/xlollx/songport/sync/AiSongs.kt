package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.io.File
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * The tool "AI-made songs": the songs of a service's playlists and liked songs whose artist is on the community's
 * list of AI-made music ([AiArtists]). The artist is recognised, never a song by its sound: what is found is a
 * minimum, and the list can be wrong. No service says it in an API we call, so the list is the only reason there is.
 *
 * The look only reads. It is kept on the disk as it goes, a service at a time, so one stopped half way goes on where
 * it was. What is done to the songs found (out of a playlist, to another one) is asked for by the person, song by
 * song, and the last few changes can be undone.
 */
object AiSongs {
    /** Why a song is shown. Only the first says it surely ([sure]); one known by a name alone is for the person to check ([toCheck]). */
    enum class Why {
        /** Its main artist's id on Spotify is on the list. */
        ID,
        /** Its main artist has the exact name of one artist of the list, of two words or more. */
        NAME,
        /** The same, with a name of one word: more often somebody else's. */
        SAME_NAME,
        /** Not its main artist: another one credited on it. */
        GUEST;

        val sure: Boolean get() = this == ID
        val toCheck: Boolean get() = this == NAME || this == SAME_NAME
    }

    /** A song found: [listed] and [spotify] are the list's name and Spotify id of the artist; [n]: its number, its own for as long as the look is the last one. */
    @Serializable
    data class Song(val track: Track, val listed: String, val spotify: String? = null, val why: Why, val n: Int = 0)

    /** One playlist as read: the [ids] of its songs, once each, and those [found]. */
    @Serializable
    data class Part(val id: String, val name: String, val ids: List<String>, val found: List<Song> = emptyList())

    @Serializable
    data class NotRead(val id: String, val name: String, val why: String)

    /** The songs taken out of one playlist. */
    @Serializable
    data class Taken(val id: String, val name: String, val songs: List<Song>)

    /** A change made from the tool, for its undo: made at [at] to the songs of the [look] of then. [to]: where the songs were moved, "" for a removal; [added]: those not there before. */
    @Serializable
    data class Change(val at: Long, val look: Long, val taken: List<Taken>, val to: String = "", val toName: String = "", val added: List<Track> = emptyList()) {
        val songs: Int get() = taken.sumOf { it.songs.size }
    }

    /**
     * A look at a service: at one [playlist], or at all of them (null). [lists]: how many there are to read; [ended]: 0
     * while there is something left to read; [list]: the date of the list of artists used; [stopped]: why it stopped by itself;
     * [numbers]: the last number given to a song found.
     */
    @Serializable
    data class Look(
        val provider: String, val playlist: String? = null, val playlistName: String = "", val lists: Int = 0,
        val parts: List<Part> = emptyList(), val notRead: List<NotRead> = emptyList(),
        val at: Long = 0, val ended: Long = 0, val list: String = "", val stopped: String = "", val changes: List<Change> = emptyList(), val numbers: Int = 0,
    ) {
        /** What tells this look from any other: a song's number ([Song.n]) means nothing without it. Going on with a look that was stopped keeps it. */
        val mark: String get() = at.toString(36)

        /** The change an undo takes back: the last, of the [KEPT] there are. */
        val change: Change? get() = changes.lastOrNull()

        /** Every song once, in however many playlists it is. */
        val songs: Int get() = parts.flatMapTo(HashSet()) { it.ids }.size

        /** The songs found that are not by an artist of [notAi] ([com.xlollx.songport.data.Settings.aiNotAi]), playlist by playlist. */
        fun found(notAi: Set<String>): List<Part> = parts.mapNotNull { p ->
            p.found.filter { AiArtists.key(it.listed) !in notAi }.takeIf { it.isNotEmpty() }?.let { p.copy(found = it) }
        }

        /** How many of [songs] are by an artist of the list for sure, each once: the figure given as "at least". */
        fun sure(notAi: Set<String>): Int = found(notAi).flatMapTo(HashSet()) { p -> p.found.filter { it.why.sure }.map { it.track.id } }.size

        /** How many more only have the name of one: maybe somebody else. */
        fun toCheck(notAi: Set<String>): Int = found(notAi).flatMapTo(HashSet()) { p -> p.found.filter { it.why.toCheck }.map { it.track.id } }.size
    }

    // ---------------------------------------------------------------- whose song is it

    /** The artist of [list] that [t] is by, and how it is known; null when none of its artists is on it. */
    fun judge(t: Track, list: AiArtists.Listing): Song? {
        fun song(i: AiArtists.Item, why: Why) = Song(t, i.name, i.spotify, why)
        // The service says who they are: a name is not looked at, whoever else has it.
        if (t.artistIds.isNotEmpty()) {
            t.artistIds.forEachIndexed { n, id ->
                val i = list.byId(id) ?: return@forEachIndexed
                val main = if (t.artistIds.size == t.artists.size) n == 0 else AiArtists.key(t.artists.firstOrNull().orEmpty()) == AiArtists.key(i.name)
                return song(i, if (main) Why.ID else Why.GUEST)
            }
            return null
        }
        // Each field whole, then the people it names one by one: never two of them read as one name.
        val fields = t.artists.map(AiArtists::key)
        val people = Matcher.people(t)
        (t.artists.firstOrNull()?.let(list::byField) ?: people.firstOrNull()?.takeIf { it !in fields }?.let(list::byKey))?.let { return song(it, if (' ' in AiArtists.key(it.name)) Why.NAME else Why.SAME_NAME) }
        // A guest known only by a name of one word says nothing of the song.
        return (people.drop(1).filter { it !in fields }.map(list::byKey) + t.artists.drop(1).map(list::byField))
            .firstOrNull { it != null && ' ' in AiArtists.key(it.name) }?.let { song(it, Why.GUEST) }
    }

    /** [part] of [of] in per cent, never more than it is: whole from 10 on, two digits below. "0%" only for none. */
    fun percent(part: Int, of: Int, locale: Locale): String {
        val share = if (of <= 0) 0.0 else part.toDouble() / of
        return NumberFormat.getPercentInstance(locale).apply {
            roundingMode = RoundingMode.DOWN
            maximumFractionDigits = when { part == 0 || share >= 0.1 -> 0; share >= 0.01 -> 1; share >= 0.0001 -> 2; else -> 4 }
        }.format(java.math.BigDecimal(part).divide(java.math.BigDecimal(maxOf(1, of)), 9, RoundingMode.DOWN))
    }

    // ---------------------------------------------------------------- the look

    /** What the tool looks at: the person's own playlists, and the liked songs where the service has them. */
    suspend fun targets(ctx: Env, provider: MusicProvider): List<Playlist> = LibraryTools.unplayableTargets(ctx, provider)

    /** How far a look is: the playlist read now, the [done] of [total] read. */
    data class Step(val name: String, val done: Int, val total: Int)

    /** So many playlists in a row not read: the service is out of reach, or asks for a pause. The rest is left for "Continue". */
    private const val IN_A_ROW = 3
    private const val SAVE_EVERY_MS = 3_000L

    /**
     * Reads [playlist] (null: every one of [targets]) and keeps what it finds. A look at the same that was stopped half way
     * goes on where it was, unless [anew]. Nothing is written on the service. [use]: the list of artists, for a test;
     * otherwise the one in use, brought up to date first when it is a week old.
     */
    suspend fun look(ctx: Env, provider: MusicProvider, playlist: String? = null, anew: Boolean = false, use: AiArtists.Listing? = null, onStep: (Step) -> Unit = {}): Look {
        if (use == null) AiArtists.ensure(ctx.store, asked = true)
        val list = use ?: AiArtists.current
        val all = targets(ctx, provider)
        val lists = if (playlist == null) all else all.filter { it.id == playlist }.ifEmpty { throw ProviderException(ctx.text("ai_songs_no_playlist")) }
        val before = last(ctx, provider)
        // Gone on only with the same list: found by two of them, the numbers would say nothing.
        val going = before?.takeIf { !anew && it.ended == 0L && it.at > 0 && it.playlist == playlist && it.list == list.updated }
        val ids = lists.mapTo(HashSet()) { it.id }
        var now = Look(
            provider.id, playlist, if (playlist == null) "" else lists.first().name, lists.size,
            parts = going?.parts.orEmpty().filter { it.id in ids }, at = going?.at ?: maxOf(System.currentTimeMillis(), (before?.at ?: 0) + 1), numbers = going?.numbers ?: 0, list = list.updated, changes = before?.changes.orEmpty(),
        )
        save(ctx, provider, now)
        var saved = System.currentTimeMillis()
        try {
            var row = 0
            val read = now.parts.mapTo(HashSet()) { it.id }
            for (pl in lists.filter { it.id !in read }) {
                onStep(Step(pl.name, now.parts.size + now.notRead.size, lists.size))
                try {
                    val tracks = provider.tracks(ctx, pl.id)
                    val once = tracks.distinctBy { it.id }
                    val found = once.mapNotNull { judge(it, list) }.mapIndexed { i, s -> s.copy(n = now.numbers + i + 1) }
                    now = now.copy(parts = now.parts + Part(pl.id, pl.name, once.map { it.id }, found), numbers = now.numbers + found.size)
                    row = 0
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    now = now.copy(notRead = now.notRead + NotRead(pl.id, pl.name, e.message ?: e.javaClass.simpleName))
                    if (++row >= IN_A_ROW && lists.size > now.parts.size + now.notRead.size) { now = now.copy(stopped = e.message ?: e.javaClass.simpleName); break }
                }
                if (System.currentTimeMillis() - saved >= SAVE_EVERY_MS) { save(ctx, provider, now); saved = System.currentTimeMillis() }
            }
            // In the order of the service, wherever it went on from.
            val order = lists.withIndex().associate { (i, p) -> p.id to i }
            now = now.copy(parts = now.parts.sortedBy { order[it.id] })
            if (now.stopped.isEmpty()) now = now.copy(ended = System.currentTimeMillis())
        } finally {
            save(ctx, provider, now)
        }
        ctx.log("ai-songs", "${provider.displayName}: ${now.parts.size} of ${lists.size} playlists read, ${now.sure(emptySet())} of ${now.songs} songs by artists on the list of ${list.updated}, ${now.toCheck(emptySet())} by the name only" + if (now.stopped.isEmpty()) "" else ", stopped: ${now.stopped.take(160)}")
        return now
    }

    // ---------------------------------------------------------------- what is kept

    private const val DIR = "ai-songs"
    private fun file(ctx: Env, provider: MusicProvider) = File(File(ctx.dataDir, DIR), provider.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")

    /** The last look at [provider], ended or not; null when there was none. */
    fun last(ctx: Env, provider: MusicProvider): Look? = synchronized(this) {
        file(ctx, provider).takeIf { it.exists() }?.let { f -> runCatching { json.decodeFromString(Look.serializer(), f.readText()) }.getOrNull() }
    }

    private fun save(ctx: Env, provider: MusicProvider, look: Look) = synchronized(this) { AtomicFiles.write(file(ctx, provider), json.encodeToString(Look.serializer(), look)) }

    private fun change(ctx: Env, provider: MusicProvider, how: (Look) -> Look): Look = synchronized(this) {
        how(last(ctx, provider) ?: Look(provider.id)).also { save(ctx, provider, it) }
    }

    // ---------------------------------------------------------------- what the syncs make of a removal

    /** What a removal from the playlist [id] sets off: the syncs that take the songs out of a playlist of another service too, with its name, and those that put them back. */
    data class Effect(val id: String, val name: String, val reaches: List<Reach>, val putBack: List<String>) {
        data class Reach(val sync: String, val service: String)

        fun words(ctx: Env): List<String> = reaches.map { ctx.text("ai_songs_sync_removes", it.service, it.sync) } + putBack.map { ctx.text("ai_songs_sync_back", it) }
    }

    /** Said before anything is taken out of [lists]; only those a sync has to do with. */
    fun effects(ctx: Env, provider: MusicProvider, lists: Collection<Part>): List<Effect> = lists.distinctBy { it.id }.mapNotNull { p ->
        val (back, reach) = SongFinder.syncsAt(ctx, provider.id, p.id)
        val reaches = reach.flatMap { (j, others) -> others.map { o -> Effect.Reach(j.name, Providers.byId(o.provider)?.label(ctx) ?: o.provider) } }.distinct()
        Effect(p.id, p.name, reaches, back.map { it.name }.distinct()).takeIf { reaches.isNotEmpty() || it.putBack.isNotEmpty() }
    }

    // ---------------------------------------------------------------- what is done to the songs

    /** The name of the undo of this tool's changes ([com.xlollx.songport.model.UnplayableFix.tool]). */
    private const val TOOL = "ai-songs"
    /** So many changes can be undone, the last one first. */
    const val KEPT = 5
    /** Each change has its own way back in a playlist, so that one does not take the place of another's. */
    private fun tool(change: Long) = "$TOOL:$change"

    /** Where songs are moved: a playlist there is, or a new one of this name. */
    sealed interface Target {
        data class Existing(val playlist: Playlist) : Target
        data class New(val name: String) : Target
    }

    /** What came of it: [done] songs gone from their playlists, [left] still in, with [why]; [added] to the playlist they were moved to. */
    class Outcome(val done: Int, val left: Int, val why: Exception? = null, val added: Int = 0, val to: Playlist? = null)

    /**
     * Takes the songs [picks] names (playlist id to song ids, as the last look found them) out of their playlists, every
     * copy; with [to], once they are seen in that one: a song that did not surely get there stays where it was. The undo is
     * kept as it goes, playlist by playlist: cut off half way, what was done can be undone all the same.
     */
    suspend fun takeOut(ctx: Env, provider: MusicProvider, picks: Map<String, Set<String>>, to: Target? = null, onProgress: (Progress) -> Unit = {}): Outcome {
        val look = last(ctx, provider) ?: throw ProviderException(ctx.text("ai_songs_look_again"))
        if (!provider.canRemoveTracks) throw ProviderException(ctx.text("error_no_removals", provider.displayName))
        val asked = look.parts.mapNotNull { p ->
            if (to is Target.Existing && to.playlist.id == p.id) return@mapNotNull null
            p.found.filter { it.track.id in picks[p.id].orEmpty() }.takeIf { it.isNotEmpty() }?.let { Taken(p.id, p.name, it) }
        }
        if (asked.isEmpty()) return Outcome(0, 0)
        val total = asked.sumOf { it.songs.size }
        val at = maxOf(System.currentTimeMillis(), (look.change?.at ?: 0) + 1)
        var there: Set<String>? = null
        var added = emptyList<Track>()
        var dest: Playlist? = null
        if (to != null) {
            val tracks = asked.flatMap { t -> t.songs.map { it.track } }.distinctBy { it.id }
            val went = when (to) {
                is Target.Existing -> { dest = to.playlist; LibraryTools.putInto(ctx, provider, to.playlist, tracks, onProgress) }
                is Target.New -> LibraryTools.createWith(ctx, provider, to.name, "", tracks, onProgress).let { c ->
                    dest = c.playlist.copy(name = c.playlist.name.ifBlank { to.name })
                    LibraryTools.wentIn(ctx, provider, c.playlist.id, tracks, tracks, c.failed, sure = true)
                }
            }
            there = went.there; added = went.added
            if (there.isEmpty()) throw ProviderException(went.failed.firstOrNull() ?: if (went.unseen) ctx.text("ai_songs_not_read_back", dest!!.name) else ctx.text("ai_songs_not_moved"))
        }
        val taken = ArrayList<Taken>()
        /** What is done so far, with [more] about to be; the songs [gone] from a playlist are no longer shown in it. */
        fun keep(more: Taken? = null, gone: Pair<String, Set<String>>? = null, moved: List<Song> = emptyList()) = change(ctx, provider) { l ->
            val all = taken + listOfNotNull(more)
            val changes = l.changes.filter { it.at != at } + listOfNotNull(Change(at, l.at, all, dest?.id.orEmpty(), dest?.name.orEmpty(), added).takeIf { all.isNotEmpty() || added.isNotEmpty() })
            changes.dropLast(KEPT).forEach { c -> c.taken.forEach { LibraryTools.forgetFix(ctx, provider, it.id, tool(c.at)) } }
            l.copy(parts = l.parts.map { p -> if (p.id == gone?.first) p.without(gone.second) else p }, changes = changes.takeLast(KEPT)).with(dest?.id, moved)
        }
        if (added.isNotEmpty()) keep(moved = asked.flatMap { it.songs }.filter { s -> added.any { it.id == s.track.id } })
        // Out of the list shown: those taken out, and those found gone already, by another hand, with nothing to undo.
        val out = HashMap<String, Set<String>>()
        var why: Exception? = null
        for (t in asked) {
            val go = t.songs.filter { there == null || it.track.id in there }
            if (go.isEmpty()) continue
            // Written down before the service is asked: an undo of what did not go puts nothing back.
            keep(more = Taken(t.id, t.name, go))
            val r = try { LibraryTools.takeOut(ctx, provider, Playlist(t.id, t.name), go.mapTo(HashSet()) { it.track.id }, tool(at), onProgress) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { why = e; keep(); break }
            val gone = r?.fix?.swaps.orEmpty().mapTo(HashSet()) { it.removed.id }
            val stay = r?.stays.orEmpty().mapTo(HashSet()) { it.track.id }
            go.filter { it.track.id in gone }.takeIf { it.isNotEmpty() }?.let { taken += Taken(t.id, t.name, it) }
            out[t.id] = go.map { it.track.id }.toSet() - stay
            keep(gone = t.id to out.getValue(t.id))
            if (r?.why != null) { why = r.why; if (r.stopped) break }
        }
        val done = taken.sumOf { it.songs.size }
        ctx.log("ai-songs", "${provider.displayName}: $done of $total songs taken out of ${taken.size} playlists" + (if (dest == null) "" else ", ${added.size} added to another") + (why?.let { ", then: ${it.message?.take(160)}" } ?: ""))
        return Outcome(done, total - out.values.sumOf { it.size }, why, added.size, dest)
    }

    private fun Part.without(out: Set<String>) = copy(ids = ids.filter { it !in out }, found = found.filter { it.track.id !in out })

    /** [songs] shown in [playlist] too, those it has not. Their numbers are new, unless they [had] one in this look: a number is never given twice. */
    private fun Look.with(playlist: String?, songs: List<Song>, had: Boolean = false): Look {
        val p = parts.firstOrNull { it.id == playlist } ?: return this
        val new = songs.distinctBy { it.track.id }.filter { it.track.id !in p.ids }.let { l -> if (had) l else l.mapIndexed { i, s -> s.copy(n = numbers + i + 1) } }
        val with = p.copy(ids = p.ids + new.map { it.track.id }, found = (p.found + new).sortedBy { it.n })
        return copy(parts = parts.map { if (it.id == playlist) with else it }, numbers = if (had) numbers else numbers + new.size)
    }

    /**
     * Puts the songs of the last change back where they were, and takes them out of the playlist they were moved to; a playlist
     * made for them stays, empty. How many did come back; 0 when there was nothing to undo. The change before it is then the
     * last. Stopped, it can be asked again.
     */
    suspend fun undo(ctx: Env, provider: MusicProvider, onProgress: (Progress) -> Unit = {}): Int {
        val undone = last(ctx, provider)?.change ?: return 0
        var back = 0
        for (t in undone.taken) {
            val fix = LibraryTools.lastUnplayableFix(ctx, provider, t.id, tool(undone.at))
            val came = if (fix != null && LibraryTools.undoUnplayable(ctx, provider, fix, onProgress).back > 0) fix.swaps.mapTo(HashSet()) { it.removed.id } else emptySet()
            back += came.size
            change(ctx, provider) { l ->
                l.with(t.id, t.songs.filter { it.track.id in came }, had = undone.look == l.at)
                    .copy(changes = l.changes.map { c -> if (c.at == undone.at) c.copy(taken = c.taken.filter { it.id != t.id }) else c })
            }
        }
        if (undone.to.isNotEmpty()) LibraryTools.takeBack(ctx, provider, undone.to, undone.added, onProgress)
        change(ctx, provider) { l ->
            val out = undone.added.mapTo(HashSet()) { it.id }
            l.copy(parts = l.parts.map { p -> if (p.id == undone.to) p.without(out) else p }, changes = l.changes.filter { it.at != undone.at })
        }
        ctx.log("ai-songs", "${provider.displayName}: undone, $back songs back")
        return back
    }

    // ---------------------------------------------------------------- the artists

    /** The artist [song] is shown for, as a person knows them. */
    fun artist(song: Song): String = if (song.why == Why.ID) song.track.artists.firstOrNull { it.isNotBlank() } ?: song.listed else song.listed

    /** "Not AI", for good: these artists of the list are no longer shown, here or by "Skip known AI artists". */
    fun notAi(store: FileStore, listed: Collection<String>) =
        store.updateSettings { s -> s.copy(aiNotAi = (s.aiNotAi + listed.map(AiArtists::key).filter { it.isNotEmpty() }).distinct()) }

    /** [notAi] taken back. */
    fun aiAfterAll(store: FileStore, listed: Collection<String>) = listed.mapTo(HashSet(), AiArtists::key).let { keys -> store.updateSettings { s -> s.copy(aiNotAi = s.aiNotAi - keys) } }

    /** The artists into the blocklist: syncs no longer add their songs. The entries that were not on it. */
    fun block(store: FileStore, artists: Collection<String>, now: Long = System.currentTimeMillis()): List<Blocklist.Entry> {
        val had = store.data.settings.blocklist.mapTo(HashSet()) { Blocklist.key(it) }
        val new = artists.map { Blocklist.Entry(it.trim().take(Blocklist.MAX_NAME), "", now) }.distinctBy { Blocklist.key(it) }.filter { Blocklist.key(it).let { k -> !k.startsWith("|") && k !in had } }
        if (new.isNotEmpty()) store.updateSettings { it.copy(blocklist = Blocklist.added(it.blocklist, new)) }
        return new
    }
}
