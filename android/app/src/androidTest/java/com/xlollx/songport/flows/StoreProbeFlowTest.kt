package com.xlollx.songport.flows

import android.util.Log
import androidx.compose.ui.test.hasTestTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.ui.NWAY_EXACT_OK_TAG
import com.xlollx.songport.ui.groupMoreTag
import com.xlollx.songport.ui.nwayModeTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SCRATCH, never merged. GroupPageFlowTest once waited 15 s for "exact copy · To confirm" on the multi sync's page.
 * Who misses the change, the store or the screen? The same step many times, each counted apart.
 */
abstract class StoreProbe : FlowTest() {
    private fun say(s: String) = Log.e("UiFlowStoreProbe", "${if (drawnAsInTheApp) "drawn as in the app" else "drawn the rule's way"}: $s")

    private lateinit var g: SharedGroup
    private fun side() = Nway.members(app.env, g).first { it.playlist.provider == "deezer" }
    private fun waits() = side().down.unconfirmedExact
    private fun mark(on: Boolean) { val id = side().down.id; app.env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == id) it.copy(unconfirmedExact = on) else it }) } }
    private fun shows(text: String, ms: Long = 2_000) = runCatching { compose.waitUntil(ms) { exists(text) } }.isSuccess
    /** Anything else that changes in the store. */
    private fun other() = app.env.store.updateSettings { it.copy(appOpens = it.appOpens + 1) }

    private val yes get() = s(R.string.nway_way_exact) + " · " + s(R.string.nway_to_confirm)
    private val no get() = s(R.string.nway_way_exact) + " · " + s(R.string.last_run_never)
    private val keep get() = s(R.string.nway_way_keep) + " · " + s(R.string.last_run_never)

    private fun open() {
        g = Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
            PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix"); click("Trip mix"); waitText(s(R.string.nway_delete))
    }

    private fun flips(n: Int, main: Boolean) {
        open()
        runBlocking { NwayEdit.change(app.env, g) { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.EXACT, asked = true) }) } }
        if (!shows(no)) { other(); waitText(no) }
        var lost = 0; var missed = 0; var caught = 0
        for (i in 1..n) {
            val on = i % 2 == 1
            if (main) instr.runOnMainSync { mark(on) } else mark(on)
            val want = if (on) yes else no
            val drawn = shows(want)
            val held = waits() == on
            if (!held) lost++
            if (!drawn) {
                missed++
                other()
                val then = shows(want)
                if (then) caught++
                say("flip $i to $on not drawn in 2 s; the store holds it: $held; drawn after the next change: $then")
            }
        }
        say("RESULT flips on ${if (main) "the main thread" else "the test's thread"}: $n; lost by the store $lost; missed by the page $missed, $caught of them drawn after the next change")
        assertEquals("lost by the store", 0, lost)
    }

    @Test fun flipsOnTheTestsThread() = flips(400, main = false)

    @Test fun flipsOnTheMainThread() = flips(400, main = true)

    /** The very step that failed: the page's own yes, saved on a worker's thread, and at once a change of the test's. */
    @Test
    fun theYesThenAChangeAtOnce() {
        open()
        var lost = 0; var missedOwn = 0; var missed = 0; val n = 30
        fun ask() { tap(compose.onNode(hasTestTag(groupMoreTag("deezer"))), "Deezer's menu"); waitText(s(R.string.nway_question)) }
        for (i in 1..n) {
            ask()
            tap(compose.onNode(hasTestTag(nwayModeTag(NwayEdit.Mode.EXACT))), "exact copy")
            waitText(s(R.string.nway_warn_removes))
            tap(compose.onNode(hasTestTag(NWAY_EXACT_OK_TAG)), "yes")
            waitFor("exact in the store") { side().let { !it.main && !it.keepMine } }
            // Every other time without waiting for the page, so that the change falls on the save itself.
            if (i % 2 == 0 && !shows(no)) { missedOwn++; say("round $i: the page's own change not drawn in 2 s; the store holds it: ${!side().keepMine}") }
            mark(true)
            // Would anything put an old copy of the sync back?
            val end = System.currentTimeMillis() + 500
            var back = false
            while (System.currentTimeMillis() < end && !back) { back = !waits(); Thread.sleep(2) }
            if (back) { lost++; say("round $i: LOST by the store") }
            if (!shows(yes)) { missed++; say("round $i: the change not drawn in 2 s; the store holds it: ${waits()}"); other(); say("round $i: drawn after the next change: ${shows(yes)}") }
            ask()
            tap(compose.onNode(hasTestTag(nwayModeTag(NwayEdit.Mode.KEEP))), "keeps your additions")
            waitFor("keep in the store") { side().keepMine }
            if (!shows(keep)) { missedOwn++; say("round $i: back to keep not drawn in 2 s; the store holds it: ${side().keepMine}"); other(); waitText(keep) }
        }
        say("RESULT the yes, then a change at once: $n; lost by the store $lost; the page's own change missed $missedOwn of ${n + n / 2}; the test's change missed $missed")
        assertEquals("lost by the store", 0, lost)
    }
}

@RunWith(AndroidJUnit4::class)
class StoreProbeRuleFlowTest : StoreProbe()

@RunWith(AndroidJUnit4::class)
class StoreProbeAppFlowTest : StoreProbe() {
    override val drawnAsInTheApp = true
}
