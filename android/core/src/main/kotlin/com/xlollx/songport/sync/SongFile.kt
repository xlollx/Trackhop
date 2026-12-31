package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream

/**
 * One playlist's songs as plain lines, made to be searched without being taken apart: a head, then the
 * words of each song ([words]), then what each song is, both in the playlist's order. A search reads only
 * the words, as bytes, and takes apart the songs it found.
 *
 * When the playlist was read is the file's own time: read again and found the same, only that is written.
 */
internal object SongFile {
    @Serializable
    data class Head(
        val provider: String,
        val playlistId: String,
        val name: String,
        val count: Int,
        /** The songs' ids summed up: an unchanged playlist is not written again. */
        val sum: String,
        /** Whether it is the user's own to change; null: not known. */
        val own: Boolean? = null,
        /** How many bytes the words take. */
        val words: Int = 0,
        val v: Int = VERSION,
    )

    /** Of another version of this file: it is written again at the next reading. */
    private const val VERSION = 2
    private const val HEAD_MAX = 8 * 1024
    private const val LINE = '\n'.code.toByte()
    private const val TAB = '\t'
    private const val PERSON = '\u001F'
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun sum(tracks: List<Track>): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        tracks.forEach { d.update(it.id.toByteArray()); d.update(0) }
        return d.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    fun write(f: File, head: Head, tracks: List<Track>, now: Long) {
        val words = StringBuilder(tracks.size * 48)
        val songs = StringBuilder(tracks.size * 96)
        for (t in tracks) {
            words.append(words(t.title, t.artists, t.album)).append('\n')
            listOf(
                t.id, t.kind, t.title, t.artists.joinToString(PERSON.toString()), t.album, t.durationMs.toString(), t.isrc.orEmpty(),
                if (t.isrcDerived) "1" else "", t.uri.orEmpty(), when (t.explicit) { true -> "1"; false -> "0"; null -> "" },
            ).forEachIndexed { i, x -> if (i > 0) songs.append(TAB); songs.append(plain(x)) }
            songs.append('\n')
        }
        val w = words.toString().toByteArray()
        AtomicFiles.write(f, json.encodeToString(Head.serializer(), head.copy(name = plain(head.name), count = tracks.size, words = w.size)) + "\n" + words + songs)
        f.setLastModified(now)
    }

    /** Only the name, or whose it is, changed. */
    fun rename(f: File, head: Head, now: Long) { read(f)?.let { (_, tracks) -> write(f, head, tracks, now) } }

    private fun plain(s: String): String = if (s.none { it == TAB || it == '\n' || it == '\r' }) s else s.replace(Regex("[\t\r\n]+"), " ")

    fun head(f: File): Head? = runCatching { f.inputStream().buffered(1024).use { head(it) } }.getOrNull()

    /** Reads up to the end of the first line, and no further. */
    private fun head(s: InputStream): Head? {
        val line = java.io.ByteArrayOutputStream(256)
        while (line.size() < HEAD_MAX) {
            val c = s.read()
            if (c < 0) return null
            if (c == LINE.toInt()) return json.decodeFromString(Head.serializer(), line.toString("UTF-8")).takeIf { it.v == VERSION }
            line.write(c)
        }
        return null
    }

    fun read(f: File): Pair<Head, List<Track>>? = runCatching {
        f.inputStream().buffered().use { s ->
            val h = head(s) ?: return null
            exactly(s, h.words)
            h to s.bufferedReader().readLines().map(::track).also { check(it.size == h.count) }
        }
    }.getOrNull()

    /** What [find] is given of one file: its head, the words' bytes, and the songs of the lines it keeps. */
    class Opened(val head: Head, val words: ByteArray, private val f: File) {
        fun tracks(lines: IntArray): List<Track> {
            if (lines.isEmpty()) return emptyList()
            val all = f.readBytes()
            var i = all.indexOf(LINE) + 1 + words.size
            var n = 0
            val out = ArrayList<Track>(lines.size)
            for (line in lines) {
                while (n < line) { while (all[i] != LINE) i++; i++; n++ }
                var end = i
                while (end < all.size && all[end] != LINE) end++
                out += track(String(all, i, end - i, Charsets.UTF_8))
            }
            return out
        }
    }

    fun open(f: File): Opened? = runCatching {
        // Not buffered ahead of the head: a few hundred bytes one by one, then the words in one go.
        f.inputStream().buffered(4096).use { s -> head(s)?.let { Opened(it, exactly(s, it.words), f) } }
    }.getOrNull()

    private fun exactly(s: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var at = 0
        while (at < n) { val r = s.read(b, at, n - at); if (r < 0) throw java.io.EOFException(); at += r }
        return b
    }

    private fun track(line: String): Track {
        val p = line.split(TAB)
        return Track(
            id = p[0], kind = p[1], title = p[2], artists = if (p[3].isEmpty()) emptyList() else p[3].split(PERSON), album = p[4],
            durationMs = p[5].toLongOrNull() ?: 0, isrc = p[6].ifEmpty { null }, isrcDerived = p[7] == "1", uri = p[8].ifEmpty { null },
            explicit = when (p[9]) { "1" -> true; "0" -> false; else -> null },
        )
    }

    // ------------------------------------------------------------------ the words

    /** The bytes gone through by [find] and [Near] since the start, lines looked at again too: what a search costs, whatever the machine (for the tests). */
    val looked = java.util.concurrent.atomic.AtomicLong()

    /**
     * A song's words as they are looked for: as every search has them ([SearchText]), no apostrophes, punctuation as spaces,
     * one space before each. Written with punctuation inside ("AC/DC", "P!nk"), a word is there whole too.
     */
    fun words(title: String, artists: List<String>, album: String): String {
        val out = StringBuilder(64)
        fold(title, out)
        artists.forEach { fold(it, out) }
        fold(album, out)
        out.append(' ')
        return out.toString()
    }

    /** The words of what somebody typed. */
    fun words(typed: String): List<String> = StringBuilder().also { fold(typed, it, whole = false) }.split(' ').filter { it.isNotEmpty() }.distinct()

    /** The vowel signs of Hindi and the like are part of their words. */
    private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)
    private val APOSTROPHES = "'\u2019\u2018\u02BC`\u00B4".toSet()

    private fun fold(s: String, out: StringBuilder, whole: Boolean = true) {
        // Taking the accents apart costs most of the time there is, and most names have none.
        val text = if (s.all { it.code < 128 }) s else SearchText.fold(s)
        var open = false
        // Where the word being written began, whether punctuation split it, and it without that.
        val joined = StringBuilder()
        var split = false
        fun end() { if (whole && split && joined.isNotEmpty()) out.append(' ').append(joined); joined.setLength(0); split = false }
        for (ch in text) {
            val c = ch.lowercaseChar()
            when {
                c.isLetterOrDigit() || c == '$' || c.isSurrogate() || c.category in MARKS -> {
                    if (!open) { out.append(' '); open = true; if (joined.isNotEmpty()) split = true }
                    out.append(c); joined.append(c)
                }
                ch in APOSTROPHES -> Unit
                c.isWhitespace() -> { open = false; end() }
                else -> open = false
            }
        }
        end()
    }

    /**
     * The lines of [text] (words, one song a line) that hold every one of [words] at the start of a word,
     * at most [max]. As bytes: a library of 200,000 songs is some ten million of them.
     */
    fun find(text: ByteArray, words: List<ByteArray>, max: Int): IntArray {
        // The longest first: the fewer lines are looked at twice.
        val by = words.map { ByteArray(it.size + 1).also { b -> b[0] = ' '.code.toByte(); it.copyInto(b, 1) } }.sortedByDescending { it.size }
        val first = by[0]
        val rest = by.drop(1)
        val out = ArrayList<Int>()
        var line = 0
        var counted = 0
        var i = 0
        val last = text.size - first.size
        val a = first[1]
        var again = 0L
        while (i <= last && out.size < max) {
            if (text[i + 1] != a || text[i] != first[0] || !at(text, i, first)) { i++; continue }
            while (counted < i) { if (text[counted] == LINE) line++; counted++ }
            var from = i
            while (from > 0 && text[from - 1] != LINE) from--
            var to = i
            while (to < text.size && text[to] != LINE) to++
            again += (to - from) * by.size.toLong()
            if (rest.all { w -> within(text, from, to, w) }) out += line
            i = to
        }
        looked.addAndGet(i + again)
        return out.toIntArray()
    }

    private fun at(text: ByteArray, i: Int, w: ByteArray): Boolean {
        for (k in 1 until w.size) if (text[i + k] != w[k]) return false
        return true
    }

    private fun within(text: ByteArray, from: Int, to: Int, w: ByteArray): Boolean {
        for (i in from..to - w.size) if (text[i] == w[0] && at(text, i, w)) return true
        return false
    }

    /**
     * What was typed with a letter wrong: in one of its words of at least [length] letters, or in both where they are
     * two; every other word is there as typed. For one search: a library repeats its words, and each is compared once.
     */
    class Near(private val typed: List<String>, length: Int) {
        private val bytes = typed.map { it.toByteArray() }
        private val long = BooleanArray(typed.size) { typed[it].length >= length }
        private val wrong = if (long.count { it } == 2) 2 else 1
        private val known = typed.map { HashMap<String, Boolean>() }

        /** The lines of [text] that have them, at most [max]: in one go through it. */
        fun find(text: ByteArray, max: Int): IntArray {
            val out = ArrayList<Int>()
            val there = BooleanArray(typed.size)
            val near = BooleanArray(typed.size)
            var line = 0
            var i = 0
            while (i < text.size && out.size < max) {
                if (text[i] == LINE) {
                    if (typed.indices.all { there[it] || near[it] } && there.count { !it } <= wrong) out += line
                    there.fill(false); near.fill(false)
                    line++
                }
                val from = ++i
                while (i < text.size && text[i] != ' '.code.toByte() && text[i] != LINE) i++
                if (i == from) continue
                for (k in typed.indices) {
                    val w = bytes[k]
                    if (there[k] || text[from] != w[0]) continue
                    if (i - from >= w.size && at(text, from, w)) there[k] = true
                    else if (long[k] && !near[k] && i - from >= w.size - 1) {
                        val word = String(text, from, i - from, Charsets.UTF_8)
                        near[k] = known[k].getOrPut(word) { SongSearch.near(typed[k], word) }
                    }
                }
            }
            looked.addAndGet(i.toLong())
            return out.toIntArray()
        }
    }
}
