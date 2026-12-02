package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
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
}
