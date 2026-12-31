package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.Env
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.server.Texts.plural
import com.xlollx.songport.server.Texts.t
import com.xlollx.songport.sync.Wanted
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * "Send to Lidarr" (Tools › Missing on my server): the person's own Lidarr, told to look for the albums
 * that hold the missing songs and nothing else ([LidarrSend]). Server only, off until the address and the
 * API key are saved here. This file is its settings, its page and its API calls.
 */
internal object LidarrSettings {
    /**
     * Where it is kept: the vault, as the other secrets are. The API key is the token, the rest its extra
     * fields, so the encrypted full backup brings the whole connection back. Never part of the plain set-up
     * file, and never shown: the settings tell only whether a key is set.
     */
    const val VAULT = "lidarr:send"

    data class Config(
        val url: String = "",
        val apiKey: String = "",
        /** A name or an id; empty: Lidarr's first (or the root folder's own default). */
        val qualityProfile: String = "",
        val metadataProfile: String = "",
        /** A root folder's path; empty: Lidarr's first. */
        val rootFolder: String = "",
        /** Send the new missing songs after each sync that finds some. */
        val auto: Boolean = false,
    ) {
        val configured: Boolean get() = url.isNotEmpty() && apiKey.isNotEmpty()
    }

    fun read(env: Env): Config {
        val t = env.tokens.get(VAULT) ?: return Config()
        val x = t.extra
        return Config(x["url"].orEmpty(), t.accessToken, x["quality"].orEmpty(), x["metadata"].orEmpty(), x["root"].orEmpty(), x["auto"] == "true")
    }

    fun save(env: Env, c: Config) {
        if (c == Config()) return env.tokens.clear(VAULT)
        env.tokens.set(VAULT, Tokens(
            accessToken = c.apiKey,
            extra = mapOf("url" to c.url, "quality" to c.qualityProfile, "metadata" to c.metadataProfile, "root" to c.rootFolder, "auto" to c.auto.toString()),
        ))
    }

    fun normalize(url: String): String = url.trim().trimEnd('/')

    /** The same Lidarr: the address compared as people write it. */
    fun sameUrl(a: String, b: String): Boolean = normalize(a).equals(normalize(b), ignoreCase = true)

    /** Why [raw] cannot be Lidarr's address, or null: http or https, a host, and no password or query in it. */
    fun urlProblem(raw: String): String? {
        val s = raw.trim()
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) return t("web_lidarr_url_scheme")
        if (s.any { it.isWhitespace() }) return t("web_lidarr_url_space")
        val rest = s.substringAfter("://")
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        if ('@' in authority) return t("web_lidarr_url_userinfo")
        val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
        if (host.isBlank() || host == "[]") return t("web_lidarr_url_host")
        if ('?' in rest || '#' in rest) return t("web_lidarr_url_query")
        return null
    }

    /**
     * The client for the saved settings. [patient]: the page and the automatic send, which may wait for Lidarr
     * to set a new artist up; a call that answers to a script waits less.
     */
    fun client(c: Config, patient: Boolean = false): LidarrClient = LidarrClient(
        c.url, c.apiKey, qualityProfile = c.qualityProfile, metadataProfile = c.metadataProfile, rootFolder = c.rootFolder,
        readyWaitMs = if (patient) 120_000 else 45_000,
    )

    /** MusicBrainz is asked for at most this long in one send: a call that answers to a script, and the page's. */
    const val API_BUDGET_MS = 45_000L
    const val PAGE_BUDGET_MS = 300_000L

    /** The settings as GET /settings shows them: the key only as "set". */
    fun putInto(env: Env, b: JsonObjectBuilder) {
        val c = read(env)
        b.put("lidarrUrl", c.url)
        b.put("lidarrApiKeySet", c.apiKey.isNotEmpty())
        b.put("lidarrQualityProfile", c.qualityProfile)
        b.put("lidarrMetadataProfile", c.metadataProfile)
        b.put("lidarrRootFolder", c.rootFolder)
        b.put("lidarrAutoSend", c.auto)
    }

    val KEYS = listOf("lidarrUrl", "lidarrApiKey", "lidarrQualityProfile", "lidarrMetadataProfile", "lidarrRootFolder", "lidarrAutoSend")

    /**
     * What PATCH /settings does with the Lidarr keys of [b], from the saved settings [old], or why not: the
     * address is checked, a saved key is never kept for another address (it would be sent there), and the
     * automatic send needs both. Null as a problem when [b] holds none of them.
     */
    class Change(val config: Config?, val problem: String? = null, val status: Int = 400)

    fun change(old: Config, b: JsonObject): Change {
        if (KEYS.none { b.containsKey(it) }) return Change(null)
        val url = if (b.containsKey("lidarrUrl")) normalize(b.text("lidarrUrl").orEmpty()) else old.url
        if (url.isNotEmpty() && b.containsKey("lidarrUrl")) urlProblem(url)?.let { return Change(null, it) }
        val key = when {
            b.containsKey("lidarrApiKey") -> b.text("lidarrApiKey").orEmpty()
            sameUrl(url, old.url) -> old.apiKey
            else -> ""
        }
        val auto = b.flag("lidarrAutoSend") ?: old.auto
        if (b.flag("lidarrAutoSend") == true && (url.isEmpty() || key.isEmpty())) {
            return Change(null, "Save lidarrUrl and lidarrApiKey (together, when the address changes) before turning lidarrAutoSend on.")
        }
        fun text(k: String, was: String) = if (b.containsKey(k)) b.text(k).orEmpty() else was
        return Change(Config(
            url, key, text("lidarrQualityProfile", old.qualityProfile), text("lidarrMetadataProfile", old.metadataProfile),
            text("lidarrRootFolder", old.rootFolder), auto && url.isNotEmpty() && key.isNotEmpty(),
        ))
    }
}

/** The send's answer as the API, the command line and the assistants read it: one entry per song, and the counts. */
internal fun lidarrResultJson(r: LidarrSend.Result): JsonObject = buildJsonObject {
    put("dryRun", r.dryRun)
    put("counts", buildJsonObject {
        put("songs", r.songs.size)
        LidarrSend.Status.entries.forEach { s -> put(s.key, r.songs.count { it.status == s }) }
        put("artistsAdded", r.addedArtists.size)
        put("albumsMonitored", r.albumsMonitored.size)
        put("albumsAlreadyMonitored", r.albumsAlreadyMonitored.size)
        put("albumsSearched", r.albumsSearched.size)
        put("leftOut", r.leftOut)
    })
    put("addedArtists", buildJsonArray { r.addedArtists.forEach { a -> add(buildJsonObject { put("name", a.name); put("musicBrainzId", a.mbid) }) } })
    put("songs", buildJsonArray {
        r.songs.forEach { s ->
            add(buildJsonObject {
                put("id", s.want.id)
                put("artist", s.want.artistLine)
                put("title", s.want.title)
                put("status", s.status.key)
                s.release?.let { g ->
                    put("album", buildJsonObject {
                        put("title", g.title); put("type", g.primaryType); put("date", g.firstReleaseDate); put("musicBrainzId", g.id)
                        put("secondaryTypes", buildJsonArray { g.secondaryTypes.forEach { add(it) } })
                    })
                }
                s.artistMbid?.let { put("artistMusicBrainzId", it) }
                s.albumId?.let { put("lidarrAlbumId", it) }
                s.message?.let { put("message", it) }
            })
        }
    })
    put("errors", buildJsonArray { r.errors.forEach { e -> add(buildJsonObject { put("subject", e.subject); put("message", e.message) }) } })
    // The songs left out come first, in the notes the command line and the assistants show.
    put("notes", buildJsonArray { r.leftOutLine?.let { add(it) }; r.notes.forEach { add(it) } })
}

/** The send's answer as the page's result card (the task page shows it); [listed] is how many songs the list held. */
internal fun lidarrResultHtml(r: LidarrSend.Result, listed: Int): String {
    val by = LidarrSend.Status.entries.associateWith { s -> r.songs.filter { it.status == s } }
    fun n(s: LidarrSend.Status) = by.getValue(s).size
    val summary = buildList {
        if (r.dryRun) {
            if (n(LidarrSend.Status.PLANNED) > 0) add(plural("web_lidarr_would_send", n(LidarrSend.Status.PLANNED), n(LidarrSend.Status.PLANNED)))
        } else {
            if (r.addedArtists.isNotEmpty()) add(plural("web_lidarr_artists_added", r.addedArtists.size, r.addedArtists.size))
            if (n(LidarrSend.Status.MONITORED) > 0) add(plural("web_lidarr_monitored_searched", n(LidarrSend.Status.MONITORED), n(LidarrSend.Status.MONITORED)))
            if (n(LidarrSend.Status.ALREADY) > 0) add(t("web_lidarr_n_already", n(LidarrSend.Status.ALREADY)))
            if (n(LidarrSend.Status.UNAVAILABLE) > 0) add(t("web_lidarr_n_unavailable", n(LidarrSend.Status.UNAVAILABLE)))
        }
        if (n(LidarrSend.Status.UNMATCHED) > 0) add(t("web_lidarr_n_unmatched", n(LidarrSend.Status.UNMATCHED)))
        if (n(LidarrSend.Status.DEFERRED) > 0) add(t("web_lidarr_n_deferred", n(LidarrSend.Status.DEFERRED)))
        if (n(LidarrSend.Status.FAILED) > 0) add(t("web_lidarr_n_failed", n(LidarrSend.Status.FAILED)))
    }
    val bad = n(LidarrSend.Status.FAILED) > 0 || r.errors.any { it.subject == "lidarr" }
    val head = when {
        r.songs.isEmpty() && listed == 0 -> t("web_lidarr_head_none")
        r.songs.isEmpty() && listed <= r.leftOut -> t("web_lidarr_head_nothing")
        r.songs.isEmpty() -> t(if (r.leftOut > 0) "web_lidarr_head_all_sent_other" else "web_lidarr_head_all_sent")
        r.dryRun -> t("web_lidarr_head_preview", summary.joinToString(", "))
        else -> t("web_lidarr_head_sent", summary.joinToString(", "))
    }
    return buildString {
        append("""<div class="card ${if (bad) "err" else "ok"}"><p><b>${h(head)}</b></p>""")
        r.leftOutLine?.let { append("""<p class="muted">${h(it)}</p>""") }
        if (r.addedArtists.isNotEmpty()) append("""<p class="muted">${h(t("web_lidarr_added_artists", r.addedArtists.joinToString(", ") { it.name }))}</p>""")
        append("</div>")
        val sections = listOf(
            LidarrSend.Status.PLANNED to t("web_lidarr_sec_planned"), LidarrSend.Status.MONITORED to t("web_lidarr_sec_monitored"),
            LidarrSend.Status.ALREADY to t("web_lidarr_sec_already"), LidarrSend.Status.UNAVAILABLE to t("web_lidarr_sec_unavailable"),
            LidarrSend.Status.UNMATCHED to t("web_lidarr_sec_unmatched"), LidarrSend.Status.DEFERRED to t("web_lidarr_sec_deferred"),
            LidarrSend.Status.FAILED to t("web_lidarr_sec_failed"),
        )
        for ((status, title) in sections) {
            val songs = by.getValue(status)
            if (songs.isEmpty()) continue
            append("""<div class="card"><h3>${h(title)} <span class="muted">${songs.size}</span></h3><ul>""")
            songs.take(300).forEach { s ->
                val g = s.release
                val album = g?.let { "→ ${h(it.title)} <span class=\"muted\">· ${h(listOfNotNull(it.primaryType.takeIf { t -> t.isNotBlank() }, it.firstReleaseDate.take(4).takeIf { y -> y.isNotBlank() }).joinToString(" · "))}</span>" }
                append("""<li><b>${h(s.want.artistLine)}</b> — ${h(s.want.title)}${album?.let { "<br>$it" } ?: ""}${s.message?.let { """<br><span class="muted">${h(it)}</span>""" } ?: ""}</li>""")
            }
            if (songs.size > 300) append("""<li class="muted">${h(t("web_lidarr_and_more", songs.size - 300))}</li>""")
            append("</ul></div>")
        }
        if (r.errors.isNotEmpty()) append("""<div class="card err"><h3>${h(t("web_lidarr_problems"))}</h3><ul>${r.errors.joinToString("") { "<li>${h(it.subject)}: ${h(it.message)}</li>" }}</ul></div>""")
        if (r.notes.isNotEmpty()) append("""<div class="card"><h3>${h(t("web_lidarr_good_to_know"))}</h3><ul>${r.notes.joinToString("") { "<li>${h(it)}</li>" }}</ul></div>""")
    }
}

// ------------------------------------------------------------------ the API

/**
 * POST /api/v1/wanted/lidarr/send and /wanted/lidarr/test: the same auth as the list they send (the token).
 * Answers within the request: what Lidarr or MusicBrainz leave undone says so, and a later call goes on.
 */
internal fun Web.apiLidarr(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (method != "POST" || rest.size != 3) return false
    when (rest[2]) {
        "test" -> {
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"url\"?, \"apiKey\"?}, or nothing to test what is saved.") }
            val saved = LidarrSettings.read(env)
            val given = b.text("url")?.let { LidarrSettings.normalize(it) }
            if (given != null) {
                LidarrSettings.urlProblem(given)?.let { return true.also { _ -> error(400, it) } }
                internalAddressProblem(given)?.let { return true.also { _ -> error(403, it) } }
            }
            val url = given ?: saved.url
            // A saved key is only ever sent to the address it was saved with.
            val key = b.text("apiKey") ?: if (given == null || LidarrSettings.sameUrl(given, saved.url)) saved.apiKey else ""
            if (url.isEmpty()) return true.also { error(409, "Lidarr is not set up: give \"url\" and \"apiKey\", or save them first (PATCH /api/v1/settings: lidarrUrl, lidarrApiKey).") }
            if (key.isEmpty()) return true.also {
                if (given != null && !LidarrSettings.sameUrl(given, saved.url)) error(400, "An address other than the saved one needs its \"apiKey\" too: a saved key is only sent to the address it was saved with.")
                else error(409, "Lidarr's API key is not saved: PATCH /api/v1/settings with lidarrApiKey.")
            }
            val client = LidarrSettings.client(saved.copy(url = url, apiKey = key))
            val answer = try {
                val c = runBlocking { client.check() }
                buildJsonObject {
                    put("ok", true); put("version", c.version); put("qualityProfile", c.qualityProfile); put("metadataProfile", c.metadataProfile)
                    c.metadataAllowsSingles?.let { put("metadataAllowsSingles", it) }
                    put("rootFolder", c.rootFolder)
                }
            } catch (e: LidarrException) {
                buildJsonObject { put("ok", false); put("error", e.message.orEmpty()) }
            }
            json(200, answer)
        }
        "send" -> {
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"dryRun\"?: true, \"research\"?: true, \"sync\"?: \"name or id\"}, or nothing.") }
            val dry = b.flag("dryRun") == true
            val saved = LidarrSettings.read(env)
            // A preview never calls Lidarr: it works before Lidarr is connected.
            if (!dry && !saved.configured) {
                return true.also { error(409, "Lidarr is not set up: save its address and API key first (PATCH /api/v1/settings: lidarrUrl, lidarrApiKey; or the page, Tools › Missing on my server › Send to Lidarr).") }
            }
            val query = b.text("sync")?.let { mapOf("sync" to it) } ?: emptyMap()
            val wants = runCatching { wantedList(query, withGot = false) }.getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
            val result = runBlocking {
                LidarrSend.send(env, wants, LidarrSettings.client(saved), dryRun = dry, research = b.flag("research") == true, budgetMs = LidarrSettings.API_BUDGET_MS)
            }
            json(200, lidarrResultJson(result))
        }
        else -> return false
    }
    return true
}

// ------------------------------------------------------------------ the page

/**
 * The "Send to Lidarr" card of Tools › Missing on my server: the settings, and "Show what would be sent" and Send for what the page lists.
 * It carries a "preview" badge (the same `.badge` pill the services in preview have) and a note while the feature is new; the
 * docs, the API's summaries, the CLI help and the MCP tool say "preview" too. The dry run's button is a different thing, so it is
 * not called "Preview" next to that badge.
 */
internal fun Web.lidarrCard(sync: String): String {
    if (!env.may(Permissions.API)) return ""
    val c = LidarrSettings.read(env)
    return buildString {
        fun field(id: String, name: String, value: String, label: String, hint: String) =
            """<label for="wt-$id">${th(label)}</label><input type="text" id="wt-$id" name="$name" value="${h(value)}" aria-describedby="wt-$id-h"><small class="muted" id="wt-$id-h">${th(hint)}</small>"""
        append("""<div class="card wt-form" id="lidarr"><h3>${th("web_lidarr_title")} <span class="badge">${th("web_lidarr_badge")}</span></h3>""")
        append("""<p>${th("web_lidarr_short")}</p>""")
        append("""<form method="post" action="/tools/wanted">""")
        append("""<label for="wt-url">${th("web_lidarr_address")}</label><input type="text" id="wt-url" name="url" value="${h(c.url)}" placeholder="http://lidarr:8686" autocomplete="off">""")
        append("""<label for="wt-key">${th("web_lidarr_key")}</label><input type="password" id="wt-key" name="key" autocomplete="new-password" placeholder="${th(if (c.apiKey.isNotEmpty()) "web_lidarr_key_saved" else "web_lidarr_key_hint")}">""")
        if (c.apiKey.isNotEmpty()) append("""<label class="check inline"><input type="checkbox" name="clearkey"> ${th("web_lidarr_key_remove")}</label>""")
        append("""<label class="check"><input type="checkbox" name="auto"${if (c.auto) " checked" else ""}> <span>${th("web_lidarr_auto")}<br><span class="muted">${th("web_lidarr_auto_hint")}</span></span></label>""")
        append("""<details class="wt-how"><summary>${th("editor_step_options")}</summary>""")
        append(field("quality", "quality", c.qualityProfile, "web_lidarr_quality", "web_lidarr_profile_hint"))
        append(field("metadata", "metadata", c.metadataProfile, "web_lidarr_metadata", "web_lidarr_profile_hint"))
        append("""<p class="muted">${th("web_lidarr_metadata_note")}</p>""")
        append(field("root", "root", c.rootFolder, "web_lidarr_root", "web_lidarr_root_hint"))
        append("</details>")
        append("""<p class="wt-do"><button name="action" value="lidarr-save">${th("web_lidarr_save")}</button><button class="secondary" name="action" value="lidarr-test">${th("web_lidarr_save_test")}</button></p></form>""")
        append("""<form method="post" action="/tools/wanted" class="wt-then">""")
        if (sync.isNotEmpty()) append("""<input type="hidden" name="sync" value="${h(sync)}">""")
        append("""<p>${th(if (sync.isNotEmpty()) "web_lidarr_help_sync" else "web_lidarr_help_list", "<b>${th("web_lidarr_preview")}</b>", "<b>${th("web_lidarr_send")}</b>")}</p>""")
        append("""<label class="check"><input type="checkbox" name="research"> <span>${th("web_lidarr_research")}</span></label>""")
        append("""<p class="wt-do"><button class="secondary" name="action" value="lidarr-preview">${th("web_lidarr_preview")}</button><button name="action" value="lidarr-send"${if (c.configured) "" else " disabled title=\"${th("web_lidarr_send_disabled")}\""}>${th("web_lidarr_send")}</button></p></form>""")
        // The other way, without a key of Lidarr's: it reads the list by itself, at an address of its own.
        Api.listKey(env)?.let { key -> append(ToolLook.more(th("web_lidarr_settings_import_lists_custom", h(env.baseUrl.trimEnd('/')), key), title = tx("tools_wanted_lidarr"))) }
        append(ToolLook.more(
            th("web_lidarr_intro"), th("web_lidarr_key_note"),
            th("web_lidarr_new", """<a href="https://github.com/xlollx/Trackhop/issues/new/choose" target="_blank" rel="noopener noreferrer">${th("web_lidarr_report")}</a>"""),
        ))
        append("</div>")
    }
}

/** The card's buttons: save, save and test, show what would be sent (the dry run, "lidarr-preview"), send. */
internal fun Web.lidarrAction(r: Web.Req) {
    val title = t("web_lidarr_page_title")
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(title, NOT_ALLOWED))
    fun back(note: String, text: String, sync: String = "") =
        redirect(r.ex, "/tools/wanted/where?open=lidarr&" + (if (sync.isNotEmpty()) "sync=${q(sync)}&" else "") + "$note=${q(text)}#lidarr")
    when (val action = r.form["action"]) {
        "lidarr-save", "lidarr-test" -> {
            val old = LidarrSettings.read(env)
            val url = LidarrSettings.normalize(r.form["url"].orEmpty())
            if (url.isNotEmpty()) {
                LidarrSettings.urlProblem(url)?.let { return back("err", it) }
                internalAddressProblem(url)?.let { return back("err", it) }
            }
            val typed = r.form["key"].orEmpty().trim()
            val key = when {
                typed.isNotEmpty() -> typed
                r.form["clearkey"] != null -> ""
                LidarrSettings.sameUrl(url, old.url) -> old.apiKey
                else -> ""
            }
            val auto = r.form["auto"] != null
            if (auto && (url.isEmpty() || key.isEmpty())) return back("err", t("web_lidarr_need_auto"))
            val saved = LidarrSettings.Config(url, key, r.form["quality"].orEmpty().trim(), r.form["metadata"].orEmpty().trim(), r.form["root"].orEmpty().trim(), auto)
            LidarrSettings.save(env, saved)
            env.log("lidarr", "settings saved" + if (saved.configured) "" else " (not complete: nothing is sent)")
            if (action == "lidarr-save") {
                return back("ok", t(if (url.isNotEmpty() && key.isEmpty()) "web_lidarr_saved_key" else "web_lidarr_saved"))
            }
            if (!saved.configured) return back("err", t("web_lidarr_saved_incomplete"))
            try {
                val c = runBlocking { LidarrSettings.client(saved).check() }
                back("ok", t("web_lidarr_connected", c.version, c.qualityProfile, c.metadataProfile, c.rootFolder) +
                    if (c.metadataAllowsSingles == false) " " + t("web_lidarr_no_singles") else "")
            } catch (e: LidarrException) {
                back("err", e.message.orEmpty())
            }
        }
        "lidarr-preview", "lidarr-send" -> {
            val dry = action == "lidarr-preview"
            val saved = LidarrSettings.read(env)
            val sync = r.form["sync"].orEmpty()
            if (!dry && !saved.configured) return back("err", t("web_lidarr_save_first"), sync)
            val wants = runCatching { wantedList(if (sync.isEmpty()) emptyMap() else mapOf("sync" to sync), withGot = false) }
                .getOrElse { return back("err", it.message ?: t("web_lidarr_wrong_request"), sync) }
            val research = r.form["research"] != null
            val here = "/tools/wanted/where?open=lidarr" + (if (sync.isNotEmpty()) "&sync=${q(sync)}" else "") + "#lidarr"
            val task = Tasks.startOnce(t(if (dry) "web_lidarr_task_preview" else "web_lidarr_title"), here, { env.log("lidarr", it) }, env.owner, env.marks) { t ->
                t.progress = t("web_lidarr_progress")
                lidarrResultHtml(LidarrSend.send(env, wants, LidarrSettings.client(saved, patient = true), dryRun = dry, research = research, budgetMs = LidarrSettings.PAGE_BUDGET_MS), wants.size)
            } ?: return back("err", t("web_lidarr_running"), sync)
            redirect(r.ex, "/tools/task/${q(task.id)}")
        }
        else -> redirect(r.ex, "/tools/wanted/where")
    }
}

// ------------------------------------------------------------------ after a sync

/**
 * The automatic send: after a sync that put new songs on the list, those songs only, in the background.
 * What Lidarr could not take yet (it was still setting the artist up, it did not answer, the look-ups
 * ran out of time) is kept here and tried again after a later sync, at most once an hour when that sync
 * brought nothing new, until it is sent or leaves the list.
 */
internal object LidarrAuto {
    private const val LATER = "lidarr_send_later"
    private const val IDS = "ids"
    private const val TRIED = "tried"
    internal const val RETRY_MS = 3_600_000L

    private fun later(env: ServerEnv): Set<String> = env.keyValues(LATER)[IDS].orEmpty().split('\n').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    /** Two syncs may end together: read and written in one step. */
    @Synchronized private fun later(env: ServerEnv, change: (Set<String>) -> Set<String>) { env.keyValues(LATER)[IDS] = change(later(env)).joinToString("\n") }

    /** The thread that sends, or null when there is nothing to do (nothing new, or the person did not turn it on). */
    fun afterSync(env: ServerEnv, added: List<Wanted.Want>, now: Long = System.currentTimeMillis()): Thread? {
        // The songs only Spotify playlists have are never sent (LidarrSend.onlyFromSpotify): none left, nothing to do.
        val sendable = added.filterNot(LidarrSend::onlyFromSpotify)
        val again = runCatching { later(env).isNotEmpty() && now - (env.keyValues(LATER)[TRIED]?.toLongOrNull() ?: 0) >= RETRY_MS }.getOrDefault(false)
        if (sendable.isEmpty() && !again) return null
        // Never part of the sync's outcome: whatever goes wrong here is logged, not raised.
        val c = runCatching { LidarrSettings.read(env) }.getOrNull() ?: return null
        if (!c.auto || !c.configured || !env.may(Permissions.API)) return null
        return Thread({
            try {
                env.keyValues(LATER)[TRIED] = now.toString()
                // Kept before the send: a restart half way leaves them for the next one.
                later(env) { it + sendable.map { w -> w.id } }
                val waiting = later(env)
                val fresh = sendable.mapTo(HashSet()) { it.id }
                val wants = sendable + (if (waiting.all { it in fresh }) emptyList() else Wanted.list(env).filter { it.id in waiting && it.id !in fresh && !LidarrSend.onlyFromSpotify(it) })
                // It waits its turn behind a send the person started: one at a time.
                val sent = runBlocking { LidarrSend.send(env, wants, LidarrSettings.client(c, patient = true), budgetMs = LidarrSettings.PAGE_BUDGET_MS) }
                later(env) { it - waiting + (sent.deferred + sent.failed).map { w -> w.id } }
            } catch (e: Exception) {
                env.log("lidarr", "automatic send stopped: " + (e.message ?: e.javaClass.simpleName).replace(c.apiKey, "[redacted]"))
            }
        }, "lidarr-send").apply { isDaemon = true; start() }
    }
}
