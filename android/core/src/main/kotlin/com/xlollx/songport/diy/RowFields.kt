package com.xlollx.songport.diy

import com.xlollx.songport.diy.Meaning.Attribute
import com.xlollx.songport.diy.Meaning.Thing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One place under the rows of a list (`track.title`) and what the rows have there. */
internal class Column(val path: JsonPath, private val rows: Int) {
    private val cells = LinkedHashMap<Int, MutableList<JsonPrimitive>>()
    val meaning = Meaning.of(path)

    /** Several values to a row (`artists[*].name`). */
    val many = path.steps.any { it == JsonPath.All }
    val names = path.steps.count { it is JsonPath.Name }

    fun add(row: Int, value: JsonPrimitive) { cells.getOrPut(row) { ArrayList(1) }.add(value) }

    fun text(row: Int): String = cells[row]?.joinToString(", ") { it.content.trim() }.orEmpty()

    /** The rows' values, the empty ones left out. */
    val texts: List<String> by lazy { (0 until rows).map { text(it) }.filter { it.isNotEmpty() } }
    val filled: Double by lazy { texts.size.toDouble() / rows }
    val distinct: Double by lazy { if (texts.isEmpty()) 0.0 else texts.toSet().size.toDouble() / texts.size }
    val isText: Boolean by lazy { cells.values.all { c -> c.all { it.isString } } }
    val isFlag: Boolean by lazy { cells.values.all { c -> c.all { !it.isString && (it.content == "true" || it.content == "false") } } }
    val numbers: List<Double> by lazy { if (isFlag) emptyList() else texts.mapNotNull { t -> t.takeIf { it.length <= 20 }?.toDoubleOrNull() } }
    val allNumbers: Boolean by lazy { texts.isNotEmpty() && numbers.size == texts.size }

    fun share(test: (String) -> Boolean): Double = if (texts.isEmpty()) 0.0 else texts.count(test).toDouble() / texts.size
}

/** The fields found for one reading of a list (as songs, or as playlists), and how good they are, 0 to 1. */
internal class Picked(val fields: Map<RowField, Column>, val quality: Double, /** Fields another place could give as well, with other values. */ val doubts: Set<RowField>)

/**
 * What the rows of a list are: every value up to [DEPTH] names under a row, and which of them is the title, the artist, the
 * length, the code. By value first (a title differs from row to row, a length lies between half a minute and two hours), by name second.
 */
internal class RowFields(
    rows: List<JsonObject>,
    /** What the way to the list speaks of last (`playlist.items`: a playlist, and its rows are songs). */
    private val listThing: Thing?,
    /** What the list itself is called (`albums.items`: albums). */
    private val listOf: Thing? = null,
) {
    val sample: List<JsonObject> = if (rows.size <= SAMPLE) rows else rows.take(SAMPLE / 2) + (0 until SAMPLE / 2).map { rows[SAMPLE / 2 + it * (rows.size - SAMPLE / 2) / (SAMPLE / 2)] }
    private val byPath = LinkedHashMap<List<JsonPath.Step>, Column>()
    val columns: Collection<Column> get() = byPath.values

    init {
        sample.forEachIndexed { i, r -> walk(i, r, emptyList(), 0, 0) }
    }

    private fun walk(row: Int, e: JsonElement, at: List<JsonPath.Step>, names: Int, alls: Int) {
        when (e) {
            is JsonObject -> if (names < DEPTH && e.size <= 200) for ((k, v) in e) if (v !is JsonNull && JsonPath.names(k)) walk(row, v, at + JsonPath.Name(k), names + 1, alls)
            is JsonArray -> {
                if (at.isEmpty() || e.isEmpty()) return
                if (alls < 2) for (x in e.take(12)) walk(row, x, at + JsonPath.All, names, alls + 1)
                // Columns by their place (`flexColumns[0]`): only in short lists, only one inside another's cell.
                if (alls == 0 && e.size <= 6) for (n in 0 until minOf(e.size, 4)) walk(row, e[n], at + JsonPath.At(n), names, 0)
            }
            is JsonNull -> {}
            is JsonPrimitive -> {
                if (e.content.length > 2_000) return
                val c = byPath[at] ?: run {
                    if (byPath.size >= COLUMNS) return
                    Column(JsonPath.of(at, false) ?: return, sample.size).also { byPath[at] = it }
                }
                c.add(row, e)
            }
        }
    }

    /** What the rows call themselves (`"kind":"track"`): the thing most of them say. */
    val calledBy: Thing? by lazy {
        val said = columns.filter { it.meaning.attribute == Attribute.KIND && !it.many && it.names <= 4 && (it.meaning.of == null || it.meaning.of == Thing.SONG || it.meaning.of == Thing.PLAYLIST) && it.isText }
            .sortedBy { it.names }
            .firstNotNullOfOrNull { c -> c.texts.mapNotNull { kindOf(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value * 2 > sample.size }?.key }
        said
    }

    private fun kindOf(word: String): Thing? {
        if (word.length > 60) return null
        val w = Meaning.words(word)
        if (w.any { it in otherKinds }) return Thing.OTHER
        // "playlistItem", "playlist-track": a row of a playlist is a song.
        if ("playlist" in w && w.last() in setOf("item", "entry", "track", "song", "video")) return Thing.SONG
        return Meaning.things(word).let { if (it.size == 1) it.first() else if (Thing.PLAYLIST in it) Thing.PLAYLIST else null }
    }

    private fun titleValue(c: Column): Double {
        if (!c.isText || c.many || c.texts.isEmpty()) return 0.0
        if (c.share { it.length > 200 || isAddress(it) || isDate(it) || looksHex(it) } > 0.2) return 0.0
        val sames = when { c.distinct >= 0.75 -> 1.0; c.distinct >= 0.5 -> 0.7; sample.size < 6 && c.distinct >= 0.4 -> 0.5; else -> 0.0 }
        val words = c.share { t -> !looksCode(t) && !isSlug(t) }
        val numbers = c.share { t -> t.all { it.isDigit() || it == '.' || it == ':' } }
        return sames * (if (words >= 0.6) 1.0 else 0.35) * (if (numbers > 0.5) 0.1 else 1.0) * minOf(1.0, c.filled * 1.05)
    }

    private fun titleName(c: Column, own: Thing): Double {
        val m = c.meaning
        val ours = m.of == null || m.of == own
        // `album.tracks.title` is a song's; `track.album.title` is not.
        if (!ours) return 0.0
        return when (m.attribute) {
            Attribute.TITLE -> 1.0
            null -> if (m.of == own) 0.8 else 0.2
            Attribute.LESSER_TITLE -> 0.45
            Attribute.TEXT -> 0.4
            Attribute.SLUG, Attribute.LINK, Attribute.ID, Attribute.KIND, Attribute.COUNT, Attribute.LENGTH, Attribute.ISRC, Attribute.PLACE -> 0.0
            Attribute.OTHER -> 0.15
        }
    }

    private fun idScore(c: Column, own: Thing, title: Column): Double {
        if (c.many || c.isFlag || c.texts.isEmpty() || c.path == title.path) return 0.0
        val m = c.meaning
        if (m.of != null && m.of != own) return 0.0
        // `playlist_track_id`: a place in a playlist.
        if (own == Thing.SONG && "playlist" in m.words) return 0.0
        val name = when (m.attribute) { Attribute.ID -> 1.0; Attribute.SLUG -> 0.6; Attribute.LINK -> 0.45; null -> if (m.of == own) 0.3 else 0.0; else -> 0.0 }
        if (name == 0.0 || c.share { it.length > 300 || it.any { x -> x == ' ' || x == '\n' } } > 0.05) return 0.0
        // The same song twice in a playlist is no reason to doubt its code.
        val distinct = if (c.distinct >= 0.9 || c.texts.size - c.texts.toSet().size <= 1) 1.0 else if (c.distinct >= 0.7) 0.7 else 0.0
        val near = if (parent(c) == parent(title)) 1.0 else if (parent(title).startsWith(parent(c)) || parent(c).startsWith(parent(title))) 0.9 else 0.75
        val all = c.path.steps.filterIsInstance<JsonPath.Name>().flatMap { Meaning.words(it.name) }
        // What the site counts its visitors with is made for the counting.
        if (all.any { it in counting }) return 0.0
        // `uid` is as often the row's or the user's; `acr_id`, `spotifyId` belong to somebody else.
        val plain = if (m.words == listOf("id")) 1.0 else if ("uid" in m.words) 0.9 else if (m.words.size > 1 && m.of == null) 0.85 else 0.97
        return name * distinct * near * plain * c.filled
    }

    /** Its own name says it is a song's code: `trackId`, `SNG_ID`. */
    private fun ofSong(c: Column) = !c.many && c.meaning.attribute == Attribute.ID && c.meaning.words.size > 1 && c.meaning.of == Thing.SONG && Meaning.things(c.path.steps.filterIsInstance<JsonPath.Name>().last().name) == setOf(Thing.SONG)

    private fun parent(c: Column) = c.path.steps.dropLast(1).joinToString(".")

    private fun artistScore(c: Column): Double {
        if (!c.isText || c.texts.isEmpty()) return 0.0
        val m = c.meaning
        if (m.attribute != Attribute.TITLE && m.attribute != Attribute.TEXT && m.attribute != null) return if (m.attribute == Attribute.LESSER_TITLE && "subtitle" in m.words) 0.25 * artistValue(c) else 0.0
        val name = when (m.of) { Thing.ARTIST -> 1.0; Thing.PERSON -> 0.55; else -> return 0.0 }
        val lower = if (Thing.ALBUM in m.inside) 0.5 else 1.0
        val all = c.path.steps.filterIsInstance<JsonPath.Name>().flatMap { Meaning.words(it.name) }
        val role = if (all.any { it == "featured" || it == "featuring" || it == "remixer" || it == "composer" || it == "album" }) 0.6 else if (all.any { it == "primary" || it == "main" }) 1.0 else if (all.any { it == "creator" || it == "author" }) 0.85 else 0.97
        // The first of several artists is less than all of them.
        val first = if (!c.many && c.path.steps.any { it is JsonPath.At }) 0.9 else 1.0
        // The same name on every row is more often whose playlist it is.
        val varies = if (c.texts.size >= 5 && c.texts.toSet().size == 1) 0.7 else 1.0
        return name * lower * role * first * varies * artistValue(c)
    }

    private fun artistValue(c: Column): Double =
        // Everybody who worked on it, in one text.
        (if (c.share { it.length > 60 } > 0.3) 0.6 else 1.0) * if (c.share { it.length > 300 || isAddress(it) || isDate(it) || looksHex(it) || it.all { x -> x.isDigit() } } > 0.2) 0.0 else minOf(1.0, c.filled * 1.1) * (if (c.share { looksCode(it) } > 0.6) 0.4 else 1.0)

    private fun lengthOf(c: Column): Pair<RowField, Double>? {
        if (c.many || c.texts.isEmpty() || c.isFlag) return null
        val named = c.meaning.attribute == Attribute.LENGTH && c.meaning.of.let { it == null || it == Thing.SONG }
        if (c.share { clock.matches(it) } >= 0.8) return RowField.DURATION_TEXT to (if (named) 1.0 else 0.75) * c.filled
        if (!named) return null
        if (c.share { it.length > 2 && isoLength.matches(it) } >= 0.8) return RowField.DURATION_TEXT to c.filled
        if (!c.allNumbers) return null
        val n = c.numbers.filter { it > 0 }.sorted()
        if (n.size < c.texts.size * 0.6) return null
        val middle = n[n.size / 2]
        if (n.size >= 6 && n.toSet().size < 3) return null
        return when {
            middle in 45.0..3_600.0 && n.count { it in 5.0..14_400.0 } >= n.size * 0.9 -> RowField.DURATION_SEC to c.filled
            middle in 45_000.0..3_600_000.0 && n.count { it in 5_000.0..14_400_000.0 } >= n.size * 0.9 -> RowField.DURATION_MS to c.filled
            else -> null
        }
    }

    private fun <T> best(all: Collection<Column>, score: (Column) -> Double, make: (Column, Double, Column?, Double) -> T): T? {
        val s = all.map { it to score(it) }.filter { it.second > 0.0 }.sortedWith(compareByDescending<Pair<Column, Double>> { it.second }.thenBy { it.first.names }.thenBy { it.first.path.steps.size })
        val first = s.firstOrNull() ?: return null
        val other = s.drop(1).firstOrNull { it.first.path != first.first.path && saysOther(it.first, first.first) }
        return make(first.first, first.second, other?.first, other?.second ?: 0.0)
    }

    /** Whether two places tell different things: `artist` and `artists[*].name` usually do not. */
    private fun saysOther(a: Column, b: Column): Boolean {
        var different = 0
        for (i in sample.indices) {
            val x = a.text(i).lowercase(); val y = b.text(i).lowercase()
            if (x.isEmpty() || y.isEmpty()) continue
            if (!x.contains(y) && !y.contains(x)) different++
        }
        return different > sample.size * 0.2
    }

    /** After [asSongs] found none: titles and artists are there, and no code tells the songs apart. */
    var codeless = false
        private set

    /** Read as a list of songs; null when the rows are not songs. */
    fun asSongs(): Picked? {
        if (calledBy != null && calledBy != Thing.SONG) return null
        if (calledBy == null && listOf != null && listOf != Thing.SONG) return null
        // Rows that hold lists of songs themselves (a chart, an episode, a playlist) are no songs.
        if (columns.any { c -> c.meaning.attribute.let { it == Attribute.TITLE || it == Attribute.ID } && c.path.steps.zipWithNext().any { (a, b) -> a is JsonPath.Name && b == JsonPath.All && Meaning.things(a.name) == setOf(Thing.SONG) } }) return null
        val doubts = HashSet<RowField>()
        val fields = LinkedHashMap<RowField, Column>()
        val (title, titleScore) = best(columns, { titleValue(it) * (0.25 + 0.75 * titleName(it, Thing.SONG)) * (if (titleName(it, Thing.SONG) == 0.0) 0.0 else 1.0) }) { c, s, o, t -> if (o != null && t > s * CLOSE) doubts += RowField.TITLE; c to s } ?: return null
        if (titleScore < 0.4) return null
        // `videoId` beside `id`: the song's code, and that of its place in the playlist.
        val named = columns.filter { ofSong(it) && idScore(it, Thing.SONG, title) >= 0.5 }
        // `catalogId` beside the row's own: one is the song for everybody, the other its copy in one user's library.
        val catalogue = columns.filter { c -> !c.many && c.filled == 1.0 && c.distinct >= 0.9 && c.meaning.attribute == Attribute.ID && c.meaning.words.any { it == "catalog" || it == "catalogue" } }.minByOrNull { it.names }
        val (id, idScore) = best(columns, { c -> idScore(c, Thing.SONG, title) * (if (c.meaning.words == listOf("id") && c.names <= 2 && parent(c) != parent(title) && named.any { n -> n.names >= c.names && saysOther(n, c) }) 0.6 else 1.0) }) { c, s, _, _ -> c to s } ?: run { codeless = columns.any { artistScore(it) >= 0.5 }; return null }
        if (idScore < 0.3) { codeless = true; return null }
        fields[RowField.ID] = catalogue ?: id; fields[RowField.TITLE] = title
        var artist = 0.0
        best(columns.filter { it.path != title.path }, ::artistScore) { c, s, o, t -> if (s >= 0.2) { fields[RowField.ARTISTS] = c; artist = s; if (o != null && t > s * CLOSE) doubts += RowField.ARTISTS } }
        var length = 0.0
        columns.mapNotNull { c -> lengthOf(c)?.let { Triple(c, it.first, it.second) } }.sortedWith(compareByDescending<Triple<Column, RowField, Double>> { it.third }.thenBy { it.first.names }).firstOrNull()?.let { (c, f, s) -> fields[f] = c; length = s }
        val isrc = columns.filter { !it.many && it.isText && it.texts.isNotEmpty() && it.filled >= 0.2 && it.share { t -> isrc.matches(t) } >= 0.8 }.minByOrNull { it.names }
        if (isrc != null) fields[RowField.ISRC] = isrc
        val album = columns.filter { !it.many && it.isText && it.meaning.of == Thing.ALBUM && it.meaning.attribute.let { a -> a == null || a == Attribute.TITLE } && Thing.ARTIST !in it.meaning.inside && it.path != title.path && it.share { t -> isAddress(t) || isDate(t) || looksHex(t) || t.length > 300 } < 0.1 }
            .maxWithOrNull(compareBy<Column> { it.filled }.thenBy { -it.names })
        if (album != null) fields[RowField.ALBUM] = album
        if (artist < 0.2 && length < 0.4 && isrc == null) return null
        entry(id, title)?.let { fields[RowField.ENTRY] = it }
        val quality = (3 * titleScore + 2 * idScore + 2 * artist + 2 * length) / 9 + (if (isrc != null) 0.1 else 0.0) + (if (album != null) 0.04 else 0.0) + (if (calledBy == Thing.SONG) 0.06 else 0.0)
        return Picked(fields, minOf(1.0, quality), doubts)
    }

    /** The row's own code, where a song may come twice: a code outside the song itself. */
    private fun entry(id: Column, title: Column): Column? = columns.filter { c ->
        !c.many && c.path != id.path && c.meaning.attribute.let { it == Attribute.ID || it == Attribute.OTHER } && c.distinct == 1.0 && c.filled == 1.0 && c.share { it.length in 1..200 && ' ' !in it } == 1.0 &&
            c.path.toString().substringAfterLast('.').lowercase().let { n -> n == "uid" || n == "cursor" || n.contains("entry") || n.contains("item_id") || n.contains("itemid") || n.contains("setvideoid") || n.contains("playlist_track") || n.contains("playlisttrack") } &&
            (parent(c) != parent(title) || c.meaning.words.size > 1)
    }.minByOrNull { it.names }

    /** Read as a list of playlists; [said]: something around the list says playlists. Null when the rows are not playlists. */
    fun asPlaylists(said: Boolean): Picked? {
        if (calledBy != null && calledBy != Thing.PLAYLIST) return null
        val called = calledBy == Thing.PLAYLIST
        if (!called && listThing != null && listThing != Thing.PLAYLIST) return null
        val doubts = HashSet<RowField>()
        val (name, nameScore) = best(columns, { titleValue(it) * (0.25 + 0.75 * titleName(it, Thing.PLAYLIST)) * (if (titleName(it, Thing.PLAYLIST) == 0.0) 0.0 else 1.0) }) { c, s, o, t -> if (o != null && t > s * CLOSE) doubts += RowField.NAME; c to s } ?: return null
        val (id, idScore) = best(columns, { idScore(it, Thing.PLAYLIST, name) }) { c, s, _, _ -> c to s } ?: return null
        if (nameScore < 0.4 || idScore < 0.3) return null
        val fields = linkedMapOf(RowField.ID to id, RowField.NAME to name)
        val count = columns.filter { c ->
            val m = c.meaning
            !c.many && !c.isFlag && c.allNumbers && c.filled >= 0.6 && c.numbers.all { it >= 0 && it <= 100_000 && it % 1.0 == 0.0 } &&
                // "songs": 12 and "tracks.total", never the likes or the plays.
                (m.attribute == Attribute.COUNT && (m.of == null || m.of == Thing.SONG) && m.words.none { it in notSongs } || m.attribute == null && m.of == Thing.SONG)
        }.maxWithOrNull(compareBy<Column> { if (it.meaning.of == Thing.SONG) 1 else 0 }.thenBy { -it.names })
        if (count != null) fields[RowField.COUNT] = count
        val ownWords = columns.any { it.meaning.of == Thing.PLAYLIST && it.names <= 3 }
        val songish = columns.any { !it.isFlag && it.meaning.attribute == Attribute.ISRC || !it.isFlag && it.meaning.of == Thing.ALBUM && it.meaning.attribute != Attribute.COUNT }
        val evidence = called || listThing == Thing.PLAYLIST || said || ownWords
        if (songish && !called && listThing != Thing.PLAYLIST) return null
        // Names with a code are anything: a menu, the genres. Something has to say playlists, or how many songs there are.
        if (!evidence && count?.meaning?.of != Thing.SONG) return null
        val quality = (3 * nameScore + 2 * idScore + 1.5 * (if (count != null) 1.0 else 0.35)) / 6.5 * (if (called || listThing == Thing.PLAYLIST || ownWords) 1.0 else if (said) 0.92 else 0.8)
        return Picked(fields, minOf(1.0, quality), doubts)
    }

    companion object {
        const val DEPTH = 8
        private const val SAMPLE = 40
        private const val COLUMNS = 500
        private const val CLOSE = 0.85
        private val clock = Regex("""\d{1,2}(:[0-5]\d){1,2}""")
        private val isoLength = Regex("""PT(\d+H)?(\d+M)?(\d+(\.\d+)?S)?""")
        private val isrc = Regex("""[A-Za-z]{2}-?[A-Za-z0-9]{3}-?\d{2}-?\d{5}""")
        private val date = Regex("""\d{4}-\d{2}(-\d{2})?([T ].*)?|\d{1,2}/\d{1,2}/\d{2,4}|\d{4}""")
        private val counting = setOf("metric", "impression", "tracking", "analytic", "click", "telemetry", "event")
        private val slug = Regex("""[a-z0-9]+([-_][a-z0-9]+)+""")
        private val otherKinds = setOf("episode", "podcast", "show", "audiobook", "chapter", "ad", "banner", "station", "radio", "event", "menu", "button", "image", "breadcrumb", "listitem", "question", "string", "integer", "boolean")
        private val notSongs = setOf("like", "fan", "follower", "favorite", "favourite", "play", "listen", "listener", "comment", "view", "share", "repost", "subscriber", "duration", "page", "download", "vote", "limit", "offset", "position", "order")

        fun isAddress(t: String) = t.startsWith("http://") || t.startsWith("https://") || t.startsWith("//") || t.startsWith("/") && t.length > 1 && ' ' !in t
        fun isDate(t: String) = t.length in 4..40 && date.matches(t)
        fun isSlug(t: String) = t.length <= 200 && slug.matches(t)
        fun looksHex(t: String) = t.length >= 16 && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == '-' } && t.any { it.isDigit() }

        /** `6EM64w9`, `dQw4w9WgXcQ`, `spotify:track:x1`: one piece, with digits among its letters or colons. */
        fun looksCode(t: String) = t.length >= 5 && ' ' !in t && t.all { it.code < 128 } && (t.count { it.isDigit() } >= 1 && t.any { it.isLetter() } && t.none { it == '\'' } || t.count { it == ':' } >= 2)
    }
}
