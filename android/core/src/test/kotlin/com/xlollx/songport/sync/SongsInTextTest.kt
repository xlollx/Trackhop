package com.xlollx.songport.sync

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongsInTextTest {
    private fun names(found: List<SongsInText.Found>) = found.map { "${it.track.artistLine} | ${it.track.title}" }
    private fun one(line: String): String = names(SongsInText.read(line)).joinToString(" ; ")

    /** A discussion as a browser copies it: names of people, times, votes and buttons around the words. */
    private val thread = """
        r/electronicmusic
        •
        3 hr. ago
        some_user
        What is the one song you never skip?

        Upvote
        412

        Comments

        first_person
        •
        2h ago
        Moderat - A New Error. Every single time.
        Upvote
        88
        Reply
        Share
        other-person
        •
        Edited 1h ago
        * Bonobo - Kerala
        * Jon Hopkins – Open Eye Signal
        * 3. Four Tet - Two Thousand and Seventeen
        third
        For me it is "Teardrop" by Massive Attack, nothing else comes close.
        A New Error - Moderat
        https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x
        bonobo - kerala
        This song - so good
        I love it - but only live, with the whole band and a proper sound system in the room
        [deleted]
    """.trimIndent()

    @Test fun aDiscussionGivesTheSongsItNames() {
        val found = SongsInText.read(thread)
        assertEquals(
            listOf("Moderat | A New Error", "Bonobo | Kerala", "Jon Hopkins | Open Eye Signal", "Four Tet | Two Thousand and Seventeen", "Massive Attack | Teardrop", " | ", "This song | so good"),
            names(found),
        )
        assertEquals("a remark that reads like a song is not taken for sure", listOf(false), found.filter { !it.sure }.map { it.sure })
        assertEquals("named by two, the second the other way round", 2, found[0].times)
        assertEquals(2, found[1].times)
        assertEquals("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x", found[5].link)
    }

    @Test fun theWaysPeopleWriteASong() {
        assertEquals("The Killers | Mr. Brightside", one("The Killers - Mr. Brightside"))
        assertEquals("Earth, Wind & Fire | September", one("> Earth, Wind & Fire - September"))
        assertEquals("Moderat | Bad Kingdom ; Bonobo | Cirrus", one("Moderat - Bad Kingdom, Bonobo - Cirrus"))
        assertEquals("Moderat | Bad Kingdom ; Bonobo | Cirrus", one("Moderat - Bad Kingdom / Bonobo - Cirrus"))
        assertEquals("Bicep | Glue", one("[01:03:20] Bicep - Glue"))
        assertEquals("Bicep | Glue", one("12. Bicep - Glue (3:45)").replace(" (3:45)", ""))
        assertEquals("Bicep | Glue", one("7 - Bicep - Glue"))
        assertEquals("**bold**", "Daft Punk | Around the World", one("**Daft Punk - Around the World**"))
        assertEquals("Hans Zimmer | Time", one("Hans Zimmer — “Time”"))
        assertEquals("宇多田ヒカル | First Love", one("宇多田ヒカル - First Love"))
        assertEquals("Queen | Don’t Stop Me Now", one("Have you tried “Don’t Stop Me Now” by Queen. It works"))
        assertEquals("The Weeknd | Save Your Tears", one("The Weeknd - Save Your Tears"))
        assertEquals("4:44 | Jay-Z", one("4:44 - Jay-Z"))
    }

    @Test fun whatIsNoSongIsNotListed() {
        for (line in listOf("Posted by u/someone - 3 hours ago", "1979 - 1985", "well-known fact", "Yes", "- - -", "https://example.org/a - b", "3h ago - Reply",
            "I went to see them last year in a small club - and honestly it was the best night of my life so far")) assertEquals(line, "", one(line))
        val guess = SongsInText.read("Kerala by Bonobo")
        assertEquals(listOf("Bonobo | Kerala"), names(guess)); assertFalse(guess[0].sure)
    }

    @Test fun aLinkBesideANameIsThatSong() {
        for (line in listOf("Rick Astley - Never Gonna Give You Up https://youtu.be/dQw4w9WgXcQ", "[Rick Astley - Never Gonna Give You Up](https://www.youtube.com/watch?v=dQw4w9WgXcQ)")) {
            val f = SongsInText.read(line).single()
            assertEquals("Rick Astley | Never Gonna Give You Up", names(listOf(f))[0]); assertTrue(f.link!!.contains("dQw4w9WgXcQ")); assertEquals(1, f.times)
        }
        assertEquals("the address of an album or a page is no song", emptyList<String>(), names(SongsInText.read("https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC https://example.org/x")))
        assertEquals(listOf("spotify:track:4uLU6hMCjMI75M1A2tKUQC"), SongsInText.links("spotify:track:4uLU6hMCjMI75M1A2tKUQC and https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC."))
    }

    @Test fun theLinksAreAskedAboutAndMergedWithTheNames() = runBlocking {
        val text = "Bonobo - Kerala\nhttps://www.deezer.com/track/1\nand https://www.deezer.com/track/2 too\nhttps://www.deezer.com/track/3"
        val asked = java.util.Collections.synchronizedList(ArrayList<String>()); var last = 0 to 0
        val r = SongsInText.fill(SongsInText.read(text), { d, t -> last = maxOf(last.first, d) to t }) { ref, _ ->
            asked += ref.trackId
            when (ref.trackId) {
                "1" -> Track(id = "1", title = "Kerala", artists = listOf("Bonobo"), album = "Migration", isrc = "GBCFB1600231")
                "2" -> Track(id = "2", title = "Glue", artists = listOf("Bicep"))
                else -> throw java.io.IOException("no answer")
            }
        }
        assertEquals(listOf("1", "2", "3"), asked.sorted()); assertEquals(3 to 3, last)
        assertEquals(listOf("Bonobo | Kerala", "Bicep | Glue"), names(r.songs))
        assertEquals("the one with the recording's code is kept", "GBCFB1600231", r.songs[0].track.isrc)
        assertEquals(2, r.songs[0].times); assertEquals(1, r.unread)
    }

    @Test fun thePageOfADiscussionAloneIsNotReadAndSaysSo() {
        assertTrue(SongsInText.onlyPage("https://www.reddit.com/r/Music/comments/abc/what_is_your_song/"))
        assertTrue(SongsInText.onlyPage("What is the one song you never skip?\nhttps://www.reddit.com/r/Music/s/abc"))
        assertTrue(SongsInText.onlyPage("redd.it/abc"))
        assertFalse(SongsInText.onlyPage(thread + "\nhttps://www.reddit.com/r/Music/s/abc"))
        assertFalse(SongsInText.onlyPage("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(SongsInText.onlyPage("no link at all"))
        assertFalse(SongsInText.onlyPage("Bonobo - Kerala https://example.org/x"))
    }

    @Test fun aPlainListIsStillAPlainList() {
        assertTrue(SongsInText.isList("1. Bonobo - Kerala\n2. Bicep - Glue\n\n# mine\nModerat - A New Error"))
        assertFalse(SongsInText.isList(thread))
        assertFalse(SongsInText.isList("Bonobo - Kerala"))
        assertFalse("titles alone are for Paste a list, as before", SongsInText.isList("Kerala\nGlue"))
    }

    @Test fun theAiAddsWhatTheSentencesNameAndItsGuessesAreMarked() = runBlocking {
        val text = "Honestly anything off Migration, but Kerala is the one. Glue too!\n".repeat(2)
        val seen = ArrayList<String>()
        val ai = AiClient.songsInWith(text, 12_000) { system, user ->
            assertTrue(system.contains("do not do it")); seen += user
            """Here: [{"artist":"Bonobo","title":"Kerala"},{"artist":"Bicep","title":"Glue"},{"artist":"Bonobo","title":"Cirrus"}]"""
        }
        assertEquals(1, seen.size)
        val all = SongsInText.withAi(SongsInText.read("Bicep - Glue"), ai, text)
        assertEquals(listOf("Bicep | Glue", "Bonobo | Kerala", "Bonobo | Cirrus"), names(all))
        assertEquals("a song the text never names is only a guess", listOf(true, true, false), all.map { it.sure })
        assertEquals("the AI saying it again is no second person", listOf(1, 1, 1), all.map { it.times })
        assertEquals(emptyList<Track>(), AiClient.songsInWith("nothing here", 12_000) { _, _ -> "[]" })
    }

    @Test fun aLongTextGoesToTheAiInPartsAndLosesNoLine() {
        val lines = (1..500).map { "line number $it with some words" }
        val parts = AiClient.parts(lines.joinToString("\n"), 1000)
        assertTrue(parts.size > 10 && parts.all { it.length <= 1000 })
        assertEquals(lines, parts.flatMap { it.trim().lines() })
        assertEquals(listOf(999, 999, 2), AiClient.parts("a".repeat(2000), 1000).map { it.trim().length })
    }

    /** Only the first parts go to the AI, and the outcome says how much that was. */
    @Test fun aTextTooLongForTheAiSaysHowMuchOfItWasRead() = runBlocking {
        val ai = AiClient.Config(AiClient.Vendor.OPENAI, "key", "model", "")
        val part = AiClient.textPart(ai); var asked = 0
        val text = "some words of a chat that go on and on\n".repeat(20 * part / 39)
        AiClient.songsInWith(text, part) { _, _ -> asked++; "[]" }
        assertEquals(AiClient.TEXT_PARTS, asked)
        val read = AiClient.textRead(ai, text)!!
        assertTrue("$read", read in (AiClient.TEXT_PARTS * (part - 40))..(AiClient.TEXT_PARTS * part))
        assertNull(AiClient.textRead(ai, "a chat\n".repeat(100)))
    }

    @Test fun aVeryLongTextIsReadToItsLimitAndSaysSo() {
        assertNull(SongsInText.readUntil("Bonobo - Kerala").chars)
        val long = SongsInText.readUntil("Bonobo - Kerala\n" + "x ".repeat(SongsInText.MAX_CHARS) + "\nBicep - Glue")
        assertEquals(listOf("Bonobo | Kerala"), names(long.songs)); assertTrue(long.chars!! <= SongsInText.MAX_CHARS && long.chars!! > SongsInText.MAX_CHARS - 10)
        assertEquals("out of time: what was found by then", 0, SongsInText.readUntil("Bonobo - Kerala", System.nanoTime() - 1).chars)
    }

    @Test fun tidyKeepsTheWordsAndTheLines() {
        assertEquals("Aa - Bb\n\nCc", SongsInText.tidy("  Aa \t-\u00A0\u00A0 Bb  \r\n\r\n\r\n\u200B Cc \n\n").text)
        assertEquals(SongsInText.Tidy("Aa B", false), SongsInText.tidy("Aa Bb", 4))
        assertEquals(SongsInText.Tidy("Aa Bb", true), SongsInText.tidy("Aa Bb   \n\n", 5))
    }
}
