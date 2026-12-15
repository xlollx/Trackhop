package com.xlollx.songport.server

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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** On a shared server each person's statistics are their own runs: their history, in their folder, through their key and their page. */
class StatisticsMultiUserTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var hub: MultiUser
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    @Before fun start() {
        data = tmp.newFolder("data")
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
    }

    @After fun stop() {
        hub.stop()
        LocalKey.reset()
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun get(path: String, cookie: String? = null, auth: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).apply { cookie?.let { header("Cookie", it) }; auth?.let { header("Authorization", it) } }.GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun post(path: String, pairs: List<Pair<String, String>>, cookie: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .apply { cookie?.let { header("Cookie", it) } }
            .POST(HttpRequest.BodyPublishers.ofString(pairs.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun signIn(user: String, password: String): String {
        val r = post("/login", listOf("user" to user, "password" to password, "next" to "/"))
        assertEquals(r.body(), 303, r.statusCode())
        return r.headers().firstValue("Set-Cookie").get().substringBefore(';')
    }

    /** One run of a sync, as its person's Trackhop wrote it. */
    private fun history(person: String, sync: String, name: String, ok: Boolean) {
        val now = System.currentTimeMillis()
        File(data, "users/$person/${RunHistory.FILE}").writeText(
            RunHistory.encode(listOf(RunHistory.Entry("run-$person", sync, name, now - 60_000, now - 50_000, ok, added = 7, sourceTracks = 70, error = if (ok) null else "Refused"))),
        )
    }

    @Test fun eachPersonSeesOnlyTheirOwnRuns() {
        val admin = signIn("admin", "admin-secret")
        for (name in listOf("anna", "bob")) {
            val added = post("/users", listOf("action" to "add", "name" to name, "password" to "$name-password") + Permissions.DEFAULT.map { "perm" to it }, admin)
            assertEquals(added.body(), 200, added.statusCode())
        }
        // Written before their Trackhop first reads it.
        history("anna", "a1", "Anna mix", ok = true)
        history("bob", "b1", "Bob gym", ok = false)
        val anna = "Bearer " + LocalKey.read(File(data, "users/anna"))!!.second
        val bob = "Bearer " + LocalKey.read(File(data, "users/bob"))!!.second
        val adminKey = "Bearer " + LocalKey.read(data)!!.second

        val annaRuns = get("/api/v1/statistics/runs", auth = anna)
        assertEquals(annaRuns.body(), 200, annaRuns.statusCode())
        assertTrue(annaRuns.body(), annaRuns.body().contains("Anna mix") && !annaRuns.body().contains("Bob gym"))
        val bobStats = get("/api/v1/statistics", auth = bob).body()
        assertTrue(bobStats, bobStats.contains("Bob gym") && !bobStats.contains("Anna mix"))
        assertTrue(bobStats, bobStats.contains("\"failing\":[\"b1\"]"))
        // Someone else's sync is no sync of hers.
        assertEquals(404, get("/api/v1/statistics?sync=b1", auth = anna).statusCode())
        assertEquals(200, get("/api/v1/statistics?sync=a1", auth = anna).statusCode())
        // The admin's own Trackhop has neither.
        val adminRuns = get("/api/v1/statistics/runs", auth = adminKey).body()
        assertTrue(adminRuns, adminRuns.contains("\"total\":0"))
        // Her page shows hers only.
        val page = get("/tools/statistics", cookie = signIn("anna", "anna-password"))
        assertEquals(200, page.statusCode())
        assertTrue(page.body().contains("Anna mix"))
        assertFalse(page.body().contains("Bob gym"))
        // And each history stays in its own folder.
        assertFalse(File(data, RunHistory.FILE).readText().contains("mix"))
    }
}
