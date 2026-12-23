package com.xlollx.songport.ytmbridge

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/**
 * Amazon's sign-in screen over an account signed in already: where other apps can open it (Trackhop
 * Bridge), opening it changes nothing until the person says so there. Trackhop starts it with the same
 * intent in every version, so an older one gets the same question.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AmazonSignInAgainTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val headers = """{"csrf-token":"t"}"""
    private var screen: ActivityController<AmazonLoginActivity>? = null

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        Disclaimer.accept(app)
        AmazonSession.clear(app)
    }

    @After fun tearDown() { screen?.destroy(); AmazonSession.clear(app); ShadowAlertDialog.reset() }

    private fun signedIn() {
        AmazonSession.save(app, "at-main=" + "x".repeat(30) + "; session-id=1", "music.amazon.it", "Ann")
        AmazonSession.saveHeaders(app, headers, "UA", "music.amazon.it")
    }

    /** The screen opened with Trackhop's own intent; [exported] as in the Bridge's manifest, else as in this module's. */
    private fun open(exported: Boolean): AmazonLoginActivity {
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).activities!!
            .first { it.name == AmazonLoginActivity::class.java.name }.exported = exported
        return Robolectric.buildActivity(AmazonLoginActivity::class.java, Intent(AmazonLoginActivity.ACTION).putExtra(AmazonLoginActivity.EXTRA_SITE, "music.amazon.de"))
            .also { screen = it }.setup().get()
    }

    private fun question(): AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()

    @Test fun openedAndLeftTheSessionStaysAsItWas() {
        signedIn()
        val a = open(exported = true)
        assertNotNull(question())
        assertEquals(headers, AmazonSession.headers(app))
        question()!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(a.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(AmazonSession.isConnected(app))
        assertEquals(headers, AmazonSession.headers(app))
    }

    @Test fun signingInAgainStartsAfresh() {
        signedIn()
        val a = open(exported = true)
        question()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(a.isFinishing)
        assertNull(AmazonSession.headers(app))
    }

    @Test fun anAccountNotSignedInIsNotAsked() {
        val a = open(exported = true)
        assertNull(question())
        assertFalse(a.isFinishing)
    }

    /** Trackhop's GitHub/F-Droid build: only Trackhop opens the screen there, after the person's own tap. */
    @Test fun aScreenNoOtherAppCanOpenDoesNotAsk() {
        signedIn()
        open(exported = false)
        assertNull(question())
        assertNull(AmazonSession.headers(app))
    }
}
