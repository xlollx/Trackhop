package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the log keeps of a refusal's body: JSON without its tokens; of a page, where the person's name and town are, only its length. */
class AmazonRefusalBodyTest {
    @Test fun aPageIsItsLengthAndItsKind() {
        val page = "<!doctype html><title>Amazon.it</title><span>Ciao, Giovanna</span><p>Consegna a Giovanna - Bergamo 24121</p>"
        assertEquals("[${page.length} characters, text/html]", refusalBody(page, "text/html;charset=UTF-8"))
        assertEquals("[22 characters, no type]", refusalBody("Access denied for luca", null))
        assertEquals("empty", refusalBody(" \n", "text/html"))
    }

    @Test fun someJsonIsReadAsBefore() {
        assertEquals("""{"code":"X","t":"[token]"}""", refusalBody("""{"code":"X","t":"Atza|abc.DEF"}""", "application/json"))
        assertEquals(500, refusalBody("[" + "1, ".repeat(400) + "1]", "application/json").length)
    }
}
