package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The guards around Mirror removals: the cap on large removals and the preview's confirmation that
 * lifts it once, the two-way pair that never removes, and the preview's unsure matches, which the
 * run reviews again unless the preview settled them. Two services in memory; notes read by name.
 */
class RemovalSafetyTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private lateinit var engine: SyncEngine

    private fun t(id: String, title: String) = Track(id = id, title = title, artists = listOf("Band"), album = "Album", durationMs = 200_000)

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(mirror: Boolean = true, linked: String? = null, follows: Boolean = false): SyncJob =
        SyncJob(
            id = "job-" + System.nanoTime(), name = "test",
            source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"),
            mirrorRemovals = mirror, linkedJobId = linked, followsChanges = follows,
        ).also { env.store.upsertJob(it) }

    /**
     * A multi sync of three playlists that all send and receive, on connectors that keep their
     * listings: a song taken off one by its owner leaves all, and put back there half a minute later
     * it comes back on all. [servesFor]: how old a listing kept may be for a read that starts.
     * Answers whether the run right after saw it.
     */
    private fun putBackAfterARemoval(servesFor: Long): Boolean {
        com.xlollx.songport.Features.build = true
        com.xlollx.songport.shared.SigCache.clear()
        try {
            env = ContractEnv()
            engine = SyncEngine(env)
            val all = listOf("ka", "kb", "kc").map { id ->
                MemoryService(id).apply {
                    catalogue += (1..6).map { Track("$id$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + "$it".padStart(5, '0')) }
                    lists["mix"] = catalogue.toMutableList()
                    keepsListings = true
                    this.servesFor = servesFor
                }
            }
            Providers.testDoubles = all
            val group = com.xlollx.songport.shared.Nway.create(env, "Mix", all.map { PlaylistRef(it.id, "mix", "mix") to true })
            fun sync(after: Long) {
                all.forEach { it.listingClock += after }
                runBlocking { com.xlollx.songport.shared.Nway.run(env, engine, group) }.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
            }
            fun songs() = all.map { s -> s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted() }
            fun everywhere(n: Iterable<Int>) = List(3) { n.toList() }
            sync(0)
            val b = all[1]
            val song = b.lists["mix"]!!.first { it.title == "Song 3" }
            b.lists["mix"]!!.remove(song)
            sync(300_000)
            assertEquals("taken off on one, it leaves all", everywhere(listOf(1, 2, 4, 5, 6)), songs())
            b.lists["mix"]!! += song
            sync(35_000)
            val seen = songs() == everywhere(1..6)
            // Whatever that run saw, once it is back it is not removed again for the earlier removal.
            sync(300_000)
            repeat(3) { sync(35_000); assertEquals(everywhere(1..6), songs()) }
            return seen
        } finally {
            com.xlollx.songport.Features.build = false
        }
    }

    /** The owner's case (25/12): served the listing of the run before for two minutes, a sync did not see the song put back. */
    @Test fun aSongPutBackRightAfterItsRemovalComesBackEverywhere() {
        assertFalse("the listing kept two minutes, as up to 2.4.6: not seen", putBackAfterARemoval(120_000))
        assertTrue("a read that starts takes one of 15 seconds at most", putBackAfterARemoval(15_000))
    }

    /** The owner's case (05/11): a colour picked while the first run was making the target stays. */
    @Test fun aColourChosenDuringTheFirstRunIsKept() = runBlocking {
        src.lists["p"] = mutableListOf(t("a", "Alpha"))
        dst.catalogue += t("da", "Alpha")
        val j = SyncJob(id = "job-colour", name = "test", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", null, "New"))
            .also { env.store.upsertJob(it) }
        dst.onCreate = { env.store.upsertJob(env.store.job(j.id)!!.copy(color = "teal")) }
        engine.run(j)
        val after = env.store.job(j.id)!!
        assertEquals("teal", after.color)
        assertTrue(after.target.playlistId != null)
    }

    /**
     * The end of a run asks the target for its version and then writes the job: an edit saved while
     * the service answers (here its name, each time it is asked: the last one counts) must
     * not be written over by the copy read before the call.
     */
    @Test fun anEditSavedWhileTheRunEndsIsKept() = runBlocking {
        src.lists["p"] = mutableListOf(t("a", "Alpha"))
        dst.catalogue += t("da", "Alpha")
        dst.lists["t"] = mutableListOf()
        dst.versions["t"] = "v1"
        val j = job()
        var asked = 0
        dst.onVersion = { asked++; env.store.upsertJob(env.store.job(j.id)!!.copy(name = "edit $asked", mirrorRemovals = false)) }
        engine.run(j)
        assertTrue(asked > 0)
        val after = env.store.job(j.id)!!
        assertEquals("edit $asked", after.name)
        assertFalse(after.mirrorRemovals)
        assertEquals("the run's own note is written all the same", "v1", after.targetVersion)
    }

    /** The source lists 2 of the target's 20 tracks: 18 removals, held back by the cap. */
    private fun largeRemoval() {
        src.lists["p"] = mutableListOf(t("a", "Alpha"), t("b", "Beta"))
        dst.catalogue += listOf(t("da", "Alpha"), t("db", "Beta"))
        dst.lists["t"] = (listOf(t("da", "Alpha"), t("db", "Beta")) + (1..18).map { t("dx$it", "Extra $it") }).toMutableList()
    }

    @Test fun largeRemovalsAreHeldBackAndThePreviewAsksForConfirmation() = runBlocking {
        largeRemoval()
        val j = job()
        val r = engine.run(j)
        assertEquals(r.notes.toString(), 0, r.removed)
        assertEquals(18, r.heldBack)
        assertTrue(r.notes.toString(), r.notes.any { it == "note_removals_capped(18,20)" })
        assertEquals(20, dst.lists["t"]!!.size)
        val plan = engine.plan(j, createTarget = false, interactive = true)
        assertEquals(18, plan.toRemove.size)
        assertTrue(plan.removalsNeedConfirmation)
        assertEquals(0, plan.heldBackRemovals)
    }

    /**
     * The owner's case: Liked songs (3 tracks, one not found) into a Liked songs that holds hundreds,
     * Mirror on. The hold is in the report the card reads, next to the not found, and the note speaks
     * of unliking.
     */
    @Test fun likedIntoALargeLikedHoldsTheUnlikesBackNextToANotFound() = runBlocking {
        val liked = MusicProvider.LIKED_ID
        src.lists[liked] = mutableListOf(t("a", "Alpha"), t("b", "Beta"), t("c", "Gamma"))
        dst.catalogue += listOf(t("da", "Alpha"), t("db", "Beta"))
        dst.lists[liked] = (listOf(t("da", "Alpha")) + (1..300).map { t("dx$it", "Extra $it") }).toMutableList()
        val j = SyncJob(
            id = "liked", name = "Liked songs", source = PlaylistRef("msrc", liked, "Liked songs"),
            target = PlaylistRef("mdst", liked, "Liked songs"), mirrorRemovals = true,
        ).also { env.store.upsertJob(it) }
        val r = engine.run(j)
        assertTrue(r.ok)
        assertEquals(1, r.unmatchedTracks.size)
        assertEquals(1, r.added)
        assertEquals(0, r.removed)
        assertEquals(300, r.heldBack)
        assertTrue(r.notes.toString(), r.notes.any { it == "note_unlikes_capped(300,301)" })
        val stored = env.store.report(env.store.job(j.id)!!.lastReportId!!)!!
        assertEquals(300, stored.heldBack)
        assertEquals(302, dst.lists[liked]!!.size)
    }

    @Test fun aSmallRemovalNeedsNoConfirmation() = runBlocking {
        src.lists["p"] = mutableListOf(t("a", "Alpha"))
        dst.catalogue += t("da", "Alpha")
        dst.lists["t"] = mutableListOf(t("da", "Alpha"), t("dx", "Extra"))
        val j = job()
        assertFalse(engine.plan(j, createTarget = false, interactive = true).removalsNeedConfirmation)
        val r = engine.run(j)
        assertEquals(1, r.removed)
        assertEquals(0, r.heldBack)
    }

    @Test fun theConfirmationLiftsTheCapForOneRun() = runBlocking {
        largeRemoval()
        val j = job()
        val plan = engine.plan(j, createTarget = false, interactive = true)
        env.store.confirmRemovals(j.id, plan.toRemove.map { it.id })
        val r = engine.run(j)
        assertEquals(r.notes.toString(), 18, r.removed)
        assertEquals(0, r.heldBack)
        assertEquals(listOf("da", "db"), dst.lists["t"]!!.map { it.id })
        assertNull("used once, then gone", env.store.data.removalConfirmations[j.id])
    }

    @Test fun aConfirmationThatDoesNotCoverEveryRemovalIsDropped() = runBlocking {
        largeRemoval()
        val j = job()
        // The user saw 17 of them; one more turned up since.
        env.store.confirmRemovals(j.id, (1..17).map { "dx$it" })
        val r = engine.run(j)
        assertEquals(0, r.removed)
        assertEquals(18, r.heldBack)
        assertNull(env.store.data.removalConfirmations[j.id])
        // And a second run is held back again: the confirmation does not linger.
        assertEquals(0, engine.run(j).removed)
        assertEquals(20, dst.lists["t"]!!.size)
    }

    @Test fun fewerRemovalsThanConfirmedStillPass() = runBlocking {
        largeRemoval()
        val j = job()
        env.store.confirmRemovals(j.id, (1..18).map { "dx$it" } + "gone-since")
        dst.lists["t"]!!.removeAll { it.id == "dx18" }
        val r = engine.run(j)
        assertEquals(17, r.removed)
    }

    /** A daylist renews itself: with "changes by itself" its turnover goes through, scheduled runs included. */
    @Test fun aSourceThatChangesByItselfIsFollowedWithoutConfirmation() = runBlocking {
        largeRemoval()
        val j = job(follows = true)
        val r = engine.run(j, unattended = true)
        assertEquals(r.notes.toString(), 18, r.removed)
        assertEquals(0, r.heldBack)
        assertEquals(2, dst.lists["t"]!!.size)
        largeRemoval()
        assertTrue(!engine.plan(j, createTarget = false, interactive = true).removalsNeedConfirmation)
    }

    @Test fun aScheduledRunKeepsTheCapAndLeavesTheConfirmation() = runBlocking {
        largeRemoval()
        val j = job()
        env.store.confirmRemovals(j.id, (1..18).map { "dx$it" })
        val r = engine.run(j, unattended = true)
        assertEquals(0, r.removed)
        assertEquals(18, r.heldBack)
        assertTrue("left for the run the user started", env.store.data.removalConfirmations.containsKey(j.id))
    }

    @Test fun anOldConfirmationIsIgnored() = runBlocking {
        largeRemoval()
        val j = job()
        env.store.update { d ->
            d.copy(removalConfirmations = mapOf(j.id to com.xlollx.songport.data.RemovalConfirmation(
                (1..18).map { "dx$it" }.toSet(), System.currentTimeMillis() - FileStore.CONFIRMATION_TTL_MS - 1,
            )))
        }
        assertEquals(0, engine.run(j).removed)
    }

    @Test fun deletingTheSyncDropsItsConfirmation() {
        val j = job()
        env.store.confirmRemovals(j.id, listOf("x"))
        env.store.deleteJob(j.id)
        assertTrue(env.store.data.removalConfirmations.isEmpty())
    }

    @Test fun aTwoWayPairNeverRemoves() = runBlocking {
        src.lists["p"] = mutableListOf(t("a", "Alpha"))
        dst.catalogue += t("da", "Alpha")
        // "dn" was just added on the target: the reverse sync has not copied it back yet.
        dst.lists["t"] = mutableListOf(t("da", "Alpha"), t("dn", "New on the target"))
        val reverse = job(mirror = false)
        val j = job(linked = reverse.id)
        val r = engine.run(j)
        assertEquals(0, r.removed)
        assertEquals(2, dst.lists["t"]!!.size)
        assertTrue(r.notes.toString(), r.notes.any { it == "note_two_way_no_removals(1)" })
        // Without its twin (Two-way turned off, twin deleted) the mirror works again.
        env.store.deleteJob(reverse.id)
        assertEquals(1, engine.run(env.store.job(j.id)!!).removed)
    }

    @Test fun unsureMatchesSeenInThePreviewAreReviewedByTheRun() = runBlocking {
        // A weaker match: 20 s longer, so the score lands between the accept and the review lines.
        src.lists["p"] = mutableListOf(Track(id = "a", title = "Alpha", artists = listOf("Band"), album = "Album", durationMs = 200_000))
        dst.catalogue += Track(id = "da", title = "Alpha", artists = listOf("Band"), album = "Album", durationMs = 220_000)
        dst.lists["t"] = mutableListOf()
        val j = job(mirror = false)
        val plan = engine.plan(j, createTarget = false, interactive = true)
        assertEquals(plan.toString(), 1, plan.uncertain.size)
        assertNull("not remembered by the preview", env.store.cachedMatch("msrc", "a", "mdst"))
        val r = engine.run(j)
        assertEquals(1, r.added)
        assertEquals("the run asks again", 1, r.reviewTracks.size)
    }

    @Test fun anUnsureMatchSettledInThePreviewIsNotAskedAgain() = runBlocking {
        src.lists["p"] = mutableListOf(Track(id = "a", title = "Alpha", artists = listOf("Band"), album = "Album", durationMs = 200_000))
        dst.catalogue += Track(id = "da", title = "Alpha", artists = listOf("Band"), album = "Album", durationMs = 220_000)
        dst.lists["t"] = mutableListOf()
        val j = job(mirror = false)
        val review = engine.plan(j, createTarget = false, interactive = true).uncertain.single()
        // "Looks right" in the preview.
        engine.rematchInPlan(j, review, review.chosen)
        val r = engine.run(j)
        assertEquals(1, r.added)
        assertTrue(r.reviewTracks.isEmpty())
    }
}

/** A music service in memory: a catalogue searched by normalised title, and playlists. */
open class MemoryService(override val serviceId: String) : MusicProvider {
    /** Versions a test sets per playlist (MusicProvider.playlistVersion); none by default. */
    val versions = HashMap<String, String>()
    /** Runs inside [playlistVersion], before it answers: what the user does while the service is asked. */
    var onVersion: (() -> Unit)? = null
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? { onVersion?.invoke(); return versions[playlistId] }
    val catalogue = ArrayList<Track>()
    val lists = LinkedHashMap<String, MutableList<Track>>()

    override val displayName: String get() = serviceId
    override val brandColor: Long = 0xFF888888
    override val noteName: String = ""
    override val requiresAuth: Boolean = false
    override val searchParallelism: Int = 1

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = "tester"
    override fun startAuth(ctx: Env) {}
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
    override fun disconnect(ctx: Env) {}

    /** Playlist names a test sets (a source that renames itself); the id otherwise. */
    val names = HashMap<String, String>()
    val renames = ArrayList<Pair<String, String>>()
    override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, t) -> Playlist(id, names[id] ?: id, t.size) }
    /** Cover addresses a test sets per playlist, and the covers set on this service. */
    val coverUrls = HashMap<String, String>()
    val covers = ArrayList<Pair<String, ByteArray>>()
    var takesCovers = false
    override val canSetCover: Boolean get() = takesCovers
    /** Covers here came with 1.18 (a sync sets them only with Features.v2). */
    var coversAreV2 = false
    override val coverIsV2: Boolean get() = coversAreV2
    /** Thrown by [setPlaylistCover] when set: a service that refuses the picture. */
    var coverFailure: Exception? = null
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) { coverFailure?.let { throw it }; covers += playlistId to jpeg }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = Playlist(playlistId, names[playlistId] ?: playlistId, imageUrl = coverUrls[playlistId])
    override val canCreatePlaylists: Boolean get() = true
    /** Runs inside [renamePlaylist]: what the user does while the target is renamed. */
    var onRename: (() -> Unit)? = null
    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { onRename?.invoke(); names[playlistId] = name; renames += playlistId to name }
    /** Thrown by [tracks] when set: a service that fails the whole run. */
    var failure: Exception? = null
    /** Sizes the next reads stop at, one per read: a listing the service sends in part. */
    val shortReads = ArrayDeque<Int>()
    /**
     * A connector that keeps a listing for a while, as the Bridge does for two minutes: a read is
     * served from the one kept, unless it is asked fresh ([MusicProvider.FreshRead]); a write drops it.
     */
    var keepsListings = false
    val kept = HashMap<String, List<Track>>()
    /** How long after its fetch (by [listingClock]) a listing kept still serves a read that starts; for ever, unless a test says. */
    var servesFor = Long.MAX_VALUE
    var listingClock = 0L
    private val keptAt = HashMap<String, Long>()
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        failure?.let { throw it }
        if (keepsListings && !MusicProvider.readsFresh()) kept[playlistId]?.takeIf { listingClock - (keptAt[playlistId] ?: listingClock) < servesFor }?.let { return it }
        val all = lists[playlistId]?.toList() ?: throw ProviderException("$serviceId: no playlist $playlistId")
        return (shortReads.removeFirstOrNull()?.let { all.take(it) } ?: all).also { if (keepsListings) { kept[playlistId] = it; keptAt[playlistId] = listingClock } }
    }
    /** When set, every search fails with this message (a service asking for a pause, say). */
    var searchError: String? = null
    /** Titles whose search fails, as a service refusing them would. */
    val failingSearches = HashSet<String>()
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.title in failingSearches) throw ProviderException("$serviceId: search refused (HTTP 400)")
        searchError?.let { throw ProviderException(it) }
        val wanted = Matcher.normalizeTitle(track.title)
        return catalogue.filter { Matcher.normalizeTitle(it.title) == wanted }
    }
    /** Runs inside [createPlaylist]: what the user does while the first run makes the target. */
    var onCreate: (() -> Unit)? = null
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        onCreate?.invoke()
        lists[name] = ArrayList()
        return Playlist(name, name, 0)
    }
    /** Thrown by [addTracks] when set: a service that refuses every addition. */
    var addFailure: Exception? = null
    /** Ids refused on adding (see [addTracks]). */
    var refuseIds: Set<String> = emptySet()
    var addCalls = 0
    /** Whether each add came while the job keeps the order (MusicProvider.OrderedAdds). */
    val addsInOrder = ArrayList<Boolean>()
    /**
     * When set, the service takes this many more tracks and then limits the requests, as Deezer's
     * likes do: with [limitAnswer] (by default the Bridge's partial answer, the ids it did not take),
     * on this call and every later one until it is set back to null.
     */
    var limitAfter: Int? = null
    var limitAnswer: (notAdded: List<String>) -> Exception = { com.xlollx.songport.model.AddsLimited(it.toSet(), "$serviceId: too many requests") }
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        addCalls++
        kept.remove(playlistId)
        addsInOrder += MusicProvider.addsInOrder()
        addFailure?.let { throw it }
        limitAfter?.let { room ->
            if (tracks.size > room) {
                lists.getOrPut(playlistId) { ArrayList() } += tracks.take(room)
                limitAfter = 0
                throw limitAnswer(tracks.drop(room).map { it.id })
            }
            limitAfter = room - tracks.size
        }
        // As YouTube Music through the Bridge: a block of several takes all but the songs it refuses, named.
        val (no, yes) = tracks.partition { it.id in refuseIds }
        if (no.isNotEmpty() && tracks.size > 1) {
            lists.getOrPut(playlistId) { ArrayList() } += yes
            throw com.xlollx.songport.model.TracksRefused(no.associate { it.id to "refused" })
        }
        if (no.isNotEmpty()) throw ProviderException("refused")
        lists.getOrPut(playlistId) { ArrayList() } += tracks
    }
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val ids = tracks.map { it.id }.toSet()
        kept.remove(playlistId)
        lists[playlistId]?.removeAll { it.id in ids }
    }
}
