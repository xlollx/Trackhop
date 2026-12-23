package com.xlollx.songport.flows

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.R
import com.xlollx.songport.auth.ServerLoginActivity
import com.xlollx.songport.providers.BuiltIn
import com.xlollx.songport.providers.LastFmProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * #134 "Sign in on last.fm (website)": offered on the Last.fm sign-in form where the build has it
 * (GitHub, F-Droid) and nowhere else (Play, AppGallery); the form and the sign-in page both survive
 * being made anew. The network is closed in these tests: the page itself does not load.
 */
@RunWith(AndroidJUnit4::class)
class LastFmWebSignInFlowTest : FlowTest() {
    @Before fun lastFmConnector() { com.xlollx.songport.providers.Providers.testDoubles = listOf(LastFmProvider()) }
    @After fun restore() { com.xlollx.songport.providers.Providers.testDoubles = emptyList() }

    private fun waitFor(ms: Long = 15_000, what: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !what()) Thread.sleep(100)
        compose.waitForIdle()
    }

    private fun openLogin() {
        val before = resumed()
        app.startActivity(Intent(app, ServerLoginActivity::class.java).putExtra(ServerLoginActivity.EXTRA_PROVIDER, LastFmProvider.SERVICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        waitFor { resumed() != null && resumed() !== before && resumed() is ServerLoginActivity }
    }

    private fun recreate(kind: Class<*>) {
        val before = resumed()!!
        instr.runOnMainSync { before.recreate() }
        waitFor { resumed() !== before && kind.isInstance(resumed()) }
        assertTrue("not ${kind.simpleName} after being made anew: ${resumed()?.javaClass?.simpleName}", kind.isInstance(resumed()))
    }

    @Test
    fun theWebsiteSignInIsOfferedWhereTheBuildHasItAndSurvivesRecreation() {
        openLogin()
        waitText(s(R.string.login_user))
        val offered = BuiltIn.lastFmWebSignIn(app, LastFmProvider.SERVICE) != null
        if (!offered) {
            // Play and AppGallery: the official API only.
            assertFalse(exists(s(R.string.lastfm_web_signin)))
            return
        }
        waitText(s(R.string.lastfm_web_signin))
        recreate(ServerLoginActivity::class.java)
        waitText(s(R.string.lastfm_web_signin))
        click(s(R.string.lastfm_web_signin))
        val page = Class.forName("com.xlollx.songport.ui.LastFmWebLoginActivity")
        waitFor { page.isInstance(resumed()) }
        assertTrue("the sign-in page did not open: ${resumed()?.javaClass?.simpleName}", page.isInstance(resumed()))
        recreate(page)
        // Cancel goes back to the form, nothing saved.
        val open = resumed()!!
        instr.runOnMainSync { open.finish() }
        waitFor { resumed() is ServerLoginActivity }
        waitText(s(R.string.lastfm_web_signin))
    }
}
