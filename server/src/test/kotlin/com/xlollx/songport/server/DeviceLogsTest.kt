package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** POST /api/v1/device-logs and Tools › Device logs: the app's logs, kept per device, with a size limit and retention. */
class DeviceLogsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() = server.stop(0)

    private fun call(path: String, method: String, body: String?, bearer: String? = token) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).apply { if (bearer != null) header("Authorization", "Bearer $bearer") }
            .method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun page(path: String, form: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .method(if (form == null) "GET" else "POST", if (form == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(form)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun send(device: String, log: String, name: String? = "Pixel 8", trigger: String = "manual") = call("/api/v1/device-logs", "POST",
        """{"device":"$device",${name?.let { "\"name\":\"$it\"," } ?: ""}"trigger":"$trigger","log":${kotlinx.serialization.json.JsonPrimitive(log)}}""")

    private val day = 86_400_000L

    @Test fun needsTheToken() {
        assertEquals(401, call("/api/v1/device-logs", "POST", """{"device":"a","log":"x"}""", bearer = null).statusCode())
        assertEquals(401, call("/api/v1/device-logs", "POST", """{"device":"a","log":"x"}""", bearer = "th_wrong").statusCode())
        assertEquals(401, call("/api/v1/device-logs", "GET", null, bearer = null).statusCode())
        assertTrue(DeviceLogs.devices(env).isEmpty())
    }

    @Test fun aSentLogIsKeptAndRead() {
        val r = send("abcd1234", "Trackhop 2.2\nLog:\n  [engine] hello", trigger = "failed-sync")
        assertEquals(r.body(), 200, r.statusCode())
        val list = call("/api/v1/device-logs", "GET", null).body()
        assertTrue(list, list.contains("\"device\":\"abcd1234\"") && list.contains("\"name\":\"Pixel 8\"") && list.contains("\"count\":1") && list.contains("\"days\":14"))
        val one = call("/api/v1/device-logs/abcd1234", "GET", null).body()
        assertTrue(one, one.contains("\"trigger\":\"failed-sync\""))
        val at = Regex("\"at\":(\\d+)").find(one)!!.groupValues[1]
        assertEquals("Trackhop 2.2\nLog:\n  [engine] hello", call("/api/v1/device-logs/abcd1234?at=$at", "GET", null).body())
        assertEquals(404, call("/api/v1/device-logs/nobody", "GET", null).statusCode())
    }

    @Test fun badRequestsAreRefused() {
        assertEquals(400, call("/api/v1/device-logs", "POST", "not json").statusCode())
        assertEquals(400, call("/api/v1/device-logs", "POST", """{"log":"x"}""").statusCode())
        assertEquals(400, call("/api/v1/device-logs", "POST", """{"device":"a"}""").statusCode())
        assertTrue(DeviceLogs.devices(env).isEmpty())
    }

    @Test fun aLogOverTheLimitIsRefused() {
        assertEquals(200, send("a", "x".repeat(DeviceLogs.MAX_BYTES)).statusCode())
        assertEquals(413, send("b", "x".repeat(DeviceLogs.MAX_BYTES + 1)).statusCode())
        assertEquals(413, call("/api/v1/device-logs", "POST", """{"device":"c","log":"${"x".repeat(DeviceLogs.MAX_BYTES + 30_000)}"}""").statusCode())
        assertEquals(listOf("a"), DeviceLogs.devices(env).map { it.id })
    }

    @Test fun eachDeviceHasItsOwnLogsAndName() {
        send("phone-a", "from a", name = "Pixel 8"); send("tablet-b", "from b", name = "Tab S9"); send("phone-a", "from a again", name = "Renamed by the app")
        val devices = DeviceLogs.devices(env)
        assertEquals(setOf("phone-a", "tablet-b"), devices.map { it.id }.toSet())
        assertEquals(2, devices.first { it.id == "phone-a" }.entries.size)
        // The name given first stays (the person may have renamed it on the page).
        assertEquals("Pixel 8", devices.first { it.id == "phone-a" }.name)
        assertEquals("Tab S9", devices.first { it.id == "tablet-b" }.name)
        // A device id is only letters, digits and dashes: no path out of the folder.
        assertEquals(200, send("../../etc/x", "sneaky").statusCode())
        assertTrue(File(env.dataDir, "device-logs").listFiles()!!.all { it.name.matches(Regex("[a-z0-9-]+")) })
    }

    @Test fun retentionDropsWhatIsOlderThanTheDaysChosen() {
        val now = System.currentTimeMillis()
        DeviceLogs.save(env, "old", "Old", "manual", "ancient", now - 20 * day)
        DeviceLogs.save(env, "old", null, "manual", "recent", now - 2 * day)
        DeviceLogs.save(env, "gone", "Gone", "manual", "ancient", now - 30 * day)
        // The default is 14 days: saving prunes (and the server's own clock does at each look).
        DeviceLogs.prune(env)
        assertEquals(listOf("old"), DeviceLogs.devices(env).map { it.id })
        assertEquals(listOf("recent"), DeviceLogs.devices(env).single().entries.map { it.file.readText() })
        // A shorter span, set on the page, takes effect at once.
        val r = page("/tools/devicelogs", "action=retention&days=1")
        assertEquals(303, r.statusCode())
        assertEquals(1, env.store.data.settings.deviceLogDays)
        assertTrue(DeviceLogs.devices(env).isEmpty())
        assertTrue(File(env.dataDir, "device-logs").listFiles()!!.isEmpty())
        assertEquals(303, page("/tools/devicelogs", "action=retention&days=0").statusCode())
        assertEquals(1, env.store.data.settings.deviceLogDays)
    }

    @Test fun aDeviceKeepsOnlyItsLastLogs() {
        val now = System.currentTimeMillis()
        for (i in 0 until DeviceLogs.KEEP_PER_DEVICE + 5) DeviceLogs.save(env, "d", "D", "manual", "log $i", now - (DeviceLogs.KEEP_PER_DEVICE + 5 - i) * 1000L)
        val d = DeviceLogs.devices(env).single()
        assertEquals(DeviceLogs.KEEP_PER_DEVICE, d.entries.size)
        assertEquals("log ${DeviceLogs.KEEP_PER_DEVICE + 4}", d.entries.first().file.readText())
    }

    @Test fun deleteOneLogOrAllOfADevice() {
        send("d", "one"); Thread.sleep(3); send("d", "two")
        val at = DeviceLogs.devices(env).single().entries.last().at
        assertEquals("""{"deleted":1}""", call("/api/v1/device-logs/d?at=$at", "DELETE", null).body())
        assertEquals(1, DeviceLogs.devices(env).single().entries.size)
        assertEquals("""{"deleted":1}""", call("/api/v1/device-logs/d", "DELETE", null).body())
        assertTrue(DeviceLogs.devices(env).isEmpty())
        assertEquals(404, call("/api/v1/device-logs/d", "DELETE", null).statusCode())
        assertEquals(401, call("/api/v1/device-logs/d", "DELETE", null, bearer = null).statusCode())
    }

    @Test fun thePageShowsDevicesLogsAndDownloads() {
        assertTrue(page("/tools/devicelogs").body().contains("No device has sent its log yet"))
        send("abcd1234", "secret-free <b>report</b>", name = "Pixel 8")
        val p = page("/tools/devicelogs")
        assertEquals(200, p.statusCode())
        assertTrue(p.body(), p.body().contains("Pixel 8") && p.body().contains("abcd1234") && p.body().contains("Keep for"))
        val at = DeviceLogs.devices(env).single().entries.single().at
        val view = page("/tools/devicelogs?device=abcd1234&at=$at").body()
        assertTrue(view, view.contains("secret-free &lt;b&gt;report&lt;/b&gt;"))
        val dl = page("/tools/devicelogs?device=abcd1234&at=$at&download=1")
        assertTrue(dl.headers().firstValue("Content-Disposition").orElse(""), dl.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment"))
        assertEquals("secret-free <b>report</b>", dl.body())
        assertEquals(303, page("/tools/devicelogs", "action=rename&device=abcd1234&name=Kitchen+phone").statusCode())
        assertEquals("Kitchen phone", DeviceLogs.devices(env).single().name)
        assertEquals(303, page("/tools/devicelogs", "action=delete&device=abcd1234").statusCode())
        assertFalse(DeviceLogs.devices(env).isNotEmpty())
    }

    @Test fun theCallsAreDocumented() {
        val paths = ApiDocs.CALLS.map { it.method to it.path }
        assertTrue(paths.containsAll(listOf("POST" to "/device-logs", "GET" to "/device-logs", "GET" to "/device-logs/{device}", "DELETE" to "/device-logs/{device}")))
    }
}
