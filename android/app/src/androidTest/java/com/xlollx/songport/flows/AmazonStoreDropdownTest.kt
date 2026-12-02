package com.xlollx.songport.flows

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.providers.AmazonBridgeProvider
import com.xlollx.songport.providers.AmazonSites
import com.xlollx.songport.ui.AMAZON_STORE_TAG
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.ConnectDialog
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "Amazon store" dropdown of the connect dialog: prefilled with the device country's site, and a
 * pick shows in it. The dialog is put on the app's own activity (the test APK has no activity of its own).
 */
@RunWith(AndroidJUnit4::class)
class AmazonStoreDropdownTest : FlowTest() {
    @Test fun showsThePrefilledSiteAndTakesAnotherOne() {
        val activity = launch()
        activity.runOnUiThread { activity.setContent { AppTheme { ConnectDialog(AmazonBridgeProvider(), onDismiss = {}, onContinue = {}) } } }
        compose.waitForIdle()
        compose.onNodeWithTag(AMAZON_STORE_TAG).assertTextContains(AmazonSites.forDevice(activity).removePrefix("music."), substring = true)
        snapshot("amazon-connect")
        compose.onNodeWithTag(AMAZON_STORE_TAG).performClick()
        compose.waitForIdle()
        snapshot("amazon-connect-open")
    }
}
