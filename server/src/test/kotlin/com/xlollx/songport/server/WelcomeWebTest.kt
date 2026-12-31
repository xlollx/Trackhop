package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The welcome in the place of the first page (WelcomeWeb.kt): who sees it, what its choices do, and that it goes for good. */
class WelcomeWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private var app: Launched? = null
    private var pages: com.sun.net.httpserver.HttpServer? = null
    private val http = HttpClient.newHttpClient()

    @After fun stop() { pages?.stop(0); app?.stop(); app = null }

    private fun start(dir: File) {
        stop()
        app = launch(Config(mapOf("SONGPORT_DATA" to dir.path, "SONGPORT_PORT" to "0", "SONGPORT_LOCALE" to "en")), Html.Edition.SERVER)
        pages = app!!.web.start(0)
    }

    private val base get() = "http://127.0.0.1:${pages!!.address.port}"
    private fun get(path: String) = http.send(HttpRequest.newBuilder(URI(base + path)).header("Accept-Language", "en").build(), HttpResponse.BodyHandlers.ofString())
    private fun post(form: String): String {
        val res = http.send(
            HttpRequest.newBuilder(URI("$base/welcome")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(303, res.statusCode())
        return res.headers().firstValue("Location").get()
    }

    private fun welcomes() = "class=\"wlc\"" in get("/").body()

    @Test fun aNewTrackhopOpensOnItUntilItIsSkipped() {
        val dir = tmp.newFolder("new")
        start(dir)
        val first = get("/")
        assertEquals("a health check still finds the first page", 200, first.statusCode())
        assertTrue(first.body(), "Welcome to Trackhop" in first.body() && "Page 1 of 4" in first.body() && "/?welcome=1" in first.body())
        assertTrue("Choose your style" in get("/?welcome=1").body())
        assertTrue("2. Create a sync" in get("/?welcome=2").body())
        val last = get("/?welcome=3").body()
        assertTrue(last, "Connect your first service" in last && "Page 4 of 4" in last && "on this phone" !in last)
        assertTrue("a number that is no page", "Page 4 of 4" in get("/?welcome=9").body() && "Page 1 of 4" in get("/?welcome=x").body())
        assertFalse("the other pages are the usual ones", "class=\"wlc\"" in get("/tools").body())
        // Still there at the next start, until it is answered.
        start(dir)
        assertTrue(welcomes())
        assertEquals("/", post("action=done"))
        assertFalse(welcomes())
        start(dir)
        assertFalse(welcomes())
    }

    @Test fun aLookChosenThereIsKeptAndTheEndGoesWhereItSays() {
        start(tmp.newFolder("look"))
        assertEquals("/?welcome=1", post("action=style&style=walnut"))
        assertEquals("/?welcome=1", post("action=theme&theme=dark"))
        val page = get("/?welcome=1").body()
        assertTrue(page, "data-style=\"walnut\"" in page && "data-theme=\"dark\"" in page && "value=\"walnut\" aria-pressed=\"true\"" in page)
        assertEquals("/connectors", post("action=connect"))
        assertFalse(welcomes())
    }

    @Test fun whoAlreadyHasTrackhopNeverSeesIt() {
        // A data folder of before: its state, and nothing about the welcome.
        val dir = tmp.newFolder("older")
        start(dir)
        app!!.env.keyValues("ui").clear()
        start(dir)
        assertFalse(welcomes())
    }

    @Test fun aSetUpBroughtInTakesItsPlace() {
        start(tmp.newFolder("file"))
        assertEquals("/tools/backup", post("action=restore"))
        assertFalse(welcomes())
    }
}
