@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlinx.cinterop.useContents
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMatchingAnchored
import platform.Foundation.NSMatchingWithTransparentBounds
import platform.Foundation.NSMatchingWithoutAnchoringBounds
import platform.Foundation.NSNotFound
import platform.Foundation.NSRegularExpression
import platform.Foundation.NSRegularExpressionAllowCommentsAndWhitespace
import platform.Foundation.NSRegularExpressionAnchorsMatchLines
import platform.Foundation.NSRegularExpressionCaseInsensitive
import platform.Foundation.NSRegularExpressionDotMatchesLineSeparators
import platform.Foundation.NSRegularExpressionOptions
import platform.Foundation.NSRegularExpressionUseUnixLineSeparators
import platform.Foundation.NSTextCheckingResult
import platform.Foundation.firstMatchInString
import platform.Foundation.matchesInString
import platform.Foundation.numberOfRanges
import platform.Foundation.rangeAtIndex
import platform.Foundation.rangeWithName

/**
 * The phone's own patterns: ICU, which is what Android has too, where Kotlin/Native reads them by itself, many times slower
 * and one call inside another for each piece of a long text. Named as Kotlin's in every file of the engine (src/preludio),
 * with what the engine asks of it. A pattern ICU does not take is left to Kotlin's.
 */
class Regex private constructor(val pattern: String, val options: Set<RegexOption>, private val own: NSRegularExpression?) {
    constructor(pattern: String) : this(pattern, emptySet())
    constructor(pattern: String, option: RegexOption) : this(pattern, setOf(option))
    constructor(pattern: String, options: Set<RegexOption>) : this(pattern, options, made(pattern, options))

    private val plain = if (own == null) kotlin.text.Regex(pattern, options) else null
    /** The same, for a text that has to be it from one end to the other. */
    private val whole by lazy(LazyThreadSafetyMode.PUBLICATION) { made("\\A(?:$pattern)\\z", options) }

    fun find(input: CharSequence, startIndex: Int = 0): MatchResult? {
        if (own == null) return plain!!.find(input, startIndex)
        if (startIndex < 0 || startIndex > input.length) throw IndexOutOfBoundsException("Start index out of bounds: $startIndex, input length: ${input.length}")
        val text = input.toString()
        return own.firstMatchInString(text, HERE, NSMakeRange(startIndex.toULong(), (text.length - startIndex).toULong()))?.let { Match(text, it) }
    }
    fun findAll(input: CharSequence, startIndex: Int = 0): Sequence<MatchResult> {
        if (own == null) return plain!!.findAll(input, startIndex)
        if (startIndex < 0 || startIndex > input.length) throw IndexOutOfBoundsException("Start index out of bounds: $startIndex, input length: ${input.length}")
        // All at once: the text is handed over to ICU a single time, however long it is.
        return Sequence { all(input.toString(), startIndex).iterator() }
    }
    private fun all(text: String, from: Int = 0): List<Match> = own!!.matchesInString(text, HERE, NSMakeRange(from.toULong(), (text.length - from).toULong())).map { Match(text, it as NSTextCheckingResult) }

    fun containsMatchIn(input: CharSequence): Boolean = find(input) != null
    fun matchEntire(input: CharSequence): MatchResult? {
        val w = whole
        if (own == null || w == null) return (plain ?: kotlin.text.Regex(pattern, options)).matchEntire(input)
        val text = input.toString()
        return w.firstMatchInString(text, HERE, NSMakeRange(0u, text.length.toULong()))?.let { Match(text, it) }
    }
    fun matches(input: CharSequence): Boolean = matchEntire(input) != null
    /** Beginning at [index] and nowhere else. */
    fun matchAt(input: CharSequence, index: Int): MatchResult? {
        if (own == null) return plain!!.matchAt(input, index)
        if (index < 0 || index > input.length) throw IndexOutOfBoundsException("index out of bounds: $index, input length: ${input.length}")
        val text = input.toString()
        return own.firstMatchInString(text, HERE or NSMatchingAnchored, NSMakeRange(index.toULong(), (text.length - index).toULong()))?.let { Match(text, it) }
    }
    fun matchesAt(input: CharSequence, index: Int): Boolean = matchAt(input, index) != null

    fun replace(input: CharSequence, transform: (MatchResult) -> CharSequence): String {
        if (own == null) return plain!!.replace(input, transform)
        val text = input.toString(); val found = all(text)
        if (found.isEmpty()) return text
        return buildString(text.length) {
            var at = 0
            for (m in found) { append(text, at, m.range.first); append(transform(m)); at = m.range.last + 1 }
            append(text, at, text.length)
        }
    }
    fun replace(input: CharSequence, replacement: String): String =
        if (own == null) plain!!.replace(input, replacement)
        else if ('$' !in replacement && '\\' !in replacement) replace(input) { replacement }
        else replace(input) { filled(replacement, it) }
    fun replaceFirst(input: CharSequence, replacement: String): String {
        val m = find(input) ?: return input.toString()
        return input.substring(0, m.range.first) + filled(replacement, m) + input.substring(m.range.last + 1)
    }
    fun split(input: CharSequence, limit: Int = 0): List<String> {
        if (own == null) return plain!!.split(input, limit)
        val text = input.toString(); val parts = ArrayList<String>(); var at = 0
        for (m in all(text)) {
            if (limit > 0 && parts.size == limit - 1) break
            parts += text.substring(at, m.range.first); at = m.range.last + 1
        }
        return parts.apply { add(text.substring(at)) }
    }
    fun splitToSequence(input: CharSequence, limit: Int = 0): Sequence<String> = split(input, limit).asSequence()
    override fun toString(): String = pattern

    /** "$1", "${name}" and "\$" of a replacement, as Kotlin reads them: a number takes as many digits as there are such groups. */
    private fun filled(replacement: String, m: MatchResult): String = buildString {
        var i = 0
        while (i < replacement.length) {
            val c = replacement[i++]
            when {
                c == '\\' -> { if (i == replacement.length) throw IllegalArgumentException("The Char to be escaped is missing"); append(replacement[i++]) }
                c != '$' -> append(c)
                i == replacement.length -> throw IllegalArgumentException("Capturing group index is missing")
                replacement[i] == '{' -> {
                    val end = replacement.indexOf('}', i); if (end < 0) throw IllegalArgumentException("Named capturing group reference should have a non-empty name")
                    append((m.groups as MatchNamedGroupCollection)[replacement.substring(i + 1, end)]?.value.orEmpty()); i = end + 1
                }
                !replacement[i].isDigit() -> throw IllegalArgumentException("Invalid capturing group reference")
                else -> {
                    var n = replacement[i++].digitToInt()
                    if (n >= m.groups.size) throw IndexOutOfBoundsException("Group with index $n does not exist")
                    while (i < replacement.length && replacement[i].isDigit() && n * 10 + replacement[i].digitToInt() < m.groups.size) n = n * 10 + replacement[i++].digitToInt()
                    append(m.groups[n]?.value.orEmpty())
                }
            }
        }
    }

    private inner class Match(private val text: String, private val found: NSTextCheckingResult) : MatchResult {
        override val range: IntRange = found.range.useContents { location.toInt() until (location + length).toInt() }
        override val value: String get() = text.substring(range)
        private fun group(at: kotlinx.cinterop.CValue<platform.Foundation.NSRange>): MatchGroup? = at.useContents {
            if (location == NSNotFound.toULong()) null else (location.toInt() until (location + length).toInt()).let { MatchGroup(text.substring(it), it) }
        }
        override val groups: MatchGroupCollection = object : AbstractCollection<MatchGroup?>(), MatchNamedGroupCollection {
            override val size: Int get() = found.numberOfRanges.toInt()
            override fun get(index: Int): MatchGroup? = if (index in 0 until size) group(found.rangeAtIndex(index.toULong())) else throw IndexOutOfBoundsException("No group $index")
            override fun get(name: String): MatchGroup? =
                if ("(?<$name>" in pattern) group(found.rangeWithName(name)) else throw IllegalArgumentException("No group with name <$name>")
            override fun iterator(): Iterator<MatchGroup?> = (0 until size).asSequence().map { get(it) }.iterator()
        }
        override val groupValues: List<String> by lazy(LazyThreadSafetyMode.NONE) { List(groups.size) { groups[it]?.value.orEmpty() } }
        override fun next(): MatchResult? = (range.last + 1 + if (range.isEmpty()) 1 else 0).let { if (it > text.length) null else find(text, it) }
    }

    companion object {
        /** From the middle of a text a pattern still sees what comes before, and "^" is only its real start. */
        private val HERE = NSMatchingWithTransparentBounds or NSMatchingWithoutAnchoringBounds
        private fun made(pattern: String, options: Set<RegexOption>): NSRegularExpression? {
            var o: NSRegularExpressionOptions = 0u
            for (x in options) o = o or when (x) {
                RegexOption.IGNORE_CASE -> NSRegularExpressionCaseInsensitive
                RegexOption.MULTILINE -> NSRegularExpressionAnchorsMatchLines
                RegexOption.DOT_MATCHES_ALL -> NSRegularExpressionDotMatchesLineSeparators
                RegexOption.COMMENTS -> NSRegularExpressionAllowCommentsAndWhitespace
                RegexOption.UNIX_LINES -> NSRegularExpressionUseUnixLineSeparators
                else -> return null
            }
            return NSRegularExpression.regularExpressionWithPattern(pattern, o, null)
        }
        fun escape(literal: String): String = kotlin.text.Regex.escape(literal)
        fun escapeReplacement(literal: String): String = kotlin.text.Regex.escapeReplacement(literal)
        fun fromLiteral(literal: String): Regex = Regex(escape(literal))
    }
}
