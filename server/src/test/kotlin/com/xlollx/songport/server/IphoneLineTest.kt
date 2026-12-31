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

/** The line for iPhone owners on the first page (IphoneLine.kt): who gets it, and that it goes for good. */
class IphoneLineTest {
    @get:Rule val tmp = TemporaryFolder()
    /** What runs, and the pages it answers with. */
    private val opened = LinkedHashMap<Launched, com.sun.net.httpserver.HttpServer>()
    private val http = HttpClient.newHttpClient()

    @After fun stop() {
        opened.forEach { (app, pages) -> pages.stop(0); app.stop() }
        opened.clear()
    }

    /** A data folder as an older Trackhop leaves it: its state, and nothing about the line or the welcome. */
    private fun older(name: String): File = tmp.newFolder(name).also { launch(config(it), Html.Edition.SERVER).run { env.keyValues("ui").clear(); stop() }; assertTrue(File(it, "store.json").exists()) }

    private fun config(dir: File) = Config(mapOf("SONGPORT_DATA" to dir.path, "SONGPORT_PORT" to "0", "SONGPORT_LOCALE" to "en"))

    private fun start(dir: File, store: Boolean = false, asks: Boolean = true) =
        launch(config(dir), Html.Edition.SERVER, officialOnly = store, iphoneLine = asks).also { opened[it] = it.web.start(0) }

    private val Launched.port get() = opened.getValue(this).address.port

    private fun Launched.at(path: String): String =
        http.send(HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).header("Accept-Language", "en").build(), HttpResponse.BodyHandlers.ofString()).body()

    private val line = "Do you have an iPhone?"

    @Test fun afterAnUpdateItIsOnTheFirstPageUntilItIsClosed() {
        val dir = older("updated")
        val app = start(dir)
        val home = app.at("/")
        assertTrue(home, home.contains(line) && home.contains("https://trackhop.org/guide/iphone-alpha"))
        assertFalse("only the first page has it", app.at("/settings").contains(line))
        val port = app.port
        val closed = http.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:$port/settings")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", "http://127.0.0.1:$port")
                .POST(HttpRequest.BodyPublishers.ofString("action=iphone-line")).build(), HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(303, closed.statusCode())
        assertFalse(app.at("/").contains(line))
        // Nor at the next start.
        stop()
        assertFalse(start(dir).at("/").contains(line))
    }

    @Test fun whoJustInstalledItNeverSeesIt() {
        val dir = tmp.newFolder("new")
        val first = start(dir)
        assertFalse(first.at("/").contains(line))
        stop()
        assertFalse("nor at the second start, when its folder is no longer new", start(dir).at("/").contains(line))
    }

    @Test fun neitherTheMicrosoftStoresPackageNorTheIPhoneAppShowIt() {
        assertFalse(start(older("store"), store = true).at("/").contains(line))
        assertFalse("a start that does not ask for it, as the iPhone app's", start(older("phone"), asks = false).at("/").contains(line))
    }

    @Test fun theSwitchLeavesItOut() {
        val env = ServerEnv(tmp.newFolder("off"), Strings(emptyMap()), "http://localhost")
        IphoneLine.atStart(env, updated = true, on = false)
        assertFalse(IphoneLine.shown(env))
        IphoneLine.atStart(env, updated = true, on = true)
        assertTrue(IphoneLine.shown(env, on = true))
        assertFalse(IphoneLine.shown(env, on = false))
    }
}
