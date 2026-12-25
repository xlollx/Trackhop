package com.xlollx.songport.flows

import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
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
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.ui.EDITOR_MULTI_TAG
import com.xlollx.songport.ui.NWAY_START_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Classic sync | Multi sync" of a new sync, looked at frame by frame with the animations on, as on a phone:
 * the page that appears is made and shown once. In 2.4.6 it was there twice for the time of a fade, the copy
 * going away and the copy coming in, and making both was the wait after the tap.
 */
@RunWith(AndroidJUnit4::class)
class NewSyncOnceFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")

    private var scale = "0"

    @Before
    fun animationsOn() {
        scale = shell("settings get global animator_duration_scale").trim().ifEmpty { "1" }
        shell("settings put global animator_duration_scale 1")
    }

    @After
    fun animationsAsTheyWere() { shell("settings put global animator_duration_scale ${if (scale == "null") "1" else scale}") }

    private fun nodes(v: View, out: MutableList<SemanticsNode> = ArrayList()): List<SemanticsNode> {
        if (v is RootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
        if (v is ViewGroup) for (i in 0 until v.childCount) nodes(v.getChildAt(i), out)
        return out
    }
    private fun List<SemanticsNode>.tagged(tag: String) = filter { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

    /** What was on screen at each frame after a tap on [from], for a second: the ids of the pieces with [to]'s tag, and how long the frames took. */
    private inner class Seen(from: String, private val to: String, trace: String? = null) {
        val ids = LinkedHashSet<Int>()
        var most = 0
        var none = 0
        val frames = CopyOnWriteArrayList<LongArray>()
        var firstMs = -1L

        init {
            val a = main()
            val thread = HandlerThread("frames").also { it.start() }
            val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
                frames += longArrayOf(m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000, m.getMetric(FrameMetrics.ANIMATION_DURATION) / 1_000_000,
                    m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) / 1_000_000, m.getMetric(FrameMetrics.DRAW_DURATION) / 1_000_000)
            }
            var done = false
            instr.runOnMainSync {
                a.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                val root = a.window.decorView
                val tap = nodes(root).tagged(from).single()
                if (trace != null) Debug.startMethodTracingSampling(trace, 32 * 1024 * 1024, 500)
                val t0 = System.nanoTime()
                val each = object : Choreographer.FrameCallback {
                    override fun doFrame(now: Long) {
                        val here = nodes(root).tagged(to)
                        ids += here.map { it.id }
                        most = maxOf(most, here.size)
                        if (here.isNotEmpty() && firstMs < 0) firstMs = (System.nanoTime() - t0) / 1_000_000
                        if (here.isEmpty() && firstMs >= 0) none++
                        if (System.nanoTime() - t0 < 1_500_000_000L) Choreographer.getInstance().postFrameCallback(this) else done = true
                    }
                }
                tap.config[SemanticsActions.OnClick].action!!.invoke()
                Choreographer.getInstance().postFrameCallback(each)
            }
            waitFor("the second after the tap") { done }
            if (trace != null) Debug.stopMethodTracing()
            instr.runOnMainSync { a.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
            log("switch $from -> $to: on screen after $firstMs ms, at most $most at once, ${ids.size} made; frames of 30 ms and more (total/compose/layout/draw): " +
                frames.filter { it[0] >= 30 }.joinToString { it.joinToString("/") })
        }
    }

    @Test
    fun thePageOfTheOtherKindIsMadeAndShownOnce() {
        // A phone in use: forty syncs with their runs.
        val jobs = List(40) { SyncJob("j$it", "Sync $it", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "d$it", "List $it"), lastReportId = "r$it") }
        val reports = List(300) { SyncReport(id = "r$it", jobId = "j${it % 40}", jobName = "Sync ${it % 40}", startedEpoch = 1_800_000_000_000L + it, durationMs = 1000, sourceCount = 10, targetCount = 10, added = 1) }
        instr.runOnMainSync { store.update { it.copy(jobs = jobs, reports = reports) }; store.flush() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.new_sync))
        click(s(R.string.new_sync_classic))
        waitText(s(R.string.editor_title_new))
        val out = ArrayList<Seen>()
        repeat(4) { n ->
            waitFor("the classic page") { runCatching { compose.onNode(androidx.compose.ui.test.hasTestTag(EDITOR_MULTI_TAG)).fetchSemanticsNode() }.isSuccess }
            Thread.sleep(1_000)
            if (n == 3) shell("mkdir -p /sdcard/ui-test-failures")
            val trace = if (n == 3) java.io.File(app.getExternalFilesDir(null), "switch.trace").path else null
            out += Seen(EDITOR_MULTI_TAG, NWAY_START_TAG, trace)
            if (trace != null) shell("cp $trace /sdcard/ui-test-failures/switch.trace")
            Thread.sleep(500)
            out += Seen(BACK, EDITOR_MULTI_TAG)
        }
        for (s in out) {
            assertEquals("never two pages at once", 1, s.most)
            assertEquals("made once", 1, s.ids.size)
            assertEquals("it does not go away and come back", 0, s.none)
        }
        assertTrue(out.isNotEmpty())
    }

    private companion object { const val BACK = "nway-to-classic" }
}
