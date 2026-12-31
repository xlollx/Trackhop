package com.xlollx.songport.flows

import android.app.UiAutomation
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** First run: the three-page welcome, its page indicator, Skip, the first service to connect, and "show the welcome again". */
@RunWith(AndroidJUnit4::class)
class OnboardingFlowTest : FlowTest() {
    override val connectedAtStart = emptyList<String>()
    override fun baseSettings() = super.baseSettings().copy(onboardingDone = false)

    // Once plugins are switched on, the GitHub and F-Droid builds have one more page, before the last one.
    private val pages = if (com.xlollx.songport.ui.PluginsOnboarding.shown) 5 else 4

    /** Who changes phone finds the set-up's file from the first page, not only in Settings. */
    @Test
    fun whoComesFromAnotherPhoneGoesToTheSetUpFile() {
        launch()
        waitText(s(R.string.onboarding_title))
        click(s(R.string.onboarding_other_phone))
        waitText(s(R.string.backup_config_section))
        assertTrue(exists(s(R.string.backup_config_restore)))
        assertTrue("the welcome does not come back", store.data.settings.onboardingDone)
    }

    @Test
    fun pagerWalksThroughThreePagesAndOpensTheChoiceOfTheFirstService() {
        launch()
        waitText(s(R.string.onboarding_title))
        compose.onNodeWithContentDescription(s(R.string.onboarding_page, 1, pages)).assertIsDisplayed()
        compose.onNodeWithText(s(R.string.onboarding_skip)).assertIsDisplayed()

        // Page 2: the style, Vinyl (the default) chosen already, so Next goes on without a choice; a tap applies one at once.
        click(s(R.string.onboarding_next))
        waitNode("page 2", hasContentDescription(s(R.string.onboarding_page, 2, pages)))
        waitText(s(R.string.onboarding_style_title))
        val vinyl = s(R.string.style_default_name, s(R.string.settings_theme_style_vinyl))
        compose.onAllNodes(hasText(vinyl) and androidx.compose.ui.test.isSelectable()).onFirst().assertIsSelected()
        click(s(R.string.settings_theme_style_walnut))
        waitFor("walnut chosen") { store.data.settings.themeStyle == "walnut" }
        click(vinyl)
        waitFor("vinyl again") { store.data.settings.themeStyle == "vinyl" }

        click(s(R.string.onboarding_next))
        waitNode("page 3", hasContentDescription(s(R.string.onboarding_page, 3, pages)))
        compose.onNodeWithText(s(R.string.onboarding_step1_title)).assertIsDisplayed()

        // The page survives a rotation.
        rotate(UiAutomation.ROTATION_FREEZE_90)
        waitNode("page 3 after rotation", hasContentDescription(s(R.string.onboarding_page, 3, pages)))
        rotate(UiAutomation.ROTATION_FREEZE_0)

        if (pages == 5) {
            click(s(R.string.onboarding_next))
            waitNode("page 4 of 5", hasContentDescription(s(R.string.onboarding_page, 4, 5)))
            compose.onNodeWithText(s(R.string.onboarding_plugins_title)).assertIsDisplayed()
        }
        click(s(R.string.onboarding_next))
        waitNode("the last page", hasContentDescription(s(R.string.onboarding_page, pages, pages)))
        compose.onNodeWithText(s(R.string.security_title)).assertIsDisplayed()
        assertFalse("not done until the last button", store.data.settings.onboardingDone)
        // On the last page Skip gives way to the guided tour, and the main button connects a service.
        assertFalse("Skip still shown on the last page", exists(s(R.string.onboarding_skip)))
        assertTrue(exists(s(R.string.tour_offer)))
        // The button's edge stays clear of the page dots.
        val dots = compose.onNodeWithContentDescription(s(R.string.onboarding_page, pages, pages)).fetchSemanticsNode().boundsInRoot
        val connect = compose.onAllNodes(hasClickAction() and hasText(s(R.string.onboarding_connect_first))).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("dots end at ${dots.right}, the button begins at ${connect.left}", connect.left - dots.right >= 8 * app.resources.displayMetrics.density)
        click(s(R.string.onboarding_connect_first))

        // The choice of the first service, as "New sync" with nothing connected opens it.
        waitText(s(R.string.first_sync_title))
        assertTrue(store.data.settings.onboardingDone)
    }

    @Test
    fun skipGoesStraightToTheAppAndTheWelcomeCanBeShownAgain() {
        launch()
        waitText(s(R.string.onboarding_title))
        click(s(R.string.onboarding_skip))
        waitText(s(R.string.empty_syncs_title))
        assertTrue(store.data.settings.onboardingDone)

        // Settings > About > "Show the welcome again".
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_show_onboarding))
        click(s(R.string.settings_show_onboarding))
        waitText(s(R.string.onboarding_title))
        assertFalse(store.data.settings.onboardingDone)
    }
}
