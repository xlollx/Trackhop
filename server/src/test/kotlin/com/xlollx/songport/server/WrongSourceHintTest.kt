package com.xlollx.songport.server

import com.xlollx.songport.providers.PlaylistUrlProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SoundCloudPublic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A link pasted for the wrong source points to the service it belongs to (#163). */
class WrongSourceHintTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var web: Web

    @Before fun setUp() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "https://songport.example.org")
        web = Web(env, Runner(env), Auth(env), "sekret", "test")
    }

    /** The store package's connectors (some tests below) are not left installed for the next test. */
    @After fun restoreConnectors() { installServerConnectors() }

    private val soundcloud = "https://soundcloud.com/someone/sets/road-trip"
    private val spotify = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
    private val youtube = "https://music.youtube.com/playlist?list=PLabc-123_x"
    private val deezer = "https://www.deezer.com/it/playlist/1234567"
    private val tidal = "https://tidal.com/browse/playlist/12345678-1234-1234-1234-123456789abc"
    private val apple = "https://music.apple.com/it/playlist/le-mie-canzoni/pl.u-8aAVZjvtLLlN2o"

    @Test fun soundCloudLinkPointsToSoundCloud() {
        val hint = web.wrongSourceHint(PlaylistUrlProvider, soundcloud)
        assertTrue("hint was: $hint", hint?.contains("SoundCloud") == true)
    }

    @Test fun playlistFileLinkHasNoHint() {
        assertNull(web.wrongSourceHint(PlaylistUrlProvider, "https://example.org/list.xspf"))
    }

    @Test fun soundCloudLinkOnSoundCloudHasNoHint() {
        val soundCloud = Providers.byId(SoundCloudPublic.SERVICE) ?: return
        assertNull(web.wrongSourceHint(soundCloud, "https://soundcloud.com/someone/sets/road-trip"))
    }

    @Test fun anAvailableServiceIsToBePickedAsTheSource() {
        // Called by the service's plain name, as the app says it: not the connector's label, "SoundCloud (public links, unofficial)".
        val label = Providers.services().first { it.serviceId == SoundCloudPublic.SERVICE }.label(env)
        assertTrue(label, label.startsWith("SoundCloud ("))
        assertEquals("This is a link to SoundCloud: pick SoundCloud as the source.", web.wrongSourceHint(PlaylistUrlProvider, soundcloud))
        assertEquals("This is a link to TIDAL: pick TIDAL as the source.", web.wrongSourceHint(PlaylistUrlProvider, tidal))
        // YouTube's links are read by YouTube Music's connectors ("youtube", "ytm"): the service is YouTube Music.
        assertEquals("This is a link to YouTube Music: pick YouTube Music as the source.", web.wrongSourceHint(PlaylistUrlProvider, youtube))
        assertEquals("This is a link to Spotify: pick Spotify as the source.", web.wrongSourceHint(PlaylistUrlProvider, spotify))
    }

    @Test fun theSentenceNamesNoRouteNorAccount() {
        for (link in listOf(soundcloud, tidal, youtube, spotify, deezer, apple, "https://music.163.com/#/playlist?id=19723756")) {
            val hint = web.wrongSourceHint(PlaylistUrlProvider, link)
            assertNotNull(link, hint)
            assertFalse(hint!!, hint.contains("(") || hint.contains("@"))
        }
    }

    @Test fun theStorePackageCannotReadSoundCloudLinksAndSaysSo() {
        installServerConnectors(officialOnly = true)
        val said = "This is a link to SoundCloud, and this version of Trackhop can't read SoundCloud links."
        assertEquals(said, web.wrongSourceHint(PlaylistUrlProvider, soundcloud))
        // A short link names no set, but it is SoundCloud's too.
        assertEquals(said, web.wrongSourceHint(PlaylistUrlProvider, "https://on.soundcloud.com/AbCdEf"))
    }

    @Test fun aServiceTheServerNeverHadIsNamedAllTheSame() {
        installServerConnectors(officialOnly = true)
        assertEquals("This is a link to NetEase Cloud Music, and this version of Trackhop can't read NetEase Cloud Music links.",
            web.wrongSourceHint(PlaylistUrlProvider, "https://music.163.com/#/playlist?id=19723756"))
        // Apple Music has no connector on a server: its own name, from the fallback table, not "Apple".
        assertEquals("This is a link to Apple Music, and this version of Trackhop can't read Apple Music links.",
            web.wrongSourceHint(PlaylistUrlProvider, apple))
    }

    @Test fun aConnectorsOwnLinksAreNoNewsWhicheverRouteItTakes() {
        // YouTube Music's cookie connector is "ytm", its links "youtube"; Spotify's web route is "spotify_bridge".
        val ytm = Providers.services().first { it.serviceId == YtmServerProvider.SERVICE }
        assertNull(web.wrongSourceHint(ytm, youtube))
        assertNull(web.wrongSourceHint(ytm, "https://www.youtube.com/watch?v=abc&list=PLabc-123_x"))
        val spotifyWeb = Providers.services().first { it.serviceId == SpotifyWebServerProvider.SERVICE }
        assertNull(web.wrongSourceHint(spotifyWeb, spotify))
        val deezerWeb = Providers.services().first { it.serviceId == DeezerWebServerProvider.SERVICE }
        assertNull(web.wrongSourceHint(deezerWeb, deezer))
        // Another service's link still is news to them.
        assertEquals("This is a link to Spotify: pick Spotify as the source.", web.wrongSourceHint(ytm, spotify))
        assertEquals("This is a link to YouTube Music: pick YouTube Music as the source.", web.wrongSourceHint(spotifyWeb, youtube))
    }

    @Test fun nothingIsSaidOfWhatIsNoLink() {
        assertNull(web.wrongSourceHint(PlaylistUrlProvider, "ciao"))
        assertNull(web.wrongSourceHint(PlaylistUrlProvider, "https://soundcloud.com/someone/a-track"))
    }
}
