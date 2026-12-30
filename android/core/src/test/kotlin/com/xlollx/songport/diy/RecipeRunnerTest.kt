package com.xlollx.songport.diy

import com.xlollx.songport.diy.FakeSite.Companion.json
import com.xlollx.songport.diy.RecipeException.Kind
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

/** The engine that carries out a recipe: whole lists or an error, at its own pace, and stopped by whatever is not as it was. */
class RecipeRunnerTest {
    private val site = FakeSite()
    private val time = FakeTime()
    private val pace = RecipePace("custom.1", time.kv, { time.now }, time.pause)
    private val log = mutableListOf<String>()
    private var dns: Dns = FakeSite.DNS

    init { site.signedIn += "custom.1" }

    private fun runner(r: Recipe = FakeSite.recipe) = RecipeRunner("custom.1", r, site, pace, { log += it }, dns)

    /** The recipe with the playlists' paging and answer written otherwise; [url]'s query is all it asks with. */
    private fun paged(query: String, paging: String, fields: String = """{"id": "id", "name": "n"}""", list: String = "$.l"): Recipe {
        val part = Regex(""""playlists": \{.*?"paging": \{[^}]*\}\}""", RegexOption.DOT_MATCHES_ALL)
        val call = """"playlists": {"request": {"method": "GET", "url": "https://api.musicablu.example/v2/list?$query"}, "list": "$list", "fields": $fields${if (paging.isEmpty()) "" else """, "paging": $paging"""}}"""
        return RecipeFormat.read(part.replace(FakeSite.RECIPE) { call })
    }

    private fun rows(ids: IntRange) = ids.joinToString(",", "[", "]") { """{"id": $it, "n": "List $it"}""" }
    private fun ids(l: RecipeListing) = l.rows.map { it[RowField.ID] }

    private fun fails(kind: Kind, r: Recipe = FakeSite.recipe, what: suspend RecipeRunner.() -> Unit = { playlists() }): RecipeException {
        try { runBlocking { runner(r).what() } } catch (e: RecipeException) { assertEquals(e.message, kind, e.kind); return e }
        fail("expected $kind"); throw AssertionError()
    }

    private fun answer(text: String, code: Int = 200) { site.answers = { _, c -> json(c, text, code) } }

    // ------------------------------------------------------------------ whole lists

    @Test fun readsTheListsOfTheDesignsExample() = runBlocking {
        repeat(120) { site.playlist("p$it", "List $it", "a", "b") }
        site.playlists[0].songs += (1..130).map { FakeSite.Song("s$it", isrc = "ITABC2400001") }
        val lists = runner().playlists()
        assertEquals((0 until 120).map { "p$it" }, ids(lists))
        assertEquals(120, lists.total)
        assertEquals("132", lists.rows[0][RowField.COUNT])
        assertEquals("three pages and no more", 3, site.calls.size)
        assertEquals("https://api.musicablu.example/v2/playlists?user=u-4711&limit=50&offset=100", site.calls[2].url)
        site.calls.clear()
        val songs = runner().tracks(mapOf(RowField.ID to "p0"), 132)
        assertEquals(132, songs.rows.size)
        assertEquals(0, songs.missing)
        assertEquals(listOf("Band"), songs.rows[5].values[RowField.ARTISTS])
        assertEquals(listOf("null", "\"c50\"", "\"c100\""), site.calls.map { Regex(""""after":([^}]*)""").find(it.body!!)!!.groupValues[1] })
        val c = site.calls[0]
        assertEquals(listOf("custom.1", "POST", "application/json", "authorization,x-csrf-token", "true", "true"), listOf(c.service, c.method, c.contentType, c.headers.joinToString(","), "${c.cookies}", "${c.desktop}"))
    }

    @Test fun everyWayOfTurningThePages() = runBlocking {
        fun page(u: HttpUrl) = u.queryParameter("p")!!.toInt()
        // Numbered pages without a total: a short one, then one more that is empty, or not there, or the same again.
        for (end in listOf("""{"l": []}""" to 200, """{"error": "no such page"}""" to 404, """{"l": ${rows(101..130)}}""" to 200, """{"done": true}""" to 200, "" to 204)) {
            site.calls.clear()
            site.answers = { u, c -> if (page(u) <= 2) json(c, """{"l": ${rows((page(u) - 1) * 50 + 1..page(u) * 50)}}""") else if (page(u) == 3) json(c, """{"l": ${rows(101..130)}}""") else json(c, end.first, end.second) }
            assertEquals("$end", (1..130).map { "$it" }, ids(runner(paged("p={page}", """{"kind": "page", "size": 50}""")).playlists()))
            assertEquals(4, site.calls.size)
        }
        // The list ends with a full page: the next is empty, or is no page.
        for (code in listOf(200, 404)) {
            site.answers = { u, c -> if (page(u) <= 1) json(c, """{"l": ${rows(page(u) * 50 + 1..page(u) * 50 + 50)}}""") else json(c, """{"l": []}""", code) }
            assertEquals(100, runner(paged("p={page}", """{"kind": "page", "first": 0, "size": 50}""")).playlists().rows.size)
        }
        // A cursor that is a whole address, and one the first page wants too.
        site.answers = { u, c -> val at = u.queryParameter("after")!!; json(c, if (at == "*") """{"l": ${rows(1..2)}, "next": "https://evil.example/x?after=b%2F1"}""" else if (at == "b/1") """{"l": ${rows(3..3)}, "next": null}""" else "{}") }
        site.calls.clear()
        assertEquals(listOf("1", "2", "3"), ids(runner(paged("after={cursor}", """{"kind": "cursor", "next": "$.next", "param": "after", "first": "*"}""")).playlists()))
        assertTrue("only the cursor is taken from it", site.calls.all { it.url.startsWith("https://api.musicablu.example/") })
    }

    @Test fun aSiteThatLeavesRowsOutOfItsPagesIsReadToTheEnd() = runBlocking {
        site.answers = { u, c -> val o = u.queryParameter("o")!!.toInt(); json(c, """{"l": ${rows(o + 1..minOf(o + if (o == 50) 43 else 50, 170))}, "t": 170}""") }
        val l = runner(paged("o={offset}", """{"kind": "offset", "size": 50, "total": "$.t"}""")).playlists()
        assertEquals(163, l.rows.size)
        assertEquals("the seven it did not send are told", 7, l.missing)
    }

    @Test fun aTotalSmallerThanWhatComesEndsNothing() = runBlocking {
        // The recipe took the number of pages for the total: a list cut at the first page would lack two thirds.
        site.answers = { u, c -> val o = u.queryParameter("o")!!.toInt(); json(c, """{"l": ${if (o >= 130) "[]" else rows(o + 1..minOf(o + 50, 130))}, "t": 3}""") }
        assertEquals(130, runner(paged("o={offset}", """{"kind": "offset", "size": 50, "total": "$.t"}""")).playlists().rows.size)
    }

    @Test fun aTotalThatIsOnlyThePagesOwnIsSeenByThePlaylistsCount() = runBlocking {
        site.playlist("p1", "Jazz").songs += (1..130).map { FakeSite.Song("s$it") }
        val r = RecipeFormat.read(FakeSite.RECIPE.replace(""""json": {"operationName": "PlaylistTracks", "variables": {"id": "{playlist.id}", "after": "{cursor}"}, "extensions": {"persistedQuery": {"sha256Hash": "9f2c"}}}""", """"json": {"query": "query Q { l }", "id": "{playlist.id}", "o": "{offset}"}""")
            .replace(Regex(""""paging": \{"kind": "cursor".*?\}""")) { """"paging": {"kind": "offset", "size": 50, "total": "$.n"}""" }.replace("$.data.playlist.tracks.edges", "$.l"))
        site.answers = { _, c ->
            val page = site.playlists[0].songs.drop(Regex(""""o":(\d+)""").find(c.body!!)!!.groupValues[1].toInt()).take(50)
            json(c, """{"n": ${page.size}, "l": [${page.joinToString(",") { """{"cursor": "c", "node": ${site.node(it)}}""" }}]}""")
        }
        assertEquals(130, runner(r).tracks(mapOf(RowField.ID to "p1"), 130).rows.size)
    }

    @Test fun oneAnswerShorterThanTheSitesCount() = runBlocking {
        site.playlist("p1", "Jazz")
        site.answers = { u, c -> if (u.encodedPath == "/graphql") json(c, """{"data": {"playlist": {"tracks": {"totalCount": 340, "pageInfo": {"hasNextPage": false, "endCursor": null}, "edges": [{"cursor": "1", "node": ${site.node(FakeSite.Song("a"))}}]}}}}""") else null }
        assertEquals(339, runner().tracks(mapOf(RowField.ID to "p1"), 340).missing)
    }

    @Test fun anEmptyListIsOneOnlyWhenTheSiteSaysSo() = runBlocking {
        assertEquals(0, runner().playlists().rows.size)
        answer("""{"total": 0}""")
        assertEquals(0, runner().playlists().rows.size)
        answer("""{"total": 12}""")
        fails(Kind.CHANGED)
        answer("{}")
        fails(Kind.CHANGED)
        Unit
    }

    @Test fun whatStandsAroundTheData() = runBlocking {
        val r = paged("a=1", "")
        for (t in listOf(")]}'\n{\"l\": [{\"id\": 1, \"n\": \"A &amp; B &#39;x&#x27;\"}]}", "for(;;);{\"l\": [{\"id\": 1, \"n\": \"A & B 'x'\"}]}", "/**/cb12({\"l\": [{\"id\": 1, \"n\": \"A & B 'x'\"}]});", "\uFEFF {\"l\": [{\"id\": 1, \"n\": \"A & B 'x'\"}]}")) {
            answer(t)
            assertEquals("A & B 'x'", runner(r).playlists().rows.single()[RowField.NAME])
        }
        answer("""{"l": [{"id": "a&amp;b", "n": "x"}]}""")
        assertEquals("an id goes back as it came", "a&amp;b", runner(r).playlists().rows.single()[RowField.ID])
    }

    // ------------------------------------------------------------------ a site that is not as it was

    @Test fun anotherShapeIsAnErrorAndNeverAnEmptyList() {
        val r = paged("a=1", "")
        for (t in listOf("{}", "[]", """{"l": null}""", """{"l": {}}""", """{"l": "x"}""", """{"items": []}""", """{"l": [1, 2, 3]}""", """{"l": [{"n": "a"}, {"n": "b"}, {"n": "c"}]}""", """{"l": [{"id": 1}, {"id": 2}, {"id": 3}]}""",
            """{"l": [{"id": {"x": 1}, "n": "a"}, {"id": [1], "n": "b"}, {"id": true, "n": "c"}]}""", """{"l": [{"id": 1, "n": "a"}""", "{\"l\": ${"[".repeat(10_000)}", "", "null", "7", "<html>hello</html>")) {
            pace.mended()
            answer(t)
            fails(Kind.CHANGED, r)
        }
    }

    @Test fun aPageThatChangesShapeInTheMiddle() {
        site.playlist("p1", "Jazz").songs += (1..120).map { FakeSite.Song("s$it") }
        for (second in listOf("{}", """{"data": {"playlist": {"tracks": null}}}""", """{"data": {"playlist": {"tracks": {"totalCount": 120, "pageInfo": {"hasNextPage": "yes"}, "edges": []}}}}""",
            """{"data": {"playlist": {"tracks": {"totalCount": 120, "pageInfo": {}, "edges": [{"cursor": "9", "node": {"id": "x", "title": "y"}}]}}}}""",
            """{"data": {"playlist": {"tracks": {"totalCount": 120, "pageInfo": {"hasNextPage": true}, "edges": [{"cursor": "9", "node": {"id": "x", "title": "y"}}]}}}}""")) {
            pace.mended()
            site.answers = { _, c -> if (c.body!!.contains("c50")) json(c, second) else null }
            fails(Kind.CHANGED) { tracks(mapOf(RowField.ID to "p1")) }
        }
    }

    @Test fun aFewUnreadableRowsAreCountedAndMostOfThemAreAnError() = runBlocking {
        val r = paged("a=1", "")
        answer("""{"l": [${(1..8).joinToString(",") { """{"id": $it, "n": "L"}""" }}, null, {"id": 9, "n": ""}]}""")
        assertEquals(2, runner(r).playlists().unreadable)
        answer("""{"l": [${(1..4).joinToString(",") { """{"id": $it, "n": "L"}""" }}, null, null, null, null, null]}""")
        fails(Kind.CHANGED, r)
        Unit
    }

    @Test fun anIdOfOursIsNobodyElses() = runBlocking {
        answer("""{"l": [{"id": "__liked__", "n": "Mine"}, {"id": "a", "n": "B"}]}""")
        assertEquals(listOf("a"), ids(runner(paged("a=1", "")).playlists()))
    }

    // ------------------------------------------------------------------ without an end

    @Test fun endlessPagingStops() {
        val byPage = paged("p={page}", """{"kind": "page", "size": 2}""")
        site.answers = { u, c -> val p = u.queryParameter("p")!!.toInt(); json(c, """{"l": ${rows(p * 2..p * 2 + 1)}}""") }
        fails(Kind.TOO_LONG, byPage)
        assertEquals(RecipeLimits.PAGES, site.calls.size)
        assertEquals("a long list is no error of the site", 0L, pace.pausedUntil())
        // The page asked for makes no difference.
        site.answers = { _, c -> json(c, """{"l": ${rows(1..2)}}""") }
        fails(Kind.CHANGED, byPage)
        // The same cursor again, and one that goes round.
        val byCursor = paged("c={cursor}", """{"kind": "cursor", "next": "$.next"}""")
        site.answers = { _, c -> json(c, """{"l": ${rows(1..2)}, "next": "x"}""") }
        fails(Kind.CHANGED, byCursor)
        pace.mended()
        site.answers = { u, c -> json(c, """{"l": ${rows(1..2)}, "next": "${if (u.queryParameter("c") == "x") "y" else "x"}"}""") }
        fails(Kind.CHANGED, byCursor)
    }

    /** 200 pages of a list, not one more: decided on 24/12 for playlists of thousands of songs on sites with small pages. */
    @Test fun aListOfTwoHundredPagesIsReadWhole() = runBlocking {
        site.answers = { u, c -> val p = u.queryParameter("p")!!.toInt(); json(c, if (p < 200) """{"l": ${rows(p * 2..p * 2 + 1)}, "t": 400}""" else """{"l": []}""") }
        val r = paged("p={page}", """{"kind": "page", "first": 0, "size": 2, "total": "$.t"}""")
        assertEquals(400, runner(r).playlists().rows.size)
        assertEquals(200, site.calls.size)
    }

    @Test fun aTotalThatGrowsAtEveryPageStopsToo() {
        site.answers = { u, c -> val o = u.queryParameter("o")!!.toInt(); json(c, """{"l": ${rows(o + 1..o + 2)}, "t": ${o + 100}}""") }
        fails(Kind.TOO_LONG, paged("o={offset}", """{"kind": "offset", "size": 2, "total": "$.t"}"""))
    }

    @Test fun answersThatGrowAreNotRead() {
        answer("""{"l": [], "x": "${"a".repeat(RecipeLimits.ANSWER_BYTES.toInt())}"}""")
        fails(Kind.TOO_LONG, paged("a=1", ""))
        answer("""{"l": [${"{},".repeat(450_000)}{}]}""")
        fails(Kind.CHANGED, paged("a=1", ""))
    }

    // ------------------------------------------------------------------ pace and pauses

    @Test fun oneCallAtATimeAndNeverFaster() = runBlocking {
        repeat(120) { site.playlist("p$it", "L") }
        runner().playlists()
        assertEquals(listOf(1_200L, 1_200L), time.waits)
        time.now += 700
        runner().playlists()
        assertEquals("the pace goes on from one list to the next", 500L, time.waits[2])
    }

    @Test fun fourHundredCallsAnHour() = runBlocking {
        site.playlist("p1", "Jazz", "a")
        val r = FakeSite.recipe.let { it.copy(pace = Recipe.Pace(maxCallsPerRun = 5)) }
        repeat(5) { runner(r).playlists() }
        fails(Kind.LIMIT, r)
        assertEquals(5, site.calls.size)
        assertEquals("not an error of the site", 0L, pace.pausedUntil())
        time.now += 60 * 60_000
        assertEquals(1, runner(r).playlists().rows.size)
    }

    @Test fun threeErrorsInARowAreAnHourOfPeace() = runBlocking {
        site.playlist("p1", "Jazz", "a")
        answer("""{"error": "x"}""", 500)
        repeat(2) { fails(Kind.REFUSED) }
        site.answers = { _, _ -> null }
        runner().playlists()
        answer("""{"error": "x"}""", 503)
        repeat(3) { fails(Kind.REFUSED) }
        val asked = site.calls.size
        site.answers = { _, _ -> null }
        fails(Kind.PAUSED)
        // Across a restart too.
        val again = RecipePace("custom.1", time.kv, { time.now }, time.pause)
        assertTrue(again.pausedUntil() > time.now)
        time.now += 59 * 60_000
        fails(Kind.PAUSED)
        assertEquals("not asked meanwhile", asked, site.calls.size)
        time.now += 60_000
        assertEquals(1, runner().playlists().rows.size)
        assertNull(pace.lastError())
    }

    @Test fun afterAPauseOneMoreErrorIsEnough() {
        answer("{}")
        repeat(3) { fails(Kind.CHANGED) }
        assertEquals("during the pause the reason is still said", Kind.CHANGED, fails(Kind.CHANGED).kind)
        assertEquals(3, site.calls.size)
        time.now += RecipeLimits.PAUSE_MS
        fails(Kind.CHANGED)
        fails(Kind.CHANGED)
        assertEquals(4, site.calls.size)
        // Taught or signed in again: asked at once.
        pace.mended()
        fails(Kind.CHANGED)
        assertEquals(5, site.calls.size)
    }

    @Test fun aClockPutBackDoesNotMakeAPauseLonger() {
        answer("{}")
        repeat(3) { fails(Kind.CHANGED) }
        time.now -= 100L * 24 * 60 * 60_000
        assertEquals(0L, pace.pausedUntil())
    }

    @Test fun aCheckOfThePersonStopsAtOnce() {
        for (page in listOf(
            RecipeAnswer(403, "<html><head><title>Just a moment...</title>", ""), RecipeAnswer(200, "<html><script src=\"https://www.google.com/recaptcha/api.js\"></script>", ""),
            RecipeAnswer(403, """{"url": "https://geo.captcha-delivery.example/captcha/"}""", ""), RecipeAnswer(503, "<div id=\"cf-challenge\">", ""), RecipeAnswer(200, """{"items": []}""", "", checks = true),
        )) {
            pace.mended(); site.calls.clear()
            site.answers = { _, c -> RecipeAnswer(page.code, page.text, c.url, page.checks) }
            fails(Kind.CHECK)
            fails(Kind.CHECK)
            assertEquals("not asked again: ${page.text}", 1, site.calls.size)
        }
    }

    @Test fun theUsersSignInIsAskedForWhereItIsWhatIsMissing() {
        val g = """{"errors": [{"message": "x", "extensions": {"code": "UNAUTHENTICATED"}}], "data": null}"""
        for ((text, code) in listOf("""{"e": 1}""" to 401, """{"e": 1}""" to 403, "" to 302, "" to 307, g to 200, "<form><input name=p type=\"password\"></form>" to 200, "<form><input type=password><div class=g-recaptcha></form>" to 200)) {
            pace.mended()
            answer(text, code)
            fails(Kind.SIGN_IN)
        }
        pace.mended()
        site.answers = { _, _ -> RecipeAnswer(200, """{"items": [], "total": 0}""", "https://login.evil.example/") }
        fails(Kind.SIGN_IN)
    }

    @Test fun noConnectionIsNotTheSitesFault() {
        site.answers = { _, _ -> throw IOException("Unable to resolve host") }
        repeat(4) { assertTrue(runCatching { runBlocking { runner().playlists() } }.exceptionOrNull() is IOException) }
        assertEquals(0L, pace.pausedUntil())
        assertNull(pace.lastError())
    }

    // ------------------------------------------------------------------ where a call goes

    @Test fun aPublicNameWithAHomeAddressIsNeverCalled() {
        for (a in listOf("192.168.1.1", "127.0.0.1", "10.1.2.3", "169.254.169.254", "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "::ffff:192.168.1.1", "64:ff9b::c0a8:101")) {
            pace.mended()
            dns = object : Dns { override fun lookup(hostname: String) = FakeSite.DNS.lookup(hostname) + InetAddress.getByName(a) }
            fails(Kind.ADDRESS)
        }
        assertEquals(0, site.calls.size)
    }

    @Test fun anIdNeverLeadsToAnotherAddress() = runBlocking {
        val r = RecipeFormat.read(FakeSite.RECIPE.replace("musicablu.example/graphql", "musicablu.example/p/{playlist.id}/songs"))
        answer("{}")
        for (id in listOf("@evil.example", "/../../x", "\\evil", "?a=1#", ":8443/", "%2e%2e", "..;/")) {
            pace.mended()
            fails(Kind.CHANGED, r) { tracks(mapOf(RowField.ID to id)) }
        }
        assertTrue(site.calls.toString(), site.calls.all { Regex("""https://api\.musicablu\.example/p/[A-Za-z0-9%._~-]+/songs""").matches(it.url) })
        val asked = site.calls.size
        for (id in listOf(".", "..")) fails(Kind.CHANGED, r) { tracks(mapOf(RowField.ID to id)) }
        assertEquals(asked, site.calls.size)
    }

    // ------------------------------------------------------------------ what is said

    @Test fun theLogSaysWhatWasReadAndNeverWhereOrWhat() = runBlocking {
        site.playlist("p-secret-1", "Secret list", "s-secret").songs += FakeSite.Song("s2", "Secret song", "Secret artist")
        runner().playlists()
        runner().tracks(mapOf(RowField.ID to "p-secret-1"), 5)
        assertEquals(listOf("the playlists, page 1: 200, 1 rows", "a playlist, page 1: 200, 2 rows", "a playlist: 2 rows read of the 5 the site counts"), log)
        answer("""{"secret": "Secret"}""", 500); fails(Kind.REFUSED)
        answer("""{"secret": "Secret"}"""); fails(Kind.CHANGED)
        answer("<html>secret captcha"); fails(Kind.CHECK)
        val all = log.joinToString("\n")
        assertFalse(all, Regex("secret|musicablu|u-4711", RegexOption.IGNORE_CASE).containsMatchIn(all))
    }
}
