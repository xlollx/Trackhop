package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the [Matcher] must do with the matching cases of 25/12/2026, on invented songs of the same
 * shape ([MatchCases]), with what the connectors read today. Nothing here needs a new field or a new
 * call: the tests ask [Matcher.bestScored], [Matcher.score], [MatchExplain] and the review's own
 * search ([SyncEngine.searchOnTarget]) as the engine and the screens do.
 *
 * The first part is RED until the matcher does it (each test says what must become true); the second
 * part is green today and must stay so (what a kinder rule must still refuse).
 */
class MatchCasesTest {
    private val server = Matcher.SERVER_POLICY
    private val streaming = MatchPolicy()

    private fun case(id: String) = MatchCases.cases.first { it.id == id }

    /** The candidate taken without asking, as the engine reads [Matcher.bestScored]: null when none is sure. */
    private fun sure(c: MatchCases.Case): Track? = MatchCasesToday.shipped { Matcher.bestScored(c.source, c.candidates, c.policy.reviewThreshold, c.policy)?.track }

    /** The candidate taken at all (sure, or kept for the person to check). */
    private fun taken(c: MatchCases.Case): Track? = MatchCasesToday.shipped { Matcher.bestScored(c.source, c.candidates, c.policy.acceptThreshold, c.policy)?.track }

    private fun score(c: MatchCases.Case, i: Int = 0) = MatchCasesToday.shipped { Matcher.score(c.source, c.candidates[i], c.policy) }

    // ====================================================================== must become true (red today)

    // ---- case 6: a title in spaced letters, there in another version only

    /**
     * The owner's card: the server's search by title brings the extended version alone, the review then
     * reads the artist's songs (2.5.0) and lists them by score: three other titles were "Likeliest", the
     * right title far below. The same title by the same artist comes first, whatever its version or length.
     */
    @Test fun theReviewListsTheSameTitleInAnotherVersionBeforeEveryOtherTitle() = runBlocking {
        val c = case("6-spaced-letters")
        val env = ContractEnv()
        val src = MemoryService("msrc")
        val dst = object : MemoryService("jellyfin") {
            override val searchesTitleOnly: Boolean get() = true
            override val scoresAllOfArtist: Boolean get() = true
            override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { it.title.contains(track.title, ignoreCase = true) }
            override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = catalogue.filter { Matcher.isBy(names, it) }
        }
        Providers.testDoubles = listOf(src, dst)
        try {
            src.lists["p"] = mutableListOf(c.source)
            dst.lists["t"] = mutableListOf()
            dst.catalogue += c.candidates
            val job = SyncJob(id = "spaced", name = "Spaced", source = PlaylistRef("msrc", "p", "Spaced"), target = PlaylistRef("jellyfin", "t", "Spaced")).also { env.store.upsertJob(it) }
            val hits = MatchCasesToday.shipped { runBlocking { SyncEngine(env).searchOnTarget(job, "${c.source.artists.first()} - ${c.source.title}", c.source).hits } }
            val place = hits.indexOfFirst { it.track.id == c.candidates[c.right!!].id } + 1
            assertEquals("the card lists ${hits.map { it.track.title }}: the same title must be first, it is number $place", 1, place)
        } finally {
            Providers.testDoubles = emptyList()
        }
    }

    @Test fun titlesInSpacedLettersAreComparedAsWords() {
        // Half the characters of two spaced titles are the same spaces: "c 0 n s…" and "m 0 n 0…" looked 0.48 alike.
        val alike = Matcher.titleSimilarity("c 0 n s t 3 l l a t 1 0 n", "m 0 n 0 l 1 t h")
        assertTrue("two different words in spaced letters read $alike alike", alike < 0.35)
    }

    @Test fun anExtendedVersionIsAnotherVersion() {
        val c = case("6-spaced-letters")
        val extended = c.candidates[c.right!!]
        assertTrue("\"(Extended Version)\" must count as another version", Matcher.versionFactor(c.source.title, extended.title) < 1.0)
        val why = MatchExplain.explain(c.source, extended, c.policy)
        assertTrue("\"Why wasn't it matched?\" must say another version, it says ${why.reasons}", MatchExplain.Reason.VERSION in why.reasons)
    }

    // ---- case 7: same title, artist and album, another length

    @Test fun onAPersonalServerTheAlbumsOnlyTrackOfThatTitleIsTheSongWhateverItsLength() {
        val c = case("7-hidden-track-server")
        assertEquals("score ${score(c)}: title, artist and album agree and the album holds one track of that title", MatchCases.hiddenTrack.id, sure(c)?.id)
    }

    @Test fun aCutOfTheSameAlbumIsTheSongOnAPersonalServer() {
        val c = case("8-length-only")
        assertNotNull("score ${score(c)}: title, artist and album agree, the file is 14 s longer", sure(c))
    }

    // ---- case 8: right matches left uncertain

    @Test fun aSignInAnArtistsNameIsOneNameHoweverTheTagWritesIt() {
        val dropped = case("8-sign-dropped")
        assertTrue("\"Qu?nto\" and \"Qunto\" are one artist", Matcher.artistScore(dropped.source.artists, dropped.candidates[0].artists) >= 0.9)
        val letter = case("8-sign-in-name")
        assertTrue("\"Qu?nto\" and \"Quinto\" are one artist", Matcher.artistScore(letter.source.artists, letter.candidates[0].artists) >= 0.9)
        assertNotNull("score ${score(dropped)}: the name read as one, the album's only track of that title", sure(dropped))
    }

    @Test fun aCompilationsVariousArtistsIsNoOtherArtistWhenTitleAlbumAndLengthAgree() {
        val c = case("8-various-artists")
        assertNotNull("score ${score(c)}: \"Various Artists\" names nobody; title, album and length agree", sure(c))
    }

    @Test fun anArtistUnderAShorterNameIsTheSameWhenTitleAlbumAndLengthAgree() {
        val c = case("8-renamed-artist")
        assertNotNull("score ${score(c)}: \"thazen\" for \"tha Zenith\", guests in the title on one side; title, album and length agree", sure(c))
    }

    // ---- case 4 and the look-alikes: what today's score is too kind to

    @Test fun anEditionNamedAfterAColonIsNotThePlainSong() {
        val c = case("4-edition-same-length")
        assertNull("score ${score(c)}: \"Nightjar: Synthwave Edition\" found only as the plain \"Nightjar\" is never sure", sure(c))
        assertTrue("it must count as another version", MatchCasesToday.shipped { Matcher.versionFactor(c.source.title, c.candidates[0].title) } < 1.0)
    }

    @Test fun aRevisitedTakeIsNotTakenForThePlainSong() {
        for (id in listOf("4-revisited", "w-revisited-same-album")) {
            val c = case(id)
            assertNull("$id, score ${score(c)}: \"(Revisited)\" on the target alone is another version, offered and never taken", taken(c))
        }
    }

    @Test fun aPianoVersionIsNotTakenForThePlainSong() {
        val c = case("w-piano-version")
        assertNull("score ${score(c)}: \"(Piano Version)\" on the target alone is another version", taken(c))
    }

    @Test fun theSameTitleByAnotherArtistIsNotTaken() {
        for (id in listOf("4-other-artist", "w-other-artist-same-title")) {
            val c = case(id)
            assertNull("$id, score ${score(c)}: another artist, another album: offered with its reason, never added", taken(c))
        }
    }

    // ====================================================================== must stay true (green today)

    @Test fun anotherVersionIsNeverTakenByItself() {
        assertNull(taken(case("6-spaced-letters")))
    }

    @Test fun anotherLengthIsNotForgivenOnAStreamingService() {
        assertNull(sure(case("7-hidden-track-streaming")))
        assertNull(sure(case("w-other-length-streaming")))
    }

    @Test fun twoTracksOfThatTitleOnTheAlbumAndNeitherOfTheSourcesLengthAreNotSure() {
        assertNull(sure(case("7-two-takes")))
    }

    @Test fun aHalfOfAMedleyIsNotTheMedleyNorTheOtherWayRound() {
        assertNull(taken(case("1-medley-first-part")))
        assertNull(taken(case("2-part-against-medley")))
    }

    @Test fun aCoverOnAnAlbumOfTheSameNameIsNotSure() {
        assertNull(sure(case("w-cover-same-album-name")))
    }

    @Test fun aLiveTakeAndAnotherNumberedPieceAreNotTaken() {
        assertNull(taken(case("w-live-take")))
        assertNull(taken(case("w-other-part")))
    }

    @Test fun twoDifferencesAtOnceStayToCheck() {
        // Artists in one field, the album named otherwise and 12 s apart: taken, and asked about, as today.
        val c = case("8-artists-in-one-field")
        assertNull(sure(c))
        assertNotNull(taken(c))
    }

    @Test fun aRemasterOnACollectionStaysTheSameRecording() {
        assertNotNull(sure(case("r-remaster-other-album")))
    }

    @Test fun whatIsSureTodayStaysSure() {
        assertNotNull(sure(case("8-feat-only")))
        assertNotNull(sure(case("8-ampersand")))
    }

    /** With "Strictness" on strict the person asked to be asked: nothing is forgiven. */
    @Test fun strictSyncsForgiveNothing() {
        val c = case("7-hidden-track-server")
        val strict = server.copy(strictness = 1)
        assertNull(MatchCasesToday.shipped { Matcher.bestScored(c.source, c.candidates, strict.reviewThreshold, strict) })
        assertNull(MatchCasesToday.shipped { Matcher.bestScored(c.source, c.candidates, streaming.reviewThreshold, streaming) })
    }
}
