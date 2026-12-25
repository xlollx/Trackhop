package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.net.get
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * More than one account of a service on the web page (Accounts.kt): two Jellyfin servers side by
 * side, each with its own sign-in, synced to each other; Quick Connect; and a data folder written
 * before any of this, which must read exactly as it did.
 */
class AccountsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /**
     * A Jellyfin server named [name]: its own token and its own playlist, and the token every call
     * came with, to tell which account asked. Quick Connect approves once [approved] is set.
     */
    private class FakeJellyfin(val name: String) {
        val tokens = mutableListOf<String>()
        @Volatile var approved = false
        @Volatile var quickConnect = true
        val qcSignIns = java.util.concurrent.atomic.AtomicInteger()
        private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                ex.requestHeaders.getFirst("Authorization")?.let { a -> Regex("Token=\"([^\"]+)\"").find(a)?.groupValues?.get(1)?.let { synchronized(tokens) { tokens += it } } }
                ex.requestBody.readBytes()
                val (code, body) = when {
                    path == "/Users/AuthenticateByName" -> 200 to """{"AccessToken":"tok-$name","User":{"Id":"u-$name"}}"""
                    path == "/Users/u-$name/Items" -> 200 to """{"Items":[{"Id":"pl-$name","Name":"Mix $name","ChildCount":1}]}"""
                    path == "/QuickConnect/Enabled" -> 200 to "$quickConnect"
                    path == "/QuickConnect/Initiate" && quickConnect -> 200 to """{"Secret":"s3cr3t","Code":"123456","Authenticated":false}"""
                    path == "/QuickConnect/Connect" -> 200 to """{"Secret":"s3cr3t","Code":"123456","Authenticated":$approved}"""
                    path == "/Users/AuthenticateWithQuickConnect" -> qcSignIns.incrementAndGet().let { 200 } to """{"AccessToken":"qc-$name","User":{"Id":"u-$name","Name":"qc user"}}"""
                    else -> 404 to ""
                }
                val bytes = body.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
            }
            start()
        }
        val url = "http://127.0.0.1:${http.address.port}"
        fun stop() = http.stop(0)
    }

    private val home = FakeJellyfin("home")
    private val friend = FakeJellyfin("friend")

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() {
        server.stop(0)
        home.stop(); friend.stop()
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun get(path: String) =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, form: Map<String, String>, vararg headers: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .apply { if (headers.isNotEmpty()) headers(*headers) }
            .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun HttpResponse<String>.location() = headers().firstValue("Location").orElse("")

    /** Jellyfin, and a second Jellyfin named "Jellyfin di casa", each signed in to its own server. */
    private fun twoJellyfins() {
        assertEquals("/connectors/jellyfin", post("/connectors/add", mapOf("service" to "jellyfin")).location())
        val second = post("/connectors/add", mapOf("service" to "jellyfin@new", "name" to "Jellyfin di casa"))
        assertEquals("/connectors/${enc("jellyfin@2")}", second.location())
        assertTrue(post("/connectors/jellyfin/connect", mapOf("url" to friend.url, "user" to "f", "secret" to "x")).location().contains("ok="))
        assertTrue(post("/connectors/${enc("jellyfin@2")}/connect", mapOf("url" to home.url, "user" to "h", "secret" to "y")).location().contains("ok="))
    }

    @Test fun twoJellyfinAccountsKeepTheirOwnSignIn() {
        twoJellyfins()
        val s = env.store.data.settings
        assertEquals(listOf("jellyfin", "jellyfin@2"), s.connectors)
        assertEquals(mapOf("jellyfin" to listOf("2")), s.extraAccounts)
        assertEquals("Jellyfin di casa", s.connectorNames["jellyfin@2"])
        assertNull(s.connectorNames["jellyfin"])
        assertEquals("tok-friend", env.tokens.get("jellyfin")?.accessToken)
        assertEquals(friend.url, env.tokens.get("jellyfin")?.extra?.get("url"))
        assertEquals("tok-home", env.tokens.get("jellyfin@2")?.accessToken)
        assertEquals(home.url, env.tokens.get("jellyfin@2")?.extra?.get("url"))

        val list = get("/connectors").body()
        assertTrue(list.contains("Jellyfin di casa"))
        assertTrue(list.contains("href=\"/connectors/${enc("jellyfin@2")}\""))
        // A third one is offered ("Which service?" › Jellyfin); the cookie connectors never are (their sessions are kept per service).
        assertTrue(get("/connectors/add?service=jellyfin").body().contains("value=\"jellyfin@new\""))
        assertFalse(get("/connectors/add?service=ytm").body().contains("value=\"ytm@new\""))
        assertFalse(get("/connectors/add?service=spotify_bridge").body().contains("value=\"spotify_bridge@new\""))

        // Renamed; blank gives the service's name back.
        post("/connectors/${enc("jellyfin@2")}/rename", mapOf("name" to "Jellyfin in salotto"))
        assertEquals("Jellyfin in salotto", Providers.byId("jellyfin@2")!!.label(env))
        post("/connectors/${enc("jellyfin@2")}/rename", mapOf("name" to " "))
        assertEquals("Jellyfin · h", Providers.byId("jellyfin@2")!!.label(env))

        // Signing one out leaves the other.
        post("/connectors/${enc("jellyfin@2")}/disconnect", emptyMap())
        assertNull(env.tokens.get("jellyfin@2"))
        assertNotNull(env.tokens.get("jellyfin"))

        // The same post again (a reload) adds nothing: only "another account" makes a new one.
        post("/connectors/add", mapOf("service" to "jellyfin"))
        assertEquals(listOf("jellyfin", "jellyfin@2"), env.store.data.settings.connectors)
        assertEquals("/connectors/${enc("jellyfin@3")}", post("/connectors/add", mapOf("service" to "jellyfin@new")).location())
        assertEquals("Jellyfin 3", env.store.data.settings.connectorNames["jellyfin@3"])
    }

    @Test fun aSyncBetweenTwoAccountsOfOneServiceIsAcceptedTheSamePlaylistIsNot() {
        twoJellyfins()
        // Each side lists its own server's playlists, asked with its own token.
        val form = get("/syncs/new?src=jellyfin&dst=${enc("jellyfin@2")}").body()
        assertTrue(form, form.contains("Mix friend") && form.contains("Mix home"))
        assertTrue(friend.tokens.all { it == "tok-friend" } && friend.tokens.isNotEmpty())
        assertTrue(home.tokens.all { it == "tok-home" } && home.tokens.isNotEmpty())

        val made = post("/syncs", mapOf("src" to "jellyfin", "dst" to "jellyfin@2", "srcPlaylist" to "pl-friend", "dstPlaylist" to "pl-home", "every" to "1440"))
        assertTrue(made.location(), made.location().startsWith("/syncs/") && made.location().contains("ok="))
        val job = env.store.data.jobs.single()
        assertEquals(PlaylistRef("jellyfin", "pl-friend", "Mix friend"), job.source)
        assertEquals(PlaylistRef("jellyfin@2", "pl-home", "Mix home"), job.target)

        // One playlist onto itself: refused, as in the app.
        val same = post("/syncs", mapOf("src" to "jellyfin", "dst" to "jellyfin", "srcPlaylist" to "pl-friend", "dstPlaylist" to "pl-friend"))
        assertEquals(400, same.statusCode())
        assertTrue(same.body(), same.body().contains("error_same_playlist") && same.body().contains("""value="pl-friend" selected"""))
        // The same account, another playlist (its favourites): fine, as it always was.
        val liked = post("/syncs", mapOf("src" to "jellyfin", "dst" to "jellyfin", "srcPlaylist" to "pl-friend", "dstPlaylist" to "__liked__"))
        assertFalse(liked.location(), liked.location().contains("err="))
        assertEquals(2, env.store.data.jobs.size)
    }

    @Test fun anExtraAccountInUseIsNotRemoved() {
        twoJellyfins()
        post("/syncs", mapOf("src" to "jellyfin", "dst" to "jellyfin@2", "srcPlaylist" to "pl-friend", "dstPlaylist" to "pl-home"))
        val refused = post("/connectors/${enc("jellyfin@2")}/remove", emptyMap())
        assertTrue(refused.location(), refused.location().contains("account_remove_blocked"))
        assertEquals(listOf("jellyfin", "jellyfin@2"), env.store.data.settings.connectors)
        assertNotNull(Providers.byId("jellyfin@2"))

        env.store.deleteJob(env.store.data.jobs.single().id)
        assertEquals("/connectors", post("/connectors/${enc("jellyfin@2")}/remove", emptyMap()).location())
        val s = env.store.data.settings
        assertEquals(listOf("jellyfin"), s.connectors)
        assertEquals(emptyMap<String, List<String>>(), s.extraAccounts)
        assertNull(s.connectorNames["jellyfin@2"])
        assertNull(env.tokens.get("jellyfin@2"))
        assertNull(Providers.byId("jellyfin@2"))
        // The main account goes as it always did: its sign-in kept.
        assertEquals("/connectors", post("/connectors/jellyfin/remove", emptyMap()).location())
        assertNotNull(env.tokens.get("jellyfin"))
    }

    @Test fun theApiAndTheConfigurationFileCarryTheExtraAccounts() {
        twoJellyfins()
        post("/syncs", mapOf("src" to "jellyfin", "dst" to "jellyfin@2", "srcPlaylist" to "pl-friend", "dstPlaylist" to "pl-home"))
        val token = Api.newToken(env)
        val services = client.send(HttpRequest.newBuilder(URI("$base/api/v1/services")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString())
        val list = parseJson(services.body()).jsonArray.map { it.jsonObject }
        val second = list.single { it["id"]?.jsonPrimitive?.content == "jellyfin@2" }
        assertEquals("Jellyfin di casa", second["name"].str)
        assertEquals("jellyfin", second["serviceId"].str)
        assertEquals("2", second["slot"].str)
        assertEquals("", list.single { it["id"].str == "jellyfin" }["slot"].str)
        val syncs = client.send(HttpRequest.newBuilder(URI("$base/api/v1/syncs")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals("jellyfin@2", parseJson(syncs.body()).jsonArray.single()["target"]["service"].str)

        // Export, then import into a Trackhop that has never seen them.
        val text = ConfigBackup.export(env, "test")
        assertFalse("no sign-in in the file", text.contains("tok-home") || text.contains("tok-friend"))
        val other = ServerEnv(tmp.newFolder("other"), Strings(emptyMap()), "http://localhost:8080")
        ConfigBackup.import(other, ConfigBackup.read(text))
        val s = other.store.data.settings
        assertEquals(listOf("jellyfin", "jellyfin@2"), s.connectors)
        assertEquals(mapOf("jellyfin" to listOf("2")), s.extraAccounts)
        assertEquals("Jellyfin di casa", s.connectorNames["jellyfin@2"])
        assertEquals("jellyfin@2", other.store.data.jobs.single().target.provider)
        assertEquals("Jellyfin di casa", Providers.byId("jellyfin@2")!!.label(other))
        // Signed in again afterwards, account by account.
        assertNull(other.tokens.get("jellyfin@2"))
        // And back again on a restart of that data folder.
        other.store.flush()
        val again = ServerEnv(File(tmp.root, "other"), Strings(emptyMap()), "http://localhost:8080")
        assertEquals(mapOf("jellyfin" to listOf("2")), again.store.data.settings.extraAccounts)
        assertEquals(listOf("jellyfin", "jellyfin@2"), Providers.connectors().map { it.id })
    }

    @Test fun aDataFolderFromBeforeReadsAsItDid() {
        // store.json and tokens.json as servers write them today (and as older ones did, without the
        // newer fields): one account per service, no names.
        val today = """{"jobs":[{"id":"j1","name":"Mix","source":{"provider":"jellyfin","playlistId":"p1","playlistName":"Mix"},"target":{"provider":"spotify","playlistId":"s1","playlistName":"Mix"},"schedule":"DAILY","enabled":true}],
"settings":{"clientIds":{"spotify":"my-client"},"extraAccounts":{},"connectors":["jellyfin","spotify","csv"],"connectorNames":{},"connectorsInit":true}}"""
        val older = """{"jobs":[{"id":"j1","name":"Mix","source":{"provider":"jellyfin","playlistId":"p1","playlistName":"Mix"},"target":{"provider":"spotify","playlistId":"s1","playlistName":"Mix"},"schedule":"DAILY"}],
"settings":{"clientIds":{"spotify":"my-client"},"connectors":["jellyfin","spotify","csv"],"connectorsInit":true}}"""
        val tokens = """{"jellyfin":{"accessToken":"t1","userId":"u1","userName":"lorenzo","extra":{"url":"http://jf.local:8096"}},"spotify":{"accessToken":"a","refreshToken":"r","expiresAt":0,"userName":"me"}}"""
        for ((name, store) in listOf("today" to today, "older" to older)) {
            val dir = tmp.newFolder(name)
            File(dir, "store.json").writeText(store)
            File(dir, "tokens.json").writeText(tokens)
            installServerConnectors()
            val e = ServerEnv(dir, Strings(emptyMap()), "http://localhost:8080")
            val s = e.store.data.settings
            assertEquals(name, listOf("jellyfin", "spotify", "csv"), s.connectors)
            assertEquals(emptyMap<String, List<String>>(), s.extraAccounts)
            assertEquals(listOf("jellyfin", "spotify", "csv"), Providers.connectors().map { it.id })
            assertEquals(1, Providers.accountsOf("jellyfin").size)
            assertEquals("Jellyfin", Providers.byId("jellyfin")!!.label(e))
            assertTrue(Providers.byId("jellyfin")!!.isConnected(e))
            assertEquals("lorenzo", Providers.byId("jellyfin")!!.accountName(e))
            assertTrue(Providers.byId("spotify")!!.isConnected(e))
            assertEquals("jellyfin", e.store.data.jobs.single().source.provider)
            assertEquals("my-client", s.clientIds["spotify"])
            // Written back after a change, it still says the same.
            e.store.updateSettings { it.copy(notifyOnSync = false) }
            e.store.flush()
            val reread = ServerEnv(dir, Strings(emptyMap()), "http://localhost:8080")
            assertEquals(listOf("jellyfin", "spotify", "csv"), reread.store.data.settings.connectors)
            assertEquals(emptyMap<String, List<String>>(), reread.store.data.settings.extraAccounts)
            assertEquals(1, reread.store.data.jobs.size)
            assertEquals("t1", JsonTokenVault(File(dir, "tokens.json")).get("jellyfin")?.accessToken)
        }
    }

    // ------------------------------------------------------------------ OpenSubsonic API key

    /** An OpenSubsonic server that takes API keys (apiKeyAuthentication) and records what each call carried. */
    private class FakeOpenSubsonic {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val method = ex.requestURI.path.substringAfterLast('/')
                val q = (ex.requestURI.rawQuery ?: "").split('&').filter { it.isNotEmpty() }
                    .associate { java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
                synchronized(calls) { calls += method to q }
                val ok = """"status":"ok","version":"1.16.1","type":"navidrome","openSubsonic":true"""
                val body = when (method) {
                    "getOpenSubsonicExtensions" -> """{"subsonic-response":{$ok,"openSubsonicExtensions":[{"name":"apiKeyAuthentication","versions":[1]}]}}"""
                    "tokenInfo" -> if (q["apiKey"] == "k3y") """{"subsonic-response":{$ok,"tokenInfo":{"username":"lorenzo"}}}"""
                        else """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":44,"message":"Invalid API key"}}}"""
                    else -> """{"subsonic-response":{$ok}}"""
                }
                val bytes = body.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }
        val url = "http://127.0.0.1:${http.address.port}"
        fun stop() = http.stop(0)
    }

    @Test fun subsonicOffersAnApiKeySignInBesideThePassword() {
        val nav = FakeOpenSubsonic()
        try {
            post("/connectors/add", mapOf("service" to "subsonic"))
            val page = get("/connectors/subsonic").body()
            // The password form as before, and a second one for the key.
            assertTrue(page.contains("""name="secret""""))
            assertTrue(page.contains("""name="mode" value="apikey""""))
            assertTrue(page.contains("""name="apiKey""""))
            assertTrue(page.contains("login_apikey"))

            assertTrue(post("/connectors/subsonic/connect", mapOf("mode" to "apikey", "url" to nav.url, "apiKey" to "wrong")).location().contains("err="))
            assertNull(env.tokens.get("subsonic"))
            val ok = post("/connectors/subsonic/connect", mapOf("mode" to "apikey", "url" to nav.url, "apiKey" to "k3y"))
            assertTrue(ok.location(), ok.location().contains("ok="))
            val t = env.tokens.get("subsonic")!!
            assertEquals("lorenzo", t.userName)
            assertEquals("apikey", t.extra["auth"])
            val info = nav.calls.last()
            assertEquals("tokenInfo", info.first)
            assertEquals("k3y", info.second["apiKey"])
            assertTrue(listOf("u", "t", "s", "p").none { it in info.second })
        } finally { nav.stop() }
    }

    @Test fun subsonicPasswordSignInStaysAsItWas() {
        val nav = FakeOpenSubsonic()
        try {
            post("/connectors/add", mapOf("service" to "subsonic"))
            assertTrue(post("/connectors/subsonic/connect", mapOf("url" to nav.url, "user" to "lorenzo", "secret" to "pw")).location().contains("ok="))
            val ping = nav.calls.single()
            assertEquals("ping", ping.first)
            assertEquals("lorenzo", ping.second["u"])
            assertNull(ping.second["apiKey"])
            assertNull(env.tokens.get("subsonic")!!.extra["auth"])
        } finally { nav.stop() }
    }

    // ------------------------------------------------------------------ Sign in with Plex

    /** plex.tv stand-in: approved once [approved] is set; two servers, one of them reached by [url]. */
    private class FakePlexTv(val url: String, val servers: Int = 2) : com.xlollx.songport.providers.PlexSignIn.Api {
        @Volatile var approved = false
        override suspend fun createPin(clientId: String) = com.xlollx.songport.providers.PlexSignIn.Pin(5, "strongcode", 600_000)
        override suspend fun pin(id: Long, code: String, clientId: String) =
            if (approved) com.xlollx.songport.providers.PlexSignIn.PinState.Approved("acct-token") else com.xlollx.songport.providers.PlexSignIn.PinState.Waiting
        override suspend fun servers(token: String, clientId: String) = listOf(
            com.xlollx.songport.providers.PlexSignIn.Server("Home PMS", "m1", true, "srv-token", listOf(com.xlollx.songport.providers.PlexSignIn.Connection(url, true, false))),
            com.xlollx.songport.providers.PlexSignIn.Server("Other", "m2", false, null, listOf(com.xlollx.songport.providers.PlexSignIn.Connection("http://127.0.0.1:1", true, false))),
        ).take(servers)
    }

    private fun plexServer(asked: MutableList<com.sun.net.httpserver.Headers>? = null): Pair<HttpServer, String> {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked?.add(ex.requestHeaders)
                val bytes = """{"MediaContainer":{"machineIdentifier":"m1"}}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) }
            }
            start()
        }
        return http to "http://127.0.0.1:${http.address.port}"
    }

    @Test fun signInWithPlexWaitsForTheApprovalThenSignsInToThePickedServer() {
        val (pms, pmsUrl) = plexServer()
        val real = com.xlollx.songport.providers.PlexSignIn.api
        val tv = FakePlexTv(pmsUrl)
        com.xlollx.songport.providers.PlexSignIn.api = tv
        try {
            // The page offers it first, the pasted token under it.
            val page = get("/connectors/plex").body()
            assertTrue(page.contains("action=\"/connectors/plex/plexsignin\""))
            assertTrue(page.indexOf("plex_signin_button") < page.indexOf("login_token"))

            val started = post("/connectors/plex/plexsignin", emptyMap())
            assertTrue(started.location(), started.location().startsWith("/connectors/plex/plexsignin?t="))
            val waiting = get(started.location()).body()
            assertTrue(waiting.contains("https://app.plex.tv/auth#?clientID=trackhop-") && waiting.contains("code=strongcode") && waiting.contains("plex_signin_waiting"))
            val t = started.location().substringAfter("t=")
            val json = arrayOf("Accept", "application/json")
            val poll = "/connectors/plex/plexsignin/poll"
            assertEquals("waiting", parseJson(post(poll, mapOf("t" to t), *json).body())["state"].str)
            assertNull(env.tokens.get("plex"))

            tv.approved = true
            assertEquals("pick", parseJson(post(poll, mapOf("t" to t), *json).body())["state"].str)
            val pick = get(started.location()).body()
            assertTrue(pick.contains("Home PMS") && pick.contains("plex_pick_shared"))
            assertFalse("the token is never on the page", pick.contains("acct-token") || pick.contains("srv-token"))

            val done = post("/connectors/plex/plexsignin/pick", mapOf("t" to t, "machine" to "m1"))
            assertTrue(done.location(), done.location().startsWith("/connectors/plex?ok="))
            assertEquals("srv-token", env.tokens.get("plex")?.accessToken)
            assertEquals(pmsUrl, env.tokens.get("plex")?.extra?.get("url"))
            // Forgotten once used; a PIN of another connector is not this one's.
            assertTrue(post("/connectors/plex/plexsignin/pick", mapOf("t" to t, "machine" to "m1")).location().contains("plex_signin_expired"))
            assertEquals(405, get(poll).statusCode())
        } finally { com.xlollx.songport.providers.PlexSignIn.api = real; pms.stop(0) }
    }

    @Test fun signInWithPlexTakesTheOnlyServerAtOnce() {
        val (pms, pmsUrl) = plexServer()
        val real = com.xlollx.songport.providers.PlexSignIn.api
        com.xlollx.songport.providers.PlexSignIn.api = FakePlexTv(pmsUrl, servers = 1).also { it.approved = true }
        try {
            val t = post("/connectors/plex/plexsignin", emptyMap()).location().substringAfter("t=")
            val r = parseJson(post("/connectors/plex/plexsignin/poll", mapOf("t" to t), "Accept", "application/json").body())
            assertEquals("done", r["state"].str)
            assertEquals("srv-token", env.tokens.get("plex")?.accessToken)
        } finally { com.xlollx.songport.providers.PlexSignIn.api = real; pms.stop(0) }
    }

    /** `trackhop plex signin`: the same sign-in through the API, for who has only a terminal. */
    @Test fun signInWithPlexFromTheCommandLine() {
        val (pms, pmsUrl) = plexServer()
        val real = com.xlollx.songport.providers.PlexSignIn.api
        com.xlollx.songport.providers.PlexSignIn.api = FakePlexTv(pmsUrl).also { it.approved = true }
        fun cli(vararg args: String): Pair<Int, String> {
            val out = java.io.ByteArrayOutputStream(); val to = java.io.PrintStream(out, true, "UTF-8")
            return Cli.run(args.toList(), emptyMap(), to, to) { env.dataDir } to out.toString("UTF-8")
        }
        LocalKey.write(env.dataDir, server.address.port)
        try {
            val wrong = cli("plex", "signin", "--pick", "Nowhere")
            assertTrue(wrong.second, wrong.first == 1 && "Home PMS, Other" in wrong.second)
            assertNull(env.tokens.get("plex"))
            val done = cli("plex", "signin", "--pick", "home pms")
            assertEquals(done.second, 0, done.first)
            assertTrue(done.second, "https://app.plex.tv/auth#?clientID=trackhop-" in done.second && "Connected: Home PMS." in done.second)
            assertFalse("no token is ever printed", "acct-token" in done.second || "srv-token" in done.second)
            assertEquals("srv-token", env.tokens.get("plex")?.accessToken)
            assertTrue("plex" in env.store.data.settings.connectors)
        } finally { LocalKey.reset(); com.xlollx.songport.providers.PlexSignIn.api = real; pms.stop(0) }
    }

    /** A Plex behind an authenticating proxy (#135): the code's sign-in takes the extra headers too, checked before the approval. */
    @Test fun signInWithPlexSendsTheExtraHeadersOfAServerBehindAProxy() {
        val asked = java.util.Collections.synchronizedList(ArrayList<com.sun.net.httpserver.Headers>())
        val (pms, pmsUrl) = plexServer(asked)
        val real = com.xlollx.songport.providers.PlexSignIn.api
        com.xlollx.songport.providers.PlexSignIn.api = FakePlexTv(pmsUrl, servers = 1).also { it.approved = true }
        try {
            val card = get("/connectors/plex").body().substringAfter("action=\"/connectors/plex/plexsignin\"").substringBefore("</form>")
            assertTrue(card, "name=\"headers\"" in card)
            val wrong = post("/connectors/plex/plexsignin", mapOf("headers" to "X-One: 1\nnot a header")).location()
            assertTrue(wrong, "login_headers_invalid" in wrong)
            val t = post("/connectors/plex/plexsignin", mapOf("headers" to "CF-Access-Client-Id: me")).location().substringAfter("t=")
            assertFalse("never on the page", "me" in get("/connectors/plex/plexsignin?t=$t").body().substringAfter("id=\"ps\"").substringBefore("<script>").split(Regex("\\W")))
            assertEquals("done", parseJson(post("/connectors/plex/plexsignin/poll", mapOf("t" to t), "Accept", "application/json").body())["state"].str)
            assertTrue(asked.isNotEmpty() && asked.all { it.getFirst("CF-Access-Client-Id") == "me" })
            assertTrue("CF-Access-Client-Id" in get("/connectors/plex").body())
        } finally { com.xlollx.songport.providers.PlexSignIn.api = real; pms.stop(0) }
    }

    // ------------------------------------------------------------------ Quick Connect

    private fun qcToken(location: String) = location.substringAfter("t=")

    @Test fun quickConnectShowsTheCodeAndSignsInOnceApproved() {
        post("/connectors/add", mapOf("service" to "jellyfin"))
        post("/connectors/add", mapOf("service" to "jellyfin@new"))
        val page = get("/connectors/${enc("jellyfin@2")}").body()
        assertTrue(page.contains("action=\"/connectors/${enc("jellyfin@2")}/quickconnect\""))
        assertTrue(page.contains("login_qc_button"))

        val started = post("/connectors/${enc("jellyfin@2")}/quickconnect", mapOf("url" to home.url))
        assertTrue(started.location(), started.location().startsWith("/connectors/${enc("jellyfin@2")}/quickconnect?t="))
        val waiting = get(started.location()).body()
        assertTrue(waiting.contains("123456") && waiting.contains("login_qc_waiting"))
        val t = qcToken(started.location())
        val json = arrayOf("Accept", "application/json")
        val poll = "/connectors/${enc("jellyfin@2")}/quickconnect/poll"
        assertEquals("waiting", parseJson(post(poll, mapOf("t" to t), *json).body())["state"].str)
        assertNull(env.tokens.get("jellyfin@2"))
        // A plain form (no script): back to the code while it waits.
        assertEquals(started.location(), post(poll, mapOf("t" to t)).location())

        home.approved = true
        val done = parseJson(post(poll, mapOf("t" to t), *json).body())
        assertEquals("done", done["state"].str)
        assertTrue(done["next"].str!!.startsWith("/connectors/${enc("jellyfin@2")}?ok="))
        assertEquals("qc-home", env.tokens.get("jellyfin@2")?.accessToken)
        assertEquals(home.url, env.tokens.get("jellyfin@2")?.extra?.get("url"))
        assertNull("the main account is untouched", env.tokens.get("jellyfin"))
        // Asked again (a second tab): the same answer, one sign-in.
        assertEquals("done", parseJson(post(poll, mapOf("t" to t), *json).body())["state"].str)
        assertEquals(1, home.qcSignIns.get())

        // A code of another connector, or none, is not this one's.
        val wrong = parseJson(post("/connectors/jellyfin/quickconnect/poll", mapOf("t" to t), *json).body())
        assertEquals("error", wrong["state"].str)
        assertTrue(wrong["next"].str!!.contains("jellyfin_qc_expired"))
        assertEquals(405, get(poll).statusCode())
    }

    @Test fun quickConnectOffIsSaidAndEmbyHasNone() {
        post("/connectors/add", mapOf("service" to "jellyfin"))
        home.quickConnect = false
        val off = post("/connectors/jellyfin/quickconnect", mapOf("url" to home.url))
        assertTrue(off.location(), off.location().startsWith("/connectors/jellyfin?err=") && off.location().contains("jellyfin_qc_off"))
        post("/connectors/add", mapOf("service" to "emby"))
        assertFalse(get("/connectors/emby").body().contains("/quickconnect"))
        assertEquals(404, post("/connectors/emby/quickconnect", mapOf("url" to home.url)).statusCode())
        // Not reachable from another site either.
        val cross = client.send(
            HttpRequest.newBuilder(URI("$base/connectors/jellyfin/quickconnect")).header("Authorization", auth).header("Origin", "http://evil.example")
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("url=x")).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, cross.statusCode())
    }

    @Test fun lyrionAndMopidyConnectFromThePageWithTheAddressAlone() {
        // One stand-in answering as both servers do to the first call of a sign-in.
        val nas = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                ex.requestBody.readBytes()
                val (code, body) = when (ex.requestURI.path) {
                    "/jsonrpc.js" -> 200 to """{"id":1,"method":"slim.request","result":{"_version":"9.1.0"}}"""
                    "/mopidy/rpc" -> 200 to """{"jsonrpc":"2.0","id":1,"result":"3.4.2"}"""
                    else -> 404 to ""
                }
                val bytes = body.toByteArray()
                ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${nas.address.port}"
            post("/connectors/add", mapOf("service" to "lyrion"))
            val lyrion = get("/connectors/lyrion").body()
            // User and password are there for a protected server, and may stay empty.
            assertTrue(lyrion.contains("""name="user" autocomplete="off">"""))
            assertTrue(lyrion.contains("""name="url" required"""))
            assertTrue(lyrion.contains("preview"))
            assertTrue(post("/connectors/lyrion/connect", mapOf("url" to url, "user" to "", "secret" to "")).location().contains("?ok="))
            assertEquals(url, env.tokens.get("lyrion")?.extra?.get("url"))

            post("/connectors/add", mapOf("service" to "mopidy"))
            val mopidy = get("/connectors/mopidy").body()
            assertFalse(mopidy.contains("""name="user""""))
            assertFalse(mopidy.contains("""name="secret""""))
            assertTrue(post("/connectors/mopidy/connect", mapOf("url" to url)).location().contains("?ok="))
            assertEquals(url, env.tokens.get("mopidy")?.extra?.get("url"))
            // Somewhere that is neither: said, and nothing saved over the sign-in that works.
            assertTrue(post("/connectors/lyrion/disconnect", emptyMap()).location().contains("?ok="))
            assertTrue(post("/connectors/lyrion/connect", mapOf("url" to "$url/x")).location().contains("?err="))
            assertNull(env.tokens.get("lyrion"))
        } finally { nas.stop(0) }
    }

    /** Reconnect (2.2.3): renewed, the green line; a failure that is no session gone, or out of reach: nothing changed. Per account. */
    @Test fun reconnectRenewsOrSignsOutForANewSignIn() {
        twoJellyfins()
        val page = get("/connectors/${enc("jellyfin@2")}").body()
        assertTrue(page.contains("/connectors/${enc("jellyfin@2")}/reconnect"))
        // Works: the short message, both accounts as they were.
        val ok = post("/connectors/${enc("jellyfin@2")}/reconnect", emptyMap()).location()
        assertTrue(ok, ok.startsWith("/connectors/${enc("jellyfin@2")}?ok=") && java.net.URLDecoder.decode(ok, "UTF-8").contains("session renewed, nothing else to do"))
        assertNotNull(env.tokens.get("jellyfin@2"))
        // The server answers with an error that is not a session gone (a 404, a 500): nothing signed out, credentials kept.
        env.tokens.set("jellyfin@2", env.tokens.get("jellyfin@2")!!.copy(userId = "u-gone"))
        val refused = post("/connectors/${enc("jellyfin@2")}/reconnect", emptyMap()).location()
        assertTrue(refused, refused.contains("?err=") && java.net.URLDecoder.decode(refused, "UTF-8").contains("could not be reached, nothing changed"))
        assertNotNull(env.tokens.get("jellyfin@2"))
        // Out of reach: nothing signed out.
        friend.stop()
        val away = post("/connectors/jellyfin/reconnect", emptyMap()).location()
        assertTrue(away, java.net.URLDecoder.decode(away, "UTF-8").contains("could not be reached, nothing changed"))
        assertNotNull(env.tokens.get("jellyfin"))
    }

    @Test fun kodiConnectsFromThePageAndTakesAFolderForItsPlaylists() {
        val box = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/jsonrpc") { ex ->
                ex.requestBody.readBytes()
                val bytes = """{"jsonrpc":"2.0","id":1,"result":{"version":{"major":13,"minor":5,"patch":0}}}""".toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${box.address.port}"
            post("/connectors/add", mapOf("service" to "kodi"))
            val page = get("/connectors/kodi").body()
            // The address, and a user and password that may stay empty.
            assertTrue(page.contains("""name="url" required"""))
            assertTrue(page.contains("""name="user" autocomplete="off">"""))
            assertTrue(page.contains("beta") || page.contains("preview"))
            assertTrue(post("/connectors/kodi/connect", mapOf("url" to url, "user" to "", "secret" to "")).location().contains("?ok="))
            assertEquals(url, env.tokens.get("kodi")?.extra?.get("url"))
            // Where its playlists are written, besides the sign-in.
            assertTrue(get("/connectors/kodi").body().contains("/connectors/kodi/kodi-folder"))
            val dir = java.nio.file.Files.createTempDirectory("kodi-playlists").toFile()
            assertTrue(post("/connectors/kodi/kodi-folder", mapOf("folder" to dir.path)).location().contains("?ok="))
            assertEquals(dir.path, env.store.data.settings.kodiFolder)
            assertNotNull(env.kodiSink())
        } finally { box.stop(0) }
    }

    @Test fun albumsGeneratorConnectsWithTheProjectNameAlone() {
        post("/connectors/add", mapOf("service" to "albums1001"))
        val page = get("/connectors/albums1001").body()
        assertTrue(page.contains("""name="user""""))
        assertFalse(page.contains("""name="url""""))
        assertFalse(page.contains("""name="secret""""))
    }

    @Test fun slotsAreNumberedAsInTheApp() {
        assertEquals("2", Accounts.nextSlot(emptyList()))
        assertEquals("3", Accounts.nextSlot(listOf("2")))
        assertEquals("5", Accounts.nextSlot(listOf("2", "4")))
        assertNotNull(Providers.byId("jellyfin"))
        assertTrue(Accounts.allowsAnother(Providers.byId("jellyfin")!!))
        assertTrue(Accounts.allowsAnother(Providers.byId("plex")!!))
        assertTrue(Accounts.allowsAnother(Providers.byId("subsonic")!!))
        assertTrue(Accounts.allowsAnother(Providers.byId("spotify")!!))
        assertFalse(Accounts.allowsAnother(Providers.byId("csv")!!))
        // The pasted-cookie connectors too: each account has its own cookies, kv file and caches.
        val cookies = Providers.services().filter { it is CookieConnector }
        assertTrue(cookies.size >= 6)
        // Amazon Music and SoundCloud's account are one, as in the app.
        cookies.forEach { assertEquals(it.id, it.serviceId !in setOf("amazon", "soundcloud"), Accounts.allowsAnother(it)) }
    }
}
