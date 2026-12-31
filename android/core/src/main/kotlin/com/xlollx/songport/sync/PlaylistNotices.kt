package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What happened to the user's playlists without Trackhop doing it: one list, one page and one notice a
 * day for all of it. Whoever finds something calls [put] and is done; the platform's daily look tells
 * what was not told yet ([notice], [markTold]), and the page marks it seen ([markSeen]).
 *
 * One small file in the person's own data folder ([FILE]), so on a server for several people each sees
 * only their own. At most [MAX] entries, [KEEP_DAYS] days after the last time they were put, with the
 * first [MAX_SONGS] songs of each list and only the number of the others. Not in any backup: it is
 * about what this device has read, and what still holds is found again.
 *
 * No playlist or song name goes to the log from here: only how many.
 */
object PlaylistNotices {
    const val FILE = "playlist-notices.json"
    const val KEEP_DAYS = 60
    const val MAX = 200
    /** Songs kept in full in each list of an entry. */
    const val MAX_SONGS = 50
    /** Songs kept in full in the whole file: past it the oldest entries go. */
    private const val MAX_IN_ALL = 4_000
    /** Of the songs past [MAX_SONGS] only a short mark is kept, so that putting them again is not news. */
    private const val MAX_MARKS = 5_000
    /** The notice's lines: the playlists named before "and N more". */
    const val MAX_LINES = 8
    /** When the day's notice is given, and the hours when none is. */
    const val HOUR = 10
    private const val DAY_FROM = 8
    private const val DAY_TO = 22
    private const val DAY = 24 * 60 * 60_000L

    /**
     * [state]: how the playlist is until something is done about it. Put again, it is the same entry,
     * and only songs not in it yet are news. The others are things that happened: once seen, what comes
     * next is an entry of its own.
     */
    enum class Kind(val state: Boolean) {
        /** Songs that came and went in a playlist the user keeps an eye on. */
        WATCHED(false),
        /** Songs the service put in the place of the ones that were chosen: [Entry.pairs]. */
        SWAPPED(true),
        /** Songs that are no longer there, or no longer play: [Entry.went]. */
        GONE(true),
        /** What changed in a playlist since it was last sent by link ([LinkUpdates]): put again, it is what there is to tell now. */
        SENT(true),
        /** Playlists that came to a folder kept in sync ([FolderSyncs]) and got a sync each: [Entry.came], as titles. The entry's playlist is the folder. */
        FOLDER(false),
        /** Playlists of such a folder that wait for a yes, too many to start by themselves: [Entry.came] too. */
        FOLDER_ASK(true),
        /** Songs that did not play, kept or taken out by the person, and play again ([PlaysAgain]): [Entry.pairs], each asked about. */
        AGAIN(true);

        val key: String get() = name.lowercase()
        companion object { fun of(key: String?): Kind? = entries.firstOrNull { it.key == key?.lowercase() } }
    }

    /** [Pair.why] of a swap nobody can tell the author of, the service or a person: on the page, never in a notice. */
    const val UNSURE = "unsure"

    /** One song swapped for another by the service, at [index] of the playlist (-1: not known). [why]: how it is known, a short code. */
    @Serializable
    data class Pair(val was: Track, val now: Track, val index: Int = -1, val why: String = "")

    @Serializable
    data class Counts(val came: Int = 0, val went: Int = 0, val pairs: Int = 0) {
        val total: Int get() = came + went + pairs
    }

    @Serializable
    data class Entry(
        val id: String,
        val kind: Kind,
        val provider: String,
        val playlistId: String,
        val name: String,
        /** When its last news was put. */
        val at: Long,
        val came: List<Track> = emptyList(),
        val went: List<Track> = emptyList(),
        val pairs: List<Pair> = emptyList(),
        /** The songs past the first [MAX_SONGS] of each list, as marks. */
        val rest: List<String> = emptyList(),
        /** Of all these songs, the ones no notice has told yet. */
        val fresh: Counts = Counts(),
        /** The user opened the page with it. */
        val seen: Boolean = false,
        /** The last time it was put, news or not. */
        val kept: Long = at,
    ) {
        val told: Boolean get() = fresh.total == 0
        /** How many songs in all, the ones not kept in full too. */
        val counts: Counts get() = Counts(came.size + more('c'), went.size + more('w'), pairs.size + more('p'))
        /** The swapped songs, or those that play again, no notice has told yet: the newest are first. */
        val news: List<Pair> get() = pairs.filter { it.why != UNSURE }.take(fresh.pairs)
        fun more(list: Char): Int = rest.count { it[0] == list }
        fun of(kind: Kind, provider: String, playlistId: String) = this.kind == kind && this.provider == provider && this.playlistId == playlistId
    }

    /** The one notice for all of [ids]. */
    data class Notice(val title: String, val lines: List<String>, val ids: List<String>) {
        val text: String get() = lines.joinToString("\n")
    }

    /** Something was put: the platform sees to it that the day's look is there. */
    @Volatile var onPut: ((Env) -> Unit)? = null

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    private val _changes = MutableStateFlow(0L)
    /** Moves at every change, for a page that is open. */
    val changes: StateFlow<Long> get() = _changes

    // ------------------------------------------------------------------ the list

    /** Newest first. Reads a file: not on the main thread. */
    fun entries(env: Env, now: Long = System.currentTimeMillis()): List<Entry> = synchronized(lock(env)) { prune(load(env), now) }

    fun entry(env: Env, id: String): Entry? = entries(env).firstOrNull { it.id == id }

    /**
     * Something about a playlist. Joins what is already there for it and [kind]: a song already in it is
     * not news a second time, one that is not makes the entry new again.
     */
    fun put(
        env: Env, kind: Kind, provider: String, playlistId: String, name: String,
        came: List<Track> = emptyList(), went: List<Track> = emptyList(), pairs: List<Pair> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ) {
        if (came.isEmpty() && went.isEmpty() && pairs.isEmpty()) return
        change(env, now) { all ->
            val old = all.firstOrNull { it.of(kind, provider, playlistId) && (kind.state || !it.seen) }
            val base = old ?: Entry(UUID.randomUUID().toString().take(13), kind, provider, playlistId, name, now)
            val next = joined(base, name, came, went, pairs, now)
            if (next == old) all else listOfNotNull(next) + all.filter { it !== old }
        }
        runCatching { onPut?.invoke(env) }
    }

    /**
     * Songs dropped from an entry of [kind] and true again because the person undid what they had done: back in
     * it, and no news: nobody is told what they did themselves.
     */
    fun restore(env: Env, kind: Kind, provider: String, playlistId: String, name: String, went: List<Track>, pairs: List<Pair> = emptyList(), now: Long = System.currentTimeMillis()) {
        if (went.isEmpty() && pairs.isEmpty()) return
        change(env, now) { all ->
            val old = all.firstOrNull { it.of(kind, provider, playlistId) }
            val base = old ?: Entry(UUID.randomUUID().toString().take(13), kind, provider, playlistId, name, now)
            val next = joined(base, name, emptyList(), went, pairs, now)?.copy(fresh = old?.fresh ?: Counts(), seen = old?.seen ?: true, at = old?.at ?: now)
            listOfNotNull(next) + all.filter { it !== old }
        }
    }

    /** One song done with ([songId]: for a swapped one, the id of the song that was): it leaves its entry, and an entry with nothing left goes. [why]: only a pair known in that way ([Pair.why]). */
    fun drop(env: Env, kind: Kind, provider: String, playlistId: String, songId: String, why: String? = null) = change(env) { all ->
        all.mapNotNull { e ->
            if (!e.of(kind, provider, playlistId)) e else {
                val left = e.copy(
                    came = e.came.filter { it.id != songId }, went = e.went.filter { it.id != songId }, pairs = e.pairs.filter { it.was.id != songId || why != null && it.why != why },
                    rest = e.rest - mark('c', songId) - mark('w', songId),
                )
                left.copy(fresh = least(left)).takeIf { it.counts.total > 0 }
            }
        }
    }

    fun remove(env: Env, id: String) = change(env) { all -> all.filter { it.id != id } }

    /** A playlist nobody follows any more ([kind]): what was said of it goes. */
    fun remove(env: Env, kind: Kind, provider: String, playlistId: String) = change(env) { all -> all.filter { !it.of(kind, provider, playlistId) } }

    /** The user has the page open on them ([ids] null: all): seen, and not told any more. */
    fun markSeen(env: Env, ids: Collection<String>? = null) = change(env) { all ->
        all.map { if ((ids == null || it.id in ids) && !(it.seen && it.told)) it.copy(seen = true, fresh = Counts()) else it }
    }

    // ------------------------------------------------------------------ the notice

    /** Whether the user wants to be told of [kind]; the page shows it either way. */
    fun wanted(env: Env, kind: Kind): Boolean = env.store.data.settings.let { s ->
        when (kind) {
            Kind.WATCHED -> s.watchNotices
            // The weekly look for songs that no longer play, as it was before this list: who had it on keeps it on.
            Kind.SWAPPED, Kind.GONE -> s.unplayableCheck
            // Chosen for each link.
            Kind.SENT -> true
            // Asked for when the folder was chosen: "told to the person" is part of it.
            Kind.FOLDER, Kind.FOLDER_ASK -> true
            Kind.AGAIN -> s.playsAgain
        }
    }

    fun untold(env: Env, now: Long = System.currentTimeMillis()): List<Entry> = entries(env, now).filter { !it.told && wanted(env, it.kind) }

    fun markTold(env: Env, ids: Collection<String>) = change(env) { all -> all.map { if (it.id in ids && !it.told) it.copy(fresh = Counts()) else it } }

    /** The one notice for everything not told yet, or null. Give it, then [markTold] its ids. */
    fun notice(env: Env, now: Long = System.currentTimeMillis()): Notice? = notice(env, untold(env, now))

    /** "Marta's Indie: 3 new, 1 gone", a line for each playlist; one alone gives the notice its title. */
    fun notice(env: Env, of: List<Entry>): Notice? {
        val list = of.filter { !it.told }.ifEmpty { return null }
        // The same playlist watched and with songs gone: one line, not two.
        val per = list.groupBy { it.provider to it.playlistId }.values.map { l ->
            // Watched and sent by link too: the same songs, said once.
            val told = Kind.entries.filter { k -> k != Kind.SENT || l.none { it.kind == Kind.WATCHED } }.flatMap { k -> l.filter { it.kind == k }.flatMap { words(env, k, it.fresh) } }.joinToString(", ")
            l[0].name to if (l.any { it.kind == Kind.SENT }) env.text("linkup_ask", told) else told
        }
        val ids = list.map { it.id }
        // Songs that play again, and nothing else to tell: what is asked, in full.
        list.singleOrNull()?.takeIf { it.kind == Kind.AGAIN }?.let { return Notice(env.text("notices_kind_again"), PlaysAgain.words(env, it, it.news), ids) }
        per.singleOrNull()?.let { (name, what) -> return Notice(name, listOf(what), ids) }
        val lines = per.take(MAX_LINES).map { (name, what) -> env.text("notices_line", name, what) }
        val more = per.size - lines.size
        return Notice(env.text("notices_title"), if (more > 0) lines + env.text("notices_more", more) else lines, ids)
    }

    /** What happened, in a few words for each kind: "3 new", "1 gone"; "2 songs are not the ones you chose"; "1 song is no longer there". */
    fun words(env: Env, kind: Kind, n: Counts): List<String> = when (kind) {
        Kind.WATCHED -> listOf("notices_new" to n.came, "notices_went" to n.went)
        Kind.SWAPPED -> listOf("notices_swapped" to n.pairs)
        Kind.GONE -> listOf("notices_gone" to n.went)
        Kind.SENT -> listOf("notices_new" to n.came, "notices_went" to n.went)
        Kind.FOLDER -> listOf("folder_new" to n.came)
        Kind.FOLDER_ASK -> listOf("folder_wait" to n.came)
        Kind.AGAIN -> listOf("notices_again" to n.pairs)
    }.filter { it.second > 0 }.map { (name, count) -> env.plural(name, count, count) }

    /** Nobody is told anything at night: it waits for the morning. */
    fun night(now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean = Instant.ofEpochMilli(now).atZone(zone).hour.let { it < DAY_FROM || it >= DAY_TO }

    /** The next [HOUR] o'clock after [now]. */
    fun nextTelling(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val today = t.toLocalDate().atTime(HOUR, 0).atZone(zone)
        return (if (today.isAfter(t)) today else t.toLocalDate().plusDays(1).atTime(HOUR, 0).atZone(zone)).toInstant().toEpochMilli()
    }

    // ------------------------------------------------------------------ joining

    internal fun mark(list: Char, id: String) = list + Integer.toHexString(id.hashCode())
    private fun key(p: Pair) = p.was.id + "\n" + p.now.id
    /** Never more songs to tell than there are. */
    private fun least(e: Entry): Counts = e.counts.let { n ->
        Counts(minOf(e.fresh.came, n.came), minOf(e.fresh.went, n.went), minOf(e.fresh.pairs, n.pairs - e.pairs.count { it.why == UNSURE }))
    }

    /** [e] with these songs too; the same [e] when it knew them all, null when what came has gone again and nothing is left. */
    private fun joined(e: Entry, name: String, came: List<Track>, went: List<Track>, pairs: List<Pair>, now: Long): Entry? {
        var rest = e.rest
        fun <T> fresh(list: Char, given: List<T>, there: List<T>, key: (T) -> String): List<T> {
            val known = there.mapTo(HashSet(), key)
            val marks = rest.toHashSet()
            return given.distinctBy(key).filter { key(it) !in known && mark(list, key(it)) !in marks }
        }
        var newCame = fresh('c', came, e.came) { it.id }
        var newWent = fresh('w', went, e.went) { it.id }
        val newPairs = fresh('p', pairs, e.pairs, ::key)
        var oldCame = e.came
        var oldWent = e.went
        if (!e.kind.state) {
            // Came since the last look the user saw, and gone again (or the reverse): nothing to tell of it.
            fun undone(list: Char, there: List<Track>, now: List<Track>): Set<String> {
                val known = there.mapTo(HashSet()) { mark(list, it.id) }.apply { addAll(rest) }
                return now.map { it.id }.filterTo(HashSet()) { mark(list, it) in known }
            }
            val undone = undone('c', oldCame, newWent)
            val back = undone('w', oldWent, newCame)
            newWent = newWent.filter { it.id !in undone }
            newCame = newCame.filter { it.id !in back }
            oldCame = oldCame.filter { it.id !in undone }
            oldWent = oldWent.filter { it.id !in back }
            rest = rest - undone.mapTo(HashSet()) { mark('c', it) } - back.mapTo(HashSet()) { mark('w', it) }
        }
        val sure = newPairs.count { it.why != UNSURE }
        val news = newCame.isNotEmpty() || newWent.isNotEmpty() || sure > 0
        val undid = newPairs.size != sure || oldCame.size != e.came.size || oldWent.size != e.went.size || rest.size != e.rest.size
        // Put again as it was: only that it still holds, once a day.
        if (!news && !undid) return if (now - e.kept < DAY && name == e.name) e else e.copy(name = name, kept = now)
        fun <T> kept(list: Char, all: List<T>, key: (T) -> String): List<T> {
            rest = all.drop(MAX_SONGS).map { mark(list, key(it)) } + rest
            return all.take(MAX_SONGS)
        }
        val next = e.copy(
            name = name, at = if (news) now else e.at, kept = now, seen = e.seen && !news,
            came = kept('c', newCame + oldCame) { it.id }.map(::slim), went = kept('w', newWent + oldWent) { it.id }.map(::slim),
            pairs = kept('p', newPairs + e.pairs, ::key).map { it.copy(was = slim(it.was), now = slim(it.now)) },
            rest = rest.distinct().take(MAX_MARKS),
            fresh = Counts(e.fresh.came + newCame.size, e.fresh.went + newWent.size, e.fresh.pairs + sure),
        )
        return next.copy(fresh = least(next)).takeIf { it.counts.total > 0 }
    }

    /** Only what a row shows and what putting a song back needs. */
    internal fun slim(t: Track) = Track(id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, isrc = t.isrc, uri = t.uri, explicit = t.explicit, addedAt = t.addedAt)

    // ------------------------------------------------------------------ the file

    private fun file(env: Env) = File(env.dataDir, FILE)

    /** One entry that cannot be read (of a newer version, damaged) leaves the others. */
    private fun load(env: Env): List<Entry> = runCatching {
        val f = file(env)
        if (!f.isFile) emptyList() else json.parseToJsonElement(f.readText()).jsonObject["entries"]!!.jsonArray
            .mapNotNull { e -> runCatching { json.decodeFromJsonElement(Entry.serializer(), e) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun prune(l: List<Entry>, now: Long): List<Entry> {
        var songs = 0
        return l.filter { now - it.kept < KEEP_DAYS * DAY }.sortedByDescending { it.at }.take(MAX)
            .filterIndexed { i, e -> songs += e.came.size + e.went.size + e.pairs.size * 2; i == 0 || songs <= MAX_IN_ALL }
    }

    private fun change(env: Env, now: Long = System.currentTimeMillis(), f: (List<Entry>) -> List<Entry>) {
        val moved = synchronized(lock(env)) {
            val before = load(env)
            val next = prune(f(before), now)
            if (next == before) false else {
                runCatching { AtomicFiles.write(file(env), JsonObject(mapOf("entries" to JsonArray(next.map { json.encodeToJsonElement(Entry.serializer(), it) }))).toString()) }
                    .onFailure { env.log("notices", "could not be saved: ${it.javaClass.simpleName}") }.isSuccess
            }
        }
        if (moved) _changes.value++
    }
}
