package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What a service answers is not what it lists: a song it took is listed hours later, or never; one it
 * removed is still there. With two ways, a song of Trackhop's own that is not listed must not be taken
 * for one the user removed (it would leave every playlist, the one the user added it to included), nor
 * one that did not go for one the user added (it would come back everywhere). Each in a classic
 * two-way pair and in a multi sync.
 */
class NotListedYetTest {
    /** [late]: what it adds is not listed, nor counted, until [show]. [stuck]: it answers a removal and keeps the song. */
    private class Slow(id: String) : MemoryService(id) {
        var late = false
        var stuck = false
        /** Says it holds the song already, which its listing leaves out. */
        var saysPresent = false
        /** Lists what it adds under another id. */
        var ownIds = false
        val waiting = ArrayList<Track>()
        var reads = 0
        /** The read that fails, counted from now. */
        var failingRead = -1
        fun show() { lists["mix"]!! += waiting; waiting.clear() }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            reads++
            if (failingRead-- == 0) throw ProviderException("$serviceId: not now")
            return super.tracks(ctx, playlistId)
        }
        override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
            if (saysPresent) return tracks.mapTo(HashSet()) { it.id }
            return super.addTracksReportingPresent(ctx, playlistId, tracks)
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            when {
                late -> { addCalls++; waiting += tracks }
                ownIds -> super.addTracks(ctx, playlistId, tracks.map { it.copy(id = "own-" + it.id) })
                else -> super.addTracks(ctx, playlistId, tracks)
            }
        }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { if (!stuck) super.removeTracks(ctx, playlistId, tracks) }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = Slow("nya")
    private val m = Slow("nym")
    private val x = Slow("nyx")
    private var multi = false

    private fun ref(s: MemoryService) = PlaylistRef(s.id, "mix", "mix")
    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song $n" }
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun add(s: MemoryService, n: Int) { s.lists["mix"]!! += song(s, n) }
    private fun remove(s: MemoryService, n: Int) { s.lists["mix"]!!.removeAll { it.title == "Song $n" } }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        for ((s, p) in listOf(a to "a", m to "m", x to "x")) s.catalogue += (1..30).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + it.toString().padStart(5, '0')) }
        Providers.testDoubles = listOf(a, m, x)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun run(): List<SyncReport> = runBlocking {
        if (multi) Nway.run(env, engine, env.store.data.groups.single()) else listOf("back", "there").map { engine.run(env.store.job(it)!!) }
    }
    private fun sync() = run().onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    /** [block] with [a] and [m] kept equal, eight songs on both and one whole run done: as a classic pair, then as a multi sync that an exact copy follows too. */
    private fun each(block: (what: String) -> Unit) {
        for (kind in listOf("pair", "multi sync")) {
            multi = kind == "multi sync"
            env = ContractEnv(); engine = SyncEngine(env)
            for (s in listOf(a, m, x)) {
                s.lists["mix"] = if (s === x) ArrayList() else (1..8).map { song(s, it) }.toMutableList()
                s.late = false; s.stuck = false; s.saysPresent = false; s.ownIds = false; s.failingRead = -1; s.waiting.clear(); s.addCalls = 0
            }
            if (multi) {
                Nway.create(env, "Mix", listOf(ref(a) to true, ref(m) to true, ref(x) to false)).let { g ->
                    Nway.setKeepMine(env, Nway.members(env, g).single { it.playlist.provider == x.id }, false, asked = true)
                }
            } else {
                env.store.upsertJob(SyncJob(id = "there", name = "pair", source = ref(a), target = ref(m), linkedJobId = "back", twoWayRemovals = true))
                env.store.upsertJob(SyncJob(id = "back", name = "pair ↔", source = ref(m), target = ref(a), linkedJobId = "there", twoWayRemovals = true, twin = true))
            }
            sync()
            block(kind)
        }
    }

    private fun hub() = SharedGroups.listing(env, env.store.data.groups.single()).map { it.title.removePrefix("Song ").toInt() }.sorted()
    private val nine = (1..9).toList()

    // ------------------------------------------------------------ added, not listed

    @Test fun aSongAddedAndNotListedIsNotRemoved() = each { what ->
        m.late = true
        add(a, 9)
        sync()
        assertEquals(1, m.addCalls)
        repeat(4) {
            sync()
            assertEquals("$what: the user's own playlist", nine, songs(a))
            if (multi) { assertEquals(nine, hub()); assertEquals(nine, songs(x)) }
        }
        assertEquals("$what: not added on every run", 1, m.addCalls)
        // Listed at last, it is a song like the others: removed there, it leaves the others too.
        m.show()
        sync()
        assertEquals(nine, songs(a)); assertEquals(nine, songs(m))
        remove(m, 9)
        repeat(2) { sync() }
        assertEquals(what, (1..8).toList(), songs(a))
        if (multi) assertEquals((1..8).toList(), songs(x))
        // And added again, it goes there again: what was once not shown is not remembered for that.
        m.late = false
        add(a, 9)
        repeat(2) { sync() }
        assertEquals(what, nine, songs(m)); assertEquals(what, nine, songs(a))
    }

    /** The user takes out at once what Trackhop has just put there: it was listed right after it was added, so that is a removal. */
    @Test fun aSongAddedAndTakenOutBeforeTheNextRunIsRemoved() = each { what ->
        add(a, 9)
        sync()
        remove(m, 9); remove(m, 2)
        repeat(2) { sync() }
        assertEquals(what, listOf(1, 3, 4, 5, 6, 7, 8), songs(a))
        assertEquals(listOf(1, 3, 4, 5, 6, 7, 8), songs(m))
    }

    /** The playlist cannot be read right after it was written: nothing is known, so nothing is removed until it has been listed. */
    @Test fun notReadAfterWriting() = each { what ->
        m.late = true
        add(a, 9)
        // Read by the way back, by the way there, then after writing.
        m.failingRead = 2
        sync()
        assertTrue("$what: it was asked", m.failingRead < 0)
        repeat(3) { sync(); assertEquals(what, nine, songs(a)) }
    }

    /** The service says it holds the song already and does not list it (Amazon Music's DUPLICATE_TRACK). */
    @Test fun aSongTheServiceSaysItHoldsAndDoesNotList() = each { what ->
        m.saysPresent = true
        add(a, 9)
        repeat(4) { sync(); assertEquals(what, nine, songs(a)) }
        // Kept for a month as present, then asked again: still no removal.
        env.store.update { it.copy(presentUnlisted = emptyMap()) }
        repeat(3) { sync(); assertEquals(what, nine, songs(a)) }
    }

    /** Never listed, a month later it is tried once more: the service may not have taken it at all. */
    @Test fun aSongNeverListedIsTriedAgainAMonthLater() = each { what ->
        m.late = true
        add(a, 9)
        repeat(3) { sync() }
        assertEquals(1, m.addCalls)
        m.late = false; m.waiting.clear()
        env.store.update { it.copy(presentUnlisted = emptyMap()) }
        sync()
        assertEquals("$what: there now", nine, songs(m)); assertEquals(nine, songs(a))
        remove(m, 9)
        repeat(2) { sync() }
        assertEquals((1..8).toList(), songs(a))
    }

    /** The states 2.4.6 wrote do not say what was never listed: what its last run added is not taken for removed. */
    @Test fun aStateOfBefore() = each { what ->
        m.late = true
        add(a, 9)
        sync()
        env.store.update { d -> d.copy(pairStates = d.pairStates.mapValues { it.value.copy(unseen = emptyMap()) }) }
        repeat(3) { sync(); assertEquals(what, nine, songs(a)) }
        m.show()
        sync()
        remove(m, 9)
        repeat(2) { sync() }
        assertEquals((1..8).toList(), songs(a))
    }

    /** A state as 2.4.7 wrote it says the same thing in the same words: the song is not removed, and is tried again a month later. */
    @Test fun aStateOf247() = each { what ->
        m.late = true
        add(a, 9)
        // The second run is the one that notes for how long it is not tried again.
        repeat(2) { sync() }
        env.store.update { d ->
            d.copy(listingGaps = emptyMap(), pairStates = d.pairStates.mapValues { (_, st) ->
                fun ids(l: Iterable<String>) = l.joinToString(",", "[", "]") { "\"$it\"" }
                val text = """{"a":"${st.a}","b":"${st.b}","links":{${st.links.entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }}},"at":${st.at},"unseen":{${st.unseen.entries.joinToString(",") { "\"${it.key}\":${ids(it.value)}" }}}}"""
                kotlinx.serialization.json.Json.decodeFromString(com.xlollx.songport.data.PairState.serializer(), text)
            })
        }
        assertTrue(env.store.data.pairStates.values.any { st -> st.unseen.values.any { "m9" in it } })
        repeat(3) { sync(); assertEquals(what, nine, songs(a)); if (multi) assertEquals(nine, songs(x)) }
        assertEquals("$what: not on every run", 1, m.addCalls)
        m.late = false; m.waiting.clear()
        env.store.update { it.copy(presentUnlisted = emptyMap()) }
        sync()
        assertEquals("$what: there now", nine, songs(m)); assertEquals(nine, songs(a))
    }

    /** The service lists what it added under an id of its own: that is the song, and removed there it leaves the others. */
    @Test fun aSongListedUnderAnotherId() = each { what ->
        m.ownIds = true
        add(a, 9)
        repeat(3) { sync(); assertEquals(what, nine, songs(a)); assertEquals(what, nine, songs(m)) }
        remove(m, 9)
        repeat(2) { sync() }
        assertEquals(what, (1..8).toList(), songs(a))
    }

    // ------------------------------------------------------------ removed, still listed

    @Test fun aSongTheServiceDoesNotLetGoDoesNotComeBack() = each { what ->
        m.stuck = true
        remove(a, 3)
        repeat(4) {
            sync()
            assertEquals("$what: it stays removed", listOf(1, 2, 4, 5, 6, 7, 8), songs(a))
            if (multi) { assertFalse(3 in hub()); assertFalse(3 in songs(x)) }
        }
        assertTrue(3 in songs(m))
        // It goes at last, and the user puts it back there: that is a song added.
        m.stuck = false
        remove(m, 3)
        sync()
        add(m, 3)
        repeat(2) { sync() }
        assertEquals(what, (1..8).toList(), songs(a))
    }

    /** Undone from the report: the song is the user's again, although the service still listed it after the removal. */
    @Test fun aRemovalUndoneWhileItIsStillListed() = each { what ->
        m.stuck = true
        remove(a, 3)
        val report = run().last { r -> r.removedTracks.any { it.id == "m3" } }
        m.stuck = false
        remove(m, 3)
        runBlocking { engine.restoreRemoved(env.store.job(report.jobId)!!, report) }
        repeat(2) { sync() }
        assertEquals(what, (1..8).toList(), songs(a)); assertEquals(what, (1..8).toList(), songs(m))
    }

    /** A removal that went through is over: put back there before the next run, the song goes to the others again. */
    @Test fun aSongPutBackBeforeTheNextRunIsAdded() = each { what ->
        remove(a, 3)
        sync()
        assertFalse(3 in songs(m))
        add(m, 3)
        repeat(2) { sync() }
        assertEquals(what, (1..8).toList(), songs(a))
    }

    /** What is known of each side is the side's own: two playlists of one account list the same ids. */
    @Test fun twoPlaylistsOfOneAccount() {
        env = ContractEnv(); engine = SyncEngine(env); multi = false
        a.lists["mix"] = (1..8).map { song(a, it) }.toMutableList()
        a.lists["other"] = ArrayList(a.lists["mix"]!!)
        val other = PlaylistRef(a.id, "other", "other")
        env.store.upsertJob(SyncJob(id = "there", name = "pair", source = ref(a), target = other, linkedJobId = "back", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "back", name = "pair ↔", source = other, target = ref(a), linkedJobId = "there", twoWayRemovals = true, twin = true))
        sync()
        a.late = true
        add(a, 9)
        repeat(4) { sync(); assertEquals(nine, songs(a)) }
        val state = env.store.pairState(env.store.job("there")!!)!!
        assertEquals(setOf("a9"), state.unseen[FileStore.sideKey(a.id, "other")])
        assertEquals(emptySet<String>(), state.unseen[FileStore.sideKey(a.id, "mix")])
    }
}
