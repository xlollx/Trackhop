package com.xlollx.songport.flows

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.xlollx.songport.R
import com.xlollx.songport.auth.PlexSignInUi
import com.xlollx.songport.auth.ServerLoginActivity
import com.xlollx.songport.providers.PlexSignIn
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Sign in with Plex" (2.3): the wait for the browser's approval and the choice of server survive the
 * activity being made anew, with a plex.tv stand-in (the network is closed in these tests).
 */
@RunWith(AndroidJUnit4::class)
class PlexSignInFlowTest : FlowTest() {
    private val gate = CompletableDeferred<Unit>()
    private val opened = java.util.Collections.synchronizedList(ArrayList<String>())
    private val realApi = PlexSignIn.api
    private val realOpen = PlexSignInUi.open

    /** The real Plex connector beside the fakes (the app's own list has it): the sign-in page is its. */
    @Before fun plexConnector() { com.xlollx.songport.providers.Providers.testDoubles = listOf(com.xlollx.songport.providers.PlexProvider()) }

    @After fun restore() {
        PlexSignIn.api = realApi
        PlexSignInUi.open = realOpen
        com.xlollx.songport.providers.Providers.testDoubles = emptyList()
    }

    private val fake = object : PlexSignIn.Api {
        override suspend fun createPin(clientId: String) = PlexSignIn.Pin(7, "strongcode", 600_000)
        override suspend fun pin(id: Long, code: String, clientId: String): PlexSignIn.PinState {
            gate.await()
            return PlexSignIn.PinState.Approved("account-token")
        }
        override suspend fun servers(token: String, clientId: String) = listOf(
            PlexSignIn.Server("Living room", "m1", true, "t1", listOf(PlexSignIn.Connection("http://192.168.1.10:32400", true, false))),
            PlexSignIn.Server("Friend box", "m2", false, "t2", listOf(PlexSignIn.Connection("https://x.plex.direct:32400", false, false))),
        )
    }

    private fun openLogin(): android.app.Activity {
        val before = resumed()
        app.startActivity(Intent(app, ServerLoginActivity::class.java).putExtra(ServerLoginActivity.EXTRA_PROVIDER, "plex").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && (resumed() == null || resumed() === before || resumed() !is ServerLoginActivity)) Thread.sleep(100)
        compose.waitForIdle()
        return resumed() as? ServerLoginActivity ?: throw AssertionError("the sign-in page did not open (resumed: ${resumed()?.javaClass?.simpleName})")
    }

    private fun recreateLogin() {
        val before = resumed()!!
        instr.runOnMainSync { before.recreate() }
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && (resumed() === before || resumed() !is ServerLoginActivity)) Thread.sleep(100)
        compose.waitForIdle()
    }

    @Test
    fun theWaitAndTheServerChoiceSurviveTheActivityBeingMadeAnew() {
        PlexSignIn.api = fake
        PlexSignInUi.open = { _, url -> opened += url }
        openLogin()
        waitText(s(R.string.plex_signin_hint))
        // The pasted token is the way for those who prefer it: not on the first screen.
        assertFalse(exists(s(R.string.login_url)))
        click(s(R.string.plex_signin_button))
        waitText(s(R.string.plex_signin_waiting))
        assertEquals(1, opened.size)
        assertTrue(opened[0].startsWith("https://app.plex.tv/auth#?clientID=trackhop-") && "code=strongcode" in opened[0])

        recreateLogin()
        waitText(s(R.string.plex_signin_waiting))

        gate.complete(Unit)
        waitText(s(R.string.plex_pick_title))
        waitText("Living room")
        waitText(s(R.string.plex_pick_shared, "Friend box"))

        recreateLogin()
        waitText(s(R.string.plex_pick_title))
        waitText("Living room")

        clickInDialog(s(android.R.string.cancel))
        waitGone(s(R.string.plex_pick_title))
        waitText(s(R.string.plex_signin_button))
    }

    /** A server behind an authenticating proxy: its extra headers are a tap away, and a line written wrong is said before the browser opens. */
    @Test
    fun theExtraHeadersAreOneTapAwayAndCheckedBeforeTheBrowserOpens() {
        PlexSignIn.api = fake
        PlexSignInUi.open = { _, url -> opened += url }
        openLogin()
        waitText(s(R.string.login_headers))
        assertFalse(exists(s(R.string.login_headers_hint)))
        click(s(R.string.login_headers))
        waitText(s(R.string.login_headers_hint))
        compose.onNode(hasSetTextAction()).performTextInput("not a header")
        click(s(R.string.plex_signin_button))
        waitText(s(R.string.login_headers_invalid, 1))
        assertEquals(0, opened.size)
        // Typed once, they are there in the token's form too.
        compose.onNode(hasSetTextAction()).performTextReplacement("CF-Access-Client-Id: me")
        waitGone(s(R.string.login_headers_invalid, 1))
        click(s(R.string.plex_signin_button))
        waitText(s(R.string.plex_signin_waiting))
        assertEquals(1, opened.size)
        clickInDialog(s(android.R.string.cancel))
        waitGone(s(R.string.plex_signin_waiting))
        click(s(R.string.plex_token_instead))
        waitText(s(R.string.login_url))
        waitText("CF-Access-Client-Id: me")
    }

    @Test
    fun theTokenFormIsOneTapAwayAndBack() {
        PlexSignIn.api = fake
        openLogin()
        waitText(s(R.string.plex_token_instead))
        click(s(R.string.plex_token_instead))
        waitText(s(R.string.login_url))
        recreateLogin()
        waitText(s(R.string.login_url))
        click(s(R.string.plex_signin_instead))
        waitText(s(R.string.plex_signin_hint))
    }
}
