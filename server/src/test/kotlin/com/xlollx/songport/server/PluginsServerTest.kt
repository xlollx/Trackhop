package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.plugins.PluginChannel
import com.xlollx.songport.plugins.PluginRegistry
import com.xlollx.songport.plugins.Plugins
import com.xlollx.songport.plugins.WebPluginProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Ed25519
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Settings › Plugins on Desktop and Docker: the API, the command line and the page, on the docs' sample registry. */
class PluginsServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val seed = ByteArray(32) { (it * 7 + 3).toByte() }
    private val sample = listOf(File("../docs/plugins/index.sample.json"), File("docs/plugins/index.sample.json")).first { it.isFile }.readBytes()

    private fun start(channel: PluginChannel) {
        Plugins.init(
            File(data, "plugins"), channel, "2.4.0",
            PluginRegistry(File(data, "plugins/registry"), listOf(Ed25519.publicKey(seed)), "https://r.example.org/index.json", { url ->
                if (url.endsWith(".sig")) Base64.getEncoder().encode(Ed25519.sign(seed, sample)) else sample
            }),
        )
    }

    @Before fun setUp() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        start(PluginChannel.FULL)
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
        Providers.setPlugins(emptyList())
    }

    private class Answer(val code: Int, val text: String) {
        val obj: JsonObject get() = Json.parseToJsonElement(text).jsonObject
    }

    private fun call(method: String, path: String): Answer {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token")
                .method(method, HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return Answer(res.statusCode(), res.body())
    }

    private class Ran(val code: Int, val out: String, val err: String) {
        override fun toString() = "code $code\nout: $out\nerr: $err"
    }

    private fun cli(vararg args: String): Ran {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return Ran(code, out.toString("UTF-8").replace("\r\n", "\n"), err.toString("UTF-8").replace("\r\n", "\n"))
    }

    private fun states(a: Answer) = a.obj["plugins"]!!.jsonArray.associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["state"]!!.jsonPrimitive.content }

    @Test fun theApiInstallsTurnsOffAndRemoves() {
        assertEquals(emptyMap<String, String>(), states(call("GET", "plugins")))
        val refreshed = call("POST", "plugins/refresh")
        assertEquals(refreshed.text, 200, refreshed.code)
        // Web plugins only: the app plugin of the sample is not listed on a server.
        assertEquals(mapOf("org.example.charts" to "available", "org.example.finder" to "available"), states(refreshed))

        val installed = call("POST", "plugins/org.example.charts")
        assertEquals(installed.text, 201, installed.code)
        val id = WebPluginProvider.serviceIdOf("org.example.charts")
        assertTrue(Providers.byId(id) is WebPluginProvider)
        assertTrue(id in env.store.data.settings.connectors)
        // And it is a service of the API like the others.
        assertTrue(call("GET", "services").text.contains(id))

        assertEquals(200, call("POST", "plugins/org.example.charts/disable").code)
        assertEquals("disabled", states(call("GET", "plugins"))["org.example.charts"])
        assertNull(Providers.byId(id))
        assertEquals(200, call("POST", "plugins/org.example.charts/enable").code)
        assertEquals(200, call("DELETE", "plugins/org.example.charts").code)
        assertNull(Providers.byId(id))
        // Known but not installed: a conflict with its state; unknown: not found.
        assertEquals(409, call("DELETE", "plugins/org.example.charts").code)
        assertEquals(404, call("POST", "plugins/org.example.nothing").code)
        assertEquals(405, call("PUT", "plugins/org.example.charts").code)
    }

    @Test fun theMicrosoftStorePackageListsOnlyOurOwn() = runBlocking {
        start(PluginChannel.OFFICIAL_ONLY)
        Plugins.refresh()
        assertEquals(emptyMap<String, String>(), states(call("GET", "plugins")))
        assertEquals(404, call("POST", "plugins/org.example.charts").code)
    }

    @Test fun theCommandLine() {
        assertEquals(0, cli("plugins", "refresh").code)
        val list = cli("plugins")
        assertEquals(list.toString(), 0, list.code)
        assertTrue(list.out, list.out.contains("org.example.charts  Example Charts 1.0.0  [available]"))
        assertTrue(list.out.contains("charts.example.org"))
        val inst = cli("plugins", "install", "org.example.finder")
        assertEquals(inst.toString(), 0, inst.code)
        assertTrue(inst.out.contains("Installed Example Finder"))
        assertTrue(cli("plugins").out.contains("[installed]"))
        assertEquals(0, cli("plugins", "remove", "org.example.finder").code)
        assertFalse(cli("plugins").out.contains("[installed]"))
        assertEquals(2, cli("plugins", "install").code)
        assertTrue(Cli.COMMANDS.any { it.name == "plugins" })
    }

    @Test fun thePage() {
        runBlocking { Plugins.refresh() }
        val page = client.send(HttpRequest.newBuilder(URI("$base/settings/plugins")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, page.statusCode())
        assertTrue(page.body().contains("Example Charts") && page.body().contains("Talks to charts.example.org only"))
        val form = "action=install&id=org.example.charts"
        val posted = client.send(
            HttpRequest.newBuilder(URI("$base/settings/plugins")).header("Authorization", basic).header("Content-Type", "application/x-www-form-urlencoded")
                .header("Origin", base).POST(HttpRequest.BodyPublishers.ofString(form)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(posted.body(), 303, posted.statusCode())
        assertTrue(Plugins.installed().any { it.id == "org.example.charts" })
        val settings = client.send(HttpRequest.newBuilder(URI("$base/settings")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertTrue(settings.body().contains("/settings/plugins"))
    }

    @Test fun onlyTheAdminChangesThem() {
        runBlocking { Plugins.refresh() }
        val member = ServerEnv(tmp.newFolder("member"), Strings(emptyMap()), "http://127.0.0.1", setOf(Permissions.API))
        val other = Web(member, Runner(member), Auth(member), null, "test").start(0)
        try {
            val t = Api.newToken(member)
            fun call(method: String, path: String) = client.send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:${other.address.port}/api/v1/$path")).header("Authorization", "Bearer $t")
                    .method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, call("GET", "plugins").statusCode())
            assertEquals(403, call("POST", "plugins/org.example.charts").statusCode())
        } finally { other.stop(0) }
    }
}
