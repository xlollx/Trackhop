package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Qobuz, 18/12/2026: the songs of Architects' "the classic symptoms of a broken spirit" came from
 * its search only under the ids of an edition Qobuz does not offer in the account's country; each
 * was refused when added (the IN() answer), and no search found the edition it plays. Pasting the
 * track's link from Qobuz's app added it. The songs are now looked for on the album's other
 * editions after such a refusal, and an album's link pasted in the review adds every song to fix
 * that it holds.
 */
class OtherEditionsTest {
    /**
     * A Qobuz-like catalogue: [stale], the edition its search gives (not offered, refused when added);
     * [catalogue], the edition it plays, never in a search, listed by [otherEditions] and [albumTracks].
     */
    class Regional : ReleasedAgainTest.Catalogue("qobuzish") {
        val stale = ArrayList<Track>()
        var editionsAsked = 0
        var editionsFail = false
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            val wanted = Matcher.normalizeTitle(track.title)
            return stale.filter { Matcher.normalizeTitle(it.title) == wanted }
        }
        /** Songs the edition played lists but does not stream. */
        val notStreamed = ArrayList<Track>()
        override suspend fun otherEditions(ctx: Env, source: Track, lostId: String): OtherEditions.Found {
            editionsAsked++
            if (editionsFail) throw ProviderException("qobuzish: HTTP 500")
            val album = Track(id = ALBUM_ID, title = ALBUM, artists = listOf("Architects"), kind = Track.KIND_ALBUM)
            return OtherEditions.songs(source, listOf(album), "search: 1 albums") { (catalogue + notStreamed).filter { Matcher.sameAlbum(source.album, it.album) } }
        }
        override fun albumLink(text: String): String? = TrackLinks.qobuzAlbum(text)
        override suspend fun albumTracks(ctx: Env, albumId: String): List<Track> = if (albumId == ALBUM_ID) catalogue.toList() else emptyList()
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Regional

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = Regional()
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private val titles = listOf("deep fake", "tear gas", "be very afraid")
    private fun song(i: Int) = Track(id = "s$i", title = titles[i], artists = listOf("Architects"), album = ALBUM, durationMs = 200_000L + i * 7_000)
    private fun job() = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("qobuzish", "t", "t")).also { env.store.upsertJob(it) }
    private fun run() = runBlocking { SyncEngine(env).run(job()) }
    private fun cached(i: Int) = env.store.cachedMatch("msrc", "s$i", FileStore.matchTarget("qobuzish", "t"))

    /** The source's songs; the search gives them as x-*, the edition played holds them as pl-*. */
    private fun regional(searchable: Boolean = true) {
        val songs = titles.indices.map(::song)
        src.lists["p"] = songs.toMutableList()
        if (searchable) songs.forEach { dst.stale += it.copy(id = "x-${it.id}") }
        songs.forEach { dst.catalogue += it.copy(id = "pl-${it.id}") }
        dst.lists["t"] = ArrayList()
    }

    @Test fun songsTheSearchGivesOnlyUnderAnEditionNotOfferedAreAddedFromTheEditionPlayed() {
        regional()
        val r = run()
        assertNull(r.error)
        assertEquals(3, r.added)
        assertEquals(setOf("pl-s0", "pl-s1", "pl-s2"), dst.lists["t"]!!.map { it.id }.toSet())
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals(emptyMap<String, String>(), r.rejected)
        for (i in titles.indices) assertEquals("pl-s$i", cached(i))
        assertTrue(env.logs.toString(), env.logs.any { "found on another edition of its album" in it })
        // The next run goes by the matches found: nothing to add, nothing asked.
        dst.editionsAsked = 0
        val again = run()
        assertNull(again.error)
        assertEquals(0, again.added)
        assertEquals(0, dst.editionsAsked)
    }

    @Test fun otherEditionsFailingLeaveTheSongsNotFoundAsBefore() {
        regional()
        dst.editionsFail = true
        val r = run()
        assertNull(r.error)
        assertEquals(0, r.added)
        assertEquals(3, r.unmatched.size)
        assertTrue(env.logs.toString(), env.logs.any { "other editions of" in it && "HTTP 500" in it })
    }

    @Test fun otherEditionsAreNotAskedWhenTheAdditionGoesIn() {
        val songs = titles.indices.map(::song)
        src.lists["p"] = songs.toMutableList()
        songs.forEach { dst.catalogue += it.copy(id = "pl-${it.id}"); dst.stale += it.copy(id = "pl-${it.id}") }
        dst.lists["t"] = ArrayList()
        val r = run()
        assertEquals(3, r.added)
        assertEquals(0, dst.editionsAsked)
    }

    @Test fun aSongNotTakenFromTheOtherEditionsSaysWhy() {
        regional()
        // "be very afraid": on the edition played, not streamed there. "tear gas": not on it at all.
        dst.catalogue.removeAll { it.id == "pl-s2" || it.id == "pl-s1" }
        dst.notStreamed += song(2).copy(id = "pl-s2", available = false)
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("pl-s0"), dst.lists["t"]!!.map { it.id })
        assertTrue(env.logs.toString(), env.logs.any { "Architects – be very afraid not found on another edition" in it && "does not stream it there" in it && "1 of the same name read" in it })
        assertTrue(env.logs.toString(), env.logs.any { "Architects – tear gas not found on another edition" in it && ("nearest" in it || "no song of that title" in it) })
    }

    @Test fun aSongTheServiceListsButWillNotGiveIsNotAvailableInTheCountryNotAbsent() {
        // 2.4.3's review said "No results at all" of these, while a search on Qobuz listed them.
        regional()
        dst.catalogue.removeAll { it.id == "pl-s2" || it.id == "pl-s1" }
        val r = run()
        assertNull(r.error)
        assertEquals(setOf("s1", "s2"), r.unavailable.toSet())
        assertEquals(emptyList<String>(), r.absent)
        val items = ToFix.items(env.store.data).associateBy { it.track.id }
        assertTrue(items["s1"]!!.unavailable && !items["s1"]!!.absent)
    }

    @Test fun aSongNotAvailableInTheCountryIsNotProposedAnotherArtistsSong() {
        regional()
        dst.catalogue.removeAll { it.id == "pl-s1" }
        // What the search gives besides: the same title by someone else, close enough to be proposed.
        dst.stale += song(1).copy(id = "other", artists = listOf("Stoneload"))
        val r = run()
        assertEquals(listOf("s1"), r.unavailable)
        assertNull(r.suggestions["s1"])
    }

    @Test fun aSongNoSearchFindsIsStillAbsentNotUnavailable() {
        regional(searchable = false)
        dst.catalogue.clear()
        val r = run()
        assertEquals(3, r.unmatched.size)
        assertEquals(emptyList<String>(), r.unavailable)
        assertEquals(3, r.absent.size)
    }

    @Test fun anAlbumsLinkPastedInTheReviewAddsEverySongToFixItHolds() {
        // Nothing found by the search: the three songs are to fix.
        regional(searchable = false)
        src.lists["p"]!!.add(Track(id = "other", title = "Something Else", artists = listOf("Someone"), album = "Elsewhere", durationMs = 180_000))
        val r = run()
        assertEquals(4, r.unmatched.size)
        val engine = SyncEngine(env)
        val found = runBlocking { engine.searchOnTarget(job(), "https://open.qobuz.com/album/$ALBUM_ID", song(1), r.id) }
        assertTrue(found.fromAlbumLink)
        assertEquals("pl-s1", found.hits.first().track.id)
        assertEquals(3, found.added.size)
        assertEquals(setOf("pl-s0", "pl-s1", "pl-s2"), dst.lists["t"]!!.map { it.id }.toSet())
        for (i in titles.indices) assertEquals("pl-s$i", cached(i))
        assertEquals(listOf("other"), env.store.report(r.id)!!.unmatchedTracks.map { it.id })
    }

    @Test fun anAlbumsLinkWithoutTheReviewOnlyLists() {
        regional(searchable = false)
        val found = runBlocking { SyncEngine(env).searchOnTarget(job(), "https://play.qobuz.com/album/$ALBUM_ID", song(0)) }
        assertEquals(3, found.hits.size)
        assertEquals(emptyList<String>(), found.added)
        assertTrue(dst.lists["t"]!!.isEmpty())
    }

    @Test fun aSongPickedByHandUnderAnIdNoLongerOfferedGoesInFromTheEditionPlayed() {
        regional(searchable = false)
        val r = run()
        val engine = SyncEngine(env)
        runBlocking { engine.resolveManually(job(), r.id, song(2), song(2).copy(id = "x-s2")) }
        assertEquals(listOf("pl-s2"), dst.lists["t"]!!.map { it.id })
        assertEquals("pl-s2", cached(2))
        assertTrue(env.logs.toString(), env.logs.any { "added instead" in it })
    }

    @Test fun aSongPickedByHandStillOfferedAndRefusedStaysRefused() {
        regional(searchable = false)
        dst.refusing += "pl-s2"
        val r = run()
        val engine = SyncEngine(env)
        val e = runCatching { runBlocking { engine.resolveManually(job(), r.id, song(2), song(2).copy(id = "pl-s2")) } }.exceptionOrNull()
        assertTrue(e is ProviderException)
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertTrue(env.logs.toString(), env.logs.any { "which still offers it" in it })
    }

    @Test fun aSongPickedByHandAndNotOnAnyEditionSaysWhyAndStaysRefused() {
        regional(searchable = false)
        dst.catalogue.removeAll { it.id == "pl-s2" }
        val r = run()
        val e = runCatching { runBlocking { SyncEngine(env).resolveManually(job(), r.id, song(2), song(2).copy(id = "x-s2")) } }.exceptionOrNull()
        assertTrue(e is ProviderException)
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertTrue(env.logs.toString(), env.logs.any { "Architects – be very afraid not found on another edition" in it })
    }

    @Test fun aLiveTakePickedByHandIsNeverReplacedByTheStudioOne() {
        // Only the studio take of "deep fake" is on the edition played; the live one picked is gone.
        regional(searchable = false)
        val r = run()
        val live = song(0).copy(id = "x-live", title = "deep fake (Live)")
        val e = runCatching { runBlocking { SyncEngine(env).resolveManually(job(), r.id, song(0), live) } }.exceptionOrNull()
        assertTrue(e is ProviderException)
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertTrue(env.logs.toString(), env.logs.any { "deep fake (Live) not found on another edition" in it && "no song of that title" in it })
    }

    @Test fun aSongIgnoredSinceTheReviewWasOpenedIsNotAddedFromAnAlbum() {
        regional(searchable = false)
        val r = run()
        // Ignored on the job (from another screen), the report still listing it.
        val j = job()
        env.store.upsertJob(j.copy(ignoredSourceIds = listOf("s1")))
        assertTrue(env.store.report(r.id)!!.unmatchedTracks.any { it.id == "s1" })
        val added = runBlocking { SyncEngine(env).resolveFromAlbum(j, r.id, dst.catalogue.toList()) }
        assertEquals(setOf("s0", "s2"), added.map { it.first.id }.toSet())
        assertEquals(setOf("pl-s0", "pl-s2"), dst.lists["t"]!!.map { it.id }.toSet())
    }

    @Test fun qobuzsRefusalOfATrackItDoesNotOfferIsKnown() {
        assertTrue(OtherEditions.notOffered("Qobuz (web): Qobuz: You must pass at least one parameter when using an IN() condition."))
        assertTrue(!OtherEditions.notOffered("Qobuz (web): HTTP 500"))
    }

    /** A live take chosen in the review for "deep fake", its id (x-s0) gone: [live] on the edition played or not. */
    private fun chosenLive(live: Boolean) {
        regional(searchable = false)
        src.lists["p"] = mutableListOf(song(0))
        if (live) dst.catalogue += song(0).copy(id = "pl-live", title = "deep fake (Live)")
        val key = FileStore.cacheKey("msrc", "s0", FileStore.matchTarget("qobuzish", "t"))
        env.store.putMatches(mapOf(key to "x-s0"))
        env.store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, "x-s0", 1L, Named.of(song(0)), Named("deep fake (Live)", "Architects"))))
    }

    @Test fun aSongChosenInTheReviewIsFoundOnAnotherEditionAsChosen() {
        chosenLive(live = true)
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("pl-live"), dst.lists["t"]!!.map { it.id })
        assertEquals("pl-live", cached(0))
    }

    @Test fun aSongChosenInTheReviewIsNeverReplacedByAnotherRecording() {
        chosenLive(live = false)
        val r = run()
        assertNull(r.error)
        // Only the studio take is on the edition played: not the user's song, nothing added.
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertTrue(env.store.data.reviewDecisions.values.none { it.track == "pl-s0" })
    }

    @Test fun theOtherEditionsAreTheSameAlbumByTheSameArtistAndPlayable() {
        val source = song(0)
        val albums = listOf(
            Track(id = "a1", title = ALBUM, artists = listOf("Architects"), kind = Track.KIND_ALBUM, available = false),
            Track(id = "a2", title = "$ALBUM (Deluxe)", artists = listOf("Architects"), kind = Track.KIND_ALBUM),
            Track(id = "a3", title = ALBUM, artists = listOf("Architects"), kind = Track.KIND_ALBUM, available = true),
            Track(id = "a4", title = ALBUM, artists = listOf("Karaoke Band"), kind = Track.KIND_ALBUM),
            Track(id = "a5", title = "For Those That Wish to Exist", artists = listOf("Architects"), kind = Track.KIND_ALBUM),
        )
        assertEquals(listOf("a3", "a2"), OtherEditions.pick(source, albums).map { it.id })
        // The refused id's own album is read last, after every other edition, within the limit.
        val others = (6..8).map { Track(id = "a$it", title = ALBUM, artists = listOf("Architects"), kind = Track.KIND_ALBUM) }
        val own = Track(id = "own", title = ALBUM, artists = listOf("Architects"), kind = Track.KIND_ALBUM, available = true)
        assertEquals(listOf("a6", "a7", "a8"), OtherEditions.pick(source, listOf(own) + others, own = "own").map { it.id })
        assertEquals(listOf("a6", "own"), OtherEditions.pick(source, listOf(own, others[0]), own = "own").map { it.id })
        assertEquals(emptyList<Track>(), OtherEditions.pick(source.copy(album = ""), albums))
        assertEquals("architects $ALBUM", OtherEditions.query(source))
    }

    @Test fun qobuzAlbumLinks() {
        assertEquals(ALBUM_ID, TrackLinks.qobuzAlbum("https://open.qobuz.com/album/$ALBUM_ID"))
        assertEquals(ALBUM_ID, TrackLinks.qobuzAlbum("Listen: https://play.qobuz.com/album/$ALBUM_ID?ref=x"))
        assertEquals("0060255776617", TrackLinks.qobuzAlbum("https://www.qobuz.com/it-it/album/the-classic-symptoms-architects/0060255776617"))
        assertNull(TrackLinks.qobuzAlbum("https://open.qobuz.com/track/463992554"))
        assertNull(TrackLinks.qobuzAlbum("https://evil.example/open.qobuz.com/album/$ALBUM_ID"))
        assertNull(TrackLinks.ownLink("qobuz_web", "https://open.qobuz.com/album/$ALBUM_ID"))
    }

    companion object {
        const val ALBUM = "the classic symptoms of a broken spirit"
        const val ALBUM_ID = "pputstjog9uh3"
    }
}
