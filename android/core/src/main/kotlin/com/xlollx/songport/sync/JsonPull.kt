package com.xlollx.songport.sync

import java.io.Reader

/** A [Reader] a character at a time without its lock, which costs more than the reading in a file of hundreds of MB. */
internal class Chars(private val r: Reader) {
    private val buffer = CharArray(16 * 1024); private var at = 0; private var size = 0
    /** The next character, -1 at the end. */
    fun read(): Int {
        if (at == size) { size = r.read(buffer).coerceAtLeast(0); at = 0; if (size == 0) return -1 }
        return buffer[at++].code
    }
}

/**
 * JSON read from a stream piece by piece: what is not asked for is passed over without being held, however
 * long or deep. [obj] and [arr] hand each piece to a block, which must take it with one of the calls here.
 */
internal class JsonPull(private val r: Chars) {
    class Broken : Exception("broken JSON")

    /** The character read and not taken yet; [NONE] when there is none, -1 at the end. */
    private var held = NONE

    private fun next(): Int = if (held != NONE) held.also { held = NONE } else r.read()

    /** What comes next after any blanks, not taken. */
    private fun peek(): Int {
        while (true) {
            if (held == NONE) held = r.read()
            if (held == ' '.code || held == '\n'.code || held == '\r'.code || held == '\t'.code || held == 0xFEFF) held = NONE else return held
        }
    }

    /** True, and taken, when [c] comes next. */
    private fun ate(c: Char): Boolean = (peek() == c.code).also { if (it) held = NONE }
    private fun need(c: Char) { if (!ate(c)) throw Broken() }

    fun isArray(): Boolean = peek() == '['.code
    fun isObject(): Boolean = peek() == '{'.code

    /** Each key of an object, its value still to be taken. Anything else is passed over. */
    fun obj(each: (String) -> Unit) {
        if (!isObject()) return skip()
        need('{')
        if (ate('}')) return
        do { val k = string(200); need(':'); each(k) } while (ate(','))
        need('}')
    }

    /** Each piece of a list, still to be taken. Anything else is passed over. */
    fun arr(each: () -> Unit) {
        if (!isArray()) return skip()
        need('[')
        if (ate(']')) return
        do each() while (ate(','))
        need(']')
    }

    /** A string or a number, cut at [max] characters; "" for true, false, null, a list or an object, passed over. */
    fun scalar(max: Int): String = when (peek()) {
        '"'.code -> string(max)
        '['.code, '{'.code -> { skip(); "" }
        else -> bare(max).takeIf { it.first() == '-' || it.first() in '0'..'9' }.orEmpty()
    }

    /** Passes over what comes next, whatever its size and depth: nothing is held, and nothing here calls itself. */
    fun skip() {
        var depth = 0
        do {
            when (peek()) {
                '"'.code -> string(0)
                '{'.code, '['.code -> { held = NONE; depth++ }
                '}'.code, ']'.code -> { held = NONE; depth-- }
                ','.code, ':'.code -> held = NONE
                else -> bare(1)
            }
            if (depth < 0) throw Broken()
        } while (depth > 0)
    }

    /** A number or a word, up to what ends it. */
    private fun bare(max: Int): String {
        val sb = StringBuilder()
        while (true) {
            val c = next()
            if (c < 0 || c.toChar() in ",:{}[]\" \n\r\t") { held = c; break }
            if (sb.length < max) sb.append(c.toChar())
        }
        return sb.toString().ifEmpty { throw Broken() }
    }

    private fun string(max: Int): String {
        need('"')
        val sb = StringBuilder()
        while (true) {
            var c = next()
            if (c < 0) throw Broken()
            if (c == '"'.code) return sb.toString()
            if (c == '\\'.code) c = when (val e = next()) {
                -1 -> throw Broken()
                'n'.code, 'r'.code -> '\n'.code
                't'.code, 'b'.code, 'f'.code -> ' '.code
                'u'.code -> { var v = 0; repeat(4) { val d = Character.digit(next(), 16); if (d < 0) throw Broken(); v = v * 16 + d }; v }
                else -> e
            }
            if (sb.length < max) sb.append(c.toChar())
        }
    }

    private companion object { const val NONE = -2 }
}
