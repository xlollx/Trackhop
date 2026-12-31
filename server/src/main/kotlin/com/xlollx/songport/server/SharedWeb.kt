package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.GroupState
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Shared playlists, as a member (the app's Shared tab, [SharedGroups]): this Trackhop joins a group
 * from its invite link, as the phone does, with one of your playlists here (a new one by default):
 * songs added on either side reach the others at each run (every 6 hours, or Run now; new ones are
 * looked for every hour, GroupNews). Groups that
 * meet on an encrypted ntfy channel or in a Trackhop server's mailbox; a shared folder's group needs
 * the phone. Collections (several playlists shared as one) stay in the app for now.
 */
internal object SharedServer {
    /** The groups this Trackhop is in: not the multi syncs ([Nway]) nor a collection's own list. */
    fun groups(env: ServerEnv): List<SharedGroup> = env.store.data.groups.filter { !Nway.isGroup(it) && it.jobId.isNotBlank() }

    fun join(env: ServerEnv, link: String, myName: String, service: String, playlist: String?): SharedGroup {
        val invite = Invite.parse(link) ?: throw IllegalArgumentException(if (Invite.newer(link)) env.text("follow_newer") else tx("web_not_an_invite_link_https_trackhop"))
        if (invite.collection) throw IllegalArgumentException(tx("web_that_is_a_collections_invite_join"))
        if (invite.transport != Invite.NTFY && invite.transport != Invite.SERVER) throw IllegalArgumentException(tx("web_that_group_meets_in_a_shared"))
        val p = (Providers.connectors() + LocalFilesProvider).firstOrNull { it.id == service && it.canWrite && (!it.requiresAuth || it.isConnected(env)) }
            ?: throw IllegalArgumentException(tx("web_pick_a_connected_service_to_keep"))
        val local = PlaylistRef(p.id, playlist?.takeIf { it.isNotBlank() }, invite.name)
        return SharedGroups.join(env, invite, "", "", if (invite.follow) myName.trim() else myName.ifBlank { "Trackhop server" }, p.serviceId, local).first
    }
}

/** Why the address where the group of the invitation [link] meets is not one to call from here ([internalAddressProblem]); null when it is, or [link] is none. */
private fun Web.inviteProblem(link: String): String? = internalAddressProblem(Invite.parse(link)?.takeIf { it.transport == Invite.NTFY || it.transport == Invite.SERVER }?.server)

internal fun Web.sharedPage(r: Web.Req) {
    val back = "/tools/shared"
    if (r.method == "POST") {
        val res = runCatching {
            when (r.form["action"]) {
                "leave" -> {
                    val g = SharedServer.groups(env).firstOrNull { it.id == r.form["group"] } ?: throw IllegalArgumentException(tx("web_not_in_that_group"))
                    SharedGroups.leave(env, g); tx("web_left_your_playlist_stays_as_it", g.name)
                }
                "mode" -> {
                    val g = SharedServer.groups(env).firstOrNull { it.id == r.form["group"] && it.follow && !it.createdHere } ?: throw IllegalArgumentException(tx("web_not_in_that_group"))
                    SharedGroups.setKeepMine(env, g, r.form["keep"] == "1"); tx("web_saved", g.name)
                }
                "run" -> {
                    val g = SharedServer.groups(env).firstOrNull { it.id == r.form["group"] } ?: throw IllegalArgumentException(tx("web_not_in_that_group"))
                    startSyncs(env.store.data.jobs.filter { SharedGroups.sharedSide(it) == g.id }); tx("web_syncing_2", g.name)
                }
                else -> {
                    inviteProblem(r.form["link"].orEmpty())?.let { throw IllegalArgumentException(it) }
                    val g = SharedServer.join(env, r.form["link"].orEmpty(), r.form["name"].orEmpty(), r.form["service"].orEmpty(), r.form["playlist"])
                    startSyncs(env.store.data.jobs.filter { SharedGroups.sharedSide(it) == g.id })
                    if (g.follow) env.text("follow_joined", g.name) else tx("web_joined_its_songs_are_coming", g.name)
                }
            }
        }
        return redirect(r.ex, "$back?" + res.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    }
    val body = StringBuilder(notice(r))
    val targets = (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { it.canWrite && !it.linkOnly && (!it.requiresAuth || it.isConnected(env)) }
    body.append("""<form method="post" action="$back" class="card wt-form"><input type="hidden" name="action" value="join"><h2 class="wt-t">${th("web_join_with_an_invite_link")}</h2>
<label for="slink">${th("shared_link")}</label><input type="url" id="slink" name="link" placeholder="https://trackhop.org/join#…" required>
<label for="sname">${th("follow_your_name")}</label><input type="text" id="sname" name="name" maxlength="40" placeholder="${th("web_how_the_others_will_see_you")}">
<label>${th("web_keep_it_on")}</label><select name="service">${targets.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }}</select>
<p class="muted">${th("web_a_new_playlist_there_named_as")}</p><p class="wt-do"><button>${th("web_join")}</button></p></form>""")
    val groups = SharedServer.groups(env)
    for (g in groups) {
        val s = runCatching { SharedGroups.load(env, g.id) }.getOrNull()
        val members = s?.let { SharedGroups.members(g, it) }.orEmpty().filter { !it.left }
        val job = env.store.job(g.jobId)
        // Who follows a playlist from a link is not known: only the names given to whoever shares it.
        val who = if (!g.follow) "${thp("web_members", members.size, members.size)} ${h(members.joinToString(", ") { it.name + if (it.me) " (here)" else "" })}"
        else h(env.text(if (g.createdHere) "follow_pill_mine" else "follow_pill_other")) + (if (g.createdHere) members.filter { !it.me && it.name.isNotBlank() }.joinToString(", ") { it.name }.let { if (it.isEmpty()) "" else " · ${h(it)}" } else "")
        val stop = if (g.follow) env.text(if (g.createdHere) "follow_stop" else "follow_leave") else tx("diy_leave")
        val ask = if (g.follow) env.text(if (g.createdHere) "follow_stop_confirm" else "follow_leave_confirm") else tx("web_leave_your_playlist_stays_as_it", g.name)
        body.append("""<div class="card wt-t1"><h2 class="wt-t">${h(g.name)}</h2><p class="muted">$who${job?.let { " · ${th("web_kept_on", h(label(it.target.provider)))}" } ?: ""}${job?.lastRunEpoch?.takeIf { it > 0 }?.let { " · ${th("web_last_run_2", h(Html.date(it)))}" } ?: ""}</p>
${if (g.follow && s != null) followedHtml(g, s, back) else ""}<div class="wt-do">${Html.postButton(back, tx("run_now"), "secondary", mapOf("action" to "run", "group" to g.id))} ${Html.postButton(back, stop, "danger", mapOf("action" to "leave", "group" to g.id), confirm = ask)}</div></div>""")
    }
    send(r.ex, 200, page(tx("shared_title"), ToolLook.look(body.append(ToolLook.about(th("web_a_playlist_shared_with_friends"))).toString())))
}

/** Of a playlist followed from a link: what one's own additions become, for who follows it, and what came and what left, as the app's page has them. */
private fun Web.followedHtml(g: SharedGroup, s: GroupState, back: String): String {
    fun say(k: String, vararg a: Any) = h(env.text(k, *a))
    val mode = if (g.createdHere) "" else """<form method="post" action="$back"><input type="hidden" name="action" value="mode"><input type="hidden" name="group" value="${h(g.id)}"><fieldset><legend>${say("shared_follow_mode")}</legend>""" +
        listOf(Triple("", "shared_mode_exact", "follow_exact_desc"), Triple("1", "shared_mode_keep", "shared_mode_keep_desc")).joinToString("") { (v, name, desc) ->
            """<label class="check"><input type="radio" name="keep" value="$v"${if (g.keepMine == (v == "1")) " checked" else ""} onchange="this.form.submit()"> <span><b>${say(name)}</b><br><span class="muted">${say(desc)}</span></span></label>"""
        } + """</fieldset><noscript><button class="secondary">${say("save")}</button></noscript></form>"""
    val changes = SharedGroups.changes(s).take(30)
    val log = if (changes.isEmpty()) "<p>${say("shared_log_empty")}</p>" else changes.joinToString("") { c ->
        fun songs(k: String, all: List<com.xlollx.songport.model.Track>) = PlaylistNews.songs(env, env.text(k), all.take(8), (all.size - 8).coerceAtLeast(0))
        """<p class="muted">${h(Html.date(c.at))}</p>""" + (if (c.first > 0) "<p>${say("follow_first", c.first)}</p>" else "") + songs("notices_came_list", c.came) + songs("notices_went_list", c.went)
    }
    return """$mode<details class="log" style="margin-bottom:12px"><summary>${say("follow_log")}</summary>$log</details>"""
}

/** GET /shared, POST /shared (join), DELETE /shared/{group} (leave). */
internal fun Web.apiShared(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "shared" || rest.size > 2) return false
    when {
        rest.size == 1 && method == "GET" -> json(200, JsonArray(SharedServer.groups(env).map { g ->
            val members = runCatching { SharedGroups.members(g, SharedGroups.load(env, g.id)) }.getOrDefault(emptyList()).filter { !it.left && !(g.follow && it.name.isBlank()) }
            buildJsonObject {
                put("id", g.id); put("name", g.name); if (g.follow) put("follow", true); put("transport", g.transport); put("syncId", g.jobId)
                put("members", JsonArray(members.map { m -> buildJsonObject { put("name", m.name); put("service", m.service); put("curator", m.curator); put("me", m.me) } }))
            }
        }))
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"link\", \"service\", \"name\"?, \"playlist\"?}.") }
            inviteProblem(b.text("link").orEmpty())?.let { return true.also { _ -> error(403, it) } }
            val g = runCatching { SharedServer.join(env, b.text("link").orEmpty(), b.text("name").orEmpty(), b.text("service").orEmpty(), b.text("playlist")) }
                .getOrElse { return true.also { _ -> error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) } }
            startSyncs(env.store.data.jobs.filter { SharedGroups.sharedSide(it) == g.id })
            json(201, buildJsonObject { put("id", g.id); put("name", g.name); put("syncId", g.jobId) })
        }
        rest.size == 2 && method == "DELETE" -> {
            val g = SharedServer.groups(env).firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "Not in that group.") }
            runCatching { SharedGroups.leave(env, g) }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
            json(200, buildJsonObject { put("left", g.id) })
        }
        else -> return false
    }
    return true
}
