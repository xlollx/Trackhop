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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The user's own files in a Spotify playlist: songs to look for on another service, only ever read.
 * No removal comes from one, whatever happens to it, and a song it put on a target does not come
 * back to the playlist as a second song.
 */
class OwnFilesTest {
    /** A service whose playlists also hold the user's own files, counted and given beside the listing. */
    private class WithFiles(id: String) : MemoryService(id) {
        val files = HashMap<String, MutableList<OwnFile>>()
        val added = ArrayList<String>()
        val removed = ArrayList<String>()
        /** Whether it says of one song if it still has it ([GoneSongs]), and the ids it was asked about. */
        var looksUp = false
        val asked = ArrayList<String>()
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return super.offer(ctx, trackId)
            asked += trackId
            // As Spotify answers an id that is none of its catalogue: an error, which would end the lookups of the others too.
            if (OwnFiles.isOwn(trackId)) throw ProviderException("Invalid base62 id", code = 400)
            return if (catalogue.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
        override fun ownFiles(playlistId: String): List<OwnFile> = files[playlistId].orEmpty()
        override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, t) -> Playlist(id, id, t.size + files[id].orEmpty().size) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); added += tracks.map { it.id }; super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); removed += tracks.map { it.id }; super.removeTracks(ctx, playlistId, tracks) }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: WithFiles
    private lateinit var b: MemoryService
    private lateinit var engine: SyncEngine
    private var now = System.currentTimeMillis()

    private fun title(n: String) = mapOf("demo" to "Kitchen demo", "loop" to "Basement loop", "new" to "Yesterday's rain")[n] ?: "Song $n"
    private fun ta(n: String) = Track(id = "a-$n", title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun tb(n: String) = Track(id = "b-$n", title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun file(n: String, before: Int = 0) = OwnFile(OwnFiles.track("spotify:local:Band:Album:${title(n).replace(" ", "+")}:200", title(n), listOf("Band"), "Album", 200_000)!!, before)
    private val listA get() = a.lists["pa"]!!
    private val listB get() = b.lists["pb"]!!
    private val filesA get() = a.files.getOrPut("pa") { ArrayList() }

    @Before fun setUp() {
        env = ContractEnv()
        a = WithFiles("spotify")
        b = MemoryService("mb")
        Providers.testDoubles = listOf(a, b)
        engine = SyncEngine(env, clock = { now })
        val all = (1..60).map { "$it" } + listOf("demo", "loop", "new")
        a.catalogue += all.map { ta(it) }
        b.catalogue += all.map { tb(it) }
        a.lists["pa"] = (1..12).map { ta("$it") }.toMutableList()
        b.lists["pb"] = ArrayList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun oneWay(mirror: Boolean, files: Boolean = true) = env.store.upsertJob(SyncJob(ownFiles = files, id = "ab", name = "one way", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb"), mirrorRemovals = mirror))
    private fun pair(removals: Boolean, files: Boolean = true) {
        env.store.upsertJob(SyncJob(ownFiles = files, id = "ab", name = "pair", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb"), linkedJobId = "ba", twoWayRemovals = removals))
        env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = PlaylistRef("mb", "pb", "pb"), target = PlaylistRef("spotify", "pa", "pa"), linkedJobId = "ab", twoWayRemovals = removals, twin = true))
    }
    private suspend fun run(id: String): SyncReport = engine.run(env.store.job(id)!!, false).also { assertNull(it.error, it.error) }

    // ---- reading

    @Test fun aFileIsASongToLookFor() {
        val t = OwnFiles.track("spotify:local:Me:Demos:My+d%C3%A9mo:180", null, emptyList(), null, 0)!!
        assertEquals("My démo", t.title)
        assertEquals(listOf("Me"), t.artists)
        assertEquals("Demos", t.album)
        assertEquals(180_000L, t.durationMs)
        assertTrue(OwnFiles.isOwn(t.id))
        // Without tags: the file's name, read as people name files.
        val bare = OwnFiles.track("spotify:local:::Some+Band+-+A+Song.mp3:200", "Some Band - A Song.mp3", listOf(""), "", 200_000)!!
        assertEquals("A Song", bare.title)
        assertEquals(listOf("Some Band"), bare.artists)
        assertNull(OwnFiles.track("spotify:local::::0", "", emptyList(), "", 0))
        assertNull(OwnFiles.track("spotify:track:abc", "x", emptyList(), "", 0))
    }

    @Test fun filesKeepTheirPlaces() {
        val l = listOf(ta("1"), ta("2"))
        assertEquals(listOf("Kitchen demo", "Song 1", "Song 2", "Basement loop"), OwnFiles.among(l, listOf(file("loop", 2), file("demo", 0))).map { it.title })
        assertEquals(l, OwnFiles.among(l, emptyList()))
    }

    // ---- one way

    @Test fun aFileIsLookedForOnTheTargetAndTheOnesNotFoundGoToReview() = runBlocking {
        filesA += file("demo", 3)
        filesA += OwnFile(OwnFiles.track("spotify:local:Me::Nobody+has+this:100", "Nobody has this", listOf("Me"), "", 100_000)!!, 5)
        oneWay(mirror = false)
        val r = run("ab")
        assertEquals(13, r.added)
        assertTrue(listB.any { it.id == "b-demo" })
        assertEquals("in its place", 3, listB.indexOfFirst { it.id == "b-demo" })
        assertEquals(listOf("Nobody has this"), r.unmatchedTracks.map { it.title })
        assertEquals(0, run("ab").added)
    }

    @Test fun aMirrorKeepsASongWhoseFileIsGone() = runBlocking {
        filesA += file("demo")
        oneWay(mirror = true)
        run("ab")
        filesA.clear()
        listA.removeAll { it.id == "a-5" }
        repeat(2) {
            val r = run("ab")
            assertTrue(listB.any { it.id == "b-demo" })
            assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_own_files_kept") })
        }
        assertFalse("a catalogue song still follows the mirror", listB.any { it.id == "b-5" })
        assertEquals(12, listB.size)
    }

    @Test fun theSongStaysAlsoWhenTheSavedMatchesAreForgotten() = runBlocking {
        filesA += file("demo")
        oneWay(mirror = true)
        run("ab")
        env.store.update { it.copy(matchCache = emptyMap(), autoMatches = emptyMap()) }
        filesA.clear()
        run("ab")
        assertTrue(listB.any { it.id == "b-demo" })
        assertEquals(13, listB.size)
    }

    /** A song matched to a track of the catalogue as well is that track's: its removal goes on as it always did. */
    @Test fun aSongTheCatalogueAlsoHadFollowsTheCatalogueTrack() = runBlocking {
        filesA += file("5")
        oneWay(mirror = true)
        run("ab")
        assertEquals(12, listB.size)
        filesA.clear()
        listA.removeAll { it.id == "a-5" }
        val r = run("ab")
        assertEquals(1, r.removed)
        assertFalse(listB.any { it.id == "b-5" })
    }

    /** Nothing but files left in the source: as before them, an empty source empties nothing. */
    @Test fun aSourceOfFilesAloneRemovesNothing() = runBlocking {
        listA.retainAll { it.id in setOf("a-1", "a-2", "a-3") }
        filesA += file("demo")
        oneWay(mirror = true)
        run("ab")
        listA.clear()
        val r = run("ab")
        assertEquals(0, r.removed)
        assertEquals(4, listB.size)
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("error_source_empty") })
    }

    /** The service counts the files too: read whole, the listing is no shorter than the count, and a mirror does its work. */
    @Test fun filesAreCountedWithTheListing() = runBlocking {
        for (n in listOf("demo", "loop")) filesA += file(n)
        filesA += file("40"); filesA += file("41")
        oneWay(mirror = true)
        run("ab")
        assertEquals(16, listB.size)
        listA.removeAll { it.id == "a-2" }
        assertEquals(1, run("ab").removed)
        // A page the service did not send is still seen: the count is above files and tracks together.
        val whole = listA.toList()
        a.shortReads += 6; a.shortReads += 6
        val r = engine.run(env.store.job("ab")!!, false)
        assertTrue(r.error.orEmpty(), r.error.orEmpty().startsWith("error_listed_short"))
        assertEquals(15, listB.size)
        assertEquals(whole, listA.toList())
    }

    // ---- only where asked for

    /** A sync made before the option, or with it off, goes on as it did: the files are not looked for, and it says so once. */
    @Test fun aSyncThatWasNotAskedToLeavesTheFilesAndSaysSoOnce() = runBlocking {
        filesA += file("demo", 3); filesA += file("loop", 4)
        env.store.upsertJob(SyncJob(id = "old", name = "from before", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb")))
        val first = run("old")
        assertEquals(12, first.added)
        assertEquals(emptyList<String>(), first.unmatchedTracks.map { it.title })
        assertEquals(1, first.notes.count { it.startsWith("note_own_files_off") })
        assertEquals("said once", 0, run("old").notes.count { it.startsWith("note_own_files_off") })
        assertEquals(12, listB.size)
    }

    /** Turned off again: what it brought stays, what it would bring now is left, and the rest of the mirror works. */
    @Test fun turnedOffNothingItBroughtIsRemoved() = runBlocking {
        filesA += file("demo")
        oneWay(mirror = true)
        run("ab")
        oneWay(mirror = true, files = false)
        filesA += file("loop")
        listA.removeAll { it.id == "a-5" }
        // Two files more that the playlist counts and this sync no longer lists: what is missing waits a while (ListingGap), and then goes.
        run("ab")
        assertTrue(listB.any { it.id == "b-5" })
        repeat(2) { now += 24 * 3_600_000L; run("ab") }
        assertTrue(listB.any { it.id == "b-demo" })
        assertFalse(listB.any { it.id == "b-loop" || it.id == "b-5" })
        // And with the sync goes what was kept about it.
        assertEquals(setOf("b-demo"), OwnFiles.held(env.store, "ab"))
        env.store.deleteJob("ab")
        assertTrue(env.store.data.ownFiles.isEmpty() && env.store.data.ownFilesTold.isEmpty())
    }

    // ---- a version before 2.6.0 reads it

    /** [text] as 2.5.0 and older read it: what they do not know is not there, and a file's address is no song of theirs. */
    private fun asOlder(text: String): String {
        fun JsonObject.without(vararg k: String) = JsonObject(this - k.toSet())
        val o = Json.parseToJsonElement(text).jsonObject.without("ownFiles", "ownFilesTold", "ownFilesRemovals")
        return JsonObject(o + mapOf(
            "jobs" to JsonArray(o.getValue("jobs").jsonArray.map { it.jsonObject.without("ownFiles") }),
            "matchCache" to JsonObject(o.getValue("matchCache").jsonObject.filterKeys { "spotify:local:" !in it }),
        )).toString()
    }

    /** Runs, days apart, of a Trackhop that has [e]'s syncs: nothing it does not know may go. */
    private suspend fun runOlder(e: ContractEnv, vararg ids: String) {
        env = e; engine = SyncEngine(env, clock = { now })
        repeat(4) { ids.forEach { run(it) }; now += 24 * 3_600_000L }
    }

    /** The set-up's file, and the state itself after going back a version: with the files listed, then gone, and with the option turned off since. */
    @Test fun anOlderVersionTakesNothingOffThatAFileBrought() = runBlocking {
        val lost = ArrayList<String>()
        for (way in listOf("file", "state")) for (pair in listOf(false, true)) for (case in listOf("listed", "gone", "off")) {
            setUp()
            filesA += file("demo")
            if (pair) pair(removals = true) else oneWay(mirror = true)
            val ids = if (pair) arrayOf("ab", "ba") else arrayOf("ab")
            ids.forEach { run(it) }
            if (case == "off") { if (pair) pair(removals = true, files = false) else oneWay(mirror = true, files = false); ids.forEach { run(it) } }
            if (case == "gone") filesA.clear()
            val what = "$way, ${if (pair) "pair" else "one way"}, $case"
            assertTrue(what, listB.any { it.id == "b-demo" })
            val here = env.store.data.jobs
            val older = ContractEnv()
            if (way == "file") {
                com.xlollx.songport.data.ConfigBackup.import(older, com.xlollx.songport.data.ConfigBackup.read(asOlder(com.xlollx.songport.data.ConfigBackup.export(env, "test"))), replacesOther = true)
            } else {
                env.store.flush()
                assertEquals(what, here, com.xlollx.songport.data.FileStore(env.dataDir).data.jobs)
                val dir = java.nio.file.Files.createTempDirectory(older.dataDir.toPath(), "older").toFile()
                java.io.File(dir, "store.json").writeText(asOlder(java.io.File(env.dataDir, "store.json").readText()))
                com.xlollx.songport.data.FileStore(dir).data.let { d -> older.store.update { d } }
            }
            val read = older.store.data.jobs
            runOlder(older, *ids)
            if (listB.none { it.id == "b-demo" }) lost += what
            else if (lost.isEmpty()) assertTrue("$what: $read", read.isNotEmpty() && read.none { it.mirrorRemovals || it.twoWayRemovals })
        }
        assertEquals("taken off by an older version", emptyList<String>(), lost)
    }

    /** What 2.6.0 writes for itself comes back as it was: the removals are the sync's own choice still. */
    @Test fun theSameVersionReadsItsRemovalsBack() = runBlocking {
        filesA += file("demo")
        pair(removals = true)
        env.store.upsertJob(SyncJob(id = "one", name = "one", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb"), mirrorRemovals = true, followsChanges = true, ownFiles = true))
        env.store.upsertJob(SyncJob(id = "plain", name = "plain", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb"), mirrorRemovals = true))
        env.store.upsertJob(SyncJob(id = "archive", name = "archive", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("mb", "pb", "pb"), archive = true, ownFiles = true))
        val text = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        val jobs = Json.parseToJsonElement(text).jsonObject.getValue("jobs").jsonArray.associate { it.jsonObject.getValue("id").jsonPrimitive.content to it.jsonObject }
        assertEquals("a sync with no file in it is written as ever", "true", jobs.getValue("plain")["mirrorRemovals"]!!.jsonPrimitive.content)
        assertEquals(listOf("false", "false", "false"), listOf(jobs.getValue("one")["mirrorRemovals"], jobs.getValue("ab")["twoWayRemovals"], jobs.getValue("ba")["twoWayRemovals"]).map { it!!.jsonPrimitive.content })
        val next = ContractEnv()
        com.xlollx.songport.data.ConfigBackup.import(next, com.xlollx.songport.data.ConfigBackup.read(text), replacesOther = true)
        assertEquals(env.store.data.jobs, next.store.data.jobs)
        assertTrue("only beside what is written, never in the state", next.store.data.ownFilesRemovals.isEmpty() && env.store.data.ownFilesRemovals.isEmpty())
    }

    /** The next phone, with the set-up's file and the matches since forgotten: the song is still held for the file that is gone. */
    @Test fun aRestoredSetUpStillKnowsWhatAFileBrought() = runBlocking {
        filesA += file("demo")
        oneWay(mirror = true)
        run("ab")
        val file = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        com.xlollx.songport.data.ConfigBackup.import(env, com.xlollx.songport.data.ConfigBackup.read(file), replacesOther = true)
        env.store.update { it.copy(matchCache = emptyMap(), autoMatches = emptyMap()) }
        assertEquals(setOf("b-demo"), OwnFiles.held(env.store, "ab"))
        filesA.clear()
        repeat(3) { run("ab"); now += 24 * 3_600_000L }
        assertTrue(listB.any { it.id == "b-demo" })
        assertTrue(b.lists["pb"]!!.size == 13)
    }

    @Test fun aPairTurnedOffBringsNothingBackAndRemovesNothing() = runBlocking {
        for (forgotten in listOf(false, true)) {
            setUp()
            filesA += file("demo")
            pair(removals = true)
            run("ab"); run("ba")
            pair(removals = true, files = false)
            if (forgotten) env.store.update { it.copy(matchCache = emptyMap(), autoMatches = emptyMap()) }
            repeat(3) { run("ba"); run("ab") }
            assertEquals("forgotten=$forgotten", 12, listA.size)
            assertEquals(13, listB.size)
            assertEquals(emptyList<String>(), a.added)
            assertEquals(emptyList<String>(), a.removed)
        }
    }

    /** A pair from before the option: with files the service counts more than it lists, so its removals stay held as they were. */
    @Test fun aPairNotAskedToHoldsItsRemovalsAsBefore() = runBlocking {
        filesA += file("demo")
        pair(removals = true, files = false)
        run("ab"); run("ba")
        listB.removeAll { it.id == "b-7" }
        run("ba")
        assertEquals(emptyList<String>(), a.removed)
        assertEquals(12, listA.size)
    }

    @Test fun whereTheOptionIsOffered() {
        assertTrue(OwnFiles.offered("spotify", "mb", false))
        assertTrue(OwnFiles.offered("spotify_bridge@2", "tidal", false))
        assertFalse(OwnFiles.offered("spotify", "spotify_bridge", true))
        assertFalse(OwnFiles.offered("tidal", "spotify", false))
        assertTrue(OwnFiles.offered("tidal", "spotify", true))
        assertFalse(OwnFiles.offered("tidal", "deezer", true))
        assertFalse(OwnFiles.offered("spotify", com.xlollx.songport.shared.SharedProvider.ID, true))
    }

    /** The "↔" half follows the first one: no way to have it on in one direction only. */
    @Test fun aPairsFirstHalfDecides() {
        pair(removals = false)
        assertTrue(OwnFiles.on(env.store, env.store.job("ab")!!) && OwnFiles.on(env.store, env.store.job("ba")!!))
        pair(removals = false, files = false)
        assertFalse(OwnFiles.on(env.store, env.store.job("ba")!!))
    }

    // ---- both ways

    @Test fun aPairNeverBringsAFilesSongBackNorWritesTheFile() = runBlocking {
        for (removals in listOf(false, true)) {
            setUp()
            filesA += file("demo", 2)
            pair(removals)
            repeat(3) { run("ab"); run("ba") }
            assertEquals("removals=$removals", 12, listA.size)
            assertEquals(13, listB.size)
            assertEquals(emptyList<String>(), a.added)
            assertEquals(emptyList<String>(), a.removed)
        }
    }

    /** The way back runs first, or its state is lost: the names alone say the song is the file there. */
    @Test fun aPairKnowsTheFileByItsNames() = runBlocking {
        filesA += file("demo")
        listB += tb("demo")
        pair(removals = true)
        run("ba"); run("ab"); run("ba")
        assertEquals(12, listA.size)
        assertEquals(emptyList<String>(), a.added)
        assertEquals(13, listB.size)
    }

    /** Two one-way syncs made by hand, one each way: the saved match says where the song came from. */
    @Test fun aSeparateSyncBackDoesNotAddItEither() = runBlocking {
        filesA += file("demo")
        oneWay(mirror = false)
        env.store.upsertJob(SyncJob(id = "ba", name = "back", source = PlaylistRef("mb", "pb", "pb"), target = PlaylistRef("spotify", "pa", "pa"), mirrorRemovals = true))
        repeat(2) { run("ab"); run("ba") }
        assertEquals(emptyList<String>(), a.added)
        assertEquals(emptyList<String>(), a.removed)
        assertEquals(1, a.files["pa"]!!.size)
    }

    @Test fun inAPairAFileGoneTakesNothingAndNothingComesBack() = runBlocking {
        filesA += file("demo")
        pair(removals = true)
        run("ab"); run("ba")
        filesA.clear()
        repeat(3) {
            assertEquals(0, run("ab").removed)
            assertEquals(0, run("ba").added)
        }
        assertTrue(listB.any { it.id == "b-demo" })
        assertEquals(emptyList<String>(), a.added)
        // The pair still follows the removals of the other songs, both ways.
        listA.removeAll { it.id == "a-3" }
        listB.removeAll { it.id == "b-7" }
        assertEquals(1, run("ab").removed)
        assertEquals(1, run("ba").removed)
        assertEquals(10, listA.size)
    }

    /** 2.5.0 asks the service about each song that left; a file is nothing it knows of, and stays by its own rule beside the one it withdrew. */
    @Test fun inAPairTheServiceIsAskedAboutItsSongsAndNeverAboutAFile() = runBlocking {
        a.looksUp = true
        filesA += file("demo"); filesA += file("loop")
        pair(removals = true)
        run("ab"); run("ba")
        // The user takes one song out, the service withdraws another, and both files are gone.
        listA.removeAll { it.id == "a-3" || it.id == "a-4" }
        a.catalogue.removeAll { it.id == "a-4" }
        filesA.clear()
        val r = run("ab")
        assertEquals("only the song the user took out", 1, r.removed)
        assertEquals(setOf("a-3", "a-4"), a.asked.toSet())
        repeat(2) { assertEquals(0, run("ab").removed); run("ba") }
        assertFalse(listB.any { it.id == "b-3" })
        for (stays in listOf("b-4", "b-demo", "b-loop")) assertTrue(stays, listB.any { it.id == stays })
        assertTrue("never asked about a file: ${a.asked}", a.asked.none(OwnFiles::isOwn))
        assertEquals(emptyList<String>(), a.added)
    }

    /** Only the way back has met the file, and another playlist matched the same song to a track of the catalogue: this pair's own link still says that it is the file's. */
    @Test fun inAPairAFileOnlyTheWayBackHasMetTakesNothingEither() = runBlocking {
        for (looksUp in listOf(false, true)) {
            setUp()
            a.looksUp = looksUp
            pair(removals = true)
            run("ab"); run("ba")
            env.store.putMatches(mapOf(com.xlollx.songport.data.FileStore.cacheKey("spotify", "a-loop", "mb") to "b-loop"))
            filesA += file("loop"); listB += tb("loop")
            run("ba")
            filesA.clear()
            assertEquals("looksUp=$looksUp", 0, run("ab").removed)
            assertTrue("looksUp=$looksUp", listB.any { it.id == "b-loop" })
            assertEquals(emptyList<String>(), a.added)
        }
    }

    @Test fun inAPairASongRemovedElsewhereLeavesTheFileAndIsNotAddedAgain() = runBlocking {
        filesA += file("demo")
        pair(removals = true)
        run("ab"); run("ba")
        listB.removeAll { it.id == "b-demo" }
        repeat(3) {
            assertEquals(0, run("ab").added)
            val back = run("ba")
            assertEquals(0, back.removed)
        }
        assertFalse(listB.any { it.id == "b-demo" })
        assertEquals(emptyList<String>(), a.removed)
        assertEquals(1, filesA.size)
    }

    // ---- never written

    @Test fun nothingWritesAFile() {
        val f = file("demo").track
        assertNull(TrackLinks.url("spotify", f.id))
        try { OwnFiles.refuse(listOf(ta("1"), f), "Spotify"); fail() } catch (e: ProviderException) { assertTrue(e.message!!.contains("only reads")) }
        OwnFiles.refuse(listOf(ta("1")), "Spotify")
    }

    /** Into another playlist of the same service the files are left where they are: its catalogue's song is not the user's file. */
    @Test fun betweenTwoPlaylistsOfTheServiceFilesAreNotRead() = runBlocking {
        filesA += file("demo")
        a.lists["copy"] = ArrayList()
        env.store.upsertJob(SyncJob(ownFiles = true, id = "aa", name = "copy", source = PlaylistRef("spotify", "pa", "pa"), target = PlaylistRef("spotify", "copy", "copy")))
        assertEquals(12, run("aa").added)
        assertEquals(12, a.lists["copy"]!!.size)
    }
}
