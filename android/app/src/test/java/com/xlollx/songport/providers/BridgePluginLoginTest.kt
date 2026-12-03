package com.xlollx.songport.providers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A plugin may answer a service's status calls without declaring its sign-in screen (its manifest
 * lagging behind its connectors): opening the sign-in then finds no screen. That must be a message,
 * never a crash of Trackhop.
 */
class BridgePluginLoginTest {
    @Test fun aSignInScreenThatOpensIsReported() {
        var started = false
        assertTrue(BridgePlugin.launch { started = true })
        assertTrue(started)
    }

    @Test fun noScreenForTheActionIsCaughtNotThrown() {
        assertFalse(BridgePlugin.launch { throw android.content.ActivityNotFoundException("no AUDIOMACK_LOGIN") })
    }

    @Test fun aScreenNotOpenToThisAppIsCaughtNotThrown() {
        assertFalse(BridgePlugin.launch { throw SecurityException("not exported") })
    }

    @Test fun otherErrorsStillSurface() {
        try {
            BridgePlugin.launch { throw IllegalStateException("boom") }
            throw AssertionError("expected the error to surface")
        } catch (_: IllegalStateException) {}
    }
}
