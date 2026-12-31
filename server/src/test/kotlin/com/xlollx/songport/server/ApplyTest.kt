package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** `trackhop apply` and `trackhop export-config`: a server's whole set-up in one file. */
class ApplyTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var web: Web
    private lateinit var token: String
    private lateinit var base: String
    private val client = HttpClient.newHttpClient()

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        web = Web(env, Runner(env), Auth(env), "sekret", "test")
        server = web.start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        Features.v2 = true
        Apply.environment = { null }
        for (n in listOf("In", "Second", "Out", "Third")) File(data, "csv/$n.csv").apply { parentFile.mkdirs() }.writeText("title,artist\nSong of $n,Band\n")
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); Features.v2 = Features.START; Apply.environment = System::getenv }

    private class Answer(val code: Int, val text: String) {
        val obj: JsonObject get() = Json.parseToJsonElement(text).jsonObject
        fun s(k: String) = obj[k]?.jsonPrimitive?.content
        /** "+sync Name" for each item that is not left alone. */
        val plan: List<String> get() = obj.getValue("items").jsonArray.map { it.jsonObject }.filter { it.w("action") !in setOf("same", "left") }.map { it.w("action") + " " + it.w("kind") + " " + it.w("name") }
        fun item(name: String) = obj.getValue("items").jsonArray.map { it.jsonObject }.first { it.w("name") == name }
        fun problems() = obj.getValue("problems").jsonArray.map { it.jsonObject }.map { it.w("line") + ": " + it.w("text") }
    }

    private fun call(method: String, path: String, body: String? = null, key: String = token): Answer {
        val res = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $key").method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        return Answer(res.statusCode(), res.body())
    }

    private fun apply(file: String, dry: Boolean = false, prune: Boolean = false, yes: Boolean = false, secrets: Map<String, String> = emptyMap(), key: String = token) = call("POST", "apply", buildJsonObject {
        put("file", file.trimIndent()); if (dry) put("dryRun", true); if (prune) put("prune", true); if (yes) put("yes", true)
        if (secrets.isNotEmpty()) put("secrets", JsonObject(secrets.mapValues { JsonPrimitive(it.value) }))
    }.toString(), key)

    private class Ran(val code: Int, val out: String, val err: String) { override fun toString() = "code $code\nout: $out\nerr: $err" }
    private fun cli(vararg args: String, vars: Map<String, String> = emptyMap()): Ran {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), vars, PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return Ran(code, out.toString("UTF-8").replace("\r\n", "\n"), err.toString("UTF-8").replace("\r\n", "\n"))
    }

    /** All that is kept, as it is written: what must not move when nothing is applied. */
    private fun kept() = env.store.data.toString() + Notify.channels(env).map { it.toString() + it.values } + Api.webhook(env)

    private val everything = """
        # The whole set-up
        trackhop: 1
        schedules:
          - name: Night
            every: 1440
            at: "03:30"
        labels:
          - {name: Shared, color: "#3366aa"}
        profiles:
          - name: Careful
            strictness: strict
            studioOnly: true
            ratings: judged
        rules:
          - name: Mixed
            from:
              - {service: csv, playlist: In}
              - service: csv
                name: second
            notArtists: [Somebody]
            limit: 50
          - name: Of mixed
            from: [{service: rules, name: Mixed}]
        syncs:
          - name: Every night
            source: {service: csv, playlist: In}
            target: {service: csv, name: Out}
            savedSchedule: Night
            profile: Careful
            changes: mirror
            label: Shared
            tags: {Mood: calm}
          - name: By rules
            source: {service: rules, name: Mixed}
            target: {service: csv}
            schedule: weekly
            days: [mon, 5]
            at: "08:00"
        multi:
          - name: Everywhere
            source: {service: csv, playlist: Second}
            targets:
              - {service: csv, playlist: Third, way: keep}
              - {service: csv, way: exact}
            every: 720
        notifications:
          - name: Phone
            kind: ntfy
            events: [failed]
            settings:
              topic: my-topic
              tokenEnv: TRACKHOP_SECRET_NTFY
        webhook:
          urlEnv: TRACKHOP_SECRET_HOOK
          events: [done]
        blocklist:
          - Loud Band
          - "Quiet Band - Long Song"
        settings:
          theme: dark
          historyDays: 365
          unplayableWeekly: true
    """
    private val values = mapOf("TRACKHOP_SECRET_NTFY" to "tk_invented", "TRACKHOP_SECRET_HOOK" to "https://hooks.example.org/invented")

    @Test fun aWholeSetUpIsMadeOnceAndTheSecondTimeNothingChanges() {
        val before = kept()
        val look = apply(everything, dry = true, secrets = values)
        assertEquals(look.text, 200, look.code)
        assertEquals("false", look.s("applied"))
        assertEquals("a look changes nothing", before, kept())
        val done = apply(everything, secrets = values)
        assertEquals(done.text, 200, done.code)
        assertEquals(look.plan, done.plan)
        assertEquals(listOf("make schedule Night", "make label Shared", "make profile Careful", "make rules Mixed", "make rules Of mixed", "make sync Every night", "make sync By rules", "make multi Everywhere",
            "make channel Phone", "make webhook webhook", "change settings settings", "change blocklist blocklist"), done.plan)

        val d = env.store.data
        val night = d.jobs.first { it.name == "Every night" }
        assertEquals(d.settings.savedSchedules.single().id, night.scheduleId)
        assertEquals("03:30", night.at)
        assertTrue(night.mirrorRemovals && night.policy.strictness == 1 && night.policy.studioOnly && night.copyRatings && !night.copyComputedRatings)
        assertEquals("Out", night.target.playlistId)
        assertEquals(d.settings.labels.first { it.name == "Shared" }.id, night.label)
        assertEquals(mapOf("Mood" to "calm"), night.tags)
        val byRules = d.jobs.first { it.name == "By rules" }
        assertEquals(d.settings.ruleLists.first { it.name == "Mixed" }.id, byRules.source.playlistId)
        assertEquals(listOf(1, 5), byRules.days)
        assertEquals(listOf("In", "Second"), d.settings.ruleLists.first { it.name == "Mixed" }.from.map { it.playlistId })
        val group = d.groups.single { Nway.isGroup(it) }
        assertEquals(3, web.multiMembers(group).size)
        assertEquals("tk_invented", Notify.channels(env).single().value("token"))
        assertEquals("https://hooks.example.org/invented", Api.webhook(env))
        assertEquals("dark" to 365, d.settings.theme to d.settings.historyDays)
        assertTrue(d.settings.unplayableCheck)
        assertEquals(2, d.settings.blocklist.size)

        val after = kept()
        val again = apply(everything, secrets = values)
        assertEquals(again.text, emptyList<String>(), again.plan)
        assertEquals(after, kept())
    }

    @Test fun whatIsHereIsWrittenAsAFileThatChangesNothing() {
        assertEquals(200, apply(everything, secrets = values).code)
        env.store.upsertJob(SyncJob("made-by-hand", "Every night", PlaylistRef("csv", "Third", "Third"), PlaylistRef("csv", null, "Copy"), twoWayRemovals = false, everyMinutes = 0, enabled = false))
        val file = call("GET", "export-config").text
        assertFalse(file, values.values.any { it in file } || "invented" in file)
        assertTrue(file, "id: made-by-hand" in file && "tokenEnv: TRACKHOP_SECRET_PHONE_TOKEN" in file && "savedSchedule: Night" in file && "name: Mixed" in file)
        val before = kept()
        val again = apply(file)
        assertEquals(file + again.text, 200, again.code)
        assertEquals(file + again.text, emptyList<String>(), again.plan)
        assertEquals(before, kept())
        val some = call("GET", "export-config?only=syncs,labels").text
        assertTrue(some, "syncs:" in some && "labels:" in some && "settings:\n" !in some.lines().joinToString("\n") { it.takeIf { l -> !l.startsWith(" ") }.orEmpty() })
        assertEquals(400, call("GET", "export-config?only=everything").code)
        // On an empty server it makes the same again: the file is read there as it is.
        val other = ServerEnv(tmp.newFolder("other").also { File(data, "csv").copyRecursively(File(it, "csv")) }, Strings(emptyMap()), "http://127.0.0.1")
        val there = Web(other, Runner(other), Auth(other), "sekret", "test")
        Apply.with(there, file, mapOf("TRACKHOP_SECRET_PHONE_TOKEN" to "t", "TRACKHOP_SECRET_WEBHOOK_URL" to "https://hooks.example.org/x"), false) { a, plan -> a.run(plan, false) }
        assertEquals(file.replace(Regex("(?m)^ *id: .*\n"), ""), SetupExport.text(there).replace(Regex("(?m)^ *id: .*\n"), ""))
    }

    @Test fun aBadLineIsSaidWithItsNumberAndNothingIsApplied() {
        val before = kept()
        val r = apply("""
            schedules:
              - name: Night
                every: 5
            syncs:
              - name: One
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Out}
                shedule: daily
              - name: Two
                source: {service: csv, playlist: In}
                target: {service: nowhere, playlist: Out}
              - name: Three
                source: {service: csv, name: Not there}
                target: {service: csv, playlist: Out}
              - name: Four
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Third}
                schedule: weekly
              - name: Five
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Third}
                savedSchedule: Never made
              - name: Good
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Third}
              - name: good
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Third}
            settings:
              theme: purple
        """)
        assertEquals(r.text, 400, r.code)
        val p = r.problems()
        assertEquals(p.joinToString("\n"), listOf("3", "8", "11", "13", "18", "22", "26", "30"), p.map { it.substringBefore(':') })
        assertTrue(p.joinToString("\n"), "has no \"shedule\"" in p[1] && "nowhere" in p[2] && "Not there" in p[3] && "days" in p[4] && "Never made" in p[5] && "on line 23" in p[6])
        assertTrue(r.s("error")!!, "Line 3: " in r.s("error")!! && r.s("error")!!.endsWith("Nothing was applied."))
        assertEquals(before, kept())
        // Not YAML at all, twice the same word, another kind of file, a newer one, a section that does not exist.
        for ((text, line) in listOf("syncs: [" to null, "settings:\n  theme: dark\n  theme: light" to "3", "just words" to "1", "trackhop: 2" to "1", "synchs: []" to "1", "syncs:\n  name: x" to "1", "settings: &a\n  theme: dark" to null)) {
            val a = call("POST", "apply", buildJsonObject { put("file", text) }.toString())
            assertEquals(text + a.text, 400, a.code)
            line?.let { assertEquals(text + a.text, it, a.problems().first().substringBefore(':')) }
        }
        assertEquals(400, call("POST", "apply", "{}").code)
        assertEquals(before, kept())
    }

    @Test fun onlyWhatTheFileSaysChanges() {
        val made = call("POST", "syncs", """{"name":"Mine","source":{"service":"csv","playlist":"In"},"target":{"service":"csv","playlist":"Out"},"keepOrder":true,"schedule":"daily"}""")
        assertEquals(made.text, 201, made.code)
        val id = made.s("id")!!
        val file = """
            syncs:
              - name: mine
                source: {service: csv, playlist: In}
                target: {service: csv, playlist: Out}
                changes: mirror
                matching: {strictness: loose}
        """
        val look = apply(file, dry = true)
        val i = look.item("mine")
        assertEquals(look.text, "change", i.w("action"))
        assertEquals(look.text, setOf("changes", "matching", "name"), i.getValue("changes").jsonArray.map { it.jsonObject.w("field") }.toSet() + "name")
        assertTrue("it says that songs will go: ${look.text}", "takes out of Out" in i.getValue("notes").toString())
        assertEquals(200, apply(file).code)
        val j = env.store.job(id)!!
        assertTrue(j.mirrorRemovals && j.keepOrder && j.policy.strictness == -1)
        // Another playlist under the same name is not moved to: it is said, with its line.
        val moved = apply(file.replace("playlist: Out", "playlist: Third"))
        assertEquals(moved.text, 400, moved.code)
        assertEquals("4", moved.problems().single().substringBefore(':'))
        // Two ways, by its own switch, and back; removals stay a choice of their own.
        assertEquals(200, apply(file.replace("changes: mirror", "changes: add\n                twoWay: true")).code)
        assertTrue(env.store.job(id)!!.let { it.linkedJobId != null && !it.mirrorRemovals && !it.twoWayRemovals })
        assertEquals(emptyList<String>(), apply(file.replace("changes: mirror", "changes: add\n                twoWay: true")).plan)
        assertEquals(200, apply(file.replace("changes: mirror", "changes: add\n                twoWay: false")).code)
        assertEquals(listOf(id), env.store.data.jobs.map { it.id })
    }

    @Test fun pruneDeletesOnlyWhatAnApplyMadeAndOnlyWithAYes() {
        env.store.upsertJob(SyncJob("by-hand", "By hand", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Third", "Third")))
        assertEquals(200, apply(everything, secrets = values).code)
        val small = """
            rules:
              - name: Mixed
                from: [{service: csv, playlist: In}, {service: csv, playlist: Second}]
        """
        val plain = apply(small)
        assertEquals(plain.text, emptyList<String>(), plain.plan)
        assertEquals("true", plain.item("Every night").w("madeByFile"))
        val before = kept()
        val asked = apply(small, prune = true)
        assertEquals(asked.text, 409, asked.code)
        assertTrue(asked.s("error")!!, "Every night" in asked.s("error")!! && "By hand" !in asked.s("error")!!)
        assertEquals(before, kept())
        val gone = apply(small, prune = true, yes = true)
        assertEquals(gone.text, 200, gone.code)
        assertEquals(listOf("by-hand"), env.store.data.jobs.map { it.id })
        assertEquals(listOf("Mixed"), env.store.data.settings.ruleLists.map { it.name })
        assertTrue(env.store.data.settings.let { it.savedSchedules.isEmpty() && it.syncProfiles.isEmpty() && it.labels.none { l -> l.name == "Shared" } } && Notify.channels(env).isEmpty() && env.store.data.groups.none(Nway::isGroup))
        assertEquals(setOf("rules"), env.store.data.settings.madeByFile.map { it.substringBefore(':') }.toSet())
        assertEquals("the playlists stay as they are", "title,artist\nSong of Out,Band\n", File(data, "csv/Out.csv").readText())
        // A list a sync by hand reads stays, and says why.
        env.store.upsertJob(SyncJob("reads", "Reads it", PlaylistRef("rules", env.store.data.settings.ruleLists.single().id, "Mixed"), PlaylistRef("csv", "Third", "Third")))
        val stays = apply("blocklist: [Loud Band]", prune = true, yes = true)
        assertEquals(stays.text, "left", stays.item("Mixed").w("action"))
    }

    @Test fun aMultiSyncIsBroughtToTheFile() {
        val file = """
            multi:
              - name: All
                source: {service: csv, playlist: In}
                targets:
                  - {service: csv, playlist: Out}
                  - {service: csv, playlist: Third, way: two_way}
                schedule: daily
        """
        assertEquals(200, apply(file).code)
        assertEquals(emptyList<String>(), apply(file).plan)
        val more = file.replace("schedule: daily", "every: 360").replace("playlist: Out}", "playlist: Second}")
        val r = apply(more)
        assertEquals(r.text, listOf("change multi All"), r.plan)
        assertTrue("Out stays: ${r.text}", "it stays" in r.text)
        val g = env.store.data.groups.single()
        assertEquals(setOf("In", "Out", "Second", "Third"), web.multiMembers(g).map { it.playlist.playlistId }.toSet())
        assertTrue(Nway.members(env.store.data.jobs, g.id).all { it.down.everyMinutes == 360 })
        // Out was made by an apply: prune, with the yes, takes it away; its playlist stays.
        assertEquals(409, apply(more, prune = true).code)
        val p = apply(more, prune = true, yes = true)
        assertEquals(p.text, 200, p.code)
        assertEquals(setOf("In", "Second", "Third"), web.multiMembers(env.store.data.groups.single()).map { it.playlist.playlistId }.toSet())
        // A sync of the multi is not written as a sync.
        val part = env.store.data.jobs.first { SharedGroups.sharedSide(it) != null }
        val no = apply("syncs:\n  - name: \"${part.name}\"\n    source: {service: csv, playlist: In}\n    target: {service: csv, playlist: Out}")
        assertEquals(no.text, 400, no.code)
    }

    @Test fun aSecretIsNeverInTheFileAndOnlyItsOwnVariablesAreRead() {
        fun channel(line: String) = "notifications:\n  - name: Phone\n    kind: ntfy\n    settings:\n      topic: my-topic\n      $line"
        val plain = apply(channel("token: tk_invented"))
        assertEquals(plain.text, 400, plain.code)
        assertTrue(plain.text, plain.problems().single().startsWith("6: ") && "tokenEnv: TRACKHOP_SECRET_TOKEN" in plain.problems().single() && "tk_invented" !in plain.text)
        // Any other variable of the server is refused by its name, before it is read.
        Apply.environment = { n -> if (n.startsWith("TRACKHOP_SECRET_")) "from-the-server".takeIf { n.endsWith("HERE") } else throw AssertionError("$n was read") }
        assertEquals(400, apply(channel("tokenEnv: SONGPORT_PASSWORD")).code)
        assertEquals("not set", 400, apply(channel("tokenEnv: TRACKHOP_SECRET_NONE")).code)
        assertTrue(Notify.channels(env).isEmpty())
        assertEquals(200, apply(channel("tokenEnv: TRACKHOP_SECRET_HERE")).code)
        assertEquals("from-the-server", Notify.channels(env).single().value("token"))
        // Saved already and not set now: it stays, and that is said.
        val kept = apply(channel("tokenEnv: TRACKHOP_SECRET_NONE"))
        assertTrue(kept.text, kept.code == 200 && "is not set" in kept.text)
        assertEquals("from-the-server", Notify.channels(env).single().value("token"))
        // The command sends the values of the variables the file names from where it runs, and no others.
        val f = tmp.newFile("setup.yaml").apply { writeText(channel("tokenEnv: TRACKHOP_SECRET_MINE")) }
        val r = cli("apply", f.path, vars = mapOf("TRACKHOP_SECRET_MINE" to "from-the-command", "TRACKHOP_SECRET_OTHER" to "other"))
        assertEquals(r.toString(), 0, r.code)
        assertFalse(r.toString(), "from-the" in r.out + r.err)
        assertEquals("from-the-command", Notify.channels(env).single().value("token"))
        assertFalse(call("GET", "export-config").text, "from-the" in call("GET", "export-config").text)
    }

    @Test fun theCommandLooksFirstAndSaysWhatItDid() {
        val f = tmp.newFile("trackhop.yaml").apply { writeText(everything.trimIndent()) }
        val before = kept()
        val look = cli("apply", f.path, "--dry-run", vars = values)
        assertEquals(look.toString(), 0, look.code)
        assertTrue(look.out, "  + sync \"Every night\"" in look.out && "Would make 9" in look.out && "Nothing was changed." in look.out)
        assertEquals(before, kept())
        val done = cli("apply", f.path, vars = values)
        assertTrue(done.toString(), done.code == 0 && "Done: 9 made, 2 changed" in done.out)
        val out = File(tmp.root, "out.yaml")
        assertEquals(0, cli("export-config", out.path).code)
        assertTrue(cli("apply", out.path).out.contains("Done: 0 made, 0 changed"))
        assertTrue(cli("export-config", "--only", "rules").out.let { "rules:" in it && "syncs:" !in it })
        // Nothing is deleted without --yes, and it says so.
        f.writeText("settings:\n  theme: dark\n")
        val prune = cli("apply", f.path, "--prune")
        assertTrue(prune.toString(), prune.code == 1 && "  - sync \"Every night\"" in prune.out && "add --yes" in prune.err)
        assertTrue(env.store.data.jobs.isNotEmpty())
        assertEquals(0, cli("apply", f.path, "--prune", "--yes").code)
        assertTrue(env.store.data.jobs.isEmpty())
        f.writeText("settings:\n  theme: purple\n")
        val bad = cli("apply", f.path)
        assertTrue(bad.toString(), bad.code == 1 && "Line 2: " in bad.err && "Nothing was applied." in bad.err)
        assertEquals(2, cli("apply").code)
        assertEquals(2, cli("apply", "/nowhere/at/all.yaml").code)
    }

    @Test fun onlyAFullTokenAppliesAndAnyReads() {
        val reader = Api.newToken(env, "reader", setOf("read"))
        assertEquals(200, call("GET", "export-config", key = reader).code)
        assertEquals(403, apply("settings:\n  theme: dark", key = reader).code)
        assertEquals(405, call("GET", "apply").code)
        assertEquals(405, call("POST", "export-config", "{}").code)
    }

    /** Whatever PATCH /settings takes is known to the file, by the same name, so that a new setting is not forgotten here. */
    @Test fun everySettingIsInTheFile() {
        val left = web.settingsJson().keys - SetupWords.SETTINGS.keys
        assertEquals("settings the file does not know", READ_ONLY, left)
    }

    private companion object {
        /** What GET /settings says and nobody sets there. */
        val READ_ONLY = emptySet<String>()
        fun JsonObject.w(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
    }
}
