package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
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
 * "Copy star ratings" (#80): an iTunes library's stars, kept in the playlist file, reach a server
 * that takes ratings. Set only where they differ; unrated songs and albums are never touched.
 */
class CopyRatingsTest {
    /** A server in memory that keeps ratings, as Navidrome does through `setRating`. */
    private class RatedService : MemoryService("mdst"), RatingWriter {
        val songSets = ArrayList<Pair<String, Int>>()
        val albumSets = ArrayList<Pair<String, Int>>()
        val albumRatings = HashMap<String, Int>()
        var albumReads = 0
        var refuse = false
        /** A service that leaves the stars given there as they are, as Plex does unless told otherwise. */
        var keeps = false
        /** What `getSong` answers: the song with its album id and rating. */
        val songInfo = HashMap<String, Track>()
        var songReads = 0
        override suspend fun song(ctx: Env, songId: String): Track? { songReads++; return songInfo[songId] }
        override suspend fun setSongRating(ctx: Env, songId: String, stars: Int): Boolean {
            if (refuse) throw ProviderException("mdst: not supported")
            if (keeps) return false
            songSets += songId to stars
            return true
        }
        override suspend fun albumRating(ctx: Env, albumId: String): Int { albumReads++; return albumRatings[albumId] ?: 0 }
        override suspend fun setAlbumRating(ctx: Env, albumId: String, stars: Int): Boolean {
            if (refuse) throw ProviderException("mdst: not supported")
            if (keeps) return false
            albumSets += albumId to stars
            return true
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var dst: RatedService

    private fun song(id: String, title: String, rating: Int = 0, albumRating: Int = 0, albumId: String? = null, computed: Int = 0) =
        Track(id = id, title = title, artists = listOf("Band"), album = "Album", durationMs = 200_000, rating = rating, albumRating = albumRating, albumId = albumId, computedRating = computed)

    @Before fun setUp() {
        env = ContractEnv()
        dst = RatedService()
        Providers.testDoubles = listOf(LocalFilesProvider, dst)
        // On the server: Beta already with the source's 3 stars, Gamma with 5 the source does not have.
        dst.lists["t"] = mutableListOf(song("db", "Beta", rating = 3, albumId = "al1"), song("dc", "Gamma", rating = 5, albumId = "al2"))
        dst.catalogue += listOf(song("da", "Alpha", albumId = "al1"), song("db", "Beta", rating = 3, albumId = "al1"), song("dc", "Gamma", rating = 5, albumId = "al2"))
        dst.albumRatings["al1"] = 2
        dst.albumRatings["al2"] = 4
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    /** The source as the iTunes import leaves it: a playlist file with the songs' stars. */
    private fun job(copy: Boolean, computed: Boolean = false): SyncJob {
        val file = LocalFilesProvider.importTracks(env, "Library", listOf(
            song("", "Alpha", rating = 4, albumRating = 5),
            song("", "Beta", rating = 3, albumRating = 5),
            // Unrated by hand: iTunes shows 2 hollow stars, from its album (#80).
            song("", "Gamma", computed = 2),
            song("", "Delta", rating = 2),
        ))
        return SyncJob(
            id = "j-$copy-$computed", name = "Library", source = PlaylistRef(LocalFilesProvider.id, file, file),
            target = PlaylistRef("mdst", "t", "t"), copyRatings = copy, copyComputedRatings = computed,
        ).also { env.store.upsertJob(it) }
    }

    @Test fun albumDerivedStarsAreCopiedOnlyWithTheirSwitch() = runBlocking {
        val r = SyncEngine(env).run(job(copy = true, computed = true))
        assertNull(r.error)
        // Gamma takes its 2 derived stars over the server's 5; Alpha its own 4.
        assertEquals(listOf("da" to 4, "dc" to 2), dst.songSets)
        assertEquals(3, r.ratingsSet)
        // A song rated by hand keeps its own stars, whatever its album says.
        assertEquals(3, withComputedRating(SyncJob(id = "x", name = "x", source = PlaylistRef("a", "a", "a"), target = PlaylistRef("b", "b", "b"), copyComputedRatings = true), song("", "B", rating = 3, computed = 5)).rating)
    }

    @Test fun ratingsAreSetWhereTheyDiffer() = runBlocking {
        val r = SyncEngine(env).run(job(copy = true))
        assertNull(r.error)
        assertEquals(1, r.added)
        // Alpha, just added, takes its 4 stars; Beta has its 3 already; Gamma is unrated in the source and keeps its 5.
        assertEquals(listOf("da" to 4), dst.songSets)
        // Their album: 5 stars where the server has 2, read once. Gamma's album is left alone.
        assertEquals(listOf("al1" to 5), dst.albumSets)
        assertEquals(1, dst.albumReads)
        assertEquals(2, r.ratingsSet)
    }

    @Test fun anAlbumWithTheSameStarsIsLeftAlone() = runBlocking {
        dst.albumRatings["al1"] = 5
        val r = SyncEngine(env).run(job(copy = true))
        assertEquals(emptyList<Pair<String, Int>>(), dst.albumSets)
        assertEquals(1, r.ratingsSet)
    }

    // A track the run knows only by id (no album id: a saved match) is asked once, so its album's stars come now.
    @Test fun anAlbumUnknownToTheRunIsAskedSoItsStarsComeNow() = runBlocking {
        dst.catalogue.removeAll { it.id == "da" }
        dst.catalogue += song("da", "Alpha")
        dst.songInfo["da"] = song("da", "Alpha", albumId = "al1")
        val r = SyncEngine(env).run(job(copy = true))
        assertNull(r.error)
        assertEquals(listOf("al1" to 5), dst.albumSets)
        assertEquals(1, dst.songReads)
        assertEquals(2, r.ratingsSet)
    }

    @Test fun nothingHappensWithoutTheSwitch() = runBlocking {
        val r = SyncEngine(env).run(job(copy = false))
        assertNull(r.error)
        assertEquals(1, r.added)
        assertTrue(dst.songSets.isEmpty() && dst.albumSets.isEmpty())
        assertEquals(0, dst.albumReads)
        assertEquals(0, r.ratingsSet)
    }

    /** Twelve songs with other stars there, all kept: the report counts what was written, not what was asked. */
    @Test fun starsLeftAsTheyAreAreNotCounted() = runBlocking {
        val titles = listOf("Amber", "Birch", "Cedar", "Dune", "Ember", "Fjord", "Grove", "Heath", "Islet", "Juniper", "Kelp", "Lagoon")
        dst.lists["t"] = titles.mapIndexedTo(mutableListOf()) { i, t -> song("k$i", t, rating = 2, albumId = "al1") }
        dst.catalogue += dst.lists.getValue("t")
        val file = LocalFilesProvider.importTracks(env, "Twelve", titles.map { song("", it, rating = 4, albumRating = 5) })
        val j = SyncJob(id = "j12", name = "Twelve", source = PlaylistRef(LocalFilesProvider.id, file, file), target = PlaylistRef("mdst", "t", "t"), copyRatings = true)
        env.store.upsertJob(j)
        dst.keeps = true
        val kept = SyncEngine(env).run(j)
        assertNull(kept.error)
        assertEquals(0, kept.ratingsSet)
        assertFalse(kept.notes.toString(), kept.notes.any { it.startsWith("note_ratings_failed") })
        // A service that writes them all: twelve songs and their album.
        dst.keeps = false
        assertEquals(13, SyncEngine(env).run(j).ratingsSet)
    }

    @Test fun aRefusedRatingIsANoteNotAFailure() = runBlocking {
        dst.refuse = true
        val r = SyncEngine(env).run(job(copy = true))
        assertNull(r.error)
        assertEquals(1, r.added)
        assertEquals(0, r.ratingsSet)
        assertTrue(r.notes.toString(), r.notes.contains("note_ratings_failed(2,mdst)"))
    }
}
