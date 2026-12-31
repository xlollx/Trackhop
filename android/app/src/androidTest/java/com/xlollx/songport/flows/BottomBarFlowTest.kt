package com.xlollx.songport.flows

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.TAB_NAME_TAG
import com.xlollx.songport.ui.ThemeStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The bar with the five tabs: its names with large text, and the pages that run under it. */
@RunWith(AndroidJUnit4::class)
class BottomBarFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm", "jellyfin")

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private val tabs = listOf(
        MainActivity.TAB_SYNCS to R.string.tab_syncs, MainActivity.TAB_ACCOUNTS to R.string.tab_accounts, MainActivity.TAB_DISCOVER to R.string.tab_discover,
        MainActivity.TAB_TOOLS to R.string.tab_tools, MainActivity.TAB_SETTINGS to R.string.tab_settings,
    )

    private fun bar(merged: Boolean = true): List<SemanticsNode> = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab), useUnmergedTree = !merged).fetchSemanticsNodes()

    /** Inside each tab: the name on show reads whole, or is not on show at all; and every tab says its name. */
    private fun wrongNames(where: String): List<String> {
        val names = tabs.map { s(it.second) }
        val silent = names.filter { n -> bar().none { t -> t.config.getOrNull(SemanticsProperties.Text)?.any { it.text == n } == true } }.map { "$where: no tab says \"$it\"" }
        return silent + bar(merged = false).flatMap { t -> below(t) }.mapNotNull { n ->
            val laid = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            val r = laid.firstOrNull() ?: return@mapNotNull null
            // Its box has no width where the name is not drawn.
            val shown = generateSequence(n) { it.parent }.takeWhile { it.config.getOrNull(SemanticsProperties.Role) != Role.Tab }.first { it.config.getOrNull(SemanticsProperties.TestTag) == TAB_NAME_TAG }.size.width > 0
            val wide = r.getLineRight(0) - r.getLineLeft(0) > r.size.width + 1
            if (shown && (wide || r.lineCount > 1 || r.isLineEllipsized(0))) "$where: \"${r.layoutInput.text.text}\" is cut" else null
        }
    }

    private fun below(n: SemanticsNode): List<SemanticsNode> = n.children.flatMap { listOf(it) + below(it) }

    @Test
    fun aTabsNameReadsWholeOrLeavesTheIconAlone() {
        narrowWithLargeText()
        val wrong = ArrayList<String>()
        for (tag in listOf("en", "it", "de", "es", "fr", "pt-BR", "pl", "tr", "ru", "ja", "ko", "zh")) {
            setLocale(tag)
            // Walnut's bar is the other pills' in wood, which the Android 11 emulator takes over five seconds to paint: there the system ends the test.
            val styles = ThemeStyle.all.map { it.key }.filter { android.os.Build.VERSION.SDK_INT >= 33 || it != "walnut" }
            for (style in if (tag in listOf("de", "ru")) styles else listOf(ThemeStyle.default.key)) {
                // On the main thread: the screen before is still open and draws itself again where the change is made.
                instr.runOnMainSync { store.updateSettings { it.copy(themeStyle = style) } }
                for ((tab, _) in if (tag in listOf("de", "ru")) tabs else tabs.takeLast(2)) {
                    launch(tabIntent(tab))
                    waitFor("$tag: the five tabs") { bar().size == 5 }
                    compose.waitForIdle()
                    wrong += wrongNames("$tag, $style, tab $tab")
                    if (tab == MainActivity.TAB_TOOLS || tab == MainActivity.TAB_SETTINGS) snapshot("bar-200-$tag-$style-$tab")
                }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** At the end of its scroll, a page has nothing to tap left under the bar. */
    @Test
    fun theLastButtonOfAToolsPageComesAboveTheBar() {
        val under = ArrayList<String>()
        for (tool in listOf(R.string.rules_label, R.string.finder_label, R.string.chat_label, R.string.time_machine_title, R.string.notices_title, R.string.songs_text_title, R.string.files_title, R.string.tools_make_title, R.string.tools_dedupe_title)) {
            launch(tabIntent(MainActivity.TAB_TOOLS))
            waitListed(s(tool))
            click(s(tool))
            waitGone(s(R.string.tools_transfer_title))
            compose.waitForIdle()
            val page = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).fetchSemanticsNodes()
                .filter { (it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f) > 0f }.maxByOrNull { it.boundsInRoot.height }
            page?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.let { scroll -> compose.runOnIdle { scroll(0f, 100_000f) } }
            Thread.sleep(1_000)
            compose.waitForIdle()
            snapshot("end-${app.resources.getResourceEntryName(tool)}")
            val top = bar().minOf { it.boundsInRoot.top }
            compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.config.getOrNull(SemanticsProperties.Role) != Role.Tab && it.boundsInRoot.bottom > top && it.boundsInRoot.height > 0f }
                .forEach { under += "${s(tool)}: " + (it.config.getOrNull(SemanticsProperties.Text)?.joinToString { t -> t.text } ?: it.config.toString()) }
        }
        assertEquals("", under.joinToString("\n"))
    }
}
