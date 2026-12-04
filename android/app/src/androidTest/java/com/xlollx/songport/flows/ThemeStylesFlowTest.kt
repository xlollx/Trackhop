package com.xlollx.songport.flows

import androidx.compose.ui.test.hasContentDescription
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

    private fun shot(style: String, mode: String, screen: String) {
        compose.waitForIdle()
        Thread.sleep(400)
        snapshot("theme-$style-$mode-$screen")
    }

    private fun walk(style: String) {
        seed()
        for (mode in listOf("light", "dark")) {
            settings { it.copy(themeStyle = style, themeMode = mode.uppercase(), cardSize = "small") }
            waitFor("$style $mode saved") { store.data.settings.themeStyle == style && store.data.settings.themeMode == mode.uppercase() }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Gym 2026")
            shot(style, mode, "syncs-small")
            settings { it.copy(cardSize = "large") }
            waitText("Road Trip")
            shot(style, mode, "syncs-large")
            // The minimal view: tiles in a grid.
            settings { it.copy(minimalSyncs = true) }
            waitText("Gym 2026")
            shot(style, mode, "minimal")
            settings { it.copy(minimalSyncs = false) }
            waitText("Road Trip")
            // A bottom sheet: New sync's choice.
            click(s(R.string.new_sync))
            compose.waitForIdle()
            shot(style, mode, "sheet")
            androidx.test.espresso.Espresso.pressBack()
            compose.waitForIdle()
            // The multi sync's card, then its page.
            waitListed("Trip mix")
            shot(style, mode, "multi-card")
            click("Trip mix")
            waitText(s(R.string.shared_sync_now))
            shot(style, mode, "group")
            // A sync's preview, from its large card.
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Road Trip")
            click(s(R.string.preview))
            waitFor("the preview page") { compose.onAllNodes(hasContentDescription(s(R.string.nav_back))).fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(1500)
            shot(style, mode, "preview")
            launch(tabIntent(MainActivity.TAB_ACCOUNTS))
            waitText(s(R.string.tab_accounts))
            shot(style, mode, "accounts")
            launch(tabIntent(MainActivity.TAB_DISCOVER))
            waitText(s(R.string.tab_discover))
            shot(style, mode, "discover")
            launch(tabIntent(MainActivity.TAB_SETTINGS))
            waitText(s(R.string.settings_theme_style))
            waitText(s(R.string.settings_theme_fill))
            shot(style, mode, "appearance")
            // The style's list, then its "Use …?" dialog (cancelled).
            click(s(R.string.settings_theme_style))
            waitText(s(R.string.theme_style_walnut_desc))
            shot(style, mode, "style-list")
            clickInDialog(s(R.string.settings_theme_style_vinyl))
            waitText(s(R.string.style_apply))
            shot(style, mode, "confirm")
            clickInDialog(s(R.string.cancel))
            // The welcome's "Choose your style" page.
            settings { it.copy(onboardingDone = false) }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText(s(R.string.onboarding_next))
            click(s(R.string.onboarding_next))
            waitText(s(R.string.onboarding_style_title))
            shot(style, mode, "onboarding")
            settings { it.copy(onboardingDone = true) }
        }
    }

    /** Each card accent in each style, light and dark, on medium cards; then each way of showing past runs. */
    @Test fun cardOptionsMatrix() {
        seed()
        for (style in listOf("default", "classic", "satin", "vinyl", "walnut")) for (mode in listOf("light", "dark")) {
            for (accent in com.xlollx.songport.ui.CardAccent.entries) {
                settings { it.copy(themeStyle = style, themeMode = mode.uppercase(), cardSize = "medium", cardAccent = accent.key) }
                if (accent == com.xlollx.songport.ui.CardAccent.entries.first()) launch(tabIntent(MainActivity.TAB_SYNCS))
                waitText("Gym 2026")
                shot(style, mode, "accent-${accent.key}")
            }
        }
        settings { it.copy(cardAccent = "classic") }
        for (style in listOf("default", "satin")) for (h in com.xlollx.songport.ui.RunHistoryStyle.entries) {
            settings { it.copy(themeStyle = style, themeMode = "LIGHT", cardSize = "large", runHistoryStyle = h.key) }
            waitText("Road Trip")
            shot(style, "light", "history-${h.key}")
        }
        settings { it.copy(runHistoryStyle = "bars") }
    }

    /** Satin's two looks for the user to choose: A machined, B bolted plates; small and large cards and the tiles. */
    @Test fun satinVariants() {
        seed()
        for (variant in listOf("A", "B")) for (mode in listOf("light", "dark")) {
            settings { it.copy(themeStyle = "satin", themeMode = mode.uppercase(), satinVariant = variant, cardSize = "small") }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Gym 2026")
            shot("satin", mode, "variant-$variant-small")
            settings { it.copy(cardSize = "large") }
            waitText("Road Trip")
            shot("satin", mode, "variant-$variant-large")
            settings { it.copy(minimalSyncs = true) }
            waitText("Gym 2026")
            shot("satin", mode, "variant-$variant-minimal")
            settings { it.copy(minimalSyncs = false, satinVariant = "A") }
        }
    }

    @Test fun defaultStyle() = walk("default")
    @Test fun classicStyle() = walk("classic")
    @Test fun satinStyle() = walk("satin")
    @Test fun vinylStyle() = walk("vinyl")
    @Test fun walnutStyle() = walk("walnut")
}
