package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LinkUpdates
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.Signature
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * "Update by message" (the app's LinkUpdatesUi, [LinkUpdates]): the choice on the "Share as a link" card, the offer
 * among the news about playlists, and what a link of such a playlist does here, pasted on Tools › Songs from a text.
 */

/** On the card of the playlist's links: off until turned on, for this playlist alone. */
internal fun Web.tellChoice(p: MusicProvider, playlistId: String, back: String, kept: String): String {
    if (!LinkUpdates.canTell(p.id, playlistId)) return ""
    val on = LinkUpdates.of(env, p.id, playlistId) != null
    return """<form method="post" action="$back?send=1${h(kept)}" id="tell"><input type="hidden" name="action" value="${if (on) "untell" else "tell"}"><label class="check"><input type="checkbox"${if (on) " checked" else ""} onchange="this.form.submit()"> <span><b>${h(env.text("linkup_switch"))}</b><br><span class="muted">${h(env.text("linkup_switch_desc"))}</span></span></label><noscript><button class="secondary">${h(env.text("save"))}</button></noscript></form>"""
}

/** POST action=tell and untell, from that choice; action=told: one of the links on the card went to an app or was copied. */
internal fun Web.tellPost(r: Web.Req, p: MusicProvider, playlistId: String, name: String, back: String) {
    when (r.form["action"]) {
        "tell" -> if (LinkUpdates.canTell(p.id, playlistId)) LinkUpdates.start(env, p.id, playlistId, name)
        "untell" -> LinkUpdates.stop(env, p.id, playlistId)
        else -> {
            LinkUpdates.of(env, p.id, playlistId)?.let { LinkUpdates.prepare(env, it, runCatching { runBlocking { p.tracks(env, playlistId) } }.getOrNull() ?: return send(r.ex, 502, ""), com.xlollx.songport.sync.LinkTwins.read(r.form["with"].orEmpty().split(':'))) }
                ?.takeIf { it.number.toString() == r.form["number"] }?.let { LinkUpdates.commit(env, it) }
            return send(r.ex, 200, "")
        }
    }
    redirect(r.ex, "$back?send=1${kept(r.query)}#send")
}

/** What a button that shares or copies adds to its click: the message counts as sent. */
internal fun toldScript(path: String, m: LinkUpdates.Message): String =
    "fetch('${Html.js(path)}',{method:'POST',body:new URLSearchParams({action:'told',number:'${m.number}',with:'${com.xlollx.songport.sync.LinkTwins.write(m.twins)}'})}).catch(function(){});"

/** On the news about playlists: what changed since the link was sent, and the message ready for the person's own app. */
internal fun Web.sentRows(e: PlaylistNotices.Entry): String {
    val songs = PlaylistNews.songs(env, env.text("notices_came_list"), e.came, e.more('c')) + PlaylistNews.songs(env, env.text("notices_went_list"), e.went, e.more('w'))
    val m = LinkUpdates.of(env, e.provider, e.playlistId)?.let { LinkUpdates.prepare(env, it) } ?: return songs
    val told = h(toldScript(PlaylistNews.PATH, m).replace("action:'told'", "action:'told',id:'${Html.js(e.id)}'"))
    val texts = m.texts()
    return songs + texts.withIndex().joinToString("") { (i, text) ->
        val label = env.text("linkup_tell") + if (texts.size > 1) " (${i + 1}/${texts.size})" else ""
        """<div class="told" style="margin-bottom:12px"><textarea readonly rows="5" aria-label="${h(label)}" onclick="this.select()">${h(text)}</textarea><div class="actions" style="margin-top:8px"><button type="button" class="share" style="display:none" onclick="${told}navigator.share({text:this.closest('.told').querySelector('textarea').value}).catch(function(){})">${h(label)}</button> <button type="button" class="secondary" onclick="${told}var i=this.closest('.told').querySelector('textarea');i.select();(navigator.clipboard?navigator.clipboard.writeText(i.value):Promise.reject()).catch(function(){document.execCommand('copy')});this.textContent='${h(Html.js(env.text("discover_link_copied")))}'">${h(env.text("discover_link_copy"))}</button></div></div>"""
    } + """<p class="muted share" style="display:none">${h(env.text("linkup_tell_desc"))}</p>$SHARE_SCRIPT"""
}

/** POST action=told on the news page. */
internal fun Web.sentAction(r: Web.Req, e: PlaylistNotices.Entry) {
    if (r.form["action"] != "told") return redirect(r.ex, PlaylistNews.PATH)
    LinkUpdates.of(env, e.provider, e.playlistId)?.let { LinkUpdates.prepare(env, it) }?.takeIf { it.number.toString() == r.form["number"] }?.let { LinkUpdates.commit(env, it) }
    send(r.ex, 200, "")
}

// ------------------------------------------------------------------ who receives

private fun Web.copyServices(): List<MusicProvider> = Providers.connectors().filter { it.requiresAuth && usable(it) && it.canWrite && it.canCreatePlaylists }

private fun nothing(got: LinkUpdates.Got) = got is LinkUpdates.Got.Update && got.add.isEmpty() && got.remove.isEmpty()

/** An empty playlist on [p] and the copy of [got] in it, filled by the runs started here. */
private fun Web.keepCopy(got: LinkUpdates.Got.New, p: MusicProvider): List<SyncJob> {
    val d = Signature.forNew(env)
    val made = runBlocking { p.createPlaylist(env, got.name, d) }.also { Signature.noteCreated(env, p, it.id, d) }
    return LinkUpdates.keep(env, got, PlaylistRef(p.id, made.id, made.name)).also { startSyncs(it) }
}

/** What the pasted [text] is when it holds a link of a playlist that is sent again: its page, whose buttons send the text back here. Null: any other text. */
internal fun Web.linkPage(r: Web.Req, text: String, at: String): Boolean {
    val step = r.form["step"]
    if (step == "look") return false
    val got = LinkUpdates.read(env, text) ?: return false
    fun t(k: String, vararg a: Any) = h(env.text(k, *a))
    if (step == "keep" || step == "update") {
        val res = runCatching {
            val jobs = when (got) {
                is LinkUpdates.Got.New -> keepCopy(got, copyServices().firstOrNull { it.id == r.form["to"] } ?: throw IllegalArgumentException(env.text("no_connected_providers")))
                is LinkUpdates.Got.Update -> LinkUpdates.apply(env, got).also { if (!nothing(got)) startSyncs(it) }
                else -> emptyList()
            }
            jobs.firstOrNull()?.id
        }
        res.fold({ id -> redirect(r.ex, (if (id == null) at else "/syncs/${q(id)}") + "?ok=${q(env.text(if (id == null || nothing(got)) "linkup_same" else "linkup_working", got.name))}") }, { redirect(r.ex, "$at?err=${q(it.message ?: tx("web_error"))}") })
        return true
    }
    val last = LinkUpdates.service(env, copyServices().map { it.id })
    fun form(step: String, button: String, more: String = "", style: String = "") = """<form method="post" action="$at"><input type="hidden" name="step" value="$step"><input type="hidden" name="text" value="${h(text)}">$more<p><button class="$style">$button</button></p></form>"""
    fun list(title: String, songs: List<Track>) = PlaylistNews.songs(env, env.text(title), songs.take(8), (songs.size - 8).coerceAtLeast(0))
    val look = form("look", t("linkup_look"), style = "secondary")
    val body = when {
        got is LinkUpdates.Got.New -> {
            val services = copyServices()
            "<p>${t("linkup_new_desc", got.tracks.size)}</p>" + (if (services.isEmpty()) "<p>${t("no_connected_providers")}</p>" else form("keep", t("linkup_new"), """<label for="to">${t("shared_service")}</label><select id="to" name="to" required>${if (last == null) """<option value="">${t("linkup_choose")}</option>""" else ""}${services.joinToString("") { """<option value="${h(it.id)}"${if (it.id == last) " selected" else ""}>${h(it.label(env))}</option>""" }}</select>""")) + look
        }
        got is LinkUpdates.Got.Update && !nothing(got) -> "<p><b>${t("linkup_update_count", got.add.size, got.remove.size)}</b></p>" + list("notices_came_list", got.add) + list("notices_went_list", got.remove) +
            """<p class="muted">${t("linkup_update_note")}</p>""" + form("update", t("bell_update_update"))
        // Nothing to change: the copy still learns the message's number, or the next one would seem to miss it.
        got is LinkUpdates.Got.Update -> { LinkUpdates.apply(env, got); "<p>${t("linkup_same", got.copy.name)}</p>" }
        got is LinkUpdates.Got.Missing -> "<p>${t("linkup_missing", got.name)}</p>$look"
        got is LinkUpdates.Got.Part -> "<p>${t("linkup_part", got.have, got.of)}</p>" + look
        else -> "<p>${t("linkup_same", got.name)}</p>"
    }
    val title = if (got is LinkUpdates.Got.Update && !nothing(got)) env.text("linkup_update_title", got.name) else got.name
    send(r.ex, 200, page(title, """<div class="card">$body</div><p><a href="$at">${t("nav_back")}</a></p>"""))
    return true
}

// ------------------------------------------------------------------ API

/** GET, POST and DELETE /services/{service}/playlists/{playlist}/updates; POST /links. False for any other call. */
internal fun Web.apiLinkUpdates(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest == listOf("links") && method == "POST") return true.also { apiGotLink(body, json, error) }
    if (!(rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "updates" && method in setOf("GET", "POST", "DELETE"))) return false
    val p = Providers.byId(rest[1])?.takeIf { !it.requiresAuth || it.isConnected(env) } ?: return true.also { error(404, "No connected service with that id.") }
    if (method == "DELETE") {
        LinkUpdates.of(env, p.id, rest[3]) ?: return true.also { error(404, "The changes of that playlist are not told.") }
        LinkUpdates.stop(env, p.id, rest[3])
        json(200, buildJsonObject { put("on", false) })
        return true
    }
    val b = if (method == "POST") body() ?: return true.also { error(400, "Send JSON: {\"sent\": true} once the message was sent, or an empty body to turn it on.") } else JsonObject(emptyMap())
    if (method == "GET" && LinkUpdates.of(env, p.id, rest[3]) == null) return true.also { json(200, buildJsonObject { put("on", false) }) }
    if (!LinkUpdates.canTell(p.id, rest[3])) return true.also { error(400, "That list cannot be sent as a link that is updated.") }
    val (pl, tracks) = runCatching {
        runBlocking { (p.libraryEntries(env, false) + p.playlists(env)).firstOrNull { it.id == rest[3] }?.let { it to p.tracks(env, it.id) } }
    }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } } ?: return true.also { error(404, "${p.label(env)} has no playlist \"${rest[3]}\".") }
    val s = LinkUpdates.of(env, p.id, pl.id) ?: LinkUpdates.start(env, p.id, pl.id, pl.name)
    val m = LinkUpdates.prepare(env, s, tracks) ?: return true.also { error(409, "This Trackhop lost the key of that playlist's links: DELETE it and turn it on again; copies made before stay as they are.") }
    if (b.flag("sent") == true) LinkUpdates.commit(env, m)
    json(200, buildJsonObject {
        put("on", true); put("name", s.name); put("number", m.number); put("sent", m.number == s.number || b.flag("sent") == true)
        put("came", JsonArray(m.change.came.map { trackRef(it) })); put("went", JsonArray(m.change.went.map { trackRef(it) }))
        put("messages", JsonArray(m.texts().map { JsonPrimitive(it) }))
        put("links", JsonArray(m.links().map { l -> buildJsonObject { put("url", l.url); put("part", l.part); put("parts", l.parts); put("songs", l.included); put("total", l.total); put("qr", ShareLink.qrSvg(l.url)?.let { JsonPrimitive(it) } ?: JsonNull) } }))
    })
    return true
}

private fun Web.apiGotLink(body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val b = body()
    val text = b?.text("link")?.takeIf { it.isNotBlank() } ?: return error(400, "Send JSON: {\"link\": \"<the message, or its link>\", \"service\"?: \"<where to make the copy>\", \"apply\"?: true}.")
    val got = LinkUpdates.read(env, text) ?: return error(400, "No link of a playlist that is sent again when it changes. For any other universal link: POST /files/songs, or the \"follow\" of a shared playlist.")
    var jobs = emptyList<SyncJob>()
    val done = runCatching {
        when (got) {
            is LinkUpdates.Got.New -> b.text("service")?.let { id -> jobs = keepCopy(got, copyServices().firstOrNull { it.id == id } ?: return error(404, "No connected service \"$id\" where a playlist can be made.")) }
            is LinkUpdates.Got.Update -> if (b.flag("apply") == true || nothing(got)) jobs = LinkUpdates.apply(env, got).also { if (!nothing(got)) startSyncs(it) }
            else -> Unit
        }
    }
    done.onFailure { return error(502, it.message ?: tx("web_error")) }
    json(if (got is LinkUpdates.Got.New && jobs.isNotEmpty()) 201 else 200, buildJsonObject {
        put("name", got.name)
        put("state", when (got) {
            is LinkUpdates.Got.New -> "new"
            is LinkUpdates.Got.Update -> if (nothing(got)) "same" else "update"
            is LinkUpdates.Got.Same -> "same"
            is LinkUpdates.Got.Missing -> "missing"
            is LinkUpdates.Got.Part -> "part"
        })
        when (got) {
            is LinkUpdates.Got.New -> put("songs", got.tracks.size)
            is LinkUpdates.Got.Update -> { put("add", JsonArray(got.add.map { trackRef(it) })); put("remove", JsonArray(got.remove.map { trackRef(it) })) }
            is LinkUpdates.Got.Part -> { put("have", got.have); put("of", got.of) }
            else -> Unit
        }
        if (jobs.isNotEmpty() && !nothing(got)) { put("done", true); put("syncId", jobs[0].id) } else put("done", false)
    })
}
