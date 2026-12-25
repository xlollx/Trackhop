package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Review of 2.6.0 (25 December 2026): 2.5.0's rule for songs that left a playlist because their service
 * no longer has them ([GoneSongs]) together with the user's own files ([OwnFiles]), in the directions
 * that [OwnFilesTest] does not try: the other side is a personal server that loses songs, the other
 * side is the one that is asked, and a song that a file and a track of the catalogue both stand for.
 * Made-up services only.
 */
class ReviewOwnFilesGoneTest {
    /** Spotify-like: playlists that also hold the user's own files, and a lookup of one song that fails on a file's address. */
    private class WithFiles(id: String) : MemoryService(id) {
        val files = HashMap<String, MutableList<OwnFile>>()
        val added = ArrayList<String>()
        val removed = ArrayList<String>()
        var looksUp = false
        val asked = ArrayList<String>()
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return super.offer(ctx, trackId)
            asked += trackId
            if (OwnFiles.isOwn(trackId)) throw ProviderException("Invalid base62 id", code = 400)
            return if (catalogue.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
        override fun ownFiles(playlistId: String): List<OwnFile> = files[playlistId].orEmpty()
        override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, t) -> Playlist(id, id, t.size + files[id].orEmpty().size) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); added += tracks.map { it.id }; super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); removed += tracks.map { it.id }; super.removeTracks(ctx, playlistId, tracks) }
    }

    /** The other side: a personal server (its songs go with its files, asked about several at once), or a streaming service asked one by one. */
    private class Other(id: String, val server: Boolean) : MemoryService(id) {
        override val losesIds get() = server
        var looksUp = false
        val asked = ArrayList<String>()
        val added = ArrayList<String>()
        var scanned = 1_000L
        override suspend fun lastScan(ctx: Env): Long? = if (server) scanned else null
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? {
            if (!server) return null
            asked += ids
            return ids.filterNotTo(HashSet()) { id -> catalogue.any { it.id == id } }
        }
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return null
            asked += trackId
            return if (catalogue.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { added += tracks.map { it.id }; super.addTracks(ctx, playlistId, tracks) }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: WithFiles
    private lateinit var b: Other
    private lateinit var engine: SyncEngine
    private var now = System.currentTimeMillis()

    private fun title(n: String) = mapOf("demo" to "Kitchen demo", "loop" to "Basement loop")[n] ?: "Song $n"
    private fun ta(n: String) = Track(id = "a-$n", title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun tb(n: String, id: String = "b-$n") = Track(id = id, title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun file(n: String, before: Int = 0) = OwnFile(OwnFiles.track("spotify:local:Band:Album:${title(n).replace(" ", "+")}:200", title(n), listOf("Band"), "Album", 200_000)!!, before)
    private val listA get() = a.lists["pa"]!!
    private val listB get() = b.lists["pb"]!!
    private val filesA get() = a.files.getOrPut("pa") { ArrayList() }
    private fun onB(n: String) = listB.count { it.title == title(n) }

    private fun start(server: Boolean) {
        env = ContractEnv()
        a = WithFiles("spotify")
        b = Other(if (server) "jellyfin" else "mb", server)
        Providers.testDoubles = listOf(a, b)
        engine = SyncEngine(env, clock = { now })
        val all = (1..30).map { "$it" } + listOf("demo", "loop")
        a.catalogue += all.map { ta(it) }
        b.catalogue += all.map { tb(it) }
        a.lists["pa"] = (1..12).map { ta("$it") }.toMutableList()
        b.lists["pb"] = ArrayList()
        env.store.upsertJob(SyncJob(ownFiles = true, id = "ab", name = "pair", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef(b.id, "pb", "pb"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = PlaylistRef(b.id, "pb", "pb"), target = PlaylistRef("spotify", "pa", "pa"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
    }

    @Before fun setUp() = start(server = true)
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private suspend fun run(id: String): SyncReport = engine.run(env.store.job(id)!!, false).also { assertNull(it.error, it.error) }
    private fun neverAFile() {
        assertTrue("the files' service was asked about a file: ${a.asked}", a.asked.none(OwnFiles::isOwn))
        assertTrue("the other service was asked about a file: ${b.asked}", b.asked.none(OwnFiles::isOwn))
        assertEquals("nothing is ever written to the playlist with the files for them", emptyList<String>(), a.added.filter { it == "a-demo" || it == "a-loop" })
    }

    /** The server loses the song a file brought (its own file deleted there): nobody removed it; when the server has it again, it is in its playlist once. */
    @Test fun theServerLosesTheSongThatAFileBroughtAndGetsItBackOnce() = runBlocking {
        filesA += file("demo")
        run("ab"); run("ba")
        assertEquals(1, onB("demo"))
        listB.removeAll { it.id == "b-demo" }; b.catalogue.removeAll { it.id == "b-demo" }
        repeat(2) {
            assertEquals(0, run("ab").removed)
            val back = run("ba")
            assertEquals(0, back.removed); assertEquals(0, back.added)
        }
        assertEquals("the file is where it was", 1, filesA.size)
        assertEquals(12, listA.size)
        assertEquals(emptyList<String>(), a.removed)
        assertTrue("the server is asked about its own song: ${b.asked}", "b-demo" in b.asked)
        neverAFile()
        // Its file is on the server again, under a new id, after a scan.
        now += 24 * 3_600_000L
        b.catalogue += tb("demo", "b-demo-2"); b.scanned = now + 1_000
        run("ab")
        assertEquals("back in the server's playlist", 1, onB("demo"))
        repeat(2) { run("ba"); run("ab") }
        assertEquals("and only once", 1, onB("demo"))
        assertEquals(12, listA.size)
        neverAFile()
    }

    /** The person takes the file's song out of the server's playlist; the server still has it. It is not put back, and the file stays. */
    @Test fun takenOutOfTheServersPlaylistTheFilesSongIsNotPutBack() = runBlocking {
        filesA += file("demo")
        run("ab"); run("ba")
        listB.removeAll { it.id == "b-demo" }
        repeat(3) {
            assertEquals(0, run("ab").added)
            assertEquals(0, run("ba").removed)
        }
        assertEquals(0, onB("demo"))
        assertEquals(1, filesA.size)
        assertEquals(emptyList<String>(), a.removed)
        neverAFile()
    }

    /** The server loses a song of the catalogue while files are in the pair: 2.5.0's rule holds as without them. */
    @Test fun theServerLosesAnotherSongWhileFilesAreThere() = runBlocking {
        filesA += file("demo"); filesA += file("loop")
        run("ab"); run("ba")
        listB.removeAll { it.id == "b-3" }; b.catalogue.removeAll { it.id == "b-3" }
        filesA.removeAll { it.track.title == title("loop") }
        val back = run("ba")
        assertEquals("nobody took it out", 0, back.removed)
        assertTrue(back.notes.toString(), back.notes.any { it.startsWith("note_gone_from_service") })
        assertEquals(0, run("ab").removed)
        assertTrue(listA.any { it.id == "a-3" })
        assertEquals("the song of the file that went stays", 1, onB("loop"))
        neverAFile()
    }

    /** The other side is the one that is asked (a streaming service): it withdraws one song, the person takes out another and the file's song. */
    @Test fun theOtherSideIsAskedAboutItsSongsAndTheFileIsNeverTakenOff() = runBlocking {
        start(server = false)
        b.looksUp = true
        filesA += file("demo")
        run("ab"); run("ba")
        listB.removeAll { it.id == "b-4" || it.id == "b-7" || it.id == "b-demo" }
        b.catalogue.removeAll { it.id == "b-4" }
        val back = run("ba")
        assertEquals("only the song the person took out", listOf("a-7"), a.removed)
        assertEquals(1, back.removed)
        assertTrue(listA.any { it.id == "a-4" })
        assertEquals(1, filesA.size)
        repeat(2) { assertEquals(0, run("ab").added); assertEquals(0, run("ba").removed) }
        assertEquals(0, onB("demo"))
        neverAFile()
    }

    /** One song of the other side stands for a file and for a track of the catalogue with the same names. */
    @Test fun aSongOfAFileAndOfACatalogueTrack() = runBlocking {
        for (case in listOf("withdrawn, file gone", "taken out, file there", "taken out, file gone")) {
            start(server = false)
            a.looksUp = true
            filesA += file("5")
            run("ab"); run("ba")
            assertEquals(case, 1, onB("5"))
            listA.removeAll { it.id == "a-5" }
            if (case.startsWith("withdrawn")) a.catalogue.removeAll { it.id == "a-5" }
            if (case.endsWith("gone")) filesA.clear()
            val r = run("ab")
            run("ba")
            // The person took the catalogue's track out and the file is no longer listed: the song goes, as OwnFilesTest.aSongTheCatalogueAlsoHadFollowsTheCatalogueTrack says of a mirror.
            assertEquals(case, if (case == "taken out, file gone") 0 else 1, onB("5"))
            assertEquals(case, if (case == "taken out, file gone") 1 else 0, r.removed)
            neverAFile()
        }
    }

    /** Both files gone, a song withdrawn, a song taken out, and the other side a personal server: each by its own rule, over several runs. */
    @Test fun everythingAtOnceWithAServerOnTheOtherSide() = runBlocking {
        a.looksUp = true
        filesA += file("demo"); filesA += file("loop")
        run("ab"); run("ba")
        listA.removeAll { it.id == "a-3" || it.id == "a-4" }
        a.catalogue.removeAll { it.id == "a-4" }
        filesA.clear()
        assertEquals("only the song the person took out", 1, run("ab").removed)
        repeat(2) { run("ba"); assertEquals(0, run("ab").removed) }
        assertFalse(listB.any { it.id == "b-3" })
        for (stays in listOf("b-4", "b-demo", "b-loop")) assertTrue(stays, listB.any { it.id == stays })
        assertEquals(10, listA.size)
        assertEquals(emptyList<String>(), a.added)
        neverAFile()
    }
}
