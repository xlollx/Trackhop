package com.xlollx.songport.diy

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the guide decides without a screen: the address, the recipe out of what was seen, the playlist opened, the count, a column with the wrong name. */
class DiyGuideTest {
    private fun site(typed: String) = (DiyGuide.address(typed) as? DiyGuide.Address.Site)?.url

    @Test fun anAddressAsPeopleTypeIt() {
        assertEquals("https://music.blue.example/", site("music.blue.example"))
        assertEquals("https://music.blue.example/me?tab=1", site("  https://Music.Blue.example/me?tab=1 "))
        assertEquals("only https is ever opened", "https://music.blue.example/", site("http://music.blue.example"))
        for (wrong in listOf("", "music", "my music", "localhost", "192.168.1.4", "https://10.0.0.1/", "nas.local", "music.blue.example:8080", "https://me:pass@music.blue.example", "ftp://music.blue.example", "javascript:alert(1)", "file:///etc/hosts", "http://[::1]/"))
            assertEquals(wrong, DiyGuide.Address.Wrong, DiyGuide.address(wrong))
    }

    @Test fun aServiceTrackhopHasIsNamed() {
        fun known(typed: String) = (DiyGuide.address(typed) as? DiyGuide.Address.Known)?.services?.first()
        assertEquals("deezer", known("www.deezer.com/it/"))
        assertEquals("spotify", known("https://open.spotify.com"))
        assertEquals("amazon", known("music.amazon.co.uk"))
        assertEquals("soundcloud", known("soundcloud.com"))
        assertNull("a name that only ends like it", known("notdeezer.com"))
        assertNull(known("deezer.com.blue.example"))
        assertNull("Amazon's shop is not its music", known("www.amazon.com"))
    }

    @Test fun theNameToStartFrom() {
        assertEquals("Musicablu", DiyGuide.suggestedName("www.musicablu.example"))
        assertEquals("Blue Music", DiyGuide.suggestedName("play.blue-music.co.uk"))
        assertTrue(DiyGuide.ofSite("api.musicablu.example", "https://www.musicablu.example/"))
        assertFalse(DiyGuide.ofSite("xmusicablu.example", "https://www.musicablu.example/"))
    }

    // ------------------------------------------------------------------ from what the page asked to the songs read again

    private val site = FakeSite()
    private val capture = GuideCapture()
    private var n = 0

    /** The page asks, and the guide sees it. */
    private fun asks(step: GuideStep, url: String, page: String, body: String? = null, headers: Set<String> = setOf("authorization")) {
        val call = RecipeCall(DiyServices.TRIAL, setOf(url.toHttpUrl().host), if (body == null) "GET" else "POST", url, body)
        val a = runBlocking { site.send(call) }
        val k = "k${n++}"
        capture.left(k, step)
        capture.came(k, Captured(call.method, url, headers, body, a.code, "application/json", a.text, page))
    }

    private val home = "https://www.musicablu.example/library?sid=secret"
    private fun playlists() = asks(GuideStep.PLAYLISTS, "https://api.musicablu.example/v2/playlists?user=u-4711&limit=50&offset=0", home)
    private fun songs(id: String, after: String?) = asks(
        GuideStep.PLAYLIST, "https://api.musicablu.example/graphql", "https://www.musicablu.example/playlist/$id",
        """{"operationName":"PlaylistTracks","variables":{"id":"$id","after":${after?.let { "\"$it\"" }}},"extensions":{"persistedQuery":{"sha256Hash":"9f2c"}}}""", setOf("authorization", "x-csrf-token"),
    )

    private fun many(prefix: String, count: Int) = Array(count) { "$prefix$it" }

    private fun list(f: Finding): FoundList = when (f) { is Finding.Sure -> f.list; is Finding.Ask -> f.lists.first(); is Finding.None -> throw AssertionError("nothing found: ${f.why}") }

    @Test fun fromThePageToTheSongsReadAgain() = runBlocking {
        site.playlist("pl-1001", "Summer", *many("a", 120))
        site.playlist("pl-1002", "Winter", *many("b", 7))
        site.playlist("pl-1003", "Rain", *many("c", 9))
        playlists()
        val lists = list(capture.playlists())
        assertEquals(3, lists.rowsRead)
        songs("pl-1001", null); songs("pl-1001", "c50"); songs("pl-1001", "c100")
        val tracks = list(capture.tracks())
        assertEquals(120, tracks.rowsRead)
        val r = DiyGuide.recipe("Musica Blu", home, lists, tracks, desktop = false)
        assertNotNull(r); r!!
        assertEquals("no query: it may carry a token", "https://www.musicablu.example/library", r.site.start)
        assertEquals(listOf("api.musicablu.example", "www.musicablu.example"), r.site.hosts)
        assertEquals(listOf("authorization", "x-csrf-token"), r.session.headers)
        assertFalse("the opened playlist's own code is in no call", "pl-1001" in RecipeFormat.write(r))
        // Read again from the start, as the guide does before it asks anything.
        val env = ContractEnv(); val time = FakeTime()
        try {
            val services = DiyServices(File(env.dataDir, "diy"), site, env.keyValues("diy_state"), {}, { time.now }, time.pause, FakeSite.DNS)
            val all = services.trial(r).playlists()
            val opened = capture.opened(all.rows)!!
            assertEquals("Summer", opened[RowField.NAME])
            val l = services.trial(r).tracks(opened.values.mapValues { it.value.first() }, opened[RowField.COUNT]?.toInt())
            assertEquals(120, l.rows.size)
            assertTrue(DiyGuide.countIsRight(l))
        } finally { env.dataDir.deleteRecursively() }
    }

    /** The first step skipped: the playlists are found beside the songs of the one opened, or the guide knows they are missing. */
    @Test fun aPlaylistOpenedDirectly() {
        site.playlist("pl-1001", "Summer", *many("a", 40)); site.playlist("pl-1002", "Winter", *many("b", 7)); site.playlist("pl-1003", "Rain", *many("c", 9))
        fun opened(sideBar: Boolean) {
            capture.clear(); capture.skipFirst()
            val page = "https://www.musicablu.example/playlist/pl-1001"
            if (sideBar) asks(GuideStep.PLAYLIST, "https://api.musicablu.example/v2/playlists?user=u-4711&limit=50&offset=0", page)
            songs("pl-1001", null)
        }
        opened(sideBar = false)
        assertEquals(40, list(capture.tracks()).rowsRead)
        assertTrue("${capture.playlists()}", capture.playlists() is Finding.None)
        opened(sideBar = true)
        assertNotNull(DiyGuide.recipe("X", home, list(capture.playlists()), list(capture.tracks()), false))
        capture.clear(); playlists(); songs("pl-1001", null)
        assertEquals("not skipped, each step has its own", 3, list(capture.playlists()).rowsRead)
    }

    /** A site that lists the songs' codes and tells the songs from another of its hosts, some at a time: the whole guide, and the songs read again. */
    @Test fun aSiteThatListsCodesFirst() = runBlocking {
        val songs = (0 until 36).map { "9${10_000 + it * 7}" }
        // Whatever order they are asked in, the details come sorted: the playlist's order is the codes'.
        fun answer(url: String): String {
            val u = url.toHttpUrl()
            return when (u.encodedPath) {
                "/v2/users/u-4711/playlists" -> """{"items":[{"id":"pl-1001","title":"Summer","trackCount":36},{"id":"pl-1002","title":"Winter","trackCount":7},{"id":"pl-1003","title":"Rain","trackCount":9}],"total":3}"""
                "/v2/playlists/pl-1001" -> """{"id":"pl-1001","title":"Summer","tracks":[${songs.reversed().joinToString(",") { """{"id":$it}""" }}]}"""
                "/tracks" -> """[${u.queryParameter("ids")!!.split(',').sorted().joinToString(",") { """{"id":$it,"title":"Song $it","artist":"Band ${it.toInt() % 5}","duration":${180_000 + it.toInt()}}""" }}]"""
                else -> throw AssertionError(url)
            }
        }
        fun seen(step: GuideStep, url: String, page: String) { val k = "k${n++}"; capture.left(k, step); capture.came(k, Captured("GET", url, setOf("authorization"), null, 200, "application/json", answer(url), page)) }
        seen(GuideStep.PLAYLISTS, "https://api.musicablu.example/v2/users/u-4711/playlists", home)
        val page = "https://www.musicablu.example/playlist/pl-1001"
        seen(GuideStep.PLAYLIST, "https://api.musicablu.example/v2/playlists/pl-1001", page)
        for (some in songs.reversed().chunked(12)) seen(GuideStep.PLAYLIST, "https://more.musicablu.example/tracks?ids=${some.joinToString(",")}&user_id=u-4711", page)
        val f = capture.tracks()
        val r = DiyGuide.recipe("Musica Blu", home, list(capture.playlists()), list(f), false)
        assertNotNull("$f", r); r!!
        assertEquals("the details' host is one of the recipe's", listOf("api.musicablu.example", "more.musicablu.example", "www.musicablu.example"), r.site.hosts)
        val shown = DiyGuide.asks(r)
        assertEquals(r.calls.size, shown.size)
        assertTrue(shown.any { it.what == DiyGuide.Asks.What.DETAILS && it.host == "more.musicablu.example" })
        assertFalse("the user's own number is in no call", r.calls.any { "u-4711" in it.url })
        assertEquals(mapOf("me.1" to "u-4711"), r.local)
        assertEquals(listOf(RowField.TITLE, RowField.ARTISTS), DiyGuide.columns(r))
        assertNotNull("the columns are where the details are", DiyGuide.swapped(r, RowField.TITLE, RowField.ARTISTS))
        site.answers = { u, call -> FakeSite.json(call, answer(u.toString())) }
        val env = ContractEnv(); val time = FakeTime()
        try {
            val services = DiyServices(File(env.dataDir, "diy"), site, env.keyValues("diy_state"), {}, { time.now }, time.pause, FakeSite.DNS)
            val opened = capture.opened(services.trial(r).playlists().rows)!!
            val l = services.trial(r).tracks(opened.values.mapValues { it.value.first() }, 36)
            assertEquals(songs.reversed().map { "Song $it" }, l.rows.map { it[RowField.TITLE] })
            assertTrue(DiyGuide.countIsRight(l))
        } finally { env.dataDir.deleteRecursively() }
    }

    /** The answers of the made-up site of the app's UI tests (MusicaBlu.kt): found without a question there, or with the one the test waits for. */
    @Test fun theSiteOfTheUiTests() {
        val names = listOf("Summer 2026" to 120, "Rainy days" to 7, "Running" to 34, "Dinner" to 12)
        val words = listOf("Harbour", "Paper boats", "Late train", "Lemon tree", "Quiet street", "Second sun", "Glass", "North wind")
        val bands = listOf("The Tides", "Anna Ferri", "Low Lamps", "Kite Club", "Marea")
        fun seen(c: GuideCapture, step: GuideStep, path: String, page: String, answer: String) { val k = "k${n++}"; c.left(k, step); c.came(k, Captured("GET", "https://www.musicablu.example$path", setOf("Authorization"), null, 200, "application/json", answer, "https://www.musicablu.example$page")) }
        fun guide(read: Int, says: Int) = GuideCapture().also { c ->
            seen(c, GuideStep.PLAYLISTS, "/api/me/playlists?limit=50&offset=0", "/library", """{"items":[${names.mapIndexed { i, (t, k) -> """{"id":"pl-100${i + 1}","title":"$t","trackCount":${if (i == 0) says else k}}""" }.joinToString(",")}],"total":4}""")
            for (from in 0 until maxOf(read, 1) step 50) seen(c, GuideStep.PLAYLIST, "/api/playlists/pl-1001/tracks?limit=50&offset=$from", "/playlist/pl-1001",
                """{"tracks":[${(from until minOf(from + 50, read)).joinToString(",") { """{"id":"1${70_000 + it}","title":"${words[it % 8]} ${it + 1}","artist":"${bands[it % 5]}","album":"${bands[it % 5]} live","duration":${170_000 + it * 731}}""" }}],"total":$says}""")
        }
        val whole = guide(120, 120)
        assertTrue("playlists: ${whole.playlists()}", whole.playlists() is Finding.Sure)
        assertTrue("songs: ${whole.tracks()}", whole.tracks() is Finding.Sure)
        assertEquals(120, list(whole.tracks()).rowsRead)
        assertNotNull(DiyGuide.recipe("X", "https://www.musicablu.example/library", list(whole.playlists()), list(whole.tracks()), false))
        assertTrue("fewer than the site says: asked", guide(100, 112).tracks() is Finding.Ask)
        val two = GuideCapture()
        fun shelf(code: String, t: List<String>) = t.mapIndexed { i, x -> """{"id":"$code-90$i","title":"$x","trackCount":${20 + i}}""" }.joinToString(",")
        seen(two, GuideStep.PLAYLISTS, "/api/shelves", "/library", """{"left":[${shelf("la", listOf("Blue Monday mix", "Old friends", "Sunday"))}],"right":[${shelf("rb", listOf("Top of the week", "New voices", "Best of jazz"))}]}""")
        assertEquals(2, (two.playlists() as? Finding.Ask)?.lists?.size)
    }

    @Test fun whatIsTheUsersKeepsItsOwnNumberInEachCall() {
        val a = CallTemplate(CallTemplate.Method.GET, "https://a.example/{me.1}/x?s={me.2}")
        val fields = mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.NAME to JsonPath.parse("name")!!)
        val songs = mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.TITLE to JsonPath.parse("t")!!, RowField.ARTISTS to JsonPath.parse("a[*].n")!!)
        fun found(call: ReadCall, local: Map<String, String>) = FoundList(call, 1.0, emptyList(), 3, null, emptySet(), null, FoundIn.ANSWER, local, emptyList(), "a.example", call.map.fields, call.map.list, emptySet(), emptyList())
        val lists = found(ReadCall(a, ListMap(JsonPath.parse("$.l")!!, fields)), mapOf("me.1" to "u1", "me.2" to "sess"))
        val tracks = found(ReadCall(CallTemplate(CallTemplate.Method.POST, "https://a.example/{playlist.id}?s={me.1}", kotlinx.serialization.json.JsonObject(mapOf("query" to kotlinx.serialization.json.JsonPrimitive("query Q { l }"), "who" to kotlinx.serialization.json.JsonPrimitive("{me.2}")))), ListMap(JsonPath.parse("$.l")!!, songs)), mapOf("me.1" to "sess", "me.2" to "other"))
        val r = DiyGuide.recipe("X", "https://a.example/me#access_token=1", lists, tracks, false)!!
        assertEquals(mapOf("me.1" to "u1", "me.2" to "sess", "me.3" to "other"), r.local)
        assertEquals("https://a.example/{playlist.id}?s={me.2}", r.tracks.request.url)
        assertEquals("""{"query":"query Q { l }","who":"{me.3}"}""", r.tracks.request.json.toString())
        assertEquals("a fragment with a token goes", "https://a.example/me", r.site.start)
        assertEquals("a place on the site stays", "https://a.example/#/library", DiyGuide.recipe("X", "https://a.example#/library", lists, tracks, false)!!.site.start)
    }

    // ------------------------------------------------------------------ which playlist, how many, which column

    private fun row(vararg v: Pair<RowField, String>) = RecipeRow(v.associate { it.first to listOf(it.second) })

    @Test fun thePlaylistOpened() {
        val rows = listOf(row(RowField.ID to "12", RowField.NAME to "A"), row(RowField.ID to "123", RowField.NAME to "B"), row(RowField.ID to "vm:p:9 9", RowField.NAME to "C"))
        fun of(vararg pages: String, asked: List<String> = emptyList()) = DiyGuide.opened(rows, pages.toList(), asked)?.get(RowField.NAME)
        assertEquals("B", of("https://x.example/p/123"))
        assertEquals("the last one opened", "A", of("https://x.example/p/123", "https://x.example/p/12"))
        assertEquals("a page that names none does not hide the one before", "B", of("https://x.example/p/123", "https://x.example/home"))
        assertEquals("a code within another number is not it", null, of("https://x.example/p/91234"))
        assertEquals("C", of("https://x.example/list?u=vm%3Ap%3A9%209"))
        assertEquals("B", of("https://x.example/player", asked = listOf("https://api.x.example/q\n{\"list\":123}")))
    }

    @Test fun theCount() {
        val rows = List(10) { row(RowField.ID to "$it", RowField.TITLE to "t") }
        assertTrue(DiyGuide.countIsRight(RecipeListing(rows, 10, 0)))
        assertTrue("a site that counts nothing", DiyGuide.countIsRight(RecipeListing(rows, null, 0)))
        assertFalse(DiyGuide.countIsRight(RecipeListing(rows, 11, 0)))
        assertFalse("more than the site has: another list came with it", DiyGuide.countIsRight(RecipeListing(rows, 9, 0)))
        assertFalse(DiyGuide.countIsRight(RecipeListing(rows, null, 1)))
    }

    @Test fun columnsChangedOver() {
        val r = DiyGuide.swapped(FakeSite.recipe, RowField.TITLE, RowField.ARTISTS)!!
        assertEquals("a title is one", "node.artists[0].name", r.tracks.map.fields[RowField.TITLE].toString())
        assertEquals("node.title", r.tracks.map.fields[RowField.ARTISTS].toString())
        val rows = DiyGuide.swapped(listOf(RecipeRow(mapOf(RowField.ID to listOf("1"), RowField.TITLE to listOf("Band"), RowField.ARTISTS to listOf("Song", "x")))), RowField.TITLE, RowField.ARTISTS)
        assertEquals("Song", rows[0][RowField.TITLE])
        assertEquals(listOf("Band"), rows[0].values[RowField.ARTISTS])
        assertNull("a code is no text to change", DiyGuide.swapped(FakeSite.recipe, RowField.ID, RowField.TITLE))
    }

    @Test fun whatARecipeAsks() {
        val a = DiyGuide.asks(FakeSite.recipe.let { it.copy(tracks = it.tracks.copy(request = CallTemplate(CallTemplate.Method.GET, "https://api.musicablu.example/p/{playlist.id}/songs?after={cursor}"))) })
        assertEquals(listOf("PLAYLISTS api.musicablu.example/v2/playlists", "SONGS api.musicablu.example/p/…/songs"), a.map { "${it.what} ${it.host}${it.path}" })
        val apart = FakeSite.recipe.let { r -> r.copy(tracks = r.tracks.copy(details = Details(JsonPath.parse("$.songs")!!, mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.TITLE to JsonPath.parse("title")!!), CallTemplate(CallTemplate.Method.GET, "https://more.musicablu.example/songs?ids={ids}")))) }
        assertEquals("every call it can make is shown", apart.calls.size, DiyGuide.asks(apart).size)
        assertEquals("DETAILS more.musicablu.example/songs", DiyGuide.asks(apart).last().let { "${it.what} ${it.host}${it.path}" })
        assertNull("one column in the list and in the details, the other in the list alone", DiyGuide.swapped(apart, RowField.TITLE, RowField.ARTISTS))
    }

    // ------------------------------------------------------------------ the calls in their order

    @Test fun callsPassInTheOrderTheyLeft() {
        var now = 0L
        val c = GuideCapture({ now }, patience = 4_000)
        fun page(from: Int) = Captured("GET", "https://a.example/me/playlists?offset=$from", answer = """{"items":[${(from until from + 3).joinToString(",") { """{"id":"pl-10$it","name":"List $it","trackCount":$it}""" }}]}""", contentType = "application/json", page = "https://a.example/me/playlists")
        c.left("1", GuideStep.PLAYLISTS); c.left("2", GuideStep.PLAYLISTS)
        c.came("2", page(3))
        assertEquals("the first is still to come", 0, c.seen)
        c.came("1", page(0))
        assertEquals(2, c.seen)
        assertEquals("List 0", list(c.playlists()).rows.first().title)
        c.left("3", GuideStep.PLAYLISTS); c.left("4", GuideStep.PLAYLISTS); c.came("4", page(6))
        assertEquals(2, c.seen)
        now += 5_000; c.pass()
        assertEquals("one that never comes back holds nobody up", 3, c.seen)
        c.clear()
        assertTrue(c.playlists() is Finding.None)
    }

    @Test fun aSignInSentMeanwhileIsNotRead() {
        for (body in listOf("""{"user":"a","password":"b"}""", "user=a&password=b", "passwd=b")) {
            val c = GuideCapture()
            c.left("1", GuideStep.PLAYLISTS)
            c.came("1", Captured("POST", "https://a.example/login", body = body, answer = "{}", contentType = "application/json"))
            assertEquals(body, 0, c.seen)
        }
    }

    @Test fun noReleaseHasItOnYet() { assertFalse(DiySwitch.ON); assertNull(Providers.diy()) }
}
