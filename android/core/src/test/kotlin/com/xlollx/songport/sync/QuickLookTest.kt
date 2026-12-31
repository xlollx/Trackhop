package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** Before a pattern [Matcher] looks for the word it needs: the answers are those of the pattern alone, whatever the titles. */
class QuickLookTest {
    private val part = Regex("""\bpart (\d+)\b""")
    private val trailing = Regex("""^(.+) (\d+|[ivxlc]+)$""")
    private val words = listOf("part", "part 4", "part 12", "apart 3", "part iv", "parts 2", "iii", "7", "1 5", "x", "love", "magnetic", "fields", "", "الجزء", "٤", "part ٤", "歌", "no")
    private fun titles(n: Int) = Random(7).let { r -> List(n) { List(1 + r.nextInt(4)) { words[r.nextInt(words.size)] }.joinToString(" ") } }

    private fun asPart(t: String, other: String): String {
        if (part.containsMatchIn(t)) return t
        val p = part.find(other) ?: return t
        val m = trailing.matchEntire(t) ?: return t
        if (m.groupValues[1] != other.substring(0, p.range.first).trim()) return t
        return m.groupValues[1] + " part " + (m.groupValues[2].toIntOrNull() ?: Matcher.roman(m.groupValues[2]) ?: return t)
    }

    @Test fun aPartAndTheNumbersOfATitle() {
        val all = titles(400)
        for (a in all) {
            assertEquals(a, a.split(' ').filter { w -> w.isNotEmpty() && w.all { it.isDigit() } }.toSet(), Matcher.numbers(a))
            for (b in all.take(120)) assertEquals("$a | $b", asPart(a, b), Matcher.asPart(a, b))
        }
    }

    @Test fun oneNameIsItself() {
        for (a in listOf("a", "ab", "a b", "abba", "abba topic", "abba official", " ", "", "歌手")) assertEquals(a, a.replace(" ", "").length >= 2, Matcher.sameName(a, a))
    }
}
