package com.xlollx.songport.flows

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class SwitchMeasure : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")
    private val label get() = InstrumentationRegistry.getArguments().getString("label", "?")

    private fun find(v: View, what: (SemanticsNode) -> Boolean): (() -> Boolean)? {
        if (v is RootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { what(it) && it.config.getOrNull(SemanticsActions.OnClick) != null }
            ?.config?.getOrNull(SemanticsActions.OnClick)?.action?.let { return it }
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), what)?.let { return it }
        return null
    }
    private fun tagged(tag: String): (SemanticsNode) -> Boolean = { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
    private fun saying(text: String): (SemanticsNode) -> Boolean = { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }

    /** [what] null: Back. */
    private fun move(name: String, round: Int, what: ((SemanticsNode) -> Boolean)?) {
        val a = main()
        val thread = HandlerThread("frames").also { it.start() }
        val frames = CopyOnWriteArrayList<LongArray>()
        val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            frames += longArrayOf(
                m.getMetric(FrameMetrics.VSYNC_TIMESTAMP),
                m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + m.getMetric(FrameMetrics.ANIMATION_DURATION) + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + m.getMetric(FrameMetrics.DRAW_DURATION),
                m.getMetric(FrameMetrics.ANIMATION_DURATION), m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION), m.getMetric(FrameMetrics.DRAW_DURATION), m.getMetric(FrameMetrics.TOTAL_DURATION),
            )
        }
        var t0 = 0L
        var act = 0L
        instr.runOnMainSync {
            a.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
            val click: () -> Unit = if (what == null) ({ a.onBackPressedDispatcher.onBackPressed() }) else (find(a.window.decorView, what) ?: throw AssertionError(name)).let { f -> { f() } }
            t0 = System.nanoTime()
            click()
            act = System.nanoTime() - t0
        }
        Thread.sleep(1_500)
        instr.runOnMainSync { a.window.removeOnFrameMetricsAvailableListener(listener) }
        thread.quitSafely()
        val near = frames.filter { it[0] - t0 in -20_000_000L..500_000_000L }
        fun ms(n: Long) = "%.1f".format(java.util.Locale.ROOT, n / 1e6)
        log("measure| $label | $round | $name | tap ${ms(act)} | frames ${near.size} | over 8.3: ${near.count { it[1] > 8_300_000 }} | over 16.6: ${near.count { it[1] > 16_600_000 }} | longest ${ms(near.maxOfOrNull { it[1] } ?: 0)} | sum ${ms(near.sumOf { it[1] })} | each (main: compose/layout/draw, total) " +
            near.filter { it[1] > 4_000_000 }.joinToString { "${ms(it[1])}: ${ms(it[2])}/${ms(it[3])}/${ms(it[4])}, ${ms(it[5])}" })
    }

    @Test
    fun measure() {
        com.xlollx.songport.shared.Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true, PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        val lost = FakeWorld.songs("spotify", 2 until 7)
        val down = com.xlollx.songport.shared.Nway.members(app.env, com.xlollx.songport.shared.Nway.groups(app.env).single()).first { it.playlist.provider == "deezer" }.down
        val more = List(40) { SyncJob("j$it", "Sync $it", PlaylistRef("spotify", "s$it", "List $it"), PlaylistRef("deezer", "d$it", "List $it"), lastReportId = "r$it") }
        val reports = List(300) { SyncReport(id = "r$it", jobId = "j${it % 40}", jobName = "Sync ${it % 40}", startedEpoch = 1_800_000_000_000L + it, durationMs = 1000, sourceCount = 10, targetCount = 10, added = 1) }
        val r = SyncReport("r-down", down.id, down.name, System.currentTimeMillis() - 60_000, 900, sourceCount = 8, targetCount = 3, unmatched = lost.map { "$it" }, unmatchedTracks = lost)
        instr.runOnMainSync { store.update { d -> d.copy(jobs = d.jobs.map { com.xlollx.songport.sync.Timing.apply(it, 60, "09:00", emptyList()) }.map { if (it.id == down.id) it.copy(lastReportId = "r-down") else it } + more, reports = listOf(r) + reports) } ; store.flush() }
        shell("settings put global animator_duration_scale 1")
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Trip mix")
        tap(compose.onAllNodes(androidx.compose.ui.test.hasText("Trip mix"), useUnmergedTree = true)[0], "Trip mix")
        waitText(s(R.string.nway_delete))
        Thread.sleep(3_000)
        val edit = saying(s(R.string.edit))
        repeat(4) { n ->
            move("page > Review", n, tagged(com.xlollx.songport.ui.groupNeedTag("review", "deezer"))); Thread.sleep(700)
            move("Review > page", n, null); Thread.sleep(700)
            move("page > Edit", n, edit); Thread.sleep(700)
            // Its arrow with nothing changed; the version before asks here, so it is left by its own Cancel.
            move("Edit > page", n, saying(s(R.string.cancel))); if (exists(s(R.string.discard_changes_discard))) clickInDialog(s(R.string.discard_changes_discard)); Thread.sleep(700)
        }
    }
}
