package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LineMusicProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * LINE MUSIC public links: an answer in the shape music.line.me gave on 30/12/2026
 * (test/resources/linemusic), with made-up songs.
 */
class LineMusicPublicTest {
    @Before fun on() { Features.build = true }
    @After fun off() { Features.build = false }

    private val body = javaClass.getResource("/linemusic/playlist.json")!!.readText()
    private val api = "https://music.line.me/api2/playlist/upiTestList_-01.v2"
    private fun ref(s: String) = PlaylistLinks.parse(s)

    @Test fun aPlaylistListsItsSongs() {
        val page = LineMusicPublic.read(200, api, body)
        val p = LineMusicPublic.playlistOf(page, "upiTestList_-01")
        assertEquals("夜のドライブ", p.name)
        assertEquals(5, p.trackCount)
        assertEquals("テスト用のプレイリスト", p.description)
        assertEquals("https://example.org/cover.jpg", p.imageUrl)
        val songs = LineMusicPublic.tracksOf(page)
        assertEquals(listOf("よぞらのうた", "Night Drive (feat. ミナト) [Original Version]", "月光氣球", "하늘 바다"), songs.map { it.title })
        val first = songs[0]
        assertEquals(listOf("ひかりのわ"), first.artists)
        assertEquals("ほしのまち", first.album)
        assertEquals(2026, first.year)
        assertEquals("https://music.line.me/webapp/track/mt0000000000000001", first.uri)
        assertTrue(first.available)
        // Listed and no longer played there: still looked for on the other service.
        assertEquals(listOf("Test Runner", "ミナト"), songs[1].artists)
        assertEquals(false, songs[1].available)
        assertEquals(true, songs[1].explicit)
        assertEquals(0, songs[1].year)
        assertEquals(0, LineMusicPublic.missing(page))
        assertEquals(3, LineMusicPublic.missing(LineMusicPublic.read(200, api, body.replace("\"tracksTotalCount\":5", "\"tracksTotalCount\":8"))))
    }

    @Test fun aPrivateListAndAChangedSiteAreToldApart() {
        // A list that isn't there: sent to the site's "not found" page.
        assertThrows(LineMusicPublic.NotPublic::class.java) { LineMusicPublic.read(200, "https://music.line.me/webapp/404", "<html></html>") }
        assertThrows(LineMusicPublic.NotPublic::class.java) { LineMusicPublic.read(302, api, "") }
        assertThrows(LineMusicPublic.NotPublic::class.java) { LineMusicPublic.read(200, api, body.replace("\"isPublic\":true", "\"isPublic\":false")) }
        assertThrows(LineMusicPublic.Changed::class.java) { LineMusicPublic.read(200, api, "<html></html>") }
        assertThrows(LineMusicPublic.Changed::class.java) { LineMusicPublic.read(200, api, "{\"response\":{}}") }
        assertThrows(LineMusicPublic.Changed::class.java) { LineMusicPublic.read(200, api, body.replace("\"tracks\":", "\"songs\":")) }
        assertThrows(LineMusicPublic.Changed::class.java) { LineMusicPublic.read(500, api, "") }
    }

    @Test fun itSaysWhoItIs() {
        assertTrue(LineMusicPublic.USER_AGENT.startsWith("Trackhop"))
    }

    @Test fun itsLinksAreRead() {
        val list = PlaylistLinks.Ref("linemusic", "upiTestList_-01")
        assertEquals(list, ref("https://music.line.me/webapp/playlist/upiTestList_-01"))
        assertEquals(list, ref("https://music.line.me/playlist/upiTestList_-01?utm_source=share"))
        assertEquals(list, ref("夜のドライブ https://music.line.me/webapp/playlist/upiTestList_-01 #LINEMUSIC"))
        for (other in listOf("https://music.line.me/webapp/track/mt01", "https://music.line.me/webapp/album/mb01", "https://notmusic.line.me/webapp/playlist/x", "https://line.me/playlist/x"))
            assertNull(other, ref(other))
        assertEquals("https://music.line.me/webapp/playlist/upiTestList_-01", PlaylistLinks.webUrl("linemusic", "upiTestList_-01"))
        assertEquals("linemusic", LineMusicProvider.serviceId)
    }

    /** Its songs, which come without a length, are met by the other services' spellings: Latin letters, simplified characters. */
    @Test fun itsSongsAreFoundInOtherScripts() {
        val songs = LineMusicPublic.tracksOf(LineMusicPublic.read(200, api, body))
        fun there(title: String, artist: String) = Track("d", title, listOf(artist), "", 240_000)
        for ((song, other) in listOf(
            songs[0] to there("Yozora no uta", "Hikari no wa"),
            songs[2] to there("月光气球", "蓝天乐团"),
            songs[3] to there("Haneul bada", "Nabi"),
        )) assertTrue("$song / $other: ${Matcher.score(song, other)}", Matcher.score(song, other) >= Matcher.DEFAULT_THRESHOLD)
        assertTrue(Matcher.score(songs[0], there("Yozora no uta", "Tribute Band")) < Matcher.DEFAULT_THRESHOLD)
    }
}
