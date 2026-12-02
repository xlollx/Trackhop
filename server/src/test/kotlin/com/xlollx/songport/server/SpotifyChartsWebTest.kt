package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.providers.SpotifyCharts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Spotify's own charts on the server: only where unofficial routes are allowed, and never turned on without the terms. */
class SpotifyChartsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        val data = tmp.newFolder("data"); File(data, "csv").mkdirs()
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() { server.stop(0); installServerConnectors() }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test fun theServerAndDesktopHaveTheReaderButTheOfficialOnlyPackageHasNot() {
        assertTrue(SpotifyCharts.reader != null)
        installServerConnectors(officialOnly = true)
        assertNull(SpotifyCharts.reader)
        installServerConnectors()
        assertTrue(SpotifyCharts.reader != null)
    }

    @Test fun theChartsPageSaysItNeedsASpotifyAccountAndTurnsNothingOnByItself() {
        assertEquals(303, post("/connectors/add", "service=charts").statusCode())
        val page = get("/connectors/charts").body()
        assertTrue(page, page.contains("charts_spotify_title") && page.contains("charts_spotify_no_account"))
        assertFalse(SpotifyCharts.enabled(env))
    }

    @Test fun turningItOnWithoutAgreeingToTheTermsDoesNothing() {
        post("/connectors/add", "service=charts")
        val r = post("/connectors/charts/spotify-charts", "do=on")
        assertEquals(303, r.statusCode())
        assertTrue(r.headers().firstValue("Location").get().contains("err="))
        assertFalse(SpotifyCharts.enabled(env)); assertFalse(SpotifyCharts.termsAccepted(env))
        post("/connectors/charts/spotify-charts", "do=on&agree=on")
        assertTrue(SpotifyCharts.enabled(env)); assertTrue(SpotifyCharts.termsAccepted(env))
        post("/connectors/charts/spotify-charts", "do=off")
        assertFalse(SpotifyCharts.enabled(env))
    }
}
