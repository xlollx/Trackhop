package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractTest
import com.xlollx.songport.contract.q
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The loved tracks of Last.fm and Libre.fm kept equal to playlists elsewhere, through the real
 * connectors and the services' answers: a love and an unlove travel both ways, and an answer that
 * failed or came back cut is never read as loves taken back.
 */
class NwayLovedTest : ContractTest() {
    private val a = MemoryService("nla")
    private val b = MemoryService("nlb")
    private lateinit var fm: MusicProvider

    /** What is loved there, the latest first, by song number; [mbid]: those the service knows by a MusicBrainz id. */
    private val loved = ArrayList<Int>()
    private val mbid = HashSet<Int>()
    private val written = ArrayList<String>()
    /** How the service answers the loved tracks: a page's body, or null for a whole one. */
    private var answer: (page: Int) -> MockResponse? = { null }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        BuildDefaults.values = mapOf("LASTFM_API_KEY" to "K", "LASTFM_SHARED_SECRET" to "S")
        for ((s, p) in listOf(a to "a", b to "b")) s.catalogue += (1..60).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val f = if (request.method == "POST") request.form() else request.requestUrl!!.let { u -> u.queryParameterNames.associateWith { u.queryParameter(it)!! } }
                return when (f["method"]) {
                    "user.getlovedtracks" -> f["page"]!!.toInt().let { answer(it) ?: page(it) }
                    "track.search" -> ok("""{"results":{"trackmatches":{"track":[{"name":${q(f["track"]!!)},"artist":"Band","mbid":"","url":"${url(number(f["track"]!!))}"}]}}}""")
                    "track.love" -> { written += "+" + number(f["track"]!!); loved.add(0, number(f["track"]!!)); ok("{}") }
                    "track.unlove" -> { written += "-" + number(f["track"]!!); loved.remove(number(f["track"]!!)); ok("{}") }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false; LastFmProvider.refusedBuildKey = null }

    private fun ok(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    private fun number(title: String) = title.removePrefix("Song ").toInt()
    private fun url(n: Int) = "https://www.last.fm/music/Band/_/Song+$n"
    private fun entry(n: Int) = """{"artist":{"name":"Band"},"name":"Song $n","url":"${url(n)}","mbid":"${if (n in mbid) "mb-$n" else ""}"}"""
    /** Ten songs a page. [of] what the page is cut out of, [total] what the service says it counts. */
    private fun page(n: Int, of: List<Int> = loved, total: Int? = of.size, drop: Int = 0): MockResponse {
        val pages = maxOf(1, (of.size + 9) / 10)
        val rows = of.drop((n - 1) * 10).take(10).dropLast(drop)
        return ok("""{"lovedtracks":{"track":[${rows.joinToString(",") { entry(it) }}],"@attr":{"user":"rj","totalPages":"$pages","page":"$n"${total?.let { ""","total":"$it"""" }.orEmpty()}}}}""")
    }

    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { number(it.title) }.sorted()
    private fun group() = env.store.data.groups.single()
    private fun run(): List<SyncReport> = runBlocking { Nway.run(env, SyncEngine(env), group()) }
    private fun sync() = run().forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    /** The loved tracks and two playlists kept equal, forty-five songs on all three. */
    private fun together(service: MusicProvider) {
        fm = service
        env.tokens.set(fm.id, Tokens("rj", userName = "rj", extra = mapOf("sk" to "SK")))
        loved.clear(); loved += (1..45); written.clear(); mbid.clear()
        for (s in listOf(a, b)) s.lists["mix"] = s.catalogue.take(45).toMutableList()
        Providers.testDoubles = listOf(a, b, fm)
        env.store.update { d -> d.copy(jobs = emptyList(), groups = emptyList(), pairStates = emptyMap()) }
        fun equal(p: String, id: String) = NwayEdit.Item(p, id, id, mode = NwayEdit.Mode.TWO_WAY)
        val draft = NwayEdit.Draft("Loved", equal(a.id, "mix"), listOf(equal(b.id, "mix"), equal(fm.id, MusicProvider.LIKED_ID)))
        runBlocking { NwayEdit.create(env, NwayEdit.checked(env, draft)) }
        repeat(2) { sync() }
        assertEquals((1..45).toList(), loved.sorted()); assertEquals((1..45).toList(), songs(a)); assertEquals((1..45).toList(), songs(b))
        assertEquals(emptyList<String>(), written)
    }

    private fun each(block: () -> Unit) { for (s in listOf(LastFmProvider(), LibreFmProvider())) { answer = { null }; together(s); block() } }

    @Test fun lovesAndUnlovesTravelBothWays() = each {
        loved.remove(7); loved.add(0, 50)
        sync()
        val now = (1..45) - 7 + 50
        assertEquals(now, songs(a)); assertEquals(now, songs(b))
        a.lists["mix"]!!.removeAll { it.id == "a9" }; b.lists["mix"]!! += b.catalogue[50]
        sync()
        assertEquals(listOf("+51", "-9"), written.sorted())
        assertEquals((now - 9 + 51).sorted(), loved.sorted()); assertEquals((now - 9 + 51).sorted(), songs(a)); assertEquals(songs(a), songs(b))
        repeat(2) { sync() }
        assertEquals(2, written.size)
    }

    /** Every way an answer can fail, on the first page or a later one: the run says so, and nothing moves. */
    @Test fun aListingThatFailsTakesNothingBack() = each {
        val failures = listOf(
            ok("""{"error":17,"message":"Login: User required to be logged in"}""", 403),
            ok("""{"error":8,"message":"Operation failed"}"""), ok("{}"), ok("""{"lovedtracks":""}"""), ok("oops", 502), ok("<html></html>"),
        )
        for (at in listOf(1, 3)) for (f in failures) {
            answer = { if (it == at) f else null }
            val reports = run()
            assertTrue("page $at ${f.getBody()?.clone()?.readUtf8()}: said", reports.any { !it.ok })
            assertEquals((1..45).toList(), songs(a)); assertEquals((1..45).toList(), songs(b)); assertEquals(emptyList<String>(), written)
        }
        answer = { null }
        // It answers again, one love really gone meanwhile: that one, and no other.
        loved.remove(3)
        repeat(2) { sync() }
        assertEquals((1..45) - 3, songs(a)); assertEquals((1..45) - 3, songs(b)); assertEquals(emptyList<String>(), written)
    }

    /** A list with some songs missing and a count that tells: nothing is taken back, new songs still travel. */
    @Test fun aCutListingTakesNothingBack() = each {
        val cuts = listOf<(Int) -> MockResponse?>(
            { if (it == 5) page(it, drop = 2) else null },
            { if (it == 3) page(it, drop = 10) else null },
            { if (it == 1) page(it, drop = 1) else null },
            { page(it, of = loved.take(42), total = 45) },
        )
        for ((i, c) in cuts.withIndex()) {
            answer = c
            a.lists["mix"]!! += a.catalogue[50 + i]
            val reports = run()
            reports.forEach { assertTrue(it.error, it.ok) }
            assertTrue(reports.flatMap { it.notes }.toString(), reports.flatMap { it.notes }.any { "note_two_way_listed_short" in it })
            assertEquals((1..45) + (51..51 + i), songs(a)); assertEquals(songs(a), songs(b))
            assertTrue(written.none { it.startsWith("-") })
        }
        answer = { null }
        loved.remove(3)
        repeat(2) { sync() }
        assertEquals((1..45) - 3 + (51..54), songs(a)); assertEquals(songs(a), songs(b)); assertEquals(songs(a), loved.sorted())
        assertTrue(written.none { it.startsWith("-") })
    }

    /** An empty list that says it is whole, and one that lost a quarter: a person is asked first. */
    @Test fun anEmptiedListTakesNothingBackByItself() = each {
        for (of in listOf(emptyList(), (1..33).toList())) {
            answer = { page(it, of = of) }
            run()
            assertEquals((1..45).toList(), songs(a)); assertEquals((1..45).toList(), songs(b))
        }
        answer = { null }
        repeat(2) { sync() }
        assertEquals((1..45).toList(), songs(a)); assertEquals((1..45).toList(), songs(b))
    }

    /** The service finds a MusicBrainz id for songs it named by their page: the same songs. */
    @Test fun newIdsAreNoLovesTakenBack() = each {
        mbid += 1..5
        repeat(2) { sync() }
        assertEquals((1..45).toList(), songs(a)); assertEquals((1..45).toList(), songs(b)); assertEquals(emptyList<String>(), written)
    }

    /** Signed in without the password it is only read: it gives, and is not one of the equal ones. */
    @Test fun withoutThePasswordItOnlyGives() {
        for (s in listOf(LastFmProvider(), LibreFmProvider())) {
            env.tokens.set(s.id, Tokens("rj", userName = "rj"))
            Providers.testDoubles = listOf(a, b, s)
            fun item(p: String, id: String, m: NwayEdit.Mode) = NwayEdit.Item(p, id, id, mode = m)
            val bad = NwayEdit.Draft("Loved", item(a.id, "mix", NwayEdit.Mode.KEEP), listOf(item(s.id, MusicProvider.LIKED_ID, NwayEdit.Mode.TWO_WAY)))
            assertEquals(com.xlollx.songport.providers.Why.NEEDS_SIGN_IN, NwayEdit.problem(env, bad)?.why)
            assertEquals(null, NwayEdit.problem(env, NwayEdit.Draft("Loved", item(s.id, MusicProvider.LIKED_ID, NwayEdit.Mode.KEEP), listOf(item(a.id, "mix", NwayEdit.Mode.EXACT)))))
        }
    }
}
