package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.RatingWriter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The stars of an iTunes library on Plex (#80): set where the user gave none, theirs changed only when they say so. */
class PlexStarsTest : ContractTest() {
    private val host = "plex.example.org"
    private val plex = PlexProvider()

    @Before fun signIn() {
        env.tokens.set(plex.id, Tokens("a-token", extra = mapOf("url" to "https://$host", "machine" to "m1"), userName = host))
    }

    /** What `/library/metadata/{key}` answers, rated [rating] of 10 (null: never rated). */
    private fun rated(rating: Double?, key: String = "7") =
        json("""{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"$key","parentRatingKey":"70","title":"Song","grandparentTitle":"Band","parentTitle":"Album","duration":200000${rating?.let { ",\"userRating\":$it" } ?: ""}}]}}""")
    private suspend fun set(stars: Int, now: Double?): Boolean { rated(now); return plex.setSongRating(env, "7", stars) }
    private fun asked() = assertCall(next(), "GET", host, "/library/metadata/7")
    private fun wrote(rating: String) = next().let { assertCall(it, "PUT", host, "/:/rate"); assertEquals("7", it.query("key")); assertEquals(rating, it.query("rating")) }

    @Test fun aPlaylistFileCanSendItsStarsToPlex() {
        assertTrue(RatingWriter.offered(LocalFilesProvider, plex))
        assertTrue(RatingWriter.of(plex)!!.keepsStars)
        assertFalse(RatingWriter.replaces(env.store.data, plex))
    }

    /** Four stars are 8 of 10; the next time the source's new stars replace those Trackhop set, not others. */
    @Test fun starsGoWhereThereAreNoneAndFollowTheSource() = runBlocking {
        rated(null); json("{}")
        assertTrue(plex.setSongRating(env, "7", 4)); asked(); wrote("8")
        assertFalse("the same already", set(4, 8.0)); asked(); noMoreRequests()
        rated(8.0); json("{}")
        assertTrue(plex.setSongRating(env, "7", 2)); asked(); wrote("4")
    }

    @Test fun aRatingGivenOnPlexIsKeptUnlessTheUserSaysOtherwise() = runBlocking {
        assertFalse(set(5, 6.0)); asked()
        // Half a star is a rating too.
        assertFalse(set(5, 1.0)); asked()
        noMoreRequests()
        env.store.update { RatingWriter.replaces(it, plex, true) }
        assertTrue(RatingWriter.replaces(env.store.data, plex))
        rated(6.0); json("{}")
        assertTrue(plex.setSongRating(env, "7", 5)); asked(); wrote("10")
        env.store.update { RatingWriter.replaces(it, plex, false) }
        // Changed on Plex since: the user's again.
        assertFalse(set(4, 7.0)); asked(); noMoreRequests()
    }

    /** The ratingKeys of another server are other songs: what was set on the first says nothing there. */
    @Test fun starsSetOnAnotherServerAreNotThisOnes() = runBlocking {
        rated(null); json("{}")
        plex.setSongRating(env, "7", 4); asked(); wrote("8")
        env.tokens.set(plex.id, Tokens("a-token", extra = mapOf("url" to "https://$host", "machine" to "m2"), userName = host))
        assertFalse(set(2, 8.0)); asked(); noMoreRequests()
    }

    @Test fun albumsAreRatedTheSameWay() = runBlocking {
        rated(9.0); assertEquals(5, plex.albumRating(env, "7")); asked()
        rated(null); assertEquals(0, plex.albumRating(env, "7")); asked()
        rated(null); json("{}")
        assertTrue(plex.setAlbumRating(env, "7", 3)); asked(); wrote("6")
        rated(6.0); plex.song(env, "7")!!.let { assertEquals(3, it.rating); assertEquals("70", it.albumId) }; asked()
    }

    @Test fun aSongNoLongerThereIsAnErrorNotARating() = runBlocking {
        json("""{"MediaContainer":{"size":0}}""")
        assertTrue(runCatching { plex.setSongRating(env, "7", 4) }.exceptionOrNull() is ProviderException)
        asked(); noMoreRequests()
    }

    /** Liked by a sync, then given the stars of the library: taking the like away leaves them. */
    @Test fun aLikeTakenAwayLeavesTheStarsCopiedSince() = runBlocking {
        rated(null); json("{}")
        plex.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))); asked(); wrote("10")
        env.store.update { RatingWriter.replaces(it, plex, true) }
        rated(10.0); json("{}")
        assertTrue(plex.setSongRating(env, "7", 4)); asked(); wrote("8")
        assertEquals(setOf("7"), plex.removeTracksReportingKept(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))))
        noMoreRequests()
    }

    /** A like is five stars: the user's own three come back when the like goes. */
    @Test fun aLikeTakenAwayGivesTheUsersStarsBack() = runBlocking {
        rated(7.0); json("{}")
        plex.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))); asked(); wrote("10")
        json("{}")
        assertEquals(emptySet<String>(), plex.removeTracksReportingKept(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))))
        wrote("7")
        // Five stars already, given by the user: nothing to write, and nothing of Trackhop's to take away.
        rated(10.0)
        plex.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))); asked()
        assertEquals(setOf("7"), plex.removeTracksReportingKept(env, MusicProvider.LIKED_ID, listOf(Track("7", "Song"))))
        noMoreRequests()
    }
}
