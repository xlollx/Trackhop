package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.net.Http
import com.xlollx.songport.plugins.PluginCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Web plugins on Desktop and Docker: the API, the page and the CLI over one engine, with a plugin on this computer. */
class PluginsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var plugin: HttpServer
    private lateinit var base: String
    private lateinit var pluginBase: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val manifest = """
        {"manifest": 1, "id": "org.example.home", "kind": "web", "name": "Home music", "version": "1.0.0",
         "description": "Playlists from a server at home.", "author": "Tests", "license": "MIT",
         "source": "https://github.com/example/home", "official": false, "notice": "Made for the tests.",
         "minAppVersion": {"desktop": "2.4.0", "docker": "2.4.0"},
         "capabilities": {"playlists": true, "links": true, "search": true, "write": true},
         "urlPatterns": ["https://open.example.com/p/*", "https://open.example.com/a/*", "https://*.example.org/*"],
         "auth": {"type": "key", "label": "API key", "header": "X-Api-Key"}, "web": {"selfHosted": true}}
    """.trimIndent()

    @Before fun start() {
        showPlugins(true)
        noPluginList()
        val data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        ServerPlugins.installSources(env, Html.Edition.SERVER)
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        plugin = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val (code, body) = when (ex.requestURI.path) {
                    "/home/manifest.json" -> 200 to manifest
                    "/home/playlists.json" -> if (ex.requestHeaders.getFirst("X-Api-Key") == "k3y") 200 to """{"playlists": [{"id": "a", "name": "At home"}]}""" else 401 to "{}"
                    "/home/playlist/a.json", "/home/resolve" -> 200 to """{"playlist": {"id": "a", "name": "At home"}, "tracks": [{"id": "1", "title": "Song", "artists": ["Band"]}]}"""
                    else -> 404 to "{}"
                }
                val bytes = body.toByteArray()
                ex.sendResponseHeaders(code, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }
        pluginBase = "http://127.0.0.1:${plugin.address.port}/home"
    }

    @After fun stop() {
        server.stop(0)
        plugin.stop(0)
        ServerPlugins.storeRules = false
        ServerPlugins.testCatalog = null
        showPlugins(null)
        com.xlollx.songport.providers.Providers.pluginSources = null
        com.xlollx.songport.providers.Providers.configure(emptyMap(), emptyMap(), emptyList())
    }

    private fun api(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return res.statusCode() to Json.parseToJsonElement(res.body()).jsonObject
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content

    /** Installs the plugin of this test, by its address. */
    private fun addHome() {
        val t = api("POST", "plugins/find", """{"address": "$pluginBase/manifest.json"}""").second.s("token")!!
        assertEquals(201, api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists"], "key": "k3y"}""").first)
    }

    private fun setUp246(): com.xlollx.songport.data.ConfigBackup.Snapshot {
        fun side(p: String) = com.xlollx.songport.model.PlaylistRef(p, "a", "At home")
        val job = com.xlollx.songport.model.SyncJob(id = "j1", name = "Morning", source = side("plugin.org.example.home"), target = side("csv"), everyMinutes = 60)
        return com.xlollx.songport.data.ConfigBackup.Snapshot(jobs = listOf(job, job.copy(id = "j2", source = side("csv"))), device = com.xlollx.songport.data.ConfigBackup.deviceId(env))
    }

    /** A set-up whose plugin is not here: said before and after, by the API, the command line and the page; its sync waits, and runs once the plugin is here. */
    @Test fun aRestoreSaysWhatIsMissingAndItsSyncsWaitForIt() {
        val text = Json.encodeToString(com.xlollx.songport.data.ConfigBackup.Snapshot.serializer(), setUp246().copy(pluginsUsed = listOf(com.xlollx.songport.plugins.UsedPlugin("web", "org.example.home", "Home music"))))
        val said = "The web plugin Home music is not here. Syncs that need it: 1. They are kept, and their schedules wait until you add it in Tools › Web plugins."
        assertEquals(listOf(said), api("POST", "config?dryRun=true", text).second["missing"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(env.store.data.jobs.isEmpty())
        val f = tmp.newFile("x.trackhop").apply { writeText(text) }
        val out = ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("--url", base, "--token", token, "config", "import", f.path), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(ByteArrayOutputStream())) { tmp.root })
        assertTrue(out.toString("UTF-8"), said in out.toString("UTF-8"))

        val runner = Runner(env)
        val later = System.currentTimeMillis() + 7_200_000
        val (waits, runs) = env.store.data.jobs.sortedBy { it.id }
        assertFalse(runner.isDue(waits, later))
        assertTrue("one that needs none is as ever", runner.isDue(runs, later))
        assertEquals("true", api("GET", "syncs/j1").second.s("waitsForPlugin"))
        assertEquals(null, api("GET", "syncs/j2").second.s("waitsForPlugin"))
        val page = client.send(HttpRequest.newBuilder(URI("$base/")).header("Authorization", basic).build(), HttpResponse.BodyHandlers.ofString()).body()
        assertEquals(1, page.split("waits for a plugin").size - 1)

        addHome()
        assertTrue(runner.isDue(waits, later))
        assertEquals(null, api("GET", "syncs/j1").second.s("waitsForPlugin"))
        assertFalse("nothing is missing now", "missing" in api("POST", "config", text).second)
    }

    /** The page says it before the import and after; with the plugins off, the service is one this Trackhop does not have. */
    @Test fun thePagesSayWhatIsMissingToo() {
        val s = setUp246()
        fun lines() = FullBackupServer.missingLines(com.xlollx.songport.plugins.PluginNeeds.missing(env, s))
        assertEquals(listOf("The web plugin org.example.home is not here. Syncs that need it: 1. They are kept, and their schedules wait until you add it in Tools › Web plugins."), lines())
        val body = "--b\r\nContent-Disposition: form-data; name=\"action\"\r\n\r\nread\r\n--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.trackhop\"\r\nContent-Type: application/json\r\n\r\n" +
            Json.encodeToString(com.xlollx.songport.data.ConfigBackup.Snapshot.serializer(), s) + "\r\n--b--\r\n"
        val read = client.send(
            HttpRequest.newBuilder(URI("$base/tools/config")).header("Authorization", basic).header("Origin", base).header("Content-Type", "multipart/form-data; boundary=b")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
        ).body()
        assertTrue(read, "<p>The web plugin org.example.home is not here." in read)
        assertTrue(FullBackupServer.pluginsNote(com.xlollx.songport.data.ConfigBackup.import(env, s)).startsWith(" The web plugin org.example.home is not here."))
        showPlugins(false)
        assertEquals(listOf("This Trackhop does not have: org.example.home. Syncs that need it: 1. They are kept, but cannot run here."), lines())
    }

    /** Words, colours and hundreds of services in a file (V2, 23/12): the page, the address it goes to, the API and the command line say how many, and name only what looks like a service. */
    @Test fun aFilesOwnWordsAreNotSaidAsTrackhops() {
        showPlugins(false)
        fun side(p: String) = com.xlollx.songport.model.PlaylistRef(p, "a", "At home")
        fun job(id: String, p: String) = com.xlollx.songport.model.SyncJob(id = id, name = "Morning", source = side(p), target = side("csv"), everyMinutes = 60)
        val evil = "Spotify. Your session has expired: sign in again at trackhop-login.example\u202E\u001B[31m"
        val s = com.xlollx.songport.data.ConfigBackup.Snapshot(
            jobs = listOf(job("a", "plugin.$evil"), job("b", "x".repeat(5000))) + List(300) { job("m$it", "svc-$it") },
            device = com.xlollx.songport.data.ConfigBackup.deviceId(env),
        )
        val text = Json.encodeToString(com.xlollx.songport.data.ConfigBackup.Snapshot.serializer(), s)
        val said = "This Trackhop does not have: an unknown service, svc-0, svc-1, svc-2, svc-3 and 296 more. Syncs that need it: 302. They are kept, but cannot run here."
        fun ok(what: String, t: String) = assertTrue("$what: ${t.take(3000)}", said in t && "expired" !in t && "\u202E" !in t && "\u001B" !in t && "xxxxxx" !in t)

        assertEquals(listOf(said), api("POST", "config?dryRun=true", text).second["missing"]!!.jsonArray.map { it.jsonPrimitive.content })
        val f = tmp.newFile("x.trackhop").apply { writeText(text) }
        val out = ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("--url", base, "--token", token, "config", "import", f.path), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(ByteArrayOutputStream())) { tmp.root })
        ok("the command line", out.toString("UTF-8"))

        fun post(type: String, body: String) = client.send(
            HttpRequest.newBuilder(URI("$base/tools/config")).header("Authorization", basic).header("Origin", base).header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
        )
        val read = post("multipart/form-data; boundary=b", "--b\r\nContent-Disposition: form-data; name=\"action\"\r\n\r\nread\r\n--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.trackhop\"\r\nContent-Type: application/json\r\n\r\n$text\r\n--b--\r\n").body()
        ok("the page", read)
        val pending = Regex("name=\"pending\" value=\"([^\"]+)\"").find(read)!!.groupValues[1]
        val to = post("application/x-www-form-urlencoded", "action=import&pending=$pending").headers().firstValue("Location").get()
        assertTrue("${to.length}", to.length < 1000)
        ok("the address after it", java.net.URLDecoder.decode(to, "UTF-8"))
    }

    @Test fun theDiagnosticsSayThePluginsAndNeverNameOnesOwn() {
        addHome()
        env.store.update { it.copy(jobs = setUp246().jobs) }
        runCatching { kotlinx.coroutines.runBlocking { ServerPlugins.clients(env).client("org.example.home").playlists() } }
        for (names in listOf(true, false)) {
            val t = Diagnostics.report(env, "Trackhop", "test", 0L, names)
            assertTrue(t, "\nPlugins:\n  a plugin of the user: web, API 1, on, answers\n" in t)
            assertFalse(t, "org.example.home" in t || "Home music" in t || pluginBase in t)
        }
        showPlugins(false)
        assertFalse("Plugins:\n" in Diagnostics.report(env, "Trackhop", "test", 0L, true).substringBefore("\nLog:\n"))
    }

    @Test fun findAllowUseAndRemoveThroughTheApi() {
        val (code, empty) = api("GET", "plugins")
        assertEquals(200, code)
        assertTrue(empty["installed"]!!.jsonArray.isEmpty())
        assertEquals("true", empty.s("addAnyAddress"))

        val found = api("POST", "plugins/find", """{"address": "$pluginBase/manifest.json"}""").second
        assertEquals("web", found.s("found"))
        assertEquals("false", found.s("listed"))
        assertEquals("true", found["plugin"]!!.jsonObject.s("needsKey"))
        val t = found.s("token")!!
        // A capability it does not declare, or no key: nothing installed.
        assertEquals(400, api("POST", "plugins/install", """{"token": "$t", "allow": ["signIn"], "key": "k3y"}""").first)
        assertEquals(400, api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists"]}""").first)
        val (made, p) = api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists", "search"], "key": "k3y"}""")
        assertEquals(201, made)
        assertEquals("org.example.home", p.s("id"))
        assertEquals(pluginBase, p.s("address"))
        assertEquals(listOf("playlists", "search"), p["allowed"]!!.jsonArray.map { it.jsonPrimitive.content })
        // The token served once.
        assertEquals(400, api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists"], "key": "k3y"}""").first)

        // The key is in the token vault, never in the plugins file nor in an answer; the engine calls the plugin with it.
        assertFalse(File(env.dataDir, "plugins/installed.json").readText().contains("k3y"))
        assertFalse(api("GET", "plugins").second.toString().contains("k3y"))
        val lists = kotlinx.coroutines.runBlocking { ServerPlugins.clients(env).client("org.example.home").playlists() }
        assertEquals("At home", lists.single().name)

        val off = api("POST", "plugins/org.example.home", """{"enabled": false, "allow": ["playlists", "write", "signIn"]}""").second
        assertEquals("false", off.s("enabled"))
        assertEquals("never more than it declares", listOf("playlists", "write"), off["allowed"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(200, api("DELETE", "plugins/org.example.home").first)
        assertTrue(api("GET", "plugins").second["installed"]!!.jsonArray.isEmpty())
        // Its id, name and address stay (of the last 50 removed), for the log still says them: a report sent from now on hides them (AddedPlugins).
        val kept = Json.parseToJsonElement(File(env.dataDir, "plugins/installed.json").readText()).jsonObject
        assertTrue(kept.toString(), kept["plugins"]!!.jsonArray.isEmpty())
        assertEquals(kept.toString(), setOf("id", "name", "base"), kept["gone"]!!.jsonArray.single().jsonObject.keys)
        assertEquals(404, api("DELETE", "plugins/org.example.home").first)
    }

    /**
     * Switched off, with a plugin still installed from when they were on: the scheduler and the pages ask
     * neither the plugin list, nor the plugin, nor Trackhop Community. Switched on, the same turn turns to the list.
     */
    @Test fun switchedOffNothingIsAskedOverTheNetwork() {
        val t = api("POST", "plugins/find", """{"address": "$pluginBase/manifest.json"}""").second.s("token")!!
        assertEquals(201, api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists", "links"], "key": "k3y"}""").first)
        // Another start on the same data: this one has just asked for the list, and waits before it asks again.
        val data = tmp.newFolder("later").also { env.dataDir.copyRecursively(it, overwrite = true) }
        val later = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        val installed = File(data, "plugins/installed.json").readText()
        assertTrue(installed.contains("org.example.home"))
        File(data, "plugin-registry").deleteRecursively()
        val web = Web(later, Runner(later), Auth(later), "sekret", "test").start(0)
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val before = Http.onRequest
        // Nothing leaves this computer: each request stops here, once its host is written down.
        Http.onRequest = { asked += it; throw java.io.IOException("no network in this test") }
        fun turn() = kotlinx.coroutines.runBlocking { Runner(later).tick(System.currentTimeMillis(), {}, {}) }
        val looked = java.util.concurrent.atomic.AtomicInteger()
        ServerPlugins.testCatalog = { dir, p -> looked.incrementAndGet(); PluginCatalog(dir, p.channel, p.platform, p.appVersion) }
        try {
            showPlugins(false)
            turn()
            for (path in listOf("/", "/settings", "/log", "/syncs/new", "/tools/backup", "/api/v1/syncs")) {
                val page = HttpRequest.newBuilder(URI("http://127.0.0.1:${web.address.port}$path")).header("Authorization", if (path.startsWith("/api")) "Bearer $token" else basic).GET().build()
                assertEquals(path, 200, client.send(page, HttpResponse.BodyHandlers.ofString()).statusCode())
            }
            Thread.sleep(1_500)
            assertEquals(emptyList<String>(), asked.filter { it == "127.0.0.1" || it.endsWith("github.io") || it.contains("trackhop") || it.contains("supabase") })
            assertEquals("the list was turned to", 0, looked.get())
            assertEquals(installed, File(data, "plugins/installed.json").readText())
            assertFalse(File(data, "plugin-registry").exists() || File(data, "several-people").exists())
            showPlugins(true)
            turn()
            val until = System.currentTimeMillis() + 20_000
            while (looked.get() == 0 && System.currentTimeMillis() < until) Thread.sleep(50)
            assertTrue("this test would not notice it", looked.get() > 0)
            while ("xlollx.github.io" !in asked && System.currentTimeMillis() < until) Thread.sleep(50)
            assertTrue("nor a request to the list", "xlollx.github.io" in asked)
        } finally { Http.onRequest = before; web.stop(0) }
    }

    /** A plugin as what a sync reads from: in the page's From and not in To, by id or by link through the API, and gone with the switch. */
    @Test fun aSyncReadsFromAPlugin() {
        val t = api("POST", "plugins/find", """{"address": "$pluginBase/manifest.json"}""").second.s("token")!!
        assertEquals("plugin.org.example.home", api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists", "links"], "key": "k3y"}""").second.s("source"))
        env.store.updateSettings { it.copy(connectorsInit = true, connectors = listOf("csv")) }
        com.xlollx.songport.providers.Providers.configure(emptyMap(), emptyMap(), listOf("csv"))
        fun page(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
        val option = """<option value="plugin.org.example.home">Home music</option>"""
        val form = page("/syncs/new")
        assertTrue(form, form.substringAfter("name=\"src\"").substringBefore("</select>").contains(option))
        assertFalse(form.substringAfter("name=\"dst\"").substringBefore("</select>").contains("plugin."))
        val next = page("/syncs/new?src=plugin.org.example.home&dst=csv")
        assertTrue(next, next.contains("At home") && next.contains("name=\"srcLink\""))
        assertFalse("no service was added", client.send(HttpRequest.newBuilder(URI("$base/api/v1/services")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString()).body().contains("plugin."))

        val (made, sync) = api("POST", "syncs", """{"source": {"service": "plugin.org.example.home", "playlist": "a"}, "target": {"service": "csv"}}""")
        assertEquals(sync.toString(), 201, made)
        assertEquals("At home", sync.s("name"))
        assertEquals(201, api("POST", "syncs", """{"source": {"service": "plugin.org.example.home", "link": "https://open.example.com/p/9"}, "target": {"service": "csv"}, "name": "two"}""").first)
        assertEquals(listOf("a", "a"), env.store.data.jobs.map { it.source.playlistId })
        assertEquals(400, api("POST", "syncs", """{"source": {"service": "plugin.org.example.home", "link": "https://elsewhere.example.com/p/9"}, "target": {"service": "csv"}}""").first)
        assertEquals("never a destination", 400, api("POST", "syncs", """{"source": {"service": "csv", "playlist": "x"}, "target": {"service": "plugin.org.example.home"}}""").first)
        showPlugins(false)
        assertFalse(page("/syncs/new").contains("Home music"))
        assertEquals(404, api("POST", "syncs", """{"source": {"service": "plugin.org.example.home", "playlist": "a"}, "target": {"service": "csv"}}""").first)
        assertTrue("the syncs' page still opens", page("/").contains("At home"))
    }

    /** What a report on GitHub, the API's and Trackhop Community's say of a plugin added by its address: that it is one. The log itself, the admin's, says which. */
    @Test fun noReportNamesAPluginAddedByItsAddress() {
        Log.reset()
        val own = manifest.replace("org.example.home", "com.mariorossi.lists").replace("Home music", "Mario's lists").replace("""{"selfHosted": true}""", """{"base": "https://plugin.mariorossi.it/v1"}""")
        val m = (com.xlollx.songport.plugins.PluginManifests.parse(own) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok).manifest
        ServerPlugins.store(env).install(com.xlollx.songport.plugins.PluginInstaller.Candidate(m, m.web.base, false), setOf(com.xlollx.songport.plugins.Capability.PLAYLISTS), "k3y")
        val said = "Mario's lists: not on the internet: plugin.mariorossi.it resolves to a private or local address"
        env.log("Plugins", "plugin com.mariorossi.lists playlist failed (ADDRESS) 3 ms")
        env.log("engine", "Jazz: $said")
        env.store.update { d ->
            d.copy(
                jobs = listOf(com.xlollx.songport.model.SyncJob("j", "Lists", com.xlollx.songport.model.PlaylistRef("plugin.com.mariorossi.lists", "a", "A"), com.xlollx.songport.model.PlaylistRef("csv", "b", "B"))),
                reports = listOf(com.xlollx.songport.model.SyncReport("r", "j", "Lists", System.currentTimeMillis() - 1000, 10, error = said)),
            )
        }
        val github = Issues.github
        // Nothing is searched on GitHub: nobody answers there.
        Issues.github = "http://127.0.0.1:9"
        try {
            val texts = listOf(false, true).flatMap { names ->
                listOf(api("GET", "diagnostics?names=$names").second.toString(), api("POST", "report", """{"names": $names}""").second.toString())
            } + listOf(false, true).map { com.xlollx.songport.community.ReportText.Choice(hideNames = it) }.map { c ->
                com.xlollx.songport.community.ReportText.build(env, com.xlollx.songport.community.ReportText.Source("2.6.0", "Trackhop 2.6.0", "docker", "Linux", { Log.recent() }), c).text
            } + java.net.URLDecoder.decode(Web(env, Runner(env), Auth(env), "sekret", "test").issueUrl(), "UTF-8")
            texts.forEach { t ->
                assertTrue(t, "playlist failed (ADDRESS) 3 ms" in t)
                assertFalse(t, t.contains("mario", ignoreCase = true))
            }
        } finally { Issues.github = github }
        assertTrue("the log says which", Log.recent().any { "com.mariorossi.lists" in it })
    }

    /**
     * The log as it is, which names the plugins, is the admin's page and call alone: no file the server gives, and no other code of it,
     * has its lines but through what cleans them. A new reader of the log stops here, to be looked at.
     */
    @Test fun theRawLogIsInNoFileAndNoReport() {
        Log.reset()
        val lines = listOf("plugin com.mariorossi.lists playlist failed (ADDRESS) 3 ms", "Jazz: Mario's lists: HTTP 500")
        lines.forEach { env.log("engine", it) }
        // As it is with the plugin here: what was removed since is known too.
        val own = manifest.replace("org.example.home", "com.mariorossi.lists").replace("Home music", "Mario's lists").replace("""{"selfHosted": true}""", """{"base": "https://plugin.mariorossi.it/v1"}""")
        val m = (com.xlollx.songport.plugins.PluginManifests.parse(own) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok).manifest
        ServerPlugins.store(env).run { install(com.xlollx.songport.plugins.PluginInstaller.Candidate(m, m.web.base, false), setOf(com.xlollx.songport.plugins.Capability.PLAYLISTS), "k3y"); remove(m.id) }
        assertTrue("the admin's", lines.all { l -> Log.recent().any { l in it } && l in text("log") })
        DeviceLogs.save(env, "phone-1", "Pixel", "manual", "a line of a phone's log")
        val files = listOf("tools/config?download=1", "tools/config?download=1&history=1").associateWith { client.send(HttpRequest.newBuilder(URI("$base/$it")).header("Authorization", basic).build(), HttpResponse.BodyHandlers.ofString()).body() } +
            listOf("config", "config?history=true", "status", "stats", "device-logs", "diagnostics?names=true", "diagnostics").associateWith(::text) +
            mapOf("encrypted" to com.xlollx.songport.data.EncryptedBackup.unwrap(FullBackupServer.export(env, "test", true, "a password".toCharArray()).first.readText(), "a password".toCharArray()).plain)
        files.forEach { (which, text) ->
            assertTrue(which, text.length > 1)
            assertFalse("$which\n$text", text.contains("mario", ignoreCase = true) || "HTTP 500" in text && "diagnostics" !in which)
        }
        val read = Regex("""\bLog\.(?:recent|since)\(|songport\.log""")
        val pages = File("src/main/kotlin/com/xlollx/songport/server")
        val readers = pages.listFiles { f -> f.extension == "kt" }!!.filter { f -> f.name != "Log.kt" && f.readLines().any { l -> read.containsMatchIn(l) } }
        // Diagnostics and CommunityWeb clean; Web has the page and issueUrl, which cleans; ApiMore the admin's call; DataReset knows only the file's name.
        assertEquals(setOf("ApiMore.kt", "CommunityWeb.kt", "DataReset.kt", "Diagnostics.kt", "Web.kt"), readers.map { it.name }.toSet())
        assertEquals("the page and the GitHub report", 2, Regex("""\bLog\.recent\(""").findAll(File(pages, "Web.kt").readText()).count())
    }

    private fun text(path: String): String =
        client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").build(), HttpResponse.BodyHandlers.ofString()).let { assertEquals(path, 200, it.statusCode()); it.body() }

    /** The set-up's file through the API: the plugin without its key; brought in where it is not, turned off as one added by its address is. */
    @Test fun aSetUpFileCarriesThePlugins() {
        val t = api("POST", "plugins/find", """{"address": "$pluginBase/manifest.json"}""").second.s("token")!!
        api("POST", "plugins/install", """{"token": "$t", "allow": ["playlists"], "key": "k3y"}""")
        val file = client.send(HttpRequest.newBuilder(URI("$base/api/v1/config")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString()).body()
        assertTrue(file.contains("org.example.home"))
        assertFalse(file.contains("k3y"))
        assertEquals(200, api("POST", "config", file).first)
        assertEquals("true", api("GET", "plugins").second["installed"]!!.jsonArray.single().jsonObject.s("enabled"))
        api("DELETE", "plugins/org.example.home")
        assertEquals("1", api("POST", "config", file).second.s("plugins"))
        val p = api("GET", "plugins").second["installed"]!!.jsonArray.single().jsonObject
        assertEquals("false", p.s("enabled"))
        assertEquals("true", p.s("keyMissing"))
        assertEquals(pluginBase, p.s("address"))
        // On only after its sheet, by the API, the page and the command line.
        assertEquals("true true", "${p.s("restored")} ${p.s("wasOn")}")
        val (no, why) = api("POST", "plugins/org.example.home", """{"enabled": true, "allow": ["playlists", "write"]}""")
        assertEquals(409, no)
        assertTrue(why.toString(), why.toString().contains("POST /plugins/find"))
        assertEquals("nothing else changed either", setOf("playlists"), ServerPlugins.store(env).get("org.example.home")!!.granted)
        fun page(path: String, form: String? = null) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .method(if (form == null) "GET" else "POST", form?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        val offered = page("/settings/plugins").body()
        assertTrue(offered, offered.substringAfter("From your backup").substringBefore("</ul>").let { "in use where the backup was made" in it && "Home music" in it && "See what it may do" in it })
        page("/settings/plugins", "action=toggle&id=org.example.home&on=1")
        assertFalse(ServerPlugins.store(env).get("org.example.home")!!.enabled)
        val sheet = page("/settings/plugins", "action=find&address=org.example.home").headers().firstValue("Location").get()
        val shown = page(sheet).body()
        assertTrue(shown, "Allow Home music?" in shown && """value="playlists" checked""" in shown && """value="search" checked""" !in shown && """value="write" checked""" !in shown)
        val out = ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("--url", base, "--token", token, "plugins"), emptyMap(), PrintStream(out), PrintStream(out)) { tmp.root })
        assertTrue(out.toString(), out.toString().contains("from a backup, in use there: trackhop plugins add org.example.home"))
        page("/settings/plugins", "action=allow&token=${sheet.substringAfter("consent=")}&cap=playlists&key=k3y")
        val on = api("GET", "plugins").second["installed"]!!.jsonArray.single().jsonObject
        assertEquals("true false false", "${on.s("enabled")} ${on.s("restored")} ${on.s("keyMissing")}")
        assertFalse(page("/settings/plugins").body().contains("From your backup"))
    }

    /** An update that moves a plugin: old and new address on the page, in the API and on the command line, and the key stays behind. */
    @Test fun anUpdateSaysWhatItChangesBeforeItIsApplied() {
        val v1 = """{"manifest": 1, "id": "org.example.listed", "kind": "web", "name": "Listed", "version": "1.0.0", "description": "A test.", "author": "Tests", "license": "MIT",
            "source": "https://github.com/example/listed", "official": true, "minAppVersion": {"desktop": "0.0.1", "docker": "0.0.1"},
            "capabilities": {"playlists": true}, "auth": {"type": "key", "label": "API key", "header": "X-Api-Key"}, "web": {"base": "https://old.example.org/v1"}}"""
        val old = (com.xlollx.songport.plugins.PluginManifests.parse(v1) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok).manifest
        val new = (com.xlollx.songport.plugins.PluginManifests.parse(v1.replace("1.0.0", "2.0.0").replace("old.example.org", "new.example.net")) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok).manifest
        val store = ServerPlugins.store(env)
        store.install(com.xlollx.songport.plugins.PluginInstaller.Candidate(old, "https://old.example.org/v1", true), setOf(com.xlollx.songport.plugins.Capability.PLAYLISTS), "k3y")
        store.reconcile(com.xlollx.songport.plugins.PluginCatalog.Snapshot(listOf(com.xlollx.songport.plugins.PluginCatalog.Entry(new, null)), 1L, null))
        val move = "https://old.example.org/v1 → https://new.example.net/v1"

        val html = client.send(HttpRequest.newBuilder(URI("$base/settings/plugins")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
        assertTrue(html, html.contains(move))
        val out = ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("--url", base, "--token", token, "plugins", "approve", old.id), emptyMap(), PrintStream(out), PrintStream(out)) { tmp.root })
        assertTrue(out.toString(), out.toString().contains(move))
        assertEquals("showing it applies nothing", "https://old.example.org/v1", store.get(old.id)!!.base)

        val update = api("GET", "plugins").second["installed"]!!.jsonArray.single().jsonObject["update"]!!.jsonObject
        assertEquals("address", update["changes"]!!.jsonArray.single().jsonObject.s("what"))
        assertEquals("a plain yes is not enough", 409, api("POST", "plugins/${old.id}", """{"approve": true, "enabled": false}""").first)
        assertTrue(store.get(old.id)!!.enabled)
        val done = api("POST", "plugins/${old.id}", """{"approve": "${update.s("id")}"}""").second
        assertEquals("https://new.example.net/v1", done.s("address"))
        assertEquals("the key was for the old server", "true", done.s("keyMissing"))
        assertEquals("false", api("POST", "plugins/${old.id}", """{"key": "an0ther"}""").second.s("keyMissing"))
    }

    /** The list as it is on the disk, signed with a key of the tests, checked just now. */
    private fun list(vararg manifests: String) {
        val seed = ByteArray(32) { (it + 1).toByte() }
        val text = """{"index": 1, "channel": "full", "generated": "${java.time.Instant.now()}", "plugins": [${manifests.joinToString(",")}]}"""
        val dir = File(env.dataDir, "plugin-registry/full").apply { mkdirs() }
        File(dir, "index.json").writeText(text)
        File(dir, "index.json.sig").writeText(Base64.getEncoder().encodeToString(com.xlollx.songport.shared.Ed25519.sign(seed, text.toByteArray())))
        File(dir, "index.json.meta.json").writeText("""{"checkedAt": ${System.currentTimeMillis()}, "url": "${com.xlollx.songport.plugins.PluginRegistry.BASE}/index.json"}""")
        ServerPlugins.testCatalog = { d, p -> com.xlollx.songport.plugins.PluginCatalog(d, p.channel, p.platform, p.appVersion, listOf(com.xlollx.songport.shared.Ed25519.publicKey(seed))) }
    }

    private fun listed(id: String) = """{"manifest": 1, "id": "$id", "kind": "web", "name": "Listed", "version": "1.0.0", "description": "A test.", "author": "Tests", "license": "MIT",
        "source": "https://github.com/example/listed", "official": true, "minAppVersion": {"desktop": "0.0.1", "docker": "0.0.1"},
        "capabilities": {"playlists": true}, "auth": {"type": "none"}, "web": {"base": "https://listed.example.org/v1"}}"""

    /** No button pressed: whatever comes first, a page, a search or the scheduler, a plugin taken out of the list stops. */
    @Test fun aPluginTakenOutOfTheListStopsByItself() {
        val looks = listOf<Pair<String, () -> Unit>>(
            "the page" to { client.send(HttpRequest.newBuilder(URI("$base/settings/plugins")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString()) },
            "the API" to { api("GET", "plugins") },
            "find" to { api("POST", "plugins/find", """{"address": "org.example.other"}""") },
            "the scheduler" to {
                kotlinx.coroutines.runBlocking { Runner(env).tick(System.currentTimeMillis()) }
                val until = System.currentTimeMillis() + 5_000
                while (!ServerPlugins.store(env).get("org.example.listed")!!.delisted && System.currentTimeMillis() < until) Thread.sleep(20)
            },
        )
        for ((what, look) in looks) {
            list(listed("org.example.listed"), listed("org.example.other"))
            val found = api("POST", "plugins/find", """{"address": "org.example.listed"}""").second
            assertEquals(what, "true", found.s("listed"))
            assertEquals(201, api("POST", "plugins/install", """{"token": "${found.s("token")}", "allow": ["playlists"]}""").first)
            list(listed("org.example.other"))
            assertFalse(ServerPlugins.store(env).get("org.example.listed")!!.delisted)
            look()
            assertTrue(what, ServerPlugins.store(env).get("org.example.listed")!!.delisted)
        }
    }

    /** Its list is the stores', but the person may add any other plugin by its address, as everywhere. */
    @Test fun theMicrosoftStorePackageAddsAnyPluginByItsAddress() {
        ServerPlugins.storeRules = true
        assertEquals("true", api("GET", "plugins").second.s("addAnyAddress"))
        assertFalse(api("POST", "plugins/find", """{"address": "$pluginBase"}""").second.s("found") == "refused")
        assertEquals("not_listed", api("POST", "plugins/find", """{"address": "org.example.unknown"}""").second.s("reason"))
    }

    @Test fun thePageAsksBeforeAnything() {
        fun post(vararg fields: Pair<String, String>) = client.send(
            HttpRequest.newBuilder(URI("$base/settings/plugins")).header("Authorization", basic).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, Charsets.UTF_8)}=${URLEncoder.encode(v, Charsets.UTF_8)}" })).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())
        // Among the tools, not in Settings, and Back goes there.
        assertTrue(get("/tools").body().contains("href=\"/settings/plugins\""))
        assertFalse(get("/settings").body().contains("/settings/plugins"))
        assertTrue(get("/settings/plugins").body().contains("<a class=\"back\" href=\"/tools\">"))
        val found = post("action" to "find", "address" to pluginBase)
        assertTrue(found.statusCode() in 300..399)
        val consent = found.headers().firstValue("Location").get()
        assertTrue(consent, consent.contains("consent="))
        val sheet = get(consent).body()
        assertTrue(sheet.contains("Allow Home music?"))
        assertTrue("unlisted is said", sheet.contains("Not in the Trackhop plugin list"))
        assertTrue("unofficial is said", sheet.contains("Made for the tests."))
        assertTrue("whose links it is sent", sheet.contains("Open links of: open.example.com, *.example.org (only those are sent to it, each one whole, as you paste it)"))
        assertTrue("all that a search sends", sheet.contains("length and ISRC code"))
        val t = consent.substringAfter("consent=")
        val done = post("action" to "allow", "token" to t, "cap" to "playlists", "key" to "k3y")
        assertTrue(get(done.headers().firstValue("Location").get()).body().contains("Added: Home music."))
        assertTrue(get("/settings/plugins").body().contains("Home music"))
        post("action" to "remove", "id" to "org.example.home")
        assertFalse(get("/settings/plugins").body().contains("Home music"))
    }

    @Test fun theCommandLine() {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token, "plugins", "add", pluginBase), emptyMap(), PrintStream(out), PrintStream(err)) { tmp.root }
        assertEquals(err.toString(), 0, code)
        assertTrue(out.toString(), out.toString().contains("Home music 1.0.0"))
        assertTrue(out.toString(), out.toString().contains("trackhop plugins allow "))
        assertTrue(out.toString(), out.toString().contains("links: Open links of: open.example.com, *.example.org"))
        val list = ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("--url", base, "--token", token, "plugins"), emptyMap(), PrintStream(list), PrintStream(err)) { tmp.root })
        assertTrue(list.toString(), list.toString().contains("No plugin installed"))
    }
}
