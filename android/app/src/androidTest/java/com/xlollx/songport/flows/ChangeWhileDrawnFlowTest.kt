package com.xlollx.songport.flows

import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What another thread has read, told to the page while the page is being drawn, is shown. In the app it is told on the
 * main thread, after the drawing; under the Compose rule's own dispatcher it was told on that other thread, in the middle,
 * and now and then never shown: tests of files, of "Which service?" and of syncs failed by chance (see [FlowTest]'s rule).
 */
@RunWith(AndroidJUnit4::class)
open class ChangeWhileDrawnFlowTest : FlowTest() {
    @Test fun ofAWordAlreadyOnThePage() = told(early = true)
    @Test fun ofAWordThatComesWithThisDrawing() = told(early = false)

    private fun told(early: Boolean) {
        val drawing = CountDownLatch(1)
        val told = CountDownLatch(1)
        val a = launch()
        a.runOnUiThread {
            a.setContent {
                var word by remember { mutableStateOf("before") }
                var again by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { again = true }
                LaunchedEffect(Unit) {
                    withContext(Dispatchers.IO) { drawing.await() }
                    word = "after"
                    withContext(Dispatchers.IO) { Thread.sleep(200); told.countDown() }
                }
                // The second drawing lasts until the word was told, or a second where that waits for the drawing to end.
                if (again) { drawing.countDown(); told.await(1, TimeUnit.SECONDS) }
                if (early || again) Text(word)
            }
        }
        waitText("after")
    }
}

/** The same drawn as in the app. */
@RunWith(AndroidJUnit4::class)
class ChangeWhileDrawnAsInTheAppFlowTest : ChangeWhileDrawnFlowTest() {
    override val drawnAsInTheApp = true
}
