package com.xlollx.songport.providers

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The one rule of what a playlist can do in a multi sync ([roleOf]): a case for every reason, on the connectors it is about. */
class PlaylistRoleTest {
    private lateinit var env: ContractEnv
    private val liked = MusicProvider.LIKED_ID

    @Before fun setUp() { env = ContractEnv(); Features.build = true; AppleMusicProvider.fullListWrites = true }
    @After fun tearDown() { Features.build = false; AppleMusicProvider.fullListWrites = false; LastFmProvider.refusedBuildKey = null }

    private fun role(p: MusicProvider, id: String?, owned: Boolean? = null) = roleOf(p, id, env, owned)
    /** Nothing is missing: it gives, receives, loses songs and is kept equal. */
    private fun assertEqual(r: PlaylistRole) = assertEquals(listOf(null, null, null, null), listOf(r.noGive, r.noReceive, r.noRemove, r.noEqual))
    private fun assertOnlyGives(why: Why, r: PlaylistRole) {
        assertNull(r.noGive)
        assertEquals(listOf(why, why, why, why), listOf(r.noReceive, r.noRemove, r.noExact, r.noEqual))
    }

    @Test fun aPlaylistOfTheUsersOnAFullServiceDoesEverything() {
        for (p in listOf(SpotifyProvider(), DeezerProvider(), TidalProvider(), SubsonicProvider(), JellyfinProvider(), PlexProvider())) {
            assertEqual(role(p, "x", owned = true)); assertEqual(role(p, "x")); assertEqual(role(p, null))
            assertTrue(p.id, role(p, "x").exact)
        }
    }

    @Test fun likedSongsAreNeverAnExactCopy() {
        val r = role(SpotifyProvider(), liked)
        assertEqual(r)
        assertEquals(Why.LIKES_WOULD_GO, r.noExact)
    }

    @Test fun likesThatAreNotAllListedOnlyReceive() {
        val r = role(YouTubeProvider(), liked)
        assertEquals(Why.LIKES_NOT_ALL_LISTED, r.noGive); assertEquals(Why.LIKES_NOT_ALL_LISTED, r.noEqual)
        assertTrue(r.receives && r.removes)
        assertEqual(role(YouTubeProvider(), "x"))
    }

    /** A list of likes that nobody counts: a page left out looks like likes taken back, so what is missing there is never passed on. */
    @Test fun likesThatNobodyCountsAreNotKeptEqual() {
        val uncounted = object : com.xlollx.songport.sync.MemoryService("uncounted") { override val supportsLikedSongs = true; override val supportsLikedTarget = true }
        for (p in listOf<MusicProvider>(AudiusProvider(), uncounted)) {
            val r = role(p, liked)
            assertTrue(p.id, r.gives && r.receives && r.removes)
            assertEquals(p.id, Why.LIKES_NOT_COUNTED, r.noEqual)
            assertEqual(role(p, "x", owned = true))
        }
        // Counted, held to the server's count by the connector, or all in one answer.
        for (p in listOf(SpotifyProvider(), DeezerProvider(), TidalProvider(), JellyfinProvider(), EmbyProvider(), PlexProvider(), SubsonicProvider(), KodiProvider())) assertEqual(role(p, liked))
    }

    @Test fun aServiceThatIsOnlyReadOnlyGives() {
        for (p in listOf(KkboxProvider(), MalojaProvider(), KoitoProvider(), CloneHeroProvider(), SoundCloudProvider)) assertOnlyGives(Why.READ_ONLY_SERVICE, role(p, "x"))
    }

    @Test fun someoneElsesPlaylistOnlyGives() {
        assertOnlyGives(Why.NOT_YOURS, role(SpotifyProvider(), "x", owned = false))
        assertOnlyGives(Why.NOT_YOURS, roleOf(env, SpotifyProvider(), Playlist("x", "Theirs", ownedByMe = false)))
        assertOnlyGives(Why.NOT_YOURS, role(AppleMusicProvider(), "pl.abc"))
        assertEqual(role(SpotifyProvider(), liked, owned = false))
    }

    @Test fun aServiceThatOnlyAddsReceives() {
        AppleMusicProvider.fullListWrites = false
        for ((p, id) in listOf<Pair<MusicProvider, String>>(AppleMusicProvider() to "p.x", JamendoProvider() to liked)) {
            val r = role(p, id)
            assertTrue(r.gives && r.receives)
            assertEquals(Why.CANNOT_REMOVE, r.noRemove); assertEquals(Why.CANNOT_REMOVE, r.noEqual)
        }
        assertEquals(Why.CANNOT_REMOVE, role(AppleMusicProvider(), "p.x").noExact)
    }

    @Test fun appleIsAsItAnsweredForThisAccount() {
        val apple = AppleMusicProvider()
        assertEqual(role(apple, "p.x"))
        env.keyValues("apple_full_list_write")["apple"] = "replaces"
        assertEqual(role(apple, "p.x"))
        for (no in listOf("refused 405", "ignored", "appends")) {
            env.keyValues("apple_full_list_write")["apple"] = no
            assertEquals(Why.REFUSED_FOR_ACCOUNT, role(apple, "p.x").noEqual)
            assertTrue(role(apple, "p.x").receives)
            assertEquals("another account was not asked yet", null, role(AppleMusicProvider("2"), "p.x").noEqual)
            assertNull("the service's own facts alone say nothing of the account", roleOf(apple, "p.x").noEqual)
        }
        // The favorites: added to, not read back and never taken from.
        assertEquals(Why.LIST_NOT_READABLE, role(apple, liked).noEqual)
    }

    @Test fun jamendosPlaylistsAreOnlyRead() {
        assertOnlyGives(Why.LIST_NOT_WRITABLE, role(JamendoProvider(), "123"))
        assertEquals(Why.LIST_NOT_WRITABLE, role(JamendoProvider(), null).noReceive)
        val service = serviceRole(env, JamendoProvider())
        assertNull("its liked songs do", service.noReceive)
        assertEquals(Why.CANNOT_REMOVE, service.noRemove)
    }

    @Test fun whatAGameOrKodiIsGivenIsNotReadBack() {
        for (p in listOf(OsuProvider(), BeatSaberProvider(), KodiProvider())) {
            for (id in listOf(null, "out:1")) {
                val r = role(p, id)
                assertTrue(p.id, r.gives && r.receives && r.removes && r.exact)
                assertEquals(p.id, Why.CHANGES_NOT_READ_BACK, r.noEqual)
            }
            assertOnlyGives(Why.LIST_NOT_WRITABLE, role(p, "theirs.m3u"))
        }
        assertEqual(role(KodiProvider(), liked))
    }

    @Test fun listenBrainzNeedsItsToken() {
        env.tokens.set("listenbrainz", Tokens("x", userName = "x"))
        assertOnlyGives(Why.NEEDS_SIGN_IN, role(ListenBrainzProvider(), "x", owned = true))
        assertEquals(Why.NEEDS_SIGN_IN, role(ListenBrainzProvider(), liked).noEqual)
        env.tokens.set("listenbrainz", Tokens("x", userName = "x", extra = mapOf("token" to "t")))
        assertEqual(role(ListenBrainzProvider(), "x", owned = true))
        assertEqual(role(ListenBrainzProvider(), liked))
    }

    /** Loved and unloved through the documented API: full members once signed in with the password. */
    @Test fun lovedTracksAreKeptEqualOnceSignedInWithThePassword() {
        for (p in listOf(LastFmProvider(), LibreFmProvider())) {
            env.tokens.set(p.id, Tokens("x", userName = "x"))
            assertOnlyGives(Why.NEEDS_SIGN_IN, role(p, liked).copy(noExact = Why.NEEDS_SIGN_IN))
            env.tokens.set(p.id, Tokens("x", userName = "x", extra = mapOf("sk" to "s")))
            assertEqual(role(p, liked))
            assertEquals(Why.LIKES_WOULD_GO, role(p, liked).noExact)
            assertOnlyGives(Why.LIST_NOT_WRITABLE, role(p, LastFmProvider.TOP_MONTH_ID))
            assertEquals(Why.NOT_A_PLAYLIST, role(p, MusicProvider.RECENT_ID).noGive)
            assertTrue(serviceRole(env, p).equal)
        }
        // A key Last.fm refuses in this run: nothing is loved, whatever the sign-in.
        com.xlollx.songport.platform.BuildDefaults.values = mapOf("LASTFM_API_KEY" to "K")
        try {
            LastFmProvider.refusedBuildKey = "K"
            assertEquals(Why.REFUSED_FOR_ACCOUNT, role(LastFmProvider(), liked).noEqual)
        } finally { com.xlollx.songport.platform.BuildDefaults.values = emptyMap() }
    }

    @Test fun albumsAndArtistsAreNoListOfSongs() {
        for (id in listOf(MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID, MusicProvider.PODCASTS_ID, MusicProvider.RECENT_ID))
            assertEquals(Why.NOT_A_PLAYLIST, role(SpotifyProvider(), id).noGive)
    }

    @Test fun aConnectorThatFailsToSayDecidesNothing() {
        val p = object : com.xlollx.songport.sync.MemoryService("rolefail") {
            override fun limits(ctx: com.xlollx.songport.platform.Env, playlistId: String?): PlaylistLimits = throw IllegalStateException("no store")
        }
        assertEqual(role(p, "x"))
    }
}
