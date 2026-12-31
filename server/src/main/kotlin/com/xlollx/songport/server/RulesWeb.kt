package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ChangingPlaylists
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.RuleRecipes
import com.xlollx.songport.sync.RulesFile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Playlists by rules (the app's Tools › Playlists by rules, [RuleList]): lists put together less
 * others, and what a song must be to stay. Each is a source of ordinary syncs
 * ([RulesProvider]). The page, the API and the CLI (trackhop rules).
 */
internal object RulesServer {
    fun json(env: ServerEnv, l: RuleList): JsonObject = buildJsonObject {
        fun inputs(list: List<RuleInput>) = JsonArray(list.map { buildJsonObject { put("service", it.provider); put("playlist", it.playlistId); put("name", it.name) } })
        fun words(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })
        put("id", l.id); put("name", l.name); put("from", inputs(l.from)); put("in", if (l.inAll) "all" else "any"); put("minus", inputs(l.minus))
        put("artists", words(l.artists)); put("notArtists", words(l.notArtists)); put("genres", words(l.genres))
        put("yearFrom", l.yearFrom); put("yearTo", l.yearTo); put("addedDays", l.addedDays)
        put("explicit", l.explicit?.let { JsonPrimitive(it) } ?: JsonNull)
        put("christmas", l.christmas?.let { JsonPrimitive(it) } ?: JsonNull)
        put("unjudged", if (l.keepUnjudged) "keep" else "leave"); put("limit", l.limit); put("order", l.order.name.lowercase())
        put("usedBy", buildJsonArray { RulesProvider.usedBy(env, l.id).forEach { add(JsonPrimitive(it)) } })
    }

    fun outcome(env: ServerEnv, l: RuleList): JsonObject {
        val o = runBlocking { RulesProvider.evaluate(env, l) }
        return buildJsonObject {
            put("tracks", JsonArray(o.result.tracks.map { trackRef(it) }))
            put("unjudged", JsonArray(o.result.unjudged.map { u -> buildJsonObject { put("track", trackRef(u.track)); put("missing", buildJsonArray { u.missing.forEach { add(JsonPrimitive(it.name.lowercase())) } }) } }))
            put("lists", JsonArray(o.read.map { r -> buildJsonObject { put("service", r.input.provider); put("playlist", r.input.playlistId); put("name", r.input.name); put("tracks", r.count) } }))
            put("notes", JsonArray(RulesProvider.notes(env, o).map(::JsonPrimitive)))
        }
    }

    /** The playlists of [service] a rule can read; the names come from here, never typed in. */
    fun lists(web: Web, service: String): List<Playlist> {
        val p = Providers.byId(service)?.takeIf { web.usable(it) } ?: throw IllegalArgumentException(tx("web_no_connected_service_with_the_id", service))
        return runBlocking { p.libraryEntries(web.env, false) + p.playlists(web.env) }.filter { RuleList("x", "x", listOf(RuleInput(service, it.id))).problem() == null }
    }

    /** [base] with what [b] says; an input not already in it is looked up on its service. Throws what is wrong in plain words. */
    fun changed(web: Web, base: RuleList, b: JsonObject): RuleList {
        val known = base.lists.associateBy { it.provider to it.playlistId }
        val read = HashMap<String, List<Playlist>>()
        fun inputs(key: String, now: List<RuleInput>): List<RuleInput> {
            val list = b[key] ?: return now
            return (list as? JsonArray ?: throw IllegalArgumentException("\"$key\" is a list of {\"service\", \"playlist\"}.")).map { e ->
                val o = e as? JsonObject ?: throw IllegalArgumentException("\"$key\" is a list of {\"service\", \"playlist\"}.")
                val service = o.text("service") ?: throw IllegalArgumentException("Each list of \"$key\" needs a \"service\".")
                val id = o.text("playlist") ?: throw IllegalArgumentException("Each list of \"$key\" needs a \"playlist\" (its id).")
                known[service to id] ?: read.getOrPut(service) { lists(web, service) }.firstOrNull { it.id == id }?.let { RuleInput(service, id, it.name) }
                    ?: throw IllegalArgumentException(tx("web_has_no_playlist_with_the_id", service, id))
            }
        }
        fun words(key: String, now: List<String>): List<String> = when (val v = b[key]) {
            null -> now
            is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            is JsonNull -> emptyList()
            else -> throw IllegalArgumentException("\"$key\" is a list of names.")
        }
        fun number(key: String, now: Int): Int = if (key !in b || b[key] is JsonNull) (if (key in b) 0 else now) else b.number(key) ?: throw IllegalArgumentException("\"$key\" is a whole number.")
        fun <T> one(key: String, now: T, choices: Map<String, T>): T = if (key !in b) now else choices[b.text(key)?.lowercase()] ?: throw IllegalArgumentException("\"$key\" is one of ${choices.keys.joinToString(", ")}.")
        return base.copy(
            name = b.text("name") ?: base.name, from = inputs("from", base.from), minus = inputs("minus", base.minus),
            inAll = one("in", base.inAll, mapOf("any" to false, "all" to true)),
            artists = words("artists", base.artists), notArtists = words("notArtists", base.notArtists), genres = words("genres", base.genres),
            yearFrom = number("yearFrom", base.yearFrom), yearTo = number("yearTo", base.yearTo), addedDays = number("addedDays", base.addedDays),
            explicit = if ("explicit" !in b) base.explicit else if (b["explicit"] is JsonNull) null else b.flag("explicit") ?: throw IllegalArgumentException("\"explicit\" is true, false or null."),
            christmas = if ("christmas" !in b) base.christmas else if (b["christmas"] is JsonNull) null else b.flag("christmas") ?: throw IllegalArgumentException("\"christmas\" is true, false or null."),
            keepUnjudged = one("unjudged", base.keepUnjudged, mapOf("leave" to false, "keep" to true)),
            limit = number("limit", base.limit), order = one("order", base.order, RuleList.Order.entries.associateBy { it.name.lowercase() }),
        )
    }

    /** The ready-made ones ([RuleRecipes]), with why one cannot be used with what is connected. */
    fun recipes(env: ServerEnv): JsonArray = JsonArray(RuleRecipes.offered(env).map { r ->
        buildJsonObject {
            put("id", r.id); put("name", RuleRecipes.title(env, r)); put("about", RuleRecipes.line(env, r)); put("usable", r.problem == null)
            put("lists", if (r.ready) "none" else if (r.leavesOut) "left out" else "taken from"); put("least", r.least)
        }
    })

    /** A new list of rules to start from: empty, or what "recipe" fills in with the playlists of "lists". */
    fun base(web: Web, id: String, name: String, b: JsonObject): RuleList {
        val asked = b.text("recipe") ?: return RuleList(id, name)
        val recipe = RuleRecipes.find(web.env, asked) ?: throw IllegalArgumentException("No recipe $asked: see GET /api/v1/rules/recipes.")
        val lists = changed(web, RuleList(id, "x"), buildJsonObject { put("from", b["lists"] ?: JsonArray(emptyList())) }).from
        return try { runBlocking { RuleRecipes.rules(web.env, recipe, lists.ifEmpty { RuleRecipes.suggested(web.env, recipe) }, id) } }
            catch (e: com.xlollx.songport.model.ProviderException) { throw IllegalArgumentException(e.message ?: tx("web_error")) }
    }

    fun checked(env: ServerEnv, l: RuleList): RuleList = l.clean().also { c -> c.problem()?.let { throw IllegalArgumentException(env.text(it)) } }
}

/**
 * GET/POST /rules, GET /rules/recipes, GET/PATCH/DELETE /rules/{rules}, GET /rules/{rules}/tracks, POST /rules/preview, POST /rules/merge.
 * False for any other call.
 */
internal fun Web.apiRules(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "rules" || rest.size > 3) return false
    fun fail(e: Throwable) = error(if (e is IllegalArgumentException) 400 else if ((e as? com.xlollx.songport.model.ProviderException)?.message in loops()) 400 else 502, e.message ?: tx("web_error"))
    val shape = "Send JSON: {\"name\", \"from\": [{\"service\", \"playlist\"}], ...}: see GET /api/v1."
    if (rest.size == 1) {
        when (method) {
            "GET" -> json(200, JsonArray(RulesProvider.lists(env).map { RulesServer.json(env, it) }))
            "POST" -> {
                val b = body() ?: return true.also { error(400, shape) }
                runCatching { RulesProvider.save(env, RulesServer.checked(env, RulesServer.changed(this, RulesServer.base(this, UUID.randomUUID().toString(), "", b), b))) }
                    .onSuccess { json(201, RulesServer.json(env, it)) }.onFailure(::fail)
            }
            else -> error(405, "GET or POST.")
        }
        return true
    }
    if (rest == listOf("rules", "preview")) {
        if (method != "POST") return true.also { error(405, "POST.") }
        val b = body() ?: return true.also { error(400, shape) }
        val saved = b.text("id")?.let { RulesProvider.list(env, it) ?: return true.also { error(404, "No rules with that id.") } }
        runCatching {
            val base = saved ?: RulesServer.base(this, "preview", tx("preview"), b)
            RulesServer.outcome(env, RulesServer.checked(env, RulesServer.changed(this, base, b))) }.onSuccess { json(200, it) }.onFailure(::fail)
        return true
    }
    if (rest == listOf("rules", "recipes")) return true.also { if (method == "GET") json(200, RulesServer.recipes(env)) else error(405, "GET.") }
    if (rest == listOf("rules", "merge")) {
        if (method != "POST") return true.also { error(405, "POST.") }
        apiKeptMerge(body() ?: return true.also { error(400, "Send JSON: {\"service\", \"playlists\": [\"<id or name>\", ...]}.") }, json, error)
        return true
    }
    val l = RulesProvider.list(env, rest[1]) ?: return true.also { error(404, "No rules with that id: see GET /api/v1/rules.") }
    when {
        rest.size == 3 && rest[2] == "tracks" && method == "GET" -> runCatching { RulesServer.outcome(env, l) }.onSuccess { json(200, it) }.onFailure(::fail)
        rest.size == 3 -> error(405, "GET .../tracks.")
        method == "GET" -> json(200, RulesServer.json(env, l))
        method == "PATCH" || method == "PUT" -> {
            val b = body() ?: return true.also { error(400, shape) }
            runCatching { RulesProvider.save(env, RulesServer.checked(env, RulesServer.changed(this, l, b))) }.onSuccess { json(200, RulesServer.json(env, it)) }.onFailure(::fail)
        }
        method == "DELETE" -> runCatching { RulesProvider.delete(env, l.id) }.onSuccess { json(200, buildJsonObject { put("deleted", l.id) }) }.onFailure { error(409, it.message ?: tx("web_error")) }
        else -> error(405, "GET, PATCH or DELETE.")
    }
    return true
}

private fun Web.loops() = setOf(env.text("rules_error_loop"))

// ------------------------------------------------------------------ the page

private val INPUTS = ListSerializer(RuleInput.serializer())

/** What the form says: everything of the rules travels in it, so a step (a list added, a preview) saves nothing. */
private fun fromForm(f: Map<String, String>, base: RuleList): RuleList {
    fun inputs(k: String) = runCatching { Json.decodeFromString(INPUTS, f[k].orEmpty()) }.getOrDefault(emptyList())
    fun words(k: String) = f[k].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    // A number that is not one is said, not taken for "any".
    fun number(k: String) = f[k].orEmpty().trim().let { if (it.isEmpty()) 0 else it.toIntOrNull() ?: -1 }
    return base.copy(
        name = f["name"].orEmpty(), from = inputs("from"), minus = inputs("minus"), inAll = f["in"] == "all",
        artists = words("artists"), notArtists = words("notArtists"), genres = words("genres"),
        yearFrom = number("yearFrom"), yearTo = number("yearTo"), addedDays = number("addedDays"),
        explicit = when (f["explicit"]) { "only" -> true; "none" -> false; else -> null },
        christmas = when (f["christmas"]) { "only" -> true; "none" -> false; else -> null },
        keepUnjudged = f["unjudged"] == "keep", limit = number("limit"),
        order = runCatching { RuleList.Order.valueOf(f["order"].orEmpty()) }.getOrDefault(RuleList.Order.LISTED),
    )
}

internal fun Web.rulesPage(r: Web.Req, rest: List<String>) {
    val home = "/tools/rules"
    val id = rest.firstOrNull()
    if (id == null) {
        val body = StringBuilder(notice(r))
        body.append("""<p class="muted">${h(env.text("rules_about"))}</p>""")
        val all = RulesProvider.lists(env)
        if (all.isEmpty()) body.append("""<div class="card">${h(env.text("rules_none"))}</div>""")
        all.forEach { l ->
            body.append("""<div class="card"><div class="row"><div><a href="$home/${q(l.id)}"><b>${h(l.name)}</b></a><br><span class="muted">${h(l.from.joinToString(", ") { it.name })}${if (l.minus.isEmpty()) "" else " − " + h(l.minus.joinToString(", ") { it.name })}</span></div>""")
            body.append("""<div class="actions"><a class="button" href="/syncs/new?src=${RulesProvider.SERVICE}&amp;srcPlaylist=${q(l.id)}">${h(env.text("rules_sync"))}</a></div></div></div>""")
        }
        body.append(recipeCards())
        body.append("""<p><a class="button${if (all.isEmpty()) "" else " secondary"}" href="$home/new">${h(env.text("rules_new"))}</a></p>""")
        body.append("""<form method="post" action="$home/open" enctype="multipart/form-data" class="card"><label for="file">${h(env.text("rules_file_open"))}</label><input type="file" id="file" name="file" accept=".json,application/json" required><p class="muted">${h(env.text("rules_file_note"))}</p><button class="secondary">${th("diy_next")}</button></form>""")
        return send(r.ex, 200, page(env.text("rules_label"), body.toString()))
    }
    if (id == "recipe") return recipePage(r, rest.getOrNull(1).orEmpty())
    if (id == "open") return openRules(r)
    if (rest.getOrNull(1) == "file") return sendRules(r, id)
    val saved = RulesProvider.list(env, id) ?: if (id == "new") null else return send(r.ex, 404, errorPage(404))
    var l = saved ?: RuleList(UUID.randomUUID().toString(), "")
    var note = notice(r)
    var preview = ""
    var service = ""
    if (r.method == "POST") {
        if (r.form["do"] == "delete" && saved != null) {
            return runCatching { RulesProvider.delete(env, saved.id) }.fold({ redirect(r.ex, "$home?ok=${q(tx("web_deleted_2"))}") }, { redirect(r.ex, "$home/${q(saved.id)}?err=${q(it.message ?: tx("web_error"))}") })
        }
        l = fromForm(r.form, l)
        service = r.form["service"].orEmpty()
        val step = r.form["do"].orEmpty()
        try {
            when {
                step == "from" || step == "minus" -> {
                    val pl = RulesServer.lists(this, service).firstOrNull { it.id == r.form["playlist"] }
                    if (pl != null) RuleInput(service, pl.id, pl.name).let { l = if (step == "from") l.copy(from = l.from + it) else l.copy(minus = l.minus + it) }
                }
                // A list a file names and that is not here: the one picked takes its place.
                step.startsWith("put:") -> {
                    val pl = RulesServer.lists(this, service).firstOrNull { it.id == r.form["playlist"] }
                    val at = step.substringAfterLast(':').toIntOrNull()
                    fun put(on: List<RuleInput>) = on.mapIndexed { i, x -> if (i == at && pl != null && RulesFile.toChoose(x) != null) RuleInput(service, pl.id, pl.name) else x }
                    l = if (step.startsWith("put:from:")) l.copy(from = put(l.from)) else l.copy(minus = put(l.minus))
                }
                step.startsWith("drop:from:") -> l = l.copy(from = l.from.filterIndexed { i, _ -> i != step.substringAfterLast(':').toIntOrNull() })
                step.startsWith("drop:minus:") -> l = l.copy(minus = l.minus.filterIndexed { i, _ -> i != step.substringAfterLast(':').toIntOrNull() })
                step == "preview" -> preview = rulesPreview(RulesServer.checked(env, l))
                step == "save" -> {
                    val done = RulesProvider.save(env, RulesServer.checked(env, l))
                    return redirect(r.ex, "$home/${q(done.id)}?ok=${q(tx("web_lidarr_saved"))}")
                }
            }
        } catch (e: Exception) {
            note = """<div class="card err">${h(e.message ?: tx("web_error"))}</div>"""
        }
    }
    rulesForm(r, id, saved, l, note, preview, service)
}

/** The lists a rule can read here, by service. [self]: the rules being written, which cannot read themselves. */
private fun Web.ruleServices(self: String): List<com.xlollx.songport.providers.MusicProvider> =
    (Providers.connectors().filter(::usable).filter { !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM } +
        listOf(com.xlollx.songport.providers.LocalFilesProvider) + listOfNotNull(RulesProvider.takeIf { RulesProvider.lists(env).any { x -> x.id != self } })).distinctBy { it.id }

/** POST /tools/rules/open: the form filled in with the rules of a file ([RulesFile]); kept only by its Save. */
private fun Web.openRules(r: Web.Req) {
    val home = "/tools/rules"
    val file = r.files["file"]
    if (r.method != "POST" || file == null) return redirect(r.ex, home)
    val services = ruleServices("")
    val l = try { runBlocking { RulesFile.read(env, file.bytes, services) } } catch (e: Exception) { return redirect(r.ex, "$home?err=${q(e.message ?: tx("web_error"))}") }
    // The service of the first list to choose comes with its playlists already there.
    val service = l.lists.firstNotNullOfOrNull { RulesFile.serviceFor(it, services) }?.id.orEmpty()
    rulesForm(r, "new", null, l, """<div class="card">${h(env.text("rules_file_opened"))}</div>""", "", service)
}

/** GET /tools/rules/{rules}/file: the rules as they are kept, to open on another phone or server. */
private fun Web.sendRules(r: Web.Req, id: String) {
    val l = RulesProvider.list(env, id) ?: return send(r.ex, 404, errorPage(404))
    val text = try { RulesFile.write(env, l) } catch (e: Exception) { return redirect(r.ex, "/tools/rules/${q(l.id)}?err=${q(e.message ?: tx("web_error"))}") }
    val name = RulesFile.fileName(l)
    r.ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"${name.replace(Regex("[^A-Za-z0-9._ ()-]"), "_")}\"; filename*=UTF-8''${q(name).replace("+", "%20")}")
    send(r.ex, 200, text, RulesFile.MIME)
}

/**
 * The form of one list of rules, as [l] has it now ([saved]: as it is kept, null for a new one), over what it gives
 * ([preview]). [ready]: a recipe has just written them, so what they give and Save come first, and the rules fold away.
 */
private fun Web.rulesForm(r: Web.Req, id: String, saved: RuleList?, l: RuleList, note: String, preview: String, service: String, ready: Boolean = false) {
    val home = "/tools/rules"
    val body = StringBuilder(note)
    fun hidden(name: String, value: String) = """<input type="hidden" name="$name" value="${h(value)}">"""
    fun words(name: String, key: String, list: List<String>) = """<label for="$name">${h(env.text(key))}</label><input type="text" id="$name" name="$name" value="${h(list.joinToString(", "))}" placeholder="${h(env.text("rules_commas"))}">"""
    fun number(name: String, label: String, n: Int) = """<label for="$name">${h(label)}</label><input type="number" min="0" id="$name" name="$name" value="${if (n > 0) n.toString() else ""}" style="max-width:8em">"""
    fun select(name: String, label: String, now: String, choices: List<Pair<String, String>>) =
        """<label for="$name">${h(label)}</label><select id="$name" name="$name">${choices.joinToString("") { (v, t) -> """<option value="${h(v)}"${if (v == now) " selected" else ""}>${h(t)}</option>""" }}</select>"""
    // Two steps without a script: the service, then its playlists.
    val services = ruleServices(l.id)
    var failed = ""
    val listed = if (service.isEmpty()) emptyList() else runCatching { RulesServer.lists(this, service) }.getOrElse { failed = """<p class="err">${h(it.message)}</p>"""; emptyList() }
    fun from(x: RuleInput): String = if (RulesFile.toChoose(x) == null) h(Providers.byId(x.provider)?.label(env) ?: x.provider)
        else "<b>${h(env.text("rules_to_choose"))}</b>" + RulesFile.serviceFor(x, services)?.let { " · " + h(it.label(env)) }.orEmpty()
    fun inputs(which: String, list: List<RuleInput>) = if (list.isEmpty()) "" else "<ul>" + list.withIndex().joinToString("") { (i, x) ->
        """<li>${h(x.name)} <span class="muted">· ${from(x)}</span>${if (listed.isEmpty() || RulesFile.toChoose(x) == null) "" else """ <button class="secondary" name="do" value="put:$which:$i" formnovalidate>${th("web_rules_pick_below")}</button>"""} <button class="link" name="do" value="drop:$which:$i" formnovalidate aria-label="${h(env.text("delete") + ": " + x.name)}">✕</button></li>"""
    } + "</ul>"
    if (l.lists.any { RulesFile.toChoose(it) != null }) body.append("""<div class="card">${h(env.text("rules_error_choose"))}</div>""")
    body.append("""<form method="post" action="$home/${q(id)}">${hidden("from", Json.encodeToString(INPUTS, l.from))}${hidden("minus", Json.encodeToString(INPUTS, l.minus))}""")
    // Enter in a field saves; it never presses the first button of the page, which takes a list out.
    // Out of sight but not "hidden": Safari passes over a button that is not drawn and presses the next.
    body.append("""<button name="do" value="save" class="sr" aria-hidden="true" tabindex="-1"></button>""")
    body.append("""<div class="card"><label for="name">${h(env.text("editor_name"))}</label><input type="text" id="name" name="name" maxlength="${RuleList.MAX_NAME}" value="${h(l.name)}"></div>""")
    if (ready) body.append("""$preview<p class="actions"><button name="do" value="save">${h(env.text("save"))}</button></p><details><summary>${h(env.text("recipe_change_rules"))}</summary>""")
    body.append("""<div class="card"><h3>${h(env.text("rules_from"))}</h3>${inputs("from", l.from)}""")
    if (l.from.size > 1) body.append(select("in", env.text("rules_from"), if (l.inAll) "all" else "any", listOf("any" to env.text("rules_in_any"), "all" to env.text("rules_in_all")))) else if (l.inAll) body.append(hidden("in", "all"))
    if (l.minus.isNotEmpty()) body.append("""<h3>${h(env.text("rules_minus"))}</h3>${inputs("minus", l.minus)}""")
    body.append(failed)
    body.append(select("service", env.text("rules_add_list"), service, services.map { it.id to it.label(env) }))
    body.append(""" <button class="secondary" name="do" value="service">${th("diy_next")}</button>""")
    if (listed.isNotEmpty()) {
        body.append(select("playlist", env.text("rules_add_list"), "", listed.filter { service != RulesProvider.SERVICE || it.id != l.id }.map { it.id to it.name }).replaceFirst("<select ", "<select data-find "))
        body.append("""<p class="actions"><button class="secondary" name="do" value="from">+ ${h(env.text("rules_from"))}</button> <button class="secondary" name="do" value="minus">− ${h(env.text("rules_minus"))}</button></p>""")
    }
    body.append("</div>")
    body.append("""<div class="card"><h3>${h(env.text("rules_only"))}</h3>""")
    body.append(words("artists", "rules_artists", l.artists) + words("notArtists", "rules_not_artists", l.notArtists) + words("genres", "library_filter_genre", l.genres))
    val year = env.text("library_filter_year")
    body.append(number("yearFrom", "$year: ${env.text("library_filter_from")}", l.yearFrom) + number("yearTo", "$year: ${env.text("library_filter_to")}", l.yearTo) + number("addedDays", env.text("rules_days"), l.addedDays))
    body.append(select("explicit", env.text("policy_explicit"), when (l.explicit) { true -> "only"; false -> "none"; null -> "" }, listOf("" to env.text("policy_explicit_any"), "only" to env.text("rules_explicit_only"), "none" to env.text("rules_explicit_none"))))
    body.append(select("christmas", env.text("rules_christmas"), when (l.christmas) { true -> "only"; false -> "none"; null -> "" }, listOf("" to env.text("policy_explicit_any"), "only" to env.text("rules_christmas_only"), "none" to env.text("rules_christmas_none"))))
    if (l.christmas != null) body.append("""<p class="muted">${h(env.text("rules_christmas_note"))}</p>""")
    body.append(select("unjudged", env.text("rules_unjudged"), if (l.keepUnjudged) "keep" else "leave", listOf("leave" to env.text("rules_unjudged_leave"), "keep" to env.text("rules_unjudged_keep"))))
    body.append("</div><div class=\"card\">")
    body.append(select("order", env.text("rules_order"), l.order.name, RuleList.Order.entries.map { it.name to env.text("rules_order_" + it.name.lowercase()) }) + (if (l.order in RuleList.Order.TEMPOS) """<p class="muted">${h(env.text("rules_tempo_note"))}</p>""" else "") + number("limit", env.text("rules_limit"), l.limit))
    body.append("""</div><p class="actions pin"><button name="do" value="save">${h(env.text("save"))}</button> <button class="secondary" name="do" value="preview">${h(env.text("preview"))}</button></p>${if (ready) "</details>" else ""}</form>""")
    if (!ready) body.append(preview)
    if (saved != null) {
        body.append("""<p class="actions"><a class="button secondary" href="/syncs/new?src=${RulesProvider.SERVICE}&amp;srcPlaylist=${q(saved.id)}">${h(env.text("rules_sync"))}</a> <a class="button secondary" href="$home/${q(saved.id)}/file" download>${h(env.text("rules_file_save"))}</a> ${Html.postButton("$home/${q(saved.id)}", env.text("delete"), "danger", mapOf("do" to "delete"), confirm = env.text("rules_delete_ask", saved.name))}</p><p class="muted">${h(env.text("rules_send_note"))}</p>""")
    }
    body.append("""<p><a href="$home">${h(env.text("rules_label"))}</a></p>""")
    send(r.ex, 200, page(saved?.name ?: env.text("rules_new"), body.toString()))
}

private fun Web.rulesPreview(l: RuleList): String {
    val o = runBlocking { RulesProvider.evaluate(env, l) }
    fun list(title: String, songs: List<Track>, open: Boolean) = if (songs.isEmpty()) "" else """<details class="card"${if (open) " open" else ""}><summary>${h(title)}</summary><ul>""" +
        songs.take(200).joinToString("") { "<li>${h(it.artistLine)} – ${h(it.title)}</li>" } + "</ul>${if (songs.size > 200) "<p class=\"muted\">+${songs.size - 200}</p>" else ""}</details>"
    return (if (o.result.tracks.isEmpty()) """<div class="card">${h(env.text("time_machine_songs", 0))}</div>""" else list(env.text("time_machine_songs", o.result.tracks.size), o.result.tracks, true)) +
        list(env.text("rules_open", o.result.unjudged.size), o.result.unjudged.map { it.track }, false) +
        RulesProvider.notes(env, o).joinToString("") { """<p class="muted">${h(it)}</p>""" }
}

// ------------------------------------------------------------------ the ready-made ones

/** The ready-made playlists by rules ([RuleRecipes]), each a link to its page; one that cannot be used here says why instead. */
private fun Web.recipeCards(): String {
    val all = RuleRecipes.offered(env)
    if (all.isEmpty()) return ""
    val twice = all.groupingBy { it.kind }.eachCount()
    return "<h2>${h(env.text("recipes_title"))}</h2><p class=\"muted\">${h(env.text("recipes_body"))}</p>" + all.joinToString("") { x ->
        val name = h(RuleRecipes.title(env, x)) + x.provider?.takeIf { twice.getValue(x.kind) > 1 }?.let { " · " + h(Providers.byId(it)?.label(env) ?: it) }.orEmpty()
        """<div class="card">${if (x.problem == null) """<a href="/tools/rules/recipe/${q(x.id)}"><b>$name</b></a>""" else "<b class=\"muted\">$name</b>"}<br><span class="muted">${h(RuleRecipes.line(env, x))}</span></div>"""
    }
}

/** /tools/rules/recipe/{recipe}: the playlists to choose, on any service, then the rules filled in with what they give, to look at and save. */
private fun Web.recipePage(r: Web.Req, id: String) {
    val home = "/tools/rules"
    val recipe = RuleRecipes.offered(env).firstOrNull { it.id == id } ?: return send(r.ex, 404, errorPage(404))
    val title = RuleRecipes.title(env, recipe)
    recipe.problem?.let { return send(r.ex, 200, page(title, """<div class="card">${h(it)}</div><p><a href="$home">${h(env.text("rules_label"))}</a></p>""")) }
    var chosen = if (r.method == "POST") runCatching { Json.decodeFromString(INPUTS, r.form["chosen"].orEmpty()) }.getOrDefault(emptyList()) else RuleRecipes.suggested(env, recipe)
    var note = notice(r)
    val services = (Providers.connectors().filter(::usable).filter { !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM } +
        listOf(com.xlollx.songport.providers.LocalFilesProvider)).distinctBy { it.id }
    val shown = r.form["shown"].orEmpty()
    var service = r.form["service"]?.takeIf { s -> services.any { it.id == s } } ?: recipe.provider ?: services.first().id
    val step = r.form["do"].orEmpty()
    try {
        if (r.method == "POST" && shown.isNotEmpty()) {
            // What is ticked on the page of one service stays while another's is shown.
            val there = RulesServer.lists(this, shown)
            val ticked = r.rawForm.filter { it.first == "p" }.map { it.second }.toSet()
            val single = recipe.kind == RuleRecipes.Kind.NOT_ARTISTS || recipe.kind == RuleRecipes.Kind.CLEAN
            chosen = (if (single && ticked.isNotEmpty()) emptyList() else chosen.filter { it.provider != shown }) + there.filter { it.id in ticked }.map { RuleInput(shown, it.id, it.name) }
        }
        if (step.startsWith("drop:")) chosen = chosen.filterIndexed { i, _ -> i != step.removePrefix("drop:").toIntOrNull() }.also { service = shown.ifEmpty { service } }
        if (step == "show" || recipe.ready) {
            val l = runBlocking { RuleRecipes.rules(env, recipe, chosen, UUID.randomUUID().toString()) }
            return rulesForm(r, "new", null, l, note, rulesPreview(RulesServer.checked(env, l)), "", ready = !RuleRecipes.unwritten(l))
        }
    } catch (e: Exception) {
        note = """<div class="card err">${h(e.message ?: tx("web_error"))}</div>"""
        if (recipe.ready) return send(r.ex, 200, page(title, note + """<p><a href="$home">${h(env.text("rules_label"))}</a></p>"""))
    }
    val body = StringBuilder(note)
    val action = "$home/recipe/${q(id)}"
    body.append("""<form method="post" action="$action"><input type="hidden" name="chosen" value="${h(Json.encodeToString(INPUTS, chosen))}"><input type="hidden" name="shown" value="${h(service)}">""")
    body.append("""<button name="do" value="show" class="sr" aria-hidden="true" tabindex="-1"></button><p>${h(RuleRecipes.ask(env, recipe))}</p>""")
    if (chosen.isNotEmpty()) body.append("""<div class="card"><b>${h(env.text("recipe_chosen", chosen.size))}</b><ul>""" + chosen.withIndex().joinToString("") { (i, x) ->
        """<li>${h(x.name)} <span class="muted">· ${h(Providers.byId(x.provider)?.label(env) ?: x.provider)}</span>${if (x.provider == service) "" else """ <button class="link" name="do" value="drop:$i" formnovalidate aria-label="${h(env.text("delete") + ": " + x.name)}">✕</button>"""}</li>"""
    } + "</ul></div>")
    body.append("""<div class="card"><label for="service">${h(env.text("connector_pick_title"))}</label><select id="service" name="service">${services.joinToString("") { """<option value="${h(it.id)}"${if (it.id == service) " selected" else ""}>${h(it.label(env))}</option>""" }}</select> <button class="secondary" name="do" value="service">${th("diy_next")}</button>""")
    val lists = runCatching { RulesServer.lists(this, service) }.getOrElse { body.append("""<p class="err">${h(it.message)}</p>"""); emptyList() }
    val single = recipe.kind == RuleRecipes.Kind.NOT_ARTISTS || recipe.kind == RuleRecipes.Kind.CLEAN
    // A long list gets its search field from the page's own script (data-find-rows): a row's name is what stands in bold.
    body.append("""<div data-find-rows>""")
    lists.filter { !(recipe.leavesOut && ChangingPlaylists.isWeekly(Providers.byId(service)?.serviceId.orEmpty(), it.name)) }.forEach { pl ->
        val on = chosen.any { it.provider == service && it.playlistId == pl.id }
        body.append("""<div class="row"><label class="check"><input type="${if (single) "radio" else "checkbox"}" name="p" value="${h(pl.id)}"${if (on) " checked" else ""}> <b>${h(pl.name)}</b>${if (pl.trackCount >= 0) """ <span class="muted">· ${h(env.text("tracks_count", pl.trackCount))}</span>""" else ""}</label></div>""")
    }
    body.append("""</div></div><p class="actions pin"><button name="do" value="show">${h(env.text("recipe_show"))}</button> <a class="button secondary" href="$home">${h(env.text("cancel"))}</a></p></form>""")
    send(r.ex, 200, page(title, body.toString()))
}
