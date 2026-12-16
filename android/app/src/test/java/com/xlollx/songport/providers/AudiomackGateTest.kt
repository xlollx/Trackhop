package com.xlollx.songport.providers

import com.xlollx.songport.BuildConfig
import com.xlollx.songport.sync.SessionKeepAlive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audiomack with an account is an unofficial route (its support says there is no public API): in the
 * GitHub and F-Droid builds it is built in, in the Google Play build it is offered only through a
 * connector plugin that has it, never by itself. The build flavours differ in [BuiltIn.available]
 * (a constant: true in "full", false in the store builds), which [AudiomackBridgeProvider.offered]
 * takes as its first argument.
 */
class AudiomackGateTest {
    @Test fun neverOfferedWithoutBuiltInConnectorsOrAPluginThatAnswers() {
        // Google Play, no plugin installed.
        assertFalse(AudiomackBridgeProvider.offered(builtIn = false, pluginInstalled = false) { true })
        // Google Play with a plugin from before Audiomack: it does not answer the status call.
        assertFalse(AudiomackBridgeProvider.offered(builtIn = false, pluginInstalled = true) { false })
        // Google Play with a plugin that has it.
        assertTrue(AudiomackBridgeProvider.offered(builtIn = false, pluginInstalled = true) { true })
        // GitHub and F-Droid: built in.
        assertTrue(AudiomackBridgeProvider.offered(builtIn = true, pluginInstalled = true) { true })
    }

    @Test fun aBuildWithoutConnectorsDoesNotEvenAskTheStatusCall() {
        var asked = false
        assertFalse(AudiomackBridgeProvider.offered(builtIn = false, pluginInstalled = false) { asked = true; true })
        assertFalse(asked)
    }

    @Test fun itIsAPluginBasedUnofficialAlphaRouteWithoutReorderOrRename() {
        val p = AudiomackBridgeProvider()
        assertEquals("audiomack_web", p.serviceId)
        assertTrue(p.pluginBased)
        assertTrue(p.alpha)
        assertFalse(p.canReorder)
        assertFalse(p.canRenamePlaylists)
        assertTrue(p.canDeletePlaylists)
        assertTrue(p.supportsLikedSongs && p.supportsLikedTarget)
        assertFalse("the search gives no ISRC", p.searchesByIsrc)
        assertEquals("provider_note_audiomack_web", p.noteName)
        assertEquals("audiomack.status", p.statusMethod)
    }

    @Test fun theFullBuildCarriesTheConnectorsInside() {
        // Flavours "full" and "fdroid": built in. The store builds' ("play", "appgallery") BuiltIn says false and
        // gives no sign-in screen: Audiomack is offered there only by a plugin that has it.
        assertEquals(!BuildConfig.STORE_BUILD, BuiltIn.available)
        assertEquals(!BuildConfig.STORE_BUILD, BridgePlugin.builtIn)
        assertEquals(!BuildConfig.STORE_BUILD, AudiomackBridgeProvider.offered(BuiltIn.available, pluginInstalled = false) { true })
    }

    @Test fun itsSessionIsKeptAliveLikeEveryWebConnectorsWithItsAccounts() {
        val t = SessionKeepAlive.TARGETS.single { it.service == "audiomack_web" }
        assertEquals("audiomack.keepAlive", t.method)
        assertTrue(t.slots)
    }
}
