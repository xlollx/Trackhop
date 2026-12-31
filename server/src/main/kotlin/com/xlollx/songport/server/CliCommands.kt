package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.PrintStream
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The commands of `trackhop` (Cli.kt), each a call or a few to the API: plain text for people, the
 * API's own JSON with --json (and for the MCP tools, Mcp.kt, which run these same commands). Syncs,
 * runs and their review, services and playlists, files and their name patterns, the set-up, the
 * notifications and the webhook, the settings, the numbers and the background tasks.
 */
internal class CliCommands(
    val api: Cli.Client, val out: PrintStream, val asJson: Boolean,
    /** The encrypted backup's password, asked when needed ([Cli.backupPassword]); none for the MCP tools. */
    private val password: (prompt: String, twice: Boolean) -> CharArray? = { _, _ -> null },
    /** Where a remark about a command goes, never among what it answers; null for the MCP tools. */
    val err: PrintStream? = null,
) {
    fun run(command: String, p: List<String>, o: Cli.Opts = Cli.Opts()): Int = when (command) {
        "status" -> status()
        "syncs", "list", "ls" -> syncs(o)
        "show" -> show(one(p, "show <sync>"))
        "run" -> runSyncs(p, o.has("all"), o.has("wait"), o.has("anyway"), group(o), o.has("confirm-removals"), o.has("retry-not-found"))
        "enable", "disable" -> toggle(one(p, "$command <sync>"), command == "enable")
        "continue" -> { need(p, 2, "continue <sync> <on|off>"); continues(p.dropLast(1).joinToString(" "), p.last()) }
        "new" -> newSync(p, o).also { unused(o) }
        "edit" -> editSync(p, o).also { unused(o) }
        "delete", "rm" -> deleteSync(one(p, "delete <sync>"), o.has("yes"))
        "move" -> { need(p, 2, "move <sync> <position|up|down|top|bottom>"); move(p.dropLast(1).joinToString(" "), p.last()) }
        "stop" -> if (o.has("all")) stopAll(p) else runState(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop stop <sync> | --all") }, command)
        "pause", "resume" -> if (o.has("all")) holdAll(p, command) else runState(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop $command <sync> | --all") }, command)
        "preview" -> preview(one(p, "preview <sync>"))
        "runs" -> runs(p.takeIf { it.isNotEmpty() }?.joinToString(" "), o)
        "report" -> if (p.isEmpty()) issue(o) else report(p.joinToString(" "))
        "review" -> review(p, o)
        "services" -> if (p.firstOrNull() == "signin") { need(p, 2, "services signin <service> [--store music.amazon.com]"); signIn(p.drop(1).joinToString(" "), o.value("store")) } else if (p.firstOrNull() == "add" || p.firstOrNull() == "remove") CliRadio(this).services(p, o) else if (p.firstOrNull() == "profile") { need(p, 2, "services profile <service> [<profile>]"); profile(p[1], p.drop(2).joinToString(" ").takeIf { it.isNotEmpty() }) } else services(p.joinToString(" "), o.value("kind"))
        "catalog" -> catalog(p.joinToString(" "), o)
        "playlists" -> playlists(one(p, "playlists <service>"), o.has("folders"))
        "reconnect" -> reconnect(one(p, "reconnect <service>"))
        "profiles" -> { need(p, 1, "profiles <service> [<profile>]"); profiles(p[0], p.drop(1).joinToString(" ").takeIf { it.isNotEmpty() }) }
        "tracks" -> { need(p, 2, "tracks <service> <playlist>"); tracks(p[0], p[1]) }
        "add", "remove" -> { need(p, 3, "$command <service> <playlist> <track>..."); edit(command, p[0], p[1], p.drop(2)) }
        "create" -> { need(p, 2, "create <service> <name>"); create(p[0], p.drop(1).joinToString(" ")) }
        "search" -> { need(p, 2, "search <service> <words>..."); search(p[0], p.drop(1).joinToString(" "), o) }
        "convert" -> { need(p, 2, "convert <service> <track>..."); convert(p[0], p.drop(1)) }
        "duplicates" -> { need(p, 2, "duplicates <service> <playlist> [--remove]"); duplicates(p[0], p[1], o) }
        "mbtags" -> mbTags(p.joinToString(" ").takeIf { it.isNotEmpty() })
        "releases" -> { need(p, 2, "releases <service> <playlist> [--days 7|30|90] [--upcoming]"); releases(p[0], p.drop(1).joinToString(" "), o) }
        "wanted" -> when (p.firstOrNull()) {
            "lidarr-send" -> lidarrSend(o)
            "rescan" -> followTask(api.post("wanted/rescan").jsonObject.s("task"), o.has("wait"), "Your server reads its files again")
            else -> wanted(o)
        }
        "records" -> { need(p, 2, "records <service> <playlist> [--currency EUR] [--kind all|records|merch]"); records(p[0], p.drop(1).joinToString(" "), o) }
        "concerts" -> { need(p, 2, "concerts <service> <playlist> [--country IT]"); concerts(p[0], p.drop(1).joinToString(" "), o) }
        "setlists" -> { need(p, 2, "setlists <service> <playlist>"); setlists(p[0], p.drop(1).joinToString(" "), o.value("artists")) }
        "export" -> { need(p, 2, "export <service> <playlist> [<file>]"); export(p[0], p[1], p.getOrNull(2), o) }
        "files" -> filesCommand(p, o)
        "import" -> import(one(p, "import <file>"), o)
        "patterns" -> patterns(p, o)
        "backup" -> backup(o.has("wait"))
        "config" -> when {
            p.firstOrNull() == "import" -> configImport(p.drop(1).joinToString(" ").ifEmpty { throw Cli.Failure(2, "usage: trackhop config import <file> [--dry-run]") }, o.has("dry-run"), o)
            // 1.18 (Features.v2): the set-up with its sign-ins, encrypted with a password.
            o.has("encrypted") -> if (Features.v2) configEncrypted(p.firstOrNull(), o) else throw Cli.Failure(2, "unknown option --encrypted")
            else -> config(p.firstOrNull(), o.has("history"))
        }
        "reset" -> reset(o)
        "notify" -> notify(p, o)
        "webhook" -> webhook(p, o)
        "settings" -> settings(p)
        "stats" -> stats()
        "statistics" -> if (p.firstOrNull() == "runs") historyRuns(p.drop(1).joinToString(" ").takeIf { it.isNotEmpty() }, o) else statistics(o)
        "tasks" -> tasks()
        "task" -> task(one(p, "task <id>"))
        "log" -> log(o)
        "diagnostics" -> diagnostics(o)
        "signature" -> signature(p, o)
        "play-counts" -> playCounts(p, o)
        "crowded" -> crowded()
        "spread" -> spread(o.has("apply"))
        "multi" -> CliMulti(this).run(p, o)
        else -> CliConn(this).run(command, p, o) ?: CliRadio(this).run(command, p, o) ?: CliV2(this).run(command, p, o) ?: CliParity(this).run(command, p, o) ?: CliNotifications(this).run(command, p, o) ?: CliBlocklist(this).run(command, p, o) ?: CliUpdater(this).run(command, p, o) ?: CliAssistants(this).run(command, p, o) ?: CliPlugins(this).run(command, p, o) ?: CliCommunity(this).run(command, p, o) ?: CliDiy(this).run(command, p, o) ?: throw Cli.Failure(2, "unknown command \"$command\". See: trackhop help")
    }

    private fun need(p: List<String>, n: Int, form: String) { if (p.size < n) throw Cli.Failure(2, "usage: trackhop $form") }
    private fun one(p: List<String>, form: String): String { need(p, 1, form); return p.joinToString(" ") }
    private fun print(e: JsonElement) = out.println(pretty.encodeToString(JsonElement.serializer(), e))
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
    private fun whenAt(ms: Long?) = if (ms == null || ms <= 0) "never" else time.format(Instant.ofEpochMilli(ms))

    private fun status(): Int {
        val s = api.get("status").jsonObject
        if (asJson) return print(s).let { 0 }
        val running = s["running"]?.jsonArray?.size ?: 0
        out.println("Trackhop ${s.s("version")}")
        out.println("${s.n("syncs")} syncs, ${if (running == 0) "none running" else "$running running"}, last run ${whenAt(s.l("lastRun"))}")
        // Cut short by a restart of Trackhop: said until run again; nothing restarts by itself.
        (s["interrupted"] as? JsonArray)?.map { it.jsonObject }?.forEach { m ->
            out.println("Interrupted by a restart: ${m.s("title")} (${if (m.s("kind") == "sync") "run it again: trackhop run \"${m.s("title")}\"" else "a tool: start it again"})")
        }
        return 0
    }

    private fun allSyncs() = api.get("syncs").jsonArray.map { it.jsonObject }

    /** The sync named [ask]: its id, its exact name, or the only one whose name starts with or holds it. */
    internal fun sync(ask: String): JsonObject {
        val list = allSyncs()
        list.firstOrNull { it.s("id") == ask }?.let { return it }
        val exact = list.filter { it.s("name").equals(ask, ignoreCase = true) }
        if (exact.size == 1) return exact[0]
        val partial = exact.ifEmpty { list.filter { it.s("name").startsWith(ask, ignoreCase = true) } }
            .ifEmpty { list.filter { it.s("name").contains(ask, ignoreCase = true) } }
        return when (partial.size) {
            1 -> partial[0]
            0 -> throw Cli.Failure(1, "no sync called \"$ask\". See: trackhop syncs")
            else -> throw Cli.Failure(1, "\"$ask\" could be ${partial.joinToString(", ") { "\"${it.s("name")}\" (${it.s("id")})" }}: say which, by its name or id")
        }
    }

    private fun route(o: JsonObject): String {
        fun side(k: String) = o[k]?.jsonObject?.let { "${it.s("serviceName")}: ${it.s("playlist")}" }.orEmpty()
        val radio = o["radio"] as? JsonObject
        val from = if (radio != null) "Radio: ${radio.s("station")}" else side("source")
        return "$from -> ${side("target")}"
    }

    private fun result(r: JsonObject?): String {
        if (r == null) return "no runs yet"
        if (!r.b("ok")) return "failed: ${r.s("error")}"
        if (r.b("stopped")) return "stopped before it started"
        val extra = listOfNotNull(
            r.n("notFound").takeIf { it > 0 }?.let { "$it not found" },
            r.n("toCheck").takeIf { it > 0 }?.let { "$it to check" },
        )
        return (listOf("+${r.n("added")} -${r.n("removed")}") + extra + listOfNotNull(r.n("heldRemovals").takeIf { it > 0 }?.let { "$it removals held back (trackhop preview, then run --confirm-removals)" })).joinToString(", ")
    }

    /**
     * The group --tag, --label and --favorite ask for, as the API's query ("" for none): a tag is
     * KEY=VALUE (or KEY:VALUE), or a key alone.
     */
    private fun group(o: Cli.Opts): String {
        val tags = o.all("tag").map { t -> com.xlollx.songport.sync.Labels.parseTag(t)?.let { (k, v) -> if (v == null) k else "$k:$v" } ?: throw Cli.Failure(2, "--tag takes KEY=VALUE, or a key alone") }
        return listOfNotNull(
            tags.takeIf { it.isNotEmpty() }?.let { "tag=" + enc(it.joinToString(",")) },
            o.value("label")?.let { "label=" + enc(it) },
            "favorite=true".takeIf { o.has("favorite") },
        ).joinToString("&")
    }

    /** A sync's label and tags on one line, "" without them. */
    private fun groups(o: JsonObject): String = (
        listOfNotNull(o["labelName"].str()?.let { "label $it" }, "starred".takeIf { o.b("favorite") }) +
            (o["tags"] as? JsonObject)?.entries.orEmpty().map { (k, v) -> v.str().orEmpty().let { if (it.isEmpty()) k else "$k=$it" } }
        ).joinToString(", ")

    private fun syncs(o: Cli.Opts = Cli.Opts()): Int {
        val wanted = group(o)
        val list = if (wanted.isEmpty()) allSyncs() else api.get("syncs?$wanted").jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        if (list.isEmpty()) out.println(if (wanted.isEmpty()) "No syncs yet: make one on Trackhop's page." else "No sync matches.")
        for (o in list) {
            val state = when { o.b("running") -> "running"; !o.b("enabled") -> "off"; else -> o.s("schedule") }
            out.println("${o.s("name")}  [$state]")
            out.println("  ${route(o)}")
            groups(o).takeIf { it.isNotEmpty() }?.let { out.println("  $it") }
            out.println("  last ${whenAt(o.l("lastRun"))}: ${result(o["lastResult"] as? JsonObject)}" +
                (o.l("nextRun")?.let { ", next ${whenAt(it)}" } ?: ""))
        }
        return 0
    }

    private fun show(ask: String): Int {
        val o = api.get("syncs/${enc(sync(ask).s("id"))}").jsonObject
        if (asJson) return print(o).let { 0 }
        out.println("${o.s("name")}  (${o.s("id")})")
        out.println("  ${route(o)}")
        out.println("  schedule ${o.s("schedule")}${if (o.b("archive")) ", keeps every track (archive)" else if (o.b("mirrorRemovals")) ", mirrors removals" else ""}${pair(o)}${if (!o.b("enabled")) ", off" else ""}${if (o.b("running")) ", running now" else ""}")
        (o["radio"] as? JsonObject)?.let { out.println("  listens ${it.s("window")}") }
        matchingLine(o).takeIf { it.isNotEmpty() }?.let { out.println("  matching: $it") }
        groups(o).takeIf { it.isNotEmpty() }?.let { out.println("  $it") }
        o.l("nextRun")?.let { out.println("  next run ${whenAt(it)}") }
        continuesText(o)?.let { out.println("  $it") }
        val runs = o["runs"]?.jsonArray.orEmpty()
        if (runs.isNotEmpty()) out.println("Runs:")
        for (r in runs.map { it.jsonObject }) out.println("  ${whenAt(r.l("started"))}  ${result(r)}")
        return 0
    }

    private fun runSyncs(p: List<String>, all: Boolean, wait: Boolean, anyway: Boolean = false, group: String = "", confirmRemovals: Boolean = false, retryNotFound: Boolean = false): Int {
        if (!all && p.isEmpty() && group.isEmpty()) throw Cli.Failure(2, "usage: trackhop run <sync>... | --all | --tag KEY=VALUE [--wait]")
        // Held removals are confirmed sync by sync, by its name: never for a whole group at once.
        if (confirmRemovals && (all || group.isNotEmpty())) throw Cli.Failure(2, "--confirm-removals is for syncs you name: trackhop run <sync> --confirm-removals")
        if (retryNotFound && (all || group.isNotEmpty())) throw Cli.Failure(2, "--retry-not-found is for syncs you name: trackhop run <sync> --retry-not-found")
        if (group.isNotEmpty() && (all || p.isNotEmpty())) throw Cli.Failure(2, "name the syncs, or say --all, or give a group (--tag, --label, --favorite): one of the three")
        // A group: the syncs with that tag or label, those turned on (as Run all).
        val targets = when {
            group.isNotEmpty() -> api.get("syncs?$group").jsonArray.map { it.jsonObject }.filter { it.b("enabled") }
            all -> allSyncs().filter { it.b("enabled") }
            else -> p.map { sync(it) }
        }
        // Stopped before its turn, a sync has no new last result: the newest run in its history says so.
        fun neverStarted(o: JsonObject) = (o["runs"] as? JsonArray)?.firstOrNull()?.jsonObject?.takeIf { it.b("stopped") }
        val stoppedBefore = if (wait) targets.associate { it.s("id") to neverStarted(api.get("syncs/${enc(it.s("id"))}").jsonObject)?.s("id") } else emptyMap()
        if (group.isNotEmpty()) { if (targets.isNotEmpty()) api.post("syncs/run?$group") }
        else if (all) api.post("syncs/run-all") else targets.forEach {
            val body = if (confirmRemovals || retryNotFound) buildJsonObject { if (confirmRemovals) put("confirmRemovals", true); if (retryNotFound) put("retryNotFound", true) } else null
            api.post("syncs/${enc(it.s("id"))}/run" + (if (anyway) "?anyway=true" else ""), body)
        }
        if (!wait) {
            if (asJson) print(buildJsonObject { put("started", buildJsonArray { targets.forEach { add(it.s("id")) } }) })
            else out.println("Started: ${targets.joinToString(", ") { it.s("name") }.ifEmpty { if (group.isEmpty()) "nothing (no syncs turned on)" else "nothing (no sync turned on matches)" }}")
            return 0
        }
        if (!asJson) out.println("Running ${targets.joinToString(", ") { it.s("name") }}...")
        val before = targets.associate { it.s("id") to (it["lastResult"] as? JsonObject)?.s("id") }
        val done = HashMap<String, JsonObject>()
        val deadline = System.currentTimeMillis() + 6 * 3600_000L
        while (done.size < targets.size && System.currentTimeMillis() < deadline) {
            Thread.sleep(2000)
            for (t in targets) {
                val id = t.s("id")
                if (id in done) continue
                val o = api.get("syncs/${enc(id)}").jsonObject
                val stopped = neverStarted(o)?.takeIf { it.s("id") != stoppedBefore[id] }
                val last = stopped ?: o["lastResult"] as? JsonObject
                if (!o.b("running") && last != null && (stopped != null || last.s("id") != before[id])) {
                    done[id] = JsonObject(o + ("lastResult" to last))
                    if (!asJson) out.println("${o.s("name")}: ${result(last)}")
                }
            }
        }
        if (asJson) print(JsonArray(done.values.map { o -> buildJsonObject { put("id", o.s("id")); put("name", o.s("name")); put("result", o["lastResult"] ?: JsonNull) } }))
        if (done.size < targets.size) throw Cli.Failure(1, "still running after 6 hours: ${targets.filter { it.s("id") !in done }.joinToString(", ") { it.s("name") }}")
        return Cli.runExit(done.values.map { it["lastResult"] as? JsonObject })
    }

    private fun toggle(ask: String, on: Boolean): Int {
        val o = api.post("syncs/${enc(sync(ask).s("id"))}/${if (on) "enable" else "disable"}").jsonObject
        if (asJson) print(o) else out.println("${o.s("name")}: ${if (on) "on (${o.s("schedule")})" else "off"}")
        return 0
    }

    private fun allServices() = api.get("services").jsonArray.map { it.jsonObject }

    internal fun service(ask: String): JsonObject {
        val list = allServices()
        return list.firstOrNull { it.s("id") == ask }
            ?: list.firstOrNull { it.s("name").equals(ask, ignoreCase = true) }
            ?: list.filter { it.s("id").startsWith(ask, ignoreCase = true) || it.s("name").startsWith(ask, ignoreCase = true) }.singleOrNull()
            // A service by its id even when it is not on the list (File, a public-link source).
            ?: runCatching { api.get("services/${enc(ask.lowercase())}").jsonObject }.getOrNull()?.takeIf { it.s("id").isNotEmpty() }
            ?: throw Cli.Failure(1, "no service \"$ask\" here. See: trackhop services")
    }

    private fun services(find: String = "", kind: String? = null): Int {
        val list = if (find.isEmpty() && kind == null) allServices()
            else api.get("services?q=${enc(find)}${kind?.let { "&kind=${enc(it)}" } ?: ""}").jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        if (list.isEmpty()) out.println(if (find.isEmpty() && kind == null) "No services added yet: add them on Trackhop's page, Services." else "No service matches.")
        for (o in list) out.println("${o.s("name")}  (${o.s("id")})  ${when {
            o.s("serviceId") == "radio" -> "radio: ${o.s("station")}, ${o.s("stream")}"
            o.s("serviceId") == "shazam" -> "Shazam: My Shazam Tracks on Spotify or Apple Music"
            o.b("connected") -> "connected" + (o["account"].str()?.let { " as $it" } ?: "")
            else -> "not connected"
        }}${if (o.b("web")) ", unofficial" else ""}")
        return 0
    }

    /** YouTube Music (web): the profiles with how much music each holds and the one the music seems to be on; with [ask], use that one. */
    private fun profiles(serviceAsk: String, ask: String?): Int {
        val s = service(serviceAsk)
        val r = api.get("services/${enc(s.s("id"))}/channels").jsonObject
        val list = r["channels"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        if (ask != null) {
            val c = list.firstOrNull { it.s("id") == ask } ?: list.firstOrNull { it.s("name").equals(ask, ignoreCase = true) }
                ?: throw Cli.Failure(1, "no profile \"$ask\". See: trackhop profiles ${s.s("id")}")
            val done = api.post("services/${enc(s.s("id"))}/channels", kotlinx.serialization.json.buildJsonObject { put("id", c.s("id")) })
            if (asJson) return print(done).let { 0 }
            out.println("${s.s("name")} now uses ${c.s("name")}.")
            return 0
        }
        if (asJson) return print(r).let { 0 }
        val current = r.s("current"); val suggested = r.s("suggested")
        for (c in list) {
            val counts = listOfNotNull(
                (c["playlists"] as? JsonPrimitive)?.intOrNull?.let { if (it == 1) "1 playlist" else "$it playlists" },
                (c["likedSongs"] as? JsonPrimitive)?.intOrNull?.let { if (it == 1) "1 liked song" else "$it liked songs" },
            ).joinToString(", ")
            val mark = if (c.s("id") == current) "* " else "  "
            out.println("$mark${c.s("name")}  (${if (c.b("own")) "own channel" else c.s("byline").ifEmpty { "brand account" }})${if (counts.isNotEmpty()) "  $counts" else ""}  ${c.s("id")}")
        }
        if (suggested.isNotEmpty()) list.firstOrNull { it.s("id") == suggested }?.let {
            out.println("The profile in use is empty; your music seems to be on ${it.s("name")}: trackhop profiles ${s.s("id")} \"${it.s("name")}\"")
        }
        return 0
    }

    /** "Which service?" on the command line: every service that can be added, by category, or those matching [words]. */
    private fun catalog(words: String, o: Cli.Opts): Int {
        val params = listOfNotNull(words.takeIf { it.isNotBlank() }?.let { "q=${enc(it)}" }, o.value("category")?.let { "category=${enc(it)}" })
        val list = api.get("catalog" + if (params.isEmpty()) "" else "?" + params.joinToString("&")).jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        if (list.isEmpty()) out.println("No service found.")
        for (f in list) {
            val routes = f["routes"]!!.jsonArray.map { it.jsonObject }
            val add = routes.mapNotNull { it["add"].str() }.joinToString(", ").ifEmpty { "added" }
            out.println("${f.s("name")}  [${f.s("categoryName")}]  $add")
        }
        return 0
    }

    /** Deezer (web) on a Family account: its profiles, or (with [ask], an id or a name) act as another (#82). */
    /** "Reconnect": the session renewed now, or the account signed out with where to sign in again. */
    private fun reconnect(serviceAsk: String): Int {
        val s = service(serviceAsk)
        val r = api.post("services/${enc(s.s("id"))}/reconnect").jsonObject
        if (asJson) return print(r).let { 0 }
        out.println(r.s("message"))
        if (r.b("signedOut")) out.println("Sign in again: ${r.s("signIn")}")
        return if (r.b("renewed")) 0 else 1
    }

    /** The window of this computer's browser, waited for until its user is done with it. */
    private fun signIn(serviceAsk: String, store: String?): Int {
        val path = "services/${enc(service(serviceAsk).s("id"))}/signin"
        var r = api.send("POST", path, buildJsonObject { if (store != null) put("store", store) }).jsonObject
        if (!asJson) out.println("A window of your browser opens on the service's page. Sign in there as you always do, then close it.")
        while (r.s("state") in setOf("opening", "open", "checking")) { Thread.sleep(1_000); r = api.get(path).jsonObject }
        if (asJson) return print(r).let { if (r.s("state") == "done") 0 else 1 }
        out.println(if (r.s("state") == "done") "Signed in${r.s("account").takeIf { it.isNotEmpty() }?.let { " as $it" } ?: ""}." else r.s("message").ifEmpty { "The sign-in did not finish." })
        return if (r.s("state") == "done") 0 else 1
    }

    private fun profile(serviceAsk: String, ask: String?): Int {
        val s = service(serviceAsk)
        val path = "services/${enc(s.s("id"))}/profile"
        val r = (if (ask == null) api.get(path) else api.send("PUT", path, buildJsonObject { put("profile", ask) })).jsonObject
        if (asJson) return print(r).let { 0 }
        val list = r["profiles"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        if (list.isEmpty()) out.println("${s.s("name")} is not a Deezer Family account: there is no profile to choose.")
        for (o in list) out.println("${if (o.b("selected")) "* " else "  "}${o.s("name")}  (${o.s("id")})${if (o.b("holder")) "  account holder" else ""}")
        return 0
    }

    private fun allPlaylists(serviceId: String) = api.get("services/${enc(serviceId)}/playlists").jsonArray.map { it.jsonObject }

    internal fun playlist(serviceId: String, ask: String): JsonObject {
        val list = allPlaylists(serviceId)
        return list.firstOrNull { it.s("id") == ask }
            ?: list.filter { it.s("name").equals(ask, ignoreCase = true) }.let { if (it.size > 1) throw Cli.Failure(1, "more than one playlist is called \"$ask\": use its id (trackhop playlists $serviceId)") else it.firstOrNull() }
            ?: throw Cli.Failure(1, "no playlist \"$ask\". See: trackhop playlists $serviceId")
    }

    private fun playlists(ask: String, folders: Boolean): Int {
        val s = service(ask)
        val list = if (folders) api.get("services/${enc(s.s("id"))}/playlists?folders=1").jsonArray.map { it.jsonObject } else allPlaylists(s.s("id"))
        if (asJson) return print(JsonArray(list)).let { 0 }
        for (o in list) out.println("${(o["folders"] as? JsonArray).orEmpty().joinToString("") { it.jsonObject.s("name") + " / " }}${o.s("name")}  (${o.n("tracks")} tracks)  ${o.s("id")}")
        return 0
    }

    private fun line(t: JsonObject) = "${t["artists"]?.jsonArray?.mapNotNull { it.str() }.orEmpty().joinToString(", ")} - ${t.s("title")}"

    private fun tracks(serviceAsk: String, playlistAsk: String): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        val list = api.get("services/${enc(s.s("id"))}/playlists/${enc(pl.s("id"))}/tracks").jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        list.forEachIndexed { i, t -> out.println("${i + 1}. ${line(t)}") }
        return 0
    }

    private fun edit(command: String, serviceAsk: String, playlistAsk: String, wanted: List<String>): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        val body = buildJsonObject { put("tracks", buildJsonArray { wanted.forEach { add(it) } }) }
        val path = "services/${enc(s.s("id"))}/playlists/${enc(pl.s("id"))}/tracks" + if (command == "remove") "/remove" else ""
        val r = api.post(path, body).jsonObject
        if (asJson) return print(r).let { 0 }
        val changed = r[if (command == "add") "added" else "removed"]?.jsonArray.orEmpty().map { it.jsonObject }
        changed.forEach { out.println("${if (command == "add") "+" else "-"} ${line(it)}") }
        r["alreadyThere"]?.jsonArray?.forEach { out.println("= ${it.str()} (already there)") }
        r["notFound"]?.jsonArray?.forEach { out.println("? ${it.str()} (not found)") }
        return 0
    }

    private fun create(serviceAsk: String, name: String): Int {
        val s = service(serviceAsk)
        val r = api.post("services/${enc(s.s("id"))}/playlists", buildJsonObject { put("name", name) }).jsonObject
        if (asJson) print(r) else out.println("Created \"${r.s("name")}\" on ${s.s("name")}: ${r.s("id")}")
        return 0
    }

    private fun files(): Int {
        val list = api.get("files").jsonArray
        if (asJson) return print(list).let { 0 }
        list.forEach { out.println(it.str()) }
        return 0
    }

    private fun import(path: String, o: Cli.Opts): Int {
        val f = File(path)
        if (!f.isFile) throw Cli.Failure(2, "no file at $path")
        o.value("update")?.let { return updateFrom(f, it, o) }
        // Streamed from disk: a file can be any size, whatever its format (#67).
        val filters = listOf("genre" to "genre", "year" to "year", "rating" to "rating", "most-played" to "mostPlayed", "played-at-least" to "playedAtLeast", "added-months" to "addedMonths", "artist" to "artist", "bpm" to "bpm", "name" to "name")
            .mapNotNull { (flag, key) -> o.value(flag)?.let { "$key=${enc(it)}" } }
        val query = (listOfNotNull(o.value("playlists")?.let { "playlists=${enc(it)}" }, "whole=true".takeIf { o.has("whole") }, "preview=true".takeIf { o.has("preview") }) + filters).joinToString("&")
        val r = Json.parseToJsonElement(api.rawFile("PUT", "files/${enc(f.name)}" + (if (query.isEmpty()) "" else "?$query"), f)).jsonObject
        if (asJson) return print(r).let { 0 }
        if (r["matches"] != null) {
            out.println("${r.n("matches")} songs match (${r.s("name")})")
            r["examples"]?.jsonArray?.forEach { out.println("  ${it.str().orEmpty()}") }
            return 0
        }
        val files = r["files"]?.jsonArray
        if (files == null) out.println("Imported ${f.name}: ${r.n("tracks")} tracks")
        else files.forEach { e -> out.println("Imported ${e.jsonObject.s("name")}: ${e.jsonObject.n("tracks")} tracks") }
        return 0
    }

    /** "import FILE --update NAME" (#267): the songs of a File playlist replaced by the file's. */
    private fun updateFrom(f: File, ask: String, o: Cli.Opts): Int {
        // An older Trackhop would leave "update" out and import a second playlist.
        if (api.get("status").jsonObject["features"]?.jsonArray.orEmpty().none { it.str() == "fileUpdate" }) throw Cli.Failure(1, "this Trackhop is older than 2.6.0: update it first")
        val name = file(ask)
        val query = listOfNotNull("update=${enc(name)}", "preview=true".takeIf { o.has("preview") }, "anyway=true".takeIf { o.has("anyway") }).joinToString("&")
        val r = Json.parseToJsonElement(api.rawFile("PUT", "files/${enc(f.name)}?$query", f)).jsonObject
        if (asJson) return print(r).let { 0 }
        out.println("${if (o.has("preview")) "Would update" else "Updated"} $name: +${r.n("added")} added, ${r.n("removed")} removed, ${r.n("same")} the same")
        if (o.has("preview")) {
            r["addedSongs"]?.jsonArray?.forEach { out.println("  + ${it.str().orEmpty()}") }
            r["removedSongs"]?.jsonArray?.forEach { out.println("  - ${it.str().orEmpty()}") }
            r["asks"].str()?.let { out.println(if (it == "another") "None of its songs is in the file: it may be another playlist. --anyway replaces them all." else "Many songs would go: is the file whole? --anyway takes them out.") }
        } else if (r.b("updated")) out.println("To go back: trackhop files undo \"${name.removeSuffix(".csv")}\"")
        return 0
    }

    private fun backup(wait: Boolean): Int {
        val task = api.post("backup").jsonObject.s("task")
        if (!wait) {
            if (asJson) print(buildJsonObject { put("task", task) }) else out.println("Backup started.")
            return 0
        }
        if (!asJson) out.println("Backing up...")
        while (true) {
            Thread.sleep(2000)
            val t = api.get("tasks/${enc(task)}").jsonObject
            if (!t.b("done")) continue
            if (asJson) print(t) else out.println(t["error"].str()?.let { "Backup failed: $it" } ?: "Backup done.")
            return if (t["error"].str() == null) 0 else 1
        }
    }

    private fun allChannels() = api.get("notifications").jsonArray.map { it.jsonObject }

    /** The channel named [ask]: its id, or its name (exact, then the only one that starts with it). */
    private fun channel(ask: String): JsonObject {
        val list = allChannels()
        return list.firstOrNull { it.s("id") == ask }
            ?: list.filter { it.s("name").equals(ask, ignoreCase = true) }.let { if (it.size > 1) throw Cli.Failure(1, "more than one channel is called \"$ask\": use its id (trackhop notify)") else it.firstOrNull() }
            ?: list.filter { it.s("name").startsWith(ask, ignoreCase = true) }.singleOrNull()
            ?: throw Cli.Failure(1, "no notification channel \"$ask\". See: trackhop notify")
    }

    /** --name, --set key=value (repeated) and --events a,b as the API's channel body. */
    private fun channelBody(kind: String?, o: Cli.Opts) = buildJsonObject {
        kind?.let { put("kind", it) }
        o.value("name")?.let { put("name", it) }
        o.value("events")?.let { e -> put("events", buildJsonArray { e.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) } }) }
        val set = o.all("set")
        if (set.isNotEmpty()) put("settings", buildJsonObject {
            set.forEach { kv ->
                if ('=' !in kv) throw Cli.Failure(2, "--set takes key=value (see: trackhop notify kinds)")
                put(kv.substringBefore('=').trim(), kv.substringAfter('='))
            }
        })
    }

    private fun showChannel(o: JsonObject) {
        val events = o["events"]?.jsonArray?.mapNotNull { it.str() }.orEmpty()
        val state = when { !o.b("ready") -> "needs its token"; o.b("enabled") -> "on"; else -> "off" }
        out.println("${o.s("name")}  (${o.s("id")})  ${o.s("kindName")}  [$state]")
        out.println("  when: ${events.joinToString(", ").ifEmpty { "nothing chosen" }}")
    }

    private fun notify(p: List<String>, o: Cli.Opts): Int {
        val rest = p.drop(1).joinToString(" ")
        when (p.firstOrNull()) {
            null, "list", "ls" -> {
                val list = allChannels()
                if (asJson) return print(JsonArray(list)).let { 0 }
                if (list.isEmpty()) out.println("No notification channels yet: trackhop notify add, or Trackhop's page, Settings > Notifications.")
                list.forEach { showChannel(it) }
                return 0
            }
            "kinds" -> {
                val k = api.get("notifications/kinds").jsonObject
                if (asJson) return print(k).let { 0 }
                for (kind in k["kinds"]?.jsonArray.orEmpty().map { it.jsonObject }) {
                    out.println("${kind.s("id")}  ${kind.s("name")}")
                    out.println("  ${kind.s("help")}")
                    for (f in kind["settings"]?.jsonArray.orEmpty().map { it.jsonObject }) {
                        out.println("  --set ${f.s("key")}=…  ${f.s("label")}${if (f.b("optional")) " (optional)" else ""}${f.s("default").takeIf { it.isNotEmpty() }?.let { ", default $it" } ?: ""}")
                    }
                }
                out.println("Events (--events): ${k["events"]?.jsonArray.orEmpty().joinToString(", ") { it.jsonObject.s("key") }}")
                return 0
            }
            "add" -> {
                val kind = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop notify add <kind> [--name N] [--set key=value]... (see: trackhop notify kinds)")
                val r = api.send("POST", "notifications", channelBody(kind, o)).jsonObject
                if (asJson) print(r) else { out.print("Added: "); showChannel(r); out.println("Send it a test: trackhop notify test ${r.s("id")}") }
                return 0
            }
            "edit" -> {
                val c = channel(rest.ifEmpty { throw Cli.Failure(2, "usage: trackhop notify edit <channel> [--name N] [--set key=value]... [--events ...]") })
                val body = channelBody(null, o)
                if (body.isEmpty()) throw Cli.Failure(2, "say what to change: --name, --set key=value, --events")
                val r = api.send("PATCH", "notifications/${enc(c.s("id"))}", body).jsonObject
                if (asJson) print(r) else showChannel(r)
                return 0
            }
            "on", "off" -> {
                val c = channel(rest.ifEmpty { throw Cli.Failure(2, "usage: trackhop notify ${p[0]} <channel>") })
                val r = api.send("PATCH", "notifications/${enc(c.s("id"))}", buildJsonObject { put("enabled", p[0] == "on") }).jsonObject
                if (asJson) print(r) else showChannel(r)
                return 0
            }
            "rm", "remove", "delete" -> {
                val c = channel(rest.ifEmpty { throw Cli.Failure(2, "usage: trackhop notify rm <channel>") })
                val r = api.send("DELETE", "notifications/${enc(c.s("id"))}")
                if (asJson) print(r) else out.println("Removed ${c.s("name")}.")
                return 0
            }
            "test" -> {
                val c = channel(rest.ifEmpty { throw Cli.Failure(2, "usage: trackhop notify test <channel>") })
                val r = api.post("notifications/${enc(c.s("id"))}/test").jsonObject
                if (asJson) print(r) else out.println("Sent a test to ${c.s("name")}: check that it arrived.")
                return 0
            }
            else -> throw Cli.Failure(2, "usage: trackhop notify [kinds | add <kind> | edit <channel> | on|off|rm|test <channel>]")
        }
    }

    private fun reset(o: Cli.Opts): Int {
        if (!o.has("yes")) {
            out.println("This deletes everything Trackhop keeps on this computer: syncs, history, settings, sign-ins, saved matches, files and the log. It cannot be undone.")
            out.println("Not touched: the playlists on the services, your backup folder, the program.")
            out.println("Save the set-up first with: trackhop reset --backup <file> --yes. To go on: trackhop reset --yes")
            return 2
        }
        o.value("backup")?.let { config(it) }
        val r = api.post("reset", buildJsonObject { put("confirm", "RESET") }).jsonObject
        if (asJson) print(r) else out.println("Deleted ${r.n("deleted")} items. Trackhop stopped: start it again for an empty one.")
        return 0
    }

    private fun config(file: String?, history: Boolean = false): Int {
        val text = api.raw("GET", "config" + if (history) "?history=true" else "", null)
        if (file == null) out.println(text) else { CliFiles.save(file, text); out.println("Saved the set-up to $file") }
        return 0
    }

    // ------------------------------------------------------------------ syncs: make, change, remove

    private val dayNames = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

    internal fun day(d: String): Int = d.trim().lowercase().let { w -> w.toIntOrNull()?.takeIf { it in 1..7 } ?: (dayNames.indexOfFirst { w.startsWith(it) } + 1).takeIf { it > 0 } }
        ?: throw Cli.Failure(2, "--days takes days as mon,tue… or 1 (Monday) to 7")

    /** When it runs (--schedule, --every, --at, --days) as the API's body fields. */
    internal fun JsonObjectBuilder.timingFields(o: Cli.Opts) {
        o.value("schedule")?.let { put("schedule", it) }
        o.value("every")?.let { put("every", it.toIntOrNull() ?: throw Cli.Failure(2, "--every takes minutes, e.g. 180")) }
        o.value("at")?.let { put("at", it) }
        o.value("days")?.let { d -> put("days", buildJsonArray { d.split(',').filter { it.isNotBlank() }.forEach { add(day(it)) } }) }
    }

    /** The sync options (--name, --schedule, --every, --at, --days, --changes, --follows, --color) as the API's body fields. */
    private fun JsonObjectBuilder.syncFields(o: Cli.Opts) {
        o.value("name")?.let { put("name", it) }
        timingFields(o)
        o.value("changes")?.let { put("changes", it) }
        // Both given were always taken as --follows.
        if (o.has("no-follows")) put("follows", false)
        if (o.has("follows")) put("follows", true)
        o.value("color")?.let { put("color", if (it == "none") "" else it) }
        o.value("label")?.let { put("label", if (it == "none") "" else it) }
        if (o.has("favorite")) put("favorite", true)
        if (o.has("unfavorite")) put("favorite", false)
        // Two-way: the reverse sync made or deleted, and whether removals travel across the pair.
        if (o.has("two-way") && o.has("one-way")) throw Cli.Failure(2, "--two-way or --one-way, not both")
        if (o.has("two-way")) put("twoWay", true)
        if (o.has("one-way")) put("twoWay", false)
        if (o.has("two-way-removals")) put("twoWayRemovals", true)
        if (o.has("no-two-way-removals")) put("twoWayRemovals", false)
        // Matching: how close a match must be, explicit versions, same album, studio versions only; the source's order.
        val policy = buildJsonObject {
            o.value("strictness")?.let { put("strictness", it) }
            o.value("explicit")?.let { put("explicit", it) }
            for (flag in listOf("same-album", "studio-only", "artist-names-differ")) if (o.has(flag) && o.has("no-$flag")) throw Cli.Failure(2, "--$flag or --no-$flag, not both")
            if (o.has("no-same-album")) put("sameAlbum", false)
            if (o.has("no-studio-only")) put("studioOnly", false)
            if (o.has("same-album")) put("sameAlbum", true)
            if (o.has("any-album")) put("sameAlbum", false)
            if (o.has("studio-only")) put("studioOnly", true)
            if (o.has("any-version")) put("studioOnly", false)
            if (o.has("artist-names-differ")) put("artistNamesCanDiffer", true)
            if (o.has("no-artist-names-differ")) put("artistNamesCanDiffer", false)
            // "Only clean" / "Only explicit": the --explicit choice made a rule.
            if (o.has("explicit-only") && o.has("no-explicit-only")) throw Cli.Failure(2, "--explicit-only or --no-explicit-only, not both")
            if (o.has("explicit-only")) put("explicitOnly", true)
            if (o.has("no-explicit-only")) put("explicitOnly", false)
            // Among tracks that are the same recording: the album's edition; on YouTube the song or its video; "settings" goes by Settings.
            o.value("edition")?.let { put("edition", it) }
            o.value("media")?.let { put("media", it) }
        }
        if (policy.isNotEmpty()) put("policy", policy)
        // The target's description goes on following the source's.
        if (o.has("follow-description") && o.has("no-follow-description")) throw Cli.Failure(2, "--follow-description or --no-follow-description, not both")
        if (o.has("follow-description")) put("followDescription", true)
        if (o.has("no-follow-description")) put("followDescription", false)
        // A saved schedule to follow (trackhop schedules), or "none": its own timing again.
        o.value("use-schedule")?.let { put("savedSchedule", if (it == "none") kotlinx.serialization.json.JsonNull else JsonPrimitive(it)) }
        if (o.has("keep-order")) put("keepOrder", true)
        if (o.has("no-keep-order")) put("keepOrder", false)
        // This sync's own choice for the blocklist and for known AI artists: follow Settings (the default), always or never.
        o.value("blocklist")?.let { put("blocklist", it) }
        o.value("ai-filter")?.let { put("aiFilter", it) }
        if (o.has("copy-cover") && o.has("no-copy-cover")) throw Cli.Failure(2, "--copy-cover or --no-copy-cover, not both")
        if (o.has("copy-cover")) put("copyCover", true)
        if (o.has("no-copy-cover")) put("copyCover", false)
        // The user's own files in a Spotify playlist, looked for on the other service: only when asked.
        if (o.has("own-files") && o.has("no-own-files")) throw Cli.Failure(2, "--own-files or --no-own-files, not both")
        if (o.has("own-files")) put("ownFiles", true)
        if (o.has("no-own-files")) put("ownFiles", false)
        // Star ratings (a playlist file towards a server that takes them); album-derived ones only with them (#80).
        for (flag in listOf("copy-ratings", "copy-computed-ratings")) if (o.has(flag) && o.has("no-$flag")) throw Cli.Failure(2, "--$flag or --no-$flag, not both")
        if (o.has("copy-ratings") || o.has("copy-computed-ratings")) put("copyRatings", true)
        if (o.has("no-copy-ratings")) put("copyRatings", false)
        if (o.has("copy-computed-ratings")) put("copyComputedRatings", true)
        if (o.has("no-copy-computed-ratings")) put("copyComputedRatings", false)
    }

    /** [now] (a sync's tags as the API gives them) with --tag KEY=VALUE added or changed and --untag KEY taken off; null when neither is given. */
    internal fun tagsField(o: Cli.Opts, now: JsonObject?): JsonObject? {
        if (o.all("tag").isEmpty() && o.all("untag").isEmpty()) return null
        val fold = com.xlollx.songport.sync.Labels::fold
        val tags = LinkedHashMap<String, String>()
        now?.forEach { (k, v) -> tags[k] = v.str().orEmpty() }
        for (t in o.all("tag")) {
            val (k, v) = com.xlollx.songport.sync.Labels.parseTag(t) ?: throw Cli.Failure(2, "--tag takes KEY=VALUE, or a key alone")
            tags.keys.firstOrNull { fold(it) == fold(k) }?.let { tags.remove(it) }
            tags[k] = v.orEmpty()
        }
        for (k in o.all("untag")) tags.keys.firstOrNull { fold(it) == fold(k) }?.let { tags.remove(it) }
        return buildJsonObject { tags.forEach { (k, v) -> put(k, v) } }
    }

    /** The options given that the command never looked at (another command's): one line, apart from the answer, instead of nothing. */
    private fun unused(o: Cli.Opts) {
        val left = o.unread()
        if (left.isNotEmpty() && !asJson) err?.println("trackhop: not an option of this command, so nothing was done with it: ${left.joinToString(", ") { "--$it" }}")
    }

    private fun isLink(s: String) = s.startsWith("http://") || s.startsWith("https://")

    private fun newSync(p: List<String>, o: Cli.Opts): Int {
        // From a radio station or Shazam: no playlist to name (CliRadio).
        p.firstOrNull()?.let { runCatching { service(it) }.getOrNull() }?.takeIf { CliRadio.isRadioOrShazam(it.s("serviceId")) }?.let { src ->
            return CliRadio(this).newSync(src, p, o) { syncFields(o); tagsField(o, null)?.let { put("tags", it) } }
        }
        need(p, 3, "new <service> <playlist> <service> [<playlist>] [options]")
        val src = service(p[0])
        val dst = service(p[2])
        val body = buildJsonObject {
            put("source", buildJsonObject {
                put("service", src.s("id"))
                if (isLink(p[1]) || src.b("linkOnly")) put("link", p[1]) else put("playlist", playlist(src.s("id"), p[1]).s("id"))
            })
            put("target", buildJsonObject {
                put("service", dst.s("id"))
                p.drop(3).joinToString(" ").takeIf { it.isNotEmpty() }?.let { put("playlist", playlist(dst.s("id"), it).s("id")) }
            })
            syncFields(o)
            tagsField(o, null)?.let { put("tags", it) }
            // The options of a profile, under those named here; its removals only with a yes (trackhop sync-profiles).
            o.value("profile")?.let { put("profile", it); if (o.has("allow-removals")) put("profileRemovals", true) }
        }
        val r = api.send("POST", "syncs", body).jsonObject
        if (asJson) return print(r).let { 0 }
        out.println("Made \"${r.s("name")}\" (${r.s("id")}): ${route(r)}, ${r.s("timing")}${pair(r)}")
        r["warning"].str()?.let { out.println("Note: $it") }
        if (r["profileNote"].str() != null) out.println("The profile's removals were left out: add --allow-removals to let the sync remove songs.")
        return 0
    }

    private fun editSync(p: List<String>, o: Cli.Opts): Int {
        val target = sync(one(p, "edit <sync> [options]"))
        val body = buildJsonObject { syncFields(o); tagsField(o, target["tags"] as? JsonObject)?.let { put("tags", it) } }
        if (body.isEmpty()) throw Cli.Failure(2, "say what to change: --name, --schedule or --every, --at, --days, --changes, --follows, --color, --label, --tag, --untag, --favorite, --two-way, --strictness, --explicit, --studio-only, --keep-order, --blocklist, --ai-filter, --copy-ratings (trackhop help edit)")
        val r = api.send("PATCH", "syncs/${enc(target.s("id"))}", body).jsonObject
        if (asJson) return print(r).let { 0 }
        out.println("${r.s("name")}: ${route(r)}, ${r.s("timing")}${if (r.b("archive")) ", archive" else if (r.b("mirrorRemovals")) ", mirrors removals" else ""}${pair(r)}${groups(r).let { if (it.isEmpty()) "" else ", $it" }}")
        r["warning"].str()?.let { out.println("Note: $it") }
        return 0
    }

    /** ", two-way" for half of a pair (with its removals when they travel too), "" for a sync on its own. */
    private fun pair(o: JsonObject) = if (o.b("twoWay")) ", two-way" + (if (o.b("twoWayRemovals")) " with removals" else "") else ""

    /** Only a whole name or an id deletes: a piece of a name may be another sync's than the one meant ([yes]: it is meant). */
    private fun deleteSync(ask: String, yes: Boolean): Int {
        val target = sync(ask)
        val name = target.s("name")
        if (!yes && ask != target.s("id") && !name.trim().equals(ask.trim(), ignoreCase = true)) {
            throw Cli.Failure(2, "\"$ask\" is only a part of a name: nothing was deleted. To delete that sync, give its whole name or its id: trackhop delete \"$name\" (${target.s("id")})")
        }
        val r = api.send("DELETE", "syncs/${enc(target.s("id"))}")
        if (asJson) print(r) else out.println("Deleted ${target.s("name")}. Its playlists stay as they are.")
        return 0
    }

    private fun move(ask: String, to: String): Int {
        val target = sync(ask)
        val r = api.post("syncs/${enc(target.s("id"))}/move", buildJsonObject { to.toIntOrNull()?.let { put("to", it) } ?: put("to", to) }).jsonObject
        if (asJson) print(r) else out.println("${target.s("name")}: now ${r.n("position")} of ${r.n("of")}")
        return 0
    }

    /** A sync a service's daily limit stopped: whether it goes on by itself once that renews. */
    private fun continues(ask: String, answer: String): Int {
        val on = when (answer.lowercase()) { "on" -> true; "off" -> false; else -> throw Cli.Failure(2, "usage: trackhop continue <sync> <on|off>") }
        val o = api.send("PATCH", "syncs/${enc(sync(ask).s("id"))}", buildJsonObject { put("continues", on) }).jsonObject
        if (asJson) print(o) else out.println("${o.s("name")}: ${continuesText(o) ?: "nothing to continue"}")
        return 0
    }

    private fun continuesText(o: JsonObject): String? = (o["continues"] as? JsonObject)?.let { c ->
        if (c.b("on")) "stopped by today's limit, continues by itself ${whenAt(c.l("at"))}" else "stopped by the daily limit, does not continue by itself"
    }

    private fun runState(ask: String, what: String): Int {
        val target = sync(ask)
        val r = api.post("syncs/${enc(target.s("id"))}/$what").jsonObject
        if (asJson) print(r) else out.println("${target.s("name")}: ${when (what) { "stop" -> "stopping"; "pause" -> "paused"; else -> "running again" }}")
        return 0
    }

    private fun stopAll(p: List<String>): Int {
        if (p.isNotEmpty()) throw Cli.Failure(2, "name the sync, or say --all: one of the two")
        val r = api.post("syncs/stop-all").jsonObject
        val n = r.n("stopped")
        if (asJson) print(r) else out.println(if (n == 0) "Nothing is running." else "Stopping ${if (n == 1) "1 sync" else "$n syncs"}. What is written stays, and the next run goes on as usual.")
        return 0
    }

    /** `pause --all` and `resume --all`. */
    private fun holdAll(p: List<String>, what: String): Int {
        if (p.isNotEmpty()) throw Cli.Failure(2, "name the sync, or say --all: one of the two")
        val r = api.post("syncs/$what-all").jsonObject
        val n = r.n(if (what == "pause") "paused" else "resumed")
        val syncs = if (n == 1) "1 sync" else "$n syncs"
        if (asJson) print(r) else out.println(if (what == "pause") { if (n == 0) "Nothing is running." else "Paused: $syncs. trackhop resume --all lets them go on." } else if (n == 0) "Nothing is paused." else "Running again: $syncs.")
        return 0
    }

    private fun preview(ask: String): Int {
        val target = sync(ask)
        if (!asJson) out.println("Reading ${route(target)}...")
        val r = api.get("syncs/${enc(target.s("id"))}/preview").jsonObject
        if (asJson) return print(r).let { 0 }
        fun list(k: String) = r[k]?.jsonArray.orEmpty().map { it.jsonObject }
        val add = list("toAdd"); val remove = list("toRemove"); val missing = list("notFound"); val check = list("toCheck")
        out.println("Would add ${add.size}, remove ${remove.size}; ${missing.size} not found, ${check.size} to check (${r.n("alreadyThere")} already there)")
        add.take(MAX_LIST).forEach { out.println("+ ${ref(it)}") }
        remove.take(MAX_LIST).forEach { out.println("- ${ref(it)}") }
        missing.take(MAX_LIST).forEach { out.println("? ${ref(it)}") }
        check.take(MAX_LIST).forEach { out.println("~ ${ref(it["source"]!!.jsonObject)}  ->  ${ref(it["match"]!!.jsonObject)}") }
        if (listOf(add, remove, missing, check).any { it.size > MAX_LIST }) out.println("(the first $MAX_LIST of each: --json for all)")
        if (r.b("removalsNeedConfirmation")) out.println("A normal run would hold the removals back for your confirmation: trackhop run \"${target.s("name")}\" --confirm-removals makes them.")
        r["notes"]?.jsonArray?.forEach { out.println("Note: ${it.str()}") }
        return 0
    }

    private fun ref(t: JsonObject) = "${t.s("artist")} - ${t.s("title")}"

    // ------------------------------------------------------------------ runs and review

    private fun runLine(r: JsonObject) = "${whenAt(r.l("started"))}  ${r.s("syncName")}  ${result(r)}  (${r.s("id")})"

    private fun runs(ask: String?, o: Cli.Opts): Int {
        val q = listOfNotNull(o.value("limit")?.let { "limit=${enc(it)}" }, o.value("offset")?.let { "offset=${enc(it)}" }).joinToString("&")
        val path = (if (ask != null) "syncs/${enc(sync(ask).s("id"))}/runs" else "runs") + if (q.isNotEmpty()) "?$q" else ""
        val r = api.get(path).jsonObject
        if (asJson) return print(r).let { 0 }
        val list = r["runs"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (list.isEmpty()) out.println("No runs yet.")
        list.forEach { out.println(runLine(it)) }
        if (r.n("total") > r.n("offset") + list.size) out.println("(${r.n("total")} in all: --offset ${r.n("offset") + list.size} for the next)")
        return 0
    }

    private fun report(id: String): Int {
        val r = api.get("runs/${enc(id)}").jsonObject
        if (asJson) return print(r).let { 0 }
        out.println(runLine(r))
        r["error"].str()?.let { out.println("Error: $it") }
        r["addedTracks"]?.jsonArray?.forEach { out.println("+ ${ref(it.jsonObject)}") }
        r["removedTracks"]?.jsonArray?.forEach { out.println("- ${ref(it.jsonObject)}") }
        r["notFoundTracks"]?.jsonArray?.forEach { out.println("? ${ref(it.jsonObject)} (not found)") }
        r["keptOutTracks"]?.jsonArray?.forEach { k -> out.println("x ${ref(k.jsonObject["track"]!!.jsonObject)} (ignored before)") }
        r["toCheckTracks"]?.jsonArray?.forEach { m -> out.println("~ ${ref(m.jsonObject["source"]!!.jsonObject)}  ->  ${ref(m.jsonObject["match"]!!.jsonObject)} (to check)") }
        r["notes"]?.jsonArray?.forEach { out.println("Note: ${it.str()}") }
        return 0
    }

    /** The run to review: --run, else the newest of [syncId]'s with something in its review. */
    private fun reviewRun(syncId: String, o: Cli.Opts): String {
        o.value("run")?.let { return it }
        val list = api.get("syncs/${enc(syncId)}/runs?limit=50").jsonObject["runs"]?.jsonArray.orEmpty().map { it.jsonObject }
        return (list.firstOrNull { it.n("notFound") > 0 || it.n("toCheck") > 0 || it.n("removed") > 0 } ?: list.firstOrNull())?.s("id")
            ?: throw Cli.Failure(1, "that sync has not run yet")
    }

    /**
     * The rows of a numbered list ("trackhop review", "trackhop tofix"). Rows leave the list after every
     * action, and a new run brings another one: with --list and the code printed under the list it was
     * read from ([code]), a number is refused once that list has changed. By itself it is a row of the
     * list as it is now, and [aboutNumbers] tells of the code.
     */
    internal object Rows {
        fun code(ids: List<String>): String = "%08x".format(java.util.zip.CRC32().apply { update(ids.joinToString("\n").toByteArray(Charsets.UTF_8)) }.value)

        /** Refuses a [given] --list that is not the list as it is now ([now]); [see] prints it again. */
        fun check(given: String?, now: String, see: String) {
            if (given != null && !given.equals(now, ignoreCase = true)) throw Cli.Failure(2, "the list has changed since: look at it again ($see) and use its new numbers. Nothing was done")
        }
    }

    /** A number was given without --list, and named a row: see [aboutNumbers]. */
    private var bareNumber = false

    /**
     * The ids [refs] name among [ids]: an id of the list, a row's number, or text as it is (an id the list
     * does not have). [listed]: --list was given and is this list's, so a number is a row before anything
     * else; without it an id comes first (some services' ids are numbers too, and "12345" is then no row).
     */
    internal fun rows(ids: List<String>, refs: List<String>, listed: Boolean, missing: (Int) -> Cli.Failure = { Cli.Failure(2, "no row $it in that list") }): List<String> = refs.map { r ->
        val n = r.toIntOrNull()
        val row = n?.let { ids.getOrNull(it - 1) }
        when {
            listed && row != null -> row
            r in ids || n == null -> r
            row != null -> row.also { bareNumber = true }
            else -> throw missing(n)
        }
    }

    /** After an action on rows named by their number alone: one line, apart from the answer. */
    internal fun aboutNumbers() {
        if (bareNumber && !asJson) err?.println("trackhop: the numbers change after every action; --list <code>, the code printed under the list, makes sure a number is the row you saw")
    }

    /** Under what an action did: the songs it was about. */
    internal fun printTracks(r: JsonObject) {
        val tracks = (r["tracks"] as? JsonArray).orEmpty().map { it.jsonObject }
        tracks.take(MAX_LIST).forEach { out.println("  ${ref(it)}") }
        if (tracks.size > MAX_LIST) out.println("  (and ${tracks.size - MAX_LIST} more)")
    }

    private fun review(p: List<String>, o: Cli.Opts): Int {
        need(p, 1, "review <sync> [ignore|keep|two|discard|pick|replace|restore ...]")
        val actions = setOf("ignore", "keep", "two", "discard", "pick", "replace", "restore", "together", "not-together")
        val at = p.indexOfFirst { it in actions }.takeIf { it > 0 } ?: p.size
        val target = sync(p.take(at).joinToString(" "))
        val run = reviewRun(target.s("id"), o)
        val action = p.getOrNull(at)
        val args = p.drop(at + 1)
        val now = api.get("runs/${enc(run)}/review").jsonObject
        fun section(k: String) = now[k]?.jsonArray.orEmpty().map { it.jsonObject }
        val notFound = section("notFound"); val toCheck = section("toCheck"); val removed = section("removed"); val together = section("together")
        val code = Rows.code(listOf(run) + notFound.map { it.s("id") } + "" + toCheck.map { it["source"]!!.jsonObject.s("id") } + together.map { it.s("key") })
        val see = "trackhop review \"${target.s("name")}\""
        if (action == null) {
            if (asJson) return print(now).let { 0 }
            out.println("Run of ${whenAt(now.l("started"))} ($run)")
            if (notFound.isEmpty() && toCheck.isEmpty() && removed.isEmpty()) out.println("Nothing to review.")
            if (notFound.isNotEmpty()) out.println("Not found:")
            notFound.forEachIndexed { i, t -> out.println("  ${i + 1}. ${ref(t)}") }
            if (toCheck.isNotEmpty()) out.println("To check:")
            toCheck.forEachIndexed { i, m -> out.println("  ${i + 1}. ${ref(m["source"]!!.jsonObject)}  ->  ${m["parts"]?.jsonArray?.joinToString(" + ") { ref(it.jsonObject) } ?: ref(m["match"]!!.jsonObject)} (${((m["score"].str()?.toDoubleOrNull() ?: 0.0) * 100).toInt()}%)") }
            if (together.isNotEmpty()) out.println("One song that is several tracks (trackhop review ... together <n>, or not-together <n>):")
            together.forEachIndexed { i, t ->
                val one = ref(t["one"]!!.jsonObject); val several = t["tracks"]!!.jsonArray.joinToString(" + ") { ref(it.jsonObject) }
                out.println("  ${i + 1}. " + if (t["merge"].str() == "true") "$several  ->  $one" else "$one  ->  $several")
            }
            if (removed.isNotEmpty()) out.println("Removed (trackhop review ... restore puts them back):")
            removed.forEachIndexed { i, t -> out.println("  ${i + 1}. ${ref(t)}") }
            if (notFound.isNotEmpty() || toCheck.isNotEmpty() || together.isNotEmpty()) out.println("To act on rows by their number, add --list $code: it makes sure they are the rows of this list.")
            return 0
        }
        Rows.check(o.value("list"), code, see)
        // A number from the list, "all", or an id as the API shows it.
        fun ids(rows: List<JsonObject>, refs: List<String>, idOf: (JsonObject) -> String): JsonElement {
            if (refs.isEmpty()) throw Cli.Failure(2, "say which: numbers from trackhop review, or all")
            if (refs == listOf("all")) return JsonPrimitive("all")
            return buildJsonArray { rows(rows.map(idOf), refs, o.value("list") != null).forEach { add(it) } }
        }
        val body = buildJsonObject {
            put("action", action)
            when (action) {
                "ignore" -> put("tracks", ids(notFound, args) { it.s("id") })
                "keep", "two", "discard" -> put("tracks", ids(toCheck, args) { it["source"]!!.jsonObject.s("id") })
                "together", "not-together" -> put("key", ids(together, args) { it.s("key") }.let { l -> (l as? JsonArray)?.singleOrNull() ?: throw Cli.Failure(2, "usage: trackhop review <sync> $action <n>") })
                "pick", "replace" -> {
                    if (args.size < 2) throw Cli.Failure(2, "usage: trackhop review <sync> $action <n> <track>")
                    put("tracks", ids(if (action == "pick") notFound else toCheck, args.take(1)) { if (action == "pick") it.s("id") else it["source"]!!.jsonObject.s("id") })
                    // --parts: each word (quoted) after the number is a track, and together they are the song.
                    if (o.has("parts")) put("chosen", buildJsonArray { args.drop(1).forEach { add(it) } })
                    else put("choice", args.drop(1).joinToString(" "))
                }
            }
        }
        val r = api.post("runs/${enc(run)}/review", body).jsonObject
        if (asJson) print(r) else { out.println(r.s("done")); printTracks(r) }
        aboutNumbers()
        return 0
    }

    // ------------------------------------------------------------------ services

    private fun search(serviceAsk: String, words: String, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val list = api.get("services/${enc(s.s("id"))}/search?q=${enc(words)}" + (o.value("limit")?.let { "&limit=${enc(it)}" } ?: "")).jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        if (list.isEmpty()) out.println("Nothing found on ${s.s("name")}.")
        list.forEachIndexed { i, t -> out.println("${i + 1}. ${line(t)}${t.s("album").takeIf { it.isNotEmpty() }?.let { "  ($it)" } ?: ""}  ${t.s("id")}") }
        return 0
    }

    private fun convert(serviceAsk: String, tracks: List<String>): Int {
        val s = service(serviceAsk)
        val r = api.post("convert", buildJsonObject { put("to", s.s("id")); put("tracks", buildJsonArray { tracks.forEach { add(it) } }) }).jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(r)).let { 0 }
        for (a in r) {
            val m = a["match"] as? JsonObject
            out.println("${a.s("asked")}  ->  ${if (m == null) "not found on ${s.s("name")}" else "${line(m)}  ${m.s("id")} (${((a["score"].str()?.toDoubleOrNull() ?: 0.0) * 100).toInt()}%)"}")
        }
        return if (r.all { it["match"] is JsonObject }) 0 else 1
    }

    private fun duplicates(serviceAsk: String, playlistAsk: String, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        val path = "services/${enc(s.s("id"))}/playlists/${enc(pl.s("id"))}/duplicates"
        if (o.has("remove")) {
            val task = api.post("$path/remove").jsonObject.s("task")
            return followTask(task, o.has("wait"), "Removing the extra copies from ${pl.s("name")}")
        }
        val r = api.get(path).jsonObject
        if (asJson) return print(r).let { 0 }
        val groups = r["groups"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (groups.isEmpty()) out.println("No duplicates in ${pl.s("name")}.")
        groups.forEach { g -> out.println("${ref(g["track"]!!.jsonObject)}  x${g.n("copies")}") }
        if (groups.isNotEmpty()) out.println("${r.n("extraCopies")} extra copies${if (r.b("canRemove")) ": trackhop duplicates ${s.s("id")} \"${pl.s("name")}\" --remove" else ""}")
        return 0
    }

    private fun releases(serviceAsk: String, playlistAsk: String, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        val days = o.value("days")?.let { d -> d.toIntOrNull()?.takeIf { it in 1..365 } ?: throw Cli.Failure(2, "--days is a number of days: 7, 30 or 90") } ?: 30
        if (!asJson) out.println("Checking the artists of ${pl.s("name")} on Deezer and MusicBrainz (about a second each)...")
        val r = api.get("releases?service=${enc(s.s("id"))}&playlist=${enc(pl.s("id"))}&days=$days" + if (o.has("upcoming")) "&upcoming=true" else "").jsonObject
        if (asJson) return print(r).let { 0 }
        val list = r["releases"]?.jsonArray.orEmpty().map { it.jsonObject }
        val artists = r["artists"]?.jsonArray?.size ?: 0
        if (list.isEmpty()) out.println("Nothing new from the $artists artists of ${pl.s("name")} in the last $days days.")
        list.forEach { x -> out.println("${x.s("date")}  ${x.s("artist")} - ${x.s("title")}  (${x.s("type")}${if (x.b("upcoming")) ", coming soon" else ""})  ${x.s("link")}") }
        if (r.n("unanswered") > 0) out.println("${r.n("unanswered")} of $artists artists could not be checked right now: try again later.")
        return 0
    }

    private fun mbTags(serviceAsk: String?): Int {
        val s = serviceAsk?.let { service(it) }
        if (!asJson) out.println("Reading ${s?.s("name") ?: "the library"}...")
        val r = api.get("tools/mbtags" + (s?.let { "?service=${enc(it.s("id"))}" } ?: "")).jsonObject
        if (asJson) return print(r).let { 0 }
        val tracks = r["tracks"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (r.n("songs") == 0) out.println("The server did not list its songs.")
        else if (tracks.isEmpty()) out.println("All ${r.n("songs")} songs have MusicBrainz tags.")
        else {
            out.println("${r.n("untagged")} of ${r.n("songs")} songs have no MusicBrainz tags (a sync finds these by title, artist and duration):")
            tracks.forEach { t -> out.println("  ${ref(t)}${t["album"].str()?.let { "  [$it]" } ?: ""}") }
            out.println("Tags are written by a tagger such as MusicBrainz Picard: ${r.s("guide")}")
        }
        return 0
    }

    private fun concerts(serviceAsk: String, playlistAsk: String, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        if (!asJson) out.println("Looking up the artists of ${pl.s("name")} (MusicBrainz asks for one request a second: this can take a minute)...")
        val r = api.get("concerts?service=${enc(s.s("id"))}&playlist=${enc(pl.s("id"))}" + (o.value("country")?.let { "&country=${enc(it)}" } ?: "") + (o.value("artists")?.let { "&artists=${enc(it)}" } ?: "")).jsonObject
        if (asJson) return print(r).let { 0 }
        val artists = r["artists"]?.jsonArray.orEmpty().map { it.jsonObject }
        val dated = artists.filter { it["events"]?.jsonArray.orEmpty().isNotEmpty() }
        if (dated.isEmpty()) out.println("No upcoming dates found in ${r.s("country")}.")
        dated.forEach { a ->
            out.println(a.s("artist"))
            a["events"]!!.jsonArray.map { it.jsonObject }.forEach { e ->
                val where = listOf(e.s("city"), e.s("venue")).filter { it.isNotEmpty() }.joinToString(", ")
                out.println("  ${e.s("date")}${e["time"].str()?.let { " $it" } ?: ""}  $where  [${e.s("source")}] ${e.s("url")}")
            }
        }
        val without = artists - dated.toSet()
        if (without.isNotEmpty()) {
            out.println("No dates for ${without.size}: ${without.joinToString(", ") { it.s("artist") }}")
            out.println("  (search links for each with --json)")
        }
        r["notes"]?.jsonArray.orEmpty().forEach { out.println(it.str()) }
        out.println(r.s("attribution"))
        return 0
    }

    private fun setlists(serviceAsk: String, playlistAsk: String, artists: String? = null): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        if (!asJson) out.println("Looking up the artists of ${pl.s("name")} on setlist.fm (two a second: this can take a moment)...")
        val r = api.get("setlists?service=${enc(s.s("id"))}&playlist=${enc(pl.s("id"))}" + (artists?.let { "&artists=${enc(it)}" } ?: "")).jsonObject
        if (asJson) return print(r).let { 0 }
        val artists = r["artists"]?.jsonArray.orEmpty().map { it.jsonObject }
        val found = artists.filter { it["setlists"]?.jsonArray.orEmpty().isNotEmpty() }
        if (r["key"].str() == "true" && found.isEmpty()) out.println("No recent setlists found for these artists.")
        found.forEach { a ->
            out.println(a.s("artist"))
            a["setlists"]!!.jsonArray.map { it.jsonObject }.forEach { e ->
                val where = listOf(e.s("venue"), e.s("city"), e.s("country")).filter { it.isNotEmpty() }.joinToString(", ")
                out.println("  ${e.s("date")}  $where  ${e["tracks"]?.jsonArray.orEmpty().size} songs  ${e.s("url")}")
            }
        }
        val without = artists - found.toSet()
        if (without.isNotEmpty()) out.println("No setlists for ${without.size}: ${without.joinToString(", ") { it.s("artist") }}")
        r["notes"]?.jsonArray.orEmpty().forEach { out.println(it.str()) }
        out.println(r.s("attribution"))
        return 0
    }

    private fun records(serviceAsk: String, playlistAsk: String, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        if (!asJson) out.println("Looking up the artists of ${pl.s("name")} (Discogs, MusicBrainz and the shops ask to go slowly: this can take a few minutes)...")
        val r = api.get("records?service=${enc(s.s("id"))}&playlist=${enc(pl.s("id"))}" + (o.value("currency")?.let { "&currency=${enc(it)}" } ?: "") + (o.value("artists")?.let { "&artists=${enc(it)}" } ?: "") +
            (o.value("kind")?.let { "&kind=${enc(it)}" } ?: "")).jsonObject
        if (asJson) return print(r).let { 0 }
        r["artists"]?.jsonArray.orEmpty().map { it.jsonObject }.forEach { a ->
            out.println(a.s("artist"))
            val recs = a["records"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonArray
            if (r.s("kind") != "merch") when {
                recs == null -> out.println("  (Discogs not asked this time)")
                recs.isEmpty() -> out.println("  nothing on CD, vinyl or cassette on Discogs")
                else -> recs.map { it.jsonObject }.forEach { rec ->
                    val formats = rec["formats"]?.jsonArray.orEmpty().joinToString("/") { it.str().orEmpty() }
                    val sale = rec["forSale"].str()?.let { n -> if (n == "0") "  none for sale" else "  $n for sale from ${rec.s("lowestPrice")} ${rec.s("currency")}" }.orEmpty()
                    out.println("  ${rec.s("title")}${rec["year"].str()?.let { " ($it)" }.orEmpty()}  $formats$sale  ${rec.s("url")}")
                }
            }
            a["shopRecords"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonArray?.map { it.jsonObject }?.forEach { i ->
                val price = i["price"].str()?.let { p -> "  $p${i["currency"].str()?.let { " $it" }.orEmpty()}" }.orEmpty()
                out.println("  in their shop: ${i.s("title")}  ${i.s("format")}$price  (${i.s("source")})  ${i.s("url")}")
            }
            a["merch"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonArray?.map { it.jsonObject }?.let { items ->
                if (items.isEmpty()) out.println(if (a["shopsUnread"].str() == "true") "  couldn't read their shop: try again later" else "  no merch found in their shops")
                items.forEach { i ->
                    val price = i["price"].str()?.let { p -> "  $p${i["currency"].str()?.let { " $it" }.orEmpty()}" }.orEmpty()
                    out.println("  merch: ${i.s("title")}$price  (${i.s("source")})  ${i.s("url")}")
                }
            }
            a["links"]?.jsonArray.orEmpty().map { it.jsonObject }.forEach { l -> out.println("  ${l.s("kind")}: ${l.s("url")}") }
        }
        r["notes"]?.jsonArray.orEmpty().forEach { out.println(it.str()) }
        out.println("Shop searches for each artist with --json.")
        out.println(r.s("attribution"))
        return 0
    }

    private fun wanted(o: Cli.Opts): Int {
        val everywhere = o.has("everywhere")
        // --save-as: the same list as a new File playlist (issue #73).
        o.value("save-as")?.let { name ->
            val r = api.post("wanted/file-playlist", buildJsonObject {
                put("name", name)
                if (everywhere) put("scope", "all")
                o.value("missing-on")?.let { put("on", it) }
                o.value("sync")?.let { put("sync", sync(it).s("id")) }
                o.value("service")?.let { put("service", it) }
                o.value("since")?.let { put("since", it) }
            }).jsonObject
            if (asJson) return print(r).let { 0 }
            out.println("Saved ${r.n("count")} tracks in the File playlist \"${r["playlist"]?.jsonObject?.s("name")}\".")
            return 0
        }
        val query = listOfNotNull(
            o.value("format")?.let { "format=${enc(it)}" }, "group=album".takeIf { o.has("albums") }, "all=true".takeIf { o.has("all") },
            o.value("sync")?.let { "sync=${enc(sync(it).s("id"))}" }, o.value("service")?.let { "service=${enc(it)}" }, o.value("since")?.let { "since=${enc(it)}" },
            "scope=all".takeIf { everywhere }, o.value("missing-on")?.let { "on=${enc(it)}" },
        )
        val path = "wanted" + if (query.isEmpty()) "" else "?" + query.joinToString("&")
        // A file's format: printed as the API gives it, to save with "> file".
        if (o.value("format").let { it != null && it.lowercase() != "json" }) {
            out.print(api.raw("GET", path, null))
            // Beside the file, not in it: the list goes to Lidarr as it is.
            api.lastHeaders?.firstValue("X-Artists-Left-Out")?.orElse(null)?.toIntOrNull()?.takeIf { it > 0 }
                ?.let { System.err.println("$it artists left out: MusicBrainz has no id for them (or several artists share the name).") }
            return 0
        }
        val r = api.get(path).jsonObject
        if (asJson) return print(r).let { 0 }
        fun line(t: JsonObject, album: Boolean) = "  ${t.s("artist")} - ${t.s("title")}" + (t.s("album").takeIf { album && it.isNotEmpty() }?.let { "  [$it]" } ?: "") +
            (if (t.b("got")) "  (got)" else "") + "  <- " + t["syncs"]?.jsonArray.orEmpty().joinToString(", ") { it.jsonObject.s("name") }
        val where = if (everywhere) o.value("missing-on")?.let { "on $it" } ?: "by your syncs" else "on your server"
        if (r.n("count") == 0) return out.println(if (everywhere) "No track missing $where." else "Nothing missing on your server.").let { 0 }
        out.println(if (everywhere && o.value("missing-on") == null) "${r.n("count")} tracks not found by your syncs:" else "${r.n("count")} tracks missing $where:")
        r["albums"]?.jsonArray?.forEach { a ->
            val al = a.jsonObject
            out.println("${al.s("artist")} - ${al.s("album").ifEmpty { "(no album)" }}")
            al["tracks"]?.jsonArray.orEmpty().forEach { out.println(line(it.jsonObject, album = false)) }
        }
        r["tracks"]?.jsonArray?.forEach { out.println(line(it.jsonObject, album = true)) }
        return 0
    }

    /**
     * "wanted lidarr-send": tells the person's own Lidarr to look for the album or single of each missing
     * song (Send to Lidarr, LidarrWeb.kt); --dry-run only lists what would be sent. Exit 1 when Lidarr could
     * not be reached or a song failed, so a script notices.
     */
    private fun lidarrSend(o: Cli.Opts): Int {
        val dry = o.has("dry-run")
        val r = api.post("wanted/lidarr/send", buildJsonObject {
            if (dry) put("dryRun", true)
            if (o.has("research")) put("research", true)
            o.value("sync")?.let { put("sync", sync(it).s("id")) }
        }).jsonObject
        val songs = r["songs"]?.jsonArray.orEmpty().map { it.jsonObject }
        val errors = r["errors"]?.jsonArray.orEmpty().map { it.jsonObject }
        val trouble = if (songs.any { it.s("status") == "failed" } || errors.any { it.s("subject") == "lidarr" }) 1 else 0
        if (asJson) return print(r).let { trouble }
        val counts = r["counts"] as? JsonObject ?: JsonObject(emptyMap())
        if (songs.isEmpty()) {
            out.println(if (counts.n("leftOut") > 0) "Nothing to send: every other missing song was sent before (--research sends them again), or none is left."
                else "Nothing to send: every missing song was sent before (--research sends them again), or none is missing.")
        } else {
            out.println(if (dry) "Preview, nothing was sent: ${songs.size} songs." else "Sent to Lidarr: ${songs.size} songs.")
            val status = mapOf(
                "planned" to "would send", "monitored" to "monitored and searched", "already" to "already monitored",
                "unavailable" to "not in Lidarr", "unmatched" to "not found on MusicBrainz", "deferred" to "not done yet", "failed" to "failed",
            )
            songs.forEach { s ->
                val album = (s["album"] as? JsonObject)?.let { a -> a.s("title") + listOf(a.s("type"), a.s("date").take(4)).filter { it.isNotEmpty() }.joinToString(", ").let { if (it.isEmpty()) "" else " ($it)" } }
                out.println("  ${s.s("artist")} - ${s.s("title")}  ${status[s.s("status")] ?: s.s("status")}" + (album?.let { ": $it" } ?: "") + (s.s("message").takeIf { it.isNotEmpty() }?.let { "  [$it]" } ?: ""))
            }
            val tally = status.keys.mapNotNull { k -> counts.n(k).takeIf { it > 0 }?.let { "$it ${status.getValue(k)}" } }
            if (tally.isNotEmpty()) out.println(tally.joinToString(", ") + ".")
            if (!dry && counts.n("artistsAdded") > 0) out.println("${counts.n("artistsAdded")} artists added to Lidarr, with none of their albums: " + r["addedArtists"]?.jsonArray.orEmpty().joinToString(", ") { it.jsonObject.s("name") } + ".")
        }
        errors.forEach { out.println("Problem: ${it.s("subject")}: ${it.s("message")}") }
        r["notes"]?.jsonArray.orEmpty().forEach { out.println("Note: ${it.str()}") }
        return trouble
    }

    private fun export(serviceAsk: String, playlistAsk: String, file: String?, o: Cli.Opts): Int {
        val s = service(serviceAsk)
        val pl = playlist(s.s("id"), playlistAsk)
        val format = o.value("format") ?: file?.substringAfterLast('.', "")?.takeIf { it in setOf("csv", "m3u", "xspf", "jspf", "wpl", "zpl", "txt", "json") } ?: "csv"
        val text = api.raw("GET", "services/${enc(s.s("id"))}/playlists/${enc(pl.s("id"))}/export?format=${enc(format)}", null)
        if (file == null) out.print(text) else { CliFiles.save(file, text); out.println("Saved ${pl.s("name")} to $file") }
        return 0
    }

    // ------------------------------------------------------------------ files

    private fun file(ask: String): String {
        val names = api.get("files").jsonArray.mapNotNull { it.str() }
        return names.firstOrNull { it == ask } ?: names.firstOrNull { it.removeSuffix(".csv").equals(ask.removeSuffix(".csv"), ignoreCase = true) }
            ?: throw Cli.Failure(1, "no file \"$ask\". See: trackhop files")
    }

    private fun filesCommand(p: List<String>, o: Cli.Opts): Int = when (p.firstOrNull()) {
        null, "list", "ls" -> files()
        "get" -> {
            val name = file(p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop files get <name> [<file>] [--format F]"))
            val to = p.getOrNull(2)
            val format = o.value("format") ?: to?.substringAfterLast('.', "")?.takeIf { it in setOf("csv", "m3u", "xspf", "jspf", "wpl", "zpl", "txt", "json") } ?: "csv"
            val text = api.raw("GET", "files/${enc(name)}?format=${enc(format)}", null)
            if (to == null) out.print(text) else { CliFiles.save(to, text); out.println("Saved $name to $to") }
            0
        }
        "rm", "remove", "delete" -> {
            val names = p.drop(1).ifEmpty { throw Cli.Failure(2, "usage: trackhop files rm <name>...") }.map { file(it) }
            val done = names.map { n -> api.send("DELETE", "files/${enc(n)}") }
            if (asJson) print(JsonArray(done)) else names.forEach { out.println("Deleted $it") }
            0
        }
        "undo" -> {
            val name = file(p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop files undo <name>"))
            val r = api.post("files/${enc(name)}/undo").jsonObject
            if (asJson) print(r) else out.println("$name is as it was before the update: ${r.n("tracks")} tracks")
            0
        }
        "zip" -> {
            val to = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop files zip <file.zip> [<name>...] [--format F]")
            val names = p.drop(2).map { file(it) }
            val bytes = api.bytes("POST", "files/zip", buildJsonObject {
                if (names.isNotEmpty()) put("files", buildJsonArray { names.forEach { add(it) } })
                o.value("format")?.let { put("format", it) }
            })
            CliFiles.save(to, bytes)
            if (asJson) print(buildJsonObject { put("saved", to); put("bytes", bytes.size) }) else out.println("Saved ${if (names.isEmpty()) "every file" else "${names.size} files"} to $to")
            0
        }
        else -> throw Cli.Failure(2, "usage: trackhop files [get <name> | rm <name>... | undo <name> | zip <file.zip> [<name>...]]")
    }

    private fun patterns(p: List<String>, o: Cli.Opts): Int {
        fun show(r: JsonObject): Int {
            if (asJson) return print(r).let { 0 }
            out.println("Names read as: ${r.s("layout").lowercase()}")
            val list = r["patterns"]?.jsonArray?.mapNotNull { it.str() }.orEmpty()
            if (list.isEmpty()) out.println("No patterns of your own.") else { out.println("Your patterns, tried in order:"); list.forEach { out.println("  $it") } }
            return 0
        }
        return when (p.firstOrNull()) {
            null, "show" -> show(api.get("files/settings").jsonObject)
            "layout" -> show(api.send("PUT", "files/settings", buildJsonObject { put("layout", (p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop patterns layout auto|artist_title|artist_album_title|custom")).uppercase()) }).jsonObject)
            "set" -> {
                val lines = p.drop(1).ifEmpty { throw Cli.Failure(2, "usage: trackhop patterns set <pattern>... (each in quotes)") }
                show(api.send("PUT", "files/settings", buildJsonObject { put("layout", "CUSTOM"); put("patterns", buildJsonArray { lines.forEach { add(it) } }) }).jsonObject)
            }
            "clear" -> show(api.send("PUT", "files/settings", buildJsonObject { put("layout", "AUTO"); put("patterns", buildJsonArray { }) }).jsonObject)
            "try" -> {
                val sample = p.drop(1).joinToString(" ").ifEmpty { throw Cli.Failure(2, "usage: trackhop patterns try <line> [--pattern P]...") }
                val r = api.post("files/try", buildJsonObject {
                    put("sample", sample)
                    o.all("pattern").takeIf { it.isNotEmpty() }?.let { l -> put("patterns", buildJsonArray { l.forEach { add(it) } }) }
                }).jsonObject
                if (asJson) print(r)
                else if (!r.b("matched")) out.println("No pattern reads it: it would be read as usual.")
                else out.println("Artist: ${r.s("artist").ifEmpty { "-" }}\nAlbum: ${r.s("album").ifEmpty { "-" }}\nTitle: ${r.s("title")}")
                if (r.b("matched")) 0 else 1
            }
            else -> throw Cli.Failure(2, "usage: trackhop patterns [layout <name> | set <pattern>... | clear | try <line>]")
        }
    }

    /** `config --encrypted [<file>]`: the set-up with its sign-ins, sealed by the server with a password asked twice. */
    private fun configEncrypted(file: String?, o: Cli.Opts): Int {
        val pw = password("Password for the encrypted file (at least ${com.xlollx.songport.data.EncryptedBackup.MIN_PASSWORD} characters)", true)
            ?: throw Cli.Failure(2, "the encrypted file needs a password: set TRACKHOP_BACKUP_PASSWORD, or run this in a terminal")
        val text = try {
            if (pw.size < com.xlollx.songport.data.EncryptedBackup.MIN_PASSWORD) throw Cli.Failure(2, "the password needs at least ${com.xlollx.songport.data.EncryptedBackup.MIN_PASSWORD} characters")
            api.raw("POST", "config/encrypted", buildJsonObject { put("password", String(pw)); if (o.has("history")) put("history", true); if (o.has("api-token")) put("apiToken", true) }.toString().toByteArray())
        } finally {
            pw.fill('\u0000')
        }
        if (file == null) out.println(text) else {
            CliFiles.save(file, text)
            out.println("Saved the encrypted set-up to $file. Keep the password safe: without it nobody can open the file.")
        }
        return 0
    }

    private fun configImport(path: String, dryRun: Boolean, o: Cli.Opts = Cli.Opts()): Int {
        val f = File(path)
        if (!f.isFile) throw Cli.Failure(2, "no file at $path")
        val bytes = f.readBytes()
        if (com.xlollx.songport.data.EncryptedBackup.isEncrypted(String(bytes, Charsets.UTF_8))) return configImportEncrypted(f, bytes, dryRun, o)
        val r = Json.parseToJsonElement(api.raw("POST", "config" + if (dryRun) "?dryRun=true" else "", bytes)).jsonObject
        if (asJson) return print(r).let { 0 }
        val what = "${r.n("syncs")} syncs, ${chosen(r)} matches chosen by hand, ${r.n("files")} File playlists, ${r.n("channels")} notification channels"
        out.println(if (r.b("imported")) "Imported $what. Connect the services again: the syncs carry on from there." else "${f.name} holds $what${r.s("writtenBy").takeIf { it.isNotEmpty() }?.let { ", from $it" } ?: ""}. Nothing changed (--dry-run).")
        missing(r)
        return 0
    }

    /** What the file's syncs need and is not here, then what is to be chosen again, as the server says it. */
    private fun missing(r: JsonObject) = listOf("missing", "chooseAgain").flatMap { k -> r[k]?.jsonArray?.mapNotNull { it.str() }.orEmpty() }.forEach { out.println(it) }

    /** A server older than 2.5.0 only says how many matches there are. */
    private fun chosen(r: JsonObject) = if (r["chosenMatches"] != null) r.n("chosenMatches") else r.n("matches")

    /**
     * An encrypted file: its password (asked, or TRACKHOP_BACKUP_PASSWORD) goes in a header;
     * --replaces-device keeps its scheduled syncs on, --replace-sign-ins replaces the sign-ins here.
     * A Trackhop without the feature answers that the file is a newer feature's.
     */
    private fun configImportEncrypted(f: File, bytes: ByteArray, dryRun: Boolean, o: Cli.Opts): Int {
        val pw = password("Password of ${f.name}", false) ?: throw Cli.Failure(2, "${f.name} is encrypted: set TRACKHOP_BACKUP_PASSWORD, or run this in a terminal")
        val query = listOfNotNull("dryRun=true".takeIf { dryRun }, "replacesDevice=true".takeIf { o.has("replaces-device") }, "replaceSignIns=true".takeIf { o.has("replace-sign-ins") }).joinToString("&")
        val answer = try {
            api.raw("POST", "config" + if (query.isEmpty()) "" else "?$query", bytes, mapOf(Cli.passwordHeader(pw)))
        } catch (e: IllegalArgumentException) {
            // The HTTP client quotes a header it refuses in its message: never printed.
            throw Cli.Failure(2, "the password of ${f.name} could not be sent: import the file from the web page")
        } finally {
            pw.fill('\u0000')
        }
        val r = Json.parseToJsonElement(answer).jsonObject
        if (asJson) return print(r).let { 0 }
        val what = "${r.n("syncs")} syncs, ${chosen(r)} matches chosen by hand, ${r.n("files")} File playlists, ${r.n("channels")} notification channels, ${r.n("signIns")} sign-ins, ${r.n("webSignIns")} web sign-ins"
        val conflicts = r["conflicts"]?.jsonArray?.mapNotNull { it.str() }.orEmpty()
        if (!r.b("imported")) {
            out.println("${f.name} holds $what${r.s("writtenBy").takeIf { it.isNotEmpty() }?.let { ", from $it" } ?: ""}. Nothing changed (--dry-run).")
            if (conflicts.isNotEmpty()) out.println("Sign-ins already here, kept unless --replace-sign-ins: ${conflicts.joinToString(", ")}")
            missing(r)
            return 0
        }
        out.println("Imported $what. Sign-ins restored: ${r.n("restored")}${if (r.n("kept") > 0) ", ${r.n("kept")} of this Trackhop's own kept (--replace-sign-ins replaces them)" else ""}.")
        if (r.b("webSkipped")) out.println("The web sign-ins come from a phone's Trackhop Bridge (or are not allowed here) and were not used: paste those services' cookies again.")
        if (r.n("paused") > 0) out.println("${r.n("paused")} scheduled syncs from the other device were turned off here (--replaces-device keeps them on).")
        missing(r)
        if (o.has("replaces-device")) out.println("Now turn off or uninstall Trackhop on the other device, or both will run the same syncs.")
        return 0
    }

    // ------------------------------------------------------------------ webhook, settings, numbers, tasks, log

    private fun webhook(p: List<String>, o: Cli.Opts): Int {
        val r = when (p.firstOrNull()) {
            null, "show" -> api.get("webhook").jsonObject
            "set" -> api.send("PUT", "webhook", buildJsonObject {
                put("url", p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop webhook set <url> [--secret S] [--events a,b]"))
                o.value("secret")?.let { put("secret", it) }
                o.value("events")?.let { e -> put("events", buildJsonArray { e.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) } }) }
            }).jsonObject
            "off" -> api.send("DELETE", "webhook").jsonObject
            else -> throw Cli.Failure(2, "usage: trackhop webhook [set <url> | off]")
        }
        if (asJson) return print(r).let { 0 }
        if (r.s("url").isEmpty()) out.println("No webhook.")
        else out.println("${r.s("url")}${if (r.b("secret")) " (signed)" else ""}\n  when: ${r["events"]?.jsonArray?.mapNotNull { it.str() }.orEmpty().joinToString(", ").ifEmpty { "nothing chosen" }}")
        return 0
    }

    private fun settings(p: List<String>): Int {
        val r = when (p.firstOrNull()) {
            null, "show" -> api.get("settings").jsonObject
            "set" -> {
                if (p.size < 3) throw Cli.Failure(2, "usage: trackhop settings set <key> <value>")
                val v = p.drop(2).joinToString(" ")
                api.send("PATCH", "settings", buildJsonObject { if (v == "true" || v == "false") put(p[1], v.toBoolean()) else put(p[1], v) }).jsonObject
            }
            else -> throw Cli.Failure(2, "usage: trackhop settings [set <key> <value>]")
        }
        if (asJson) return print(r).let { 0 }
        r.forEach { (k, v) -> out.println("$k: ${(v as? JsonArray)?.mapNotNull { it.str() }?.joinToString(" | ") ?: v.str().orEmpty()}") }
        return 0
    }

    /** `trackhop signature [on | off | remove [--wait]]`: "Synced with Trackhop" at the end of the descriptions of the playlists Trackhop writes to. */
    private fun signature(p: List<String>, o: Cli.Opts): Int {
        when (p.firstOrNull()) {
            null, "show" -> {}
            "on", "off" -> api.send("PATCH", "settings", buildJsonObject { put("descriptionSignature", p[0] == "on") })
            // A background task: --wait follows it to its end.
            "remove" -> return followTask(api.post("settings/descriptionSignature/remove").jsonObject.s("task"), o.has("wait"), "Taking \"Synced with Trackhop\" off the playlists")
            else -> throw Cli.Failure(2, "usage: trackhop signature [on | off | remove [--wait]]")
        }
        val on = api.get("settings").jsonObject.b("descriptionSignature")
        if (asJson) return print(buildJsonObject { put("descriptionSignature", on) }).let { 0 }
        out.println("\"Synced with Trackhop\" on the playlists Trackhop writes to: ${if (on) "on" else "off"}.")
        return 0
    }

    /** `trackhop play-counts [on | off | delete --yes]`: the monthly copies of the personal servers' play counts. */
    private fun playCounts(p: List<String>, o: Cli.Opts): Int {
        when (p.firstOrNull()) {
            null, "show" -> {}
            "on", "off" -> api.send("PATCH", "settings", buildJsonObject { put("playHistory", p[0] == "on") })
            "delete" -> {
                if (!o.has("yes")) throw Cli.Failure(2, "the copies cannot be made again: a server only knows today's total. To delete them: trackhop play-counts delete --yes")
                val r = api.send("DELETE", "settings/playHistory/copies").jsonObject
                if (asJson) print(r) else out.println("Copies deleted: ${r.n("deleted")}")
                return 0
            }
            else -> throw Cli.Failure(2, "usage: trackhop play-counts [on | off | delete --yes]")
        }
        val s = api.get("settings").jsonObject
        if (asJson) return print(buildJsonObject { put("playHistory", s.b("playHistory")); put("copies", s.n("playHistoryCopies")) }).let { 0 }
        out.println("A copy a month of your servers' play counts: ${if (s.b("playHistory")) "on" else "off"}. Copies kept: ${s.n("playHistoryCopies")}.")
        return 0
    }

    private fun stats(): Int {
        val r = api.get("stats").jsonObject
        if (asJson) return print(r).let { 0 }
        if (r.n("runs") == 0) return out.println("No sync has run yet: the numbers start with the first one.").let { 0 }
        val minutes = (r.l("secondsSaved") ?: 0) / 60
        out.println("${r.n("added")} tracks moved in ${r.n("runs")} runs since ${whenAt(r.l("since")).substringBefore(' ')}")
        out.println("${r.n("addedThisMonth")} added this month; about ${if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"} saved")
        (r["busiestRoute"] as? JsonObject)?.let { out.println("Busiest route: ${it.s("source")} -> ${it.s("target")} (${it.n("runs")} runs)") }
        (r["biggestPlaylist"] as? JsonObject)?.let { out.println("Biggest playlist: ${it.s("name")} (${it.n("tracks")} tracks)") }
        val top = r["topArtists"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (top.isNotEmpty()) out.println("Most added: ${top.joinToString(", ") { "${it.s("name")} (${it.n("tracks")})" }}")
        return 0
    }

    /** Tools › Statistics in words: the period's runs and tracks, what is not found now, the syncs that fail most, each sync. */
    private fun statistics(o: Cli.Opts): Int {
        val q = listOfNotNull(o.value("days")?.let { "days=${enc(it)}" }, o.value("sync")?.let { "sync=${enc(sync(it).s("id"))}" }).joinToString("&")
        val r = api.get("statistics" + if (q.isNotEmpty()) "?$q" else "").jsonObject
        if (asJson) return print(r).let { 0 }
        val t = r["totals"]?.jsonObject ?: JsonObject(emptyMap())
        val per = if (r.s("step") == "week") "week" else "day"
        out.println("${r.s("from")} to ${r.s("to")}: ${t.n("runs")} runs, ${t.n("failed")} failed, ${t.n("skipped")} with nothing to do; +${t.n("added")} -${t.n("removed")} tracks")
        if (t.n("runs") == 0) out.println("No run in these days.")
        t.rate("successRate")?.let { out.println("Ended well: $it") }
        t.rate("notFoundRate")?.let { out.println("Not found now: ${t.n("notFound")} of ${t.n("sourceTracks")} tracks ($it)") }
        val b = r["backup"]?.jsonObject
        if (b != null) out.println("Last backup: ${if ((b.l("lastRun") ?: 0) > 0) whenAt(b.l("lastRun")) else "never"} (${b.s("schedule")}${if (b.b("overdue")) ", overdue" else ""})")
        val syncs = r["syncs"]?.jsonArray.orEmpty().map { it.jsonObject }
        val failing = r["failing"]?.jsonArray.orEmpty().mapNotNull { id -> syncs.firstOrNull { it.s("id") == id.str() } }
        if (failing.isNotEmpty()) {
            out.println("Fail most often:")
            failing.forEach { l ->
                out.println("  ${l.s("name")}: ${l.n("failed")} of ${l.n("runs")} runs failed" + (if (l.n("failingRuns") > 0) ", the last ${l.n("failingRuns")} in a row" else ""))
                l["lastError"].str()?.let { out.println("    last error: $it") }
            }
        }
        if (syncs.isNotEmpty()) out.println("Each sync (runs, failed, added, removed, not found now, last run):")
        syncs.forEach { l ->
            val nf = if (l.n("sourceTracks") > 0) "${l.n("notFound")}/${l.n("sourceTracks")}" else "-"
            out.println("  ${l.s("name")}${if (!l.b("exists")) " (deleted)" else ""}  ${l.n("runs")}  ${l.n("failed")}  +${l.n("added")}  -${l.n("removed")}  $nf  ${if ((l.l("lastRun") ?: 0) > 0) whenAt(l.l("lastRun")) else "never"}")
        }
        out.println("Runs per $per: ${r["buckets"]?.jsonArray.orEmpty().joinToString(" ") { it.jsonObject.n("runs").toString() }}")
        return 0
    }

    /** The run history itself (statistics runs), newest first. */
    private fun historyRuns(ask: String?, o: Cli.Opts): Int {
        val q = listOfNotNull(
            ask?.let { "sync=${enc(sync(it).s("id"))}" },
            o.value("since")?.let { "since=${enc(it)}" }, o.value("limit")?.let { "limit=${enc(it)}" }, o.value("offset")?.let { "offset=${enc(it)}" },
        ).joinToString("&")
        val format = o.value("format")
        if (format != null && format != "json") {
            val text = api.raw("GET", "statistics/runs?" + listOf(q, "format=${enc(format)}").filter { it.isNotEmpty() }.joinToString("&"), null)
            val to = o.value("out")
            if (to == null) out.print(text) else { CliFiles.save(to, text); out.println("Saved the runs to $to") }
            return 0
        }
        val r = api.get("statistics/runs" + if (q.isNotEmpty()) "?$q" else "").jsonObject
        if (asJson) return print(r).let { 0 }
        val list = r["runs"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (list.isEmpty()) out.println("No runs kept yet.")
        list.forEach { e ->
            val what = when {
                !e.b("ok") -> "FAILED: ${e["error"].str().orEmpty()}"
                e.b("skipped") -> "nothing to do" + (if (e.n("runs") > 1) " (${e.n("runs")} runs)" else "")
                else -> "+${e.n("added")} -${e.n("removed")}, ${e.n("notFound")} not found of ${e.n("sourceTracks")}"
            }
            out.println("${whenAt(e.l("started"))}  ${e.s("name")}  $what")
        }
        if (r.n("total") > r.n("offset") + list.size) out.println("(${r.n("total")} in all: --offset ${r.n("offset") + list.size} for the next)")
        return 0
    }

    /** A share in the API's JSON (0.0425) as "4.3%", or null. */
    private fun JsonObject.rate(k: String): String? = (this[k] as? JsonPrimitive)?.doubleOrNull?.let { String.format(java.util.Locale.ROOT, "%.1f%%", it * 100) }

    private fun tasks(): Int {
        val list = api.get("tasks").jsonArray.map { it.jsonObject }
        if (asJson) return print(JsonArray(list)).let { 0 }
        if (list.isEmpty()) out.println("No background tasks in the last hour.")
        list.forEach { t -> out.println("${t.s("title")}  ${if (!t.b("done")) "running: ${t.s("progress")}" else t["error"].str()?.let { "failed: $it" } ?: "done"}  (${t.s("id")})") }
        return 0
    }

    private fun task(id: String): Int {
        val t = api.get("tasks/${enc(id)}").jsonObject
        if (asJson) return print(t).let { 0 }
        out.println("${t.s("title")}: ${if (!t.b("done")) "running: ${t.s("progress")}" else t["error"].str()?.let { "failed: $it" } ?: "done"}")
        return 0
    }

    /** Follows a background task to its end with --wait, or says it started. */
    internal fun followTask(task: String, wait: Boolean, what: String): Int {
        if (!wait) {
            if (asJson) print(buildJsonObject { put("task", task) }) else out.println("$what: started (trackhop task $task).")
            return 0
        }
        if (!asJson) out.println("$what...")
        while (true) {
            Thread.sleep(1000)
            val t = api.get("tasks/${enc(task)}").jsonObject
            if (!t.b("done")) continue
            if (asJson) print(t) else out.println(t["error"].str()?.let { "Failed: $it" } ?: "Done.")
            return if (t["error"].str() == null) 0 else 1
        }
    }

    private fun log(o: Cli.Opts): Int {
        val lines = api.get("log" + (o.value("lines")?.let { "?lines=${enc(it)}" } ?: "")).jsonArray
        if (asJson) return print(lines).let { 0 }
        lines.forEach { out.println(it.str()) }
        return 0
    }

    // ------------------------------------------------------------------ help and crowded schedules

    private fun diagQuery(o: Cli.Opts) = listOfNotNull(o.value("since")?.let { "since=${enc(it)}" }, "names=true".takeIf { o.has("names") }).joinToString("&")

    private fun diagnostics(o: Cli.Opts): Int {
        val r = api.get("diagnostics" + diagQuery(o).let { if (it.isEmpty()) "" else "?$it" }).jsonObject
        val file = o.value("out")
        if (file != null) {
            CliFiles.save(file, if (asJson) pretty.encodeToString(JsonElement.serializer(), r) else r.s("report"))
            if (!asJson) out.println("Saved the report to $file: read it before you share it.")
            return 0
        }
        if (asJson) print(r) else out.print(r.s("report"))
        return 0
    }

    private fun issue(o: Cli.Opts): Int {
        val r = api.post("report", buildJsonObject {
            o.value("since")?.let { put("since", it) }
            if (o.has("names")) put("names", true)
            o.value("title")?.let { put("title", it) }
            o.value("description")?.let { put("description", it) }
        }).jsonObject
        if (asJson) return print(r).let { 0 }
        out.println(r.s("message"))
        val comment = r["comment"].str()
        if (comment != null) {
            out.println("\nComment:\n$comment\n\nOpen: ${r.s("commentUrl")}")
            out.println("\nOr a new issue anyway: ${r.s("newIssueUrl")}")
        } else {
            if (r.s("suggestion") == "update") r["issue"]?.jsonObject?.let { out.println("\nThe issue: ${it.s("url")}") }
            out.println("\nTitle: ${r.s("title")}\n\n${r.s("body")}\nOpen: ${r.s("newIssueUrl")}")
        }
        return 0
    }

    private fun crowded(): Int {
        val r = api.get("syncs/crowded").jsonObject
        if (asJson) return print(r).let { 0 }
        if (!r.b("crowded")) return out.println("No crowded schedule: no service has many syncs starting within the same half hour.").let { 0 }
        val names = r["syncs"]?.jsonArray.orEmpty().map { it.jsonObject.s("name") }
        out.println("Syncs with ${r.s("serviceName")} all start around ${r.s("at")} (${names.size}): ${names.joinToString(", ")}")
        out.println("When many syncs reach the same service at the same moment, it can turn some of them away for a while.")
        if (r.b("canSpread")) out.println("New times: trackhop spread")
        return 0
    }

    private fun spread(apply: Boolean): Int {
        val r = api.post("syncs/spread" + if (apply) "?apply=true" else "").jsonObject
        if (asJson) return print(r).let { 0 }
        val changes = r["changes"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (!r.b("crowded") || changes.isEmpty()) return out.println("Nothing to spread.").let { 0 }
        val width = changes.maxOf { it.s("name").length }.coerceAtMost(40)
        out.println(if (r.b("applied")) "New times saved for the syncs with ${r.s("serviceName")}:" else "New times for the syncs with ${r.s("serviceName")} (nothing saved yet):")
        changes.forEach { out.println("  ${it.s("name").take(40).padEnd(width)}  ${it.s("from")} -> ${it.s("to")}") }
        r["stays"]?.jsonArray.orEmpty().map { it.jsonObject }.forEach { out.println("  ${it.s("name").take(40).padEnd(width)}  ${it.s("timing")} (stays)") }
        if (!r.b("applied")) out.println("Save them: trackhop spread --apply")
        return 0
    }

    private companion object {
        const val MAX_LIST = 20
        val pretty = Json { prettyPrint = true }
        val time: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
    }

    /** A sync's matching rules other than the defaults, in words ("strict, artist names can differ"); "" for the defaults. */
    private fun matchingLine(o: JsonObject): String {
        val m = o["matching"] as? JsonObject ?: return ""
        return listOfNotNull(
            m.s("strictness").takeIf { it.isNotEmpty() && it != "normal" },
            when (m.s("explicit")) { "explicit" -> "prefers explicit"; "clean" -> "prefers clean"; else -> null },
            "same album".takeIf { m.b("sameAlbum") }, "studio versions only".takeIf { m.b("studioOnly") },
            "artist names can differ".takeIf { m.b("artistNamesCanDiffer") },
            when (m.s("edition")) { "original" -> "original album"; "deluxe" -> "deluxe or remaster"; "any" -> "any edition"; else -> null },
            when (m.s("media")) { "song" -> "song on YouTube"; "video" -> "video on YouTube"; "any" -> "song or video"; else -> null },
        ).joinToString(", ")
    }
}
