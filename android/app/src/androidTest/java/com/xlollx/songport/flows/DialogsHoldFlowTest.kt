package com.xlollx.songport.flows

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.ui.ACTION_BUTTONS_TAG
import com.xlollx.songport.ui.AppTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every dialog of [DialogGallery] (2.6.0's sheets and small dialogs) with the largest text on a 360 dp phone, on its side and in a
 * wide window: its buttons are there from the start, whole, with whole words; and the keyboard covers no field being typed in.
 * What is wrong is gathered and said at the end, all of it.
 */
@RunWith(AndroidJUnit4::class)
class DialogsHoldFlowTest : FlowTest() {
    private fun phone() = app.resources.configuration.let { listOf(minOf(it.screenWidthDp, it.screenHeightDp), it.densityDpi, (it.fontScale * 100).toInt()) }
    private lateinit var asItWas: List<Int>
    @Before fun phoneNow() { asItWas = phone() }

    /** The phone as it was, and the app told of it: the next test starts on it. */
    @After fun phoneBack() {
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        val end = System.currentTimeMillis() + 10_000
        while (phone() != asItWas && System.currentTimeMillis() < end) Thread.sleep(100)
    }

    private val shown = mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)
    private val wrong = mutableListOf<String>()
    private val all get() = DialogGallery.forms + DialogGallery.others

    private fun largeText() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
        shell("settings put system font_scale 2.0")
    }

    private fun whole(n: SemanticsNode) = n.size.height > 0 && n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1

    /** No word of [n] is cut or left out. */
    private fun wordsFit(n: SemanticsNode): Boolean {
        val laid = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
        // Not hasVisualOverflow: words that take less than the room they had count as overflowing it.
        return laid.none { r ->
            r.multiParagraph.didExceedMaxLines || (0 until r.lineCount).any { r.isLineEllipsized(it) } || r.lineCount > 0 && r.getLineBottom(r.lineCount - 1) > r.size.height + 1
        }
    }

    private fun words(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun buttons(name: String) {
        Thread.sleep(700)
        val mine = hasClickAction() and hasAnyAncestor(hasTestTag(ACTION_BUTTONS_TAG))
        waitNode("$name's buttons", mine)
        for (b in compose.onAllNodes(mine).fetchSemanticsNodes()) {
            if (!whole(b)) wrong += "$name: \"${words(b)}\" is cut (${b.boundsInRoot} of ${b.size})"
            if (!wordsFit(b)) wrong += "$name: the words of \"${words(b)}\" are cut"
            if (b.size.height / main().resources.displayMetrics.density < 47) wrong += "$name: \"${words(b)}\" is ${b.size.height} px tall"
        }
    }

    private fun each(look: String, dialogs: List<Pair<String, @Composable () -> Unit>>, turned: Boolean = false, check: (String) -> Unit) {
        val a = launch()
        if (turned) rotate(UiAutomation.ROTATION_FREEZE_90)
        a.runOnUiThread { a.setContent { AppTheme { shown.value?.let { d -> key(d.first) { d.second() } } } } }
        for (d in dialogs) {
            instr.runOnMainSync { shown.value = d }
            runCatching { check(d.first) }.onFailure { wrong += "${d.first}: ${it.message?.lineSequence()?.firstOrNull()}" }
            snapshot("hold-$look-${d.first}")
            instr.runOnMainSync { shown.value = null }
            compose.waitForIdle()
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun withTheLargestText() { largeText(); each("large", all) { buttons(it); wrong += brokenWords(it) } }
    @Test fun onThePhonesSide() = each("side", all, turned = true) { buttons(it) }
    @Test fun inAWideWindow() {
        shell("wm size 1600x2560"); shell("wm density 320")
        each("wide", all, turned = true) { buttons(it) }
    }

    private fun keyboardTop(): Int? {
        val ui = instr.uiAutomation
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        return ui.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { w -> Rect().also(w::getBoundsInScreen) }?.takeIf { it.height() > 100 }?.top
    }

    /** Each field of a form, touched: what shows of it ends above the keyboard, and some of it does show. */
    private fun typedIn(name: String) {
        Thread.sleep(500)
        val fields = hasSetTextAction() and isEnabled()
        waitNode("$name's fields", fields)
        for (i in compose.onAllNodes(fields).fetchSemanticsNodes().indices) {
            val f = compose.onAllNodes(fields)[i]
            scrollTo(f).performClick()
            waitFor("the keyboard over $name") { keyboardTop() != null }
            Thread.sleep(700)
            compose.waitForIdle()
            val top = keyboardTop() ?: continue
            val n = f.fetchSemanticsNode()
            // A field taller than what is left keeps the line being written in sight.
            if (n.boundsInRoot.height < 24 * main().resources.displayMetrics.density) wrong += "$name: field $i is out of sight"
            else if (n.positionOnScreen.y + minOf(n.size.height.toFloat(), n.boundsInRoot.height) > top + 1) wrong += "$name: field $i ends under the keyboard"
        }
        Espresso.closeSoftKeyboard()
        compose.waitForIdle()
    }

    @Test fun theKeyboardOverEveryForm() = each("keyboard", DialogGallery.forms) { typedIn(it) }
    @Test fun theKeyboardOverEveryFormWithTheLargestText() { largeText(); each("keyboard-large", DialogGallery.forms) { typedIn(it) } }
}
