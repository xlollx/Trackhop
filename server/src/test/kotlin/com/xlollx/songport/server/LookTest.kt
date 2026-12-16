package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vinyl is the default style: the old default's key and unknown ones read as Vinyl, the others as themselves. */
class LookTest {
    @Test fun keys() {
        for (old in listOf("default", "", null, "nonsense", "Vinyl")) assertEquals("$old", "vinyl", Look.key(old))
        for (k in listOf("vinyl", "classic", "satin", "walnut")) assertEquals(k, Look.key(k))
        assertEquals(listOf("vinyl", "classic", "satin", "walnut"), Look.STYLES.map { it.first })
        assertEquals("Vinyl (default)", Look.STYLES.first().second)
    }

    /** An older client or script that still sends "default" is taken (as Vinyl), not refused; nonsense still is. */
    @Test fun theApiTakesTheOldKey() {
        assertTrue(Look.accepts("default"))
        assertTrue(Look.accepts("walnut"))
        assertFalse(Look.accepts("nonsense"))
    }

    /** A page drawn before anyone's look is known (sign-in, invitations) wears the default style, not the old one. */
    @Test fun aPageWithoutALookWearsVinyl() {
        val page = Html.page("Sign in", "<p>x</p>", "1.0", showNav = false)
        assertTrue(page.contains("""<html lang="en" data-style="vinyl">"""))
    }

    /** The sync colours on the default style follow Vinyl's rule. */
    @Test fun theDefaultTonesAreVinyls() {
        assertEquals(Tones.translate("#12A594", "vinyl", false), Tones.translate("#12A594", "default", false))
        assertEquals(Tones.translate("#12A594", "vinyl", true), Tones.translate("#12A594", "whatever", true))
    }
}
