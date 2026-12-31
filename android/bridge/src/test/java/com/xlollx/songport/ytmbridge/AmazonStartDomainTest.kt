package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fresh Amazon sign-in starts on the site of the device's country (issue #10: a Japanese account on the .com page). */
class AmazonStartDomainTest {
    @Test fun countryPicksItsSite() {
        assertEquals("music.amazon.co.jp", AmazonClient.startDomain("JP"))
        assertEquals("music.amazon.it", AmazonClient.startDomain("it"))
        assertEquals("music.amazon.com", AmazonClient.startDomain("US"))
    }

    @Test fun unknownFallsBackToDotComAndLaterCountriesAreTried() {
        assertEquals("music.amazon.com", AmazonClient.startDomain("", null))
        assertEquals("music.amazon.com", AmazonClient.startDomain("XX"))
        assertEquals("music.amazon.co.jp", AmazonClient.startDomain("", "jp"))
        assertEquals("music.amazon.it", AmazonClient.startDomain("IT", "JP"))
    }

    @Test fun theStoreChosenInTrackhopComesFirst() {
        assertEquals("music.amazon.co.jp", AmazonClient.firstSite("music.amazon.co.jp", "music.amazon.it", "us", "US"))
    }

    @Test fun anUnknownChoiceIsIgnored() {
        assertEquals("music.amazon.it", AmazonClient.firstSite("music.amazon.example.com", "music.amazon.it", "jp", "US"))
        assertEquals("music.amazon.co.jp", AmazonClient.firstSite("evil.example", null, "jp", "US"))
    }

    @Test fun signingInAgainWithoutAChoiceStartsWhereTheLastSessionWorked() {
        // Trackhop sends no store after a restart (#88: an Italian account on a phone in English).
        assertEquals("music.amazon.it", AmazonClient.firstSite(null, "music.amazon.it", null, "US"))
    }

    @Test fun withoutAChoiceTheSimCountryBeatsTheLocale() {
        // Issue #10: a phone in English (United States) with a Japanese SIM, Trackhop from before the choice.
        assertEquals("music.amazon.co.jp", AmazonClient.firstSite(null, null, "jp", "US"))
        // No SIM or network country: the locale's.
        assertEquals("music.amazon.de", AmazonClient.firstSite(null, null, null, "DE"))
        assertEquals("music.amazon.de", AmazonClient.firstSite(null, null, "", "DE"))
        assertEquals("music.amazon.com", AmazonClient.firstSite(null, null, null, null))
    }

    @Test fun aMusicDomainIsAKnownSiteOrACountryDomainNeverALongerHost() {
        for (d in AmazonClient.DOMAINS.keys) assertTrue(d, AmazonClient.isMusicDomain(d))
        assertTrue(AmazonClient.isMusicDomain("music.amazon.com.tr"))
        assertTrue(AmazonClient.isMusicDomain("music.amazon.eg"))
        assertFalse(AmazonClient.isMusicDomain(null))
        // A country where Amazon has no store: its domain may be anyone's.
        for (country in listOf("tk", "xx", "co.tk", "com.zz", "co.it", "com.de", "co")) assertFalse(country, AmazonClient.isMusicDomain("music.amazon.$country"))
        assertFalse(AmazonClient.isMusicDomain("music.amazon.evil.com"))
        assertFalse(AmazonClient.isMusicDomain("music.amazon.esempio.com"))
        assertFalse(AmazonClient.isMusicDomain("music.amazon.co.jp.evil.com"))
        assertFalse(AmazonClient.isMusicDomain("music.amazon.xyz"))
        assertFalse(AmazonClient.isMusicDomain("gql.music.amazon.com"))
        assertFalse(AmazonClient.isMusicDomain("music.amazon."))
    }
}
