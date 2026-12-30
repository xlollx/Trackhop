package com.xlollx.songport.flows

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.UniversalLink
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A playlist's link with the same playlist on other services (#268): what goes in, one that nobody else can
 * open left out until its own button is tapped, and the old link. Pictures: ui-out/failures/preview-twins-*.png.
 */
@RunWith(AndroidJUnit4::class)
class SendPlaylistFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    /** Road Trip on Spotify (public) and, through a sync that has run, on Deezer (private) and YouTube Music (not known). */
    private fun open(theme: String) {
        FakeWorld.visible[FakeWorld.SPOTIFY_ROAD] = true
        FakeWorld.visible[FakeWorld.DEEZER_WORKOUT] = false
        val road = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip")
        store.update {
            it.copy(
                settings = it.settings.copy(themeMode = theme),
                jobs = listOf(
                    SyncJob("tw-1", "Road Trip", road, PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), lastRunEpoch = 1),
                    SyncJob("tw-2", "Road Trip", road, PlaylistRef("ytm", FakeWorld.YT_MIX, "Metal Mix"), lastRunEpoch = 1),
                ),
            )
        }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.send_title))
        click(s(R.string.send_title))
        waitText(s(R.string.discover_link_ready, 8), ms = 30_000)
        waitText(s(R.string.link_twins_switch))
    }

    private fun row(service: String) = compose.onAllNodes(isToggleable() and hasText(service)).onFirst()

    /** The services in the link that Copy gives. */
    private fun copied(): List<String> {
        val copy = compose.onAllNodes(hasClickAction() and hasText(s(R.string.discover_link_copy))).onFirst()
        tap(scrollTo(copy), "copy the link")
        compose.waitForIdle()
        var text = ""
        instr.runOnMainSync { text = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
        return UniversalLink.parse(text)!!.twins.map { it.service }
    }

    @Test
    fun theLinkCarriesThePlaylistsOthersCanOpen() {
        open("LIGHT")
        snapshot("twins-1-sheet-light")
        row("Spotify").assertIsOn()
        row("Deezer").assertIsOff().assertIsNotEnabled()
        waitText(s(R.string.link_twins_private))
        assertEquals(listOf("spotify", "ytm"), copied())
        assertEquals("nothing is opened by looking", false, FakeWorld.visible[FakeWorld.DEEZER_WORKOUT])

        // One taken out by hand.
        tap(scrollTo(row("YouTube Music")), "leave YouTube Music out")
        compose.waitForIdle()
        assertEquals(listOf("spotify"), copied())

        // The private one, on its own button only.
        tap(scrollTo(compose.onNodeWithTag("link_twins_open_deezer")), "make it public")
        waitFor("public on Deezer") { FakeWorld.visible[FakeWorld.DEEZER_WORKOUT] == true }
        waitGone(s(R.string.link_twins_private))
        assertEquals(listOf("spotify", "deezer"), copied())
        snapshot("twins-2-opened-light")

        // The link as it always was.
        tap(scrollTo(row(s(R.string.link_twins_switch))), "without them")
        waitGone(s(R.string.link_twins_everyone))
        assertEquals(emptyList<String>(), copied())
        snapshot("twins-3-without-light")
    }

    @Test fun inTheDark() { open("DARK"); snapshot("twins-1-sheet-dark") }

    @Test
    fun withTextTwiceAsLarge() {
        try {
            shell("settings put system font_scale 2.0")
            waitFor("text twice as large", 15_000) { app.resources.configuration.fontScale > 1.9f }
            open("LIGHT")
            snapshot("twins-4-large-1")
            scrollTo(compose.onNodeWithTag("link_twins_open_deezer"))
            compose.waitForIdle()
            snapshot("twins-4-large-2")
            assertEquals(listOf("spotify", "ytm"), copied())
        } finally { shell("settings put system font_scale 1.0") }
    }
}
