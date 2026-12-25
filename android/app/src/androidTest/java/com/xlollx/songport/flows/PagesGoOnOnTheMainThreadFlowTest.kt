package com.xlollx.songport.flows

import android.os.Looper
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
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * A page that had something read on another thread goes on on the main one, in the tests as in the app. The Compose rule
 * by itself goes on on that other thread: "File exported" was then told and never drawn 7 times of 2,659, none of 3,001
 * told on the main thread, and tests failed by chance (see the rule in [FlowTest]).
 */
@RunWith(AndroidJUnit4::class)
open class PagesGoOnOnTheMainThreadFlowTest : FlowTest() {
    @Test fun afterWhatAnotherThreadRead() {
        val wentOn = Collections.synchronizedList(ArrayList<String>())
        val a = launch()
        a.runOnUiThread {
            a.setContent {
                var word by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    repeat(20) {
                        withContext(Dispatchers.IO) { Thread.sleep(5) }
                        if (Looper.myLooper() != Looper.getMainLooper()) wentOn += Thread.currentThread().name
                    }
                    word = "all read"
                }
                Text(word)
            }
        }
        waitText("all read")
        assertEquals("went on on other threads", emptyList<String>(), wentOn.toList())
    }
}

/** The same drawn as in the app. */
@RunWith(AndroidJUnit4::class)
class PagesGoOnOnTheMainThreadAsInTheAppFlowTest : PagesGoOnOnTheMainThreadFlowTest() {
    override val drawnAsInTheApp = true
}
