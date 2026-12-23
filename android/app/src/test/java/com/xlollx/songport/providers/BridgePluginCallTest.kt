package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A call to a connector plugin (the store builds): its process ending in the middle of the call is
 * an error to try again after, not something that goes up as it is; and a plugin from before this
 * app's signing certificates, which answers "caller not allowed", is said as what there is to do.
 */
class BridgePluginCallTest {
    @Test fun thePluginsProcessEndingIsAnErrorToTryAgainAfter() {
        val e = runCatching { BridgePlugin.whileItRuns<Unit> { throw android.os.DeadObjectException() } }.exceptionOrNull()
        assertTrue(e.toString(), e is java.io.IOException)
        assertTrue(e!!.message, e.message!!.contains("the connector plugin stopped"))
        // What the connectors make of it: a message of theirs, as for any failed call.
        assertEquals("answer", BridgePlugin.whileItRuns { "answer" })
    }

    @Test fun otherErrorsOfTheCallGoUpAsTheyAre() {
        val e = runCatching { BridgePlugin.whileItRuns<Unit> { throw IllegalArgumentException("Unknown authority") } }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }

    @Test fun aPluginThatDoesNotKnowThisAppsSignatureIsSaidAsAnUpdateToMake() {
        assertEquals("update the plugin", BridgePlugin.said("caller not allowed") { "update the plugin" })
        assertEquals("YouTube Music asks to slow down", BridgePlugin.said("YouTube Music asks to slow down") { "update the plugin" })
        assertEquals("unknown method made.up", BridgePlugin.said("unknown method made.up") { "update the plugin" })
    }
}
