package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    /**
     * The secure storage does not open and holds a sign-in from before; the person signs in again (kept
     * unencrypted) and signs out. When it opens at a later start, the older sign-in must not come back.
     */
    @Test fun aSignOutIsNotUndoneByTheOlderEncryptedSession() {
        for (s in SessionTransfer.SERVICES + "tunefind") {
            val file = SessionTransfer.fileOf(s, "")
            val before = { app.getSharedPreferences(file, Context.MODE_PRIVATE) }
            before().edit().putString("cookies", "older=1").commit()
            val status = if (s == "ytm") "status" else "$s.status"
            assertTrue(s, plain(status))
            BridgeCore.call(app, status.replace("status", "disconnect"), null, null)
            assertNull(s, PlainFallback.open(app, file, "test", before).getString("cookies", null))
            assertFalse(s, PlainFallback.inUse(file))
        }
    }

    /** A session tried and refused is no sign-out: the older one, in the storage that did not open, stays. */
    @Test fun aRefusedTryLeavesTheOlderEncryptedSession() {
        val s = WebSession("refusedtry", listOf("example.com"))
        val before = { app.getSharedPreferences("refusedtry_session", Context.MODE_PRIVATE) }
        before().edit().putString("cookies", "older=1").commit()
        val kept = s.snapshot(app)
        s.makeRoom(app)
        s.takeBack(app, s.signIn(app, "tried=1"), kept, cookiesToo = true)
        assertEquals("older=1", PlainFallback.open(app, "refusedtry_session", "test", before).getString("cookies", null))
    }

    /**
     * The secure storage holds an account and does not open; the person signs in to another one (kept unencrypted).
     * Once it opens again, only the other account is there: nothing of the older one beside it.
     */
    @Test fun nothingOfTheOlderAccountStaysBesideTheNewOne() {
        val s = WebSession("otheraccount", listOf("example.com"))
        val store = { app.getSharedPreferences("otheraccount_session", Context.MODE_PRIVATE) }
        store().edit().putString("cookies", "older=1").putString("account", "Older").putString("x_userId", "older-id").commit()
        s.signIn(app, "newer=1")
        s.put(app, "country", "IT")
        val inUse = s.snapshot(app).filterValues { it != null }
        assertEquals(inUse, PlainFallback.open(app, "otheraccount_session", "test", store).all)
    }

    /** No sign-in in the plain file, only a value learned meanwhile: the session in the secure storage stays. */
    @Test fun aValueLearnedMeanwhileDoesNotSignOut() {
        val s = WebSession("learned", listOf("example.com"))
        val store = { app.getSharedPreferences("learned_session", Context.MODE_PRIVATE) }
        store().edit().putString("cookies", "older=1").putString("x_userId", "older-id").commit()
        s.put(app, "clientId", "c1")
        assertEquals(mapOf("cookies" to "older=1", "x_userId" to "older-id", "x_clientId" to "c1"), PlainFallback.open(app, "learned_session", "test", store).all)
    }

    @Test fun otherCallsAreLeftAsTheyAre() = assertFalse(plain("net.status"))
}
