package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A File playlist updated from a newer file (#267): the same playlist, for everything that names it. */
class FileUpdateTest {
    private val env = ContractEnv()

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun m3u(vararg songs: Int) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Band $it - Song $it\nMusic/Band $it/Song $it.mp3\n" }
    private fun import(name: String, text: String) = LocalFilesProvider.importFileAsPlaylist(env, name, text)
    private fun read(id: String, name: String, text: String) = FileUpdate.read(env, id, name, "Liked songs") { text.byteInputStream() }
    private fun plan(id: String, name: String, text: String) = LocalFilesProvider.planUpdate(env, id, name, read(id, name, text))
    private fun tracks(id: String) = runBlocking { LocalFilesProvider.tracks(env, id) }
    private fun songs(id: String) = tracks(id).map { it.title.removePrefix("Song ").toInt() }
    private fun ids() = runBlocking { LocalFilesProvider.playlists(env) }.map { it.id }

    private fun refused(why: FileUpdate.Why, id: String, name: String, text: String): FileUpdate.Refused {
        val before = tracks(id)
        try { read(id, name, text) } catch (e: FileUpdate.Refused) {
            assertEquals(why, e.why)
            assertEquals("the playlist stays as it is", before, tracks(id))
            assertNull(LocalFilesProvider.updatedAt(env, id))
            return e
        }
        throw AssertionError("$name was taken")
    }

    @Test fun thePlaylistKeepsItsIdAndTakesTheSongsAndTheOrderOfTheFile() {
        val id = import("Road.m3u8", m3u(1, 2, 3, 4)).id
        val p = plan(id, "Road.m3u8", m3u(4, 5, 1, 2))
        assertEquals("looking changes nothing", listOf(1, 2, 3, 4), songs(id))
        assertEquals(listOf("Song 5"), p.added.map { it.title })
        assertEquals(listOf("Song 3"), p.removed.map { it.title })
        assertEquals(3, p.same)
        assertNull(p.doubt)
        assertEquals("Road", LocalFilesProvider.update(env, p).id)
        assertEquals(listOf(4, 5, 1, 2), songs(id))
        assertEquals(listOf("Road"), ids())
    }

    @Test fun aNewImportOfTheSameNameIsStillASecondPlaylist() {
        import("Road.m3u8", m3u(1)); import("Road.m3u8", m3u(1))
        assertEquals(listOf("Road (2)", "Road"), ids())
        assertEquals("Road", LocalFilesProvider.namesake(env, LocalFilesProvider.nameOf("lists/Road.m3u")))
        assertNull(LocalFilesProvider.namesake(env, "Beach"))
    }

    @Test fun whatTheFileDoesNotSayOfASongStays() {
        val old = Track(id = "", title = "Song 1", artists = listOf("Band 1"), album = "First", durationMs = 200_000, isrc = "QZABC2700001", rating = 4, year = 1999, genre = "Rock",
            idOn = "spotify:abc", addedAt = 1_700_000_000_000, addedBy = "me")
        val id = LocalFilesProvider.importTracks(env, "Road", listOf(old, old.copy(title = "Song 2", artists = listOf("Band 2"), idOn = "spotify:def")))
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(2, 1, 3)))
        val one = tracks(id)[1]
        assertEquals(listOf(4, 1999, "First", "Rock", "QZABC2700001", "spotify:abc", 1_700_000_000_000, "me"), one.run { listOf(rating, year, album, genre, isrc, idOn, addedAt, addedBy) })
        assertEquals("the file's own word on it", "Music/Band 1/Song 1.mp3", one.path)
        assertEquals("a new song has only what the file says", 0, tracks(id)[2].rating)
        // Another recording under the same name: the code and the id of the first one are not its own.
        LocalFilesProvider.update(env, plan(id, "Road.csv", "title,artist,album,duration_ms,isrc\r\nSong 1,Band 1,Live,300000,\r\nSong 2,Band 2,,,\r\n"))
        assertEquals(listOf("Live", null, null, 4), tracks(id)[0].run { listOf(album, isrc, idOn, rating) })
        // Stars taken off in a file that has stars.
        LocalFilesProvider.update(env, plan(id, "Road.csv", "title,artist,album,duration_ms,isrc,rating,album_rating\r\nSong 1,Band 1,Live,300000,,,\r\nSong 2,Band 2,,,,5,\r\n"))
        assertEquals(listOf(0, 5), tracks(id).map { it.rating })
    }

    @Test fun aSongListedTwiceIsCountedTwice() {
        val id = import("Road.m3u8", m3u(1, 2, 1)).id
        val p = plan(id, "Road.m3u8", m3u(1, 2, 2))
        assertEquals(listOf(1, 1, 2), listOf(p.added.size, p.removed.size, p.same))
        assertEquals(listOf("Song 2", "Song 1"), listOf(p.added[0].title, p.removed[0].title))
    }

    @Test fun theSameFileAgainHasNothingNewAndAnotherOrderSaysSo() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        val same = plan(id, "Road.m3u8", m3u(1, 2, 3))
        assertTrue(same.nothingNew)
        LocalFilesProvider.update(env, same)
        assertNull("nothing was written, nothing to undo", LocalFilesProvider.updatedAt(env, id))
        val moved = plan(id, "Road.m3u8", m3u(3, 2, 1))
        assertTrue(moved.onlyOrder)
        LocalFilesProvider.update(env, moved)
        assertEquals(listOf(3, 2, 1), songs(id))
    }

    @Test fun aFileThatIsNotWholeOrNotOneChangesNothing() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        refused(FileUpdate.Why.EMPTY, id, "Road.m3u8", "")
        refused(FileUpdate.Why.EMPTY, id, "Road.m3u8", "#EXTM3U\n")
        refused(FileUpdate.Why.CUT_SHORT, id, "Road.m3u8", m3u(1, 2, 3).substringBeforeLast("Music/"))
        refused(FileUpdate.Why.CUT_SHORT, id, "Road.csv", "title,artist,album,duration_ms,isrc\r\nSong 1,Band 1,First,200000,\r\n\"Song 2, live\",\"Ban")
        refused(FileUpdate.Why.CUT_SHORT, id, "Road.csv", "title,artist,album,duration_ms,isrc\r\nSong 1,Band 1,First,200000,\r\nSong 2,Ban")
        val xspf = PlaylistFiles.toXspf("Road", tracks(id))
        refused(FileUpdate.Why.CUT_SHORT, id, "Road.xspf", xspf.dropLast(40))
        refused(FileUpdate.Why.CUT_SHORT, id, "Road.json", """[{"title":"Song 1","artist":"Band 1"},{"title":"Song""")
        refused(FileUpdate.Why.UNREADABLE, id, "Road.db", "SQLite format 3\u0000 and nothing else")
        assertEquals(listOf("Road"), ids())
        // The last line of a file by hand, without its line break, is whole.
        assertEquals(2, plan(id, "Road.csv", "title,artist\nSong 1,Band 1\nSong 2,Band 2").same)
    }

    private fun library(vararg lists: Pair<String, List<Int>>): String {
        val all = lists.flatMap { it.second }.distinct()
        fun dict(body: String) = "<dict>$body</dict>"
        return """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE plist PUBLIC "-//Apple Computer//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0">""" +
            dict("<key>Tracks</key>" + dict(all.joinToString("") { "<key>$it</key>" + dict("<key>Track ID</key><integer>$it</integer><key>Name</key><string>Song $it</string><key>Artist</key><string>Band $it</string>") }) +
                "<key>Playlists</key><array>" + lists.joinToString("") { (n, s) ->
                    dict("<key>Name</key><string>$n</string><key>Playlist Items</key><array>" + s.joinToString("") { dict("<key>Track ID</key><integer>$it</integer>") } + "</array>")
                } + "</array>") + "</plist>"
    }

    @Test fun ofALibraryThePlaylistOfThatNameIsTaken() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        LocalFilesProvider.update(env, plan(id, "Library.xml", library("Beach" to listOf(7, 8), "Road" to listOf(2, 3, 4))))
        assertEquals(listOf(2, 3, 4), songs(id))
        LocalFilesProvider.undoUpdate(env, id)
        val e = refused(FileUpdate.Why.OTHER_PLAYLISTS, id, "Library.xml", library("Beach" to listOf(7, 8), "Rain" to listOf(2, 3, 4)))
        assertEquals("2", e.detail)
        // One exported playlist, whatever its name.
        assertEquals(1, plan(id, "Export.xml", library("Road trip" to listOf(1, 2, 3, 4))).added.size)
    }

    @Test fun aFileWithNoneOfItsSongsAndABigDropAreAskedAbout() {
        val id = import("Road.m3u8", m3u(*(1..40).toList().toIntArray())).id
        assertEquals(FileUpdate.Doubt.ANOTHER, plan(id, "Road.m3u8", m3u(*(101..140).toList().toIntArray())).doubt)
        assertEquals(FileUpdate.Doubt.FEWER, plan(id, "Road.m3u8", m3u(*(1..20).toList().toIntArray())).doubt)
        assertNull(plan(id, "Road.m3u8", m3u(*(4..60).toList().toIntArray())).doubt)
        val short = import("Short.m3u8", m3u(1, 2, 3)).id
        assertNull("a list of three may well change whole", plan(short, "Short.m3u8", m3u(4, 5, 6)).doubt)
    }

    @Test fun oneStepBack() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        val before = tracks(id)
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(3, 4)))
        assertNotNull(LocalFilesProvider.updatedAt(env, id))
        assertEquals("what undoes it is not a playlist", listOf("Road"), ids())
        assertEquals(3, LocalFilesProvider.undoUpdate(env, id)!!.trackCount)
        assertEquals(before, tracks(id))
        assertNull(LocalFilesProvider.undoUpdate(env, id))
        assertEquals(before, tracks(id))
    }

    @Test fun oneStepBackKeepsWhatASyncDidSince() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(1, 3, 4)))
        runBlocking {
            LocalFilesProvider.addTracks(env, id, listOf(Track(id = "", title = "Song 9", artists = listOf("Band 9"))))
            LocalFilesProvider.removeTracks(env, id, tracks(id).filter { it.title == "Song 1" })
        }
        LocalFilesProvider.undoUpdate(env, id)
        assertEquals(listOf(2, 3, 9), songs(id))
    }

    @Test fun whatUndoesAnUpdateFollowsItsPlaylist() = runBlocking {
        val id = import("Road.m3u8", m3u(1, 2)).id
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(2)))
        LocalFilesProvider.renamePlaylist(env, id, "Beach")
        assertNull(LocalFilesProvider.updatedAt(env, "Road"))
        LocalFilesProvider.undoUpdate(env, "Beach")
        assertEquals(listOf(1, 2), songs("Beach"))
        LocalFilesProvider.update(env, plan("Beach", "Beach.m3u8", m3u(2)))
        LocalFilesProvider.delete(env, "Beach")
        import("Beach.m3u8", m3u(5))
        assertNull("another playlist of the same name", LocalFilesProvider.updatedAt(env, "Beach"))
    }

    @Test fun aPlaylistThatChangedAfterThePreviewIsNotWrittenOver() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        val p = plan(id, "Road.m3u8", m3u(1, 2, 4))
        runBlocking { LocalFilesProvider.addTracks(env, id, listOf(Track(id = "", title = "Song 9", artists = listOf("Band 9")))) }
        try { LocalFilesProvider.update(env, p); fail("written over") } catch (_: FileUpdate.Changed) {}
        assertEquals(listOf(1, 2, 3, 9), songs(id))
        LocalFilesProvider.delete(env, id)
        try { LocalFilesProvider.update(env, p); fail("brought back") } catch (e: FileUpdate.Refused) { assertEquals(FileUpdate.Why.GONE, e.why) }
        assertTrue(ids().isEmpty())
    }

    // ------------------------------------------------------------------ the syncs that start from it

    private val dst = MemoryService("mdst")
    private fun sync(id: String, mirror: Boolean = true): SyncJob {
        dst.catalogue += (1..60).map { Track("d$it", "Song $it", listOf("Band $it"), durationMs = 200_000) }
        dst.lists["t"] = mutableListOf()
        Providers.testDoubles = listOf(LocalFilesProvider, dst)
        return SyncJob(id = "road", name = "road", source = PlaylistRef("csv", id, id), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = mirror).also { env.store.upsertJob(it) }
    }
    private fun there() = dst.lists["t"]!!.map { it.id }.toSet()
    private fun run(unattended: Boolean = true) = runBlocking { SyncEngine(env).run(env.store.job("road")!!, unattended) }.also { assertNull(it.error) }

    @Test fun itsSyncsGoOnWithTheirMatches() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        sync(id)
        dst.catalogue += Track("byhand", "Quite another name", listOf("Somebody"))
        val key = FileStore.cacheKey("csv", tracks(id)[1].id, FileStore.matchTarget("mdst", "t"))
        env.store.putMatches(mapOf(key to "byhand"))
        run()
        assertEquals(setOf("d1", "byhand", "d3"), there())
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(4, 2, 1)))
        val r = run()
        assertEquals(listOf(1, 1), listOf(r.added, r.removed))
        assertEquals("the match chosen by hand holds", setOf("d1", "byhand", "d4"), there())
        assertEquals("byhand", env.store.data.matchCache[key])
        LocalFilesProvider.undoUpdate(env, id)
        run()
        assertEquals(setOf("d1", "byhand", "d3"), there())
    }

    @Test fun manySongsGoneFromTheFileWaitForTheUserInTheSync() {
        val id = import("Road.m3u8", m3u(*(1..40).toList().toIntArray())).id
        sync(id)
        run()
        assertEquals(40, there().size)
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(*(1..15).toList().toIntArray())))
        val held = run()
        assertEquals(listOf(0, 25), listOf(held.removed, held.heldBack))
        assertEquals("a scheduled run takes nothing off", 40, there().size)
        val seen = runBlocking { SyncEngine(env).plan(env.store.job("road")!!, createTarget = false, interactive = true) }
        assertTrue(seen.removalsNeedConfirmation)
        env.store.confirmRemovals("road", seen.toRemove.map { it.id })
        assertEquals(25, run(unattended = false).removed)
        assertEquals(15, there().size)
    }

    @Test fun aSyncThatOnlyAddsTakesNothingOff() {
        val id = import("Road.m3u8", m3u(1, 2, 3)).id
        sync(id, mirror = false)
        run()
        assertTrue("nothing changed: skipped", run().notes.contains(env.text("note_unchanged")))
        LocalFilesProvider.update(env, plan(id, "Road.m3u8", m3u(3, 4)))
        // The scheduled run sees by its version that the file is another one.
        assertFalse(run().notes.contains(env.text("note_unchanged")))
        assertEquals(setOf("d1", "d2", "d3", "d4"), there())
    }
}
