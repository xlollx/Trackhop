package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.util.Base64

/** Several people on one server, through a real one on a free port: signing in, each one's own Trackhop, the admin's page, the API. */
class MultiUserTest {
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
        // Each person's Trackhop has its own classes and texts, 6 MB: for the product's two minutes after a stop they filled the suite's memory.
        hub.unloadAfterMs = 300
        hub.stop()
        LocalKey.reset()
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun get(path: String, cookie: String? = null, vararg headers: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).apply { cookie?.let { header("Cookie", it) }; if (headers.isNotEmpty()) headers(*headers) }.GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun post(path: String, form: Map<String, String>, cookie: String? = null, origin: Boolean = true, from: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/x-www-form-urlencoded")
            .apply { cookie?.let { header("Cookie", it) }; if (origin) header("Origin", base); from?.let { header("X-Forwarded-For", it) } }
            .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** Signs in and returns the session cookie ("name=value"). */
    private fun signIn(user: String, password: String): String {
        val r = post("/login", mapOf("user" to user, "password" to password, "next" to "/"))
        assertEquals(r.body(), 303, r.statusCode())
        return r.headers().firstValue("Set-Cookie").get().substringBefore(';')
    }

    @Test fun signingInComesFirst() {
        val home = get("/")
        assertEquals(303, home.statusCode())
        assertEquals("/login", home.headers().firstValue("Location").get())
        assertEquals("/login?next=${enc("/tools")}", get("/tools").headers().firstValue("Location").get())
        assertEquals(200, get("/login").statusCode())
        assertEquals(200, get("/health").statusCode())
        assertEquals(200, get("/manifest.webmanifest").statusCode())
        assertEquals(401, post("/login", mapOf("user" to "admin", "password" to "wrong")).statusCode())
        assertEquals(401, post("/login", mapOf("user" to "nobody", "password" to "admin-secret")).statusCode())
        // A sign-in posted from another site is refused.
        assertEquals(403, post("/login", mapOf("user" to "admin", "password" to "admin-secret"), origin = false).let {
            client.send(HttpRequest.newBuilder(URI("$base/login")).header("Origin", "https://evil.example").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("user=admin&password=admin-secret")).build(), HttpResponse.BodyHandlers.ofString())
        }.statusCode())
        // The same in a browser, which is told why; nobody is signed in.
        val told = client.send(HttpRequest.newBuilder(URI("$base/login")).header("Origin", "https://music.example.org").header("Accept", "text/html").header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("user=admin&password=admin-secret")).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(403, told.statusCode())
        assertTrue(told.body(), "SONGPORT_URL=https://music.example.org" in told.body() && "admin-secret" !in told.body())
        assertFalse(told.headers().firstValue("Set-Cookie").isPresent)
        val admin = signIn("Admin", "admin-secret")
        // Then the welcome of a new Trackhop, once.
        assertTrue("class=\"wlc\"" in get("/", admin).body() && "class=\"wlc\"" !in get("/login").body())
        assertEquals("/", post("/welcome", mapOf("action" to "done"), admin).headers().firstValue("Location").get())
        val page = get("/", admin)
        assertEquals(200, page.statusCode())
        assertTrue(page.body().contains("href=\"/users\""))
        // Only a path of this server after signing in.
        val away = post("/login", mapOf("user" to "admin", "password" to "admin-secret", "next" to "//evil.example/"))
        assertEquals("/", away.headers().firstValue("Location").get())
    }

    /** The pages before the sign-in wear what the admin chose for this server, and ask for the same things in the same form as ever. */
    @Test fun theSignInPageIsInTheServersOwnLook() {
        assertTrue("data-style=\"vinyl\"" in get("/login").body())
        val admin = signIn("admin", "admin-secret")
        assertEquals(303, post("/settings", mapOf("action" to "theme", "theme" to "dark"), admin).statusCode())
        assertEquals(303, post("/settings", mapOf("action" to "style", "style" to "walnut", "texture" to "on"), admin).statusCode())
        val made = postPairs("/users", listOf("action" to "add", "name" to "Bea", "how" to "invite"), admin).body()
        val invite = Regex("value=\"[^\"]*(/invite/[A-Za-z0-9_-]+)\"").find(made)!!.groupValues[1]
        val wrong = post("/login", mapOf("user" to "x", "password" to "y", "next" to "/tools")).body()
        for ((what, page) in mapOf("sign-in" to get("/login?next=${enc("/tools")}").body(), "refused" to wrong, "invitation" to get(invite).body(), "no invitation" to get("/invite/none").body())) {
            assertTrue("$what: $page", "data-theme=\"dark\"" in page && "data-style=\"walnut\"" in page && "<body class=\"bare door\">" in page)
            assertFalse("$what: nothing to go to yet", "href=\"/tools\"" in page)
        }
        val form = Regex("<form method=\"post\" action=\"/login\".*?</form>", RegexOption.DOT_MATCHES_ALL).find(wrong)!!.value
        assertEquals(listOf("next", "user", "password"), Regex(" name=\"([^\"]+)\"").findAll(form).map { it.groupValues[1] }.toList())
        assertTrue(form, "value=\"/tools\"" in form && "autocomplete=\"username\"" in form && "autocomplete=\"current-password\"" in form)
        assertTrue("body.door" in get("/style.css").body())
    }

    @Test fun wrongPasswordsBehindAProxyMakeOnlyTheGuessingClientWait() {
        // Every request comes from the proxy (loopback here); the client it names is who waits.
        repeat(LoginLimit.FREE) { assertEquals(401, post("/login", mapOf("user" to "admin", "password" to "guess$it"), from = "203.0.113.7").statusCode()) }
        val refused = post("/login", mapOf("user" to "admin", "password" to "admin-secret"), from = "203.0.113.7")
        assertEquals(429, refused.statusCode())
        assertTrue(refused.headers().firstValue("Retry-After").isPresent)
        // The owner, elsewhere, signs in; with a password in the request too.
        assertEquals(303, post("/login", mapOf("user" to "admin", "password" to "admin-secret"), from = "198.51.100.2").statusCode())
        val basic = "Basic " + Base64.getEncoder().encodeToString("admin:admin-secret".toByteArray())
        assertEquals(200, get("/", null, "Authorization", basic, "X-Forwarded-For", "198.51.100.2").statusCode())
    }

    @Test fun aTypedNameThatIsNoUserNameNeverReachesTheReport() {
        val since = System.currentTimeMillis() - 1000
        // A password typed in the name box.
        assertEquals(401, post("/login", mapOf("user" to "Hunter2 Secret!", "password" to "x")).statusCode())
        assertEquals(401, post("/login", mapOf("user" to "nobody", "password" to "x")).statusCode())
        val report = Diagnostics.report(ServerEnv(tmp.newFolder("diag"), Strings(emptyMap()), "https://songport.example.org"), "Trackhop server", "2.1.0", since, names = true)
        assertFalse(report, report.contains("hunter2", ignoreCase = true))
        assertTrue(report, report.contains("wrong password for (not a user name)"))
        assertTrue(report, report.contains("wrong password for \"nobody\""))
    }

    /** Trackhop Community asks: with only the admin the log is one person's; from the first person added it is not, nor for a day after the last one goes. */
    private fun oneMorePersonIsNoticed() {
        val env = ServerEnv(data, Strings(emptyMap()), base)
        assertTrue(ServerCommunity.alone(env))
        val admin = signIn("admin", "admin-secret")
        post("/users", mapOf("action" to "add", "name" to "anna", "password" to "anna-password"), admin)
        assertFalse(ServerCommunity.alone(env))
        post("/users", mapOf("action" to "remove", "name" to "anna"), admin)
        assertFalse(ServerCommunity.alone(env))
        assertTrue(ServerCommunity.alone(env, System.currentTimeMillis() + 25 * 3_600_000L))
    }

    @Test fun oneMorePersonIsNoticedAndRemembered() {
        showPlugins(true)
        noPluginList()
        try { oneMorePersonIsNoticed(); assertTrue(File(data, "several-people").exists()) } finally { showPlugins(null); ServerPlugins.testCatalog = null }
    }

    /** The same answers, and nothing of it in the data folder. */
    @Test fun withPluginsOffNothingIsWrittenAboutHowManyPeopleThereAre() {
        showPlugins(false)
        try { oneMorePersonIsNoticed() } finally { showPlugins(null) }
        assertFalse(File(data, "several-people").exists())
        assertFalse(File(data, "plugins").exists() || File(data, "plugin-registry").exists())
    }

    /** Nor is it looked at: neither for a line of the admin's log nor when a Trackhop starts. */
    @Test fun withPluginsOffNobodyAsksHowManyPeopleThereAre() {
        val asked = java.util.concurrent.atomic.AtomicInteger()
        showPlugins(false)
        MultiUser.others = MultiUser.others!!.first to { asked.incrementAndGet(); true }
        assertEquals(401, post("/login", mapOf("user" to "nobody", "password" to "x")).statusCode())
        val app = launch(Config(mapOf("SONGPORT_DATA" to tmp.newFolder("alone").path, "SONGPORT_PORT" to "0")), Html.Edition.SERVER)
        val others = MultiUser.others
        MultiUser.others = app.env.dataDir to { asked.incrementAndGet(); true }
        try { app.started(false, 0) } finally { app.stop(); showPlugins(null) }
        assertEquals(0, asked.get())
        MultiUser.others = others
        showPlugins(true)
        try { assertEquals(401, post("/login", mapOf("user" to "nobody", "password" to "x")).statusCode()) } finally { showPlugins(null) }
        assertTrue("with them on it is", asked.get() > 0)
    }

    @Test fun eachPersonHasTheirOwnTrackhop() {
        val admin = signIn("admin", "admin-secret")
        assertTrue(post("/users", mapOf("action" to "add", "name" to "Anna", "password" to "short"), admin).body().contains("at least"))
        assertTrue(post("/users", mapOf("action" to "add", "name" to "../x", "password" to "long enough"), admin).body().contains("lowercase letters"))
        val added = postPairs("/users", listOf("action" to "add", "name" to "Anna", "password" to "anna-password") + Permissions.DEFAULT.map { "perm" to it }, admin)
        assertTrue(added.body(), added.body().contains("Added anna"))
        assertTrue(File(data, "users/anna").isDirectory)

        val anna = signIn("anna", "anna-password")
        // The welcome is each person's own: the admin's is still to be answered when Anna ends hers.
        assertTrue("class=\"wlc\"" in get("/", anna).body())
        post("/welcome", mapOf("action" to "done"), anna)
        assertTrue("class=\"wlc\"" in get("/", admin).body())
        val home = get("/", anna)
        assertEquals(200, home.statusCode())
        assertTrue(home.body().contains("anna"))
        assertFalse(home.body().contains("href=\"/users\""))
        // Her log is her engine's own: her data folder, not the admin's.
        val log = get("/log", anna).body()
        assertTrue(log, log.contains(File(data, "users/anna").path))
        assertFalse(get("/log", admin).body().contains(File(data, "users/anna").path))
        // The admin's page is the admin's only.
        assertEquals(404, get("/users", anna).statusCode())
        // Scripts may still send the user name and password with each request.
        val basic = "Basic " + Base64.getEncoder().encodeToString("anna:anna-password".toByteArray())
        assertEquals(200, get("/", null, "Authorization", basic).statusCode())

        // The command line's key: each person's Trackhop leaves its own in their folder, and the API answers as them.
        val annaKey = LocalKeyFile(File(data, "users/anna"))
        val adminKey = LocalKeyFile(data)
        assertNotNull(annaKey); assertNotNull(adminKey)
        assertTrue(annaKey != adminKey)
        assertEquals(200, get("/api/v1/status", null, "Authorization", "Bearer $annaKey").statusCode())
        assertEquals(200, get("/api/v1/status", null, "Authorization", "Bearer $adminKey").statusCode())
        // Nobody's key: the admin's Trackhop answers, its API being off.
        assertEquals(403, get("/api/v1/status", null, "Authorization", "Bearer nope").statusCode())

        // Her own password change signs her other devices out.
        val other = signIn("anna", "anna-password")
        val changed = post("/account", mapOf("current" to "anna-password", "new" to "anna-new-pass", "repeat" to "anna-new-pass"), anna)
        assertTrue(changed.body(), changed.body().contains("Password changed"))
        assertEquals(200, get("/", anna).statusCode())
        assertEquals(303, get("/", other).statusCode())

        // Removed: signed out, her Trackhop stopped, her data kept aside.
        assertTrue(post("/users", mapOf("action" to "remove", "name" to "anna"), admin).body().contains("Removed anna"))
        assertEquals(303, get("/", anna).statusCode())
        assertFalse(File(data, "users/anna").exists())
        assertTrue(File(data, "users-removed").listFiles()!!.any { it.name.startsWith("anna-") })
    }

    @Test fun anInvitationLinkLetsSomeoneChooseTheirPassword() {
        val admin = signIn("admin", "admin-secret")
        val made = postPairs("/users", listOf("action" to "add", "name" to "Bea", "how" to "invite", "perm" to Permissions.RADIO), admin).body()
        assertTrue(made, made.contains("Invitation for bea"))
        val link = Regex("value=\"[^\"]*(/invite/[A-Za-z0-9_-]+)\"").find(made)!!.groupValues[1]
        // Only the link's hash is kept, and the name is not a user yet.
        assertFalse(File(data, "invites.json").readText().contains(link.substringAfterLast('/')))
        assertEquals(401, post("/login", mapOf("user" to "bea", "password" to "whatever1")).statusCode())
        assertTrue(get("/users", admin).body().contains("invited"))

        val page = get(link)
        assertEquals(200, page.statusCode())
        assertTrue(page.body().contains("admin invited you"))
        assertTrue(post(link, mapOf("password" to "bea-password", "repeat" to "other-pass")).body().contains("different"))
        assertEquals(403, client.send(HttpRequest.newBuilder(URI("$base$link")).header("Origin", "https://evil.example").header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("password=bea-password&repeat=bea-password")).build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        val joined = post(link, mapOf("password" to "bea-password", "repeat" to "bea-password"))
        assertEquals(joined.body(), 303, joined.statusCode())
        val bea = joined.headers().firstValue("Set-Cookie").get().substringBefore(';')
        assertEquals(200, get("/", bea).statusCode())
        // What the admin ticked on the invitation.
        assertTrue(File(data, "users.json").readText().contains("\"permissions\":\"radio\""))
        assertTrue(get("/account", bea).body().contains("Signed in as <b>bea</b>"))
        signIn("bea", "bea-password")
        // A link works once.
        assertEquals(404, get(link).statusCode())
        assertEquals(404, post(link, mapOf("password" to "x-password", "repeat" to "x-password")).statusCode())
        assertTrue(File(data, "users/bea").isDirectory)
    }

    @Test fun aNewLinkOrACancelEndsTheOldOne() {
        val admin = signIn("admin", "admin-secret")
        fun linkIn(body: String) = Regex("value=\"[^\"]*(/invite/[A-Za-z0-9_-]+)\"").find(body)!!.groupValues[1]
        val first = linkIn(post("/users", mapOf("action" to "add", "name" to "cid", "how" to "invite"), admin).body())
        val second = linkIn(post("/users", mapOf("action" to "renew", "name" to "cid"), admin).body())
        assertEquals(404, get(first).statusCode())
        assertEquals(200, get(second).statusCode())
        assertTrue(post("/users", mapOf("action" to "cancel", "name" to "cid"), admin).body().contains("no longer works"))
        assertEquals(404, get(second).statusCode())
        assertEquals(404, get("/invite/made-up").statusCode())
        // Adding with a password instead ends the invitation too.
        val third = linkIn(post("/users", mapOf("action" to "add", "name" to "dee", "how" to "invite"), admin).body())
        assertTrue(post("/users", mapOf("action" to "add", "name" to "dee", "how" to "password", "password" to "dee-password"), admin).body().contains("Added dee"))
        assertEquals(404, get(third).statusCode())
    }

    @Test fun songportUserNamesTheAdmin() {
        val admin = signIn("admin", "admin-secret")
        post("/users", mapOf("action" to "add", "name" to "taken", "password" to "taken-password"), admin)
        hub.stop()
        LocalKey.reset()
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true", "SONGPORT_USER" to "Lorenzo")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        // The old name signs in no more, nor do its sessions; the new one is the admin.
        assertEquals(303, get("/", admin).statusCode())
        assertEquals(401, post("/login", mapOf("user" to "admin", "password" to "admin-secret")).statusCode())
        val lorenzo = signIn("lorenzo", "admin-secret")
        val users = get("/users", lorenzo)
        assertEquals(200, users.statusCode())
        assertTrue(users.body().contains("<b>lorenzo</b> keeps"))
        assertTrue(post("/users", mapOf("action" to "add", "name" to "lorenzo", "password" to "whatever-pw"), lorenzo).body().contains("is taken"))
        // Someone else's name cannot become the admin's.
        hub.stop()
        LocalKey.reset()
        val clash = env + ("SONGPORT_USER" to "taken")
        hub = MultiUser.serve(Config(clash), clash)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        signIn("admin", "admin-secret")
        signIn("taken", "taken-password")
    }

        private fun postPairs(path: String, pairs: List<Pair<String, String>>, cookie: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/x-www-form-urlencoded").header("Cookie", cookie).header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString(pairs.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test fun eachPersonsAccountsStayTheirs() {
        val admin = signIn("admin", "admin-secret")
        postPairs("/users", listOf("action" to "add", "name" to "anna", "password" to "anna-password") + Permissions.DEFAULT.map { "perm" to it }, admin)
        val anna = signIn("anna", "anna-password")
        // The admin: two Jellyfin servers, the second one named.
        post("/connectors/add", mapOf("service" to "jellyfin"), admin)
        assertEquals("/connectors/${enc("jellyfin@2")}", post("/connectors/add", mapOf("service" to "jellyfin@new", "name" to "Admin's friend"), admin).headers().firstValue("Location").get())
        // Anna: a Jellyfin of her own, and one more, named her way.
        post("/connectors/add", mapOf("service" to "jellyfin"), anna)
        post("/connectors/add", mapOf("service" to "jellyfin@new", "name" to "Anna's parents"), anna)
        post("/connectors/add", mapOf("service" to "jellyfin@new"), anna)

        val adminList = get("/connectors", admin).body()
        val annaList = get("/connectors", anna).body()
        assertTrue(adminList.contains("Admin's friend") || adminList.contains("Admin&#39;s friend"))
        assertFalse(adminList.contains("parents"))
        assertFalse(adminList.contains("href=\"/connectors/${enc("jellyfin@3")}\""))
        assertTrue(annaList.contains("parents"))
        assertTrue(annaList.contains("href=\"/connectors/${enc("jellyfin@3")}\""))
        assertFalse(annaList.contains("friend"))
        // Each one's own settings, in their own folder.
        hub.stop()
        LocalKey.reset()
        val adminStore = File(data, "store.json").readText()
        val annaStore = File(data, "users/anna/store.json").readText()
        assertTrue(adminStore.contains("Admin's friend") && !adminStore.contains("parents"))
        assertTrue(annaStore.contains("Anna's parents") && !annaStore.contains("friend"))
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
    }

    @Test fun theAdminSetsWhatEachPersonMayUse() {
        val admin = signIn("admin", "admin-secret")
        // Anna: what a new person gets. Luca: the API only.
        post("/users", mapOf("action" to "add", "name" to "anna", "password" to "anna-password", "perm" to "unofficial"), admin)
        postPairs("/users", listOf("action" to "add", "name" to "anna2", "password" to "anna-password") + Permissions.DEFAULT.map { "perm" to it }, admin)
        postPairs("/users", listOf("action" to "add", "name" to "luca", "password" to "luca-password", "perm" to "api"), admin)
        val anna = signIn("anna2", "anna-password")
        val luca = signIn("luca", "luca-password")

        post("/welcome", mapOf("action" to "done"), luca)
        // Unofficial connectors: not even offered.
        assertTrue(get("/connectors/add?cat=streaming", anna).body().contains("""<span class="badge">unofficial</span>"""))
        assertFalse(get("/connectors/add?cat=streaming", luca).body().contains("unofficial"))
        // Radio syncs.
        assertEquals(200, get("/syncs/radio", anna).statusCode())
        assertEquals(403, get("/syncs/radio", luca).statusCode())
        assertFalse(get("/", luca).body().contains("/syncs/radio"))
        // Folders on the server.
        val folder = tmp.newFolder("backups").path
        val refused = post("/tools/backup", mapOf("action" to "settings", "schedule" to "MANUAL", "folder" to folder), luca)
        assertTrue(refused.headers().firstValue("Location").orElse(""), refused.headers().firstValue("Location").orElse("").contains("err="))
        // Nobody writes into another person's part of the data volume.
        val intoOthers = post("/tools/backup", mapOf("action" to "settings", "schedule" to "MANUAL", "folder" to File(data, "users/luca").path), anna)
        assertTrue(intoOthers.headers().firstValue("Location").orElse("").contains("err="))
        // The API: luca may, anna2 may too; take it away from luca and his key no longer works.
        val lucaKey = LocalKey.read(File(data, "users/luca"))!!.second
        assertEquals(200, get("/api/v1/status", null, "Authorization", "Bearer $lucaKey").statusCode())
        val saved = postPairs("/users", listOf("action" to "permissions", "name" to "luca", "perm" to "radio"), admin)
        assertTrue(saved.body(), saved.body().contains("Saved luca"))
        assertTrue(get("/api/v1/status", null, "Authorization", "Bearer $lucaKey").statusCode() != 200)
        assertEquals(403, get("/tools/api", luca).statusCode())
        // ... and radio is his now, in the restarted Trackhop, without signing in again.
        assertEquals(200, get("/syncs/radio", luca).statusCode())
        // The account page says what one may use.
        assertTrue(get("/account", luca).body().substringAfter("Turned on for you").substringBefore("Not turned on").contains("Radio syncs"))

        // A co-admin manages the others, but cannot remove themselves or drop their own role.
        assertEquals(404, get("/users", anna).statusCode())
        postPairs("/users", listOf("action" to "permissions", "name" to "anna2", "perm" to "admin", "perm" to "api"), admin)
        assertEquals(200, get("/users", anna).statusCode())
        post("/welcome", mapOf("action" to "done"), anna)
        assertTrue(get("/", anna).body().contains("href=\"/users\""))
        assertTrue(post("/users", mapOf("action" to "remove", "name" to "anna2"), anna).body().contains("cannot remove yourself"))
        assertTrue(postPairs("/users", listOf("action" to "permissions", "name" to "anna2", "perm" to "api"), anna).body().contains("cannot take co-admin away"))
        assertTrue(post("/users", mapOf("action" to "password", "name" to "luca", "password" to "luca-new-pass"), anna).body().contains("New password for luca"))
        assertEquals(303, get("/", luca).statusCode())
        signIn("luca", "luca-new-pass")
    }

    @Test fun peopleAddedBefore060MayUseWhatANewPersonGets() {
        hub.stop()
        LocalKey.reset()
        File(data, "users.json").writeText(File(data, "users.json").takeIf { it.exists() }?.readText() ?: "{}")
        UserStore(File(data, "users.json")).add("old", "old-password")
        // As 0.6.0 wrote it: no permissions field.
        val f = File(data, "users.json")
        f.writeText(f.readText().replace(Regex(",\"permissions\":\"[^\"]*\""), ""))
        assertFalse(f.readText().contains("permissions"))
        assertEquals(Permissions.DEFAULT, UserStore(f).permissions("old"))
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        val old = signIn("old", "old-password")
        assertEquals(200, get("/syncs/radio", old).statusCode())
    }

    @Test fun peopleComeBackAfterARestart() {
        val admin = signIn("admin", "admin-secret")
        post("/users", mapOf("action" to "add", "name" to "marco", "password" to "marco-password"), admin)
        val marco = signIn("marco", "marco-password")
        hub.stop()
        LocalKey.reset()
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        // The session survives; so does the person.
        assertEquals(200, get("/", marco).statusCode())
        assertTrue(get("/users", admin).body().contains("marco"))
        // A new admin password in the container's settings signs the admin out, not the others.
        hub.stop()
        LocalKey.reset()
        val changed = env + ("SONGPORT_PASSWORD" to "new-admin-secret")
        hub = MultiUser.serve(Config(changed), changed)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        assertEquals(303, get("/", admin).statusCode())
        assertEquals(200, get("/", marco).statusCode())
        signIn("admin", "new-admin-secret")
    }

    private fun LocalKeyFile(dir: File): String? = LocalKey.read(dir)?.second

    private fun addUser(admin: String, name: String) =
        assertEquals(200, postPairs("/users", listOf("action" to "add", "name" to name, "password" to "$name-password") + Permissions.DEFAULT.map { "perm" to it }, admin).statusCode())

    private fun call(method: String, path: String, key: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $key").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** Security review 04/12, point 1: a File playlist's id from the address never leads into another person's folder. */
    @Test fun aFilePlaylistIdNeverLeadsIntoSomeoneElsesFolder() {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "anna")
        addUser(admin, "bob")
        val secret = File(data, "users/anna/csv/Secret.csv").apply { parentFile.mkdirs(); writeText("title,artist\nPrivate Song,Anna Band\n") }
        val admins = File(data, "csv/Mine.csv").apply { parentFile.mkdirs(); writeText("title,artist\nAdmin Song,Admin Band\n") }
        val bob = LocalKeyFile(File(data, "users/bob"))!!
        // "%252F" is decoded once now: a name with "%2F" in it, in bob's own folder. "%2F" is a "/" inside the id: refused.
        for (id in listOf("..%252F..%252Fanna%252Fcsv%252FSecret", "..%2F..%2Fanna%2Fcsv%2FSecret", "..%252F..%252F..%252Fcsv%252FMine", "..%2F..%2F..%2Fcsv%2FMine")) {
            val read = call("GET", "services/csv/playlists/$id/tracks", bob)
            assertFalse("$id: ${read.body()}", read.body().contains("Song"))
            if ("%2F" in id) assertTrue("$id: ${read.statusCode()}", read.statusCode() != 200)
            call("POST", "services/csv/playlists/$id/tracks", bob, """{"tracks":[{"title":"Planted","artist":"Bob"}]}""")
            call("DELETE", "services/csv/playlists/$id", bob)
        }
        assertEquals("title,artist\nPrivate Song,Anna Band\n", secret.readText())
        assertEquals("title,artist\nAdmin Song,Admin Band\n", admins.readText())
        // Names that work today still do: spaces, dots, brackets, a plus.
        File(data, "users/bob/csv/My list (v1.2) + more.csv").writeText("title,artist\nBob Song,Bob Band\n")
        val own = call("GET", "services/csv/playlists/${URLEncoder.encode("My list (v1.2) + more", Charsets.UTF_8)}/tracks", bob)
        assertEquals(own.body(), 200, own.statusCode())
        assertTrue(own.body(), own.body().contains("Bob Song"))
    }

    /** Security review 04/12, point 6: the Clone Hero folder, as the other folders, never in someone else's part. */
    @Test fun theCloneHeroFolderIsNeverInSomeoneElsesPart() {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "anna")
        addUser(admin, "luca")
        val anna = signIn("anna", "anna-password")
        val refused = post("/connectors/clonehero/clonehero-folder", mapOf("folder" to File(data, "users/luca").path), anna)
        assertTrue(refused.headers().firstValue("Location").orElse(""), refused.headers().firstValue("Location").orElse("").contains("err="))
        val own = tmp.newFolder("songs").path
        // Nor any other folder of the server where the admin set no place for hers (FolderLimitsTest: with one); the admin chooses any.
        val hers = post("/connectors/clonehero/clonehero-folder", mapOf("folder" to own), anna).headers().firstValue("Location").orElse("")
        assertTrue(hers, hers.contains("err=") && hers.contains("only+the+admin"))
        val saved = post("/connectors/clonehero/clonehero-folder", mapOf("folder" to own), admin)
        assertTrue(saved.headers().firstValue("Location").orElse(""), saved.headers().firstValue("Location").orElse("").contains("ok="))
    }

    /** Security review 04/12, point 5: someone who is not the admin cannot make the server call itself or a link-local address. */
    @Test fun theServersOwnAddressesAreTheAdminsOnly() {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "anna")
        val anna = signIn("anna", "anna-password")
        for (url in listOf("http://127.0.0.1:9/hook", "http://localhost:9/hook", "http://169.254.169.254/latest/meta-data/", "http://[::1]:9/")) {
            val r = post("/tools/api", mapOf("action" to "webhook", "url" to url), anna)
            assertTrue("$url: " + r.headers().firstValue("Location").orElse(""), r.headers().firstValue("Location").orElse("").contains("err="))
        }
        val annaKey = LocalKeyFile(File(data, "users/anna"))!!
        assertEquals(403, call("PUT", "webhook", annaKey, """{"url":"http://169.254.169.254/x"}""").statusCode())
        assertEquals(403, call("POST", "services/radio", annaKey, """{"station":"Loop","stream":"http://127.0.0.1:9/stream"}""").statusCode())
        // The rest of the network, and the admin, as before.
        assertTrue(post("/tools/api", mapOf("action" to "webhook", "url" to "http://192.168.1.50:8123/hook"), anna).headers().firstValue("Location").orElse("").contains("ok="))
        assertTrue(post("/tools/api", mapOf("action" to "webhook", "url" to "http://127.0.0.1:9/hook"), admin).headers().firstValue("Location").orElse("").contains("ok="))
    }

    /**
     * Send to Lidarr on a shared server: each person has their own Lidarr and key; the server's own addresses are
     * the admin's (the rule of the webhook), and the card and its actions need the API permission.
     */
    @Test fun eachPersonConnectsTheirOwnLidarrAndTheServersOwnAddressesAreTheAdminsOnly() {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "anna")
        assertEquals(200, postPairs("/users", listOf("action" to "add", "name" to "carl", "password" to "carl-password") + (Permissions.DEFAULT - Permissions.API).map { "perm" to it }, admin).statusCode())
        val anna = signIn("anna", "anna-password")
        val carl = signIn("carl", "carl-password")
        val annaKey = LocalKeyFile(File(data, "users/anna"))!!
        for (url in listOf("http://127.0.0.1:9", "http://localhost:9", "http://169.254.169.254/", "http://[::1]:9")) {
            assertEquals(url, 403, call("PATCH", "settings", annaKey, """{"lidarrUrl":"$url","lidarrApiKey":"anna-lidarr-key"}""").statusCode())
            assertEquals(url, 403, call("POST", "wanted/lidarr/test", annaKey, """{"url":"$url","apiKey":"anna-lidarr-key"}""").statusCode())
            val saved = post("/tools/wanted", mapOf("action" to "lidarr-save", "url" to url, "key" to "anna-lidarr-key"), anna)
            assertTrue("$url: " + saved.headers().firstValue("Location").orElse(""), saved.headers().firstValue("Location").orElse("").contains("err="))
        }
        assertFalse(call("GET", "settings", annaKey).body().contains("127.0.0.1"))
        // The rest of the network is fine, and the key stays hers.
        val set = call("PATCH", "settings", annaKey, """{"lidarrUrl":"http://192.168.1.50:8686","lidarrApiKey":"anna-lidarr-key"}""")
        assertEquals(set.body(), 200, set.statusCode())
        assertTrue(set.body(), set.body().contains("\"lidarrApiKeySet\":true") && !set.body().contains("anna-lidarr-key"))
        assertTrue(get("/tools/wanted/where", anna).body().contains("http://192.168.1.50:8686"))
        assertFalse("another person's Lidarr is not shown", get("/tools/wanted/where", admin).body().contains("192.168.1.50"))
        assertFalse(call("GET", "settings", annaKey).body().contains("anna-lidarr-key") || get("/tools/wanted/where", anna).body().contains("anna-lidarr-key"))
        // The admin may connect the server's own address (Lidarr next to Trackhop).
        val own = post("/tools/wanted", mapOf("action" to "lidarr-save", "url" to "http://127.0.0.1:9", "key" to "admin-lidarr-key"), admin)
        assertTrue(own.headers().firstValue("Location").orElse(""), own.headers().firstValue("Location").orElse("").contains("ok="))
        // Without the API permission there is no card and no action.
        assertFalse(get("/tools/wanted/where", carl).body().contains("id=\"lidarr\""))
        assertEquals(403, post("/tools/wanted", mapOf("action" to "lidarr-save", "url" to "http://192.168.1.50:8686", "key" to "k"), carl).statusCode())
        assertEquals(403, post("/tools/wanted", mapOf("action" to "lidarr-preview"), carl).statusCode())
        assertTrue(get("/tools/wanted/where", anna).body().contains("id=\"lidarr\""))
    }

    /** Security review 04/12, point 2: everyone on one address with no proxy (Docker Desktop, rootless): a guesser does not lock out a browser that signed in before. */
    @Test fun aKnownBrowserIsNotKeptWaitingByAGuesserOnTheSameAddress() {
        val first = post("/login", mapOf("user" to "admin", "password" to "admin-secret", "next" to "/"))
        val header = first.headers().allValues("Set-Cookie").first { it.startsWith(KnownBrowser.COOKIE + "=") }
        assertTrue(header, header.contains("HttpOnly") && header.contains("SameSite=Lax") && header.contains("Max-Age="))
        val known = header.substringBefore(';')
        // A bot on the same address (no proxy, no header to tell them apart) guesses.
        repeat(LoginLimit.FREE) { assertEquals(401, post("/login", mapOf("user" to "admin", "password" to "guess$it")).statusCode()) }
        assertEquals(429, post("/login", mapOf("user" to "admin", "password" to "admin-secret")).statusCode())
        // The owner's browser still signs in, and needs no new cookie.
        val again = post("/login", mapOf("user" to "admin", "password" to "admin-secret"), known)
        assertEquals(303, again.statusCode())
        assertTrue(again.headers().allValues("Set-Cookie").none { it.startsWith(KnownBrowser.COOKIE + "=") })
        // A cookie made up is no cookie: that browser waits with the address.
        assertEquals(429, post("/login", mapOf("user" to "admin", "password" to "admin-secret"), "${KnownBrowser.COOKIE}=00.11").statusCode())
        assertEquals(429, post("/login", mapOf("user" to "admin", "password" to "admin-secret"), known.dropLast(1) + (if (known.last() == '0') "1" else "0")).statusCode())
    }

    // ------------------------------------------------------------------ a person's Trackhop stopped while the server goes on

    private fun signInWithLuca(): Pair<String, String> {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "luca")
        return admin to LocalKeyFile(File(data, "users/luca"))!!
    }

    private fun savePermissions(admin: String, name: String, vararg perms: String) {
        val saved = postPairs("/users", listOf("action" to "permissions", "name" to name) + perms.map { "perm" to it }, admin)
        assertTrue(saved.body(), saved.body().contains("Saved $name"))
    }

    /** A sync of luca's, from his File playlist "In" unless [source] says otherwise; its id. */
    private fun makeSync(key: String, name: String, source: String = """{"service":"csv","playlist":"In"}"""): String {
        File(data, "users/luca/csv/In.csv").apply { parentFile.mkdirs(); if (!exists()) writeText("title,artist\nSong,Band\n") }
        val made = call("POST", "syncs", key, """{"source":$source,"target":{"service":"csv"},"name":"$name"}""")
        assertEquals(made.body(), 201, made.statusCode())
        return Regex("\"id\":\"([^\"]+)\"").find(made.body())!!.groupValues[1]
    }

    private fun waitFor(what: String, ms: Long = 20_000, check: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!check()) { if (System.currentTimeMillis() > until) throw AssertionError("timed out: $what"); Thread.sleep(50) }
    }

    /** What the copy of the engine in [loader] (a person's Trackhop) holds: its store, its files, its log. Only JDK types cross. */
    private class EngineOf(private val loader: ClassLoader) {
        private fun single(cls: String) = loader.loadClass(cls).let { it to it.getField("INSTANCE").get(null) }
        /** Its store saved now: what the end of the process asks of every store there is. */
        fun saveStore() {
            val cls = loader.loadClass("com.xlollx.songport.data.FileStore")
            val companion = cls.getField("Companion").get(null)
            cls.getMethod("flush").invoke(companion.javaClass.getMethod("current").invoke(companion))
        }
        /** A file of its own written the way its state, its run history and its notices are; false when refused. */
        fun writes(file: File): Boolean = single("com.xlollx.songport.data.AtomicFiles").let { (cls, it) ->
            runCatching { cls.getMethod("write", File::class.java, String::class.java).invoke(it, file, "late") }.isSuccess
        }
        fun logs(line: String) { single("com.xlollx.songport.server.Log").let { (cls, it) -> cls.getMethod("add", String::class.java, String::class.java).invoke(it, "late", line) } }
        /** How long its stop waits for a run to wind down: a test does not wait ten seconds. */
        fun stopWaits(ms: Long) = loader.loadClass("com.xlollx.songport.server.Launched").getDeclaredField("STOP_WAIT_MS").apply { isAccessible = true }.setLong(null, ms)
    }

    /**
     * Review 22/12, point 1: "Save permissions" starts a person's Trackhop again on the same folder. The one that was
     * stopped saved its state once more when the process ended, over everything done since: weeks of syncs gone.
     */
    @Test fun aTrackhopStartedAgainLeavesTheStoppedOneNothingToWriteOver() {
        val (admin, key) = signInWithLuca()
        val old = EngineOf(hub.loaderOf("luca")!!)
        // Made a moment before the restart, still waiting to be written: the new one has it.
        makeSync(key, "Before")
        savePermissions(admin, "luca", "api", "radio")
        val now = LocalKeyFile(File(data, "users/luca"))!!
        assertTrue("a new Trackhop, with a key of its own", now != key)
        assertTrue(call("GET", "syncs", now).body().contains("\"Before\""))
        makeSync(now, "Since")
        val store = File(data, "users/luca/store.json")
        waitFor("the new sync saved") { store.readText().contains("\"Since\"") }
        val held = store.readText()

        // The end of the process, or a sync of the old one winding down: its store is asked to save.
        old.saveStore()
        assertEquals(held, store.readText())
        // Nor does anything else of it land in the folder: a file of its own, a line of its log.
        val log = File(data, "users/luca/songport.log")
        assertFalse(old.writes(File(data, "users/luca/late.json")))
        old.logs("a line from the stopped one")
        assertFalse(File(data, "users/luca/late.json").exists())
        assertFalse(log.readText().contains("a line from the stopped one"))
        // The new one is untouched by all this: it still saves.
        makeSync(now, "Later")
        waitFor("the new one still saves") { store.readText().contains("\"Later\"") }
        assertTrue(store.readText().contains("\"Since\"") && store.readText().contains("\"Before\""))
    }

    /** The same for someone removed: their folder is moved away and stays away, so a new person of that name starts empty. */
    @Test fun aRemovedPersonsFolderStaysRemoved() {
        val (admin, key) = signInWithLuca()
        makeSync(key, "Lucas")
        val old = EngineOf(hub.loaderOf("luca")!!)
        assertTrue(post("/users", mapOf("action" to "remove", "name" to "luca"), admin).body().contains("Removed luca"))
        val dir = File(data, "users/luca")
        assertFalse(dir.exists())
        // His data went with the folder, the sync made a moment before included; the command line's key did not.
        val kept = File(data, "users-removed").listFiles()!!.single { it.name.startsWith("luca-") }
        assertTrue(File(kept, "store.json").readText().contains("\"Lucas\""))
        assertFalse(File(kept, LocalKey.FILE).exists())

        old.saveStore()
        assertFalse(old.writes(File(dir, "notifications.json")))
        old.logs("a line from the removed one")
        assertFalse("the folder came back: ${dir.list()?.toList()}", dir.exists())
        // Someone new of that name: an empty Trackhop.
        addUser(admin, "luca")
        val again = LocalKeyFile(dir)!!
        assertFalse(call("GET", "syncs", again).body().contains("Lucas"))
    }

    /**
     * A sync under way at the restart, inside a call to a service that is slow to answer (it cannot be cut short):
     * the stop does not wait for it for ever, and what the run does when the answer comes lands nowhere.
     */
    @Test fun aSyncUnderWayAtTheRestartWritesNothingOnceItsTrackhopStopped() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val answer = java.util.concurrent.CountDownLatch(1)
        val answered = java.util.concurrent.CountDownLatch(1)
        val hold = java.util.concurrent.atomic.AtomicBoolean(false)
        val online = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        online.executor = java.util.concurrent.Executors.newCachedThreadPool()
        online.createContext("/list.m3u") { ex ->
            if (hold.get()) { asked.countDown(); answer.await(60, java.util.concurrent.TimeUnit.SECONDS) }
            val list = "#EXTM3U\n#EXTINF:200,Band A - Song One\nhttp://example.org/one.mp3\n".toByteArray()
            ex.responseHeaders.add("Content-Type", "audio/x-mpegurl")
            ex.sendResponseHeaders(200, list.size.toLong())
            ex.responseBody.use { it.write(list) }
            if (hold.get()) answered.countDown()
        }
        online.start()
        try {
            val (admin, key) = signInWithLuca()
            val old = EngineOf(hub.loaderOf("luca")!!)
            old.stopWaits(1_500)
            val id = makeSync(key, "Slow", """{"service":"playlisturl","playlist":"http://127.0.0.1:${online.address.port}/list.m3u"}""")
            hold.set(true)
            assertTrue(call("POST", "syncs/$id/run", key).statusCode() in 200..299)
            assertTrue("the run reached the service", asked.await(20, java.util.concurrent.TimeUnit.SECONDS))

            val began = System.currentTimeMillis()
            savePermissions(admin, "luca", "api", "radio")
            assertTrue("the stop waited for the call that does not answer", System.currentTimeMillis() - began < 15_000)
            val now = LocalKeyFile(File(data, "users/luca"))!!
            makeSync(now, "Since")
            val dir = File(data, "users/luca")
            val store = File(dir, "store.json")
            waitFor("the new sync saved") { store.readText().contains("\"Since\"") }
            fun files() = dir.walkTopDown().filter { it.isFile && it.name != "songport.log" }.associate { it.path to it.readText() }
            val held = files()

            // The service answers at last: the old run goes on from where it was, in a Trackhop that stopped.
            answer.countDown()
            assertTrue(answered.await(20, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(2_500) // what it would write: the playlist it makes, its state half a second later, its marks, its log
            assertEquals(held, files())
            assertFalse(File(dir, "songport.log").readText().contains("CancellationException"))
            assertTrue(store.readText().contains("\"Since\""))
        } finally {
            answer.countDown()
            online.stop(0)
        }
    }

    /** Review 22/12, point 13: a Trackhop that was stopped leaves nothing behind that lasts as long as the process. */
    @Test fun aStoppedTrackhopLeavesNoThreadOfItsOwn() {
        val (admin, key) = signInWithLuca()
        makeSync(key, "Any")
        val old = hub.loaderOf("luca")!!
        // The thread that writes its state (never a daemon) and the ones its coroutines run on (its own classes).
        fun left() = Thread.getAllStackTraces().keys.filter { it.isAlive && (it.javaClass.classLoader === old || (!it.isDaemon && it.contextClassLoader === old)) }
        assertTrue("while it runs: ${left().map { it.name }}", left().size >= 2)
        hub.unloadAfterMs = 300
        savePermissions(admin, "luca", "api")
        assertTrue(hub.loaderOf("luca") !== old)
        val until = System.currentTimeMillis() + 20_000
        while (left().isNotEmpty() && System.currentTimeMillis() < until) Thread.sleep(100)
        assertTrue("still there: ${left().map { it.name }}", left().isEmpty())
        // The new one runs.
        assertEquals(200, call("GET", "status", LocalKeyFile(File(data, "users/luca"))!!).statusCode())
    }

    /** Nothing of a stopped Trackhop waits for the end of the process: neither the save of its state nor the command line's key. */
    @Test fun aStoppedTrackhopHasNothingLeftForTheEndOfTheProcess() {
        val dir = tmp.newFolder("alone")
        val app = launch(Config(mapOf("SONGPORT_DATA" to dir.path, "SONGPORT_PORT" to "0")), Html.Edition.SERVER)
        app.started(false, 0)
        val atExit = app.onExit!!
        assertTrue(File(dir, LocalKey.FILE).exists())
        app.env.store.updateSettings { it.copy(gamesFolder = "/games") }
        app.stop()
        assertFalse("the save at the end of the process was still asked for", Runtime.getRuntime().removeShutdownHook(atExit))
        assertFalse(File(dir, LocalKey.FILE).exists())
        // Its last state is in the file, and stays what the file holds whatever is asked of the store afterwards.
        val saved = File(dir, "store.json").readText()
        assertTrue(saved.contains("/games"))
        app.env.store.updateSettings { it.copy(gamesFolder = "/elsewhere") }
        app.env.store.flush()
        assertEquals(saved, File(dir, "store.json").readText())
    }

    // ------------------------------------------------------------------ users.json that cannot be read (review 22/12, point 7)

    @Test fun aUsersFileCutShortIsKeptAsideBeforeAnythingIsWrittenOverIt() {
        val f = File(tmp.newFolder("cut"), "users.json")
        UserStore(f).apply { add("anna", "anna-password"); add("luca", "luca-password") }
        val cut = f.readText().dropLast(40)
        f.writeText(cut)
        val users = UserStore(f)
        assertTrue(users.names().isEmpty())
        val kept = f.parentFile.listFiles()!!.single { it.name.startsWith("users.json.damaged-") }
        assertEquals(cut, kept.readText())
        assertTrue(users.trouble, users.trouble!!.contains(kept.name) && users.trouble!!.contains("could not be read"))
        // The next change writes the file again: what it held is still beside it.
        users.add("new", "new-password")
        assertEquals(listOf("new"), UserStore(f).names())
        assertEquals(cut, kept.readText())
        assertEquals(null, UserStore(f).trouble)
    }

    @Test fun onePersonWhoCannotBeReadDoesNotTakeTheOthersAlong() {
        val f = File(tmp.newFolder("one"), "users.json")
        UserStore(f).apply { add("anna", "anna-password"); add("luca", "luca-password", setOf(Permissions.API)) }
        // Luca's part edited by hand: no "iterations" any more.
        val edited = f.readText().replace(Regex("(\"luca\":\\{[^}]*?),\"iterations\":\\d+"), "$1")
        assertTrue(edited != f.readText())
        f.writeText(edited)
        val users = UserStore(f)
        assertEquals(listOf("anna"), users.names())
        assertTrue(users.check("anna", "anna-password"))
        assertTrue(users.trouble, users.trouble!!.contains("luca") && !users.trouble!!.contains("anna"))
        assertEquals(edited, f.parentFile.listFiles()!!.single { it.name.startsWith("users.json.damaged-") }.readText())
        // A file that reads well says nothing and keeps nothing aside.
        val good = File(tmp.newFolder("good"), "users.json")
        UserStore(good).add("anna", "anna-password")
        assertEquals(null, UserStore(good).trouble)
        assertEquals(listOf("users.json"), good.parentFile.list()!!.toList())
    }

    @Test fun theAdminIsToldWhenTheUsersFileCouldNotBeRead() {
        val admin = signIn("admin", "admin-secret")
        addUser(admin, "anna")
        hub.stop()
        LocalKey.reset()
        File(data, "users.json").writeText("{\"anna\":{\"salt\":")
        val env = mapOf("SONGPORT_DATA" to data.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        hub = MultiUser.serve(Config(env), env)
        base = "http://127.0.0.1:${hub.server!!.address.port}"
        val page = get("/users", admin).body()
        assertTrue(page, page.contains("users.json") && page.contains("could not be read") && page.contains("users.json.damaged-"))
        assertTrue(get("/log", admin).body().contains("could not be read"))
        // Her data is where it was; added again with her name, she has it back.
        assertTrue(File(data, "users/anna").isDirectory)
    }
}
