package com.xlollx.songport.flows

import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** TRIAL, not to merge: the test that never ended twice (23/12), many times. */
@RunWith(Parameterized::class)
class HomeGestureAgainFlowTest(@Suppress("unused") private val n: Int) : StateKeptFlowTest() {
    @Test fun again() = theAiSetupStaysOpenAfterTheHomeGesture()

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun times() = (1..90).toList()
    }
}
