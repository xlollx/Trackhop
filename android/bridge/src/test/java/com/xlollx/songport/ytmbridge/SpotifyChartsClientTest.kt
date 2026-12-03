package com.xlollx.songport.ytmbridge

import android.app.Application
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * charts.spotify.com's service as the signed-in web session calls it (shapes of a capture, made-up values):
 * the paths and headers, the first-visit step only when asked for, and nothing beyond the chart aliases and
 * country codes the site knows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SpotifyChartsClientTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var web: SpotifyWebClient

    @Before fun setUp() {
        BridgeMock.start()
        BridgeMock.fixed = { r ->
            when (r.getHeader(BridgeMock.ORIGINAL_HOST)) {
                "open.spotify.com" -> MockResponse().setBody("""<html><script id="session" data-testid="session" type="application/json">
                    {"accessToken":"BQ-web-token","accessTokenExpirationTimestampMs":${System.currentTimeMillis() + 3_600_000},"isAnonymous":false,"clientId":"d8a5ed958d274c2e8ee717e6a4b0971d"}</script>
                    <script>var v="1.2.75.312.g5c3ea2d9";</script></html>""")
                "raw.githubusercontent.com" -> MockResponse().setResponseCode(404)
                else -> null
            }
        }
        app = RuntimeEnvironment.getApplication()
        SpotifyBridge.session.clear(app)
        SpotifyBridge.session.save(app, "sp_dc=dc-cookie; sp_t=device-1; sp_key=k", "spuser")
        SpotifyWebClient.dropPage()
        web = SpotifyWebClient(app)
        web.rememberClientToken("CT-1", System.currentTimeMillis() + 86_400_000)
    }

    @After fun tearDown() { BridgeMock.stop() }

    private fun chartCalls() = BridgeMock.calls.filter { it.getHeader(BridgeMock.ORIGINAL_HOST) == "charts-spotify-com-service.spotify.com" }

    @Test fun theOverviewAndAChartAreAskedAsTheSiteAsksThem() {
        BridgeMock.answer("""{"countryFilters":[{"code":"IT","readableName":"Italy"}],"sections":[]}""")
        BridgeMock.answer("""{"displayChart":{},"entries":[]}""")
        assertTrue(web.chartsOverview("IT").toString().contains("Italy"))
        web.chart("regional-it-daily")
        val (overview, chart) = chartCalls()
        assertEquals("GET", overview.method)
        assertEquals("/auth/v1/overview/IT", overview.requestUrl!!.encodedPath)
        assertEquals("/auth/v0/charts/regional-it-daily/latest", chart.requestUrl!!.encodedPath)
        for (c in listOf(overview, chart)) {
            assertEquals("Bearer BQ-web-token", c.getHeader("Authorization"))
            assertEquals("WebPlayer", c.getHeader("app-platform"))
            assertTrue(!c.getHeader("spotify-app-version").isNullOrBlank())
            // The capture shows these two headers and the bearer, no client token.
            assertNull(c.getHeader("client-token"))
        }
    }

    @Test fun onlyKnownShapesOfCountryAndChartAreSent() {
        for (bad in listOf("it", "ITA", "undefined", "../x", "IT/../GLOBAL")) {
            try { web.chartsOverview(bad); fail(bad) } catch (e: IllegalArgumentException) { }
        }
        for (bad in listOf("", "Regional", "a/b", "a?b", "..", "a b")) {
            try { web.chart(bad); fail(bad) } catch (e: IllegalArgumentException) { }
        }
        assertTrue(chartCalls().isEmpty())
    }

    @Test fun theOnboardingIsOnlyReadUnlessAcceptIsCalled() {
        BridgeMock.answer("{}", 404)
        assertFalse(web.chartsOnboarded())
        BridgeMock.answer("""{"chartsUserType":"x"}""")
        assertTrue(web.chartsOnboarded())
        assertEquals(listOf("GET", "GET"), chartCalls().map { it.method })
        BridgeMock.answer("{}", 500)
        try { web.chartsOnboarded(); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("500")) }
    }

    @Test fun acceptPostsTheSignedTermsOnce() {
        BridgeMock.answer("{}")
        web.chartsAccept()
        val c = chartCalls().single()
        assertEquals("POST", c.method)
        assertEquals("/auth/v0/userprofile/onboarding", c.requestUrl!!.encodedPath)
        val b = parseJson(c.body.clone().readUtf8())
        assertEquals("true", b["termsAndConditionsSigned"].toString())
        assertEquals(SpotifyWebClient.CHARTS_USER_TYPE, b["chartsUserType"].str)
        assertEquals("application/json", c.getHeader("Content-Type")!!.substringBefore(';'))
    }

    @Test fun aRefusedBearerIsRenewedOnceAndASlowDownIsSaid() {
        BridgeMock.answer("{}", 401)
        BridgeMock.answer("""{"entries":[]}""")
        web.chart("viral-it-daily")
        assertEquals(2, chartCalls().size)
        BridgeMock.answer("{}", 429, "Retry-After" to "30")
        try { web.chart("viral-it-daily"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("slow down")) }
        BridgeMock.answer("{}", 404)
        try { web.chart("viral-it-daily"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("404")) }
    }

    @Test fun theBridgeAnswersWithTheRawJsonAndTheOnboardingFlag() {
        BridgeMock.answer("""{"sections":[]}""")
        assertEquals("""{"sections":[]}""", BridgeCore.call(app, "spotify.chartsOverview", "GLOBAL", null).getString("json"))
        BridgeMock.answer("{}", 404)
        assertFalse(BridgeCore.call(app, "spotify.chartsOnboarded", null, null).getBoolean("onboarded", true))
        val bad = BridgeCore.call(app, "spotify.chart", "../nope", null)
        assertTrue(bad.getString("error") != null)
    }
}
