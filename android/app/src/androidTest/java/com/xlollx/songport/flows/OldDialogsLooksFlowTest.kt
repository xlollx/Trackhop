package com.xlollx.songport.flows

import android.app.UiAutomation
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.BeatSaberProvider
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.ConnectDialog
import com.xlollx.songport.ui.RadioAddDialog
import com.xlollx.songport.ui.ThemeMode
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The notice before connecting a service and "Add a radio", for a person to look at: light and dark, in
 * Italian, with the largest text on a 360 dp phone, on its side and in a wide window. Snapshots "old-dialogs-…"; what they must do is AppSheetsFlowTest's.
 */
@RunWith(AndroidJUnit4::class)
class OldDialogsLooksFlowTest : FlowTest() {
    @After fun phoneBack() { shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0") }

    /** The two screens, one after the other, on the app's own activity (the test APK has none of its own). */
    private fun shots(look: String, mode: ThemeMode, on: MainActivity = launch()) {
        val screens = listOf<Pair<String, @Composable () -> Unit>>(
            "connect" to { ConnectDialog(BeatSaberProvider(), onDismiss = {}, onContinue = {}) },
            "radio" to { RadioAddDialog(onDismiss = {}) { _, _, _ -> } },
        )
        for ((name, screen) in screens) {
            on.runOnUiThread { on.setContent { AppTheme(mode) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { screen() } } } }
            waitText(if (name == "radio") s(R.string.radio_add_title) else s(R.string.connect_title, "Beat Saber"))
            Thread.sleep(600)
            snapshot("old-dialogs-$look-$name")
        }
    }

    private fun phone360() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
    }

    @Test fun light() = shots("light", ThemeMode.LIGHT)
    @Test fun dark() = shots("dark", ThemeMode.DARK)
    @Test fun italian() { setLocale("it"); shots("italian", ThemeMode.LIGHT) }

    @Test fun largeText() {
        phone360()
        shell("settings put system font_scale 2.0")
        shots("large", ThemeMode.LIGHT)
    }

    @Test fun onItsSide() {
        val a = launch()
        rotate(UiAutomation.ROTATION_FREEZE_90)
        shots("side", ThemeMode.DARK, a)
    }

    @Test fun wideWindow() {
        shell("wm size 1600x2560")
        shell("wm density 320")
        val a = launch()
        rotate(UiAutomation.ROTATION_FREEZE_90)
        shots("wide", ThemeMode.LIGHT, a)
    }
}
