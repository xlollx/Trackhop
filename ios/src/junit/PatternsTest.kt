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
        "a", "(a)|(b)", "\\b[a-z0-9]+\\b", "\\s+", "(?i)[(\\[]\\s*feat\\.?\\s+([^)\\]]+)[)\\]]", "\\s*[,;、]\\s*|\\s+&\\s+", "^", "$", "(?m)^line", "(?<=a)b", "(?<!a)a", "([^=&]+)=([^&]*)",
        "(\\d{4})-(\\d{2})-(\\d{2})(?:T(\\d{2}):(\\d{2}))?", "[\\p{L}\\p{N}]+", "[^\\p{L}\\p{N}\\s]", "href=[\"']([^\"']*)[\"']", "(?s)line.*three", "(x+)+y", "\\Q$1\\E", "one|one\\b.*", "(?<first>a+) (?<second>b+)",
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

    /** A match of nothing right after a match: Java and ICU count it, Kotlin/Native's own (and so Linux, here) does not. */
    @Test fun nothingIsAMatchToo() {
        if (com.xlollx.songport.ios.Regex::class == kotlin.text.Regex::class) return
        assertEquals("<>b<a><>", com.xlollx.songport.ios.Regex("a*").replace("ba", "<$0>"))
        assertEquals("-a-b-", com.xlollx.songport.ios.Regex("").replace("ab", "-"))
    }

    /** What Apple's address does not take is written as it takes it, and what is written already stays. */
    @Test fun anAddressIsNotWrittenTwice() {
        fun strict(s: String) = com.xlollx.songport.ios.strict(s)
        assertEquals("https://a.example/v2/x?filter%5Bquery%5D=b%20song%201&page%5Blimit%5D=5", strict("https://a.example/v2/x?filter[query]=b%20song%201&page[limit]=5"))
        assertEquals("http://[::1]:4533/rest/ping?u=a%7Cb", strict("http://[::1]:4533/rest/ping?u=a|b"))
        assertEquals("https://a.example", strict("https://a.example")); assertEquals("https://a.example/100%25", strict("https://a.example/100%"))
        assertEquals("https://a.example/?q=%E6%AD%8C&x=1,2;3'(4)*", strict("https://a.example/?q=%E6%AD%8C&x=1,2;3'(4)*"))
    }

    @Test fun aDateWithItsOffset() {
        fun ms(s: String) = java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli()
        assertEquals(ms("2030-04-03T00:30:00Z"), ms("2030-04-02T19:30-05:00"))
        assertEquals(1_900_000_000_123, ms("2030-03-17T17:46:40.123Z")); assertEquals(ms("2030-03-17T17:46:40.120Z"), ms("2030-03-17t18:46:40.12+01:00"))
        assertEquals(-5 * 3600, java.time.OffsetDateTime.parse("2030-04-02T19:30-05:00").offset.totalSeconds)
        assertEquals("19:30", java.time.OffsetDateTime.parse("2030-04-02T19:30-05:00").toLocalTime().toString())
        assertFailsWith<java.time.DateTimeException> { java.time.OffsetDateTime.parse("2030-04-02T19:30") }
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
