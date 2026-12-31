package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.SharedProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * How each playlist was, written down as it is read: every listing a sync, a backup or a copy before a
 * big sync reads whole is compared with the last one known, and a change is kept as one more dated
 * version. No request is made for it. What the time machine ([TimeMachine]) shows, beside the copies
 * and backups that were already there.
 *
 * One small file per playlist: its songs once, the newest order, and for each older version only how
 * it differs from the one after it ([encode]). Kept: every change of the last two days, then the last
 * version of each day, after a month of each week, for as long as the setting says
 * ([com.xlollx.songport.data.Settings.historyDays], 0 = off), and never more than [room] in all: past it the
 * oldest versions go, and [Room] says so to who reads the page.
 *
 * Written by one thread of its own ([record] only hands the listing over), so that no sync waits for it
 * and no two of them wait for each other; whoever reads waits for what was handed over before ([settle]).
 *
 * A listing known to be short is never written by those who read it. An empty one over a playlist that
 * had songs is believed only when the playlist is still empty a day later ([EMPTY_BELIEVED_MS]).
 */
object PlaylistHistory {
    const val DEFAULT_DAYS = 90
    /** The choices offered for how far back it goes, in days; 0 turns it off (what is there goes). */
    val DAY_CHOICES = listOf(0, 30, 90, 365)
    /** Two days of fifty changes each, a month of days and a year of weeks. */
    const val MAX_VERSIONS = 200
    /**
     * All the files together; past it the oldest versions go first, the biggest file's first. A playlist of
     * 1,000 songs that changes every day takes about 140 KB for 90 days and 350 KB for a year (ten new songs a day): room for a hundred.
     */
    const val MAX_BYTES = 20L * 1024 * 1024
    const val MAX_BYTES_YEAR = 60L * 1024 * 1024
    /** A limit of its own for a test. */
    @Volatile internal var maxBytes: Long? = null
    fun room(env: Env): Long = maxBytes ?: if (days(env) > 90) MAX_BYTES_YEAR else MAX_BYTES
    /** About what one version of a playlist takes, for each song. */
    private const val SONG_BYTES = 75L
    const val EMPTY_BELIEVED_MS = 24 * 60 * 60_000L
    private const val DAY = 24 * 60 * 60_000L
    private const val DIR = "playlist-history"

    /** One version: when it was first read so, how many songs, and what came and went since the version before it (0 for the oldest). */
    @Serializable
    data class Version(
        val at: Long, val count: Int, val came: Int = 0, val went: Int = 0,
        /** For the liked songs and the like, which every account has under one id: the account it was read from. */
        val account: String = "",
        /** Songs the service counted there and did not list: with any, nothing is taken out of the playlist by this version ([TimeMachine.plan]). */
        val unread: Int = 0,
    )

    /** What the list of playlists shows, kept beside the songs so that nothing has to read them. */
    @Serializable
    data class Head(
        val provider: String,
        val playlistId: String,
        val name: String,
        /** The service's name when it was last read (a service may be gone since). */
        val service: String,
        /** The oldest first. */
        val versions: List<Version>,
        /** The newest listing summed up: an unchanged playlist is not opened. */
        val sum: String = "",
        /** When it was first read empty, while the newest version has songs; 0 = not. */
        val emptySince: Long = 0,
        /** Its older versions were dropped for lack of room, not for their age. */
        val cut: Boolean = false,
    ) {
        val newest: Version? get() = versions.lastOrNull()
    }

    /**
     * [songs]: every song of every version, once. [times]: the versions, the oldest first; [lists]: each
     * one's songs, the newest first, as [encode] writes them against the version after it.
     */
    @Serializable
    internal data class Body(val songs: List<Track> = emptyList(), val times: List<Long> = emptyList(), val lists: List<List<Int>> = emptyList())

    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    /** One lock for all the files of a folder: a write may have to thin out other playlists' files too. */
    private val locks = ConcurrentHashMap<String, Any>()

    fun dir(env: Env): File = File(env.dataDir, DIR)
    /** A service's own id may hold anything: the files are named by a digest of it. */
    internal fun key(provider: String, playlistId: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$provider|$playlistId".toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    private fun headFile(env: Env, key: String) = File(dir(env), "$key.json")
    private fun bodyFile(env: Env, key: String) = File(dir(env), "$key.json.gz")
    /** What [SongSwaps] keeps beside them, in a file of its own: a version of Trackhop that does not know it reads the others as they are. */
    private fun marksFile(env: Env, key: String) = File(dir(env), "$key.marks")
    internal fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }

    /** The user's own files in a Spotify playlist: no catalogue has them and no service takes them back. */
    fun ownFile(trackId: String): Boolean = OwnFiles.isOwn(trackId)
    internal fun listed(t: Track): Boolean = t.id.isNotBlank() && !ownFile(t.id)

    fun days(env: Env): Int = env.store.data.settings.historyDays.coerceAtLeast(0)

    /** How far back it goes from now on, one of [DAY_CHOICES]; 0 also deletes what is there. */
    fun setDays(env: Env, days: Int) {
        env.store.updateSettings { it.copy(historyDays = days) }
        if (days == 0) clear(env)
    }

    /** A service's playlists are followed; File playlists, a shared list and "recently played" (new at every listen) are not. */
    fun followed(p: MusicProvider, playlistId: String): Boolean =
        p !is LocalFilesProvider && p.id != SharedProvider.ID && !p.linkOnly && playlistId != MusicProvider.RECENT_ID && (p.canWrite || p.requiresAuth)

    // ------------------------------------------------------------------ writing

    private val writer = ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "playlist-history").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.apply { allowCoreThreadTimeOut(true) }
    /** Listings waiting to be written are lists in memory: past this many, who brings one more waits a little. */
    private val places = Semaphore(16)
    private val waiting = AtomicInteger()

    /**
     * [tracks] is what [provider] listed for [playlistId] now, whole. Only handed over here, and written
     * down beside the sync, in the order the listings came. Never fails: a history that cannot be
     * written is a line in the log, and the sync goes on. [own]: the playlist is the person's own, null
     * where who reads it cannot say; what the service changed in it by itself is noted then ([SongSwaps]).
     */
    fun record(env: Env, provider: MusicProvider, playlistId: String, name: String, tracks: List<Track>, now: Long = System.currentTimeMillis(), own: Boolean? = null, unread: Int = 0) {
        if (days(env) == 0 || !followed(provider, playlistId)) return
        fun failed(e: Exception) = env.log("history", "$name: not kept: ${e.message?.take(120) ?: e.javaClass.simpleName}")
        try {
            val songs = tracks.toList()
            val service = provider.label(env)
            val account = if (MusicProvider.isLibrary(playlistId)) runCatching { provider.accountName(env) }.getOrNull().orEmpty() else ""
            val reading = SongSwaps.reading(env, provider, playlistId, name, songs.filter(::listed), own, now)
            later(::failed) { synchronized(lock(env)) { if (days(env) > 0) write(env, provider.id, service, account, playlistId, name, songs, now, reading, own, unread.coerceAtLeast(0)) } }
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** [write] by the thread of its own, in the order it is handed over; what goes wrong there is for [failed]. Thrown: it could not be handed over. [RunCopies] writes here too. */
    internal fun later(failed: (Exception) -> Unit, write: () -> Unit) {
        if (!places.tryAcquire(5, TimeUnit.SECONDS)) return failed(IllegalStateException("too many to write"))
        waiting.incrementAndGet()
        try {
            writer.execute {
                try {
                    write()
                } catch (e: Exception) {
                    failed(e)
                } finally {
                    waiting.decrementAndGet(); places.release()
                }
            }
        } catch (e: Exception) {
            waiting.decrementAndGet(); places.release()
            throw e
        }
    }

    /** Waits until what was handed to [record] so far is written (half a minute at most). */
    fun settle() {
        if (waiting.get() == 0) return
        runCatching { writer.submit {}.get(30, TimeUnit.SECONDS) }
    }

    private fun write(env: Env, provider: String, service: String, account: String, playlistId: String, name: String, tracks: List<Track>, now: Long, reading: SongSwaps.Reading?, own: Boolean?, unread: Int) {
        // The copy "Where is this song?" looks in, with the day it was read.
        if (tracks.isNotEmpty()) SongFinder.note(env, provider, playlistId, name, tracks, own = own, now = now)
        val key = key(provider, playlistId)
        val head = readHead(headFile(env, key))
        val songs = tracks.filter(::listed).map(::kept)
        val sum = sum(songs)
        /** What the service changed by itself since the newest version: looked for while that one is still the newest. A look that fails costs the history nothing. */
        fun swaps(newest: () -> List<Track>) {
            if (reading == null) return
            try {
                SongSwaps.look(env, reading, marksFile(env, key), head?.sum?.takeIf { head.versions.isNotEmpty() }, head?.newest?.at ?: 0, sum, newest)
            } catch (e: Exception) {
                env.log("history", "changes by the service not looked for: ${e.message?.take(120) ?: e.javaClass.simpleName}")
            }
        }
        val shown = name.ifBlank { head?.name ?: playlistId }
        if (head != null && head.versions.isNotEmpty()) {
            if (head.sum == sum) {
                swaps { readBody(bodyFile(env, key))?.let(::decode)?.lastOrNull()?.second.orEmpty() }
                // The same songs, and this time none left out: that version was whole after all.
                val newest = head.versions.last()
                val versions = if (unread < newest.unread) head.versions.dropLast(1) + newest.copy(unread = unread) else head.versions
                if (head.name != shown || head.emptySince != 0L || versions !== head.versions) save(env, key, head.copy(name = shown, emptySince = 0, versions = versions))
                return
            }
            if (songs.isEmpty() && (head.newest?.count ?: 0) > 0) {
                if (head.emptySince == 0L) return save(env, key, head.copy(emptySince = now))
                if (now - head.emptySince < EMPTY_BELIEVED_MS) return
            }
        }
        val old = readBody(bodyFile(env, key))?.let(::decode).orEmpty()
        swaps { old.lastOrNull()?.second.orEmpty() }
        // Two readings in one instant, or a clock set back: the order of the versions is that of the reading.
        val at = maxOf(now, (old.lastOrNull()?.first ?: 0) + 1)
        val all = old + (at to songs)
        val young = thin(all, now, days(env))
        val versions = young.takeLast(MAX_VERSIONS)
        val text = gzip(json.encodeToString(Body.serializer(), encode(versions)))
        if (old.isEmpty() && !fits(env, text.size.toLong())) { marksFile(env, key).delete(); return noRoom(env, key, shown) }
        AtomicFiles.write(bodyFile(env, key), text)
        val known = head?.versions.orEmpty() + Version(at, songs.size, account = account, unread = unread)
        save(env, key, Head(provider, playlistId, shown, service, describe(versions, known, all.map { it.first }), sum, cut = head?.cut == true || versions.size < young.size))
        if (old.isEmpty()) noRoom(env, key, null)
        shrink(env, key)
    }

    private fun save(env: Env, key: String, h: Head) = AtomicFiles.write(headFile(env, key), json.encodeToString(Head.serializer(), h))

    /** What is kept of a song: what names it and puts it back. Not where it stood, nor when it was added. */
    internal fun kept(t: Track) = Track(
        id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, isrc = t.isrc, uri = t.uri,
        kind = t.kind, explicit = t.explicit, year = t.year, feedUrl = t.feedUrl, itunesId = t.itunesId, isrcDerived = t.isrcDerived, genre = t.genre,
    )

    private fun sum(tracks: List<Track>): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        tracks.forEach { d.update(it.id.toByteArray()); d.update(0) }
        return d.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    /**
     * The versions worth keeping, the oldest first: all of the last two days, and before that the last of
     * each day, once a month old the last of each week; none that was already over [days] ago. The state
     * at the start of that span stays: it answers "how was it then".
     */
    internal fun thin(versions: List<Pair<Long, List<Track>>>, now: Long, days: Int): List<Pair<Long, List<Track>>> {
        val zone = ZoneId.systemDefault()
        fun day(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()
        fun slot(at: Long): String = when {
            now - at < 2 * DAY -> "t$at"
            now - at < 30 * DAY -> "d" + day(at)
            // 1970-01-01 was a Thursday: weeks from Monday.
            else -> "w" + Math.floorDiv(day(at) + 3, 7L)
        }
        val since = now - days * DAY
        val out = ArrayList<Pair<Long, List<Track>>>()
        versions.forEachIndexed { i, v ->
            val next = versions.getOrNull(i + 1)
            if (next == null || (next.first > since && slot(next.first) != slot(v.first))) out += v
        }
        return out
    }

    /**
     * [versions] with what came and went at each. Those of [known] that still follow the version they
     * followed keep their numbers: only the new one, and one whose neighbour was thinned out, are compared.
     * [order]: the times of all the versions there were, the new one included.
     */
    private fun describe(versions: List<Pair<Long, List<Track>>>, known: List<Version>, order: List<Long>): List<Version> {
        val names = SongSet.Names()
        val old = known.associateBy { it.at }
        val before = order.zipWithNext { a, b -> b to a }.toMap()
        return versions.mapIndexed { i, (at, songs) ->
            val account = old[at]?.account.orEmpty()
            val unread = old[at]?.unread ?: 0
            val prev = versions.getOrNull(i - 1) ?: return@mapIndexed Version(at, songs.size, account = account, unread = unread)
            old[at]?.takeIf { at != order.last() && before[at] == prev.first }?.let { return@mapIndexed it }
            val d = SongSet.difference(prev.second, songs, names)
            Version(at, songs.size, d.came.size, d.went.size, account, unread)
        }
    }

    // ------------------------------------------------------------------ the room

    /** What did not fit: playlists whose history was never started, by the file each would have, and their names. */
    @Serializable
    private data class Refused(val names: Map<String, String> = emptyMap())
    private fun refusedFile(env: Env) = File(dir(env), "no-room")
    private fun refused(env: Env): Refused = refusedFile(env).takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Refused.serializer(), it.readText()) }.getOrNull() } ?: Refused()

    /** [name] could not be started for lack of room; null: it is there now. */
    private fun noRoom(env: Env, key: String, name: String?) {
        val was = refused(env)
        if (was.names[key] == name) return
        val next = if (name == null) was.names - key else was.names + (key to name)
        if (next.isEmpty()) refusedFile(env).delete() else AtomicFiles.write(refusedFile(env), json.encodeToString(Refused.serializer(), Refused(next)))
        if (name != null && was.names.isEmpty()) env.log("history", "no more room: $name and other playlists are not followed")
    }

    /** Of the songs [ids] of a playlist, what the versions kept say they were, the newest that says it: a deleted video has lost its name on the service. */
    internal fun songs(env: Env, provider: String, playlistId: String, ids: Set<String>): Map<String, Track> {
        settle()
        val out = HashMap<String, Track>()
        synchronized(lock(env)) { readBody(bodyFile(env, key(provider, playlistId)))?.let(::decode).orEmpty() }.asReversed().forEach { (_, songs) ->
            songs.forEach { t -> if (t.id in ids && t.artists.isNotEmpty() && t.title !in NAMELESS) out.putIfAbsent(t.id, t) }
        }
        return out
    }
    private val NAMELESS = setOf("Deleted video", "Private video")

    private fun bodies(env: Env): List<File> = dir(env).listFiles { f -> f.name.endsWith(".json.gz") && !f.name.startsWith(".") }.orEmpty().toList()
    private fun keyOf(f: File) = f.name.removeSuffix(".json.gz")

    /**
     * Whether one more playlist, of [bytes], can be followed: there must be room for it now, and enough
     * besides one version of each playlist for their changes. Following more would leave all of them with one version
     * and nothing to go back to.
     */
    private fun fits(env: Env, bytes: Long): Boolean {
        val used = bodies(env).sumOf { it.length() } + bytes
        val room = room(env)
        if (used <= room / 2) return true
        return used <= room && heads(env).sumOf { (it.newest?.count ?: 0) * SONG_BYTES } + bytes <= room * 6 / 10
    }

    /** Past [room] in all, the biggest file gives up the older half of its versions, until a tenth is free; [last], just written, goes last. */
    private fun shrink(env: Env, last: String) {
        val room = room(env)
        val files = bodies(env).associateTo(HashMap()) { keyOf(it) to it.length() }
        var used = files.values.sum()
        if (used <= room) return
        while (used > room * 9 / 10 && files.isNotEmpty()) {
            val (key, size) = files.entries.minWith(compareBy({ it.key == last }, { -it.value })).toPair()
            files.remove(key)
            val versions = readBody(bodyFile(env, key))?.let(::decode).orEmpty()
            val head = readHead(headFile(env, key))
            if (head == null || versions.isEmpty()) { delete(env, key); used -= size; continue }
            if (versions.size < 2) continue
            val left = versions.drop(versions.size / 2)
            val text = gzip(json.encodeToString(Body.serializer(), encode(left)))
            AtomicFiles.write(bodyFile(env, key), text)
            save(env, key, head.copy(versions = describe(left, head.versions, versions.map { it.first }), cut = true))
            used += text.size - size
            if (left.size > 1) files[key] = text.size.toLong()
        }
    }

    /** What the page says when not everything fits: [bytes] there is room for, the playlists whose older versions were dropped for it, and those not followed at all. */
    data class Room(val bytes: Long, val cut: List<String>, val refused: List<String>) {
        val full: Boolean get() = cut.isNotEmpty() || refused.isNotEmpty()
    }

    fun full(env: Env): Room {
        settle()
        return Room(room(env), all(env).filter { cutShort(env, it) }.map { it.name }, refused(env).names.values.sorted())
    }

    /** [head] goes back less than the days asked for because there was no room, not because it is new. */
    fun cutShort(env: Env, head: Head, now: Long = System.currentTimeMillis()): Boolean =
        head.cut && (head.versions.firstOrNull()?.at ?: 0) > now - days(env) * DAY

    // ------------------------------------------------------------------ the file

    /**
     * The versions (the oldest first) as the file holds them. The songs once, in the newest order. Each
     * version is pairs of numbers: "this many songs from this place of the version after it", or, with
     * the place below zero, "this many songs from song -place-1 of the list of songs". The newest is
     * written against the list of songs itself, so an ordinary change is a handful of numbers.
     */
    internal fun encode(versions: List<Pair<Long, List<Track>>>): Body {
        val songs = ArrayList<Track>()
        val number = HashMap<String, Int>()
        fun of(t: Track) = number.getOrPut(t.kind + "|" + t.id) { songs += t; songs.size - 1 }
        val newestFirst = versions.asReversed().map { (_, l) -> IntArray(l.size) { of(l[it]) } }
        val lists = newestFirst.mapIndexed { i, l -> runs(l, if (i == 0) IntArray(0) else newestFirst[i - 1], songs.size) }
        return Body(songs, versions.map { it.first }, lists)
    }

    private fun runs(list: IntArray, base: IntArray, songs: Int): List<Int> {
        val place = IntArray(songs) { -1 }
        for (i in base.indices.reversed()) place[base[i]] = i
        val out = ArrayList<Int>()
        var i = 0
        while (i < list.size) {
            val p = place[list[i]]
            var n = 1
            if (p >= 0) while (i + n < list.size && p + n < base.size && base[p + n] == list[i + n]) n++
            else while (i + n < list.size && list[i + n] == list[i] + n && place[list[i + n]] < 0) n++
            out += if (p >= 0) p else -list[i] - 1
            out += n
            i += n
        }
        return out
    }

    internal fun decode(b: Body): List<Pair<Long, List<Track>>> {
        var after = IntArray(0)
        val lists = b.lists.map { runs ->
            val l = ArrayList<Int>()
            for (k in 0 until runs.size - 1 step 2) for (n in 0 until runs[k + 1]) l += if (runs[k] >= 0) after[runs[k] + n] else -runs[k] - 1 + n
            l.toIntArray().also { after = it }
        }
        // The own files a version of an early build may hold are no part of it (see [ownFile]).
        return b.times.zip(lists.asReversed()) { at, l -> at to l.map { b.songs[it] }.filterNot { ownFile(it.id) } }
    }

    internal fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) } }.toByteArray()

    private fun readHead(f: File): Head? = f.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Head.serializer(), it.readText()) }.getOrNull() }

    internal fun readBody(f: File): Body? = f.takeIf { it.isFile }?.let {
        runCatching { GZIPInputStream(it.inputStream()).use { g -> json.decodeFromString(Body.serializer(), g.readBytes().toString(Charsets.UTF_8)) } }.getOrNull()
    }

    // ------------------------------------------------------------------ reading

    private fun heads(env: Env): List<Head> =
        dir(env).listFiles { f -> f.isFile && f.name.endsWith(".json") && !f.name.startsWith(".") }.orEmpty()
            .mapNotNull(::readHead).filter { it.versions.isNotEmpty() && bodyFile(env, key(it.provider, it.playlistId)).isFile }

    /** Every playlist with a history, the one that changed last first. */
    fun all(env: Env): List<Head> { settle(); return heads(env).sortedByDescending { it.newest?.at ?: 0 } }

    fun head(env: Env, provider: String, playlistId: String): Head? { settle(); return readHead(headFile(env, key(provider, playlistId))) }

    /** The versions of [playlistId] with their songs, the oldest first; empty when there are none (or the file cannot be read). */
    fun versions(env: Env, provider: String, playlistId: String): List<Pair<Long, List<Track>>> {
        settle()
        return versionsNow(env, key(provider, playlistId))
    }

    /** [versions] as the files are now, for the thread that writes them: it does not wait for itself. */
    internal fun versionsNow(env: Env, key: String): List<Pair<Long, List<Track>>> =
        readBody(bodyFile(env, key))?.let { runCatching { decode(it) }.getOrNull() }.orEmpty()

    fun delete(env: Env, provider: String, playlistId: String): Boolean {
        settle()
        val runs = RunCopies.delete(env, provider, playlistId)
        return synchronized(lock(env)) { delete(env, key(provider, playlistId)) } || runs
    }

    private fun delete(env: Env, key: String): Boolean {
        val had = bodyFile(env, key).delete()
        marksFile(env, key).delete()
        return headFile(env, key).delete() || had
    }

    /** All of it gone: the setting turned off. */
    fun clear(env: Env) {
        settle()
        synchronized(lock(env)) { dir(env).deleteRecursively() }
        SongFinder.clear(env)
    }

    fun bytes(env: Env): Long { settle(); return dir(env).listFiles().orEmpty().sumOf { it.length() } }
}
