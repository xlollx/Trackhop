package com.xlollx.songport.diy

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the guide shows of a site's lists is text: a site's own signs for a screen or a terminal are left out, as in what a recipe reads. */
class FoundRowsTest {
    @Test fun rowsAreTextOnly() {
        val signs = "\\u001b[2J\\u0007\\u202e\\u0000"
        val f = ListFinder()
        f.add(GuideStep.PLAYLISTS, Captured("GET", "https://api.musicablu.example/v2/me/playlists?limit=50&offset=0", emptySet(), null, 200, "application/json",
            """{"items": [{"id": "pl-1001", "title": "Sum${signs}mer", "trackCount": 6}, {"id": "pl-1002", "title": "Winter", "trackCount": 7}, {"id": "pl-1003", "title": "Rain", "trackCount": 9}], "total": 3}""", "https://www.musicablu.example/library"))
        f.add(GuideStep.PLAYLIST, Captured("GET", "https://api.musicablu.example/v2/playlists/pl-1001/tracks", emptySet(), null, 200, "application/json",
            """{"items": [${(1..6).joinToString(",") { """{"id": "s$it", "title": "One$signs $it", "artist": "Ba${signs}nd", "duration": ${200_000 + it}}""" }}], "total": 6}""", "https://www.musicablu.example/playlist/pl-1001"))
        fun rows(x: Finding) = when (x) { is Finding.Sure -> x.list.rows; is Finding.Ask -> x.lists[0].rows; is Finding.None -> emptyList() }
        for (r in rows(f.playlists()) + rows(f.tracks())) for (t in listOf(r.title, r.artists, r.id)) assertEquals(t, t.filter { it.code >= 0x20 && it != '\u202e' }, t)
        assertEquals(listOf("Sum[2Jmer", "Winter", "Rain"), rows(f.playlists()).map { it.title })
        assertEquals("Ba[2Jnd", rows(f.tracks())[0].artists)
    }
}
