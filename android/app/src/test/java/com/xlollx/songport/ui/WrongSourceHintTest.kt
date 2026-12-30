package com.xlollx.songport.ui

import com.xlollx.songport.providers.AnghamiBridgeProvider
import com.xlollx.songport.providers.AppleBridgeProvider
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.DeezerBridgeProvider
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.GaanaBridgeProvider
import com.xlollx.songport.providers.KkboxProvider
import com.xlollx.songport.providers.PlaylistUrlProvider
import com.xlollx.songport.providers.SpotifyBridgeProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.TunefindBridgeProvider
import com.xlollx.songport.providers.YouTubeBridgeProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.sync.AnghamiPublic
import com.xlollx.songport.sync.AwaPublic
import com.xlollx.songport.sync.GaanaPublic
import com.xlollx.songport.sync.JioSaavnPublic
import com.xlollx.songport.sync.LineMusicPublic
import com.xlollx.songport.sync.MiguPublic
import com.xlollx.songport.sync.NeteasePublic
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.QqMusicPublic
import com.xlollx.songport.sync.SoundCloudPublic
import com.xlollx.songport.sync.TunefindPublic
import com.xlollx.songport.sync.WrongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A link pasted where another service's was meant: what the app says about it (#163). */
class WrongSourceHintTest {
    private val spotify = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
    private val apple = "https://music.apple.com/it/playlist/le-mie-canzoni/pl.u-8aAVZjvtLLlN2o"
    private val youtube = "https://music.youtube.com/playlist?list=PLabc-123_x"
    private val deezer = "https://www.deezer.com/it/playlist/1234567"
    private val tidal = "https://tidal.com/browse/playlist/12345678-1234-1234-1234-123456789abc"
    private val soundcloud = "https://soundcloud.com/artist-name/sets/my_set-2"
    private val soundcloudShort = "https://on.soundcloud.com/AbCdEf"
    private val netease = "https://music.163.com/#/playlist?id=19723756"
    private val qq = "https://y.qq.com/n/ryqq/playlist/7256912512"
    private val anghami = "https://play.anghami.com/playlist/5891475"
    private val gaana = "https://gaana.com/playlist/gaana-dj-bollywood-top-50-1"
    private val jioSaavn = "https://www.jiosaavn.com/featured/best-of-2000s-hindi/w,zEBfumNkQGSw2I1RxdhQ__"
    private val kkbox = "https://www.kkbox.com/tw/tc/playlist/4nUZM-TY2aVxZ2xaA-"
    private val lineMusic = "https://music.line.me/webapp/playlist/upiTestList_-01"
    private val awa = "https://s.awa.fm/playlist/official.testlist01"
    private val migu = "https://music.migu.cn/v5/#/playlist?playlistId=100200300"
    private val tunefind = "https://www.tunefind.com/show/4242/season-2/77"
    private val playlistFile = "https://example.org/lists/road%20trip.xspf"

    private val nothingOffered: (String) -> String? = { null }

    /**
     * The connector ids the app's sources go by, each with a link of its own service: the connector is not another
     * service's, whichever route it takes (YouTube Music "ytm" to the links' "youtube", the web routes "…_bridge" and "…_web").
     * Were one missing from [WrongSource.linkId], its own links would be told to be "pick YouTube Music as the source" on YouTube Music.
     */
    private val ownLinks = listOf(
        YouTubeBridgeProvider.SERVICE to youtube, YouTubeProvider.SERVICE to youtube,
        SpotifyBridgeProvider.SERVICE to spotify, SpotifyProvider.SERVICE to spotify,
        AppleBridgeProvider.SERVICE to apple, AppleMusicProvider.SERVICE to apple,
        DeezerBridgeProvider.SERVICE to deezer, DeezerProvider.SERVICE to deezer,
        TidalProvider.SERVICE to tidal,
        SoundCloudPublic.SERVICE to soundcloud,
        NeteasePublic.SERVICE to netease, QqMusicPublic.SERVICE to qq,
        AnghamiPublic.SERVICE to anghami, AnghamiBridgeProvider.SERVICE to anghami,
        GaanaPublic.SERVICE to gaana, GaanaBridgeProvider.SERVICE to gaana,
        JioSaavnPublic.SERVICE to jioSaavn, KkboxProvider.SERVICE to kkbox,
        LineMusicPublic.SERVICE to lineMusic,
        AwaPublic.SERVICE to awa,
        MiguPublic.SERVICE to migu,
        TunefindPublic.SERVICE to tunefind, TunefindBridgeProvider.SERVICE to tunefind,
        PlaylistUrlProvider.SERVICE to playlistFile,
    )

    @Test fun aConnectorsOwnLinksAreNoNewsToIt() {
        for ((connector, link) in ownLinks) {
            assertNull("$connector, $link", sourceLinkHint(link, connector) { "name" })
            // A second account of the service is the same service.
            assertNull("$connector@2, $link", sourceLinkHint(link, "$connector@2") { "name" })
        }
    }

    @Test fun aConnectorAnswersToTheIdItsLinksHave() {
        for ((connector, link) in ownLinks) assertEquals("$connector: $link", PlaylistLinks.parse(link)?.providerId, WrongSource.linkId(connector))
    }

    @Test fun aLinkOfAnotherServiceIsToBePickedWhereThisBuildHasIt() {
        val offered = { id: String -> mapOf("soundcloud" to "SoundCloud", "spotify" to "Spotify")[id] }
        assertEquals(WrongSource.Hint("soundcloud", "SoundCloud", available = true), sourceLinkHint(soundcloud, PlaylistUrlProvider.SERVICE, offered))
        assertEquals(WrongSource.Hint("soundcloud", "SoundCloud", available = true), sourceLinkHint(soundcloudShort, SpotifyBridgeProvider.SERVICE, offered))
        assertEquals(WrongSource.Hint("spotify", "Spotify", available = true), sourceLinkHint(spotify, YouTubeBridgeProvider.SERVICE, offered))
    }

    @Test fun aLinkOfAServiceThisBuildCannotReadIsSaidSo() {
        val h = sourceLinkHint(soundcloud, PlaylistUrlProvider.SERVICE, nothingOffered)!!
        assertEquals("soundcloud", h.serviceId)
        assertEquals("SoundCloud", h.name)
        assertFalse(h.available)
        assertEquals("NetEase Cloud Music", sourceLinkHint(netease, SpotifyProvider.SERVICE, nothingOffered)?.name)
        assertEquals("QQ Music", sourceLinkHint(qq, SpotifyProvider.SERVICE, nothingOffered)?.name)
    }

    @Test fun noServiceChosenYetStillSaysWhatTheLinkIs() {
        assertTrue(sourceLinkHint(spotify, null) { "Spotify" }?.available == true)
    }

    @Test fun nothingIsSaidOfWhatIsNoLink() {
        assertNull(sourceLinkHint("", SpotifyProvider.SERVICE) { "x" })
        assertNull(sourceLinkHint("road trip", SpotifyProvider.SERVICE) { "x" })
        assertNull(sourceLinkHint("https://open.spotify.com/album/1A2B3C", YouTubeBridgeProvider.SERVICE) { "x" })
    }

    @Test fun aLinkTheBuildCannotReadNamesItsService() {
        val none = nothingOffered
        assertEquals("SoundCloud", unreadableLinkName(soundcloud, null, none))
        // Short links: the text says SoundCloud, the page they lead to said nothing (yet).
        assertEquals("SoundCloud", unreadableLinkName(soundcloudShort, null, none))
        assertEquals("SoundCloud", unreadableLinkName("https://snd.sc/AbCdEf", null, none))
        assertEquals("NetEase Cloud Music", unreadableLinkName(netease, null, none))
        assertEquals("Anghami", unreadableLinkName(anghami, null, none))
        // By the services' own names, not their ids capitalised ("Tidal", "Youtube", "Apple").
        assertEquals("TIDAL", unreadableLinkName(tidal, null, none))
        assertEquals("YouTube", unreadableLinkName(youtube, null, none))
        assertEquals("Apple Music", unreadableLinkName(apple, null, none))
    }

    @Test fun aLinkTheBuildCanReadIsNoNewsOfThatKind() {
        assertNull(unreadableLinkName(soundcloud, null) { "SoundCloud" })
        assertNull(unreadableLinkName(spotify, null) { "Spotify" })
    }

    @Test fun whatTheLinkTurnedOutToBeIsWhatItIs() {
        // A short link followed to a set: the text said SoundCloud too, but the resolved one has the last word.
        assertEquals("SoundCloud", unreadableLinkName(soundcloudShort, PlaylistLinks.Ref("soundcloud", "artist-name/sets/my_set-2"), nothingOffered))
        // A text that is no link by itself, resolved by following a share page.
        assertEquals("Anghami", unreadableLinkName("see this one", PlaylistLinks.Ref("anghami", "5891475"), nothingOffered))
        assertNull(unreadableLinkName("see this one", PlaylistLinks.Ref("spotify", "37i9dQZF1DXcBWIGoYBM5M")) { "Spotify" })
        // What it turned out to be, not what the text said first.
        assertNull(unreadableLinkName(soundcloudShort, PlaylistLinks.Ref("spotify", "37i9dQZF1DXcBWIGoYBM5M")) { id -> if (id == "spotify") "Spotify" else null })
    }

    @Test fun nothingToNameWhereThereIsNoLink() {
        assertNull(unreadableLinkName("", null, nothingOffered))
        assertNull(unreadableLinkName("road trip", null, nothingOffered))
        assertNull(unreadableLinkName("https://example.com/playlist/1", null, nothingOffered))
    }

    @Test fun aPlaylistFileLinkIsAServiceToo() {
        // "Playlist file (link)" is in every build: its link typed for another service is told so, and is no news for its own.
        assertNull(sourceLinkHint(playlistFile, PlaylistUrlProvider.SERVICE) { "Playlist file" })
        assertEquals("playlisturl", sourceLinkHint(playlistFile, SpotifyProvider.SERVICE) { "Playlist file" }?.serviceId)
        // And another service's link typed for it (what #163 began with) is the other service's.
        assertEquals("soundcloud", sourceLinkHint(soundcloud, PlaylistUrlProvider.SERVICE) { "SoundCloud" }?.serviceId)
    }
}
