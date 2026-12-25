package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.matchcases.MatchCases.song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Review probes for the matching of revision 5, on invented songs. Each row says what the matching
 * before took of a pair (the weighed score alone) and what the one of now takes: SURE (taken without
 * a word), ASK (taken and asked about), NO (not taken). A test passes when the rows read as written
 * here: the ones marked WRONG or LOST are what the review reports, kept so that a fix turns them red.
 */
class ReviewedPairsTest {
    private var was = false
    @Before fun setUp() { was = Features.build; Features.build = true }
    @After fun tearDown() { Features.build = was }

    private val stream = MatchPolicy()
    private val server = Matcher.SERVER_POLICY
    private val failures = ArrayList<String>()

    private fun band(x: Double, p: MatchPolicy) = if (x >= p.reviewThreshold) "SURE" else if (x >= p.acceptThreshold) "ASK" else "NO"

    /** [s] wanted, [c] the only thing the search brought: "before>now". */
    private fun reads(s: Track, c: Track, p: MatchPolicy): String {
        val v = Matcher.verdict(s, c, p, listOf(c))
        return band(Matcher.before(s, c, p), p) + ">" + band(v.score, p) + (v.rule?.let { " $it" } ?: "")
    }

    private fun row(want: String, s: Track, c: Track, p: MatchPolicy = stream) {
        val got = reads(s, c, p)
        println("REVIEW-PROBE|${if (p.fileNames) "server" else "stream"}|${s.title} [${s.artists.joinToString()}; ${s.album}; ${s.durationMs / 1000}s] -> ${c.title} [${c.artists.joinToString()}; ${c.album}; ${c.durationMs / 1000}s]|$got")
        if (got != want) failures += "\"${s.title}\" -> \"${c.title}\" (${c.album}): wanted $want, got $got"
    }

    private fun done() = assertEquals(failures.joinToString("\n"), 0, failures.size)

    private val band = "Ash Of A Crown"

    // ------------------------------------------------------------------ 2. taken as sure, and wrong: new with this branch

    /** WRONG, new: on a personal server the length is forgiven for a live album named like the studio one. Before: not taken. */
    @Test fun aLiveOrOtherAlbumNamedLikeTheStudioOneIsSureOnAServer() {
        val studio = song("Kestrels", band, "Salinity Blue", "3:55")
        for (album in listOf("Salinity Blue (Live)", "Salinity Blue - Live", "Salinity Blue Live", "Salinity Blue Live Tapes", "Salinity Blue 2", "Salinity Blue: The Remixes", "Salinity Blue Instrumentals"))
            row("NO>SURE LENGTH_FORGIVEN", studio, song("Kestrels", band, album, "6:11"), server)
        // The same pairs on a streaming service stay refused.
        row("NO>NO", studio, song("Kestrels", band, "Salinity Blue (Live)", "6:11"), stream)
        // What holds it back: another name altogether, or a first name of one word ("Salinity", "Salinity Live").
        row("NO>NO", studio, song("Kestrels", band, "Live at Salinity Hall", "6:11"), server)
        row("NO>NO", song("Kestrels", band, "Salinity", "3:55"), song("Kestrels", band, "Salinity Live", "6:11"), server)
        row("NO>SURE LENGTH_FORGIVEN", song("Kestrels", band, "Salinity", "3:55"), song("Kestrels", band, "Salinity (Live)", "6:11"), server)
        done()
    }

    /** WRONG, new: another version written in a bracket the title's cleaning drops is "the same title", and its length is forgiven. */
    @Test fun aVersionInADroppedBracketIsSureOnAServerWhateverItsLength() {
        val plain = song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20")
        fun there(title: String, length: String) = song(title, "Marrowbrook", "Thin Weather", length)
        row("NO>SURE LENGTH_FORGIVEN", plain, there("Paper Tide (12\" Version)", "7:20"), server)
        row("NO>SURE LENGTH_FORGIVEN", plain, there("Paper Tide (Corliss Edit)", "6:05"), server)
        row("NO>SURE LENGTH_FORGIVEN", plain, there("Paper Tide (Harlow Dome 1986)", "5:40"), server)
        row("NO>SURE LENGTH_FORGIVEN", plain, there("Paper Tide (1986 Version)", "5:40"), server)
        // A "… Mix" or "… Version" by a word is held back.
        row("NO>NO", plain, there("Paper Tide (Club Mix 1999)", "8:02"), server)
        row("ASK>SURE LENGTH_FORGIVEN", plain, there("Paper Tide (Radio Edit)", "3:02"), server)
        // Said in a word the rules know, it is refused as before.
        row("NO>NO", plain, there("Paper Tide (Extended Version)", "7:20"), server)
        done()
    }

    /** New: a compilation's "Various Artists" on an album with a name any release may have. Before: not taken. */
    @Test fun variousArtistsIsForgivenOnAnyAlbumOfTheSameName() {
        row("NO>SURE ARTIST_FORGIVEN", song("Home", "North Fort", "Original Motion Picture Soundtrack", "3:28"), song("Home", "Various Artists", "Original Motion Picture Soundtrack", "3:29"))
        row("NO>SURE ARTIST_FORGIVEN", song("Home", "North Fort", "Unknown Album", "3:28"), song("Home", "Unknown Artist", "Unknown Album", "3:29"))
        // The other way round (the source is the compilation's file) nothing is forgiven.
        row("NO>NO", song("Home", "Various Artists", "Carbon Summer", "3:28"), song("Home", "North Fort", "Carbon Summer", "3:29"))
        done()
    }

    // ------------------------------------------------------------------ 2. taken as sure, and wrong: as before, the rules do not reach them

    /** WRONG, as before: versions written in words the lists do not hold. Same artist, album and length. */
    @Test fun versionsInOtherWordsAreStillSure() {
        val plain = song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20")
        for (t in listOf(
            "Paper Tide (Harlow Dome 1986)", "Paper Tide En Vivo", "Paper Tide (Konzertmitschnitt)", "Paper Tide (ライヴ)", "Paper Tide (Живое выступление)", "Paper Tide (En public)", "Paper Tide (Directo)",
            "Paper Tide (Corliss Edit)", "Paper Tide (Corliss Dub)", "Paper Tide (Corliss Flip)", "Paper Tide VIP", "Paper Tide (Corliss Refix)", "Paper Tide (Ремикс)", "Paper Tide (Mashup)",
            "Paper Tide (Акустика)", "Paper Tide (不插电版)", "Paper Tide (Rallentata)",
            "Paper Tide (Inst.)", "Paper Tide (Strumentale)", "Paper Tide (Инструментал)", "Paper Tide (Minus One)", "Paper Tide (Off Vocal)",
            "Paper Tide (Sinfonica)", "Paper Tide -Japanese ver.-", "Paper Tide (ピアノ・バージョン)",
        )) row("SURE>SURE", plain, song(t, "Marrowbrook", "Thin Weather", "3:20"))
        // A second recording by year, seven seconds apart.
        row("SURE>SURE", plain, song("Paper Tide (2019 Version)", "Marrowbrook", "Thin Weather", "3:27"))
        done()
    }

    /** WRONG, as before: parts and pieces told by a word, a letter or a key. (Kin to the known sibling song.) */
    @Test fun partsWrittenInWordsAreStillSure() {
        fun p(a: String, b: String, want: String = "SURE>SURE") = row(want, song(a, "Marrowbrook", "Thin Weather", "3:20"), song(b, "Marrowbrook", "Thin Weather", "3:21"))
        p("Paper Tide (Part Two)", "Paper Tide (Part One)")
        p("Paper Tide", "Paper Tide (Part Two)")
        p("Paper Tide (Zweiter Teil)", "Paper Tide (Erster Teil)")
        p("Paper Tide (Side A)", "Paper Tide (Side B)")
        p("Paper Tide A", "Paper Tide B")
        p("Prelude in C Major", "Prelude in C Minor")
        p("Prelude in C Major", "Prelude in C-sharp Major")
        p("Sonata in D Minor: Allegro", "Sonata in D Minor: Largo")
        // Written as a number the rules know them: refused now.
        p("Paper Tide", "Paper Tide, Pt. 2", "SURE>NO OTHER_PIECE")
        p("Paper Tide, Pt. 1", "Paper Tide, Pt. 2", "NO>NO")
        done()
    }

    /** WRONG, as before: another act whose name holds the wanted one's letters, on another album. */
    @Test fun anActWhoseNameHoldsTheOthersLettersIsStillSure() {
        row("SURE>SURE", song("Faultless", "North", "Carbon Summer", "3:28"), song("Faultless", "Northern Lights Choir", "Other Rooms", "3:29"))
        row("SURE>SURE", song("Faultless", "Vane", "Carbon Summer", "3:28"), song("Faultless", "Weathervane Union", "Other Rooms", "3:29"))
        // A sign for any letter: by design, and as before for a name one letter apart.
        row("SURE>SURE", song("Faultless", "K!te", "Carbon Summer", "3:28"), song("Faultless", "Kate", "Other Rooms", "3:29"))
        done()
    }

    // ------------------------------------------------------------------ 3. right matches that were sure and are lost

    /** LOST: a number that is no piece number. Before: sure. Now: not taken at all. */
    @Test fun aNumberThatIsNoPieceNumberRefusesTheSong() {
        // A source whose titles are its files' names, going to a streaming service.
        row("SURE>NO OTHER_PIECE", song("06 Lantern Hill Road", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern Hill Road", "Marrowbrook", "Thin Weather", "3:20"))
        row("SURE>NO OTHER_PIECE", song("06 - Lantern Hill Road", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern Hill Road", "Marrowbrook", "Thin Weather", "3:20"))
        // The opus number on one side only.
        row("SURE>NO OTHER_PIECE", song("Sonata No. 3 in D Minor, Op. 41: II. Largo", "Odalric Venn", "Sonatas", "5:10"), song("Sonata No. 3: II. Largo", "Odalric Venn", "Sonatas", "5:10"))
        // Words that happen to be Roman numerals: the Italian "ci", "li", "vi"; a size.
        row("SURE>NO OTHER_PIECE", song("Lantern", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern (Ci sei)", "Marrowbrook", "Thin Weather", "3:20"))
        row("SURE>NO OTHER_PIECE", song("Lantern (Non li vedi)", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern", "Marrowbrook", "Thin Weather", "3:20"))
        row("SURE>NO OTHER_PIECE", song("Lantern", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern (Taglia XL)", "Marrowbrook", "Thin Weather", "3:20"))
        // The other words of such a bracket alone do not refuse it.
        row("SURE>SURE", song("Lantern", "Marrowbrook", "Thin Weather", "3:20"), song("Lantern (Non sei)", "Marrowbrook", "Thin Weather", "3:20"))
        done()
    }

    /** LOST: the same recording under a release's or a country's name. Title, artist, album and length the same. */
    @Test fun aReleaseOrACountryInTheSubtitleRefusesTheSong() {
        val plain = song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20")
        for (t in listOf("Paper Tide (Japanese Bonus Track)", "Paper Tide (German Radio Edit)", "Paper Tide (UK Edition)", "Paper Tide (Bonus Track Edition)", "Paper Tide (Ultimate Edition)", "Paper Tide (French Single)"))
            row("SURE>NO OTHER_VERSION", plain, song(t, "Marrowbrook", "Thin Weather", "3:20"))
        // A track's place said on one side only, everything else the same.
        for (t in listOf("Paper Tide (Interlude)", "Paper Tide (Intro)", "Paper Tide (Outro)", "Paper Tide - Skit"))
            row("SURE>NO OTHER_VERSION", plain, song(t, "Marrowbrook", "Thin Weather", "3:20"))
        // A release the list knows stays the song.
        row("SURE>SURE", plain, song("Paper Tide (Super Deluxe Edition)", "Marrowbrook", "Thin Weather", "3:20"))
        done()
    }

    /** LOST: a version word that is a word of the title proper, where a side writes "Artist - Title" (video titles, files). */
    @Test fun aWordOfTheTitleProperIsReadAsAVersion() {
        fun p(title: String) = row("SURE>NO OTHER_VERSION", song(title, "Marrowbrook", "Thin Weather", "3:20"), song("Marrowbrook - $title", "Marrowbrook", "", "3:20"))
        p("Piano Stairs"); p("Strings of Rain"); p("English Harbour Rain"); p("Intro")
        row("SURE>SURE", song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20"), song("Marrowbrook - Paper Tide", "Marrowbrook", "", "3:20"))
        // In a bracket of the title proper, on both services but written apart.
        row("SURE>NO OTHER_VERSION", song("Kiss", "Marrowbrook", "Thin Weather", "3:20"), song("Kiss (French Kiss)", "Marrowbrook", "Thin Weather", "3:20"))
        done()
    }

    /** ASKED now, sure before: by the design's own word (risk 5), counted here beyond the gold set. */
    @Test fun rightMatchesThatAreAskedAboutNow() {
        val plain = song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20")
        for (t in listOf("Paper Tide (Deluxe Version)", "Paper Tide (US Version)", "Paper Tide (Full Version)", "Paper Tide (Vinyl Version)", "Paper Tide (New Version)"))
            row("SURE>ASK MORE_WORDS", plain, song(t, "Marrowbrook", "Thin Weather", "3:24"))
        row("SURE>ASK MORE_WORDS", plain, song("Paper Tide (Censored Version)", "Marrowbrook", "Thin Weather", "3:24"))
        // A source that gives no length (a text list, a radio's page): every subtitle the target adds is asked.
        row("SURE>ASK MORE_WORDS", song("Brine", band, "Salinity", "0:00"), song("Brine (Over Gravel)", band, "Salinity", "3:31"))
        row("SURE>SURE", song("Brine", band, "Salinity", "3:30"), song("Brine (Over Gravel)", band, "Salinity", "3:31"))
        done()
    }
}
