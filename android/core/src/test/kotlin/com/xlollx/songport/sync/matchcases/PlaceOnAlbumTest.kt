package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.MatchExplain.Reason
import com.xlollx.songport.sync.MatchRules
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.matchbench.MatchBench
import com.xlollx.songport.sync.matchcases.MatchCases.Want
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The place on the album (track and disc number) and the album's artist as witnesses of [MatchRules]: what
 * they make sure, what is asked about without them, and what they never do. Each row: what the matching
 * before revision 5 took of a pair, then what the one of now takes. Invented songs.
 */
class PlaceOnAlbumTest {
    private var was = false
    @Before fun setUp() { was = Features.build; Features.build = true }
    @After fun tearDown() { Features.build = was }

    private val stream = MatchPolicy()
    private val server = Matcher.SERVER_POLICY
    private val failures = ArrayList<String>()

    private fun band(x: Double, p: MatchPolicy) = if (x >= p.reviewThreshold) "SURE" else if (x >= p.acceptThreshold) "ASK" else "NO"

    private fun row(want: String, s: Track, c: Track, p: MatchPolicy = stream) {
        val v = Matcher.verdict(s, c, p, listOf(c))
        val got = band(Matcher.before(s, c, p), p) + ">" + band(v.score, p) + (v.rule?.let { " $it" } ?: "")
        println("PLACE|${s.title} #${s.discNo}/${s.trackNo} (${s.album}) -> ${c.title} #${c.discNo}/${c.trackNo} (${c.album})|$got")
        if (got != want) failures += "\"${s.title}\" -> \"${c.title}\": wanted $want, got $got"
        // A list that holds the song finds it by the same rules, or by the names alone.
        val listed = Matcher.TrackIndex(listOf(c)).either(s, policy = p) != null
        if (got.startsWith("SURE") && !listed) failures += "\"${s.title}\" -> \"${c.title}\": sure before and not found on a playlist"
    }

    private fun done() = assertEquals(failures.joinToString("\n"), 0, failures.size)

    private val rap = "Il sarto che cuciva la nebbia"
    private fun Track.at(no: Int, disc: Int = 0) = copy(trackNo = no, discNo = disc)
    private fun letter(word: String, length: String = "3:13", album: String = rap, artist: String = "Capoverso") = song("$word Lettera Dal Fronte", artist, album, length)

    // ------------------------------------------------------------------ a word of the title

    @Test fun oneWordIsForgivenOnlyByAllTheOtherFour() {
        val s = letter("Prima").at(7, 1); val c = letter("Interminabile").at(7, 1)
        row("ASK>SURE WORD_FORGIVEN", s, c)
        row("ASK>SURE WORD_FORGIVEN", s, c, server)
        // An edition of the release is the album.
        row("ASK>SURE WORD_FORGIVEN", s, c.copy(album = "$rap (Deluxe Edition)"))
        // Any of the four that does not agree, or is not known: asked, or refused as before.
        row("ASK>ASK", s, c.at(8, 1))
        row("ASK>ASK", s, c.at(7, 2))
        row("ASK>ASK", s, c.at(0))
        row("ASK>ASK", s.at(0), c)
        row("ASK>ASK", s, c.copy(durationMs = s.durationMs + 4_000))
        row("ASK>ASK", s, c.copy(durationMs = 0))
        row("ASK>ASK", s, c.copy(album = "Le Lettere"))
        row("ASK>ASK", s, c.copy(album = ""))
        row("NO>NO", s, c.copy(artists = listOf("Banda Sottoscala")))
        // A collection's name vouches for nothing, nor does a single named like its song.
        row("ASK>ASK", s.copy(album = "Greatest Hits"), c.copy(album = "Greatest Hits"))
        done()
    }

    /** A disc that only one side says is no proof, the first included: a file of the second disc may lack it. None said on either side: the number is the place. */
    @Test fun aDiscOnlyOneSideSaysIsNoProof() {
        val s = letter("Prima").at(7, 1); val c = letter("Interminabile")
        for (p in listOf(stream, server)) {
            row("ASK>ASK", s, c.at(7), p)
            row("ASK>ASK", s.at(7), c.at(7, 1), p)
            row("ASK>ASK", s.at(7, 2), c.at(7), p)
            row("ASK>SURE WORD_FORGIVEN", s.at(7), c.at(7), p)
            row("ASK>SURE WORD_FORGIVEN", s.at(7, 2), c.at(7, 2), p)
        }
        done()
    }

    /** "X 2", "X Demos" are other albums than "X": the same number there is not the same place. An edition of the release is the album. */
    @Test fun aSequelsPlaceIsNotTheSamePlace() {
        val s = letter("Prima").at(7, 1); val c = letter("Interminabile").at(7, 1)
        for (more in listOf(" 2", " II", " Demos", " Instrumentals", ": The Remixes", " (Demos)", ", Vol. 2")) {
            row("ASK>ASK", s, c.copy(album = rap + more))
            row("ASK>ASK", s.copy(album = rap + more), c)
        }
        for (more in listOf(" (Deluxe Edition)", " (2011 Remaster)", " - Expanded Edition", " (E altre storie di polvere)", " [E altre storie] (Deluxe Edition)")) row("ASK>SURE WORD_FORGIVEN", s, c.copy(album = rap + more))
        // Two subtitles are two albums.
        row("ASK>ASK", s.copy(album = "$rap (Rosso)"), c.copy(album = "$rap (Blu)"))
        done()
    }

    /** A word in its other spelling is no other word: as sure as before where the rest agrees, and one that is a word of its own is asked about. */
    @Test fun aWordSpelledTheOtherWayIsNotAsked() {
        fun p(x: String, y: String) = song("Harbour Lights Of $x Road Again", "Marrowbrook", "Thin Weather", "3:20") to song("Harbour Lights Of $y Road Again", "Marrowbrook", "Thin Weather", "3:20")
        for ((x, y) in listOf("Fiber" to "Fibre", "Mtn." to "Mountain", "Yer" to "Your", "Lil'" to "Little", "Dat" to "That", "Meter" to "Metre", "Blvd" to "Boulevard", "Groß" to "Gross", "Coz" to "Because", "Neva" to "Never")) {
            val (a, b) = p(x, y)
            row("SURE>SURE", a, b); row("SURE>SURE", b, a); row("SURE>SURE", a.at(3, 1), b.at(9, 1), server)
        }
        for ((x, y) in listOf("Right" to "Rite", "Hear" to "Here", "Mountain" to "Fountain", "Winter" to "Summer")) p(x, y).let { (a, b) -> row(if (x == "Mountain") "SURE>SURE" else "SURE>ASK OTHER_WORD", a, b) }
        // A short title, unsure by its letters: the place still settles it.
        val b = song("Mountain Red Boat", "Marrowbrook", "Thin Weather", "3:20")
        row("ASK>ASK", b, b.copy(title = "Mtn Red Boat"))
        row("ASK>SURE WORD_FORGIVEN", b.at(3, 1), b.copy(title = "Mtn Red Boat").at(3, 1))
        done()
    }

    /** The word may say which version it is: never forgiven, whatever the place. */
    @Test fun aWordThatNamesAVersionIsNotForgiven() {
        fun p(a: String, b: String, want: String) = row(want, song(a, "Marrowbrook", "Thin Weather", "3:20").at(4), song(b, "Marrowbrook", "Thin Weather", "3:20").at(4))
        p("Paper Tide Italian", "Paper Tide Spanish", "ASK>ASK")
        p("Paper Tide Acoustic", "Paper Tide Electric", "NO>NO")
        p("Paper Tide (Corliss Remix)", "Paper Tide (Harlow Remix)", "NO>NO")
        p("Paper Tide (Part One)", "Paper Tide (Part Two)", "SURE>NO OTHER_PIECE")
        p("Paper Tide", "Paper Tide (Revisited)", "SURE>NO OTHER_VERSION")
        done()
    }

    /** Another song of the album, near in length: sure before on its letters, asked about now. */
    @Test fun theSiblingSongIsNoLongerSure() {
        val s = letter("Prima").at(2, 1); val c = letter("Ultima", "3:14").at(11, 1)
        for (p in listOf(stream, server)) {
            row("SURE>ASK OTHER_WORD", s, c, p)
            row("SURE>ASK OTHER_WORD", s, c.at(2, 2), p)
            // Where a side gives no number the same: the title alone does not tell.
            row("SURE>ASK OTHER_WORD", s, c.at(0), p)
            row("SURE>ASK OTHER_WORD", s.at(0), c.at(0), p)
        }
        // Titled by its file's name on a server.
        row("SURE>ASK OTHER_WORD", s, c.copy(title = "11 Ultima Lettera Dal Fronte"), server)
        // Titles the one-word rule does not reach, told by the place.
        fun two(a: String, b: String, want: String, x: Int, y: Int) = row(want, song(a, "Marrowbrook", "Thin Weather", "3:20").at(x), song(b, "Marrowbrook", "Thin Weather", "3:21").at(y))
        two("Paper Tide (Side A)", "Paper Tide (Side B)", "SURE>ASK OTHER_WORD", 1, 6)
        two("Paper Stone", "Paper Storm", "SURE>ASK OTHER_WORD", 1, 6)
        two("The Long Ballad of the Old Red Harbour Lights", "The Long Ballad of the New Red Harbour Kites", "SURE>ASK OTHER_WORD", 1, 6)
        // With the same place, or none, those stay as they were.
        two("Paper Tide (Side A)", "Paper Tide (Side B)", "SURE>SURE", 1, 1)
        two("Paper Tide (Side A)", "Paper Tide (Side B)", "SURE>SURE", 1, 0)
        done()
    }

    /** Editions number their songs each their own way: another number alone changes nothing. */
    @Test fun anotherNumberAloneSaysNothing() {
        val s = song("Living in the Harbour (feat. Brina)", listOf("Tin Sparrow Parade", "Brina"), "Northern Idiom", "3:10")
        val same = listOf(
            song("Living in the Harbour (feat. Brina)", listOf("Tin Sparrow Parade", "Brina"), "Northern Idiom", "3:10"),
            song("Livin' in the Harbour", "Tin Sparrow Parade", "Northern Idiom (Deluxe Edition)", "3:11"),
            song("Living in the Harbour - 2011 Remaster", "Tin Sparrow Parade", "Northern Idiom", "3:12"),
            song("Living in the Harbour", "Tin Sparrow Parade", "The Best of Tin Sparrow Parade", "3:10"),
            song("Living in the Harbour (Over the Bay)", "Tin Sparrow Parade", "Northern Idiom", "3:10"),
        )
        for (c in same) for (p in listOf(stream, server)) {
            row("SURE>SURE", s, c, p)
            row("SURE>SURE", s.at(3, 1), c.at(12, 2), p)
            row("SURE>SURE", s.at(3, 1), c.at(3, 1), p)
        }
        // One title spaced otherwise, and a word in its short form.
        row("SURE>SURE", song("Sun Flower Road", "Marrowbrook", "Thin Weather", "3:20").at(2), song("Sunflower Road", "Marrowbrook", "Thin Weather", "3:20").at(9))
        for ((a, b) in listOf("Sgt. Harbour Lights Parade Song" to "Sergeant Harbour Lights Parade Song", "A Quiet Christmas on Harbour Road" to "A Quiet Xmas on Harbour Road", "Wait Until the Harbour Lights" to "Wait Til the Harbour Lights"))
            row("SURE>SURE", song(a, "Marrowbrook", "Thin Weather", "3:20").at(2), song(b, "Marrowbrook", "Thin Weather", "3:20").at(9))
        done()
    }

    /** Over the gold set and the cases: whatever numbers the two sides give, a song taken before is still taken, and a title that is the same stays as sure as it was. */
    @Test fun noNumbersLoseASong() {
        val pairs = MatchBench.loadGold().flatMap { e -> e.candidates.map { Triple(e.source, it, e.policy) } } + MatchCases.cases.flatMap { c -> c.candidates.map { Triple(c.source, it, c.policy) } }
        var n = 0
        for ((s, c, p) in pairs) {
            val plain = Matcher.score(s.at(0), c.at(0), p)
            for ((x, y) in listOf((3 to 1) to (3 to 1), (3 to 1) to (12 to 1), (3 to 1) to (3 to 2), (3 to 0) to (0 to 0))) {
                val placed = Matcher.score(s.at(x.first, x.second), c.at(y.first, y.second), p)
                assertEquals("${s.title} -> ${c.title}: taken or not", plain >= p.acceptThreshold, placed >= p.acceptThreshold || (x == y && plain < placed && plain >= p.acceptThreshold))
                if (Matcher.titleSimilarity(s.title, c.title) >= 1.0) assertEquals("${s.title} -> ${c.title}", plain, placed, 1e-9)
                n++
            }
        }
        println("PLACE|$n readings over ${pairs.size} pairs, none lost")
    }

    @Test fun theSameRecordingStaysAboveThePlace() {
        val s = letter("Prima").at(2); val c = letter("Ultima").at(11)
        row("SURE>SURE", s.copy(isrc = "ZZXX12500001"), c.copy(isrc = "ZZXX12500001"))
        row("SURE>SURE", s.copy(mbids = listOf("m1")), c.copy(mbids = listOf("m1")))
        done()
    }

    // ------------------------------------------------------------------ the album's artist

    @Test fun theAlbumsArtistVouchesForACompilation() {
        val tape = "Forbice Mixtape, Vol. 3"
        val s = song("Bugie & Cortesia", "Veltro", tape, "3:44").copy(albumArtist = "Forbice Crew"); val c = song("Bugie & Cortesia", "Forbice Crew", tape, "3:44")
        for (p in listOf(stream, server)) {
            row("NO>SURE ARTIST_FORGIVEN", s, c, p)
            row("NO>SURE ARTIST_FORGIVEN", s, c.copy(albumArtist = "Forbice Crew"), p)
            row("NO>SURE ARTIST_FORGIVEN", s.copy(albumArtist = "The Forbice Crew"), c, p)
            // Read the other way: the file looked for on the service that names the song's own artist.
            row("NO>SURE ARTIST_FORGIVEN", c, s, p)
            row("NO>NO", c, s.copy(durationMs = s.durationMs + 4_000), p)
            row("NO>NO", c, s.copy(albumArtist = ""), p)
            row("NO>NO", c.copy(albumArtist = "Coro Delle Grondaie"), s, p)
            // Not of the same length, on another album, by someone else than the album's, or with another title.
            row("NO>NO", s, c.copy(durationMs = s.durationMs + 4_000), p)
            row("NO>NO", s, c.copy(album = "Other Rooms"), p)
            row("NO>NO", s, c.copy(artists = listOf("Coro Delle Grondaie")), p)
            row("NO>NO", s, c.copy(albumArtist = "Coro Delle Grondaie"), p)
            row("NO>NO", s, c.copy(title = "Bugie & Sgomento"), p)
            row("NO>NO", s, c.copy(title = "Bugie & Cortesia (Live)"), p)
        }
        done()
    }

    /** On its own album every act is the album's artist: a cover on an album of the same name does not vouch for itself. */
    @Test fun aCoversOwnAlbumDoesNotVouchForIt() {
        val s = song("Stella Di Latta", "Coro Delle Grondaie", "Natale In Cortile", "2:51"); val c = song("Stella Di Latta", "Banda Sottoscala", "Natale In Cortile", "2:52").copy(albumArtist = "Banda Sottoscala")
        for (p in listOf(stream, server)) for ((x, y) in listOf(0 to 0, 4 to 4)) {
            row("NO>NO", s.at(x), c.at(y), p)
            row("NO>NO", s.copy(albumArtist = "Coro Delle Grondaie").at(x), c.at(y), p)
        }
        done()
    }

    // ------------------------------------------------------------------ the figures

    /** Every case of the list as a person wants it: the 11 right ones sure, none of the 16 look-alikes. */
    @Test fun everyCaseIsAsWanted() {
        val off = ArrayList<String>(); var right = 0; var wrong = 0
        for (c in MatchCases.cases) {
            val best = Matcher.bestScored(c.source, c.candidates, 0.0, c.policy)!!
            val b = band(best.score, c.policy)
            val ok = when (c.want) { Want.SURE -> b == "SURE" && c.candidates.indexOf(best.track) == c.right; Want.NOT_SURE -> b != "SURE"; Want.NOT_TAKEN -> b == "NO" }
            if (c.want == Want.SURE && ok) right++
            if (c.right == null && b == "SURE") wrong++
            if (!ok) off += "${c.id}: $b ${best.rule}"
        }
        println("PLACE|cases: $right of ${MatchCases.cases.count { it.want == Want.SURE }} right ones sure; $wrong of ${MatchCases.cases.count { it.right == null }} look-alikes sure")
        assertEquals(emptyList<String>(), off)
    }

    // ------------------------------------------------------------------ the words

    @Test fun theCardSaysWhichWordDiffersAndLetsThePersonTellThemApart() {
        fun why(a: Track, b: Track) = MatchExplain.explain(a, b, stream)
        val sibling = why(letter("Prima").at(2), letter("Ultima", "3:14").at(11))
        assertEquals(listOf(MatchExplain.Note(Reason.ONE_WORD, "prima / ultima")), sibling.notes)
        assertTrue(MatchExplain.maybeTwo(sibling.notes))
        val more = why(song("The Long Ballad of the Old Red Harbour Lights", "Marrowbrook", "Thin Weather", "3:20").at(1), song("The Long Ballad of the New Red Harbour Kites", "Marrowbrook", "Thin Weather", "3:21").at(6))
        assertEquals(listOf(MatchExplain.Note(Reason.MORE_WORDS, "old lights / new kites")), more.notes)
        val taken = why(letter("Prima").at(7), letter("Interminabile").at(7))
        assertEquals(listOf(Reason.ONE_WORD, Reason.WORD_FORGIVEN), taken.notes.map { it.reason })
        assertTrue(taken.matched)
    }

    /** Kept for a run only: a song written to the store or a backup is what it was. */
    @Test fun thePlaceIsNeverStored() {
        val t = song("Kestrels", "Ash Of A Crown", "Salinity", "3:55", "k")
        val json = Json.encodeToString(t.at(7, 2).copy(albumArtist = "Forbice Crew"))
        assertEquals(Json.encodeToString(t), json)
        assertFalse(json, "Forbice" in json)
        assertEquals(0, Json.decodeFromString<Track>(json).trackNo)
    }

    @Test fun wordsOfTheirOwnAreThoseTheOtherTitleHasInNoSpelling() {
        assertEquals(listOf("prima") to listOf("ultima"), MatchRules.wordsOfTheirOwn("prima lettera", "ultima lettera"))
        assertEquals(listOf("a") to listOf("b"), MatchRules.wordsOfTheirOwn("side a", "side b"))
        for ((a, b) in listOf("brine" to "brine over gravel", "livin road" to "living road", "sun flower" to "sunflower", "the nite" to "the night", "song 2" to "song 3", "a long road" to "the long road"))
            assertNull("$a / $b", MatchRules.wordsOfTheirOwn(a, b))
    }
}
