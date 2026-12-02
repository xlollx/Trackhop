package com.xlollx.songport.providers

import com.xlollx.songport.data.Redact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReportAddressesTest {
    @Test fun homeAndAwayAddressesBothGoToTheRedactionList() {
        val extra = mapOf("url" to "http://192.168.7.5:8096", CredentialsProvider.AWAY_URL to "https://away.example.net:8920")
        val list = CredentialsProvider.addressesOf(extra)
        assertEquals(2, list.size)
        val text = Redact.text("Away (away.example.net:8920): no answer in time", list)
        assertFalse(text, text.contains("away.example.net"))
        assertEquals(emptyList<String>(), CredentialsProvider.addressesOf(null))
    }
}
