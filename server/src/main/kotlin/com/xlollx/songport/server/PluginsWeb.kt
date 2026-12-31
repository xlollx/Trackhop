package com.xlollx.songport.server

import com.xlollx.songport.community.Community
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.InstalledPlugin
import com.xlollx.songport.plugins.PluginAuth
import com.xlollx.songport.plugins.PluginChange
import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginPlatform
import com.xlollx.songport.plugins.PluginPolicy
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.plugins.RegistryProblem
import com.xlollx.songport.plugins.WebPlugins
import com.xlollx.songport.server.Html.h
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
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Web plugins on Desktop and Docker: the page /settings/plugins, the API's /plugins and `trackhop
 * plugins`, over the same engine as the app's Tools › Web plugins (android/core/.../plugins).
 *
 * The rules are the app's: the Microsoft Store package ([storeRules], like the Play build) lists the
 * official web plugins listed for the stores, the other packages the whole list (web plugins: app plugins
 * are Android apps); each adds any valid web plugin by its address. Nothing is installed without the user allowing each capability. On a server
 * shared by several people, only the admin manages plugins.
 *
 * While plugins are switched off ([PluginsSwitch]) none of the three is there: no card, the address
 * answers as one that does not exist, the API and the command line do not know the word.
 */
internal object ServerPlugins {
    /** The Microsoft Store package: set by installServerConnectors(officialOnly). */
    @Volatile var storeRules = false

    private val stores = ConcurrentHashMap<String, PluginStore>()
    private val clients = ConcurrentHashMap<String, WebPlugins>()
    private val waiting = ConcurrentHashMap<String, Waiting>()
    private val random = SecureRandom()

    /** A plugin found and not yet allowed: kept on the server for [WAIT_MS], under a token. */
    class Waiting(val owner: String, val candidate: PluginInstaller.Candidate, val until: Long)

    private const val WAIT_MS = 15 * 60 * 1000L

    fun platform(edition: Html.Edition) = if (edition == Html.Edition.DESKTOP) PluginPlatform.DESKTOP else PluginPlatform.DOCKER

    fun policy(web: Web) = policy(web.edition)

    /** The rules of this package; the version is the server's own (`dev` outside a build), as `minAppVersion` counts it. */
    fun policy(edition: Html.Edition) = PluginPolicy(
        channel = if (storeRules) PluginCatalog.Channel.STORE else PluginCatalog.Channel.FULL,
        anyWebByUrl = true,
        platform = platform(edition),
        appVersion = serverVersion(),
    )

    /** The web plugins and those built in, for a report's head; none while they are switched off. */
    fun reportLines(env: ServerEnv): List<String> = com.xlollx.songport.plugins.PluginLines.installed { ServerCommunity.of(env).open }

    fun store(env: ServerEnv): PluginStore = stores.getOrPut(env.dataDir.absolutePath) { PluginStore(File(env.dataDir, "plugins"), env.tokens) }

    fun clients(env: ServerEnv): WebPlugins = clients.getOrPut(env.dataDir.absolutePath) { WebPlugins(store(env), policy(Html.Edition.SERVER), log = { env.log("Plugins", it) }) }

    /** At the engine's start: a sync of [env] can read from the web plugins installed there. */
    fun installSources(env: ServerEnv, edition: Html.Edition) {
        val sources by lazy {
            com.xlollx.songport.plugins.PluginSources(
                store(env), clients(env), policy(edition), mayInstall = { env.may(Permissions.ADMIN) }, list = { catalog(env, edition).cached() },
                onRestored = { kotlin.concurrent.thread(isDaemon = true, name = "plugin-list") { runCatching { refresh(env, edition) }.onFailure { env.log("Plugins", "the plugin list could not be read: ${it.message}") } } },
            )
        }
        com.xlollx.songport.providers.Providers.pluginSources = { sources }
    }

    fun catalog(web: Web): PluginCatalog = catalog(web.env, web.edition)

    private val refreshing = Any()
    private val failed = ConcurrentHashMap<String, Pair<Long, PluginCatalog.Snapshot>>()
    private const val RETRY_MS = 15 * 60 * 1000L

    /** Another registry than the published one: for the tests only. */
    @Volatile internal var testCatalog: ((File, PluginPolicy) -> PluginCatalog)? = null

    private fun catalog(env: ServerEnv, edition: Html.Edition): PluginCatalog {
        val p = policy(edition)
        val dir = File(env.dataDir, "plugin-registry")
        return testCatalog?.invoke(dir, p) ?: PluginCatalog(dir, p.channel, p.platform, p.appVersion)
    }

    /**
     * The list as it is now: asked again once a day ([force]: now), and what is installed brought in line
     * with it (a plugin taken out stops, an update applies or waits). Every way to a plugin goes through
     * here first, and the scheduler does every day: nobody has to press a button for a plugin to be stopped.
     */
    fun refresh(env: ServerEnv, edition: Html.Edition, force: Boolean = false): PluginCatalog.Snapshot = synchronized(refreshing) {
        val now = System.currentTimeMillis()
        // Without a connection a page would wait for the network at every opening.
        failed[env.dataDir.absolutePath]?.takeIf { !force && now - it.first in 0 until RETRY_MS }?.let { return it.second }
        val s = runBlocking { catalog(env, edition).refresh(force) }
        if (s.problem == RegistryProblem.OFFLINE || s.problem == RegistryProblem.UNAVAILABLE) failed[env.dataDir.absolutePath] = now to s else failed.remove(env.dataDir.absolutePath)
        store(env).reconcile(s).forEach { env.log("Plugins", "$it: changed by the plugin list") }
        s
    }

    fun hold(env: ServerEnv, c: PluginInstaller.Candidate): String {
        val now = System.currentTimeMillis()
        waiting.entries.removeIf { it.value.until < now }
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        waiting[token] = Waiting(env.owner, c, now + WAIT_MS)
        return token
    }

    fun held(env: ServerEnv, token: String): PluginInstaller.Candidate? =
        waiting[token]?.takeIf { it.owner == env.owner && it.until >= System.currentTimeMillis() }?.candidate

    fun drop(token: String) { waiting.remove(token) }

    private class Said(val owner: String, val ok: Boolean, val text: String, val until: Long)
    private val notices = LinkedHashMap<String, Said>()

    /** The address of the plugins' page that says [text], once done: the words wait here under a number, because words in an address could be put there by a link. */
    fun say(env: ServerEnv, ok: Boolean, text: String): String = synchronized(notices) {
        val now = System.currentTimeMillis()
        notices.values.removeIf { it.until < now }
        while (notices.size >= 200) notices.remove(notices.keys.first())
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        notices[token] = Said(env.owner, ok, text, now + WAIT_MS)
        "/settings/plugins?said=$token"
    }

    /** What [say] left under [token], and whether it is good news. */
    fun said(env: ServerEnv, token: String): Pair<Boolean, String>? = synchronized(notices) {
        notices[token]?.takeIf { it.owner == env.owner && it.until >= System.currentTimeMillis() }?.let { it.ok to it.text }
    }
}

/** What a plugin found by [find] needs next: the user's consent, or (self-hosted) their server's address. */
private fun Web.found(f: PluginInstaller.Found): JsonObject = buildJsonObject {
    when (f) {
        is PluginInstaller.Found.Web -> {
            put("found", "web")
            put("token", ServerPlugins.hold(env, f.candidate))
            put("needsAddress", f.candidate.needsAddress)
            put("listed", f.candidate.listed)
            put("host", f.candidate.host?.let(::JsonPrimitive) ?: JsonNull)
            // Of a backup: what was allowed there, and whether its key came too.
            f.candidate.before?.let { b -> put("before", buildJsonArray { b.forEach { add(JsonPrimitive(it.key)) } }); put("keyKept", f.candidate.keyKept) }
            put("plugin", manifestJson(f.candidate.manifest))
        }
        is PluginInstaller.Found.Refused -> {
            put("found", "refused")
            put("reason", f.reason.name.lowercase())
            put("message", refusalText(f))
        }
    }
}

private fun manifestJson(m: com.xlollx.songport.plugins.PluginManifest) = buildJsonObject {
    put("id", m.id)
    put("kind", "web")
    put("name", m.name)
    put("version", m.version.toString())
    put("description", m.description)
    put("author", m.author)
    put("official", m.official)
    put("notice", m.notice?.let(::JsonPrimitive) ?: JsonNull)
    put("capabilities", buildJsonArray { m.capabilities.forEach { add(JsonPrimitive(it.key)) } })
    // What each capability sends, in words, and the sites whose links it reads.
    put("asks", buildJsonObject { m.capabilities.forEach { put(it.key, capabilityText(it, m)) } })
    put("linkSites", buildJsonArray { m.linkSites.forEach { add(JsonPrimitive(it)) } })
    put("needsKey", m.auth is PluginAuth.Key)
    (m.auth as? PluginAuth.Key)?.let { put("keyLabel", it.label) }
    m.homepage?.let { put("homepage", it) }
    put("source", m.source)
}

private fun Web.installedJson(p: InstalledPlugin) = buildJsonObject {
    val m = p.parsed
    put("id", p.id)
    put("name", m?.name ?: p.id)
    put("version", m?.version?.toString() ?: "")
    put("address", p.base)
    put("listed", p.listed)
    put("enabled", p.enabled)
    put("delisted", p.delisted)
    // False where this package does not use it (not in its list): it is never called.
    put("usable", !p.delisted && ServerPlugins.policy(this@installedJson).allows(p))
    // The id a sync reads it by ("source": {"service": …}), null while it cannot be a source.
    put("source", com.xlollx.songport.providers.Providers.pluginSourcesOffered().firstOrNull { it.id == com.xlollx.songport.plugins.PluginSources.PREFIX + p.id }?.id?.let(::JsonPrimitive) ?: JsonNull)
    put("unconfirmed", p.unconfirmed)
    put("restored", p.restored)
    put("wasOn", p.wasOn)
    put("updateWaiting", p.pending != null)
    // What the update changes of what was agreed to, and the id its approval has to name.
    p.pendingParsed?.let { next ->
        put("update", buildJsonObject {
            put("id", p.pendingId)
            put("version", next.version.toString())
            put("official", next.official)
            put("notice", next.notice?.let(::JsonPrimitive) ?: JsonNull)
            put("changes", buildJsonArray { p.changes.forEach { c -> add(buildJsonObject { put("what", c.what.key); put("from", c.from); put("to", c.to); put("text", changeText(c, next.notice)) }) } })
        })
    }
    put("capabilities", buildJsonArray { m?.capabilities?.forEach { add(JsonPrimitive(it.key)) } })
    put("allowed", buildJsonArray { p.granted.sorted().forEach { add(JsonPrimitive(it)) } })
    put("hasKey", ServerPlugins.store(env).hasKey(p.id))
    put("keyMissing", ServerPlugins.store(env).keyMissing(p))
    put("pausedUntil", ServerPlugins.clients(env).pausedUntil(p.id))
}

internal fun Web.pluginsJson(catalog: PluginCatalog.Snapshot) = buildJsonObject {
    put("installed", buildJsonArray { ServerPlugins.store(env).all().forEach { add(installedJson(it)) } })
    put("catalog", buildJsonObject {
        put("checkedAt", catalog.checkedAt?.let(::JsonPrimitive) ?: JsonNull)
        put("problem", catalog.problem?.name?.lowercase()?.let(::JsonPrimitive) ?: JsonNull)
        put("plugins", buildJsonArray {
            PluginInstaller(ServerPlugins.policy(this@pluginsJson)).community(catalog)?.let { c -> add(buildJsonObject { manifestJson(c.manifest).forEach { (k, v) -> put(k, v) }; put("needsVersion", JsonNull) }) }
            catalog.entries.forEach { e ->
                add(buildJsonObject { manifestJson(e.manifest).forEach { (k, v) -> put(k, v) }; put("needsVersion", e.needs?.toString()?.let(::JsonPrimitive) ?: JsonNull) })
            }
        })
    })
    put("addAnyAddress", ServerPlugins.policy(this@pluginsJson).anyWebByUrl)
}

/** One change of an update, in words: the old and the new. */
private fun changeText(c: PluginChange, notice: String?): String = when (c.what) {
    PluginChange.What.ADDRESS -> tx("web_its_address_changes", c.from, c.to)
    PluginChange.What.KEY -> tx("web_key_sent_changes", c.from.ifEmpty { tx("web_no_key") }, c.to.ifEmpty { tx("web_no_key") })
    PluginChange.What.LINKS -> tx("plugins24_change_links", c.to)
    PluginChange.What.UNOFFICIAL -> tx("web_it_is_no_longer_official", notice.orEmpty())
}

private val STALE_LIST get() = tx("web_this_plugin_list_was_written_more")
private val LOOK_FIRST get() = tx("web_restored_from_a_backup_it_comes")
private const val KEY_AGAIN = "Its key was for the address of before: on another server it is deleted, and you give it again."

private fun refusalText(r: PluginInstaller.Found.Refused): String = when (r.reason) {
    PluginInstaller.Reason.NOT_AN_ADDRESS -> tx("web_not_a_plugin_address_https_or")
    PluginInstaller.Reason.NOT_LISTED -> r.detail ?: tx("plugins24_err_not_listed")
    PluginInstaller.Reason.NOT_A_PLUGIN -> tx("web_this_address_does_not_answer_like") + (r.detail?.let { " ($it)" } ?: "") + "."
    PluginInstaller.Reason.INVALID -> tx("web_this_plugins_manifest_is_not_valid", r.detail.orEmpty())
    PluginInstaller.Reason.OTHER_PLATFORM -> tx("web_this_plugin_is_not_for_desktop")
    PluginInstaller.Reason.NEEDS_NEWER_APP -> r.detail?.let { tx("web_this_plugin_needs_trackhop_or_newer", it) } ?: tx("plugins24_err_newer")
    PluginInstaller.Reason.WRONG_ADDRESS -> tx("web_this_plugin_answers_at_another") + (r.detail?.let { ": $it" } ?: "") + "."
    PluginInstaller.Reason.TAKEN -> tx("web_a_plugin_of_the_trackhop_plugin")
    PluginInstaller.Reason.RESERVED -> tx("web_plugins_named_org_trackhop_come")
    PluginInstaller.Reason.OLD_LIST -> tx("web_the_plugin_list_here_is_more")
    PluginInstaller.Reason.UNREACHABLE -> tx("plugins24_err_unreachable", r.detail.orEmpty())
}

/** Finds what [input] names (an id, an address, a trackhop.org/plugins link). */
private fun Web.find(input: String): PluginInstaller.Found = runBlocking {
    val catalog = ServerPlugins.catalog(this@find)
    PluginInstaller(ServerPlugins.policy(this@find)).find(input, ServerPlugins.refresh(env, edition), catalog, ServerPlugins.store(env))
        .let { if (it is PluginInstaller.Found.Web && it.candidate.manifest.id == Community.ID && !ServerCommunity.alone(env)) PluginInstaller.Found.Refused(PluginInstaller.Reason.NOT_LISTED, sharedReason()) else it }
}

private fun Web.serverAddress(token: String, address: String): PluginInstaller.Found? {
    val c = ServerPlugins.held(env, token) ?: return null
    return runBlocking { PluginInstaller(ServerPlugins.policy(this@serverAddress)).withAddress(c, address) }.also { ServerPlugins.drop(token) }
}

/** Installs the plugin waiting under [token] with what the user allowed. */
private fun Web.allow(token: String, allowed: List<String>, key: String?): InstalledPlugin {
    val c = ServerPlugins.held(env, token) ?: throw IllegalArgumentException(tx("web_nothing_waits_it_lasts_15_minutes"))
    if (c.manifest.id == Community.ID) require(ServerCommunity.alone(env)) { sharedReason() }
    val caps = allowed.map { Capability.of(it) ?: throw IllegalArgumentException("Unknown capability \"${it.take(20)}\": ${Capability.entries.joinToString { c -> c.key }}.") }.toSet()
    val p = ServerPlugins.store(env).install(c, caps, key?.takeIf { it.isNotBlank() })
    ServerPlugins.drop(token)
    // Whether its database takes reports today: a question to trackhop.org, with nothing about the person in it.
    if (p.id == Community.ID) runBlocking { ServerCommunity.of(env).refreshStatus() }
    return p
}

private fun Web.refreshPlugins(): PluginCatalog.Snapshot = ServerPlugins.refresh(env, edition, force = true)

// ---------------------------------------------------------------------------------------- page

internal fun Web.pluginsPage(r: Web.Req) {
    val back = "/settings/plugins"
    if (!env.may(Permissions.ADMIN)) return send(r.ex, 403, page(tx("plugins_title"), NOT_ALLOWED))
    val store = ServerPlugins.store(env)
    if (r.method == "POST") {
        val id = r.form["id"].orEmpty()
        // "1" of a button, "on" of the page's switch.
        val on = r.form["on"] == "1" || r.form["on"] == "on"
        fun done(ok: String) = redirect(r.ex, ServerPlugins.say(env, true, ok))
        fun fail(err: String) = redirect(r.ex, ServerPlugins.say(env, false, err))
        fun next(f: PluginInstaller.Found?) {
            val o = f?.let { found(it) } ?: return fail(tx("web_nothing_waits_find_the_plugin_again"))
            when ((o["found"] as JsonPrimitive).content) {
                "web" -> redirect(r.ex, "$back?${if ((o["needsAddress"] as JsonPrimitive).content == "true") "address" else "consent"}=${(o["token"] as JsonPrimitive).content}")
                else -> fail((o["message"] as JsonPrimitive).content)
            }
        }
        return when (r.form["action"]) {
            "find" -> next(find(r.form["address"].orEmpty()))
            "server" -> next(serverAddress(r.form["token"].orEmpty(), r.form["address"].orEmpty()))
            "allow" -> runCatching { allow(r.form["token"].orEmpty(), r.rawForm.filter { it.first == "cap" }.map { it.second }, r.form["key"]) }
                .fold({ done(tx("web_added_3", it.parsed?.name ?: it.id)) }, { fail(it.message ?: tx("web_not_added")) })
            "toggle" -> if (on && store.get(id)?.restored == true) fail(LOOK_FIRST) else runCatching { store.setEnabled(id, on) }.fold({ done(tx("web_lidarr_saved")) }, { fail(tx("web_not_installed")) })
            "grant" -> runCatching { store.setGranted(id, r.rawForm.filter { it.first == "cap" }.mapNotNull { Capability.of(it.second) }.toSet()) }.fold({ done(tx("web_lidarr_saved")) }, { fail(tx("web_not_installed")) })
            "approve" -> runCatching { store.approve(id, r.form["update"]) }.fold({ done(tx("web_update_applied")) }, { fail(tx("web_another_update_waits_now")) })
            "key" -> runCatching { store.setKey(id, r.form["key"].orEmpty()) }.fold({ done(tx("web_lidarr_saved")) }, { fail(tx("web_not_a_usable_key")) })
            // What happens to the reports sent is asked first (CommunityWeb.kt).
            "remove" -> if (id == Community.ID && ServerCommunity.of(env).sent().isNotEmpty()) redirect(r.ex, "/settings/plugins/community/remove") else { store.remove(id); done(tx("web_removed_with_everything_it_kept")) }
            "refresh" -> when (val why = refreshPlugins().problem) {
                null -> done(tx("web_the_plugin_list_is_up_to"))
                RegistryProblem.STALE -> fail(STALE_LIST)
                else -> fail(tx("web_the_plugin_list_could_not_be", why.name.lowercase()))
            }
            else -> fail("Unknown action.")
        }
    }
    val snapshot = ServerPlugins.refresh(env, edition)
    val body = StringBuilder(r.query["said"]?.let { ServerPlugins.said(env, it) }?.let { (ok, text) -> """<div class="card ${if (ok) "ok" else "err"}">${h(text)}</div>""" } ?: "")
    r.query["consent"]?.let { token -> ServerPlugins.held(env, token)?.let { body.append(if (it.manifest.id == Community.ID) communityConsent(back, token) else consentCard(back, token, it)) } }
    r.query["address"]?.let { token ->
        ServerPlugins.held(env, token)?.let { c ->
            body.append("""${shade(back)}<div class="card ask"><h3>${h(c.manifest.name)}</h3><p class="muted">${h(c.manifest.description)}</p>
<form method="post" action="$back"><input type="hidden" name="action" value="server"><input type="hidden" name="token" value="${h(token)}">
<label for="srv">${th("web_the_address_of_your_server")}</label><input id="srv" name="address" type="text" inputmode="url" autocapitalize="off" placeholder="http://192.168.1.10:8080" required>
<p class="two-b"><button>${th("connect_continue")}</button> <a class="button secondary" href="$back">${th("cancel")}</a></p></form></div>""")
        }
    }
    body.append(communityCard(snapshot))
    val policy = ServerPlugins.policy(this)
    // What a backup brought: which were in use there, each with the sheet that turns it on.
    body.append(SettingsRows.section(tx("plugins24_backup_title"), store.all().filter { it.restored && it.wasOn && policy.allows(it) }.map { p ->
        val name = p.parsed?.name ?: p.id
        if (p.delisted) """<div class="set set-r">${SettingsRows.face("extension", name, tx(if (p.unconfirmed) "web_waiting_for_the_plugin_list" else "web_taken_out_of_the_list"))}</div>"""
        else SettingsRows.button(back, "extension", name, tx("web_see_what_it_may_do"), mapOf("action" to "find", "address" to p.id))
    }, 3, tx("plugins24_backup_desc")))
    // Trackhop Community has its own card.
    val installed = store.all().filter { it.id != Community.ID }
    body.append(SettingsRows.section(tx("plugins24_installed"), installed.flatMap { p -> p.parsed?.let { installedRows(back, p, it) }.orEmpty() }, 3))
    body.append(SettingsRows.section(tx("plugins24_add_address"), listOf("""<form method="post" action="$back" class="set-b set-own"><input type="hidden" name="action" value="find"><label for="addr">${th("plugins24_address_hint")}</label>
<span class="set-add"><input id="addr" name="address" type="text" inputmode="url" autocapitalize="off" placeholder="https://plugin.example.org/v1" required> <button>${th("plugins24_add")}</button></span></form>"""), 0,
        tx("plugins24_add_address_desc") + if (policy.anyWebByUrl) "" else " " + tx("web_plugins_of_the_trackhop_plugin_list")))
    val web = snapshot.entries
    // One already here is above, with its switch: only what can still be added stays in the list.
    val more = web.filter { e -> installed.none { it.id == e.id } }
    // What is shown is the last list that could be read, as the app says it.
    val said = when {
        web.isEmpty() -> tx(snapshot.problem?.emptyText ?: "plugins24_catalog_empty")
        snapshot.problem == RegistryProblem.STALE -> STALE_LIST
        snapshot.problem != null -> tx("plugins24_catalog_offline")
        else -> ""
    }
    body.append(SettingsRows.section(tx("plugins24_catalog"), more.map { e ->
        val m = e.manifest
        val about = listOfNotNull(m.description, when { e.needs != null -> tx("web_needs_trackhop", e.needs); !m.official -> tx("plugins24_note_badge"); else -> null }).joinToString(" · ")
        if (e.needs != null) """<div class="set set-r">${SettingsRows.face("extension", m.name, about)}</div>"""
        else SettingsRows.button(back, "extension", m.name, about, mapOf("action" to "find", "address" to m.id))
    }, 3).ifEmpty { if (said.isEmpty()) "" else """<h2 class="set-h set-3">${th("plugins24_catalog")}</h2>""" })
    if (said.isNotEmpty()) body.append("""<p class="set-d">${h(said)}</p>""")
    body.append("""<p class="actions">${Html.postButton(back, tx("plugins24_refresh"), "secondary", mapOf("action" to "refresh"))}</p>""").append(SettingsRows.SCRIPT)
    send(r.ex, 200, page(tx("plugins24_title"), body.toString()))
}

/** An installed plugin as the app has it: its switch, and "What it may do" with everything else about it. */
private fun Web.installedRows(back: String, p: InstalledPlugin, m: com.xlollx.songport.plugins.PluginManifest): List<String> {
    val store = ServerPlugins.store(env)
    val policy = ServerPlugins.policy(this)
    val state = listOfNotNull(
        p.base.substringAfter("://").substringBefore('/'),
        tx("web_not_in_the_list").takeIf { !p.listed && policy.allows(p) },
        when {
            p.unconfirmed -> tx("web_restored_from_a_backup_waiting_for")
            p.delisted -> tx("web_taken_out_of_the_list_off")
            !policy.allows(p) -> tx("web_not_in_the_plugin_list_off")
            p.restored -> tx("web_restored_from_a_backup_off_until")
            else -> null
        },
        tx("web_an_update_waits_for_you").takeIf { p.pending != null },
        tx("web_needs_its_key").takeIf { store.keyMissing(p) },
    ).joinToString(" · ")
    val usable = !p.delisted && policy.allows(p)
    // One of a backup comes on through its sheet, never by the switch alone.
    val first = when {
        !usable -> """<div class="set set-r">${SettingsRows.face("extension", m.name, state)}</div>"""
        p.restored -> SettingsRows.button(back, "extension", m.name, state, mapOf("action" to "find", "address" to p.id))
        else -> SettingsRows.switch("on-${p.id}", "extension", m.name, state, "toggle", "on", p.enabled, mapOf("id" to p.id), to = back)
    }
    val more = buildString {
        append("""<p class="muted">${h(m.description)} · ${th("web_by_version", h(m.author), h(m.version.toString()))}</p>""")
        p.pendingParsed?.let { next ->
            append("""<p>${th("web_version_changes_what_you_agreed_to", h(next.version.toString()))}</p><ul>${p.changes.joinToString("") { "<li>${h(changeText(it, next.notice))}</li>" }}</ul>""")
            if (store.hasKey(p.id) && p.changes.any { it.what == PluginChange.What.ADDRESS }) append("""<p class="muted">$KEY_AGAIN</p>""")
            append(Html.postButton(back, tx("web_apply_the_update"), "", mapOf("action" to "approve", "id" to p.id, "update" to p.pendingId.orEmpty())))
        }
        (m.auth as? PluginAuth.Key)?.takeIf { store.keyMissing(p) }?.let { auth ->
            append("""<form method="post" action="$back"><input type="hidden" name="action" value="key"><input type="hidden" name="id" value="${h(p.id)}">
<label>${th("web_kept_with_your_sign_ins_sent", h(auth.label))}<input name="key" type="password" autocomplete="off" required></label> <button>${th("web_lidarr_save")}</button></form>""")
        }
        append("""<form method="post" action="$back"><input type="hidden" name="action" value="grant"><input type="hidden" name="id" value="${h(p.id)}">""")
        m.capabilities.forEach { c -> append("""<label class="check"><input type="checkbox" name="cap" value="${c.key}"${if (c.key in p.granted) " checked" else ""}> ${h(capabilityText(c, m))}</label>""") }
        append("""<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        append(Html.postButton(back, env.text("remove"), "secondary danger", mapOf("action" to "remove", "id" to p.id), confirm = tx("web_remove_and_everything_it_kept_here", m.name)))
    }
    return listOf(first, SettingsRows.fold("p-${p.id}", "", tx("plugins24_manage"), "", more, open = p.pending != null || store.keyMissing(p)))
}

/** On a phone what is asked is a sheet over the page, as in the app: beside it, a tap goes back. */
internal fun shade(back: String) = """<a class="shade ph" href="$back" aria-label="${th("alexa_close")}"></a>"""

private fun Web.consentCard(back: String, token: String, c: PluginInstaller.Candidate): String {
    val m = c.manifest
    val auth = m.auth as? PluginAuth.Key
    return buildString {
        append("""${shade(back)}<div class="card ask"><h3>${th("plugins24_consent_title", h(m.name))}</h3><p>${h(m.description)}</p><p class="muted">${th("web_by_version", h(m.author), h(m.version.toString()))}${c.host?.let { " · ${th("web_answers_from", h(it))}" } ?: ""}</p>""")
        if (!c.listed) append("""<p class="err">${th("web_not_in_the_trackhop_plugin_list")}</p>""")
        if (!m.official) append("""<p class="err">${th("web_unofficial_2", h(m.notice.orEmpty()))}</p>""")
        append("""<form method="post" action="$back"><input type="hidden" name="action" value="allow"><input type="hidden" name="token" value="${h(token)}">""")
        m.capabilities.forEach { cap -> append("""<label class="check"><input type="checkbox" name="cap" value="${cap.key}"${if (cap in c.ticked) " checked" else ""}> ${h(capabilityText(cap, m))}</label>""") }
        if (auth != null) append("""<label for="key">${th("web_kept_with_your_sign_ins_sent", h(auth.label))}</label><input id="key" name="key" type="password" autocomplete="off"${if (c.keyKept) """ placeholder="${th("web_the_one_of_the_backup_is")}"""" else " required"}>""")
        append("""<p class="two-b"><button>${th("plugins24_allow")}</button> <a class="button secondary" href="$back">${th("cancel")}</a></p></form></div>""")
    }
}

private fun capabilityText(c: Capability, m: com.xlollx.songport.plugins.PluginManifest) = when (c) {
    Capability.PLAYLISTS -> tx("plugins24_cap_playlists")
    Capability.LINKS -> tx("plugins24_cap_links", m.linkSites.joinToString(", "))
    Capability.SEARCH -> tx("web_search_songs_a_songs_title_artists")
    Capability.WRITE -> tx("plugins24_cap_write")
    Capability.REPORT -> tx("web_receive_the_problem_reports_you")
}

/** The Tools page's group of the plugins; null where there are none, or who looks may not add any. */
internal fun Web.pluginsGroup(): ToolGroup? {
    if (!PluginsSwitch.shown || !env.may(Permissions.ADMIN)) return null
    val n = ServerPlugins.store(env).all().size
    return ToolGroup("plugins", tx("plugins24_title"), tx("plugins24_section_desc"), 3, listOf(
        Tool("/settings/plugins", tx("plugins24_open"), if (n == 0) tx("plugins24_open_desc") else tx("web_installed", n), tx("plugins24_open_desc"), "extension"),
    ))
}

// ---------------------------------------------------------------------------------------- API

/** /plugins: GET the installed ones and the list; POST find, address, install, refresh; POST and DELETE /plugins/{id}. */
internal fun Web.apiPlugins(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!PluginsSwitch.shown || rest.firstOrNull() != "plugins" || rest.size > 2) return false
    if (!env.may(Permissions.ADMIN)) return true.also { error(403, "Only the server's admin manages plugins.") }
    val store = ServerPlugins.store(env)
    when {
        rest.size == 1 && method == "GET" -> json(200, pluginsJson(ServerPlugins.refresh(env, edition)))
        rest.size == 2 && method == "POST" && rest[1] == "find" -> {
            val address = body()?.text("address") ?: return true.also { error(400, "Send JSON: {\"address\": \"<address or id>\"}.") }
            json(200, found(find(address)))
        }
        rest.size == 2 && method == "POST" && rest[1] == "address" -> {
            val b = body()
            val f = serverAddress(b?.text("token").orEmpty(), b?.text("address").orEmpty()) ?: return true.also { error(404, "Nothing waits under this token: find the plugin again.") }
            json(200, found(f))
        }
        rest.size == 2 && method == "POST" && rest[1] == "install" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"token\", \"allow\": [\"playlists\", ...], \"key\"?}.") }
            val allowed = (b["allow"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            val p = runCatching { allow(b.text("token").orEmpty(), allowed, b.text("key")) }.getOrElse { return true.also { _ -> error(400, it.message ?: "Not installed.") } }
            json(201, installedJson(p))
        }
        rest.size == 2 && method == "POST" && rest[1] == "refresh" -> json(200, pluginsJson(refreshPlugins()))
        rest.size == 2 && method == "POST" -> {
            val id = rest[1]
            if (store.get(id) == null) return true.also { error(404, "No plugin installed with this id.") }
            val b = body() ?: return true.also { error(400, "Send JSON: {\"enabled\"?, \"allow\"?: [...], \"approve\"?: \"<update id>\", \"key\"?}.") }
            if ((b["enabled"] as? JsonPrimitive)?.contentOrNull == "true" && store.get(id)!!.restored) return true.also { error(409, LOOK_FIRST) }
            // First, so that a refused approval changes nothing else either.
            (b["approve"] as? JsonPrimitive)?.contentOrNull?.takeIf { it != "false" }?.let { shown ->
                runCatching { store.approve(id, shown) }.onFailure { return true.also { _ -> error(409, "\"approve\" is the id of the update that waits now (update.id of GET /plugins), after reading its changes.") } }
            }
            (b["enabled"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()?.let { store.setEnabled(id, it) }
            (b["allow"] as? JsonArray)?.let { a -> store.setGranted(id, a.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let { k -> Capability.of(k) } }.toSet()) }
            b.text("key")?.let { k -> runCatching { store.setKey(id, k) }.onFailure { return true.also { _ -> error(400, "Not a usable key.") } } }
            json(200, installedJson(store.get(id)!!))
        }
        rest.size == 2 && method == "DELETE" -> {
            if (store.get(rest[1]) == null) return true.also { error(404, "No plugin installed with this id.") }
            if (rest[1] == Community.ID) communityRemoval(query["reports"])?.let { (code, why) -> return true.also { error(code, why) } }
            store.remove(rest[1])
            json(200, buildJsonObject { put("removed", rest[1]) })
        }
        else -> error(405, "GET /plugins; POST /plugins/find, /plugins/address, /plugins/install, /plugins/refresh, /plugins/{id}; DELETE /plugins/{id}.")
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val PLUGINS_CALLS: List<ApiDocs.Call> get() = if (PluginsSwitch.shown) ALL_PLUGINS_CALLS else emptyList()

private val ALL_PLUGINS_CALLS = listOf(
    ApiDocs.Call("GET", "/plugins", "Settings", "The web plugins installed (id, name, address, enabled, allowed capabilities, delisted, unconfirmed: restored from a backup and not yet found in the list, restored: from a backup and off until it is found by its id and installed, wasOn: in use where the backup was made, keyMissing, source: the service id a new sync reads it by, updateWaiting, update: its id and changes, old and new) and the Trackhop plugin list (catalog.plugins). Admin only on a shared server."),
    ApiDocs.Call("POST", "/plugins/find", "Settings", "Find a plugin by its address, its id or its trackhop.org/plugins link: found is web (with a token, valid 15 minutes, and what it asks) or refused (reason, message). needsAddress: a self-hosted plugin, send its server's address to /plugins/address. One restored from a backup is found by its id, with before (what was allowed there) and keyKept.", body = "{\"address\"}"),
    ApiDocs.Call("POST", "/plugins/address", "Settings", "A self-hosted plugin's server address: checked to answer as that plugin; answers like /plugins/find.", body = "{\"token\", \"address\"}"),
    ApiDocs.Call("POST", "/plugins/install", "Settings", "Install the plugin found under token, with the capabilities you allow (playlists, links, search, write) and its key when it needs one.", body = "{\"token\", \"allow\": [\"<capability>\"], \"key\"?}"),
    ApiDocs.Call("POST", "/plugins/refresh", "Settings", "Check the Trackhop plugin list now (it is checked once a day by itself); a plugin taken out of it stops, an update that changes its address, its key, its links or that it is official waits for approval."),
    ApiDocs.Call("POST", "/plugins/{id}", "Settings", "Turn a plugin on or off, change what it may do (never more than it declares), apply the waiting update by its id (its key is deleted when the server changes), or change its key.", body = "{\"enabled\"?, \"allow\"?: [\"<capability>\"], \"approve\"?: \"<update id>\", \"key\"?}"),
    ApiDocs.Call("DELETE", "/plugins/{id}", "Settings", "Remove a plugin, with its key and everything it kept. Trackhop Community with reports sent asks for ?reports=delete or ?reports=leave."),
)

// ---------------------------------------------------------------------------------------- CLI

/** `trackhop plugins [add <address|id> | allow <token> <capability>... | server <token> <address> | on|off|rm <id> | approve <id> [<update id>] | key <id> | refresh]`. */
internal class CliPlugins(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> get() = if (PluginsSwitch.shown) ALL else emptyList()

        private val ALL = listOf(
            Cli.Cmd("plugins", "Settings", listOf("plugins", "plugins add <address | id>", "plugins allow <token> <capability>...", "plugins server <token> <address>", "plugins on|off|rm <id>", "plugins approve <id> [<update id>]", "plugins key <id>", "plugins refresh"),
                "web plugins: playlists, links and search from other sources",
                "add finds a plugin (one of a backup by its id) and shows what it asks; allow installs it with the capabilities you name\n" +
                    "(playlists, links, search, write) and asks for its key when it needs one. server gives a\n" +
                    "self-hosted plugin the address of your server. approve shows what a waiting update changes, and\n" +
                    "applies it once you give its id. key asks for a plugin's key.", listOf("add", "allow", "server", "on", "off", "approve", "key", "rm", "refresh")),
        )
    }

    private fun s(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.contentOrNull

    fun run(command: String, p: List<String>, @Suppress("UNUSED_PARAMETER") o: Cli.Opts): Int? {
        if (command != "plugins" || !PluginsSwitch.shown) return null
        val out = c.out
        fun print(e: JsonElement) = out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), e))
        fun arg(i: Int, usage: String) = p.getOrNull(i)?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "usage: trackhop $usage")
        fun shown(r: JsonObject) {
            when (s(r, "found")) {
                "web" -> {
                    val m = r["plugin"]?.jsonObject
                    val token = s(r, "token")
                    out.println("${s(m, "name")} ${s(m, "version")} by ${s(m, "author")}${s(r, "host")?.let { " · ${tx("web_answers_from", it)}" } ?: ""}")
                    out.println(s(m, "description"))
                    if (s(r, "listed") != "true") out.println("Not in the Trackhop plugin list: what it says about itself is not checked.")
                    if (s(m, "official") != "true") out.println("Unofficial: ${s(m, "notice")}")
                    val caps = m?.get("capabilities")?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    if (s(r, "needsAddress") == "true") out.println("A self-hosted plugin: trackhop plugins server $token <your server's address>")
                    else out.println("It asks:\n${caps.joinToString("\n") { "  $it: ${s(m?.get("asks")?.jsonObject, it)}" }}\nTo allow: trackhop plugins allow $token ${caps.filter { it != "write" }.joinToString(" ")}")
                }
                else -> throw Cli.Failure(1, s(r, "message") ?: "Not found.")
            }
        }
        val r: JsonElement = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("plugins").also { if (!c.asJson) list(it.jsonObject) }
            "add" -> c.api.post("plugins/find", buildJsonObject { put("address", arg(1, "plugins add <address | id>")) }).also { if (!c.asJson) shown(it.jsonObject) }
            "server" -> c.api.post("plugins/address", buildJsonObject { put("token", arg(1, "plugins server <token> <address>")); put("address", arg(2, "plugins server <token> <address>")) })
                .also { if (!c.asJson) shown(it.jsonObject) }
            "allow" -> {
                val token = arg(1, "plugins allow <token> <capability>...")
                val caps = p.drop(2).flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                if (caps.isEmpty()) throw Cli.Failure(2, "usage: trackhop plugins allow <token> <capability>... (playlists, links, search, write)")
                // The key, when the plugin needs one: asked on the terminal, never an argument (it would show in the process list).
                val key = System.console()?.readPassword("Its key (empty if it needs none, or to keep the one of the backup): ")?.let { String(it) }?.takeIf { it.isNotBlank() }
                c.api.post("plugins/install", buildJsonObject {
                    put("token", token)
                    put("allow", JsonArray(caps.map(::JsonPrimitive)))
                    key?.let { put("key", it) }
                }).also { if (!c.asJson) out.println("Added: ${s(it.jsonObject, "name")}") }
            }
            "on", "off" -> c.api.post("plugins/${enc(arg(1, "plugins ${p[0]} <id>"))}", buildJsonObject { put("enabled", p[0] == "on") })
                .also { if (!c.asJson) out.println("${s(it.jsonObject, "name")}: ${if (p[0] == "on") "on" else "off"}") }
            "approve" -> {
                val id = arg(1, "plugins approve <id> [<update id>]")
                val update = p.getOrNull(2)
                if (update != null) c.api.post("plugins/${enc(id)}", buildJsonObject { put("approve", update) })
                    .also { if (!c.asJson) out.println("Update applied: ${s(it.jsonObject, "name")} ${s(it.jsonObject, "version")}${if (s(it.jsonObject, "keyMissing") == "true") ". It needs its key again: trackhop plugins key $id" else ""}") }
                else {
                    val found = c.api.get("plugins").jsonObject["installed"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { s(it, "id") == id } ?: throw Cli.Failure(1, "No plugin installed with this id.")
                    val u = found["update"] as? JsonObject ?: throw Cli.Failure(1, "No update waits for ${s(found, "name")}.")
                    if (!c.asJson) {
                        out.println("Version ${s(u, "version")} of ${s(found, "name")} changes what you agreed to:")
                        u["changes"]?.jsonArray?.forEach { out.println("  ${s(it.jsonObject, "text")}") }
                        if (s(found, "hasKey") == "true") out.println(KEY_AGAIN)
                        out.println("To apply it: trackhop plugins approve $id ${s(u, "id")}")
                    }
                    u
                }
            }
            "key" -> {
                val id = arg(1, "plugins key <id>")
                val key = System.console()?.readPassword("Its key: ")?.let { String(it) }?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "The key is asked on a terminal, never an argument.")
                c.api.post("plugins/${enc(id)}", buildJsonObject { put("key", key) }).also { if (!c.asJson) out.println("${s(it.jsonObject, "name")}: key saved") }
            }
            "rm", "remove" -> c.api.send("DELETE", "plugins/${enc(arg(1, "plugins rm <id>"))}${if (p[1] == Community.ID) communityChoice() else ""}").also { if (!c.asJson) out.println("Removed.") }
            "refresh" -> c.api.post("plugins/refresh").also { if (!c.asJson) list(it.jsonObject) }
            else -> throw Cli.Failure(2, "usage: trackhop plugins [add|allow|server|on|off|approve|key|rm|refresh]")
        }
        if (c.asJson) print(r)
        return 0
    }

    /** The reports sent are still in the database: the person says what happens to them. */
    private fun communityChoice(): String {
        val n = c.api.get("community").jsonObject["sent"]?.jsonArray?.size ?: 0
        if (n == 0) return ""
        val ask = CliCommunity.terminal() ?: throw Cli.Failure(2, "Reports sent from here are still in the database ($n): remove it on a terminal, which asks what to do with them.")
        c.out.println(Texts.t("community_remove_sent", n) + "\n" + Texts.t("community_remove_keep"))
        return if (ask("Delete them from the database too? [Y/n] ")?.trim()?.lowercase().let { it == "n" || it == "no" }) "?reports=leave" else "?reports=delete"
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

    private fun list(r: JsonObject) {
        val out = c.out
        val installed = r["installed"]?.jsonArray.orEmpty().map { it.jsonObject }
        if (installed.isEmpty()) out.println("No plugin installed: trackhop plugins add <address | id>")
        installed.forEach { p ->
            val flags = listOfNotNull("from a backup${if (s(p, "wasOn") == "true") ", in use there" else ""}: trackhop plugins add ${s(p, "id")}".takeIf { s(p, "restored") == "true" }, "off".takeIf { s(p, "enabled") != "true" }, tx("web_waiting_for_the_plugin_list").takeIf { s(p, "unconfirmed") == "true" }, tx("web_taken_out_of_the_list").takeIf { s(p, "delisted") == "true" && s(p, "unconfirmed") != "true" }, "update waiting".takeIf { s(p, "updateWaiting") == "true" }, tx("web_needs_its_key").takeIf { s(p, "keyMissing") == "true" })
            out.println("${s(p, "id")}  ${s(p, "name")} ${s(p, "version")}  allowed: ${p["allowed"]?.jsonArray?.joinToString(",") { (it as JsonPrimitive).content }}${if (flags.isEmpty()) "" else "  (" + flags.joinToString(", ") + ")"}")
        }
        val list = r["catalog"]?.jsonObject?.get("plugins")?.jsonArray.orEmpty().map { it.jsonObject }
        if (list.isNotEmpty()) {
            out.println()
            out.println("The Trackhop plugin list:")
            list.forEach { m -> out.println("  ${s(m, "id")}  ${s(m, "name")}: ${s(m, "description")}") }
        }
    }
}
