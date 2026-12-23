package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.OwnFile
import com.xlollx.songport.sync.OwnFiles
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The user's own files in a playlist of a multi sync: their songs reach the others, the file is never written, taken off or doubled. */
class OwnFilesInMultiTest {
    private class WithFiles(id: String) : MemoryService(id) {
        val files = ArrayList<OwnFile>()
        val written = ArrayList<String>()
        override fun ownFiles(playlistId: String): List<OwnFile> = files
        override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, t) -> Playlist(id, id, t.size + files.size) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); written += tracks.map { it.title }; super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); written += tracks.map { "-" + it.title }; super.removeTracks(ctx, playlistId, tracks) }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = WithFiles("spotify")
    private val b = MemoryService("nwb")
    private lateinit var group: SharedGroup

    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title }.sorted()
    private fun ref(s: MemoryService) = PlaylistRef(s.id, "mix", "mix")
    private fun sync() = runBlocking { Nway.run(env, engine, group) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        engine = SyncEngine(env)
        val titles = (1..8).map { "Song $it" } + "Kitchen demo"
        a.catalogue += titles.map { Track("a-$it", it, listOf("Band"), "Album", 200_000) }
        b.catalogue += titles.map { Track("b-$it", it, listOf("Band"), "Album", 200_000) }
        a.lists["mix"] = a.catalogue.take(5).toMutableList()
        b.lists["mix"] = ArrayList()
        a.files += OwnFile(OwnFiles.track("spotify:local:Band:Album:Kitchen+demo:200", null, emptyList(), null, 0)!!, 2)
        Providers.testDoubles = listOf(a, b)
        group = Nway.create(env, "Road trip", listOf(ref(a) to true, ref(b) to true))
        sync()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false }

    @Test fun itReachesTheOthersAndDoesNotComeBack() {
        repeat(3) { sync() }
        assertEquals(6, b.lists["mix"]!!.size)
        assertTrue("Kitchen demo" in songs(b))
        assertEquals(emptyList<String>(), a.written)
    }

    @Test fun aFileGoneRemovesNothingAnywhere() {
        a.files.clear()
        repeat(3) { sync() }
        assertTrue("Kitchen demo" in songs(b))
        assertEquals(emptyList<String>(), a.written)
        // The other songs still follow.
        a.lists["mix"]!!.removeAll { it.title == "Song 2" }
        sync()
        assertEquals(listOf("Kitchen demo", "Song 1", "Song 3", "Song 4", "Song 5"), songs(b))
    }

    @Test fun removedElsewhereTheFileStaysAndTheSongIsNotAddedAgain() {
        b.lists["mix"]!!.removeAll { it.title == "Kitchen demo" }
        repeat(3) { sync() }
        assertEquals(1, a.files.size)
        assertEquals(emptyList<String>(), a.written)
        assertEquals(listOf("Song 1", "Song 2", "Song 3", "Song 4", "Song 5"), songs(b))
    }
}
