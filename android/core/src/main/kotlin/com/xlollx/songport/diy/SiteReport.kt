package com.xlollx.songport.diy

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * "Send to Trackhop how it is made": how a site gives its lists, with nothing of the user's in it, as the text of a public page. Trackhop never sends it:
 * the user reads all of it, then saves it or opens an issue with it.
 *
 * It is not a recipe or a recording less what looks private: it is made from nothing, piece by piece, and has no place for the rest. A name is there only
 * when every word of it is one of [SiteWords]; a value only when it is a placeholder, a page's size or, for what says a kind, such words again. Everything else
 * is `{text}`, `{code}` or `{number}`, and is counted. Never there: the name the user gave the service, [Recipe.local], a header's value, a query's text,
 * a hash, any value of an answer. Then the whole text is read once more ([unknown]): a word that is not listed stops it.
 */
class SiteReport private constructor(val text: String, /** `musicablu.example`. */ val site: String, val values: Int, val names: Int) {
    val fileName: String get() = "trackhop-$site.txt"
    val sha256: String by lazy { MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) } }

    /** GitHub's form with the text in it; null when it is too long for an address. */
    val issueUrl: String? by lazy { "$emptyIssueUrl&report=${enc(text)}".takeIf { it.length <= MAX_URL } }
    /** The same form without the text, for a file attached to it. */
    val emptyIssueUrl: String get() = "$ISSUES?template=$TEMPLATE&title=${enc("How $site is made")}"

    /** The text was not all of words that may be in it: a mistake of ours, and nothing is shown or sent. Never says the word. */
    class Unsound : IllegalStateException("a report had something in it that no report may have")

    companion object {
        const val ISSUES = "https://github.com/xlollx/Trackhop/issues/new"
        const val TEMPLATE = "site_report.yml"
        /** GitHub refuses addresses of about 8 KB, and wraps this one in another for who has to sign in first. */
        const val MAX_URL = 6_000
        /** An issue takes 65,536 characters. */
        const val MAX_CHARS = 50_000
        private const val FORMAT = 1

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** How the site of a service that works is read. */
        fun of(r: Recipe, version: String): SiteReport = Clean().let { c -> made(version, "read", hostOf(r.site.start), c, r, emptyList(), 0) }

        /** Why the guide could not read a site: what its pages asked and the shape of what came back. [recipe]: when there was one, and the site did not answer it. */
        internal fun failed(version: String, why: String, host: String, recipe: Recipe?, seen: List<SeenCalls.Seen>): SiteReport {
            val (ours, others) = seen.partition { siteOf(it.host) == siteOf(host) }
            // Those least like a list go first, when all of them would be too long.
            var kept = ours
            while (true) {
                val r = made(version, why, host, Clean(), recipe, kept, others.size)
                if (r.text.length <= MAX_CHARS || kept.isEmpty()) return r
                kept = kept - kept.minBy { it.score }
            }
        }

        private fun made(version: String, result: String, host: String, c: Clean, r: Recipe?, seen: List<SeenCalls.Seen>, others: Int): SiteReport {
            val body = buildJsonObject {
                put("report", "how a site is made"); put("format", FORMAT)
                put("trackhop", VERSION.find(version)?.value.orEmpty())
                put("result", result)
                put("site", siteOf(host))
                if (r != null) {
                    // Under the site each belongs to: one that carries what it reads to another site is seen at once.
                    put("hosts", buildJsonObject { hostsOf(r).groupBy(::siteOf).forEach { (s, l) -> put(s, JsonArray(l.map(c::host).distinct().map(::JsonPrimitive))) } })
                    put("start", c.path(r.site.start))
                    if (r.site.desktop) put("desktop", true)
                    put("signIn", buildJsonObject { put("cookies", r.session.cookies); put("headers", c.headers(r.session.headers)) })
                    put("playlists", c.read(r.playlists)); put("songs", c.read(r.tracks)); r.liked?.let { put("liked", c.read(it)) }
                }
                if (seen.isNotEmpty()) put("seen", JsonArray(seen.map { it.json }))
                put("leftOut", buildJsonObject {
                    put("values", c.values + seen.sumOf { it.values }); put("names", c.names + seen.sumOf { it.names })
                    if (others > 0) put("callsToOtherSites", others)
                })
            }
            val text = PRETTY.encodeToString(JsonElement.serializer(), body)
            if (unknown(text, (listOf(host) + r?.let(::hostsOf).orEmpty() + seen.map { it.host }).map(::siteOf).toSet()) != null) throw Unsound()
            return SiteReport(text, siteOf(host), c.values + seen.sumOf { it.values }, c.names + seen.sumOf { it.names })
        }

        /** Every host [r] names or calls, its own site's first. */
        private fun hostsOf(r: Recipe): List<String> = (r.site.hosts + r.calls.map { hostOf(Placeholder.outlined(it.url) ?: throw Unsound()) }).distinct().sorted().let { l -> hostOf(r.site.start).let { own -> l.sortedBy { siteOf(it) != siteOf(own) } } }

        @OptIn(ExperimentalSerializationApi::class)
        private val PRETTY = Json { prettyPrint = true; prettyPrintIndent = "  " }
        private val VERSION = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){1,3}")

        internal fun hostOf(url: String): String = url.toHttpUrlOrNull()?.host?.takeIf(RecipeFormat::isHost) ?: throw Unsound()

        /**
         * What of [host] is the site's name. Stricter than [DiyNames.site], which would rather hide too much: here a third label stays only under a country's
         * own `co`, `com`..., or `anna.abc.it` would say "anna".
         */
        internal fun siteOf(host: String): String = host.split('.').let { l -> l.takeLast(if (l.size > 2 && l.last().length == 2 && l[l.size - 2] in SHARED) 3 else 2).joinToString(".") }
        private val SHARED = setOf("co", "com", "net", "org", "ac", "gov", "edu", "or", "ne")

        /** Words of the report's own, besides [SiteWords]. */
        private val OWN = "report form how a made trackhop result read sign signed cookies headers seen left out calls other sites values names method given second nothing yours no packed codes only pages big too found repeated asked answer rows drawn readable than yes join comma semicolon pipe space repeat paging post one as again true false null"
            .split(' ').toSet()
        private val RUN = Regex("[A-Za-z0-9]+")

        /** The last look, at the finished text and not at how it was made: only plain characters, only known words, no number over 1000, only [sites]' names. What it stops at (for the tests), or null. */
        internal fun unknown(text: String, sites: Set<String>): String? {
            text.firstOrNull { it != '\n' && it.code !in 0x20..0x7E }?.let { return "$it" }
            val rest = sites.sortedByDescending { it.length }.fold(text) { t, s -> t.replace(Regex("(?<=[\".])" + Regex.escape(s) + "(?=\")"), "") }
            for (run in RUN.findAll(rest)) for (w in SiteWords.words(run.value)) {
                val fine = w.toIntOrNull()?.let { it in 0..1_000 && w == "$it" } ?: (w == "v" || w.lowercase() in OWN || SiteWords.known(w))
                if (!fine) return w
            }
            return null
        }
    }

    /** Makes each piece, and counts what it leaves out. */
    internal class Clean {
        var values = 0; private set
        var names = 0; private set

        private fun hidden(raw: String) = if (raw.all { it in '0'..'9' }) "{number}" else if (raw.any { it.isDigit() }) "{code}" else "{text}"
        private fun value(raw: String): String { values++; return hidden(raw) }
        fun name(raw: String): String = SiteWords.name(raw) ?: hidden(raw).also { names++ }

        fun host(host: String): String = siteOf(host).let { s -> (host.removeSuffix(s).split('.').filter { it.isNotEmpty() }.map(::name) + s).joinToString(".") }

        fun headers(all: Collection<String>) = JsonArray(all.map(::name).distinct().sorted().map(::JsonPrimitive))

        /** The path of [url], piece by piece. */
        fun path(url: String): String = "/" + url.substringAfter("://").substringBefore('#').substringBefore('?').substringAfter('/', "").split('/').filter { it.isNotEmpty() }
            .joinToString("/") { s -> val t = Asked.dec(s); put(t) ?: SiteWords.name(t) ?: value(t) }

        /** A value with placeholders in it: they stay, what is around them is "...". Null when it has none. */
        private fun put(t: String): String? {
            val all = PLACES.findAll(t).toList().ifEmpty { return null }
            var at = 0
            val out = StringBuilder()
            fun between(s: String) { if (s.isNotEmpty()) { out.append("..."); values++ } }
            for (m in all) { between(t.substring(at, m.range.first)); out.append(if (m.value.startsWith("{me.")) "{yours}".also { values++ } else m.value); at = m.range.last + 1 }
            between(t.substring(at))
            return out.toString()
        }

        /** The value of the parameter or the field [name]. */
        private fun value(name: String, t: String): JsonElement {
            put(t)?.let { return JsonPrimitive(it) }
            if (t.isEmpty()) return JsonPrimitive("")
            Asked.inside(BARE.replace(t) { "\"${it.value}\"" })?.let { return buildJsonObject { put("json", body(name, it)) } }
            return number(name, t) ?: JsonPrimitive(kind(name, t) ?: value(t))
        }

        /** A page's size or number says nothing of the user; any other number can be theirs. */
        private fun number(name: String, t: String): JsonElement? =
            t.toIntOrNull()?.takeIf { it in 0..1_000 && t == "$it" && SiteWords.words(name).any { w -> w.lowercase() in SIZES } }?.let(::JsonPrimitive)

        /** What says which kind of thing is asked ("type=playlist", "operationName"), when it is of known words. */
        private fun kind(name: String, t: String): String? = if (SiteWords.words(name).lastOrNull()?.lowercase() !in KINDS && name != "operationName") null
            else t.split(',').takeIf { it.size <= 20 }?.map { SiteWords.name(it) ?: return null }?.joinToString(",")

        private fun body(name: String, e: JsonElement): JsonElement = when (e) {
            is JsonObject -> merged(e.entries.take(MOST).map { (k, v) -> name(k) to body(k, v) })
            is JsonArray -> JsonArray(e.take(FEW).map { body(name, it) }.reduceOrNull(::both)?.let(::listOf).orEmpty())
            is JsonNull -> e
            is JsonPrimitive -> if (e.isString) value(name, e.content) else if (e.booleanOrNull != null) JsonPrimitive("{yes or no}").also { values++ } else number(name, e.content) ?: JsonPrimitive(value(e.content))
        }

        private fun pairs(l: List<Pair<String, String>>) = merged(l.take(MOST).map { (k, v) -> name(k) to value(k, v) })

        fun request(q: CallTemplate): Map<String, JsonElement> = buildJsonObject {
            put("method", q.method.name)
            put("host", host(q.url.substringAfter("://").substringBefore('/').substringBefore('?')))
            put("path", path(q.url))
            q.url.substringBefore('#').substringAfter('?', "").split('&').filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
                ?.let { l -> put("query", pairs(l.map { Asked.dec(it.substringBefore('=')) to Asked.dec(it.substringAfter('=', "")) })) }
            q.json?.let { put("json", body("", it)) }
            q.form?.let { put("form", pairs(it.toList())) }
        }

        private fun path(p: JsonPath): String {
            if (p == JsonPath.ROW) return "."
            val out = StringBuilder(if (p.fromTop) "$" else "")
            for (s in p.steps) when (s) { is JsonPath.Name -> { if (out.isNotEmpty()) out.append('.'); out.append(name(s.name)) }; is JsonPath.At -> out.append("[${s.index}]"); JsonPath.All -> out.append("[*]") }
            return out.toString()
        }

        private fun fields(f: Map<RowField, JsonPath>) = buildJsonObject { f.toSortedMap().forEach { (k, p) -> put(k.key, path(p)) } }

        fun read(c: ReadCall): JsonObject = buildJsonObject {
            request(c.request).forEach { (k, v) -> put(k, v) }
            put("list", path(c.map.list)); put("fields", fields(c.map.fields))
            put("paging", buildJsonObject {
                when (val p = c.map.paging) {
                    Paging.None -> put("kind", "all in one answer")
                    is Paging.Offset -> { put("kind", "offset"); put("size", p.size) }
                    is Paging.Page -> { put("kind", "page"); put("first", p.first); p.size?.let { put("size", it) } }
                    is Paging.Cursor -> {
                        put("kind", "cursor"); put("next", path(p.next)); p.more?.let { put("more", path(it)) }; p.param?.let { put("param", name(it)) }
                        p.first?.let { put("first", if (it == "0" || it == "1" || it == "*") it else value(it)) }
                    }
                }
                c.map.paging.total?.let { put("total", path(it)) }
            })
            c.details?.let { d ->
                put("details", buildJsonObject {
                    d.request?.let { q -> request(q).forEach { (k, v) -> put(k, v) }; put("batch", d.batch); put("join", d.join.name.lowercase()) }
                    put("list", path(d.list)); put("fields", fields(d.fields))
                })
            }
        }

        private var looked = 0

        /** An answer as the names of its fields and the kinds of their values. Fields left out for their name are one, whatever their number. */
        fun shape(e: JsonElement, depth: Int = 0): JsonElement = when {
            e is JsonPrimitive -> JsonPrimitive(kindOf(e))
            depth > DEEP || ++looked > LOOKED -> JsonPrimitive("{more}")
            e is JsonObject -> merged(e.entries.take(MANY).map { (k, v) -> name(k) to shape(v, depth + 1) })
            else -> JsonArray((e as JsonArray).take(FEW).map { shape(it, depth + 1) }.reduceOrNull(::both)?.let(::listOf).orEmpty())
        }

        private fun merged(l: List<Pair<String, JsonElement>>): JsonObject {
            val out = LinkedHashMap<String, JsonElement>()
            for ((k, v) in l) out[k] = out[k]?.let { both(it, v) } ?: v
            return JsonObject(out)
        }

        /** Two rows of a list as one: the fields of both. */
        private fun both(a: JsonElement, b: JsonElement): JsonElement = when {
            a == b -> a
            a is JsonObject && b is JsonObject -> merged(a.toList() + b.toList())
            a is JsonArray && b is JsonArray -> JsonArray((a + b).reduceOrNull(::both)?.let(::listOf).orEmpty())
            a !is JsonPrimitive -> a
            b !is JsonPrimitive -> b
            a is JsonNull -> b
            b is JsonNull -> a
            else -> (a.content.split(" or ") + b.content.split(" or ")).filter { it != "nothing" && it.isNotEmpty() }.distinct().sorted().let { l -> JsonPrimitive(l.joinToString(" or ")) }
        }

        private fun kindOf(p: JsonPrimitive): String = when {
            p is JsonNull -> "nothing"
            !p.isString -> if (p.booleanOrNull != null) "yes, no" else "number"
            else -> p.content.let { t -> KINDS_OF_TEXT.firstOrNull { it.second.matches(t.take(200)) }?.first ?: "text" }
        }

        private companion object {
            const val MOST = 60
            const val MANY = 400
            const val FEW = 5
            const val DEEP = 12
            const val LOOKED = 1_500
            /** Every placeholder there is, closed as the format's own list. */
            val PLACES = Regex("""\{(?:offset|page|cursor|ids#?|playlist\.(?:id|name|count|x[123])#?|me\.[1-9]#?)\}""")
            /** One that stands for a number inside a text that holds JSON. */
            val BARE = Regex("""(?<=[:,\[])\{(?:offset|page|cursor|ids#?|playlist\.(?:id|name|count|x[123])#?|me\.[1-9]#?)\}(?=[,}\]])""")
            val SIZES = setOf("limit", "size", "per", "page", "offset", "first", "rows", "results", "batch")
            val KINDS = setOf("type", "kind", "sort", "order", "format", "operation", "include", "fields", "expand", "method", "op")
            val KINDS_OF_TEXT = listOf(
                "" to Regex(""), "number as text" to Regex("[0-9]+"), "isrc" to Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}"), "length" to Regex("(?:[0-9]{1,2}:)?[0-9]{1,2}:[0-9]{2}"),
                "date" to Regex("[0-9]{4}-[0-9]{2}(?:-[0-9]{2}.{0,30})?"), "link" to Regex("https?://.*", RegexOption.DOT_MATCHES_ALL),
            )
        }
    }
}

/**
 * What the guide saw a site's pages ask, kept as a report may say it and in no other way: the shape is taken as the call goes by, and the call goes. Of the many
 * calls of a page the ones most like a list stay.
 */
internal class SeenCalls {
    class Seen(val host: String, val json: JsonObject, val score: Int, val values: Int, val names: Int)

    private val kept = LinkedHashMap<String, Seen>()
    private var last: Captured? = null

    fun add(call: Captured, blocks: List<PageData.Block>) {
        // A file's calls go by once for each step of the guide.
        if (call === last) return
        last = call
        if (call.method.uppercase().let { it != "GET" && it != "POST" }) return
        val host = call.url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 }?.host?.takeIf(RecipeFormat::isHost) ?: return
        val c = SiteReport.Clean()
        val asked = Asked(call)
        val request = c.request(asked.template(emptyMap()))
        val data = blocks.filter { it.where != FoundIn.PAGE_ROWS }
        val answer = when {
            call.status !in 200..299 -> JsonPrimitive("not read")
            call.answer == null -> JsonPrimitive(if (PageData.isPacked(call)) "packed" else "nothing")
            call.answer.length > RecipeLimits.ANSWER_BYTES -> JsonPrimitive("too big")
            data.isEmpty() -> JsonPrimitive(if (PageData.isPage(call)) "page" else if (PageData.isPacked(call)) "packed" else "not readable")
            else -> data.sortedByDescending { size(it.data) }.take(3).map { b -> if (b.where == FoundIn.ANSWER) c.shape(b.data) else buildJsonObject { put("page", buildJsonObject { put(c.name(b.name), c.shape(b.data)) }) } }
                .let { it.singleOrNull() ?: JsonArray(it) }
        }
        val json = buildJsonObject {
            request.forEach { (k, v) -> put(k, v) }
            if (asked.body == Asked.Body.UNREADABLE) put("body", "not readable")
            put("headers", c.headers(call.headerNames.map { it.lowercase() }.filter { it !in BROWSERS && RecipeFormat.isHeader(it) }))
            put("status", call.status.takeIf { it in 100..599 } ?: 0)
            put("answer", answer)
        }
        val score = if (call.status !in 200..299) 1 else if (data.any { rows(it.data, 0) }) 3 else if (data.isNotEmpty()) 2 else 0
        // The next page of a list is the same call: the fuller answer of the two stays.
        val key = JsonObject(request.mapValues { (k, v) -> if (k == "query" && v is JsonObject) JsonArray(v.keys.map(::JsonPrimitive)) else v }).toString() + call.status
        val s = Seen(host, json, score, c.values, c.names)
        kept[key]?.let { if (it.score > score || it.score == score && it.json.toString().length >= json.toString().length) return }
        kept[key] = s
        if (kept.size > KEPT) kept.remove(kept.entries.minBy { it.value.score }.key)
    }

    fun all(): List<Seen> = kept.values.toList()

    /** The site most of what looks like a list came from, for a file that does not say which one is meant. */
    fun host(): String? = kept.values.groupBy { SiteReport.siteOf(it.host) }.maxByOrNull { (_, l) -> l.sumOf { it.score } }?.value?.first()?.host

    private fun size(e: JsonElement): Int = when (e) { is JsonObject -> e.size; is JsonArray -> e.size; else -> 0 }

    /** Whether there is a list of three objects or more somewhere in [e], not too far down. */
    private fun rows(e: JsonElement, depth: Int): Boolean = depth < 8 && when (e) {
        is JsonArray -> e.count { it is JsonObject } >= 3 || e.take(5).any { rows(it, depth + 1) }
        is JsonObject -> e.values.take(100).any { rows(it, depth + 1) }
        else -> false
    }

    private companion object {
        const val KEPT = 12
        /** What a browser sends by itself. */
        val BROWSERS = setOf("accept", "accept-language", "priority", "cache-control", "pragma", "upgrade-insecure-requests")
    }
}
