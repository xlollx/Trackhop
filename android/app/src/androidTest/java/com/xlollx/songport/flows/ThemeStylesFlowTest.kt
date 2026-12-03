package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every style in light and dark on the screens that wear it most: the sync list with small and with
 * large cards, a multi sync's page and Settings › Appearance. Snapshots "theme-<style>-<mode>-<screen>"
 * for the previews.
 */
@RunWith(AndroidJUnit4::class)
class ThemeStylesFlowTest : FlowTest() {

    /** Four coloured syncs that have run, and a multi sync. Written from the main thread. */
    private fun seed() {
        val now = System.currentTimeMillis()
        val colours = listOf("teal", "pink", "yellow", "purple")
        val names = listOf("Road Trip", "Gym 2026", "Sunday morning", "Jazz finds")
        val jobs = names.mapIndexed { i, n ->
            SyncJob(
                "job-$i", n, PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "d$i", n),
                lastRunEpoch = now - (i + 1) * 600_000L, lastReportId = "r$i-2", color = colours[i],
            )
        }
        val reports = jobs.indices.flatMap { i ->
            (0..2).map { k -> SyncReport(id = "r$i-$k", jobId = "job-$i", jobName = names[i], startedEpoch = now - (i + 1) * 600_000L - (2 - k) * 3_600_000L, durationMs = 9_000, sourceCount = 50, targetCount = 31 + i, added = i + k, removed = k) }
        }
        instr.runOnMainSync {
            store.update { it.copy(jobs = jobs, reports = reports) }
            Nway.create(app.env, "Trip mix", listOf(
                PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
                PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
            ))
        }
        store.flush()
    }

    private fun settings(change: (Settings) -> Settings) {
        instr.runOnMainSync { store.update { d -> d.copy(settings = change(d.settings)) } }
        compose.waitForIdle()
    }

    private fun walk(style: String) {
        seed()
        for (mode in listOf("light", "dark")) {
            settings { it.copy(themeStyle = style, themeMode = mode.uppercase(), cardSize = "small") }
            waitFor("$style $mode saved") { store.data.settings.themeStyle == style && store.data.settings.themeMode == mode.uppercase() }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Gym 2026")
            compose.waitForIdle()
            snapshot("theme-$style-$mode-syncs-small")
            settings { it.copy(cardSize = "large") }
            waitText("Road Trip")
            compose.waitForIdle()
            snapshot("theme-$style-$mode-syncs-large")
            // The multi sync's page.
            waitListed("Trip mix")
            click("Trip mix")
            waitText(s(R.string.shared_sync_now))
            compose.waitForIdle()
            snapshot("theme-$style-$mode-group")
            launch(tabIntent(MainActivity.TAB_SETTINGS))
            waitText(s(R.string.settings_theme_style))
            waitText(s(R.string.settings_theme_fill))
            compose.waitForIdle()
            snapshot("theme-$style-$mode-appearance")
        }
    }

    @Test fun defaultStyle() = walk("default")
    @Test fun classicStyle() = walk("classic")
    @Test fun satinStyle() = walk("satin")
    @Test fun vinylStyle() = walk("vinyl")
    @Test fun walnutStyle() = walk("walnut")
}
