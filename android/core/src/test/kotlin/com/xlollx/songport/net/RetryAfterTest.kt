package com.xlollx.songport.net

import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The pause a service asks for: a number of seconds, or the date it ends (both are in the HTTP standard). */
class RetryAfterTest {
    private val now = java.time.Instant.parse("2026-12-24T10:00:00Z").toEpochMilli()
    private fun asked(value: String) = HttpResponse(429, "", headersOf("Retry-After", value)).retryAfterSeconds(now)

    @Test fun `a number or a date`() {
        assertEquals(30L, asked("30"))
        assertEquals(90L, asked("Thu, 24 Dec 2026 10:01:30 GMT"))
        assertEquals("a date gone by: no pause left", 0L, asked("Thu, 24 Dec 2026 09:00:00 GMT"))
        assertNull(asked("soon"))
        assertNull(HttpResponse(429, "", headersOf()).retryAfterSeconds(now))
    }
}
