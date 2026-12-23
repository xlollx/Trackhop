package com.xlollx.songport.plugins

import com.xlollx.songport.plugins.PluginVersions.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repeated keys and loose syntax are refused; versions compare as numbers. */
class StrictJsonTest {
    @Test fun aKeyTwiceInOneObjectIsFound() {
        assertEquals("play", StrictJson.firstDuplicateKey("""{"play": false, "x": 1, "play": true}"""))
        assertEquals("a", StrictJson.firstDuplicateKey("""{"a": 1, "a": 2}"""))
        assertEquals("k", StrictJson.firstDuplicateKey("""{"o": {"k": 1, "k": 2}}"""))
        assertEquals("k", StrictJson.firstDuplicateKey("""[{"k": 1}, {"k": 1, "k": 1}]"""))
    }

    @Test fun theSameKeyInDifferentObjectsIsFine() {
        assertNull(StrictJson.firstDuplicateKey("""[{"id": 1}, {"id": 2}]"""))
        assertNull(StrictJson.firstDuplicateKey("""{"a": {"id": 1}, "b": {"id": 2}, "id": "x"}"""))
        assertNull(StrictJson.firstDuplicateKey("""{"a": "id", "id": "a", "s": "\"a\": 1, \"a\": 2"}"""))
        assertNull(StrictJson.firstDuplicateKey("""{"list": ["a", "a"], "b": ["a"]}"""))
    }

    @Test fun parseRefusesDuplicatesAndLooseSyntax() {
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": 1, "a": 1}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": 1,}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{a: 1}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": NaN}""") }
        assertEquals("1", StrictJson.parse("""{"a": 1}""").toString().substringAfter(':').trimEnd('}'))
    }

    @Test fun nestingHasALimit() {
        StrictJson.parse("[".repeat(StrictJson.MAX_DEPTH) + "]".repeat(StrictJson.MAX_DEPTH))
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("[".repeat(65) + "]".repeat(65)) }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a":""".repeat(300_000)) }
        // Brackets in texts do not count, escaped quotes included.
        StrictJson.parse("""{"a": "${"[{".repeat(100)}\" ${"[".repeat(100)}"}""")
    }

    @Test fun bareWordsAreNotValues() {
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": hello}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": Infinity}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": 01}""") }
        assertThrows(StrictJson.Invalid::class.java) { StrictJson.parse("""{"a": [true, False]}""") }
        StrictJson.parse("""{"a": -1.5e3, "b": [true, false, null, 0, 10.25]}""")
    }

    @Test fun trailingCommasAreFoundOutsideStringsOnly() {
        assertTrue(StrictJson.trailingComma("""{"a": [1, 2,]}"""))
        assertTrue(StrictJson.trailingComma("""{"a": 1 ,
        }"""))
        assertFalse(StrictJson.trailingComma("""{"a": ",}", "b": [",]"]}"""))
        assertFalse(StrictJson.trailingComma("""{"a": [1, 2], "b": {}}"""))
    }

    @Test fun versions() {
        assertEquals(Version(2, 4, 0), PluginVersions.parse("2.4.0"))
        assertNull(PluginVersions.parse("2.4"))
        assertNull(PluginVersions.parse("02.4.0"))
        assertNull(PluginVersions.parse("2.4.0-beta"))
        assertNull(PluginVersions.parse("1234567890.0.0"))
        assertTrue(Version(2, 10, 0) > Version(2, 9, 9))
        assertEquals(Version(2, 3, 15), PluginVersions.appVersion("2.3.15-preview"))
        assertEquals(Version(2, 4, 0), PluginVersions.appVersion("2.4"))
        assertNull(PluginVersions.appVersion("dev"))
        assertTrue("a dev build takes every plugin", PluginVersions.satisfies("dev", Version(9, 0, 0)))
        assertTrue(PluginVersions.satisfies("2.4.0", Version(2, 4, 0)))
        assertFalse(PluginVersions.satisfies("2.3.15", Version(2, 4, 0)))
        assertTrue(PluginVersions.satisfies("2.3.12 (engine 2.3.15)".substringBefore(' '), Version(2, 3, 12)))
    }

    /** Two megabytes of tiny values are thirty in memory: refused before they are parsed; the largest honest answer is not. */
    @Test fun tooManyValuesAreRefusedBeforeParsing() {
        val refused = runCatching { StrictJson.parse("{\"playlists\":[" + "[],".repeat(660_000) + "[]]}") }.exceptionOrNull()
        assertTrue(refused?.message.orEmpty(), refused is StrictJson.Invalid && "values" in refused.message!!)
        val track = """{"id": "1", "title": "A, [b] {c}", "artists": ["One", "Two", "Three"], "album": "D", "durationMs": 1, "isrc": "USRC15900000", "explicit": false}"""
        StrictJson.parse("{\"tracks\": [" + List(WebPlugins.MAX_ITEMS) { track }.joinToString(",") + "]}")
    }
}
