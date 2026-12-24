package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.PlaylistLimits
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A multi sync whose member's common state with the list is gone and starts anew (2.5.0): its way
 * changed and back, taken out and added again, another device, a file brought in, a service that
 * renumbered its songs. A song removed elsewhere stays on a service that never removes; when it
 * starts anew that song must not be taken for one of the user's and come back everywhere.
 *
 * [keeps] is such a service as 2.4.6 let it be a main member: what it can do changes after the group is made.
 */
class NwayRestartTest {
    /** A service that takes songs out only while [removes], or for this account while [limited] says nothing. */
    private class Keeps(id: String) : MemoryService(id) {
        var removes = true
        var limited: Why? = null
        var countsMore = 0
        override val requiresAuth get() = countsMore > 0
        override val canRemoveTracks get() = removes
        override suspend fun playlists(ctx: Env) = super.playlists(ctx).map { if (it.trackCount >= 0) it.copy(trackCount = it.trackCount + countsMore) else it }
        override fun limits(ctx: Env, playlistId: String?) = PlaylistLimits(remove = limited)
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = MemoryService("nra")
    private val b = MemoryService("nrb")
    private val keeps = Keeps("nrk")
    private val x = Keeps("nrx")
    private lateinit var group: SharedGroup

    private fun isrc(n: Int) = "QZABC27" + n.toString().padStart(5, '0')
    private fun ref(s: MemoryService) = PlaylistRef(s.id, "mix", "mix")
    private fun item(s: MemoryService, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun add(s: MemoryService, n: Int, at: Long = 0) { s.lists["mix"]!! += s.catalogue.first { it.title == "Song $n" }.copy(addedAt = at) }
    private fun remove(s: MemoryService, n: Int) { s.lists["mix"]!!.removeAll { it.title == "Song $n" } }
    private fun member(s: MemoryService, e: ContractEnv = env) = Nway.members(e, e.store.data.groups.single()).single { it.playlist.provider == s.id }
    private fun hub(e: ContractEnv = env) = SharedGroups.listing(e, e.store.data.groups.single()).map { it.title.removePrefix("Song ").toInt() }.sorted()

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        engine = SyncEngine(env)
        // Service a does not have songs 20 and up: only the others can hold them.
        a.catalogue += (1..19).map { Track("a$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = isrc(it)) }
        for ((s, p) in listOf(b to "b", keeps to "k", x to "x")) s.catalogue += (1..30).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = isrc(it)) }
        a.lists["mix"] = (1..8).map { n -> a.catalogue.first { it.title == "Song $n" } }.toMutableList()
        for (s in listOf(b, keeps, x)) s.lists["mix"] = ArrayList()
        Providers.testDoubles = listOf(a, b, keeps, x)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun run(e: ContractEnv = env, en: SyncEngine = engine): List<SyncReport> = runBlocking { Nway.run(e, en, e.store.data.groups.single()) }
    private fun sync(e: ContractEnv = env, en: SyncEngine = engine) = run(e, en).onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    /** The group as 2.4.6 made it: [keeps] a main member although it never removes, its first runs done, song 3 removed on [a] and so everywhere but there. */
    private fun oldGroup(first: Boolean = false) {
        val others = listOf(ref(a) to true, ref(b) to true)
        group = Nway.create(env, "Mix", if (first) listOf(ref(keeps) to true) + others else others + (ref(keeps) to true))
        sync()
        keeps.removes = false
        remove(a, 3)
        repeat(2) { sync() }
        assertSong3StaysAway()
    }

    private fun assertSong3StaysAway(e: ContractEnv = env) {
        assertEquals("a", listOf(1, 2, 4, 5, 6, 7, 8), songs(a).filter { it < 10 })
        assertEquals("b", listOf(1, 2, 4, 5, 6, 7, 8), songs(b).filter { it < 10 })
        assertTrue("the service that never removes keeps it", 3 in songs(keeps))
        assertFalse("the list", 3 in hub(e))
    }

    /** [block] done as 2.4.6 let it be done, when nobody asked whether the service removes. */
    private fun asBefore(block: () -> Unit) { keeps.removes = true; block(); keeps.removes = false }

    // ------------------------------------------------------------ each way a member starts anew

    @Test fun itsWayChangedAndBack() {
        oldGroup()
        asBefore { Nway.setMain(env, group, member(keeps), false); Nway.setMain(env, group, member(keeps), true) }
        repeat(3) { sync(); assertSong3StaysAway() }
        // What the user adds there from now on is the user's.
        add(keeps, 12)
        sync()
        assertTrue(listOf(a, b, keeps).all { 12 in songs(it) })
        assertSong3StaysAway()
    }

    @Test fun takenOutAndAddedAgain() {
        oldGroup()
        Nway.remove(env, group, member(keeps))
        // A song of the user's that was never in the group joins it, as with any playlist added.
        add(keeps, 12)
        asBefore { Nway.add(env, group, ref(keeps), main = true) }
        repeat(3) { sync(); assertSong3StaysAway() }
        assertTrue(listOf(a, b).all { 12 in songs(it) })
    }

    @Test fun aServiceThatRenumbersItsSongs() {
        oldGroup()
        keeps.lists["mix"]!!.replaceAll { it.copy(id = "new-" + it.id) }
        keeps.catalogue.replaceAll { it.copy(id = "new-" + it.id) }
        repeat(3) { sync(); assertSong3StaysAway() }
    }

    /** Another device, a reinstall: neither the states nor the list travel in the file. */
    @Test fun aFileBroughtInElsewhere() {
        for (first in listOf(false, true)) {
            for (s in listOf(b, keeps)) s.lists["mix"] = ArrayList()
            a.lists["mix"] = (1..8).map { n -> a.catalogue.first { it.title == "Song $n" } }.toMutableList()
            env = ContractEnv(); engine = SyncEngine(env); keeps.removes = true
            oldGroup(first)
            val text = ConfigBackup.export(env, "test")
            // Added and removed again by the first device after the file was saved.
            add(keeps, 11, at = System.currentTimeMillis())
            val other = ContractEnv()
            ConfigBackup.import(other, ConfigBackup.read(text), replacesOther = true)
            val there = SyncEngine(other)
            repeat(3) { sync(other, there); assertSong3StaysAway(other); assertFalse(11 in hub(other)) }
            remove(keeps, 11)
            assertEquals("the list is whole again", listOf(1, 2, 4, 5, 6, 7, 8), hub(other))
            add(b, 9); remove(a, 5)
            repeat(2) { sync(other, there) }
            assertEquals(listOf(1, 2, 4, 6, 7, 8, 9), songs(a))
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9), songs(keeps))
        }
    }

    /** The account refused what others may do (Apple Music's whole-list write): the same, whatever the service's own flag says. */
    @Test fun aServiceThatRefusesThisAccount() {
        oldGroup()
        keeps.removes = true
        keeps.limited = Why.REFUSED_FOR_ACCOUNT
        env.store.dropPairState(member(keeps).down)
        repeat(2) { sync(); assertSong3StaysAway() }
    }

    /** Held once, a song stays held even when the service turns out to remove after all: it was removed elsewhere all the same. */
    @Test fun aServiceThatRemovesAfterAll() {
        oldGroup()
        keeps.removes = true
        keeps.limited = Why.REFUSED_FOR_ACCOUNT
        env.store.dropPairState(member(keeps).down)
        sync()
        keeps.limited = null
        repeat(2) { sync(); assertSong3StaysAway() }
        remove(a, 5)
        repeat(2) { sync() }
        assertFalse("and what is removed from now on goes there too", 5 in songs(keeps))
        assertSong3StaysAwayBut5()
    }

    private fun assertSong3StaysAwayBut5() {
        for (s in listOf(a, b)) assertEquals(s.id, listOf(1, 2, 4, 6, 7, 8), songs(s))
        assertTrue(3 in songs(keeps))
    }

    /** The service calls the song something else: it is known by the match, found or picked by hand, that put it there. */
    @Test fun aSongTheServiceNamesOtherwise() {
        oldGroup()
        keeps.lists["mix"]!!.replaceAll { if (it.id == "k3") it.copy(title = "Something Else Altogether", isrc = null) else it }
        val hub3 = GroupLog(group.id, group.creator).tombstones(SharedGroups.load(env, group.id).events).single().key
        env.store.putMatches(mapOf(FileStore.cacheKey(SharedProvider.ID, hub3, keeps.id) to "k3"))
        env.store.dropPairState(member(keeps).down)
        repeat(2) { sync() }
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8), hub())
        assertEquals(7, a.lists["mix"]!!.size)
    }

    /** A service that always counts more songs than it lists: its state is never written, so each run starts anew. */
    @Test fun aServiceThatNeverListsAllItCounts() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        keeps.countsMore = 2
        repeat(2) { sync(); assertSong3StaysAway() }
        add(keeps, 12)
        repeat(2) { sync(); assertSong3StaysAway() }
        assertTrue("what the user adds there still reaches the others", listOf(a, b).all { 12 in songs(it) })
    }

    /** Run elsewhere for a while (the user's server), then here again: songs that came and went there meanwhile stay on it alone. */
    @Test fun backFromTheServer() {
        oldGroup()
        // Meanwhile, on the server: song 9 was added and removed again, song 10 added; only the service that never removes kept 9.
        add(keeps, 9, at = System.currentTimeMillis()); for (s in listOf(a, b, keeps)) add(s, 10, at = System.currentTimeMillis())
        Nway.backHere(env, group)
        repeat(3) { sync(); assertFalse("a", 9 in songs(a)); assertFalse("b", 9 in songs(b)); assertFalse(3 in songs(a)) }
        assertTrue(listOf(a, b, keeps).all { 10 in songs(it) } && 9 in songs(keeps))
    }

    /** Made anew on the user's server: no list and no state goes there, only what is known as removed and still held by one of them. */
    @Test fun handedOverToTheServer() {
        oldGroup()
        for (anew in listOf(false, true)) {
            if (anew) { env.store.dropPairState(member(keeps).down); sync() }
            assertEquals(listOf("Song 3"), Nway.leftBehind(env, group).map { it.title })
        }
        val plan = HandOver.Plan.Group(listOf(a, b, keeps).associate { it.id to it.id })
        val body = HandOver.groupBody(group, Nway.members(env, group), plan, Nway.leftBehind(env, group))
        // The other side: a group made of it, and what the body names removed there too before the first run.
        val there = ContractEnv()
        keeps.removes = true; keeps.limited = null
        val made = Nway.create(there, "Mix", listOf(ref(a) to true, ref(b) to true, ref(keeps) to true))
        SharedGroups.remove(there, made, HandOver.removedOf(body))
        keeps.limited = Why.REFUSED_FOR_ACCOUNT
        val en = SyncEngine(there)
        repeat(3) { sync(there, en); assertSong3StaysAway(there) }
    }

    /** And one whose main members include a service known not to remove is not handed over at all, with the reason. */
    @Test fun notHandedOverWithAMemberThatNeverRemoves() {
        oldGroup()
        assertEquals(Why.CANNOT_REMOVE, HandOver.refused(env, group, Nway.members(env, group))?.why)
        keeps.removes = true
        assertEquals(null, HandOver.refused(env, group, Nway.members(env, group)))
    }

    // ------------------------------------------------------------ runs that go wrong meanwhile

    @Test fun theListComesInFirst() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        // Its sync from the list run alone (its own schedule, "Run" on it) before the one to the list.
        assertTrue(runBlocking { engine.run(member(keeps).down) }.ok)
        assertTrue(runBlocking { engine.run(member(keeps).up!!) }.ok)
        repeat(2) { sync(); assertSong3StaysAway() }
    }

    @Test fun aRunThatFailsOrIsAnsweredWithHalfTheSongs() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        keeps.failure = ProviderException("nrk: not now")
        assertTrue(run().any { !it.ok })
        keeps.failure = null
        // Song 3 is not in the half that is answered: seen only by the next run.
        remove(keeps, 3); add(keeps, 3)
        repeat(2) { keeps.shortReads += 4 }
        sync()
        assertSong3StaysAway()
        keeps.shortReads.clear()
        repeat(2) { sync(); assertSong3StaysAway() }
    }

    // ------------------------------------------------------------ what must go on as it did

    @Test fun theUserTakesTheSongOutThereAndAddsItAgain() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        sync()
        remove(keeps, 3)
        sync()
        add(keeps, 3)
        sync()
        assertTrue("added on purpose", listOf(a, b, keeps).all { 3 in songs(it) })
    }

    @Test fun aSongTheServiceSaysWasAddedSinceIsTheUsers() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        add(keeps, 12, at = System.currentTimeMillis() + 1_000)
        sync()
        assertTrue(listOf(a, b).all { 12 in songs(it) })
        assertSong3StaysAway()
    }

    /** The only playlist the others copy from gives all it holds, however often it starts anew. */
    @Test fun theOnlyOneThatGivesIsNeverHeld() {
        keeps.lists["mix"] = (1..5).map { n -> keeps.catalogue.first { it.title == "Song $n" } }.toMutableList()
        group = Nway.create(env, "Mix", listOf(ref(keeps) to true, ref(b) to false))
        keeps.removes = false
        sync()
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")), replacesOther = true)
        add(keeps, 6)
        sync(other, SyncEngine(other))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), songs(b))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), hub(other))
    }

    /** Left as the only one the others copy from, it gives what it held back too. */
    @Test fun onceTheOnlyOneThatGivesItGivesAllItHolds() {
        oldGroup()
        env.store.dropPairState(member(keeps).down)
        sync()
        for (s in listOf(a, b)) Nway.setMain(env, group, member(s), main = false)
        repeat(2) { sync() }
        for (s in listOf(a, b, keeps)) assertEquals(s.id, (1..8).toList(), songs(s))
    }

    /** Where no main member can remove, a song never left any of them: the one the group stands on goes on giving. */
    @Test fun whereNoneCanRemoveTheSourceStillGives() {
        group = Nway.create(env, "Mix", listOf(ref(keeps) to true, ref(x) to true, ref(b) to false))
        keeps.lists["mix"] = (1..5).map { n -> keeps.catalogue.first { it.title == "Song $n" } }.toMutableList()
        sync()
        keeps.removes = false; x.removes = false
        add(x, 9)
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")), replacesOther = true)
        sync(other, SyncEngine(other))
        assertEquals(listOf(1, 2, 3, 4, 5), hub(other))
        assertTrue("the other one's stay there", 9 in songs(x) && 9 !in songs(keeps))
    }

    /** A new group's first run takes every song in, as ever: nothing was removed elsewhere yet. */
    @Test fun aGroupThatNeverRanTakesEverySongIn() {
        add(keeps, 21)
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(keeps) to true))
        keeps.removes = false
        sync()
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 21), songs(b))
        assertTrue(21 in hub())
    }

    /** Services that remove: starting anew merges, so what one lacks comes back, and nothing is removed anywhere. */
    @Test fun aMemberThatRemovesMergesAsItAlwaysDid() {
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true))
        sync()
        env.store.dropPairState(member(b).down)
        remove(a, 3)
        val first = sync()
        assertEquals((1..8).toList(), songs(a))
        assertEquals((1..8).toList(), songs(b))
        assertTrue("and the report says so", first.any { r -> r.notes.any { "note_two_way_started" in it } })
    }

    // ------------------------------------------------------------ a playlist that is an exact copy

    /** A song that is only on the service that never removes: not sent, and not taken from an exact copy that had it from there. */
    @Test fun anExactCopyLosesNothingForASongThatIsHeld() {
        keeps.lists["mix"] = mutableListOf(keeps.catalogue.first { it.title == "Song 20" })
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(keeps) to true, ref(x) to false))
        Nway.setKeepMine(env, member(x), false, asked = true)
        sync()
        assertTrue("a does not have song 20", 20 !in songs(a) && 20 in songs(x))
        keeps.removes = false
        remove(a, 3)
        repeat(2) { sync() }
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8, 20), songs(x))
        assertTrue(3 in songs(keeps))
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")), replacesOther = true)
        val there = SyncEngine(other)
        repeat(3) { sync(other, there); assertEquals(listOf(1, 2, 4, 5, 6, 7, 8, 20), songs(x)) }
        assertFalse(3 in songs(a))
        // Known here as removed, while the exact copy could not be reached and the member started anew: that one goes.
        x.failure = ProviderException("nrx: not now")
        remove(a, 5)
        repeat(2) { run(other, there) }
        other.store.dropPairState(member(keeps, other).down)
        run(other, there)
        x.failure = null
        repeat(2) { sync(other, there) }
        assertEquals(listOf(1, 2, 4, 6, 7, 8, 20), songs(x))
        // Removed on the service itself, it goes from the exact copy too.
        remove(keeps, 20)
        repeat(2) { sync(other, there) }
        assertFalse(20 in songs(x))
    }

    /** Brought in on another device where one service is not signed in yet: the list is not whole, so nothing leaves an exact copy. */
    @Test fun anExactCopyLosesNothingWhileAMainMemberHasNotAnswered() {
        b.lists["mix"] = mutableListOf(b.catalogue.first { it.title == "Song 20" })
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false))
        Nway.setKeepMine(env, member(x), false, asked = true)
        sync()
        val whole = listOf(1, 2, 3, 4, 5, 6, 7, 8, 20)
        assertEquals(whole, songs(x))
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")), replacesOther = true)
        val there = SyncEngine(other)
        b.failure = ProviderException("nrb: not signed in")
        repeat(2) { assertTrue(run(other, there).any { !it.ok }); assertEquals(whole, songs(x)) }
        b.failure = null
        sync(other, there)
        assertEquals(whole, songs(x))
        // The list is whole again: removals reach it as before.
        remove(b, 20)
        repeat(2) { sync(other, there) }
        assertEquals((1..8).toList(), songs(x))
    }

    /**
     * A new multi sync, made on the page or by the server for one handed over ([NwayEdit.create] with an
     * id): the list is empty and one main playlist fails. What only that one has is missing from the
     * list, and an exact copy that already holds it keeps it.
     */
    @Test fun aNewExactCopyLosesNothingWhileAMainMemberHasNotAnswered() {
        for (handedOver in listOf(false, true)) {
            env = ContractEnv(); engine = SyncEngine(env)
            b.lists["mix"] = mutableListOf(b.catalogue.first { it.title == "Song 20" })
            x.lists["mix"] = (listOf(1, 2, 3, 4, 5, 6, 7, 8, 20)).map { n -> x.catalogue.first { it.title == "Song $n" } }.toMutableList()
            group = if (!handedOver) Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false)).also { Nway.setKeepMine(env, member(x), false, asked = true) }
                else NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.TWO_WAY), item(x, NwayEdit.Mode.EXACT))), id = "0123456789abcdef")
            b.failure = ProviderException("nrb: not now")
            repeat(2) {
                val copy = run().single { it.jobId == member(x).down.id }
                assertTrue("20 stays" + copy.notes, 20 in songs(x))
                assertTrue(copy.notes.toString(), copy.notes.any { it.startsWith("note_multi_list_not_whole(1,nrb") })
                assertEquals(1, copy.heldBack)
            }
            b.failure = null
            sync()
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 20), songs(x))
            remove(b, 20); add(x, 21)
            repeat(2) { sync() }
            assertEquals("whole again, it is an exact copy", (1..8).toList(), songs(x))
        }
    }

    /** The preview says what waits and why, and the user can let it go: a playlist signed out for good does not keep the copy from being exact. */
    @Test fun whatAnExactCopyKeepsCanBeConfirmedInThePreview() {
        x.lists["mix"] = (1..8).map { n -> x.catalogue.first { it.title == "Song $n" } }.toMutableList()
        add(x, 21)
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false))
        Nway.setKeepMine(env, member(x), false, asked = true)
        b.failure = ProviderException("nrb: signed out")
        run()
        val down = member(x).down
        val plan = runBlocking { engine.plan(down, createTarget = false, interactive = true) }
        assertEquals(listOf("x21"), plan.toRemove.map { it.id })
        assertTrue(plan.removalsNeedConfirmation)
        assertTrue(plan.notes.toString(), plan.notes.any { it.startsWith("note_multi_list_not_whole(1,nrb") })
        run()
        assertTrue("not yet confirmed", 21 in songs(x))
        env.store.confirmRemovals(down.id, plan.toRemove.map { it.id })
        run()
        assertEquals((1..8).toList(), songs(x))
    }

    /** A song the list knows was removed leaves the exact copy whoever has not answered: that is no song missing because somebody is silent. */
    @Test fun whatWasRemovedFromTheListLeavesTheExactCopyAllTheSame() {
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false))
        Nway.setKeepMine(env, member(x), false, asked = true)
        sync()
        Nway.add(env, group, ref(keeps), main = true)
        keeps.failure = ProviderException("nrk: not now")
        remove(a, 3); add(x, 21)
        repeat(2) { run() }
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8, 21), songs(x))
        assertEquals(1, run().single { it.jobId == member(x).down.id }.heldBack)
    }

    /** The list's own file gone or unreadable (a data folder copied in part, a write cut short) while the states are there: a song only one playlist holds is no song removed. */
    @Test fun aListThatIsLostRemovesNothing() {
        val whole = listOf(1, 2, 3, 4, 5, 6, 7, 8, 20)
        for ((damaged, alone) in listOf(false to false, true to false, false to true)) {
            for (s in listOf(b, keeps, x)) s.lists["mix"] = ArrayList()
            a.lists["mix"] = (1..8).map { n -> a.catalogue.first { it.title == "Song $n" } }.toMutableList()
            add(b, 20)
            env = ContractEnv(); engine = SyncEngine(env)
            group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false, ref(keeps) to false))
            Nway.setKeepMine(env, member(x), false, asked = true)
            repeat(2) { sync() }
            assertEquals(whole, songs(x))
            val list = java.io.File(env.dataDir, "shared/${group.id}.json")
            assertTrue(list.isFile)
            if (damaged) list.writeText(list.readText().take(40)) else list.delete()
            // One of them had already started anew: it fills the list with nearly all the songs, and the others' states would say the rest was removed there.
            if (alone) env.store.dropPairState(member(a).down)
            add(a, 9)
            repeat(3) { sync() }
            assertEquals((1..9).toList(), songs(a))
            for (s in listOf(b, x, keeps)) assertEquals(s.id, whole.toMutableList().also { it.add(8, 9) }, songs(s))
            assertEquals(whole.toMutableList().also { it.add(8, 9) }, hub())
            // And it goes on as before.
            remove(a, 1)
            repeat(2) { sync() }
            for (s in listOf(a, b, x, keeps)) assertFalse(1 in songs(s))
        }
    }

    /** The list's file that cannot be read once (the disk or the memory short for a moment): it is read again, and nothing of it is given up. */
    @Test fun aListThatCannotBeReadOnceIsKept() {
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true, ref(x) to false))
        repeat(2) { sync() }
        remove(a, 3)
        repeat(2) { sync() }
        val before = SharedGroups.load(env, group.id)
        val states = env.store.data.pairStates
        assertTrue(states.isNotEmpty())
        val whole = SharedGroups.readState
        try {
            for (bad in listOf<(java.io.File) -> String>({ throw java.io.IOException("not now") }, { throw OutOfMemoryError("not now") }, { whole(it).take(40) })) {
                var reads = 0
                SharedGroups.readState = { if (reads++ == 0) bad(it) else whole(it) }
                assertEquals(before, SharedGroups.load(env, group.id))
                // Stopped while it waited: still read again.
                reads = 0
                Thread.currentThread().interrupt()
                assertEquals(before, SharedGroups.load(env, group.id))
                assertTrue("the stop is not swallowed", Thread.interrupted())
            }
            // Nobody can read it: given up as before, whole and aside.
            SharedGroups.readState = { throw java.io.IOException("never") }
            SharedGroups.load(env, group.id)
        } finally { SharedGroups.readState = whole }
        assertTrue(java.io.File(env.dataDir, "shared").list()!!.any { ".damaged-" in it })
        assertTrue(env.store.data.pairStates.isEmpty())
        assertTrue(SharedGroups.load(env, group.id).rebuilt > 0)
        repeat(3) { sync() }
        assertFalse(3 in songs(b))
    }

    /** A song the service keeps although it answered the removal: known as removed on this device, so it does not come back when the member starts anew. */
    @Test fun aSongTheServiceDoesNotLetGoStaysRemovedElsewhere() {
        group = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to true))
        sync()
        remove(a, 3)
        sync()
        assertFalse(3 in songs(b))
        // Back by itself, and noted by the next run as one the service keeps.
        add(b, 3)
        env.store.putKeptOnRemoval(b.id, "mix", listOf("b3"))
        env.store.dropPairState(member(b).down)
        repeat(3) { sync(); assertFalse("run", 3 in songs(a)) }
        assertTrue(3 in songs(b))
    }

    /** What is held is this device's own note: a file of before without it is read, and an earlier version reads one with it. */
    @Test fun theStateOfBeforeIsReadAsItWas() {
        val old = """{"a":"nra|mix","b":"shared|x","links":{"a1":"h1"},"at":5}"""
        val state = com.xlollx.songport.net.json.decodeFromString(com.xlollx.songport.data.PairState.serializer(), old)
        assertEquals(mapOf("a1" to "h1"), state.links)
        assertEquals(FileStore.sideKey("nra", "mix"), state.a)
    }
}
