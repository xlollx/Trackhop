package com.xlollx.songport.diy

import com.xlollx.songport.net.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A request taken apart: every value it carries, whatever carries it (a piece of the path, a parameter, a field of a form or of a JSON
 * body, a JSON text inside one of those), so that two calls can be compared value by value, and written again as a [CallTemplate].
 */
internal class Asked(val call: Captured) {
    /** [key]: where it is, the same in two calls of the same kind. [name]: the last name of that place, to judge the value by. */
    class Part(val key: String, val name: String, val value: String, /** Quoted where JSON has it. */ val quoted: Boolean, val whole: Boolean = true)

    enum class Body { NONE, JSON, FORM, UNREADABLE }

    val method = call.method.uppercase()
    val scheme = call.url.substringBefore("://", "")
    val host: String
    private val path: List<String>
    private val query: List<Pair<String, String?>>
    private val json: JsonElement?
    private val form: List<Pair<String, String?>>
    val body: Body
    val parts = LinkedHashMap<String, Part>()

    init {
        val rest = call.url.substringAfter("://", "").substringBefore('#')
        host = rest.substringBefore('/').substringBefore('?').lowercase()
        path = rest.substringBefore('?').substringAfter('/', "").split('/')
        query = pairs(rest.substringAfter('?', ""))
        val sent = call.body?.trim().orEmpty()
        json = if (sent.startsWith("{") || sent.startsWith("[")) runCatching { parseJson(sent) }.getOrNull() else null
        form = if (json == null && isForm(sent)) pairs(sent) else emptyList()
        body = when { sent.isEmpty() -> Body.NONE; json != null -> Body.JSON; form.isNotEmpty() -> Body.FORM; else -> Body.UNREADABLE }
        path.forEachIndexed { i, s -> if (s.isNotEmpty()) add("P/$i", path.getOrNull(i - 1)?.let { dec(it) }.orEmpty(), dec(s), true) }
        named(query).forEach { (k, n, v) -> value("Q/$k", n, dec(v)) }
        named(form).forEach { (k, n, v) -> value("F/$k", n, dec(v)) }
        json?.let { walk("B", "", it) }
    }

    private fun isForm(s: String) = s.length < 200_000 && '=' in s && s.none { it == '\n' || it == ' ' || it == '{' || it == '"' } && s.split('&').all { p -> p.isEmpty() || '=' in p && p.substringBefore('=').let { n -> n.length in 1..80 && n.none { c -> c == '/' || c == '+' && n.length > 40 } } } &&
        // Base64 ends with an = too.
        !(s.length > 60 && '&' !in s && s.trimEnd('=').none { it == '=' })

    private fun pairs(s: String): List<Pair<String, String?>> = if (s.isEmpty()) emptyList() else s.split('&').filter { it.isNotEmpty() }.map { it.substringBefore('=') to if ('=' in it) it.substringAfter('=') else null }

    private fun named(l: List<Pair<String, String?>>): List<Triple<String, String, String>> {
        val seen = HashMap<String, Int>()
        return l.map { (k, v) -> val n = dec(k); val i = seen.merge(n, 1, Int::plus)!!; Triple(if (i == 1) n else "$n#$i", n, v.orEmpty()) }
    }

    private fun add(key: String, name: String, value: String, quoted: Boolean) { if (parts.size < PARTS) parts[key] = Part(key, name, value, quoted) }

    /** A text, or the JSON it holds. */
    private fun value(key: String, name: String, text: String) {
        val inner = inside(text)
        if (inner != null) walk("$key>", name, inner) else add(key, name, text, true)
    }

    private fun walk(key: String, name: String, e: JsonElement) {
        when (e) {
            is JsonObject -> e.forEach { (k, v) -> walk("$key/$k", k, v) }
            is JsonArray -> e.forEachIndexed { i, v -> walk("$key/$i", name, v) }
            // Empty on the first page, a cursor on the next: its place counts.
            is JsonNull -> add(key, name, "", false)
            is JsonPrimitive -> if (e.isString) value(key, name, e.content) else add(key, name, e.content, false)
        }
    }

    /** The words that say what is asked: the path's, the operation's, the values that are words. Never the host. */
    val words: List<String> by lazy {
        parts.values.filter { p -> p.value.length in 2..80 && (p.key.startsWith("P/") || p.name.lowercase() in OPERATION || p.value.all { it.isLetter() || it == '_' || it == '-' || it == '.' }) }.map { it.value }.take(60)
    }

    /** What the call is named by: two pages of one list never differ in these. */
    private val operation: Map<String, String> by lazy { parts.values.filter { it.name.lowercase() in OPERATION && it.value.length <= 200 }.associate { it.key to it.value } }

    /** The same question asked again, for another page or another playlist. */
    fun sameKind(o: Asked): Boolean {
        if (method != o.method || host != o.host || path.size != o.path.size || body != o.body || operation != o.operation) return false
        for (i in path.indices) if (path[i] != o.path[i] && !(varies(path[i]) && varies(o.path[i]))) return false
        val common = parts.keys.intersect(o.parts.keys)
        if (common.size * 2 < minOf(parts.size, o.parts.size)) return false
        return common.all { k -> val a = parts.getValue(k); val b = o.parts.getValue(k); a.value == b.value || k.startsWith("P/") || varies(a.value) || varies(b.value) || a.value.isEmpty() || b.value.isEmpty() || PAGING_NAME.containsMatchIn(a.name) }
    }

    private fun varies(v: String) = v.any { it.isDigit() } || v.length > 24 || '-' in v || '%' in v

    /** The parts that carry [code]: alone, or with something stuck to it (`VLPL123`, `spotify:playlist:abc`). */
    fun carrying(code: String): List<Part> = if (code.isEmpty()) emptyList() else parts.values.filter { p ->
        // A code of one to three figures is any number: only where the name before it says what it is.
        if (code.length < 4) return@filter p.value == code && Meaning.words(p.name).any { it == "playlist" || it == "list" || it == "chart" || it == "collection" || it == "set" }
        p.value == code || code.length >= 5 && p.value.length <= code.length + 80 && holds(p.value, code) }

    private fun holds(value: String, code: String): Boolean {
        val i = value.indexOf(code)
        if (i < 0) return false
        // 12345 inside 9123456 is another number.
        val before = value.getOrNull(i - 1); val after = value.getOrNull(i + code.length)
        val digits = code.all { it.isDigit() }
        return !(digits && (before?.isDigit() == true || after?.isDigit() == true)) && (after == null || !after.isLetterOrDigit())
    }

    /** Several codes asked for in one call: what goes in their place, which parts are left out, how they stand together, how many there were. */
    class Many(val put: Map<String, String>, val drop: Set<String>, val join: Details.Join, val count: Int)

    /** Where this call asks for several of [codes] at once, or null: `id=1&id=2`, `ids=1,2`, a list in its body or in a JSON text. */
    fun asking(codes: Set<String>): Many? {
        fun most(asked: Int, all: Int) = asked >= 2 && asked * 10 >= all * 8
        parts.values.filter { it.key.startsWith("Q/") && '>' !in it.key }.groupBy { it.name }.values.firstOrNull { l -> most(l.count { it.value in codes }, l.size) }
            ?.let { l -> return Many(mapOf(l[0].key to "{ids}"), l.drop(1).map { it.key }.toSet(), Details.Join.REPEAT, l.size) }
        parts.values.filter { p -> (p.key.startsWith("B") || '>' in p.key) && p.key.substringAfterLast('/').all { it.isDigit() } }.groupBy { it.key.substringBeforeLast('/') }.entries.firstOrNull { (_, l) -> most(l.count { it.value in codes }, l.size) }
            ?.let { (k, l) -> return Many(mapOf(k to if (l[0].quoted) "{ids}" else "{ids#}"), emptySet(), Details.Join.COMMA, l.size) }
        for (p in parts.values) if (!p.key.startsWith("B") && '>' !in p.key) for (j in Details.Join.entries) if (j != Details.Join.REPEAT && j.key in p.value) {
            val each = p.value.split(j.key).filter { it.isNotEmpty() }
            if (most(each.count { it in codes }, each.size)) return Many(mapOf(p.key to "{ids}"), emptySet(), j, each.size)
        }
        return null
    }

    /** This call with the parameters of [first] it no longer has and [like] says: a page size said on the first page only holds for the others too. */
    fun with(first: Asked, like: Regex): Asked {
        val more = first.query.filter { (k, v) -> v != null && like.matches(dec(k)) && query.none { it.first == k } }
        if (more.isEmpty()) return this
        val at = call.url.substringBefore('#')
        val c = call
        return Asked(Captured(c.method, at + (if ('?' in at) "&" else "?") + more.joinToString("&") { "${it.first}=${it.second}" }, c.headerNames, c.body, c.status, c.contentType, null, c.page))
    }

    /** This call with [put] in the place of its values: part's key to what goes there (`{offset}`, `VL{playlist.id}`). Parts in [drop] are left out. */
    fun template(put: Map<String, String>, drop: Set<String> = emptySet()): CallTemplate {
        val p = path.mapIndexed { i, s -> put["P/$i"]?.let(::enc) ?: s }.joinToString("/")
        val q = written(query, "Q/", put, drop)
        val url = "$scheme://$host/$p" + if (q.isEmpty()) "" else "?" + q.joinToString("&") { (k, v) -> if (v == null) k else "$k=$v" }
        return CallTemplate(
            if (method == "POST") CallTemplate.Method.POST else CallTemplate.Method.GET, url,
            json = json?.let { put(it, "B", put, inText = false) },
            form = if (body == Body.FORM) named(form).filter { "F/${it.first}" !in drop }.associate { (k, n, v) -> n to (changed("F/$k", dec(v), put) ?: dec(v)) } else null,
        )
    }

    private fun written(l: List<Pair<String, String?>>, at: String, put: Map<String, String>, drop: Set<String>): List<Pair<String, String?>> =
        named(l).mapIndexedNotNull { i, (k, _, v) -> if ("$at$k" in drop) null else l[i].first to (changed("$at$k", dec(v), put)?.let(::enc) ?: l[i].second) }

    /** The text at [key] with its new value, or null when nothing in it changes. */
    private fun changed(key: String, text: String, put: Map<String, String>): String? {
        put[key]?.let { return it }
        if (put.keys.none { it.startsWith("$key>") }) return null
        return put(inside(text) ?: return null, "$key>", put, inText = true).toString().replace("\"\uE000", "").replace("\uE001\"", "")
    }

    private fun put(e: JsonElement, key: String, put: Map<String, String>, inText: Boolean): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) -> put(v, "$key/$k", put, inText) })
        is JsonArray -> put[key]?.let { JsonPrimitive(it) } ?: JsonArray(e.mapIndexed { i, v -> put(v, "$key/$i", put, inText) })
        is JsonNull -> put[key]?.let { JsonPrimitive(it) } ?: e
        is JsonPrimitive -> {
            val new = put[key]
            when {
                new == null -> if (e.isString) changed(key, e.content, put)?.let { JsonPrimitive(it) } ?: e else e
                // A number: bare inside a text that holds JSON; in the body itself {offset} and {page} are numbers already, the others say it with #.
                !e.isString && inText -> JsonPrimitive("\uE000$new\uE001")
                !e.isString && new.startsWith("{playlist.") && new.endsWith("}") -> JsonPrimitive(new.dropLast(1) + "#}")
                else -> JsonPrimitive(new)
            }
        }
    }

    companion object {
        private const val PARTS = 600
        private val OPERATION = setOf("operationname", "operation", "op", "method", "type", "subtype", "action", "sha256hash", "doc_id", "docid", "queryid", "cmd", "request_type", "requesttype", "tab", "do", "endpoint", "fn", "func", "module", "query", "querytext")
        val PAGING_NAME = Regex("(?i)cursor|after|continuation|next|marker|page|offset|start|skip|token|before|from")
        private val placeholder = Regex("""\{(offset|page|cursor|ids#?|playlist\.[a-z0-9]+#?|me\.\d)\}""")

        fun dec(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

        /** Percent-encoded, the placeholders left as they are. */
        fun enc(s: String): String {
            val out = StringBuilder(); var at = 0
            for (m in placeholder.findAll(s)) { out.append(plainEnc(s.substring(at, m.range.first))).append(m.value); at = m.range.last + 1 }
            return out.append(plainEnc(s.substring(at))).toString()
        }

        private fun plainEnc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** The JSON object or list a text holds, or null. */
        fun inside(text: String): JsonElement? {
            val t = text.trim()
            if (t.length < 2 || t.length > 200_000 || !(t[0] == '{' && t.last() == '}' || t[0] == '[' && t.last() == ']')) return null
            return runCatching { parseJson(t) }.getOrNull()?.takeIf { it is JsonObject || it is JsonArray }
        }
    }
}
