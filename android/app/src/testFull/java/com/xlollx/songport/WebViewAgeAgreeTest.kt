package com.xlollx.songport

import org.junit.Assert.assertEquals
import org.junit.Test
import com.xlollx.songport.shared.WebViewAge as A
import com.xlollx.songport.ytmbridge.WebViewAge as B

/** :bridge keeps its own copy of the WebView age rule (the Bridge repo has no :core): both must answer alike. */
class WebViewAgeAgreeTest {
    @Test fun sameThresholdAndAnswers() {
        assertEquals(A.MIN_MAJOR, B.MIN_MAJOR)
        for (v in listOf(null, "", "x", "0.1", "1.0", "156.0.1", "157.0.1", "158", "999.9")) {
            assertEquals(v, A.major(v), B.major(v))
            assertEquals(v, A.isOutdated(v), B.isOutdated(v))
            assertEquals(v, A.showAfterFailure(v, true), B.showAfterFailure(v, true))
        }
        for (p in listOf(null, "com.google.android.webview", "com.android.chrome", "com.chrome.beta", "org.chromium.vanadium", "com.android.webview"))
            assertEquals(p, A.hasPlayPage(p), B.hasPlayPage(p))
        for (t in listOf(null, "Oops! Something went wrong", "Log in", "Something went wrong"))
            assertEquals(t, A.looksLikeSignInError(t), B.looksLikeSignInError(t))
        assertEquals(A.playUrl("a.b"), B.playUrl("a.b"))
    }
}
