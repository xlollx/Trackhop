package com.xlollx.songport.sync

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SongCredits.By
import com.xlollx.songport.sync.SongCredits.Role
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

/** Who wrote and produced a song ([SongCredits]), against a MusicBrainz of invented songs and people. */
class SongCreditsTest {
    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private val ada = id(901); private val ben = id(902); private val cleo = id(903)

    private val answers = HashMap<String, String>()
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val agents = Collections.synchronizedSet(HashSet<String>())
    @Volatile private var busy = false
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val path = ex.requestURI.path.removePrefix("/ws/2/")
            asked += path + "?" + URLDecoder.decode(ex.requestURI.rawQuery.orEmpty(), "UTF-8")
            agents += ex.requestHeaders.getFirst("User-Agent").orEmpty()
            val body = answers[path]
            val bytes = (body ?: """{"error":"Not Found"}""").toByteArray()
            ex.sendResponseHeaders(if (busy) 503 else if (body != null) 200 else 404, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val env = ContractEnv()
    private var reads = 0
    private val one = object : MemoryService("one") {
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; return super.tracks(ctx, playlistId) }
    }

    @Before fun setUp() {
        MusicBrainz.base = "http://127.0.0.1:${server.address.port}/ws/2"; MusicBrainz.pace = Pacer(0); MusicBrainz.reset()
        Providers.testDoubles = listOf(one)
    }

    @After fun tearDown() {
        server.stop(0)
        MusicBrainz.base = "https://musicbrainz.org/ws/2"; MusicBrainz.pace = Pacer(1100); MusicBrainz.reset()
        SongCredits.now = { System.currentTimeMillis() }
        Providers.testDoubles = emptyList()
    }

    private fun names(who: String) = mapOf(ada to "Ada Quill", ben to "Ben Marlow", cleo to "Cleo Finch").getValue(who)
    private fun by(type: String, who: String, vararg how: String) =
        """{"type":"$type","target-type":"artist","attributes":[${how.joinToString(",") { "\"$it\"" }}],"artist":{"id":"$who","name":"${names(who)}"}}"""
    private fun rec(n: Int, title: String, artist: String, on: List<String> = emptyList(), work: List<String> = emptyList(), ms: Long = 200_000, note: String = "", score: Int = 100, album: String = "") =
        """{"id":"${id(n)}","score":$score,"title":"$title","length":$ms,"disambiguation":"$note","artist-credit":[{"name":"$artist","joinphrase":"","artist":{"id":"${id(800)}","name":"$artist"}}],""" +
            """"releases":[${if (album.isEmpty()) "" else """{"title":"$album"}"""}],"relations":[${(on + if (work.isEmpty()) emptyList() else listOf("""{"type":"performance","target-type":"work","attributes":[],"work":{"id":"${id(500 + n)}","title":"$title","relations":[${work.joinToString(",")}]}}""")).joinToString(",")}]}"""
    private fun list(vararg r: String) = """{"recordings":[${r.joinToString(",")}]}"""
    private fun t(title: String, artist: String, isrc: String? = null, ms: Long = 200_000, id: String = title) = Track(id, title, listOf(artist), durationMs = ms, isrc = isrc)
    private fun of(t: Track, provider: String? = null, again: Boolean = false) = runBlocking { SongCredits.of(env, t, provider, again) }
    private fun said(a: SongCredits.Answer) = a.credits.map { "${it.role} ${it.name}${if (it.extra.isEmpty()) "" else " (${it.extra})"}" }

    @Test fun oneRequestBringsTheRecordingsPeopleAndTheWorks() {
        answers["isrc/XXABC2600001"] = list(rec(1, "Paper Boats", "The Tall Grass", listOf(by("producer", ben), by("mix", cleo), by("vocal", ada), by("producer", cleo, "executive")), listOf(by("writer", ada), by("lyricist", ben))))
        val a = of(t("Paper Boats", "The Tall Grass", "XXABC2600001"))
        assertEquals(listOf("WRITER Ada Quill", "LYRICIST Ben Marlow", "PRODUCER Ben Marlow", "PRODUCER Cleo Finch (executive)", "MIXER Cleo Finch"), said(a))
        assertEquals(By.CODE, a.by); assertTrue(a.sure)
        assertEquals(1, asked.size)
        assertTrue(asked[0], "inc=artist-credits+artist-rels+work-rels+work-level-rels" in asked[0].replace(' ', '+'))
        assertTrue(agents.single(), agents.single().startsWith("Trackhop"))
    }

    @Test fun theIdOfTheFileGoesBeforeItsCode() {
        answers["recording/${id(1)}"] = rec(1, "Paper Boats", "The Tall Grass", listOf(by("producer", ben)))
        val a = of(t("Paper Boats", "The Tall Grass", "XXABC2600001").copy(mbids = listOf(id(1))))
        assertEquals(By.ID, a.by); assertTrue(a.sure); assertEquals(1, asked.size)
        // ListenBrainz's own ids are MusicBrainz's; an id that looks like one on another service is not.
        assertEquals(listOf(id(1)), SongCredits.mbids(t("x", "y", id = id(1)), "listenbrainz"))
        assertEquals(emptyList<String>(), SongCredits.mbids(t("x", "y", id = id(1)), "tidal"))
    }

    @Test fun anAnswerIsKeptAndSoIsNothing() {
        answers["isrc/XXABC2600001"] = list(rec(1, "Paper Boats", "The Tall Grass", listOf(by("producer", ben))))
        val s = t("Paper Boats", "The Tall Grass", "XXABC2600001")
        repeat(3) { of(s) }
        assertEquals(1, asked.size)
        of(s, again = true); assertEquals("asked again when the person says so", 2, asked.size)
        val none = t("Nobody Knows It", "Nobody")
        assertNull(of(none).song); val n = asked.size
        assertNull(of(none).song); assertEquals(n, asked.size)
        // MusicBrainz grows: nothing is asked again after a month, names after half a year.
        SongCredits.now = { System.currentTimeMillis() + 40L * 24 * 3_600_000 }
        of(none); assertTrue(asked.size > n); val m = asked.size
        of(s); assertEquals(m, asked.size)
    }

    @Test fun noAnswerIsNotNobody() {
        busy = true
        val s = t("Paper Boats", "The Tall Grass", "XXABC2600001")
        val e = runCatching { of(s) }.exceptionOrNull()
        assertTrue("$e", e is ProviderException && e.message == "credits_unanswered")
        assertNull(SongCredits.known(env, s))
        busy = false
        answers["isrc/XXABC2600001"] = list(rec(1, "Paper Boats", "The Tall Grass", listOf(by("producer", ben))))
        assertEquals(listOf("PRODUCER Ben Marlow"), said(of(s)))
    }

    @Test fun byItsNameItIsNeverSureAndTheOthersAreOffered() {
        answers["recording"] = list(
            rec(3, "Paper Boats", "Somebody Else"), rec(2, "Paper Boats", "The Tall Grass", note = "live, 2019-05-01"),
            rec(4, "Paper Boats", "The Tall Grass", ms = 260_000), rec(1, "Paper Boats", "The Tall Grass", ms = 201_000, album = "Rivers"),
        )
        answers["recording/${id(1)}"] = rec(1, "Paper Boats", "The Tall Grass", work = listOf(by("composer", ada)))
        val a = of(t("Paper Boats", "The Tall Grass"))
        assertEquals("the one of its length, not the live one", id(1), a.song!!.id)
        assertEquals("Rivers", a.song!!.album)
        assertEquals(By.NAME, a.by); assertFalse(a.sure)
        assertEquals(setOf(id(2), id(3), id(4)), a.others.map { it.id }.toSet())
        assertEquals("a search and the recording", 2, asked.size)
        // The person says it is the live one: kept for this song, and still offered the others.
        answers["recording/${id(2)}"] = rec(2, "Paper Boats", "The Tall Grass", listOf(by("producer", ben)), note = "live, 2019-05-01")
        val p = runBlocking { SongCredits.pick(env, t("Paper Boats", "The Tall Grass"), id(2)) }
        assertEquals(By.PICKED, p.by); assertTrue(p.sure); assertTrue(id(1) in p.others.map { it.id })
        assertEquals(id(2), of(t("Paper Boats", "The Tall Grass")).song!!.id)
        assertEquals("asked again, it is still that one", id(2), of(t("Paper Boats", "The Tall Grass"), again = true).song!!.id)
    }

    @Test fun anotherArtistOrVersionIsNotTheSong() {
        answers["recording"] = list(rec(3, "Paper Boats", "Somebody Else"), rec(2, "Paper Boats (live)", "The Tall Grass"))
        val a = of(t("Paper Boats", "The Tall Grass"))
        assertNull(a.song); assertTrue(a.credits.isEmpty()); assertEquals(2, a.others.size)
        assertEquals("nothing more was asked", 1, asked.size)
    }

    @Test fun aCodeOnAnotherSongIsNotSure() {
        answers["isrc/XXABC2600001"] = list(rec(7, "Something Different", "The Tall Grass", listOf(by("producer", ben))))
        val a = of(t("Paper Boats", "The Tall Grass", "XXABC2600001"))
        assertFalse(a.sure); assertEquals("Something Different", a.song!!.title)
        // A code that came from another catalogue by the song's name proves no more than the name.
        answers["recording"] = list()
        assertNull(of(t("Paper Boats", "The Tall Grass", "XXABC2600001").copy(isrcDerived = true)).song)
        assertTrue(asked.last(), asked.last().startsWith("recording?query=recording:\"paper boats\" AND artist:\"The Tall Grass\""))
    }

    private fun note(name: String, vararg t: Track) = SongFinder.note(env, one.id, name, name, t.toList(), own = true)

    @Test fun fromANameTheSongsOfMyListsWithThem() {
        note("mine", t("Paper Boats", "The Tall Grass", "XXABC2600001"), t("Hello", "Mira Holt", "XXABC2600002"), t("Hello", "Another Hello", "XXABC2600003"), t("Unrelated", "Nobody"))
        note("other", t("Paper Boats (Remastered)", "The Tall Grass", "XXABC2600004", id = "r"), t("Coded", "Coder", "XXABC2600005"))
        answers["artist/$ben"] = """{"id":"$ben","name":"Ben Marlow","disambiguation":"UK producer","relations":[
            {"type":"writer","target-type":"work","work":{"id":"${id(50)}","title":"Hello"}},{"type":"producer","target-type":"recording","recording":{"id":"${id(1)}","title":"Paper Boats"}},
            {"type":"mix","target-type":"recording","recording":{"id":"${id(1)}","title":"Paper Boats"}},{"type":"vocal","target-type":"recording","recording":{"id":"${id(9)}","title":"Unrelated"}},
            {"type":"producer","target-type":"recording","recording":{"id":"${id(5)}","title":"Coded"}}]}"""
        answers["isrc/XXABC2600001"] = list(rec(1, "Paper Boats", "The Tall Grass", listOf(by("producer", ben))))
        answers["isrc/XXABC2600002"] = list(rec(2, "Hello", "Mira Holt", work = listOf(by("writer", ben))))
        answers["isrc/XXABC2600003"] = list(rec(3, "Hello", "Another Hello", work = listOf(by("writer", ada))))
        // A sync asked MusicBrainz for this code before: that is known, nothing is asked for it.
        env.keyValues("musicbrainz_isrc")["XXABC2600005"] = "${id(5)}|${System.currentTimeMillis()}"
        val p = runBlocking { SongCredits.person(env, ben) }!!
        assertEquals(listOf("Hello"), p.works.map { it.title }); assertEquals(setOf(Role.PRODUCER, Role.MIXER), p.recordings.first { it.title == "Paper Boats" }.roles)
        assertEquals("one request", 1, asked.size)
        runBlocking { SongCredits.person(env, ben) }; assertEquals("and kept", 1, asked.size)

        val before = SongCredits.mine(env, p)
        assertEquals(listOf("Coded"), before.songs.map { it.track.title }); assertEquals(2, before.lists)
        assertEquals("titles are shared by many songs: none of these is said to be theirs yet", listOf("Paper Boats", "Hello", "Hello"), before.toCheck.map { it.title })
        val steps = ArrayList<Pair<Int, Int>>()
        val c = runBlocking { SongCredits.check(env, before) { a, b -> steps += a to b } }
        assertEquals(3, c.looked); assertNull(c.why); assertEquals(3 to 3, steps.last())
        val after = SongCredits.mine(env, p)
        assertEquals(listOf("Coder", "Mira Holt", "The Tall Grass"), after.songs.map { it.track.artistLine })
        assertEquals("the remastered one is the same song", 2, after.songs.last().lists)
        assertTrue(after.songs.all { it.sure }); assertTrue(after.toCheck.isEmpty())
        assertEquals("no playlist was read for this", 0, reads)
    }

    @Test fun aCheckStopsWhereMusicBrainzStopsAnswering() {
        note("mine", t("Hello", "Mira Holt", "XXABC2600002"), t("Hello", "Another Hello", "XXABC2600003"))
        val p = SongCredits.Person(ben, "Ben Marlow", works = listOf(SongCredits.Done(id(50), "Hello", setOf(Role.WRITER))))
        busy = true
        val c = runBlocking { SongCredits.check(env, SongCredits.mine(env, p)) }
        assertEquals(0, c.looked); assertEquals("credits_unanswered", c.why)
        assertEquals("one question, not one a song", 1, asked.size)
        assertEquals("they still wait", 2, SongCredits.mine(env, p).toCheck.size)
    }

    @Test fun anyWordsAreLookedForAndTheSameSongIsOneLine() {
        answers["recording"] = list(rec(1, "Paper Boats", "The Tall Grass"), rec(2, "Paper Boats", "The Tall Grass"), rec(3, "Paper Boats", "The Tall Grass", note = "demo"))
        val found = runBlocking { SongCredits.search(env, "tall grass: boats (AND)") }
        assertEquals(listOf(id(1), id(3)), found.map { it.id })
        assertTrue(asked[0], asked[0].startsWith("recording?query=(recording:tall OR artist:tall OR release:tall) AND (recording:grass"))
        runBlocking { SongCredits.search(env, "Tall grass boats and") }; assertEquals("kept", 1, asked.size)
        assertEquals(emptyList<SongCredits.Recording>(), runBlocking { SongCredits.search(env, " ?! ") })
        assertEquals("The Tall Grass · demo · 3:20", CreditWords.line(found[1]))
    }

    @Test fun aNameThatIsNotThereIsSaidSo() {
        assertNull(runBlocking { SongCredits.person(env, id(999)) })
        assertNull(runBlocking { SongCredits.person(env, "not an id") })
        assertNull(runBlocking { SongCredits.byId(env, id(998)) }.song)
    }
}
