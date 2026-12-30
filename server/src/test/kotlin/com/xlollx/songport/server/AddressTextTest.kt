package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URLEncoder

/** What an address carries after "?" is written on a page as a text: a link somebody sends opens Trackhop's own page, never its own. */
class AddressTextTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun noPageWritesWhatItsAddressCarriesAsItIs() {
        // Every name the server's code reads from an address, and an answer that lets the page go on to its next step.
        val source = File("src/main/kotlin/com/xlollx/songport/server").listFiles()!!.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val names = Regex("""\bquery\["(\w+)"]""").findAll(source).map { it.groupValues[1] }.toSortedSet()
        assertTrue("$names", names.size > 60 && "station" in names)
        val good = mapOf("dst" to "spotify", "src" to "deezer", "service" to "spotify", "stream" to "https://radio.invalid/a", "station" to "A station", "srcPlaylist" to "Road songs",
            "playlist" to "Road songs", "dstPlaylist" to "Old favourites", "track" to "spotify4", "to" to "deezer", "sync" to "road")
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val bad = Regex("<zq|(?<!\\\\)\"'(?:<|&lt;|.x3c|.u003c)zq")
        val wrong = LinkedHashMap<String, String>()
        PhoneFixture(tmp.newFolder("data")).use { f ->
            // All the texts at once, with the choices a page needs to go on; then each of those choices by itself.
            for (at in f.pages().map { it.substringBefore('?') }.distinct() + listOf("/syncs/radio", "/syncs/road/review/r1/search")) for (n in listOf(names - good.keys) + good.keys.map(::setOf)) {
                val q = (good - n) + n.associateWith { "a\"'<zq>&y" }
                val html = runCatching { f.get(at + "?" + q.entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }).body() }.getOrNull() ?: continue
                if ("<html" !in html) continue
                bad.find(html)?.let { m -> wrong.putIfAbsent("$at ${n.singleOrNull().orEmpty()}", html.substring((m.range.first - 80).coerceAtLeast(0), m.range.last + 1)) }
            }
        }
        assertEquals("", wrong.entries.joinToString("\n") { (at, w) -> "$at: $w" })
    }
}
