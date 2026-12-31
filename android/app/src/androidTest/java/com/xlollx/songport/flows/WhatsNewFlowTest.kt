package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.ui.WhatsNew
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "What's new": someone updating from a version before the sheet (welcome done, nothing seen) gets
 * it once at the start; "Got it" closes it for good, and Settings › About › What's new opens it again.
 */
@RunWith(AndroidJUnit4::class)
class WhatsNewFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    override fun baseSettings() = super.baseSettings().copy(onboardingDone = true, whatsNewSeen = "")

    private fun title() = s(R.string.whats_new_title, WhatsNew.newestVersion)

    @Test
    fun showsOnceAfterAnUpdateAndAgainFromSettings() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(title())
        waitText(s(WhatsNew.releases.first().items.first().title))
        // By the phone's date: the wish for the holidays goes by itself.
        assertEquals(WhatsNew.holidays(WhatsNew.newestVersion), exists(s(R.string.whats_new_holidays)))
        snapshot("whats-new")

        click(s(R.string.whats_new_got_it))
        waitGone(title())
        waitFor("the newest release marked seen") { store.data.settings.whatsNewSeen == WhatsNew.newestVersion }

        // Opened anew: not shown again.
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.tab_accounts))
        compose.waitForIdle()
        assertFalse("shown again after Got it", exists(title()))

        // On demand from Settings › About.
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_about))
        click(s(R.string.whats_new_row))
        waitText(title())
        click(s(R.string.whats_new_got_it))
        waitGone(title())
        assertEquals(WhatsNew.newestVersion, store.data.settings.whatsNewSeen)
    }

    private var small = false

    /** A phone of 360 x 640 dp with the largest text (200%). */
    private fun smallPhoneLargeText() {
        small = true
        shell("wm size 720x1280"); shell("wm density 320"); shell("settings put system font_scale 2.0")
        waitFor("360 x 640 dp at 200%") { app.resources.configuration.let { it.fontScale > 1.99f && it.screenWidthDp == 360 } }
    }

    @After
    fun phoneBack() {
        if (!small) return
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        runCatching { waitFor("the text size back") { app.resources.configuration.fontScale < 1.01f } }
    }

    /** The node of [text] in the sheet, and how much of its height shows in the window. */
    private fun showing(text: String): Float =
        compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().maxOfOrNull { n -> if (n.size.height == 0) 0f else n.boundsInRoot.height / n.size.height } ?: 0f

    /**
     * The newest release's highlights, all of them, walked with a finger on a small phone with the largest text:
     * each title comes into sight in the order of the list, no text is cut off, and the two buttons are reached whole.
     */
    private fun walk(language: String) {
        setLocale(language)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(title())
        val items = WhatsNew.releases.first().items.filter { it.shown(app) }
        for (text in items.flatMap { listOf(s(it.title), it.lines.joinToString("\n") { id -> s(id) }) }) {
            val nodes = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("$language: \"$text\" is not in the sheet", nodes.isNotEmpty())
            val r = ArrayList<TextLayoutResult>().also { nodes.first().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.first()
            assertFalse("$language: \"$text\" is cut off", r.multiParagraph.didExceedMaxLines || r.getLineBottom(r.lineCount - 1) > r.size.height + 1)
        }
        val titles = items.map { s(it.title) }
        val seen = LinkedHashSet<String>()
        var swipes = 0
        while (true) {
            compose.waitForIdle()
            titles.filterTo(seen) { showing(it) > 0.99f }
            if (swipes == 3) snapshot("whats-new-small-$language")
            if (showing(s(R.string.whats_new_all_changes)) > 0.99f || swipes == 80) break
            shell("input swipe 360 1000 360 400 700")
            swipes++
        }
        snapshot("whats-new-small-$language-end")
        assertEquals("$language: the titles in sight, after $swipes swipes", titles, seen.toList())
        assertTrue("$language: Got it is in sight at the end", showing(s(R.string.whats_new_got_it)) > 0.99f)
        click(s(R.string.whats_new_got_it))
        waitGone(title())
    }

    /** Someone who has seen the release before, so the sheet holds the newest one alone. */
    private fun seenTheOneBefore() = instr.runOnMainSync { store.updateSettings { it.copy(whatsNewSeen = WhatsNew.releases[1].version) } }

    @Test fun scrollsToTheEndOnASmallPhoneWithTheLargestText() { smallPhoneLargeText(); seenTheOneBefore(); walk("en") }

    /** German, for its long words. */
    @Test fun scrollsToTheEndOnASmallPhoneInGerman() { smallPhoneLargeText(); seenTheOneBefore(); walk("de") }

    /** The sheet as most see it, for a person to look at: "whats-new-now-<language>". */
    @Test
    fun theNewestAloneToLookAt() {
        for (language in listOf("en", "it")) {
            seenTheOneBefore()
            setLocale(language)
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText(title())
            compose.waitForIdle()
            snapshot("whats-new-now-$language")
            click(s(R.string.whats_new_got_it))
            waitGone(title())
        }
    }
}
