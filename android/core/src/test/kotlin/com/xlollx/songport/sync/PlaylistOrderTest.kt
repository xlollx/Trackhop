package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistOrder.By
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A playlist put in order on its service: only moves, a copy first, the outcome compared, and the way back. */
class PlaylistOrderTest {
    /** Moves its songs one by one, as Spotify does; [stopAfter] moves the service refuses. */
    private class Mover(id: String) : MemoryService(id) {
        var stopAfter = Int.MAX_VALUE
        var moves = 0
        var calls = 0
        var writes = 0
        var whole = false
        var alone = false
        var quota = false
        var can = true
        /** How many readings after a write still show the list of before it. */
        var late = 0
        private var stale: List<Track>? = null
        /** What somebody else does right before a reading. */
        var beforeRead: () -> Unit = {}
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            beforeRead()
            stale?.let { if (late-- > 0) return it else stale = null }
            return super.tracks(ctx, playlistId)
        }
        /** What somebody else does while the songs are moved. */
        var meanwhile: () -> Unit = {}
        override val canReorder get() = can
        override val reorderWritesWhole get() = whole
        override val ordersAlone get() = alone
        override val movesCostQuota get() = quota
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++; super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++; super.removeTracks(ctx, playlistId, tracks) }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            if (!MusicProvider.addsInOrder()) throw Reorder.Skipped("outside OrderedAdds")
            calls++
            if (late > 0) stale = lists[playlistId]!!.toList()
            if (whole) { lists[playlistId] = ordered.toMutableList(); return }
            for ((from, to) in Reorder.moves(current.map { it.id }, ordered.map { it.id })) {
                if (moves >= stopAfter) throw ProviderException("the service said no")
                lists[playlistId]!!.let { it.add(to, it.removeAt(from)) }
                moves++
            }
            meanwhile()
        }
    }

    private lateinit var env: ContractEnv
    private val svc = Mover("mov")
    private val other = Mover("oth")
    private val pause = shrinkRereadMs

    private fun t(id: String, title: String, artist: String = "Band", album: String = "", year: Int = 0, added: Long = 0, bpm: Double = 0.0) =
        Track(id, title, listOf(artist), album, 200_000, year = year, addedAt = added, bpm = bpm)
    private val four = listOf(
        t("c", "Cinder", "Abel", "Two", 2001, 30, 90.0), t("a", "ámbar", "Zed", "One", 0, 10, 140.5),
        t("d", "Dune", "Mo", "Two", 1980, 20), t("b", "Birch", "Abel", "One", 2020, 40, 60.0),
    )

    @Before fun setUp() {
        shrinkRereadMs = 0
        env = ContractEnv()
        Providers.testDoubles = listOf(svc, other)
        svc.lists["p"] = four.toMutableList(); svc.names["p"] = "Mix"
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = pause; RunCopies.maxBytes = null }

    private fun ids(l: List<Track> = svc.lists["p"]!!) = l.joinToString("") { it.id }
    private fun look(p: MusicProvider = svc, id: String = "p") = runBlocking { PlaylistOrder.look(env, p, p.playlists(env).first { it.id == id }) }
    private fun run(by: By, backwards: Boolean = false, seed: Long = 0, pause: Boolean = false) = runBlocking { PlaylistOrder.run(env, look().plan(env, by, backwards, seed), pause) }
    private fun undo() = runBlocking { PlaylistOrder.undo(env, look()) }

    // ------------------------------------------------------------------ the orders

    @Test fun eachOrderAndItsReverseLeaveTheUnknownLast() {
        fun o(by: By, back: Boolean = false) = ids(look().plan(env, by, back).wanted)
        assertEquals("abcd", o(By.TITLE)); assertEquals("dcba", o(By.TITLE, true))
        assertEquals("the same artist: by album", "bcda", o(By.ARTIST))
        assertEquals("the artists turned round, not their songs", "adbc", o(By.ARTIST, true))
        assertEquals("bacd", o(By.ALBUM)); assertEquals("cdba", o(By.ALBUM, true))
        assertEquals("adcb", o(By.ADDED)); assertEquals("bcda", o(By.ADDED, true))
        assertEquals("no year: last", "dcba", o(By.YEAR)); assertEquals("and last the other way round too", "bcda", o(By.YEAR, true))
        assertEquals("bcad", o(By.TEMPO)); assertEquals("acbd", o(By.TEMPO, true))
        assertEquals(1, look().plan(env, By.YEAR).unknown)
    }

    @Test fun oneSeedOneShuffleWhateverTheOrderItStartsFrom() {
        val songs = (1..60).map { t("s$it", "Song $it") } + t("s1", "Song 1")
        val once = PlaylistOrder.shuffled(songs, 7)
        assertEquals(songs.map { it.id }.sorted(), once.map { it.id }.sorted())
        assertEquals(once.map { it.id }, PlaylistOrder.shuffled(songs.asReversed(), 7).map { it.id })
        assertFalse(once.map { it.id } == PlaylistOrder.shuffled(songs, 8).map { it.id })
        assertFalse(once.map { it.id } == songs.map { it.id })
    }

    @Test fun anOrderNothingIsKnownForIsOffWithItsReason() {
        svc.lists["p"] = mutableListOf(Track("x", "X", listOf("A")), Track("w", "W", listOf("B")))
        val l = look()
        assertEquals(setOf(By.ALBUM, By.ADDED, By.YEAR, By.TEMPO), l.off.keys)
        assertEquals(env.text("order_off_tempo", "mov"), l.plan(env, By.TEMPO).problem)
        assertFalse(l.plan(env, By.TEMPO).ready)
        assertTrue(l.plan(env, By.TITLE).ready)
    }

    @Test fun theSamePlanHasTheSameNameAndAnotherOneAnother() {
        val l = look()
        fun name(by: By, back: Boolean = false, seed: Long = 1) = l.plan(env, by, back, seed).shown
        assertEquals("the number is the shuffle's only", name(By.TITLE), name(By.TITLE, seed = 2))
        assertEquals("and a shuffle has no other way round", name(By.SHUFFLE), name(By.SHUFFLE, back = true))
        assertEquals(4, setOf(name(By.TITLE), name(By.TITLE, back = true), name(By.SHUFFLE), name(By.SHUFFLE, seed = 2)).size)
    }

    // ------------------------------------------------------------------ on the service

    @Test fun songsAreMovedNeverTakenOutAndTheOrderComesBack() {
        val r = run(By.TITLE)
        assertTrue(r.toString(), r.done && r.moved)
        assertEquals("abcd", ids())
        assertEquals("no song was added or taken out", 0, svc.writes)
        val l = look()
        assertNotNull(l.undo)
        assertTrue(l.plan(env, By.TITLE).let { it.moves == 0 && !it.ready && it.problem == null })
        assertTrue(undo().done)
        assertEquals("cadb", ids())
        assertNull("used up", look().undo)
        assertEquals(0, svc.writes)
    }

    @Test fun twoOrdersGoBackOneByOne() {
        run(By.TITLE); run(By.ARTIST)
        assertEquals("bcda", ids())
        undo(); assertEquals("abcd", ids())
        undo(); assertEquals("cadb", ids())
    }

    @Test fun songsThatCameSinceStayAtTheEndWhenItGoesBack() {
        run(By.TITLE)
        svc.lists["p"]!!.add(1, t("n", "New")); svc.lists["p"]!!.removeAll { it.id == "d" }
        assertTrue(undo().done)
        assertEquals("cabn", ids())
    }

    @Test fun aSongThatIsThereTwiceIsPutInOrderToo() {
        svc.lists["p"] = mutableListOf(four[0], four[3], four[0], four[1])
        assertTrue(run(By.TITLE).done)
        assertEquals("abcc", ids())
        assertTrue(undo().done)
        assertEquals("cbca", ids())
    }

    @Test fun stoppedHalfWayEverySongIsThereItGoesOnAndItGoesBack() {
        svc.lists["p"] = (1..30).map { t("s$it", "Song ${(99 - it)}") }.toMutableList()
        val before = svc.lists["p"]!!.map { it.id }
        svc.stopAfter = 5
        val r = run(By.TITLE)
        assertTrue(r.toString(), !r.done && r.moved && r.came == 0 && r.went == 0)
        assertEquals("the service said no", r.why)
        assertTrue(PlaylistOrder.words(env, r).toString(), env.text("order_part", "Mix") in PlaylistOrder.words(env, r))
        assertEquals(before.sorted(), svc.lists["p"]!!.map { it.id }.sorted())
        svc.stopAfter = Int.MAX_VALUE
        assertTrue(run(By.TITLE).done)
        assertEquals(before.asReversed(), svc.lists["p"]!!.map { it.id })
        assertEquals("the order it had before the first try, and no other", 1, RunCopies.of(env, "mov", "p").size)
        assertTrue(undo().done)
        assertEquals("one Undo", before, svc.lists["p"]!!.map { it.id })
        assertNull(look().undo)
    }

    /** Stopped, and stopped again, and then another order chosen: the order to go back to is still the first. */
    @Test fun everyStopKeepsTheFirstOrder() {
        svc.lists["p"] = (1..30).map { t("s$it", "Song ${(99 - it)}", "Band ${it % 7}") }.toMutableList()
        val before = svc.lists["p"]!!.map { it.id }
        svc.stopAfter = 3; run(By.TITLE)
        svc.stopAfter = 5; run(By.TITLE)
        svc.stopAfter = svc.moves; assertFalse("nothing moved this time: the copy stays", run(By.TITLE).moved)
        svc.stopAfter = Int.MAX_VALUE; assertTrue(run(By.ARTIST).done)
        assertTrue(undo().done)
        assertEquals(before, svc.lists["p"]!!.map { it.id })
        // An undo that stops is gone on with too.
        run(By.TITLE); svc.stopAfter = svc.moves + 4
        assertFalse(undo().done)
        svc.stopAfter = Int.MAX_VALUE; run(By.ARTIST); undo()
        assertEquals(before, svc.lists["p"]!!.map { it.id })
    }

    @Test fun anotherSongSinceTheStopIsAnotherList() {
        svc.stopAfter = 1; run(By.TITLE); svc.stopAfter = Int.MAX_VALUE
        svc.lists["p"]!!.add(t("n", "New"))
        val now = ids()
        assertTrue(run(By.TITLE).done)
        undo()
        assertEquals(now, ids())
    }

    @Test fun withTheCopiesOffTwoOrdersGoBackOneByOne() {
        DestinationCopies.setKeep(env, 0)
        twoOrdersGoBackOneByOne()
        run(By.TITLE)
        DestinationCopies.setKeep(env, 1); DestinationCopies.setKeep(env, 0)
        assertNotNull("turning the syncs' copies off is about those", look().undo)
    }

    /** The syncs' copies, and the room they are given, take none of these away. */
    @Test fun theCopiesOfTheSyncsPushNoOrderOut() {
        DestinationCopies.setKeep(env, 1)
        run(By.TITLE)
        svc.lists["q"] = four.toMutableList(); svc.names["q"] = "Other"
        fun sync(list: String, n: Int) {
            other.lists[list] = (four + (0..n).map { t("n$n-$it", "New $n $it") }).toMutableList(); other.names[list] = "Mix"
            svc.catalogue += other.lists[list]!!
            env.store.upsertJob(SyncJob(id = list, name = list, source = PlaylistRef("oth", list, "Mix"), target = PlaylistRef("mov", list, "Mix")))
            assertNull(runBlocking { SyncEngine(env).run(env.store.job(list)!!) }.error)
            PlaylistHistory.settle()
        }
        repeat(3) { sync("p", it) }
        assertEquals(listOf(true, false), RunCopies.of(env, "mov", "p").map { it.ofOrder })
        RunCopies.maxBytes = 1
        sync("q", 7)
        assertEquals("only the order's is left", listOf(true), RunCopies.of(env, "mov", "p").map { it.ofOrder })
        assertEquals("cadb", ids(RunCopies.lists(env, "mov", "p").single().second))
    }

    /** The service took the order and still lists the old one: not the same as a refusal. */
    @Test fun aServiceThatListsLateKeepsTheCopyAndThePause() {
        other.lists["p"] = four.toMutableList()
        job("back", other, svc, keep = true)
        svc.late = 3
        val r = run(By.TITLE, pause = true)
        assertFalse(r.done)
        assertEquals(listOf(env.text("order_late", "Mix", "mov"), env.text("undo_paused", "back")), PlaylistOrder.words(env, r))
        assertFalse(env.store.job("back")!!.enabled)
        assertEquals("Mix", env.store.data.undoPauses.single().playlist)
        assertEquals("abcd", ids())
        assertNotNull(look().undo)
        // It was done after all: the next order has a copy of its own.
        run(By.ARTIST); undo()
        assertEquals("abcd", ids())
        undo()
        assertEquals("cadb", ids())
    }

    @Test fun anOlderCopyIsFoundWhenTheNewestIsWhatIsThere() {
        run(By.TITLE); run(By.ARTIST)
        // Back by hand, or by another app: the newest copy has nothing to bring back.
        svc.lists["p"] = "abcd".map { c -> four.first { it.id == "$c" } }.toMutableList()
        assertTrue(undo().done)
        assertEquals("cadb", ids())
        assertNull("the newer one went with it", look().undo)
    }

    @Test fun nothingLeftToMoveTheSyncsAreOnAgain() {
        other.lists["p"] = four.toMutableList()
        run(By.TITLE)
        job("back", other, svc, keep = true)
        val look = look()
        svc.lists["p"] = four.toMutableList()
        val r = runBlocking { PlaylistOrder.undo(env, look, pause = true) }
        assertTrue(r.toString(), r.done && !r.moved && r.paused.isEmpty())
        assertTrue(env.store.job("back")!!.enabled)
    }

    /** One call names every song: what came since the plan would leave the playlist, or be put where nobody asked. */
    @Test fun anOrderInOneCallIsNotSentWhenTheListChangedMeanwhile() {
        svc.whole = true; svc.alone = true
        val plan = look().plan(env, By.TITLE)
        // The list was read and copied; then somebody adds a song.
        svc.beforeRead = { if (RunCopies.of(env, "mov", "p").isNotEmpty() && svc.lists["p"]!!.size == 4) svc.lists["p"]!!.add(t("n", "New")) }
        val e = assertThrows(ProviderException::class.java) { runBlocking { PlaylistOrder.run(env, plan) } }
        assertEquals(env.text("order_changed"), e.message)
        assertEquals("cadbn", ids()); assertEquals(0, svc.calls)
        assertTrue(RunCopies.of(env, "mov", "p").isEmpty())
    }

    @Test fun theLanguageOfThePersonOrders() {
        val l = listOf(t("z", "Zebra"), t("a", "Ärger"), t("b", "Bar"))
        assertEquals("abz", ids(PlaylistOps.order(l, By.TITLE, false, java.util.Locale.GERMAN)))
        assertEquals("bza", ids(PlaylistOps.order(l, By.TITLE, false, java.util.Locale("sv"))))
        svc.lists["p"] = l.toMutableList()
        env.locale = java.util.Locale("sv")
        assertEquals("bza", ids(look().plan(env, By.TITLE).wanted))
    }

    @Test fun refusedAtOnceNothingMovedAndNothingToUndo() {
        svc.stopAfter = 0
        val r = run(By.TITLE)
        assertTrue(r.toString(), !r.done && !r.moved)
        assertEquals("cadb", ids())
        assertNull(look().undo)
        assertTrue(RunCopies.of(env, "mov", "p").isEmpty())
    }

    @Test fun aPlaylistChangedSinceThePreviewIsLeftAsItIs() {
        val plan = look().plan(env, By.TITLE)
        svc.lists["p"]!!.add(t("n", "New"))
        assertThrows(ProviderException::class.java) { runBlocking { PlaylistOrder.run(env, plan) } }.also { assertEquals(env.text("order_changed"), it.message) }
        assertEquals("cadbn", ids())
        assertEquals(0, svc.calls)
        assertFalse(plan.shown == look().plan(env, By.TITLE).shown)
    }

    @Test fun aSongThatComesMeanwhileIsSaid() {
        svc.meanwhile = { svc.lists["p"]!!.add(t("n", "New")) }
        val r = run(By.TITLE)
        assertEquals(1 to 0, r.came to r.went)
        assertEquals(listOf(env.text("order_changed_meanwhile", "Mix", 1, 0)), PlaylistOrder.words(env, r))
    }

    @Test fun aListingNotWholeIsNotTouched() {
        repeat(9) { svc.shortReads += 1 }
        val l = runBlocking { PlaylistOrder.look(env, svc, Playlist("p", "Mix", 40)) }
        assertNotNull(l.problem)
        assertThrows(ProviderException::class.java) { runBlocking { PlaylistOrder.run(env, l.plan(env, By.TITLE)) } }
        assertEquals("cadb", ids()); assertEquals(0, svc.calls)
    }

    // ------------------------------------------------------------------ where it is off

    @Test fun whereThePlaylistWouldBeWrittenAgainItIsOff() {
        svc.whole = true
        assertEquals(env.text("order_off_rewrite", "mov"), look().problem)
        assertThrows(ProviderException::class.java) { run(By.TITLE) }
        assertEquals(0, svc.calls)
        // The order alone, in one call: every song keeps its place in the playlist.
        svc.alone = true
        assertTrue(run(By.TITLE).done)
        assertEquals("abcd", ids())
        svc.can = false
        assertEquals(env.text("order_off_none", "mov"), look().problem)
    }

    @Test fun onlyAPlaylistOfThePersonsOwn() {
        fun problem(p: Playlist) = runBlocking { PlaylistOrder.look(env, svc, p) }.problem
        assertEquals(env.text("order_off_not_yours"), problem(Playlist("p", "Mix", 4, ownedByMe = false)))
        assertEquals(env.text("order_off_likes"), problem(Playlist(MusicProvider.LIKED_ID, "Liked")))
        svc.lists["p"] = (0..PlaylistOrder.MAX_SONGS).map { t("s$it", "Song $it") }.toMutableList()
        assertEquals(env.text("order_off_long", PlaylistOrder.MAX_SONGS, PlaylistOrder.MAX_SONGS + 1), look().problem)
    }

    @Test fun movesThatTheDaysQuotaDoesNotCoverAreNotBegun() {
        svc.quota = true
        assertEquals(200, PlaylistOrder.movesLeft(env, svc))
        QuotaMeter.add(env, "mov", QuotaMeter.YOUTUBE_DAILY - 60)
        val plan = look().plan(env, By.TITLE)
        assertEquals(env.text("order_off_quota", "mov", plan.moves, 1), plan.problem)
        assertThrows(ProviderException::class.java) { runBlocking { PlaylistOrder.run(env, plan) } }
        assertEquals(0, svc.calls)
        svc.lists["p"] = mutableListOf(four[1], four[0], four[3], four[2])
        assertEquals("one move is what is left", 1 to null, look().plan(env, By.TITLE).let { it.moves to it.problem })
    }

    // ------------------------------------------------------------------ the syncs, the copies

    private fun job(id: String, from: Mover, to: Mover, keep: Boolean, minutes: Int = 60, archive: Boolean = false) = env.store.upsertJob(
        SyncJob(id = id, name = id, source = PlaylistRef(from.serviceId, "p", "Mix"), target = PlaylistRef(to.serviceId, "p", "Mix"), keepOrder = keep, archive = archive, everyMinutes = minutes),
    )

    @Test fun theSyncsThatWouldUndoItAreNamedAndCanBePaused() {
        other.lists["p"] = four.toMutableList()
        job("back", other, svc, keep = true); job("adds", other, svc, keep = false); job("grows", other, svc, keep = true, archive = true); job("on", svc, other, keep = true)
        val l = look()
        assertEquals(listOf("back" to PlaylistOrder.Effect.BACK, "adds" to PlaylistOrder.Effect.ADDS, "grows" to PlaylistOrder.Effect.ADDS, "on" to PlaylistOrder.Effect.CARRIED), l.syncs.map { it.sync.name to it.effect })
        assertEquals(listOf("back", "on"), l.syncs.filter { it.toPause }.map { it.sync.name })
        val r = run(By.TITLE, pause = true)
        assertEquals(listOf("back", "on"), r.paused)
        assertEquals(listOf("adds", "grows"), env.store.data.jobs.filter { it.enabled }.map { it.id })
    }

    @Test fun nothingMovedNoSyncStaysPaused() {
        other.lists["p"] = four.toMutableList()
        job("back", other, svc, keep = true)
        svc.stopAfter = 0
        assertTrue(run(By.TITLE, pause = true).paused.isEmpty())
        assertTrue(env.store.job("back")!!.enabled)
    }

    @Test fun theCopyIsMadeAlsoWithTheOthersOffAndTheTimeMachineNamesIt() {
        DestinationCopies.setKeep(env, 0); PlaylistHistory.setDays(env, 0)
        run(By.TITLE)
        val copy = RunCopies.of(env, "mov", "p").single()
        assertTrue(copy.ofOrder)
        val m = TimeMachine.moments(env, svc, "p", "Mix").single()
        assertEquals(TimeMachine.From.ORDER, m.from)
        assertEquals("o${copy.at}", m.id)
        assertNotNull(TimeMachine.moment(env, svc, "p", "Mix", m.id))
        assertEquals("cadb", ids(m.tracks))
    }
}
