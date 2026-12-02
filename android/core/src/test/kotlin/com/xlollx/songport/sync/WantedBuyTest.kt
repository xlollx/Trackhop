package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WantedBuyTest {
    @Test fun bandcampSearchIsEncodedAndPlain() {
        assertEquals("https://bandcamp.com/search?q=Sigur+R%C3%B3s+Hopp%C3%ADpolla&item_type=t", WantedBuy.bandcamp("Sigur Rós", "Hoppípolla"))
        assertEquals("https://bandcamp.com/search?q=Simon+%26+Garfunkel+Bridge+%3F%23+Over&item_type=a", WantedBuy.bandcamp("Simon & Garfunkel", "Bridge ?# Over", album = true))
    }

    @Test fun qobuzSearchUsesTheStorefront() {
        assertEquals("https://www.qobuz.com/fr-fr/search?q=Daft+Punk+Get+Lucky", WantedBuy.qobuz("Daft Punk", "Get Lucky", "fr-fr"))
        assertTrue(WantedBuy.qobuz("A", "B").startsWith("https://www.qobuz.com/us-en/search?q="))
    }

    @Test fun noAffiliateNoTracking() {
        val urls = listOf(WantedBuy.bandcamp("A", "B"), WantedBuy.qobuz("A", "B"))
        urls.forEach { u -> listOf("aff", "ref", "utm", "track", "partner", "campaign", "click").forEach { assertFalse("$u $it", u.lowercase().contains(it)) } }
        assertEquals(listOf("q", "item_type"), WantedBuy.bandcamp("A", "B").substringAfter('?').split('&').map { it.substringBefore('=') })
        assertEquals(listOf("q"), WantedBuy.qobuz("A", "B").substringAfter('?').split('&').map { it.substringBefore('=') })
    }

    @Test fun blankPartsAndSpacesAreTidied() {
        assertEquals("https://bandcamp.com/search?q=Album&item_type=a", WantedBuy.bandcamp("", "  Album ", album = true))
        assertEquals("https://www.qobuz.com/us-en/search?q=A+B", WantedBuy.qobuz("A", "  B"))
    }

    @Test fun localeFallbacks() {
        assertEquals("gb-en", WantedBuy.qobuzLocale("en", "GB"))
        assertEquals("ca-fr", WantedBuy.qobuzLocale("fr", "CA"))
        assertEquals("de-de", WantedBuy.qobuzLocale("de", "LI"))
        assertEquals("us-en", WantedBuy.qobuzLocale("ko", "KR"))
        assertEquals("us-en", WantedBuy.qobuzLocale(null, null))
    }
}
