package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * "Where is this song?": in which of the user's playlists, on every connected service, with the other
 * versions of it told apart; from there it is added where it is missing, or taken out.
 *
 * A search never asks a service for anything: it looks in a copy of each playlist ([SongFile]), written
 * whenever one is read ([note], from the time machine's writer) and when the user asks for a new reading
 * ([refresh]), which is the only thing here that reads playlists by itself. What is taken out or added is
 * read again first: the copy may be days old.
 */
object SongFinder {
    private const val DIR = "song-finder"
    private const val DAY = 24 * 60 * 60_000L
    /** One playlist more, read this recently, is not read again by [refresh]. */
    private const val JUST_READ = 60 * 60_000L
    /** Past this, the page says the copy is old. */
    const val OLD = 30 * DAY
    /** Songs looked at in one search: "love" in a big library has thousands. */
    private const val MAX_HITS = 600
    const val MAX_SONGS = 50
    /** Shorter words are looked for as typed only, as in [SongSearch]. */
    private const val NEAR_LENGTH = 5
    /** What one [refresh] may take of YouTube's day: the syncs need the rest. */
    const val YOUTUBE_SHARE = QuotaMeter.YOUTUBE_DAILY / 5
    private const val YOUTUBE = "youtube"

    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    fun dir(env: Env): File = File(env.dataDir, DIR)
    private fun file(env: Env, provider: String, playlistId: String) = File(dir(env), PlaylistHistory.key(provider, playlistId) + ".txt")
    private fun files(env: Env): List<File> = dir(env).listFiles { f -> f.name.endsWith(".txt") && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }

    // ------------------------------------------------------------------ the copies

    /** A playlist's songs as they were just read. [own]: whether it is the user's, where it is known. Never fails. */
    fun note(env: Env, provider: String, playlistId: String, name: String, tracks: List<Track>, own: Boolean? = null, now: Long = System.currentTimeMillis()) {
        if (playlistId in NOT_SONGS) return
        try {
            synchronized(lock(env)) {
                val f = file(env, provider, playlistId)
                val had = SongFile.head(f)
                val head = SongFile.Head(provider, playlistId, name.ifBlank { had?.name ?: playlistId }, tracks.size, SongFile.sum(tracks), own ?: had?.own)
                if (had != null && had.sum == head.sum && had.name == head.name && had.own == head.own) f.setLastModified(now)
                else SongFile.write(f, head, tracks, now)
            }
        } catch (e: Exception) {
            env.log("finder", "a copy was not kept: ${e.javaClass.simpleName}")
        }
    }

    /**
     * The first time: the playlists the time machine already knows, as it saw them last. Those with a copy
     * are left alone. Once in the life of the app or server, whoever asks: opening every playlist's
     * versions takes longer than a search, and each new one is written here too ([note]).
     */
    fun seed(env: Env) = synchronized(seeding.computeIfAbsent(env.dataDir.path) { Any() }) {
        if (env.dataDir.path in seeded) return
        seeded += env.dataDir.path
        for (h in PlaylistHistory.all(env)) {
            if (SongFile.head(file(env, h.provider, h.playlistId)) != null) continue
            val (at, songs) = PlaylistHistory.versions(env, h.provider, h.playlistId).lastOrNull() ?: continue
            if (songs.isNotEmpty()) note(env, h.provider, h.playlistId, h.name, songs, now = at)
        }
    }

    private val seeding = ConcurrentHashMap<String, Any>()
    private val seeded = ConcurrentHashMap.newKeySet<String>()

    private val NOT_SONGS = setOf(MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID, MusicProvider.PODCASTS_ID, MusicProvider.RECENT_ID)

    /** All the copies gone: with the time machine turned off nothing of what was read stays. */
    fun clear(env: Env) = synchronized(lock(env)) { dir(env).deleteRecursively(); Unit }

    /** One playlist there is a copy of. */
    data class Known(val provider: String, val playlistId: String, val name: String, val count: Int, val own: Boolean?, val readAt: Long) {
        val ref: Pair<String, String> get() = provider to playlistId
    }

    private fun known(f: File, h: SongFile.Head) = Known(h.provider, h.playlistId, h.name, h.count, h.own, f.lastModified())

    /** The playlists a search looks in: of services that are connected, and not somebody else's. */
    fun lists(env: Env): List<Known> = looked(env).map { (f, h) -> known(f, h) }.sortedBy { it.name.lowercase() }

    private fun looked(env: Env): List<Pair<File, SongFile.Head>> {
        val there = HashMap<String, Boolean>()
        return files(env).mapNotNull { f -> SongFile.head(f)?.let { f to it } }.filter { (_, h) -> searched(env, h, there) }
    }

    private fun searched(env: Env, h: SongFile.Head, there: MutableMap<String, Boolean>): Boolean =
        h.own != false && there.getOrPut(h.provider) { Providers.byId(h.provider)?.let { !it.requiresAuth || it.isConnected(env) } == true }

    // ------------------------------------------------------------------ the search

    /** The song in one playlist. [other]: the title of another version of it (live, a remix), as the playlist has it; empty for the same one. */
    data class Place(val list: Known, val track: Track, val position: Int, val other: String)

    /** One song and where it is; [missing]: the playlists that go with those (a copy on another service, where a sync takes them) and lack it. */
    data class Song(val key: String, val track: Track, val places: List<Place>, val missing: List<Known>) {
        val lists: Int get() = places.distinctBy { it.list.ref }.size
    }

    /** [lists]: how many playlists were looked in; [old]: those read longer ago than [OLD]; [oldest]: the least recent reading (0: none). [more]: too many songs have these words to show all. */
    data class Answer(val songs: List<Song>, val lists: Int, val old: Int, val oldest: Long, val more: Boolean)

    /** The songs with the words of [query], the likeliest first. Reads files: not on the main thread. */
    fun search(env: Env, query: String, now: Long = System.currentTimeMillis()): Answer = search(env, SongFile.words(query), null, now)

    /** The same song as [t], shared from another app or taken from a playlist: by its title and its first artist. */
    fun where(env: Env, t: Track, now: Long = System.currentTimeMillis()): Answer {
        val artist = t.artists.firstOrNull().orEmpty().let { Matcher.primaryArtist(it) ?: it }
        return search(env, SongFile.words((Matcher.normalizeTitle(t.title).ifBlank { t.title }) + " " + artist), t, now)
    }

    private fun search(env: Env, words: List<String>, wanted: Track?, now: Long): Answer {
        val there = HashMap<String, Boolean>()
        val known = ArrayList<Known>()
        val hits = ArrayList<Place>()
        val opened = files(env)
        var more = false
        val bytes = words.map { it.toByteArray() }
        fun look(words: List<List<ByteArray>>, first: Boolean) {
            for (f in opened) {
                val o = SongFile.open(f) ?: continue
                if (!searched(env, o.head, there)) continue
                val k = known(f, o.head)
                if (first) known += k
                if (words.isEmpty() || hits.size >= MAX_HITS) { more = more || words.isNotEmpty(); continue }
                val lines = words.flatMapTo(java.util.TreeSet<Int>()) { SongFile.find(o.words, it, MAX_HITS - hits.size).asList() }.toIntArray()
                if (lines.isEmpty()) continue
                runCatching { o.tracks(lines) }.getOrNull()?.forEachIndexed { i, t -> hits += Place(k, t, lines[i] + 1, "") }
            }
        }
        val nothing = words.isEmpty() || words.sumOf { it.length } < 2
        look(if (nothing) emptyList() else listOf(bytes), true)
        if (!nothing && hits.isEmpty() && words.any { it.length >= NEAR_LENGTH }) near(opened, words)?.let { look(it, false) }
        val songs = grouped(env, hits, known, words, wanted)
        return Answer(songs.take(MAX_SONGS), known.size, known.count { now - it.readAt > OLD }, known.minOfOrNull { it.readAt } ?: 0, more || songs.size > MAX_SONGS)
    }

    /** Nothing has the words as typed: the same with the words there are that differ by one letter. Null when there are none. */
    private fun near(files: List<File>, words: List<String>): List<List<ByteArray>>? {
        val near = words.map { LinkedHashSet<String>() }
        val memo = words.map { HashMap<String, Boolean>() }
        val long = words.indices.filter { words[it].length >= NEAR_LENGTH }
        for (f in files) SongFile.open(f)?.let { o -> long.forEach { SongFile.near(o.words, words[it], near[it], memo[it]) } }
        // One word wrong, not all of them: each in turn, with the others as typed; then all the long ones.
        val out = ArrayList<List<ByteArray>>()
        for (i in long) near[i].take(NEAR_WORDS).forEach { w -> out += words.mapIndexed { k, x -> (if (k == i) w else x).toByteArray() } }
        if (long.size == 2) near[long[0]].take(NEAR_PAIRS).forEach { a -> near[long[1]].take(NEAR_PAIRS).forEach { b ->
            out += words.mapIndexed { k, x -> (when (k) { long[0] -> a; long[1] -> b; else -> x }).toByteArray() }
        } }
        return out.ifEmpty { null }
    }

    private const val NEAR_WORDS = 20
    private const val NEAR_PAIRS = 5

    /** A song whatever its version: its first artist and its title without what says live, remix, remastered. */
    private fun songKey(t: Track): String {
        val first = t.artists.firstOrNull().orEmpty()
        return Matcher.normalizeArtist(Matcher.primaryArtist(first) ?: first) + "|" + Matcher.normalizeTitle(t.title).ifBlank { t.title.trim().lowercase() }
    }

    /** The same song by title and first artist, whatever the version. */
    fun same(a: Track, b: Track): Boolean = songKey(a) == songKey(b)

    /** What makes a version another one; a remaster is the same recording to who looks for a song. */
    private fun version(t: Track): Set<String> =
        (Matcher.versionMarkers(t.title) - setOf("remaster", "mono", "stereo")).let { if (it.isEmpty() && Matcher.albumIsLive(t.album)) setOf("live") else it }

    /** What a song is, worked out once for all the playlists that have it: with thousands of songs found it is most of the work. */
    private class Names {
        private val keys = HashMap<String, String>()
        private val versions = HashMap<String, Set<String>>()
        fun key(t: Track): String = keys.getOrPut(t.artists.firstOrNull().orEmpty() + "\n" + t.title) { songKey(t) }
        fun version(t: Track): Set<String> = versions.getOrPut(t.title + "\n" + t.album) { SongFinder.version(t) }
    }

    private fun grouped(env: Env, hits: List<Place>, known: List<Known>, words: List<String>, wanted: Track?): List<Song> {
        if (hits.isEmpty()) return emptyList()
        val names = Names()
        // One recording code is one song, whatever each service calls it.
        val byCode = HashMap<String, String>()
        val groups = LinkedHashMap<String, MutableList<Place>>()
        for (p in hits) {
            val name = names.key(p.track)
            val key = p.track.isrcNorm?.let { byCode.getOrPut(it) { name } } ?: name
            groups.getOrPut(key) { ArrayList() } += p
        }
        val asked = wanted?.let(::songKey)
        val partners = partners(env)
        val byRef = known.associateBy { it.ref }
        // Named the same on two services: the copies of one playlist.
        val byName = known.groupBy { it.name.trim().lowercase() }
        val ranks = HashMap<String, Int>()
        return groups.map { (key, places) ->
            // The version most of the playlists have, one without a mark before the others; for a song that was shared, that one.
            val base = wanted?.takeIf { asked == key }?.let(::version)
                ?: places.groupingBy { names.version(it.track) }.eachCount().entries.minWith(compareBy({ -it.value }, { it.key.size })).key
            val marked = places.map { if (names.version(it.track) == base) it else it.copy(other = called(it.track)) }
                .sortedWith(compareBy({ it.other.isNotEmpty() }, { it.list.provider }, { it.list.name.lowercase() }, { it.position }))
            // Called by its shortest name: "In the End", not "In the End (Remastered 2020)".
            val shown = (marked.filter { it.other.isEmpty() }.minByOrNull { it.track.title.length } ?: marked.first()).track
            val has = places.mapTo(LinkedHashSet()) { it.list.ref }
            val missing = has.flatMap { ref -> partners[ref].orEmpty() + byRef[ref]?.let { byName[it.name.trim().lowercase()] }.orEmpty().map { it.ref } }
                .distinct().filter { it !in has }.mapNotNull { byRef[it] }.filter { writable(it) }
            ranks[key] = rank(shown, words)
            Song(key, shown, marked, missing)
        }.sortedWith(compareBy<Song>({ if (asked == null || it.key == asked) 0 else 1 }, { ranks[it.key] }).thenByDescending { it.lists }.thenBy { it.track.title.lowercase() })
    }

    /** How a version is called where it stands: its title, or the album that makes it a live one. */
    private fun called(t: Track): String = if (Matcher.versionMarkers(t.title).isEmpty() && t.album.isNotBlank() && Matcher.albumIsLive(t.album)) "${t.title} (${t.album})" else t.title

    private fun writable(k: Known): Boolean = Providers.byId(k.provider)?.let { it.canWrite && (!MusicProvider.isLibrary(k.playlistId) || it.supportsLibrary(k.playlistId, asTarget = true)) } == true

    /** 0: its title is among the words typed, whole; 1: the title begins with them; 2: title and artist have them all; 3: the album does. */
    private fun rank(t: Track, words: List<String>): Int {
        val title = SongFile.words(t.title.substringBefore(" (").substringBefore(" - "))
        val named = SongFile.words(t.title + " " + t.artists.joinToString(" "))
        fun all(of: List<String>) = words.all { w -> of.any { it.startsWith(w) } }
        return when {
            title.isNotEmpty() && words.containsAll(title) && all(named) -> 0
            all(title) -> 1
            all(named) -> 2
            else -> 3
        }
    }

    /** Where every sync takes a playlist's songs: a song that only the target has is not missing from the source. */
    private fun partners(env: Env): Map<Pair<String, String>, Set<Pair<String, String>>> {
        val out = HashMap<Pair<String, String>, MutableSet<Pair<String, String>>>()
        env.store.data.syncs.filter { it.enabled }.forEach { j ->
            val a = j.source.provider to (j.source.playlistId ?: return@forEach)
            val b = j.target.provider to (j.target.playlistId ?: return@forEach)
            out.getOrPut(a) { HashSet() } += b
        }
        return out
    }

    // ------------------------------------------------------------------ reading the playlists again

    /** [read]: playlists read now; [failed]: those that could not be, with why; [later]: how many wait for tomorrow, for YouTube's quota. */
    data class Refreshed(val read: Int, val failed: List<Pair<String, String>>, val later: Int)

    /** The services a reading asks. */
    fun services(env: Env): List<MusicProvider> =
        (Providers.connectors().filter { it.requiresAuth && it.isConnected(env) && !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM && it.id != SharedProvider.ID } + LocalFilesProvider).distinctBy { it.id }

    /**
     * Reads the user's own playlists and liked songs again, on every service or on [only], those never
     * read first, then the ones read longest ago; a service that says "slow down" is left alone. On YouTube it stops
     * at [YOUTUBE_SHARE] of the day's quota, or before the last half of it. [onStep]: how many are done, of how many.
     */
    suspend fun refresh(env: Env, only: String? = null, now: Long = System.currentTimeMillis(), onStep: (Int, Int) -> Unit = { _, _ -> }): Refreshed = coroutineScope {
        val total = java.util.concurrent.atomic.AtomicInteger()
        val done = java.util.concurrent.atomic.AtomicInteger()
        val parts = services(env).filter { only == null || it.id == only }.map { p -> async { refresh(env, p, now, total) { onStep(done.incrementAndGet(), total.get()) } } }.awaitAll()
        Refreshed(parts.sumOf { it.read }, parts.flatMap { it.failed }, parts.sumOf { it.later })
    }

    private suspend fun refresh(env: Env, p: MusicProvider, now: Long, total: java.util.concurrent.atomic.AtomicInteger, onOne: () -> Unit): Refreshed {
        val failed = ArrayList<Pair<String, String>>()
        val own = try {
            val all = withContext(MusicProvider.FreshRead) { p.playlists(env) }
            // A playlist deleted there is not looked in any more; an empty answer proves nothing.
            if (all.isNotEmpty()) forget(env, p, all)
            p.libraryEntries(env, asTarget = false).filter { it.id !in NOT_SONGS } + all.filter { mine(it, p) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Refreshed(0, listOf(p.label(env) to (e.message ?: e.javaClass.simpleName)), 0)
        }
        val at = own.associate { l -> l.id to file(env, p.id, l.id).let { if (SongFile.head(it) != null) it.lastModified() else 0L } }
        val due = own.filter { now - at.getValue(it.id) >= JUST_READ }.sortedBy { at.getValue(it.id) }
        total.addAndGet(due.size)
        var read = 0
        var later = 0
        var inRow = 0
        val before = if (p.serviceId == YOUTUBE) QuotaMeter.used(env.store.data, YOUTUBE) else 0
        for ((i, l) in due.withIndex()) {
            if (p.serviceId == YOUTUBE) {
                val used = QuotaMeter.used(env.store.data, YOUTUBE)
                if (used - before + pages(l) > YOUTUBE_SHARE || used + pages(l) > QuotaMeter.YOUTUBE_DAILY / 2) { later = due.size - i; break }
            }
            try {
                val songs = withContext(MusicProvider.FreshRead) { p.tracks(env, l.id) }
                // Given empty where the service counts songs, or where there were some: the copy there is says more.
                val had = SongFile.head(file(env, p.id, l.id))?.count ?: 0
                if (songs.isNotEmpty() || (l.trackCount <= 0 && had == 0)) note(env, p.id, l.id, l.name, songs, own = true, now = now)
                read++; inRow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += "${l.name} (${p.label(env)})" to (e.message ?: e.javaClass.simpleName)
                // The service wants a pause, or nothing works there now: no more questions.
                if (++inRow >= 3 || (e as? ProviderException)?.code == 429) { failed += due.drop(i + 1).map { "${it.name} (${p.label(env)})" to (e.message ?: "") }; break }
            } finally {
                onOne()
            }
        }
        return Refreshed(read, failed, later)
    }

    /** A dated backup is not a playlist of the user's; nor is somebody else's that they follow. */
    private fun mine(l: Playlist, p: MusicProvider): Boolean = l.ownedByMe && l.id !in NOT_SONGS && !(p is LocalFilesProvider && LocalFilesProvider.isBackup(l.id))

    private fun forget(env: Env, p: MusicProvider, all: List<Playlist>) {
        val there = all.associateBy { it.id }
        synchronized(lock(env)) {
            files(env).forEach { f ->
                val h = SongFile.head(f) ?: return@forEach
                if (h.provider != p.id || MusicProvider.isLibrary(h.playlistId)) return@forEach
                val l = there[h.playlistId]
                if (l == null && h.own == true) f.delete()
                else if (l != null && l.ownedByMe != h.own) SongFile.rename(f, h.copy(own = l.ownedByMe), f.lastModified())
            }
        }
    }

    private fun pages(l: Playlist): Long = (if (l.trackCount > 0) (l.trackCount + 49) / 50 else 4) * QuotaMeter.COST_LIST

    /** What a reading would take of YouTube's day, by the copies there are; 0 without YouTube. */
    fun youtubeCost(env: Env): Long = if (services(env).none { it.serviceId == YOUTUBE }) 0 else
        minOf(YOUTUBE_SHARE, lists(env).filter { Providers.byId(it.provider)?.serviceId == YOUTUBE }.sumOf { (it.count + 49L) / 50 + 1 })

    // ------------------------------------------------------------------ taking it out

    /**
     * What taking the song out of a playlist means now, read again there. [entry]: the song as it stands there,
     * null when it is no longer there. [copies]: how many times the playlist has it, all of which go where [all].
     * [putBack]: the syncs that may put it in again at their next run; [reach]: those that take the
     * removal to other playlists. [problem]: why it cannot be done, in words.
     */
    data class Removal(
        val list: Known, val entry: Track?, val position: Int, val copies: Int, val all: Boolean,
        val putBack: List<String>, val reach: List<String>, val problem: String? = null,
    )

    suspend fun removal(env: Env, provider: String, playlistId: String, track: Track, position: Int = 0): Removal = lookAgain(env, provider, playlistId, track, position).first

    /** [removal], and the playlist's songs as they were read for it. */
    private suspend fun lookAgain(env: Env, provider: String, playlistId: String, track: Track, position: Int): Pair<Removal, List<Track>> {
        val p = provider(env, provider)
        val had = copyOf(env, provider, playlistId)
        val name = had?.name ?: playlistId
        val known = had?.count ?: 0
        val read = WholeListing.read(env, p, playlistId, known)
        val shown = Known(provider, playlistId, read.entry?.name ?: name, read.tracks.size, if (MusicProvider.isLibrary(playlistId)) true else read.entry?.ownedByMe, System.currentTimeMillis())
        fun no(why: String?) = Removal(shown, null, 0, 0, false, emptyList(), emptyList(), why) to read.tracks
        if (read.gone) return no(env.text("finder_list_gone", name, p.label(env)))
        if (read.whole) note(env, provider, playlistId, shown.name, read.tracks, shown.own)
        val at = positions(read.tracks, track)
        if (at.isEmpty()) return no(if (read.whole) null else env.text("finder_short", p.label(env), read.tracks.size, maxOf(read.shortOf, known, read.tracks.size)))
        val library = MusicProvider.isLibrary(playlistId)
        val can = p.canWrite && p.canRemoveTracks && (if (library) p.supportsLibrary(playlistId, asTarget = true) else read.entry?.ownedByMe == true)
        // The copy the user pointed at: the nearest to where it stood.
        val i = at.minBy { kotlin.math.abs(it + 1 - position) }
        val syncs = syncsOf(env, provider, playlistId)
        return Removal(
            shown, read.tracks[i], i + 1, at.size, all = at.size > 1 && !p.removesSingleEntry, putBack = syncs.first, reach = syncs.second,
            problem = if (can) null else env.text("finder_not_yours", shown.name),
        ) to read.tracks
    }

    /** Where [track] stands in [there]: by its id; by what it is where the service gave it another one since. */
    private fun positions(there: List<Track>, track: Track): List<Int> {
        val same = there.indices.filter { there[it].id == track.id && there[it].kind == track.kind }
        if (same.isNotEmpty()) return same
        val set = SongSet(listOf(track), ids = false)
        return there.indices.filter { there[it] in set }.let { l -> l.filter { there[it].id == there[l[0]].id } }
    }

    /** The syncs that write here from a list the song may still be in, and those that carry what is taken out of here to others. */
    private fun syncsOf(env: Env, provider: String, playlistId: String): Pair<List<String>, List<String>> {
        val key = TargetLocks.key(PlaylistRef(provider, playlistId))
        fun here(r: PlaylistRef) = TargetLocks.key(r) == key
        val syncs = env.store.data.syncs.filter { it.enabled && !it.starsOnly && (here(it.source) || here(it.target)) }
        // In a two-way pair with removals, or a list shared between devices and people, a removal here is a removal there.
        val shared = { r: PlaylistRef -> r.provider == SharedProvider.ID }
        val reach = syncs.filter { j -> !j.archive && (j.twoWayRemovals || shared(j.target) || shared(j.source) || (here(j.source) && j.mirrorRemovals)) }
        val back = syncs.filter { it !in reach && (here(it.target) || it.linkedJobId != null) }
        return back.map { it.name }.distinct() to reach.map { it.name }.distinct()
    }

    /**
     * Takes that one song out of the playlist, which is read once more: between the question and the answer it may
     * have changed. False when it was no longer there. [position] as [removal] gave it.
     */
    suspend fun remove(env: Env, provider: String, playlistId: String, track: Track, position: Int): Boolean = holding(env, provider, playlistId) {
        val (now, before) = lookAgain(env, provider, playlistId, track, position)
        now.problem?.let { throw ProviderException(it) }
        val entry = now.entry ?: return@holding false
        val p = provider(env, provider)
        // The way back: the time machine has it as it was.
        PlaylistHistory.record(env, p, playlistId, now.list.name, before, own = true)
        if (entry.id in p.removeTracksReportingKept(env, playlistId, listOf(entry))) throw ProviderException(env.text("removal_still_listed", p.label(env)))
        val after = if (now.all) before.filter { it.id != entry.id } else before.filterIndexed { i, _ -> i != now.position - 1 }
        PlaylistHistory.settle()
        note(env, provider, playlistId, now.list.name, after, now.list.own)
        true
    }

    // ------------------------------------------------------------------ adding it

    /** What would be added to a playlist: [track], the song as that service has it (null: not found), unless the playlist has it [already]. */
    data class Adding(val list: Known, val track: Track?, val already: Boolean, val problem: String? = null)

    /**
     * [song], found on [provider], for one of its playlists: the one another playlist of the same service
     * has (nothing is searched, and YouTube's searches are few), else the service's own best answer, only
     * when it is a sure one.
     */
    suspend fun adding(env: Env, provider: String, playlistId: String, song: Track, from: String): Adding {
        val p = provider(env, provider)
        val read = WholeListing.read(env, p, playlistId, copyOf(env, provider, playlistId)?.count ?: 0, certain = true)
        val library = MusicProvider.isLibrary(playlistId)
        val name = read.entry?.name ?: copyOf(env, provider, playlistId)?.name ?: playlistId
        val list = Known(provider, playlistId, name, read.tracks.size, if (library) true else read.entry?.ownedByMe, System.currentTimeMillis())
        if (read.gone) return Adding(list, null, false, env.text("finder_list_gone", name, p.label(env)))
        if (read.whole) note(env, provider, playlistId, name, read.tracks, list.own)
        if (!p.canWrite || (if (library) !p.supportsLibrary(playlistId, asTarget = true) else read.entry?.ownedByMe != true)) return Adding(list, null, false, env.text("finder_not_yours", name))
        val here = FileStore.family(provider)
        val same = version(song)
        val t = if (FileStore.family(from) == here) song
            else where(env, song).songs.firstOrNull { it.key == songKey(song) }?.places?.firstOrNull { FileStore.family(it.list.provider) == here && version(it.track) == same }?.track
                ?: Matcher.bestScored(song, p.searchFor(env, song, playlistId), com.xlollx.songport.model.MatchPolicy().reviewThreshold)?.track
        val already = (t != null && read.tracks.any { it.id == t.id }) || song in SongSet(read.tracks, ids = FileStore.family(from) == here)
        // It may be among the songs the service did not list: added now, it could be there twice.
        val short = if (already || read.shortOf == 0) null else env.text("finder_short", p.label(env), read.tracks.size, read.shortOf)
        return Adding(list, t, already, short)
    }

    /** Adds [track], as [adding] found it, unless it is there by now; false then. */
    suspend fun add(env: Env, provider: String, playlistId: String, track: Track): Boolean = holding(env, provider, playlistId) {
        val p = provider(env, provider)
        val before = withContext(MusicProvider.FreshRead) { p.tracks(env, playlistId) }
        if (before.any { it.id == track.id }) return@holding false
        val (added, failed) = LibraryTools.addInOrder(env, p, playlistId, listOf(p.rehydrate(track)), {}, before)
        if (added == 0) throw ProviderException(failed.firstOrNull() ?: env.text("error_generic"))
        copyOf(env, provider, playlistId)?.let { note(env, provider, playlistId, it.name, if (MusicProvider.isLibrary(playlistId)) listOf(track) + before else before + track, it.own) }
        true
    }

    /** The song [id] of the copy there is of a playlist, the one nearest to [position]: what a page or a script names by its id. Null when the copy has none. Reads a file. */
    fun entry(env: Env, provider: String, playlistId: String, id: String, position: Int = 0): Track? =
        SongFile.read(file(env, provider, playlistId))?.second?.withIndex()?.filter { it.value.id == id }?.minByOrNull { kotlin.math.abs(it.index + 1 - position) }?.value

    /** [track] was added to a playlist from another page: the copy there is of it has it too. Reads and writes a file. */
    fun added(env: Env, provider: String, playlistId: String, track: Track) {
        val (head, songs) = SongFile.read(file(env, provider, playlistId)) ?: return
        note(env, provider, playlistId, head.name, if (MusicProvider.isLibrary(playlistId)) listOf(track) + songs else songs + track, head.own, file(env, provider, playlistId).lastModified())
    }

    private fun copyOf(env: Env, provider: String, playlistId: String): Known? = file(env, provider, playlistId).let { f -> SongFile.head(f)?.let { known(f, it) } }

    private fun provider(env: Env, id: String): MusicProvider {
        val p = Providers.byId(id) ?: throw ProviderException(env.text("error_not_connected", id))
        if (p.requiresAuth && !p.isConnected(env)) throw ProviderException(env.text("error_not_connected", p.label(env)))
        return p
    }

    /** One writer at a time, here and on the devices that agree through the server, as for a sync. */
    private suspend fun <T> holding(env: Env, provider: String, playlistId: String, block: suspend () -> T): T {
        val keys = listOfNotNull(TargetLocks.key(PlaylistRef(provider, playlistId)))
        TargetLocks.lockRun(keys)?.let { throw ProviderException(env.text("note_running_elsewhere", it.holder)) }
        try {
            val coordinator = env.targetCoordinator
            return if (coordinator == null) block() else coordinator.holding(keys) { block() }
        } finally {
            TargetLocks.unlockRun(keys)
        }
    }
}
