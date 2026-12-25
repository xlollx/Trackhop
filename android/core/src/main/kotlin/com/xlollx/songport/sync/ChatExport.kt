package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * The songs of a chat the user exported: Telegram Desktop's JSON (result.json, one chat or the whole
 * account) and WhatsApp's text (.txt, or the .zip that holds it).
 *
 * The file is read once, as a stream, a message at a time ([ChatSongs] takes the songs out of each):
 * an export can be hundreds of MB and nothing of it is held but the songs. Names, numbers and
 * words of the people in it are dropped on the spot: never kept, shown, logged or sent.
 */
object ChatExport {
    /**
     * What was read: the [found] songs (links still to be read, [find]), in the order of the chat; how many
     * [messages], and how many songs came as an audio file, as a link, as a name. [chats]: a Telegram
     * export of a whole account has many. [whole]: false when it held more songs than are taken ([MAX_SONGS]).
     */
    class Read(val found: List<SongsInText.Found>, val messages: Int, val audio: Int, val links: Int, val names: Int, val chats: Int = 1, val whole: Boolean = true)

    /** Not a chat's export, or one in a format that is not read (Telegram's HTML). */
    class NotAChat : Exception("Not a chat exported by Telegram Desktop as JSON, or by WhatsApp")

    const val MAX_SONGS = 10_000
    /** As many as are taken out before the same ones are put together. */
    private const val MAX_FOUND = 50_000
    /** The longest text of one message, or line of a text file, that is held while it is read (Telegram allows 4,096 characters). */
    private const val MAX_TEXT = 16_000
    /** Where the reading of a file stops: a small archive can hold a text without end. */
    private const val MAX_BYTES = 4_000_000_000L

    /** The songs named in [input], a chat's export; [each]: messages read so far. Throws [NotAChat]. */
    fun read(input: InputStream, each: (Int) -> Unit = {}): Read {
        val take = Take(each)
        val s = buffered(Counted(input))
        val head = head(s)
        if (head.startsWith("PK\u0003\u0004")) zip(s, take) else one(s, head, take)
        if (take.chats == 0) throw NotAChat()
        val songs = ChatSongs.once(take.found)
        return Read(songs.take(MAX_SONGS), take.messages, take.audio, take.links, take.names, take.chats, !take.full && songs.size <= MAX_SONGS)
    }

    /** True when [head], the first characters of a file, begin a chat's export: the command line tells one from a text by it. */
    fun looksLike(head: String): Boolean {
        val h = head.trimStart(*BLANK)
        return if (h.startsWith("{")) TELEGRAM.containsMatchIn(h) else h.lineSequence().take(20).any { body(it) != null }
    }

    /** The songs of a file at hand, its links read too: the list to go through. Nothing is asked of an AI. [messages]: read so far; [links]: read, of how many. */
    suspend fun find(env: Env, open: () -> InputStream, messages: (Int) -> Unit = {}, links: (Int, Int) -> Unit = { _, _ -> }): SongsInText.Outcome =
        find(env, withContext(Dispatchers.IO) { open().use { s -> read(s) { ensureActive(); messages(it) } } }, links)

    suspend fun find(env: Env, read: Read, links: (Int, Int) -> Unit = { _, _ -> }): SongsInText.Outcome {
        val r = ChatSongs.fill(env, read.found, links)
        return SongsInText.Outcome(r.songs, r.unread, chat = read)
    }

    // ------------------------------------------------------------------ the file

    private val BLANK = charArrayOf('\uFEFF', ' ', '\r', '\n', '\t')
    /** One chat begins with its name, type and id; a whole account with who the person is. */
    private val TELEGRAM = Regex(""""(?:messages|chats|left_chats|personal_information)"\s*:""")

    private class Take(private val each: (Int) -> Unit) {
        val found = ArrayList<SongsInText.Found>()
        var messages = 0; var audio = 0; var links = 0; var names = 0; var chats = 0
        val full: Boolean get() = found.size >= MAX_FOUND
        fun message() { messages++; if (messages % 1_000 == 0) each(messages) }
        fun song(f: SongsInText.Found?) { if (f != null && !full) { found += f; audio++ } }
        fun text(text: String, at: Long) {
            if (full) return
            val songs = ChatSongs.text(text, at)
            found += songs
            links += songs.count { it.link != null }; names += songs.count { it.link == null }
        }
    }

    private class Counted(input: InputStream) : FilterInputStream(input) {
        private var n = 0L
        private fun count(k: Int): Int { if (k > 0) { n += k; if (n > MAX_BYTES) throw ProviderException("The file is too big to read") }; return k }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
        override fun markSupported() = false
    }

    private fun buffered(s: InputStream) = BufferedInputStream(s, 64 * 1024)

    /** The first characters of [s], which stays where it is. */
    private fun head(s: BufferedInputStream): String {
        s.mark(32 * 1024)
        val b = ByteArray(16 * 1024); var n = 0
        while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }
        s.reset()
        return if (n > 3 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) String(b, 0, 4, Charsets.ISO_8859_1) else String(b, 0, n, Charsets.UTF_8)
    }

    /** Every chat in an archive: WhatsApp's holds one text beside the pictures, which are passed over. */
    private fun zip(s: InputStream, take: Take) {
        val z = ZipInputStream(s)
        while (true) {
            val e = z.nextEntry ?: break
            val name = e.name.substringAfterLast('/').lowercase()
            if (e.isDirectory || !(name.endsWith(".txt") || name.endsWith(".json"))) continue
            // The archive's stream goes on to the next file: reading this one must not close it.
            val open = buffered(Counted(object : FilterInputStream(z) { override fun close() {} }))
            one(open, head(open), take)
        }
    }

    private fun one(s: InputStream, head: String, take: Take) {
        val r = Chars(s.reader(Charsets.UTF_8))
        if (head.trimStart(*BLANK).startsWith("{")) telegram(r, take) else if (looksLike(head)) whatsApp(r, take)
    }

    // ------------------------------------------------------------------ Telegram Desktop, JSON

    private fun telegram(r: Chars, take: Take) {
        val j = JsonPull(r)
        fun messages() { if (j.isArray()) take.chats++; j.arr { message(j, take) } }
        // A file cut short, or no JSON after all: what was read of it stays.
        try {
            j.obj { k ->
                when (k) {
                    "messages" -> messages()
                    "chats", "left_chats" -> j.obj { l -> if (l == "list") j.arr { j.obj { c -> if (c == "messages") messages() else j.skip() } } else j.skip() }
                    else -> j.skip()
                }
            }
        } catch (_: JsonPull.Broken) {}
    }

    private fun message(j: JsonPull, take: Take) {
        var type = ""; var at = 0L; var media = ""; var mime = ""; var performer: String? = null; var title: String? = null
        var seconds = 0L; var file: String? = null; var text = ""
        j.obj { k ->
            when (k) {
                "type" -> type = j.scalar(40)
                "date_unixtime" -> at = (j.scalar(20).toLongOrNull() ?: 0) * 1000
                "media_type" -> media = j.scalar(40)
                "mime_type" -> mime = j.scalar(80)
                "performer" -> performer = j.scalar(300)
                "title" -> title = j.scalar(300)
                "duration_seconds" -> seconds = j.scalar(20).toLongOrNull() ?: 0
                "file_name" -> file = j.scalar(300)
                "text" -> text = words(j)
                else -> j.skip()
            }
        }
        if (type != "message") return
        take.message()
        // A song sent as a plain file has no media_type; a voice message has its own.
        if (media == "audio_file" || media.isEmpty() && mime.startsWith("audio/")) take.song(ChatSongs.audio(performer, title, seconds, file, at))
        if (text.isNotEmpty()) take.text(text, at)
    }

    /** A message's text: a string, or a list of strings and marked pieces; an address under words as `[words](address)`. */
    private fun words(j: JsonPull): String {
        if (!j.isArray()) return j.scalar(MAX_TEXT)
        val out = StringBuilder()
        j.arr {
            var t = ""; var href = ""
            if (!j.isObject()) t = j.scalar(MAX_TEXT)
            else j.obj { k -> when (k) { "text" -> t = j.scalar(MAX_TEXT); "href" -> href = j.scalar(2_000); else -> j.skip() } }
            if (out.length < MAX_TEXT) out.append(if (href.isEmpty() || href == t) t else if (t.any { it in "[]\n" }) "$t $href" else "[$t]($href)")
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ WhatsApp, text

    /**
     * What a message begins with, in the date and time of any language: "24/12/23, 10:15 - Name: "
     * (Android), "[24.12.23, 10:15:30] Name: " (iPhone). The clock's words (AM, p. m., 오전) come before or after the time.
     */
    private const val DATE = """\p{Nd}{1,4}\s?[./\-]\s?\p{Nd}{1,2}\s?[./\-]\s?\p{Nd}{1,4}\.?"""
    private const val TIME = """\p{Nd}{1,2}[:.]\p{Nd}{2}(?:[:.]\p{Nd}{2})?"""
    private val HEADER = Regex("""^(?:\[$DATE[^\p{Nd}\]]{1,14}$TIME[^\p{Nd}\]]{0,10}]\s*|$DATE[^\p{Nd}]{1,14}$TIME[^\p{Nd}\-–]{0,10}\s[-–]\s)""")
    private val NAME = Regex("""^[^:]{1,120}:(?:\s|$)""")
    private val FILE_END = Regex("""\.(?:mp3|m4a|flac|ogg|opus|wav|aac|wma|aiff?)(?=$|[\s)>])""", RegexOption.IGNORE_CASE)
    private val COPY_NUMBER = Regex("""^\d{6,}-""")
    /** "<This message was edited>": what the app adds, in any language. */
    private val ADDED = Regex("""\s*<[^<>]{1,80}>$""")

    /**
     * [line] without the date and the name a chat's app writes in front of a message, copied or exported;
     * "" for a line of the app itself (somebody joined). Null when it does not begin a message.
     */
    fun body(line: String): String? {
        // The first character tells for most lines.
        val c = line.firstOrNull { !invisible(it) } ?: return null
        if (c != '[' && !c.isDigit()) return null
        val l = line.filterNot(::invisible).replace('\u202F', ' ').replace('\u00A0', ' ')
        val h = HEADER.matchAt(l, 0) ?: return null
        val rest = l.substring(h.range.last + 1)
        return NAME.matchAt(rest, 0)?.let { rest.substring(it.range.last + 1).trim() } ?: ""
    }

    private fun invisible(c: Char) = c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\uFEFF'

    /** The name of the audio file [text] tells of, if any. */
    private fun file(text: String): String? {
        val end = FILE_END.find(text)?.range?.last?.plus(1)?.takeIf { "://" !in text } ?: return null
        return text.substring(0, end).takeLastWhile { it !in "<>:\"/\\|?*" }.trim()
    }

    private fun whatsApp(r: Chars, take: Take) {
        var app = true
        take.chats++
        while (true) {
            val line = line(r) ?: break
            val body = body(line)
            // A line without a date goes on with the message above it.
            if (body != null) { app = body.isEmpty(); if (!app) take.message() }
            if (app) continue
            val text = (body ?: line).filterNot(::invisible).trim()
            // A song sent as a file: "Artist - Title.mp3 (file attached)", "<attached: 00000012-Artist - Title.mp3>".
            // Without an artist it is as likely a recording.
            val file = file(text)
            if (file == null) take.text(if (text.endsWith('>')) ADDED.replace(text, "") else text, 0)
            else ChatSongs.audio(null, null, fileName = file.replace(COPY_NUMBER, ""))?.takeIf { it.sure }?.let(take::song)
        }
    }

    /** The next line, no longer than [MAX_TEXT]: the rest of a longer one is passed over. */
    private fun line(r: Chars): String? {
        val sb = StringBuilder(); var any = false
        while (true) {
            val c = r.read()
            if (c < 0) return if (any) sb.toString() else null
            any = true
            if (c == '\n'.code) return sb.toString().removeSuffix("\r")
            if (sb.length < MAX_TEXT) sb.append(c.toChar())
        }
    }
}
