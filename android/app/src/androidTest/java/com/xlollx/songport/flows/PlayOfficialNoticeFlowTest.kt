package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Play build only: the neutral "official APIs only" note on the first page of the welcome, and the same note,
 * small, on the key screen of an official connector that other versions reach without a key. Both carry the
 * link to the site's page on the versions. Nothing of it in the full build (assumed away here; the full build has the plugin built in).
 */
@RunWith(AndroidJUnit4::class)
class PlayOfficialNoticeFlowTest : FlowTest() {
    override val connectedAtStart = emptyList<String>()
    override fun baseSettings() = super.baseSettings().copy(onboardingDone = false)

    @Test
    fun welcomeFirstPageSaysThisVersionUsesOfficialApis() {
        assumeTrue(BuildConfig.STORE_BUILD)
        launch()
        waitText(s(R.string.onboarding_title))
        waitText(s(R.string.official_only_intro))
        waitText(s(R.string.official_only_link))
        snapshot("play-official-notice")
    }

    @Test
    fun keyScreenOfAnOfficialConnectorSaysOthersConnectWithoutKey() {
        assumeTrue(BuildConfig.STORE_BUILD)
        // The real, unconfigured official Spotify connector, added: Accounts offers its setup.
        Providers.install(Providers.engineFactories())
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            store.updateSettings { it.copy(onboardingDone = true, connectors = listOf(SpotifyProvider.SERVICE)) }
        }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.setup_now))
        click(s(R.string.setup_now))
        waitText(s(R.string.official_only_key, "Spotify"))
        waitText(s(R.string.official_only_link))
        snapshot("play-official-notice-connector")
    }
}
