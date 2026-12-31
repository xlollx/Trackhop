package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/**
 * The watched folder (#267): the playlist files of one folder the person chose become File playlists, and a file that
 * changes updates its playlist by the rules of [FileUpdate]. What that page would ask about changes nothing by itself:
 * it is told once, and waits for the person. The folder is only read, and only the files right in it: a [Source] never
 * gives a link, a folder, or anything outside. Off until a folder is chosen.
 */
object FolderWatch {
    /** The folder, as the platform reads it. */
    interface Source {
        /** The files right in the folder; throws when it cannot be read, so that "no files" is never a folder that is away. */
        fun files(): List<Entry>
        fun open(name: String): InputStream
    }

    /** [size] or [modified] below 0: the folder's system does not say. */
    class Entry(val name: String, val size: Long, val modified: Long)

    /** Why a file changes nothing now. */
    enum class Why {
        /** To answer, on the page of the update. */
        TAKEN, ANOTHER, FEWER, CHANGED_HERE,
        /** Nothing to take from the file as it is. */
        EMPTY, CUT_SHORT, UNREADABLE, SEVERAL, TOO_BIG,
        /** Shorter than its playlist, with only the end gone: maybe not whole yet, so read again after [SHORTER_MS]. */
        SHORTER,
        /** The file is no longer there; or its playlist was deleted here. */
        GONE, DELETED;

        val asks: Boolean get() = this in setOf(TAKEN, ANOTHER, FEWER, CHANGED_HERE)
    }

    /**
     * What is remembered of a file. [seen]: its size and date at the last look, unchanged since [since]; [done]: those it was
     * last read at. [id]: the playlist it feeds ("" = none yet), and [version] what that held when the file was last taken in.
     * [missing]: since when it is not there. [shorter]: the songs of a list that lost its end ([Why.SHORTER]), first read so at [shorterAt].
     */
    @Serializable
    data class Seen(
        val seen: String = "", val since: Long = 0, val done: String = "", val id: String = "", val version: String = "",
        val why: Why? = null, val about: String = "", val missing: Long = 0,
        val shorter: String = "", val shorterAt: Long = 0,
    )

    /** [folder]: which one this speaks of. [lost]: since when it cannot be read, [lostTold] once that was said. [more]: files over [MAX_FILES]. */
    @Serializable
    data class State(val folder: String = "", val files: Map<String, Seen> = emptyMap(), val lost: Long = 0, val lostTold: Boolean = false, val more: Int = 0, val at: Long = 0)

    /** What to tell the person; [target] opens the file's question. */
    class Notice(val title: String, val lines: List<String>, val target: NotifTarget) {
        val text: String get() = lines.joinToString("\n")
    }

    /** What a look did. [waiting]: files that changed a moment ago, for the next look. */
    class Result(val added: List<String> = emptyList(), val updated: List<String> = emptyList(), val waiting: Int = 0, val notice: Notice? = null)

    /** A file is read once it has been the same for this long. */
    const val QUIET_MS = 5_000L
    /** A file or the whole folder that is away for less is no news: programs write a file anew, network folders come and go. */
    const val AWAY_MS = 10 * 60_000L
    /** A list that lost only its end takes no song away until it was read just the same for this long. */
    const val SHORTER_MS = 3 * 60_000L
    const val MAX_FILES = 500
    /** Read with nobody watching, on a phone too: far more than a playlist needs, and no library of everything. */
    const val MAX_BYTES = 16L * 1024 * 1024
    private const val TOLD_LINES = 5

    private val EXTENSIONS = setOf("csv", "tsv", "m3u", "m3u8", "pls", "xspf", "jspf", "json", "wpl", "zpl", "xml", "opml", "txt")
    private const val KV = "folder_watch"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** One look at a time in each Trackhop's own data: the scheduler's, and the one asked for on the page. */
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun lock(env: Env) = locks.getOrPut(env.dataDir.absolutePath) { Any() }

    fun state(env: Env): State {
        val s = runCatching { json.decodeFromString(State.serializer(), env.keyValues(KV)["state"] ?: return@runCatching State()) }.getOrDefault(State())
        val folder = env.store.data.settings.watchedFolder
        // Another folder than the one remembered: nothing of it is known yet.
        return if (s.folder == folder) s else State(folder)
    }

    /** The same folder has another address now, as an iPhone gives after an update of the app: what is known of its files stays. */
    fun moved(env: Env, to: String) = synchronized(lock(env)) {
        val s = state(env)
        env.store.updateSettings { it.copy(watchedFolder = to) }
        if (s.folder.isNotEmpty()) save(env, s.copy(folder = to))
    }

    private fun save(env: Env, s: State) { env.keyValues(KV)["state"] = json.encodeToString(State.serializer(), s) }

    /** The folders Trackhop writes in itself: watching one would take its own files for new ones. */
    fun writesIn(s: Settings, folder: String): Boolean = listOf(s.backupFolder, s.wantedFolder, s.gamesFolder, s.kodiFolder).any { sameFolder(it, folder) }

    /** Whether [folder] is the one watched: nothing of Trackhop's own may be written there. */
    fun isWatched(s: Settings, folder: String): Boolean = sameFolder(s.watchedFolder, folder)

    /** One folder under two names too: through a link, "..", or a disk that does not tell capitals. Android's are addresses, the same or not. */
    private fun sameFolder(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (a.trimEnd('/') == b.trimEnd('/')) return true
        val (x, y) = File(a) to File(b)
        if (!x.isAbsolute || !y.isAbsolute) return false
        return runCatching { x.canonicalFile == y.canonicalFile }.getOrDefault(false) || runCatching { java.nio.file.Files.isSameFile(x.toPath(), y.toPath()) }.getOrDefault(false)
    }

    /** Why the folder [s] speaks of gives nothing at all, or null. [reached]: whether the platform finds it. */
    fun trouble(env: Env, s: State, reached: Boolean): String? = when {
        s.folder.isBlank() -> null
        writesIn(env.store.data.settings, s.folder) -> env.text("fwatch_own")
        !reached || s.lost > 0 -> env.text("fwatch_lost")
        else -> null
    }

    /** A playlist file by its name; not a hidden or half-made one, the second copy Syncthing keeps of two changes at once, a list Trackhop wrote, or one of its dated backups. */
    fun isOne(name: String): Boolean = !name.startsWith(".") && !name.startsWith("~") && ".sync-conflict-" !in name && name.substringAfterLast('.', "").lowercase() in EXTENSIONS &&
        !name.startsWith(WantedFolder.BASE) && !LocalFilesProvider.isBackup(LocalFilesProvider.nameOf(name))

    private fun mark(e: Entry) = "${e.size}|${e.modified}"

    /**
     * One look at the folder at [now]. [source]: null when it cannot be reached. A file that changed is taken in only when a
     * look at least [QUIET_MS] earlier saw it just the same, so one being written waits ([Result.waiting]).
     */
    fun look(env: Env, source: Source?, now: Long = System.currentTimeMillis()): Result = synchronized(lock(env)) {
        val s = state(env)
        if (s.folder.isBlank()) return Result()
        val all = runCatching { if (writesIn(env.store.data.settings, s.folder)) null else source?.files() }.getOrNull()
        if (all == null) {
            val lost = if (s.lost in 1..now) s.lost else now
            val tell = !s.lostTold && now - lost >= AWAY_MS
            save(env, s.copy(lost = lost, lostTold = s.lostTold || tell, at = now))
            if (tell) env.log("folder", "the watched folder cannot be read, or Trackhop writes in it")
            return Result(notice = if (tell) Notice(env.text("fwatch_title"), listOfNotNull(trouble(env, s, reached = false)), NotifTarget.WatchedFile(null)) else null)
        }
        // Those followed already come first: a new file never pushes one out.
        val here = all.filter { isOne(it.name) }.distinctBy { it.name }.sortedWith(compareBy({ it.name !in s.files }, { it.name.lowercase() }))
        val files = LinkedHashMap(s.files)
        val added = ArrayList<String>(); val updated = ArrayList<String>(); val tell = ArrayList<String>()
        var waiting = 0
        for (e in here.take(MAX_FILES)) {
            val old = files[e.name] ?: Seen()
            var f = old.copy(missing = 0)
            // Back after it was told gone: looked at as if it were new.
            if (f.why == Why.GONE) f = f.copy(why = null, about = "", done = "")
            val m = mark(e)
            if (m != f.seen || f.since > now) f = f.copy(seen = m, since = now)
            // A list that lost its end is read a second time, once its wait is over.
            if (f.done != m || f.why == Why.SHORTER && now - f.shorterAt !in 0 until SHORTER_MS) {
                if (now - f.since >= QUIET_MS) {
                    f = take(env, source!!, e, f, now, added, updated)
                    // Said once, however often the file changes until it is answered.
                    if (f.why != null && f.why != old.why && told(f)) tell += e.name
                }
                if (f.done != m) waiting++
            }
            files[e.name] = f
            // Kept as it goes: stopped in between, the files taken in are known.
            if (f.done != old.done) save(env, s.copy(files = LinkedHashMap(files), lost = 0, lostTold = false, at = now))
        }
        val names = here.mapTo(HashSet()) { it.name }
        for ((name, f) in s.files) if (name !in names) {
            val since = if (f.missing in 1..now) f.missing else now
            when {
                f.why == Why.GONE -> Unit
                now - since < AWAY_MS -> files[name] = f.copy(missing = since)
                // One that never made a playlist, or whose playlist was deleted: nothing is left to say of it.
                f.id.isEmpty() || f.why == Why.DELETED -> files.remove(name)
                else -> { files[name] = f.copy(why = Why.GONE, about = f.id, missing = since); tell += name }
            }
        }
        save(env, State(s.folder, files, more = (here.size - MAX_FILES).coerceAtLeast(0), at = now))
        if (added.isNotEmpty() || updated.isNotEmpty() || tell.isNotEmpty())
            env.log("folder", "watched folder: ${added.size} added, ${updated.size} updated, ${tell.size} to look at")
        Result(added, updated, waiting, notice(env, tell.map { it to files.getValue(it) }))
    }

    /** A new file that is no good is only shown on the page; what touches a playlist, or needs an answer, is told. */
    private fun told(f: Seen) = f.id.isNotEmpty() && f.why != Why.DELETED && f.why != Why.SHORTER || f.why == Why.TAKEN || f.why == Why.SEVERAL

    /** [e], still by now, taken in where nothing has to be asked. */
    private fun take(env: Env, source: Source, e: Entry, f: Seen, now: Long, added: MutableList<String>, updated: MutableList<String>): Seen {
        val m = mark(e)
        fun stays(why: Why, about: String = f.id) = f.copy(done = m, why = why, about = about)
        // Deleted here on purpose: a file that changes does not bring it back.
        if (f.id.isNotEmpty() && LocalFilesProvider.contentVersion(env, f.id) == null) return stays(Why.DELETED)
        val name = LocalFilesProvider.nameOf(e.name)
        try {
            val read = read(env, source, e, f.id.ifEmpty { name })
            // Written again while it was read: at the next look.
            if (!same(source, e)) return f.copy(since = now)
            if (f.id.isEmpty()) {
                val taken = LocalFilesProvider.namesake(env, name)
                if (taken == null) {
                    if (!looksRight(e.name, read)) return stays(Why.UNREADABLE)
                    return linked(env, f, m, LocalFilesProvider.importTracks(env, name, read.tracks, read.videos).also { added += it })
                }
                return if (LocalFilesProvider.planUpdate(env, taken, e.name, read).nothingNew) linked(env, f, m, taken) else stays(Why.TAKEN, taken)
            }
            val plan = LocalFilesProvider.planUpdate(env, f.id, e.name, read)
            if (plan.nothingNew) return linked(env, f, m, f.id)
            if (plan.doubt != null) return stays(if (plan.doubt == FileUpdate.Doubt.ANOTHER) Why.ANOTHER else Why.FEWER)
            // Songs that a sync or the person put there since would go: theirs to say.
            if (plan.version != f.version) return stays(Why.CHANGED_HERE)
            // Only the end is gone: perhaps a copy that stopped half way. The same songs, read again later, are what the file says.
            if (plan.endGone) {
                val songs = CRC32().apply { read.tracks.forEach { update((it.id + "\n").toByteArray()) } }.value.toString() + "|" + read.tracks.size
                val first = if (f.shorter == songs && f.shorterAt in 1..now) f.shorterAt else now
                if (now - first < SHORTER_MS) return stays(Why.SHORTER).copy(shorter = songs, shorterAt = first)
            }
            LocalFilesProvider.update(env, plan)
            updated += f.id
            return linked(env, f, m, f.id)
        } catch (x: FileUpdate.Refused) {
            // Cut or unreadable because it changed, or the folder went away, while it was read: at the next look.
            if (!same(source, e)) return f.copy(since = now)
            return stays(
                when (x.why) {
                    FileUpdate.Why.EMPTY -> Why.EMPTY
                    FileUpdate.Why.CUT_SHORT -> Why.CUT_SHORT
                    FileUpdate.Why.UNREADABLE -> Why.UNREADABLE
                    FileUpdate.Why.OTHER_PLAYLISTS -> Why.SEVERAL
                    FileUpdate.Why.GONE -> Why.DELETED
                },
            )
        } catch (_: TooBig) {
            return stays(Why.TOO_BIG)
        } catch (_: FileUpdate.Changed) {
            // A sync wrote the playlist at this very moment: at the next look.
            return f.copy(since = now)
        } catch (x: Exception) {
            // Its playlist cannot be written now (a full disk): tried again, and the other files go on.
            env.log("folder", "watched folder: ${e.name}: ${x.javaClass.simpleName}: ${x.message}")
            return f.copy(since = now)
        }
    }

    private fun same(source: Source, e: Entry) = runCatching { source.files() }.getOrNull()?.firstOrNull { it.name == e.name }?.let(::mark) == mark(e)

    private class TooBig : Exception()

    private fun read(env: Env, source: Source, e: Entry, id: String): FileUpdate.Read {
        if (e.size > MAX_BYTES) throw TooBig()
        // The folder may not say the size, or the file may have grown: stopped on the way.
        var over = false
        return try {
            FileUpdate.read(env, id, e.name, env.text("liked_songs"), alone = true) { AtMost(source.open(e.name), MAX_BYTES) { over = true } }
        } catch (x: Exception) { throw if (over) TooBig() else x }
    }

    /** [from] up to [left] bytes; more of it is an error. */
    private class AtMost(from: InputStream, private var left: Long, private val over: () -> Unit) : java.io.FilterInputStream(from) {
        private fun took(n: Int): Int { left -= n; if (left < 0) { over(); throw java.io.IOException("the file is too big") }; return n }
        override fun read(): Int = super.read().also { if (it >= 0) took(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).let { if (it > 0) took(it) else it }
        override fun markSupported() = false
    }

    /** A readme or another program's data is no playlist: most songs of a free text have an artist. */
    private fun looksRight(name: String, read: FileUpdate.Read): Boolean =
        name.substringAfterLast('.').lowercase() !in setOf("txt", "json", "xml", "csv", "tsv") || read.tracks.count { t -> t.artists.any { it.isNotBlank() } } * 2 >= read.tracks.size

    private fun linked(env: Env, f: Seen, mark: String, id: String) =
        f.copy(done = mark, id = id, version = LocalFilesProvider.contentVersion(env, id).orEmpty(), why = null, about = "", shorter = "", shorterAt = 0)

    /** What the question about [name] is about: the playlist it would update, or null when it would make a new one. */
    class Question(val name: String, val mark: String, val playlistId: String?, val taken: Boolean, val read: FileUpdate.Read)

    /** [name] read now for the person who opens its question; [FileUpdate.Refused] where it has nothing to take, null where it is not in the folder. */
    fun ask(env: Env, source: Source?, name: String): Question? {
        val f = state(env).files[name] ?: return null
        val e = runCatching { source?.files() }.getOrNull()?.firstOrNull { it.name == name && isOne(name) } ?: return null
        val own = f.id.takeIf { it.isNotEmpty() && LocalFilesProvider.contentVersion(env, it) != null }
        val base = LocalFilesProvider.nameOf(name)
        val read = try { read(env, source!!, e, own ?: base) } catch (_: TooBig) { return null }
        val id = own ?: LocalFilesProvider.namesake(env, base)
        return Question(name, mark(e), id, taken = own == null && id != null, read)
    }

    /** The question about [name], as it was at [mark], has been answered: from now on it feeds [id]. */
    fun answered(env: Env, name: String, mark: String, id: String) = synchronized(lock(env)) {
        val s = state(env)
        val f = s.files[name] ?: return@synchronized
        save(env, s.copy(files = s.files + (name to linked(env, f, mark, id))))
    }

    /** The playlist [from] is called [to] now: its file goes on feeding it. */
    fun renamed(env: Env, from: String, to: String) = synchronized(lock(env)) {
        val s = state(env)
        if (s.files.values.any { it.id == from }) save(env, s.copy(files = s.files.mapValues { (_, f) -> if (f.id == from) f.copy(id = to) else f }))
    }

    /** What there is to say about [name], or null when all is well with it. */
    fun words(env: Env, name: String, f: Seen): String? {
        val id = f.about.ifEmpty { f.id }
        return when (f.why ?: return null) {
            Why.TAKEN -> env.text("fwatch_taken", name, id)
            Why.ANOTHER -> env.text("fwatch_another", name, id)
            Why.FEWER -> env.text("fwatch_fewer", name, id)
            Why.CHANGED_HERE -> env.text("fwatch_changed", name, id)
            Why.EMPTY -> if (id.isEmpty()) env.text("fwatch_none", name) else env.text("fileup_empty", name, id)
            Why.CUT_SHORT -> if (id.isEmpty()) env.text("fwatch_none", name) else env.text("fileup_cut", name, id)
            Why.UNREADABLE -> if (id.isEmpty()) env.text("fwatch_none", name) else env.text("fileup_unreadable", name, id)
            Why.SEVERAL -> env.text("fwatch_several", name)
            Why.TOO_BIG -> env.text("fwatch_big", name)
            Why.SHORTER -> env.text("fwatch_shorter", name, id)
            Why.GONE -> env.text("fwatch_gone", name, id)
            Why.DELETED -> env.text("fwatch_deleted", name, id)
        }
    }

    private fun notice(env: Env, l: List<Pair<String, Seen>>): Notice? {
        val lines = l.mapNotNull { (name, f) -> words(env, name, f) }.ifEmpty { return null }
        val said = lines.take(TOLD_LINES) + listOfNotNull((lines.size - TOLD_LINES).takeIf { it > 0 }?.let { env.text("nf_and_more", it) })
        return Notice(env.text("fwatch_title"), said, NotifTarget.WatchedFile(l.singleOrNull()?.takeIf { it.second.why?.asks == true }?.first))
    }
}
