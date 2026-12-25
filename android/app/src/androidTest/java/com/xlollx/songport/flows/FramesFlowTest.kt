package com.xlollx.songport.flows

import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inspector.WindowInspector
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.junit.After
import org.junit.Before
import java.util.concurrent.CopyOnWriteArrayList

/** What a change of page looks like frame by frame, with the animations on, as on a phone: for the tests that a page is drawn once, as itself. */
abstract class FramesFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    private var scale = "0"

    @Before
    fun animationsOn() {
        scale = shell("settings get global animator_duration_scale").trim().ifEmpty { "1" }
        shell("settings put global animator_duration_scale 1")
    }

    @After
    fun animationsAsTheyWere() { shell("settings put global animator_duration_scale ${if (scale == "null") "1" else scale}") }

    private fun nodes(v: View, merged: Boolean, out: MutableList<SemanticsNode> = ArrayList()): List<SemanticsNode> {
        // Not what is kept ready out of sight: nobody sees it, and nothing reads it.
        if (v is RootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged).filter { n -> generateSequence(n) { it.parent }.none { it.config.getOrNull(SemanticsProperties.TestTag) == com.xlollx.songport.ui.NEW_SYNC_HIDDEN_TAG } }
        if (v is ViewGroup) for (i in 0 until v.childCount) nodes(v.getChildAt(i), merged, out)
        return out
    }

    protected fun tagged(tag: String): (SemanticsNode) -> Boolean = { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
    protected fun saying(text: String): (SemanticsNode) -> Boolean = { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }

    /** Taps, on the main thread, what answers to a tap and is [what], in the window on top first (a menu, a sheet). */
    protected fun tapOn(what: (SemanticsNode) -> Boolean): () -> Unit = {
        val n = WindowInspector.getGlobalWindowViews().reversed().firstNotNullOfOrNull { w -> nodes(w, merged = true).firstOrNull { what(it) && it.config.getOrNull(SemanticsActions.OnClick)?.action != null } }
            ?: throw AssertionError("nothing to tap; on screen: ${WindowInspector.getGlobalWindowViews().flatMap { nodes(it, false) }.mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }}")
        n.config[SemanticsActions.OnClick].action!!.invoke()
    }

    /** Back, pressed on the main thread. Asked for on the test's own, where the activity on screen is looked up. */
    protected val pressBack: () -> Unit get() { val a = main(); return { a.onBackPressedDispatcher.onBackPressed() } }

    /**
     * The second and a half after [act] (run on the main thread): [to], a piece only the page that comes has, and
     * [from], one only the page that goes has. What was on screen before does not count as made.
     */
    protected inner class Seen(val name: String, act: () -> Unit, to: (SemanticsNode) -> Boolean, from: (SemanticsNode) -> Boolean = { false }) {
        /** The pieces of the page that came. */
        val ids = LinkedHashSet<Int>()
        private val again = LinkedHashSet<Int>()
        /** How many of the page that comes were made, and the most there were in one frame. */
        val made get() = ids.size
        var most = 0
            private set
        /** Frames without it after it was there: it went away and came back. */
        var gone = 0
            private set
        /** The page that goes, made again while it goes. */
        val madeAgain get() = again.size
        /** Frames that had both, each as itself. */
        var both = 0
            private set
        var firstMs = -1L
            private set
        private val frames = CopyOnWriteArrayList<Long>()

        init {
            val a = main()
            val thread = HandlerThread("frames").also { it.start() }
            val listener = Window.OnFrameMetricsAvailableListener { _, m, _ -> frames += m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000 }
            var done = false
            var failed: Throwable? = null
            instr.runOnMainSync {
                a.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                val root = a.window.decorView
                val start = nodes(root, false)
                val had = start.filter(to).map { it.id }.toSet()
                val hadFrom = start.filter(from).map { it.id }.toSet()
                val t0 = System.nanoTime()
                val main = Handler(android.os.Looper.getMainLooper())
                fun look() {
                    val all = nodes(root, false)
                    val here = all.filter(to).map { it.id }.filter { it !in had }
                    val leaving = all.filter(from).map { it.id }
                    ids += here
                    again += leaving.filter { it !in hadFrom }
                    most = maxOf(most, here.size)
                    if (here.isNotEmpty() && leaving.isNotEmpty()) both++
                    if (here.isNotEmpty() && firstMs < 0) firstMs = (System.nanoTime() - t0) / 1_000_000
                    if (here.isEmpty() && firstMs >= 0) gone++
                }
                val each = object : Choreographer.FrameCallback {
                    override fun doFrame(now: Long) {
                        // Once this frame is drawn, before anything else runs: a slow frame can be the only one that has both pages.
                        main.postAtFrontOfQueue { look() }
                        if (System.nanoTime() - t0 < 1_500_000_000L) Choreographer.getInstance().postFrameCallback(this) else done = true
                    }
                }
                try { act(); Choreographer.getInstance().postFrameCallback(each) } catch (e: Throwable) { failed = e }
            }
            failed?.let { throw AssertionError(name, it) }
            waitFor("the second after: $name") { done }
            instr.runOnMainSync { a.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
            log("frames| $name | made $made | at once $most | the old one again $madeAgain | both $both frames | on screen after $firstMs ms | frames of 30 ms and more: ${frames.filter { it >= 30 }}")
        }

        /** What is wrong with it; null when it was made once, shown once, and the page that goes stayed itself. */
        val wrong: String? get() = listOfNotNull(
            "it never came".takeIf { made == 0 }, "made $made times".takeIf { made > 1 }, "$most of it at once".takeIf { most > 1 },
            "gone and back".takeIf { gone > 0 }, "the page that goes was made again".takeIf { madeAgain > 0 },
        ).takeIf { it.isNotEmpty() }?.joinToString(prefix = "$name: ")
    }
}
