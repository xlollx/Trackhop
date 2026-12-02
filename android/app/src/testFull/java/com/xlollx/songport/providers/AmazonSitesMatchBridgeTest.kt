package com.xlollx.songport.providers

import com.xlollx.songport.ytmbridge.AmazonClient
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's copy of the Amazon sites (the store flavors cannot reach the Bridge) matches the Bridge's own list and rule. */
class AmazonSitesMatchBridgeTest {
    @Test fun sameSitesAndCountries() {
        assertEquals(AmazonClient.DOMAINS.keys, AmazonSites.SITES.keys)
        for ((host, country) in AmazonSites.SITES) assertEquals(host, AmazonClient.territory(host), country)
    }
    @Test fun sameStartRule() {
        for (c in listOf("JP", "it", "US", "BE", null, "", "ZZ")) assertEquals(c, AmazonClient.startDomain(c), AmazonSites.startSite(c))
        assertEquals(AmazonClient.startDomain("ZZ", "JP"), AmazonSites.startSite("ZZ", "JP"))
    }
}
