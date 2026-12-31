package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "After tidying the files": what a server's playlists and favourites lose when its songs get new ids, and the way back. */
class MovedFilesTest {
    /** A personal server: a file that moves is a new song, and the entries with the old id are gone. [keeps]: it still knows the old ids, as Navidrome does. */
    private class Server : MemoryService("mvserver") {
        var keeps = false
        var listsLibrary = true
        var scanning: Boolean? = false
        val old = HashSet<String>()
        var searches = 0
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override val supportsAlbums = true
        override val losesIds: Boolean get() = true
        override val canRemoveTracks: Boolean get() = true
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> = if (listsLibrary) catalogue.filter { it.kind.isEmpty() } else emptyList()
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> = if (keeps) emptySet() else ids.filterTo(HashSet()) { id -> catalogue.none { it.id == id } }
        override suspend fun scanRunning(ctx: Env): Boolean? = scanning
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; return super.search(ctx, track).filter { it.kind == track.kind } }

        /** The files of [ids] move: new ids, and no list has them. */
        fun move(vararg ids: String) {
            for (id in ids) {
                val i = catalogue.indexOfFirst { it.id == id }
                catalogue[i] = catalogue[i].copy(id = "new-$id")
                lists.values.forEach { l -> l.removeAll { it.id == id } }
            }
        }
    }

    private lateinit var env: ContractEnv
    private val s = Server()
    private val day = 24 * 3_600_000L
    private val now = System.currentTimeMillis()
    private val words = listOf("Amber", "Bridge", "Cobalt", "Desert", "Ember", "Falcon", "Glacier", "Harbor", "Indigo", "Jungle")

    @Before fun setUp() {
        env = ContractEnv()
        shrinkRereadMs = 0
        s.catalogue += words.mapIndexed { i, w -> Track("s$i", "$w Song", listOf("Artist $w"), "$w Album", 120_000L + i * 9_000L) }
        s.catalogue += Track("al1", "Amber Album", listOf("Artist Amber"), kind = Track.KIND_ALBUM)
        Providers.testDoubles = listOf(s)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = 3_000L }

    private fun song(i: Int) = s.catalogue.first { it.title == "${words[i]} Song" }
    private fun set(list: String, vararg n: Int) { s.lists[list] = n.map(::song).toMutableList() }
    private fun ids(list: String) = s.lists[list]!!.map { it.id }
    /** As a sync leaves it when it reads the list [daysAgo]. */
    private fun noted(list: String, daysAgo: Double) = PlaylistHistory.record(env, s, list, list, s.lists[list]!!.toList(), now - (daysAgo * day).toLong(), own = true)
    private fun look(asOf: Long = 0) = runBlocking { MovedFiles.look(env, s, asOf) }
    private fun apply(picks: Map<String, Set<String>>? = null) = runBlocking { MovedFiles.apply(env, s, picks) }
    private fun set(vararg id: String) = id.toSet()

    @Test fun whatWentWithTheFilesComesBackInItsPlace() {
        set("mix", 0, 1, 2, 3, 4); set(MusicProvider.LIKED_ID, 1, 5)
        val copy = runBlocking { MovedFiles.copy(env, s) }
        assertEquals(copy.id, MovedFiles.lastCopy(env, s)!!.id)
        s.move("s1", "s3")
        assertEquals(listOf("s0", "s2", "s4"), ids("mix"))
        val l = look()
        assertEquals(listOf(MusicProvider.LIKED_ID, "mix"), l.parts.map { it.id })
        assertEquals(3, l.found)
        assertEquals("nothing is written by a look", 3, ids("mix").size)
        assertEquals("a song of two lists is looked for once", 2, s.searches)
        val r = apply()
        assertEquals(MovedFiles.Outcome(3, 2, emptyList()), r)
        assertEquals(listOf("s0", "new-s1", "s2", "new-s3", "s4"), ids("mix"))
        assertEquals(set("new-s1", "s5"), ids(MusicProvider.LIKED_ID).toSet())
        assertTrue("all done", MovedFiles.last(env, s)!!.parts.isEmpty())
        assertTrue("and a new look finds nothing", look().parts.isEmpty())
    }

    @Test fun aSongSomebodyTookOutStaysOut() {
        set("mix", 0, 1, 2, 3)
        noted("mix", 1.0)
        s.lists["mix"]!!.removeAll { it.id == "s2" }
        s.move("s1")
        val p = look().parts.single()
        assertEquals(listOf("s1"), p.songs.map { it.was.id })
        assertEquals(1, p.takenOut)
        apply()
        assertEquals(listOf("s0", "new-s1", "s3"), ids("mix"))
    }

    @Test fun aServerThatStillKnowsTheOldIdsIsAskedForItsLibrary() {
        s.keeps = true
        set("mix", 0, 1)
        noted("mix", 1.0)
        s.move("s1")
        assertEquals(1, look().found)
    }

    @Test fun aServerThatDoesNotListItsLibraryIsAskedSongBySong() {
        s.listsLibrary = false
        set("mix", 0, 1, 2)
        noted("mix", 1.0)
        s.move("s1")
        s.lists["mix"]!!.removeAll { it.id == "s2" }
        val p = look().parts.single()
        assertEquals(listOf("s1") to 1, p.songs.map { it.was.id } to p.takenOut)
    }

    /** Two files are the song: how many is said, and none is chosen for the person; the one of the old album, as long as it was, is the song. */
    @Test fun withMoreThanOnePossibleFileNoneIsChosen() {
        set("mix", 0, 1)
        noted("mix", 1.0)
        s.move("s0", "s1")
        val amber = s.catalogue.first { it.id == "new-s0" }; val other = s.catalogue.first { it.id == "new-s1" }
        // The same file twice, in two folders.
        s.catalogue += amber.copy(id = "twin-s0")
        // The same song on a collection as well: the album tells which one went.
        s.catalogue += other.copy(id = "best-s1", album = "Best of")
        val p = look().parts.single()
        val two = p.found.first { it.was.id == "s0" }
        assertEquals(2, two.possible); assertFalse(two.sure)
        val one = p.found.first { it.was.id == "s1" }
        assertEquals("new-s1", one.now!!.id); assertTrue(one.sure); assertEquals(1, one.possible)
        assertEquals("only the sure one", 1, apply().added)
        assertEquals("the closest, when it is chosen", 1, apply(mapOf("mix" to setOf("s0"))).added)
    }

    @Test fun theUnsureOnesWaitForAChoiceAndTheOthersAreNamed() {
        set("mix", 0, 1, 2)
        noted("mix", 1.0)
        s.move("s1", "s2")
        s.catalogue.removeAll { it.id == "new-s2" }
        // Another length: perhaps another version.
        s.catalogue.replaceAll { if (it.id == "new-s1") it.copy(durationMs = it.durationMs + 25_000, album = "Best of") else it }
        val p = look().parts.single()
        assertEquals(listOf("new-s1"), p.found.map { it.now!!.id })
        assertFalse(p.found.single().sure)
        assertEquals(listOf("s2"), p.missing.map { it.was.id })
        assertEquals(0, apply().added)
        assertEquals(1, apply(mapOf("mix" to set("s1", "s2"))).added)
        assertEquals("still to be found", listOf("s2"), MovedFiles.last(env, s)!!.parts.single().songs.map { it.was.id })
    }

    /** A sync that read the list while the server was half way through its files. */
    @Test fun aListNotedInTheMiddleOfTheTidyingGoesBackToBeforeIt() {
        set("mix", 0, 1, 2, 3, 4)
        noted("mix", 40.0)
        s.lists["mix"]!!.removeAll { it.id == "s4" }
        noted("mix", 30.0)
        s.move("s1"); noted("mix", 0.2)
        s.move("s2"); noted("mix", 0.1)
        s.move("s3", "s4")
        val p = look().parts.single()
        assertEquals("not the one taken out a month ago", listOf("s1", "s2", "s3"), p.songs.map { it.was.id })
        // As it was on a day the person names.
        assertEquals(listOf("s1", "s2", "s3", "s4"), look(asOf = now - 35 * day).parts.single().songs.map { it.was.id })
    }

    @Test fun anOrderChangedSinceIsThePersonsOwn() {
        set("mix", 0, 1, 2, 3)
        noted("mix", 1.0)
        s.move("s1")
        s.lists["mix"] = listOf(3, 2, 0).map(::song).toMutableList()
        look(); apply()
        assertEquals(listOf("s3", "s2", "s0", "new-s1"), ids("mix"))
    }

    @Test fun aPlaylistThatWentAwayIsMadeAgainOnlyWhenAsked() {
        set("mix", 0, 1, 2)
        noted("mix", 1.0)
        s.move("s0", "s1")
        s.lists.remove("mix")
        val p = look().parts.single()
        assertTrue(p.gone)
        assertTrue(p.chosen.isEmpty())
        assertEquals(0, apply().added)
        assertEquals(3, apply(mapOf("mix" to set("s0", "s1"))).added)
        assertEquals(listOf("new-s0", "new-s1", "s2"), ids("mix"))
    }

    @Test fun aPlaylistSomebodyDeletedIsNotOffered() {
        set("mix", 0, 1, 2); set("other", 3)
        noted("mix", 1.0)
        s.lists.remove("mix")
        s.move("s0")
        assertTrue(look().parts.isEmpty())
    }

    @Test fun savedAlbumsToo() {
        s.lists[MusicProvider.ALBUMS_ID] = s.catalogue.filter { it.kind == Track.KIND_ALBUM }.toMutableList()
        noted(MusicProvider.ALBUMS_ID, 1.0)
        s.move("al1")
        assertEquals(1, look().found)
        apply()
        assertEquals(listOf("new-al1"), ids(MusicProvider.ALBUMS_ID))
    }

    @Test fun whatAMirrorWouldUndoIsSaidAndAnotherAccountsFavouritesAreNotTouched() {
        set("mix", 0, 1); set(MusicProvider.LIKED_ID, 2)
        noted("mix", 1.0); noted(MusicProvider.LIKED_ID, 1.0)
        env.store.upsertJob(SyncJob(id = "j", name = "Morning mirror", source = PlaylistRef("x", "p", "p"), target = PlaylistRef(s.id, "mix", "mix"), mirrorRemovals = true))
        s.move("s1", "s2")
        val before = look()
        assertEquals(listOf("Morning mirror"), before.parts.first { it.id == "mix" }.undoneBy)
        assertEquals(2, before.parts.size)
    }

    @Test fun notWhileTheServerReadsItsFilesAndNotOnAnotherKindOfService() {
        s.scanning = true
        assertEquals("moved_scanning(mvserver)", runCatching { look() }.exceptionOrNull()!!.message)
        assertNull(MovedFiles.last(env, s))
        val other = MemoryService("mvstream")
        assertFalse(MovedFiles.offered(other))
        assertTrue(runCatching { runBlocking { MovedFiles.look(env, other) } }.exceptionOrNull() is ProviderException)
    }

    @Test fun aListThatIsNotReadWholeIsNamedAndLeftAlone() {
        set("mix", 0, 1, 2, 3, 4, 5, 6, 7, 8, 9)
        noted("mix", 1.0)
        s.move("s1")
        val nine = s.lists["mix"]!!.toList()
        s.shortReads += listOf(2, 3, 2)
        val l = look()
        assertTrue(l.parts.isEmpty())
        assertEquals(listOf("mix"), l.notRead.map { it.name })
        assertEquals(nine, s.lists["mix"]!!.toList())
    }
}
