package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.AwaProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** AWA public links: a page in the shape s.awa.fm gave on 30/12/2026 (test/resources/awa), with made-up songs. */
class AwaPublicTest {
    @Before fun on() { Features.build = true }
    @After fun off() { Features.build = false }

    private val id = "official.testlist01"
    private val page = javaClass.getResource("/awa/playlist.html")!!.readText()
    private fun ref(s: String) = PlaylistLinks.parse(s)

    @Test fun aPageListsItsSongsAndSaysHowManyItLeavesOut() {
        val list = AwaPublic.read(200, page, id)
        val p = AwaPublic.playlistOf(list, id)
        assertEquals("朝のプレイリスト", p.name)
        assertEquals(5, p.trackCount)
        assertEquals("テスト用", p.description)
        assertEquals("https://pimg.awa.io/playlist/official.testlist01/344.v1790807563.jpg", p.imageUrl)
        val songs = AwaPublic.tracksOf(list)
        assertEquals(listOf("あさのひかり", "Morning Test"), songs.map { it.title })
        val first = songs[0]
        assertEquals(listOf("そらのとり"), first.artists)
        assertEquals("はじまり", first.album)
        assertEquals(241_000L, first.durationMs)
        assertEquals("https://s.awa.fm/track/aaaa0001", first.uri)
        assertTrue(first.available)
        // Taken off AWA, still on the list: still looked for on the other service.
        assertEquals(false, songs[1].available)
        // Five in the playlist, three on the page: a sync is told, and takes nothing off for the other two.
        assertEquals(2, AwaPublic.missing(list))
        assertTrue(AwaProvider.givesInParts)
    }

    @Test fun aPrivateListAndAChangedSiteAreToldApart() {
        assertThrows(AwaPublic.NotPublic::class.java) { AwaPublic.read(404, "<html></html>", id) }
        assertThrows(AwaPublic.Changed::class.java) { AwaPublic.read(200, "<html></html>", id) }
        assertThrows(AwaPublic.Changed::class.java) { AwaPublic.read(500, page, id) }
        // Another playlist on the same page is never taken for the one asked for.
        assertThrows(AwaPublic.Changed::class.java) { AwaPublic.read(200, page, "other") }
        assertThrows(AwaPublic.Changed::class.java) { AwaPublic.read(200, page.replace("\"tracks\":[", "\"songs\":["), id) }
    }

    @Test fun itsLinksAreRead() {
        val list = PlaylistLinks.Ref("awa", id)
        assertEquals(list, ref("https://s.awa.fm/playlist/official.testlist01"))
        assertEquals(list, ref("https://awa.fm/playlist/official.testlist01?ref=share"))
        assertEquals(list, ref("朝のプレイリスト https://s.awa.fm/playlist/official.testlist01."))
        for (other in listOf("https://s.awa.fm/track/aaaa0001", "https://s.awa.fm/album/bbbb0001", "https://notawa.fm/playlist/x", "https://mf.awa.fm/abcd"))
            assertNull(other, ref(other))
        assertEquals("https://s.awa.fm/playlist/$id", PlaylistLinks.webUrl("awa", id))
    }

    @Test fun itsSongsAreFoundInLatinLetters() {
        val song = AwaPublic.tracksOf(AwaPublic.read(200, page, id))[0]
        fun there(title: String, artist: String) = Track("d", title, listOf(artist), "", 240_000)
        val s = Matcher.score(song, there("Asa no hikari", "Sora no tori"))
        assertTrue("$s", s >= Matcher.REVIEW_THRESHOLD)
        assertTrue(Matcher.score(song, there("Asa no hikari", "Tribute Band")) < Matcher.DEFAULT_THRESHOLD)
    }
}
