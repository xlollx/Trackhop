package com.xlollx.songport.diy.find

import com.xlollx.songport.diy.*
import com.xlollx.songport.net.*
import com.xlollx.songport.platform.KeyValues
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.InetAddress

/**
 * How often the search finds the right lists by itself. A case is what one service's pages asked and were answered while a user opened
 * their playlists and then one of them, with invented values; its truth is what our hand-written connector reads from the same answers
 * (public pages: what the page shows). A list is right when the recipe made for it, carried out by the engine over the recorded
 * answers, gives those songs: same order, codes, titles, first artists, lengths.
 *
 * The cases in `held.txt` were kept aside while the rules were written: their names were drawn before the first run, and nothing was changed after they were looked at.
 */
class BenchCase(val name: String, val text: JsonElement) {
    val kind = text["kind"].str.orEmpty()
    /** Not one a recipe can carry out, whatever is found: why, as the search should say it. */
    val expected = text["expected"].str?.let { NotFound.valueOf(it) }
    /** A page with no playlist on it: whatever is accepted without asking is wrong. */
    val negative = text["negative"].bool == true
    val playlists = text["playlists"].arr.map { FoundRow(it["name"].str.orEmpty(), count = it["count"].int, id = it["id"].str.orEmpty()) }
    val tracks = text["tracks"].arr.map { FoundRow(it["title"].str.orEmpty(), it["artists"].arr.joinToString(", ") { a -> a.str.orEmpty() }, it["sec"].long?.let { s -> s * 1000 }, id = it["id"].str.orEmpty()) }
    val calls = text["calls"].arr.map { c ->
        GuideStep.valueOf(c["step"].str!!) to Captured(c["method"].str!!, c["url"].str!!, c["headers"].arr.mapNotNull { it.str }.toSet(), c["body"].str, c["status"].int ?: 200, c["type"].str.orEmpty(), c["answer"].str, c["page"].str?.let { inSite(it, c["url"].str!!) })
    }

    /** The cases written from a service's public API have a made-up player as their page: here it is that service's own, since a recipe is about one site. */
    private fun inSite(page: String, asked: String) = page.replace("https://player.example/", "https://player.${DiyNames.site(asked.toHttpUrlOrNull()!!.host)}/")
}

enum class Outcome(val said: String) { FIRST("first"), SECOND("second"), WRONG_ACCEPTED("WRONG, ACCEPTED"), WRONG_ASKED("asked, neither right"), KNOWN("not found, says why"), MISSED("not found") }

class Judged(val outcome: Outcome, val sure: Boolean, val note: String)

class FinderBench(private val case: BenchCase, details: Boolean = true) {
    private val finder = ListFinder().apply { this.details = details; case.calls.forEach { (s, c) -> add(s, c) } }
    val playlists: Finding? = if (case.playlists.isEmpty()) null else finder.playlists()
    val tracks: Finding = finder.tracks()

    /** The same case without the answers that hold the right list: what the search accepts without asking then is wrong, whatever it is. */
    fun withoutTheRightOne(): List<String> {
        val out = ArrayList<String>()
        for (songs in listOf(true, false)) {
            val truth = (if (songs) case.tracks else case.playlists).map { it.title }.filter { it.length > 2 }.distinct()
            if (truth.isEmpty()) continue
            val left = case.calls.filterNot { (s, c) -> s == (if (songs) GuideStep.PLAYLIST else GuideStep.PLAYLISTS) && c.answer.orEmpty().let { a -> truth.count { it in a } * 10 >= truth.size * 3 } }
            val f = ListFinder().apply { left.forEach { (s, c) -> add(s, c) } }
            val r = if (songs) f.tracks() else f.playlists()
            if (r is Finding.Sure) out += "${case.name}: ${if (songs) "songs" else "playlists"} ${r.list.list} ${r.list.confidence}"
        }
        return out
    }

    /** The first step skipped: the opened playlist's code is in the page's address alone. What is wrong with what is accepted then, or null. */
    fun withoutTheFirstStep(): String? {
        if (case.playlists.isEmpty()) return null
        val f = ListFinder().apply { case.calls.filter { it.first == GuideStep.PLAYLIST }.forEach { (s, c) -> add(s, c) } }
        val r = f.tracks()
        return if (r is Finding.Sure) looks(r.list, case.tracks, true)?.let { "${case.name}: $it" } else null
    }

    /** With only the first page of the songs, as if the user had not scrolled: a list accepted then must know how to go on, or be whole. */
    fun withOnePage(): String? {
        val seen = HashSet<Any>()
        val left = case.calls.filter { (s, c) -> s != GuideStep.PLAYLIST || c.answer.orEmpty().let { a -> case.tracks.count { it.title in a } * 10 < case.tracks.size } || seen.add("page") }
        if (left.size == case.calls.size) return null
        val f = ListFinder().apply { left.forEach { (s, c) -> add(s, c) } }
        val r = f.tracks()
        return if (r is Finding.Sure && r.list.rowsRead < case.tracks.size) "${case.name}: ${r.list.rowsRead} of ${case.tracks.size} accepted, ${r.list.call?.map?.paging}" else null
    }

    fun judgePlaylists(): Judged? = playlists?.let { judge(it, case.playlists, songs = false) }
    fun judgeTracks(): Judged? = if (case.tracks.isEmpty() && !case.negative) null else judge(tracks, case.tracks, songs = true)

    private fun judge(f: Finding, truth: List<FoundRow>, songs: Boolean): Judged = if (case.negative) when (f) {
        is Finding.Sure -> Judged(Outcome.WRONG_ACCEPTED, true, "accepted ${f.list.list}")
        is Finding.Ask -> Judged(Outcome.WRONG_ASKED, false, "nothing to find; asks about ${f.lists[0].list}")
        is Finding.None -> Judged(Outcome.KNOWN, false, f.why.name.lowercase())
    } else when (f) {
        is Finding.Sure -> wrong(f.list, truth, songs).let { w -> Judged(if (w == null) Outcome.FIRST else Outcome.WRONG_ACCEPTED, true, w ?: "") }
        is Finding.Ask -> {
            val w = f.lists.map { wrong(it, truth, songs) }
            val asks = f.lists[0].doubts.joinToString(" ") { it.name.lowercase() }
            Judged(if (w[0] == null) Outcome.FIRST else if (w.getOrNull(1) == null && w.size > 1) Outcome.SECOND else Outcome.WRONG_ASKED, false, asks + (w[0]?.let { "; first: $it" } ?: ""))
        }
        is Finding.None -> {
            // Said why, and rightly so: the list is there, or the site is one of those the design expects to fail.
            val right = f.list?.let { looks(it, truth, songs) == null }
            Judged(if (case.expected == f.why && (f.list == null || right == true || f.why == NotFound.CODES_ONLY)) Outcome.KNOWN else Outcome.MISSED, false, f.why.name.lowercase() + when (right) { true -> ", the right list"; false -> ", another list: " + looks(f.list!!, truth, songs); null -> "" })
        }
    }

    /** What is wrong with [l], or null: first as it was found, then as its recipe reads it again. */
    private fun wrong(l: FoundList, truth: List<FoundRow>, songs: Boolean): String? = looks(l, truth, songs) ?: replayed(l, truth, songs)

    private fun looks(l: FoundList, truth: List<FoundRow>, songs: Boolean) = differs(l.all.filter { it.title.isNotEmpty() }, truth, songs)?.let { "$it (${l.list} ${l.fields.entries.joinToString(" ") { (k, v) -> "${k.key}=$v" }})" }

    private fun replayed(l: FoundList, truth: List<FoundRow>, songs: Boolean): String? {
        val call = l.call ?: return "no call"
        val lists = (playlists as? Finding.Sure)?.list ?: (playlists as? Finding.Ask)?.lists?.get(0)
        val opened = case.text["opened"].str.orEmpty()
        val hosts = setOfNotNull(l.host, lists?.host).toList()
        val dummy = ReadCall(CallTemplate(CallTemplate.Method.GET, "https://${l.host}/x"), ListMap(JsonPath.parse("$.x")!!, mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.NAME to JsonPath.parse("name")!!), Paging.None))
        val songCall = ReadCall(CallTemplate(CallTemplate.Method.GET, "https://${l.host}/x/{playlist.id}"), ListMap(JsonPath.parse("$.x")!!, mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.TITLE to JsonPath.parse("title")!!, RowField.ARTISTS to JsonPath.parse("artist")!!), Paging.None))
        // No playlist was opened: the page of the songs the user likes.
        val liked = songs && opened.isEmpty()
        val headers = l.headers.filter(RecipeFormat::isHeader)
        val recipe = Recipe("Bench", "", Recipe.Site("https://${l.host}/", hosts, true), Recipe.Session(true, headers), Recipe.Pace(), if (songs) (lists?.call ?: dummy) else call, if (songs && !liked) call else songCall, if (liked) call else null,
            if (songs) l.local + (lists?.local.orEmpty().filterKeys { it !in l.local }) else l.local)
        RecipeFormat.refusal(recipe)?.let { return "refused: ${it.message}" }
        // The row as the runner gives it: what the found playlists hold for the opened one.
        val row = (lists?.all.orEmpty() + case.playlists).firstOrNull { it.id.isNotEmpty() && (it.id == opened || it.id.endsWith(opened) && opened.isNotEmpty()) }
        val runner = RecipeRunner("custom.1", recipe, Recorded(case), RecipePace("custom.1", Kv(), { 0L }, {}), dns = Public)
        val rows = try { runBlocking { if (liked) runner.liked().rows else if (songs) runner.tracks(mapOf(RowField.ID to (row?.id ?: opened)), null).rows else runner.playlists().rows } } catch (e: RecipeException) { return "replay: ${e.message}" }
        return differs(rows.map { r -> FoundRow(r[if (songs) RowField.TITLE else RowField.NAME].orEmpty(), r.values[RowField.ARTISTS].orEmpty().joinToString(", "), ms(r), r[RowField.COUNT]?.toIntOrNull(), r[RowField.ID].orEmpty()) }, truth, songs)?.let { "replay: $it" }
    }

    private fun ms(r: RecipeRow): Long? = r[RowField.DURATION_MS]?.toDoubleOrNull()?.toLong() ?: r[RowField.DURATION_SEC]?.toDoubleOrNull()?.let { (it * 1000).toLong() }

    private fun differs(rows: List<FoundRow>, truth: List<FoundRow>, songs: Boolean): String? {
        // Lists the service makes for itself ("liked", "downloaded") may stand among the user's own.
        val mine = if (songs) rows else rows.filter { r -> truth.any { same(it.id, r.id) } }
        if (!songs && rows.size > truth.size + 2) return "${rows.size} playlists, not ${truth.size}"
        if (mine.size != truth.size) return "${mine.size} rows, not ${truth.size}"
        for ((r, t) in mine.zip(truth)) {
            if (t.id.isNotEmpty() && !same(t.id, r.id)) return "another code"
            if (plain(t.title) != plain(r.title)) return "another title"
            if (songs && r.artists.isNotEmpty() && !plain(r.artists).contains(plain(t.artists.substringBefore(", ")))) return "another artist"
            if (songs && r.durationMs != null && t.durationMs != null && Math.abs(r.durationMs!! - t.durationMs!!) > 1_500) return "another length"
            if (!songs && r.count != null && t.count != null && r.count != t.count) return "another number of songs"
        }
        if (songs && mine.none { it.artists.isNotEmpty() } && truth.any { it.artists.isNotEmpty() }) return "no artists"
        return null
    }

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { s }
    /** A site may write a code with something before it (`spotify:track:…`). */
    private fun same(a: String, b: String) = a == b || a.length >= 4 && b.endsWith(a)

    private class Kv : KeyValues { private val m = HashMap<String, String>(); override fun get(key: String) = m[key]; override fun set(key: String, value: String) { m[key] = value }; override val size get() = m.size; override fun clear() = m.clear() }
    private object Public : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByAddress(hostname, byteArrayOf(93, 184.toByte(), 216.toByte(), 34))) }

    /** Answers a call only when the site's own page made the very same one. */
    private class Recorded(private val case: BenchCase) : RecipeTransport {
        override fun signedIn(service: String) = true
        override fun move(from: String, to: String) = Unit
        override fun forget(service: String) = Unit
        override suspend fun send(call: RecipeCall): RecipeAnswer {
            val a = key(call.method, call.url, call.body)
            val all = case.calls.map { it.second }
            val hit = all.firstOrNull { key(it.method, it.url, it.body) == a } ?: all.firstOrNull { covers(it, call) }
            return if (hit == null) RecipeAnswer(404, "{\"error\":\"not recorded\"}", call.url) else RecipeAnswer(hit.status, hit.answer.orEmpty(), call.url)
        }

        /**
         * The same call, but for two things a site does not mind: some of the codes it was asked for at once instead of all, in any order, and a page size it was told on
         * the list's first page and not on the others. Everything else is the same, value by value.
         */
        private fun covers(seen: Captured, asked: RecipeCall): Boolean {
            val u = asked.url.toHttpUrlOrNull() ?: return false; val v = seen.url.toHttpUrlOrNull() ?: return false
            if (seen.method != asked.method || u.host != v.host || u.encodedPath != v.encodedPath) return false
            fun codes(t: String?) = t.orEmpty().split(',', ';', '|', ' ').filter { it.isNotEmpty() }.toSet()
            fun values(x: okhttp3.HttpUrl, n: String) = x.queryParameterValues(n).flatMap { codes(it) }.toSet()
            for (n in u.queryParameterNames + v.queryParameterNames) {
                val mine = values(u, n); val theirs = values(v, n)
                if (mine == theirs) continue
                if (theirs.isEmpty() && size.matches(n) && case.calls.any { (_, c) -> c.url.toHttpUrlOrNull()?.let { it.encodedPath == u.encodedPath && values(it, n) == mine } == true }) continue
                // The first page's place, said where the site's own first call left it out.
                if (theirs.isEmpty() && n == "offset" && mine == setOf("0")) continue
                if (theirs.size < 2 || mine.isEmpty() || !theirs.containsAll(mine)) return false
            }
            fun within(a: JsonElement?, b: JsonElement?): Boolean = when {
                a is kotlinx.serialization.json.JsonObject && b is kotlinx.serialization.json.JsonObject -> (a.keys + b.keys).all { within(a[it] ?: JsonNull, b[it] ?: JsonNull) }
                a is kotlinx.serialization.json.JsonArray && b is kotlinx.serialization.json.JsonArray -> a.size >= 2 && a.toSet().containsAll(b) && b.isNotEmpty() || a == b
                else -> a.str == b.str
            }
            if (seen.body.isNullOrEmpty() || asked.body.isNullOrEmpty()) return seen.body.isNullOrEmpty() && asked.body.isNullOrEmpty()
            return within(runCatching { parseJson(seen.body!!) }.getOrNull() ?: return seen.body == asked.body, runCatching { parseJson(asked.body!!) }.getOrNull())
        }
        private val size = Regex("(?i)(.*[_-])?(limit|count|size|per_?page|page_?size|nb)")

        private fun key(method: String, url: String, body: String?): Any {
            val u = url.toHttpUrlOrNull() ?: return url
            val q = (0 until u.querySize).map { u.queryParameterName(it) to u.queryParameterValue(it).orEmpty() }.toSet()
            // A place left out on the first page is a null, or an empty text, to the site.
            fun norm(e: JsonElement): Any? = when (e) { is kotlinx.serialization.json.JsonObject -> e.filterValues { it !is JsonNull }.mapValues { norm(it.value) }; is kotlinx.serialization.json.JsonArray -> e.map { norm(it) }; else -> e.str }
            val b = body?.let { t -> runCatching { norm(parseJson(t)) }.getOrNull()?.takeIf { it !is String } ?: t.split('&').toSet() }
            return listOf(method, u.host, u.encodedPath, q, b)
        }
    }

    companion object {
        fun names(): List<String> = File(url("cases")).listFiles()!!.filter { it.extension == "json" }.map { it.nameWithoutExtension }.sorted()
        val held: Set<String> by lazy { File(url("held.txt")).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim() }.toSet() }
        /** The second measure's cases by group (`held2.txt`). */
        val second: Map<String, String> by lazy { File(url("held2.txt")).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { it.substringAfter(' ').trim() to it.substringBefore(' ') } }
        fun case(name: String) = BenchCase(name, parseJson(File(url("cases"), "$name.json").readText()))
        private fun url(p: String) = FinderBench::class.java.getResource("/diyfind/$p")!!.toURI()
        private fun File(uri: java.net.URI, child: String) = File(File(uri), child)

        /** The table of [names], and each list's outcome by the kind of answer. */
        fun table(names: List<String>, details: Boolean = true): Pair<String, List<Triple<String, String, Judged>>> {
            val all = ArrayList<Triple<String, String, Judged>>()
            val out = StringBuilder(String.format("%-20s %-24s %-24s %-24s %s%n", "service", "answer", "playlists", "songs", "notes"))
            for (n in names) {
                val c = case(n)
                val b = FinderBench(c, details)
                val p = b.judgePlaylists(); val t = b.judgeTracks()
                p?.let { all += Triple(n, c.kind, it) }; t?.let { all += Triple(n, c.kind, it) }
                fun s(j: Judged?) = j?.let { it.outcome.said + if (it.sure) " (sure)" else "" } ?: "-"
                out.append(String.format("%-20s %-24s %-24s %-24s %s%n", n, c.kind, s(p), s(t), listOfNotNull(p?.note?.takeIf { it.isNotEmpty() }?.let { "P: $it" }, t?.note?.takeIf { it.isNotEmpty() }?.let { "S: $it" }).joinToString(" | ")))
            }
            return out.toString() to all
        }

        fun totals(all: List<Triple<String, String, Judged>>): String = all.groupBy { if (it.second.startsWith("HTML")) "HTML rows" else if (it.second.startsWith("page data")) "data in pages" else "JSON and GraphQL" }.entries.joinToString("\n") { (k, v) ->
            val o = v.groupingBy { it.third.outcome }.eachCount()
            "$k: ${v.size} lists, first ${o[Outcome.FIRST] ?: 0} (${v.count { it.third.sure && it.third.outcome == Outcome.FIRST }} without asking), second ${o[Outcome.SECOND] ?: 0}, wrong but accepted ${o[Outcome.WRONG_ACCEPTED] ?: 0}, asked with neither right ${o[Outcome.WRONG_ASKED] ?: 0}, not found and says why ${o[Outcome.KNOWN] ?: 0}, not found ${o[Outcome.MISSED] ?: 0}"
        }
    }
}

/** `held` prints those kept aside too. */
fun main(args: Array<String>) {
    if (args.getOrNull(0) == "both") { for (d in listOf(false, true)) println((if (d) "with" else "without") + " songs told by code:\n" + FinderBench.totals(FinderBench.table(FinderBench.names(), d).second)); return }
    if (args.getOrNull(0) == "second") { for (g in listOf("main", "other", "page", "nothing")) { val l = FinderBench.second.filterValues { it == g }.keys.toList(); for (d in listOf(true, false)) { val (t, all) = FinderBench.table(l, d); println("== $g" + (if (d) "" else ", without songs told by code")); if (d) println(t); println(FinderBench.totals(all)) } }; return }
    val names = FinderBench.names().filter { n -> if (args.isEmpty()) n !in FinderBench.held && n !in FinderBench.second else args[0] == "all" || args[0] == "held" && n in FinderBench.held || n in args }
    val (t, all) = FinderBench.table(names)
    println(t); println(FinderBench.totals(all))
    println("without the right answer, accepted all the same: " + names.flatMap { FinderBench(FinderBench.case(it)).withoutTheRightOne() }.ifEmpty { "nothing" })
    println("first step skipped, accepted and wrong: " + names.mapNotNull { FinderBench(FinderBench.case(it)).withoutTheFirstStep() }.ifEmpty { "nothing" })
    println("first page only, accepted all the same: " + names.mapNotNull { FinderBench(FinderBench.case(it)).withOnePage() }.ifEmpty { "nothing" })
}
