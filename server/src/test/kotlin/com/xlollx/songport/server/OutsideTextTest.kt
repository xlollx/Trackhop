package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What comes from outside (a playlist's, a song's, an artist's or an account's name, a service's words, an address)
 * is written on every page as a text: no tag, no end of an attribute or of a script's word, whatever is in it.
 */
class OutsideTextTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun whatComesFromOutsideIsEscapedOnEveryPage() {
        val wrong = LinkedHashMap<String, String>()
        var seen = 0
        PhoneFixture(tmp.newFolder("data"), mark = "\"'<zq>&y").use { f ->
            val script = Regex("(?s)<script\\b([^>]*)>(.*?)</script>")
            fun look(at: String, s: String, bad: Regex) = bad.findAll(s).forEach { m -> wrong.putIfAbsent(s.substring((m.range.first - 80).coerceAtLeast(0), m.range.last + 1), at) }
            for (at in f.pages()) {
                val html = f.get(at).body()
                if ("zq&gt;" in html) seen++
                look(at, html.replace(script, ""), Regex("<zq|\"'(?:<|&lt;)zq|&amp;amp;y"))
                for (s in script.findAll(html)) look(at, s.groupValues[2], Regex("<zq|(?<!\\\\)\"'(?:<|.x3c|.u003c)zq"))
            }
        }
        assertTrue("only $seen pages show such a text", seen > 30)
        assertEquals("", wrong.entries.joinToString("\n") { (w, at) -> "$at: $w" })
    }
}
