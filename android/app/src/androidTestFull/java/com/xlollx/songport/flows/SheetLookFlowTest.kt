package com.xlollx.songport.flows

import android.app.AlertDialog
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.ytmbridge.R
import com.xlollx.songport.ytmbridge.SheetLook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The web sign-ins' own notice, which Android draws, in the sheets' look: both buttons whole, side by side or one over the other. */
@RunWith(AndroidJUnit4::class)
class SheetLookFlowTest : FlowTest() {
    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun notice(name: String) {
        val a = launch()
        var d: AlertDialog? = null
        instr.runOnMainSync {
            d = SheetLook.show(
                AlertDialog.Builder(a).setTitle(R.string.bridge_disclaimer_title).setMessage(R.string.bridge_disclaimer_body).setCancelable(false)
                    .setPositiveButton(R.string.bridge_disclaimer_accept, null).setNegativeButton(android.R.string.cancel, null),
            )
        }
        Thread.sleep(1_000)
        snapshot("sheet-look-$name")
        val shown = listOf(AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE).map { which ->
            val b = d!!.getButton(which)
            val r = Rect()
            assertTrue("${b.text} is on the screen", b.getGlobalVisibleRect(r))
            assertEquals("${b.text} is whole", b.height, r.height())
            assertTrue("${b.text} is tall enough", b.height >= 48 * a.resources.displayMetrics.density - 1)
            assertTrue("the words of ${b.text} are whole", b.layout.height <= b.height && (0 until b.layout.lineCount).all { b.layout.getEllipsisCount(it) == 0 })
            b.width
        }
        assertEquals("as wide as each other", shown[0], shown[1])
        instr.runOnMainSync { d!!.dismiss() }
    }

    @Test fun light() = notice("light")
    @Test fun dark() { store.updateSettings { it.copy(themeMode = "DARK") }; notice("dark") }
    @Test fun withTheLargestText() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}"); shell("settings put system font_scale 2.0")
        notice("large")
    }
}
