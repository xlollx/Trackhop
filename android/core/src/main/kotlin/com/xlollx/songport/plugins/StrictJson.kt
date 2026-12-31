package com.xlollx.songport.plugins

import kotlinx.serialization.json.JsonElement

/**
 * JSON as the plugin registry accepts it (the same set Python's `json` module and the registry's
 * schema accept): strict syntax, no key twice in one object. The kotlinx parser, even when not
 * lenient, lets a few things through that other readers refuse (an unquoted `NaN` or word as a
 * value); a second pass over the text ([problem]) refuses those, a comma before a closing bracket,
 * and repeated keys: two readers of `{"play": false, "play": true}` may each keep a different one, and
 * the registry's checks and the app must agree on what a manifest says.
 */
object StrictJson {
    class Invalid(message: String) : IllegalArgumentException(message)

    private val number = Regex("""-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?""")

    /** Objects and arrays inside one another: far more than any answer or manifest needs, far less than a stack holds. */
    const val MAX_DEPTH = 64

    /** Values in one text: over twice what the largest page of tracks or plugin list has. A short text of tiny values would fill the memory. */
    const val MAX_VALUES = 150_000
    private const val MAX_ANSWER_VALUES = 400_000

    /** [text] parsed, or [Invalid]. */
    fun parse(text: String): JsonElement {
        val element = parsed(text, MAX_VALUES)
        problem(text)?.let { throw Invalid(it) }
        return element
    }

    /** What a site's own program answers its own page: as [parse], but a key written twice is that site's affair, and its lists are longer. */
    fun answer(text: String): JsonElement = parsed(text, MAX_ANSWER_VALUES)

    private fun parsed(text: String, most: Int): JsonElement {
        tooMuch(text, most)?.let { throw Invalid("not valid here: $it") }
        return try {
            PluginManifests.strict.parseToJsonElement(text)
        } catch (e: Exception) {
            throw Invalid("not valid JSON: ${e.message?.lineSequence()?.firstOrNull()?.take(200)}")
        }
    }

    /** What is too much in [text] to be parsed at all, or null. */
    private fun tooMuch(text: String, most: Int): String? {
        var depth = 0
        var values = 1
        var inString = false
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '\\' -> if (inString) i++
                '"' -> inString = !inString
                '{', '[' -> if (!inString) { values++; if (++depth > MAX_DEPTH) return "nested more than $MAX_DEPTH levels deep" }
                '}', ']' -> if (!inString) depth--
                ',' -> if (!inString) values++
            }
            if (values > most) return "more than $most values"
            i++
        }
        return null
    }

    /** The first key written twice in the same object of [text] (already valid JSON), or null. */
    internal fun firstDuplicateKey(text: String): String? = scan(text).duplicate

    /** Whether [text] has a comma right before a closing `}` or `]`. */
    internal fun trailingComma(text: String): Boolean = scan(text).trailingComma

    /** What the kotlinx parser accepted in [text] that strict JSON does not, or null. */
    internal fun problem(text: String): String? {
        val s = scan(text)
        return when {
            s.duplicate != null -> "the key \"${s.duplicate.take(40)}\" appears twice in one object"
            s.trailingComma -> "not valid JSON: a comma before a closing bracket"
            s.badLiteral != null -> "not valid JSON: \"${s.badLiteral.take(20)}\" is not a value (strings need quotes)"
            else -> null
        }
    }

    private class Scan(val duplicate: String?, val trailingComma: Boolean, val badLiteral: String?)

    /** One pass outside the strings: repeated keys per object, commas before a closing bracket, words that are not true, false, null or a number. */
    private fun scan(text: String): Scan {
        // One entry per open object or array: the keys seen so far (null for an array), and whether a key comes next.
        val keys = ArrayList<MutableSet<String>?>()
        val expectKey = ArrayList<Boolean>()
        var last = ' '
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '"' -> {
                    val (value, end) = readString(text, i)
                    val set = keys.lastOrNull()
                    if (set != null && expectKey.last() && !set.add(value)) return Scan(value, false, null)
                    i = end
                    last = '"'
                    continue
                }
                ch == '{' -> { keys.add(HashSet()); expectKey.add(true) }
                ch == '[' -> { keys.add(null); expectKey.add(false) }
                ch == '}' || ch == ']' -> {
                    if (last == ',') return Scan(null, true, null)
                    if (keys.isNotEmpty()) { keys.removeAt(keys.lastIndex); expectKey.removeAt(expectKey.lastIndex) }
                }
                ch == ',' -> if (keys.isNotEmpty() && keys.last() != null) expectKey[expectKey.lastIndex] = true
                ch == ':' -> if (expectKey.isNotEmpty()) expectKey[expectKey.lastIndex] = false
                !ch.isWhitespace() -> {
                    // A bare word: the whole run up to the next structural character or space.
                    var end = i
                    while (end < text.length && text[end] !in ",:{}[]\"" && !text[end].isWhitespace()) end++
                    val word = text.substring(i, end)
                    if (word != "true" && word != "false" && word != "null" && !number.matches(word)) return Scan(null, false, word)
                    i = end
                    last = 'w'
                    continue
                }
            }
            if (!ch.isWhitespace()) last = ch
            i++
        }
        return Scan(null, false, null)
    }

    /** The string starting at the quote at [start], decoded, and the index after its closing quote. */
    private fun readString(text: String, start: Int): Pair<String, Int> {
        val out = StringBuilder()
        var i = start + 1
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '"' -> return out.toString() to i + 1
                ch == '\\' && i + 1 < text.length -> {
                    when (val e = text[i + 1]) {
                        'u' -> {
                            out.append(text.substring(i + 2, minOf(i + 6, text.length)).toIntOrNull(16)?.toChar() ?: '?')
                            i += 6
                            continue
                        }
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        else -> out.append(e)
                    }
                    i += 2
                    continue
                }
                else -> out.append(ch)
            }
            i++
        }
        return out.toString() to i
    }
}
