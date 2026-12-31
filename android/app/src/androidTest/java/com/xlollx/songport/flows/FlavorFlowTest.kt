package com.xlollx.songport.flows

import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.platform.env
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What differs between the two builds, on the real connector list of this build (nothing signed
 * in, nothing fetched): the GitHub/F-Droid build ("full") carries the web connectors (Deezer's web
 * route, its official one being kept from new users, SoundCloud's account) and SoundCloud links; the Google Play build
 * ("play") hides plugin-only services unless a plugin is installed (never naming Amazon Music, SoundCloud or Deezer: a line says why there is no Deezer),
 * explains plugins only in Settings (no name, no link anywhere), and says it shows a banner.
 */
@RunWith(AndroidJUnit4::class)
class FlavorFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    override val connectedAtStart = emptyList<String>()
    private val full get() = !BuildConfig.STORE_BUILD

    private fun openServicePicker() {
        installConnectors()
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.connectors_empty_title))
        click(s(R.string.connector_add))
        waitChooser()
    }

    @Test
    fun servicePickerMatchesTheBuild() {
        openServicePicker()
        // Everywhere: the services with an official API, each under its kind's card.
        clickInDialog(s(R.string.services_group_streaming))
        listOf("Spotify", "TIDAL").forEach { waitListed(it) }
        back()
        clickInDialog(s(R.string.services_group_servers))
        listOf("Jellyfin", "Plex").forEach { waitListed(it) }
        back()
        // Never a greyed-out list of what this build cannot reach: only what it offers.
        assertFalse(exists(s(R.string.services_group_unavailable)))
        clickInDialog(s(R.string.services_group_streaming))
        waitText("Spotify")
        if (full) {
            // Deezer is offered by its web route; the official one is not offered to new users.
            waitListed("Deezer")
            waitListed("Amazon Music")
            // Spotify can be reached two ways here: the family page lists both routes.
            openServiceRow("Spotify")
            waitText(s(R.string.connector_pick_hint))
            assertTrue(exists(s(R.string.route_easy)))
            assertTrue(exists(s(R.string.route_official)))
        } else {
            // The services with no official API are not named at all.
            assertFalse(exists("Amazon Music"))
            assertFalse(exists("SoundCloud"))
            // Deezer is not offered to new users: no row, and at the end of Streaming a plain line says why.
            assertFalse(exists("Deezer"))
            waitListed(s(R.string.deezer_why_title))
            assertFalse(exists("Deezer"))
            // Only the official Spotify route: the first account goes straight to its sign-in, no name asked.
            openServiceRow("Spotify")
            waitFor("Spotify added") { "spotify" in store.data.settings.connectors }
            assertFalse("no name asked for a first account", exists(s(R.string.connector_name_label)))
        }
    }

    @Test
    fun deezerAndSoundCloudMatchTheBuild() {
        openServicePicker()
        clickInDialog(s(R.string.services_group_streaming))
        waitText("Spotify")
        // The official Deezer is not offered to new users on this build (no app id of its own).
        assertTrue("the test build has no Deezer app id", com.xlollx.songport.ui.deezerOfficialWithheld(app))
        if (full) {
            waitListed("Deezer")
            waitListed("SoundCloud")
            // Deezer has its web route only: its page says why the official one is missing.
            openServiceRow("Deezer")
            waitText(s(R.string.deezer_why_official_title))
            assertTrue(exists(s(R.string.deezer_why_body)))
            assertFalse("no choice of routes for one route", exists(s(R.string.connector_pick_hint)))
            // The web route is stable: no stage label on it.
            assertFalse("the web route carries no alpha label", exists(s(R.string.alpha)))
            assertFalse("no official route to call beta", exists(s(R.string.beta)))
        } else {
            // No plugin on the test device: SoundCloud and Deezer are not named, and the line at the end of Streaming says why.
            assertFalse(exists("SoundCloud"))
            assertFalse(exists(s(R.string.services_group_unavailable)))
            assertFalse(exists("Deezer"))
            waitListed(s(R.string.deezer_why_title))
            assertTrue(exists(s(R.string.deezer_why_body)))
        }
    }

    @Test
    fun deezerWebIsStableAndSoundCloudAccountIsBeta() {
        installConnectors()
        // The flags themselves are ProviderFlagsTest's (a unit test); here, how each one's card in Accounts shows them.
        store.updateSettings { it.copy(connectors = listOf("deezer_bridge")) }
        store.flush()
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText("Deezer", substring = true)
        assertFalse("Deezer (web)'s card has no alpha label", exists(" · " + s(R.string.alpha), substring = true))
        assertFalse(exists(s(R.string.alpha_note)))
        assertFalse(exists(s(R.string.beta_note)))
        store.updateSettings { it.copy(connectors = listOf("soundcloud")) }
        store.flush()
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.beta_note))
        assertFalse("SoundCloud's card has no alpha note", exists(s(R.string.alpha_note)))
    }

    @Test
    fun pluginsSectionOnlyInThePlayBuild() {
        installConnectors()
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_free_note))
        // What a plugin is, as the section's description (1.2.8), and where plugins are published,
        // as its footer (1.2.6): each its own line.
        assertEquals("the neutral plugins section", !full, exists(s(R.string.plugins_desc)))
        assertEquals("where plugins are published", !full, exists(s(R.string.plugins_where)))
        // No plugin on the test device: the Play build says so, and names nothing.
        if (!full) waitText(s(R.string.plugins_none))
    }

    /** Which no sync can write in: its row is in the search of the other builds only. */
    @Test
    fun newPipeIsNamedOnlyOutsideTheStores() {
        openServicePicker()
        compose.onNode(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.CHOOSER_SEARCH_TAG)).performTextReplacement("newpipe")
        if (full) waitText("NewPipe")
        else {
            waitText(s(R.string.chooser_no_results, "newpipe"))
            assertFalse(exists("NewPipe"))
        }
    }

    @Test
    fun theAppIsCalledTrackhopInEveryBuild() {
        assertEquals("Trackhop", s(R.string.app_name))
    }

    @Test
    fun soundCloudLinksOnlyInTheFullBuild() {
        installConnectors()
        // One SoundCloud service in both builds: the account connector, which also reads public links.
        assertNotNull(Providers.byId("soundcloud"))
        assertEquals(1, Providers.all().count { it.id == "soundcloud" })
        // A pasted link has somewhere to go only where SoundCloud is read without a plugin.
        val reader = com.xlollx.songport.providers.linkProvider(app, "soundcloud")
        if (full) assertNotNull(reader) else assertNull(reader)
        if (full) assertTrue(reader!!.canRead(app.env, "label/sets/night-drive"))
        assertEquals(full, com.xlollx.songport.providers.BuiltIn.available)
        assertEquals(full, com.xlollx.songport.providers.BridgePlugin.builtIn)
    }

    /** The public links of LINE MUSIC, AWA and Migu Music are read by the other builds only, and there as a source only. */
    @Test
    fun theLinkSourcesAreOnlyInTheFullBuild() {
        installConnectors()
        val links = listOf(
            "https://music.line.me/webapp/playlist/upi0000000000",
            "https://s.awa.fm/playlist/aaaaaaaaaaaaaaaaaaaaaaaaaa",
            "https://music.migu.cn/v3/music/playlist/100000001",
        ).map { com.xlollx.songport.sync.PlaylistLinks.parse(it)!! }
        for (link in links) {
            val reader = com.xlollx.songport.providers.linkProvider(app, link.providerId)
            assertEquals(link.providerId, full, reader != null)
            if (reader != null) {
                assertTrue(reader.canRead(app.env, link.playlistId))
                assertFalse(reader.canWrite)
                assertFalse(reader.requiresAuth)
            }
        }
    }

    @Test
    fun aboutSaysTheAppIsFree() {
        installConnectors()
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_free_note))
    }
}
