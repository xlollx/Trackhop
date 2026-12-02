package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.WebViewInfo
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Accounts: the "WebView/Chrome may be outdated" notice with its Play Store button, shown for an old WebView only. */
@RunWith(AndroidJUnit4::class)
class WebViewOutdatedNoticeFlowTest : FlowTest() {
    private val original = WebViewInfo.provider

    @After fun restore() { WebViewInfo.provider = original }

    @Test
    fun anOldWebViewShowsTheNoticeWithAButtonToPlay() {
        WebViewInfo.provider = { WebViewInfo.Pkg("com.google.android.webview", "118.0.5993.65", 599306500) }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.webview_old_notice, "118.0.5993.65"))
        waitText(s(R.string.webview_old_update))
        snapshot("webview-outdated-notice")
    }

    @Test
    fun aCurrentWebViewShowsNothing() {
        WebViewInfo.provider = { WebViewInfo.Pkg("com.google.android.webview", "999.0.0.0", 1) }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.accounts_intro))
        assertFalse(exists(s(R.string.webview_old_update)))
    }
}
