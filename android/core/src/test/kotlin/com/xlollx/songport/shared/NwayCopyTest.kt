package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Copy from one" (2.5.0): the playlist the others copy from is read and never written, so it may be someone else's or on a service that is only read. */
class NwayCopyTest {
    /** A service where every write is noted: what the one that gives must never see. */
    private class Guarded(id: String) : MemoryService(id) {
        val writes = ArrayList<String>()
        /** Playlists of other people the user follows (listed), and ones only opened by their id (not listed). */
        val followed = HashSet<String>()
        val unlisted = HashSet<String>()
        var writable = true
        var signsIn = true
        var listsFail = false
        override val requiresAuth get() = signsIn
        override val canWrite get() = writable
        override val canRemoveTracks get() = writable
        override val canRenamePlaylists get() = writable
        override val canSetDescription get() = writable
        override val canReorder get() = writable
        override suspend fun playlists(ctx: Env): List<Playlist> {
            if (listsFail) throw ProviderException("$serviceId: not now")
            return super.playlists(ctx).filter { it.id !in unlisted }.map { it.copy(ownedByMe = it.id !in followed) }
        }
        override suspend fun playlistDescription(ctx: Env, playlistId: String): String? = "mine"
        private fun wrote(what: String) { writes += what; if (!writable) throw ProviderException("$serviceId is only read") }
        override suspend fun setDescription(ctx: Env, playlistId: String, description: String) = wrote("description")
        override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { wrote("name"); super.renamePlaylist(ctx, playlistId, name) }
        override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) = wrote("cover")
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { wrote("+" + tracks.joinToString { it.id }); super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { wrote("-" + tracks.joinToString { it.id }); super.removeTracks(ctx, playlistId, tracks) }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) = wrote("order")
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = Guarded("nca")
    private val b = Guarded("ncb")
    private val c = Guarded("ncc")
    private val all = listOf(a, b, c)

    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song $n" }
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun item(s: MemoryService, mode: NwayEdit.Mode = NwayEdit.Mode.KEEP) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)
    private fun group() = env.store.data.groups.single()
    private fun draft() = NwayEdit.draftOf(group(), Nway.members(env, group()))
    private fun member(s: MemoryService) = Nway.members(env, group()).single { it.playlist.provider == s.id }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        engine = SyncEngine(env)
        for ((s, p) in listOf(a to "a", b to "b", c to "c")) {
            s.catalogue += (1..20).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = ArrayList()
        }
        a.lists["mix"] = (1..5).map { song(a, it) }.toMutableList()
        Providers.testDoubles = all
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun run(): List<SyncReport> = runBlocking { Nway.run(env, engine, group()) }
    private fun sync() = run().onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    private fun copies(first: Guarded = a, vararg targets: NwayEdit.Item = arrayOf(item(b, NwayEdit.Mode.EXACT), item(c))) =
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(first, NwayEdit.Mode.TWO_WAY), targets.toList()))

    // ------------------------------------------------------------ the one that gives is only read

    @Test fun theOneThatGivesIsNeverWritten() {
        copies()
        // What a sync into it would do something about: a song twice, a name and a description to carry.
        a.lists["mix"]!! += song(a, 2)
        c.lists["mix"]!! += song(c, 9)
        sync()
        assertEquals((1..5).toList(), songs(b)); assertEquals(listOf(1, 2, 3, 4, 5, 9), songs(c))
        // Songs come and go there, and on the others.
        a.lists["mix"]!!.removeAll { it.id == "a1" }; a.lists["mix"]!! += song(a, 6)
        b.lists["mix"]!! += song(b, 10); c.lists["mix"]!!.removeAll { it.id == "c4" }
        a.names["mix"] = "Another name"
        repeat(3) { sync() }
        assertEquals(listOf(2, 3, 4, 5, 6), songs(b))
        assertEquals(listOf(2, 3, 5, 6, 9), songs(c))
        assertEquals(emptyList<String>(), a.writes)
        assertEquals(6, a.lists["mix"]!!.size)
    }

    @Test fun soIsTheOneOfAGroupMadeInOneStep() {
        Nway.create(env, "Mix", listOf(PlaylistRef(a.id, "mix", "mix") to true, PlaylistRef(b.id, "mix", "mix") to false))
        assertEquals(true, group().copyOnly)
        repeat(2) { sync() }
        assertEquals((1..5).toList(), songs(b)); assertEquals(emptyList<String>(), a.writes)
    }

    @Test fun someoneElsesPlaylistGives() {
        a.followed += "mix"
        copies()
        repeat(2) { sync() }
        assertEquals((1..5).toList(), songs(b)); assertEquals((1..5).toList(), songs(c))
        assertEquals(emptyList<String>(), a.writes)
    }

    @Test fun aPlaylistOpenedByItsLinkGives() {
        a.unlisted += "mix"
        copies()
        repeat(2) { sync() }
        assertEquals((1..5).toList(), songs(b)); assertEquals(emptyList<String>(), a.writes)
    }

    @Test fun aServiceThatIsOnlyReadGives() {
        a.writable = false
        copies()
        sync()
        a.lists["mix"]!!.removeAll { it.id == "a1" }; a.lists["mix"]!! += song(a, 6)
        repeat(2) { sync() }
        assertEquals((2..6).toList(), songs(b)); assertEquals((2..6).toList(), songs(c))
        assertEquals(emptyList<String>(), a.writes)
    }

    // ------------------------------------------------------------ who is only read, and since when

    /** The group as 2.4.6 made it: no word about its source, which is written. */
    private fun ofBefore(vararg targets: NwayEdit.Item = arrayOf(item(b, NwayEdit.Mode.EXACT), item(c))) {
        copies(targets = targets)
        env.store.update { d -> d.copy(groups = d.groups.map { it.copy(copyOnly = false) }) }
    }

    private fun save(d: NwayEdit.Draft) = env.store.update { NwayEdit.applied(it, group().id, d) }

    @Test fun aGroupSavedBeforeGoesOnAsItDid() {
        ofBefore()
        // Its list holds a song from before: brought to the source, as 2.4.6 does.
        SharedGroups.add(env, group(), listOf(song(b, 12)))
        sync()
        assertTrue(12 in songs(a) && "description" in a.writes)
        // Renamed, a target's way changed, a target added or taken out: the source is what it was.
        save(draft().copy(name = "Other"))
        save(draft().let { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.KEEP) }) })
        save(draft().let { d -> d.copy(targets = d.targets.dropLast(1)) })
        save(draft().let { d -> d.copy(targets = d.targets + item(c)) })
        assertEquals(false, group().copyOnly)
        SharedGroups.add(env, group(), listOf(song(b, 13)))
        sync()
        assertTrue(13 in songs(a))
    }

    @Test fun whoGivesIsChangedAndFromThenOnItIsOnlyRead() {
        ofBefore(item(b, NwayEdit.Mode.TWO_WAY), item(c))
        sync()
        // The one other that gave follows from now on: one gives.
        save(draft().let { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.KEEP) }) })
        assertEquals(true, group().copyOnly)
        a.writes.clear()
        a.lists["mix"]!! += song(a, 6); b.lists["mix"]!! += song(b, 10)
        repeat(2) { sync() }
        assertEquals(emptyList<String>(), a.writes)
        assertTrue(6 in songs(b) && 6 in songs(c) && 10 !in songs(c))
        // And equal again: written again.
        save(draft().let { d -> d.copy(targets = d.targets.map { if (it.provider == b.id) it.copy(mode = NwayEdit.Mode.TWO_WAY) else it }) })
        assertEquals(false, group().copyOnly)
        repeat(2) { sync() }
        assertTrue(10 in songs(a) && 10 in songs(c))
    }

    @Test fun takingOutTheOtherOneThatGivesLeavesOneThatIsOnlyRead() {
        ofBefore(item(b, NwayEdit.Mode.TWO_WAY), item(c))
        Nway.remove(env, group(), member(b))
        assertEquals(true, group().copyOnly)
    }

    @Test fun itCanBeAskedForAGroupOfBefore() {
        ofBefore()
        save(draft().copy(copyOnly = true))
        assertEquals(true, group().copyOnly)
        // A screen that does not say it changes nothing about it.
        save(draft().copy(name = "Other", copyOnly = false))
        assertEquals(true, group().copyOnly)
        sync()
        assertEquals(emptyList<String>(), a.writes)
    }

    @Test fun copiedFromAnother() {
        copies()
        sync()
        runBlocking { NwayEdit.change(env, group()) { it.copyFrom(0, env) } }
        assertEquals(listOf(b.id, a.id, c.id), draft().items.map { it.provider })
        assertEquals(listOf(NwayEdit.Mode.KEEP, NwayEdit.Mode.KEEP), draft().targets.map { it.mode })
        assertEquals(true, group().copyOnly)
        b.writes.clear(); b.lists["mix"]!! += song(b, 11)
        repeat(2) { sync() }
        assertTrue(11 in songs(a) && 11 in songs(c)); assertEquals(emptyList<String>(), b.writes)
        // "Make it the source" is as it was: the old one goes on sending its changes, so they are equal from then on.
        runBlocking { NwayEdit.change(env, group()) { it.withSource(0, env) } }
        assertEquals(listOf(NwayEdit.Mode.TWO_WAY, NwayEdit.Mode.KEEP), draft().targets.map { it.mode })
        assertEquals(false, group().copyOnly)
    }

    /** What can only be read has no place among those that receive: it leaves the group, and its playlist stays as it is. */
    @Test fun oneThatIsOnlyReadLeavesWhenAnotherGives() {
        a.writable = false
        copies()
        sync()
        runBlocking { NwayEdit.copyFrom(env, group(), member(b).down.id) }
        assertEquals(listOf(b.id, c.id), draft().items.map { it.provider })
        sync()
        assertEquals((1..5).toList(), songs(a)); assertEquals(emptyList<String>(), a.writes)
    }

    /** Handed over, only a server that just reads it may take a playlist nobody here can write to. */
    @Test fun whichPlaylistMustOnlyBeRead() {
        copies()
        fun must() = runBlocking { NwayEdit.mustOnlyBeRead(env, group()) }
        assertEquals("the user's own", false, must())
        a.listsFail = true
        assertEquals("nobody said whose", true, must())
        a.listsFail = false; a.followed += "mix"
        assertEquals(true, must())
        a.followed.clear(); a.writable = false
        assertEquals(true, must())
        env.store.update { d -> d.copy(groups = d.groups.map { it.copy(copyOnly = false) }) }
        assertEquals("one of before: as it was", false, must())
    }

    @Test fun someoneElsesPlaylistLeavesWhenAnotherGives() {
        a.followed += "mix"
        copies()
        sync()
        // Whose it is is asked first; without an answer nothing changes.
        a.listsFail = true
        val e = runBlocking { runCatching { NwayEdit.copyFrom(env, group(), member(c).down.id) }.exceptionOrNull() } as NwayEdit.Refused
        assertEquals(com.xlollx.songport.providers.Why.COULD_NOT_CHECK, e.problem.why)
        assertEquals(3, draft().items.size)
        a.listsFail = false
        runBlocking { NwayEdit.copyFrom(env, group(), member(c).down.id) }
        assertEquals(listOf(c.id, b.id), draft().items.map { it.provider })
        sync()
        assertEquals(emptyList<String>(), a.writes)
    }

    // ------------------------------------------------------------ from only read to kept equal

    private fun equal() = runBlocking {
        runCatching { NwayEdit.change(env, group()) { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.TWO_WAY) }) } }.exceptionOrNull()
    }

    @Test fun someoneElsesPlaylistIsNotMadeEqual() {
        a.followed += "mix"
        copies()
        val e = equal() as NwayEdit.Refused
        assertEquals(com.xlollx.songport.providers.Why.NOT_YOURS, e.problem.why)
        assertEquals(true, group().copyOnly)
    }

    @Test fun nobodyAnswersWhoseItIs() {
        copies()
        a.listsFail = true
        assertEquals(com.xlollx.songport.providers.Why.COULD_NOT_CHECK, (equal() as NwayEdit.Refused).problem.why)
        a.listsFail = false
        assertEquals(null, equal())
        assertEquals(false, group().copyOnly)
    }

    @Test fun aServiceThatIsOnlyReadIsNotMadeEqual() {
        a.writable = false
        copies()
        assertEquals(com.xlollx.songport.providers.Why.READ_ONLY_SERVICE, (equal() as NwayEdit.Refused).problem.why)
    }

    // ------------------------------------------------------------ nothing else writes there either

    @Test fun neitherThePreviewNorTheReview() = runBlocking<Unit> {
        copies()
        SharedGroups.add(env, group(), listOf(song(b, 12)))
        val job = member(a).down
        val plan = engine.plan(job, createTarget = false, interactive = true)
        assertEquals(0, plan.toAdd.size + plan.toRemove.size + plan.duplicates.size)
        engine.apply(job, plan, 0, "r1")
        // A report from when it was written still open in the review: the choice is kept, nothing goes there.
        val hub = SharedGroups.listing(env, group()).single()
        env.store.addReport(SyncReport("old", job.id, job.name, 1, 1, unmatchedTracks = listOf(hub)))
        engine.resolveManually(job, "old", hub, song(a, 12))
        engine.replaceMatch(job, "old", com.xlollx.songport.model.MatchReview(hub, song(a, 12), 0.7), song(a, 13))
        engine.discardMatches(job, "old", listOf(com.xlollx.songport.model.MatchReview(hub, song(a, 1), 0.7)))
        assertEquals(emptyList<String>(), a.writes)
    }

    /** A run of when it was written removed songs there: put back, they would be written into the playlist that is now only read. */
    @Test fun norTheUndoOfAnOldRun() = runBlocking<Unit> {
        ofBefore(item(b, NwayEdit.Mode.TWO_WAY), item(c))
        sync()
        b.lists["mix"]!!.removeAll { it.id == "b3" }
        sync()
        val old = env.store.data.reports.single { it.removedTracks.any { t -> t.id == "a3" } }
        val job = env.store.job(old.jobId)!!
        assertEquals(null, engine.cannotRestore(job))
        save(draft().let { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.KEEP) }) })
        a.writes.clear()
        val e = runCatching { engine.restoreRemoved(job, old) }.exceptionOrNull()
        assertEquals("error_undo_only_copied_from(mix)", e?.message)
        assertEquals(emptyList<String>(), a.writes)
        assertEquals("the report keeps them", listOf("a3"), env.store.report(old.id)!!.removedTracks.map { it.id })
        // On the others an undo does what it did.
        assertEquals(null, engine.cannotRestore(member(b).down))
    }

    @Test fun itsReportSaysTheSizeOfThePlaylist() {
        copies()
        sync()
        val r = env.store.report(env.store.job(member(a).down.id)!!.lastReportId!!)!!
        assertEquals(5, NwayChanges.targetSize(r))
        assertTrue(r.ok && r.added == 0 && r.removed == 0)
    }

    /** The song leaves the list only by the one that gives; an answer cut short takes nothing off the others. */
    @Test fun halfAnAnswerRemovesNothing() {
        copies()
        sync()
        a.shortReads += listOf(2, 2, 2)
        repeat(3) { run() }
        assertEquals((1..5).toList(), songs(b)); assertEquals((1..5).toList(), songs(c))
        a.shortReads.clear()
        a.failure = ProviderException("nca: not now")
        assertTrue(run().any { !it.ok })
        a.failure = null
        sync()
        assertEquals((1..5).toList(), songs(b)); assertEquals(emptyList<String>(), a.writes)
    }
}
