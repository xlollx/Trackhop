package com.xlollx.songport.server

import com.xlollx.songport.providers.PlaylistUrlProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SoundCloudPublic
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test fun soundCloudLinkPointsToSoundCloud() {
        val hint = web.wrongSourceHint(PlaylistUrlProvider, "https://soundcloud.com/someone/sets/road-trip")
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
        // The server names the service by its connector's label here, as it always did.
        val label = Providers.services().first { it.serviceId == SoundCloudPublic.SERVICE }.label(env)
        assertTrue(label, label.startsWith("SoundCloud"))
        assertEquals("This is a $label link: pick $label as the source.", web.wrongSourceHint(PlaylistUrlProvider, "https://soundcloud.com/someone/sets/road-trip"))
    }

    @Test fun theStorePackageCannotReadSoundCloudLinksAndSaysSo() {
        installServerConnectors(officialOnly = true)
        val said = "This is a SoundCloud link, and this version of Trackhop can't read SoundCloud links."
        assertEquals(said, web.wrongSourceHint(PlaylistUrlProvider, "https://soundcloud.com/someone/sets/road-trip"))
        // A short link names no set, but it is SoundCloud's too.
        assertEquals(said, web.wrongSourceHint(PlaylistUrlProvider, "https://on.soundcloud.com/AbCdEf"))
    }

    @Test fun aServiceTheServerNeverHadIsNamedAllTheSame() {
        installServerConnectors(officialOnly = true)
        assertEquals("This is a NetEase Cloud Music link, and this version of Trackhop can't read NetEase Cloud Music links.",
            web.wrongSourceHint(PlaylistUrlProvider, "https://music.163.com/#/playlist?id=19723756"))
    }

    @Test fun nothingIsSaidOfWhatIsNoLink() {
        assertNull(web.wrongSourceHint(PlaylistUrlProvider, "ciao"))
        assertNull(web.wrongSourceHint(PlaylistUrlProvider, "https://soundcloud.com/someone/a-track"))
    }
}
