package com.xlollx.songport.ui

import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.sync.Listening
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Google Play's build uses official APIs only: TIDAL's listening (its apps' undocumented
 * api.tidal.com/v2/my-activity) is never offered, for the Wrapped or the poster.
 */
class StoreListeningTest {
    @Test fun playDoesNotOfferTidalListening() {
        assertFalse(BridgePlugin.builtIn)
        assertFalse(listeningOffered(Listening.Source.TIDAL, TidalProvider()))
        // Not even with the Bridge plugin installed (full): the call would be the app's own.
        assertFalse(listeningOffered(Listening.Source.TIDAL, TidalProvider(), full = true))
    }
}
