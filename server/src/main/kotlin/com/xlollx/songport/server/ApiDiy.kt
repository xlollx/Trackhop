package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.DiySwitch
import com.xlollx.songport.diy.RowField
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File

/*
 * The services the user made, for scripts: the API's /diy, `trackhop diy` and the assistants' one tool, over [ServerDiy] like the pages (DiyWeb.kt).
 */

private fun Web.diyJson(s: DiyService) = buildJsonObject {
    put("id", s.id); put("name", s.name)
    put("state", s.state.name.lowercase()); put("stateText", diyText(stateText(s.state)))
    put("canWrite", false); put("experimental", true)
    put("hosts", JsonArray(s.recipe?.site?.hosts.orEmpty().map(::JsonPrimitive)))
    put("asks", buildJsonArray {
        s.recipe?.let { r ->
            DiyGuide.asks(r).zip(r.calls).forEach { (a, c) ->
                add(buildJsonObject { put("what", a.what.name.lowercase()); put("text", diyText(askText(a.what))); put("host", a.host); put("path", a.path); put("sent", sentText(c)) })
            }
        }
    })
}

private fun Web.draftJson(d: DiyDraft) = buildJsonObject {
    val step = d.step
    put("step", step.name.lowercase())
    put("service", if (d.teach > 0) JsonPrimitive(DiyServices.id(d.teach)) else JsonNull)
    when (step) {
        DiyDraft.Step.READING -> Unit
        DiyDraft.Step.CHOOSE_PLAYLISTS, DiyDraft.Step.CHOOSE_SONGS -> put("lists", buildJsonArray {
            d.choices.forEach { l ->
                add(buildJsonObject { put("rows", l.rowsRead); put("first", JsonArray(l.rows.map { JsonPrimitive(foundLine(it, step == DiyDraft.Step.CHOOSE_PLAYLISTS)) })) })
            }
        })
        DiyDraft.Step.TROUBLE -> {
            d.trouble?.let { put("trouble", it.name.lowercase()); put("message", troubleText(d, it)); if (it.site) put("found", foundSoFar(d)) }
            d.known?.let { put("has", it.id) }
        }
        DiyDraft.Step.SONGS -> {
            val wrong = countTrouble(d)
            put("playlist", d.playlist); put("read", d.rows.size); put("siteCounts", d.listing?.total?.let(::JsonPrimitive) ?: JsonNull)
            put("countMatches", wrong == null); put("message", wrong ?: countText(d))
            put("columns", JsonArray(d.columns.map { JsonPrimitive(it.key) }))
            put("songs", buildJsonArray { d.rows.take(DIY_SHOWN).forEach { r -> add(buildJsonObject { d.columns.forEach { put(it.key, diyCell(r, it)) }; put("length", diyLength(r)) }) } })
            put("name", d.suggested)
        }
    }
}

private fun status(w: ServerDiy.Refused) = when (w) {
    ServerDiy.Refused.TOO_LARGE -> 413
    ServerDiy.Refused.GONE -> 404
    ServerDiy.Refused.RECEIVED, ServerDiy.Refused.FULL -> 409
    else -> 400
}

private const val NO_DRAFT = "No file is being read: PUT /api/v1/diy/draft."
private const val STEPS = "Send JSON: one of choose, another, again, swap, cookies, keep."

/** /diy: see [DIY_CALLS]. False while there is no such thing here: then it is an address like any other that does not exist. */
internal fun Web.apiDiy(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "diy" || rest.size > 3) return false
    val services = ServerDiy.services ?: return false
    try {
        when {
            rest.size == 1 -> if (method == "GET") json(200, JsonArray(services.all().map { diyJson(it) })) else error(405, "GET /diy.")
            rest == listOf("diy", "draft") -> draftCall(ex, services, method, query, body, json, error)
            else -> serviceCall(ex, services, method, rest, query, json, error)
        }
    } catch (e: ServerDiy.Refusal) {
        error(status(e.why), refusedText(e.why))
    } catch (e: Exception) {
        // Its message could hold the site's address.
        env.log("diy", "a call could not be answered: ${e.javaClass.simpleName}")
        error(500, "Trackhop could not do this.")
    }
    return true
}

private fun one(services: DiyServices, id: String): DiyService = (DiyServices.numberOf(id) ?: id.toIntOrNull())?.let(services::get) ?: throw ServerDiy.Refusal(ServerDiy.Refused.GONE)

private fun Web.draftCall(ex: HttpExchange, services: DiyServices, method: String, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    if (method == "PUT") return json(202, draftJson(ServerDiy.begin(env, ex.requestBody, query["service"]?.let { one(services, it).number } ?: 0)))
    if (method == "DELETE") { ServerDiy.drop(env); return json(200, buildJsonObject { put("dropped", true) }) }
    if (method != "GET" && method != "POST") return error(405, "GET, PUT, POST or DELETE.")
    val d = ServerDiy.draft(env) ?: return error(404, NO_DRAFT)
    if (method == "GET") return json(200, draftJson(d))
    val b = body() ?: return error(400, STEPS)
    val swap = (b["swap"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(RowField::of) }
    val cookies = b.text("cookies")
    when {
        "choose" in b -> d.choose((b.number("choose") ?: return error(400, STEPS)).let { if (it == 0) null else it - 1 })
        b.flag("another") == true -> d.another()
        b.flag("again") == true -> d.again()
        swap != null -> if (swap.size != 2 || !d.swap(swap[0], swap[1])) return error(400, "swap takes two of the columns.")
        cookies != null -> if (!d.paste(cookies)) throw ServerDiy.Refusal(ServerDiy.Refused.NO_COOKIES)
        b.flag("keep") == true -> {
            if (d.step != DiyDraft.Step.SONGS) return error(409, "Nothing to keep yet: the step is ${d.step.name.lowercase()}.")
            val s = d.keep(b.text("name") ?: d.suggested) ?: return error(400, diyText("diy_name_wrong"))
            return json(201, diyJson(s))
        }
        else -> return error(400, STEPS)
    }
    json(200, draftJson(d))
}

private fun Web.serviceCall(ex: HttpExchange, services: DiyServices, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val s = one(services, rest[1])
    fun now() = json(200, diyJson(one(services, s.id)))
    when (method + " " + rest.getOrNull(2).orEmpty()) {
        "GET " -> now()
        "DELETE " -> { services.remove(s.number); json(200, buildJsonObject { put("removed", s.id) }) }
        "POST allow" -> { services.allow(s.number); now() }
        "PUT sign-in" -> {
            if (query["from"] == "cookies") ServerDiy.signIn(env, s.number, String(ex.requestBody.readNBytes(1_000_000), Charsets.UTF_8))
            else ServerDiy.signIn(env, s.number, ex.requestBody)
            now()
        }
        "DELETE sign-in" -> { services.signOut(s.number); now() }
        else -> error(405, "GET or DELETE /diy/{service}; POST /diy/{service}/allow; PUT or DELETE /diy/{service}/sign-in.")
    }
}

/** Their lines in the API's description. */
internal val DIY_CALLS: List<ApiDocs.Call> get() = if (ServerDiy.services != null) ALL_DIY_CALLS else emptyList()

private val ALL_DIY_CALLS = listOf(
    ApiDocs.Call("GET", "/diy", "Services", "The services you made yourself from a site Trackhop does not have (experimental, read only: a sync's source, never its target): id (custom.1, the service of a sync's source), name, state (ready; received: it came with a file and sends nothing until you allow it; sign_in, check, changed, failing, newer, damaged), hosts (the only sites it goes to) and asks (every call it can make: what, host, path, sent)."),
    ApiDocs.Call("PUT", "/diy/draft", "Services", "Read a HAR file (up to 50 MB) sent as the body: what your browser recorded of the site while you opened your playlists and one playlist to its end. It is read as it arrives and not kept. service= teaches the site of one of yours again. Answers the draft: step is choose_playlists or choose_songs (lists), reading (ask again in a few seconds), trouble (message, and found: what the file did show) or songs.", listOf("service"), body = "(the file)"),
    ApiDocs.Call("GET", "/diy/draft", "Services", "The file being made a service, step by step. At songs: playlist, read and siteCounts (how many songs were read from its start, how many the site says), countMatches, columns, songs (the first five) and a name to start from. Kept in memory, for 30 minutes."),
    ApiDocs.Call("POST", "/diy/draft", "Services", "The next step: choose (a list, from 1; 0: none of them), another (these are not the songs: show another list), swap (two columns with each other's name), again (read once more), cookies (the site's, when the file has no sign-in), or keep with a name: the service is made (201).", body = "{\"choose\": 1 | \"another\": true | \"swap\": [\"title\", \"artists\"] | \"again\": true | \"cookies\": \"<text>\" | \"keep\": true, \"name\"?}"),
    ApiDocs.Call("DELETE", "/diy/draft", "Services", "Forget the file being read, its sign-in too."),
    ApiDocs.Call("GET", "/diy/{service}", "Services", "One of them, as in the list."),
    ApiDocs.Call("DELETE", "/diy/{service}", "Services", "Remove it, sign-in and all. Its syncs stay, and say why they stop."),
    ApiDocs.Call("POST", "/diy/{service}/allow", "Services", "Allow one that came with a file (a backup): read its hosts and asks first."),
    ApiDocs.Call("PUT", "/diy/{service}/sign-in", "Services", "A new sign-in: a HAR file as the body, of which only what its own hosts were sent is kept; or, with from=cookies, the site's cookies as text. Tried with one reading: refused, the one of before stays.", listOf("from"), body = "(the file)"),
    ApiDocs.Call("DELETE", "/diy/{service}/sign-in", "Services", "Sign out: its sign-in is deleted, the service stays."),
)

/** The assistants see the list, and nothing else of it. */
internal val diyTools: List<Mcp.Tool> get() = if (!DiySwitch.shown || ServerPlugins.storeRules) emptyList() else listOf(
    Mcp.Tool("list_own_services", "List the services the user made", "The services the user added themselves from a site Trackhop does not have, each with its id, name and state. Read only: they can be a sync's source, never its target. Making, allowing, signing in or removing one is for the user, on Trackhop's page.",
        emptyList(), readOnly = true) { Mcp.Call("diy", listOf("list")) },
)

/** `trackhop diy`: the same on the command line, over the API. */
internal class CliDiy(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> get() = if (DiySwitch.shown) ALL else emptyList()

        private val ALL = listOf(
            Cli.Cmd("diy", "Services and playlists", listOf("diy", "diy add <file.har> [--name NAME] [--yes]", "diy teach <service> <file.har> [--yes]", "diy signin <service> <file.har>", "diy allow <service> [--yes]", "diy signout <service>", "diy rm <service>"),
                "services you made yourself, from a site Trackhop does not have (experimental, read only)",
                "add reads a HAR file: what your browser recorded (F12, Network, save all as HAR) while you opened your playlists on the site and one\n" +
                    "playlist to its end. The file is not kept; it holds your sign-in, so send it to nobody. You see five songs and say whether they are\n" +
                    "yours (--yes: they are, when the count is the site's own). teach does it again for a site that changed. signin takes a new sign-in\n" +
                    "from a new file. allow shows where a service that came with a backup goes and what it asks, before anything is sent.\n" +
                    "A sync reads one by its id: trackhop new custom.1 <playlist> <service>.", listOf("add", "teach", "signin", "allow", "signout", "rm")),
        )
    }

    private fun s(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.contentOrNull
    private fun print(e: JsonElement) = c.out.println(Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), e))

    fun run(command: String, p: List<String>, o: Cli.Opts): Int? {
        if (command != "diy" || !DiySwitch.shown) return null
        fun arg(i: Int, usage: String) = p.getOrNull(i)?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "usage: trackhop diy $usage")
        fun id(usage: String) = s(service(arg(1, usage)), "id")!!
        val r: JsonElement = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("diy").also { if (!c.asJson) list(it.jsonArray.map { e -> e.jsonObject }) }
            "add" -> guide(file(arg(1, "add <file.har>")), "", o)
            "teach" -> { val f = file(arg(2, "teach <service> <file.har>")); guide(f, "?service=" + id("teach <service> <file.har>"), o) }
            "signin" -> { val f = file(arg(2, "signin <service> <file.har>")); Json.parseToJsonElement(c.api.rawFile("PUT", "diy/${id("signin <service> <file.har>")}/sign-in", f)).also { said(it, "signed in") } }
            "allow" -> allow(service(arg(1, "allow <service>")), o).also { said(it, "allowed") }
            "signout" -> c.api.send("DELETE", "diy/${id("signout <service>")}/sign-in").also { said(it, "signed out") }
            "rm", "remove" -> c.api.send("DELETE", "diy/${id("rm <service>")}").also { if (!c.asJson) c.out.println("Removed.") }
            else -> throw Cli.Failure(2, "usage: trackhop diy [add|teach|signin|allow|signout|rm]")
        }
        if (c.asJson) print(r)
        return 0
    }

    private fun said(r: JsonElement, what: String) { if (!c.asJson) c.out.println("${s(r.jsonObject, "name")}: $what (${s(r.jsonObject, "stateText")})") }

    private fun file(path: String) = File(path).also { if (!it.isFile) throw Cli.Failure(2, "no such file: $path") }

    private fun service(ask: String): JsonObject {
        val all = c.api.get("diy").jsonArray.map { it.jsonObject }
        return all.firstOrNull { s(it, "id") == ask || s(it, "id") == DiyServices.PREFIX + ask } ?: all.filter { s(it, "name").equals(ask, ignoreCase = true) }.singleOrNull()
            ?: throw Cli.Failure(1, "no service made by you called \"$ask\". See: trackhop diy")
    }

    private fun list(all: List<JsonObject>) {
        if (all.isEmpty()) c.out.println("No service made by you: trackhop diy add <file.har>")
        all.forEach { c.out.println("${s(it, "name")}  (${s(it, "id")})  ${s(it, "stateText")}, read only") }
    }

    /** The user's word: typed on the terminal, or given before with --yes. */
    private fun yes(o: Cli.Opts, question: String, script: String): Boolean {
        if (o.has("yes")) return true
        val ask = CliCommunity.terminal() ?: throw Cli.Failure(2, "This is asked on a terminal; in a script: trackhop diy $script")
        return ask(question)?.trim()?.lowercase() in setOf("y", "yes")
    }

    private fun allow(found: JsonObject, o: Cli.Opts): JsonElement {
        if (s(found, "state") == "received") {
            if (!c.asJson) {
                c.out.println("${s(found, "name")} goes to: ${found["hosts"]!!.jsonArray.joinToString(", ") { (it as JsonPrimitive).content }}\nIt asks, with your sign-in there, and only reads:")
                found["asks"]!!.jsonArray.map { it.jsonObject }.forEach { a -> c.out.println("  ${s(a, "text")}\n    ${s(a, "sent")?.replace("\n", "\n    ")}") }
            }
            if (!yes(o, "Allow it? [y/N] ", "allow <service> --yes, after reading what it asks (trackhop diy --json)")) throw Cli.Failure(1, "Not allowed: nothing is sent for it.")
        }
        return c.api.post("diy/${s(found, "id")}/allow")
    }

    private fun guide(file: File, query: String, o: Cli.Opts): JsonElement {
        var d = Json.parseToJsonElement(c.api.rawFile("PUT", "diy/draft$query", file)).jsonObject
        var kept = false
        try {
            while (true) when (val step = s(d, "step")) {
                "reading" -> { Thread.sleep(700); d = c.api.get("diy/draft").jsonObject }
                "trouble" -> throw Cli.Failure(1, listOfNotNull(s(d, "message"), s(d, "found"), "See: trackhop help diy").joinToString(" "))
                "choose_playlists", "choose_songs" -> d = c.api.post("diy/draft", buildJsonObject { put("choose", chosen(d, step == "choose_playlists")) }).jsonObject
                else -> {
                    val message = s(d, "message")
                    if (!c.asJson) {
                        d["songs"]!!.jsonArray.map { it.jsonObject }.forEach { r -> c.out.println("  " + r.values.map { (it as JsonPrimitive).content }.filter { it.isNotEmpty() }.joinToString(" - ")) }
                        c.out.println(message)
                    }
                    // --yes answers for a list that is whole: a count that does not match is for a person to look at.
                    if (o.has("yes") && s(d, "countMatches") != "true") throw Cli.Failure(1, "Not added. $message")
                    if (!yes(o, "Are these your songs? [y/N] ", "add <file.har> --yes")) throw Cli.Failure(1, "Nothing was added. Open one of your playlists on the site, scroll to its end, and save the file again.")
                    val made = c.api.post("diy/draft", buildJsonObject { put("keep", true); o.value("name")?.let { put("name", it) } })
                    kept = true
                    said(made, if (query.isEmpty()) "added as ${s(made.jsonObject, "id")}" else "taught again")
                    return made
                }
            }
        } finally { if (!kept) runCatching { c.api.send("DELETE", "diy/draft") } }
    }

    private fun chosen(d: JsonObject, playlists: Boolean): Int {
        val lists = d["lists"]!!.jsonArray.map { it.jsonObject }
        val ask = CliCommunity.terminal() ?: throw Cli.Failure(2, "This file leaves a doubt about which list is yours: add it on a terminal, or on Trackhop's page.")
        c.out.println(if (playlists) "Which one has your playlists?" else "Which one is your playlist?")
        lists.forEachIndexed { i, l -> c.out.println("${i + 1}. ${s(l, "rows")} rows"); l["first"]!!.jsonArray.forEach { c.out.println("     ${(it as JsonPrimitive).content}") } }
        return ask("Its number (0: none of them): ")?.trim()?.toIntOrNull()?.takeIf { it in 0..lists.size } ?: throw Cli.Failure(1, "Nothing was added.")
    }
}
