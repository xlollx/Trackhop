package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WrongSourceTest {
    private val spotify = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"
    private val apple = "https://music.apple.com/it/playlist/le-mie-canzoni/pl.u-8aAVZjvtLLlN2o"
    private val youtube = "https://music.youtube.com/playlist?list=PLabc-123_x"
    private val deezer = "https://www.deezer.com/it/playlist/1234567"
    private val tidal = "https://tidal.com/browse/playlist/12345678-1234-1234-1234-123456789abc"
    private val soundcloud = "https://soundcloud.com/artist-name/sets/my_set-2"

    @Test fun theServiceOfALinkIsTheOneThePlaylistLinksGive() {
        assertEquals("spotify", WrongSource.serviceIn(spotify))
        assertEquals("spotify", WrongSource.serviceIn("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("apple", WrongSource.serviceIn(apple))
        assertEquals("youtube", WrongSource.serviceIn(youtube))
        assertEquals("youtube", WrongSource.serviceIn("https://www.youtube.com/watch?v=abc&list=PLabc-123_x"))
        assertEquals("deezer", WrongSource.serviceIn(deezer))
        assertEquals("tidal", WrongSource.serviceIn(tidal))
        assertEquals("soundcloud", WrongSource.serviceIn(soundcloud))
        assertEquals("netease", WrongSource.serviceIn("https://music.163.com/#/playlist?id=19723756"))
        assertEquals("qqmusic", WrongSource.serviceIn("https://y.qq.com/n/ryqq/playlist/7256912512"))
        assertEquals("anghami", WrongSource.serviceIn("https://play.anghami.com/playlist/5891475"))
        assertEquals("jiosaavn", WrongSource.serviceIn("https://www.jiosaavn.com/featured/best-of-2000s-hindi/w,zEBfumNkQGSw2I1RxdhQ__"))
        assertEquals("gaana", WrongSource.serviceIn("https://gaana.com/playlist/gaana-dj-bollywood-top-50-1"))
        assertEquals("kkbox", WrongSource.serviceIn("https://www.kkbox.com/tw/tc/playlist/4nUZM-TY2aVxZ2xaA-"))
        assertEquals("tunefind", WrongSource.serviceIn("https://www.tunefind.com/show/4242/season-2/77"))
        assertEquals("playlisturl", WrongSource.serviceIn("https://example.org/lists/road%20trip.xspf"))
    }

    @Test fun aLinkSharedWithTextAroundItIsStillRecognised() {
        assertEquals("spotify", WrongSource.serviceIn("  Listen to this: $spotify  \n"))
        assertEquals("soundcloud", WrongSource.serviceIn("Listen: https://www.soundcloud.com/artist-name/sets/my_set-2/ now"))
        assertEquals("netease", WrongSource.serviceIn("分享歌单 https://music.163.com/playlist/19723756/1/?userid=2 (来自@网易云音乐)"))
    }

    @Test fun soundCloudShortLinksNameNoSetButAreSoundCloud() {
        // The short link leads to a set but says nothing until it is followed: PlaylistLinks reads none, this one reads the host.
        assertNull(PlaylistLinks.parse("https://on.soundcloud.com/AbCdEf"))
        assertEquals("soundcloud", WrongSource.serviceIn("https://on.soundcloud.com/AbCdEf"))
        assertEquals("soundcloud", WrongSource.serviceIn("http://on.soundcloud.com/AbCdEf?utm_source=clipboard"))
        assertEquals("soundcloud", WrongSource.serviceIn("https://snd.sc/AbCdEf"))
        assertEquals("soundcloud", WrongSource.serviceIn("my set https://on.soundcloud.com/AbCdEf thanks"))
    }

    @Test fun thingsThatAreNoPlaylistLinkOfAKnownServiceSayNothing() {
        assertNull(WrongSource.serviceIn(""))
        assertNull(WrongSource.serviceIn("   "))
        assertNull(WrongSource.serviceIn("ciao"))
        assertNull(WrongSource.serviceIn("37i9dQZF1DXcBWIGoYBM5M"))
        assertNull(WrongSource.serviceIn("https://example.com/playlist/1"))
        assertNull(WrongSource.serviceIn("https://open.spotify.com/album/1A2B3C"))
        assertNull(WrongSource.serviceIn("https://soundcloud.com/artist-name/a-track"))
        assertNull(WrongSource.serviceIn("https://soundcloud.com/artist-name"))
        assertNull(WrongSource.serviceIn("https://soundcloud.com/you/likes"))
        // A look-alike host is no SoundCloud short link.
        assertNull(WrongSource.serviceIn("https://on.soundcloud.com.evil.example/AbCdEf"))
        assertNull(WrongSource.serviceIn("https://notsnd.sc/AbCdEf"))
        assertNull(WrongSource.serviceIn("https://example.org/lists/road.xspf.html"))
    }

    @Test fun theNameComesFromTheConnectorWhenThisBuildHasOne() {
        val h = WrongSource.hint(soundcloud, "playlisturl") { id -> if (id == "soundcloud") "SoundCloud" else null }
        assertEquals(WrongSource.Hint("soundcloud", "SoundCloud", available = true), h)
        // The name the build gives, not the fallback.
        val named = WrongSource.hint(apple, "youtube") { id -> if (id == "apple") "Apple Music" else null }
        assertEquals(WrongSource.Hint("apple", "Apple Music", available = true), named)
    }

    @Test fun aServiceThisBuildCannotReadIsNamedFromTheFallbackTable() {
        val none: (String) -> String? = { null }
        assertEquals(WrongSource.Hint("soundcloud", "SoundCloud", available = false), WrongSource.hint(soundcloud, "playlisturl", none))
        assertEquals(WrongSource.Hint("soundcloud", "SoundCloud", available = false), WrongSource.hint("https://on.soundcloud.com/AbCdEf", "playlisturl", none))
        assertEquals("NetEase Cloud Music", WrongSource.hint("https://music.163.com/#/playlist?id=19723756", "spotify", none)?.name)
        assertEquals("QQ Music", WrongSource.hint("https://y.qq.com/n/ryqq/playlist/7256912512", "spotify", none)?.name)
        assertEquals("Anghami", WrongSource.hint("https://play.anghami.com/playlist/5891475", "spotify", none)?.name)
        assertEquals("JioSaavn", WrongSource.hint("https://www.jiosaavn.com/featured/best-of-2000s-hindi/w,zEBfumNkQGSw2I1RxdhQ__", "spotify", none)?.name)
        assertEquals("Gaana", WrongSource.hint("https://gaana.com/playlist/gaana-dj-bollywood-top-50-1", "spotify", none)?.name)
        assertEquals("KKBOX", WrongSource.hint("https://www.kkbox.com/tw/tc/playlist/4nUZM-TY2aVxZ2xaA-", "spotify", none)?.name)
        assertEquals("Tunefind", WrongSource.hint("https://www.tunefind.com/show/4242", "spotify", none)?.name)
        // The services' own names, never their ids capitalised ("Tidal", "Youtube", "Apple").
        assertEquals("Deezer", WrongSource.hint(deezer, "spotify", none)?.name)
        assertEquals("TIDAL", WrongSource.hint(tidal, "spotify", none)?.name)
        assertEquals("YouTube", WrongSource.hint(youtube, "spotify", none)?.name)
        assertEquals("Apple Music", WrongSource.hint(apple, "spotify", none)?.name)
        assertEquals("Spotify", WrongSource.hint(spotify, "youtube", none)?.name)
        assertEquals("Playlist file", WrongSource.hint("https://example.org/lists/road%20trip.xspf", "spotify", none)?.name)
        assertFalse(WrongSource.hint(deezer, "spotify", none)!!.available)
    }

    @Test fun everyServiceWhoseLinksAreReadHasItsOwnName() {
        val unnamed = PlaylistLinks.serviceIds - WrongSource.NAMES.keys
        assertTrue("no name for $unnamed", unnamed.isEmpty())
        // SoundCloud's short links are read apart (serviceIn), and named the same.
        assertEquals("SoundCloud", WrongSource.fallbackName(SoundCloudPublic.SERVICE))
    }

    @Test fun onlyAServiceNoTableKnowsIsNamedByItsId() {
        assertEquals("Someservice", WrongSource.fallbackName("someservice"))
    }

    @Test fun theLinkOfTheServiceAlreadyChosenIsNoNews() {
        assertNull(WrongSource.hint(soundcloud, "soundcloud") { "SoundCloud" })
        assertNull(WrongSource.hint("https://on.soundcloud.com/AbCdEf", "soundcloud") { "SoundCloud" })
        assertNull(WrongSource.hint(spotify, "spotify") { it })
        assertNull(WrongSource.hint("https://example.org/lists/road%20trip.xspf", "playlisturl") { "x" })
        assertNull(WrongSource.hint(youtube, "youtube") { "YouTube Music" })
    }

    @Test fun withNoServiceChosenYetALinkOfAnyServiceStillSaysWhatItIs() {
        val h = WrongSource.hint(soundcloud, null) { "SoundCloud" }
        assertEquals("soundcloud", h?.serviceId)
        assertTrue(h!!.available)
    }

    @Test fun nothingToSayWhenThereIsNoLink() {
        assertNull(WrongSource.hint("ciao", "spotify") { "Spotify" })
        assertNull(WrongSource.hint("", null) { "Spotify" })
        assertNull(WrongSource.hint("https://example.com/playlist/1", "spotify") { "Spotify" })
    }

    @Test fun offeredIsAskedOnlyAboutTheServiceOfTheLink() {
        val asked = mutableListOf<String>()
        WrongSource.hint(soundcloud, "playlisturl") { id -> asked += id; null }
        assertEquals(listOf("soundcloud"), asked)
        // And not at all when the link is the current service's own, or no link at all.
        WrongSource.hint(soundcloud, "soundcloud") { id -> asked += id; null }
        WrongSource.hint("ciao", "soundcloud") { id -> asked += id; null }
        assertEquals(listOf("soundcloud"), asked)
    }

    @Test fun aConnectorAnswersToItsLinksId() {
        assertEquals("youtube", WrongSource.linkId("ytm"))
        assertEquals("youtube", WrongSource.linkId("youtube"))
        assertEquals("spotify", WrongSource.linkId("spotify"))
        assertEquals("spotify", WrongSource.linkId("spotify_bridge"))
        assertEquals("apple", WrongSource.linkId("apple_bridge"))
        assertEquals("deezer", WrongSource.linkId("deezer_bridge"))
        assertEquals("anghami", WrongSource.linkId("anghami_web"))
        assertEquals("gaana", WrongSource.linkId("gaana_web"))
        assertEquals("tunefind", WrongSource.linkId("tunefind_web"))
        assertEquals("soundcloud", WrongSource.linkId("soundcloud"))
        assertEquals("playlisturl", WrongSource.linkId("playlisturl"))
        // A second account of the same service ("subsonic@2") is the same service.
        assertEquals("spotify", WrongSource.linkId("spotify@2"))
        assertEquals("youtube", WrongSource.linkId("ytm@2"))
        assertEquals("spotify", WrongSource.linkId("spotify_bridge@3"))
    }

    @Test fun aLinkOfTheConnectorsOwnServiceIsNoNewsWhicheverRouteItTakes() {
        // YouTube Music's connector is "ytm", its links are "youtube"; Spotify's web sign-in is "spotify_bridge".
        assertNull(WrongSource.hint(youtube, WrongSource.linkId("ytm")) { "YouTube Music" })
        assertNull(WrongSource.hint(spotify, WrongSource.linkId("spotify_bridge")) { "Spotify" })
        assertNull(WrongSource.hint(apple, WrongSource.linkId("apple_bridge")) { "Apple Music" })
        assertNull(WrongSource.hint(deezer, WrongSource.linkId("deezer_bridge")) { "Deezer" })
        // And another service's is still news.
        assertNotNull(WrongSource.hint(spotify, WrongSource.linkId("ytm")) { "Spotify" })
        assertNotNull(WrongSource.hint(youtube, WrongSource.linkId("spotify_bridge")) { "YouTube Music" })
    }
}
