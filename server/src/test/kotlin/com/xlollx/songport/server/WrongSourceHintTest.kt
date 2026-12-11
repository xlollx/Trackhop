package com.xlollx.songport.server

import com.xlollx.songport.providers.PlaylistUrlProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SoundCloudPublic
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A link pasted for the wrong source points to the service it belongs to (#163). */
class WrongSourceHintTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var web: Web

    @Before fun setUp() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "https://songport.example.org")
        web = Web(env, Runner(env), Auth(env), "sekret", "test")
    }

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
}
