package com.xlollx.songport.ui

import com.xlollx.songport.BuildConfig
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.sync.FakeProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first sheet's two groups, with this build's own connectors, and when "New sync" opens it. Runs in every flavor's unit tests. */
class FirstServicesTest {
    @After fun back() { Providers.install(Providers.engineFactories()) }

    /** The groups as a phone with this build shows them: [plugin], a connector app that answers on a store build. */
    private fun groups(plugin: Boolean = false, keyShipped: Boolean = false, ownKey: Boolean = false): FirstServices.Groups {
        installConnectors()
        val answers = BridgePlugin.builtIn || plugin
        val addable = Providers.services().filter { p -> offeredToAdd(p, BuildConfig.PLUGIN_LINKS) { answers } }
        return FirstServices.of(addable) { FirstServices.needsKey(it.setupGuide != null, configured = keyShipped || ownKey, own = ownKey) }
    }
    private fun List<MusicProvider>.names() = map { it.familyName }

    @Test fun aStoreBuildSaysWhichServicesNeedAKey() {
        org.junit.Assume.assumeTrue(BuildConfig.STORE_BUILD)
        val g = groups()
        assertEquals(listOf("Spotify", "YouTube Music", "TIDAL"), g.withKey.names())
        assertEquals(emptyList<String>(), g.ready.names())
        assertFalse("the group with the keys comes first", g.readyFirst)
        assertTrue("official routes alone", g.withKey.none { it.pluginBased })
    }

    @Test fun theBuildsWithTheWebRoutesAskNoKeyForSpotifyAndYouTube() {
        org.junit.Assume.assumeFalse(BuildConfig.STORE_BUILD)
        val g = groups()
        assertEquals(listOf("Spotify", "YouTube Music"), g.ready.names())
        assertEquals(listOf("TIDAL"), g.withKey.names())
        assertTrue(g.readyFirst)
    }

    @Test fun aStoreBuildWithAConnectorAppAsksNoKeyWhereItNeedsNone() {
        val g = groups(plugin = true)
        assertEquals(listOf("Spotify", "YouTube Music"), g.ready.names())
        assertEquals(listOf("TIDAL"), g.withKey.names())
    }

    @Test fun theServerTheFileAndTheChartsAreInEveryBuildAndAppleMusicInNone() {
        val g = groups()
        assertTrue(g.server)
        assertEquals(LocalFilesProvider.serviceId, g.files?.serviceId)
        assertNotNull(g.charts)
        assertTrue((g.ready + g.withKey).none { "Apple" in it.familyName })
    }

    @Test fun aKeyShippedWithTheBuildIsNoKeyToMakeAndTheOwnOneStillIs() {
        assertEquals(emptyList<String>(), groups(keyShipped = true).withKey.names())
        assertTrue("TIDAL" in groups(ownKey = true).withKey.names())
        assertFalse(FirstServices.needsKey(guide = false, configured = false, own = false))
    }

    @Test fun aServiceThisInstallCannotAddHasNoRow() {
        val g = FirstServices.of(listOf(FakeProvider("deezer"))) { true }
        assertEquals(emptyList<MusicProvider>(), g.withKey + g.ready)
        assertFalse(g.server)
        assertNull(g.files); assertNull(g.charts)
    }

    @Test fun newSyncOpensTheSheetOnlyWithNothingToStartFrom() {
        assertTrue(FirstServices.nothingYet(signedIn = false, keylessAdded = false, filePlaylists = false, syncs = false))
        assertFalse("a service", FirstServices.nothingYet(signedIn = true, keylessAdded = false, filePlaylists = false, syncs = false))
        assertFalse("the charts", FirstServices.nothingYet(signedIn = false, keylessAdded = true, filePlaylists = false, syncs = false))
        assertFalse("a file or a pasted list", FirstServices.nothingYet(signedIn = false, keylessAdded = false, filePlaylists = true, syncs = false))
        assertFalse("a sync already there", FirstServices.nothingYet(signedIn = false, keylessAdded = false, filePlaylists = false, syncs = true))
    }

    @Test fun theKindOfSyncIsAskedOnlyOfWhoHasOneAlready() {
        fun asks(button: Boolean = true, touring: Boolean = false, syncs: Boolean = true, others: Boolean = true) =
            FirstServices.asksKind(button, touring, syncs) { others }
        assertTrue(asks())
        assertFalse("the first sync: straight to the editor", asks(syncs = false))
        assertFalse("nothing else to choose", asks(others = false))
        assertFalse("the tour shows the editor", asks(touring = true))
        assertFalse("a shortcut goes straight to it", asks(button = false))
    }
}
