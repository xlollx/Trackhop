package com.xlollx.songport.flows

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** A 360 dp phone with the text at 200%: from the first line to the last of the app's pages, no word is broken over two lines. */
@RunWith(AndroidJUnit4::class)
class LargeTextWordsFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm", "jellyfin")

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private val broken = LinkedHashSet<String>()

    /** What is on screen, then what comes up from under it, until nothing new does. */
    private fun readThrough(page: String) {
        var before = emptyList<String>()
        for (i in 1..14) {
            compose.waitForIdle()
            Thread.sleep(300)
            broken += brokenWords(page)
            snapshot("words-$page-$i")
            val now = screenTexts()
            if (now == before) break
            before = now
            compose.onAllNodes(isRoot()).onLast().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.3f, durationMillis = 400) }
        }
    }

    private fun chooser() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitNode("the way to add a service", hasText(s(R.string.connector_add)) or hasContentDescription(s(R.string.connector_add)))
        click(s(R.string.connector_add))
        waitChooser()
    }

    private fun pages(lang: String) {
        store.update { d -> d.copy(jobs = listOf(SyncJob("j", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("ytm", "y1", "Road Trip")))) }
        narrowWithLargeText()
        setLocale(lang)
        for ((name, tab) in listOf("syncs" to MainActivity.TAB_SYNCS, "accounts" to MainActivity.TAB_ACCOUNTS, "discover" to MainActivity.TAB_DISCOVER, "tools" to MainActivity.TAB_TOOLS, "settings" to MainActivity.TAB_SETTINGS)) {
            launch(tabIntent(tab))
            readThrough("$lang-$name")
        }
        chooser()
        readThrough("$lang-chooser")
        chooser()
        waitListed(s(R.string.chooser_all_az))
        clickInDialog(s(R.string.chooser_all_az))
        readThrough("$lang-services")
        for ((name, tool) in listOf("unplayable" to R.string.tools_unplayable_title, "finder" to R.string.finder_label)) {
            launch(tabIntent(MainActivity.TAB_TOOLS))
            waitListed(s(tool))
            click(s(tool))
            readThrough("$lang-$name")
        }
        assertEquals("", broken.joinToString("\n"))
    }

    @Test fun inEnglish() = pages("en")
    @Test fun inGerman() = pages("de")
    @Test fun inRussian() = pages("ru")
}
