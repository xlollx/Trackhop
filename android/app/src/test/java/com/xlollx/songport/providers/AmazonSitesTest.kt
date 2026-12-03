package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AmazonSitesTest {
    @Test fun prefillFollowsTheCountry() {
        assertEquals("music.amazon.co.jp", AmazonSites.startSite("JP"))
        assertEquals("music.amazon.co.uk", AmazonSites.startSite("gb"))
        assertEquals("music.amazon.it", AmazonSites.startSite("", "IT"))
    }
    @Test fun unknownCountryFallsBackToTheCom() {
        assertEquals("music.amazon.com", AmazonSites.startSite(null, "ZZ"))
        assertEquals("music.amazon.com", AmazonSites.startSite())
    }
    @Test fun labelNamesTheCountryInTheLanguage() {
        assertEquals("Giappone (amazon.co.jp)", AmazonSites.label("music.amazon.co.jp", Locale.ITALIAN))
    }
    @Test fun theSignInCarriesTheStoreOnlyWhenOneWasChosen() {
        assertEquals(mapOf("site" to "music.amazon.co.jp"), AmazonBridgeProvider.loginExtras("music.amazon.co.jp"))
        // Signing in again after a restart: no store, so the sign-in screen starts where the last session worked.
        assertEquals(emptyMap<String, String>(), AmazonBridgeProvider.loginExtras(null))
    }
}
