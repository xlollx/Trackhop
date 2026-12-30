package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A song that did not play, kept or taken out, plays again: the person is asked, once, and nothing changes without a yes. */
class PlaysAgainTest {
    private val env = ContractEnv()
    private val day = 24 * 3_600_000L
    private val now = System.currentTimeMillis()
    private val week = now + 7 * day

    private class Service(id: String = "mem") : MemoryService(id) {
        /** What it says of a song by its id; a song not here, nothing. */
        var words: Map<String, Offer> = emptyMap()
        val asked = ArrayList<String>()
        val searched = ArrayList<String>()
        var refuse: Exception? = null
        var moves = true
        /** The version it lists in the place of the one put in, by its id (TIDAL). */
        var listsAs: Map<String, Track> = emptyMap()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = super.addTracks(ctx, playlistId, tracks.map { listsAs[it.id] ?: it })
        override suspend fun offer(ctx: Env, trackId: String): Offer { asked += trackId; refuse?.let { throw it }; return words[trackId] ?: Offer.UNKNOWN }
        override suspend fun search(ctx: Env, track: Track): List<Track> { searched += track.id; return super.search(ctx, track) }
        override val detectsUnplayable: Boolean get() = true
        override val canReorder: Boolean get() = moves
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
    }

    private fun song(id: String, title: String = "Song $id", plays: Boolean? = true) = Track(id, title, listOf("Band"), "Album", 200_000, available = plays)
    private val s = Service().apply { lists["P"] = mutableListOf(song("a"), song("d1", "One", false), song("b"), song("d2", "Two", false), song("c")) }
    private val playlist = Playlist("P", "P")
    private fun ids(of: Service = s, list: String = "P") = of.lists[list]!!.map { it.id }

    @Before fun setUp() { PlaysAgain.pauseMs = 0; shrinkRereadMs = 0; Providers.testDoubles = listOf(s) }
    @After fun tearDown() { PlaysAgain.pauseMs = 1_500; shrinkRereadMs = 3_000; Providers.testDoubles = emptyList() }

    private fun dead(id: String) = runBlocking { s.unplayable(env, "P").first { it.track.id == id } }
    private fun remove(vararg ids: String, offered: Map<String, String> = emptyMap()) = runBlocking { LibraryTools.applyUnplayable(env, s, playlist, emptyList(), ids.map(::dead), offered = offered) }
    private fun keep(id: String, offered: Track? = null) = LibraryTools.leaveUnplayable(env, s, "P", dead(id), "P", offered)
    private fun look(at: Long = week) = runBlocking { PlaysAgain.look(env, now = at) }
    private fun news() = PlaylistNotices.entries(env).filter { it.kind == PlaylistNotices.Kind.AGAIN }
    private fun asked() = news().flatMap { it.pairs }.map { Triple(it.was.id, it.now.id, it.why) }
    private fun yes(vararg ids: String) = runBlocking { PlaysAgain.yes(env, s, "P", ids.toList()) }
    private fun remembered() = PlaysAgain.songs(env).associate { it.track.id to it.removed }

    // ------------------------------------------------------------------ what is remembered

    @Test fun whatIsKeptOrTakenOutIsRememberedAndWhatIsReplacedIsNot() {
        s.lists["P"]!! += song("d3", "Three", false)
        keep("d1")
        runBlocking { LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d2") to song("n2", "Two")), listOf(dead("d3"))) }
        assertEquals(mapOf("d1" to false, "d3" to true), remembered())
        val d3 = PlaysAgain.songs(env).first { it.track.id == "d3" }
        assertEquals(listOf("Three", "Band", "Album", "P", "5"), listOf(d3.track.title, d3.track.artistLine, d3.track.album, d3.name, "${d3.index}"))
        // Replaced after all: nothing to look for.
        runBlocking { LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList()) }
        assertEquals(mapOf("d3" to true), remembered())
    }

    @Test fun theAnswersOnThePlaylistsNewsCountToo() {
        SongSwaps.noteGone(env, "mem", "P", "Mine", s.lists["P"]!!.filter { it.available == false }, now)
        SongSwaps.acceptGone(env, "mem", "P", "d1")
        assertEquals(mapOf("d1" to false), remembered())
        SongSwaps.acceptAll(env, PlaylistNotices.entries(env).single())
        assertEquals(mapOf("d1" to false, "d2" to false), remembered())
        assertEquals(setOf("Mine"), PlaysAgain.songs(env).mapTo(HashSet()) { it.name })
    }

    @Test fun anUndoOrAskMeAgainForgetsIt() {
        remove("d1")
        runBlocking { LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!) }
        assertEquals(emptyMap<String, Boolean>(), remembered())
        keep("d2")
        runBlocking { LibraryTools.askAgain(env, s, LibraryTools.scanUnplayable(env, s, listOf(playlist)).fine) }
        assertEquals(emptyMap<String, Boolean>(), remembered())
        assertFalse("no file, no weekly look", PlaysAgain.needed(env))
    }

    /** TIDAL lists the version it plays today in the place of the one put in: it is that song, in its place, and taken out by an undo. */
    @Test fun aVersionListedUnderAnotherIdIsTheOnePutIn() {
        s.listsAs = mapOf("n1" to song("x1", "One"), "n2" to song("x2", "Two").copy(durationMs = 201_000))
        val r = runBlocking { LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One"), dead("d2") to song("n2", "Two")), emptyList()) }
        assertEquals(listOf("a", "x1", "b", "x2", "c"), ids())
        assertFalse(r.atEnd)
        assertTrue("known as put in", LibraryTools.putInByTrackhop(env, s, UnplayableEntry(song("x1", "One", false), 1)))
        runBlocking { LibraryTools.undoUnplayable(env, s, r.fix!!) }
        assertEquals("nothing there twice", listOf("a", "d1", "b", "d2", "c"), ids())
    }

    @Test fun anotherSongAtTheEndIsNotTakenForTheOnePutIn() {
        s.listsAs = mapOf("n1" to song("x1", "Something else"))
        val r = runBlocking { LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList()) }
        assertTrue(r.atEnd)
        assertEquals(listOf("a", "b", "d2", "c", "x1"), ids())
        assertEquals(listOf("n1"), r.fix!!.swaps.map { it.added!!.id })
    }

    @Test fun aYesListedUnderAnotherIdIsInItsPlaceOnceAndCanBeUndone() {
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        s.listsAs = mapOf("d1" to song("x1", "One"))
        look()
        val r = yes("d1")
        assertEquals("", r.atEnd)
        assertEquals(listOf("a", "x1", "b", "d2", "c"), ids())
        look(week + 8 * day)
        assertEquals("not asked about again", emptyList<Any>(), asked())
        runBlocking { LibraryTools.undoUnplayable(env, s, r.fix!!) }
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        yes("d1")
        assertEquals(listOf("a", "x1", "b", "d2", "c"), ids())
    }

    // ------------------------------------------------------------------ what is asked

    @Test fun oneTakenOutThatPlaysAgainGoesBackToItsPlaceOnAYes() {
        remove("d1")
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.REMOVED)), asked())
        assertEquals("nothing changes without a yes", listOf("a", "b", "d2", "c"), ids())
        val r = yes("d1")
        assertEquals(mapOf("d1" to PlaysAgain.Outcome.DONE), r.songs)
        assertEquals("", r.atEnd)
        assertEquals(listOf("a", "d1", "b", "d2", "c"), ids())
        assertEquals("asked and answered", emptyList<Any>(), asked())
        yes("d1")
        assertEquals("a second yes puts nothing in twice", listOf("a", "d1", "b", "d2", "c"), ids())
    }

    @Test fun aYesCanBeUndoneAndTheQuestionIsOpenAgain() {
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        val r = yes("d1")
        val u = runBlocking { LibraryTools.undoUnplayable(env, s, r.fix!!) }
        assertEquals(1, u.back)
        assertFalse(u.atEnd)
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.REMOVED)), asked())
        assertEquals("the person did it: no notice of it", emptyList<Any>(), PlaylistNotices.untold(env))
        yes("d1")
        assertEquals(listOf("a", "d1", "b", "d2", "c"), ids())
    }

    @Test fun theSameRecordingUnderAnotherIdIsAskedAboutToo() {
        s.lists["P"]!![1] = song("d1", "One", false).copy(isrc = "ITAAA2600001")
        remove("d1")
        s.catalogue += listOf(song("n1", "One").copy(isrc = "ITAAA2600001"), song("k", "One (Karaoke Version)"), song("live", "One (Live)"))
        s.words = mapOf("d1" to Offer.UNAVAILABLE, "n1" to Offer.PLAYABLE, "k" to Offer.PLAYABLE, "live" to Offer.PLAYABLE)
        look()
        assertEquals(listOf(Triple("d1", "n1", PlaysAgain.REMOVED)), asked())
        yes("d1")
        assertEquals(listOf("a", "n1", "b", "d2", "c"), ids())
    }

    /** TIDAL may say nothing of a track's availability: that is not a yes. */
    @Test fun silenceIsNeverAYes() {
        remove("d1"); keep("d2")
        s.catalogue += listOf(song("n1", "One", null), song("n2", "Two", true))
        look()
        assertEquals("read by their ids, nothing said, whatever the search shows", emptyList<Any>(), asked())
        s.words = mapOf("d1" to Offer.UNAVAILABLE, "n1" to Offer.UNAVAILABLE)
        look(now + 14 * day)
        assertEquals(emptyList<Any>(), asked())
        assertEquals(setOf("d1", "d2"), remembered().keys)
    }

    @Test fun oneKeptGivesItsPlaceToAVersionThatPlays() {
        keep("d1")
        s.catalogue += song("n1", "One")
        s.words = mapOf("d1" to Offer.UNAVAILABLE, "n1" to Offer.PLAYABLE)
        look()
        assertEquals(listOf(Triple("d1", "n1", PlaysAgain.KEPT)), asked())
        val r = yes("d1")
        assertEquals(listOf("a", "n1", "b", "d2", "c"), ids())
        runBlocking { LibraryTools.undoUnplayable(env, s, r.fix!!) }
        assertEquals(listOf("a", "d1", "b", "d2", "c"), ids())
        assertEquals(listOf(Triple("d1", "n1", PlaysAgain.KEPT)), asked())
    }

    /** The very entry plays again: it is already there, so nothing is asked, it is said once, and it is a song like any other. */
    @Test fun oneKeptThatPlaysAgainWhereItIsIsOnlySaid() {
        keep("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        s.lists["P"]!![1] = song("d1", "One")
        look()
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.PLAYS)), asked())
        assertFalse(PlaysAgain.asks(news().single().pairs.single()))
        assertEquals(emptyMap<String, Boolean>(), remembered())
        assertFalse("should it stop once more, that is news", SongSwaps.acceptedGone(env, "mem", "P", "d1"))
        SongSwaps.noteGone(env, "mem", "P", "P", listOf(song("d1", "One", false)), week)
        assertEquals("and no longer said to play", emptyList<Any>(), asked())
    }

    @Test fun aReadingOfThePlaylistSaysItWithoutARequest() {
        keep("d1")
        PlaysAgain.listed(env, "mem", "P", "P", listOf(song("a"), song("d1", "One", null)), now)
        assertEquals("nothing said", emptyList<Any>(), asked())
        PlaysAgain.listed(env, "mem", "P", "P", listOf(song("a"), song("d1", "One")), now)
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.PLAYS)), asked())
        assertEquals(emptyList<String>(), s.asked)
    }

    @Test fun aNoIsForGoodUntilAskMeAgain() {
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        PlaysAgain.no(env, "mem", "P", listOf("d1"))
        for (w in 2..5) look(now + w * 7 * day)
        assertEquals(emptyList<Any>(), asked())
        assertEquals("not asked of the service either", 2, s.asked.size)
        assertEquals(mapOf("d1" to PlaysAgain.Outcome.DONE).size, 1)
        assertEquals(emptyMap<String, Any>(), yes("d1").songs)
        assertEquals(listOf("d1"), PlaysAgain.refused(env).map { it.track.id })
        PlaysAgain.askAgain(env)
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.REMOVED)), asked())
        assertEquals(emptyList<Any>(), PlaylistNotices.untold(env))
    }

    @Test fun withoutAnAnswerItStaysAndIsNotToldAgain() {
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        val n = PlaylistNotices.notice(env, week)!!
        PlaylistNotices.markTold(env, n.ids)
        look(now + 14 * day)
        assertEquals(1, asked().size)
        assertNull(PlaylistNotices.notice(env, now + 14 * day))
        // Gone again before an answer: nothing to ask any more.
        s.words = mapOf("d1" to Offer.UNAVAILABLE)
        look(now + 21 * day)
        assertEquals(emptyList<Any>(), asked())
        assertEquals(mapOf("d1" to true), remembered())
    }

    // ------------------------------------------------------------------ no false questions

    /** "Keep it" over the version offered: that one is no news a week later. Another one is. */
    @Test fun theVersionThatWasDeclinedIsNotAskedAbout() {
        s.catalogue += song("n1", "One")
        s.words = mapOf("d1" to Offer.UNAVAILABLE, "n1" to Offer.PLAYABLE, "n2" to Offer.PLAYABLE, "m1" to Offer.PLAYABLE)
        keep("d1", offered = song("n1", "One"))
        s.catalogue += song("m1", "Two")
        remove("d2", offered = mapOf("d2" to "m1"))
        look()
        assertEquals(emptyList<Any>(), asked())
        s.catalogue += song("n2", "One")
        look(now + 14 * day)
        assertEquals(listOf(Triple("d1", "n2", PlaysAgain.KEPT)), asked())
    }

    /** The service says by its id that it plays the song its own playlist lists as unplayable: that word proves nothing until it changes. */
    @Test fun aWordThatWasWrongAtTheTimeProvesNothing() {
        s.words = mapOf("d1" to Offer.PLAYABLE, "d2" to Offer.PLAYABLE)
        remove("d1"); keep("d2")
        look()
        assertEquals(emptyList<Any>(), asked())
        s.words = mapOf("d1" to Offer.UNAVAILABLE)
        look(now + 14 * day)
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look(now + 21 * day)
        assertEquals(listOf(Triple("d1", "d1", PlaysAgain.REMOVED)), asked())
    }

    @Test fun oneThatIsThereAlreadyIsNeitherAskedAboutNorAddedTwice() {
        remove("d1"); remove("d2")
        s.words = mapOf("d1" to Offer.PLAYABLE, "d2" to Offer.PLAYABLE)
        // Put back by hand, as another edition.
        s.lists["P"]!! += song("x1", "One")
        look()
        assertEquals(listOf("d2"), asked().map { it.first })
        assertEquals(setOf("d2"), remembered().keys)
        s.lists["P"]!! += song("x2", "Two")
        assertEquals(mapOf("d2" to PlaysAgain.Outcome.NOTHING), yes("d2").songs)
        assertEquals(listOf("a", "b", "c", "x1", "x2"), ids())
        assertEquals(emptyList<Any>(), asked())
    }

    @Test fun oneKeptAndThenTakenOutByHandIsForgotten() {
        keep("d1"); keep("d2")
        s.catalogue += listOf(song("n1", "One"), song("n2", "Two"))
        s.words = mapOf("d1" to Offer.UNAVAILABLE, "d2" to Offer.UNAVAILABLE, "n1" to Offer.PLAYABLE, "n2" to Offer.PLAYABLE)
        s.lists["P"]!!.removeAll { it.id == "d1" }
        look()
        assertEquals(listOf("d2"), asked().map { it.first })
        s.lists["P"]!!.removeAll { it.id == "d2" }
        assertEquals(mapOf("d2" to PlaysAgain.Outcome.NOTHING), yes("d2").songs)
        assertEquals(listOf("a", "b", "c"), ids())
    }

    @Test fun nothingIsWrittenWhereItCannotBeKnownOrIsNoLongerSo() {
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        s.words = mapOf("d1" to Offer.UNAVAILABLE)
        assertEquals(mapOf("d1" to PlaysAgain.Outcome.NOT_NOW), yes("d1").songs)
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        assertEquals("looked for as before", mapOf("d1" to true), remembered())
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look(now + 14 * day)
        // Read in part, every time: what it does not list may be there.
        s.shortReads += listOf(1, 1, 1, 1)
        assertTrue(runCatching { yes("d1") }.exceptionOrNull() is ProviderException)
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        assertEquals("still there to answer", 1, asked().size)
        s.shortReads.clear()
        // The service refuses the song: said, and still to answer.
        s.addFailure = ProviderException("no")
        assertTrue(runCatching { yes("d1") }.isFailure)
        s.addFailure = null
        assertEquals(1, asked().size)
        // The playlist is gone.
        s.lists.remove("P")
        assertTrue(runCatching { yes("d1") }.exceptionOrNull() is ProviderException)
        assertNull(s.lists["P"])
    }

    // ------------------------------------------------------------------ the places

    @Test fun severalGoBackWhereTheyWereInAnyOrder() {
        s.lists["P"] = mutableListOf(song("d1", "One", false), song("a"), song("d2", "Two", false), song("d3", "Three", false), song("b"), song("d4", "Four", false))
        remove("d1", "d3")
        remove("d2", "d4")
        assertEquals(listOf("a", "b"), ids())
        s.words = listOf("d1", "d2", "d3", "d4").associateWith { Offer.PLAYABLE }
        look()
        yes("d3")
        assertEquals("the ones still out do not count", listOf("a", "d3", "b"), ids())
        yes("d1", "d2")
        assertEquals(listOf("d1", "a", "d2", "d3", "b"), ids())
        yes("d4")
        assertEquals(listOf("d1", "a", "d2", "d3", "b", "d4"), ids())
    }

    /** Two removals within one tick of the clock, or with the clock put back in between, are still one after the other. */
    @Test fun theOrderOfTheRemovalsDoesNotHangOnTheClock() {
        for (second in listOf(now, now - day)) {
            fun out(vararg songs: Pair<String, Int>, at: Long) = PlaysAgain.remember(env, "mem", "P", "P", songs.map { (id, i) -> song(id) to i }, removed = true, now = at)
            out("d1" to 0, "d3" to 3, at = now)
            out("d2" to 1, at = second)
            assertEquals(mapOf("d1" to 0, "d2" to 2, "d3" to 3), PlaysAgain.places(PlaysAgain.songs(env), setOf("d1", "d2", "d3")))
            PlaysAgain.forget(env, "mem", "P", listOf("d1", "d2", "d3"))
        }
    }

    @Test fun oneTakenOutAndOneKeptInOneYes() {
        remove("d1"); keep("d2")
        s.catalogue += song("n2", "Two")
        s.words = mapOf("d1" to Offer.PLAYABLE, "d2" to Offer.UNAVAILABLE, "n2" to Offer.PLAYABLE)
        look()
        val r = yes("d1", "d2")
        assertEquals(listOf("a", "d1", "b", "n2", "c"), ids())
        runBlocking { LibraryTools.undoUnplayable(env, s, r.fix!!) }
        assertEquals(listOf("a", "b", "d2", "c"), ids())
        assertEquals(setOf("d1", "d2"), asked().mapTo(HashSet()) { it.first })
    }

    @Test fun whereSongsCannotBeMovedItIsAtTheEndAndSaid() {
        remove("d1")
        s.moves = false
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        val r = yes("d1")
        assertEquals(listOf("a", "b", "d2", "c", "d1"), ids())
        assertTrue(r.atEnd.isNotEmpty())
        assertTrue("notices_back_end" in r.words(env, "mem"))
    }

    // ------------------------------------------------------------------ how little it asks

    @Test fun eachSongOnceAWeekAtMost() {
        remove("d1")
        s.asked.clear()
        assertFalse(PlaysAgain.due(env, now + 6 * day))
        look(now + 6 * day)
        assertEquals(emptyList<String>(), s.asked)
        assertTrue(PlaysAgain.due(env, week))
        look()
        assertEquals(listOf("d1"), s.asked)
        assertFalse(PlaysAgain.due(env, week + 3 * day))
        look(week + 3 * day)
        assertEquals(listOf("d1"), s.asked)
    }

    @Test fun atMostFiftyInOneLookThoseNotLookedAtForLongestFirst() {
        s.lists["P"] = (1..120).map { song("d$it", "Title number $it", false) }.toMutableList()
        SongSwaps.noteGone(env, "mem", "P", "P", emptyList(), now)
        s.lists["P"]!!.toList().forEach { t -> LibraryTools.leaveUnplayable(env, s, "P", com.xlollx.songport.model.UnplayableEntry(t, 0), "P") }
        val seen = HashSet<String>()
        for (w in 1..3) {
            s.asked.clear()
            look(now + w * 7 * day)
            assertTrue("${s.asked.size}", s.asked.size <= PlaysAgain.MAX_LOOK)
            seen += s.asked
        }
        assertEquals(120, seen.size)
    }

    @Test fun aServiceThatAsksToSlowDownIsLeftAloneUntilTheNextWeek() {
        remove("d1", "d2")
        s.asked.clear()
        s.refuse = ProviderException("Too many requests", code = 429)
        val r = look()
        assertEquals(1, s.asked.size)
        assertTrue(r.nothingRead)
        s.refuse = null
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look(week + 3_600_000)
        assertEquals(listOf("d1"), asked().map { it.first })
    }

    @Test fun oneSwitchTurnsItOffAndTheWeeklyCheckDoesNot() {
        assertFalse("the weekly check is off here", PlaylistCheck.on(env))
        remove("d1")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        s.asked.clear()
        env.store.updateSettings { it.copy(playsAgain = false) }
        assertFalse(PlaysAgain.needed(env))
        look()
        assertEquals(emptyList<String>(), s.asked)
        env.store.updateSettings { it.copy(playsAgain = true) }
        look()
        assertEquals(1, asked().size)
        assertEquals("told, with the weekly check off", 1, PlaylistNotices.untold(env).size)
    }

    @Test fun anotherAccountsLikedSongsAreNotTouched() {
        val liked = com.xlollx.songport.providers.MusicProvider.LIKED_ID
        PlaysAgain.remember(env, "mem", liked, "Liked", listOf(song("d1", "One") to 0), removed = true)
        s.lists[liked] = mutableListOf(song("a"))
        PlaysAgain.restore(ContractEnv(), emptyList())
        val other = PlaysAgain.songs(env).single().copy(account = "somebody else")
        val there = ContractEnv()
        PlaysAgain.restore(there, listOf(other), now)
        s.words = mapOf("d1" to Offer.PLAYABLE)
        s.asked.clear()
        runBlocking { PlaysAgain.look(there, now = week) }
        assertEquals(emptyList<String>(), s.asked)
    }

    // ------------------------------------------------------------------ words, backup

    @Test fun oneNoticeForSeveralSongsOfAPlaylist() {
        remove("d1", "d2")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        val one = PlaylistNotices.notice(env, week)!!
        assertTrue(one.text, one.lines.single().startsWith("again_put_back"))
        s.words = mapOf("d1" to Offer.PLAYABLE, "d2" to Offer.PLAYABLE)
        look(now + 14 * day)
        val two = PlaylistNotices.notice(env, week)!!
        assertTrue(two.text, two.lines.single().startsWith("again_many"))
        assertEquals(1, two.ids.size)
    }

    @Test fun theChoicesComeWithABackup() {
        remove("d1"); keep("d2")
        s.words = mapOf("d1" to Offer.PLAYABLE)
        look()
        val to = ContractEnv()
        ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(env, "Trackhop test (Android)")))
        assertEquals(mapOf("d1" to true, "d2" to false), PlaysAgain.songs(to).associate { it.track.id to it.removed })
        assertEquals("asked again by the look of that device, not by the file", emptyList<Any>(), PlaylistNotices.entries(to))
        assertFalse("and not at once", PlaysAgain.due(to))
        val old = ConfigBackup.export(ContractEnv(), "Trackhop test (Android)")
        assertFalse("an older version reads a file without it", "playsAgain\": [" in old)
    }

    // ------------------------------------------------------------------ the syncs

    /** From "src" to P, each song under its own id on either side. */
    private fun synced(mirror: Boolean = false, twoWay: Boolean = false): Pair<Service, () -> Unit> {
        val titles = listOf("Xylophone dreams", "Yesterday's rain", "Zebra crossing", "Quiet harbour", "Paper lanterns", "Old mill road", "Copper moon", "Winter ferry")
        fun t(p: String, i: Int) = Track("$p$i", titles[i], listOf("Band"), "Album", 200_000L + i * 7_000, available = true)
        val src = Service("src").apply { lists["S"] = titles.indices.map { t("s", it) }.toMutableList(); catalogue += titles.indices.map { t("s", it) } }
        s.lists["P"] = titles.indices.map { t("p", it) }.toMutableList()
        s.catalogue += titles.indices.map { t("p", it) }
        Providers.testDoubles = listOf(src, s)
        val engine = SyncEngine(env)
        env.store.upsertJob(SyncJob(id = "go", name = "go", source = PlaylistRef("src", "S", "S"), target = PlaylistRef("mem", "P", "P"), mirrorRemovals = mirror, twoWayRemovals = twoWay, linkedJobId = if (twoWay) "back" else null))
        if (twoWay) env.store.upsertJob(SyncJob(id = "back", name = "back", source = PlaylistRef("mem", "P", "P"), target = PlaylistRef("src", "S", "S"), twoWayRemovals = true, linkedJobId = "go", twin = true))
        val run = { runBlocking { engine.run(env.store.job("go")!!, false); if (twoWay) engine.run(env.store.job("back")!!, false); Unit } }
        run()
        assertEquals(8, s.lists["P"]!!.size)
        return src to run
    }

    /** p3 no longer plays, and is taken out: here it leaves the catalogue too, as where a service has withdrawn it. */
    private fun withdrawn() {
        s.lists["P"]!!.let { l -> l[3] = l[3].copy(available = false) }
        s.catalogue.removeAll { it.id == "p3" }
        remove("p3")
    }

    @Test fun aMirrorNeitherBringsItBackAloneNorUndoesAYes() {
        val (src, run) = synced(mirror = true)
        withdrawn()
        run(); run()
        assertEquals("not back alone", listOf("p0", "p1", "p2", "p4", "p5", "p6", "p7"), ids())
        s.words = mapOf("p3" to Offer.PLAYABLE)
        look()
        assertEquals(listOf("p3"), asked().map { it.first })
        run()
        assertEquals(7, ids().size)
        yes("p3")
        assertEquals("p3", ids()[3])
        run(); run()
        assertEquals(listOf("p0", "p1", "p2", "p3", "p4", "p5", "p6", "p7"), ids())
        assertEquals(8, src.lists["S"]!!.size)
    }

    @Test fun aNewVersionPutInByAYesStaysUnderAMirror() {
        val (_, run) = synced(mirror = true)
        withdrawn()
        run()
        val new = Track("q3", "Quiet harbour", listOf("Band"), "Album", 221_000, available = true)
        s.words = mapOf("p3" to Offer.UNAVAILABLE, "q3" to Offer.PLAYABLE)
        s.catalogue += new
        look()
        assertEquals(listOf("q3"), asked().map { it.second })
        yes("p3")
        run(); run()
        assertEquals(listOf("p0", "p1", "p2", "q3", "p4", "p5", "p6", "p7"), ids())
    }

    @Test fun aTwoWaySyncTakesItOutOnBothSidesAndAYesBringsItBackOnBoth() {
        val (src, run) = synced(twoWay = true)
        withdrawn()
        run(); run()
        assertEquals("taken out here, it leaves the other side as any song taken out by hand", 7, src.lists["S"]!!.size)
        assertEquals(7, ids().size)
        s.words = mapOf("p3" to Offer.PLAYABLE)
        look()
        run()
        assertEquals("not back alone", 7, ids().size)
        yes("p3")
        run(); run()
        assertEquals("p3", ids()[3])
        assertEquals(8, ids().size)
        assertEquals("as one added by hand", 8, src.lists["S"]!!.size)
        assertNotNull(src.lists["S"]!!.firstOrNull { it.id == "s3" })
    }

    /** A sync that only adds finds the recording again by itself, under the old id or a new one: that is a question too, not an addition. */
    @Test fun aSyncThatOnlyAddsLeavesItOutToo() {
        val (_, run) = synced()
        withdrawn()
        s.catalogue += Track("q3", "Quiet harbour", listOf("Band"), "Album", 221_000, available = true)
        env.store.forgetMatchesTo("mem", setOf("p3"))
        run()
        assertEquals("a version of it", 7, ids().size)
        assertTrue(env.store.data.reports.any { "note_taken_out(1)" in it.notes })
        s.words = mapOf("p3" to Offer.UNAVAILABLE, "q3" to Offer.PLAYABLE)
        look()
        PlaysAgain.no(env, "mem", "P", listOf("p3"))
        run()
        assertEquals("a no holds for the syncs", 7, ids().size)
        // Forgotten (an undo of the removal, "Ask me again" of the page), the sync does as it always did.
        PlaysAgain.forget(env, "mem", "P", listOf("p3"))
        run()
        assertEquals(8, ids().size)
    }

    /** With the look turned off nobody would ask about another version: the sync may add it, the dead one stays out. */
    @Test fun withTheSwitchOffOnlyTheVerySongIsLeftOut() {
        val (_, run) = synced()
        env.store.updateSettings { it.copy(playsAgain = false) }
        withdrawn()
        run()
        assertEquals(7, ids().size)
        env.store.forgetMatchesTo("mem", setOf("p3"))
        s.catalogue += Track("q3", "Quiet harbour", listOf("Band"), "Album", 221_000, available = true)
        run()
        assertTrue("q3" in ids())
    }
}
