package com.xlollx.songport.ui

import com.xlollx.songport.R
import com.xlollx.songport.providers.*
import com.xlollx.songport.ui.ConnectNotice.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The notice before connecting says of each connector only what is true of it. */
class ConnectNoticeTest {
    @Before fun setUp() = installConnectors()
    @After fun back() = Providers.install(Providers.engineFactories())

    private fun texts(p: MusicProvider) = ConnectNotice.lines(p).map { it.text }

    @Test fun aServerOfOnesOwnIsNoAccountElsewhere() {
        for (p in listOf(SubsonicProvider(), JellyfinProvider(), EmbyProvider(), KoelProvider(), FunkwhaleProvider(), SynologyProvider(), LyrionProvider(), MopidyProvider(), MalojaProvider()))
            assertEquals(p.serviceId, listOf(R.string.connect_where_server, R.string.connect_noserver, R.string.connect_forget), texts(p))
        assertEquals(listOf(R.string.connect_where_plex, R.string.connect_noserver, R.string.connect_forget), texts(PlexProvider()))
        assertEquals(listOf(R.string.connect_where_server, R.string.connect_files, R.string.connect_noserver, R.string.connect_forget), texts(KodiProvider()))
    }

    /** Beat Saber said "your server details", "from your Beat Saber account": it has neither. */
    @Test fun beatSaberHasNeitherAServerNorAnAccount() {
        val p = BeatSaberProvider()
        assertEquals(listOf(R.string.connect_player, R.string.connect_files, R.string.connect_noserver, R.string.connect_forget), texts(p))
        assertEquals("ScoreSaber, BeatLeader, BeatSaver", ConnectNotice.lines(p).single { it.text == R.string.connect_noserver }.arg)
    }

    /** A connector that asks for a name or a key has a sentence of its own for it: a new one is added to [ConnectNotice]. */
    @Test fun everyConnectorWithoutAServerSaysWhatItAsksFor() {
        val own = mapOf(
            BeatSaberProvider.SERVICE to R.string.connect_player, OsuProvider.SERVICE to R.string.connect_own_app, AlbumsGeneratorProvider.SERVICE to R.string.connect_project,
            KkboxProvider.SERVICE to R.string.connect_catalogue, LastFmProvider.SERVICE to R.string.connect_optional_password,
            LibreFmProvider.SERVICE to R.string.connect_optional_password, ListenBrainzProvider.SERVICE to R.string.connect_optional_token,
        )
        assertEquals(own, Providers.services().filter { it.requiresAuth && ConnectNotice.kind(it) == Kind.DETAILS }.associate { it.serviceId to texts(it).first() })
        assertTrue(R.string.connect_key_stays in texts(KkboxProvider()))
    }

    /** Spotify's and Deezer's official sign-in open inside the app, TIDAL's and Google's in the browser: the button says which. */
    @Test fun thePageInTheAppIsNotTheBrowser() {
        for (p in listOf(SpotifyProvider(), DeezerProvider())) {
            assertEquals(p.serviceId, listOf(R.string.connect_where_page, R.string.connect_token, R.string.connect_noserver, R.string.connect_revoke), texts(p))
            assertFalse(ConnectNotice.opensBrowser(p))
        }
        for (p in listOf(TidalProvider(), YouTubeProvider(), AudiusProvider(), JamendoProvider(), IBroadcastProvider())) {
            assertEquals(p.serviceId, listOf(R.string.connect_where_oauth, R.string.connect_token, R.string.connect_noserver, R.string.connect_revoke), texts(p))
            assertTrue(ConnectNotice.opensBrowser(p))
        }
    }

    /** A web player's session can do all the account can: never "a limited permission". */
    @Test fun aWebSessionIsNoLimitedPermission() {
        val web = listOf(
            SpotifyBridgeProvider(), DeezerBridgeProvider(), AmazonBridgeProvider(), QobuzBridgeProvider(), LiveOneBridgeProvider(), AnghamiBridgeProvider(),
            GaanaBridgeProvider(), AudiomackBridgeProvider(), QqMusicBridgeProvider(), SoundCloudBridgeProvider(), TunefindBridgeProvider(), YouTubeBridgeProvider(), AppleBridgeProvider(),
        )
        for (p in web) {
            assertEquals(p.serviceId, listOf(R.string.connect_where_web, R.string.connect_session, R.string.connect_noserver), texts(p).take(3))
            assertFalse(p.serviceId, ConnectNotice.opensBrowser(p))
            assertEquals(p.serviceId, if (p.revokeUrl != null) R.string.connect_revoke else R.string.connect_forget, texts(p).last())
        }
        assertEquals("amazon.it", ConnectNotice.lines(AmazonBridgeProvider(), site = "amazon.it").first().arg)
    }

    /** "The browser may already be signed in": only where the browser is what opens. */
    @Test fun anotherAccountIsWarnedOfOnlyInTheBrowser() {
        assertTrue(R.string.connect_switch_account in texts(TidalProvider("2")))
        for (p in listOf(JellyfinProvider("2"), SpotifyProvider("2"), DeezerBridgeProvider("2"))) assertFalse(p.serviceId, R.string.connect_switch_account in texts(p))
    }
}
