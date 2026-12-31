package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NtfyServer
import com.xlollx.songport.shared.PlaylistFollow
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.LinkTwins
import com.xlollx.songport.sync.LinkUpdates
import com.xlollx.songport.sync.QrCode
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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

    fun parts(name: String, tracks: List<Track>, twins: List<LinkTwins.Twin> = emptyList(), follow: String = "") = UniversalLink.buildParts(name.ifBlank { tx("editor_playlist") }, tracks, twins = twins, follow = follow)

    /** Whether others can be let to follow [playlist] from here ([PlaylistFollow]). */
    fun canFollow(p: MusicProvider, playlist: Playlist) = Features.v2 && PlaylistFollow.canOffer(p, playlist)

    /**
     * Lets others follow [playlist], over an encrypted ntfy channel, or by the [link] of a [file] in the user's
     * cloud: this server's own mailboxes would need the address others reach it at, and its API token,
     * neither of which it knows for sure.
     */
    fun follow(web: Web, p: MusicProvider, playlist: Playlist, myName: String, server: String, file: String = "", link: String = ""): SharedGroup {
        val env = web.env
        if (file.isNotBlank()) {
            PlaylistFollow.of(env.store.data, p.id, playlist.id)?.let { return it }
            val made = CloudServer.make(web, file)
            return PlaylistFollow.open(env, PlaylistRef(p.id, playlist.id, playlist.name), p.displayName, myName.trim().take(40), Invite.CLOUD, CloudServer.ready(web, Invite.CLOUD, made, link.trim()), cloudFile = made)
        }
        val at = server.trim().ifBlank { DEFAULT_NTFY }
        require(NtfyServer.valid(at)) { env.text("shared_ntfy_server_invalid") }
        return PlaylistFollow.open(env, PlaylistRef(p.id, playlist.id, playlist.name), p.displayName, myName.trim().take(40), Invite.NTFY, at)
    }

    val DEFAULT_NTFY: String = Notify.Kind.NTFY.fields.first { it.key == "server" }.default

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
    // Letting others follow it: turned on once with its own button, and then ticked for each link, which becomes a key.
    val group = if (ShareLink.canFollow(p, playlist)) PlaylistFollow.of(env.store.data, p.id, playlist.id) else null
    val follow = group?.takeIf { r.query["follow"] == "on" }
    val twins = all.filter(::on).map { it.twin }
    val invitation = follow?.let { PlaylistFollow.invitation(env, it) }.orEmpty()
    // Of a playlist whose changes are told: numbered and signed, and counted as sent once it is shared or copied.
    val message = LinkUpdates.of(env, p.id, playlist.id)?.let { LinkUpdates.prepare(env, it, tracks, twins) }
    val told = message?.let { h(toldScript(back, it)) }.orEmpty()
    val parts = message?.links(invitation) ?: ShareLink.parts(playlist.name, tracks, twins, invitation)
    val rows = parts.joinToString("") { b ->
        val label = if (parts.size > 1) "${playlist.name} (${b.part}/${b.parts})" else playlist.name
        linkRow(b.url, label, if (parts.size > 1) """<p class="muted">${th("web_part_of_songs", b.part, b.parts, b.first, b.last)}</p>""" else "", told)
    }
    // The songs make the link too long for a QR code: the invitation alone has room in one.
    val short = if (follow != null && parts.none { ShareLink.qrSvg(it.url) != null }) qrHtml(Invite.BASE + invitation) else ""
    return """$head${if (parts.first().total > parts.sumOf { it.included }) " ${th("web_up_to_songs_in_each", UniversalLink.MAX_TRACKS)}" else ""}</p>${choicesHtml(all, ::on, back, group, follow != null)}${if (group == null && ShareLink.canFollow(p, playlist)) followStartHtml(r, back) else ""}${tellChoice(p, playlist.id, back, kept(r.query))}$rows$short$SHARE_SCRIPT</details>"""
}

/** What is ticked on the card, as the end of its address: kept by what else is touched there. */
internal fun Web.kept(query: Map<String, String>): String =
    query.filterKeys { it == "chosen" || it == "follow" || it.startsWith("with_") }.entries.joinToString("") { (k, v) -> "&${q(k)}=${q(v)}" }

/** The buttons that share need the browser's own way to: without it they stay hidden. */
internal const val SHARE_SCRIPT = """<script>if(navigator.share)document.querySelectorAll(".share").forEach(function(b){b.style.display=""})</script>"""

/** A link ready to go: its address, the button to the apps of this phone or computer where the browser can, the one to the clipboard, and its QR code. */
private fun Web.linkRow(url: String, label: String, above: String, told: String = ""): String {
    val share = """<button type="button" class="share" style="display:none" data-text="${h(env.text("discover_link_message", label, url))}" onclick="${told}navigator.share({text:this.dataset.text}).catch(function(){})">${h(env.text("discover_link_share"))}</button>"""
    val copy = """<button type="button" class="secondary" onclick="${told}var i=this.closest('.row').querySelector('input');i.select();(navigator.clipboard?navigator.clipboard.writeText(i.value):Promise.reject()).catch(function(){document.execCommand('copy')});this.textContent='${th("setup_copied")}'">${h(env.text("discover_link_copy"))}</button>"""
    return """<div class="row" style="align-items:flex-start"><div style="flex:1 1 15em;min-width:0">$above<input type="text" readonly value="${h(url)}" aria-label="${th("web_the_link")}" onclick="this.select()"><div class="actions" style="margin-top:8px">$share $copy</div><p><a href="${h(url)}" target="_blank" rel="noopener">${th("web_open_it")}</a></p>${qrHtml(url)}</div></div>"""
}

/** The QR code of [url], shown when asked for; "" when it is too long for one. */
private fun qrHtml(url: String): String = ShareLink.qrSvg(url)?.let { "<details><summary>${th("web_show_qr")}</summary>$it</details>" }.orEmpty()

/** What can go as a link of its own from [t]: the song (or saved album, or followed artist), its album, its artist. A podcast cannot. */
private fun ones(t: Track): List<Track> = if (t.kind == Track.KIND_PODCAST || t.title.isBlank()) emptyList() else listOf(t) + UniversalLink.around(t)

/** The link beside a row of the playlist's page: to [shareOneCard] for it. */
internal fun Web.shareOneButton(t: Track, back: String): String =
    if (ones(t).isEmpty()) "" else """ · <a href="$back?one=${q(t.itemId ?: t.id)}#one" aria-label="${h(env.text("card_share"))}: ${h(t.title)}">${h(env.text("card_share"))}</a>"""

/** The links of the row asked for with "?one=": the song, its album and its artist, each opening on the service of whoever gets it. */
internal fun Web.shareOneCard(r: Web.Req, tracks: List<Track>): String {
    val t = r.query["one"]?.let { id -> tracks.firstOrNull { (it.itemId ?: it.id) == id } } ?: return ""
    val rows = ones(t).joinToString("") { one ->
        val what = env.text(when (one.kind) { Track.KIND_ALBUM -> "link_share_album"; Track.KIND_ARTIST -> "link_share_artist"; else -> "discover_link_share_song" }, one.title)
        linkRow(UniversalLink.buildTrack(one).url, one.toString(), "<p><b>${h(what)}</b></p>")
    }
    return if (rows.isEmpty()) "" else """<div class="card" id="one">$rows$SHARE_SCRIPT</div>"""
}

/**
 * What goes in the link, each touch making it anew: the services it opens the whole playlist on, with who can open it
 * there and, for one that others cannot, the button that lets them; and, once others can follow it ([group]), the
 * invitation, with the way to stop.
 */
private fun Web.choicesHtml(all: List<LinkTwins.Candidate>, on: (LinkTwins.Candidate) -> Boolean, back: String, group: SharedGroup?, follow: Boolean): String {
    if (all.isEmpty() && group == null) return ""
    val touch = "onchange=\"this.form.submit()\""
    val rows = all.joinToString("") { c ->
        val who = when (c.reach) {
            LinkTwins.Reach.EVERYONE -> env.text("link_twins_everyone")
            LinkTwins.Reach.LINK -> env.text("link_twins_by_link")
            LinkTwins.Reach.NOBODY -> env.text("link_twins_private")
            LinkTwins.Reach.UNKNOWN -> env.text("link_twins_unknown", c.twin.name)
        }
        """<label class="check"><input type="checkbox" name="with_${h(c.twin.service)}" value="1"${if (on(c)) " checked" else ""}${if (c.fits) "" else " disabled"} $touch> <span style="display:inline-flex;flex-wrap:wrap;align-items:center;gap:4px 10px;vertical-align:middle;max-width:calc(100% - 28px)">${logo(c.twin.service, 28)}<span style="flex:1 1 6em"><b>${h(c.twin.name)}</b><br><span class="muted">${h(who)}</span></span></span></label>""" +
            if (c.canOpen) """<p style="margin:0 0 8px"><button form="open_${h(c.twin.service)}" class="secondary">${h(env.text(if (c.byLinkOnly) "link_twins_make_by_link" else "link_twins_make_public", c.twin.name))}</button></p>""" else ""
    }
    // Forms do not nest: the one of each button above, which changes a playlist, comes after the one of the choice.
    val open = all.filter { it.canOpen }.joinToString("") { c ->
        """<form method="post" action="$back" id="open_${h(c.twin.service)}"><input type="hidden" name="action" value="openlink"><input type="hidden" name="with" value="${h(c.twin.service)}"></form>"""
    }
    val title = if (all.size == 1) env.text("link_twins_switch_one", all[0].twin.name) else env.text("link_twins_switch")
    val twins = if (all.isEmpty()) "" else """<p><b>${h(title)}</b><br><span class="muted">${h(env.text("link_twins_switch_desc"))}</span></p>$rows"""
    val invite = if (group == null) "" else """<div id="follow"><label class="check"><input type="checkbox" name="follow" $touch${if (follow) " checked" else ""}> <span><b>${h(env.text("follow_switch"))}</b><br><span class="muted">${h(env.text("follow_switch_desc"))}</span></span></label></div>"""
    val stop = if (group == null) "" else (if (follow) """<p class="err">${h(env.text("follow_key_note"))}</p>""" else "") +
        """<div class="actions" style="margin-bottom:16px">${Html.postButton(back, env.text("follow_stop"), "danger", mapOf("action" to "unfollow"), confirm = env.text("follow_stop_confirm"))}</div>"""
    return """<form method="get" action="$back#send"><input type="hidden" name="send" value="1"><input type="hidden" name="chosen" value="1">$twins$invite<noscript><p><button class="secondary">${th("web_update_the_link")}</button></p></noscript></form>$open$stop"""
}

/** "Let others follow it", before the first link: what it means, in the app's words and order, and the button that turns it on. */
private fun Web.followStartHtml(r: Web.Req, back: String): String {
    fun say(k: String, vararg a: Any) = h(env.text(k, *a))
    return """<details id="follow"${if (r.query["file"] != null) " open" else ""}><summary>${say("follow_switch")}</summary><p class="muted">${say("follow_switch_desc")}</p>
${listOf("follow_know_read", "follow_know_write", "follow_know_stop").joinToString("") { "<p>${say(it)}</p>" }}
<form method="post" action="$back"><input type="hidden" name="action" value="follow">
${followWays(r)}
<label for="fname">${say("follow_your_name")}</label><input type="text" id="fname" name="name" maxlength="40" aria-describedby="fnamed"><p class="muted" id="fnamed">${say("follow_your_name_desc")}</p>
<p><button class="secondary">${say("follow_start")}</button></p></form></details>"""
}

/** How the playlist reaches who follows it: the encrypted channel first, the user's cloud under "Other ways". */
private fun Web.followWays(r: Web.Req): String {
    val via = if (r.query["file"] != null) Invite.CLOUD else Invite.NTFY
    val host = NtfyServer.hostOf(ShareLink.DEFAULT_NTFY)
    val mine = com.xlollx.songport.shared.CloudWays.mine(env)
    return "<h3>${th("follow_via")}</h3>" + wayCard(via, Invite.NTFY, "lock", tx("shared_via_auto"), tx("shared_via_auto_desc", host),
        """<label for="fserver">${th("shared_ntfy_server")}</label><input type="url" id="fserver" name="server" value="${h(ShareLink.DEFAULT_NTFY)}"><p class="muted">${th("follow_know_ntfy", host)}</p>""") +
        otherWays(via != Invite.NTFY, if (!SharedServer.folders(this)) "" else wayCard(via, Invite.CLOUD, "cloud", tx("shared_via_cloud"), tx("shared_via_cloud_short"),
            cloudFields(r.query["file"] ?: mine?.first.orEmpty(), mine?.second.orEmpty()) + """<p class="muted">${th("follow_know_cloud")}</p>"""))
}

/** POST action=follow (others can follow the playlist from now on; its songs go out at once) and action=unfollow. */
internal fun Web.shareLinkFollow(r: Web.Req, p: MusicProvider, playlist: Playlist, back: String) {
    val on = r.form["action"] == "follow"
    // Only the file for now: the form comes back open on it, for its link.
    if (on && r.form["do"] == "cloudfile") return redirect(r.ex, "$back?send=1&" + runCatching { CloudServer.make(this, r.form["file"].orEmpty()) }
        .fold({ "ok=${q(tx("web_cloud_made", it))}&file=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}&file=${q(r.form["file"].orEmpty())}" }) + "#send")
    val file = r.form["file"].orEmpty().takeIf { r.form["via"] == Invite.CLOUD }.orEmpty()
    val res = runCatching {
        if (on) {
            require(ShareLink.canFollow(p, playlist)) { tx("web_no_such_playlist") }
            if (r.form["via"] == Invite.CLOUD) CloudServer.file(this, file)
            followRun(ShareLink.follow(this, p, playlist, r.form["name"].orEmpty(), r.form["server"].orEmpty(), file, r.form["fileLink"].orEmpty()))
        } else PlaylistFollow.of(env.store.data, p.id, playlist.id)?.let { SharedGroups.leave(env, it) }
        env.text(if (on) "follow_started" else "follow_stopped")
    }
    redirect(r.ex, "$back?send=1&" + (if (on && res.isSuccess) "follow=on&" else "") + res.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }) + "#send")
}

/** The playlist's songs to the channel, then the channel to the playlist. */
private fun Web.followRun(g: SharedGroup) = startSyncs(listOf(g.twinId, g.jobId).mapNotNull { env.store.job(it) })

/** POST and DELETE /services/{service}/playlists/{playlist}/follow. */
internal fun Web.apiFollow(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!(rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "follow" && (method == "POST" || method == "DELETE"))) return false
    val p = com.xlollx.songport.providers.Providers.byId(rest[1])?.takeIf { !it.requiresAuth || it.isConnected(env) } ?: return true.also { error(404, "No connected service with that id.") }
    if (method == "DELETE") {
        val g = PlaylistFollow.of(env.store.data, p.id, rest[3]) ?: return true.also { error(404, "Nobody can follow that playlist from here.") }
        runCatching { SharedGroups.leave(env, g) }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
        json(200, buildJsonObject { put("stopped", g.id) })
        return true
    }
    val b = body() ?: JsonObject(emptyMap())
    val g = runCatching {
        val pl = runBlocking { p.playlists(env) }.firstOrNull { it.id == rest[3] } ?: return true.also { error(404, "${p.label(env)} has no playlist \"${rest[3]}\".") }
        if (!ShareLink.canFollow(p, pl)) return true.also { error(400, "Only a playlist of your own, on a service Trackhop can write to, can be followed.") }
        ShareLink.follow(this, p, pl, b.text("name").orEmpty(), b.text("server").orEmpty(), b.text("file").orEmpty(), b.text("fileLink").orEmpty())
    }.getOrElse { return true.also { _ -> error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) } }
    followRun(g)
    json(201, buildJsonObject { put("id", g.id); put("server", g.folder); put("code", g.invite().code); put("syncId", g.twinId) })
    return true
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
    // One song of the playlist, by its id or its title, with its album and its artist: a link each.
    query["song"]?.let { ask ->
        val t = r.second.firstOrNull { it.id == ask || it.itemId == ask } ?: r.second.firstOrNull { it.title.equals(ask.trim(), ignoreCase = true) } ?: return true.also { error(404, "\"${r.first.name}\" has no song \"$ask\".") }
        json(200, buildJsonObject {
            put("name", r.first.name)
            put("links", JsonArray(ones(t).map { one ->
                val url = UniversalLink.buildTrack(one).url
                buildJsonObject { put("kind", one.kind.ifEmpty { "song" }); put("title", one.title); put("artist", if (one.kind == Track.KIND_ARTIST) "" else one.artistLine); put("url", url); put("qr", ShareLink.qrSvg(url)?.let { JsonPrimitive(it) } ?: JsonNull) }
            }))
        })
        return true
    }
    // Only when asked: a script made before 2.6.0 gets the link it always got.
    val with = query["with"]?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }.orEmpty().toSet()
    (with - "all" - LinkTwins.SITES.map { it.service }.toSet()).firstOrNull()?.let { return true.also { _ -> error(400, "with: all, or some of ${LinkTwins.SITES.joinToString(", ") { s -> s.service }}; not \"$it\".") } }
    val follow = if (query["follow"] in setOf("1", "true", "on")) PlaylistFollow.of(env.store.data, p.id, r.first.id) ?: return true.also { error(409, "Nobody can follow this playlist yet: POST …/follow first.") } else null
    val found = if (with.isEmpty()) emptyList() else runBlocking { LinkTwins.candidates(env, p.id, r.first.id) }
    fun on(c: LinkTwins.Candidate) = c.fits && ("all" in with || c.twin.service in with)
    json(200, buildJsonObject {
        put("name", r.first.name)
        if (with.isNotEmpty()) put("playlists", JsonArray(found.map { c ->
            buildJsonObject { put("service", c.twin.service); put("name", c.name); put("url", c.twin.url); put("opens", ShareLink.word(c.reach)); put("inLink", on(c)) }
        }))
        put("links", JsonArray(ShareLink.parts(r.first.name, r.second, found.filter(::on).map { it.twin }, follow?.let { PlaylistFollow.invitation(env, it) }.orEmpty()).map { b ->
            buildJsonObject { put("url", b.url); put("part", b.part); put("parts", b.parts); put("first", b.first); put("last", b.last); put("songs", b.included); put("total", b.total); put("qr", ShareLink.qrSvg(b.url)?.let { JsonPrimitive(it) } ?: JsonNull) }
        }))
    })
    return true
}
