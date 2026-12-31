package com.xlollx.songport.diy

import com.xlollx.songport.diy.FakeSite.Companion.json
import com.xlollx.songport.diy.FakeSite.Companion.q
import com.xlollx.songport.diy.RecipeException.Kind
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A site whose playlists are codes, with the songs behind them in other calls or beside: every code becomes its own song, in its own place, or is counted. */
class RecipeDetailsTest {
    private val site = FakeSite().apply { signedIn += "custom.1" }
    private val time = FakeTime()
    private val pace = RecipePace("custom.1", time.kv, { time.now }, time.pause)
    private val log = mutableListOf<String>()
    private val api = "https://api.musicablu.example"

    /** The playlist's codes, in its order. */
    private var codes = (1..45).map { "s$it" }
    /** The songs the site has, by code; [codes] without one are songs it withdrew. */
    private val songs = LinkedHashMap<String, String>().apply { (1..200).forEach { put("s$it", """{"id": "s$it", "t": "Song $it", "by": "Band", "ms": 200000}""") } }
    private val asked = mutableListOf<List<String>>()
    /** What the site answers for the codes it is asked: by default all of its songs, last first. */
    private var given: (List<String>) -> List<String> = { ids -> ids.mapNotNull { songs[it] }.reversed() }
    /** A row of the list. */
    private var row: (String) -> String = { q(it) }

    init {
        site.answers = { u: HttpUrl, c ->
            when (u.encodedPath) {
                "/p" -> json(c, """{"n": ${codes.size}, "ids": ${codes.joinToString(",", "[", "]") { row(it) }}}""")
                "/songs" -> { val ids = u.queryParameterValues("ids").flatMap { it!!.split(',') }; asked += ids; json(c, """{"songs": ${given(ids).joinToString(",", "[", "]")}}""") }
                else -> null
            }
        }
    }

    private fun recipe(batch: Int = 20, fields: String = """{"id": "."}""", details: String? = null) = RecipeFormat.read(
        """{"format": 1, "name": "Musica Blu", "site": {"start": "https://www.musicablu.example/", "hosts": ["www.musicablu.example", "api.musicablu.example"]}, "read": {
            "playlists": {"request": {"method": "GET", "url": "$api/v2/playlists?offset={offset}"}, "list": "$.items", "fields": {"id": "id", "name": "title"}, "paging": {"kind": "offset", "size": 50}},
            "tracks": {"request": {"method": "GET", "url": "$api/p?id={playlist.id}"}, "list": "$.ids", "fields": $fields, "details": ${details ?: """{"request": {"method": "GET", "url": "$api/songs?ids={ids}"}, "batch": $batch, "list": "$.songs", "fields": {"id": "id", "title": "t", "artists": "by", "durationMs": "ms"}}"""}}}}""")

    private fun runner(r: Recipe) = RecipeRunner("custom.1", r, site, pace, { log += it }, FakeSite.DNS)
    private fun read(r: Recipe = recipe(), count: Int? = codes.size) = runBlocking { runner(r).tracks(mapOf(RowField.ID to "p1"), count) }
    private fun ids(l: RecipeListing) = l.rows.map { it[RowField.ID] }
    private fun fails(kind: Kind, r: Recipe = recipe(), count: Int? = codes.size) {
        pace.mended()
        try { read(r, count) } catch (e: RecipeException) { assertEquals(e.message, kind, e.kind); return }
        fail("expected $kind")
    }

    @Test fun everyCodeIsItsOwnSongInTheListsOrder() {
        val l = read()
        assertEquals("the answers came last first", codes, ids(l))
        assertEquals((1..45).map { "Song $it" }, l.rows.map { it[RowField.TITLE] })
        assertEquals(0, l.missing)
        assertEquals(listOf(20, 20, 5), asked.map { it.size })
        assertEquals("the same pace as any other call", listOf(1_200L, 1_200L, 1_200L), time.waits)
        assertTrue(site.calls.all { it.hosts == setOf("www.musicablu.example", "api.musicablu.example") && it.service == "custom.1" })
    }

    @Test fun aSongListedTwiceIsAskedForOnceAndStaysTwice() {
        codes = listOf("s3", "s1", "s3", "s2", "s1")
        assertEquals(codes, ids(read()))
        assertEquals(listOf(listOf("s3", "s1", "s2")), asked)
    }

    @Test fun aBatchThatComesBackShortIsAskedForOnceMore() {
        var first = true
        given = { ids -> ids.mapNotNull { songs[it] }.let { if (first) { first = false; it.take(12) } else it } }
        val l = read()
        assertEquals(codes, ids(l))
        assertEquals(0, l.missing)
        assertEquals("the eight that did not come, once", listOf(20, 20, 5, 8), asked.map { it.size })
    }

    @Test fun aCodeWithoutASongIsCountedAndSaid() {
        songs -= setOf("s7", "s30")
        val l = read()
        assertEquals(codes - setOf("s7", "s30"), ids(l))
        assertEquals("the site's count is still compared", listOf(45, 2, 2), listOf(l.total, l.unreadable, l.missing))
        assertEquals("not asked for over and over", listOf(20, 20, 5, 2), asked.map { it.size })
        assertTrue("$log", "a playlist: 2 songs of 45 came as a code alone" in log && "a playlist: 43 rows read of the 45 the site counts" in log)
        assertFalse("$log", log.any { "s7" in it || "s30" in it || "musicablu" in it })
        // One without its title is one that did not come; one without its artist is a song.
        songs["s7"] = """{"id": "s7", "t": null, "by": "Band"}"""; songs["s30"] = """{"id": "s30", "t": "Song 30"}"""
        assertEquals(1, read().unreadable)
    }

    @Test fun aSiteCountingMoreThanItsCodes() {
        assertEquals(5, read(count = 50).missing)
        songs -= "s1"
        assertEquals("the one without a song, and the five never listed", 6, read(count = 50).missing)
    }

    @Test fun theFirstOnesWholeAndTheOthersAsCodes() {
        row = { id -> if (id.drop(1).toInt() <= 5) songs[id]!!.replace("\"Band\"", "\"Own\"") else """{"id": "$id", "kind": "track"}""" }
        val l = read(recipe(fields = """{"id": "id", "title": "t", "artists": "by", "durationMs": "ms"}"""))
        assertEquals(codes, ids(l))
        assertEquals("only the codes are asked for", codes.drop(5), asked.flatten())
        assertEquals(listOf("Own", "Band"), listOf(l.rows[0], l.rows[5]).map { it[RowField.ARTISTS] })
        // None of them a code: no other call.
        asked.clear(); codes = codes.take(5)
        assertEquals(5, read(recipe(fields = """{"id": "id", "title": "t", "artists": "by", "durationMs": "ms"}""")).rows.size)
        assertTrue(asked.isEmpty())
        // The titles are there and the artists are not.
        row = { """{"id": "$it", "t": "Song", "entry": "e$it"}""" }
        val named = read(recipe(fields = """{"id": "id", "title": "t", "entry": "entry"}"""))
        assertEquals(listOf("Band", "Song", "es1"), named.rows[0].let { listOf(it[RowField.ARTISTS], it[RowField.TITLE], it[RowField.ENTRY]) })
    }

    @Test fun theSongsBesideTheirCodes() {
        val beside = """{"list": "$.included", "fields": {"id": "id", "title": "a.t", "durationText": "a.d"}}"""
        var included = codes.reversed().map { """{"id": "$it", "type": "tracks", "a": {"t": "Song $it", "d": "PT3M1S"}}""" } + """{"id": "s1", "type": "artists", "a": {"name": "Not a song"}}"""
        site.answers = { _, c -> json(c, """{"data": ${codes.joinToString(",", "[", "]") { """{"id": "$it"}""" }}, "included": ${included.joinToString(",", "[", "]")}}""") }
        val r = recipe(fields = """{"id": "id"}""", details = beside).let { it.copy(tracks = it.tracks.copy(map = it.tracks.map.copy(list = JsonPath.parse("$.data")!!))) }
        val l = read(r)
        assertEquals(codes, ids(l))
        assertEquals("PT3M1S", l.rows[44][RowField.DURATION_TEXT])
        assertEquals("one call", 1, site.calls.size)
        // The same code as two different songs (an album has a title too): neither is taken for the one meant.
        included = included + """{"id": "s9", "type": "albums", "a": {"t": "An album"}}""" + """{"id": "s8", "a": {"t": "Song s8"}}"""
        assertEquals(codes - "s9", ids(read(r)))
        included = listOf("7")
        fails(Kind.CHANGED, r)
    }

    @Test fun anAnswerOfAnotherShapeIsAnErrorAndNeverAShorterList() {
        for (bad in listOf("{}", """{"songs": null}""", """{"songs": {"s1": {}}}""", """{"songs": [{"id": "x1", "t": "Another"}]}""", """{"songs": []}""", "<html>")) {
            asked.clear()
            var n = 0
            val whole = site.answers
            site.answers = { u, c -> if (u.encodedPath == "/songs" && (bad == """{"songs": []}""" || ++n == 2)) json(c, bad) else whole(u, c) }
            fails(Kind.CHANGED)
            site.answers = whole
        }
        val whole = site.answers
        for ((code, kind) in listOf(401 to Kind.SIGN_IN, 500 to Kind.REFUSED, 400 to Kind.CHANGED, 404 to Kind.CHANGED)) {
            site.answers = { u, c -> if (u.encodedPath == "/songs") json(c, """{"e": 1}""", code) else whole(u, c) }
            fails(kind)
        }
    }

    @Test fun oneCodeAtATimeAndOneThatIsGone() {
        codes = codes.take(6); songs -= "s4"
        val whole = site.answers
        site.answers = { u, c -> if (u.queryParameter("ids") == "s4") json(c, """{"error": "not found"}""", 404) else whole(u, c) }
        val l = read(recipe(batch = 1))
        assertEquals(codes - "s4", ids(l))
        assertEquals(1, l.unreadable)
        assertEquals("the site is well", 0L, pace.pausedUntil())
    }

    @Test fun moreCallsThanAnHourHasAreNotBegun() {
        codes = (1..401).map { "s$it" }
        fails(Kind.TOO_LONG, recipe(batch = 1))
        assertEquals("the list alone was read", 1, site.calls.size)
        assertNotNull(songs)
        assertEquals("not the site's fault", 0L, pace.pausedUntil())
    }

    @Test fun aCodeNeverLeadsElsewhere() {
        codes = listOf("s1", "../../admin?x=", "@evil.example", "s2&all=1", "s3")
        for (c in codes) songs[c] = """{"id": ${q(c)}, "t": "Song", "by": "Band"}"""
        assertEquals(codes, ids(read()))
        assertTrue(site.calls.map { it.url }.toString(), site.calls.drop(1).all { Regex("""https://api\.musicablu\.example/songs\?ids=[A-Za-z0-9%._~-]+""").matches(it.url) })
        // One that would be read as two is an error, not a guess.
        codes = listOf("s1", "s2,s3")
        fails(Kind.CHANGED)
    }
}
