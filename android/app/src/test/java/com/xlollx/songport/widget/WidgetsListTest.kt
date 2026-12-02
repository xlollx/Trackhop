package com.xlollx.songport.widget

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/** The widgets list the multi syncs too: a user with only multi syncs no longer sees "No syncs yet". */
class WidgetsListTest {
    private val hub = PlaylistRef(SharedProvider.ID, "local", "g")
    private val src = SyncJob("src", "Rap · Spotify", hub, PlaylistRef("spotify", "p", "Rap"), linkedJobId = "src-up")
    private val up = SyncJob("src-up", "Rap · Spotify ↔", PlaylistRef("spotify", "p", "Rap"), hub, linkedJobId = "src", twin = true)
    private val tidal = SyncJob("td", "Rap · TIDAL", hub, PlaylistRef("tidal", "t", "Rap"))
    private val deezer = SyncJob("dz", "Rap · Deezer", hub, PlaylistRef("deezer", "d", "Rap"))
    private val group = SharedGroup("local", "Rap", "k", "k", "", transport = Invite.LOCAL, jobId = "src", twinId = "src-up")

    @Test fun onlyMultiSyncsGiveOneRowEachNotAnEmptyList() {
        val d = StoreData(jobs = listOf(src, up, tidal, deezer), groups = listOf(group))
        assertEquals(listOf("src"), Widgets.listed(d).map { it.id })
    }

    @Test fun classicAndMultiSyncsAreListedTogetherInOrder() {
        val classic = SyncJob("a", "A", PlaylistRef("spotify", "x", "A"), PlaylistRef("deezer", "y", "A"))
        val d = StoreData(jobs = listOf(classic, src, up, tidal, deezer), groups = listOf(group))
        assertEquals(listOf("a", "src"), Widgets.listed(d).map { it.id })
        assertEquals(listOf("a"), Widgets.listed(StoreData(jobs = listOf(classic))).map { it.id })
    }

    @Test fun groupProgressCountsTheServiceRunningAsNotYetDone() {
        assertEquals(null, Widgets.groupPercent(0, 6))
        assertEquals(null, Widgets.groupPercent(1, 0))
        assertEquals(0, Widgets.groupPercent(1, 6))
        assertEquals(33, Widgets.groupPercent(3, 6))
        assertEquals(83, Widgets.groupPercent(6, 6))
    }

    @Test fun shortWidgetsDropTheirSecondLine() {
        assertEquals(true, Widgets.compact(60f))
        assertEquals(true, Widgets.compact(109f))
        assertEquals(false, Widgets.compact(110f))
    }
}
