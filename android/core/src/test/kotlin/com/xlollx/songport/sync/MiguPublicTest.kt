package com.xlollx.songport.sync

import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Migu Music public links: answers in the shape app.c.nf.migu.cn gave on 30/12/2026 (test/resources/migu), with made-up songs. */
class MiguPublicTest {
    private fun body(name: String) = javaClass.getResource("/migu/$name.json")!!.readText()
    private fun ref(s: String) = PlaylistLinks.parse(s)
    private fun page(from: Int, count: Int, total: Int) = parseJson(
        (from until from + count).joinToString(",", """{"totalCount":"$total","songList":[""", "]}") { """{"songId":"$it","songName":"Song $it","duration":"200","singerList":[{"name":"Test"}]}""" },
    ) as JsonObject

    @Test fun aPlaylistAndItsSongs() {
        val p = MiguPublic.playlistOf(MiguPublic.data(200, body("playlist"))!!, "100200300")
        assertEquals("夜晚的歌", p.name)
        assertEquals(53, p.trackCount)
        assertEquals("测试用歌单", p.description)
        assertEquals("https://example.org/cover.jpg", p.imageUrl)
        val songs = MiguPublic.data(200, body("songs"))!!["songList"].arr.mapNotNull { MiguPublic.parseTrack(it) }
        assertEquals(listOf("月光气球", "Night Test"), songs.map { it.title })
        assertEquals(listOf("蓝天乐团", "Test Runner"), songs[0].artists)
        assertEquals("月光", songs[0].album)
        assertEquals(215_000L, songs[0].durationMs)
        // No song id: the content's.
        assertEquals("600900000000000002", songs[1].id)
        assertEquals(0L, songs[1].durationMs)
    }

    @Test fun aMissingListAndAChangedSiteAreToldApart() {
        // The site's word for a list it does not have: all well, and no data.
        assertNull(MiguPublic.data(200, """{"code":"000000","info":"success"}"""))
        assertThrows(MiguPublic.Changed::class.java) { MiguPublic.data(200, """{"code":"200001","info":"x"}""") }
        assertThrows(MiguPublic.Changed::class.java) { MiguPublic.data(200, "<html></html>") }
        assertThrows(MiguPublic.Changed::class.java) { MiguPublic.data(503, "") }
    }

    @Test fun everyPageIsReadUntilTheCountIsReached() = runBlocking {
        val asked = ArrayList<Int>()
        val all = MiguPublic.read { n -> asked += n; page((n - 1) * 50, if (n < 3) 50 else 20, 120) }
        assertEquals(listOf(1, 2, 3), asked)
        assertEquals(120, all.songs.size)
        assertEquals(120, all.songs.map { it.id }.toSet().size)
        assertEquals(0, all.missing)
        // Pages that end before the count: the songs that came, and how many did not.
        val short = MiguPublic.read { n -> page((n - 1) * 50, if (n == 1) 50 else 0, 120) }
        assertEquals(50, short.songs.size)
        assertEquals(70, short.missing)
        assertEquals(0, MiguPublic.read { page(0, 0, 0) }.songs.size)
    }

    @Test fun anAnswerWithoutSongsIsAChangedSite() {
        assertThrows(MiguPublic.Changed::class.java) { runBlocking { MiguPublic.read { parseJson("""{"totalCount":"5"}""") as JsonObject } } }
    }

    @Test fun itsLinksAreRead() {
        val list = PlaylistLinks.Ref("migu", "100200300")
        for (link in listOf(
            "https://music.migu.cn/v5/#/playlist?playlistId=100200300&playlistType=ordinary", "https://music.migu.cn/v5/#/playlist?playlistType=ordinary&playlistId=100200300",
            "https://music.migu.cn/v3/music/playlist/100200300?origin=1001", "https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=100200300&channel=0146921",
            "分享歌单 https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=100200300",
        )) assertEquals(link, list, ref(link))
        for (other in listOf(
            "https://music.migu.cn/v5/#/playlist?search=abc", "https://music.migu.cn/v3/music/song/100200300", "https://h5.nf.migu.cn/app/v4/p/share/song/index.html?id=100200300",
            "https://notmusic.migu.cn/v3/music/playlist/100200300", "https://music.migu.cn.example.org/v3/music/playlist/100200300", "https://music.migu.cn/v3/music/myplaylist/100200300",
        )) assertNull(other, ref(other))
        assertEquals(list, ref(PlaylistLinks.webUrl("migu", "100200300")!!))
    }

    /** Simplified there, traditional elsewhere: the same song. */
    @Test fun itsSongsAreFoundInTraditionalCharacters() {
        val song = MiguPublic.data(200, body("songs"))!!["songList"].arr.firstNotNullOf { MiguPublic.parseTrack(it) }
        val s = Matcher.score(song, Track("d", "月光氣球", listOf("藍天樂團", "Test Runner"), "", 216_000))
        assertTrue("$s", s >= Matcher.REVIEW_THRESHOLD)
    }
}
