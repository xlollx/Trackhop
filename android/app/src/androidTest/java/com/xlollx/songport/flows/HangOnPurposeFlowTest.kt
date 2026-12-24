package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/** TRIAL, not to merge: hangs made on purpose, for the watch. */
@RunWith(AndroidJUnit4::class)
class HangOnPurposeFlowTest : FlowTest() {
    private val how = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("how")

    @Test fun aGoes() { launch() }

    @Test fun bHangs() {
        launch()
        when (how) {
            "main" -> { val held = Any(); kotlin.concurrent.thread(name = "holder") { synchronized(held) { Thread.sleep(Long.MAX_VALUE) } }; Thread.sleep(500); instr.runOnMainSync { synchronized(held) { log("never") } } }
            "shell" -> shell("sleep 100000")
            else -> repeat(100) { Thread.sleep(1_000); compose.waitForIdle() }
        }
    }

    @Test fun cGoes() { launch() }
}
