package com.xlollx.songport.diy

import com.xlollx.songport.net.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Where in an answer a list was: the answer itself, or data a web page carries for its own script. */
enum class FoundIn {
    /** The answer is the data: what a recipe reads. */
    ANSWER,

    /** A block of data inside a page (`application/ld+json`, `__NEXT_DATA__`, the page's first state). */
    PAGE_DATA,

    /** Repeated rows of the page itself: less safe, a new look of the site changes them. */
    PAGE_ROWS,
}

/** The data in an answer. Never more than [RecipeLimits.ANSWER_BYTES] characters are looked at. */
internal object PageData {
    class Block(val data: JsonElement, val where: FoundIn, /** The script's id, `ld+json`, or the name it is given to. */ val name: String)

    private const val BLOCKS = 40
    private const val DEPTH = 100
    // Every bracket escaped: Android's engine refuses a bare one, where the desktop's takes it.
    private val prefix = Regex("""^\s*(\)\]\}'\s*,?|for\s*\(;;\);|while\s*\(1\);|/\*\*/)\s*""")
    private val call = Regex("""^\s*(?:/\*.*?\*/)?\s*[A-Za-z_$][\w.$]*\s*\(""")

    fun isPage(c: Captured): Boolean = c.contentType?.contains("html", true) == true && c.answer?.trimStart()?.startsWith("<") == true

    /** Whether the answer is something no text reader can read: sound, pictures, packed data. */
    fun isPacked(c: Captured): Boolean {
        val type = c.contentType.orEmpty().lowercase()
        if ("protobuf" in type || "grpc" in type || "msgpack" in type || "octet-stream" in type || "x-thrift" in type) return true
        val a = c.answer ?: return false
        return a.length > 200 && a.take(400).count { it.code < 9 || it == '\uFFFD' } > 8
    }

    fun of(c: Captured): List<Block> {
        val text = c.answer ?: return emptyList()
        if (text.isBlank() || text.length > RecipeLimits.ANSWER_BYTES) return emptyList()
        if (isPage(c)) return inPage(text)
        return json(unwrapped(text))?.let { listOf(Block(it, FoundIn.ANSWER, "")) + drawn(it) } ?: emptyList()
    }

    /** Pieces of a page sent as a text inside the data (`{"html": "<table>…"}`). */
    private fun drawn(e: JsonElement): List<Block> {
        val out = ArrayList<Block>()
        fun walk(e: JsonElement, name: String, depth: Int) {
            if (depth > 6 || out.size >= 3) return
            when (e) {
                is JsonObject -> e.forEach { (k, v) -> walk(v, k, depth + 1) }
                is JsonArray -> if (e.size <= 20) e.forEach { walk(it, name, depth + 1) }
                is JsonPrimitive -> if (e.isString && e.content.length > 400 && e.content.trimStart().startsWith("<")) HtmlRows.of(e.content).takeIf { it.isNotEmpty() }?.let { out += Block(it, FoundIn.PAGE_ROWS, name) }
            }
        }
        walk(e, "", 0)
        return out
    }

    private fun unwrapped(text: String): String {
        var t = text.trim().removePrefix("\uFEFF")
        prefix.find(t)?.let { t = t.substring(it.range.last + 1) }
        if (!t.startsWith("{") && !t.startsWith("[")) call.find(t)?.let { m -> t = t.substring(m.range.last + 1).trimEnd().trimEnd(';').trimEnd().removeSuffix(")") }
        return t.trim()
    }

    /** [text] as JSON when it is an object or a list no deeper than a stack holds. */
    private fun json(text: String): JsonElement? {
        if (!text.startsWith("{") && !text.startsWith("[")) return null
        var depth = 0; var quoted = false; var i = 0
        while (i < text.length) {
            when (text[i]) {
                '\\' -> if (quoted) i++
                '"' -> quoted = !quoted
                '{', '[' -> if (!quoted && ++depth > DEPTH) return null
                '}', ']' -> if (!quoted) depth--
            }
            i++
        }
        return runCatching { parseJson(text) }.getOrNull()?.takeIf { it is JsonObject || it is JsonArray }
    }

    private fun inPage(html: String): List<Block> {
        val out = ArrayList<Block>()
        val pushed = StringBuilder()
        var at = 0
        while (out.size < BLOCKS) {
            val open = html.indexOf("<script", at, ignoreCase = true).takeIf { it >= 0 } ?: break
            val start = html.indexOf('>', open).takeIf { it >= 0 }?.plus(1) ?: break
            val end = html.indexOf("</script", start, ignoreCase = true).takeIf { it >= 0 } ?: break
            at = end + 8
            val tag = html.substring(open, start)
            val body = html.substring(start, end).trim().removePrefix("<!--").removeSuffix("-->").trim()
            if (body.length < 60) continue
            when {
                "ld+json" in tag -> json(body)?.let { out += Block(it, FoundIn.PAGE_DATA, "ld+json") }
                "json" in tag -> json(body)?.let { out += Block(it, FoundIn.PAGE_DATA, attribute(tag, "id") ?: "json") }
                "__next_f.push" in body.take(80) -> json(balanced(body, body.indexOf("push(") + 5) ?: continue)?.let { a -> ((a as? JsonArray)?.getOrNull(1) as? JsonPrimitive)?.takeIf { it.isString }?.let { pushed.append(it.content) } }
                else -> out += assigned(body)
            }
        }
        // The pieces a page is sent in, one line for each: `1a:{...}`.
        for (piece in pieces(pushed)) { if (out.size >= BLOCKS) break; json(piece)?.let { out += Block(it, FoundIn.PAGE_DATA, "pieces") } }
        HtmlRows.of(html).takeIf { it.isNotEmpty() }?.let { out += Block(it, FoundIn.PAGE_ROWS, "rows") }
        return out
    }

    /** The long ones among `1a:{…}` and a line's end, `2b:T4f,` and a text as long as it says (in bytes), with nothing after it. */
    private fun pieces(all: CharSequence): List<String> {
        val out = ArrayList<String>()
        var at = 0
        while (at < all.length) {
            val colon = (at until minOf(at + 9, all.length)).firstOrNull { all[it] == ':' }
            val end = all.indexOf('\n', at).let { if (it < 0) all.length else it }
            if (colon == null || colon > end) { at = end + 1; continue }
            val comma = if (all.getOrNull(colon + 1) == 'T') all.indexOf(',', colon) else -1
            var bytes = if (comma in colon + 2..colon + 9) all.substring(colon + 2, comma).toIntOrNull(16) else null
            if (bytes == null) { if (end - colon > 200) out += all.substring(colon + 1, end).trim(); at = end + 1; continue }
            at = comma + 1
            while (bytes > 0 && at < all.length) { val c = all[at++].code; bytes -= if (c < 0x80) 1 else if (c < 0x800 || c in 0xD800..0xDFFF) 2 else 3 }
        }
        return out
    }

    private fun attribute(tag: String, name: String): String? = Regex("""\b$name\s*=\s*["']?([\w:.-]{1,80})""").find(tag)?.groupValues?.get(1)

    private val given = Regex("""(?:window\.|self\.|globalThis\.|var |let |const )?([A-Za-z_$][\w.$]{1,60}|window\[["'][\w-]{1,60}["']])\s*=\s*(JSON\.parse\(\s*)?(?=["'{\[])""")

    /** `window.__STATE__ = {...}` and `= JSON.parse("...")`, only where what is given is JSON as it stands. */
    private fun assigned(script: String): List<Block> {
        if (script.length > 3_000_000) return emptyList()
        val out = ArrayList<Block>()
        var from = 0; var tries = 0
        while (out.size < 5 && tries++ < 40) {
            val m = given.find(script, from) ?: break
            val i = m.range.last + 1
            from = i + 1
            if (m.groupValues[2].isNotEmpty()) {
                val text = literal(script, i) ?: continue
                json(text.trim())?.let { out += Block(it, FoundIn.PAGE_DATA, m.groupValues[1]); from = i + text.length }
            } else if (script[i] == '{' || script[i] == '[') {
                val b = balanced(script, i) ?: continue
                if (b.length > 200) json(b.replace(undefined, ":null"))?.let { out += Block(it, FoundIn.PAGE_DATA, m.groupValues[1]); from = i + b.length }
            }
        }
        return out
    }

    private val undefined = Regex(""":\s*undefined(?=\s*[,}])""")

    private fun balanced(s: String, start: Int): String? {
        var depth = 0; var quoted = false; var i = start
        while (i < s.length) {
            when (s[i]) {
                '\\' -> if (quoted) i++
                '"' -> quoted = !quoted
                '{', '[' -> if (!quoted) depth++
                '}', ']' -> if (!quoted && --depth == 0) return s.substring(start, i + 1)
            }
            i++
        }
        return null
    }

    /** A script's text between quotes, read. */
    private fun literal(s: String, start: Int): String? {
        val q = s[start]; if (q != '"' && q != '\'') return null
        val out = StringBuilder(); var i = start + 1
        while (i < s.length) {
            val c = s[i]
            if (c == q) return out.toString()
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[++i]) {
                    'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r'); 'b' -> out.append('\b')
                    'u' -> { out.append((s.substring(i + 1, minOf(i + 5, s.length)).toIntOrNull(16) ?: return null).toChar()); i += 4 }
                    'x' -> { out.append((s.substring(i + 1, minOf(i + 3, s.length)).toIntOrNull(16) ?: return null).toChar()); i += 2 }
                    else -> out.append(n)
                }
            } else out.append(c)
            i++
        }
        return null
    }
}
