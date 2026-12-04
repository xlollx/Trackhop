package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "See matches": a sync's songs one by one from the caches and the last report, and how each was matched. */
class MatchViewTest {
    private val job = SyncJob(id = "j", name = "Night Drive", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"), lastReportId = "r")
    private fun key(id: String) = FileStore.cacheKey("msrc", id, "mdst")

    private val isrc = Track(id = "s1", title = "Glasshouse", artists = listOf("Ines Varga"), isrc = "GBAAA2400001")
    private val dIsrc = Track(id = "d1", title = "Glass House (Remastered)", artists = listOf("Ines Varga"), isrc = "gbaaa2400001")
    private val exact = Track(id = "s2", title = "Sodium Lights", artists = listOf("North Pier Club"))
    private val dExact = Track(id = "d2", title = "Sodium Lights", artists = listOf("North Pier Club"))
    private val fuzzy = Track(id = "s3", title = "Low Tide (Live at Kelso Hall)", artists = listOf("Marlow & Finch"), durationMs = 200_000)
    private val dFuzzy = Track(id = "d3", title = "Low Tides", artists = listOf("Marlow & Finch"), durationMs = 200_000)
    private val hand = Track(id = "s4", title = "Velvet Nebula", artists = listOf("Quartz Ring"))
    private val dHand = Track(id = "d4", title = "Something Else Entirely", artists = listOf("Another Act"))
    private val lost = Track(id = "s5", title = "Paper Comet", artists = listOf("Iron Finch"))
    private val skipped = Track(id = "s6", title = "Quiet Harbour", artists = listOf("Dune Bells"))

    private fun data(): StoreData = StoreData(
        jobs = listOf(job),
        reports = listOf(SyncReport(id = "r", jobId = "j", jobName = "Night Drive", startedEpoch = 1, durationMs = 1,
            reviewTracks = listOf(MatchReview(fuzzy, dFuzzy, 0.8)), unmatchedTracks = listOf(lost))),
        matchCache = mapOf(key("s1") to "d1", key("s2") to "d2", key("s3") to "d3", key("s4") to "d4"),
        missCache = mapOf(key("s5") to System.currentTimeMillis()),
        missRevision = Matcher.REVISION,
        ignoredTracks = setOf(key("s6")),
        reviewDecisions = mapOf(key("s4") to ReviewDecision(DecisionKind.MATCH, "d4", 9)),
    )

    private val names: Map<String, Track> = listOf(isrc, exact, fuzzy, hand, lost, skipped).associateBy { SavedMatches.nameKey("msrc", it.id) } +
        listOf(dIsrc, dExact, dFuzzy, dHand).associateBy { SavedMatches.nameKey("mdst", it.id) }

    private fun rows() = MatchView.rows(data(), job, names).associateBy { it.source.id }

    @Test fun eachSongIsMatchedNotFoundToReviewOrIgnored() {
        val r = rows()
        assertEquals(MatchView.State.MATCHED, r.getValue("s1").state)
        assertEquals("d1", r.getValue("s1").target!!.id)
        assertEquals(MatchView.State.NOT_FOUND, r.getValue("s5").state)
        assertNull(r.getValue("s5").target)
        assertEquals(MatchView.State.TO_REVIEW, r.getValue("s3").state)
        assertEquals(MatchView.State.IGNORED, r.getValue("s6").state)
    }

    @Test fun howItWasMatchedIsToldFromTheTwoSongs() {
        val r = rows()
        assertEquals(MatchView.How.ISRC, r.getValue("s1").how)
        assertEquals(MatchView.How.EXACT, r.getValue("s2").how)
        assertEquals(MatchView.How.FUZZY, r.getValue("s3").how)
        assertTrue(r.getValue("s3").percent!! in 1..99)
        // Chosen by hand: manual, whatever the words say, and no score.
        assertEquals(MatchView.How.MANUAL, r.getValue("s4").how)
        assertNull(r.getValue("s4").percent)
    }

    @Test fun theSameFileIsAPathMatch() {
        val a = Track(id = "x", title = "Song", path = "/music/Artist/Album/01 Song.flac")
        val b = Track(id = "y", title = "Song", path = "D:\\Music\\Artist\\Album\\01 Song.flac")
        assertEquals(MatchView.How.PATH, MatchView.how(a, b, false, job)!!.first)
    }

    @Test fun problemsComeFirstAndTheFiltersCountThem() {
        val all = MatchView.rows(data(), job, names)
        assertEquals(listOf("s5", "s3"), all.take(2).map { it.source.id })
        assertEquals(1, MatchView.count(all, MatchView.Filter.NOT_FOUND))
        assertEquals(1, MatchView.count(all, MatchView.Filter.TO_REVIEW))
        // Low confidence: the song to review, never an ISRC, exact or manual match.
        assertEquals(listOf("s3"), MatchView.select(all, MatchView.Filter.LOW).map { it.source.id })
        assertEquals(listOf("s2"), MatchView.select(all, MatchView.Filter.ALL, "sodium").map { it.source.id })
        // The target's name is searched too.
        assertEquals(listOf("s4"), MatchView.select(all, MatchView.Filter.ALL, "entirely").map { it.source.id })
    }

    @Test fun theSongsOfThePlaylistAreOnesOwnSyncAndUnsearchedOnesShow() {
        val extra = MatchView.rows(data(), job, names, members = listOf("s1", "s9", "s2"))
        assertEquals(setOf("s1", "s2", "s9", "s3", "s5"), extra.map { it.source.id }.toSet())
        assertEquals(MatchView.State.NOT_SEARCHED, extra.first { it.source.id == "s9" }.state)
        // Without the playlist: what is remembered between the two services.
        assertEquals(6, MatchView.rows(data(), job, names).size)
    }

    @Test fun aSongOfAnotherPairOfServicesIsNotShown() {
        val d = data().copy(matchCache = data().matchCache + (FileStore.cacheKey("msrc", "z", "mother") to "q"))
        assertTrue(MatchView.rows(d, job, names).none { it.source.id == "z" })
    }
}
