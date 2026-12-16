package com.xlollx.songport.sync

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.providers.DiscoverSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections

/**
 * The user's Discogs collection and wantlist against a stand-in for the API (answers written by
 * hand from its documented shape): what is read, Discogs' six hours, the songs of the records, and
 * what an alert tells.
 */
class DiscogsTest {
    private fun res(name: String) = javaClass.getResource("/discogs/$name")!!.readText()
    private val hits: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val auth: MutableList<String?> = Collections.synchronizedList(ArrayList())
    private var stats: (String) -> Pair<Int, String> = { 200 to """{"lowest_price":{"value":34.0,"currency":"EUR"},"num_for_sale":12,"blocked_from_sale":false}""" }
    private var release: (String) -> Pair<Int, String> = { 200 to res("release.json") }
    private var wants: () -> String = { res("wants.json") }
    /** Every call as "METHOD path", and what a DELETE of a copy or a wanted record answers. */
    private val calls: MutableList<String> = Collections.synchronizedList(ArrayList())
    private var deleteCopy: (String) -> Int = { 204 }
    private var deleteWant: (String) -> Int = { 204 }
    /** The Retry-After a 429 goes out with, when set. */
    private var retryAfter: String? = null
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val path = ex.requestURI.path
            hits += path + (ex.requestURI.rawQuery?.let { "?$it" } ?: "")
            auth += ex.requestHeaders.getFirst("Authorization")
            calls += ex.requestMethod + " " + path
            val (code, body) = when {
                path == "/database/search" -> 200 to res("search.json")
                ex.requestMethod == "PUT" && path.startsWith("/users/some one/wants/") -> 201 to "{}"
                ex.requestMethod == "DELETE" && path.startsWith("/users/some one/wants/") -> deleteWant(path.substringAfterLast('/')) to ""
                ex.requestMethod == "POST" && path.startsWith("/users/some one/collection/folders/1/releases/") -> 201 to """{"instance_id":777001,"resource_url":"https://api.discogs.com/users/some%20one/collection/folders/1/releases/${path.substringAfterLast('/')}/instances/777001"}"""
                ex.requestMethod == "DELETE" && path.startsWith("/users/some one/collection/folders/") -> deleteCopy(path) to ""
                path == "/oauth/identity" -> 200 to """{"id":1,"username":"some one","resource_url":"https://api.discogs.com/users/some%20one","consumer_name":"x"}"""
                path == "/users/some one/collection/folders/0/releases" -> 200 to res("collection.json")
                path == "/users/some one/collection/value" -> 200 to """{"minimum":"€1,240.00","median":"€1,800.00","maximum":"€2,380.00"}"""
                path == "/users/some one/wants" -> 200 to wants()
                path.startsWith("/marketplace/stats/") -> stats(path.substringAfterLast('/'))
                path.startsWith("/releases/") -> release(path.substringAfterLast('/'))
                else -> 404 to "{}"
            }
            val bytes = body.toByteArray()
            if (code == 429) retryAfter?.let { ex.responseHeaders.add("Retry-After", it) }
            if (code == 204) ex.sendResponseHeaders(204, -1).also { ex.close() }
            else { ex.sendResponseHeaders(code, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) } }
        }
        start()
    }
    private val env = ContractEnv()
    private var clock = 1_800_000_000_000L

    @Before fun setUp() {
        Records.discogsBase = "http://127.0.0.1:${server.address.port}"
        Records.now = { clock }
        Records.tokenPace = Pacer(0)
        Records.saveToken(env, "TOKEN")
    }

    @After fun tearDown() {
        server.stop(0)
        Records.discogsBase = "https://api.discogs.com"
        Records.now = { System.currentTimeMillis() }
        Records.tokenPace = Pacer(1_050)
    }

    @Test fun `the collection is read with the token, the latest added first, with Discogs' estimate`() = runBlocking {
        val c = Discogs.collection(env)
        assertEquals("some one", c.user)
        assertEquals(listOf("Dummy", "Mezzanine", "OK Computer"), c.items.map { it.title })
        // "Portishead (2)" is Portishead; a spacer is no picture; year 0 is no year; formats once each.
        assertEquals("Portishead", c.items[0].artist); assertEquals(listOf("Vinyl"), c.items[0].formats)
        assertEquals("", c.items[1].thumb); assertNull(c.items[1].year)
        assertEquals("https://www.discogs.com/release/1362037", c.items[2].url)
        assertEquals(Discogs.Value("€1,240.00", "€1,800.00", "€2,380.00"), c.value)
        assertTrue(auth.all { it == "Discogs token=TOKEN" })
        // Kept for Discogs' six hours, and whose token it is for good.
        val n = hits.size
        Discogs.collection(env)
        assertEquals(n, hits.size)
        clock += Records.DISCOGS_TTL_MS + 1
        Discogs.collection(env)
        assertEquals(n + 2, hits.size)
        assertEquals(1, hits.count { it == "/oauth/identity" })
    }

    @Test fun `an empty wantlist kept is read again, so a record just added on Discogs shows`() = runBlocking {
        wants = { """{"pagination":{"page":1,"pages":1,"per_page":100,"items":0},"wants":[]}""" }
        assertTrue(Discogs.wantlist(env, "EUR").items.isEmpty())
        // Added on Discogs a minute later: shown on the next look, well within the six hours.
        wants = { res("wants.json") }
        clock += 60_000
        assertEquals(listOf("Kid A", "Heligoland"), Discogs.wantlist(env, "EUR").items.map { it.title })
        // A list with records is kept as before.
        val n = hits.size
        Discogs.wantlist(env, "EUR")
        assertEquals(n, hits.size)
    }

    @Test fun `no token asks nothing`() {
        Records.saveToken(env, "")
        assertTrue(runCatching { runBlocking { Discogs.collection(env) } }.exceptionOrNull() is Discogs.NoToken)
        assertTrue(hits.isEmpty())
    }

    @Test fun `the wantlist comes with what is for sale, the records with an alert first`() = runBlocking {
        stats = { id -> if (id == "2224498") 200 to """{"lowest_price":null,"num_for_sale":0,"blocked_from_sale":false}""" else 200 to """{"lowest_price":{"value":34.0,"currency":"EUR"},"num_for_sale":12}""" }
        val w = Discogs.wantlist(env, "EUR", first = setOf("2224498"))
        assertEquals(listOf("Kid A", "Heligoland"), w.items.map { it.title })
        assertEquals(12, w.markets["1810187"]?.forSale); assertEquals(34.0, w.markets["1810187"]?.lowest)
        assertEquals(0, w.markets["2224498"]?.forSale); assertNull(w.markets["2224498"]?.lowest)
        val asked = hits.filter { it.startsWith("/marketplace/stats/") }
        assertEquals(listOf("/marketplace/stats/2224498?curr_abbr=EUR", "/marketplace/stats/1810187?curr_abbr=EUR"), asked)
        assertEquals("https://www.discogs.com/sell/release/1810187", w.items[0].sellUrl)
    }

    @Test fun `a record's songs are its tracks, no headings`() {
        val tracks = Discogs.parseTracks(res("release.json"))
        assertEquals(listOf("Airbag", "Paranoid Android", "Exit Music (For A Film)"), tracks.map { it.title })
        assertTrue(tracks.all { it.artists == listOf("Radiohead") && it.album == "OK Computer" && it.id.isNotEmpty() })
    }

    @Test fun `my records as a playlist asks each record once a month and fails when none answers`() = runBlocking {
        release = { id -> if (id == "28461") 500 to "" else 200 to res("release.json").replace("OK Computer", "Album $id").replace("Airbag", "Song $id") }
        val tracks = DiscoverSource.tracks(env, DiscoverSource.RECORDS)
        // Two records answered (three songs each, two of them the same songs: once), one did not: asked again at the next run.
        assertEquals(listOf("Song 4950798", "Paranoid Android", "Exit Music (For A Film)", "Song 1362037"), tracks.map { it.title })
        assertEquals("Song 4950798", tracks.first().title)
        val n = hits.count { it.startsWith("/releases/") }
        DiscoverSource.tracks(env, DiscoverSource.RECORDS)
        assertEquals(n + 1, hits.count { it.startsWith("/releases/") })
        assertEquals("discover_myrecords_title", DiscoverSource.playlistInfo(env, DiscoverSource.RECORDS).name)
        // Discogs down for every record: the run fails rather than emptying the playlist.
        clock += Discogs.TRACKS_TTL_MS + 1
        release = { 500 to "" }
        assertTrue(runCatching { DiscoverSource.tracks(env, DiscoverSource.RECORDS) }.isFailure)
    }

    @Test fun `an alert tells a new copy and a price below the amount, once`() {
        val both = Discogs.WantAlert(newCopy = true, below = 30.0)
        fun m(n: Int, p: Double?) = Discogs.Market(n, p, "EUR")
        // The first look takes note of the copies; a price already below is told.
        val (s1, k1) = Discogs.diff(both, null, m(12, 34.0))
        assertTrue(k1.isEmpty())
        val (s2, k2) = Discogs.diff(both, s1, m(13, 34.0))
        assertEquals(listOf(Discogs.Kind.NEW_COPY), k2)
        // Below the amount: said once, with the price; the new copy that brought it is not said twice.
        val (s3, k3) = Discogs.diff(both, s2, m(14, 28.0))
        assertEquals(listOf(Discogs.Kind.BELOW), k3)
        assertEquals(28.0, s3.told)
        assertTrue(Discogs.diff(both, s3, m(14, 28.0)).second.isEmpty())
        assertTrue(Discogs.diff(both, s3, m(14, 29.0)).second.isEmpty())
        // Lower still: said again. Back above and below again: said again.
        assertEquals(listOf(Discogs.Kind.BELOW), Discogs.diff(both, s3, m(14, 25.0)).second)
        val (s4, _) = Discogs.diff(both, s3, m(13, 40.0))
        assertNull(s4.told)
        assertEquals(listOf(Discogs.Kind.BELOW), Discogs.diff(both, s4, m(13, 29.5)).second)
        // Fewer copies, none for sale, or an alert that does not ask: nothing.
        assertTrue(Discogs.diff(both, s4, m(0, null)).second.isEmpty())
        assertTrue(Discogs.diff(Discogs.WantAlert(), s1, m(20, 1.0)).second.isEmpty())
        assertEquals(listOf(Discogs.Kind.BELOW), Discogs.diff(Discogs.WantAlert(below = 30.0), null, m(3, 28.0)).second)
    }

    @Test fun `the daily look asks only the records with an alert, once a day`() = runBlocking {
        Discogs.wantlist(env, "EUR")
        hits.clear()
        val alerts = mapOf("1810187" to Discogs.WantAlert(newCopy = true, below = 30.0), "2224498" to Discogs.WantAlert())
        assertTrue(Discogs.checkWants(env, alerts, "EUR").isEmpty()) // 34: not below; the copies noted
        assertEquals(listOf("/marketplace/stats/1810187?curr_abbr=EUR"), hits.toList())
        // The same day: not asked again.
        assertTrue(Discogs.checkWants(env, alerts, "EUR").isEmpty())
        assertEquals(1, hits.size)
        clock += Discogs.CHECK_EVERY_MS + 1
        stats = { 200 to """{"lowest_price":{"value":28.0,"currency":"EUR"},"num_for_sale":13}""" }
        val hit = Discogs.checkWants(env, alerts, "EUR").single()
        assertEquals("Kid A", hit.item.title); assertEquals(Discogs.Kind.BELOW, hit.kind); assertEquals(28.0, hit.price); assertEquals(30.0, hit.below)
        // Discogs not answering: nothing said, nothing forgotten.
        clock += Discogs.CHECK_EVERY_MS + 1
        stats = { 500 to "" }
        assertTrue(Discogs.checkWants(env, alerts, "EUR").isEmpty())
        clock += Discogs.CHECK_EVERY_MS + 1
        stats = { 200 to """{"lowest_price":{"value":28.0,"currency":"EUR"},"num_for_sale":13}""" }
        assertTrue(Discogs.checkWants(env, alerts, "EUR").isEmpty())
        // No alert, or no token: no call.
        hits.clear(); clock += Discogs.CHECK_EVERY_MS + 1
        assertTrue(Discogs.checkWants(env, mapOf("1810187" to Discogs.WantAlert()), "EUR").isEmpty())
        Records.saveToken(env, "")
        assertTrue(Discogs.checkWants(env, alerts, "EUR").isEmpty())
        assertTrue(hits.isEmpty())
    }

    @Test fun `the daily run is planned for the wantlist's alerts too, only with 1_18's switch`() {
        val s = com.xlollx.songport.data.Settings(discogsWantAlerts = mapOf("1" to Discogs.WantAlert(newCopy = true)))
        assertNull(ArtistAlerts.plan(s))
        assertEquals(ArtistAlerts.Plan(1, false), ArtistAlerts.plan(s.copy(preview2 = true)))
        assertNull(ArtistAlerts.plan(s.copy(preview2 = true, artistAlerts = false)))
        assertNull(ArtistAlerts.plan(s.copy(preview2 = true, discogsWantAlerts = mapOf("1" to Discogs.WantAlert()))))
    }

    // ------------------------------------------------------------ search, add, take off

    @Test fun `a search reads releases only, as Artist - Title, a barcode asked by its digits`() = runBlocking {
        val found = Discogs.search(env, "radiohead ok computer")
        // The master is no release; a title with no artist stays as it is, and year "0" is no year.
        assertEquals(listOf("OK Computer", "Mezzanine", "Untitled"), found.map { it.title })
        assertEquals(listOf("Radiohead", "Massive Attack", ""), found.map { it.artist })
        assertNull(found[2].year)
        assertEquals(1997, found[0].year); assertEquals(listOf("Vinyl"), found[0].formats); assertEquals("", found[1].thumb)
        assertEquals("/database/search?q=radiohead%20ok%20computer&type=release&per_page=25", hits.last())
        Discogs.search(env, "7 24385-52411 8")
        assertEquals("/database/search?barcode=724385524118&type=release&per_page=25", hits.last())
        // Seven digits are no barcode; a blank text asks nothing.
        Discogs.search(env, "1234567")
        assertTrue(hits.last().startsWith("/database/search?q=1234567"))
        val n = hits.size
        assertTrue(Discogs.search(env, "  ").isEmpty())
        assertEquals(n, hits.size)
    }

    @Test fun `a copy has its instance and folder from the collection`() = runBlocking {
        val c = Discogs.collection(env)
        assertEquals(listOf(148842235L, 148842234L, 148842233L), c.items.map { it.instance })
        val e = Discogs.parseItem(com.xlollx.songport.net.parseJson("""{"id":5,"instance_id":9,"folder_id":3,"basic_information":{"id":5,"title":"T","artists":[]}}"""))
        assertEquals(9L, e?.instance); assertEquals(3L, e?.folder)
    }

    @Test fun `a release by its number is one record`() = runBlocking {
        val r = Discogs.release(env, 1362037)
        assertEquals("OK Computer", r.title); assertEquals("Radiohead", r.artist); assertEquals(1997, r.year)
        assertNull(Discogs.parseRelease("""{"id":5}"""))
    }

    @Test fun `added to the wantlist by PUT, first in the kept list`() = runBlocking {
        Discogs.wantlist(env, "EUR")
        val found = Discogs.search(env, "radiohead").first()
        Discogs.addToWantlist(env, found)
        assertTrue("PUT /users/some one/wants/1362037" in calls)
        assertEquals(listOf("OK Computer", "Kid A", "Heligoland"), Discogs.keptWantlist(env)!!.items.map { it.title })
        // Wanted twice: once in the list.
        Discogs.addToWantlist(env, found)
        assertEquals(3, Discogs.keptWantlist(env)!!.items.size)
    }

    @Test fun `added to the collection by POST in folder 1, with the instance Discogs numbers`() = runBlocking {
        Discogs.collection(env)
        val copy = Discogs.addToCollection(env, Discogs.search(env, "massive attack").first { it.id == 28461L })
        assertTrue("POST /users/some one/collection/folders/1/releases/28461" in calls)
        assertEquals(777001L, copy.instance); assertEquals(1L, copy.folder)
        val kept = Discogs.keptCollection(env)!!.items
        assertEquals(listOf(777001L, 148842235L, 148842234L, 148842233L), kept.map { it.instance })
    }

    @Test fun `nothing kept and nothing invented, an add with no list read keeps no list`() = runBlocking {
        Discogs.addToCollection(env, Discogs.Item(5, "T", "A"))
        Discogs.addToWantlist(env, Discogs.Item(5, "T", "A"))
        assertNull(Discogs.keptCollection(env)); assertNull(Discogs.keptWantlist(env))
    }

    @Test fun `a copy is taken off by its folder, release and instance, no other`() = runBlocking {
        val c = Discogs.collection(env)
        // Mezzanine (28461) is the second item; the folder the copy is in is the one in the DELETE.
        val pick = c.items[1].copy(folder = 3)
        calls.clear()
        val removed = Discogs.removeFromCollection(env, listOf(pick, pick, c.items[0].copy(instance = 0)))
        assertEquals(listOf(pick), removed)
        assertEquals(listOf("DELETE /users/some one/collection/folders/3/releases/28461/instances/148842234"), calls.toList())
        assertEquals(listOf("Dummy", "OK Computer"), Discogs.keptCollection(env)!!.items.map { it.title })
        // Without a folder: Uncategorized.
        calls.clear()
        Discogs.removeFromCollection(env, listOf(c.items[0].copy(folder = 0)))
        assertEquals(listOf("DELETE /users/some one/collection/folders/1/releases/4950798/instances/148842235"), calls.toList())
    }

    @Test fun `a refusal stops the run, what was taken off stays taken off and the rest is untouched`() = runBlocking {
        val c = Discogs.collection(env)
        deleteCopy = { p -> if ("28461" in p) 404 else 204 }
        calls.clear()
        val e = runCatching { Discogs.removeFromCollection(env, c.items.map { it.copy(folder = 1) }) }.exceptionOrNull()
        assertTrue(e is com.xlollx.songport.model.ProviderException && e.code == 404)
        // Dummy went, Mezzanine refused, OK Computer was never asked.
        assertEquals(2, calls.size)
        assertEquals(listOf("Mezzanine", "OK Computer"), Discogs.keptCollection(env)!!.items.map { it.title })
    }

    @Test fun `taken off the wantlist by DELETE, only the ones picked`() = runBlocking {
        val w = Discogs.wantlist(env, "EUR")
        calls.clear()
        val gone = Discogs.removeFromWantlist(env, listOf(w.items[1], w.items[1]))
        assertEquals(listOf("Heligoland"), gone.map { it.title })
        assertEquals(listOf("DELETE /users/some one/wants/2224498"), calls.toList())
        assertEquals(listOf("Kid A"), Discogs.keptWantlist(env)!!.items.map { it.title })
        // Already not there (404): as gone; another answer: failure.
        deleteWant = { 404 }
        assertEquals(1, Discogs.removeFromWantlist(env, listOf(w.items[0])).size)
        deleteWant = { 500 }
        assertTrue(runCatching { Discogs.removeFromWantlist(env, listOf(w.items[0])) }.isFailure)
    }

    @Test fun `bought puts it in the collection before taking it off the wantlist, and a failed add leaves it wanted`() = runBlocking {
        val w = Discogs.wantlist(env, "EUR"); Discogs.collection(env)
        calls.clear()
        val copy = Discogs.bought(env, w.items[0]).also { assertTrue(!it.wantlistPending) }.item
        assertEquals(listOf("POST /users/some one/collection/folders/1/releases/1810187", "DELETE /users/some one/wants/1810187"), calls.toList())
        assertEquals(777001L, copy.instance)
        assertEquals(listOf("Heligoland"), Discogs.keptWantlist(env)!!.items.map { it.title })
        assertEquals("Kid A", Discogs.keptCollection(env)!!.items.first().title)
        // A server error on the add: nothing taken off the wantlist.
        Records.saveToken(env, "TOKEN"); calls.clear()
        server.removeContext("/"); server.createContext("/") { ex -> calls += ex.requestMethod + " " + ex.requestURI.path; ex.sendResponseHeaders(500, -1); ex.close() }
        assertTrue(runCatching { Discogs.bought(env, w.items[1]) }.isFailure)
        assertTrue(calls.none { it.startsWith("DELETE") })
    }

    /**
     * Reported 06/12: a record marked bought went into the collection and stayed on the wantlist.
     * Reading the wantlist with its prices had spent Discogs' 60 calls a minute, the DELETE got a 429
     * (never retried), and the page said "too many requests" though the record was in the collection.
     */
    @Test fun `bought with Discogs asking to slow down is in the collection and comes off the wantlist on the next open`() = runBlocking {
        val w = Discogs.wantlist(env, "EUR"); Discogs.collection(env)
        calls.clear()
        deleteWant = { 429 }
        val b = Discogs.bought(env, w.items[0])
        assertEquals(listOf("POST /users/some one/collection/folders/1/releases/1810187", "DELETE /users/some one/wants/1810187"), calls.toList())
        assertTrue(b.wantlistPending)
        assertEquals(777001L, b.item.instance)
        assertEquals(60_000L, b.retryAfterMs)
        assertEquals(setOf(1810187L), Discogs.pendingRemovals(env))
        // Shown as bought: in the collection, off the kept wantlist, also when the list is read again meanwhile.
        assertEquals("Kid A", Discogs.keptCollection(env)!!.items.first().title)
        assertEquals(listOf("Heligoland"), Discogs.keptWantlist(env)!!.items.map { it.title })
        calls.clear()
        assertEquals(listOf("Heligoland"), Discogs.wantlist(env, "EUR", refresh = true).items.map { it.title })
        assertTrue("not asked again within Discogs' minute", calls.none { it.startsWith("DELETE") })
        // A minute later, the next open takes it off, before anything else.
        clock += 61_000; deleteWant = { 204 }; calls.clear()
        assertEquals(listOf("Heligoland"), Discogs.wantlist(env, "EUR").items.map { it.title })
        assertEquals("DELETE /users/some one/wants/1810187", calls.first())
        assertEquals(emptySet<Long>(), Discogs.pendingRemovals(env))
        calls.clear()
        assertEquals(0, Discogs.finishPending(env))
        assertTrue(calls.isEmpty())
    }

    @Test fun `a removal left for later counts as done when Discogs says it is not there, and waits as long as Discogs asks`() = runBlocking {
        val w = Discogs.wantlist(env, "EUR")
        deleteWant = { 429 }; retryAfter = "120"
        assertEquals(120_000L, Discogs.bought(env, w.items[1]).retryAfterMs)
        clock += 61_000; calls.clear()
        assertEquals(0, Discogs.finishPending(env))
        assertTrue(calls.isEmpty())
        // Still refused: waits again. Then gone already (404): done.
        clock += 60_000
        assertEquals(0, Discogs.finishPending(env))
        assertEquals(setOf(2224498L), Discogs.pendingRemovals(env))
        clock += 121_000; deleteWant = { 404 }
        assertEquals(1, Discogs.finishPending(env))
        assertEquals(emptySet<Long>(), Discogs.pendingRemovals(env))
        assertEquals(listOf("Kid A"), Discogs.keptWantlist(env)!!.items.map { it.title })
    }

    @Test fun `wanted again before it came off, it stays wanted`() = runBlocking {
        val w = Discogs.wantlist(env, "EUR")
        deleteWant = { 429 }
        assertTrue(Discogs.bought(env, w.items[0]).wantlistPending)
        Discogs.addToWantlist(env, w.items[0])
        assertEquals(emptySet<Long>(), Discogs.pendingRemovals(env))
        clock += 61_000; deleteWant = { 204 }; calls.clear()
        Discogs.wantlist(env, "EUR")
        assertTrue(calls.none { it.startsWith("DELETE") })
    }

    @Test fun `a token Discogs refuses on a write says so`() = runBlocking {
        server.removeContext("/"); server.createContext("/") { ex -> ex.sendResponseHeaders(401, -1); ex.close() }
        val e = runCatching { Discogs.addToWantlist(env, Discogs.Item(5, "T", "A")) }.exceptionOrNull()
        assertTrue(e is com.xlollx.songport.model.ProviderException && e.code == 401)
    }
}
