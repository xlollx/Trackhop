package com.xlollx.songport.flows

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith

/** A picture of each dialog of [DialogGallery], light, for a person to look at: "gallery-…". */
@RunWith(AndroidJUnit4::class)
class DialogGalleryPicturesTest : FlowTest() {
    @Test fun pictures() {
        val a = launch()
        val shown = mutableStateOf(0)
        // The colour picker upright ends the emulator itself (its software GPU), old look and new alike.
        val all = (DialogGallery.forms + DialogGallery.others).filter { it.first != "custom-colour" }
        a.runOnUiThread {
            a.setContent {
                AppTheme(ThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { androidx.compose.runtime.key(shown.value) { all[shown.value].second() } }
                }
            }
        }
        all.forEachIndexed { i, (name, _) ->
            instr.runOnMainSync { shown.value = i }
            compose.waitForIdle()
            Thread.sleep(700)
            compose.waitForIdle()
            snapshot("gallery-$name")
        }
    }
}
