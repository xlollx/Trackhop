package com.xlollx.songport.ios.prova

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone's own patterns (src/ios/Regex.kt) against Kotlin's: the same questions, the same answers. On Linux they are the same thing. */
class PatternsTest {
    private val texts = listOf(
        "", "a", "Song (feat. Björk) - Remastered 2011", "AC/DC; Earth, Wind & Fire、Perfume", "日本語の歌 👩🏽‍🎤 \"live\" & <b>ß</b>", "  two  spaces ", "line one\nline two\r\nline three",
        "a=1&b=2&c=", "2030-04-02T20:00:00+02:00", "aaa bbb aaa", "ÀÉÎ àéî İı", "<a href=\"/x?y=1&amp;z=2\">one</a><a href='/two'>two</a>", "\$1 and \\2", "x".repeat(300) + "y",
    )
    private val patterns = listOf(
        "a", "a*", "(a)|(b)", "\\b\\w+\\b", "\\s+", "(?i)[(\\[]\\s*feat\\.?\\s+([^)\\]]+)[)\\]]", "\\s*[,;、]\\s*|\\s+&\\s+", "^", "$", "(?m)^line", "(?<=a)b", "(?<!a)a", "([^=&]+)=([^&]*)",
        "(\\d{4})-(\\d{2})-(\\d{2})(?:T(\\d{2}):(\\d{2}))?", "[\\p{L}\\p{N}]+", "[^\\p{L}\\p{N}\\s]", "href=[\"']([^\"']*)[\"']", "(?s)line.*three", "(x+)+y", "\\Q$1\\E", "", "one|one\\b.*", "(?<first>a+) (?<second>b+)",
    )

    @Test fun theSameAnswersAsKotlins() {
        for (p in patterns) for (o in listOf(emptySet(), setOf(RegexOption.IGNORE_CASE))) {
            val ours = com.xlollx.songport.ios.Regex(p, o); val theirs = kotlin.text.Regex(p, o)
            for (t in texts) {
                val what = "$p $o on ${t.take(40)}"
                fun said(m: MatchResult?) = m?.let { it.range.toString() + it.groupValues + it.groups.map { g -> g?.range } }
                assertEquals(theirs.findAll(t).map(::said).toList(), ours.findAll(t).map(::said).toList(), what)
                assertEquals(theirs.containsMatchIn(t), ours.containsMatchIn(t), what)
                assertEquals(said(theirs.matchEntire(t)), said(ours.matchEntire(t)), what)
                assertEquals(theirs.matches(t), ours.matches(t), what)
                assertEquals(theirs.replace(t, "<$0>"), ours.replace(t, "<$0>"), what)
                assertEquals(theirs.replace(t) { it.value.uppercase() }, ours.replace(t) { it.value.uppercase() }, what)
                assertEquals(theirs.replaceFirst(t, "-"), ours.replaceFirst(t, "-"), what)
                for (limit in 0..2) assertEquals(theirs.split(t, limit), ours.split(t, limit), what)
                if (t.length > 3) {
                    assertEquals(said(theirs.find(t, 3)), said(ours.find(t, 3)), what)
                    for (i in 0..3) assertEquals(said(theirs.matchAt(t, i)), said(ours.matchAt(t, i)), what)
                }
                assertEquals(said(theirs.find(t)?.next()), said(ours.find(t)?.next()), what)
            }
        }
    }

    @Test fun groupsByNameAndByNumber() {
        val r = com.xlollx.songport.ios.Regex("(?<first>a+) (?<second>b+)?")
        val m = r.find("xx aaa bb")!!
        assertEquals("aaa", m.groups["first"]?.value); assertEquals(7..8, m.groups["second"]?.range)
        assertNull(r.find("aa ")!!.groups["second"])
        assertEquals("bb-aaa", r.replace("aaa bb", "\${second}-$1")); assertEquals("$1", r.replace("aaa bb", "\\$1"))
        val (one, two) = m.destructured
        assertEquals("aaa" to "bb", one to two)
        assertFailsWith<IllegalArgumentException> { com.xlollx.songport.ios.Regex("(") }
    }

    /** A page of a site is a million letters: neither minutes nor a call inside another for each. */
    @Test fun aLongText() {
        val page = "<div class=\"row\"><a href=\"/artist/1\">Name</a>\n</div>".repeat(20_000)
        val took = kotlin.time.measureTime {
            assertEquals(20_000, com.xlollx.songport.ios.Regex("""<a\s+[^>]*href="([^"]*)"[^>]*>([^<]*)</a>""").findAll(page).count())
            assertTrue(com.xlollx.songport.ios.Regex("""(?s)<div.*?</div>""").replace(page, "").isEmpty())
        }
        println("SPEED a page of ${page.length} letters: ${took.inWholeMilliseconds} ms")
    }
}
