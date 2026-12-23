package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.Context
import android.os.Bundle
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A session kept unencrypted (no Keystore, as here under Robolectric) says so in its service's status. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PlainFallbackSaidTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    @After fun tearDown() { AmazonSession.clear(app); Session.clear(app) }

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

    @Test fun otherCallsAreLeftAsTheyAre() = assertFalse(plain("net.status"))
}
