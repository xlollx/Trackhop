package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.ReviewDecisions
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Whole runs an independent review tried, two services in memory, invented songs. A playlist as 2.5.0 left it is
 * made here by letting a run link the pairs and then writing its saved matches back to revision 4 with
 * nothing to review ([asLeftBy250]): the matches of 2.5.0 were made by the names alone, which is what a
 * run of now still holds a pair by.
 */
class ReviewedRunsTest {
    /** A service whose search brings every song that shares a word of the title, and counts what it is asked. */
    private open class Shop(id: String) : MemoryService(id) {
        var searches = 0
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            searches++
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').any { w -> w in words } }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop
    private var was = false

    /** The song, and what the other playlist holds in its place: one song for the matching before, not surely one now. */
    private val pairs: Map<String, Pair<Track, Track>> = mapOf(
        "revisited" to (song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20") to song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21")),
        "piano" to (song("Paper Tide", "Veltro", "Low Tide Letters", "3:44") to song("Paper Tide (Piano Version)", "Veltro", "Low Tide Letters", "3:45")),
        "language" to (song("Undertow", "Lumenfall", "Glass Orchard", "4:02") to song("Undertow (Versione Italiana)", "Lumenfall", "Glass Orchard", "4:02")),
        "edition" to (song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:41") to song("Nightjar: Synthwave Edition", "Hollow Meridian", "Glass Orchard", "3:41")),
        "number" to (song("Lantern", "Tin Sparrow Parade", "Northern Idiom", "3:10") to song("Lantern 2", "Tin Sparrow Parade", "Northern Idiom", "3:10")),
        "words" to (song("Brine", "Ash Of A Crown", "Salinity", "3:30") to song("Brine Over Gravel", "Ash Of A Crown", "Salinity", "3:36")),
        // Another song of the album, told by a word and its place; the same where nothing gives the place.
        "sibling" to (song("Prima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:13").copy(trackNo = 2, discNo = 1) to song("Ultima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:14").copy(trackNo = 11)),
        "unplaced" to (song("Quiet Harbour Road", "Veltro", "Forbice Mixtape", "3:13") to song("Silent Harbour Road", "Veltro", "Forbice Mixtape", "3:14")),
        "file" to (song("06 Kestrel Road", "Ash Of A Crown", "Salinity", "3:30") to song("Kestrel Road", "Ash Of A Crown", "Salinity", "3:30")),
    )

    private fun on(s: MemoryService, t: Track) = t.copy(id = s.serviceId + "|" + t.title + "|" + t.artists.first())

    @Before fun setUp() {
        was = Features.build; Features.build = true
        SigCache.clear()
        env = ContractEnv()
        a = Shop("ova"); b = Shop("ovb")
        for (s in listOf(a, b)) { s.catalogue += pairs.values.flatMap { listOf(it.first, it.second) }.map { on(s, it) }; s.lists["p"] = ArrayList() }
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun titles(s: MemoryService, list: String = "p") = s.lists[list]!!.map { it.title + "|" + it.artists.first() }.sorted()
    private fun ref(s: MemoryService, list: String = "p") = PlaylistRef(s.serviceId, list, list)

    private fun fill(flip: Boolean = false, list: String = "p") {
        a.lists[list] = pairs.values.map { on(a, if (flip) it.second else it.first) }.toMutableList()
        b.lists[list] = pairs.values.map { on(b, if (flip) it.first else it.second) }.toMutableList()
        filled = titles(a, list) to titles(b, list)
    }

    private fun one(mirror: Boolean, id: String = "j", list: String = "p"): SyncJob =
        SyncJob(id, "One $id", ref(a, list), ref(b, list), mirrorRemovals = mirror).also { env.store.upsertJob(it) }

    private fun twoWay() {
        env.store.upsertJob(SyncJob("ab", "Pair", ref(a), ref(b), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob("ba", "Pair ↔", ref(b), ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true))
    }

    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { SyncEngine(env).run(env.store.job(it)!!) } }

    /** Every saved match as the engine of 2.5.0 saved it (revision 4), and no question open. */
    private fun asLeftBy250() = env.store.update { d ->
        d.copy(autoMatches = d.autoMatches.mapValues { (_, v) -> "4|" + v.substringAfter('|') }, reports = d.reports.map { it.copy(reviewTracks = emptyList()) })
    }

    private var filled: Pair<List<String>, List<String>> = emptyList<String>() to emptyList()

    /** Nothing moves on either side over three runs, counted from what [fill] put there. Answers the questions asked in each. */
    private fun stays(name: String, counted: Boolean = true, sync: () -> List<SyncReport>): List<Int> {
        val sides = filled
        return (1..3).map { n ->
            val r = sync()
            assertTrue("$name: $r", r.all { it.ok })
            assertEquals("$name, run $n: the source", sides.first, titles(a))
            assertEquals("$name, run $n: the target", sides.second, titles(b))
            // A multi sync's reports also count what goes into its own shared list, which is no playlist.
            if (counted) assertEquals("$name, run $n: added or removed", 0, r.sumOf { it.added + it.removed })
            r.sumOf { it.reviewTracks.size }
        }.also { println("RUNS|$name|questions in three runs: $it") }
    }

    // ------------------------------------------------------------------ 1. nothing leaves, nothing comes twice

    /**
     * Every way of syncing, both ways round, first with no state at all and then with the matches as 2.5.0
     * saved them: the playlists stay as they were filled, run after run.
     */
    @Test fun nothingMovesInAnyModeWithNoStateOrSavedBy250() {
        for (flip in listOf(false, true)) for (saved in listOf(false, true)) {
            val state = if (saved) "saved by 2.5.0" else "no state"
            for (mirror in listOf(true, false)) {
                tearDown(); setUp(); fill(flip); one(mirror)
                if (saved) { run("j"); asLeftBy250() }
                stays("$state, ${if (mirror) "Mirror" else "adds only"}, flip=$flip") { run("j") }
            }
            tearDown(); setUp(); fill(flip); twoWay()
            if (saved) { run("ab", "ba"); asLeftBy250() }
            stays("$state, two-way, flip=$flip") { run("ab", "ba") }
            tearDown(); setUp(); fill(flip)
            val g = Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true))
            if (saved) { runBlocking { Nway.run(env, SyncEngine(env), g) }; asLeftBy250() }
            stays("$state, kept equal, flip=$flip", counted = false) { runBlocking { Nway.run(env, SyncEngine(env), g) } }
            tearDown(); setUp(); fill(flip)
            fun item(s: MemoryService, m: NwayEdit.Mode) = NwayEdit.Item(s.serviceId, "p", "p", mode = m, asked = true)
            NwayEdit.create(env, NwayEdit.Draft("Copy", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
            if (saved) { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) }; asLeftBy250() }
            stays("$state, multi sync with an exact copy, flip=$flip", counted = false) { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } }
        }
    }

    /** Liked songs as the target, Mirror: first run with no state, then as 2.5.0 left it. */
    @Test fun likedSongsStayAsTheyAre() {
        for (flip in listOf(false, true)) {
            tearDown(); setUp()
            a.lists["p"] = pairs.values.map { on(a, if (flip) it.second else it.first) }.toMutableList()
            b.lists[MusicProvider.LIKED_ID] = pairs.values.map { on(b, if (flip) it.first else it.second) }.toMutableList()
            env.store.upsertJob(SyncJob("j", "Liked", ref(a), PlaylistRef("ovb", MusicProvider.LIKED_ID, "Liked"), mirrorRemovals = true))
            val before = b.lists[MusicProvider.LIKED_ID]!!.map { it.id }
            repeat(2) { val r = run("j").single(); assertTrue(r.toString(), r.ok); assertEquals(0, r.added + r.removed) }
            asLeftBy250()
            repeat(2) { val r = run("j").single(); assertTrue(r.toString(), r.ok); assertEquals(0, r.added + r.removed) }
            assertEquals(before, b.lists[MusicProvider.LIKED_ID]!!.map { it.id })
        }
    }

    /** The target emptied by hand: a Mirror puts back the very songs it had matched (as 2.5.0 would), never the other version beside them. */
    @Test fun aTargetEmptiedByHandGetsItsOwnSongsBack() {
        fill(); one(mirror = true); run("j"); asLeftBy250()
        val held = b.lists["p"]!!.map { it.id }.sorted()
        b.lists["p"]!!.clear()
        val r = run("j").single()
        println("RUNS|emptied by hand|ok=${r.ok} error=${r.error} added=${r.added} notes=${r.notes}")
        run("j")
        assertEquals("one entry for each song", pairs.size, b.lists["p"]!!.size)
        assertEquals(held, b.lists["p"]!!.map { it.id }.sorted())
    }

    /**
     * The source holds both versions, the target one: nothing leaves, nothing comes twice, in every mode. The
     * missing one is added, but for two songs that are one name to the engine once their brackets are dropped
     * ("(Piano Version)", "(Versione Italiana)"): they share the track, as they did in 2.5.0.
     */
    @Test fun aSourceWithBothVersions() {
        for (mode in listOf("mirror", "adds", "twoway")) for (saved in listOf(false, true)) {
            tearDown(); setUp()
            a.lists["p"] = pairs.values.flatMap { listOf(on(a, it.first), on(a, it.second)) }.toMutableList()
            b.lists["p"] = pairs.values.map { on(b, it.second) }.toMutableList()
            val ids = if (mode == "twoway") { twoWay(); arrayOf("ab", "ba") } else { one(mode == "mirror"); arrayOf("j") }
            val source = titles(a)
            run(*ids); if (saved) asLeftBy250()
            repeat(2) { run(*ids) }
            assertEquals("$mode saved=$saved: the source", source, titles(a))
            assertEquals("$mode saved=$saved: no entry twice", titles(b).size, titles(b).toSet().size)
            assertTrue("$mode saved=$saved: nothing left the target", titles(b).containsAll(pairs.values.map { it.second.title + "|" + it.second.artists.first() }))
            assertEquals("$mode saved=$saved: what the target still lacks", listOf("Paper Tide|Veltro", "Undertow|Lumenfall"), source - titles(b).toSet())
        }
    }

    /** The target holds both versions, the source one. A sync that only adds, and a two-way pair, take nothing off. */
    @Test fun aTargetWithBothVersions() {
        for (mode in listOf("adds", "twoway")) {
            tearDown(); setUp()
            a.lists["p"] = pairs.values.map { on(a, it.first) }.toMutableList()
            b.lists["p"] = pairs.values.flatMap { listOf(on(b, it.second), on(b, it.first)) }.toMutableList()
            val ids = if (mode == "twoway") { twoWay(); arrayOf("ab", "ba") } else { one(false); arrayOf("j") }
            val target = titles(b)
            repeat(3) { run(*ids) }
            assertEquals("$mode: the target", target, titles(b))
            val own = pairs.values.map { it.first.title + "|" + it.first.artists.first() }
            assertTrue("$mode: nothing left the source", titles(a).containsAll(own))
            assertEquals("$mode: no entry twice", titles(a).size, titles(a).toSet().size)
            if (mode == "adds") assertEquals(own.sorted(), titles(a))
            println("RUNS|target with both, $mode|not copied back to the source: ${target - titles(a).toSet()}")
        }
    }

    /** Two songs of the source lean on one track of the target: it stays, each is asked or gets its own, nothing leaves. */
    @Test fun twoSongsOfTheSourceLeanOnOneTrack() {
        val plain = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20")
        val one = song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21"); val two = song("Slow Antidote (Piano Version)", "Marrowbrook", "Thin Weather", "3:19")
        for (catalogueHasThem in listOf(false, true)) for (mirror in listOf(true, false)) {
            tearDown(); setUp()
            a.catalogue.clear(); b.catalogue.clear()
            a.catalogue += listOf(on(a, one), on(a, two)); b.catalogue += on(b, plain)
            if (catalogueHasThem) b.catalogue += listOf(on(b, one), on(b, two))
            a.lists["p"] = mutableListOf(on(a, one), on(a, two)); b.lists["p"] = mutableListOf(on(b, plain))
            one(mirror)
            val reports = (1..3).map { run("j").single() }
            println("RUNS|two lean on one, catalogue has them=$catalogueHasThem mirror=$mirror|target ${titles(b)} questions ${reports.map { it.reviewTracks.size }} removed ${reports.sumOf { it.removed }}")
            assertTrue("the track both leaned on stays", on(b, plain).id in b.lists["p"]!!.map { it.id })
            assertEquals("no entry twice", b.lists["p"]!!.size, b.lists["p"]!!.map { it.id }.toSet().size)
            assertEquals(0, reports.sumOf { it.removed })
        }
    }

    /** A pair the person refused ("Remove" in the review): gone from the target, and not made again by a later run. */
    @Test fun aPairRefusedStaysRefused() {
        fill(); one(mirror = true); val r = run("j").single()
        val review = r.reviewTracks.first()
        runBlocking { SyncEngine(env).discardMatches(env.store.job("j")!!, r.id, listOf(review)) }
        val after = titles(b)
        assertFalse(review.chosen.id in b.lists["p"]!!.map { it.id })
        repeat(3) { run("j") }
        assertEquals(after, titles(b))
    }

    // ------------------------------------------------------------------ another recording on a home server

    private fun homeServer() = object : Shop("jellyfin") {
        override val searchesTitleOnly: Boolean get() = true
        override val scoresAllOfArtist: Boolean get() = true
        override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = catalogue.filter { Matcher.isBy(names, it) }
    }

    /** A personal server that has only the live album, or a 12" version, does not get that take for the studio song. */
    @Test fun aLiveAlbumsTakeIsNotAddedForTheStudioSong() {
        val server = homeServer(); server.lists["t"] = ArrayList()
        Providers.testDoubles = listOf(a, server)
        val studio = song("Kestrels", "Ash Of A Crown", "Salinity Blue", "3:55", "s1"); val twelve = song("Paper Tide", "Marrowbrook", "Thin Weather", "3:20", "s2")
        server.catalogue += listOf(song("Kestrels", "Ash Of A Crown", "Salinity Blue (Live)", "6:11", "live"), song("Paper Tide (12\" Version)", "Marrowbrook", "Thin Weather", "7:20", "twelve"))
        a.lists["p"] = mutableListOf(studio, twelve)
        env.store.upsertJob(SyncJob("j", "Home", ref(a), PlaylistRef("jellyfin", "t", "t"), mirrorRemovals = true))
        val r = run("j").single()
        assertEquals(emptyList<String>(), server.lists["t"]!!.map { it.id })
        assertEquals(setOf("s1", "s2"), r.unmatchedTracks.map { it.id }.toSet())
        // The matching before took neither.
        assertEquals(null, com.xlollx.songport.sync.RuleChanges.before(studio, server.catalogue, Matcher.SERVER_POLICY))
        assertEquals(null, com.xlollx.songport.sync.RuleChanges.before(twelve, server.catalogue, Matcher.SERVER_POLICY))
    }

    // ------------------------------------------------------------------ 4. the answers

    /** Every pair is asked about but the one that differs by a file's number alone: that is the song. */
    private fun askedOnce(): SyncReport { fill(); one(mirror = false); return run("j").single().also { assertEquals(pairs.keys - "file", pairs.filterValues { p -> it.reviewTracks.any { r -> r.source.title == p.first.title } }.keys) } }

    /** A configuration file older than the answer, brought in after it, does not make the two one song again; a newer choice does. */
    @Test fun anOlderFileDoesNotUndoTwoSongs() {
        val r = askedOnce()
        val file = ConfigBackup.export(env, "test")
        val told = r.reviewTracks.first()
        SyncEngine(env).twoSongs(env.store.job("j")!!, listOf(told))
        assertEquals(null, env.store.cachedMatch("ova", told.source.id, "ovb"))
        ConfigBackup.import(env, ConfigBackup.read(file))
        assertTrue("the answer is still in the store", env.store.areTwoSongs("ova", told.source.id, "ovb", told.chosen.id))
        assertEquals("the match it took away stays away", null, env.store.cachedMatch("ova", told.source.id, "ovb"))
        val reports = (1..2).map { run("j").single() }
        assertEquals("the source's own song is added", 1, reports.sumOf { it.added })
        assertTrue(on(b, told.source).id in b.lists["p"]!!.map { it.id })
        assertTrue(reports.all { r -> r.reviewTracks.none { it.source.id == told.source.id } })
        // "Looks right" said since is the newer word.
        env.store.recordDecisions(mapOf(FileStore.cacheKey("ova", told.source.id, "ovb") to ReviewDecision(DecisionKind.KEEP, told.chosen.id, System.currentTimeMillis() + 60_000)))
        assertFalse(env.store.areTwoSongs("ova", told.source.id, "ovb", told.chosen.id))
        ConfigBackup.import(env, ConfigBackup.read(ConfigBackup.export(env, "test")))
        assertEquals("the older answer goes", 0, env.store.data.twoSongs.size)
    }

    /** "Looks right" said earlier on one's own server comes back in the exchange and does not undo "Two different songs" said since on the phone. */
    @Test fun anOlderLooksRightFromTheServerDoesNotUndoTwoSongs() {
        val r = askedOnce()
        val told = r.reviewTracks.first()
        val key = FileStore.cacheKey("ova", told.source.id, "ovb")
        // The answer is not among what the phone sends to its server.
        SyncEngine(env).twoSongs(env.store.job("j")!!, listOf(told))
        assertFalse(told.source.id in ReviewDecisions.ofSync(env.store.data, env.store.job("j")!!))
        // What the server holds for the same sync, said there a day before.
        val taken = ReviewDecisions.apply(env.store, "j", mapOf(told.source.id to ReviewDecision(DecisionKind.KEEP, told.chosen.id, System.currentTimeMillis() - 86_400_000)))
        assertEquals(0, taken)
        assertEquals(null, env.store.data.matchCache[key])
        assertTrue(env.store.areTwoSongs("ova", told.source.id, "ovb", told.chosen.id))
        val reports = (1..2).map { run("j").single() }
        assertEquals("the source's own song is added", 1, reports.sumOf { it.added })
        assertTrue(on(b, told.source).id in b.lists["p"]!!.map { it.id })
        // Said there after it, it is the newer word and is taken.
        assertEquals(1, ReviewDecisions.apply(env.store, "j", mapOf(told.source.id to ReviewDecision(DecisionKind.KEEP, told.chosen.id, System.currentTimeMillis() + 60_000))))
        assertFalse(env.store.areTwoSongs("ova", told.source.id, "ovb", told.chosen.id))
        assertTrue("not asked again", reports.all { r -> r.reviewTracks.none { it.source.id == told.source.id } })
    }

    /**
     * The answer is for the two services: said in the review of a sync that only adds, it reaches the playlist that a
     * Mirror fills too. That one is named before it is given ([SyncEngine.copiesBetween]), whichever sync is reviewed.
     */
    @Test fun anExactCopyTheAnswerReachesIsNamedBeforeIt() {
        fill(); fill(list = "q")
        one(mirror = false, id = "adds", list = "p"); one(mirror = true, id = "mirror", list = "q")
        val m = run("mirror").single(); val r = run("adds").single()
        val told = r.reviewTracks.first { it.source.title == "Slow Antidote" }
        assertTrue("the Mirror asked about it too", m.reviewTracks.any { it.source.id == told.source.id })
        fun named() = SyncEngine(env).copiesBetween(env.store.job("adds")!!).map { it.id }.toSet()
        assertEquals(setOf("mirror"), named())
        // The other way round between the two services too; not one that keeps everything, nor one between other services.
        env.store.upsertJob(SyncJob("back", "Back", ref(b, "z"), ref(a, "z"), mirrorRemovals = true)); env.store.upsertJob(SyncJob("old", "Old", ref(a, "y"), ref(b, "y"), mirrorRemovals = true, archive = true))
        env.store.upsertJob(SyncJob("else", "Else", ref(a, "x"), PlaylistRef("csv", "x", "x"), mirrorRemovals = true))
        assertEquals(setOf("mirror", "back"), named())
        SyncEngine(env).twoSongs(env.store.job("adds")!!, listOf(told))
        assertTrue("its question is gone, unanswered there", env.store.report(m.id)!!.reviewTracks.none { it.source.id == told.source.id })
        val removed = (1..2).sumOf { run("mirror").single().removed }
        assertFalse("the other version left the Mirror's playlist", told.chosen.id in b.lists["q"]!!.map { it.id })
        assertTrue(on(b, told.source).id in b.lists["q"]!!.map { it.id })
        assertEquals(1, removed)
    }

    /** "Keep them all" is "Looks right" for each: the person's own choice from then on, sent to their server like any other, never asked again. */
    @Test fun keepThemAllIsLooksRightForEach() {
        fill(); one(mirror = true); val r = run("j").single()
        val why = r.reviewTracks.associateWith { com.xlollx.songport.sync.MatchExplain.ofReview(env.store.data, env.store.job("j")!!, it, SyncEngine(env).matchPolicy(env.store.job("j")!!)) }
        val gathered = com.xlollx.songport.sync.MatchExplain.gathered(why)
        println("RUNS|keep them all|${r.reviewTracks.size} questions, ${gathered.size} in the one line: ${gathered.map { it.source.title + " / " + it.chosen.title + " " + why.getValue(it).map { n -> n.reason } }}")
        assertTrue(gathered.any { com.xlollx.songport.sync.MatchExplain.Reason.OTHER_PIECE in why.getValue(it).map { n -> n.reason } })
        SyncEngine(env).confirmMatches(r.id, gathered)
        assertEquals(gathered.map { it.source.id }.toSet(), ReviewDecisions.ofSync(env.store.data, env.store.job("j")!!).filterValues { it.kind == DecisionKind.KEEP }.keys)
        assertEquals(r.reviewTracks.size - gathered.size, run("j").single().reviewTracks.size)
    }

    /** The playlist holds the song the search brought under another id: the review names the entry held, and the answer is about it. */
    @Test fun twoSongsIsSaidOfTheEntryThePlaylistHolds() {
        a.catalogue.clear(); b.catalogue.clear()
        val s = on(a, song("Brine", "Ash Of A Crown", "Salinity", "3:30"))
        val held = song("Brine (Over Gravel)", "Ash Of A Crown", "Salinity", "3:44", "album-edition"); val single = song("Brine (Over Gravel)", "Ash Of A Crown", "Salinity", "3:44", "single-edition")
        b.catalogue += listOf(single, held)
        a.lists["p"] = mutableListOf(s); b.lists["p"] = mutableListOf(held)
        one(mirror = true)
        val r = run("j").single()
        println("RUNS|another id|asked about ${r.reviewTracks.map { it.chosen.id }} saved ${env.store.cachedMatch("ova", s.id, "ovb")}")
        val told = r.reviewTracks.single()
        assertEquals("album-edition", told.chosen.id)
        assertEquals("album-edition", env.store.cachedMatch("ova", s.id, "ovb"))
        SyncEngine(env).twoSongs(env.store.job("j")!!, listOf(told))
        val later = (1..2).map { run("j").single() }
        assertEquals("not one song any more", null, env.store.cachedMatch("ova", s.id, "ovb"))
        assertEquals("nor by its other id: the exact copy lets it go", emptyList<String>(), b.lists["p"]!!.map { it.id })
        assertEquals(listOf(s.id), later.last().unmatchedTracks.map { it.id })
        assertEquals("and no question left", 0, later.sumOf { it.reviewTracks.size })
    }

    /** Going back to 2.5.0 after the answer took effect: its store forgets the pair, and nothing moves for it, there or after updating again. */
    @Test fun withoutTheAnswerNothingMovesOnceItTookEffect() {
        for (mode in listOf("mirror", "adds", "twoway")) {
            tearDown(); setUp(); fill()
            val ids = if (mode == "twoway") { twoWay(); arrayOf("ab", "ba") } else { one(mode == "mirror"); arrayOf("j") }
            run(*ids)
            for (r in env.store.data.reports.filter { it.reviewTracks.isNotEmpty() }) SyncEngine(env).twoSongs(env.store.job(r.jobId)!!, r.reviewTracks)
            repeat(3) { run(*ids) }
            val sides = titles(a) to titles(b)
            env.store.update { it.copy(twoSongs = emptyMap()) }
            val reports = (1..2).flatMap { run(*ids) }
            assertEquals("$mode: nothing moves", sides, titles(a) to titles(b))
            println("RUNS|answer forgotten, $mode|questions ${reports.sumOf { it.reviewTracks.size }} target ${titles(b).size} songs")
        }
    }

    /** An id that holds the key's own separator: the search is told all the same. */
    @Test fun anIdWithTheSeparatorInIt() {
        env.store.putTwoSongs("ova", "ovb", listOf("x | 1" to "y"))
        assertTrue(env.store.areTwoSongs("ova", "x | 1", "ovb", "y"))
        assertEquals(setOf("y"), env.store.notTheSong("ova", "x | 1", "ovb"))
        assertEquals(setOf("x | 1"), env.store.notTheSong("ovb", "y", "ova"))
        env.store.putTwoSongs("ova", "ovb", listOf("x1" to "y1"))
        assertEquals(setOf("y1"), env.store.notTheSong("ova", "x1", "ovb"))
    }

    // ------------------------------------------------------------------ 5. cost

    /** A song whose only candidate the rules now refuse costs the whole chain of searches, once; then it is a miss for a month. */
    @Test fun whatARefusedCandidateCostsInSearches() {
        a.catalogue.clear(); b.catalogue.clear()
        val taken = on(a, song("Salt Road", "Ash Of A Crown", "Salinity", "3:30")); val refused = on(a, song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20"))
        b.catalogue += listOf(on(b, song("Salt Road", "Ash Of A Crown", "Salinity", "3:30")), on(b, song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21")))
        b.lists["p"] = ArrayList()
        a.lists["p"] = mutableListOf(taken); one(mirror = false); run("j")
        val forTaken = b.searches
        a.lists["p"] = mutableListOf(taken, refused); run("j")
        val forRefused = b.searches - forTaken
        run("j")
        println("RUNS|cost|searches for a song taken: $forTaken, for one whose only candidate is refused: $forRefused, on the run after: ${b.searches - forTaken - forRefused}")
        assertEquals(1, forTaken)
        assertTrue(forRefused >= 1)
        assertEquals("a miss is remembered", forTaken + forRefused, b.searches)
    }

    /** Every song 2.5.0 remembered as not found is searched once more by the first run after the update. */
    @Test fun theMissesOf250AreSearchedAgainOnce() {
        a.catalogue.clear(); b.catalogue.clear()
        a.lists["p"] = (1..40).map { on(a, song("Nowhere Song $it", "Marrowbrook", "Thin Weather", "3:20")) }.toMutableList(); b.lists["p"] = ArrayList()
        one(mirror = false); run("j")
        val first = b.searches
        run("j"); assertEquals("remembered as misses", first, b.searches)
        env.store.update { it.copy(missRevision = 4) }
        run("j")
        println("RUNS|cost|40 songs not found: ${first} searches at first, 0 on the next run, ${b.searches - first} again once the misses are those of revision 4")
        assertEquals(first * 2, b.searches)
    }

    /** 5,000 songs matched by 2.5.0, all still there: no search, and the time of a run. */
    @Test fun fiveThousandSavedMatchesAskNothingOfTheService() {
        a.catalogue.clear(); b.catalogue.clear()
        val words = listOf("amber", "brine", "cinder", "dune", "ember", "fathom", "gale", "harbour", "inlet", "juniper", "kelp", "lantern", "moss", "nettle", "orchard", "pewter", "quarry", "rook", "sorrel", "tern")
        fun title(i: Int) = "${words[i % 20]} ${words[(i / 20) % 20]} ${words[(i / 400) % 20]} $i"
        val n = 5_000
        a.lists["p"] = (0 until n).map { Track("a$it", title(it), listOf("Band ${it % 97}"), "Album ${it % 211}", 180_000L + it) }.toMutableList()
        // Every tenth is on the target in another version, by the names alone.
        b.lists["p"] = (0 until n).map { Track("b$it", if (it % 10 == 0) title(it) + " (Revisited)" else title(it), listOf("Band ${it % 97}"), "Album ${it % 211}", 180_000L + it) }.toMutableList()
        b.catalogue += b.lists["p"]!!
        env.store.putMatches((0 until n).associate { FileStore.cacheKey("ova", "a$it", "ovb") to "b$it" }, auto = true)
        env.store.update { d -> d.copy(autoMatches = d.autoMatches.mapValues { (_, v) -> "4|" + v.substringAfter('|') }) }
        one(mirror = true)
        val t0 = System.nanoTime(); val first = run("j").single(); val t1 = System.nanoTime(); val second = run("j").single(); val t2 = System.nanoTime()
        println("RUNS|cost|5,000 saved matches: searches ${b.searches}; first run ${(t1 - t0) / 1_000_000} ms asked ${first.reviewTracks.size}; second run ${(t2 - t1) / 1_000_000} ms asked ${second.reviewTracks.size}; added ${first.added + second.added} removed ${first.removed + second.removed}")
        assertEquals(0, b.searches)
        assertEquals(0, first.added + first.removed + second.added + second.removed)
        assertEquals(n / 10, first.reviewTracks.size)
    }

    /** 5,000 songs against a playlist of 5,000 with no saved match: what the names alone cost before, and what the two readings cost now. */
    @Test fun fiveThousandAgainstFiveThousandInTheIndex() {
        val stems = listOf("amber", "brine", "cinder", "dune", "ember", "fathom", "gale", "harbour", "inlet", "juniper", "kelp", "lantern", "moss", "nettle", "orchard", "pewter", "quarry", "rook", "sorrel", "tern")
        // 400 words: each is in some 40 of the 5,000 titles.
        val words = stems.flatMap { x -> stems.map { y -> x + y.take(3) } }
        fun title(i: Int) = "${words[(i * 7) % 400]} ${words[(i * 13 + 5) % 400]} ${words[(i * 29 + 11) % 400]}"
        val n = 5_000
        val there = (0 until n).map { Track("b$it", title(it) + if (it % 2 == 0) " (Revisited)" else "", listOf("Band ${it % 97}"), "Album ${it % 211}", 180_000L + it * 7_000L) }
        val wanted = (0 until n).map { Track("a$it", title(it + 13), listOf("Band ${(it + 5) % 97}"), "Album ${it % 211}", 181_000L + it * 7_000L) }
        val index = Matcher.TrackIndex(there)
        fun time(f: (Track) -> Any?): Long { val t = System.nanoTime(); wanted.take(1000).forEach { f(it) }; return (System.nanoTime() - t) / 1_000_000 }
        time { index.before(it) }; time { index.either(it) }
        val old = time { index.before(it) }; val now = time { index.either(it) }
        println("RUNS|cost|index, 1,000 of 5,000 songs, none of them on a playlist of 5,000 that shares their words: by the names alone $old ms, as a run asks now $now ms")
    }
}
