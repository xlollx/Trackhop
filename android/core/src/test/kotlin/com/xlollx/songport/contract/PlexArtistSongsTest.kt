package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/**
 * A song Plex has and its search does not give (#220, 23/12): "Everybody (Backstreet’s Back) (extended
 * version)", asked as Spotify writes it. The Plex here is a small library behind the calls the
 * connector makes: its search finds words as they are written, apostrophe included, gives 20 songs
 * at most, and does not find what [unindexed] names, as the reporter's did whatever was typed.
 */
class PlexArtistSongsTest : ContractTest() {
    private class Song(val key: String, val title: String, val artist: String, val album: String, val sec: Int, val trackArtist: String? = null)

    private val library = ArrayList<Song>()
    private val unindexed = HashSet<String>()
    private var refused: (String) -> Boolean = { false }
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val src = MemoryService("msrc")

    private val extended = Song("bsb1", "Everybody (Backstreet’s Back) (extended version)", "Backstreet Boys", "Everybody (Backstreet’s Back)", 288)
    private val wanted = Track(id = "s1", title = "Everybody (Backstreet's Back) - Extended Version", artists = listOf("Backstreet Boys"), album = "Backstreet Boys", durationMs = 288_000)

    private fun esc(s: String) = s.replace("\"", "\\\"")
    private fun row(s: Song) = """{"ratingKey":"${s.key}","title":"${esc(s.title)}","grandparentTitle":"${esc(s.artist)}","parentTitle":"${esc(s.album)}","duration":${s.sec * 1000}${s.trackArtist?.let { ",\"originalTitle\":\"${esc(it)}\"" } ?: ""}}"""

    @Before fun signIn() {
        env.tokens.set("plex", Tokens("OWNER", userName = "plex.lan:32400", extra = mapOf("url" to "https://plex.lan:32400", "machine" to "MACH")))
        Providers.testDoubles = listOf(src, PlexProvider())
        for (i in 1..60) library += Song("e$i", "Everybody ${listOf("Wants Some!!", "Talks", "Hurts", "Wants You", "Knows")[i % 5]} $i", "Other $i", "Album $i", 200 + i)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val u = request.requestUrl!!
                val path = u.encodedPath
                asked += path + "?" + listOfNotNull(u.queryParameter("query"), u.queryParameter("title")).joinToString("")
                if (refused(path)) return MockResponse().setResponseCode(500)
                fun page(all: List<String>): MockResponse {
                    val from = u.queryParameter("X-Plex-Container-Start")?.toInt() ?: 0
                    val size = u.queryParameter("X-Plex-Container-Size")?.toInt() ?: Int.MAX_VALUE
                    val rows = all.drop(from).take(size)
                    return answer("""{"MediaContainer":{"size":${rows.size},"totalSize":${all.size},"Metadata":[${rows.joinToString(",")}]}}""")
                }
                val title = u.queryParameter("title").orEmpty()
                return when {
                    path == "/library/sections" -> answer("""{"MediaContainer":{"Directory":[{"key":"9","type":"movie"},{"key":"3","type":"artist"}]}}""")
                    path == "/hubs/search" -> {
                        val words = u.queryParameter("query")!!.lowercase().split(' ')
                        val hits = library.filter { s ->
                            val own = s.title.lowercase().split(' ').map { it.trim('(', ')') }
                            s.key !in unindexed && words.all { w -> own.any { it.startsWith(w) } }
                        }.take(u.queryParameter("limit")!!.toInt())
                        answer("""{"MediaContainer":{"Hub":[{"type":"artist","Metadata":[]},{"type":"track","Metadata":[${hits.joinToString(",") { row(it) }}]}]}}""")
                    }
                    path == "/library/sections/3/all" && u.queryParameter("type") == "8" ->
                        page(library.map { it.artist }.distinct().filter { it.contains(title, ignoreCase = true) }.map { """{"ratingKey":"A-${it.hashCode()}","title":"${esc(it)}"}""" })
                    path == "/library/sections/3/all" && u.queryParameter("type") == "10" ->
                        page(library.filter { it.title.contains(title, ignoreCase = true) }.map { row(it) })
                    path.endsWith("/allLeaves") -> {
                        val a = path.removePrefix("/library/metadata/").removeSuffix("/allLeaves")
                        page(library.filter { "A-${it.artist.hashCode()}" == a }.map { row(it) })
                    }
                    path.startsWith("/playlists/") -> page(emptyList())
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    private fun answer(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(vararg tracks: Track): SyncJob {
        src.lists["p"] = tracks.toMutableList()
        return SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("plex", "77", "t")).also { env.store.upsertJob(it) }
    }

    private fun plan(vararg tracks: Track) = runBlocking { SyncEngine(env).plan(job(*tracks), createTarget = false, interactive = true) }
    private fun manual(query: String, source: Track = wanted): TargetSearch = runBlocking { SyncEngine(env).searchOnTarget(job(source), query, source) }
    private fun artistReads() = asked.count { it.contains("/allLeaves") }

    /** The page as it was: 60 songs that start with "Everybody" and the band's own not among the 20 given. */
    @Test fun whatTheReporterTypedFindsTheSong() {
        library += extended
        library += Song("bsb2", "Larger Than Life", "Backstreet Boys", "Millennium", 232)
        for (hidden in listOf(emptySet(), setOf("bsb1"))) {
            unindexed.clear(); unindexed += hidden
            for (typed in listOf("Everybody (Backstreet's Back)", "Everybody", "Backstreet's", "Backstreet's Back", extended.title, "Backstreet Boys - ${wanted.title}", "Backstreet Boys")) {
                val found = manual(typed)
                assertEquals("$typed, hidden $hidden", "bsb1", found.hits.firstOrNull()?.track?.id)
                assertTrue(typed, found.hits.first().score >= 0.86)
            }
        }
    }

    /** Nothing sure: the wanted artist's songs first, then the others', and more than five. */
    @Test fun theWantedArtistsSongsComeFirstAndMoreThanFive() {
        for (i in 1..8) library += Song("b$i", "Another Song $i", "Backstreet Boys", if (i == 1) "Backstreet Boys" else "Millennium", 100 + i)
        val found = manual("Everybody")
        assertEquals(List(8) { "Backstreet Boys" }, found.hits.take(8).map { it.track.artistLine })
        assertTrue(found.hits.size > 20)
        // Read from the artist's own albums: the album is there, though no song is called so.
        assertEquals(true, found.albumFound)
    }

    @Test fun aRunFindsTheSongTheSearchDoesNotGive() {
        library += extended
        unindexed += "bsb1"
        val plan = plan(wanted)
        assertEquals(listOf("bsb1"), plan.toAdd.map { it.id })
        assertTrue(plan.unmatched.isEmpty())
    }

    /** On a compilation the album's artist is another: the track's own is the one that counts. */
    @Test fun aSongOnACompilationIsFound() {
        library += Song("va1", extended.title, "Various Artists", "90s Party", 288, trackArtist = "Backstreet Boys")
        unindexed += "va1"
        assertEquals(listOf("va1"), plan(wanted).toAdd.map { it.id })
        assertEquals("va1", manual("Everybody (Backstreet's Back)").hits.first().track.id)
        assertEquals("nobody asks for all of Various Artists", 0, artistReads())
    }

    /** The artist's name has the other apostrophe too, and the title is spelled a little otherwise. */
    @Test fun anArtistWrittenWithTheOtherApostropheIsFound() {
        library += Song("dc", "Survivour", "Destiny’s Child", "Survivor", 254)
        val s = Track(id = "s2", title = "Survivor", artists = listOf("Destiny's Child"), album = "Survivor", durationMs = 254_000)
        assertEquals(listOf("dc"), plan(s).toAdd.map { it.id })
    }

    /** The two songs of the issue's first report: found by the title's terms, nothing more is asked. */
    @Test fun theFirstReportsSongsStillNeedNoMoreThanTheirTitles() {
        library += Song("mv", "Girl You Know It’s True", "Milli Vanilli", "Girl You Know It's True", 253)
        library += Song("ae", "I Don’t Want to Miss a Thing", "Aerosmith", "Armageddon", 298)
        val plan = plan(
            Track(id = "a", title = "Girl You Know It's True", artists = listOf("Milli Vanilli"), durationMs = 253_000),
            Track(id = "b", title = "I Don't Want To Miss A Thing", artists = listOf("Aerosmith"), durationMs = 298_000),
        )
        assertEquals(listOf("mv", "ae"), plan.toAdd.map { it.id })
        assertTrue(asked.toString(), asked.none { it.startsWith("/library/sections/3") || it.contains("/allLeaves") })
        assertEquals("mv", manual("Girl You Know", Track(id = "a", title = "Girl You Know It's True", artists = listOf("Milli Vanilli"), durationMs = 253_000)).hits.first().track.id)
    }

    @Test fun aGoodFirstSearchAsksNothingMore() {
        library += Song("h", "Larger Than Life", "Backstreet Boys", "Millennium", 232)
        assertEquals(listOf("h"), plan(Track(id = "l", title = "Larger Than Life", artists = listOf("Backstreet Boys"), album = "Millennium", durationMs = 232_000)).toAdd.map { it.id })
        assertEquals(listOf("/hubs/search?larger than life"), asked.filterNot { it.startsWith("/playlists") || it == "/library/sections?" })
    }

    /** A hundred songs by one artist the library lacks: the artist is read once in the run. */
    @Test fun aHundredMissesByOneArtistReadItOnce() {
        for (i in 1..700) library += Song("b$i", "Tune $i of ours", "Backstreet Boys", "Millennium", 100 + i)
        val plan = plan(*(1..100).map { wanted.copy(id = "m$it", title = "Missing ${'A' + it % 26}${'A' + it / 26} piece") }.toTypedArray())
        assertEquals(100, plan.unmatched.size)
        assertEquals("700 songs in two pages, once", 2, artistReads())
        assertEquals(1, asked.count { it == "/library/sections/3/all?Backstreet" })
        // The libraries are listed once for all of it (and once for the last scan).
        assertTrue(asked.filter { it == "/library/sections?" }.toString(), asked.count { it == "/library/sections?" } <= 2)
    }

    /** Today's rules on versions: the length tells the extended version from the album's, and neither stands for the other. */
    @Test fun theAlbumVersionAndTheExtendedOneStayApart() {
        val album = wanted.copy(id = "s3", title = "Everybody (Backstreet's Back)", durationMs = 225_000)
        val short = Song("bsb0", "Everybody (Backstreet’s Back)", "Backstreet Boys", "Backstreet’s Back", 225)
        library += extended
        assertEquals(listOf("s3"), plan(album).unmatched.map { it.id })
        library -= extended; library += short
        assertEquals(listOf("s1"), plan(wanted).unmatched.map { it.id })
        library += extended
        env.store.update { it.copy(missCache = emptyMap()) }
        assertEquals(listOf("bsb1", "bsb0"), plan(wanted, album).toAdd.map { it.id })
        // By hand, the one of the right length is the one shown.
        assertEquals("bsb1", manual("Everybody").hits.first().track.id)
    }

    /** Reading all of an artist brings songs no title search would: a piece of the title, or a title half alike, is another song. */
    @Test fun anotherSongOfTheArtistIsNeverTaken() {
        library += Song("x1", "Love", "Beyoncé", "Lemonade", 236)
        library += Song("x2", "Deeply in Love", "Beyoncé", "Lemonade", 236)
        val crazy = Track(id = "c", title = "Crazy in Love", artists = listOf("Beyoncé"), durationMs = 236_000)
        assertEquals(listOf("c"), plan(crazy).unmatched.map { it.id })
        assertEquals(1, artistReads())
    }

    @Test fun aServerThatRefusesTheArtistLeavesAMissNotAnError() {
        refused = { it.startsWith("/library/sections/3") || it.endsWith("/allLeaves") }
        library += extended
        unindexed += "bsb1"
        assertEquals(listOf("s1"), plan(wanted).unmatched.map { it.id })
        assertNotEquals(0, manual("Everybody").hits.size)
    }

    /** A song missed by an older version is searched once more. */
    @Test fun aMissOfTheOldRuleIsSearchedAgain() {
        library += extended
        unindexed += "bsb1"
        env.store.putMisses(listOf(com.xlollx.songport.data.FileStore.cacheKey("msrc", "s1", "plex")))
        assertEquals(1, plan(wanted).unmatched.size)
        env.store.update { it.copy(serverMissRevision = 5) }
        assertEquals(listOf("bsb1"), plan(wanted).toAdd.map { it.id })
    }
}
