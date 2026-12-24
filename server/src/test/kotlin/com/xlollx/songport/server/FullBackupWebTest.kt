package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import kotlinx.serialization.json.Json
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
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * The encrypted full backup on Desktop and Docker (1.18, behind Features.v2): the page, the API and
 * what an older path says of such a file. Fake values only.
 */
class FullBackupWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val password = "correct-horse-1"

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        env.store.upsertJob(SyncJob("daily", "Daily", PlaylistRef("csv", "a", "a"), PlaylistRef("csv", null, "b"), schedule = Schedule.DAILY))
        env.store.updateSettings { it.copy(clientSecrets = mapOf("youtube" to "secret-a")) }
        env.tokens.set("lastfm", Tokens(accessToken = "token-a", userName = "user-a"))
        env.tokens.set("ytm", Tokens(accessToken = "", extra = mapOf("cookies" to "cookie-a")))
    }

    @After fun stop() { server.stop(0); Features.v2 = Features.START }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun upload(text: String): HttpResponse<String> {
        val boundary = "----th"
        val body = "--$boundary\r\nContent-Disposition: form-data; name=\"action\"\r\n\r\nread\r\n--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.trackhop\"\r\n\r\n$text\r\n--$boundary--\r\n"
        return client.send(
            HttpRequest.newBuilder(URI("$base/tools/config")).header("Authorization", auth).header("Origin", base)
                .header("Content-Type", "multipart/form-data; boundary=$boundary").POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    private fun api(method: String, path: String, body: String?, vararg headers: String) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token")
            .apply { if (headers.isNotEmpty()) headers(*headers) }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun location(r: HttpResponse<String>) = URLDecoder.decode(r.headers().firstValue("Location").orElse(""), Charsets.UTF_8)

    private fun opened(env: ServerEnv, text: String) = EncryptedBackup.locked(text.byteInputStream(), null)!!.use { FullBackupServer.open(env, it, password.toCharArray()) }

    private fun sealed(): String {
        Features.v2 = true
        return post("/tools/config", "action=encrypted&password=$password&password2=$password").body()
    }

    @Test fun offTheSwitchNothingIsOfferedAndAnEncryptedFileGetsAClearWord() {
        val text = sealed()
        Features.v2 = false
        assertFalse(get("/tools/backup").body().contains("action\" value=\"encrypted\""))
        assertEquals(303, post("/tools/config", "action=encrypted&password=$password&password2=$password").statusCode())
        assertEquals(404, api("POST", "config/encrypted", """{"password":"$password"}""").statusCode())
        val read = upload(text)
        assertEquals(303, read.statusCode())
        assertTrue(location(read), location(read).contains("newer Trackhop feature"))
        val viaApi = api("POST", "config", text, "X-Backup-Password", password)
        assertEquals(400, viaApi.statusCode())
        assertTrue(viaApi.body().contains("newer Trackhop feature"))
        // The plain file is as it was.
        val plain = get("/tools/config?download=1").body()
        assertTrue(plain.contains("\"format\": \"trackhop-config\"") && !plain.contains("token-a") && !plain.contains("secret-a"))
    }

    /** What the file cannot bring is said on the page after the import, with the way to choose it again, by the API and by the command line. */
    @Test fun aRestoreSaysWhatToChooseAgain() {
        val text = ConfigBackup.export(env, "Trackhop 2.5.0 (Android)").let { Json.decodeFromString(ConfigBackup.Snapshot.serializer(), it) }
            .let { it.copy(device = "a phone", deviceName = "Phone", sharedLeft = 2, folders = listOf("backups", "kodi", "of a later version"), settings = it.settings.copy(backupSchedule = Schedule.WEEKLY)) }
            .let { Json.encodeToString(ConfigBackup.Snapshot.serializer(), it) }
        val summary = upload(text).body()
        assertTrue(summary, summary.contains("The settings become the file"))
        val pending = Regex("name=\"pending\" value=\"([^\"]+)\"").find(summary)!!.groupValues[1]
        val home = post("/tools/config", "action=import&pending=$pending").headers().firstValue("Location").get()
        assertTrue(home, home.endsWith("&fix=backups"))
        val said = listOf(
            "Automatic backups were on where the file comes from (weekly). A file never turns them on: choose when they run here in Tools › Backup & restore.",
            "There the backups were also copied to a folder: choose one here in Tools › Backup & restore.",
            "Other folders to choose again, each on its own page: Kodi.",
            "Playlists shared with other people that stayed on the other device: 2. Join them again here with an invite.",
        )
        val page = get(home).body()
        said.forEach { assertTrue(it, page.contains("<br>" + it.replace("&", "&amp;"))) }
        assertTrue(page.contains("href=\"/tools/backup#automatic\"") && get("/tools/backup").body().contains("id=\"automatic\""))

        fun again(r: HttpResponse<String>) = Json.parseToJsonElement(r.body()).jsonObject["chooseAgain"]?.jsonArray?.map { it.jsonPrimitive.content }
        assertEquals(said, again(api("POST", "config", text)))
        env.store.updateSettings { it.copy(backupSchedule = Schedule.DAILY, backupFolder = "/backups") }
        assertEquals("only what is still to do", said.drop(2), again(api("POST", "config", text)))
        assertNull(again(api("POST", "config", ConfigBackup.export(env, "test"))))
    }

    @Test fun thePageSaysWhatStaysBehindAndWhyAFileCannotBeRead() {
        assertFalse(get("/tools/backup").body().contains("shared with other people"))
        env.store.update { it.copy(groups = listOf(com.xlollx.songport.shared.SharedGroup("friends", "Friends", "creator", "me", "/shared"))) }
        assertTrue(get("/tools/backup").body().contains("Playlists shared with other people that are not in the file: 1."))
        val text = ConfigBackup.export(env, "test")
        assertTrue(location(upload(text.dropLast(20))).contains("This file is not whole"))
        assertTrue(location(upload(text.replace("\"version\": 1", "\"version\": 9"))).contains("comes from a newer Trackhop"))
        assertTrue(location(upload("Title,Artist")).contains("Not a Trackhop configuration file."))
        assertTrue(SetUpFile.tooLarge(32_000_000).contains("too large for the memory Trackhop has here, which reads files up to 32 MB"))
    }

    @Test fun thePageSavesAndRestoresTheSignIns() {
        Features.v2 = true
        assertTrue(get("/tools/backup").body().contains("Include sign-ins and schedules (encrypted)"))
        assertTrue(location(post("/tools/config", "action=encrypted&password=short&password2=short")).contains("at least 10"))
        assertTrue(location(post("/tools/config", "action=encrypted&password=$password&password2=other-horse-1")).contains("not the same"))
        val text = sealed()
        assertTrue(EncryptedBackup.isEncrypted(text))
        for (secret in listOf("token-a", "secret-a", "cookie-a", "Daily")) assertFalse(secret, text.contains(secret))
        val opened = EncryptedBackup.unwrap(text, password.toCharArray())
        assertEquals("token-a", opened.secrets.vault["lastfm"]?.accessToken)
        // The pasted cookies travel as the server's web sign-ins, not as an ordinary sign-in.
        assertNull(opened.secrets.vault["ytm"])
        assertEquals(EncryptedBackup.WEB_SERVER, opened.secrets.web?.platform)

        // Into this same server, after its sign-in changed: the password first.
        env.tokens.set("lastfm", Tokens(accessToken = "token-b"))
        env.store.update { it.copy(jobs = emptyList()) }
        val ask = upload(text)
        assertEquals(200, ask.statusCode())
        val locked = Regex("""name="pending" value="([^"]+)"""").find(ask.body())!!.groupValues[1]
        val wrong = post("/tools/config", "action=unlock&pending=$locked&password=wrong-horse-1")
        assertEquals(200, wrong.statusCode())
        assertTrue(wrong.body().contains("Wrong password"))
        val again = Regex("""name="pending" value="([^"]+)"""").find(wrong.body())!!.groupValues[1]
        val summary = post("/tools/config", "action=unlock&pending=$again&password=$password")
        assertEquals(200, summary.statusCode())
        assertTrue(summary.body(), summary.body().contains("replacesDevice") && summary.body().contains("replaceSignIns") && summary.body().contains("Last.fm"))
        val pending = Regex("""name="pending" value="([^"]+)"""").find(summary.body())!!.groupValues[1]
        // Not ticked: this server's own sign-in stays.
        val done = post("/tools/config", "action=import&pending=$pending")
        assertEquals(303, done.statusCode())
        assertEquals("token-b", env.tokens.get("lastfm")?.accessToken)
        assertTrue(env.store.job("daily")!!.enabled)
        assertTrue(location(done), location(done).contains("Sign-ins restored"))
    }

    /** A file waiting for its password or its confirmation, with its secrets, does not outlive its minutes. */
    @Test fun waitingFilesExpire() {
        val text = sealed()
        Pending.expire(Long.MAX_VALUE)
        assertEquals(200, upload(text).statusCode())
        val ask = upload(text)
        val locked = Regex("""name="pending" value="([^"]+)"""").find(ask.body())!!.groupValues[1]
        val summary = post("/tools/config", "action=unlock&pending=$locked&password=$password")
        assertTrue(summary.body().contains("not connected here yet are added"))
        assertEquals(2, Pending.waitingSecrets())
        Pending.expire(System.currentTimeMillis() + 16 * 60_000)
        assertEquals(0, Pending.waitingSecrets())
        val pending = Regex("""name="pending" value="([^"]+)"""").find(summary.body())!!.groupValues[1]
        assertTrue(location(post("/tools/config", "action=import&pending=$pending")).contains("Choose the file again"))
    }

    @Test fun anotherServerTakesThemAndTheOtherDeviceItReplaces() {
        val text = sealed()
        val other = ServerEnv(tmp.newFolder("other"), Strings(emptyMap()), "http://127.0.0.1")
        val o = opened(other, text)
        val kept = FullBackupServer.import(other, o, replacesDevice = false, replaceSignIns = false, channels = true)
        assertEquals(1, kept.summary.paused)
        assertFalse(other.store.job("daily")!!.enabled)
        assertEquals("token-a", other.tokens.get("lastfm")?.accessToken)
        assertEquals("cookie-a", other.tokens.get("ytm")?.extra?.get("cookies"))
        assertEquals("secret-a", other.store.data.settings.clientSecrets["youtube"])

        val third = ServerEnv(tmp.newFolder("third"), Strings(emptyMap()), "http://127.0.0.1")
        val replaced = FullBackupServer.import(third, opened(third, text), replacesDevice = true, replaceSignIns = false, channels = true)
        assertEquals(0, replaced.summary.paused)
        assertTrue(third.store.job("daily")!!.enabled)
        assertTrue(FullBackupServer.notes(third, replaced, replacesDevice = true).contains("turn off or uninstall"))

        // A phone's file: its Bridge sessions are not used here, the rest comes in.
        val phone = EncryptedBackup.wrap(
            ConfigBackup.export(env, "Trackhop test (Android)"),
            EncryptedBackup.Secrets(vault = mapOf("spotify" to Tokens(accessToken = "token-c")), web = EncryptedBackup.WebSessions(EncryptedBackup.WEB_BRIDGE, "{}", listOf("Spotify (web)"))),
            password.toCharArray(),
        )
        val fourth = ServerEnv(tmp.newFolder("fourth"), Strings(emptyMap()), "http://127.0.0.1")
        val fromPhone = FullBackupServer.import(fourth, opened(fourth, phone), replacesDevice = false, replaceSignIns = false, channels = true)
        assertTrue(fromPhone.restored.webSkipped)
        assertEquals("token-c", fourth.tokens.get("spotify")?.accessToken)
    }

    /** On a shared server, pasted cookies in a file are not restored for a person who may not use the unofficial connectors. */
    @Test fun webCookiesAreSkippedWithoutTheUnofficialPermission() {
        val text = sealed()
        val limited = ServerEnv(tmp.newFolder("limited"), Strings(emptyMap()), "http://127.0.0.1", Permissions.DEFAULT - Permissions.UNOFFICIAL)
        assertNull(FullBackupServer.webHere(limited))
        val done = FullBackupServer.import(limited, opened(limited, text), replacesDevice = false, replaceSignIns = true, channels = true)
        assertTrue(done.restored.webSkipped)
        assertNull(limited.tokens.get("ytm"))
        assertEquals("token-a", limited.tokens.get("lastfm")?.accessToken)
    }

    /** What this server writes it takes back: the File playlists (five dated copies of each) can pass the 20 MB of the other forms. */
    @Test fun aSetUpLargerThanTheOtherFormsComesBackIn() {
        Features.v2 = true
        val big = File(com.xlollx.songport.providers.LocalFilesProvider.dir(env), "big.csv")
        big.writeText("Title,Artist\n" + "A song,Somebody\n".repeat(1_400_000))
        val size = big.length()
        assertTrue(size > 21_000_000)
        val plain = get("/tools/config?download=1").body()
        big.delete()

        val dry = api("POST", "config?dryRun=true", plain)
        assertEquals(dry.body().take(200), 200, dry.statusCode())
        val read = upload(plain)
        assertEquals(read.body().take(200), 200, read.statusCode())
        val pending = Regex("""name="pending" value="([^"]+)"""").find(read.body())!!.groupValues[1]
        assertEquals(303, post("/tools/config", "action=import&pending=$pending").statusCode())
        assertEquals(size, big.length())
        assertEquals("nothing of the upload stays on the disk", emptyList<String>(), LibraryUploads.dir(env).list().orEmpty().toList())
        // The other forms keep their limit.
        assertEquals(413, post("/files/text", "text=" + "x".repeat(20_000_001)).statusCode())
    }

    /** Encrypted, it is a third larger than what it holds. */
    @Test fun anEncryptedSetUpLargerThanTheOtherFormsComesBackIn() {
        Features.v2 = true
        File(com.xlollx.songport.providers.LocalFilesProvider.dir(env), "big.csv").writeText("Title,Artist\n" + "A song,Somebody\n".repeat(920_000))
        val locked = post("/tools/config", "action=encrypted&password=$password&password2=$password").body()
        assertTrue("${locked.length}", locked.length > 20_000_000)
        val dry = api("POST", "config?dryRun=true", locked, "X-Backup-Password", password)
        assertEquals(dry.body().take(200), 200, dry.statusCode())
        assertTrue(upload(locked).body().contains("Enter its password"))
    }

    @Test fun theLargestSetUpFollowsTheMemory() {
        assertEquals("never less than before", 20_000_000, SetUpFile.limit(64L shl 20))
        assertEquals(32 shl 20, SetUpFile.limit(512L shl 20))
        assertEquals(256_000_000, SetUpFile.limit(64L shl 30))
    }

    /** The secrets of the notification channels, which a server keeps with the channels, are in its encrypted file too. */
    @Test fun theEncryptedFileCarriesTheChannelsSecrets() {
        Notify.put(env, Notify.Channel("t1", Notify.Kind.TELEGRAM, "Chat", true, setOf(Notify.Event.FAILED), mapOf("token" to "1:BOTSECRET", "chat" to "7")))
        val other = ServerEnv(tmp.newFolder("channels"), Strings(emptyMap()), "http://127.0.0.1")
        FullBackupServer.import(other, opened(other, sealed()), replacesDevice = true, replaceSignIns = false, channels = true)
        assertEquals("1:BOTSECRET", Notify.channel(other, "t1")!!.value("token"))
    }

    /** The webhook, whose address is a secret, travels in the encrypted file only; the API token only with its own tick, and never as it is typed. */
    @Test fun theWebhookAndTheApiTokenOnlyInTheEncryptedFile() {
        Features.v2 = true
        val hook = "https://hooks.example.org/a-secret-path"
        Api.setWebhook(env, hook, "signing-of-the-test", Api.EVENTS.toSet())
        val signing = env.keyValues("api")["secret"].orEmpty()
        env.keyValues("ui")["style"] = "walnut"
        val plain = get("/tools/config?download=1").body()
        assertFalse(listOf(hook, signing, token, env.keyValues("api")["token"]!!).any { it.isNotEmpty() && it in plain })

        // Another server, from the plain file: its look, and what is to be made again.
        fun server(name: String, permissions: Set<String>? = null) = ServerEnv(tmp.newFolder(name), Strings(emptyMap()), "http://127.0.0.1", permissions)
        val fromPlain = server("plain").also { e -> val r = ConfigBackup.import(e, ConfigBackup.read(plain)); val said = FullBackupServer.againLines(e, r.again)
            assertTrue("$said", said.any { it.startsWith("A webhook was set") } && said.any { it.startsWith("Scripts or apps used an API token") }) }
        assertEquals("walnut", fromPlain.keyValues("ui")["style"])

        assertTrue(get("/tools/backup").body().contains("name=\"apiToken\"> Also the API token"))
        val without = opened(server("a"), sealed()).secrets.server!!
        assertEquals(hook to null, without["webhook"] to without["token"])
        val text = post("/tools/config", "action=encrypted&password=$password&password2=$password&apiToken=on").body()
        val here = server("b")
        val o = opened(here, text)
        assertFalse("the token itself is not in it", token in o.secrets.toString())
        FullBackupServer.import(here, o, replacesDevice = false, replaceSignIns = false, channels = true)
        assertTrue(Api.authorized(here, "Bearer $token"))
        assertEquals(Api.scopes(env), Api.scopes(here))
        assertEquals(listOf(hook, signing), listOf("webhook", "secret").map { here.keyValues("api")[it] })
        assertEquals(Api.events(env), Api.events(here))

        // What a server has of its own stays, unless it is to be replaced.
        val own = server("c"); val mine = Api.newToken(own); Api.setWebhook(own, "https://mine.example.org/x", null)
        val asked = opened(own, text)
        assertTrue("${asked.conflicts}", asked.conflicts.containsAll(listOf("Webhook", "API token")))
        val kept = FullBackupServer.import(own, asked, replacesDevice = false, replaceSignIns = false, channels = true)
        assertTrue(kept.restored.kept.containsAll(listOf("Webhook", "API token")))
        assertTrue(Api.authorized(own, "Bearer $mine") && !Api.authorized(own, "Bearer $token"))
        FullBackupServer.import(own, opened(own, text), replacesDevice = false, replaceSignIns = true, channels = true)
        assertTrue(Api.authorized(own, "Bearer $token") && !Api.authorized(own, "Bearer $mine"))
        assertEquals(hook, Api.webhook(own))

        // Not for a person who may not use the API, and a webhook the server may not call is left out.
        val limited = server("d", Permissions.DEFAULT - Permissions.API)
        FullBackupServer.import(limited, opened(limited, text), replacesDevice = false, replaceSignIns = true, channels = limited.may(Permissions.API))
        assertFalse(Api.enabled(limited))
        val refusing = server("e")
        FullBackupServer.import(refusing, opened(refusing, text), replacesDevice = false, replaceSignIns = true, channels = true) { it == hook }
        assertEquals("" to true, Api.webhook(refusing) to Api.enabled(refusing))
    }

    @Test fun theApiAndTheCommandLineAskForTheTokenByName() {
        Features.v2 = true
        fun has(body: String) = opened(ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://127.0.0.1"), api("POST", "config/encrypted", body).body()).secrets.server?.containsKey("token") == true
        assertFalse(has("""{"password":"$password"}"""))
        assertTrue(has("""{"password":"$password","apiToken":true}"""))
        val dry = api("POST", "config?dryRun=true", api("POST", "config/encrypted", """{"password":"$password","apiToken":true}""").body(), "X-Backup-Password", password).body()
        assertEquals(dry, true, Json.parseToJsonElement(dry).jsonObject["apiToken"]?.jsonPrimitive?.content.toBoolean())
    }

    /** A server with no password that the network reaches hands out no file with the sign-ins; Desktop (this computer only) still does. */
    @Test fun aServerWithoutAPasswordDoesNotExportTheSignIns() {
        Features.v2 = true
        fun tryOn(loopbackOnly: Boolean): Pair<HttpResponse<String>, String> {
            val open = Web(env, Runner(env), Auth(env), null, "test").start(0, loopbackOnly)
            try {
                val at = "http://127.0.0.1:${open.address.port}"
                // Desktop: the browser Trackhop opened itself (LocalOwner), as its window does.
                val owner = if (!loopbackOnly) null else client.send(HttpRequest.newBuilder(URI(LocalOwner.openUrl(at))).GET().build(), HttpResponse.BodyHandlers.discarding())
                    .headers().firstValue("Set-Cookie").get().substringBefore(';')
                val res = client.send(
                    HttpRequest.newBuilder(URI("$at/tools/config")).header("Origin", at).header("Content-Type", "application/x-www-form-urlencoded").apply { owner?.let { header("Cookie", it) } }
                        .POST(HttpRequest.BodyPublishers.ofString("action=encrypted&password=$password&password2=$password")).build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
                val page = client.send(HttpRequest.newBuilder(URI("$at/tools/backup")).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
                return res to page
            } finally { open.stop(0) }
        }
        val (refused, page) = tryOn(loopbackOnly = false)
        assertEquals(303, refused.statusCode())
        assertTrue(location(refused), location(refused).contains("SONGPORT_PASSWORD"))
        assertFalse(page.contains("action\" value=\"encrypted\""))
        assertTrue(page.contains("SONGPORT_PASSWORD"))
        val (file, desktop) = tryOn(loopbackOnly = true)
        assertTrue(EncryptedBackup.isEncrypted(file.body()))
        assertTrue(desktop.contains("action\" value=\"encrypted\""))
    }

    @Test fun theApiExportsAndImportsWithThePasswordInAHeader() {
        Features.v2 = true
        assertEquals(400, api("POST", "config/encrypted", """{"password":"short"}""").statusCode())
        val file = api("POST", "config/encrypted", """{"password":"$password"}""")
        assertEquals(200, file.statusCode())
        assertTrue(file.headers().firstValue("Content-Disposition").orElse("").contains(".trackhop"))
        val text = file.body()
        assertTrue(EncryptedBackup.isEncrypted(text))

        assertTrue(api("POST", "config", text).body().contains("X-Backup-Password"))
        val wrong = api("POST", "config", text, "X-Backup-Password", "wrong-horse-1")
        assertEquals(400, wrong.statusCode())
        assertTrue(wrong.body().contains("Wrong password"))

        env.tokens.set("lastfm", Tokens(accessToken = "token-b"))
        val dry = Json.parseToJsonElement(api("POST", "config?dryRun=true", text, "X-Backup-Password", password).body()).jsonObject
        assertEquals("false", dry["imported"]!!.jsonPrimitive.content)
        assertEquals("true", dry["encrypted"]!!.jsonPrimitive.content)
        assertEquals(listOf("Last.fm"), dry["conflicts"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("token-b", env.tokens.get("lastfm")?.accessToken)

        val done = Json.parseToJsonElement(api("POST", "config?replaceSignIns=true&replacesDevice=true", text, "X-Backup-Password", password).body()).jsonObject
        assertEquals("true", done["imported"]!!.jsonPrimitive.content)
        assertEquals("token-a", env.tokens.get("lastfm")?.accessToken)
        // The documentation lists the call only with the feature.
        assertTrue(api("GET", "openapi.json", null).body().contains("/config/encrypted"))
        Features.v2 = false
        assertFalse(api("GET", "openapi.json", null).body().contains("/config/encrypted"))
    }

    @Test fun theCommandLineAsksThePasswordAndSendsItInAHeader() {
        Features.v2 = true
        val dir = tmp.newFolder("cli")
        val out = java.io.ByteArrayOutputStream()
        val path = File(dir, "set-up.trackhop").path
        val cliEnv = mapOf("TRACKHOP_URL" to base, "TRACKHOP_TOKEN" to token, "TRACKHOP_BACKUP_PASSWORD" to password)
        assertEquals(0, Cli.run(listOf("config", "--encrypted", path), cliEnv, java.io.PrintStream(out), java.io.PrintStream(java.io.ByteArrayOutputStream())))
        assertTrue(EncryptedBackup.isEncrypted(File(path).readText()))
        env.tokens.set("lastfm", Tokens(accessToken = "token-b"))
        out.reset()
        assertEquals(0, Cli.run(listOf("config", "import", path, "--dry-run"), cliEnv, java.io.PrintStream(out), java.io.PrintStream(java.io.ByteArrayOutputStream())))
        assertTrue(out.toString(), out.toString().contains("Nothing changed") && out.toString().contains("Last.fm"))
        out.reset()
        assertEquals(0, Cli.run(listOf("config", "import", path, "--replace-sign-ins"), cliEnv, java.io.PrintStream(out), java.io.PrintStream(java.io.ByteArrayOutputStream())))
        assertEquals("token-a", env.tokens.get("lastfm")?.accessToken)
    }

    /** A password in any script: the command line sends it as Base64, curl's raw UTF-8 is read back, Latin-1 still opens. */
    @Test fun aCyrillicPasswordTravelsInTheHeader() {
        Features.v2 = true
        val cyrillic = "пароль-12345"
        val path = File(tmp.newFolder("cli-ru"), "set-up.trackhop").path
        val cliEnv = mapOf("TRACKHOP_URL" to base, "TRACKHOP_TOKEN" to token, "TRACKHOP_BACKUP_PASSWORD" to cyrillic)
        val out = java.io.ByteArrayOutputStream()
        val err = java.io.ByteArrayOutputStream()
        assertEquals(0, Cli.run(listOf("config", "--encrypted", path), cliEnv, java.io.PrintStream(out), java.io.PrintStream(err)))
        env.tokens.set("lastfm", Tokens(accessToken = "token-b"))
        val imported = Cli.run(listOf("config", "import", path, "--replace-sign-ins"), cliEnv, java.io.PrintStream(out), java.io.PrintStream(err))
        assertEquals(err.toString(), 0, imported)
        assertEquals("token-a", env.tokens.get("lastfm")?.accessToken)
        // curl sends the UTF-8 bytes raw, the server reads them as Latin-1: read back, and Latin-1 as it came stays the second try.
        val raw = String(cyrillic.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(listOf(cyrillic, raw), backupPasswords(raw, null))
        assertEquals(listOf("é-horse-12345"), backupPasswords("é-horse-12345", null).drop(1))
        assertEquals(listOf(password), backupPasswords(password, null))

        // A password the HTTP client refuses (a control character) is never printed.
        val odd = "secret\u0001-horse-1"
        err.reset(); out.reset()
        val code = Cli.run(listOf("config", "import", path), cliEnv + ("TRACKHOP_BACKUP_PASSWORD" to odd), java.io.PrintStream(out), java.io.PrintStream(err))
        assertTrue(code != 0)
        assertFalse((out.toString() + err.toString()).contains("horse"))
    }
}
