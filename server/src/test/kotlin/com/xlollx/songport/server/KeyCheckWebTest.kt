package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.notify.Notify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    private fun save(service: String, vararg fields: Pair<String, String>): String = post("/connectors/$service/settings", *fields)

    private fun post(path: String, vararg fields: Pair<String, String>): String {
        val body = fields.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, Charsets.UTF_8) }
        val r = client.send(
            HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return URLDecoder.decode(r.headers().firstValue("Location").orElse(""), Charsets.UTF_8)
    }

    private fun page(path: String): String =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).build(), HttpResponse.BodyHandlers.ofString()).body()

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

    /** The page never shows a saved secret back, so its empty field is not a wish to remove it. */
    @Test fun anEmptyClientSecretKeepsTheSavedOneAndOnlyTheBoxRemovesIt() {
        fun secret() = env.store.data.settings.clientSecrets["youtube"]
        val id = "1234567890-abc.apps.googleusercontent.com"
        assertFalse("nothing saved: nothing to remove", page("/connectors/youtube").contains("clearsecret"))
        save("youtube", "clientId" to id, "clientSecret" to "made-up-secret")
        assertEquals("made-up-secret", secret())
        page("/connectors/youtube").let {
            assertTrue(it.contains("Client secret (saved, leave empty to keep it)"))
            assertTrue(it.contains("name=\"clearsecret\""))
            assertFalse("never shown back", it.contains("made-up-secret"))
        }
        assertEquals("/connectors/youtube?ok=Saved.", save("youtube", "clientId" to id, "clientSecret" to " "))
        assertEquals("kept", "made-up-secret", secret())
        // Another Client ID: the secret stays and the page says so, since it may belong to the old one.
        assertTrue(save("youtube", "clientId" to "1234567890-def.apps.googleusercontent.com", "clientSecret" to "").contains("The saved Client secret was kept"))
        assertEquals("made-up-secret", secret())
        assertTrue(save("youtube", "clientId" to "", "clientSecret" to "").contains("The Client secret is still saved"))
        assertEquals("made-up-secret", secret())
        // Typed wins over the box.
        save("youtube", "clientId" to id, "clientSecret" to "another", "clearsecret" to "on")
        assertEquals("another", secret())
        assertTrue(save("youtube", "clientId" to id, "clientSecret" to "", "clearsecret" to "on").contains("The Client secret was removed"))
        assertNull(secret())
        assertEquals(id, env.store.data.settings.clientIds["youtube"])
    }

    @Test fun theWebhooksSecretIsSaidToBeSavedAndCanBeRemoved() {
        fun hook(vararg more: Pair<String, String>) = post("/tools/api", "action" to "webhook", "url" to "https://example.org/hook", *more)
        assertFalse(page("/tools/api").contains("clearsecret"))
        hook("secret" to "made-up-secret")
        page("/tools/api").let { assertTrue(it.contains("Secret (saved, leave empty to keep it)")); assertTrue(it.contains("name=\"clearsecret\"")) }
        hook("secret" to "")
        assertTrue(Api.hasSecret(env))
        hook("secret" to "", "clearsecret" to "on")
        assertFalse(Api.hasSecret(env))
        assertEquals("https://example.org/hook", Api.webhook(env))
    }

    /** A key goes to its own service only: with another one chosen it is not kept, and the page says so. */
    @Test fun theAiKeyOfAnotherServiceIsNotDroppedInSilence() {
        post("/tools/ai", "action" to "settings", "vendor" to "GROQ", "key" to "made-up-key")
        assertEquals("/tools/ai?ok=Saved.", post("/tools/ai", "action" to "settings", "vendor" to "GROQ", "key" to ""))
        assertEquals("made-up-key", AiClient.config(env)!!.apiKey)
        val said = post("/tools/ai", "action" to "settings", "vendor" to "OPENROUTER", "key" to "")
        assertEquals("", AiClient.config(env)!!.apiKey)
        assertTrue(said, said.contains("The key saved for ${AiClient.Vendor.GROQ.label} was not kept"))
    }

    /** Nor does it follow a changed address: the key would go to whoever answers there. */
    @Test fun theAiKeyDoesNotFollowAChangedAddress() {
        fun save(base: String, key: String = "") = post("/tools/ai", "action" to "settings", "vendor" to "CUSTOM", "base" to base, "key" to key)
        save("https://ai.example.org/v1", "made-up-key")
        assertEquals("/tools/ai?ok=Saved.", save("https://ai.example.org/v2"))
        assertEquals("made-up-key", AiClient.config(env)!!.apiKey)
        val said = save("https://other.example.org/v1")
        assertEquals("", AiClient.config(env)!!.apiKey)
        assertTrue(said, said.contains("The address changed, so the saved key was not kept"))
        assertEquals("/tools/ai?ok=Saved.", save("https://third.example.org/v1", "another-made-up-key"))
        assertEquals("another-made-up-key", AiClient.config(env)!!.apiKey)
    }

    /** The same for a notification channel moved to another address. */
    @Test fun aChannelsSecretIsNotDroppedInSilence() {
        fun save(url: String, token: String, id: String = "") = post("/settings/notifications", "action" to "save", "kind" to "ntfy", "id" to id, "name" to "Phone", "enabled" to "on",
            "f_server" to url, "f_topic" to "trackhop", "f_token" to token)
        save("https://ntfy.example.org", "made-up-token")
        val c = Notify.channels(env).single()
        assertFalse(save("https://ntfy.example.org", "", c.id).contains("not kept"))
        assertEquals("made-up-token", Notify.channel(env, c.id)!!.value("token"))
        val said = save("https://other.example.org", "", c.id)
        assertEquals("", Notify.channel(env, c.id)!!.value("token"))
        assertTrue(said, said.contains("was not kept"))
    }
}
