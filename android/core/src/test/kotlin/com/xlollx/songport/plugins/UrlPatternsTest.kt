package com.xlollx.songport.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The links a plugin may be sent: a plain glob, refused when it would reach more than one site's links. */
class UrlPatternsTest {
    @Test fun validPatterns() {
        assertNull(UrlPatterns.check("https://demo.trackhop.org/p/*"))
        assertNull(UrlPatterns.check("https://*.bandcamp.com/album/*"))
        assertNull(UrlPatterns.check("https://open.example.co.uk/playlist/*"))
        assertNull(UrlPatterns.check("https://*.example.co.uk/*"))
        assertNull(UrlPatterns.check("https://xn--bcher-kva.example/*"))
    }

    @Test fun refusedPatterns() {
        listOf(
            "http://demo.trackhop.org/p/*", "https://*/*", "https://*.com/*", "https://*.co.uk/*", "https://*.com.au/*",
            "https://a.*.example.org/*", "https://ex*mple.org/*", "https://192.168.1.1/*", "https://[::1]/*",
            "https://demo.trackhop.org:8443/*", "https://user@demo.trackhop.org/*", "https://demo.trackhop.org",
            "https://demo.trackhop.org/p/*?x=1", "https://demo.trackhop.org/p#x", "https://Demo.Trackhop.org/*",
            "https://localhost/*", "https://demo.trackhop.org/*/*/*/*/*", "https://demo.trackhop.org/p/ x",
            "https://demo.trackhop.org/" + "a".repeat(200), "ftp://demo.trackhop.org/*", "https://-bad.example.org/*",
        ).forEach { assertNotNull(it, UrlPatterns.check(it)) }
    }

    @Test fun matching() {
        val p = listOf("https://demo.trackhop.org/p/*", "https://*.bandcamp.com/album/*")
        assertTrue(UrlPatterns.matches(p, "https://demo.trackhop.org/p/42"))
        assertTrue("http is read as https", UrlPatterns.matches(p, "http://demo.trackhop.org/p/42"))
        assertTrue("query and fragment do not count", UrlPatterns.matches(p, "https://demo.trackhop.org/p/42?si=abc#top"))
        assertTrue("host in any case", UrlPatterns.matches(p, "https://DEMO.trackhop.org/p/x/y"))
        assertTrue(UrlPatterns.matches(p, "https://artist.bandcamp.com/album/first"))
        assertTrue("any depth of sub-domain", UrlPatterns.matches(p, "https://a.b.bandcamp.com/album/first"))
        assertFalse("the bare domain is not a sub-domain", UrlPatterns.matches(p, "https://bandcamp.com/album/first"))
        assertFalse(UrlPatterns.matches(p, "https://evilbandcamp.com/album/first"))
        assertFalse(UrlPatterns.matches(p, "https://demo.trackhop.org.evil.example/p/1"))
        assertFalse(UrlPatterns.matches(p, "https://demo.trackhop.org/q/42"))
        assertFalse("another port", UrlPatterns.matches(p, "https://demo.trackhop.org:444/p/42"))
        assertFalse("a user in the address", UrlPatterns.matches(p, "https://me@demo.trackhop.org/p/42"))
        assertFalse(UrlPatterns.matches(p, "ftp://demo.trackhop.org/p/42"))
        assertFalse(UrlPatterns.matches(p, "not a link"))
        assertFalse("an invalid pattern never matches", UrlPatterns.matches(listOf("https://*/*"), "https://demo.trackhop.org/p/1"))
    }

    @Test fun normalisedFormIsWhatThePluginGets() {
        assertEquals("https://demo.trackhop.org/p/42?si=abc", UrlPatterns.normalize("  http://Demo.Trackhop.org/p/42?si=abc#frag "))
        assertNull(UrlPatterns.normalize("https://demo.trackhop.org:8443/p"))
        assertNull(UrlPatterns.normalize("javascript:alert(1)"))
        assertNull(UrlPatterns.normalize("https://demo.trackhop.org/p/a\nb"))
    }

    @Test fun globIsPlainAndLinear() {
        assertTrue(UrlPatterns.glob("/p/*", "/p/"))
        assertTrue(UrlPatterns.glob("/*/x/*", "/a/b/x/c"))
        assertFalse(UrlPatterns.glob("/p/*/x", "/p/a/y"))
        assertTrue(UrlPatterns.glob("/p", "/p"))
        assertFalse(UrlPatterns.glob("/p", "/p/"))
        // A text that defeats backtracking regexes is answered at once.
        val long = "/" + "a".repeat(5_000)
        val start = System.nanoTime()
        assertFalse(UrlPatterns.glob("/*a*a*a*b", long))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
    }
}
