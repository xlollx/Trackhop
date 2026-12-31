package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The folders playlists sit in, the copies that keep them, and the folders kept in sync: what a day's look does, and what it never does. */
class FolderSyncsTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Shelf
    private lateinit var two: Shelf
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L
    private val rock = PlaylistFolder("f1", "Rock")
    private val nineties = PlaylistFolder("f2", "90s")

    class Shelf(id: String) : MemoryService(id) {
        val folders = LinkedHashMap<String, List<PlaylistFolder>>()
        var connected = true
        var whole = true
        var broken = false
        var libraryReads = 0
        var folderReads = 0
        val madeIn = HashMap<String, List<String>>()
        override val requiresAuth get() = true
        override val readsFolders get() = true
        override val makesFolders get() = true
        override fun isConnected(ctx: Env) = connected
        override suspend fun playlists(ctx: Env): List<Playlist> { libraryReads++; return super.playlists(ctx) }
        override suspend fun playlistFolders(ctx: Env): MusicProvider.FolderMap { folderReads++; if (broken) throw ProviderException("no"); return MusicProvider.FolderMap(folders.toMap(), whole) }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = super.createPlaylist(ctx, name, description).also { madeIn[name] = MusicProvider.folderToMakeIn() }
    }

    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"))
    private fun put(id: String, vararg path: PlaylistFolder) { one.lists[id] = mutableListOf(t(1)); if (path.isNotEmpty()) one.folders[id] = path.toList() else one.folders.remove(id) }

    @Before fun setUp() {
        env = ContractEnv(); FileStore.install(env.store); shrinkRereadMs = 0
        one = Shelf("one"); two = Shelf("two"); connected(env, one, two)
        two.catalogue += t(1)
        put("a", rock); put("b", rock); put("c", rock, nineties); put("top")
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun keep(placing: FolderPlacing = FolderPlacing.FOLDER, at: Long = now) = FolderSyncs.keep(env, "one", listOf(rock), "two", Schedule.DAILY, placing, listOf("a", "b", "c"), at)!!
    private fun look(at: Long, all: Boolean = false): List<SyncJob> = runBlocking { FolderSyncs.look(env, at, all) }
    private fun state() = FolderSyncs.look(env, FolderSyncs.list(env).single())!!
    private fun news(at: Long, kind: PlaylistNotices.Kind = PlaylistNotices.Kind.FOLDER) = PlaylistNotices.entries(env, at).filter { it.kind == kind }

    // ---------------------------------------------------------------- the folders on a page

    @Test fun theFoldersComeInTheirOrderWithWhatIsInside() = runBlocking {
        val lists = PlaylistFolders.inFolders(env, one, one.playlists(env))
        assertEquals(listOf("Rock" to listOf("a", "b", "c"), "Rock / 90s" to listOf("c")), PlaylistFolders.groups(lists).map { it.name to it.playlists.map { l -> l.id } })
        assertEquals("90s" to "Rock / 90s", PlaylistFolders.groups(lists)[1].let { it.heading(true) to it.heading(false) })
        assertEquals(listOf(null to listOf("top"), "Rock" to listOf("a", "b"), "Rock / 90s" to listOf("c")), PlaylistFolders.shelves(lists).map { (g, l) -> g?.name to l.map { it.id } })
        assertTrue(PlaylistFolders.groups(lists)[0].nested)
        one.broken = true
        assertEquals("the page does not fail for its folders", listOf("a", "b", "c", "top"), PlaylistFolders.inFolders(env, one, one.playlists(env)).map { it.id })
    }

    @Test fun aCopyGoesInTheFolderOrTakesItsPathOrNeither() {
        val c = Playlist("c", "Mix", folders = listOf(rock, nineties))
        assertEquals(PlaylistRef("two", playlistName = "Mix"), PlaylistFolders.target(two, c, FolderPlacing.NONE))
        assertEquals(PlaylistRef("two", playlistName = "Mix", folders = listOf("Rock", "90s")), PlaylistFolders.target(two, c, FolderPlacing.FOLDER))
        assertEquals(PlaylistRef("two", playlistName = "Rock / 90s / Mix"), PlaylistFolders.target(two, c, FolderPlacing.PREFIX))
        assertEquals("a service that makes none", PlaylistRef("plain", playlistName = "Mix"), PlaylistFolders.target(MemoryService("plain"), c, FolderPlacing.FOLDER))
        assertEquals(PlaylistRef("two", playlistName = "Mix"), PlaylistFolders.target(two, c.copy(folders = emptyList()), FolderPlacing.PREFIX))
    }

    /** The folder reaches the service through a real run of the engine, and only for the playlist it makes. */
    @Test fun aRunMakesItsPlaylistInTheFolder() = runBlocking {
        val job = SyncJob("j", "a", PlaylistRef("one", "a", "a"), PlaylistRef("two", playlistName = "a", folders = listOf("Rock")))
        env.store.upsertJob(job)
        val report = MusicProvider.madeWhere(job) { SyncEngine(env).run(job) }
        assertNull(report.error)
        assertEquals(mapOf("a" to listOf("Rock")), two.madeIn)
        val done = env.store.job("j")!!
        assertNotNull(done.target.playlistId)
        MusicProvider.madeWhere(done) { assertEquals(emptyList<String>(), MusicProvider.folderToMakeIn()) }
    }

    // ---------------------------------------------------------------- kept in sync

    @Test fun aPlaylistAddedLaterGetsItsOwnSyncAndIsTold() {
        keep()
        assertFalse(FolderSyncs.due(env, now + 60_000))
        assertTrue(look(now + day).isEmpty())
        assertEquals("nothing new: the library is not read for it", 0, one.libraryReads)
        put("d", rock, nineties); one.names["d"] = "Dance"; put("other")
        // One of that name is on the target already: it is not written.
        two.lists["x"] = mutableListOf(); two.names["x"] = "Dance"
        val made = look(now + 2 * day).single()
        assertEquals(PlaylistRef("one", "d", "Dance") to PlaylistRef("two", null, "Dance", folders = listOf("Rock", "90s")), made.source to made.target)
        assertEquals(Schedule.DAILY, made.schedule)
        assertEquals(listOf(made), env.store.data.jobs)
        assertEquals(listOf("Dance"), news(now + 2 * day).single().came.map { it.title })
        assertEquals("Rock" to "folder_new(1)", PlaylistNotices.notice(env, now + 2 * day)!!.let { it.title to it.text })
        runBlocking { MusicProvider.madeWhere(made) { SyncEngine(env).run(made) } }
        assertEquals("a playlist of its own", 0, two.lists["x"]!!.size)
        assertEquals(1, two.lists.filterKeys { it != "x" }.values.single().size)
        assertTrue("once", look(now + 3 * day).isEmpty())
    }

    @Test fun whatLeavesTheFolderKeepsItsPlaylistAndItsSync() {
        keep(); put("d", rock)
        val job = look(now + day).single()
        put("d"); put("a")
        assertTrue(look(now + 2 * day).isEmpty())
        assertEquals(listOf(job), env.store.data.jobs)
        // Deleted by the person, and the playlist comes back to the folder: the sync does not.
        env.store.update { it.copy(jobs = emptyList()) }
        put("d", rock); put("a", rock)
        assertTrue(look(now + 3 * day).isEmpty())
    }

    @Test fun oneWithASyncAlreadyOrWrittenByOneGetsNoOther() {
        keep()
        env.store.upsertJob(SyncJob("j", "d", PlaylistRef("one", "d"), PlaylistRef("two", "z")))
        env.store.upsertJob(SyncJob("k", "e", PlaylistRef("two", "y"), PlaylistRef("one", "e")))
        put("d", rock); put("e", rock)
        assertTrue(look(now + day).isEmpty())
        assertTrue(news(now + day).isEmpty())
        assertTrue(FolderSyncs.list(env).single().known.containsAll(listOf("d", "e")))
    }

    @Test fun moreThanTenWaitForAYes() {
        val k = keep()
        val many = (1..FolderSyncs.ASK_OVER + 1).map { "n$it" }
        many.forEach { put(it, rock) }
        assertTrue(look(now + day).isEmpty())
        assertTrue(env.store.data.jobs.isEmpty())
        assertEquals(many, state().waiting.map { it.id })
        assertEquals("a look by hand says they wait, not that nothing changed", "folder_wait(11)", FolderSyncs.found(env, 0))
        assertEquals("folder_wait(11)", PlaylistNotices.notice(env, now + day)!!.text)
        look(now + 2 * day)
        assertEquals("asked once", 1, news(now + 2 * day, PlaylistNotices.Kind.FOLDER_ASK).size)
        val made = runBlocking { FolderSyncs.answer(env, k.id, true) }
        assertEquals(many, made.map { it.source.playlistId })
        assertEquals(listOf("Rock"), made[0].target.folders)
        assertTrue(state().waiting.isEmpty()); assertTrue(news(now + 2 * day, PlaylistNotices.Kind.FOLDER_ASK).isEmpty())
        assertTrue(look(now + 3 * day).isEmpty())
    }

    @Test fun noToTheQuestionIsForGood() {
        val k = keep()
        (1..11).forEach { put("n$it", rock) }
        look(now + day)
        assertTrue(runBlocking { FolderSyncs.answer(env, k.id, false) }.isEmpty())
        put("late", rock)
        assertEquals(listOf("late"), look(now + 2 * day).map { it.source.playlistId })
    }

    /** Empty, much shorter, in part or not at all: nothing is concluded, and the page says so. */
    @Test fun aBadReadingChangesNothing() {
        keep()
        val all = one.folders.toMap()
        val bad = listOf<() -> Unit>({ one.folders.clear() }, { one.folders.clear(); one.folders["n"] = listOf(rock) }, { one.whole = false }, { one.broken = true }, { one.connected = false }, { two.connected = false })
        put("n")
        bad.forEachIndexed { i, spoil ->
            one.folders.clear(); one.folders.putAll(all); one.whole = true; one.broken = false; one.connected = true; two.connected = true
            assertTrue(look(now + (2 * i + 1) * day).isEmpty()); assertEquals("good again", 0L, state().failing)
            spoil()
            assertTrue("$i", look(now + (2 * i + 2) * day).isEmpty())
            assertEquals("$i: since when", now + (2 * i + 2) * day, state().failing)
            assertEquals("$i", 3, state().size)
        }
        assertEquals(listOf("a", "b", "c"), FolderSyncs.list(env).single().known)
        assertTrue(env.store.data.jobs.isEmpty())
    }

    @Test fun aFolderReallySmallerIsBelievedTheDayAfter() {
        keep()
        put("a"); put("b"); put("c"); put("d", rock)
        assertTrue(look(now + day).isEmpty())
        assertTrue("again the same day proves nothing", look(now + day + 60_000, all = true).isEmpty())
        assertEquals(listOf("d"), look(now + 2 * day + 60_000).map { it.source.playlistId })
        assertEquals(1 to 0L, state().let { it.size to it.failing })
    }

    @Test fun aNewNameOrPlaceIsFollowed() {
        keep(FolderPlacing.PREFIX)
        val moved = listOf(PlaylistFolder("f0", "Music"), PlaylistFolder("f1", "Rock!"))
        one.folders.replaceAll { _, l -> moved + l.drop(1) }
        look(now + day)
        assertEquals("Music / Rock!", FolderSyncs.list(env).single().name)
        put("d", *moved.toTypedArray())
        assertEquals("Music / Rock! / d", look(now + 2 * day).single().target.playlistName)
    }

    /** One day's look reads each library once, for the playlists kept an eye on and the folders together. */
    @Test fun theDaysLookReadsTheLibraryOnce() = runBlocking {
        WatchedPlaylists.add(env, "one", "a", "a", own = true, now = now); WatchedPlaylists.add(env, "one", "b", "b", own = true, now = now)
        keep(); FolderSyncs.keep(env, "one", listOf(rock, nineties), "two", Schedule.DAILY, FolderPlacing.NONE, listOf("c"), now)
        put("d", rock)
        one.libraryReads = 0
        assertEquals(1, DailyLook.run(env, now + day).size)
        assertEquals(1 to 1, one.libraryReads to one.folderReads)
    }

    @Test fun twentyAtMostOneFolderToOneServiceOnceAndStopLeavesTheSyncs() {
        val k = keep(); put("d", rock); look(now + day)
        val again = FolderSyncs.keep(env, "one", listOf(rock), "two", Schedule.WEEKLY, FolderPlacing.NONE, emptyList(), now)!!
        assertEquals(k.id to Schedule.WEEKLY, again.id to again.schedule)
        assertTrue("d" in again.known)
        (2..FolderSyncs.MAX).forEach { assertNotNull(FolderSyncs.keep(env, "one", listOf(PlaylistFolder("x$it", "X")), "two", Schedule.DAILY, FolderPlacing.NONE, emptyList(), now)) }
        assertNull(FolderSyncs.keep(env, "one", listOf(PlaylistFolder("y", "Y")), "two", Schedule.DAILY, FolderPlacing.NONE, emptyList(), now))
        assertTrue(FolderSyncs.stop(env, k.id)); assertFalse(FolderSyncs.stop(env, k.id))
        assertEquals(1, env.store.data.jobs.size)
    }

    @Test fun noNameGoesToTheLog() {
        keep(); put("d", rock); one.names["d"] = "Songs for Giulia"; env.logs.clear()
        look(now + day); one.broken = true; look(now + 2 * day)
        assertEquals(2, env.logs.size)
        assertTrue(env.logs.toString(), env.logs.none { "Giulia" in it.toString() || "Rock" in it.toString() })
    }

    // ---------------------------------------------------------------- old data, and files

    /** Who has no folders writes what 2.5 wrote; what 2.6 writes, a version that never heard of folders reads. */
    @Test fun withoutFoldersTheDataIsAsBefore() {
        val all = Json { encodeDefaults = true }
        assertFalse("folders" in all.encodeToString(SyncJob.serializer(), SyncJob("j", "n", PlaylistRef("one", "a"), PlaylistRef("two"))))
        assertFalse("folders" in all.encodeToString(Playlist.serializer(), Playlist("a", "A")))
        val job = """{"id":"j","name":"n","source":{"provider":"one","playlistId":"a"},"target":{"provider":"two"}}"""
        assertEquals(emptyList<String>(), Json.decodeFromString(SyncJob.serializer(), job).target.folders)
    }

    @Test fun aBackupBringsTheFoldersAndWhatWasDone() {
        val k = keep(); put("d", rock); look(now + day)
        val file = ConfigBackup.export(env, "test")
        FolderSyncs.stop(env, k.id); env.store.update { it.copy(jobs = emptyList()) }
        FolderSyncs.keep(env, "one", listOf(rock), "two", Schedule.WEEKLY, FolderPlacing.NONE, listOf("z"), now)
        ConfigBackup.import(env, ConfigBackup.read(file))
        val back = FolderSyncs.list(env).single()
        assertEquals("this device's own ways", Schedule.WEEKLY, back.schedule)
        assertEquals(setOf("a", "b", "c", "d", "z"), back.known.toSet())
        assertTrue(look(now + 3 * day).isEmpty())
    }

    @Test fun aFilePlaylistKeepsTheFoldersOfItsLibrary() = runBlocking {
        val xml = """<?xml version="1.0"?><DJ_PLAYLISTS Version="1.0.0"><COLLECTION Entries="1"><TRACK TrackID="1" Name="Song" Artist="Band" TotalTime="100"/></COLLECTION>
            <PLAYLISTS><NODE Type="0" Name="ROOT" Count="1"><NODE Name="Gigs" Type="0" Count="1"><NODE Name="2026" Type="0" Count="1">
            <NODE Name="May" Type="1" KeyType="0" Entries="1"><TRACK Key="1"/></NODE></NODE></NODE></NODE></PLAYLISTS></DJ_PLAYLISTS>"""
        val lib = RekordboxXml.read(xml); val may = lib.choices.single()
        assertEquals("2026" to listOf("Gigs", "2026"), may.folder to may.folders)
        val id = LocalFilesProvider.importTracks(env, may, lib, lib.tracksOf(may))
        suspend fun folders() = PlaylistFolders.inFolders(env, LocalFilesProvider, LocalFilesProvider.playlists(env)).associate { it.id to PlaylistFolders.path(it.folders) }
        assertEquals(mapOf("May" to "Gigs / 2026"), folders())
        LocalFilesProvider.renamePlaylist(env, id, "June")
        assertEquals(mapOf("June" to "Gigs / 2026"), folders())
        LocalFilesProvider.deletePlaylist(env, "June")
        assertTrue(env.store.data.settings.fileFolders.isEmpty())
        kotlinx.coroutines.withContext(MusicProvider.InFolder(listOf("Rock"))) { LocalFilesProvider.createPlaylist(env, "July", "") }
        assertEquals(mapOf("July" to "Rock"), folders())
    }
}
