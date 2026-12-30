package com.xlollx.songport.server

import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.DiySwitch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/*
 * The services the user made, for scripts: the API's /diy, `trackhop diy` and the assistants' one tool, over [ServerDiy] like the pages (DiyWeb.kt).
 */

/** One of them in the list: what an assistant is told too. */
private fun diyLine(s: DiyService) = buildJsonObject { put("id", s.id); put("name", s.name); put("state", s.state.name.lowercase()) }

/** One alone: where it goes and what it asks as well. */
private fun Web.diyJson(s: DiyService) = buildJsonObject {
    diyLine(s).forEach { (k, v) -> put(k, v) }
    put("stateText", diyText(stateText(s.state))); put("canWrite", false); put("experimental", true)
    put("page", "${env.baseUrl}/connectors/${s.id}")
    put("hosts", JsonArray(s.recipe?.site?.hosts.orEmpty().map(::JsonPrimitive)))
    put("asks", buildJsonArray {
        s.recipe?.let { r ->
            DiyGuide.asks(r).zip(r.calls).forEach { (a, c) ->
                add(buildJsonObject { put("what", a.what.name.lowercase()); put("text", diyText(askText(a.what))); put("host", a.host); put("path", a.path); put("sent", sentText(c)) })
            }
        }
    })
}

/** /diy: see [DIY_CALLS]. False while there is no such thing here: then it is an address like any other that does not exist. */
internal fun Web.apiDiy(method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "diy" || rest.size > 3) return false
    val services = ServerDiy.services ?: return false
    try {
        if (rest.size == 1) { if (method == "GET") json(200, JsonArray(services.all().map(::diyLine))) else error(405, "GET /diy."); return true }
        val s = (DiyServices.numberOf(rest[1]) ?: rest[1].toIntOrNull())?.let(services::get) ?: run { error(404, diyText("diy_server_no_service")); return true }
        when (method + " " + rest.getOrNull(2).orEmpty()) {
            "GET " -> json(200, diyJson(s))
            "DELETE " -> { services.remove(s.number); json(200, buildJsonObject { put("removed", s.id) }) }
            "DELETE sign-in" -> { services.signOut(s.number); json(200, diyJson(services.get(s.number) ?: s)) }
            else -> error(405, "GET or DELETE /diy/{service}; DELETE /diy/{service}/sign-in. The rest is done on Trackhop's page: ${env.baseUrl}/connectors/missing")
        }
    } catch (e: Exception) {
        // Its message could hold the site's address.
        env.log("diy", "a call could not be answered: ${e.javaClass.simpleName}")
        error(500, "Trackhop could not do this.")
    }
    return true
}

/** Their lines in the API's description. */
internal val DIY_CALLS: List<ApiDocs.Call> get() = if (ServerDiy.services != null) ALL_DIY_CALLS else emptyList()

private val ALL_DIY_CALLS = listOf(
    ApiDocs.Call("GET", "/diy", "Services", "The services you made yourself from a site Trackhop does not have (experimental, read only: a sync's source, never its target): id (custom.1, the service of a sync's source), name, state (ready; received: it came with a file, which holds its name and its site alone, and has to be shown again; sign_in, check, changed, failing, newer, damaged). Making one, showing it again and signing in to it are done in the browser's window, on Trackhop's page /connectors/missing."),
    ApiDocs.Call("GET", "/diy/{service}", "Services", "One of them, with its hosts and what it asks them for: every call as it is sent, your own numbers and sign-in left out."),
    ApiDocs.Call("DELETE", "/diy/{service}", "Services", "Remove it, sign-in and all. Its syncs stay, and say why they stop."),
    ApiDocs.Call("DELETE", "/diy/{service}/sign-in", "Services", "Sign out: its sign-in is deleted, the service stays."),
)

/** The assistants see the list, and nothing else of it. */
internal val diyTools: List<Mcp.Tool> get() = if (!DiySwitch.shown || ServerPlugins.storeRules) emptyList() else listOf(
    Mcp.Tool("list_own_services", "List the services the user made", "The services the user added themselves from a site Trackhop does not have, each with its id, name and state. Read only: they can be a sync's source, never its target. Making, showing again, signing in or removing one is for the user, on Trackhop's page.",
        emptyList(), readOnly = true) { Mcp.Call("diy", listOf("list")) },
)

/** `trackhop diy`: the same on the command line, over the API. */
internal class CliDiy(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> get() = if (DiySwitch.shown) ALL else emptyList()

        private val ALL = listOf(
            Cli.Cmd("diy", "Services and playlists", listOf("diy", "diy show <service>", "diy signout <service>", "diy rm <service>"),
                "services you made yourself, from a site Trackhop does not have (experimental, read only)",
                "One is made on Trackhop's page, /connectors/missing: the site opens in the browser there, you sign in, open your playlists and one\n" +
                    "playlist to its end, and say whether the songs are yours. Showing it again and signing in to it are on its own page.\n" +
                    "show says which sites it goes to and every call it makes.\n" +
                    "A sync reads one by its id: trackhop new custom.1 <playlist> <service>.", listOf("show", "signout", "rm")),
        )
    }

    private fun s(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.contentOrNull
    private fun print(e: JsonElement) = c.out.println(Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), e))

    fun run(command: String, p: List<String>): Int? {
        if (command != "diy" || !DiySwitch.shown) return null
        fun id(usage: String) = s(service(p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "usage: trackhop diy $usage")), "id")!!
        val r: JsonElement = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("diy").also { if (!c.asJson) list(it.jsonArray.map { e -> e.jsonObject }) }
            "show" -> c.api.get("diy/${id("show <service>")}").also { if (!c.asJson) show(it.jsonObject) }
            "signout" -> c.api.send("DELETE", "diy/${id("signout <service>")}/sign-in").also { if (!c.asJson) c.out.println("${s(it.jsonObject, "name")}: signed out (${s(it.jsonObject, "stateText")})") }
            "rm", "remove" -> c.api.send("DELETE", "diy/${id("rm <service>")}").also { if (!c.asJson) c.out.println("Removed.") }
            else -> throw Cli.Failure(2, "usage: trackhop diy [show|signout|rm]. The rest is on Trackhop's page, /connectors/missing.")
        }
        if (c.asJson) print(r)
        return 0
    }

    private fun service(ask: String): JsonObject {
        val all = c.api.get("diy").jsonArray.map { it.jsonObject }
        return all.firstOrNull { s(it, "id") == ask || s(it, "id") == DiyServices.PREFIX + ask } ?: all.filter { s(it, "name").equals(ask, ignoreCase = true) }.singleOrNull()
            ?: throw Cli.Failure(1, "no service made by you called \"$ask\". See: trackhop diy")
    }

    private fun list(all: List<JsonObject>) {
        if (all.isEmpty()) c.out.println("No service made by you. One is made on Trackhop's page: /connectors/missing")
        all.forEach { c.out.println("${s(it, "name")}  (${s(it, "id")})  ${s(it, "state")?.replace('_', ' ')}, read only") }
    }

    private fun show(o: JsonObject) {
        c.out.println("${s(o, "name")}  (${s(o, "id")})  ${s(o, "stateText")}\nIt goes to: ${o["hosts"]!!.jsonArray.joinToString(", ") { (it as JsonPrimitive).content }.ifEmpty { "nowhere yet" }}")
        o["asks"]!!.jsonArray.map { it.jsonObject }.forEach { a -> c.out.println("  ${s(a, "text")}\n    ${s(a, "sent")?.replace("\n", "\n    ")}") }
        c.out.println("Its page: ${s(o, "page")}")
    }
}
