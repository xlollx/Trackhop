package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A session kept unencrypted (no Keystore, as here under Robolectric) says so in its service's status. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PlainFallbackSaidTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private val logs = ArrayList<String>()

    @Before fun setUp() { BridgeNet.logSink = { _, m -> logs += m } }

    @After fun tearDown() { BridgeNet.logSink = null; AmazonSession.clear(app); Session.clear(app) }

    private fun plain(status: String, extras: Bundle? = null) = BridgeCore.call(app, status, null, extras).getBoolean("plain", false)

    @Test fun everyServiceKeptUnencryptedSaysSo() {
        for (s in SessionTransfer.SERVICES + "tunefind") assertTrue(s, plain(if (s == "ytm") "status" else "$s.status"))
    }

    @Test fun anEncryptedSessionSaysNothing() {
        val store = app.getSharedPreferences("saidtest", Context.MODE_PRIVATE)
        PlainFallback.open(app, "saidtest", "test") { throw java.security.KeyStoreException("no keystore") }
        assertTrue(PlainFallback.inUse("saidtest"))
        // The secure storage opens again: encrypted from here on.
        PlainFallback.open(app, "saidtest", "test") { store }
        assertFalse(PlainFallback.inUse("saidtest"))
    }

    private fun plainFile(name: String) = File(File(app.applicationInfo.dataDir, "shared_prefs"), "${name}_plain.xml")

    /** A session kept in the plain file, then [secure] opens: what is in use after. */
    private fun openedAfterAFailure(name: String, secure: SharedPreferences): SharedPreferences {
        PlainFallback.open(app, name, "test") { throw java.security.KeyStoreException("no keystore") }.edit().putString("cookies", "made-up=1").commit()
        assertTrue(plainFile(name).exists())
        return PlainFallback.open(app, name, "test") { secure }
    }

    private fun assertStillPlain(name: String, inUse: SharedPreferences) {
        assertTrue("the plain file is still there", plainFile(name).exists())
        assertTrue("its card still says it", PlainFallback.inUse(name))
        assertEquals("and is the session in use", "made-up=1", inUse.getString("cookies", null))
        assertTrue("said in the log", logs.any { "could not be moved" in it && "made-up" !in it })
        // The next start, with a storage that works: moved, deleted, and nothing to say.
        val store = app.getSharedPreferences("${name}_working", Context.MODE_PRIVATE)
        assertEquals("made-up=1", PlainFallback.open(app, name, "test") { store }.getString("cookies", null))
        assertEquals("made-up=1", store.getString("cookies", null))
        assertFalse(PlainFallback.inUse(name))
        assertFalse(plainFile(name).exists())
    }

    /** The secure storage opens and refuses the write (a Keystore that fails when it encrypts). */
    @Test fun theWarningStaysWhileThePlainFileIsThere() {
        val real = app.getSharedPreferences("refuses", Context.MODE_PRIVATE)
        val refuses = object : SharedPreferences by real { override fun edit(): SharedPreferences.Editor = throw SecurityException("the key cannot be used") }
        assertStillPlain("refusestest", openedAfterAFailure("refusestest", refuses))
    }

    /** The write into the secure storage answers false: it did not reach the disk, so the plain file is not deleted. */
    @Test fun aWriteThatFailsDoesNotLoseTheSession() {
        val real = app.getSharedPreferences("fails", Context.MODE_PRIVATE)
        val fails = object : SharedPreferences by real {
            override fun edit(): SharedPreferences.Editor {
                val e = real.edit()
                return object : SharedPreferences.Editor by e { override fun commit() = false }
            }
        }
        assertStillPlain("failstest", openedAfterAFailure("failstest", fails))
    }

    @Test fun otherCallsAreLeftAsTheyAre() = assertFalse(plain("net.status"))
}
