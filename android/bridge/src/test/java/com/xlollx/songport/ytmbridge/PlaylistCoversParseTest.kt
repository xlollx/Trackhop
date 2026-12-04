package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The picture each web client lists with a playlist (PlaylistDto.image), parsed from recorded answers
 * (made-up ids and addresses, resources/covers). Only https addresses; none where the answer has none.
 */
class PlaylistCoversParseTest {
    private fun resource(name: String) = parseJson(javaClass.getResource("/covers/$name")!!.readText())

    @Test fun qobuzTakesTheFirstAlbumCoverElseTheWidePicture() {
        val items = resource("qobuz-playlists.json")["playlists"]["items"].arr.map { QobuzWebClient.parsePlaylist(it, "111")!! }
        assertEquals("https://static.qobuz.com/images/covers/ab/cd/abcd1234_300.jpg", items[0].image)
        assertEquals("https://static.qobuz.com/images/playlists/7654321_b_1.jpg", items[1].image)
        assertNull(items[2].image)
    }

    @Test fun anghamiTakesTheFullAddressItGives() {
        val ls = AnghamiWebClient.parsePlaylists(resource("anghami-playlists.json"))
        assertEquals("https://artwork.anghcdn.co/webp/?id=98765432&size=296", ls.first { it.id == "111" }.image)
        assertNull(ls.first { it.id == "333" }.image)
    }

    @Test fun audiomackTakesItsImage() {
        assertEquals("https://assets.audiomack.com/me/afrobeats-275-275-1700000000.jpg", AudiomackWebClient.parsePlaylist(resource("audiomack-playlist.json"))!!.image)
    }

    @Test fun gaanaTakesItsArtwork() {
        assertEquals("https://a10.gaanacdn.com/gn_pl_img/playlists/Example/size_m.jpg", GaanaWebClient.parsePlaylist(resource("gaana-playlist.json"))!!.image)
    }

    @Test fun amazonSkillTakesTheTilesImage() {
        val page = jsonObj("methods" to listOf(mapOf("template" to mapOf("widgets" to listOf(mapOf("items" to listOf(resource("amazon-skill-item.json"))))))))
        val ls = AmazonSkillClient.parsePlaylists(page)
        assertEquals(listOf("0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"), ls.map { it.id })
        assertEquals("https://m.media-amazon.com/images/I/61ExampleC._SX300_.jpg", ls[0].image)
    }

    @Test fun deezerBuildsThePictureFromItsIdAndKind() {
        val data = resource("deezer-profile-playlists.json")["results"]["TAB"]["playlists"]["data"].arr
        assertEquals("https://cdn-images.dzcdn.net/images/playlist/a1b2c3d4e5f60718293a4b5c6d7e8f90/500x500-000000-80-0-0.jpg", DeezerWebClient.playlistPicture(data[1]))
        assertEquals("https://cdn-images.dzcdn.net/images/cover/b2c3d4e5f60718293a4b5c6d7e8f90a1/500x500-000000-80-0-0.jpg", DeezerWebClient.playlistPicture(data[2]))
        assertNull(DeezerWebClient.playlistPicture(data[3]))
        assertNull(DeezerWebClient.playlistPicture(jsonObj("PLAYLIST_PICTURE" to "../x")))
    }

    @Test fun theSmallestSizeEnoughElseTheWidestAndOnlyHttps() {
        assertEquals("https://a/300", pickImage(listOf("https://a/640" to 640L, "https://a/300" to 300L, "https://a/60" to 60L)))
        assertEquals("https://a/226", pickImage(listOf("https://a/60" to 60L, "https://a/226" to 226L)))
        assertEquals("https://a/x", pickImage(listOf("https://a/x" to null)))
        assertNull(pickImage(listOf("http://a/640" to 640L, null to 300L)))
    }

    @Test fun anOlderTrackhopReadsTheNewFieldAsNothingAndAnOlderBridgeLeavesItOut() {
        val encoded = json.encodeToString(PlaylistDto.serializer(), PlaylistDto("1", "A", image = "https://i/x.jpg"))
        assertEquals("https://i/x.jpg", parseJson(encoded)["image"].str)
        // What a Bridge before 2.3 sends: no image, decoded as none.
        assertNull(json.decodeFromString(PlaylistDto.serializer(), """{"id":"1","name":"A","count":3}""").image)
    }
}
