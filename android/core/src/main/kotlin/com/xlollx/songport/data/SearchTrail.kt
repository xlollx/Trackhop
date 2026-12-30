package com.xlollx.songport.data

import com.xlollx.songport.sync.Matcher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * What a run finds, a line for each song, written the moment the service answers.
 *
 * The store is one big file, rewritten whole, so it is told now and then: a process ended in between (a phone short of
 * memory, a computer turned off) forgot up to a hundred searches, each of them a second or more of waiting, and quota on
 * YouTube. A line costs next to nothing. The lines go into the store when the run's searching ends badly ([settle]), or at
 * the next start when nobody was left to do it ([restore]); a run that ends well has told the store itself ([done]).
 * One for each run. [found], [missed] and [dropped] cost a fraction of a millisecond; [settle] and [done] write the whole store.
 */
class SearchTrail(private val store: FileStore) {
    private val notes = LinkedHashMap<String, String>()
    private val file = File(store.dir, "$PREFIX${java.util.UUID.randomUUID()}.txt")
    private val began = System.currentTimeMillis()

    /** Whether there is anything to [settle], or a file to take away. */
    val used: Boolean get() = synchronized(this) { notes.isNotEmpty() }

    /** [key] ([FileStore.cacheKey]) is [id] on the target. A match the store has already is not written again. */
    fun found(key: String, id: String) { if (store.data.matchCache[key] != id) note(key, id) }
    /** Searched for, and not there. */
    fun missed(key: String) = note(key, NOTHING)
    /** Taken back: another song of the source holds that match, or the person is asked about it. */
    fun dropped(key: String) { if (synchronized(this) { key in notes }) note(key, UNKNOWN) }

    private fun note(key: String, what: String) = synchronized(this) {
        notes[key] = what
        // Never failing the run: without its trail a run is as safe as it was before there was one.
        runCatching {
            // Opened for each line: a run that is dropped half way leaves nothing open behind it.
            // Its first line whenever the file is new: another start of the same folder may have read it and taken it away.
            val first = file.length() == 0L
            FileOutputStream(file, true).use { out ->
                out.write(((if (first) header() + began + "\n" else "") + Json.encodeToString(listOf(key, what)) + "\n").toByteArray()); out.flush()
            }
        }
        Unit
    }

    /** The run's searching was cut short (stopped by the person, an error): what it found goes into the store, on the disk at once. */
    fun settle() = synchronized(this) {
        if (notes.isNotEmpty()) { absorb(store, notes, began); done() }
    }

    /** The store has been told everything: written now, and the trail is not needed any more. Not written (a full disk, a store closed meanwhile): it stays for the next start. */
    fun done() = synchronized(this) {
        if (notes.isNotEmpty() && store.written()) { file.delete(); notes.clear() }
    }

    companion object {
        private const val PREFIX = "searched-"
        private const val NOTHING = "-"
        private const val UNKNOWN = "?"
        /** Read back only by a version that searches and judges in the same way. After it, when the run began. */
        private fun header() = "1 ${Matcher.REVISION} ${Matcher.SERVER_REVISION} "

        /** At the start of [store]: what runs of before had found and could not tell it, when their process was ended. How many songs. */
        internal fun restore(store: FileStore): Int {
            val left = store.dir.listFiles { f -> f.name.startsWith(PREFIX) }.orEmpty().toList()
            if (left.isEmpty()) return 0
            var n = 0
            for (f in left) runCatching {
                val notes = LinkedHashMap<String, String>()
                // A last line without its end was being written: not whole, not read.
                val lines = f.readText().substringBeforeLast('\n', "").split('\n')
                val began = lines.first().takeIf { it.startsWith(header()) }?.removePrefix(header())?.toLongOrNull() ?: return@runCatching
                lines.drop(1).forEach { l -> runCatching { Json.decodeFromString<List<String>>(l) }.getOrNull()?.takeIf { it.size == 2 }?.let { notes[it[0]] = it[1] } }
                absorb(store, notes, began)
                n += notes.size
            }
            if (store.written()) left.forEach { it.delete() }
            return n
        }

        /**
         * Only what the store knows nothing of: a match chosen by the person meanwhile stays theirs. What was missed is as old as the
         * run ([began]): a server that looked at its library since then may have it now.
         */
        private fun absorb(store: FileStore, notes: Map<String, String>, began: Long) {
            val known = store.data.matchCache
            val (missed, found) = notes.filter { (k, v) -> v != UNKNOWN && k !in known }.entries.partition { it.value == NOTHING }
            store.putMatches(found.associate { it.key to it.value }, auto = true)
            store.putMisses(missed.map { it.key }, began)
        }
    }
}
