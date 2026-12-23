package com.xlollx.songport.sync

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.AiMatch
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The songs named in a text that is not a list: a discussion copied from a page, a chat, a
 * newsletter. Two things are read: links to a song on a music service, and names written as
 * "Artist - Title" (in a line of their own, several on a line, with a time or a number in front) or
 * "Title" by Artist. What only looks like one is kept apart ([Found.sure] is false): the list is for
 * a person to go through, not to be taken whole.
 *
 * No page is ever opened for its text: a link to a discussion alone says so ([onlyPage]), and the
 * person copies the words themselves. [read] and [merge] are pure; [fill] asks about the links.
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

    /** The longest text read, and the most links asked about: a page copied whole fits well inside. */
    const val MAX_CHARS = 1_000_000
    const val MAX_LINKS = 300

    private val URL = Regex("""https?://[^\s<>"'\\\])]+|spotify:track:[A-Za-z0-9]+""")
    private val ANY_LINK = Regex("""(?:https?://|www\.)\S+|\b(?:[a-z0-9-]+\.)*(?:reddit\.com|redd\.it)/\S+""", RegexOption.IGNORE_CASE)
    private val MD_LINK = Regex("""\[([^\]\[]{1,200})]\((https?://[^)\s]+)(?:\s+"[^"]*")?\)""")
    private val DASH = Regex("""\s+[-–—―]\s+""")
    private val INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\uFEFF\\u00AD]")

    /** Bullets, quote marks and heading signs in front of a line; a number of a list; a time in a mix. */
    private val BULLET = Regex("""^[\s>•·▪◦●‣*+#|\-–—]+(?=\S)""")
    private val NUMBER = Regex("""^\(?#?\d{1,3}\s*[.):\]]\s+|^#\d{1,3}\s+|^\d{1,3}\s+[-–—]\s+(?=.*\S\s+[-–—―]\s+\S)""")
    private val TIME_FIRST = Regex("""^[\[(]?(?:\d{1,2}:)?\d{1,2}:\d{2}[\])]?\s*(?:[-–—:|]\s*)?""")
    private val TIME_LAST = Regex("""\s*[\[(]?\b(?:\d{1,2}:)?\d{1,2}:\d{2}[\])]?$""")

    /** "Title" by Artist, in the quotes of any keyboard: the name goes on while its words are capitalised. */
    private val QUOTED_BY = Regex("""["“”„«]([^"“”„«»\n]{1,90})["”“»],?\s+(?:by|di|von|de|par|por|od|от)\s+((?:\p{Lu}|\d)[^\s,;:!?()"]*(?:\s+(?:(?:\p{Lu}|\d|&)[^\s,;:!?()"]*|(?:the|of|and|de|la|le|los|el|von|van|der|y|e|du)(?=\s+(?:\p{Lu}|\d))))*)""")

    /** A whole short line "Title by Artist": as good as a guess. */
    private val PLAIN_BY = Regex("""^(\S.{0,70}?)\s+by\s+(\S.{0,50})$""")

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

    /** True when [text] is no more than the address of a page (with its title, as a share sends it) and names no song. */
    fun onlyPage(text: String): Boolean {
        val t = INVISIBLE.replace(text, "").trim()
        val link = ANY_LINK.find(t) ?: return false
        if (URL.findAll(t).any { TrackLinks.parse(it.value) != null }) return false
        val words = ANY_LINK.replace(t, " ").trim()
        // A share's own title is one line; more than that is a text to read.
        return link.value.isNotEmpty() && words.lines().count { it.isNotBlank() } <= 1 && words.length <= 300 && read(words).none { it.sure }
    }

    /** True for a plain list, a song a line: "Paste a list" reads that as it is, with nothing to go through. */
    fun isList(text: String): Boolean {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (lines.size < 2 || lines.any { ANY_LINK.containsMatchIn(it) }) return false
        return lines.count { l -> songsOf(l).let { it.size == 1 && it[0].sure } } >= (lines.size * 4 + 4) / 5
    }

    /** The links to a song in [text], each once. */
    fun links(text: String): List<String> = URL.findAll(text).map { it.value.trimEnd('.', ',', ';') }.filter { TrackLinks.parse(it) != null }
        .distinctBy { TrackLinks.parse(it) }.toList()

    /** Every song [text] names, in its order, each once. Those known by a link alone still need [fill]. */
    fun read(text: String): List<Found> {
        val out = ArrayList<Found>()
        for (raw in INVISIBLE.replace(text.take(MAX_CHARS), "").lineSequence()) {
            var line = entities(raw).replace("\\-", "-").trim()
            if (line.isEmpty()) continue
            val linked = ArrayList<Found>()
            fun link(address: String, label: String?) {
                val url = address.trimEnd('.', ',', ';')
                val ref = TrackLinks.parse(url) ?: return
                if (linked.any { TrackLinks.parse(it.link!!) == ref }) return
                val name = label?.let { songsOf(it).singleOrNull()?.takeIf { s -> s.sure } }
                linked += Found(name?.track ?: Track(id = ref.trackId, title = ""), link = url)
            }
            line = MD_LINK.replace(line) { m ->
                if (TrackLinks.parse(m.groupValues[2]) != null) { link(m.groupValues[2], m.groupValues[1]); " " } else m.groupValues[1]
            }
            line = URL.replace(line) { m -> link(m.value, null); " " }
            val names = songsOf(ANY_LINK.replace(line, " "))
            // "Artist - Title https://…": one song, said twice.
            if (linked.size == 1 && names.size == 1 && !linked[0].named) out += linked[0].copy(track = names[0].track)
            else { out += names; out += linked }
        }
        return merge(out)
    }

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
        if (dashes > 1) for (split in listOf(Regex("""\s*[;|]\s*"""), Regex("""\s+/\s+"""), Regex("""\s*,\s+"""))) {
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
        if (words(artist) > 8 || words(title) > 14) return null
        val sure = words(artist) <= 6 && words(title) <= 10 && remark(artist) == null && !artist.contains(Regex("""[!?:]\s""")) &&
            ((capital(artist) && capital(title)) || (words(artist) <= 3 && words(title) <= 5))
        return song(artist, title, sure)
    }

    private fun song(artist: String, title: String, sure: Boolean): Found {
        val t = CsvCodec.credited(Track(id = "", title = title, artists = CsvCodec.splitArtists(artist)), artist)
        return Found(CsvCodec.withStableId(t), sure)
    }

    private fun words(s: String): Int = s.split(Regex("""\s+""")).count { w -> w.any { it.isLetterOrDigit() } }
    /** Not a lower-case first letter; scripts without capitals pass. */
    private fun capital(s: String): Boolean = s.firstOrNull { it.isLetterOrDigit() }?.isLowerCase() == false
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
            val shown = best.firstOrNull { it.track.isrc != null } ?: best.firstOrNull { it.track.album.isNotBlank() } ?: best[0]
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
     * song once. Those whose link did not answer are left out and counted. [progress]: links read, of
     * how many.
     */
    suspend fun fill(found: List<Found>, progress: (Int, Int) -> Unit = { _, _ -> }, describe: suspend (TrackLinks.Ref, String) -> Track?): Result {
        val ask = found.filter { !it.named && it.link != null }.take(MAX_LINKS)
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
            if (f.named) f else read[f.link]?.let { t -> f.copy(track = CsvCodec.withStableId(t)) }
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

    // ------------------------------------------------------------------ the user's own AI

    /**
     * What the user's AI found, beside what [read] did: a song the text really names (its title is in
     * it) is sure, any other is only the AI's guess and is listed as one.
     */
    fun withAi(found: List<Found>, ai: List<Track>, text: String): List<Found> {
        fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).lowercase()
            .replace(Regex("""\p{M}+|['’`]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
        val flat = " " + plain(text.take(MAX_CHARS)) + " "
        val more = ai.filter { it.title.isNotBlank() }.map { t ->
            val title = plain(t.title)
            Found(CsvCodec.withStableId(Track(id = "", title = t.title, artists = t.artists)), sure = title.isNotBlank() && " $title " in flat, times = 0)
        }
        return merge(found + more).map { if (it.times == 0) it.copy(times = 1) else it }
    }

    /** What a search of a text came to: [aiError] is why the user's AI added nothing (the rest is there all the same). */
    data class Outcome(val songs: List<Found>, val unread: Int, val aiError: String? = null)

    /** Everything at once, for the app, the web page, the API and the command line: [read], the links ([fill]), and [ai] when the user asked for theirs. */
    suspend fun find(env: Env, text: String, ai: AiClient.Config? = null, progress: (Int, Int) -> Unit = { _, _ -> }): Outcome {
        val r = fill(read(text), progress) { ref, link -> describe(env, ref, link) }
        if (ai == null) return Outcome(r.songs, r.unread)
        val more = try { AiClient.songsIn(ai, text.take(MAX_CHARS)) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return Outcome(r.songs, r.unread, e.message ?: e.javaClass.simpleName)
        }
        return Outcome(withAi(r.songs, more, text), r.unread)
    }
}
