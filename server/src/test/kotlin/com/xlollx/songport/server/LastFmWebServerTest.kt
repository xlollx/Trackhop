package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * Last.fm without a working API key on Desktop/Docker (#134): the public pages and the pasted web
 * session are there where the unofficial sources are allowed, and not in the Microsoft Store package
 * (official APIs only). No request leaves the server here. Placeholder cookies only.
 */
class LastFmWebServerTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun reset() = installServerConnectors()

    @Test fun webSessionCardAndItsGating() {
        for (officialOnly in listOf(false, true)) {
            installServerConnectors(officialOnly)
            assertEquals(!officialOnly, LastFmWeb.enabled)
            val env = ServerEnv(tmp.newFolder("lf$officialOnly"), Strings.load(null), "https://songport.example.org")
            env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
            val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
            try {
                val base = "http://127.0.0.1:${server.address.port}"
                val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
                val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
                fun post(path: String, body: String) = client.send(
                    HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
                        .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
                val page = get("/connectors/lastfm").body()
                // The note says Pro is needed now; where the public pages are read, it says so too.
                assertTrue(page.contains("Last.fm Pro"))
                assertEquals("note, officialOnly=$officialOnly", !officialOnly, page.contains("reads your public profile pages instead"))
                assertEquals("card, officialOnly=$officialOnly", !officialOnly, page.contains("Love tracks without an API key"))
                if (officialOnly) continue

                val bad = post("/connectors/lastfm/lastfm-web", "cookies=" + URLEncoder.encode("csrftoken=CSRF-PLACEHOLDER", "UTF-8"))
                assertTrue(bad.headers().firstValue("Location").get().contains("err="))
                assertNull(env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])

                val ok = post("/connectors/lastfm/lastfm-web", "cookies=" + URLEncoder.encode("Cookie: sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER", "UTF-8"))
                assertTrue(ok.headers().firstValue("Location").get().contains("ok="))
                assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER", env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])
                assertTrue(get("/connectors/lastfm").body().contains("Web session saved"))
            } finally {
                server.stop(0)
            }
        }
    }
}
