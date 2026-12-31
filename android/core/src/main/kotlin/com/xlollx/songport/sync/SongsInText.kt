package com.xlollx.songport.sync

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.AiMatch
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The songs named in a text that is not a list: a discussion copied from a page, a chat, a
 * newsletter. Two things are read: links to a song on a music service, and names written as
 * "Artist - Title" (in a line of their own, several on a line, with a time or a number in front) or
 * "Title" by Artist. What only looks like one is kept apart ([Found.sure] is false): the list is for
 * a person to go through, not to be taken whole.
 *
 * No page is ever opened for its text: a link to a discussion alone says so ([onlyPage]), and the
 * person copies the words themselves. [read] and [merge] are pure; [fill] asks about the links.
 *
 * The text comes from anybody: another app can share one made to hold this one. So it is cut to a
 * length and its runs of spaces to one ([tidy]), a line is read in pieces ([PIECE]), no expression here
 * can start over at every character of more than a piece, and past [READ_MS] the reading stops with
 * what it has (SongsInTextSpeedTest).
 */
object SongsInText {

    /**
     * One song found. [times]: how many times the text names it. [sure]: false for a line that may
     * only read like one. [link] is the song's address when the text has it; until [fill] has asked
     * about it, the title of a song known by its link alone is blank.
     */
    data class Found(val track: Track, val sure: Boolean = true, val times: Int = 1, val link: String? = null) {
        val named: Boolean get() = track.title.isNotBlank()
    }

    /** What [fill] made of a text: the songs, and how many links to a song could not be read. */
    data class Result(val songs: List<Found>, val unread: Int)

    /** The longest text read (a page copied whole, some two thousand comments, fits), the longest taken from another app, and the most links asked about. */
    const val MAX_CHARS = 200_000
    const val MAX_SHARED = 100_000
    const val MAX_LINKS = 300
    private const val MAX_SONGS = 5_000

    /** A line longer than this is read in pieces, cut where a sentence or a word ends; a name longer than [NAME] is none. */
    private const val PIECE = 1_000
    private const val NAME = 150

    /** The last guard: reading stops after this long, whatever is left. */
    private const val READ_MS = 8_000L

    private val URL = Regex("""https?://[^\s<>"'\\\])]+|spotify:track:[A-Za-z0-9]+""")
    private val ANY_LINK = Regex("""(?:https?://|www\.)\S+|\b(?:[a-z0-9-]{1,30}\.){0,3}(?:reddit\.com|redd\.it)/\S+""", RegexOption.IGNORE_CASE)
    private val MD_LINK = Regex("""\[([^\]\[]{1,200})]\((https?://[^)\s]+)(?:\s+"[^"]*")?\)|""" + URL.pattern)
    private val DASH = Regex("""\s+[-–—―]\s+""")

    /** Bullets, quote marks and heading signs in front of a line; a number of a list; a time in a mix. */
    private val BULLET = Regex("""^[\s>•·▪◦●‣*+#|\-–—]+(?=\S)""")
    private val NUMBER = Regex("""^\(?#?\d{1,3}\s*[.):\]]\s+|^#\d{1,3}\s+|^\d{1,3}\s+[-–—]\s+(?=.*\S\s+[-–—―]\s+\S)""")
    private val TIME_FIRST = Regex("""^[\[(]?(?:\d{1,2}:)?\d{1,2}:\d{2}[\])]?\s*(?:[-–—:|]\s*)?""")
    private val TIME_LAST = Regex("""\s*[\[(]?\b(?:\d{1,2}:)?\d{1,2}:\d{2}[\])]?$""")

    /** "Title" by Artist, in the quotes of any keyboard: the name goes on while its words are capitalised. */
    private val QUOTED_BY = Regex("""["“”„«]([^"“”„«»\n]{1,90})["”“»],?\s+(?:by|di|von|de|par|por|od|от)\s+((?:\p{Lu}|\d)[^\s,;:!?()"]{0,40}(?:\s+(?:(?:\p{Lu}|\d|&)[^\s,;:!?()"]{0,40}|(?:the|of|and|de|la|le|los|el|von|van|der|y|e|du)(?=\s+(?:\p{Lu}|\d)))){0,7})""")

    /** A whole short line "Title by Artist": as good as a guess. */
    private val PLAIN_BY = Regex("""^(\S.{0,70}?)\s+by\s+(\S.{0,50})$""")

    private val SEPARATORS = listOf(Regex("""\s*[;|]\s*"""), Regex("""\s+/\s+"""), Regex("""\s*,\s+"""))

    /** A point that ends a sentence: after a word of some length, with more words behind it. */
    private val SENTENCE_END = Regex("""(?<=[\p{L}\p{N})]{4})\.\s+(?=\S+)""")

    /** What the pages of a discussion write around the words: who, when, how many votes. */
    private val PAGE_WORDS = Regex("""(?:^|\s)/?[ur]/\w+|\b\d+\s*(?:s|m|h|d|w|y|mo|min|mins|hr|hrs|sec|hours?|minutes?|days?|weeks?|months?|years?)\.?\s+ago\b|^\W*(?:posted by|sort by)\b""", RegexOption.IGNORE_CASE)

    /** Words that begin a remark, not the name of an artist. */
    private val REMARK = setOf(
        "i", "i'm", "im", "i've", "i'd", "it", "it's", "its", "this", "that", "these", "those", "same", "yes", "yeah", "yep", "no", "nope", "not",
        "thanks", "thank", "edit", "update", "my", "mine", "you", "your", "we", "he", "she", "they", "also", "here", "there", "but", "and", "or", "so",
        "if", "what", "why", "how", "who", "when", "where", "agreed", "agree", "love", "great", "good", "nice", "wow", "lol", "ok", "okay", "please",
        "anything", "anyone", "everything", "source", "tldr", "tl;dr", "ps", "p.s.", "nsfw", "warning", "note", "hello", "hi",
    )

    // ------------------------------------------------------------------ reading

    /** A text as it is read: [whole] is false when it was longer than what is read of it. */
    data class Tidy(val text: String, val whole: Boolean)

    /**
     * [text] without invisible characters, each run of spaces one, at most one empty line in a row, and
     * no more than [max] characters. One pass, whatever the text.
     */
    fun tidy(text: String, max: Int = MAX_CHARS): Tidy {
        val out = StringBuilder(minOf(text.length, max)); var space = false; var lines = 2; var before = ' '
        for (c in text) {
            val windows = c == '\n' && before == '\r'; before = c
            if (windows) continue
            if (c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029') {
                space = false
                if (lines < 2 && out.length < max) { out.append('\n'); lines++ }
                continue
            }
            if (c.isWhitespace()) { space = true; continue }
            if (c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2060'..'\u2064' || c == '\uFEFF' || c == '\u00AD') continue
            if (out.length + (if (space && lines == 0) 2 else 1) > max) return Tidy(out.toString(), false)
            if (space && lines == 0) out.append(' ')
            space = false; lines = 0
            out.append(c)
        }
        return Tidy(out.toString().trimEnd(), true)
    }

    /** [line] in pieces of at most [PIECE] characters: after a sentence or a comma where one ends in the second half, else after a word. */
    private fun pieces(line: String): List<String> {
        if (line.length <= PIECE) return listOf(line)
        val out = ArrayList<String>(); var from = 0
        while (line.length - from > PIECE) {
            val half = from + PIECE / 2
            var to = -1; var word = -1
            for (i in from + PIECE - 1 downTo half) {
                if (line[i] != ' ') continue
                if (word < 0) word = i
                if (line[i - 1] in ".!?;,|") { to = i; break }
            }
            if (to < 0) to = if (word < 0) from + PIECE else word
            out += line.substring(from, to); from = to
        }
        return out + line.substring(from)
    }

    /** True when [text] is no more than the address of a page (with its title, as a share sends it) and names no song. */
    fun onlyPage(text: String): Boolean {
        // The address of a page and its title are short; so is what this looks at.
        val t = tidy(text, 4_000).also { if (!it.whole) return false }.text
        val link = ANY_LINK.find(t) ?: return false
        if (URL.findAll(t).any { TrackLinks.parse(it.value) != null }) return false
        // Our own link of a playlist or a song has its songs in it.
        if (UniversalLink.inText(t).any { it.second.kind == "" }) return false
        val words = ANY_LINK.replace(t, " ").trim()
        // A share's own title is one line; more than that is a text to read.
        return link.value.isNotEmpty() && words.lines().count { it.isNotBlank() } <= 1 && words.length <= 300 && read(words).none { it.sure }
    }

    /** True for a plain list, a song a line: "Paste a list" reads that as it is, with nothing to go through. */
    fun isList(text: String): Boolean {
        // The start of a very long one tells: it is taken whole all the same.
        val lines = tidy(text, MAX_SHARED).text.lines().filter { it.isNotEmpty() && !it.startsWith("#") }
        if (lines.size < 2 || lines.any { it.length > PIECE || ANY_LINK.containsMatchIn(it) }) return false
        return lines.count { l -> songsOf(l).let { it.size == 1 && it[0].sure } } >= (lines.size * 4 + 4) / 5
    }

    /** The links to a song in [text], each once. */
    fun links(text: String): List<String> = URL.findAll(text).map { it.value.trimEnd('.', ',', ';') }.filter { it.length <= PIECE && TrackLinks.parse(it) != null }
        .distinctBy { TrackLinks.parse(it) }.toList()

    /** Every song [text] names, in its order, each once. Those known by a link alone still need [fill]. */
    fun read(text: String): List<Found> = readUntil(text).songs

    /** What [read] found; [chars]: how much of the text it read when that is not all of it (too long, too many songs, or out of time). */
    class Reading(val songs: List<Found>, val chars: Int?)

    internal fun readUntil(text: String, until: Long = System.nanoTime() + READ_MS * 1_000_000): Reading {
        val out = ArrayList<Found>()
        val tidy = tidy(text); var read = 0; var stopped = false
        for (raw in tidy.text.lineSequence().flatMap { pieces(it).asSequence() }) {
            if (out.size >= MAX_SONGS || System.nanoTime() - until > 0) { stopped = true; break }
            read += raw.length + 1
            var line = entities(said(raw)).replace("\\-", "-").trim()
            if (line.isEmpty()) continue
            val linked = ArrayList<Found>()
            fun link(address: String, label: String?) {
                val url = address.trimEnd('.', ',', ';')
                val ref = TrackLinks.parse(url) ?: return
                if (linked.any { TrackLinks.parse(it.link!!) == ref }) return
                val name = label?.let { songsOf(it).singleOrNull()?.takeIf { s -> s.sure } }
                linked += Found(name?.track ?: Track(id = ref.trackId, title = ""), link = url)
            }
            // Both kinds in one pass: in the order the line has them.
            line = MD_LINK.replace(line) { m ->
                val (words, address) = m.destructured
                if (address.isEmpty()) { link(m.value, null); " " }
                else if (TrackLinks.parse(address) != null) { link(address, words); " " }
                else URL.replace(words) { u -> link(u.value, null); " " }
            }
            val names = songsOf(ANY_LINK.replace(line, " "))
            // "Artist - Title https://…": one song, said twice.
            if (linked.size == 1 && names.size == 1 && !linked[0].named) out += linked[0].copy(track = names[0].track)
            else { out += names; out += linked }
        }
        return Reading(merge(out), if (stopped) read else if (tidy.whole) null else tidy.text.length)
    }

    /** Messages copied from a chat app: without the date and the name in front ([ChatExport.body]). A log of songs with their times ("24/12/2023 10:15 - Artist - Title: Live") keeps them. */
    private fun said(line: String): String = ChatExport.body(line)?.takeIf { it.isNotEmpty() && DASH.findAll(line.dropLast(it.length)).count() < 2 } ?: line

    /** The songs one line names, links already taken out. */
    private fun songsOf(raw: String): List<Found> {
        var line = raw.replace("**", "").replace("__", "").replace("`", "").trim()
        // "- 1. 03:20 Artist - Title": the marks in front can come one after the other.
        repeat(3) { line = NUMBER.replace(BULLET.replace(line, ""), "").trim(); line = untimed(line) }
        line = line.trim('*', '_', ' ', '\t')
        if (line.isEmpty() || PAGE_WORDS.containsMatchIn(line)) return emptyList()
        val quoted = QUOTED_BY.findAll(line).map { m -> song(m.groupValues[2].let { a -> SENTENCE_END.find(a)?.let { a.take(it.range.first) } ?: a }.trimEnd('.', '\''), m.groupValues[1].trim().trimEnd(','), true) }.toList()
        if (quoted.isNotEmpty()) return quoted
        val dashes = DASH.findAll(line).count()
        if (dashes == 0) {
            val m = PLAIN_BY.find(line) ?: return emptyList()
            val title = m.groupValues[1].trim('"', '“', '”', ' '); val artist = m.groupValues[2].trimEnd('.', '!', ' ')
            return if (words(title) <= 8 && words(artist) <= 5 && capital(title) && capital(artist) && remark(title) == null) listOf(song(artist, title, false)) else emptyList()
        }
        // Several on a line, only when every piece is one: "Earth, Wind & Fire - September" is not two.
        if (dashes > 1) for (split in SEPARATORS) {
            val parts = split.split(line).filter { it.isNotBlank() }
            if (parts.size > 1 && parts.all { DASH.findAll(it).count() == 1 }) return parts.mapNotNull { pair(it) }
        }
        return listOfNotNull(pair(line))
    }

    /** Without the time in front ("03:20 Artist - Title"), unless what is left would name no song ("4:44 - Jay-Z"). */
    private fun untimed(line: String): String {
        val rest = TIME_FIRST.replace(line, "").trim()
        return if (rest.isNotEmpty() && (DASH.containsMatchIn(rest) || !DASH.containsMatchIn(line))) rest else line
    }

    /** "Artist - Title", or null when the words on either side are no name. */
    private fun pair(text: String): Found? {
        val sides = DASH.split(text.trim(), 2)
        if (sides.size != 2) return null
        val artist = sides[0].trim(' ', '"', '“', '”', '*', '_')
        var title = TIME_LAST.replace(sides[1].trim(), "").trim(' ', '*', '_', ',', ';')
        // "Artist - Title. And then what the person thinks of it": the sentence after it goes.
        // A short word before the point is an abbreviation ("Mr. Brightside", "Pt. 2").
        SENTENCE_END.find(title)?.let { title = title.take(it.range.first) }
        title = title.trimEnd('.').let { if (it.length > 2 && it.first() in "\"“„«" && it.last() in "\"”“»") it.drop(1).dropLast(1) else it }.trim('“', '”', ' ')
        if (artist.none { it.isLetterOrDigit() } || title.none { it.isLetterOrDigit() } || (artist + title).none { it.isLetter() }) return null
        if (artist.length > NAME || title.length > NAME || words(artist) > 8 || words(title) > 14) return null
        // "Mamma - compra il pane", "Tel - 333 1234567": who writes a name with a capital writes the title with one too; a number is a title up to a year's length.
        val sure = words(artist) <= 6 && words(title) <= 10 && remark(artist) == null && !artist.contains(Regex("""[!?:]\s""")) &&
            (title.any { it.isLetter() } || title.length <= 4) &&
            ((capital(artist) && capital(title)) || (!capital(artist) && words(artist) <= 3 && words(title) <= 5))
        return song(artist, title, sure)
    }

    private fun song(artist: String, title: String, sure: Boolean): Found {
        val t = CsvCodec.credited(Track(id = "", title = title, artists = CsvCodec.splitArtists(artist)), artist)
        return Found(CsvCodec.withStableId(t), sure)
    }

    private fun words(s: String): Int = s.split(Regex("""\s+""")).count { w -> w.any { it.isLetterOrDigit() } }
    /** Not a lower-case first letter; scripts without capitals pass. */
    private fun capital(s: String): Boolean = (s.firstOrNull { it.isLetter() } ?: s.firstOrNull { it.isDigit() })?.isLowerCase() == false
    private fun remark(s: String): String? = s.lowercase().replace('’', '\'').split(Regex("""[\s,]+""")).firstOrNull()?.takeIf { it in REMARK }

    private fun entities(s: String): String = if ('&' !in s) s else s
        .replace("&#39;", "'").replace("&#x27;", "'").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    // ------------------------------------------------------------------ the same song, named by several

    /**
     * [found] with each song once, where it first came: how many times it was named, sure when one of
     * them was, and written the way most wrote it ("Title - Artist" by one, "Artist - Title" by two:
     * the second). A song still known by its link alone is the same only as that link's.
     */
    fun merge(found: List<Found>): List<Found> {
        class Group { val all = ArrayList<Found>() }
        val groups = LinkedHashMap<String, Group>()
        for (f in found) {
            val key = if (!f.named) "link:" + (f.link?.let { TrackLinks.parse(it) } ?: f.track.id) else key(f.track)
            groups.getOrPut(key) { Group() }.all += f
        }
        return groups.values.map { g ->
            // Two may write the same song the two ways round: the way most of them (the first, if as many) wins.
            val best = g.all.groupBy { AiMatch.key(it.track) }.values.maxByOrNull { same -> same.sumOf { it.times } * 2 + (if (same[0] === g.all[0]) 1 else 0) }!!
            val shown = best.firstOrNull { it.track.isrc != null } ?: best.firstOrNull { it.track.album.isNotBlank() } ?: best.firstOrNull { it.track.durationMs > 0 } ?: best[0]
            shown.copy(sure = g.all.any { it.sure }, times = g.all.sumOf { it.times }, link = g.all.firstNotNullOfOrNull { it.link })
        }
    }

    private fun key(t: Track): String {
        // The same rules for both sides, as either may be the artist.
        fun plain(s: String) = Matcher.normalizeArtist(Matcher.normalizeTitle(s))
        val sides = listOf(plain(t.artists.firstOrNull().orEmpty()), plain(t.title))
        // A name of signs alone comes to nothing: then as written.
        return if (sides.any { it.isBlank() }) "raw:" + t.artistLine.lowercase() + "|" + t.title.lowercase() else sides.sorted().joinToString("|")
    }

    // ------------------------------------------------------------------ the links

    /**
     * [found] with the songs known by a link alone read from it ([describe]: title, artist), then each
     * song once. Those whose link did not answer, or past the first [most], are left out and counted.
     * [progress]: links read, of how many. [sure]: false for a link that turned out to be something else than a song.
     */
    suspend fun fill(found: List<Found>, progress: (Int, Int) -> Unit = { _, _ -> }, most: Int = MAX_LINKS, sure: (String) -> Boolean = { true }, describe: suspend (TrackLinks.Ref, String) -> Track?): Result {
        val ask = found.filter { !it.named && it.link != null }.take(most)
        if (ask.isEmpty()) return Result(merge(found.filter { it.named }), found.count { !it.named })
        val gate = Semaphore(4)
        val done = java.util.concurrent.atomic.AtomicInteger()
        val read = coroutineScope {
            ask.map { f ->
                async {
                    val t = gate.withPermit {
                        try { TrackLinks.parse(f.link!!)?.let { describe(it, f.link) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    }
                    progress(done.incrementAndGet(), ask.size)
                    f.link!! to t?.takeIf { it.title.isNotBlank() }
                }
            }.awaitAll()
        }.toMap()
        val songs = found.mapNotNull { f ->
            if (f.named) f else read[f.link]?.let { t -> f.copy(track = CsvCodec.withStableId(t), sure = f.sure && sure(f.link!!)) }
        }
        return Result(merge(songs), found.count { !it.named && read[it.link] == null })
    }

    /** The song behind a link: from the user's own account of its service when connected, else its public page. */
    suspend fun describe(env: Env, ref: TrackLinks.Ref, link: String): Track? = when (ref.service) {
        ShazamShare.SERVICE -> ShazamShare.track(link)
        TikTokShare.SERVICE -> (TikTokShare.sound(link) as? TikTokShare.Sound.Song)?.track
        else -> Providers.connectors().firstOrNull { it.requiresAuth && TrackLinks.matches(ref.service, it.serviceId) && it.isConnected(env) }?.let { own ->
            try { own.track(env, ref.trackId) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }?.takeIf { it.title.isNotBlank() }
        } ?: TrackLookup.describe(ref, link)
    }

    /** [text] without Trackhop's own links, and the songs that travel in them (in the first [UniversalLink.MAX_LINKS]), in their order. */
    fun ownLinks(text: String): Pair<String, List<Found>> {
        val out = ArrayList<Found>(); var changes = false; var links = 0
        val rest = UniversalLink.IN_TEXT.replace(text) { m ->
            if (links++ < UniversalLink.MAX_LINKS) UniversalLink.parse(m.groupValues[1])?.takeIf { it.kind.isEmpty() }?.also { if (it.update != null) changes = true }?.items?.filter { it.title.isNotBlank() && it.change >= 0 }?.forEach { i ->
                out += Found(CsvCodec.withStableId(CsvCodec.credited(Track(id = "", title = i.title, artists = CsvCodec.splitArtists(i.artist), isrc = i.isrc), i.artist)))
            }
            " "
        }
        // The lines above such a link say what changed, for a person: a song that went is no song of it ([LinkUpdates.Message.words]).
        return (if (changes) rest.lines().filterNot { it.startsWith("+ ") || it.startsWith("− ") }.joinToString("\n") else rest) to out
    }

    // ------------------------------------------------------------------ the user's own AI

    /**
     * What the user's AI found, beside what [read] did: a song the text really names (its title is in
     * it) is sure, any other is only the AI's guess and is listed as one.
     */
    fun withAi(found: List<Found>, ai: List<Track>, text: String): List<Found> {
        fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).lowercase()
            .replace(Regex("""\p{M}+|['’`]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
        val flat = " " + plain(tidy(text).text) + " "
        val more = ai.filter { it.title.isNotBlank() }.map { t ->
            val title = plain(t.title)
            Found(CsvCodec.withStableId(Track(id = "", title = t.title, artists = t.artists)), sure = title.isNotBlank() && " $title " in flat, times = 0)
        }
        return merge(found + more).map { if (it.times == 0) it.copy(times = 1) else it }
    }

    /**
     * What a search of a text came to: [aiError] is why the user's AI added nothing (the rest is there
     * all the same). [read] and [aiRead]: how many characters were read, by Trackhop and by the AI,
     * where the text was longer; null when it was read whole. [tooManyLinks]: it had more of Trackhop's own links than are read. [chat]: what was read, when it was an exported chat.
     */
    data class Outcome(val songs: List<Found>, val unread: Int, val aiError: String? = null, val read: Int? = null, val aiRead: Int? = null, val chat: ChatExport.Read? = null, val tooManyLinks: Boolean = false)

    /** Everything at once, for the app, the web page, the API and the command line: [read], the links ([fill]), and [ai] when the user asked for theirs. */
    suspend fun find(env: Env, given: String, ai: AiClient.Config? = null, progress: (Int, Int) -> Unit = { _, _ -> }): Outcome {
        val (text, own) = withContext(Dispatchers.Default) { ownLinks(given) }
        val many = UniversalLink.tooMany(given)
        val found = withContext(Dispatchers.Default) { readUntil(text) }
        val r = fill(own + found.songs, progress) { ref, link -> describe(env, ref, link) }
        if (ai == null) return Outcome(r.songs, r.unread, read = found.chars, tooManyLinks = many)
        val tidy = tidy(text).text
        val more = try { AiClient.songsIn(ai, tidy) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return Outcome(r.songs, r.unread, e.message ?: e.javaClass.simpleName, found.chars, tooManyLinks = many)
        }
        return Outcome(withAi(r.songs, more, tidy), r.unread, read = found.chars, aiRead = AiClient.textRead(ai, tidy), tooManyLinks = many)
    }
}
