package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A preferred edition, and the song or its video ([SameSong]): one for one among tracks that are the same recording, nothing left out, nothing twice. */
class SameSongTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Tube
    private lateinit var engine: SyncEngine

    /** Gives every entry of the title asked for; the ids of [videos] are videos, found by [ofMedia] alone. */
    private class Tube(id: String) : MemoryService(id) {
        val videos = HashSet<String>()
        var media = false
        var broken = false
        var asked = 0
        private fun like(t: Track) = catalogue.filter { Matcher.searchTitle(it.title).startsWith(Matcher.searchTitle(t.title)) }
        override suspend fun search(ctx: Env, track: Track) = like(track).filter { it.id !in videos }
        override suspend fun searchWide(ctx: Env, track: Track) = like(track).filter { it.id in videos }
        override val hasVideos get() = media
        override suspend fun ofMedia(ctx: Env, track: Track, found: List<Track>, video: Boolean): List<Track> {
            asked++
            if (broken) throw ProviderException("busy")
            return if (video) searchWide(ctx, track) else emptyList()
        }
    }

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = Tube("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        dst.lists["t"] = mutableListOf()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun t(id: String, album: String, title: String = "Paper Harbour", ms: Long = 200_000, year: Int = 0, by: String = "") =
        Track(id, title, listOf("Lumenfall"), album, ms, year = year, albumArtist = by)

    private fun run(edition: String? = null, media: String? = null, mirror: Boolean = false, vararg source: Track): List<String> {
        src.lists["p"] = source.toMutableList()
        val j = SyncJob("j", "J", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", "t", "t"), policy = MatchPolicy(edition = edition, media = media), mirrorRemovals = mirror)
        env.store.upsertJob(j)
        val r = runBlocking { engine.run(j) }
        assertNull(r.error)
        return dst.lists["t"]!!.map { it.id }
    }

    private val plain = t("o", "Glass Rivers")
    private val deluxe = t("d", "Glass Rivers (Deluxe Edition)")

    @Test fun theEditionAskedForIsTakenAndNoneAsBefore() {
        dst.catalogue += listOf(deluxe, plain)
        val before = run(null, null, false, t("s", "Glass Rivers (Deluxe Edition)"))
        assertEquals("as today: the first of the two", listOf("d"), before)
        for ((wish, id) in listOf(MatchPolicy.ANY to "d", MatchPolicy.ORIGINAL to "o", MatchPolicy.DELUXE to "d")) {
            setUp(); dst.catalogue += listOf(deluxe, plain)
            assertEquals(wish, listOf(id), run(wish, null, false, t("s", "Glass Rivers (Deluxe Edition)")))
        }
    }

    @Test fun aRemasterIsTheFullerEditionAlsoByItsTitleAlone() {
        val remaster = t("r", "Glass Rivers", "Paper Harbour - Remastered 2011", ms = 201_500)
        dst.catalogue += listOf(plain, remaster)
        assertEquals(listOf("r"), run(MatchPolicy.DELUXE, null, false, t("s", "Glass Rivers")))
        setUp(); dst.catalogue += listOf(remaster, plain)
        assertEquals(listOf("o"), run(MatchPolicy.ORIGINAL, null, false, t("s", "Glass Rivers", "Paper Harbour - Remastered 2011", ms = 201_500)))
    }

    @Test fun settingsCountWhereTheSyncSaysNothing() {
        dst.catalogue += listOf(deluxe, plain)
        env.store.updateSettings { it.copy(edition = MatchPolicy.ORIGINAL) }
        assertEquals(listOf("o"), run(null, null, false, t("s", "Glass Rivers (Deluxe Edition)")))
        setUp(); dst.catalogue += listOf(deluxe, plain)
        env.store.updateSettings { it.copy(edition = MatchPolicy.ORIGINAL) }
        assertEquals("the sync's own word first", listOf("d"), run(MatchPolicy.ANY, null, false, t("s", "Glass Rivers (Deluxe Edition)")))
    }

    /** Whatever is preferred, none of these takes the song's place. */
    @Test fun neverAnotherRecordingACompilationOrAnotherAlbum() {
        val others = listOf(
            t("live", "Glass Rivers", "Paper Harbour (Live)"), t("remix", "Glass Rivers", "Paper Harbour (Remix)"), t("acoustic", "Glass Rivers", "Paper Harbour (Acoustic)"),
            t("concert", "Glass Rivers - Live"), t("versions", "Glass Rivers (Acoustic Version)"), t("hits", "Greatest Hits"), t("long", "Glass Rivers", ms = 245_000),
            t("other", "Copper Lanterns"), t("nolength", "Glass Rivers", ms = 0), t("clean", "Glass Rivers", "Paper Harbour (Clean)").copy(explicit = false),
            t("gone", "Glass Rivers").copy(available = false), t("various", "Glass Rivers", by = "Various Artists"),
        )
        for (o in others) for (wish in listOf(MatchPolicy.ORIGINAL, MatchPolicy.DELUXE)) {
            setUp()
            val held = deluxe.copy(explicit = true)
            dst.catalogue += listOf(held, o)
            assertEquals("${o.id}, $wish", listOf("d"), run(wish, null, false, t("s", "Glass Rivers (Deluxe Edition)").copy(explicit = true)))
        }
    }

    @Test fun fromACompilationOnlyToTheAlbumTheServiceTellsIsItsOwn() {
        val hits = t("h", "Greatest Hits", year = 2004, by = "Lumenfall")
        dst.catalogue += listOf(hits, t("o", "Glass Rivers", year = 1998, by = "Lumenfall"))
        assertEquals(listOf("o"), run(MatchPolicy.ORIGINAL, null, false, t("s", "Greatest Hits")))
        for (o in listOf(t("o", "Glass Rivers"), t("o", "Glass Rivers", year = 2010, by = "Lumenfall"), t("o", "Film Songs", year = 1999, by = "Veltro"), t("o", "Paper Harbour", year = 1998, by = "Lumenfall"))) {
            setUp(); dst.catalogue += listOf(hits, o)
            assertEquals("$o ${o.year} ${o.albumArtist}", listOf("h"), run(MatchPolicy.ORIGINAL, null, false, t("s", "Greatest Hits")))
        }
    }

    /** Two entries of one song in the source, which today share one track of the target: they still share one, of the edition preferred. */
    @Test fun twoEntriesThatShareATrackStillShareOne() {
        for ((wish, id) in listOf(MatchPolicy.ANY to "d", MatchPolicy.ORIGINAL to "o", MatchPolicy.DELUXE to "d")) {
            setUp(); dst.catalogue += listOf(deluxe, plain)
            val two = arrayOf(t("s1", "Glass Rivers (Deluxe Edition)"), t("s2", "Glass Rivers", "Paper Harbour"))
            assertEquals(wish, listOf(id), run(wish, null, true, *two))
            assertEquals("$wish, again", listOf(id), run(wish, null, true, *two))
        }
    }

    @Test fun aSongOnThePlaylistIsNeverAddedInAnotherEditionNorTakenOff() {
        dst.catalogue += listOf(deluxe, plain)
        dst.lists["t"] = mutableListOf(deluxe)
        assertEquals(listOf("d"), run(MatchPolicy.ORIGINAL, null, true, t("s", "Glass Rivers (Deluxe Edition)")))
    }

    @Test fun aSongMatchedBeforeKeepsItsEditionWhenThePreferenceChanges() {
        dst.catalogue += listOf(deluxe, plain)
        val s = t("s", "Glass Rivers (Deluxe Edition)")
        assertEquals(listOf("d"), run(null, null, true, s))
        assertEquals("nothing changes places", listOf("d"), run(MatchPolicy.ORIGINAL, null, true, s))
        val j = env.store.job("j")!!
        assertEquals("nor is the source read again for it", SyncEngine(env).runKey(j.copy(policy = MatchPolicy())), SyncEngine(env).runKey(j))
        assertTrue(dst.lists["t"]!!.size == 1)
    }

    @Test fun thePreviewShowsTheEditionTheRunAdds() = runBlocking {
        dst.catalogue += listOf(deluxe, plain)
        src.lists["p"] = mutableListOf(t("s", "Glass Rivers (Deluxe Edition)"))
        for (target in listOf<String?>("t", null)) {
            val j = SyncJob("j$target", "J", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", target, "t"), policy = MatchPolicy(edition = MatchPolicy.ORIGINAL)).also { env.store.upsertJob(it) }
            val plan = engine.plan(j, createTarget = false, interactive = true)
            assertEquals("$target", listOf("o"), plan.toAdd.map { it.id })
            assertEquals(listOf("o"), plan.newMatches.values.toList())
        }
    }

    // ------------------------------------------------------------------ the song or its video

    private val video = Track("v", "Paper Harbour (Official Video)", listOf("Lumenfall"), durationMs = 201_000)

    @Test fun theVideoIsTakenWhereAskedAndTheSongWithoutOne() {
        fun shop(vararg more: Track) { setUp(); dst.media = true; dst.catalogue += plain; dst.catalogue += more; dst.videos += more.map { it.id } }
        shop(video)
        assertEquals(listOf("o"), run(null, null, false, t("s", "Glass Rivers")))
        assertEquals("not asked for", 0, dst.asked)
        shop(video)
        assertEquals(listOf("o"), run(null, MatchPolicy.SONG, false, t("s", "Glass Rivers")))
        shop(video)
        assertEquals(listOf("v"), run(null, MatchPolicy.VIDEO, false, t("s", "Glass Rivers")))
        assertEquals("once matched, not asked again", listOf("v"), run(null, MatchPolicy.VIDEO, true, t("s", "Glass Rivers")))
        assertEquals(1, dst.asked)
        shop(video.copy(title = "Paper Harbour (Live)"), video.copy(id = "l", durationMs = 262_000), video.copy(id = "x", artists = listOf("Someone Else")))
        assertEquals(listOf("o"), run(null, MatchPolicy.VIDEO, false, t("s", "Glass Rivers")))
        shop(video); dst.broken = true
        assertEquals("a service that fails takes nothing away", listOf("o"), run(null, MatchPolicy.VIDEO, false, t("s", "Glass Rivers")))
    }

    @Test fun aServiceWithNoVideosIsNotAsked() {
        dst.catalogue += plain
        assertEquals(listOf("o"), run(null, MatchPolicy.VIDEO, false, t("s", "Glass Rivers")))
        assertEquals(0, dst.asked)
    }

    // ------------------------------------------------------------------ what is saved

    @Test fun leftAsTheyAreTheyAreNotWritten() {
        val text = com.xlollx.songport.net.json.encodeToString(MatchPolicy.serializer(), MatchPolicy(strictness = 1))
        assertFalse(text, "edition" in text || "media" in text)
        assertEquals(SameSong.wish(MatchPolicy(), com.xlollx.songport.data.Settings()), null)
        assertNull("a word of a later version", SameSong.wish(MatchPolicy(edition = "vinyl"), com.xlollx.songport.data.Settings()))
    }

    /** One song that is two tracks there ([PartsPlan]), and an ordinary one that is, or could be, one of the two: with a preference the playlist gets what it gets without. */
    @Test fun aTrackThatIsPartOfASongIsNeitherReplacedNorTaken() {
        com.xlollx.songport.Features.build = true
        try {
            for (part in listOf(deluxe, plain)) for (preview in listOf(false, true)) {
                fun got(wish: String?): List<String> {
                    setUp(); if (preview) dst.lists.clear()
                    val whole = t("w", "Glass Rivers", "Velvet Lantern / Paper Harbour", 400_000)
                    val first = t("l", "Glass Rivers", "Velvet Lantern")
                    dst.catalogue += listOf(deluxe, plain, first)
                    val key = com.xlollx.songport.data.FileStore.cacheKey("msrc", "w", "mdst")
                    env.store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, "l", 1_000, Named.of(whole), Named.of(first), SongParts.chosen(listOf(first, part)))))
                    env.store.putMatches(mapOf(key to "l"))
                    val song = t("s", "Glass Rivers (Deluxe Edition)")
                    if (!preview) return run(wish, null, false, whole, song)
                    src.lists["p"] = mutableListOf(whole, song)
                    val j = SyncJob("j", "J", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", null, "t"), policy = MatchPolicy(edition = wish))
                    env.store.upsertJob(j)
                    return runBlocking { engine.plan(j, createTarget = false, interactive = true) }.toAdd.map { it.id }
                }
                val today = got(null)
                assertTrue("$today", "l" in today && part.id in today)
                assertEquals("part ${part.id}, preview $preview", today, got(MatchPolicy.ORIGINAL))
            }
        } finally { com.xlollx.songport.Features.build = false }
    }

    /** A song the person took out as it did not play comes back by their yes alone ([PlaysAgain]), also as the edition a sync prefers. */
    @Test fun aSongTakenOutAsItDidNotPlayIsNotPutBackAsThePreferredOne() {
        dst.catalogue += listOf(deluxe, plain)
        env.store.updateSettings { it.copy(playsAgain = false) }
        PlaysAgain.remember(env, "mdst", "t", "t", listOf(plain to 0), removed = true)
        assertEquals(listOf("d"), run(MatchPolicy.ORIGINAL, null, false, t("s", "Glass Rivers (Deluxe Edition)")))
    }

    /** What was chosen by hand is not looked at by the preview either, as by the run. */
    @Test fun thePreviewLeavesAChoiceMadeByHand() {
        for (chosen in listOf(false, true)) {
            setUp(); dst.lists.clear(); dst.catalogue += listOf(deluxe, plain)
            val song = t("s", "Glass Rivers (Deluxe Edition)")
            src.lists["p"] = mutableListOf(song)
            if (chosen) env.store.recordDecisions(mapOf(com.xlollx.songport.data.FileStore.cacheKey("msrc", "s", "mdst") to
                ReviewDecision(DecisionKind.MATCH, "d", 1_000, Named.of(song), Named.of(deluxe))))
            val j = SyncJob("j", "J", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", null, "t"), policy = MatchPolicy(edition = MatchPolicy.ORIGINAL))
            env.store.upsertJob(j)
            assertEquals(listOf(if (chosen) "d" else "o"), runBlocking { engine.plan(j, createTarget = false, interactive = true) }.toAdd.map { it.id })
        }
    }

    /** "Not the same song", said of a video in the review: the first song of a run, asked for ahead of the others, keeps to it too. */
    @Test fun aVideoSaidToBeAnotherSongIsNotTaken() {
        for (said in listOf(false, true)) for (resumed in listOf(false, true)) {
            setUp(); dst.media = true
            dst.catalogue += listOf(plain, t("v", "", "Paper Harbour")); dst.videos += "v"
            if (said) env.store.putTwoSongs("msrc", "mdst", listOf("s" to "v"))
            // A run that goes on after the day's limit searches its first song before all else.
            if (resumed) {
                val j = SyncJob("j", "J", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", "t", "t"))
                env.store.upsertJob(j)
                env.store.update { it.copy(dailyResume = mapOf("j" to DailyResume.Plan("mdst", 1, 1, com.xlollx.songport.data.FileStore.sideKey("msrc", "p") + ">" + com.xlollx.songport.data.FileStore.sideKey("mdst", "t"), next = t("s", "Glass Rivers")))) }
            }
            assertEquals("said $said, resumed $resumed", listOf(if (said) "o" else "v"), run(null, MatchPolicy.VIDEO, false, t("s", "Glass Rivers")))
        }
    }
}
