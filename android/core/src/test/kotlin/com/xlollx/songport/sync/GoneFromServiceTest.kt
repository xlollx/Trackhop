package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Playlists kept equal, and a song that leaves one of them ([GoneSongs]): taken out by the person it
 * leaves the others too; gone because its service no longer has it (a server's file deleted, a song
 * withdrawn) it stays on the others, said so, until the preview lets it go. In a two-way pair, in a
 * multi sync, and in one of Liked songs.
 */
class GoneFromServiceTest {
    private enum class Shape { PAIR, MULTI, LIKED }

    /** [catalogue] is what it has: a personal server's files ([server]), or a streaming service's songs, looked up one by one ([looksUp]). */
    private class Service(id: String, val server: Boolean) : MemoryService(id) {
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override val likesComeWhole = true
        override val listsEveryLike get() = true
        override val losesIds get() = server && answers
        /** A server without a way to ask for a song, as Kodi. */
        var answers = true
        var looksUp = false
        var down = false
        /** What a lookup fails with; [failsOn]: that of one song alone. */
        var code = 503
        var failsOn: String? = null
        val asked = ArrayList<String>()
        /** When it last looked at its files: a song not found before that is searched again. */
        var scanned = 1_000L
        override suspend fun lastScan(ctx: Env): Long? = if (server && answers) scanned else null
        override suspend fun likedCount(ctx: Env) = LikedCount(lists.getValue(MusicProvider.LIKED_ID).size)
        private fun has(id: String) = catalogue.any { it.id == id }
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? {
            if (!server || !answers) return null
            if (down) throw ProviderException("$serviceId: HTTP 503", code = 503)
            asked += ids
            return ids.filterNotTo(HashSet(), ::has)
        }
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return null
            asked += trackId
            if (down || trackId == failsOn) throw ProviderException("$serviceId: HTTP $code", code = code)
            return if (has(trackId)) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var shape: Shape
    private lateinit var a: Service
    private lateinit var x: Service
    /** The one whose songs go: "jellyfin" (a server by its id), or a streaming service. */
    private lateinit var m: Service
    private val list get() = if (shape == Shape.LIKED) MusicProvider.LIKED_ID else "mix"
    private val others get() = if (shape == Shape.PAIR) listOf(a) else listOf(a, x)
    private val size = 100
    private val all = (1..size).toList()

    private fun song(s: Service, n: Int, p: String = s.id) = Track("$p$n", "Song $n", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + n.toString().padStart(5, '0'))
    private fun ref(s: Service) = PlaylistRef(s.id, list, "Mix")
    private fun songs(s: Service) = s.lists[list]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun takeOut(s: Service, gone: List<Int>) { s.lists[list]!!.removeAll { it.title.removePrefix("Song ").toInt() in gone } }
    /** The songs go from [s] with their place in the playlist. */
    private fun lose(s: Service, gone: List<Int>) { takeOut(s, gone); s.catalogue.removeAll { it.title.removePrefix("Song ").toInt() in gone } }
    /** The half that reads [m]'s playlist. */
    private fun up(): SyncJob = if (shape == Shape.PAIR) env.store.job("ba")!! else Nway.members(env, env.store.data.groups.single()).single { it.playlist.provider == m.id }.up!!
    private fun sync(): List<SyncReport> = runBlocking {
        if (shape == Shape.PAIR) listOf("ba", "ab").map { engine.run(env.store.job(it)!!) } else Nway.run(env, engine, env.store.data.groups.single())
    }.onEach { assertTrue("$shape ${it.jobName}: ${it.error}", it.ok) }
    private fun said(r: List<SyncReport>) = r.flatMap { it.notes }.filter { it.startsWith("note_gone_from_service") }

    private fun each(server: Boolean, notOnServer: List<Int> = emptyList(), block: () -> Unit) {
        for (s in Shape.values()) {
            shape = s
            Features.build = true
            SigCache.clear()
            env = ContractEnv(); engine = SyncEngine(env)
            a = Service("gfa", false); x = Service("gfx", false); m = Service(if (server) "jellyfin" else "gfm", server)
            for (p in listOf(a, x, m)) p.catalogue += all.map { song(p, it) }
            m.catalogue.removeAll { it.title.removePrefix("Song ").toInt() in notOnServer }
            a.lists[list] = a.catalogue.toMutableList()
            x.lists[list] = x.catalogue.toMutableList()
            m.lists[list] = m.catalogue.toMutableList()
            Providers.testDoubles = listOf(a, x, m)
            if (s == Shape.PAIR) {
                env.store.upsertJob(SyncJob(id = "ab", name = "pair", source = ref(a), target = ref(m), linkedJobId = "ba", twoWayRemovals = true))
                env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = ref(m), target = ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true))
            } else Nway.create(env, "Mix", listOf(ref(a) to true, ref(x) to true, ref(m) to true))
            repeat(2) { sync() }
            for (o in others) assertEquals("$s", all, songs(o))
            m.asked.clear()
            block()
        }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false }

    private fun everywhere(expected: List<Int>, what: String = "") = others.forEach { assertEquals("$shape ${it.id} $what", expected, songs(it)) }

    @Test fun aSongNeverFoundOnTheServerStaysOnTheOthers() = each(true, notOnServer = listOf(7, 8)) {
        repeat(4) { val r = sync(); everywhere(all); assertEquals(0, r.sumOf { it.removed }); assertEquals(emptyList<String>(), said(r)) }
        assertEquals(all - listOf(7, 8), songs(m))
    }

    /** A disk that is not mounted. The half that writes there stops and says so, as before. */
    @Test fun aServerWhosePlaylistEmptiesRemovesNothing() = each(true) {
        val files = m.catalogue.toList()
        lose(m, all)
        fun some() = runBlocking { if (shape == Shape.PAIR) listOf("ba", "ab").map { engine.run(env.store.job(it)!!) } else Nway.run(env, engine, env.store.data.groups.single()) }
        repeat(3) { assertEquals(0, some().sumOf { it.removed }); everywhere(all) }
        if (shape != Shape.PAIR) assertEquals("nothing for the preview to let go", 0, inDoubt())
        // Mounted again: still nothing goes, whether that half stops or is run anyway.
        m.catalogue += files
        val down = if (shape == Shape.PAIR) "ab" else up().linkedJobId!!
        repeat(2) { env.store.confirmTargetShrink(down); assertEquals(0, some().sumOf { it.removed }); everywhere(all) }
    }

    private fun inDoubt() = Nway.inDoubt(env.store.data, Nway.members(env, env.store.data.groups.single()).single { it.playlist.provider == m.id })

    @Test fun songsWhoseFileIsGoneStayOnTheOthersAndComeBackWithIt() {
        for (gone in listOf(listOf(3, 40, 77), listOf(5))) for (newIds in listOf(false, true)) each(true) {
            val files = m.catalogue.filter { it.title.removePrefix("Song ").toInt() in gone }
            lose(m, gone)
            val first = sync()
            everywhere(all, "$gone")
            assertEquals("$shape", listOf("note_gone_from_service(${gone.size},jellyfin)"), said(first))
            assertEquals(gone.size, first.sumOf { it.heldBack })
            repeat(3) {
                val r = sync()
                everywhere(all, "$gone")
                assertEquals("said once", emptyList<String>(), said(r))
                assertEquals(0, r.sumOf { it.heldBack + it.removed })
                assertTrue("still there for the page", r.any { it.heldWhy == listOf("note_gone_from_service(${gone.size},jellyfin)") })
            }
            if (shape != Shape.PAIR) assertEquals(gone.size, inDoubt())
            // The files are back, under the ids they had or, after a scan, new ones.
            m.scanned = System.currentTimeMillis() + 1_000
            m.catalogue += if (newIds) gone.map { song(m, it, "new") } else files
            repeat(3) { sync(); everywhere(all, "$gone back") }
            assertEquals("$shape on the server again", all, songs(m))
            if (shape != Shape.PAIR) assertEquals(0, inDoubt())
            // Songs like any other: the person takes them out now.
            takeOut(m, gone)
            repeat(2) { sync() }
            everywhere(all - gone, "$gone taken out")
        }
    }

    @Test fun theBackBeforeAnyOtherRunIsNoRemovalEither() = each(true) {
        val files = m.catalogue.take(3)
        lose(m, listOf(1, 2, 3))
        sync()
        m.catalogue += files
        val r = sync()
        assertEquals(0, r.sumOf { it.removed })
        everywhere(all); assertEquals(all, songs(m))
    }

    @Test fun songsThePersonTakesOutOfTheServersPlaylistLeaveTheOthers() {
        for (gone in listOf(listOf(3, 40, 77), listOf(5))) each(true) {
            takeOut(m, gone)
            val r = sync()
            everywhere(all - gone)
            assertEquals(emptyList<String>(), said(r))
            assertEquals(all - gone, songs(m))
            repeat(2) { sync(); everywhere(all - gone); assertEquals(all - gone, songs(m)) }
        }
    }

    @Test fun aServerThatCannotSayHoldsThem() {
        for (gone in listOf(listOf(3, 40, 77), listOf(5))) for (never in listOf(true, false)) each(true) {
            if (never) m.answers = false else m.down = true
            takeOut(m, gone)
            repeat(2) {
                val r = sync()
                everywhere(all, "$gone")
                assertEquals(listOf("note_gone_from_service(${gone.size},jellyfin)"), said(r))
                assertEquals(gone.size, r.sumOf { it.heldBack })
                assertEquals("not put back over the person's hand", all - gone, songs(m))
            }
            // It answers again: still there, so the person took them out.
            if (!never) { m.down = false; repeat(2) { sync() }; everywhere(all - gone) }
        }
    }

    @Test fun thePreviewLetsThemGo() = each(true) {
        val gone = listOf(3, 40)
        lose(m, gone)
        repeat(2) { sync() }
        everywhere(all)
        val seen = runBlocking { engine.plan(up(), createTarget = false, interactive = true) }
        assertEquals(2, seen.toRemove.size)
        assertTrue(seen.removalsNeedConfirmation)
        assertTrue("${seen.notes}", "note_gone_from_service(2,jellyfin)" in seen.notes)
        env.store.confirmRemovals(up().id, seen.toRemove.map { it.id })
        repeat(2) { sync() }
        everywhere(all - gone)
        if (shape != Shape.PAIR) assertEquals(0, inDoubt())
    }

    @Test fun someGoneAndSomeTakenOutAreToldApart() = each(true) {
        lose(m, listOf(3, 40)); takeOut(m, listOf(50))
        repeat(2) { sync() }
        everywhere(all - 50)
    }

    // ------------------------------------------------------------ a streaming service that can be asked

    @Test fun aSongAStreamingServiceNoLongerHasStaysOnTheOthers() = each(false) {
        m.looksUp = true
        lose(m, listOf(3, 40))
        val first = sync()
        everywhere(all)
        assertEquals("$shape", listOf("note_gone_from_service(2,gfm)"), said(first))
        assertEquals("asked about the songs that left only", setOf("gfm3", "gfm40"), m.asked.toSet())
        m.asked.clear()
        repeat(2) { val r = sync(); everywhere(all); assertEquals(emptyList<String>(), said(r)) }
        assertEquals("known by now", emptyList<String>(), m.asked)
        val seen = runBlocking { engine.plan(up(), createTarget = false, interactive = true) }
        assertEquals(2, seen.toRemove.size)
        env.store.confirmRemovals(up().id, seen.toRemove.map { it.id })
        repeat(2) { sync() }
        everywhere(all - listOf(3, 40))
    }

    @Test fun aSongAStreamingServiceStillHasWasTakenOut() = each(false) {
        m.looksUp = true
        takeOut(m, listOf(3, 40))
        assertEquals(emptyList<String>(), said(sync()))
        sync()
        everywhere(all - listOf(3, 40))
    }

    @Test fun aStreamingServiceWithNoLookupGoesOnAsBefore() = each(false) {
        takeOut(m, listOf(3, 40))
        repeat(2) { sync() }
        everywhere(all - listOf(3, 40))
    }

    private fun notAsked(r: List<SyncReport>) = r.flatMap { it.notes }.filter { it.startsWith("note_gone_not_asked") }

    /** A limit or an outage at the very run: a question that failed is no answer. Nothing is removed, the run says so once, and the next one asks again. */
    @Test fun aLookupThatFailsRemovesNothing() {
        for (code in listOf(429, 503)) each(false) {
            m.looksUp = true; m.down = true; m.code = code
            lose(m, listOf(3, 40)); takeOut(m, listOf(60))
            for (run in 1..3) {
                m.asked.clear()
                val r = sync()
                everywhere(all, "HTTP $code, run $run")
                assertEquals(0, r.sumOf { it.removed + it.heldBack })
                // The likes have their own lookup, which waited already, and says so in the log.
                if (shape != Shape.LIKED) {
                    assertEquals(listOf("note_gone_not_asked(3,gfm)"), notAsked(r))
                    assertEquals("asked once, then no more", 1, m.asked.size)
                }
            }
            // It answers again: the withdrawn stay, the one taken out goes.
            m.down = false
            val r = sync()
            assertEquals(emptyList<String>(), notAsked(r))
            repeat(2) { sync() }
            everywhere(all - 60, "answered")
        }
    }

    /** A failure about one song alone: that one waits, the others are asked. */
    @Test fun aLookupThatFailsForOneSong() = each(false) {
        m.looksUp = true; m.failsOn = "gfm40"; m.code = 400
        takeOut(m, listOf(3, 40))
        repeat(2) { sync() }
        everywhere(all - 3)
        m.failsOn = null
        repeat(2) { sync() }
        everywhere(all - listOf(3, 40))
    }

    @Test fun manyAreAskedAboutAFewAtATime() = runBlocking {
        env = ContractEnv()
        val s = Service("gfs", false).apply { looksUp = true; catalogue += (1..70).map { song(this, it) } }
        val words = GoneSongs.ask(env, s, (1..70).map { "gfs$it" }) { false }
        assertEquals(GoneSongs.ASKED_PER_RUN, s.asked.size)
        assertEquals(20, words.values.count { it == GoneSongs.Word.LATER })
        val server = Service("jellyfin", true).apply { catalogue += (1..70).map { song(this, it) } }
        assertFalse(GoneSongs.Word.LATER in GoneSongs.ask(env, server, (1..120).map { "jellyfin$it" }) { false }.values)
        assertEquals(120, server.asked.size)
    }
}
