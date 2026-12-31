package com.xlollx.songport.server

import com.xlollx.songport.chat.ChatToGroup
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.CloudWays
import com.xlollx.songport.shared.GroupState
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NtfyServer
import com.xlollx.songport.shared.NtfyTransport
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import com.xlollx.songport.sync.ServerLocks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Tools › Shared playlists, as the app's screen (ui/SharedScreen.kt): the groups with Create and Join, the two forms,
 * a group's page (sync now, the invite with its code to scan, the chat that feeds it, members and roles, how one
 * follows, who changed what, where the group meets, leaving). Plain forms: a script only spares a tap.
 */
internal object SharedPages {
    const val HOME = "/tools/shared"
    /** How many actions of the log the page lists, as the app. */
    const val MAX_LOG = 200

    private class Look(val at: Long, val problem: String?)
    private val looks = ConcurrentHashMap<String, Look>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The group as it is now, and why it cannot be reached (null: it was). What is known here is shown when the others'
     * side takes longer than [WAIT_MS]; a page opened again within [AGAIN_MS] does not ask again.
     */
    fun look(env: ServerEnv, group: SharedGroup): Pair<GroupState, String?> {
        val key = "${env.dataDir}|${group.id}"
        val known = SharedGroups.load(env, group.id)
        looks[key]?.takeIf { System.currentTimeMillis() - it.at < AGAIN_MS }?.let { return known to it.problem }
        val read = scope.async(Texts.going()) {
            runCatching { SharedGroups.refresh(env, group) }.also { looks[key] = Look(System.currentTimeMillis(), it.exceptionOrNull()?.let { e -> e.message ?: tx("web_error") }) }
        }
        val r = runBlocking { withTimeoutOrNull(WAIT_MS) { read.await() } } ?: return known to null
        return r.fold({ it to null }, { known to (it.message ?: tx("web_error")) })
    }
    fun lookAgain(env: ServerEnv, group: SharedGroup) { looks.remove("${env.dataDir}|${group.id}") }

    private const val WAIT_MS = 5_000L
    private const val AGAIN_MS = 20_000L

    fun icon(transport: String) = SettingsRows.icon(when (transport) { Invite.NTFY -> "lock"; Invite.SERVER -> "dns"; Invite.CLOUD, Invite.DAV -> "cloud"; else -> "folder" })
    fun label(transport: String) = tx(when (transport) { Invite.NTFY -> "shared_via_ntfy"; Invite.SERVER -> "shared_server_label"; Invite.CLOUD -> "shared_via_cloud"; Invite.DAV -> "shared_via_dav"; else -> "shared_folder" })

    /** The group's code, in the pieces it is read out in. */
    fun code(code: String, follow: Boolean = false): String =
        """<div class="gcode" role="group" aria-label="${th(if (follow) "follow_code" else "shared_code", code)}"><small>${th(if (follow) "follow_code_label" else "shared_code_label")}</small><span>${code.split('-').joinToString(" ") { "<b>${h(it)}</b>" }}</span></div>"""

    /** An encrypted channel's invite, or a mailbox's, is the key: said where it is made, shown and opened. */
    fun secret(name: String, alarm: Boolean = true): String = """<p class="gkey${if (alarm) " err" else ""}">${SettingsRows.icon("lock")}<span>${th(name)}</span></p>"""

    const val CSS = """
.via{border:1px solid var(--line);border-radius:20px;margin:8px 0;background:var(--surface-2);overflow:hidden}
.via>label{display:flex;gap:12px;align-items:center;min-height:56px;margin:0;padding:10px 12px;font-weight:400;cursor:pointer}
.via>label>.mi{flex:none;width:40px!important;height:40px!important;box-sizing:border-box;padding:9px;border-radius:50%;background:var(--surface);color:var(--link)}
.via>label>span{flex:1;min-width:0}.via>label b{display:block;font-size:15px}.via>label small{display:block;font-size:13px;line-height:1.4;color:var(--ink-3)}
.via>label>input{order:9;flex:none;width:20px;height:20px;margin:0}
.via>.via-b{padding:0 12px 12px}
@supports selector(:has(*)){.via:not(:has(>label>input:checked))>.via-b{display:none}.via:has(>label>input:checked){box-shadow:inset 0 0 0 2px var(--accent);border-color:transparent}.via:has(>label>input:checked)>label>.mi{background:var(--sel-flat,var(--accent));color:var(--sel-ink,var(--accent-ink))}.opens:not(:has(>label>input:checked))>div{display:none}}
.ways>summary{min-height:56px;box-sizing:border-box;padding:8px 12px}.ways>summary>small{display:block;font-size:13px;line-height:1.4;color:var(--ink-3);font-weight:400}.ways[open]>summary>small{display:none}
.via>label:focus-within{outline:3px solid var(--link);outline-offset:-3px;border-radius:20px}
.gkey{display:flex;gap:8px;align-items:flex-start;margin:8px 0;font-size:14px;line-height:1.45}.gkey>.mi{flex:none;width:18px!important;height:18px!important;margin-top:1px}
.gcode{margin:12px 0}.gcode>small{display:block;font-size:12px;color:var(--ink-3)}.gcode>span{display:flex;flex-wrap:wrap;gap:4px 10px;margin-top:4px}
.gcode b{padding:2px 8px;border-radius:8px;background:var(--accent-2);color:var(--accent-2-ink);font:600 16px/1.6 ui-monospace,Menlo,Consolas,monospace;letter-spacing:1px;white-space:nowrap}
.ginv{text-align:center;padding:10px 16px}.ginv .gkey{text-align:start}.ginv>.qr{display:inline-block;padding:0;border-radius:16px;overflow:hidden;background:#fff;line-height:0;margin:8px 0}.ginv>.qr{max-width:100%}.ginv>.qr svg{width:200px;max-width:100%;height:auto}.ginv .gcode{display:inline-block;text-align:start}
.ginv textarea{font-size:13px;color:var(--ink-3);resize:none}.ginv .actions{justify-content:center;margin-top:8px}
.grp{display:flex;gap:16px;align-items:center;color:var(--ink);text-decoration:none}.grp>.mi,.gpt>.mi{flex:none;width:40px!important;height:40px!important;box-sizing:border-box;padding:9px;border-radius:50%;background:var(--sel-flat,var(--accent-2));color:var(--sel-ink,var(--accent-2-ink))}
.grp>span{flex:1;min-width:0}.grp b{display:block;font-size:16px;line-height:1.4}.grp small{display:block;font-size:14px;line-height:1.45;color:var(--ink-3)}.grp .badge{margin:4px 6px 4px 0}
.badge.mine{background:var(--accent-2);color:var(--accent-2-ink);font-weight:600}.badge.bad{color:var(--err)}
.gpt{display:flex;gap:16px;align-items:center;max-width:460px;margin:0 auto 14px;text-align:start;font-size:14px;line-height:1.45}
.gempty{text-align:center;padding:16px 0}.gempty>.mi{display:block;width:96px!important;height:96px!important;box-sizing:border-box;margin:0 auto 20px;padding:24px;border-radius:50%;background:var(--accent-2);color:var(--accent-2-ink)}.gempty h2{margin:0 0 20px;font-size:22px}
.gline{display:flex;gap:16px;align-items:center;min-height:56px;box-sizing:border-box;padding:8px 16px}.gline>.mi{flex:none;width:40px!important;height:40px!important;box-sizing:border-box;padding:10px;border-radius:50%;background:var(--sel-flat,var(--accent-2));color:var(--sel-ink,var(--accent-2-ink))}
.gline>span{flex:1;min-width:0;overflow-wrap:anywhere}.gline b{display:block;font-weight:500;font-size:16px}.gline small{display:block;font-size:13px;line-height:1.4;color:var(--ink-3)}.gline form{flex:none;max-width:50%}
.glog{list-style:none;margin:0;padding:0}.glog li{margin:0;padding:8px 16px!important;font-size:14px;line-height:1.45}.glog ul{list-style:none;margin:0 0 6px;padding:0}.glog li li{padding:2px 0!important}.glog p{margin:4px 0}.glog small{display:block;font-size:12px;color:var(--ink-3)}
@media (max-width:599px){.gbtn>.button{flex:1 1 auto;text-align:center}.gempty .button{display:block;margin:0 0 8px;padding:13px 18px}.gline{flex-wrap:wrap}.ginv .actions>*{flex:1 1 auto;min-height:48px}}
@media (max-width:260px){.via>label{padding:10px 8px;gap:6px}.via>.via-b{padding:0 8px 10px}.via>label b{font-size:14px}.via label.check{font-size:13px!important}.via>label>.mi,.grp>.mi,.gline>.mi,.gpt>.mi{display:none!important}.gline>span,.gline form{flex:1 1 100%;max-width:100%}.ginv{padding:10px 8px}.set-r>.mi{display:none!important}.pin{flex-wrap:wrap!important}.pin>*{flex:1 1 100%!important}}
"""
}

/** What a form of a group has to say about its ntfy server's sign-in: the app's switch, and the fields it opens. */
private fun signInFields(on: Boolean): String =
    """<div class="opens"><label class="check"><input type="checkbox" name="signin"${if (on) " checked" else ""}> <span>${th("shared_ntfy_signin")}</span></label><div><p class="muted">${th("web_shared_signin_desc")}</p>
<label for="g-token">${th("shared_ntfy_token")}</label><input type="password" id="g-token" name="token" autocomplete="off" spellcheck="false" maxlength="512">
<label for="g-user">${th("login_user")}</label><input type="text" id="g-user" name="user" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="200">
<label for="g-pass">${th("login_password")}</label><input type="password" id="g-pass" name="password" autocomplete="off" maxlength="200"></div></div>"""

private fun Web.folderField(value: String): String =
    """<label for="g-folder">${th("web_shared_folder_path")}</label><input type="text" id="g-folder" name="folder" value="${h(value)}" autocapitalize="none" spellcheck="false" placeholder="${if (edition == Html.Edition.DESKTOP) "" else "/shared"}"><p class="muted">${th(if (edition == Html.Edition.DESKTOP) "web_shared_folder_desktop" else "web_shared_folder_server")}</p>"""

/** Sends the form again when the service changes, so its playlists are the ones listed. Without a script the button does it. */
private const val AGAIN = """onchange="var i=document.createElement('input');i.type='hidden';i.name='do';i.value='service';this.form.appendChild(i);this.form.submit()""""

private fun serviceSelect(web: Web, chosen: String, listed: List<com.xlollx.songport.providers.MusicProvider>, again: Boolean): String =
    """<label for="g-service">${th("shared_service")}</label><select id="g-service" name="service"${if (again) " $AGAIN" else ""}>${listed.joinToString("") { """<option value="${h(it.id)}"${if (it.id == chosen) " selected" else ""}>${h(it.label(web.env))}</option>""" }}</select>"""

internal fun Web.sharedPage(r: Web.Req, rest: List<String>) {
    when {
        rest.isEmpty() -> sharedHome(r)
        rest == listOf("new") -> sharedNew(r)
        rest == listOf("join") -> sharedJoin(r)
        else -> {
            val g = SharedServer.groups(env).firstOrNull { it.id == rest[0] } ?: return send(r.ex, 404, errorPage(404))
            when {
                rest.size == 1 -> sharedGroup(r, g)
                rest.size == 2 && rest[1] == "chat" -> sharedChat(r, g)
                else -> send(r.ex, 404, errorPage(404))
            }
        }
    }
}

private fun Web.sharedHome(r: Web.Req) {
    val home = SharedPages.HOME
    if (r.method == "POST") {
        val res = runCatching {
            val g = r.form["group"]?.let { id -> SharedServer.groups(env).firstOrNull { it.id == id } ?: throw IllegalArgumentException(tx("web_not_in_that_group")) }
            when (r.form["action"]) {
                "leave" -> { SharedGroups.leave(env, g ?: throw IllegalArgumentException(tx("web_not_in_that_group"))); tx("web_left_your_playlist_stays_as_it", g.name) }
                "run" -> { syncGroup(g ?: throw IllegalArgumentException(tx("web_not_in_that_group"))); tx("web_syncing_2", g.name) }
                else -> SharedServer.join(this, SharedServer.Joining.of(r.form)).let { syncGroup(it, joined = true); tx("web_joined_its_songs_are_coming", it.name) }
            }
        }
        return redirect(r.ex, "$home?" + res.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    }
    val groups = SharedServer.groups(env)
    val create = """<a class="button" href="$home/new">${th("shared_create")}</a>"""
    val join = """<a class="button secondary" href="$home/join">${th("shared_join")}</a>"""
    val body = StringBuilder(notice(r))
    if (groups.isEmpty()) {
        fun point(icon: String, name: String) = """<div class="gpt">${SettingsRows.icon(icon)}<span>${th(name)}</span></div>"""
        body.append("""<div class="gempty">${SettingsRows.icon("people")}<h2>${th("shared_empty_title")}</h2>${point("list", "shared_empty_copy")}${point("sync", "shared_empty_meet")}${point("link", "shared_empty_invite")}<p class="gbtn">$create $join</p></div>""")
        return send(r.ex, 200, page(tx("shared_title"), body.toString()))
    }
    body.append("""<p class="actions gbtn">$create $join</p>""")
    for (g in groups) {
        val s = runCatching { SharedGroups.load(env, g.id) }.getOrNull()
        val members = s?.let { SharedGroups.members(g, it).count { m -> !m.left } }
        body.append("""<div class="card"><a class="grp" href="$home/${h(g.id)}">${SharedPages.icon(g.transport)}<span><b>${h(g.name)}</b>${groupPills(g, s)}<small>${h(listOfNotNull(SharedPages.label(g.transport), members?.takeIf { !g.follow }?.let { tp("shared_members_n", it, it) }, lastRun(g)).joinToString(" · "))}</small></span></a></div>""")
    }
    body.append("""<details class="card"><summary>${th("shared_how")}</summary><p>${th("shared_intro")}</p></details>""")
    send(r.ex, 200, page(tx("shared_title"), body.toString()))
}

/** The sync that takes the playlist into the group, and the one that brings the group's songs here. */
private fun Web.groupJobs(g: SharedGroup) = env.store.data.jobs.filter { SharedGroups.sharedSide(it) == g.id }

/** Both, one after the other: this playlist's songs go out first, but where the playlist was just made to be filled ([joined]). */
internal fun Web.syncGroup(g: SharedGroup, joined: Boolean = false) =
    runner.startInOrder((if (joined) listOf(g.jobId, g.twinId) else listOf(g.twinId, g.jobId)).mapNotNull { env.store.job(it) })

private fun Web.lastRun(g: SharedGroup): String =
    groupJobs(g).maxOfOrNull { it.lastRunEpoch }?.takeIf { it > 0 }?.let { tx("web_last_run_2", Html.date(it)) } ?: tx("last_run_never")

private fun Web.groupPills(g: SharedGroup, s: GroupState?): String {
    val curator = s?.let { SharedGroups.role(g, it) == SharedGroups.Role.CURATOR }
    val failed = groupJobs(g).any { j -> env.store.data.reports.firstOrNull { it.id == j.lastReportId }?.ok == false }
    return (if (curator == null) "" else """<span class="badge${if (curator) " mine" else ""}">${th(if (g.follow) (if (curator) "follow_pill_mine" else "follow_pill_other") else if (curator) "shared_role_curator" else "shared_role_follower")}</span>""") +
        if (failed) """<span class="badge bad">${th("pill_error")}</span>""" else ""
}

// ------------------------------------------------------------------ a new group

private fun Web.sharedNew(r: Web.Req) {
    val here = "${SharedPages.HOME}/new"
    val services = SharedServer.services(this).filter { it.canRemoveTracks }
    // Shared from one of the user's playlists: it comes in the address, as the app's "Share with a group".
    val f = if (r.method == "POST") r.form else r.query
    var error = f["err"]
    var made = f["made"].orEmpty()
    // Step 1 of the cloud's way: the file is made, so that the user can share it and come back with its link.
    val file = if (r.method == "POST" && f["do"] == "cloudfile") runCatching { CloudServer.make(this, f["file"].orEmpty()) }.onFailure { error = it.message ?: tx("web_error") }.getOrNull() else null
    if (r.method == "POST" && f["do"] != "service" && f["do"] != "cloudfile") {
        val asked = SharedServer.Creating.of(f)
        val res = runCatching { SharedServer.create(this, asked) }
        res.onSuccess { g -> syncGroup(g); return redirect(r.ex, "${SharedPages.HOME}/${g.id}?ok=${q(tx("shared_created"))}") }
        error = res.exceptionOrNull()!!.message ?: tx("web_error")
        // Made before the group could not be: used again, not made twice.
        made = asked.made?.let { "${it.provider}|${it.playlistId}|${it.playlistName}" } ?: made
    }
    val service = f["service"]?.takeIf { id -> services.any { it.id == id } } ?: services.firstOrNull()?.id.orEmpty()
    val lists = if (service.isEmpty()) Result.success(emptyList()) else runCatching { runBlocking { Providers.byId(service)!!.playlists(env) }.filter { it.ownedByMe } }
    val p = Providers.byId(service)
    val chosen = made.split('|').takeIf { it.size >= 3 && it[0] == service }?.get(1) ?: f["playlist"].orEmpty().takeIf { r.method != "POST" || f["was"] == service }.orEmpty()
    val via = f["via"].orEmpty().ifEmpty { Invite.NTFY }
    val own = ServerLocks.config(env)?.address
    fun way(key: String, icon: String, title: String, about: String, inside: String) = wayCard(via, key, icon, title, about, inside)
    val body = StringBuilder()
    error?.let { body.append("""<div class="card err" role="alert">${h(it)}</div>""") }
    file?.let { body.append("""<p class="ok" role="status">${th("web_cloud_made", it)}</p>""") }
    if (services.isEmpty()) body.append("""<div class="card err">${th("shared_no_services")} <a href="/connectors">${th("discover_wrapped_services")}</a></div>""")
    val server = f["server"].orEmpty().ifBlank { SharedServer.NTFY }
    val other = f["other"] == "on"
    body.append("""<form method="post" action="$here" class="card"><input type="hidden" name="was" value="${h(service)}">${if (made.isEmpty()) "" else """<input type="hidden" name="made" value="${h(made)}">"""}
<label for="g-name">${th("shared_name")}</label><input type="text" id="g-name" name="group" maxlength="${Invite.MAX_NAME}" value="${h(f["group"])}" required>
<label for="g-me">${th("shared_your_name")}</label><input type="text" id="g-me" name="name" maxlength="40" value="${h(f["name"])}" required>
${serviceSelect(this, service, services, true)}<noscript><p><button class="secondary" name="do" value="service" formnovalidate>${th("diy_next")}</button></p></noscript>
<label for="g-list">${th("shared_playlist")}</label><select id="g-list" name="playlist" data-find required>""")
    val all = lists.getOrDefault(emptyList())
    if (chosen.isEmpty() || p?.canCreatePlaylists != true) body.append("""<option value="">${th("editor_choose_playlist")}</option>""")
    if (p?.canCreatePlaylists == true) body.append("""<option value="${SharedServer.NEW}"${if (chosen == SharedServer.NEW) " selected" else ""}>${th("shared_new_playlist")}</option>""")
    // The one just made may not be in the service's list yet.
    if (made.isNotEmpty() && all.none { it.id == chosen }) made.split('|', limit = 3).let { m -> if (m.size == 3 && m[0] == service) body.append("""<option value="${h(m[1])}" selected>${h(m[2])}</option>""") }
    for (l in all) body.append("""<option value="${h(l.id)}"${if (l.id == chosen) " selected" else ""}>${h(l.name)}</option>""")
    body.append("</select>")
    lists.exceptionOrNull()?.let { body.append("""<p class="err">${h(it.message ?: tx("web_error"))}</p>""") }
    body.append("""<h3 style="margin-top:20px">${th("shared_via")}</h3>""")
    body.append(way(Invite.NTFY, "lock", tx("shared_via_auto"), tx("shared_via_auto_desc", NtfyServer.hostOf(if (other && NtfyServer.valid(server)) server else SharedServer.NTFY)),
        SharedPages.secret("shared_invite_secret", alarm = false) + """<div class="opens"><label class="check"><input type="checkbox" name="other"${if (other) " checked" else ""}> <span>${th("shared_ntfy_other")}</span></label><div><label for="g-server">${th("shared_ntfy_server")}</label><input type="url" id="g-server" name="server" value="${h(server)}" maxlength="200">${signInFields(f["signin"] == "on")}</div></div>"""))
    val others = StringBuilder()
    val mine = CloudWays.mine(env)
    if (SharedServer.folders(this)) others.append(way(Invite.CLOUD, "cloud", tx("shared_via_cloud"), tx("shared_via_cloud_short"),
        cloudFields(file ?: f["file"] ?: mine?.first.orEmpty(), f["fileLink"] ?: mine?.second.orEmpty()) + """<p class="muted">${th("shared_cloud_who")}</p>"""))
    others.append(way(Invite.DAV, "folder", tx("shared_via_dav"), tx("shared_via_dav_short"), davFields(f["folderLink"].orEmpty())))
    if (SharedServer.folders(this)) others.append(way(Invite.FOLDER, "folder", tx("shared_folder"), tx("shared_via_folder_short"), folderField(f["folder"].orEmpty())))
    if (own != null) others.append(way(Invite.SERVER, "dns", tx("shared_via_server"), tx("shared_via_server_short", NtfyServer.hostOf(own)), """<p class="muted">${th("shared_via_server_desc", NtfyServer.hostOf(own))}</p>""" + SharedPages.secret("shared_invite_secret")))
    body.append(otherWays(via != Invite.NTFY, others.toString()))
    body.append("""<p class="pin"><button>${th("shared_create")}</button>${PhoneLook.cancel(SharedPages.HOME)}</p></form>""")
    send(r.ex, if (r.method == "POST" && error != null) 400 else 200, page(tx("shared_create"), body.toString(), back = SharedPages.HOME))
}

// ------------------------------------------------------------------ joining

private fun Web.sharedJoin(r: Web.Req) {
    val here = "${SharedPages.HOME}/join"
    val f = if (r.method == "POST") r.form else emptyMap()
    val link = f["link"].orEmpty().trim()
    val invite = Invite.parse(link)
    var error: String? = null
    val rekey = invite?.let { SharedGroups.rekeyed(env, it) }
    val move = invite?.let { SharedGroups.moved(env, it) }
    if (r.method == "POST" && f["do"] == "join" && invite != null) {
        val res = runCatching {
            when {
                rekey != null -> SharedGroups.takeKey(env, rekey, invite) to tx("shared_key_updated", rekey.name)
                move != null -> SharedGroups.takeServer(env, move, invite, SharedServer.auth(f)) to tx("shared_server_updated", move.name)
                else -> SharedServer.join(this, SharedServer.Joining.of(f)).let { it to tx(if (it.follow) "follow_joined" else "web_joined_its_songs_are_coming", it.name) }
            }
        }
        res.onSuccess { (g, said) -> SharedPages.lookAgain(env, g); syncGroup(g, joined = true); return redirect(r.ex, "${SharedPages.HOME}/${g.id}?ok=${q(said)}") }
        error = res.exceptionOrNull()!!.message ?: tx("web_error")
    }
    val body = StringBuilder()
    val services = SharedServer.services(this)
    if (link.isNotEmpty() && invite == null) error = tx("shared_link_invalid")
    if (invite?.collection == true) error = tx("web_that_is_a_collections_invite_join")
    error?.let { body.append("""<div class="card err" role="alert">${h(it)}</div>""") }
    val ready = invite != null && !invite.collection
    // Pasted: read at once, as the app does; the button is there for everything else.
    body.append("""<form method="post" action="$here" class="card"><label for="g-link">${th("shared_link")}</label><input type="url" id="g-link" name="link" value="${h(link)}" placeholder="https://trackhop.org/join#…" required${if (ready) " readonly" else " onpaste=\"var f=this.form;setTimeout(function(){if(f.checkValidity())f.submit()},0)\""}><p class="muted">${th(if (!ready) "shared_link_hint" else if (invite!!.follow) "follow_code_check" else "shared_code_check")}</p>""")
    if (!ready) body.append("""<p class="pin"><button>${th("diy_next")}</button>${PhoneLook.cancel(SharedPages.HOME)}</p>""")
    else {
        invite!!
        val where = if (invite.transport == Invite.FOLDER) invite.folderName else SharedGroups.placeOf(invite.transport, invite.server)
        body.append("""<div class="grp">${SharedPages.icon(invite.transport)}<span><b>${h(invite.name)}</b><small>${h(listOf(SharedPages.label(invite.transport), where).filter { it.isNotBlank() }.joinToString(" · "))}</small></span></div>${SharedPages.code(invite.code, invite.follow)}""")
        if (invite.transport != Invite.FOLDER) body.append(SharedPages.secret(if (invite.follow) "follow_key_note" else "shared_join_secret", alarm = !invite.follow))
        when {
            rekey != null -> body.append("<p>${th("shared_key_new_invite", rekey.name)}</p>")
            move != null -> body.append("<p>${th("shared_server_new_invite", move.name, NtfyServer.hostOf(invite.server))}</p>")
            else -> {
                if (services.isEmpty()) body.append("""<p class="err">${th("shared_no_services")}</p>""")
                if (invite.follow) body.append("<p>${th("follow_join_hint")}</p>")
                else body.append("""<label for="g-me">${th("shared_your_name")}</label><input type="text" id="g-me" name="name" maxlength="40" value="${h(f["name"])}" placeholder="${th("web_how_the_others_will_see_you")}" required>""")
                body.append(serviceSelect(this, f["service"].orEmpty(), services, false))
                if (!invite.follow) body.append("""<p class="muted">${th("shared_new_playlist")}</p>""")
                // A cloud's file takes nothing from who reads it: a name would go nowhere.
                else if (invite.transport != Invite.CLOUD) body.append("""<label for="g-me">${th("follow_your_name")}</label><input type="text" id="g-me" name="name" maxlength="40" value="${h(f["name"])}"><p class="muted">${th("follow_join_name_desc")}</p>""")
                if (invite.transport == Invite.FOLDER) body.append(if (SharedServer.folders(this)) folderField(f["folder"].orEmpty()) else """<p class="err">${h(SharedServer.noFolders(this))}</p>""")
            }
        }
        if (invite.transport == Invite.NTFY && invite.signIn && rekey == null) body.append(signInFields(true))
        body.append("""<p class="pin"><button name="do" value="join">${th(if (invite.follow) "follow_join_title" else "shared_join")}</button>${PhoneLook.cancel(SharedPages.HOME)}</p>""")
    }
    body.append("</form>")
    send(r.ex, if (error != null) 400 else 200, page(tx("shared_join"), body.toString(), back = SharedPages.HOME))
}

// ------------------------------------------------------------------ a group

private fun Web.sharedGroup(r: Web.Req, g: SharedGroup) {
    val here = "${SharedPages.HOME}/${g.id}"
    if (r.method == "POST") {
        val f = r.form
        var at = ""
        // Its own file made, to be shared: the row stays open on it, for the link.
        if (f["do"] == "cloudmake") return redirect(r.ex, here + runCatching { CloudServer.make(this, f["file"].orEmpty()) }
            .fold({ "?ok=${q(tx("web_cloud_made", it))}&file=${q(it)}" }, { "?err=${q(it.message ?: tx("web_error"))}&file=${q(f["file"].orEmpty())}" }) + "#row-cloud")
        val res = runCatching {
            when (f["do"]) {
                "run" -> { syncGroup(g); tx("running") }
                "role" -> { at = "members"; SharedGroups.setCurator(env, g, f["member"].orEmpty(), f["curator"] == "1"); "" }
                "mode" -> { at = "mode"; SharedGroups.setKeepMine(env, g, f["mode"] == "keep"); "" }
                "signin" -> { at = "row-signin"; SharedGroups.setNtfyAuth(env, g, SharedServer.auth(f)); tx("web_saved", tx("shared_ntfy_signin_change")) }
                "move" -> {
                    at = "row-server"
                    val server = f["server"].orEmpty().trim()
                    require(NtfyServer.valid(server)) { tx("shared_ntfy_server_invalid") }
                    internalAddressProblem(server)?.let { throw IllegalArgumentException(it) }
                    SharedGroups.moveNtfy(env, g, server, SharedServer.auth(f)); tx("shared_server_updated", g.name)
                }
                "key" -> { SharedGroups.newKey(env, g); tx("shared_key_updated", g.name) }
                "folder" -> { at = "row-folder"; SharedServer.moveFolder(this, g, f["folder"].orEmpty()); tx("web_saved", tx("shared_folder")) }
                "cloud" -> { at = "row-cloud"; SharedServer.setFile(this, g, f["file"].orEmpty(), f["fileLink"].orEmpty()); syncGroup(g); tx("web_saved", tx("shared_cloud_mine")) }
                "friend" -> { at = "members"; SharedServer.addFriend(this, g, f["fileLink"].orEmpty()); tx("web_saved", tx("shared_cloud_friend")) }
                "leave" -> { SharedGroups.leave(env, g); return redirect(r.ex, "${SharedPages.HOME}?ok=${q(if (g.follow && g.createdHere) tx("follow_stopped") else tx("web_left_your_playlist_stays_as_it", g.name))}") }
                else -> ""
            }
        }
        SharedPages.lookAgain(env, g)
        val said = res.fold({ if (it.isEmpty()) "" else "?ok=${q(it)}" }, { "?err=${q(it.message ?: tx("web_error"))}" })
        return redirect(r.ex, here + said + if (at.isEmpty()) "" else "#$at")
    }
    val (state, problem) = SharedPages.look(env, g)
    // It may have moved to another server meanwhile.
    val group = SharedGroups.group(env, g.id) ?: g
    val members = SharedGroups.members(group, state)
    val names = members.associate { it.id to it.name.ifBlank { tx("shared_someone") } }
    val curator = SharedGroups.role(group, state) == SharedGroups.Role.CURATOR
    val body = StringBuilder(notice(r))
    problem?.let { body.append("""<div class="card err" role="alert">${h(it)}</div>""") }
    // Changes of this member that the ntfy server would not take today: kept here, and when they go.
    NtfyTransport.waitsUntil(env, group)?.let { until ->
        body.append("""<p class="warn">${if (until > System.currentTimeMillis()) th("shared_waits_until", group.folderName, Html.date(until)) else th("shared_waits_next", group.folderName)}</p>""")
    }
    // A curator with no file of their own: what they add would stay here.
    if (group.transport == Invite.CLOUD && curator && group.cloudFile.isBlank()) body.append("""<p class="warn">${th("shared_cloud_mine_needed")}</p>""")
    // The creator's last word: on an own server the mailbox is gone too, and the sync says that.
    if (group.follow && !group.createdHere && members.any { it.creator && it.left }) body.append("""<p class="warn">${th("follow_ended")}</p>""")
    val count = members.count { !it.left }
    body.append("""<div class="card"><div class="grp">${SharedPages.icon(group.transport)}<span><b>${h(listOf(SharedPages.label(group.transport), group.folderName).filter { it.isNotBlank() }.joinToString(" · "))}</b>${groupPills(group, state)}${if (group.follow) "" else """<span class="badge">${thp("shared_members_n", count, count)}</span>"""}<small>${h(lastRun(group))}</small></span></div><p>${Html.postButton(here, tx("shared_sync_now"), "secondary", mapOf("do" to "run"))}</p></div>""")

    // The invite: a code for a phone's camera, the group's code to compare, and the same link to send.
    val open = group.transport == Invite.FOLDER
    val invite = SharedTransports.invite(env, group)
    val link = invite.link()
    // A playlist to follow is passed on by whoever shares it.
    if (!group.follow || group.createdHere) body.append(SettingsRows.section(tx(if (group.follow) "shared_link" else "shared_invite"), listOf("""<div class="ginv">${if (open) """<p class="muted">${th("shared_invite_desc")}</p>""" else SharedPages.secret(if (group.follow) "follow_key_note" else "shared_invite_secret")}${ShareLink.qrSvg(link, 200)?.let { """<div class="qr">$it</div><br>""" }.orEmpty()}${SharedPages.code(invite.code, group.follow)}
<textarea id="g-invite" rows="3" readonly onclick="this.select()" aria-label="${th("shared_link")}">${h(link)}</textarea>
<div class="actions"><button type="button" id="g-share" hidden>${th("shared_share_link")}</button> <button type="button" class="secondary" data-done="${th("setup_copied")}" onclick="var b=this,t=document.getElementById('g-invite');t.select();(navigator.clipboard?navigator.clipboard.writeText(t.value):Promise.reject()).catch(function(){document.execCommand('copy')}).then(function(){b.textContent=b.dataset.done})">${th("setup_copy")}</button></div>
<script>(function(){var b=document.getElementById('g-share');if(!navigator.share)return;b.hidden=false;b.onclick=function(){navigator.share({text:document.getElementById('g-invite').value}).catch(function(){})}})()</script></div>"""), 1))

    // A curator's: what is written in a Telegram chat goes to their playlist of the group, and from there to everybody.
    if (curator && env.may(Permissions.API) && ChatToGroup.playlist(env, group) != null) {
        val chats = ChatToGroup.chats(env, group)
        body.append(SettingsRows.section(tx("chat_label"), listOf(SettingsRows.link("$here/chat", "chat", tx("chat_group_row"), if (chats.isEmpty()) tx("chat_group_row_desc") else chats.joinToString(", ") { MusicChats.name(env, it) })), 4))
    }

    if (group.follow) {
        val named = members.filter { !it.me && !it.left && it.name.isNotBlank() }
        if (group.createdHere) body.append(SettingsRows.section(tx("follow_who"), listOf("""<p class="muted" style="margin:6px 16px">${th("follow_who_desc")}</p>""") +
            if (named.isEmpty()) listOf("""<p style="margin:10px 16px">${th("follow_who_none")}</p>""") else named.map { """<div class="gline">${SettingsRows.icon("person")}<span><b>${h(it.name)}</b><small>${h(it.service)}</small></span></div>""" }, 2))
    } else body.append("""<div id="members"></div>""" + SettingsRows.section(tx("shared_members"), listOf("""<p class="muted" style="margin:6px 16px">${th("shared_roles_desc")}</p>""") + members.map { m ->
        val role = tx(when { m.left -> "shared_left"; m.curator -> "shared_role_curator"; else -> "shared_role_follower" })
        val about = listOfNotNull(role, tx("shared_you").takeIf { m.me }, tx("shared_creator").takeIf { m.creator }, m.service.takeIf { it.isNotBlank() }).joinToString(" · ")
        val change = if (group.createdHere && !m.left && (!m.me || members.count { it.curator } > 1))
            Html.postButton(here, tx(if (m.curator) "shared_unmake_curator" else "shared_make_curator"), "secondary", mapOf("do" to "role", "member" to m.id, "curator" to if (m.curator) "0" else "1")) else ""
        """<div class="gline">${SettingsRows.icon(if (m.curator && !m.left) "star" else "person")}<span><b>${h(names[m.id])}</b><small>${h(about)}</small></span>$change</div>"""
    }, 2))

    if (if (group.follow) !group.createdHere else !curator) {
        fun mode(key: String, name: String, on: Boolean) = """<label class="check"><input type="radio" name="mode" value="$key"${if (on) " checked" else ""}> <span><b>${th(name)}</b><br><span class="muted">${th(if (group.follow && key == "exact") "follow_exact_desc" else "${name}_desc")}</span></span></label>"""
        body.append(SettingsRows.section(tx("shared_follow_mode"), listOf("""<form method="post" action="$here" id="mode" data-now style="padding:4px 16px"><input type="hidden" name="do" value="mode">${mode("exact", "shared_mode_exact", !group.keepMine)}${mode("keep", "shared_mode_keep", group.keepMine)}<noscript><p><button>${th("save")}</button></p></noscript></form>"""), 4))
    }

    if (group.follow) body.append(SettingsRows.section(tx("follow_log"), listOf(followedLog(state)), 3))
    val history = SharedGroups.history(state).take(SharedPages.MAX_LOG)
    if (!group.follow) body.append(SettingsRows.section(tx("shared_log"), listOf(if (history.isEmpty()) """<p style="margin:10px 16px">${th("shared_log_empty")}</p>""" else """<ul class="glog">${history.joinToString("") { e ->
        """<li>${th(if (e.adds) "shared_log_added" else "shared_log_removed", names[e.by] ?: tx("shared_someone"), e.track().toString())}<small>${h(Html.date(e.at))}</small></li>"""
    }}</ul>"""), 3))

    fun plain(icon: String, title: String, about: String) = """<div class="gline">${SettingsRows.icon(icon)}<span><b>${h(title)}</b><small>${h(about)}</small></span></div>"""
    fun form(todo: String, inside: String, button: String) = """<form method="post" action="$here"><input type="hidden" name="do" value="$todo">$inside<p><button>${h(button)}</button></p></form>"""
    val via = when (group.transport) {
        Invite.NTFY -> {
            val auth = SharedTransports.ntfyAuth(env, group) != null
            listOf(
                plain("lock", tx("shared_ntfy_server"), group.folderName),
                SettingsRows.fold("signin", "key", tx("shared_ntfy_signin_change"), tx(if (auth) "shared_ntfy_signin_on" else "shared_ntfy_signin_off"), form("signin", signInFields(auth), tx("save"))),
                if (!curator || group.follow) "" else SettingsRows.fold("server", "dns", tx("shared_change_server"), "", """<p class="muted">${th("shared_change_server_desc")}</p>""" +
                    form("move", """<label for="g-server">${th("shared_ntfy_server")}</label><input type="url" id="g-server" name="server" maxlength="200" placeholder="https://" required>${signInFields(false).replace("id=\"g-", "id=\"m-").replace("for=\"g-", "for=\"m-")}""", tx("shared_change_server"))),
            )
        }
        Invite.SERVER -> listOf(
            plain("dns", tx("shared_server_label"), group.folderName),
            // The creator, with that server's token here: a new key shuts out whoever holds the old invite.
            if (!group.createdHere || group.follow || ServerLocks.config(env)?.address != ServerLocks.normalize(group.folder)) "" else
                SettingsRows.fold("key", "key", tx("shared_new_key"), "", """<p class="muted">${th("shared_new_key_confirm")}</p>""" + Html.postButton(here, tx("shared_new_key"), "danger", mapOf("do" to "key"))),
        )
        Invite.CLOUD -> cloudRows(group, here, r.query["file"])
        Invite.DAV -> listOf(plain("cloud", tx("shared_via_dav"), group.folderName))
        else -> listOf(if (!SharedServer.folders(this)) plain("folder", tx("shared_folder"), group.folderName) else SettingsRows.fold("folder", "folder", tx("shared_change_folder"), group.folder, form("folder", folderField(group.folder), tx("save"))))
    }
    val leaves = if (!group.follow) "shared_leave" else if (group.createdHere) "follow_stop" else "follow_leave"
    // A collection's playlist is left from the collection's page, which is the app's.
    val leave = if (group.collectionId.isNotBlank()) "" else SettingsRows.fold("leave", "logout", tx(leaves), "", """<p class="muted">${th("${leaves}_confirm")}</p>""" + Html.postButton(here, tx(leaves), "danger", mapOf("do" to "leave")))
    body.append(SettingsRows.section(tx(when (group.transport) { Invite.NTFY -> "shared_via_ntfy"; Invite.SERVER -> "shared_via_server"; Invite.CLOUD -> "shared_via_cloud"; Invite.DAV -> "shared_via_dav"; else -> "shared_folder" }), via + leave, 1))
    body.append(SettingsRows.SCRIPT)
    send(r.ex, 200, page(group.name, body.toString(), back = SharedPages.HOME))
}

/** What came and what left a playlist that is followed, by day and with no names, as the app's page has it. */
private fun Web.followedLog(state: GroupState): String {
    val changes = SharedGroups.changes(state).take(30)
    return if (changes.isEmpty()) """<p style="margin:10px 16px">${th("shared_log_empty")}</p>""" else """<ul class="glog">""" + changes.joinToString("") { c ->
        fun songs(k: String, all: List<com.xlollx.songport.model.Track>) = PlaylistNews.songs(env, env.text(k), all.take(8), (all.size - 8).coerceAtLeast(0))
        "<li><small>${h(Html.date(c.at))}</small>" + (if (c.first > 0) "<p>${th("follow_first", c.first)}</p>" else "") + songs("notices_came_list", c.came) + songs("notices_went_list", c.went) + "</li>"
    } + "</ul>"
}

// ------------------------------------------------------------------ the chat that feeds it

private fun Web.sharedChat(r: Web.Req, g: SharedGroup) {
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(tx("chat_group_row"), NOT_ALLOWED))
    val up = "${SharedPages.HOME}/${g.id}"
    val here = "$up/chat"
    if (r.method == "POST") {
        val res = runCatching {
            val c = ChatServer.find(env, r.form["chat"].orEmpty()) ?: throw IllegalArgumentException(tx("chat_error_gone"))
            startSyncs(listOf(ChatToGroup.link(env, c.channel, g)))
            runner.chats.tick()
            tx("chat_group_done", MusicChats.name(env, c), g.name)
        }
        return redirect(r.ex, here + res.fold({ "?ok=${q(it)}" }, { "?err=${q(it.message ?: tx("web_error"))}" }))
    }
    val body = StringBuilder(notice(r)).append("<p>${th("chat_group_about", g.name)}</p>")
    if (!ChatToGroup.can(env, g)) {
        body.append("""<div class="card err">${th("chat_group_only_curator")}</div>""")
        return send(r.ex, 200, page(tx("chat_group_row"), body.toString(), back = up))
    }
    val chats = MusicChats.all(env)
    val on = ChatToGroup.chats(env, g).map { it.channel }.toSet()
    if (chats.isNotEmpty()) body.append(SettingsRows.section(tx("chat_step_chat"), chats.map { c ->
        val name = MusicChats.name(env, c)
        // Just set up from here: the first in sight, asked with the same words.
        """<div class="gline"${if (r.query["chat"] == c.channel) " id=\"new\"" else ""}>${SettingsRows.icon("chat")}<span><b><a href="/tools/telegram/${q(c.channel)}">${h(name)}</a></b><small>${if (c.channel in on) th("chat_group_on") else th("time_machine_songs", MusicChats.songs(env, c.channel).size)}</small></span>${if (c.channel in on) "" else Html.postButton(here, tx("chat_group_use"), "", mapOf("chat" to c.channel), confirm = tx("chat_group_warn", g.name))}</div>"""
    }, 4) + """<p class="muted">${th("chat_group_warn", g.name)}</p>""")
    body.append("""<p class="actions gbtn"><a class="button${if (chats.isEmpty()) "" else " secondary"}" href="/tools/telegram?for=${h(g.id)}">${th("chat_new")}</a></p>""")
    send(r.ex, 200, page(tx("chat_group_row"), body.toString(), back = up))
}
