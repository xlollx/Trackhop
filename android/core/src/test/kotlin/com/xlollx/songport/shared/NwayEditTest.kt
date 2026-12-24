package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.shared.NwayEdit.Mode
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The multi-sync editor's reading of a group ([NwayEdit]): every group made before 2.1.1 has its
 * place in it (source, two-way, keeps its additions, exact copy), and saving a draft is one change
 * of the store that touches only what the draft changed.
 */
class NwayEditTest {
    private lateinit var env: ContractEnv
    private val a = MemoryService("nea")
    private val b = MemoryService("neb")
    private val c = MemoryService("nec")
    private val d = MemoryService("ned")
    private fun ref(s: MemoryService, list: String = "mix") = PlaylistRef(s.id, list, list)
    private fun item(s: MemoryService, mode: Mode = Mode.KEEP, list: String = "mix") = NwayEdit.Item(s.id, list, list, mode = mode)
    private fun now() = env.store.data
    private fun group() = now().groups.single()
    private fun members() = Nway.members(env, group())
    private fun draft() = NwayEdit.draftOf(group(), members())
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        for (s in listOf(a, b, c, d)) {
            s.catalogue += (1..20).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC26" + it.toString().padStart(5, '0')) }
            s.lists["mix"] = ArrayList()
        }
        a.lists["mix"] = (1..5).map { n -> a.catalogue.first { it.title == "Song $n" } }.toMutableList()
        Providers.testDoubles = listOf(a, b, c, d)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    /** As the screen before 2.1.1 made it: "a" and "c" main, "b" follows keeping its additions, "d" an exact copy. */
    private fun old(): SharedGroup {
        val g = Nway.create(env, "Road trip", listOf(ref(a) to true, ref(b) to false, ref(c) to true, ref(d) to false))
        Nway.setKeepMine(env, Nway.members(env, g).first { it.playlist.provider == d.id }, false, asked = true)
        return g
    }

    // ------------------------------------------------------------ how a group made before reads

    @Test fun everyGroupMadeBeforeHasItsPlace() {
        old()
        val draft = draft()
        assertEquals("Road trip", draft.name)
        assertEquals("the first main member is the source", a.id, draft.source!!.provider)
        assertEquals(listOf(b.id to Mode.KEEP, c.id to Mode.TWO_WAY, d.id to Mode.EXACT), draft.targets.map { it.provider to it.mode })
        assertTrue("each is the member's own sync", draft.items.all { it.downId != null && it.playlistId == "mix" })
        assertNull(NwayEdit.missing(draft))
    }

    @Test fun theSourceIsTheGroupsOwnSyncWhileItIsMainElseTheFirstMain() {
        val g = old()
        // The card was moved to "c": it is the source, and "a" a two-way target.
        Nway.setSource(env, g, members().first { it.playlist.provider == c.id })
        assertEquals(c.id, draft().source!!.provider)
        assertEquals(listOf(a.id to Mode.TWO_WAY, b.id to Mode.KEEP, d.id to Mode.EXACT), draft().targets.map { it.provider to it.mode })
        // Its own sync no longer main (an older version's doing): the first main member.
        env.store.update { x -> x.copy(groups = x.groups.map { it.copy(jobId = members().first { m -> m.playlist.provider == b.id }.down.id) }) }
        assertEquals(members().first { it.main }.playlist.provider, draft().source!!.provider)
        assertTrue(draft().targets.none { it.provider == draft().source!!.provider })
    }

    // ------------------------------------------------------------ saving

    @Test fun aDraftSavedUntouchedChangesNothing() {
        val g = old()
        val before = now()
        assertSame(before, NwayEdit.applied(before, g.id, draft()))
        assertEquals(emptyList<NwayEdit.Change>(), NwayEdit.changes(group(), members(), draft()))
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, draft()) })
        assertSame("the store was not written", before, now())
    }

    @Test fun onlyWhatTheDraftChangesIsChanged() {
        val g = old()
        val before = now()
        val was = draft()
        // "b" becomes an exact copy; the rest as it is.
        val next = was.copy(targets = was.targets.map { if (it.provider == b.id) it.copy(mode = Mode.EXACT) else it })
        assertEquals(listOf(NwayEdit.Change.Kind.MODE), NwayEdit.changes(group(), members(), next).map { it.kind })
        val after = NwayEdit.applied(before, g.id, next)
        val changed = after.jobs.filter { j -> before.jobs.none { it == j } }
        assertEquals("one sync changed", listOf(members().first { it.playlist.provider == b.id }.down.id), changed.map { it.id })
        assertEquals(before.jobs.map { it.id }, after.jobs.map { it.id })
        assertEquals(before.groups, after.groups)
    }

    @Test fun targetsComeGoAndChangeTheirWayAsOneChange() {
        val g = old()
        val was = draft()
        val extra = NwayEdit.Item(b.id, "other", "other", mode = Mode.TWO_WAY)
        b.lists["other"] = ArrayList()
        // "d" out, "c" keeps its additions from now on, another playlist of "b" in as two-way.
        val next = was.copy(targets = was.targets.filter { it.provider != d.id }.map { if (it.provider == c.id) it.copy(mode = Mode.KEEP) else it } + extra)
        assertEquals(
            setOf(NwayEdit.Change.Kind.MODE to c.id, NwayEdit.Change.Kind.ADDED to b.id, NwayEdit.Change.Kind.REMOVED to d.id),
            NwayEdit.changes(group(), members(), next).map { it.kind to it.item.provider }.toSet(),
        )
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, next) })
        assertEquals(listOf(a.id to "mix", b.id to "mix", c.id to "mix", b.id to "other"), members().map { it.playlist.provider to it.playlist.playlistId })
        assertEquals(listOf(Mode.TWO_WAY, Mode.KEEP, Mode.KEEP, Mode.TWO_WAY), members().map { NwayEdit.modeOf(it) })
        assertTrue("no sync of the one taken out is left", now().jobs.none { it.source.provider == d.id || it.target.provider == d.id })
        // Read again, it is what was saved.
        assertEquals(next.targets.map { Triple(it.provider, it.playlistId, it.mode) }, draft().targets.map { Triple(it.provider, it.playlistId, it.mode) })
        assertEquals(group().jobId, members().first().down.id)
    }

    @Test fun aTargetTakenOutAndPutBackKeepsItsSync() {
        val g = old()
        val was = draft()
        val dId = members().first { it.playlist.provider == d.id }.down.id
        // Removed, then the same playlist added again: no sync id in the draft.
        val next = was.copy(targets = was.targets.map { if (it.provider == d.id) it.copy(downId = null) else it })
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, next) })
        assertEquals(dId, members().first { it.playlist.provider == d.id }.down.id)
        assertEquals(4, members().size)
    }

    @Test fun aGroupFromBeforeNamingAFollowerKeepsTheCardsLook() {
        val g = old()
        val src = members().first { it.playlist.provider == a.id }.down.id
        val follower = members().first { it.playlist.provider == b.id }.down.id
        // 2.1.0 left the group naming a follower; the card stands on "a", which the user styled.
        env.store.update { x -> x.copy(groups = x.groups.map { it.copy(jobId = follower) }, jobs = x.jobs.map { if (it.id == src) it.copy(color = "teal", favorite = true) else it }) }
        Nway.remove(env, group(), members().first { it.playlist.provider == d.id })
        val card = now().jobs.first { it.id == src }
        assertEquals("teal", card.color)
        assertTrue(card.favorite)
        assertEquals(src, group().jobId)
    }

    @Test fun makeItTheSourceSwapsTheTwoAndTheOldSourceGoesOnSendingItsChanges() {
        val g = old()
        env.store.update { x -> x.copy(jobs = x.jobs.map { if (it.id == g.jobId) it.copy(color = "teal", favorite = true) else it }) }
        val next = draft().withSource(0)
        assertEquals(b.id, next.source!!.provider)
        assertEquals(listOf(a.id to Mode.TWO_WAY, c.id to Mode.TWO_WAY, d.id to Mode.EXACT), next.targets.map { it.provider to it.mode })
        assertEquals(listOf(NwayEdit.Change.Kind.SOURCE), NwayEdit.changes(group(), members(), next).map { it.kind })
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, next) })
        val src = members().first { it.playlist.provider == b.id }
        assertTrue("the new source is a main member", src.main)
        assertEquals(src.down.id, group().jobId)
        assertEquals("the card's look moved with it", "teal" to true, src.down.color to src.down.favorite)
        assertEquals(b.id, draft().source!!.provider)
        // And it still syncs: a song added on the old source reaches everyone.
        val engine = SyncEngine(env)
        runBlocking { Nway.run(env, engine, group()) }.forEach { assertTrue(it.error, it.ok) }
        a.lists["mix"]!! += a.catalogue.first { it.title == "Song 9" }
        runBlocking { Nway.run(env, engine, group()) }.forEach { assertTrue(it.error, it.ok) }
        for (s in listOf(a, b, c, d)) assertEquals(s.id, listOf(1, 2, 3, 4, 5, 9), songs(s))
    }

    @Test fun theSourceReplacedOrDemotedIsOneChangeToo() {
        val g = old()
        val was = draft()
        // The source is now "c" and "a" leaves the sync altogether.
        val next = was.withSource(1).let { it.copy(targets = it.targets.filter { t -> t.provider != a.id }) }
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, next) })
        assertEquals(listOf(c.id, b.id, d.id), listOf(draft().source!!.provider) + draft().targets.map { it.provider })
        assertEquals(members().first { it.playlist.provider == c.id }.down.id, group().jobId)
        // The only two-way target made the source's exact copy while the source goes: refused whole, nothing written.
        val before = now()
        val bad = draft().copy(source = null)
        assertTrue(runCatching { env.store.commit { NwayEdit.applied(it, g.id, bad) } }.isFailure)
        assertSame(before, now())
    }

    @Test fun theNameTheTimingAndTheLookAreSavedWithIt() {
        val g = old()
        val next = draft().copy(name = "Metal & More")
        assertTrue(env.store.commit { x -> NwayEdit.applied(x, g.id, next, timed = { it.copy(everyMinutes = 180, wifiOnly = true) }, styled = { it.copy(color = "teal") }) })
        assertEquals("Metal & More", group().name)
        val jobs = Nway.jobsOf(now(), g.id)
        assertTrue("every sync of the group runs when it does", jobs.all { it.everyMinutes == 180 && it.wifiOnly })
        assertEquals("the look is the card's alone", listOf(g.jobId), jobs.filter { it.color == "teal" }.map { it.id })
        assertTrue(jobs.all { it.name.startsWith("Metal & More · ") })
        assertTrue(jobs.all { (if (it.source.provider == SharedProvider.ID) it.source else it.target).playlistName == "Metal & More" })
    }

    /**
     * The group's page, "Automatic schedule" (2.1.2): a timing by hand or a saved schedule reaches every
     * sync of the group as one change, with its days, its time and its link; 2.1.1 kept only "Weekly".
     */
    @Test fun aTimedOrLinkedScheduleReachesEverySyncWithItsDayTimeAndLink() {
        val g = old()
        env.store.update { x -> x.copy(jobs = x.jobs + SyncJob("other", "Other", ref(a, "x"), ref(b, "y"))) }
        val other = now().jobs.single { it.id == "other" }
        // Paused, with Wi-Fi only: neither is the schedule's to change.
        env.store.update { x -> x.copy(jobs = x.jobs.map { if (it.id == "other") it else it.copy(enabled = false, wifiOnly = true) }) }
        val members = Nway.jobsOf(now(), g.id).map { it.id }.toSet()
        assertEquals("both halves of each main member and each follower", 6, members.size)

        // By hand: every Saturday at 07:30.
        assertTrue(env.store.commit { NwayEdit.scheduled(it, g.id, null, Schedules.spec(10080, "07:30", listOf(6))) })
        for (j in Nway.jobsOf(now(), g.id)) {
            assertEquals(j.id, listOf(6), j.days); assertEquals(j.id, "07:30", j.at); assertEquals(j.id, 10080, j.everyMinutes)
            assertNull(j.scheduleId); assertFalse(j.enabled); assertTrue(j.wifiOnly)
        }
        assertEquals("Saturday · 07:30", Schedules.spec(10080, "07:30", listOf(6)), Schedules.specOf(Nway.anchor(now(), g)!!))

        // Linked to a saved schedule: Mon and Thu at 06:45, the link kept by the store.
        val early = SavedSchedule("early", "Early", 1440, "06:45", listOf(1, 4))
        assertTrue(env.store.commit { Schedules.save(it, early) })
        assertTrue(env.store.commit { NwayEdit.scheduled(it, g.id, "early", Schedules.spec(60, null, emptyList())) })
        for (j in Nway.jobsOf(now(), g.id)) {
            assertEquals(j.id, "early", j.scheduleId); assertEquals(j.id, listOf(1, 4), j.days); assertEquals(j.id, "06:45", j.at)
        }
        assertEquals(now().jobs.single { it.id == "other" }, other)
        // The schedule edited later: the whole group follows it, still linked.
        assertTrue(env.store.commit { Schedules.save(it, early.copy(at = "05:15", days = listOf(6))) })
        assertTrue(Nway.jobsOf(now(), g.id).all { it.scheduleId == "early" && it.days == listOf(6) && it.at == "05:15" })

        // Set by hand again (Detach): the link goes, the timing stays as given.
        assertTrue(env.store.commit { NwayEdit.scheduled(it, g.id, null, Schedules.spec(360, null, emptyList())) })
        assertTrue(Nway.jobsOf(now(), g.id).all { it.scheduleId == null && it.everyMinutes == 360 && it.days.isEmpty() })
        assertTrue(Schedules.usedBy(now(), "early").isEmpty())
    }

    /** The store refuses the change: not one sync of the group is changed. */
    @Test fun aScheduleThatCannotBeSavedChangesNoSync() {
        val g = old()
        val before = now()
        env.store.failWrites = true
        val saved = env.store.commit { NwayEdit.scheduled(it, g.id, null, Schedules.spec(10080, "07:30", listOf(6))) }
        env.store.failWrites = false
        assertFalse(saved)
        assertSame(before, now())
    }

    @Test fun aDraftThatCannotBeSavedSaysWhy() {
        assertEquals(NwayEdit.Missing.SOURCE, NwayEdit.missing(NwayEdit.Draft("x", null, listOf(item(b)))))
        assertEquals(NwayEdit.Missing.NEW_SOURCE, NwayEdit.missing(NwayEdit.Draft("x", NwayEdit.Item(a.id, null, ""), listOf(item(b)))))
        assertEquals(NwayEdit.Missing.TARGET, NwayEdit.missing(NwayEdit.Draft("x", item(a), emptyList())))
        assertEquals(NwayEdit.Missing.TWICE, NwayEdit.missing(NwayEdit.Draft("x", item(a), listOf(item(b), item(b, Mode.EXACT)))))
        // Two new playlists on one service are two playlists.
        assertNull(NwayEdit.missing(NwayEdit.Draft("x", item(a), listOf(NwayEdit.Item(b.id, null, ""), NwayEdit.Item(b.id, null, "")))))
    }

    // ------------------------------------------------------------ a new one

    @Test fun aNewGroupIsMadeWholeWithEachTargetsWay() {
        val g = NwayEdit.create(env, NwayEdit.Draft("Trip", item(a), listOf(item(b, Mode.EXACT), item(c, Mode.TWO_WAY), item(d))), timed = { it.copy(everyMinutes = 60) }, styled = { it.copy(favorite = true) })
        assertEquals(listOf(g.id), now().groups.map { it.id })
        assertEquals(a.id, draft().source!!.provider)
        assertEquals(listOf(b.id to Mode.EXACT, c.id to Mode.TWO_WAY, d.id to Mode.KEEP), draft().targets.map { it.provider to it.mode })
        assertTrue(Nway.jobsOf(now(), g.id).all { it.everyMinutes == 60 })
        assertEquals(listOf(g.jobId), now().jobs.filter { it.favorite }.map { it.id })
        assertEquals(g.jobId, Nway.anchor(now(), g)!!.id)
        runBlocking { Nway.run(env, SyncEngine(env), g) }.forEach { assertTrue(it.error, it.ok) }
        for (s in listOf(a, b, c, d)) assertEquals(s.id, listOf(1, 2, 3, 4, 5), songs(s))
    }

    @Test fun aNewGroupWithTheIdOfOneHereIsRefusedAndThatOneKeepsItsKey() {
        val g = NwayEdit.create(env, NwayEdit.Draft("Trip", item(a), listOf(item(b))))
        val keys = env.tokens.ids().filter { it.startsWith("shared:") }.associateWith { env.tokens.get(it) }
        assertTrue(runCatching { NwayEdit.create(env, NwayEdit.Draft("Other", item(c), listOf(item(d))), id = g.id) }.isFailure)
        assertEquals(listOf(g), now().groups)
        // Compared as a yes or no: a failure message would print the keys.
        assertTrue("The group's key changed", keys == env.tokens.ids().filter { it.startsWith("shared:") }.associateWith { env.tokens.get(it) })
    }

    @Test fun twoNewGroupsAskedAtOnceWithOneIdMakeOne() {
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val tries = (1..8).map { pool.submit<Result<SharedGroup>> { start.await(); runCatching { NwayEdit.create(env, NwayEdit.Draft("Trip", item(a), listOf(item(b))), id = "0123456789abcdef") } } }
        start.countDown()
        val made = tries.map { it.get() }
        pool.shutdown()
        assertEquals(1, made.count { it.isSuccess })
        assertEquals(listOf(made.single { it.isSuccess }.getOrThrow()), now().groups)
    }

    @Test fun aNewGroupThatCannotBeWrittenLeavesNothingBehind() {
        env.store.failWrites = true
        val made = runCatching { NwayEdit.create(env, NwayEdit.Draft("Trip", item(a), listOf(item(b)))) }
        env.store.failWrites = false
        assertTrue(made.isFailure)
        assertTrue("no group, no sync", now().groups.isEmpty() && now().jobs.isEmpty())
        assertTrue("nor its key", env.tokens.ids().none { it.startsWith("shared:") })
    }

    // ------------------------------------------------------------ Liked songs (2.1.3)

    private val liked = MusicProvider.LIKED_ID
    /** Liked songs read and written; [listsAll] off, as YouTube Music, whose Liked music leaves a liked video out. */
    private class LikedService(id: String, private val listsAll: Boolean) : MemoryService(id) {
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override val likesComeWhole = true
        override val listsEveryLike: Boolean get() = listsAll
    }
    private val l = LikedService("nel", listsAll = true)
    private val y = LikedService("ney", listsAll = false)
    private fun likedItem(s: MemoryService, mode: Mode = Mode.KEEP) = NwayEdit.Item(s.id, liked, "Liked songs", mode = mode)

    private fun withLikes() {
        for (s in listOf(l, y)) {
            s.catalogue += (1..20).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC26" + it.toString().padStart(5, '0')) }
            s.lists[liked] = (1..3).map { n -> s.catalogue.first { it.title == "Song $n" } }.toMutableList()
        }
        Providers.testDoubles = listOf(a, b, c, d, l, y)
    }

    @Test fun likedSongsIsOfferedOnlyTheWaysThatLoseNothing() {
        withLikes()
        // A playlist: every way, and the source.
        assertEquals(Mode.entries, NwayEdit.modes(b.id, "mix"))
        assertTrue(NwayEdit.canBeSource(b.id, "mix"))
        // Liked songs that list every like: the source, two-way or keeping its additions; never an exact copy (it would unlike the rest).
        assertEquals(listOf(Mode.KEEP, Mode.TWO_WAY), NwayEdit.modes(l.id, liked))
        assertTrue(NwayEdit.canBeSource(l.id, liked))
        // Liked songs that leave some likes out: only a target that keeps its additions.
        assertEquals(listOf(Mode.KEEP), NwayEdit.modes(y.id, liked))
        assertFalse(NwayEdit.canBeSource(y.id, liked))
        // A service without liked songs offers none.
        assertFalse(NwayEdit.canBeSource(a.id, liked))
        // The draft says why it cannot be saved, and changing a playlist keeps the way where it can.
        assertNull(NwayEdit.missing(NwayEdit.Draft("x", likedItem(l), listOf(item(b, Mode.EXACT), likedItem(y)))))
        assertNull(NwayEdit.missing(NwayEdit.Draft("x", item(a), listOf(likedItem(l, Mode.TWO_WAY)))))
        fun why(d: NwayEdit.Draft) = NwayEdit.problem(env, d)?.why
        assertNull(why(NwayEdit.Draft("x", likedItem(l), listOf(item(b, Mode.EXACT), likedItem(y)))))
        assertEquals(Why.LIKES_NOT_ALL_LISTED, why(NwayEdit.Draft("x", likedItem(y), listOf(item(b)))))
        assertEquals(Why.LIKES_NOT_ALL_LISTED, why(NwayEdit.Draft("x", item(a), listOf(likedItem(y, Mode.TWO_WAY)))))
        assertEquals(Why.LIKES_WOULD_GO, why(NwayEdit.Draft("x", item(a), listOf(likedItem(l, Mode.EXACT)))))
        assertEquals(Mode.KEEP, NwayEdit.fitted(likedItem(y), Mode.TWO_WAY).mode)
        assertEquals(Mode.TWO_WAY, NwayEdit.fitted(likedItem(l), Mode.TWO_WAY).mode)
        assertEquals(Mode.EXACT, NwayEdit.fitted(item(b), Mode.EXACT).mode)
        // Nor can the store be given one another way.
        assertTrue(runCatching { NwayEdit.create(env, NwayEdit.Draft("x", likedItem(y), listOf(item(b)))) }.isFailure)
        assertTrue(now().groups.isEmpty() && now().jobs.isEmpty())
    }

    @Test fun aSyncWithLikedSongsAsTheSourceIsMadeEditedAndRun() {
        withLikes()
        val g = NwayEdit.create(env, NwayEdit.Draft("My likes", likedItem(l), listOf(item(b), likedItem(y))))
        val read = draft()
        assertEquals(l.id to liked, read.source!!.provider to read.source!!.playlistId)
        assertEquals(listOf(b.id to Mode.KEEP, y.id to Mode.KEEP), read.targets.map { it.provider to it.mode })
        assertNull(NwayEdit.missing(read))
        assertTrue(env.logs.any { it.contains("created, 3 members: nel liked songs source, neb keep, ney liked songs keep") })
        // Saved untouched: the very same store.
        val before = now()
        assertSame(before, NwayEdit.applied(before, g.id, read))
        runBlocking { Nway.run(env, SyncEngine(env), g) }.forEach { assertTrue(it.error, it.ok) }
        assertEquals(listOf(1, 2, 3), songs(b))
        // Edited: b two-way, a playlist made the source; Liked songs goes on sending its changes, as an old source does.
        val edited = read.copy(targets = listOf(item(b, Mode.TWO_WAY).copy(downId = read.targets[0].downId), read.targets[1])).withSource(0)
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, edited) })
        val after = draft()
        assertEquals(b.id, after.source!!.provider)
        assertEquals(setOf(l.id to Mode.TWO_WAY, y.id to Mode.KEEP), after.targets.map { it.provider to it.mode }.toSet())
        // A Liked songs that hides likes made two-way: not saved.
        val bad = after.copy(targets = after.targets.map { if (it.provider == y.id) it.copy(mode = Mode.TWO_WAY) else it })
        assertEquals(Why.LIKES_NOT_ALL_LISTED, NwayEdit.problem(env, bad, after)?.why)
        assertTrue(runCatching { NwayEdit.applied(now(), g.id, bad) }.isFailure)
        // Run again: nothing lost, the likes everywhere.
        repeat(2) { runBlocking { Nway.run(env, SyncEngine(env), g) }.forEach { assertTrue(it.error, it.ok) } }
        assertEquals(listOf(1, 2, 3), songs(b))
        assertEquals(listOf(1, 2, 3), l.lists[liked]!!.map { it.title.removePrefix("Song ").toInt() }.sorted())
    }

    @Test fun likedSongsIsAddedAsATargetAndChangesItsWayInAnExistingGroup() {
        withLikes()
        val g = NwayEdit.create(env, NwayEdit.Draft("Trip", item(a), listOf(item(b))))
        val start = draft()
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, start.copy(targets = start.targets + likedItem(l))) })
        assertEquals(listOf(b.id to "mix", l.id to liked), draft().targets.map { it.provider to it.playlistId })
        val member = members().first { it.playlist.playlistId == liked }
        assertTrue(member.keepMine)
        assertTrue(member.down.name.endsWith("· Liked songs"))
        // Two-way, then back to keeping its additions; never an exact copy.
        val two = draft().let { d -> d.copy(targets = d.targets.map { if (it.provider == l.id) it.copy(mode = Mode.TWO_WAY) else it }) }
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, two) })
        assertTrue(members().first { it.playlist.playlistId == liked }.main)
        val exact = draft().let { d -> d.copy(targets = d.targets.map { if (it.provider == l.id) it.copy(mode = Mode.EXACT) else it }) }
        assertTrue(runCatching { NwayEdit.applied(now(), g.id, exact) }.isFailure)
        assertTrue(runCatching { Nway.withRole(now(), g.id, member.down.id, main = false, keepMine = false) }.isFailure)
        val keep = draft().let { d -> d.copy(targets = d.targets.map { if (it.provider == l.id) it.copy(mode = Mode.KEEP) else it }) }
        // The log names it as "liked songs", never by an id.
        assertEquals("saved: nel liked songs two_way -> keep", NwayEdit.logLine(NwayEdit.changes(g, members(), keep)))
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, keep) })
        assertTrue(members().first { it.playlist.playlistId == liked }.keepMine)
        // The same member all along: its sync, its review, its history.
        assertEquals(member.down.id, members().first { it.playlist.playlistId == liked }.down.id)
    }

    @Test fun `All main makes every target two-way and leaves the source and names alone`() {
        val d = NwayEdit.Draft("g", item(a), listOf(item(b, Mode.EXACT), item(c, Mode.KEEP), item(d, Mode.TWO_WAY)))
        assertFalse(d.allMain)
        val all = d.withAllMain()
        assertTrue(all.allMain)
        assertEquals(listOf(Mode.TWO_WAY, Mode.TWO_WAY, Mode.TWO_WAY), all.targets.map { it.mode })
        assertEquals(d.source, all.source)
        assertEquals(d.targets.map { it.provider }, all.targets.map { it.provider })
        assertEquals(all, all.withAllMain())
    }

    @Test fun `All main is not offered without targets`() {
        assertFalse(NwayEdit.Draft("g", item(a), emptyList()).allMain)
    }

    @Test fun `All main keeps Liked songs that cannot send their changes on keeping additions`() {
        val liked = NwayEdit.Item(b.id, MusicProvider.LIKED_ID, "Liked", mode = Mode.KEEP)
        val all = NwayEdit.Draft("g", item(a), listOf(item(c, Mode.EXACT), liked)).withAllMain()
        assertEquals(Mode.TWO_WAY, all.targets[0].mode)
        assertEquals(NwayEdit.fitted(liked, Mode.TWO_WAY).mode, all.targets[1].mode)
    }

    // ------------------------------------------------------------ the rule (2.5): what each playlist can do

    /** Adds songs and never takes one out, as LiveOne, or Apple Music where it refused. */
    private class AddsOnly(id: String) : MemoryService(id) { override val canRemoveTracks = false }
    /** A service that signs in: its listing says whose each playlist is, and [down] fails it. */
    private class SignedIn(id: String) : MemoryService(id) {
        override val requiresAuth = true
        val followed = HashSet<String>()
        var down = false
        var asked = 0
        override suspend fun playlists(ctx: com.xlollx.songport.platform.Env): List<com.xlollx.songport.model.Playlist> {
            asked++
            if (down) throw com.xlollx.songport.model.ProviderException("$serviceId: not now")
            return super.playlists(ctx).map { it.copy(ownedByMe = it.id !in followed) }
        }
    }
    private val u = AddsOnly("neu")
    private val s = SignedIn("nes")
    private fun withOthers() { u.lists["mix"] = ArrayList(); s.lists["mix"] = ArrayList(); s.lists["theirs"] = ArrayList(); s.followed += "theirs"; Providers.testDoubles = listOf(a, b, c, d, u, s) }
    private fun refused(block: () -> Unit): Why = (runCatching(block).exceptionOrNull() as? NwayEdit.Refused)?.problem?.why ?: throw AssertionError("not refused")

    @Test fun aServiceThatCannotRemoveIsNeverKeptEqual() {
        withOthers()
        assertEquals("nothing but adding", listOf(Mode.KEEP), NwayEdit.modes(u.id, "mix"))
        assertFalse(NwayEdit.canBeSource(u.id, "mix"))
        assertTrue("it can still be the one the others copy from", NwayEdit.canBeSource(u.id, "mix", equal = false))
        assertEquals(Why.CANNOT_REMOVE, refused { NwayEdit.create(env, NwayEdit.Draft("x", item(a), listOf(item(u, Mode.TWO_WAY)))) })
        assertEquals("nor as the source of others kept equal", Why.CANNOT_REMOVE, refused { NwayEdit.create(env, NwayEdit.Draft("x", item(u), listOf(item(a, Mode.TWO_WAY)))) })
        assertTrue(now().groups.isEmpty() && now().jobs.isEmpty())
        // It receives, or gives to playlists that only follow.
        NwayEdit.create(env, NwayEdit.Draft("x", item(a), listOf(item(b, Mode.TWO_WAY), item(u))))
        NwayEdit.create(env, NwayEdit.Draft("y", item(u), listOf(item(b, list = "other"))))
        // Every way in is closed the same: the group's own page and its "All main".
        val g = now().groups.first { it.name == "x" }
        val m = Nway.members(env, g).first { it.playlist.provider == u.id }
        assertEquals(Why.CANNOT_REMOVE, refused { Nway.setMain(env, g, m, true) })
        assertEquals(Why.CANNOT_REMOVE, refused { Nway.setSource(env, g, m) })
        assertEquals(Why.CANNOT_REMOVE, refused { Nway.create(env, "z", listOf(ref(a) to true, ref(u) to true)) })
        val all = NwayEdit.draftOf(g, Nway.members(env, g)).withAllMain(env)
        assertEquals(listOf(b.id to Mode.TWO_WAY, u.id to Mode.KEEP), all.targets.map { it.provider to it.mode })
    }

    @Test fun anExactCopyThatCannotRemoveIsNotOfferedYetStillTaken() {
        withOthers()
        assertFalse(Mode.EXACT in NwayEdit.modes(u.id, "mix"))
        val g = NwayEdit.create(env, NwayEdit.Draft("x", item(a), listOf(item(u, Mode.EXACT))))
        assertEquals(listOf(Mode.EXACT), NwayEdit.draftOf(g, Nway.members(env, g)).targets.map { it.mode })
    }

    @Test fun whoseAPlaylistIsIsAskedOnlyWhereItMatters() = runBlocking {
        withOthers()
        // Someone else's: it can give, never be written to.
        val theirs = NwayEdit.Item(s.id, "theirs", "theirs")
        assertNull(NwayEdit.problem(env, NwayEdit.looked(env, NwayEdit.Draft("x", theirs, listOf(item(a))))))
        assertEquals("nobody asked: it only gives", 0, s.asked)
        assertEquals(Why.NOT_YOURS, refused { runBlocking { NwayEdit.checked(env, NwayEdit.Draft("x", theirs, listOf(item(a, Mode.TWO_WAY)))) } })
        assertEquals(Why.NOT_YOURS, refused { runBlocking { NwayEdit.checked(env, NwayEdit.Draft("x", item(a), listOf(theirs))) } })
        assertEquals("a list it does not have", Why.NOT_YOURS, refused { runBlocking { NwayEdit.checked(env, NwayEdit.Draft("x", item(a), listOf(item(s, list = "gone")))) } })
        assertEquals("one listing for each time", 3, s.asked)
        assertEquals(true, NwayEdit.checked(env, NwayEdit.Draft("x", item(a), listOf(item(s, Mode.TWO_WAY)))).targets.single().owned)
        // No answer: nothing is known, and nothing refused.
        s.down = true
        assertNull(NwayEdit.checked(env, NwayEdit.Draft("x", item(a), listOf(item(s, Mode.TWO_WAY)))).targets.single().owned)
    }

    @Test fun aGroupSavedBeforeIsNeverRefusedForWhatItAlreadyIs() {
        withOthers()
        // As 2.4.6 allowed it on Desktop/Docker: two-way with a service that cannot remove, from a playlist of someone else's.
        val g = NwayEdit.create(env, NwayEdit.Draft("Old", NwayEdit.Item(s.id, "theirs", "theirs"), listOf(item(b))))
        val up = SharedGroups.jobsFor(g.copy(jobId = "uuuudown", twinId = "uuuuup"), ref(u))
        env.store.update { it.copy(jobs = it.jobs + up.first + up.second) }
        val was = draft()
        assertEquals(Mode.TWO_WAY, was.targets.first { it.provider == u.id }.mode)
        assertNull(NwayEdit.problem(env, was, was))
        assertSame("saved untouched: the very same store", now(), NwayEdit.applied(now(), g.id, was))
        // Its name, another target, one taken out: none of them asks anything of the ones left as they are.
        runBlocking {
            for (next in listOf(was.copy(name = "New name"), was.copy(targets = was.targets + item(c)), was.copy(targets = was.targets + item(c, Mode.TWO_WAY)), was.copy(targets = was.targets.filter { it.provider != b.id }))) {
                val ready = NwayEdit.checked(env, next, was)
                assertTrue(NwayEdit.applied(now(), g.id, ready) != now())
            }
        }
        assertEquals("and nobody was asked whose they are", 0, s.asked)
        // Its page can say what does not fit, and why.
        assertEquals(listOf(u.id to Why.CANNOT_REMOVE), NwayEdit.misfits(env, was).map { it.item.provider to it.why })
        // Made to follow, it stays so: two-way again is a new choice, and is refused.
        val follows = was.copy(targets = was.targets.map { if (it.provider == u.id) it.copy(mode = Mode.KEEP) else it })
        assertTrue(env.store.commit { NwayEdit.applied(it, g.id, follows) })
        assertEquals(Why.CANNOT_REMOVE, refused { NwayEdit.applied(now(), g.id, was) })
    }

    @Test fun aServiceThatIsNotHereDecidesNothing() {
        val g = old()
        Providers.testDoubles = listOf(a, b)
        val was = draft()
        assertNull(NwayEdit.problem(env, was.copy(targets = was.targets.map { it.copy(mode = Mode.TWO_WAY) }), was))
        assertTrue(NwayEdit.applied(now(), g.id, was.copy(name = "Other")) != now())
    }
}
