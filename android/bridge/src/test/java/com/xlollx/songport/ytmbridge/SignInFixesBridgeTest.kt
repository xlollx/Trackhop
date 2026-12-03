package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The sign-in review of 03/12/2026, in the connectors: no session left unencrypted, none lost to a refused try. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SignInFixesBridgeTest {
    private lateinit var app: Application

    @Before fun setUp() { app = RuntimeEnvironment.getApplication() }

    private fun prefsFile(name: String) = File(File(app.applicationInfo.dataDir, "shared_prefs"), "$name.xml")

    @Test fun aPlainFileLeftByAKeystoreFailureIsMovedIntoTheEncryptedOneAndDeleted() {
        val plain = app.getSharedPreferences("fixtest_plain", Context.MODE_PRIVATE)
        plain.edit().putString("cookies", "NEW=1").putString("account", "me").commit()
        val into = app.getSharedPreferences("fixtest", Context.MODE_PRIVATE)
        into.edit().putString("cookies", "OLD=1").commit()
        assertEquals(2, PlainFallback.adopt(app, into, "fixtest_plain", "test"))
        // The plain one is the newer: it wins.
        assertEquals("NEW=1", into.getString("cookies", null))
        assertEquals("me", into.getString("account", null))
        assertFalse(prefsFile("fixtest_plain").exists())
        assertEquals(0, PlainFallback.adopt(app, into, "fixtest_plain", "test"))
    }

    @Test fun aRefusedTryPutsBackTheSessionThatWorked() {
        val s = WebSession("fixtest_web", listOf("example.com"))
        s.clear(app)
        s.save(app, "sid=GOOD", "me")
        s.put(app, "token", "T1")
        val before = s.snapshot(app)
        // A session tried in its place (a wrong paste), then refused.
        s.save(app, "sid=BAD", null)
        s.forgetStored(app)
        s.putBack(app, before)
        assertEquals("sid=GOOD", s.cookies(app))
        assertEquals("me", s.account(app))
        assertEquals("T1", s.get(app, "token"))
        // An account not signed in before: nothing comes back.
        s.clear(app)
        val none = s.snapshot(app)
        s.save(app, "sid=BAD", null)
        s.forgetStored(app)
        s.putBack(app, none)
        assertNull(s.cookies(app))
    }
}
