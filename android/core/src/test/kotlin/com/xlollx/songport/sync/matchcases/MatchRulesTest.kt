package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.MatchExplain.Reason
import com.xlollx.songport.sync.MatchRules
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.matchcases.MatchCases.song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MatchRules] at its edges: what must not be read as another version or another act, and what is never forgiven. Invented songs. */
class MatchRulesTest {
    private val server = Matcher.SERVER_POLICY

    private fun score(a: Track, b: Track, policy: MatchPolicy = server) = MatchCasesToday.shipped { Matcher.score(a, b, policy) }
    private fun sure(a: Track, b: Track, policy: MatchPolicy = server, others: List<Track> = emptyList()) =
        MatchCasesToday.shipped { Matcher.bestScored(a, listOf(b) + others, policy.reviewThreshold, policy) } != null

    @Test fun aGuestsNameIsNoVersion() {
        val plain = song("Low Harbour", listOf("Tin Sparrow Parade", "French Tilden"), "Northern Idiom", "3:10")
        for (credit in listOf("(feat. French Tilden)", "[ft. French Tilden]", "feat. French Tilden", "(with The Piano Tilden)", "(From The English Harbour)", "- From \"The English Harbour\"")) {
            assertEquals(credit, emptySet<String>(), MatchRules.moreMarkers("Low Harbour $credit"))
        }
        assertTrue(sure(song("Low Harbour (feat. French Tilden)", "Tin Sparrow Parade", "Northern Idiom", "3:10"), plain))
        // The version beside the credit is still read.
        assertEquals(setOf("piano"), MatchRules.moreMarkers("Low Harbour (feat. French Tilden) [Piano Version]"))
    }

    @Test fun anEditionOfTheReleaseIsNoVersionOfTheSong() {
        for (e in listOf("Deluxe Edition", "Remastered Edition", "2011 Edition", "20th Anniversary Edition", "Bonus Edition")) assertEquals(e, emptySet<String>(), MatchRules.moreMarkers("Kestrels ($e)"))
        assertEquals(setOf("synthwave edition"), MatchRules.moreMarkers("Nightjar: Synthwave Edition"))
    }

    /** The words count in the subtitle only: a song may be called so. */
    @Test fun aWordOfTheTitleItselfIsNoVersion() {
        for (t in listOf("Piano Street", "Extended Family", "English Rain", "The Session", "Intro")) assertEquals(t, emptySet<String>(), MatchRules.moreMarkers(t))
    }

    /** One song written in two ways, each asked about (or refused) by 2.6.0. The names are invented, the shapes are not. */
    @Test fun oneSongWrittenInTwoWays() {
        fun same(a: String, b: String, by: List<String> = listOf("Marrowbrook"), length: String = "3:20", policy: MatchPolicy = MatchPolicy()) {
            val x = song(a, by, "Thin Weather", "3:20"); val y = song(b, "Marrowbrook", "Thin Weather", length).let { if (length == "0:00") it.copy(album = "") else it }
            assertTrue("$a → $b: ${Matcher.score(x, y, policy)}", Matcher.score(x, y, policy) >= policy.reviewThreshold)
        }
        val two = listOf("Marrowbrook", "Gillian Ferry")
        same("Paper Lantern - 2016", "Paper Lantern (2016)", two); same("Paper Lantern - 2016", "Paper Lantern (2016) (feat. Gillian Ferry)", two)
        same("Paper Lantern - 2016", "Paper Lantern", two); same("Paper Lantern", "Marrowbrook | Paper Lantern", length = "0:00")
        same("Paper Lantern", "Marrowbrook   Paper Lantern", length = "0:00"); same("Walking in the Rain", "Marrowbrook - Walking in the rain of", length = "0:00")
        same("Paper Lantern (feat. Gillian Ferry)", "Paper Lantern feat.Gillian Ferry", two, length = "0:00")
        same("The Lantern Of Paper", "Marrowbrook - Thin Weather - 04 - The Lantern Of Paper", policy = server)
        // The act's own name has two spaces in it: the dash after it is tried too.
        val parade = song("Tin  Sparrow Parade - Paper Lantern", "Tin Sparrow Parade", "", "0:00")
        assertTrue(Matcher.score(song("Paper Lantern", "Tin Sparrow Parade", "Thin Weather", "3:20"), parade) >= MatchPolicy().reviewThreshold)
        // A sequel is one in any writing of the title, and behind the act's name.
        assertTrue(Matcher.score(song("纸灯", "Marrowbrook", "Thin Weather", "3:20"), song("Marrowbrook - 紙燈 2", "Marrowbrook", "Thin Weather", "3:20")) < MatchPolicy().acceptThreshold)
        assertTrue(Matcher.score(song("Paper Lantern", "Marrowbrook", "Thin Weather", "3:20"), song("Marrowbrook | Paper Lantern 2", "Marrowbrook", "Thin Weather", "3:20")) < MatchPolicy().acceptThreshold)
        // A year that is the title's own, another number, another version: still told apart.
        val plain = song("Paper Lantern", "Marrowbrook", "Thin Weather", "3:20")
        for (t in listOf("Paper Lantern 1999", "Paper Lantern (Take 1)", "Paper Lantern (Reimagined)", "Paper Lantern (Extended Mix)", "Paper Lantern, Pt. 2"))
            assertTrue(t, Matcher.score(plain, song(t, "Marrowbrook", "Thin Weather", "3:20")) < MatchPolicy().reviewThreshold)
    }

    @Test fun aNumberOnlyOneTitleHasIsAnotherPiece() {
        val a = song("Lantern", "Marrowbrook", "Thin Weather", "3:20"); val b = song("Lantern 2", "Marrowbrook", "Thin Weather", "3:20")
        assertTrue(score(a, b) < server.acceptThreshold)
        assertTrue(score(b, a) < server.acceptThreshold)
        // A word of Roman letters is a word: "Civil" is no number.
        assertTrue(score(song("Civil Lantern", "Marrowbrook", "Thin Weather", "3:20"), a) >= server.reviewThreshold)
        // A file's name with its track number is still the title.
        assertTrue(sure(a, song("02 Lantern", "Marrowbrook", "Thin Weather", "3:20")))
    }

    @Test fun theSameFileIsrcOrRecordingStaysAboveEveryRule() {
        val a = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20"); val b = song("Slow Antidote (Revisited)", "Someone Plainly Other", "Elsewhere", "4:20")
        assertTrue(sure(a.copy(isrc = "ZZXX12500001"), b.copy(isrc = "ZZXX12500001")))
        assertTrue(sure(a.copy(mbids = listOf("m1")), b.copy(mbids = listOf("m1"))))
        assertTrue(sure(a.copy(path = "Marrowbrook/Thin Weather/03 x9.flac"), b.copy(path = "/music/Marrowbrook/Thin Weather/03 x9.flac")))
        assertFalse(sure(a, b))
    }

    /** An act is another one only when it is plain. */
    @Test fun namesThatShareAWordOrAPersonAreNotAnotherAct() {
        val s = song("Faultless", "Not For Hire Yet", "Low Tide Letters", "3:28")
        assertTrue(MatchRules.otherAct(s, song("Faultless", "North Fort", "Carbon Summer", "3:28")))
        assertFalse(MatchRules.otherAct(s, song("Faultless", "The Hire Quartet", "Carbon Summer", "3:28")))
        assertFalse(MatchRules.otherAct(s, song("Faultless (feat. Not For Hire Yet)", "North Fort", "Carbon Summer", "3:28")))
        assertFalse(MatchRules.otherAct(s, song("Faultless", "Various Artists", "Carbon Summer", "3:28")))
        assertFalse("not known is not another", MatchRules.otherAct(s, song("Faultless", emptyList(), "Carbon Summer", "3:28")))
        assertFalse("another script cannot be told", MatchRules.otherAct(s, song("Faultless", "Северный Форт", "Carbon Summer", "3:28")))
    }

    /** With title, album and length alike another act is asked about; "Artist names can differ" keeps its own rule. */
    @Test fun anotherActOnTheVeryAlbumIsAtMostAskedAbout() {
        val s = song("Stella Di Latta", "Coro Delle Grondaie", "Natale In Cortile", "2:51"); val c = song("Stella Di Latta", "Banda Sottoscala", "Natale In Cortile", "2:51")
        assertFalse(sure(s, c))
        assertTrue(sure(s, c, server.copy(artistsMayDiffer = true)))
    }

    @Test fun aLengthIsNotForgivenWhereTheAlbumHoldsTwoOfThatTitleOrNothingTellsTheAlbum() {
        val s = MatchCases.hiddenSource; val long = MatchCases.hiddenTrack
        assertTrue(sure(s, long))
        assertFalse(sure(s, long, others = listOf(song("Kestrels", "Ash Of A Crown", "Salinity", "4:40"))))
        assertFalse("a live take on it counts too", sure(s, long, others = listOf(song("Kestrels (Live)", "Ash Of A Crown", "Salinity", "4:40"))))
        assertTrue("another album's take does not", sure(s, long, others = listOf(song("Kestrels", "Ash Of A Crown", "The Brackish Years", "4:40"))))
        assertFalse("an album named like the song says nothing", sure(s.copy(album = "Kestrels"), long.copy(album = "Kestrels")))
        assertFalse(sure(s.copy(album = "Greatest Hits"), long.copy(album = "Greatest Hits")))
        assertFalse(sure(s.copy(album = ""), long))
        // One pair alone, with nothing said of the rest of the album: not forgiven.
        assertTrue(score(s, long) < server.acceptThreshold)
    }

    @Test fun nothingIsForgivenToAVersionOrOnAStrictSync() {
        val s = MatchCases.hiddenSource
        assertFalse(sure(s, MatchCases.hiddenTrack.copy(title = "Kestrels (Live)")))
        assertFalse(sure(s, MatchCases.hiddenTrack.copy(title = "Kestrels (Extended Version)")))
        assertFalse(sure(s, MatchCases.hiddenTrack, server.copy(strictness = 1)))
        val comp = MatchCases.cases.first { it.id == "8-various-artists" }
        assertFalse(sure(comp.source, comp.candidates[0], server.copy(strictness = 1)))
        for (id in listOf("8-one-word", "8-album-artist")) MatchCases.cases.first { it.id == id }.let { c ->
            assertTrue(id, sure(c.source, c.candidates[0]))
            assertFalse("$id, strict", sure(c.source, c.candidates[0], server.copy(strictness = 1)))
        }
    }

    // ------------------------------------------------------------------ the words

    private fun why(id: String): MatchExplain.Explained = MatchCases.cases.first { it.id == id }.let { c ->
        MatchCasesToday.shipped { MatchExplain.explain(c.source, c.candidates[c.right ?: 0], c.policy, c.candidates) }
    }

    @Test fun theReasonIsSaidInTheSongsOwnWords() {
        assertEquals(listOf(MatchExplain.Note(Reason.VERSION, "Extended Version"), MatchExplain.Note(Reason.LENGTH, "+1:12")), why("6-spaced-letters").label)
        assertEquals(listOf(MatchExplain.Note(Reason.PLAIN_SONG, "Synthwave Edition")), why("4-edition-same-length").label)
        assertEquals(MatchExplain.Note(Reason.VERSION, "Revisited"), why("4-revisited").label.first())
        assertEquals(listOf(MatchExplain.Note(Reason.OTHER_ARTIST, "North Fort")), why("4-other-artist").label)
        assertEquals(listOf(MatchExplain.Note(Reason.ONE_WORD, "inabissata / perduta")), why("8-one-word").label)
        assertEquals(listOf(MatchExplain.Note(Reason.LENGTH, "+2:16")), why("7-hidden-track-streaming").label)
        val hidden = why("7-hidden-track-server")
        assertEquals("length +2:16 · taken all the same: title, artist and album agree", MatchExplain.reasonsLine(hidden))
        assertTrue(hidden.matched)
        assertEquals("artist written another way, the rest agrees", MatchExplain.reasonsLine(why("8-various-artists")))
        assertEquals("one word of the title differs: inabissata / perduta · taken all the same: artist, album, length and track number agree", MatchExplain.reasonsLine(why("8-one-word")))
        assertEquals("", MatchExplain.reasonsLine(why("8-feat-only")))
    }

    @Test fun anotherVersionOrAnotherActIsNeverTheLikeliest() {
        for (id in listOf("6-spaced-letters", "4-edition-same-length", "4-edition-6s", "4-revisited", "4-other-artist", "w-piano-version", "w-live-take")) assertFalse(id, why(id).likely)
        for (id in listOf("7-hidden-track-server", "7-hidden-track-streaming", "8-one-word", "8-renamed-artist", "8-ampersand", "r-remaster-other-album")) assertTrue(id, why(id).likely)
    }

    /** Every reason has a text of the app, and the texts that take a word get one. */
    @Test fun everyReasonHasItsText() {
        val strings = java.io.File("../app/src/main/res/values/strings.xml").readText()
        for (r in Reason.entries) for (words in listOf("", "x")) {
            val (name, args) = MatchExplain.text(MatchExplain.Note(r, words))
            val text = Regex("<string name=\"$name\">(.*)</string>").find(strings)?.groupValues?.get(1)
            assertTrue("$r: no text \"$name\"", text != null)
            if (words.isNotEmpty() && "%1\$s" in text!!) assertEquals("$r", listOf("x"), args)
        }
    }

    /** The names a list keeps for each song give what the two tracks give when read anew: both ways, over the gold set. */
    @Test fun aListReadsItsSongsAsThePairsRead() {
        for (e in com.xlollx.songport.sync.matchbench.MatchBench.loadGold()) for (c in e.candidates.filter { it.path == null && it.isrc == null }) MatchCasesToday.shipped {
            val s = e.source.copy(path = null, isrc = null)
            val pair = maxOf(Matcher.score(s, c, e.policy), Matcher.before(s, c, e.policy))
            val listed = Matcher.TrackIndex(listOf(c)).either(s, 0.5, e.policy) != null
            // A list looks only at songs that share a word: one it does not find may still read alike.
            if (listed) assertTrue("${e.id}: listed at $pair", pair >= 0.5)
            else assertTrue("${e.id}: $pair and not listed", pair < 0.5 || Matcher.normalizeTitle(s.title).split(' ').none { it in Matcher.normalizeTitle(c.title).split(' ') })
        }
    }

    @Test fun aSignInANameStandsForOneLetterOrNone() {
        fun same(a: String, b: String) = Matcher.artistScore(listOf(a), listOf(b)) >= 1.0
        assertTrue(same("Qu?nto", "Quinto")); assertTrue(same("Qunto", "Qu?nto")); assertTrue(same("V*ltro", "veltro"))
        assertFalse(same("Qu?nto", "Quattro")); assertFalse(same("?", "Veltro")); assertFalse(same("!!!", "Lama"))
    }

    @Test fun spacedLettersAreReadAsTheWordTheyAre() {
        assertEquals("c0nst3llat10n (Extended Version)", Matcher.joinSpaced("c 0 n s t 3 l l a t 1 0 n (Extended Version)"))
        assertEquals("A B C", Matcher.joinSpaced("A B C"))
        assertNull(MatchRules.oneWordApart("Lantern Road", "Lantern Street"))
    }
}
