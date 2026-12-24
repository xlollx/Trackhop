package com.xlollx.songport.providers

import com.xlollx.songport.Features
import com.xlollx.songport.platform.Env
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gaana's favourites come a page at a time with no count: they give and receive in a multi sync, and are not kept equal. */
class GaanaLikesTest {
    /** The rule asks Gaana nothing: no call is answered here. */
    private val env = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Env::class.java)) { _, m, _ -> error("asked ${m.name}") } as Env

    @Test fun theFavouritesAreNotKeptEqual() {
        val was = Features.build
        Features.build = true
        try {
            val r = roleOf(GaanaBridgeProvider(), MusicProvider.LIKED_ID, env)
            assertTrue(r.gives && r.receives && r.removes)
            assertEquals(Why.LIKES_NOT_COUNTED, r.noEqual)
            assertTrue("its playlists are", roleOf(GaanaBridgeProvider(), "5550001", env, owned = true).equal)
            assertTrue(serviceRole(env, GaanaBridgeProvider()).equal)
        } finally { Features.build = was }
    }

    /** The rule of the likes over the Bridge: kept equal where they come counted or in one answer, and only there. */
    @Test fun whereTheLikesAreCountedTheyAreKeptEqual() {
        val was = Features.build
        Features.build = true
        try {
            assertEquals(Why.LIKES_NOT_COUNTED, roleOf(AudiomackBridgeProvider(), MusicProvider.LIKED_ID, env).noEqual)
            for (p in listOf<MusicProvider>(SpotifyBridgeProvider(), DeezerBridgeProvider(), QobuzBridgeProvider(), AnghamiBridgeProvider(), SoundCloudBridgeProvider())) {
                assertEquals(p.id, null, roleOf(p, MusicProvider.LIKED_ID, env).noEqual)
            }
            // LiveOne's presets come in one answer too, but it never removes one.
            assertEquals(Why.CANNOT_REMOVE, roleOf(LiveOneBridgeProvider(), MusicProvider.LIKED_ID, env).noEqual)
        } finally { Features.build = was }
    }
}
