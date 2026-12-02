package com.xlollx.songport.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewAgeTest {
    @Test fun majorIsTheFirstNumber() {
        assertEquals(159, WebViewAge.major("159.0.7339.51"))
        assertEquals(90, WebViewAge.major(" 90.0.4430.91 "))
        assertEquals(125, WebViewAge.major("125"))
    }

    @Test fun majorOfJunkIsNull() {
        assertNull(WebViewAge.major(null))
        assertNull(WebViewAge.major(""))
        assertNull(WebViewAge.major("beta"))
        assertNull(WebViewAge.major("0.0"))
    }

    @Test fun thresholdIsExclusive() {
        assertTrue(WebViewAge.isOutdated("${WebViewAge.MIN_MAJOR - 1}.0.1.1"))
        assertFalse(WebViewAge.isOutdated("${WebViewAge.MIN_MAJOR}.0.1.1"))
        assertFalse(WebViewAge.isOutdated("${WebViewAge.MIN_MAJOR + 5}.0.1.1"))
        assertTrue(WebViewAge.isOutdated("100.0", minMajor = 101))
    }

    @Test fun unknownVersionIsNeverFlagged() {
        assertFalse(WebViewAge.isOutdated(null))
        assertFalse(WebViewAge.isOutdated("dev-build"))
    }

    @Test fun playPageOnlyForGooglePackages() {
        assertTrue(WebViewAge.hasPlayPage("com.google.android.webview"))
        assertTrue(WebViewAge.hasPlayPage("com.android.chrome"))
        assertFalse(WebViewAge.hasPlayPage("org.chromium.vanadium"))
        assertFalse(WebViewAge.hasPlayPage("com.android.webview"))
        assertFalse(WebViewAge.hasPlayPage(null))
        assertEquals("https://play.google.com/store/apps/details?id=com.google.android.webview", WebViewAge.playUrl("com.google.android.webview"))
    }

    @Test fun errorPageTitles() {
        assertTrue(WebViewAge.looksLikeSignInError("Oops! Something went wrong"))
        assertTrue(WebViewAge.looksLikeSignInError("Something went wrong - Spotify"))
        assertFalse(WebViewAge.looksLikeSignInError("Log in - Spotify"))
        assertFalse(WebViewAge.looksLikeSignInError(null))
    }

    @Test fun afterFailureNeedsBothFailureAndAge() {
        val old = "${WebViewAge.MIN_MAJOR - 1}.0.0.0"
        val fresh = "${WebViewAge.MIN_MAJOR}.0.0.0"
        assertTrue(WebViewAge.showAfterFailure(old, failed = true))
        assertFalse(WebViewAge.showAfterFailure(old, failed = false))
        assertFalse(WebViewAge.showAfterFailure(fresh, failed = true))
        assertFalse(WebViewAge.showAfterFailure(null, failed = true))
    }
}
