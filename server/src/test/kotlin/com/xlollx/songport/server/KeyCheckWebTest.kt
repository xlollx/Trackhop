package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** A service's own key saved from its page: what cannot be the Client ID is said, as the app says it, and nothing is saved. */
class KeyCheckWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        env.store.updateSettings { it.copy(connectors = listOf("spotify", "youtube"), connectorsInit = true) }
    }

    @After fun stop() = server.stop(0)

    /** Saves the form of [service]'s key; where it leads, as words. */
    private fun save(service: String, vararg fields: Pair<String, String>): String {
        val body = fields.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, Charsets.UTF_8) }
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/connectors/$service/settings")).header("Authorization", auth).header("Origin", base)
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return URLDecoder.decode(r.headers().firstValue("Location").orElse(""), Charsets.UTF_8)
    }

    @Test fun aSecretOrAnAddressInTheClientIdsPlaceIsNotSaved() {
        val id = "0123456789abcdef0123456789abcdef"
        assertTrue(save("spotify", "clientId" to " https://developer.spotify.com/dashboard/$id ").contains("ok="))
        assertEquals(id, env.store.data.settings.clientIds["spotify"])
        assertTrue(save("spotify", "clientId" to "https://developer.spotify.com/dashboard").contains("err=" + env.text("key_id_wrong")))
        assertEquals("the one saved stays", id, env.store.data.settings.clientIds["spotify"])

        assertTrue(save("youtube", "clientId" to "GOCSPX-made-up", "clientSecret" to "GOCSPX-made-up").contains("err=" + env.text("key_id_secret")))
        assertEquals(null, env.store.data.settings.clientIds["youtube"])
        assertEquals("nothing half saved", null, env.store.data.settings.clientSecrets["youtube"])

        // An empty field takes the key away, as before.
        save("spotify", "clientId" to "")
        assertEquals(null, env.store.data.settings.clientIds["spotify"])
    }
}
