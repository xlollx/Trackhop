package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The repeated rows of a page (`<tr>` after `<tr>`, `<li>` after `<li>`), as the same kind of data an answer has: each piece of a row is
 * named by its class, its `itemprop` or its column's heading, so the search reads both in one way. The last resort: a new look of the
 * site changes these names. Tolerant of any page, and bounded: nothing of it is ever run.
 */
internal object HtmlRows {
    private class Node(val tag: String, val attributes: Map<String, String>, val up: Node?) {
        val children = ArrayList<Node>(4)
        val text = StringBuilder()
        val classes: List<String> get() = attributes["class"]?.split(' ', '\n', '\t')?.filter { it.isNotEmpty() }.orEmpty()
    }

    /** The page's lists by the name of what holds them; empty when nothing repeats. */
    fun of(page: String): JsonObject {
        val root = parse(page)
        val lists = LinkedHashMap<String, JsonElement>()
        val held = HashMap<String, Pair<Node, String>>()
        fun walk(n: Node, depth: Int) {
            if (depth > DEPTH || lists.size >= LISTS) return
            if (n.children.size >= 3) rows(n)?.let { (name, rows) ->
                // One list cut in pieces (an advertisement after every ten rows): the same kind of holder, near.
                val near = held[name]?.takeIf { (at, _) -> at === n.up || n.up?.up != null && at.up === n.up?.up }
                if (near != null) lists[near.second] = JsonArray((lists.getValue(near.second) as JsonArray) + rows)
                else free(lists.keys, name).let { key -> lists[key] = JsonArray(rows); n.up?.let { held[name] = it to key } }
            } else if (n.children.size in 1..2 && held.isNotEmpty()) held[title(n, n.children[0])]?.takeIf { (at, _) -> at === n.up || n.up?.up != null && at.up === n.up?.up }?.let { (_, key) ->
                // A piece of one row or two, between two advertisements.
                lists[key] = JsonArray((lists.getValue(key) as JsonArray) + n.children.map { JsonObject(piece(it, emptyList(), 0)) }.filter { texts(it) >= 2 })
            }
            n.children.forEach { walk(it, depth + 1) }
        }
        walk(root, 0)
        return JsonObject(lists)
    }

    private fun rows(n: Node): Pair<String, List<JsonObject>>? {
        val group = alike(n) ?: return null
        // Holders of lists are no rows.
        if (group.count { holds(it, 0) } * 2 > group.size) return null
        val heads = if (group[0].tag == "tr") headings(n) else emptyList()
        val rows = group.map { r -> JsonObject(piece(r, heads, 0)) }.filter { it.isNotEmpty() }
        // A menu, a row of buttons: one text to a row.
        if (rows.size < 3 || rows.count { texts(it) >= 2 } < rows.size * 0.6) return null
        return title(n, group[0]) to rows
    }

    /** What a list is called: after what holds it, and its rows. */
    private fun title(n: Node, row: Node): String {
        var holder: Node? = n
        repeat(3) { if (holder != null && naming(holder!!) == null) holder = holder!!.up }
        return ((holder?.let { naming(it) } ?: n.tag) + "-" + (naming(row) ?: row.tag)).take(60)
    }

    /** Whether [n] has a list of its own in it: three alike, each with two texts at least. */
    private fun holds(n: Node, depth: Int): Boolean = depth < 6 && ((n.children.size >= 4 && alike(n).orEmpty().count { said(it) >= 2 } >= 4) || n.children.any { holds(it, depth + 1) })
    private fun said(n: Node): Int = (if (n.text.isNotBlank()) 1 else 0) + n.children.sumOf { said(it) }

    /** Rows of one kind: the most children of one tag that share a class (others may say "odd", "playing"), or that have none. */
    private fun alike(n: Node): List<Node>? = n.children.groupBy { it.tag }.values.filter { it.size >= 3 }.maxByOrNull { it.size }?.let { same ->
        val shared = same.flatMap { c -> (c.classes.distinct() + listOfNotNull(c.attributes["itemtype"])).map { it to c } }.groupBy({ it.first }, { it.second }).filter { it.value.size >= 3 }.maxByOrNull { it.value.size }?.value
        if (shared != null && shared.size * 2 >= same.size) shared else same.filter { it.classes.isEmpty() }.takeIf { it.size >= 3 } ?: shared ?: same
    }

    private fun headings(body: Node): List<String> {
        val table = if (body.tag == "table") body else body.up ?: return emptyList()
        val row = (table.children.filter { it.tag == "thead" }.flatMap { it.children } + body.children).firstOrNull { r -> r.tag == "tr" && r.children.count { it.tag == "th" } >= 2 } ?: return emptyList()
        return row.children.map { h -> all(h).trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(30) }
    }

    private fun piece(n: Node, heads: List<String>, depth: Int): Map<String, JsonElement> {
        val out = LinkedHashMap<String, JsonElement>()
        val text = n.text.toString().replace(spaces, " ").trim()
        if (text.isNotEmpty()) out["text"] = JsonPrimitive(text.take(400))
        for ((k, v) in n.attributes) if ((k == "href" || k == "content" || k == "datetime" || k == "title" || k.startsWith("data-") || k == "id" || k == "value") && v.isNotBlank() && v.length <= 400 && JsonPath.names(k)) out[k] = JsonPrimitive(entities(v))
        if (depth < 12) n.children.forEachIndexed { i, c ->
            val below = piece(c, heads, depth + 1)
            if (below.isEmpty()) return@forEachIndexed
            val name = heads.getOrNull(i)?.takeIf { n.tag == "tr" && it.isNotEmpty() } ?: naming(c)
            // What has no name of its own adds nothing to the way to it, unless it comes twice.
            if (name == null && below.keys.none { it in out }) out += below else out[free(out.keys, name ?: c.tag)] = JsonObject(below)
        }
        return out
    }

    private fun texts(e: JsonElement): Int = when (e) { is JsonObject -> e.entries.sumOf { (k, v) -> if (v is JsonPrimitive) (if (k == "text" || k == "content") 1 else 0) else texts(v) }; else -> 0 }
    private fun free(used: Set<String>, name: String): String { if (name !in used) return name; var i = 2; while ("$name-$i" in used) i++; return "$name-$i" }

    /** The name a page gives to a piece: `itemprop`, else the class that says most. */
    private fun naming(n: Node): String? {
        n.attributes["itemprop"]?.takeIf { plain(it) }?.let { return it }
        val c = n.classes.filter { plain(it) && it.lowercase() !in passing }
        return c.firstOrNull { Meaning.of(listOf(it)).let { m -> m.of != null && m.of != Meaning.Thing.OTHER || m.attribute != null && m.attribute != Meaning.Attribute.OTHER } } ?: n.attributes["id"]?.takeIf { plain(it) && Meaning.things(it).isNotEmpty() } ?: c.firstOrNull()?.takeIf { it.length > 3 }
    }

    /** A class made by a tool (`css-1x2y3z`, `sc-kAyceB`, `mt-4`) says nothing. */
    private fun plain(c: String) = c.length in 2..60 && JsonPath.names(c) && !c.startsWith("css-") && !c.startsWith("sc-") && c.count { it.isDigit() } <= 2 && !Regex("^(?:[a-z]{1,2}|col|row|text|flex|grid|font|bg|md|lg|sm|xl|w|h)-?[\\w-]*\\d+$").matches(c)
    private val passing = setOf("odd", "even", "active", "first", "last", "clearfix", "row", "col", "item", "container", "wrapper", "hidden", "flex", "block", "inline", "left", "right", "selected", "playing", "link", "btn", "button")
    private val spaces = Regex("\\s+")

    private fun all(n: Node): String = n.text.toString() + n.children.joinToString("") { " " + all(it) }

    // ---- the page as a tree

    private val alone = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr", "param")
    private val skipped = setOf("script", "style", "svg", "noscript", "template", "iframe", "select", "textarea", "head")
    /** What a new one of its kind closes by itself. */
    private val closes = mapOf("li" to setOf("ul", "ol"), "tr" to setOf("table", "tbody", "thead", "tfoot"), "td" to setOf("tr"), "th" to setOf("tr"), "p" to setOf("div", "li", "td", "section", "article"), "dt" to setOf("dl"), "dd" to setOf("dl"))
    private val attribute = Regex("""([^\s=/>"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""")

    private fun parse(page: String): Node {
        val root = Node("html", emptyMap(), null)
        var at = root
        var depth = 0
        var i = 0
        var made = 0
        while (i < page.length && made < NODES) {
            val open = page.indexOf('<', i)
            if (open < 0) { at.text.append(entities(page.substring(i))); break }
            if (open > i && at.text.length < 5_000) at.text.append(entities(page.substring(i, minOf(open, i + 5_000))))
            if (page.startsWith("<!--", open)) { i = page.indexOf("-->", open + 4).let { if (it < 0) page.length else it + 3 }; continue }
            val end = close(page, open)
            if (end < 0) break
            val inside = page.substring(open + 1, end)
            i = end + 1
            if (inside.startsWith("/")) {
                val tag = inside.substring(1).trim().lowercase()
                var up: Node? = at; var steps = 0
                while (up != null && up.tag != tag) { up = up.up; steps++ }
                // An end with no beginning is ignored.
                if (up?.up != null) { at = up.up!!; depth -= steps + 1 }
                continue
            }
            val tag = inside.takeWhile { it.isLetterOrDigit() || it == '-' }.lowercase()
            if (tag.isEmpty()) continue
            if (tag in skipped) { i = page.indexOf("</$tag", i, ignoreCase = true).let { if (it < 0) page.length else page.indexOf('>', it).let { e -> if (e < 0) page.length else e + 1 } }; continue }
            closes[tag]?.let { stops ->
                var up: Node? = at; var steps = 0
                while (up != null && up.tag != tag && up.tag !in stops) { up = up.up; steps++ }
                if (up != null && up.tag == tag && up.up != null) { at = up.up!!; depth -= steps + 1 }
            }
            val attributes = LinkedHashMap<String, String>()
            for (m in attribute.findAll(inside, tag.length)) { if (attributes.size >= 40) break; attributes.putIfAbsent(m.groupValues[1].lowercase(), m.groupValues[2] + m.groupValues[3] + m.groupValues[4]) }
            val n = Node(tag, attributes, at)
            at.children += n; made++
            if (tag !in alone && !inside.endsWith("/") && depth < 200) { at = n; depth++ }
        }
        return root
    }

    /** The `>` of the tag opened at [from]: not one inside quotes. */
    private fun close(page: String, from: Int): Int {
        var quote = ' '
        for (i in from + 1 until minOf(page.length, from + 20_000)) {
            val c = page[i]
            if (quote != ' ') { if (c == quote) quote = ' ' } else if ((c == '"' || c == '\'') && page[i - 1] == '=') quote = c else if (c == '>') return i
        }
        return -1
    }

    private val entity = Regex("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));")
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
    private fun entities(t: String): String = if ('&' !in t) t else entity.replace(t) { m ->
        val (dec, hex, name) = m.destructured
        named[name] ?: (dec.toIntOrNull() ?: hex.toIntOrNull(16))?.takeIf { it in 0x20..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: m.value
    }

    private const val DEPTH = 60
    private const val LISTS = 60
    private const val NODES = 120_000
}
