package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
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
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Tools › API › Recipes and its guide page: every call, option and command in the scripts is a real one. */
class ApiRecipesTest {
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
        File(env.dataDir, "csv").mkdirs()
        File(env.dataDir, "csv/In.csv").writeText("title,artist\nSong,Band\n")
        File(env.dataDir, "csv/Out.csv").writeText("title,artist\n")
    }

    @After fun stop() { server.stop(0) }

    private fun api(method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private class Use(val method: String, val template: String, val query: List<String>, val bodyKeys: List<String>, val line: String)

    /** Every API call a script makes: its method, its path with the ids as {}, its query names and its body's keys. */
    private fun uses(script: String): List<Use> = script.lines().map { it.trim().removePrefix("# or:").trim() }.filter { !it.startsWith("#") && "\$TH" in it }.mapNotNull { line ->
        val url = Regex("""[$]TH(/[^"'\s]*)""").find(line)?.groupValues?.get(1) ?: return@mapNotNull null
        val path = url.substringBefore('?').replace(Regex("""\$\([^)]*\)|\$\{[^}]*\}|\$\w+"""), "{}")
        val query = Regex("""(?:^|&)(\w+)=""").findAll(url.substringAfter('?', "")).map { it.groupValues[1] }.toList()
        val method = Regex("""-X (\w+)""").find(line)?.groupValues?.get(1) ?: Regex("""-Method (\w+)""").find(line)?.groupValues?.get(1)?.uppercase() ?: "GET"
        val keys = when {
            "-d '" in line -> Regex("""\"(\w+)\"\s*:""").findAll(line).map { it.groupValues[1] }.toList()
            "ConvertTo-Json" in line -> Regex("""(\w+)\s*=""").findAll(line.substringAfter("@{").substringBefore("}")).map { it.groupValues[1] }.toList()
            "-Body '" in line -> Regex("""\"(\w+)\"\s*:""").findAll(line).map { it.groupValues[1] }.toList()
            else -> emptyList()
        }
        Use(method, path, query, keys, line)
    }

    private fun scripts(r: ApiRecipes.Recipe) = listOf("bash" to r.bash, "powershell" to r.powershell)

    @Test fun everyCallInTheScriptsIsARealOne() {
        val calls = ApiDocs.CALLS
        for (r in ApiRecipes.RECIPES) for ((lang, script) in scripts(r)) {
            val used = uses(script)
            assertTrue("${r.id} $lang makes no call", used.isNotEmpty())
            for (u in used) {
                val c = calls.firstOrNull { it.method == u.method && it.path.replace(Regex("""\{[^}]*\}"""), "{}") == u.template }
                assertTrue("${r.id} $lang: ${u.method} ${u.template} is not in the API (${u.line})", c != null)
                for (q in u.query) assertTrue("${r.id} $lang: ${u.method} ${u.template} has no ?$q", q in c!!.query)
                for (k in u.bodyKeys) assertTrue("${r.id} $lang: ${u.template} takes no \"$k\"", c!!.body?.contains(k) == true)
            }
        }
        // Both shells do the same calls.
        for (r in ApiRecipes.RECIPES) assertEquals(r.id, uses(r.bash).map { it.method + it.template }, uses(r.powershell).map { it.method + it.template })
    }

    @Test fun everyCommandInTheScriptsIsARealOne() {
        val commands = Cli.COMMANDS.associateBy { it.name }
        for (r in ApiRecipes.RECIPES) {
            val lines = r.cli.lines().map { it.trim().removePrefix("# or:").trim() }.filter { it.startsWith("trackhop ") }
            assertTrue("${r.id} has no command", lines.isNotEmpty())
            for (line in lines) {
                val words = line.removePrefix("trackhop ").substringBefore(" > ").split(' ').filter { it.isNotEmpty() }
                val cmd = commands[words.first()] ?: throw AssertionError("${r.id}: trackhop ${words.first()} is not a command")
                val help = (cmd.usage + cmd.more + cmd.summary).joinToString("\n")
                for (w in words.drop(1)) {
                    if (w.startsWith("--")) {
                        assertTrue("${r.id}: $w is not an option", w in Cli.OPTIONS)
                        assertTrue("${r.id}: trackhop ${cmd.name} does not take $w", w in help)
                    } else if (w in cmd.subs) continue
                }
                // A sub-command (copies show) is one the command names.
                if (cmd.subs.isNotEmpty()) words.getOrNull(1)?.takeIf { !it.startsWith("-") && !it.startsWith("\"") && !it.startsWith("<") && '.' !in it }?.let { assertTrue("${r.id}: ${cmd.name} $it", it in cmd.subs) }
            }
        }
    }

    @Test fun theScriptsWorkAgainstTheRealApi() {
        // The calls with their ids unknown are answered, never "Unknown call" (reset is left alone: it would stop this server).
        for (r in ApiRecipes.RECIPES.filter { it.id != "reset" }) for (u in uses(r.bash)) {
            val path = u.template.removePrefix("/").replace("{}", "nope")
            val a = api(u.method, path + if (u.query.isEmpty()) "" else "?" + u.query.joinToString("&") { "$it=" }, if (u.method == "GET") null else "{}")
            assertFalse("${r.id}: ${u.method} $path: ${a.body()}", a.body().contains("Unknown call"))
        }
        // A real sync through the recipes' calls.
        val made = Json.parseToJsonElement(api("POST", "syncs", """{"source":{"service":"csv","playlist":"In"},"target":{"service":"csv","playlist":"Out"}}""").body()).jsonObject
        val id = made["id"]!!.jsonPrimitive.content
        val list = Json.parseToJsonElement(api("GET", "syncs").body()).jsonArray
        assertEquals(id, list.single { it.jsonObject["target"]!!.jsonObject["service"]!!.jsonPrimitive.content == "csv" }.jsonObject["id"]!!.jsonPrimitive.content)
        val bulk = api("POST", "syncs/bulk", """{"syncs": ["$id"], "ratings": "own"}""")
        assertEquals(bulk.body(), 200, bulk.statusCode())
        // (Ratings are set only where the target takes them: not between two files.)
        assertEquals(1, Json.parseToJsonElement(bulk.body()).jsonObject["syncs"]!!.jsonArray.size)
        val off = api("POST", "syncs/bulk", """{"syncs": ["$id"], "enabled": false}""")
        assertEquals(off.body(), 200, off.statusCode())
        for (p in listOf("syncs/$id/run?retryNotFound=true", "syncs/run?label=Gym", "syncs/run-all", "backup")) assertEquals(p, 200, api("POST", p).statusCode().let { if (it == 202) 200 else it })
        for (p in listOf("matches/export?kind=not_found&to=tidal", "wanted?format=lidarr", "wanted?format=csv&since=7d", "copies", "config")) assertEquals(p, 200, api("GET", p).statusCode())
        assertEquals(200, api("PATCH", "copies", """{"keep": 5}""").statusCode())
    }

    @Test fun thePageShowsEveryRecipeWithTheServersAddress() {
        val page = client.send(HttpRequest.newBuilder(URI("$base/tools/api/recipes")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, page.statusCode())
        val html = page.body()
        for (r in ApiRecipes.RECIPES) assertTrue(r.title, html.contains(Html.h(r.title)) && html.contains("id=\"${r.id}\""))
        assertTrue(html.contains("https://songport.example.org/api/v1"))
        assertFalse(html.contains("{{URL}}") || html.contains("§"))
        assertTrue(html.contains("Invoke-RestMethod") && html.contains("curl -s"))
        // The API page links to it, and it never holds the token.
        val api = client.send(HttpRequest.newBuilder(URI("$base/tools/api")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertTrue(api.body().contains("/tools/api/recipes"))
        assertFalse(html.contains(token))
    }

    @Test fun theGuidePageIsTheSameListAndIsLinkedFromTheIndex() {
        fun guide(name: String) = listOf(File("../docs/guide/$name"), File("docs/guide/$name")).firstOrNull { it.isFile }
        val page = guide("api-recipes.md") ?: return // the guide is not beside the server (a source archive)
        assertEquals("docs/guide/api-recipes.md is made from ApiRecipes.markdown(\"https://your-server\")", ApiRecipes.markdown("https://your-server"), page.readText().replace("\r\n", "\n")) // a Windows checkout has CRLF
        assertTrue(guide("index.md")!!.readText().contains("(api-recipes)"))
    }
}
