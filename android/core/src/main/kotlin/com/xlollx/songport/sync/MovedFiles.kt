package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

/**
 * The tool "After tidying the files": on a personal server, files renamed, moved or converted are new songs to
 * it, with new ids, so its playlists and favourites lose them. What they held is known here from before: the
 * versions the syncs noted ([PlaylistHistory]), the copies made before them ([RunCopies]) and those of the whole
 * account ([DestinationCopies]), one of which [copy] makes on purpose before the files are touched.
 *
 * [look] only reads. Of the songs a list held and lacks, it tells those the server no longer has under their id
 * (their files moved) from those somebody took out, looks for the first ones as they are now, and keeps what it
 * found for the preview. [apply] puts back what the person chose, in its old place where it can; nothing is
 * removed. A sync's own list mends itself at its next run ([SyncEngine]); one mended here finds it done.
 */
object MovedFiles {
    /** A song of the list as it was; [now]: the same song on the server today, null when nothing like it is there. [sure]: good enough to be chosen for the person; never with more than one [possible] file, of which [now] is the closest. */
    @Serializable
    data class Song(val was: Track, val now: Track? = null, val sure: Boolean = false, val possible: Int = 1)

    /**
     * A playlist, or the favourites, with the [songs] it lost to the files' move. [at] and [moment]: the version they are
     * read from. [takenOut]: songs of it that the server still has as they were, so somebody took them out: left alone.
     * [gone]: the playlist itself is no longer there, and would be made again. [undoneBy]: syncs that would take the songs out again.
     */
    @Serializable
    data class Part(
        val id: String, val name: String, val at: Long, val moment: String, val songs: List<Song>,
        val takenOut: Int = 0, val gone: Boolean = false, val undoneBy: List<String> = emptyList(),
    ) {
        val found: List<Song> get() = songs.filter { it.now != null }
        val missing: List<Song> get() = songs.filter { it.now == null }
        /** What is chosen beforehand: the sure ones, of a playlist that is still there. */
        val chosen: Set<String> get() = if (gone) emptySet() else songs.filter { it.sure }.mapTo(HashSet()) { it.was.id }
    }

    @Serializable
    data class NotRead(val name: String, val why: String)

    /** [lists]: how many were looked at; [known]: how many of them there is an earlier version of; [asOf]: the day chosen, 0 for the last one before the files moved. */
    @Serializable
    data class Look(val provider: String, val at: Long, val asOf: Long = 0, val lists: Int = 0, val known: Int = 0, val parts: List<Part> = emptyList(), val notRead: List<NotRead> = emptyList()) {
        val found: Int get() = parts.sumOf { it.found.size }
        val missing: Int get() = parts.sumOf { it.missing.size }
    }

    /** How far a look is: the list, or the song, looked at now. */
    data class Step(val name: String, val done: Int, val total: Int)

    /** [added] songs into [lists] lists; [failed]: what could not be put back, in words. */
    data class Outcome(val added: Int, val lists: Int, val failed: List<String>)

    /** Losses this near each other are one tidying: a sync may have noted a list in the middle of it. */
    private const val ONE_TIDYING_MS = 3 * 24 * 3_600_000L

    private const val SAME_LENGTH_MS = 2_000L

    /** A server that gives a song a new id when its file changes, and whose lists can be written. */
    fun offered(p: MusicProvider): Boolean = p.losesIds && DestinationCopies.copyable(p)

    /** The newest copy of [provider]'s lists that is kept; null when there is none. */
    fun lastCopy(env: Env, provider: MusicProvider): DestinationCopies.Summary? = DestinationCopies.list(env).firstOrNull { it.provider == provider.id }

    /** To be made before the files are touched: every playlist and the favourites as they are now, in a dated copy kept here. */
    suspend fun copy(env: Env, provider: MusicProvider, onProgress: (Progress) -> Unit = {}): DestinationCopies.Summary =
        DestinationCopies.lock(provider.id).withLock { DestinationCopies.take(env, provider, env.text("moved_title"), onProgress = onProgress) }

    // ---------------------------------------------------------------- what was known

    private class Known(var name: String, val moments: ArrayList<TimeMachine.Moment> = ArrayList())

    /** Every list of [provider] known from before, by its id, with its versions, the newest first. The whole copies are opened once, whatever the lists. */
    private fun known(env: Env, provider: MusicProvider): Map<String, Known> {
        val out = LinkedHashMap<String, Known>()
        val account = runCatching { provider.accountName(env) }.getOrNull().orEmpty()
        fun add(id: String, name: String, m: TimeMachine.Moment) {
            // The favourites of another account, which every account has under one id.
            if (MusicProvider.isLibrary(id) && m.account.isNotEmpty() && account.isNotEmpty() && m.account != account) return
            val songs = m.tracks.filterNot { PlaylistHistory.ownFile(it.id) }
            if (id != MusicProvider.RECENT_ID && songs.isNotEmpty()) out.getOrPut(id) { Known(name) }.moments += TimeMachine.Moment(m.at, m.from, songs, account = m.account)
        }
        PlaylistHistory.all(env).filter { it.provider == provider.id }.forEach { h ->
            val whose = h.versions.associate { it.at to it.account }
            PlaylistHistory.versions(env, provider.id, h.playlistId).forEach { (at, songs) -> add(h.playlistId, h.name, TimeMachine.Moment(at, TimeMachine.From.SEEN, songs, account = whose[at].orEmpty())) }
        }
        DestinationCopies.list(env).filter { it.provider == provider.id }.forEach { s ->
            DestinationCopies.load(env, s.id)?.parts?.forEach { add(it.id, it.name, TimeMachine.Moment(s.takenAt, TimeMachine.From.COPY, it.tracks)) }
        }
        RunCopies.heads(env).filter { it.provider == provider.id }.forEach { h ->
            RunCopies.lists(env, provider.id, h.playlistId).forEach { (c, songs) -> add(h.playlistId, h.name, TimeMachine.Moment(c.at, TimeMachine.From.RUN, songs, account = c.account)) }
        }
        out.values.forEach { k -> k.moments.sortByDescending { it.at } }
        return out
    }

    // ---------------------------------------------------------------- the look

    /** A list read now, with the versions it may be mended from. */
    private class Read(val id: String, val name: String, val now: List<Track>, val gone: Boolean, val from: List<TimeMachine.Moment>) {
        private val names = SongSet.Names()
        /** Of each version, the songs that are not in the list now, by any id. */
        val lacks: List<List<Track>> by lazy { from.map { SongSet.difference(it.tracks, now, names).went } }
    }

    /**
     * Reads every list of the person's, and finds what went with the files. [asOf]: back to the lists as they were on
     * that day; 0: as they last were before the files moved. Nothing is written on the server.
     */
    suspend fun look(env: Env, provider: MusicProvider, asOf: Long = 0, onStep: (Step) -> Unit = {}): Look {
        if (!offered(provider)) throw ProviderException(env.text("moved_not_here", provider.label(env)))
        if (runCatching { provider.scanRunning(env) }.getOrNull() == true) throw ProviderException(env.text("moved_scanning", provider.label(env)))
        val known = known(env, provider)
        val library = provider.libraryEntries(env, asTarget = true).filter { it.id != MusicProvider.RECENT_ID && it.id != MusicProvider.PODCASTS_ID }
        val there = provider.playlists(env)
        val mine = (library + there.filter { it.ownedByMe }).distinctBy { it.id }
        val away = known.keys - (library + there).mapTo(HashSet()) { it.id } - setOf(MusicProvider.LIKED_ID, MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID, MusicProvider.PODCASTS_ID)
        val notRead = ArrayList<NotRead>()
        val lists = ArrayList<Read>()
        val todo = mine.filter { it.id in known } + away.map { Playlist(it, known.getValue(it).name) }
        for ((i, pl) in todo.withIndex()) {
            onStep(Step(pl.name, i, todo.size))
            val from = known.getValue(pl.id).moments.filter { asOf == 0L || it.at <= asOf }
            if (from.isEmpty()) continue
            if (pl.id in away) { lists += Read(pl.id, pl.name, emptyList(), true, from); continue }
            try {
                val read = WholeListing.read(env, provider, pl.id, PlaylistHistory.head(env, provider.id, pl.id)?.newest?.count ?: 0)
                if (read.shortOf > 0) notRead += NotRead(pl.name, env.text("time_machine_short", provider.label(env), read.tracks.size, read.shortOf))
                else lists += Read(pl.id, pl.name, read.tracks, read.gone, from)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                notRead += NotRead(pl.name, e.message ?: e.javaClass.simpleName)
            }
        }
        val lost = lost(env, provider, lists.flatMap { l -> l.lacks.flatten() })
        val finder = Finder(env, provider, lost)
        val based = lists.mapNotNull { l -> base(l, lost, asOf)?.let { l to it } }
        val songs = based.flatMap { (l, n) -> l.lacks[n] }.distinctBy { it.kind + it.id }
        val parts = ArrayList<Part>()
        var done = 0
        val asked = HashSet<String>()
        for ((l, n) in based) {
            val found = l.lacks[n].distinctBy { it.id }.map { t ->
                if (asked.add(t.kind + t.id)) onStep(Step(t.title, done++, songs.size))
                t to finder.of(t, l.id)
            }
            val has = l.now.mapTo(HashSet()) { it.id }
            val moved = found.mapNotNull { (_, s) -> s?.takeIf { it.now?.id !in has } }
            if (moved.isEmpty()) continue
            // A playlist that is away with most of its songs still on the server was deleted by somebody.
            if (l.gone && moved.size * 2 < l.from[n].tracks.distinctBy { it.id }.size) continue
            parts += Part(l.id, l.name, l.from[n].at, l.from[n].id, moved, found.count { it.second == null }, l.gone, TimeMachine.writers(env, provider, l.id).first)
        }
        val look = Look(provider.id, System.currentTimeMillis(), asOf, mine.size, mine.count { it.id in known }, parts, notRead)
        save(env, provider, look)
        env.log("history", "${provider.displayName}: files moved: ${parts.size} of ${mine.size} lists lost songs, ${look.found} found again, ${look.missing} not, ${notRead.size} lists not read")
        return look
    }

    /**
     * Which version of [l] to go back to: the newest that has a song the server lost. Where the syncs noted the list while
     * the files were being moved, the losses just before belong to the same tidying, and it goes back before those too.
     */
    private fun base(l: Read, lost: Set<String>, asOf: Long): Int? {
        fun lostIn(n: Int) = l.lacks[n].count { it.id in lost || it.kind.isNotEmpty() }
        var n = l.from.indices.firstOrNull { lostIn(it) > 0 } ?: return null
        if (asOf > 0) return n
        // When the losses since that version were noted: by the one after it, or not before today.
        var later = if (n == 0) System.currentTimeMillis() else l.from[n - 1].at
        while (true) {
            val more = (n + 1 until l.from.size).firstOrNull { lostIn(it) > lostIn(n) } ?: break
            val noted = l.from[more - 1].at
            if (later - noted > ONE_TIDYING_MS) break
            later = noted
            n = more
        }
        return n
    }

    /**
     * Of [songs], the ids the server has no song for any more. Its word on an id is not enough where it keeps the entry of
     * a file it no longer finds (Navidrome): one it knows and does not list in its library is lost as well.
     */
    private suspend fun lost(env: Env, provider: MusicProvider, songs: List<Track>): Set<String> {
        val ids = songs.filter { it.kind.isEmpty() }.mapTo(LinkedHashSet()) { it.id }
        if (ids.isEmpty()) return emptySet()
        val library = try { provider.librarySongs(env).mapTo(HashSet()) { it.id } } catch (e: CancellationException) { throw e } catch (e: Exception) {
            env.log("history", "${provider.displayName}: the library was not read: ${e.message?.take(160)}")
            null
        }
        // Some servers do not list a whole library: asked song by song.
        if (!library.isNullOrEmpty()) return ids.filterTo(HashSet()) { it !in library }
        return GoneSongs.ask(env, provider, ids) { true }.filterValues { it == GoneSongs.Word.LOST }.keys
    }

    /** Each lost song looked for once, whatever lists it was in. */
    private class Finder(private val env: Env, private val provider: MusicProvider, private val lost: Set<String>) {
        private val known = HashMap<String, Song?>()
        private val names = SongSet.Names()

        /** Null: the server has [t] as it was, so it was taken out of the list by somebody. */
        suspend fun of(t: Track, list: String): Song? {
            if (t.kind.isEmpty() && t.id !in lost) return null
            return known.getOrPut(t.kind + "|" + t.id) {
                val there = provider.searchFor(env, t, list).filter { it.kind == t.kind }
                if (there.any { it.id == t.id }) return@getOrPut null
                val best = Matcher.bestScored(t, there)
                // An album or an artist has no length and no code: the same names are all there is to go by.
                fun fits(x: Track, score: Double) = score >= MatchPolicy().reviewThreshold || t.kind.isNotEmpty() && names.of(x) == names.of(t)
                if (best == null || !fits(best.track, best.score)) return@getOrPut Song(t, best?.track)
                // Two files that are both the song: only one from the old album and as long as it was tells which; else the person says.
                val alike = there.distinctBy { it.id }.filter { it.id == best.track.id || fits(it, Matcher.score(t, it)) }
                val same = alike.filter { it.kind.isEmpty() && Matcher.sameAlbum(t.album, it.album) && kotlin.math.abs(it.durationMs - t.durationMs) <= SAME_LENGTH_MS }.singleOrNull()
                if (alike.size == 1 || same != null) Song(t, same ?: best.track, true) else Song(t, best.track, false, alike.size)
            }
        }
    }

    // ---------------------------------------------------------------- putting back

    /**
     * Puts back what the last look found: for each list of [picks] (its id) the songs named by their old id; null for
     * [Part.chosen] of every list. A list that cannot be written is named and the others go on. What was put back
     * leaves the look, so asked again it goes on with the rest.
     */
    suspend fun apply(env: Env, provider: MusicProvider, picks: Map<String, Set<String>>? = null, onStep: (Step) -> Unit = {}): Outcome {
        val look = last(env, provider) ?: throw ProviderException(env.text("moved_look_again"))
        val todo = look.parts.mapNotNull { p ->
            val ids = if (picks == null) p.chosen else picks[p.id].orEmpty()
            p.found.filter { it.was.id in ids }.takeIf { it.isNotEmpty() }?.let { p to it }
        }
        val known = if (todo.isEmpty()) emptyMap() else known(env, provider)
        val lost = look.parts.flatMapTo(HashSet()) { p -> p.songs.map { it.was.id } }
        var added = 0
        var lists = 0
        val failed = ArrayList<String>()
        for ((i, one) in todo.withIndex()) {
            val (p, songs) = one
            onStep(Step(p.name, i, todo.size))
            try {
                val m = known[p.id]?.moments?.firstOrNull { it.id == p.moment } ?: throw ProviderException(env.text("moved_look_again"))
                val r = TimeMachine.putMoved(env, provider, p.id, p.name, m, songs.associate { it.was.id to it.now!! }, { it.id !in lost }) {}
                added += r.added
                if (r.added > 0) lists++
                r.failed.mapTo(failed) { "${p.name}: $it" }
                val done = songs.mapTo(HashSet()) { it.was.id }
                change(env, provider) { l -> l.copy(parts = l.parts.mapNotNull { o -> if (o.id != p.id) o else o.copy(songs = o.songs.filter { it.was.id !in done }).takeIf { it.songs.isNotEmpty() && !it.gone } }) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failed += "${p.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        env.log("history", "${provider.displayName}: after the files moved: $added songs back in $lists lists, ${failed.size} not done")
        return Outcome(added, lists, failed)
    }

    // ---------------------------------------------------------------- what is kept

    private const val DIR = "moved-files"
    private fun file(env: Env, provider: MusicProvider) = File(File(env.dataDir, DIR), provider.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")

    /** What the last look at [provider] found and was not put back yet; null when there was none. */
    fun last(env: Env, provider: MusicProvider): Look? = synchronized(this) {
        file(env, provider).takeIf { it.exists() }?.let { f -> runCatching { json.decodeFromString(Look.serializer(), f.readText()) }.getOrNull() }
    }

    fun forget(env: Env, provider: MusicProvider) { synchronized(this) { file(env, provider).delete() } }

    private fun save(env: Env, provider: MusicProvider, look: Look) = synchronized(this) { AtomicFiles.write(file(env, provider), json.encodeToString(Look.serializer(), look)) }

    private fun change(env: Env, provider: MusicProvider, how: (Look) -> Look) = synchronized(this) { last(env, provider)?.let { save(env, provider, how(it)) } }
}
