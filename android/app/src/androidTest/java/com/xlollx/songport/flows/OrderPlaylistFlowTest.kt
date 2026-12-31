package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.PlaylistOrder
import com.xlollx.songport.sync.RunCopies
import com.xlollx.songport.ui.ORDER_BY_TAG
import com.xlollx.songport.ui.ORDER_GO_TAG
import com.xlollx.songport.ui.ORDER_OPEN_TAG
import com.xlollx.songport.ui.ORDER_PAUSE_TAG
import com.xlollx.songport.ui.ORDER_UNDO_TAG
import com.xlollx.songport.ui.ORDER_YES_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** "Put in order" on a playlist's page: the first songs before, the question, the outcome and the way back. Pictures light, dark and at twice the text. */
@RunWith(AndroidJUnit4::class)
class OrderPlaylistFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val road get() = FakeWorld.playlist("spotify", "Road Trip")!!
    private var before = emptyList<String>()

    @After fun clean() {
        shell("settings put system font_scale 1.0"); shell("wm density reset")
        PlaylistHistory.clear(env); RunCopies.clear(env)
    }

    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun press(tag: String) {
        waitFor(tag, 30_000) { shown(tag) }
        val n = compose.onAllNodes(hasTestTag(tag)).onFirst()
        runCatching { n.performScrollTo() }
        tap(n, tag)
    }

    /** Road Trip with years and dates, and a sync that keeps another order there. */
    private fun open() {
        val day = 24 * 60 * 60_000L
        val t = road.tracks.mapIndexed { i, t -> t.copy(year = if (i == 3) 0 else 1975 + (i * 7) % 40, addedAt = 1_760_000_000_000L + ((i * 5) % 8) * day) }
        road.tracks.clear(); road.tracks += t
        before = t.map { it.id }
        store.upsertJob(SyncJob(
            id = "morning", name = "Morning mix", source = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), target = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"),
            keepOrder = true, everyMinutes = 1440, unconfirmedExact = false, lastRunEpoch = System.currentTimeMillis(),
        ))
        FakeWorld.connected.clear(); FakeWorld.connected += "spotify"
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title)); click(s(R.string.tools_manage_title))
        waitText("Road Trip"); click("Road Trip")
        press(ORDER_OPEN_TAG)
        waitFor("the orders", 30_000) { shown(ORDER_BY_TAG + PlaylistOrder.By.TITLE.name) }
    }

    private fun page(name: String) {
        open()
        compose.waitForIdle(); snapshot("order-1-open-$name")
        press(ORDER_BY_TAG + PlaylistOrder.By.YEAR.name)
        waitFor("the first songs") { shown(ORDER_GO_TAG) }
        compose.waitForIdle(); snapshot("order-2-year-$name")
        press(ORDER_BY_TAG + PlaylistOrder.By.TITLE.name)
        compose.waitForIdle(); snapshot("order-3-title-$name")
        press(ORDER_GO_TAG)
        waitFor("the question") { shown(ORDER_PAUSE_TAG) }
        compose.waitForIdle(); snapshot("order-4-question-$name")
        assertEquals("nothing moves before the yes", before, road.tracks.map { it.id })
    }

    @Test fun aPlaylistGoesInOrderAndBack() {
        page("light")
        // Made anew by Android, what was chosen and the question are still there.
        remade()
        waitFor("the question after the activity is made anew", 30_000) { shown(ORDER_PAUSE_TAG) }
        press(ORDER_YES_TAG)
        waitFor("in order", 30_000) { road.tracks.map { it.id } != before }
        assertEquals(before.toSet(), road.tracks.map { it.id }.toSet())
        assertEquals(road.tracks.map { it.title.lowercase() }.sorted(), road.tracks.map { it.title.lowercase() })
        waitText(s(R.string.order_done, "Road Trip"), ms = 30_000)
        assertFalse("its sync is paused", store.job("morning")!!.enabled)
        waitFor("the way back", 30_000) { shown(ORDER_UNDO_TAG) }
        snapshot("order-5-done-light")
        press(ORDER_UNDO_TAG)
        waitText(s(R.string.order_undo_desc))
        press(ORDER_YES_TAG)
        waitFor("the order of before", 30_000) { road.tracks.map { it.id } == before }
        waitText(s(R.string.order_undone, "Road Trip"), ms = 30_000)
        waitFor("the playlist read again", 30_000) { shown(ORDER_GO_TAG) }
        assertFalse("used up", shown(ORDER_UNDO_TAG))
    }

    @Test fun leftOnTheSyncStaysOn() {
        store.update { it.copy(settings = it.settings.copy(themeMode = "DARK")) }
        page("dark")
        press(ORDER_PAUSE_TAG)
        press(ORDER_YES_TAG)
        waitFor("in order", 30_000) { road.tracks.map { it.id } != before }
        assertTrue(store.job("morning")!!.enabled)
    }

    /** A 360 dp phone with twice the text, in the language with the longest words. */
    @Test fun atTwiceTheText() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}"); shell("settings put system font_scale 2.0")
        Thread.sleep(1500)
        setLocale("de")
        page("de-200")
    }
}
