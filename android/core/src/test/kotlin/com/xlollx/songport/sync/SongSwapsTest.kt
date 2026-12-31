package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider.EntryProof
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** "This is no longer your version": what is one, what is not, who did it, and the two answers. */
class SongSwapsTest {
    private lateinit var env: ContractEnv
    private lateinit var svc: Service
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = System.currentTimeMillis() - 10 * day

    private open class Service(var proof: EntryProof) : MemoryService("svc") {
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override fun entryProof(playlistId: String) = proof
        override val detectsUnplayable: Boolean get() = true
        override val removesSingleEntry: Boolean get() = proof == EntryProof.ENTRY_ID
        var offers: Map<String, Offer> = emptyMap()
        var kind_: ServiceCatalog.Category = ServiceCatalog.Category.STREAMING
        override val category: ServiceCatalog.Category get() = kind_
        override suspend fun offer(ctx: Env, trackId: String): Offer? = offers[trackId]
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
    }

    @Before fun setUp() {
        env = ContractEnv()
        svc = Service(EntryProof.ENTRY_ID)
        Providers.testDoubles = listOf(svc)
        env.store.updateSettings { it.copy(unplayableCheck = true) }
    }
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    /** Song [n] of the playlist, put there three days before. */
    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"), album = "Album $n", durationMs = 200_000L + n * 5_000, isrc = "ITAAA25000%02d".format(n), itemId = "e$n", addedAt = now - 3 * day)
    private val live = t(2).copy(id = "x2", title = "Song number 2 (Live)", album = "Live at home", durationMs = 262_000, isrc = "ITBBB2500002")
    private val base = (1..5).map(::t)

    private fun read(songs: List<Track>, at: Long, own: Boolean? = true, id: String = "p") { PlaylistHistory.record(env, svc, id, "Mine", songs, at, own); PlaylistHistory.settle() }
    private fun swapped() = PlaylistNotices.entries(env).filter { it.kind == PlaylistNotices.Kind.SWAPPED }.flatMap { it.pairs }
    private fun with(at: Int, song: Track) = base.toMutableList().also { it[at] = song }

    /** [was] became [other] inside its entry: is it told? */
    private fun told(was: Track, other: Track): Boolean =
        SongSwaps.between(listOf(t(1), was, t(3)), listOf(t(1), other.copy(itemId = was.itemId), t(3)), EntryProof.ENTRY_ID, listOf("a", "b", "c"), listOf("a", "b", "c"), now, true).isNotEmpty()

    // ---- another recording, or the same one

    @Test fun theSameRecordingOutAgainIsNoSwap() {
        val was = t(2)
        assertFalse("same code, another album", told(was, was.copy(id = "n", album = "Greatest hits")))
        assertFalse("another code, same title and length", told(was, was.copy(id = "n", album = "Greatest hits", isrc = "ITCCC2500009", durationMs = was.durationMs + 1_800)))
        assertFalse("remastered", told(was, was.copy(id = "n", title = "Song number 2 - 2011 Remaster", isrc = "ITCCC2500009", durationMs = was.durationMs + 2_500)))
        assertFalse("remastered, in brackets", told(was, was.copy(id = "n", title = "Song number 2 (Remastered 2011)", isrc = "ITCCC2500009")))
        assertFalse("the guest written in the title", told(was, was.copy(id = "n", title = "Song number 2 (feat. Someone)", artists = listOf("Band 2", "Someone"), isrc = "ITCCC2500009")))
        assertFalse("the same live take, now said to be one", told(was, was.copy(id = "n", title = "Song number 2 - Live", isrc = "ITCCC2500009", durationMs = was.durationMs + 300)))
        assertFalse("no length on one side", told(was, was.copy(id = "n", durationMs = 0, isrc = "ITCCC2500009")))
        assertFalse("the title in another script, the same length", told(t(2).copy(title = "Группа крови", artists = listOf("Кино")), t(2).copy(id = "n", title = "Blood Type", artists = listOf("Kino"), isrc = null)))
    }

    @Test fun anotherRecordingIsASwap() {
        val was = t(2)
        assertTrue("live", told(was, live))
        assertTrue("remix as long", told(was, was.copy(id = "n", title = "Song number 2 (Club Remix)", isrc = "ITCCC2500009")))
        assertTrue("recorded again", told(was, was.copy(id = "n", title = "Song number 2 (Re-Recorded)", isrc = "ITCCC2500009", durationMs = was.durationMs + 6_500)))
        assertTrue("much shorter", told(was, was.copy(id = "n", isrc = "ITCCC2500009", durationMs = was.durationMs - 40_000)))
        assertTrue("another song", told(was, t(9)))
        assertTrue("clean for explicit", told(was.copy(explicit = true), was.copy(id = "n", explicit = false, isrc = "ITCCC2500009")))
        assertFalse("explicit both", told(was.copy(explicit = true), was.copy(id = "n", explicit = true, isrc = "ITCCC2500009")))
    }

    // ---- who did it

    @Test fun insideTheEntryItWasTheService() {
        read(base, now)
        read(with(1, live.copy(itemId = "e2")), now + day)
        assertEquals(listOf(Triple("s2", "x2", SongSwaps.ENTRY)), swapped().map { Triple(it.was.id, it.now.id, it.why) })
        assertEquals(1, swapped().single().index)
        assertEquals("Song number 2", swapped().single().was.title)
        assertEquals(1, PlaylistNotices.untold(env).size)
    }

    @Test fun aNewEntryInTheSamePlaceIsThePerson() {
        read(base, now)
        read(with(1, live.copy(itemId = "e99", addedAt = now + hour)), now + day)
        assertEquals(emptyList<Any>(), swapped())
    }

    @Test fun byTheDateItWasPutIn() {
        svc.proof = EntryProof.ADDED_DATE
        val songs = base.map { it.copy(itemId = null) }
        read(songs, now)
        // Dated like the one it replaced, days before a reading that did not have it.
        read(songs.toMutableList().also { it[1] = live.copy(itemId = null, addedAt = now - 3 * day) }, now + day)
        assertEquals(listOf(SongSwaps.DATE), swapped().map { it.why })
        PlaylistNotices.remove(env, PlaylistNotices.entries(env).single().id)

        read(songs, now + 2 * day, id = "q")
        read(songs.toMutableList().also { it[1] = live.copy(itemId = null, addedAt = now + 2 * day + hour) }, now + 3 * day, id = "q")
        assertEquals("a person's, dated since", emptyList<Any>(), swapped())
    }

    @Test fun aSongAddedLongAgoAndAnotherTakenOutAreNotAPair() {
        svc.proof = EntryProof.ADDED_DATE
        read(base, now)
        // The service lists again a song it had left out, elsewhere in the list, and a person took one out.
        read(base.filter { it.id != "s4" } + t(9).copy(addedAt = now - 20 * day), now + day)
        assertEquals(emptyList<Any>(), swapped())
    }

    @Test fun whereNobodyCanTellItIsShownAndNotTold() {
        svc.proof = EntryProof.NONE
        read(base, now)
        read(with(1, live), now + day)
        assertEquals(listOf(SongSwaps.UNSURE), swapped().map { it.why })
        assertEquals(emptyList<Any>(), PlaylistNotices.untold(env))
        assertNull(PlaylistNotices.notice(env))
        // Another song altogether in that place: a person, most likely.
        read(base, now + day, id = "q")
        read(with(1, t(9)), now + 2 * day, id = "q")
        assertEquals(1, swapped().size)
    }

    @Test fun whereTrackhopWritesNothingIsGuessed() {
        svc.proof = EntryProof.NONE
        env.store.upsertJob(SyncJob(id = "j", name = "j", source = PlaylistRef("other", "a", "a"), target = PlaylistRef("svc", "p", "Mine")))
        read(base, now)
        read(with(1, live), now + day)
        assertEquals(emptyList<Any>(), swapped())
    }

    @Test fun behindTheSameIdOnlyTheServiceChangesASong() {
        read(base, now)
        read(with(1, t(2).copy(durationMs = 262_000, isrc = "ITBBB2500002")), now + day)
        assertEquals("the history says nothing of it: the ids are the same", 1, PlaylistHistory.versions(env, "svc", "p").size)
        assertEquals(listOf(SongSwaps.SAME_ID), swapped().map { it.why })
        // Every length another one: a connector that counts otherwise.
        read(base, now, id = "q")
        read(base.map { it.copy(durationMs = it.durationMs + 20_000) }, now + day, id = "q")
        assertEquals(1, swapped().size)
    }

    @Test fun onlyInOnesOwnPlaylistsOfAMusicService() {
        val other = with(1, live.copy(itemId = "e2"))
        read(base, now, own = false); read(other, now + day, own = false)
        read(base, now, own = null, id = "q"); read(other, now + day, own = null, id = "q")
        assertEquals("others', and those nobody says whose they are", emptyList<Any>(), swapped())
        svc.kind_ = ServiceCatalog.Category.SERVER
        read(base, now, id = "r"); read(other, now + day, id = "r")
        assertEquals("one's own server", emptyList<Any>(), swapped())
        svc.kind_ = ServiceCatalog.Category.STREAMING
        read(base, now, id = "z"); read(other, now + day, own = null, id = "z")
        assertEquals("known from the reading before", 1, swapped().size)
    }

    // ---- what is noted

    @Test fun itGoesWhenThePersonsOwnIsBack() {
        read(base, now); read(with(1, live.copy(itemId = "e2")), now + day)
        assertEquals(1, swapped().size)
        read(with(1, live.copy(itemId = "e2")), now + 2 * day)
        assertEquals("still so", 1, swapped().size)
        read(base, now + 3 * day)
        assertEquals("the person's own is back: nothing to say, of this change either", emptyList<Any>(), swapped())
    }

    @Test fun swappedTwiceBeforeAnAnswerTheFirstOneIsStillMine() {
        read(base, now); read(with(1, live.copy(itemId = "e2")), now + day)
        read(with(1, t(2).copy(id = "y2", title = "Song number 2 (Karaoke)", isrc = null, itemId = "e2")), now + 2 * day)
        assertEquals(listOf("s2" to "y2"), swapped().map { it.was.id to it.now.id })
    }

    @Test fun fineLikeThisIsQuietUnlessItChangesAgain() {
        read(base, now); read(with(1, live.copy(itemId = "e2")), now + day)
        SongSwaps.accept(env, "svc", "p", swapped().single())
        assertEquals(emptyList<Any>(), swapped())
        read(with(1, live.copy(itemId = "e2")) + t(7), now + 2 * day)
        assertEquals(emptyList<Any>(), swapped())
        read(with(1, t(2).copy(id = "y2", title = "Song number 2 (Karaoke)", isrc = null, itemId = "e2")), now + 4 * day)
        assertEquals(listOf("y2"), swapped().map { it.now.id })
    }

    @Test fun theHistoryIsWhatItWasForAnOlderTrackhop() {
        read(base, now); read(with(1, live.copy(itemId = "e2")), now + day)
        assertEquals(2, PlaylistHistory.versions(env, "svc", "p").size)
        val files = PlaylistHistory.dir(env).listFiles()!!.map(File::getName).sorted()
        assertEquals(listOf(".json", ".json.gz", ".marks"), files.map { it.substring(it.indexOf('.')) })
        // Nothing of the marks is in the files it reads: they come and go without them.
        PlaylistHistory.dir(env).listFiles()!!.single { it.name.endsWith(".marks") }.writeText("not ours")
        read(base, now + 2 * day)
        assertEquals(3, PlaylistHistory.versions(env, "svc", "p").size)
        PlaylistHistory.clear(env)
        assertEquals(emptyList<String>(), PlaylistHistory.dir(env).listFiles().orEmpty().map { it.name })
    }

    // ---- put mine back

    private fun swap(): PlaylistNotices.Pair {
        read(base, now)
        svc.lists["p"] = with(1, live.copy(itemId = "e2")).toMutableList()
        read(svc.lists["p"]!!, now + day)
        return swapped().single()
    }
    private fun back(p: PlaylistNotices.Pair) = runBlocking { SwapBack.run(env, svc, "p", "Mine", p) }

    @Test fun mineGoesBackInItsPlaceAndCanBeUndone() {
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.PLAYABLE)
        val r = back(pair)
        assertEquals(SwapBack.Outcome.DONE, r.outcome)
        assertEquals(listOf("s1", "s2", "s3", "s4", "s5"), svc.lists["p"]!!.map { it.id })
        assertEquals(emptyList<Any>(), swapped())
        runBlocking { LibraryTools.undoUnplayable(env, svc, r.fix!!) }
        assertEquals(listOf("s1", "x2", "s3", "s4", "s5"), svc.lists["p"]!!.map { it.id })
    }

    @Test fun theSameRecordingUnderAnotherIdWillDo() {
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.UNAVAILABLE)
        svc.catalogue += listOf(
            t(2), live, t(2).copy(id = "k", title = "Song number 2 (Karaoke Version)", isrc = null),
            t(2).copy(id = "far", isrc = null, durationMs = 230_000), t(2).copy(id = "again", album = "Greatest hits"),
        )
        assertEquals("again", back(pair).song?.id)
    }

    @Test fun whenItIsNotThereAnyMoreNothingIsTouched() {
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.UNAVAILABLE)
        svc.catalogue += listOf(live, t(2).copy(id = "k", title = "Song number 2 (Remix)", isrc = null))
        assertEquals(SwapBack.Outcome.NOT_THERE, back(pair).outcome)
        assertEquals(listOf("s1", "x2", "s3", "s4", "s5"), svc.lists["p"]!!.map { it.id })
        assertEquals("still there to answer", 1, swapped().size)
    }

    @Test fun aSecondCopyOfTheOtherOneIsNeverTakenOutWithIt() {
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.PLAYABLE)
        svc.proof = EntryProof.ADDED_DATE
        svc.lists["p"]!! += live.copy(itemId = "e77")
        assertEquals(SwapBack.Outcome.ADDED, back(pair).outcome)
        assertEquals(2, svc.lists["p"]!!.count { it.id == "x2" })
        assertEquals(1, svc.lists["p"]!!.count { it.id == "s2" })
    }

    @Test fun alreadyPutRightByHandNothingIsAdded() {
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.PLAYABLE)
        svc.lists["p"] = base.toMutableList()
        assertEquals(SwapBack.Outcome.NOTHING, back(pair).outcome)
        assertEquals(base.map { it.id }, svc.lists["p"]!!.map { it.id })
    }

    @Test fun whatTrackhopPutsInIsNoSwap() {
        svc.proof = EntryProof.NONE
        val pair = swap()
        svc.offers = mapOf("s2" to Offer.PLAYABLE)
        back(pair)
        read(svc.lists["p"]!!, now + 2 * day)
        assertEquals(emptyList<Any>(), swapped())
    }
}
