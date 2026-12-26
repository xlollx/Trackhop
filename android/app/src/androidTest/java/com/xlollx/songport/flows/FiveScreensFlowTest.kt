package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.AndroidEnv
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The five places of the bar in light and dark, with what the iPhone's test on real phones (PhoneUITests, test6)
 * has in the app at that point: one music server and two lists copied to it. Snapshots "five-<mode>-<n>-<place>",
 * to be laid beside the iPhone's.
 */
@RunWith(AndroidJUnit4::class)
class FiveScreensFlowTest : FlowTest() {
    override val connectedAtStart = listOf("subsonic")

    @Test
    fun theFiveScreensInLightAndDark() {
        val env = AndroidEnv.of(app)
        try {
            env.tokens.set("subsonic", Tokens("made-up", userName = "tester", extra = mapOf("url" to "http://127.0.0.1:14533")))
            val now = System.currentTimeMillis()
            fun job(id: String, name: String, minutes: Int) = SyncJob(id, name, PlaylistRef("csv", "$name.csv", name), PlaylistRef("subsonic", "p$id", name), lastRunEpoch = now - minutes * 60_000L, lastReportId = "r$id")
            instr.runOnMainSync {
                store.update {
                    it.copy(
                        jobs = listOf(job("1", "Typed list", 4), job("2", "Long list", 1)),
                        reports = listOf(
                            SyncReport(id = "r1", jobId = "1", jobName = "Typed list", startedEpoch = now - 240_000, durationMs = 2_000, sourceCount = 4, added = 3, unmatched = listOf("The Unfindables - A Song Nobody Has")),
                            SyncReport(id = "r2", jobId = "2", jobName = "Long list", startedEpoch = now - 60_000, durationMs = 9_000, sourceCount = 120, unmatched = (1..120).map { "Nobody $it - Never Recorded $it" }),
                        ),
                    )
                }
            }
            store.flush()
            for (mode in listOf("light", "dark")) {
                instr.runOnMainSync { store.update { d -> d.copy(settings = d.settings.copy(themeMode = mode.uppercase())) } }
                store.flush()
                val places = listOf(
                    MainActivity.TAB_SYNCS to "Syncs", MainActivity.TAB_ACCOUNTS to "Services", MainActivity.TAB_DISCOVER to "Discover",
                    MainActivity.TAB_TOOLS to "Tools", MainActivity.TAB_SETTINGS to "Settings",
                )
                places.forEachIndexed { n, (tab, name) ->
                    launch(tabIntent(tab))
                    when (tab) {
                        MainActivity.TAB_SYNCS -> waitText("Typed list")
                        MainActivity.TAB_DISCOVER -> waitDiscover()
                        MainActivity.TAB_TOOLS -> waitText(s(R.string.tools_manage_title))
                        MainActivity.TAB_SETTINGS -> waitText(s(R.string.settings_theme))
                        else -> waitText(s(R.string.tab_accounts))
                    }
                    Thread.sleep(1500)
                    snapshot("five-$mode-${n + 1}-$name")
                }
            }
        } finally {
            env.tokens.clear("subsonic")
        }
    }
}
