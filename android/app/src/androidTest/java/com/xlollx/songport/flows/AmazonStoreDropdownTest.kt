package com.xlollx.songport.flows

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.runtime.mutableStateOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.providers.AmazonSites
import com.xlollx.songport.ui.AMAZON_STORE_TAG
import com.xlollx.songport.ui.AmazonStorePicker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The "Amazon store" dropdown of the connect dialog shows the prefilled site and follows a pick. */
@RunWith(AndroidJUnit4::class)
class AmazonStoreDropdownTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsThePrefilledSiteAndTakesAnotherOne() {
        val site = mutableStateOf("music.amazon.co.jp")
        compose.setContent { AmazonStorePicker(site.value) { site.value = it } }
        compose.onNodeWithTag(AMAZON_STORE_TAG).assertTextContains("music.amazon.co.jp", substring = true)
        // State is written on the main thread, as the UI itself does.
        compose.runOnUiThread { site.value = AmazonSites.DEFAULT }
        compose.waitForIdle()
        compose.onNodeWithTag(AMAZON_STORE_TAG).assertTextContains("music.amazon.com", substring = true)
    }
}
