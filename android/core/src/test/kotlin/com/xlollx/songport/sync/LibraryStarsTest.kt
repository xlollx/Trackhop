package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RatingWriter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * "Copy stars for the whole library" (#102): every rated song of the File playlists gets its stars on
 * a server that takes ratings, with no playlist made or written there, through the sync's own matching.
 */
class LibraryStarsTest {
    /** A server in memory that keeps ratings, as Navidrome does through `setRating`. */
    private class RatedService : MemoryService("mdst"), RatingWriter {
        val songSets = ArrayList<Pair<String, Int>>()
        val albumSets = ArrayList<Pair<String, Int>>()
        val albumRatings = HashMap<String, Int>()
        var songReads = 0
        var libraryReads = 0
        var searches = 0
        val searched = LinkedHashSet<String>()
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; searched += track.title.lowercase(); return super.search(ctx, track) }
        override suspend fun song(ctx: Env, songId: String): Track? { songReads++; return catalogue.firstOrNull { it.id == songId } }
        override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> { libraryReads++; return catalogue.toList() }
        override suspend fun setSongRating(ctx: Env, songId: String, stars: Int): Boolean { songSets += songId to stars; return true }
        override suspend fun albumRating(ctx: Env, albumId: String): Int = albumRatings[albumId] ?: 0
        override suspend fun setAlbumRating(ctx: Env, albumId: String, stars: Int): Boolean { albumSets += albumId to stars; return true }
    }

    private lateinit var env: ContractEnv
    private lateinit var dst: RatedService

    private fun song(id: String, title: String, rating: Int = 0, albumRating: Int = 0, albumId: String? = null, computed: Int = 0) =
        Track(id = id, title = title, artists = listOf("Band"), album = "Album", durationMs = 200_000, rating = rating, albumRating = albumRating, albumId = albumId, computedRating = computed)

    @Before fun setUp() {
        env = ContractEnv()
        dst = RatedService()
        Providers.testDoubles = listOf(LocalFilesProvider, dst)
        // On the server: Beta already with its 3 stars; no playlist at all.
        dst.catalogue += listOf(
            song("da", "Alpha", albumId = "al1"), song("db", "Beta", rating = 3, albumId = "al1"),
            song("dc", "Gamma", albumId = "al2"), song("de", "Epsilon", albumId = "al2"), song("dz", "Zeta", albumId = "al2"),
        )
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    /** The iTunes library as two imports: the whole library, and one of its playlists imported later. */
    private fun files() {
        LocalFilesProvider.importTracks(env, "Library", listOf(
            song("", "Alpha", rating = 4, albumRating = 5),
            song("", "Beta", rating = 3),
            // Unrated by hand: iTunes shows 2 hollow stars, from its album (#80).
            song("", "Gamma", computed = 2),
            // Rated, and not on the server.
            song("", "Delta", rating = 2),
            // Never rated: not even looked for.
            song("", "Zeta"),
        ))
        LocalFilesProvider.importTracks(env, "Favourites", listOf(song("", "Epsilon", rating = 5), song("", "Alpha", rating = 4, albumRating = 5)))
    }

    private fun starsJob(computed: Boolean = false): SyncJob =
        LibraryStars.job(env.store.job(LibraryStars.jobId("mdst")), dst, computed, "Stars", "Whole library", "Stars only").also { env.store.upsertJob(it) }

    @Test fun theWholeLibrarysStarsGoOnWithoutAPlaylist() = runBlocking {
        files()
        val r = SyncEngine(env).run(starsJob())
        assertNull(r.error)
        // Nothing made or added on the server: only stars.
        assertTrue(dst.lists.isEmpty())
        assertEquals(0, dst.addCalls)
        assertEquals(0, r.added)
        assertNull(env.store.job(LibraryStars.jobId("mdst"))!!.target.playlistId)
        // Alpha and Epsilon take their stars, Beta has its 3 already; Alpha's album its 5.
        assertEquals(setOf("da" to 4, "de" to 5), dst.songSets.toSet())
        assertEquals(listOf("al1" to 5), dst.albumSets)
        assertEquals(3, r.ratingsSet)
        // The rated songs, each once over both files: Alpha, Beta, Delta, Epsilon. Zeta and Gamma (only derived stars) are not looked for.
        assertEquals(4, r.sourceCount)
        assertEquals(setOf("alpha", "beta", "delta", "epsilon"), dst.searched)
        // Delta is not on the server: reported as any sync's not found, for the review.
        assertEquals(listOf("Delta"), r.unmatchedTracks.map { it.title })
    }

    @Test fun albumDerivedStarsGoWithTheirSwitch() = runBlocking {
        files()
        val r = SyncEngine(env).run(starsJob(computed = true))
        assertNull(r.error)
        assertTrue(dst.songSets.toString(), "dc" to 2 in dst.songSets)
        assertEquals(5, r.sourceCount)
    }

    @Test fun theSecondRunUsesTheSavedMatchesAndOneListing() = runBlocking {
        // Enough songs known only by their saved match for one listing of the server to be cheaper than asking each.
        val many = (1..60).map { song("", "Song $it", rating = 1 + it % 5) }
        dst.catalogue += (1..60).map { song("s$it", "Song $it", albumId = "a$it") }
        LocalFilesProvider.importTracks(env, "Library", many)
        val engine = SyncEngine(env)
        assertNull(engine.run(starsJob()).error)
        val firstSearches = dst.searches
        dst.songSets.clear()
        val second = engine.run(starsJob())
        assertNull(second.error)
        // No new search, one listing, no call per song; the stars the server still lacks are set again.
        assertEquals(firstSearches, dst.searches)
        assertTrue(dst.libraryReads <= 1)
        assertEquals(0, dst.songReads)
        assertEquals(60, dst.songSets.size)
    }

    @Test fun aSongSettledByHandGetsItsStarsNowAndNothingIsAdded() = runBlocking {
        files()
        val job = starsJob()
        val engine = SyncEngine(env)
        val r = engine.run(job)
        val delta = r.unmatchedTracks.single()
        val chosen = song("dx", "Delta (Remaster)", albumId = "al3")
        engine.resolveManually(job, r.id, delta, chosen)
        assertTrue("dx" to 2 in dst.songSets)
        assertEquals(0, dst.addCalls)
        // A review answered with another song: no playlist to fix, the stars move to the chosen one.
        engine.replaceMatch(job, r.id, MatchReview(delta, chosen, 0.5), song("dy", "Delta", albumId = "al3"))
        assertTrue("dy" to 2 in dst.songSets)
        assertEquals(0, dst.addCalls)
    }

    @Test fun theWholeLibraryIsEveryFileOnceKeepingTheRatedCopy() = runBlocking {
        LocalFilesProvider.importTracks(env, "Old", listOf(song("", "Alpha", rating = 4)))
        LocalFilesProvider.importTracks(env, "New", listOf(song("", "Alpha"), song("", "Beta", rating = 1)))
        // A dated backup of another service's playlist is not part of the library.
        LocalFilesProvider.importTracks(env, "Navidrome - Mix (2026-11-30 10.00)", listOf(song("", "Omega", rating = 5)))
        val all = LocalFilesProvider.tracks(env, LocalFilesProvider.ALL_ID)
        assertEquals(listOf("Alpha", "Beta"), all.map { it.title }.sorted())
        assertEquals(4, all.single { it.title == "Alpha" }.rating)
        // Not a file of its own: not listed, no version.
        assertFalse(LocalFilesProvider.playlists(env).any { it.id == LocalFilesProvider.ALL_ID })
        assertNull(LocalFilesProvider.playlistVersion(env, LocalFilesProvider.ALL_ID))
    }

    @Test fun askingAgainKeepsTheSameSync() {
        val first = starsJob(computed = false)
        val again = starsJob(computed = true)
        assertEquals(first.id, again.id)
        assertTrue(again.starsOnly && again.copyRatings && again.copyComputedRatings)
        assertTrue(LibraryStars.isWholeLibrary(again))
        assertEquals(1, env.store.data.jobs.count { it.starsOnly })
    }
}
