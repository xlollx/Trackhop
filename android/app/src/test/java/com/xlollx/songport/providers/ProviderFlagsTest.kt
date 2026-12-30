package com.xlollx.songport.providers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The alpha and beta flags, the same in both builds (FlavorFlowTest checks how the cards show them). */
class ProviderFlagsTest {
    /** Deezer (web), Qobuz and LiveOne are stable (3 December 2026): no stage label at all. */
    @Test fun deezerWebQobuzAndLiveOneAreStable() {
        for (p in listOf(DeezerBridgeProvider(), QobuzBridgeProvider(), LiveOneBridgeProvider())) {
            assertFalse(p.serviceId + " alpha", p.alpha)
            assertFalse(p.serviceId + " beta", p.beta)
            assertFalse(p.serviceId + " experimental", p.experimental)
        }
    }

    @Test fun theOfficialDeezerRouteIsNotAlpha() = assertFalse(DeezerProvider().alpha)

    /** SoundCloud with an account came out of alpha after real-account use (1.3.7) and is beta. */
    @Test fun soundCloudAccountIsBeta() {
        val sc = SoundCloudBridgeProvider()
        assertFalse("soundcloud is out of alpha", sc.alpha)
        assertTrue("soundcloud is beta", sc.beta)
    }

    /** The 2.3 connectors shown as "Preview"; the web-session ones as "Experimental". */
    @Test fun newConnectorsAreMarked() {
        for (p in listOf(AudiusProvider(), JamendoProvider(), FunkwhaleProvider(), IBroadcastProvider(), LibreFmProvider(), MalojaProvider(), KkboxProvider(), OsuProvider(), BeatSaberProvider())) {
            assertTrue(p.serviceId, p.beta)
        }
        assertTrue(TunefindBridgeProvider().alpha)
        assertTrue(AudiomackBridgeProvider().alpha)
        assertTrue(NeteaseBridgeProvider().alpha)
    }
}
