package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.OpenOn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * "Open music links on…" (the app's OpenOnUi.kt): the service picked once in Settings, and /tools/openlink?link=…, the
 * page a music link is given to (pasted, or by a Shortcut of an iPhone's share sheet), which goes on to that service.
 * The address it goes to is always made here or one of that service's own ([OpenOn]), never whatever the link says.
 */
private fun options(field: String, selected: String, off: Boolean): String {
    fun row(id: String, name: String, mark: String) = """<label class="check"><input type="radio" name="$field" value="${h(id)}"${if (id == selected) " checked" else ""}> $mark ${h(name)}</label>"""
    return """<div role="radiogroup" aria-label="${th("open_on_title")}">${if (off) row("", tx("open_on_none_choice"), "") else ""}""" +
        OpenOn.CHOICES.joinToString("") { 
            // The words beside it are its name already.
            row(it.id, it.name, Html.logo(it.id, OpenOn.color(it.id), it.name, 28).replaceFirst("<span ", "<span aria-hidden=\"true\" "))
        } + "</div>"
}

/** Settings: the row, with its choice inside. */
internal fun Web.openOnRow(): String {
    val now = env.store.data.settings.openOn
    return SettingsRows.fold("open-on", "open_in_new", tx("open_on_title"), OpenOn.choice(now)?.let { tx("open_on_summary", it.name) } ?: tx("open_on_off"),
        """<form method="post" action="/settings" class="set-f"><input type="hidden" name="action" value="open-on">${options("openOn", now, off = true)}""" +
            """<p class="muted">${th("open_on_about")}</p><p><button>${th("web_lidarr_save")}</button></p></form><p><a href="/tools/openlink">${th("card_source_link")}</a></p>""")
}

/** A choice from the page or the API; null when there is no such service. */
internal fun openOnId(value: String): String? = value.trim().lowercase().let { v -> if (v.isEmpty() || v == "off") "" else OpenOn.CHOICES.firstOrNull { it.id == v || it.name.lowercase() == v }?.id }

internal fun Web.openLinkPage(r: Web.Req) {
    val link = r.query["link"].orEmpty().trim().take(4_000)
    val on = OpenOn.choice(openOnId(r.query["on"].orEmpty()).orEmpty().ifEmpty { env.store.data.settings.openOn })
    val place = if (link.isEmpty() || on == null) null else runBlocking { OpenOn.find(env, link, on.id) }
    if (place != null) return redirect(r.ex, place.url)
    val body = StringBuilder(notice(r))
    if (link.isNotEmpty() && on != null) body.append("""<div class="card err">${th("open_on_not_there", on.name)} <a href="/tools/addlink?link=${q(link)}">${th("web_add_a_song_from_a_link")}</a></div>""")
    body.append("""<p class="muted">${th("open_on_about")}</p><form method="get" action="/tools/openlink" class="card"><label for="ol">${th("card_source_link")}</label>""")
    body.append("""<input type="url" id="ol" name="link" value="${h(link)}" placeholder="https://open.spotify.com/track/…" required><h2>${th("open_on_title")}</h2>""")
    body.append("""${options("on", on?.id.orEmpty(), off = false)}<p><button>${th("web_open_it")}</button></p></form>""")
    send(r.ex, 200, page(tx("open_on_title"), body.toString()))
}

/** POST /tracks/open: where a link opens on the service picked for all of them, or on the one named. */
internal fun Web.apiOpenLink(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tracks", "open") || method != "POST") return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"link\", \"service\"?}.") }
    val link = b.text("link")?.take(4_000) ?: return true.also { error(400, "\"link\" is needed: a song's or a playlist's link from any service.") }
    val on = OpenOn.choice(b.text("service")?.let { openOnId(it) ?: "?" } ?: env.store.data.settings.openOn)
        ?: return true.also { error(400, "Name a \"service\" (${OpenOn.CHOICES.joinToString { it.id }}), or pick one for every link with the setting openOn.") }
    val place = runBlocking { OpenOn.find(env, link, on.id) } ?: return true.also { error(404, tx("open_on_not_there", on.name)) }
    json(200, buildJsonObject {
        put("service", on.id)
        put("url", place.url)
        put("how", place.how.name.lowercase())
        place.song?.let { t -> put("song", buildJsonObject { put("artist", t.artistLine); put("title", t.title) }) }
    })
    return true
}
