package com.xlollx.songport.flows

import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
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
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class SwitchMeasure : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")
    private val label get() = InstrumentationRegistry.getArguments().getString("label", "?")

    private fun find(v: View, tag: String): (() -> Boolean)? {
        if (v is RootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
            ?.config?.getOrNull(SemanticsActions.OnClick)?.action?.let { return it }
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), tag)?.let { return it }
        return null
    }

    private fun tap(tag: String, round: Int, trace: String? = null) {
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
            val click = find(a.window.decorView, tag) ?: throw AssertionError(tag)
            if (trace != null) Debug.startMethodTracingSampling(trace, 32 * 1024 * 1024, 300)
            t0 = System.nanoTime()
            click()
            act = System.nanoTime() - t0
        }
        Thread.sleep(1_500)
        if (trace != null) Debug.stopMethodTracing()
        instr.runOnMainSync { a.window.removeOnFrameMetricsAvailableListener(listener) }
        thread.quitSafely()
        val near = frames.filter { it[0] - t0 in -20_000_000L..500_000_000L }
        fun ms(n: Long) = "%.1f".format(java.util.Locale.ROOT, n / 1e6)
        log("measure| $label | $round | $tag | tap ${ms(act)} | frames ${near.size} | over 8.3: ${near.count { it[1] > 8_300_000 }} | over 16.6: ${near.count { it[1] > 16_600_000 }} | longest ${ms(near.maxOfOrNull { it[1] } ?: 0)} | sum ${ms(near.sumOf { it[1] })} | each (main: compose/layout/draw, total) " +
            near.filter { it[1] > 4_000_000 }.joinToString { "${ms(it[1])}: ${ms(it[2])}/${ms(it[3])}/${ms(it[4])}, ${ms(it[5])}" })
    }

    @Test
    fun measure() {
        val jobs = List(40) { SyncJob("j$it", "Sync $it", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "d$it", "List $it"), lastReportId = "r$it") }
        val reports = List(300) { SyncReport(id = "r$it", jobId = "j${it % 40}", jobName = "Sync ${it % 40}", startedEpoch = 1_800_000_000_000L + it, durationMs = 1000, sourceCount = 10, targetCount = 10, added = 1) }
        instr.runOnMainSync { store.update { it.copy(jobs = jobs, reports = reports) }; store.flush() }
        shell("settings put global animator_duration_scale 1")
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.new_sync))
        click(s(R.string.new_sync_classic))
        waitText(s(R.string.editor_title_new))
        Thread.sleep(4_000)
        val traced = InstrumentationRegistry.getArguments().getString("traced") == "yes"
        repeat(4) { n ->
            tap("editor-multi", n * 2, if (traced && n == 0) java.io.File(app.getExternalFilesDir(null), "$label.trace").path else null)
            Thread.sleep(800)
            tap("editor-classic", n * 2 + 1)
            Thread.sleep(800)
        }
        if (traced) shell("cp ${java.io.File(app.getExternalFilesDir(null), "$label.trace").path} /sdcard/$label.trace")
    }
}
