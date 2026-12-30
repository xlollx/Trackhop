package com.xlollx.songport.diy.find

import com.xlollx.songport.diy.*
import com.xlollx.songport.diy.GuideStep.PLAYLIST
import com.xlollx.songport.diy.GuideStep.PLAYLISTS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the search must do whatever the site: here a made-up one, changed a little at each test. */
class ListFinderTest {
    private val api = "https://api.site.example"
    private val words = listOf("Amber", "Harbour", "Signal", "Orchard", "Machine", "Window", "Compass", "River", "Kitchen", "Parade", "Satellite", "Garden")
    private fun title(i: Int) = "${words[i % 12]} ${words[(i / 12 + i * 5 + 3) % 12]}${if (i >= 24) " $i" else ""}"
    private fun song(i: Int, from: Int = 1000) = """{"id":"s${from + i}","title":"${title(i + from % 7)}","artist":{"id":"a${i % 9}","name":"Band ${words[i % 9]}"},"duration":${150 + i * 7 % 200}}"""
    private fun songs(n: Int, from: Int = 1000, at: Int = 0) = (at until at + n).joinToString(",") { song(it, from) }
    private val mine = (1..6).joinToString(",") { """{"id":"pl77$it","name":"${listOf("Road trip", "Top Hits", "Gym", "Rain", "2019", "Loud")[it - 1]}","trackCount":${10 + it}}""" }

    private fun call(url: String, answer: String?, page: String? = "https://site.example/playlist/pl773", method: String = "GET", body: String? = null, headers: Set<String> = emptySet(), type: String = "application/json", status: Int = 200) =
        Captured(method, url, headers, body, status, type, answer, page)

    private fun library(f: ListFinder) = f.add(PLAYLISTS, call("$api/me/playlists?limit=50&offset=0", """{"items":[$mine],"total":6}""", "https://site.example/library"))
    private fun sure(f: Finding): FoundList { assertTrue("$f", f is Finding.Sure); return (f as Finding.Sure).list }
    private fun asked(f: Finding): List<FoundList> { assertTrue("$f", f is Finding.Ask); return (f as Finding.Ask).lists }
    private fun none(f: Finding): NotFound { assertTrue("$f", f is Finding.None); return (f as Finding.None).why }

    @Test fun thePlaylistsAndTheSongsOfTheOpenedOne() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks?limit=100&offset=0", """{"items":[${songs(13)}],"total":13}"""))
        val p = sure(f.playlists())
        assertEquals("$.items", p.call!!.map.list.toString())
        assertEquals("$api/me/playlists?limit=50&offset={offset}", p.call!!.request.url)
        val t = sure(f.tracks())
        assertEquals("$api/playlists/{playlist.id}/tracks?limit=100&offset={offset}", t.call!!.request.url)
        assertEquals(mapOf(RowField.ID to "id", RowField.TITLE to "title", RowField.ARTISTS to "artist.name", RowField.DURATION_SEC to "duration"), t.call!!.map.fields.mapValues { it.value.toString() })
        assertEquals(5, t.rows.size); assertEquals(13, t.rowsRead); assertEquals(13, t.total)
    }

    @Test fun recommendationsThatNameTheSamePlaylistDoNotWin() {
        for (first in listOf(true, false)) {
            val f = ListFinder(); library(f)
            val right = call("$api/playlists/pl773/tracks?limit=100&offset=0", """{"items":[${songs(13)}],"total":13}""")
            val other = call("$api/playlists/pl773/recommendations?limit=25", """{"items":[${songs(25, 5000)}],"total":25}""")
            for (c in if (first) listOf(other, right) else listOf(right, other)) f.add(PLAYLIST, c)
            assertEquals("s1000", sure(f.tracks()).rows[0].id)
            // The right one never came: the other is not taken for it.
            val g = ListFinder(); library(g); g.add(PLAYLIST, other)
            assertTrue(Doubt.NOT_THEIRS in asked(g.tracks())[0].doubts)
        }
    }

    /** "Top Hits" is the user's own name for it: the words of the playlist's name say nothing against it. */
    @Test fun aPlaylistCalledTopHitsIsTheUsersAllTheSame() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl772", """{"id":"pl772","name":"Top Hits","tracks":[${songs(12)}]}""", "https://site.example/playlist/pl772-top-hits"))
        assertEquals("s1000", sure(f.tracks()).rows[0].id)
    }

    @Test fun twoListsAsGoodAreAsked() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/a", """{"list":[${songs(13)}]}"""))
        f.add(PLAYLIST, call("$api/playlists/pl773/b", """{"list":[${songs(13, 5000)}]}"""))
        val l = asked(f.tracks())
        assertEquals(2, l.size)
        assertTrue(Doubt.TWO_LISTS in l[0].doubts)
    }

    @Test fun fewerSongsThanTheSiteCountsAreAsked() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks", """{"items":[${songs(5)}]}"""))
        assertTrue(Doubt.COUNT in asked(f.tracks())[0].doubts)
    }

    @Test fun pagesByCursorNextAddressPageNumberAndLastRow() {
        fun two(url: (Int) -> String, more: (Int) -> String): Paging {
            val f = ListFinder(); library(f)
            for (p in 0..1) f.add(PLAYLIST, call(url(p), """{"items":[${songs(if (p == 0) 8 else 5, at = p * 8)}]${more(p)}}"""))
            val t = sure(f.tracks()); assertEquals(13, t.rowsRead); return t.call!!.map.paging
        }
        val cursor = two({ "$api/p/pl773?" + if (it == 0) "" else "after=Q3Vyc29y" }, { if (it == 0) ""","page":{"end":"Q3Vyc29y","hasMore":true}""" else ""","page":{"end":null,"hasMore":false}""" }) as Paging.Cursor
        assertEquals("$.page.end", cursor.next.toString()); assertEquals("$.page.hasMore", cursor.more.toString())
        val next = two({ "$api/p/pl773?" + if (it == 0) "limit=8" else "limit=8&from=8" }, { if (it == 0) ""","next":"$api/p/pl773?limit=8&from=8"""" else ""","next":null""" }) as Paging.Cursor
        assertEquals("from", next.param)
        val page = two({ "$api/p/pl773?page=${it + 1}" }, { "" }) as Paging.Page
        assertEquals(1, page.first); assertEquals(8, page.size)
        val last = two({ "$api/p/pl773?" + if (it == 0) "before=" else "before=s1007" }, { "" }) as Paging.Cursor
        assertEquals("$.items[7].id", last.next.toString())
    }

    /** The user's number is never in the recipe's text: it is `me.1`, kept apart. What signs them in is nowhere: a list asked for with it in the address is not kept. */
    @Test fun whatIsTheUsersAloneStaysOutOfTheCall() {
        val f = ListFinder()
        f.add(PLAYLISTS, call("$api/users/81723645/playlists?limit=50", """{"items":[$mine]}""", "https://site.example/library", headers = setOf("Authorization", "User-Agent", "X-Csrf")))
        val p = sure(f.playlists())
        assertFalse(p.call!!.request.url.contains("81723645"))
        assertEquals(setOf("81723645"), p.local.values.toSet())
        assertEquals(listOf("authorization", "x-csrf"), p.headers)
        val k = ListFinder()
        k.add(PLAYLISTS, call("$api/users/81723645/playlists?token=S3cr3tS3cr3t&limit=50", """{"items":[$mine]}""", "https://site.example/library"))
        assertEquals(NotFound.KEY, none(k.playlists()))
        assertFalse(call("$api/x?token=S3cr3t", "S3cr3t").toString().contains("S3cr3t"))
    }

    @Test fun saysWhyWhenThereIsNothingToFind() {
        assertEquals(NotFound.NOTHING_SEEN, none(ListFinder().tracks()))
        fun one(c: Captured) = none(ListFinder().apply { library(this); add(PLAYLIST, c) }.tracks())
        assertEquals(NotFound.NO_LIST, one(call("$api/flags", """{"flags":[{"key":"a","on":true},{"key":"b","on":true},{"key":"c","on":false}]}""")))
        assertEquals(NotFound.PACKED, one(call("$api/pl773", "\u0001\u0002\u0003".repeat(200), type = "application/x-protobuf")))
        assertEquals(NotFound.SIGNED, one(call("$api/pl773?sign=${"a1b2".repeat(8)}", """{"items":[${songs(13)}]}""")))
        assertEquals(NotFound.CODES_ONLY, one(call("$api/playlists/pl773", """{"id":"pl773","tracks":[${(1..13).joinToString(",") { """{"trackId":"s$it"}""" }}]}""")))
        assertEquals(NotFound.IN_PAGE, one(call("https://site.example/playlist/pl773", """<html><body><script type="application/json" id="state">{"playlist":{"id":"pl773","tracks":[${songs(13)}]}}</script></body></html>""", type = "text/html")))
        assertEquals(NotFound.TOO_BIG, one(call("$api/pl773", "[" + "1,".repeat(3_000_000) + "1]")))
    }

    @Test fun answersThatAreNoAnswerAreLeftOut() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks", """{"items":[${songs(13)}]}""", status = 500))
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks", """{"items":[${songs(13)}""", type = "text/plain"))
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks", "[".repeat(50_000)))
        f.add(PLAYLIST, call("not an address", null))
        f.add(PLAYLIST, call("$api/x", "<html><table>" + "<tr><td>".repeat(20_000), type = "text/html"))
        assertTrue(f.tracks() is Finding.None)
    }

    /** Hundreds of answers, one of them as big as is read: what is kept stays small, and the right list is still found. */
    @Test fun aLongSessionIsBounded() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks?limit=100&offset=0", """{"items":[${songs(13)}],"total":13}"""))
        val start = System.nanoTime()
        repeat(400) { f.add(PLAYLIST, call("$api/feed/$it", """{"stories":[${songs(20, 9000 + it * 50)}]}""")) }
        f.add(PLAYLIST, call("$api/catalogue", """{"all":[${songs(40_000, 100_000)}]}"""))
        val seconds = (System.nanoTime() - start) / 1e9
        assertTrue("$seconds s", seconds < 30)
        val t = f.tracks()
        val best = if (t is Finding.Sure) t.list else asked(t)[0]
        assertEquals("s1000", best.rows[0].id)
    }

    /** The kept-aside case that broke the first version: a parameter only the later pages have, after two sizes of the same list. */
    @Test fun aParameterOnlySomePagesHaveIsNoError() {
        val f = ListFinder()
        for (q in listOf("limit=4", "limit=6", "limit=6&offset=6", "limit=6&offset=12")) f.add(PLAYLISTS, call("$api/me/playlists?$q", "[$mine]".replace("pl77", "p" + q.filter { it.isDigit() }), "https://site.example/library"))
        f.playlists()
    }

    /** Each case with calls missing, twice, or in another order: whatever a page does, the search gives an answer. */
    @Test fun noOrderOfTheCallsBreaksIt() {
        for (name in FinderBench.names()) {
            val calls = FinderBench.case(name).calls
            repeat(6) { seed ->
                val r = java.util.Random(seed * 31L + name.hashCode())
                val some = calls.filter { r.nextInt(4) > 0 }.flatMap { c -> if (r.nextInt(5) == 0) listOf(c, c) else listOf(c) }.let { if (seed % 2 == 0) it.shuffled(r) else it }.map { (s, c) -> (if (seed == 5) GuideStep.entries[r.nextInt(2)] else s) to c }
                val f = ListFinder()
                try { some.forEach { (s, c) -> f.add(s, c) }; f.playlists(); f.tracks() } catch (e: Exception) { throw AssertionError("$name, order $seed", e) }
            }
        }
    }

    private fun codes(n: Int = 13, row: (Int) -> String = { "{\"trackId\":\"s${1000 + it}\",\"added\":$it}" }) = (0 until n).joinToString(",") { row(it) }
    private fun shuffled(n: Int = 13) = (0 until n).map { song(it) }.shuffled(java.util.Random(4)).joinToString(",")

    /** A playlist that names its songs by code, their titles in another call: the playlist's own order, whatever order the titles come in. */
    @Test fun codesFirstAndTheSongsFromAnotherCall() {
        fun found(list: String, url: String, body: String? = null): FoundList {
            val f = ListFinder(); library(f)
            f.add(PLAYLIST, call("$api/playlists/pl773", "{\"id\":\"pl773\",\"tracks\":[$list]}"))
            f.add(PLAYLIST, call(url, "{\"songs\":[${shuffled()}]}", method = if (body == null) "GET" else "POST", body = body))
            val l = sure(f.tracks())
            assertEquals((0 until 13).map { "s${1000 + it}" }, l.all.map { it.id })
            assertEquals("$.tracks", l.call!!.map.list.toString()); assertEquals("$.songs", l.call!!.details!!.list.toString())
            assertEquals(13, l.call!!.details!!.batch)
            return l
        }
        val ids = (0 until 13).map { "s${1000 + it}" }
        found(codes(), "$api/tracks?ids=${ids.joinToString("%2C")}&v=2").call!!.details!!.let { assertEquals("$api/tracks?ids={ids}&v=2", it.request!!.url); assertEquals(Details.Join.COMMA, it.join) }
        found(codes(), "$api/tracks?${ids.joinToString("&") { "id=$it" }}&v=2").call!!.details!!.let { assertEquals("$api/tracks?id={ids}&v=2", it.request!!.url); assertEquals(Details.Join.REPEAT, it.join) }
        found(codes(), "$api/graphql", "{\"query\":\"query Songs { songs }\",\"variables\":{\"ids\":[${ids.joinToString(",") { "\"$it\"" }}]}}").call!!.details!!.let { assertEquals("{\"query\":\"query Songs { songs }\",\"variables\":{\"ids\":\"{ids}\"}}", it.request!!.json.toString()) }
        // Bare codes, without even a row around them.
        found(codes { "\"s${1000 + it}\"" }, "$api/tracks?ids=${ids.joinToString(",")}").let { assertEquals(JsonPath.ROW, it.call!!.map.fields[RowField.ID]) }
    }

    /** Songs asked for with the playlist's own as seeds are other songs: the codes stay without titles, and that is what is said. */
    @Test fun songsLikeThoseOfThePlaylistAreNotIts() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773", "{\"id\":\"pl773\",\"tracks\":[${codes()}]}"))
        f.add(PLAYLIST, call("$api/radio?seeds=${(0 until 13).joinToString(",") { "s${1000 + it}" }}", "{\"songs\":[${songs(25, 5000)}]}"))
        val t = f.tracks()
        assertFalse("$t", t is Finding.Sure)
        if (t is Finding.Ask) assertTrue(Doubt.NOT_TIED in t.lists[0].doubts)
    }

    /** The songs beside their codes, in another order (JSON:API's `included`): the codes' order is the playlist's. */
    @Test fun detailsBesideTheirCodesTakeTheCodesOrder() {
        val f = ListFinder(); library(f)
        val rows = (0 until 13).map { song(it) }
        f.add(PLAYLIST, call("$api/playlists/pl773/items", """{"data":[${(0 until 13).joinToString(",") { """{"id":"s${1000 + it}","type":"tracks"}""" }}],"included":[${rows.reversed().joinToString(",")}]}"""))
        val l = sure(f.tracks())
        assertEquals((0 until 13).map { "s${1000 + it}" }, l.all.map { it.id })
        assertEquals("$.included", l.call!!.details!!.list.toString()); assertNull(l.call!!.details!!.request)
        // As the search was before it knew this kind of list.
        val g = ListFinder().apply { details = false }; library(g)
        g.add(PLAYLIST, call("$api/playlists/pl773/items", """{"data":[${(0 until 13).joinToString(",") { """{"id":"s${1000 + it}","type":"tracks"}""" }}],"included":[${rows.reversed().joinToString(",")}]}"""))
        assertEquals(NotFound.CODES_ONLY, none(g.tracks()))
    }

    /** A page of charts, each with its songs: the songs of one are offered, never the charts as if they were songs. */
    @Test fun aListOfListsIsNotAListOfSongs() {
        val f = ListFinder()
        f.add(PLAYLIST, call("$api/charts", """{"charts":[${(0 until 5).joinToString(",") { """{"id":"c$it","title":"Top ${words[it]}","artist":{"name":"Editors ${words[it]}"},"tracks":[${songs(9, 1000 * (it + 1))}]}""" }}]}""", "https://site.example/charts"))
        val l = asked(f.tracks())
        assertEquals("$.charts[0].tracks", l[0].call?.map?.list.toString())
    }

    /** `/playlist/98` in the region `US-en`: the short number is the playlist's code, the region is not. */
    @Test fun aShortCodeAndARegion() {
        val f = ListFinder()
        f.add(PLAYLIST, call("$api/v2/playlist/98?store=US-en&v=98", """{"id":"98","tracks":[${songs(13)}]}""", "https://site.example/en/playlist/98?zone=US-en"))
        assertEquals("$api/v2/playlist/{playlist.id}?store=US-en&v=98", sure(f.tracks()).call!!.request.url)
    }

    /** 25 of 26, and nobody saw the second page: how it goes on is a guess, so it is asked about. */
    @Test fun aSecondPageNobodySawIsAskedAbout() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks?page=1&page_size=25", """{"items":[${songs(25)}],"count":26}"""))
        assertTrue(Doubt.MAYBE_MORE in asked(f.tracks())[0].doubts)
    }

    @Test fun songsWithoutACodeAreSaidToBeSo() {
        val f = ListFinder()
        f.add(PLAYLIST, call("$api/played", """[${(0 until 15).joinToString(",") { """{"song":"${title(it)}","artist":"Band ${words[it % 9]}","at":"2026-12-24 1$it:00:00"}""" }}]""", "https://site.example/played"))
        assertEquals(NotFound.NO_CODES, none(f.tracks()))
    }

    @Test fun aRowNeverSaysWhatItDoesNotHave() {
        val f = ListFinder(); library(f)
        f.add(PLAYLIST, call("$api/playlists/pl773/tracks", """{"items":[${(1..13).joinToString(",") { """{"id":"x$it","title":"${title(it)}","length":"3:${10 + it}"}""" }}]}"""))
        val l = asked(f.tracks())[0]
        assertTrue(Doubt.THIN in l.doubts); assertEquals("", l.rows[0].artists); assertEquals(191_000L, l.rows[0].durationMs); assertNull(l.rows[0].count)
    }
}
