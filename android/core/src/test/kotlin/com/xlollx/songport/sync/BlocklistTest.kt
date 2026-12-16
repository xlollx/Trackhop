package com.xlollx.songport.sync

import com.xlollx.songport.ai.AiMatch
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.data.Settings
import com.xlollx.songport.platform.Env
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
 * Settings › Blocklist: artists and songs never added anywhere. The list itself (typed lines, who it
 * catches), and the engine with it: a blocked song is neither searched nor added, one already on the
 * target stays, the run says how many, and an empty list changes nothing at all.
 */
class BlocklistTest {
    private fun e(line: String) = Blocklist.parse(line, 1)!!

    // ------------------------------------------------------------------ the list

    @Test fun aTracksMenuAddsTheArtistOrTheSong() {
        val t = Track(id = "1", title = "Hello", artists = listOf("Adele", "Guest"))
        val artist = Blocklist.entryFor(t, artistOnly = true, now = 5)!!
        val song = Blocklist.entryFor(t, artistOnly = false, now = 5)!!
        assertEquals(Blocklist.Entry("Adele", "", 5), artist)
        assertEquals(Blocklist.Entry("Adele", "Hello", 5), song)
        // The artist blocks every song of theirs; the song only that one.
        assertTrue(Blocklist.Checker(listOf(artist)).blocks(Track(id = "2", title = "Easy On Me", artists = listOf("Adele"))))
        assertFalse(Blocklist.Checker(listOf(song)).blocks(Track(id = "2", title = "Easy On Me", artists = listOf("Adele"))))
        assertTrue(Blocklist.Checker(listOf(song)).blocks(t))
        // Asked twice, it is one entry; a track with no artist has nothing to add.
        assertEquals(1, Blocklist.added(Blocklist.added(emptyList(), listOf(song)), listOf(song)).size)
        assertNull(Blocklist.entryFor(Track(id = "3", title = "Untitled"), artistOnly = false))
    }

    @Test fun aLineIsAnArtistOrAnArtistAndASong() {
        assertEquals(Blocklist.Entry("Drake", "", 1), e("  Drake "))
        assertEquals(Blocklist.Entry("Drake", "Hotline Bling", 1), e("Drake - Hotline Bling"))
        assertEquals(Blocklist.Entry("Drake", "Hotline Bling", 1), e("Drake – Hotline Bling"))
        // A dash inside a name is not a split: only a spaced one is.
        assertEquals(Blocklist.Entry("Jay-Z", "", 1), e("Jay-Z"))
        assertEquals(Blocklist.Entry("Jay-Z", "Song - Live", 1), e("Jay-Z - Song - Live"))
        assertNull(Blocklist.parse("   "))
        assertNull(Blocklist.parse(" - Title"))
        assertTrue(e("Drake").isArtist)
        assertEquals("Drake - Hotline Bling", e("Drake - Hotline Bling").toString())
    }

    @Test fun anArtistIsCaughtWhereverATrackNamesThem() {
        val c = Blocklist.Checker(listOf(e("Beyonce"), e("the beatles")))
        assertFalse(c.isEmpty)
        assertTrue(c.blocks(Track("1", "Halo", listOf("Beyoncé"))))
        assertTrue(c.blocks(Track("2", "Let It Be", listOf("The Beatles"))))
        assertTrue(c.blocks(Track("3", "Let It Be", listOf("Beatles, The"))))
        // As a second name of the field, as a second artist, as a guest in the title.
        assertTrue(c.blocks(Track("4", "Song", listOf("Jay-Z, Beyoncé"))))
        assertTrue(c.blocks(Track("5", "Song", listOf("Jay-Z", "Beyoncé"))))
        assertTrue(c.blocks(Track("6", "Drunk in Love (feat. Beyoncé)", listOf("Jay-Z"))))
        // Another artist whose name only contains the word is not.
        assertFalse(c.blocks(Track("7", "Song", listOf("Beyonce Tribute Band"))))
        assertFalse(c.blocks(Track("8", "Halo", listOf("Adele"))))
    }

    @Test fun aSongIsOnlyThatSongOfThatArtist() {
        val c = Blocklist.Checker(listOf(e("Adele - Hello")))
        assertTrue(c.blocks(Track("1", "Hello", listOf("Adele"))))
        assertTrue(c.blocks(Track("2", "Hello (Remastered 2020)", listOf("ADELE"))))
        assertFalse(c.blocks(Track("3", "Hello", listOf("Lionel Richie"))))
        assertFalse(c.blocks(Track("4", "Skyfall", listOf("Adele"))))
    }

    @Test fun anEmptyListBlocksNothing() {
        val c = Blocklist.Checker(emptyList())
        assertTrue(c.isEmpty)
        assertFalse(c.blocks(Track("1", "Anything", listOf("Anyone"))))
        assertEquals(0, Blocklist.signature(emptyList()))
    }

    @Test fun addingKeepsOneOfEachAndRemovingTakesItOut() {
        var list = Blocklist.added(emptyList(), listOf(e("Drake"), e("drake"), e("DRAKE - Hotline Bling")))
        assertEquals(listOf("Drake", "DRAKE - Hotline Bling"), list.map { it.toString() })
        list = Blocklist.added(list, listOf(e("Drake - hotline bling"), e("Adele")))
        assertEquals(3, list.size)
        assertEquals("Adele", Blocklist.find(list, "3")!!.artist)
        assertEquals("Drake", Blocklist.find(list, "drake")!!.artist)
        assertNull(Blocklist.find(list, "Nobody"))
        list = Blocklist.removed(list, listOf(e("drake")))
        assertEquals(listOf("DRAKE - Hotline Bling", "Adele"), list.map { it.toString() })
        // The run key's part does not depend on the order or the spelling.
        assertEquals(Blocklist.signature(list), Blocklist.signature(list.reversed().map { it.copy(artist = it.artist.lowercase()) }))
        assertTrue(Blocklist.signature(list) != 0)
    }

    // ------------------------------------------------------------------ the engine

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private val searched = ArrayList<String>()

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = object : MemoryService("mdst") {
            override suspend fun search(ctx: Env, track: Track): List<Track> = super.search(ctx, track).also { searched += track.title }
        }
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun block(vararg lines: String) = env.store.updateSettings { it.copy(blocklist = lines.map { l -> e(l) }) }

    private fun job(mirror: Boolean = false, target: String? = "t", blocklistMode: FilterMode = FilterMode.FOLLOW, aiFilterMode: FilterMode = FilterMode.FOLLOW) =
        SyncJob(id = "j", name = "J", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", target, "t"), mirrorRemovals = mirror,
            blocklistMode = blocklistMode, aiFilterMode = aiFilterMode)
            .also { env.store.upsertJob(it) }

    private val a = Track("a", "Song A", listOf("Allowed"))
    private val b1 = Track("b1", "Song B", listOf("Blocked Band"))
    private val b2 = Track("b2", "Duet (feat. Blocked Band)", listOf("Someone"))
    private val s = Track("s", "One Song", listOf("Other"))

    private fun catalogue() {
        dst.catalogue += listOf(Track("xa", "Song A", listOf("Allowed")), Track("xb1", "Song B", listOf("Blocked Band")),
            Track("xb2", "Duet (feat. Blocked Band)", listOf("Someone")), Track("xs", "One Song", listOf("Other")))
    }

    @Test fun blockedSongsAreNeitherSearchedNorAddedAndTheRunSaysHowMany() = runBlocking {
        catalogue()
        src.lists["p"] = mutableListOf(a, b1, b2, s)
        dst.lists["t"] = mutableListOf()
        block("Blocked Band", "Other - One Song")
        val r = SyncEngine(env).run(job())
        assertEquals(listOf("xa"), dst.lists["t"]!!.map { it.id })
        assertEquals(listOf("Song A"), searched)
        assertEquals(1, r.added)
        assertEquals(3, r.blocked)
        assertTrue(r.notes.toString(), r.notes.contains("note_blocked(3)"))
        // Not among the not found: nothing to review, nothing to look for on the server.
        assertTrue(r.unmatchedTracks.isEmpty())
    }

    @Test fun aBlockedSongAlreadyOnTheTargetStaysEvenWithMirror() = runBlocking {
        catalogue()
        src.lists["p"] = mutableListOf(a, b1)
        dst.lists["t"] = mutableListOf(Track("xb1", "Song B", listOf("Blocked Band")))
        block("Blocked Band")
        val engine = SyncEngine(env)
        val plan = engine.plan(job(mirror = true), createTarget = false, interactive = true)
        assertEquals(1, plan.alreadyPresent)
        assertTrue(plan.toRemove.isEmpty())
        // Already there: nothing was kept out.
        assertEquals(0, plan.blocked)
        val r = engine.run(job(mirror = true))
        assertEquals(listOf("xb1", "xa"), dst.lists["t"]!!.map { it.id })
        assertEquals(0, r.removed)
    }

    @Test fun theTargetsOwnNamesCountToo() = runBlocking {
        // The source does not name the guest; the target's song does.
        dst.catalogue += Track("xg", "Night (feat. Blocked Band)", listOf("Main"))
        src.lists["p"] = mutableListOf(Track("g", "Night", listOf("Main")))
        dst.lists["t"] = mutableListOf()
        block("Blocked Band")
        val r = SyncEngine(env).run(job())
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertEquals(1, r.blocked)
        // Not remembered as a match: one remembered comes back with the source's names, and would be added.
        assertNull(env.store.cachedMatch("msrc", "g", "mdst"))
        val again = SyncEngine(env).plan(job())
        assertTrue(again.toAdd.isEmpty())
        assertEquals(1, again.blocked)
    }

    @Test fun aPreviewWithoutATargetLeavesThemOutToo() = runBlocking {
        catalogue()
        src.lists["p"] = mutableListOf(a, b1)
        block("Blocked Band")
        val plan = SyncEngine(env).plan(job(target = null), createTarget = false)
        assertEquals(listOf("xa"), plan.toAdd.map { it.id })
        assertEquals(1, plan.blocked)
        assertTrue(plan.notes.contains("note_blocked(1)"))
    }

    @Test fun anEmptyListChangesNothing() = runBlocking {
        catalogue()
        src.lists["p"] = mutableListOf(a, b1, b2, s)
        dst.lists["t"] = mutableListOf()
        val engine = SyncEngine(env)
        val key = engine.runKey(job())
        val r = engine.run(job())
        assertEquals(4, r.added)
        assertEquals(0, r.blocked)
        assertTrue(r.notes.none { it.startsWith("note_blocked") })
        // A list changes the run key (an unchanged source is read again), an empty one does not.
        block("Blocked Band")
        assertTrue(engine.runKey(job()) != key)
        block()
        assertEquals(key, engine.runKey(job()))
    }

    // ------------------------------------------------------------------ per sync

    private val bad = Track("x", "Song", listOf("Blocked Band"))
    private fun bare() = SyncJob(id = "k", name = "K", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"))
    private fun aiTrack() = AiArtists.current.artists.first { it.spotify != null }.let { Track("ai", "Song", listOf(it.name), artistIds = listOf(it.spotify!!)) }

    @Test fun anOldJobWithoutTheFieldsFollowsSettings() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val j = json.decodeFromString<SyncJob>("""{"id":"j","name":"J","source":{"provider":"a"},"target":{"provider":"b"}}""")
        assertEquals(FilterMode.FOLLOW, j.blocklistMode)
        assertEquals(FilterMode.FOLLOW, j.aiFilterMode)
        // Written and read back, a choice stays.
        val back = json.decodeFromString<SyncJob>(json.encodeToString(SyncJob.serializer(), j.copy(blocklistMode = FilterMode.OFF, aiFilterMode = FilterMode.ON)))
        assertEquals(FilterMode.OFF, back.blocklistMode)
        assertEquals(FilterMode.ON, back.aiFilterMode)
    }

    @Test fun theEffectiveCheckerForEveryCombination() {
        val ai = aiTrack()
        for (listOn in listOf(false, true)) for (aiOn in listOf(false, true)) {
            val settings = Settings(blocklist = if (listOn) listOf(e("Blocked Band")) else emptyList(), skipAiArtists = aiOn)
            for (bm in FilterMode.values()) for (am in FilterMode.values()) {
                val c = Blocklist.checker(settings, bare().copy(blocklistMode = bm, aiFilterMode = am))
                val listApplies = listOn && bm != FilterMode.OFF
                val aiApplies = am == FilterMode.ON || (am == FilterMode.FOLLOW && aiOn)
                assertEquals("list $listOn/$bm", listApplies, c.blocks(bad))
                assertEquals("ai $aiOn/$am", aiApplies, c.blocks(ai))
            }
            // Followed, it is the one-argument checker.
            val same = Blocklist.checker(settings, bare())
            assertEquals(Blocklist.checker(settings).blocks(bad), same.blocks(bad))
            assertEquals(Blocklist.checker(settings).blocks(ai), same.blocks(ai))
        }
    }

    @Test fun aSyncThatNeverBlocksAddsWhatTheGlobalListBlocks() = runBlocking {
        catalogue()
        src.lists["p"] = mutableListOf(a, b1)
        dst.lists["t"] = mutableListOf()
        block("Blocked Band")
        val r = SyncEngine(env).run(job(blocklistMode = FilterMode.OFF))
        assertEquals(listOf("xa", "xb1"), dst.lists["t"]!!.map { it.id })
        assertEquals(0, r.blocked)
    }

    @Test fun aSyncThatAlwaysBlocksKeepsItOutEvenWithNothingInTheSettings() = runBlocking {
        // The list is Settings' own; "Always" with an empty one blocks nothing, and with entries blocks them (no global switch exists).
        catalogue()
        src.lists["p"] = mutableListOf(a, b1)
        dst.lists["t"] = mutableListOf()
        block("Blocked Band")
        val r = SyncEngine(env).run(job(blocklistMode = FilterMode.ON))
        assertEquals(listOf("xa"), dst.lists["t"]!!.map { it.id })
        assertEquals(1, r.blocked)
    }

    @Test fun aSyncThatAlwaysSkipsAiBlocksThemWithTheGlobalSwitchOff() = runBlocking {
        val ai = aiTrack()
        dst.catalogue += listOf(Track("xai", "Song", ai.artists), Track("xa", "Song A", listOf("Allowed")))
        src.lists["p"] = mutableListOf(ai, a)
        dst.lists["t"] = mutableListOf()
        assertFalse(env.store.data.settings.skipAiArtists)
        val r = SyncEngine(env).run(job(aiFilterMode = FilterMode.ON))
        assertEquals(listOf("xa"), dst.lists["t"]!!.map { it.id })
        assertEquals(1, r.blocked)
    }

    @Test fun theRunKeyFollowsTheSyncsOwnChoice() {
        block("Blocked Band")
        val engine = SyncEngine(env)
        val followed = engine.runKey(bare())
        val never = engine.runKey(bare().copy(blocklistMode = FilterMode.OFF))
        assertTrue(followed != never)
        // Never, with a list or without, is the same key an empty list gives.
        block()
        assertEquals(never, engine.runKey(bare()))
    }

    @Test fun generatedPlaylistsLeaveThemOut() = runBlocking {
        catalogue()
        block("Blocked Band")
        val r = AiMatch.match(env, dst, listOf(a, b1, Track("q", "Duet", listOf("Someone"))))
        assertEquals(listOf("xa"), r.found.map { it.id })
        // The blocked proposal is not even searched; the other is blocked by the name the service gives.
        assertFalse("Song B" in searched)
        assertEquals(2, r.blocked)
    }
}
