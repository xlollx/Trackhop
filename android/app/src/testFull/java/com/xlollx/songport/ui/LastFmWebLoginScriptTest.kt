package com.xlollx.songport.ui

import com.xlollx.songport.providers.LastFmWebSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * #134: the only script the last.fm sign-in page runs (after the sign-in, never on its form) reads
 * the header's own-profile links as bare tags, and those tags give the user's name to the core's parser.
 */
class LastFmWebLoginScriptTest {
    private val js = LastFmWebLoginActivity.OWN_LINKS_JS

    @Test fun readsNoFormFieldNorText() {
        for (word in listOf("input", "password", "value", "form", "innerText", "textContent", "innerHTML", "outerHTML", "cookie", "localStorage"))
            assertFalse("the script reads $word", js.contains(word, ignoreCase = true))
    }

    @Test fun theTagsItWritesGiveTheName() {
        // What the script returns for the header's profile link (and a second, unrelated menu link).
        val out = listOf(
            """<a class="auth-link" data-analytics-label="" href="/user/fixtureuser">""",
            """<a class="masthead-nav-control" data-analytics-label="profile" href="/user/fixtureuser">""",
        ).joinToString("\n")
        assertEquals("fixtureuser", LastFmWebSession.userFromPage(out))
        for (cls in listOf("auth-link", "user-nav-link--profile", "masthead-avatar")) assert(js.contains(cls)) { "the script misses $cls" }
    }
}
