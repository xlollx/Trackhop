package com.xlollx.songport.diy

import com.xlollx.songport.diy.Meaning.Thing
import com.xlollx.songport.plugins.PluginManifests
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Why a list was not found, or was found and cannot be read again. [words]: what the user reads, in plain English. */
enum class NotFound(val words: String) {
    NOTHING_SEEN("The page did not ask the site for anything. Open the page again and scroll."),
    NO_LIST("Nothing on this page looks like a list of songs or playlists."),
    SIGNED("This site signs or locks every request in its own way, so Trackhop cannot repeat them. It is not your fault."),
    PACKED("This site sends its data in a form Trackhop cannot read yet. It is not your fault."),
    CODES_ONLY("This site sends the songs' codes first and their titles in other calls. Trackhop cannot put the two together yet."),
    NO_CODES("This site gives its songs no code of their own, so Trackhop could not tell them apart."),
    PAGES("The songs are there, but Trackhop could not work out how this site gives the next ones."),
    IN_PAGE("The songs are written inside the page itself. Trackhop cannot read those yet."),
    TOO_BIG("The site's answer was too big to read."),
    WRITES("This site asks for its lists with calls that could also change something, and Trackhop repeats only what surely reads."),
    KEY("This site puts a key in the address of its calls, and Trackhop does not write keys down."),
    OTHER_SITE("The lists come from another site than the one you opened, and Trackhop takes your sign-in to one site only."),
}

/** Why Trackhop asks instead of going on. */
enum class Doubt {
    /** Another list is nearly as good. */
    TWO_LISTS,

    /** Nothing ties the list to the playlist the user opened, or to the user's own playlists. */
    NOT_TIED,

    /** The site's own names say "recommended", "charts", "search"... */
    NOT_THEIRS,

    /** Fewer or more songs than the site counts. */
    COUNT,

    /** Two places could be the title, or the artist. */
    FIELDS,

    /** No artist, or no length: too little to be sure of. */
    THIN,

    /** One page only, as long as a page usually is, and nothing says it is all. */
    MAYBE_MORE,

    /** Something in the request changes and nothing says where it comes from. */
    REQUEST_CHANGES,
}

/** A row as the question "are these your songs?" shows it. A playlist has its name in [title] and its number of songs in [count]. */
data class FoundRow(val title: String, val artists: String = "", val durationMs: Long? = null, val count: Int? = null, val id: String = "")

/** A list that was found: how to read it again, and what the user is asked about it. */
class FoundList internal constructor(
    /** The recipe's part for this list; null when [problem] says why it cannot be repeated. */
    val call: ReadCall?,
    /** 0 to 1. */
    val confidence: Double,
    /** The first five. */
    val rows: List<FoundRow>,
    /** All the rows that came while the user scrolled. */
    val rowsRead: Int,
    /** How many the site says there are, where it says so. */
    val total: Int?,
    val doubts: Set<Doubt>,
    val problem: NotFound?,
    val where: FoundIn,
    /** What of the request is this user's alone (`me.1`): a recipe keeps it on the device. */
    val local: Map<String, String>,
    /** Names of the request's headers that a browser does not send by itself: what the site's script adds, the sign-in among them. */
    val headers: List<String>,
    /** The site's name the call goes to. */
    val host: String,
    internal val fields: Map<RowField, JsonPath>,
    internal val list: JsonPath,
    internal val titles: Set<String>,
    internal val all: List<FoundRow>,
) {
    /** Repeated rows of a page: a new look of the site changes them. */
    val lessSafe: Boolean get() = where == FoundIn.PAGE_ROWS
}

sealed interface Finding {
    /** One list, and nothing against it. The user still sees its first rows. */
    data class Sure(val list: FoundList) : Finding

    /** The best first, two at most: the user chooses. */
    data class Ask(val lists: List<FoundList>) : Finding

    /** [list]: found all the same, only not in a way a recipe can repeat. */
    data class None(val why: NotFound, val list: FoundList? = null) : Finding
}

/**
 * Finds, in what a music site's own page asks while its user looks at it, the list of their playlists, the songs of
 * one playlist and the way to the next page: [add] each call as it comes, then [playlists] after the first step and [tracks] after the second.
 * An answer is read once, when it comes; what is kept of it is small and has a limit. It never chooses when in doubt: it asks.
 */
class ListFinder {
    private class Row(val id: String, val title: String, val artists: String, val lengthMs: Long?, val count: Int?, val values: Map<JsonPath, String>)
    private class Seen(val path: JsonPath, val size: Int, val songs: Picked?, val playlists: Picked?, val songRows: List<Row>, val playlistRows: List<Row>, val labels: List<Pair<String, String>>, /** Songs named by their codes, their titles not there (in most of the rows). */ val coded: Coded?) {
        val stubs get() = coded != null
        val codes: Set<String> by lazy { coded?.rows?.mapTo(LinkedHashSet()) { it.id }.orEmpty() }
    }
    /** A list of codes in its own order: where a row has its code, and what the few rows that are whole songs have ([whole]). */
    private class Coded(val id: JsonPath, val whole: Picked?, val rows: List<Row>)
    private class Call(val step: GuideStep, val asked: Asked, val page: String?, val where: FoundIn, val name: String, val lists: List<Seen>, val singles: Singles, /** Its request names a playlist that is known, or the page's own. */ val tied: Boolean)

    private val calls = ArrayList<Call>()
    /** For the bench: whether songs told by code in one answer and whole in another are put together. */
    internal var details = true
    /** Codes of the playlists seen in the first step. */
    private val known = LinkedHashSet<String>()
    private var added = 0
    private var packed = 0
    private var tooBig = 0
    private var locked = 0
    private var codeless = 0
    private var writes = 0
    /** Told each call with what could be read of its answer, for the report on a site that could not be read ([SeenCalls]). */
    internal var told: ((Captured, List<PageData.Block>) -> Unit)? = null

    /** A call the page made, in the order they left. Cheap for what is no list; an answer is not kept. */
    fun add(step: GuideStep, call: Captured) {
        added++
        if (call.status !in 200..299 || call.method.uppercase().let { it != "GET" && it != "POST" }) { told?.invoke(call, emptyList()); return }
        if (call.answer == null || call.answer.length > RecipeLimits.ANSWER_BYTES) { told?.invoke(call, emptyList()); if (call.answer != null) tooBig++ else if (PageData.isPacked(call)) packed++; return }
        val blocks = PageData.of(call)
        told?.invoke(call, blocks)
        val asked = Asked(call)
        if (blocks.isEmpty()) {
            // A long answer nobody else can read, to a signed or packed question.
            if (call.answer.length > 1_000 && (asked.body == Asked.Body.UNREADABLE && Pages.isSigned(asked) || Pages.isSigned(asked))) locked++ else if (PageData.isPacked(call)) packed++
            return
        }
        for (b in blocks) {
            val singles = Singles(b.data)
            val lists = lists(b.data, call).toMutableList()
            // The last page of a list may have a row or two, or none: the same place as in the page before.
            for (before in calls.asReversed().asSequence().filter { it.step == step && it.where == b.where && it.asked.sameKind(asked) }.take(3)) for (s in before.lists) {
                if (lists.any { it.path == s.path }) continue
                val list = s.path.one(b.data) as? JsonArray ?: continue
                if (s.coded?.id == JsonPath.ROW) { lists += Seen(s.path, list.size, null, null, emptyList(), emptyList(), s.labels, bare(list)); continue }
                val rows = list.filterIsInstance<JsonObject>()
                lists += Seen(s.path, rows.size, s.songs, s.playlists, rows(rows, s.songs), rows(rows, s.playlists), s.labels, s.coded?.let { c -> coded(rows, c.id, c.whole) })
            }
            if (lists.isEmpty()) continue
            // What a change answers is often the list as it is now: never one to ask for again.
            if (!Reads.only(asked) || lists.any { !Reads.only(it.path) }) { writes++; continue }
            if (step == GuideStep.PLAYLISTS) for (s in lists) for (r in s.playlistRows) if (r.id.length >= 3 && known.size < 5_000) known += r.id
            val tied = step == GuideStep.PLAYLIST && (known.any { asked.carrying(it).isNotEmpty() } || call.page?.let { pieces(it) }.orEmpty().any { asked.carrying(it).isNotEmpty() })
            calls += Call(step, asked, call.page, b.where, b.name, lists, singles, tied)
        }
        // Too many: the least like a list goes, from the step that has more, those of a known playlist last.
        while (calls.size > KEPT) {
            val step2 = calls.count { it.step == GuideStep.PLAYLIST } * 2 >= calls.size
            calls.removeAt(calls.withIndex().filter { (it.value.step == GuideStep.PLAYLIST) == step2 }.minByOrNull { (_, c) -> (if (c.tied) 1.0 else 0.0) + c.lists.maxOf { maxOf(it.songs?.quality ?: 0.0, it.playlists?.quality ?: 0.0) } }!!.index)
        }
    }

    // ---- the lists of an answer

    private fun lists(root: JsonElement, call: Captured): List<Seen> {
        val out = ArrayList<Seen>()
        val said = Meaning.playlists(call.url.substringAfter("://").substringAfter('/')) || Meaning.playlists(call.body?.take(2_000).orEmpty()) || Meaning.playlists(call.page?.substringAfter("://")?.substringAfter('/').orEmpty())
        var looked = 0
        fun walk(e: JsonElement, at: List<JsonPath.Step>, above: List<JsonObject>) {
            if (looked > ARRAYS || at.size > JsonPath.MAX_STEPS) return
            when (e) {
                is JsonObject -> e.forEach { (k, v) -> if (v !is JsonPrimitive && JsonPath.names(k)) walk(v, at + JsonPath.Name(k), above + e) }
                is JsonArray -> {
                    val rows = e.filterIsInstance<JsonObject>()
                    var whole = false
                    if (rows.isEmpty() && e.size >= 3 && at.isNotEmpty()) bare(e, at)?.let { c -> JsonPath.of(at, true)?.let { out += Seen(it, e.size, null, null, emptyList(), emptyList(), labels(above), c) } }
                    if (rows.size >= 3 && rows.size * 10 >= e.size * 7) JsonPath.of(at, true)?.let { path ->
                        looked++
                        val s = seen(path, rows, above, said)
                        if (s != null) { out += s; whole = s.songs != null || (s.playlists?.quality ?: 0.0) > 0.6 }
                    }
                    if (!whole) e.take(if (rows.size >= 3) 12 else 30).forEachIndexed { i, v -> if (v !is JsonPrimitive) walk(v, at + JsonPath.At(i), above) }
                }
                else -> {}
            }
        }
        walk(root, emptyList(), emptyList())
        val good = out.sortedByDescending { maxOf(it.songs?.quality ?: 0.0, it.playlists?.quality ?: 0.0, if (it.stubs) 0.5 else 0.0) }
        return good.take(LISTS)
    }

    private fun seen(path: JsonPath, rows: List<JsonObject>, above: List<JsonObject>, said: Boolean): Seen? {
        val names = path.steps.filterIsInstance<JsonPath.Name>().map { it.name }
        val thing = names.asReversed().firstNotNullOfOrNull { n -> Meaning.things(n).takeIf { it.isNotEmpty() }?.let { t -> if (Thing.SONG in t) Thing.SONG else if (Thing.PLAYLIST in t) Thing.PLAYLIST else t.first() } }
        // "albums", "artists": a list of those. "playlist" may be the one playlist the songs are in.
        val called = names.lastOrNull { it.lowercase() !in wrappers }?.takeIf { it.endsWith("s", true) }?.let { Meaning.things(it).singleOrNull() }
        val f = RowFields(rows, thing, called)
        if (f.columns.isEmpty()) return null
        val songs = f.asSongs()
        if (f.codeless) codeless++
        val playlists = f.asPlaylists(said || names.any { Meaning.playlists(it) })
        val coded = if (songs == null && playlists == null) codes(f, thing, rows) else null
        if (songs == null && playlists == null && coded == null) return null
        return Seen(path, rows.size, songs, playlists, rows(rows, songs), rows(rows, playlists, everything = f.columns), labels(above), coded)
    }

    /** The single values right above a list, by name. */
    private fun labels(above: List<JsonObject>) = above.takeLast(3).flatMap { o -> o.entries.filter { (_, v) -> v is JsonPrimitive && v.content.length in 1..120 }.take(40).map { (k, v) -> k to (v as JsonPrimitive).content } }

    /** The codes of a list of songs whose rows have (nearly) nothing else: `{"track_id": 7, "timestamp": …}`, or a few whole songs and the rest by code. */
    private fun codes(f: RowFields, thing: Thing?, rows: List<JsonObject>): Coded? {
        if (thing != Thing.SONG && f.calledBy != Thing.SONG && f.columns.none { it.meaning.of == Thing.SONG }) return null
        val code = f.columns.filter { !it.many && !it.isFlag && it.names <= 3 && it.filled > 0.9 && it.distinct > 0.9 && it.meaning.attribute == Meaning.Attribute.ID && (it.meaning.of == null || it.meaning.of == Thing.SONG) }.minByOrNull { it.names } ?: return null
        // A title in most of the rows would have made them songs.
        val titles = f.columns.filter { !it.many && it.isText && it.meaning.attribute == Meaning.Attribute.TITLE && (it.meaning.of == null || it.meaning.of == Thing.SONG) }
        if (titles.any { it.filled > 0.5 }) return null
        val told = titles.maxByOrNull { it.filled }?.path
        val whole = if (told == null) null else rows.filter { (told.one(it) as? JsonPrimitive)?.content?.isNotBlank() == true }.takeIf { it.isNotEmpty() }?.let { RowFields(it, Thing.SONG).asSongs() }?.takeIf { it.fields[RowField.ID]?.path == code.path }
        return coded(rows, code.path, whole)
    }

    private fun coded(rows: List<JsonObject>, id: JsonPath, whole: Picked?): Coded {
        val songs = if (whole == null) emptyList() else rows(rows, whole)
        return Coded(id, whole, rows.take(ROWS).mapIndexedNotNull { i, r -> (id.one(r) as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }?.let { code -> songs.getOrNull(i) ?: Row(code, "", "", null, null, emptyMap()) } })
    }

    /** `"trackIds": ["a1", "b2", …]`: a list of codes and nothing else, where its name says so. */
    private fun bare(list: JsonArray, at: List<JsonPath.Step>): Coded? {
        val name = (at.last() as? JsonPath.Name)?.name ?: return null
        return if (Meaning.songs(name) || Meaning.words(name).any { it == "id" || it == "uri" || it == "key" }) bare(list)?.takeIf { c -> c.rows.size >= 3 && c.rows.map { it.id }.toSet().size > c.rows.size * 0.9 } else null
    }
    private fun bare(list: JsonArray): Coded? {
        val codes = list.take(ROWS).map { v -> (v as? JsonPrimitive)?.content?.takeIf { it.length in 1..100 && ' ' !in it && it != "true" && it != "false" && it != "null" } ?: return null }
        return Coded(JsonPath.ROW, null, codes.map { Row(it, "", "", null, null, emptyMap()) })
    }

    private fun rows(rows: List<JsonObject>, p: Picked?, everything: Collection<Column> = emptyList()): List<Row> {
        if (p == null) return emptyList()
        val paths = p.fields.mapValues { it.value.path }
        val more = everything.filter { !it.many && !it.isFlag }.map { it.path }.take(80)
        fun text(r: JsonObject, f: RowField) = paths[f]?.all(r)?.filterIsInstance<JsonPrimitive>()?.joinToString(", ") { it.content.trim() }.orEmpty()
        return rows.take(ROWS).map { r ->
            val length = text(r, RowField.DURATION_MS).toDoubleOrNull()?.toLong() ?: text(r, RowField.DURATION_SEC).toDoubleOrNull()?.let { (it * 1000).toLong() } ?: clockMs(text(r, RowField.DURATION_TEXT))
            Row(text(r, RowField.ID), text(r, RowField.TITLE).ifEmpty { text(r, RowField.NAME) }, text(r, RowField.ARTISTS), length, text(r, RowField.COUNT).toDoubleOrNull()?.toInt(),
                more.mapNotNull { path -> (path.one(r) as? JsonPrimitive)?.content?.takeIf { it.length in 1..200 }?.let { path to it } }.toMap())
        }
    }

    private fun clockMs(t: String): Long? {
        if (t.startsWith("PT")) return runCatching { java.time.Duration.parse(t).toMillis() }.getOrNull()
        val p = t.split(':').map { it.toLongOrNull() ?: return null }
        return if (p.size in 2..3) p.fold(0L) { a, b -> a * 60 + b } * 1000 else null
    }

    // ---- the choice

    /** Pages of one list, in the order they were asked for. */
    private class Group(val first: Call, val path: JsonPath, val pages: MutableList<Pair<Call, Seen>>) {
        val seen get() = pages[0].second
    }

    private class Candidate(val group: Group, val picked: Picked, val rows: List<Row>, val score: Double, val doubts: MutableSet<Doubt>, val paged: Paged, val total: Int?, val put: Map<String, String>, val local: Map<String, String>, val behind: Behind? = null) {
        val titles = rows.map { it.title.lowercase() }.toSet()
    }

    private fun groups(step: GuideStep, codes: Collection<String>, wanted: (Seen) -> Boolean): List<Group> {
        val out = ArrayList<Group>()
        for (c in calls) {
            if (c.step != step) continue
            for (s in c.lists) {
                if (!wanted(s)) continue
                val same = out.lastOrNull { g -> g.path == s.path && g.first.where == c.where && g.first.name == c.name && g.first.asked.sameKind(c.asked) && carried(g.first.asked, codes) == carried(c.asked, codes) }
                if (same != null) same.pages += c to s else if (s.size >= 3) out += Group(c, s.path, arrayListOf(c to s))
            }
        }
        return out
    }

    /** The songs behind the codes of a list: beside them in the same answer ([many] is null), or from other calls that ask for several at once. */
    private class Behind(val call: Call, val list: Seen, val many: Asked.Many?, val batch: Int, val coded: Coded, val calls: Set<Call>)

    /** Where the songs of the codes [ids] (those of [g]) are told whole. */
    private fun behind(g: Group, ids: Set<String>, lacking: Set<String>): Pair<Behind, Map<String, Row>>? {
        val coded = g.seen.coded ?: return null
        fun songs(l: List<Seen>) = l.flatMap { it.songRows }.filter { it.id in ids && it.title.isNotEmpty() }.associateBy { it.id }
        fun ours(s: Seen) = s.songs != null && s.songRows.size >= 1 && s.songRows.count { it.id in ids } * 10 >= s.songRows.size * 8
        g.first.lists.filter { it.path != g.path && ours(it) }.maxByOrNull { s -> s.songRows.count { it.id in lacking } }?.let { s ->
            val all = songs(g.pages.mapNotNull { (c, _) -> c.lists.firstOrNull { it.path == s.path } })
            if (all.keys.count { it in lacking } >= 3) return Behind(g.first, s, null, 0, coded, g.pages.map { it.first }.toSet()) to all
        }
        val asking = calls.filter { it.step == GuideStep.PLAYLIST && it.where == FoundIn.ANSWER && it.asked.body != Asked.Body.UNREADABLE }.mapNotNull { c -> val s = c.lists.filter(::ours).maxByOrNull { it.songs!!.quality } ?: return@mapNotNull null; c.asked.asking(ids)?.let { Triple(c, s, it) } }
        // Those of one kind: the same place in the answer, the same way to ask.
        val kind = asking.groupBy { (c, s, m) -> listOf(c.asked.host, c.asked.method, s.path, m.join, m.put.keys) }.values.maxByOrNull { k -> k.sumOf { it.second.songRows.size } } ?: return null
        val all = songs(kind.map { it.second })
        if (all.keys.count { it in lacking } < minOf(3, lacking.size)) return null
        val (c, s, m) = kind.maxByOrNull { it.third.count }!!
        return Behind(c, s, m, minOf(m.count, Details.MAX_BATCH), coded, kind.map { it.first }.toSet()) to all
    }

    private fun carried(a: Asked, codes: Collection<String>): Set<String> = codes.filterTo(HashSet()) { a.carrying(it).isNotEmpty() }

    /** The user's own playlists, from the page of the first step. Asked again after the second, the playlist opened there confirms the list it was in. */
    fun playlists(): Finding {
        val found = candidatesForPlaylists()
        return decide(found, GuideStep.PLAYLISTS)
    }

    private fun candidatesForPlaylists(): List<Candidate> {
        val opened = calls.filter { it.step == GuideStep.PLAYLIST }
        return groups(GuideStep.PLAYLISTS, emptyList()) { it.playlists != null }.mapNotNull { g ->
            val picked = g.seen.playlists ?: return@mapNotNull null
            val doubts = HashSet<Doubt>()
            val rows = merged(g) { it.playlistRows }
            val paged = Pages.of(g.pages.map { (c, s) -> page(c, s, s.playlistRows) }, null)
            val total = total(paged.paging.total, g)
            val said = said(g, emptyList())
            val local = personal(paged.base, g, rows)
            var by = 0.5
            val named = said.any { Meaning.theirs(it) } || local.isNotEmpty()
            // The page's own address speaks for every list on it.
            val theirs = named || g.first.page?.let { Meaning.theirs(it.substringAfter("://").substringAfter('/')) } == true
            if (named) by += 0.22 else if (theirs) by += 0.08
            if (said.any { Meaning.playlists(it) } || Meaning.playlists(g.path.toString())) by += 0.12
            if (g.pages.size > 1) by += 0.04
            // One of them was opened afterwards: the list the user chose from.
            val chosen = opened.isNotEmpty() && rows.any { r -> r.id.length >= 3 && opened.any { o -> o.asked.carrying(r.id).isNotEmpty() || o.page?.contains(r.id) == true } }
            if (chosen) by += 0.12
            if (!named && !chosen) doubts += Doubt.NOT_TIED
            if (said.any { Meaning.notTheirs(it) }) { by *= 0.45; doubts += Doubt.NOT_THEIRS } else if (said.any { Meaning.front(it) }) { by *= 0.8; if (!chosen) doubts += Doubt.NOT_TIED }
            if (RowField.NAME in picked.doubts) doubts += Doubt.FIELDS
            if (total != null && isShort(rows.size, total)) doubts += Doubt.COUNT
            pageDoubts(g, paged, total, rows.size, doubts)
            Candidate(g, picked, rows, picked.quality * minOf(1.0, by), doubts, paged, total, local.entries.associate { it.key to "" }, local)
        }
    }

    /** The songs of the playlist the user opened in the second step. */
    fun tracks(): Finding {
        val lists = candidatesForPlaylists().sortedByDescending { it.score }.take(3)
        val mine = calls.filter { it.step == GuideStep.PLAYLIST }
        // Which of the known playlists was opened: the one whose code the browser's address has, else the one the requests carry.
        val known = lists.flatMap { c -> c.rows.map { r -> c to r } }.filter { it.second.id.length >= 2 }
        val inAddress = known.filter { (_, r) -> mine.any { it.page != null && hasCode(it.page, r.id) } }
        val open = inAddress.ifEmpty { known.filter { (_, r) -> r.id.length >= 3 && mine.any { it.asked.carrying(r.id).isNotEmpty() } } }.distinctBy { it.second.id }
        // Nothing known (the first step was skipped): the pieces of the address itself.
        val pieces = if (open.isNotEmpty()) emptyList() else mine.mapNotNull { it.page }.distinct().flatMap { pieces(it) }.distinct()
        val codes = open.map { it.second.id } + pieces
        fun candidate(g: Group, picked: Picked, rows: List<Row>, behind: Behind?): Candidate {
            val doubts = HashSet<Doubt>()
            fun its(s: Seen) = if (behind == null) s.songRows else s.coded?.rows.orEmpty()
            val playlist = open.firstOrNull { (_, r) -> g.first.asked.carrying(r.id).isNotEmpty() || g.seen.labels.any { it.second == r.id } }
            val wanted = playlist?.second?.count
            val paged = Pages.of(g.pages.map { (c, s) -> page(c, s, its(s)) }, wanted)
            val total = total(paged.paging.total, g) ?: Pages.total(g.pages.map { (c, s) -> page(c, s, its(s)) }, wanted)?.let { total(it, g) }
            // Every value of the request that the chosen playlist's row has as well points to that field.
            val put = HashMap<String, String>()
            var tied = false
            if (playlist != null) { val p = paged.base.carrying(playlist.second.id); if (p.isNotEmpty()) { tied = true; p.forEach { put[it.key] = it.value.replace(playlist.second.id, "{playlist.id}") } } }
            // One piece of the address is the playlist's code, the longest the call carries; the others are what they are.
            else pieces.firstOrNull { paged.base.carrying(it).isNotEmpty() }?.let { x -> tied = true; paged.base.carrying(x).forEach { put[it.key] = it.value.replace(x, "{playlist.id}") } }
            val holder = g.seen.labels.any { (_, v) -> codes.any { it == v } || playlist != null && v == playlist.second.title }
            val said = said(g, codes + listOfNotNull(playlist?.second?.title) + if (holder) g.seen.labels.map { it.second } else emptyList())
            var by = 0.5
            if (tied) by += 0.26 else if (holder) by += 0.18
            if (tied && holder) by += 0.04
            val count = listOfNotNull(wanted, total).any { !isShort(rows.size, it) && rows.size <= it + it / 20 + 2 }
            if (count) by += 0.12
            if (g.pages.size > 1) by += 0.06
            if (g.path.steps.filterIsInstance<JsonPath.Name>().any { Meaning.songs(it.name) }) by += 0.02
            if (said.any { Meaning.notTheirs(it) }) { by *= 0.45; doubts += Doubt.NOT_THEIRS } else if (said.any { Meaning.front(it) }) by *= 0.8
            // The films of the songs, beside the songs.
            if (Meaning.words((g.path.steps.lastOrNull { it is JsonPath.Name } as? JsonPath.Name)?.name.orEmpty()).any { it == "video" }) by *= 0.8
            if (!tied && !holder) doubts += Doubt.NOT_TIED
            if (wanted != null && (isShort(rows.size, wanted) && (total == null || isShort(rows.size, total))) || total != null && isShort(rows.size, total)) doubts += Doubt.COUNT
            if (RowField.TITLE in picked.doubts || RowField.ARTISTS in picked.doubts) doubts += Doubt.FIELDS
            if (RowField.ARTISTS !in picked.fields) doubts += Doubt.THIN
            pageDoubts(g, paged, total, rows.size, doubts)
            return Candidate(g, picked, rows, picked.quality * minOf(1.0, by), doubts, paged, total, put, personal(paged.base, g, rows, codes), behind)
        }
        val plain = groups(GuideStep.PLAYLIST, codes) { it.songs != null }.map { g -> candidate(g, g.seen.songs!!, merged(g) { it.songRows }, null) }
        // Codes first: the playlist's own list, its order, with each song's title from where it is told.
        val joined = if (!details) emptyList() else groups(GuideStep.PLAYLIST, codes) { it.stubs }.mapNotNull { g ->
            val rows = merged(g) { it.coded?.rows.orEmpty() }
            val (behind, songs) = behind(g, rows.mapTo(HashSet()) { it.id }, rows.filter { it.title.isEmpty() }.mapTo(HashSet()) { it.id }) ?: return@mapNotNull null
            // The list beside says it all, in the same order: that one is enough.
            if (behind.many == null && behind.list.songRows.map { it.id } == g.seen.coded!!.rows.map { it.id }) return@mapNotNull null
            val whole = rows.mapNotNull { r -> if (r.title.isNotEmpty()) r else songs[r.id] }
            candidate(g, behind.list.songs!!, whole, behind).also { c -> if (whole.size * 10 < rows.size * 8) c.doubts += Doubt.COUNT }
        }
        // What told the songs is no list of its own.
        val used = joined.flatMap { it.behind!!.calls.map { c -> c to it.behind.list.path } }.toSet()
        val found = plain.filter { c -> c.group.pages.none { (p, _) -> p to c.group.path in used } } + joined
        codesFirst(found, codes)?.let { return it }
        return decide(found, GuideStep.PLAYLIST)
    }

    /**
     * The opened playlist's own answer names its songs by code only, and the list with their titles comes from a call that asks for those
     * codes: a part of the playlist, never offered as the whole.
     */
    private fun codesFirst(found: List<Candidate>, codes: Collection<String>): Finding? {
        val best = found.maxByOrNull { it.score }
        if (best?.behind != null) return null
        // Codes in the playlist's order and, beside them, the details in another: read alone, the second list would be the playlist shuffled.
        best?.group?.let { g ->
            val ids = best.rows.map { it.id }
            val beside = g.first.lists.firstOrNull { s -> s.path != g.path && s.codes.size >= 3 && s.codes.size >= ids.size * 0.8 && s.codes.count { it in ids } >= ids.size * 0.8 }
            if (beside != null && beside.codes.filter { it in ids } != ids.filter { it in beside.codes }) return Finding.None(NotFound.CODES_ONLY, made(best, GuideStep.PLAYLIST, best.doubts))
        }
        if (best != null && Doubt.NOT_TIED !in best.doubts) return null
        val stubs = calls.filter { c -> c.step == GuideStep.PLAYLIST && codes.any { c.asked.carrying(it).isNotEmpty() } }.flatMap { c -> c.lists.filter { it.stubs } }
        val named = stubs.flatMap { it.codes }.toSet()
        if (named.size < 3) return null
        val whole = found.filter { c -> c.rows.count { it.id in named } >= c.rows.size * 0.8 }.maxByOrNull { it.rows.size }
        if (best != null && whole == null) return null
        return Finding.None(NotFound.CODES_ONLY, whole?.let { made(it, GuideStep.PLAYLIST, it.doubts) })
    }

    private fun page(c: Call, s: Seen, rows: List<Row>) = PageSeen(c.asked, s.size, s.path, c.singles, rows.lastOrNull()?.let { r -> r.values + lastOf(s, r) }.orEmpty(), rows.firstOrNull()?.let { it.id + it.title })

    private fun lastOf(s: Seen, r: Row): Map<JsonPath, String> = (s.songs ?: s.playlists)?.fields?.get(RowField.ID)?.let { mapOf(it.path to r.id) }.orEmpty()

    private fun pageDoubts(g: Group, p: Paged, total: Int?, rows: Int, doubts: MutableSet<Doubt>) {
        // More to come by the site's own count, and how it comes was not seen: a guess is asked about.
        if (!p.seen && (total == null && rows >= 20 && rows % 10 == 0 || total != null && total > rows)) doubts += Doubt.MAYBE_MORE
        if (p.varying.any { k -> val v = g.pages.map { it.first.asked.parts[k]?.value.orEmpty() }.drop(1); v.toSet().size > 1 && !isClock(v) }) doubts += Doubt.REQUEST_CHANGES
    }

    private fun isClock(v: List<String>) = v.all { x -> x.length in 10..16 && (x.toLongOrNull() ?: 0) > 1_600_000_000L }

    private fun isShort(rows: Int, of: Int) = rows < of - maxOf(2, of / 50)

    private fun total(path: JsonPath?, g: Group): Int? = path?.let { p -> g.pages[0].first.singles.all[p]?.content?.toDoubleOrNull()?.toInt() }

    private fun merged(g: Group, rows: (Seen) -> List<Row>): List<Row> {
        val out = ArrayList<Row>()
        val firsts = LinkedHashSet<String>()
        var longest = 0
        for ((_, s) in g.pages) {
            val r = rows(s)
            if (r.isEmpty()) continue
            val first = r.first().id + "|" + r.first().title
            // The same list begun again with longer pages: what came before was its beginning.
            if (firsts.isNotEmpty() && first == firsts.first() && r.size > longest) { firsts.clear(); out.clear() }
            if (firsts.isEmpty()) longest = r.size
            if (firsts.add(first)) out += r
        }
        return out
    }

    /** What the site calls this list: the words of the request, of the way to the list, of the titles right above it. [but]: the playlist's own code and name, which say nothing. */
    private fun said(g: Group, but: List<String>): List<String> {
        val own = but.filter { it.length >= 3 }
        val asked = g.first.asked.words.filter { w -> own.none { w == it || w.contains(it) } }
        val way = g.path.steps.filterIsInstance<JsonPath.Name>().map { it.name }
        val above = g.seen.labels.filter { (k, v) -> v !in but && Meaning.of(listOf(k)).attribute.let { it == Meaning.Attribute.TITLE || it == Meaning.Attribute.KIND || it == Meaning.Attribute.SLUG || it == Meaning.Attribute.LESSER_TITLE } || k.lowercase() in setOf("group", "section", "module", "reason") }.map { it.second }
        return asked + way + above
    }

    private val plain = setOf("me", "my", "self", "current", "mine", "all", "true", "false", "null", "default", "playlist", "playlists", "library", "collection", "music", "list", "lists", "web", "api")

    /** Values of a request that are this user's own number or name: what follows "users/", what the rows say their owner is. Never a key ([Keys]). */
    private fun personal(a: Asked, g: Group, rows: List<Row>, codes: List<String> = emptyList()): Map<String, String> {
        val owners = rows.flatMap { r -> r.values.filter { (p, _) -> Meaning.of(p).let { it.of == Thing.PERSON || it.of == Thing.ARTIST } } .values }.groupingBy { it }.eachCount().filter { it.value * 2 >= rows.size && it.key.length >= 3 }.keys
        return a.parts.values.filter { p ->
            p.value.length in 2..4_000 && !Keys.isNamed(p.name) && p.value.lowercase() !in plain && codes.none { p.value.contains(it) } && !(p.value.length <= 5 && p.value.all { it.isDigit() } && p.name.lowercase() !in people) && p.value != "true" &&
                (p.value in owners && p.value.length >= 4 || p.name.lowercase() in people && !p.key.startsWith("P/0"))
        }.take(9).associate { it.key to it.value }
    }

    private fun hasCode(address: String, code: String): Boolean {
        val i = address.indexOf(code)
        return i >= 0 && address.getOrNull(i - 1)?.isLetterOrDigit() != true && address.getOrNull(i + code.length)?.isLetterOrDigit() != true
    }

    /** The parts of an address that may be a playlist's code: not the words every address has. */
    private fun pieces(address: String): List<String> {
        val rest = address.substringAfter("://").substringAfter('/', "").substringBefore('#')
        val path = rest.substringBefore('?').split('/').map { Asked.dec(it) }
        val query = rest.substringAfter('?', "").split('&').map { Asked.dec(it.substringAfter('=', "")) }
        // `Xk4pQ2-road-trip`: a code with the name stuck to it. The whole one first.
        // `/playlist/98`: short, and its place says what it is.
        val short = path.zipWithNext().filter { (a, b) -> Meaning.playlists(a) && b.length in 1..3 && b.all { it.isDigit() } }.map { it.second }
        val stuck = path.flatMap { p -> if ('-' in p) p.split('-').filter { it.length >= 6 && it.any { c -> c.isDigit() } } else emptyList() }
        return (path + query + stuck).filter { it.length >= 4 && it.lowercase() !in plain && (it.any { c -> c.isDigit() } || '-' in it || it.length >= 12) && !region.matches(it) }.sortedByDescending { it.length } + short
    }

    private fun decide(all: List<Candidate>, step: GuideStep): Finding {
        val sorted = all.sortedByDescending { it.score }
        // The same songs in two answers are one list: the one a recipe can read, then the longer.
        val lists = ArrayList<Candidate>()
        for (c in sorted) {
            val i = lists.indexOfFirst { same(it, c) }
            if (i < 0) lists += c else if (better(c, lists[i])) lists[i] = c
        }
        val ready = lists.filter { problem(it) == null }
        val best = lists.maxByOrNull { it.score }
        if (best == null || best.score < LEAST) {
            // Plainly a list, only nobody's in particular: shown and asked, never called nothing.
            val shown = best?.takeIf { it.picked.quality >= PLAIN } ?: return Finding.None(nothing(step), null)
            val list = made(shown, step, shown.doubts + Doubt.NOT_TIED)
            return if (list.problem != null) Finding.None(list.problem, list) else Finding.Ask(listOf(list))
        }
        // The right list is there and cannot be repeated: said, rather than offering the next best thing.
        if (best !in ready) {
            val made = made(best, step, emptySet())
            val next = ready.maxByOrNull { it.score }
            // Part of the list in the page, and the rest behind a signed call.
            val why = if (made.problem == NotFound.IN_PAGE && locked > 0) NotFound.SIGNED else made.problem ?: NotFound.NO_LIST
            if (next == null || next.score < best.score * 0.85) return Finding.None(why, made)
        }
        val order = ready.sortedByDescending { it.score }
        val first = order[0]
        val second = order.getOrNull(1)?.takeIf { it.score >= LEAST }
        val close = second != null && second.score > first.score * (1 - CLOSE)
        val doubts = first.doubts + if (close) setOf(Doubt.TWO_LISTS) else emptySet()
        if (doubts.isEmpty() && first.score >= SURE) return Finding.Sure(made(first, step, doubts))
        return Finding.Ask(listOfNotNull(made(first, step, doubts), second?.takeIf { close || Doubt.NOT_THEIRS in doubts || Doubt.NOT_TIED in doubts || it.score > first.score * 0.6 }?.let { made(it, step, it.doubts) }))
    }

    private fun same(a: Candidate, b: Candidate): Boolean {
        val small = minOf(a.titles.size, b.titles.size)
        return small > 0 && a.titles.count { it in b.titles } >= small * 0.7
    }

    private fun better(a: Candidate, b: Candidate): Boolean {
        fun runs(c: Candidate) = if (problem(c) == null) 1 else 0
        // The same songs both ways: the plain address before the question with a body.
        fun plain(c: Candidate) = c.paged.base.method == "GET"
        if (runs(a) == runs(b) && plain(a) != plain(b) && maxOf(a.rows.size, b.rows.size) <= minOf(a.rows.size, b.rows.size) * 1.1) return plain(a)
        return runs(a) > runs(b) || runs(a) == runs(b) && a.rows.size > b.rows.size * 1.1 && a.score > b.score * 0.8
    }

    /** Why this list, though it is there, is not one a recipe can ask for again. */
    private fun problem(c: Candidate): NotFound? {
        c.paged.problem?.let { return it }
        if (c.group.first.where != FoundIn.ANSWER) return NotFound.IN_PAGE
        val from = listOfNotNull(c.paged.base, c.behind?.call?.asked?.takeIf { c.behind.many != null })
        val site = c.group.first.page?.toHttpUrlOrNull()?.host?.let(DiyNames::site)
        if (site != null && from.any { DiyNames.site(it.host) != site }) return NotFound.OTHER_SITE
        val own = c.local.keys + c.put.filterValues { it.isNotEmpty() }.keys + c.paged.put.keys
        val behind = c.behind?.takeIf { it.many != null }
        val lent = if (behind == null) emptySet() else behind.many!!.put.keys + behind.many.drop + personal(behind.call.asked, c.group, c.rows).keys
        fun kept(a: Asked, but: Set<String>) = a.parts.values.any { p -> p.key !in but && but.none { p.key.startsWith("$it/") } && Keys.isKey(p.name, p.value) }
        if (kept(c.paged.base, own) || behind != null && kept(behind.call.asked, lent)) return NotFound.KEY
        return null
    }

    private fun nothing(step: GuideStep): NotFound {
        val here = calls.filter { it.step == step }
        return when {
            added == 0 -> NotFound.NOTHING_SEEN
            step == GuideStep.PLAYLIST && codeless > 0 -> NotFound.NO_CODES
            here.any { c -> c.tied && c.lists.any { it.stubs } } -> NotFound.CODES_ONLY
            packed > 0 -> NotFound.PACKED
            tooBig > 0 -> NotFound.TOO_BIG
            locked > 0 -> NotFound.SIGNED
            writes > 0 -> NotFound.WRITES
            else -> NotFound.NO_LIST
        }
    }

    private fun made(c: Candidate, step: GuideStep, doubts: Set<Doubt>): FoundList {
        val a = c.paged.base
        val local = LinkedHashMap<String, String>()
        val put = HashMap<String, String>()
        for ((key, value) in c.local) { if (key in c.paged.put || c.put[key]?.isNotEmpty() == true) continue; val name = local.entries.firstOrNull { it.value == value }?.key ?: "me.${local.size + 1}".also { local[it] = value }; put[key] = "{$name}" }
        put += c.put.filterValues { it.isNotEmpty() }
        put += c.paged.put
        val problem = problem(c)
        val fields = if (c.behind == null) c.picked.fields.mapValues { it.value.path } else mapOf(RowField.ID to c.behind.coded.id) + c.behind.coded.whole?.fields?.mapValues { it.value.path }.orEmpty()
        val map = ListMap(c.group.path, fields, c.paged.paging)
        val details = c.behind?.let { b ->
            val said = c.picked.fields.filterKeys { it in TOLD }.mapValues { it.value.path }
            if (b.many == null) return@let Details(b.list.path, said)
            // Its own values of the user's, and the playlist's code where it says that too.
            val more = HashMap<String, String>()
            for ((key, value) in personal(b.call.asked, c.group, c.rows)) if (key !in b.many.put && key !in b.many.drop) more[key] = "{" + (local.entries.firstOrNull { it.value == value }?.key ?: "me.${local.size + 1}".also { local[it] = value }) + "}"
            val opened = c.put.entries.firstOrNull { "{playlist.id}" in it.value }?.let { (k, v) -> a.parts[k]?.value?.removePrefix(v.substringBefore("{playlist.id}"))?.removeSuffix(v.substringAfter("{playlist.id}")) }
            if (opened != null && opened.length >= 4) b.call.asked.carrying(opened).forEach { if (it.key !in b.many.put) more[it.key] = it.value.replace(opened, "{playlist.id}") }
            Details(b.list.path, said, b.call.asked.template(more + b.many.put, b.many.drop), b.batch, b.many.join)
        }
        return FoundList(
            call = if (problem == null) ReadCall(a.template(put), map, details) else null,
            confidence = Math.round(c.score * 100) / 100.0, rows = c.rows.take(5).map { shown(it) }, rowsRead = c.rows.size, total = c.total, doubts = doubts, problem = problem, where = c.group.first.where,
            local = local, headers = a.call.headerNames.map { it.lowercase() }.filter { h -> h !in browsers && !h.startsWith("sec-") && !h.startsWith(":") }.sorted(), host = a.host,
            fields = fields, list = c.group.path, titles = c.titles, all = c.rows.map { shown(it) },
        )
    }

    /** As [RecipeRunner] gives a text: without the signs nobody sees, which a screen or a terminal may take for its own. */
    private fun shown(r: Row): FoundRow {
        fun text(t: String) = PluginManifests.clean(t) { it == 0x200C || it == 0x200D }.trim().take(500)
        return FoundRow(text(r.title), text(r.artists), r.lengthMs, r.count, text(r.id))
    }

    private companion object {
        const val KEPT = 160
        const val LISTS = 10
        const val ARRAYS = 400
        const val ROWS = 1_000
        const val LEAST = 0.3
        const val PLAIN = 0.7
        const val SURE = 0.6
        const val CLOSE = 0.15
        /** What the songs behind the codes can give. */
        val TOLD = setOf(RowField.ID, RowField.TITLE, RowField.ARTISTS, RowField.ALBUM, RowField.ISRC, RowField.DURATION_MS, RowField.DURATION_SEC, RowField.DURATION_TEXT)
        /** `US-en`, `en_GB`: where the page is, not what it shows. */
        val region = Regex("[A-Za-z]{2}[-_][A-Za-z]{2}")
        val wrappers = setOf("data", "items", "edges", "nodes", "results", "result", "collection", "contents", "content", "list", "rows", "entries", "entities", "response", "payload", "body")
        val people = setOf("user", "users", "userid", "user_id", "uid", "username", "user_name", "member", "memberid", "members", "account", "accountid", "account_id", "accounts", "customerid", "customer_id", "profile", "profileid", "owner", "ownerid", "owner_id", "login", "listener")
        val browsers = setOf("accept", "accept-encoding", "accept-language", "cache-control", "connection", "content-length", "content-type", "cookie", "dnt", "host", "origin", "pragma", "priority", "referer", "te", "upgrade-insecure-requests", "user-agent", "if-none-match", "if-modified-since", "range", "x-requested-with", "traceparent", "tracestate", "baggage", "sentry-trace")
    }
}
