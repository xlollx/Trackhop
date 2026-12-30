package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LinkTwins
import com.xlollx.songport.sync.QrCode
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The universal link (the app's Discover › Share as a link, [UniversalLink]): a playlist as a
 * trackhop.org link that opens on any service, the songs in the link itself (nothing is uploaded);
 * a long playlist takes several links. A QR code to show it, where the link is short enough for one.
 */
internal object ShareLink {
    /** [text] as a QR code in SVG, dark on light whatever the theme; null when it is too long for one. */
    fun qrSvg(text: String, px: Int = 180): String? {
        val s = runCatching { QrCode.encode(text) }.getOrNull() ?: return null
        val quiet = 4
        val n = s.size + quiet * 2
        val path = StringBuilder()
        for (y in 0 until s.size) for (x in 0 until s.size) if (s[x, y]) path.append("M${x + quiet} ${y + quiet}h1v1h-1z")
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $n $n" width="$px" height="$px" role="img" aria-label="${th("web_qr_code_of_the_link")}" shape-rendering="crispEdges"><rect width="$n" height="$n" fill="#fff"/><path d="$path" fill="#000"/></svg>"""
    }

    fun parts(name: String, tracks: List<Track>, twins: List<LinkTwins.Twin> = emptyList()) = UniversalLink.buildParts(name.ifBlank { tx("editor_playlist") }, tracks, twins = twins)

    /** The word of the API and the CLI for who can open a playlist. */
    fun word(r: LinkTwins.Reach) = when (r) { LinkTwins.Reach.EVERYONE -> "everyone"; LinkTwins.Reach.LINK -> "link"; LinkTwins.Reach.NOBODY -> "nobody"; LinkTwins.Reach.UNKNOWN -> "unknown" }
}

/**
 * The playlist page's "Share as a link" card. Where the link can also carry this playlist's own address
 * and the same playlist on other services ([LinkTwins], #268), the services are asked who can open them
 * only once the card's button is pressed ("?send=1"), not at each visit of the page.
 */
internal fun Web.shareLinkCard(r: Web.Req, p: MusicProvider, playlist: Playlist, tracks: List<Track>, back: String, open: Boolean = false): String {
    if (tracks.none { it.kind.isEmpty() && it.title.isNotBlank() }) return ""
    val asked = open || r.query["send"] == "1"
    val some = LinkTwins.sameAs(env.store.data, p.id, playlist.id).any { LinkTwins.of(it.provider, it.playlistId) != null }
    val head = """<details class="card" id="send"${if (asked) " open" else ""}><summary><b>${h(env.text("send_title"))}</b></summary><p class="muted">${h(env.text("send_desc"))} ${th("web_the_songs_travel_in_the_link")}"""
    if (some && !asked) return """$head</p><p><a class="button" href="$back?send=1#send">${h(env.text("discover_link_share"))}</a></p></details>"""
    val all = if (some) runBlocking { LinkTwins.candidates(env, p.id, playlist.id) } else emptyList()
    // "chosen" says the form was sent: a box left unticked is not in it.
    val chosen = r.query["chosen"] == "1"
    fun on(c: LinkTwins.Candidate) = c.fits && (!chosen || r.query["with_${c.twin.service}"] == "1")
    val parts = ShareLink.parts(playlist.name, tracks, all.filter(::on).map { it.twin })
    val rows = parts.joinToString("") { b ->
        shareRow(b.url, if (parts.size > 1) "${playlist.name} (${b.part}/${b.parts})" else playlist.name, if (parts.size > 1) tx("web_part_of_songs", b.part, b.parts, b.first, b.last) else null)
    }
    return """$head${if (parts.first().total > parts.sumOf { it.included }) " ${th("web_up_to_songs_in_each", UniversalLink.MAX_TRACKS)}" else ""}</p>${if (all.isEmpty()) "" else twinsHtml(all, ::on, back)}$rows$SHARE_SCRIPT</details>"""
}

/** A link to give: its field, share (hidden where the browser cannot, [SHARE_SCRIPT]), copy, open, and its QR code. */
internal fun Web.shareRow(url: String, label: String, above: String?): String {
    // As in the app: the link to the apps of this phone or computer where the browser can (it stays hidden otherwise), and to the clipboard.
    val share = """<button type="button" class="share" style="display:none" data-text="${h(env.text("discover_link_message", label, url))}" onclick="navigator.share({text:this.dataset.text}).catch(function(){})">${h(env.text("discover_link_share"))}</button>"""
    val copy = """<button type="button" class="secondary" onclick="var i=this.closest('.row').querySelector('input');i.select();(navigator.clipboard?navigator.clipboard.writeText(i.value):Promise.reject()).catch(function(){document.execCommand('copy')});this.textContent='${th("setup_copied")}'">${h(env.text("discover_link_copy"))}</button>"""
    return """<div class="row" style="align-items:flex-start"><div style="flex:1 1 15em;min-width:0">${above?.let { """<p class="muted">${h(it)}</p>""" } ?: ""}<input type="text" readonly value="${h(url)}" aria-label="${th("web_the_link")}" onclick="this.select()"><div class="actions" style="margin-top:8px">$share $copy</div><p><a href="${h(url)}" target="_blank" rel="noopener">${th("web_open_it")}</a></p></div>${ShareLink.qrSvg(url) ?: ""}</div>"""
}

internal const val SHARE_SCRIPT = """<script>if(navigator.share)document.querySelectorAll("button.share").forEach(function(b){b.style.display=""})</script>"""

/** The services the link opens the whole playlist on, each with who can open it there and, for one that others cannot, the button that lets them. */
private fun Web.twinsHtml(all: List<LinkTwins.Candidate>, on: (LinkTwins.Candidate) -> Boolean, back: String): String {
    val rows = all.joinToString("") { c ->
        val who = when (c.reach) {
            LinkTwins.Reach.EVERYONE -> env.text("link_twins_everyone")
            LinkTwins.Reach.LINK -> env.text("link_twins_by_link")
            LinkTwins.Reach.NOBODY -> env.text("link_twins_private")
            LinkTwins.Reach.UNKNOWN -> env.text("link_twins_unknown", c.twin.name)
        }
        """<label class="check"><input type="checkbox" name="with_${h(c.twin.service)}" value="1"${if (on(c)) " checked" else ""}${if (c.fits) "" else " disabled"}> <span style="display:inline-flex;flex-wrap:wrap;align-items:center;gap:4px 10px;vertical-align:middle;max-width:calc(100% - 28px)">${logo(c.twin.service, 28)}<span style="flex:1 1 6em"><b>${h(c.twin.name)}</b><br><span class="muted">${h(who)}</span></span></span></label>""" +
            if (c.canOpen) """<p style="margin:0 0 8px"><button form="open_${h(c.twin.service)}" class="secondary">${h(env.text(if (c.byLinkOnly) "link_twins_make_by_link" else "link_twins_make_public", c.twin.name))}</button></p>""" else ""
    }
    // Forms do not nest: the one of each button above, which changes a playlist, comes after the one of the choice.
    val open = all.filter { it.canOpen }.joinToString("") { c ->
        """<form method="post" action="$back" id="open_${h(c.twin.service)}"><input type="hidden" name="action" value="openlink"><input type="hidden" name="with" value="${h(c.twin.service)}"></form>"""
    }
    val title = if (all.size == 1) env.text("link_twins_switch_one", all[0].twin.name) else env.text("link_twins_switch")
    return """<form method="get" action="$back#send"><input type="hidden" name="send" value="1"><input type="hidden" name="chosen" value="1"><p><b>${h(title)}</b><br><span class="muted">${h(env.text("link_twins_switch_desc"))}</span></p>$rows<p><button class="secondary">${th("web_update_the_link")}</button></p></form>$open"""
}

/** POST action=openlink: the user lets others open this playlist on the service "with", as the button said; that one alone. */
internal fun Web.shareLinkOpen(r: Web.Req, p: MusicProvider, playlist: Playlist, back: String) {
    val res = runCatching {
        runBlocking {
            val c = LinkTwins.candidates(env, p.id, playlist.id).firstOrNull { it.canOpen && it.twin.service == r.form["with"] } ?: error(tx("web_no_such_playlist"))
            LinkTwins.open(env, c)
            env.text(if (c.byLinkOnly) "link_twins_opened_by_link" else "link_twins_opened_public", c.twin.name)
        }
    }
    redirect(r.ex, "$back?send=1&" + res.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }) + "#send")
}

/** GET /services/{service}/playlists/{playlist}/link, with "with" (all, or services) the same playlist elsewhere too. */
internal fun Web.apiShareLink(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!(rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "link" && method == "GET")) return false
    val p = com.xlollx.songport.providers.Providers.byId(rest[1])?.takeIf { !it.requiresAuth || it.isConnected(env) } ?: return true.also { error(404, "No connected service with that id.") }
    val r = runCatching {
        runBlocking {
            val all = p.libraryEntries(env, false) + p.playlists(env)
            val pl = all.firstOrNull { it.id == rest[3] } ?: all.filter { it.name.equals(rest[3], ignoreCase = true) }.singleOrNull() ?: return@runBlocking null
            pl to p.tracks(env, pl.id)
        }
    }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } } ?: return true.also { error(404, "${p.label(env)} has no playlist \"${rest[3]}\".") }
    // Only when asked: a script made before 2.6.0 gets the link it always got.
    val with = query["with"]?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }.orEmpty().toSet()
    (with - "all" - LinkTwins.SITES.map { it.service }.toSet()).firstOrNull()?.let { return true.also { _ -> error(400, "with: all, or some of ${LinkTwins.SITES.joinToString(", ") { s -> s.service }}; not \"$it\".") } }
    val found = if (with.isEmpty()) emptyList() else runBlocking { LinkTwins.candidates(env, p.id, r.first.id) }
    fun on(c: LinkTwins.Candidate) = c.fits && ("all" in with || c.twin.service in with)
    json(200, buildJsonObject {
        put("name", r.first.name)
        if (with.isNotEmpty()) put("playlists", JsonArray(found.map { c ->
            buildJsonObject { put("service", c.twin.service); put("name", c.name); put("url", c.twin.url); put("opens", ShareLink.word(c.reach)); put("inLink", on(c)) }
        }))
        put("links", JsonArray(ShareLink.parts(r.first.name, r.second, found.filter(::on).map { it.twin }).map { b ->
            buildJsonObject { put("url", b.url); put("part", b.part); put("parts", b.parts); put("first", b.first); put("last", b.last); put("songs", b.included); put("total", b.total); put("qr", ShareLink.qrSvg(b.url)?.let { JsonPrimitive(it) } ?: JsonNull) }
        }))
    })
    return true
}
