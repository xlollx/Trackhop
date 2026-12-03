package com.xlollx.songport.server

import com.xlollx.songport.plugins.CatalogEntry
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.Plugins
import com.xlollx.songport.plugins.WebPluginProvider
import com.xlollx.songport.server.Html.h
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * Settings › Plugins on Desktop and Docker (as the app's): the registry's catalogue of web plugins,
 * installed, turned on and off and removed here. The page under /settings/plugins, the API's
 * /plugins and `trackhop plugins`; the same list ([Plugins], in :core). Changes are the admin's.
 */

private val CAPABILITY_WORDS = mapOf(
    PluginManifests.CATALOG to "Playlists to sync from",
    PluginManifests.PLAYLISTS_READ to "Reads a playlist by its id",
    PluginManifests.SEARCH to "Finds songs",
)
private val PERMISSION_WORDS = mapOf(
    PluginManifests.TRACK_METADATA to "Receives the title, artists, album, duration and ISRC of the songs Trackhop looks up there.",
)
private val STATE_WORDS = mapOf(
    "available" to "Not installed", "installed" to "Installed, on", "disabled" to "Installed, off",
    "review" to "Off: its update reaches more than you agreed to. Turn it on to accept.",
    "delisted" to "No longer in the registry: not used. Remove it.",
)

private fun stateWords(e: CatalogEntry) = STATE_WORDS[e.state] ?: "Needs Trackhop ${e.manifest.minTrackhop} or newer"

internal fun pluginJson(e: CatalogEntry) = buildJsonObject {
    val m = e.manifest
    put("id", m.id); put("name", m.name); put("version", m.version); put("author", m.author)
    put("homepage", m.homepage); put("license", m.license); put("description", m.description); put("type", m.type)
    put("capabilities", JsonArray(m.capabilities.map(::JsonPrimitive)))
    put("hosts", JsonArray(m.hosts.map(::JsonPrimitive)))
    put("permissions", JsonArray(m.permissions.map(::JsonPrimitive)))
    put("minTrackhop", m.minTrackhop)
    put("state", e.state)
    put("installed", e.installed != null)
    put("enabled", e.installed?.enabled == true)
    put("connector", if (e.installed != null) JsonPrimitive(WebPluginProvider.serviceIdOf(m.id)) else JsonNull)
}

internal fun pluginsJson() = buildJsonObject {
    put("refreshed", Plugins.registry?.refreshedAt() ?: 0L)
    put("error", Plugins.registry?.lastError?.let(::JsonPrimitive) ?: JsonNull)
    put("plugins", buildJsonArray { Plugins.catalog().forEach { add(pluginJson(it)) } })
}

/** Does [action] on plugin [id] for [env]: what to say, or IllegalArgumentException with why not. */
private fun pluginAction(env: ServerEnv, action: String, id: String): String {
    if (!env.may(Permissions.ADMIN)) throw IllegalArgumentException("Only the admin installs or removes plugins on this server.")
    val name = Plugins.catalog().firstOrNull { it.manifest.id == id }?.manifest?.name ?: id
    return when (action) {
        "install" -> Plugins.install(id, env).let { "Installed $name: it is in Services now." }
        "enable" -> Plugins.setEnabled(id, true)?.let { "$name is on." } ?: throw IllegalArgumentException("$name is not installed.")
        "disable" -> Plugins.setEnabled(id, false)?.let { "$name is off." } ?: throw IllegalArgumentException("$name is not installed.")
        "remove" -> if (Plugins.remove(id, env)) "Removed $name. Its syncs stay, waiting for it." else throw IllegalArgumentException("$name is not installed.")
        else -> throw IllegalArgumentException("Unknown action.")
    }
}

private fun refreshPlugins(): String? = runCatching { runBlocking { Plugins.refresh() } }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }

internal fun Web.pluginsPage(r: Web.Req) {
    val back = "/settings/plugins"
    if (r.method == "POST") {
        val action = r.form["action"].orEmpty()
        if (action == "refresh") {
            val err = refreshPlugins()
            return redirect(r.ex, "$back?${if (err == null) "ok=${q("Catalogue refreshed.")}" else "err=${q("The catalogue could not be refreshed: $err")}"}")
        }
        val said = runCatching { pluginAction(env, action, r.form["id"].orEmpty()) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: "Error")}") }
        return redirect(r.ex, "$back?ok=${q(said)}")
    }
    val admin = env.may(Permissions.ADMIN)
    val body = StringBuilder(notice(r))
    val refreshed = Plugins.registry?.refreshedAt() ?: 0L
    body.append("""<div class="card"><p class="muted">Plugins add sources from their authors' servers. Only plugins of the Trackhop plugin registry are listed. A plugin gets only what its card says, never a sign-in or a key of another service.</p>
<p class="muted">${if (refreshed > 0) "Catalogue from ${h(java.time.Instant.ofEpochMilli(refreshed).toString().take(16).replace('T', ' '))} UTC." else "No catalogue yet."}${Plugins.registry?.lastError?.let { " Last refresh failed: ${h(it)}" }.orEmpty()}</p>
<div class="actions">${Html.postButton(back, "Refresh", "secondary", mapOf("action" to "refresh"))}</div></div>""")
    val list = Plugins.catalog()
    if (list.isEmpty()) body.append("""<div class="card"><p>No plugin in the catalogue.</p></div>""")
    for (e in list) {
        val m = e.manifest
        val does = m.capabilities.mapNotNull { CAPABILITY_WORDS[it] }.joinToString(" · ")
        val gets = m.permissions.mapNotNull { PERMISSION_WORDS[it] }.joinToString(" ")
        body.append("""<div class="card" id="plugin-${h(m.id)}"><h3>${h(m.name)} <span class="muted">${h(m.version)}</span></h3>
<p class="muted">${h(m.author)} · ${h(m.license)} · <a href="${h(m.homepage)}" rel="noopener noreferrer" target="_blank">Homepage</a></p>
${if (m.description.isNotBlank()) "<p>${h(m.description)}</p>" else ""}<p class="muted">$does. Talks to ${h(m.hosts.joinToString(", "))} only.${if (gets.isNotEmpty()) " ${h(gets)}" else ""}</p>
<p><strong>${h(stateWords(e))}</strong></p>""")
        if (admin) {
            val buttons = when (e.state) {
                "available" -> listOf("install" to "Install")
                "installed" -> listOf("disable" to "Turn off", "remove" to "Remove")
                "disabled", "review" -> listOf("enable" to "Turn on", "remove" to "Remove")
                else -> if (e.installed != null) listOf("remove" to "Remove") else emptyList()
            }
            if (buttons.isNotEmpty()) body.append("""<div class="actions">${buttons.joinToString(" ") { (a, label) -> Html.postButton(back, label, if (a == "install" || a == "enable") "" else "secondary", mapOf("action" to a, "id" to m.id)) }}</div>""")
        }
        body.append("</div>")
    }
    send(r.ex, 200, page("Plugins", body.toString()))
}

/** The settings page's card that leads to the catalogue. */
internal fun Web.pluginsCard(): String {
    val n = Plugins.installed().size
    return """<div class="card" id="plugins"><h3><a href="/settings/plugins">Plugins</a></h3><p class="muted">Sources added by plugins of the Trackhop plugin registry. ${if (n == 0) "None installed." else "$n installed."}</p></div>"""
}

/** GET /plugins, POST /plugins/refresh, POST /plugins/{id} (install), POST /plugins/{id}/enable|disable, DELETE /plugins/{id}; false for any other call. */
internal fun Web.apiPlugins(method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "plugins" || rest.size > 3) return false
    fun act(action: String, id: String, code: Int = 200) {
        val said = runCatching { pluginAction(env, action, id) }.getOrElse {
            return error(if (!env.may(Permissions.ADMIN)) 403 else if (Plugins.catalog().any { e -> e.manifest.id == id }) 409 else 404, it.message ?: "Error")
        }
        json(code, buildJsonObject { put("result", said); Plugins.catalog().firstOrNull { it.manifest.id == id }?.let { put("plugin", pluginJson(it)) } })
    }
    when {
        rest.size == 1 && method == "GET" -> json(200, pluginsJson())
        rest == listOf("plugins", "refresh") && method == "POST" -> {
            refreshPlugins()?.let { return true.also { _ -> error(502, "The catalogue could not be refreshed: $it") } }
            json(200, pluginsJson())
        }
        rest.size == 2 && method == "POST" -> act("install", rest[1], 201)
        rest.size == 2 && method == "DELETE" -> act("remove", rest[1])
        rest.size == 3 && method == "POST" && rest[2] in setOf("enable", "disable") -> act(rest[2], rest[1])
        else -> error(405, "GET /plugins, POST /plugins/refresh, POST or DELETE /plugins/{id}, POST /plugins/{id}/enable|disable.")
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val PLUGIN_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/plugins", "Plugins", "The plugin catalogue (the registry's web plugins this server may list) with each one's state: available, installed, disabled, review (its update asks for more hosts: enable to accept), delisted, incompatible. refreshed (epoch ms) and error say how the last refresh went."),
    ApiDocs.Call("POST", "/plugins/refresh", "Plugins", "Ask the registry for its catalogue now (it is asked once a day by itself)."),
    ApiDocs.Call("POST", "/plugins/{id}", "Plugins", "Install a plugin of the catalogue (admin): its connector is added to the services."),
    ApiDocs.Call("POST", "/plugins/{id}/enable", "Plugins", "Turn an installed plugin on (admin); also accepts what its last update asked for."),
    ApiDocs.Call("POST", "/plugins/{id}/disable", "Plugins", "Turn an installed plugin off (admin)."),
    ApiDocs.Call("DELETE", "/plugins/{id}", "Plugins", "Remove a plugin (admin). Syncs that use it stay, waiting for it."),
)

/** `trackhop plugins [list|install <id>|remove <id>|enable <id>|disable <id>|refresh]`. */
internal class CliPlugins(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("plugins", "Services and playlists", listOf("plugins", "plugins install <id>", "plugins remove <id>", "plugins enable|disable <id>", "plugins refresh"),
                "the plugin catalogue: web plugins of the Trackhop plugin registry, and which are installed",
                "install adds the plugin's connector to the services; remove takes it away (its syncs stay).", listOf("install", "remove", "enable", "disable", "refresh")),
        )
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.s() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()

    fun run(command: String, p: List<String>, @Suppress("UNUSED_PARAMETER") o: Cli.Opts): Int? {
        if (command != "plugins") return null
        val out = c.out
        fun id() = p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "usage: trackhop plugins ${p[0]} <id>   (the ids: trackhop plugins)")
        val r: JsonObject = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("plugins").jsonObject
            "refresh" -> c.api.post("plugins/refresh").jsonObject
            "install", "add" -> c.api.post("plugins/${enc(id())}").jsonObject
            "remove", "rm" -> c.api.send("DELETE", "plugins/${enc(id())}").jsonObject
            "enable", "disable" -> c.api.post("plugins/${enc(id())}/${p[0]}").jsonObject
            else -> throw Cli.Failure(2, "usage: trackhop plugins [install|remove|enable|disable <id>|refresh]")
        }
        if (c.asJson) {
            out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), r))
            return 0
        }
        r["result"]?.s()?.let { out.println(it); return 0 }
        val list = (r["plugins"] as? JsonArray).orEmpty().map { it.jsonObject }
        if (list.isEmpty()) out.println("No plugin in the catalogue.${r["error"].s().takeIf { it.isNotEmpty() }?.let { " Last refresh failed: $it" }.orEmpty()}")
        for (e in list) {
            out.println("${e["id"].s()}  ${e["name"].s()} ${e["version"].s()}  [${e["state"].s()}]")
            out.println("  ${e["description"].s().ifEmpty { e["author"].s() }}  (talks to ${(e["hosts"] as? JsonArray).orEmpty().joinToString(", ") { it.s() }})")
        }
        return 0
    }
}
