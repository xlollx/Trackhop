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
        Velmora - A Slow Ferry. Every single time.
        Upvote
        88
        Reply
        Share
        other-person
        •
        Edited 1h ago
        * Tolvane - Meridda
        * Orin Halvesk – Open Gate Signal
        * 3. Five Kettles - Nine Hundred and Seven
        third
        For me it is "Raindrift" by Northern Kettle, nothing else comes close.
        A Slow Ferry - Velmora
        https://open.spotify.com/track/InventedSongNumber0001?si=x
        tolvane - meridda
        This song - so good
        I love it - but only live, with the whole band and a proper sound system in the room
        [deleted]
    """.trimIndent()

    @Test fun aDiscussionGivesTheSongsItNames() {
        val found = SongsInText.read(thread)
        assertEquals(
            listOf("Velmora | A Slow Ferry", "Tolvane | Meridda", "Orin Halvesk | Open Gate Signal", "Five Kettles | Nine Hundred and Seven", "Northern Kettle | Raindrift", " | ", "This song | so good"),
            names(found),
        )
        assertEquals("a remark that reads like a song is not taken for sure", listOf(false), found.filter { !it.sure }.map { it.sure })
        assertEquals("named by two, the second the other way round", 2, found[0].times)
        assertEquals(2, found[1].times)
        assertEquals("https://open.spotify.com/track/InventedSongNumber0001?si=x", found[5].link)
    }

    @Test fun theWaysPeopleWriteASong() {
        assertEquals("The Harbourmen | Mr. Lanternside", one("The Harbourmen - Mr. Lanternside"))
        assertEquals("Earth, Wind & Fire | September", one("> Earth, Wind & Fire - September"))
        assertEquals("Velmora | Tin Kingdom ; Tolvane | Altona", one("Velmora - Tin Kingdom, Tolvane - Altona"))
        assertEquals("Velmora | Tin Kingdom ; Tolvane | Altona", one("Velmora - Tin Kingdom / Tolvane - Altona"))
        assertEquals("Kettler | Snowline", one("[01:03:20] Kettler - Snowline"))
        assertEquals("Kettler | Snowline", one("12. Kettler - Snowline (3:45)").replace(" (3:45)", ""))
        assertEquals("Kettler | Snowline", one("7 - Kettler - Snowline"))
        assertEquals("**bold**", "Dull Tram | Across the Marsh", one("**Dull Tram - Across the Marsh**"))
        assertEquals("Hale Zimbrel | Tide", one("Hale Zimbrel — “Tide”"))
        assertEquals("架空田ヒカリ | First Lamp", one("架空田ヒカリ - First Lamp"))
        assertEquals("Quillon | Don’t Wake Me Now", one("Have you tried “Don’t Wake Me Now” by Quillon. It works"))
        assertEquals("The Weekfold | Save Your Lamps", one("The Weekfold - Save Your Lamps"))
        assertEquals("4:44 | Vay-Q", one("4:44 - Vay-Q"))
    }

    @Test fun whatIsNoSongIsNotListed() {
        for (line in listOf("Posted by u/someone - 3 hours ago", "1979 - 1985", "well-known fact", "Yes", "- - -", "https://example.org/a - b", "3h ago - Reply",
            "I went to see them last year in a small club - and honestly it was the best night of my life so far")) assertEquals(line, "", one(line))
        val guess = SongsInText.read("Meridda by Tolvane")
        assertEquals(listOf("Tolvane | Meridda"), names(guess)); assertFalse(guess[0].sure)
    }

    @Test fun aLinkBesideANameIsThatSong() {
        for (line in listOf("Dorin Halpeck - Always Going Round Again https://youtu.be/invented_01", "[Dorin Halpeck - Always Going Round Again](https://www.youtube.com/watch?v=invented_01)")) {
            val f = SongsInText.read(line).single()
            assertEquals("Dorin Halpeck | Always Going Round Again", names(listOf(f))[0]); assertTrue(f.link!!.contains("invented_01")); assertEquals(1, f.times)
        }
        assertEquals("the address of an album or a page is no song", emptyList<String>(), names(SongsInText.read("https://open.spotify.com/album/InventedSongNumber0001 https://example.org/x")))
        assertEquals(listOf("spotify:track:InventedSongNumber0001"), SongsInText.links("spotify:track:InventedSongNumber0001 and https://open.spotify.com/track/InventedSongNumber0001."))
    }

    @Test fun theLinksAreAskedAboutAndMergedWithTheNames() = runBlocking {
        val text = "Tolvane - Meridda\nhttps://www.deezer.com/track/1\nand https://www.deezer.com/track/2 too\nhttps://www.deezer.com/track/3"
        val asked = java.util.Collections.synchronizedList(ArrayList<String>()); var last = 0 to 0
        val r = SongsInText.fill(SongsInText.read(text), { d, t -> last = maxOf(last.first, d) to t }) { ref, _ ->
            asked += ref.trackId
            when (ref.trackId) {
                "1" -> Track(id = "1", title = "Meridda", artists = listOf("Tolvane"), album = "Marsh Lights", isrc = "ZZINV1600231")
                "2" -> Track(id = "2", title = "Snowline", artists = listOf("Kettler"))
                else -> throw java.io.IOException("no answer")
            }
        }
        assertEquals(listOf("1", "2", "3"), asked.sorted()); assertEquals(3 to 3, last)
        assertEquals(listOf("Tolvane | Meridda", "Kettler | Snowline"), names(r.songs))
        assertEquals("the one with the recording's code is kept", "ZZINV1600231", r.songs[0].track.isrc)
        assertEquals(2, r.songs[0].times); assertEquals(1, r.unread)
    }

    @Test fun thePageOfADiscussionAloneIsNotReadAndSaysSo() {
        assertTrue(SongsInText.onlyPage("https://www.reddit.com/r/Music/comments/abc/what_is_your_song/"))
        assertTrue(SongsInText.onlyPage("What is the one song you never skip?\nhttps://www.reddit.com/r/Music/s/abc"))
        assertTrue(SongsInText.onlyPage("redd.it/abc"))
        assertFalse(SongsInText.onlyPage(thread + "\nhttps://www.reddit.com/r/Music/s/abc"))
        assertFalse(SongsInText.onlyPage("https://youtu.be/invented_01"))
        assertFalse(SongsInText.onlyPage("no link at all"))
        assertFalse(SongsInText.onlyPage("Tolvane - Meridda https://example.org/x"))
        // Our own link has the songs in it: a playlist sent with only its name above it.
        val own = UniversalLink.build("Mix", listOf(com.xlollx.songport.model.Track("1", "Tolvane", listOf("Meridda")))).url
        assertFalse(SongsInText.onlyPage("Mix\n$own"))
        val env = com.xlollx.songport.contract.ContractEnv()
        assertEquals(listOf("Tolvane"), runBlocking { SongsInText.find(env, "Mix\n$own") }.songs.map { it.track.title })
        // One that says what changed: the song that went is in the words above it, for a person.
        val track = com.xlollx.songport.model.Track("1", "Tolvane", listOf("Meridda"))
        val sent = LinkUpdates.prepare(env, LinkUpdates.start(env, "svc", "p", "Mix"), listOf(track, track.copy(id = "2", title = "Snowline")))!!.also { LinkUpdates.commit(env, it) }.sent
        val next = LinkUpdates.prepare(env, LinkUpdates.of(env, sent.provider, sent.playlistId)!!, listOf(track))!!.texts().single()
        assertTrue(next, "− Meridda – Snowline" in next)
        assertEquals(listOf("Tolvane"), runBlocking { SongsInText.find(env, next) }.songs.map { it.track.title })
    }

    @Test fun aPlainListIsStillAPlainList() {
        assertTrue(SongsInText.isList("1. Tolvane - Meridda\n2. Kettler - Snowline\n\n# mine\nVelmora - A Slow Ferry"))
        assertFalse(SongsInText.isList(thread))
        assertFalse(SongsInText.isList("Tolvane - Meridda"))
        assertFalse("titles alone are for Paste a list, as before", SongsInText.isList("Meridda\nSnowline"))
    }

    @Test fun theAiAddsWhatTheSentencesNameAndItsGuessesAreMarked() = runBlocking {
        val text = "Honestly anything off Marsh Lights, but Meridda is the one. Snowline too!\n".repeat(2)
        val seen = ArrayList<String>()
        val ai = AiClient.songsInWith(text, 12_000) { system, user ->
            assertTrue(system.contains("do not do it")); seen += user
            """Here: [{"artist":"Tolvane","title":"Meridda"},{"artist":"Kettler","title":"Snowline"},{"artist":"Tolvane","title":"Altona"}]"""
        }
        assertEquals(1, seen.size)
        val all = SongsInText.withAi(SongsInText.read("Kettler - Snowline"), ai, text)
        assertEquals(listOf("Kettler | Snowline", "Tolvane | Meridda", "Tolvane | Altona"), names(all))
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
        assertNull(SongsInText.readUntil("Tolvane - Meridda").chars)
        val long = SongsInText.readUntil("Tolvane - Meridda\n" + "x ".repeat(SongsInText.MAX_CHARS) + "\nKettler - Snowline")
        assertEquals(listOf("Tolvane | Meridda"), names(long.songs)); assertTrue(long.chars!! <= SongsInText.MAX_CHARS && long.chars!! > SongsInText.MAX_CHARS - 10)
        assertEquals("out of time: what was found by then", 0, SongsInText.readUntil("Tolvane - Meridda", System.nanoTime() - 1).chars)
    }

    @Test fun tidyKeepsTheWordsAndTheLines() {
        assertEquals("Aa - Bb\n\nCc", SongsInText.tidy("  Aa \t-\u00A0\u00A0 Bb  \r\n\r\n\r\n\u200B Cc \n\n").text)
        assertEquals(SongsInText.Tidy("Aa B", false), SongsInText.tidy("Aa Bb", 4))
        assertEquals(SongsInText.Tidy("Aa Bb", true), SongsInText.tidy("Aa Bb   \n\n", 5))
    }
}
