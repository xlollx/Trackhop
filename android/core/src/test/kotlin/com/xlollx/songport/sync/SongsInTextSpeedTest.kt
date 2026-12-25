package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A text comes from any page or any other app, so none may hold the reader: what it takes grows with
 * the length alone, whatever is in it. Each text here took seconds to minutes, or ended in a stack
 * overflow, when an expression of [SongsInText] could start over at every character.
 */
class SongsInTextSpeedTest {
    private fun texts(n: Int): Map<String, String> = linkedMapOf(
        "spaces" to "a" + " ".repeat(n) + "b",
        "spaces after a song" to "Aa - Bb" + " ".repeat(n) + "c",
        "spaces of other kinds" to "Aa - Bb" + "\u00A0\u2003\t".repeat(n / 3) + "c",
        "dashes" to "Aa " + "- ".repeat(n / 2) + "Bb",
        "dashes in a row" to "Aa - " + "-".repeat(n) + " x",
        "names after by" to "\"x\" by" + " Abc".repeat(n / 4),
        "small words after by" to "\"x\" by A" + " the".repeat(n / 4),
        "open quotes" to "\"a".repeat(n / 2),
        "words and dots" to "a.".repeat(n / 2),
        "words and hyphens" to "a-".repeat(n / 2),
        "open brackets" to "[a".repeat(n / 2),
        "a link that never ends" to "[a](http://" + "a".repeat(n),
        "links that never end" to "[a](http://a ".repeat(n / 13),
        "digits" to "1".repeat(n),
        "times" to "1:11 ".repeat(n / 5),
        "marks" to "> * # - ".repeat(n / 8) + "x",
        "separators" to "Aa - Bb ; ".repeat(n / 10),
        "commas" to "Aa - Bb, ".repeat(n / 9),
        "one word" to "a".repeat(n),
        "invisible" to "a" + "\u200B".repeat(n) + "b",
        "backslashes" to "\\-".repeat(n / 2),
        "entities" to "&amp;".repeat(n / 5),
        "by by" to "Ab by ".repeat(n / 6),
    )

    @Test(timeout = 60_000) fun noTextHoldsTheReader() {
        SongsInText.read("Tolvane - Meridda\n".repeat(200))
        val slow = ArrayList<String>()
        for ((name, text) in texts(20_000)) for ((what, run) in listOf<Pair<String, (String) -> Unit>>(
            "read" to { SongsInText.read(it) }, "onlyPage" to { SongsInText.onlyPage(it) }, "isList" to { SongsInText.isList(it) },
            "a list" to { SongsInText.isList("$it\n$it") }, "links" to { SongsInText.links(it) },
        )) {
            val t = Thread { run(text) }
            var died: Throwable? = null
            t.setUncaughtExceptionHandler { _, e -> died = e }
            val from = System.nanoTime(); t.isDaemon = true; t.start(); t.join(1_000)
            val ms = (System.nanoTime() - from) / 1_000_000
            if (t.isAlive || died != null) slow += "$name, $what: ${died ?: "over $ms ms"}"
            @Suppress("DEPRECATION") if (t.isAlive) runCatching { t.stop() }
        }
        assertEquals(emptyList<String>(), slow)
    }

    @Test fun theSongsOfALongLineAreStillFound() {
        val spaces = " ".repeat(3_000)
        fun names(s: String) = SongsInText.read(s).map { "${it.track.artistLine} | ${it.track.title}" }
        assertEquals(listOf("Tolvane | Meridda"), names("${spaces}Tolvane$spaces-${spaces}Meridda$spaces"))
        assertEquals(listOf("Northern Kettle | Raindrift", "Quillon | Inkwell"), names("some words ".repeat(300) + "\"Raindrift\" by Northern Kettle, " + "and more words ".repeat(300) + "\"Inkwell\" by Quillon. " + "The end ".repeat(200)))
        val link = "https://open.spotify.com/track/InventedSongNumber0001"
        assertEquals(link, SongsInText.read("word ".repeat(1_000) + link + " word".repeat(1_000)).single { it.link != null }.link)
    }

    /** What people write to each other in a chat reads like a song at times: listed, never ticked by itself. */
    @Test fun ordinaryChatIsNotTickedAsASong() {
        for (line in listOf("Mamma - compra il pane", "Tel - 333 1234567", "Address - 12 high street", "Total - 45.50"))
            assertEquals(line, emptyList<String>(), SongsInText.read(line).filter { it.sure }.map { it.track.title })
        for (line in listOf("Tolvane - Meridda", "tolvane - meridda", "Vay-Q - 88 Lanterns", "架空田ヒカリ - First Lamp", "Tamsin Swale - 22", "deadfer5 - Strand"))
            assertTrue(line, SongsInText.read(line).single().sure)
    }
}
