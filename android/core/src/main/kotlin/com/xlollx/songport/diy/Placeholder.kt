package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder

/**
 * What a call has instead of a value that changes. The list is closed, and nothing is worked out from one: `{offset}`,
 * `{page}`, `{cursor}`, `{ids}` (the codes a [Details] call asks for), `{playlist.<field>}` (a field its row gives) and `{me.1}` to `{me.9}`. `{query}`, `{name}` and `{track.<field>}` are kept
 * for searching and writing: reading has nothing to put there, and a recipe with one is refused.
 *
 * In an address every brace is a placeholder's. In the text of a body a text that is one and nothing else, and the ones with a dot
 * anywhere: a GraphQL query is full of braces, and says `pageInfo{cursor}` for its own ends. Where such a text holds JSON,
 * `:{offset}` and `:{page}` after their colon too, and `"{cursor}"` with its quotes, which on the first page becomes null
 * (in an address `%22{cursor}%22`); `"{ids}"` and `%22{ids}%22` become a list of texts, `"{ids#}"` one of numbers.
 */
internal sealed interface Placeholder {
    data object Offset : Placeholder
    data object Page : Placeholder
    data object Cursor : Placeholder
    data object Ids : Placeholder
    data class OfPlaylist(val field: RowField) : Placeholder
    data class Me(val number: Int) : Placeholder

    /** [alone]: a whole parameter or a whole text. [number]: written with the #. */
    class Use(val placeholder: Placeholder, val alone: Boolean, val number: Boolean)

    /** What goes in the placeholders of one call. [cursor]: null on the first page. */
    class Values(
        val offset: Int = 0, val page: Int = 0, val cursor: String? = null, val playlist: Map<RowField, String> = emptyMap(), val local: Map<String, String> = emptyMap(),
        val ids: List<String> = emptyList(), val join: Details.Join = Details.Join.COMMA,
    ) {
        fun of(p: Placeholder): String? = when (p) {
            Offset -> offset.toString()
            Page -> page.toString()
            Cursor -> cursor
            // One code with the separator in it would be read as two.
            Ids -> ids.also { l -> if (l.any { join.key in it }) throw RecipeException(RecipeException.Kind.CHANGED, "a code that cannot be put beside others") }.joinToString(join.key)
            is OfPlaylist -> playlist[p.field] ?: throw RecipeException(RecipeException.Kind.CHANGED, "the playlist's ${p.field.key} is not known")
            is Me -> local["me.${p.number}"]
        }
    }

    companion object {
        val ME = Regex("me\\.[1-9]")
        private val ANY = Regex("""\{([^{}]*)\}""")
        /** In a body's text: with a dot, a name of ours; without, only where JSON has a value. */
        private val INSIDE = Regex("""\{((?:playlist|track|me)\.[^{}]*)\}|(?<=:)\{(offset|page)\}|"\{(cursor|ids#?)\}"""")
        /** In an address, with the quotes around it where it is a text of JSON. */
        private val IN_ADDRESS = Regex("""(%22)?\{([^{}]*)\}(%22)?""")
        private val WHOLE = Regex("""\{([A-Za-z0-9_.#]+)\}""")

        /** [name]: what is between the braces, without the #. */
        private fun of(name: String): Placeholder? = when {
            name == "offset" -> Offset
            name == "page" -> Page
            name == "cursor" -> Cursor
            name == "ids" -> Ids
            ME.matches(name) -> Me(name.last() - '0')
            name.startsWith("playlist.") -> RowField.of(name.removePrefix("playlist."))?.takeIf { it.ofPlaylist }?.let(::OfPlaylist)
            else -> null
        }

        fun any(text: String): Boolean = '{' in text || '}' in text

        /** An address with every placeholder as "X", which no name of a site has in it; null when a brace is no placeholder's. */
        fun outlined(url: String): String? {
            if (ANY.findAll(url).any { of(it.groupValues[1]) == null }) return null
            return ANY.replace(url, "X").takeUnless(::any)
        }

        /** The placeholders of [q]; null when it has one that does not exist. */
        fun used(q: CallTemplate): List<Use>? {
            val out = ArrayList<Use>()
            for (m in ANY.findAll(q.url)) {
                val before = q.url.take(m.range.first); val after = q.url.substring(m.range.last + 1)
                val whole = '?' in before && (before.endsWith('=') && (after.isEmpty() || after.startsWith('&')) || before.endsWith("%22") && after.startsWith("%22"))
                out += Use(of(m.groupValues[1]) ?: return null, whole, number = false)
            }
            fun text(t: String, json: Boolean): Boolean {
                val whole = WHOLE.matchEntire(t)?.groupValues?.get(1)
                if (whole != null) {
                    val number = json && whole.endsWith("#")
                    val p = of(if (number) whole.dropLast(1) else whole) ?: return false
                    if (number && p !is OfPlaylist && p !is Me && p != Ids) return false
                    out += Use(p, alone = true, number)
                } else for (m in INSIDE.findAll(t)) out += Use(of(if (m.groups[3] != null) m.name.removeSuffix("#") else m.name) ?: return false, alone = m.groups[3] != null, number = m.name.endsWith("#"))
                return true
            }
            fun inside(e: JsonElement): Boolean = when (e) {
                is JsonObject -> e.values.all(::inside)
                is JsonArray -> e.all(::inside)
                is JsonPrimitive -> !e.isString || text(e.content, json = true)
            }
            if (q.json != null && !inside(q.json) || q.form != null && !q.form.values.all { text(it, json = false) }) return null
            return out
        }

        /** Whether every `{ids}` of [q] is a whole parameter of its address: the only place where it can be written once for each code. */
        fun repeats(q: CallTemplate): Boolean = "{ids}" !in q.url.substringBefore('?') &&
            q.url.substringAfter('?', "").split('&').filter { "{ids}" in it }.let { l -> l.isNotEmpty() && l.all { it.substringAfter('=', "") == "{ids}" } }

        fun url(template: String, v: Values): String {
            fun filled(t: String) = IN_ADDRESS.replace(t) { m ->
                val quoted = m.groups[1] != null && m.groups[3] != null
                val p = of(m.groupValues[2])!!
                if (quoted && p == Ids) return@replace encoded(texts(v.ids).toString())
                val said = v.of(p)
                if (quoted) said?.let { "%22" + encoded(inJson(it)) + "%22" } ?: "null" else m.groupValues[1] + encoded(said.orEmpty()) + m.groupValues[3]
            }
            val path = filled(template.substringBefore('?'))
            val url = if ('?' !in template) path else path + template.substringAfter('?').split('&')
                .flatMap { t -> if (v.join == Details.Join.REPEAT && t.substringAfter('=', "") == "{ids}") v.ids.map { t.substringBefore('=') + "=" + encoded(it) } else listOf(filled(t)).filter { v.cursor != null || t.substringAfter('=', "") != "{cursor}" } }
                .joinToString("&", "?")
            // An id of dots would go up to another part of the site.
            if (!plainPath(url)) throw RecipeException(RecipeException.Kind.CHANGED, "an id that is no part of an address")
            return url
        }

        fun json(e: JsonElement, v: Values): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.mapValues { json(it.value, v) })
            is JsonArray -> JsonArray(e.map { json(it, v) })
            is JsonPrimitive -> if (!e.isString) e else {
                val whole = WHOLE.matchEntire(e.content)?.groupValues?.get(1)
                val p = whole?.let { of(it.removeSuffix("#")) }
                when {
                    p == null -> JsonPrimitive(text(e.content, v))
                    p == Ids -> if (whole.endsWith("#")) numbers(v.ids) else texts(v.ids)
                    p == Offset || p == Page || whole.endsWith("#") -> number(v.of(p))
                    else -> v.of(p)?.let(::JsonPrimitive) ?: JsonNull
                }
            }
        }

        private fun number(s: String?) = s?.takeIf { NUMBER.matches(it) }?.let { JsonPrimitive(it.toLong()) } ?: throw RecipeException(RecipeException.Kind.CHANGED, "an id that is no longer a number")
        private fun texts(ids: List<String>) = JsonArray(ids.map(::JsonPrimitive))
        private fun numbers(ids: List<String>) = JsonArray(ids.map(::number))

        fun form(f: Map<String, String>, v: Values): Map<String, String> =
            f.filterValues { v.cursor != null || it != "{cursor}" }.mapValues { (_, t) -> WHOLE.matchEntire(t)?.let { of(it.groupValues[1]) }?.let { v.of(it).orEmpty() } ?: text(t, v) }

        /** The placeholder's name: only one of [INSIDE]'s groups is there. */
        private val MatchResult.name: String get() = groupValues.drop(1).first { it.isNotEmpty() }

        private fun text(t: String, v: Values): String = INSIDE.replace(t) { m ->
            if (m.name.startsWith("ids")) return@replace (if (m.name.endsWith("#")) numbers(v.ids) else texts(v.ids)).toString()
            val said = v.of(of(m.name)!!)
            when {
                m.groups[3] != null -> said?.let { "\"" + inJson(it) + "\"" } ?: "null"
                t.getOrNull(m.range.first - 1) == '"' && t.getOrNull(m.range.last + 1) == '"' -> inJson(said.orEmpty())
                else -> said.orEmpty()
            }
        }

        /** [s] between the quotes of a JSON text. */
        private fun inJson(s: String): String = JsonPrimitive(s).toString().let { it.substring(1, it.length - 1) }

        /** Whether no part of [url]'s path is "." or "..", however written. */
        fun plainPath(url: String): Boolean = url.substringAfter("://").substringBefore('#').substringBefore('?').split('/').drop(1)
            .none { s -> s.replace("%2e", ".", ignoreCase = true).let { it == "." || it == ".." } }

        private val NUMBER = Regex("-?[0-9]{1,18}")

        /** Everything but the characters that mean nothing in an address. */
        fun encoded(s: String): String = buildString {
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c) else append('%').append(HEX[b.toInt() shr 4 and 15]).append(HEX[b.toInt() and 15])
            }
        }

        private const val HEX = "0123456789ABCDEF"

        /** The value of [name] in the query of [url], for a cursor that comes inside a whole address; null when it has none. */
        fun parameter(url: String, name: String): String? = url.substringBefore('#').substringAfter('?', "").split('&')
            .firstOrNull { it.substringBefore('=') == name && '=' in it }?.substringAfter('=')?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    }
}
