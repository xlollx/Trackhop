package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.FolderPlacing
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptFolder
import com.xlollx.songport.sync.KeptKind
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PublicProfile
import com.xlollx.songport.sync.PublicProfiles
import com.xlollx.songport.sync.WholeAccount
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The folders playlists sit in, on these pages: their headings and ticks where playlists are picked to be copied, the
 * folders and profiles kept in sync ([FolderSyncs]) on the page of the playlists' news, /api/v1/folders and what `trackhop folders` uses.
 */
internal object FoldersServer {
    fun json(env: com.xlollx.songport.platform.Env, k: KeptFolder, l: FolderSyncs.Look?): JsonObject = buildJsonObject {
        put("id", k.id); put("kind", k.kind.name.lowercase()); put("service", k.provider); put("folder", k.folderId); put("name", k.name); put("to", k.target)
        put("schedule", k.schedule.name.lowercase()); put("placing", k.placing.name.lowercase()); put("since", k.since); put("lastLook", l?.at ?: 0)
        put("waiting", JsonArray(l?.waiting.orEmpty().map { w -> buildJsonObject { put("id", w.id); put("name", w.name) } }))
        if (k.kind == KeptKind.ACCOUNT) { put("removals", k.removals); put("made", k.made.size); WholeAccount.staying(env, k).let { put("byHand", it.byHand); put("shared", it.shared) } }
        if (l != null && l.failing > 0) { put("failingSince", l.failing); put("why", l.why) }
    }

    fun folders(p: Playlist) = JsonArray(p.folders.map { f -> buildJsonObject { put("id", f.id); put("name", f.name) } })

    /** The syncs a look or an answer made, started: their schedule is in them. */
    fun start(web: Web, made: List<SyncJob>): List<SyncJob> = made.onEach { web.runner.start(it) }

    /** Looks at all of them now, in the background; null when it is already doing so. */
    fun look(web: Web): Tasks.Task? {
        val env = web.env
        return Tasks.startOnce(env.text("folder_kept_title"), "${PlaylistNews.PATH}#folders", { env.log("folders", it) }, env.owner, env.marks) {
            val made = start(web, FolderSyncs.look(env, all = true)).size
            """<div class="card ok">${h(FolderSyncs.found(env, made)).replace("\n", "<br>")}</div><p><a href="${PlaylistNews.PATH}#folders">${h(env.text("folder_kept_title"))}</a></p>"""
        }
    }

    private fun no(why: String): Nothing = throw IllegalArgumentException(why)

    /** Where the copies go and how, as the API was asked: by default every day, and in folders where the service can make them. */
    private class Ways(val to: MusicProvider, val every: Schedule, val placing: FolderPlacing)

    /** All of an account, from the API: what the page does with its button. */
    suspend fun account(web: Web, from: String?, to: String?, schedule: String?, placing: String?, removals: Boolean): Pair<KeptFolder, List<SyncJob>> {
        val (p, dst) = web.wholeServices(from, to)
        val w = ways(web, p, dst.id, schedule, placing)
        val (kept, jobs) = WholeAccount.start(web.env, p, dst, WholeAccount.plan(web.env, p, dst), w.every, w.placing, removals) ?: no(web.env.text("folder_full", FolderSyncs.MAX))
        return kept to start(web, jobs)
    }

    private fun ways(web: Web, from: MusicProvider, to: String?, schedule: String?, placing: String?): Ways {
        val dst = to?.let { Providers.byId(it) }?.takeIf { web.usable(it) && it.canWrite && it.canCreatePlaylists && it.id != from.id } ?: no(tx("web_pick_a_service_that_can_create"))
        val every = schedule?.let { s -> Schedule.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: no("No such schedule: ${Schedule.entries.joinToString { it.name.lowercase() }}.") } ?: Schedule.DAILY
        val where = placing?.let { FolderPlacing.of(it) ?: no("No such placing: ${FolderPlacing.entries.joinToString { it.name.lowercase() }}.") } ?: if (dst.makesFolders) FolderPlacing.FOLDER else FolderPlacing.NONE
        return Ways(dst, every, where)
    }

    /**
     * Keeps a folder in sync from the API: the playlists now in it get their sync too, those without one there already.
     * [ask]: the folder's id, or its name with the ones it is in ("Rock / 90s").
     */
    suspend fun keep(web: Web, service: String?, ask: String?, to: String?, schedule: String?, placing: String?): Pair<KeptFolder, List<SyncJob>> {
        val env = web.env
        val p = service?.let { Providers.byId(it) }?.takeIf(web::usable) ?: no(tx("web_no_connected_service_with_that_id"))
        val w = ways(web, p, to, schedule, placing)
        if (!p.readsFolders) no("${p.label(env)} has no folders Trackhop can read.")
        val groups = PlaylistFolders.groups(PlaylistFolders.inFolders(env, p, p.playlists(env)))
        val g = groups.firstOrNull { it.id == ask } ?: groups.filter { it.name.equals(ask, ignoreCase = true) }.ifEmpty { groups.filter { it.path.last().name.equals(ask, ignoreCase = true) } }.singleOrNull()
            ?: no("No such folder, or more than one: see GET /api/v1/services/${p.id}/playlists?folders=1.")
        val kept = FolderSyncs.keep(env, p.id, g.path, w.to.id, w.every, w.placing, g.playlists.map { it.id }) ?: no(env.text("folder_full", FolderSyncs.MAX))
        val there = env.store.data.syncs.filter { it.source.provider == p.id && it.target.provider == w.to.id }.mapTo(HashSet()) { it.source.playlistId }
        val made = g.playlists.filter { it.id !in there }.map { pl -> SyncJob(java.util.UUID.randomUUID().toString(), pl.name, com.xlollx.songport.model.PlaylistRef(p.id, pl.id, pl.name), PlaylistFolders.target(w.to, pl, w.placing), schedule = w.every) }
        made.forEach(env.store::upsertJob)
        return kept to start(web, made)
    }

    /** The profile a [link] belongs to, and who reads it. */
    suspend fun profile(web: Web, link: String): Pair<MusicProvider, PublicProfile> = PublicProfiles.open(web.env, PublicProfiles.find(link) ?: no("Not the link of a profile Trackhop can read: ${PublicProfiles.SERVICES}."))

    /** Follows a profile from the API. Nobody has seen its playlists there: many of them wait for a yes, as those that come later do. */
    suspend fun follow(web: Web, link: String, to: String?, schedule: String?, placing: String?): Pair<KeptFolder, List<SyncJob>> {
        val env = web.env
        val (p, of) = profile(web, link)
        val w = ways(web, p, to, schedule, placing)
        val kept = FolderSyncs.keep(env, p.id, of.shelf, w.to.id, w.every, w.placing, emptyList(), kind = KeptKind.PROFILE) ?: no(env.text("folder_full", FolderSyncs.MAX))
        val made = start(web, FolderSyncs.look(env, only = kept.id))
        return (FolderSyncs.of(env, kept.id) ?: kept) to made
    }
}

/** What a form said about folders: which were ticked whole, where the copies go, and whether later playlists follow. */
internal class FolderChoice(rawForm: List<Pair<String, String>>) {
    val whole: Set<String> = rawForm.filter { it.first == "f" }.mapTo(LinkedHashSet()) { it.second }
    private val on = rawForm.filter { it.second == "on" }.mapTo(HashSet()) { it.first }
    val follow: Boolean = "followfolders" in on && whole.isNotEmpty()
    /** The same tick on the page of a profile, where no folder is ticked. */
    val followProfile: Boolean = "followfolders" in on

    /** The prefix is off until it is asked for: ticked, it counts more than the folders, which are ticked from the start. */
    fun placing(to: MusicProvider): FolderPlacing = when {
        "folderprefix" in on -> FolderPlacing.PREFIX
        to.makesFolders && "infolders" in on -> FolderPlacing.FOLDER
        else -> FolderPlacing.NONE
    }

    /** The same choices, for a page that asks once more before it goes on. */
    val hidden: String = rawForm.filter { it.first in setOf("f", "followfolders", "infolders", "folderprefix") }.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }
}

/** A folder's heading among the playlists to copy: ticking it ticks all that is in it, the folders inside too; without a script the server does the same. */
internal fun Web.folderHead(g: PlaylistFolders.Group, base: String, ticked: Boolean, kept: Boolean, depth: Int): String =
    """<div class="card row fold" data-in="${h(g.name)}"${if (depth > 0) """ style="margin-inline-start:${16 * depth}px"""" else ""}><label class="check" style="margin:0"><input type="checkbox" name="f" value="${h(g.id)}" data-of="${h(g.path.joinToString(" ") { q(it.id) })}"${if (ticked) " checked" else ""} aria-label="${h(env.text("transfer_folder_tick", g.name))}"> <a href="$base?folder=${q(g.id)}"><b><span class="fi">${PhoneLook.icon("folder")}</span>${h(g.heading(depth > 0))}</b></a></label><span class="muted">${h(env.plural("collection_playlists_n", g.playlists.size, g.playlists.size))}${if (kept) " · " + h(env.text("transfer_folder_kept")) else ""}</span></div>"""

/** The ticks of the headings and of the rows under them kept in step: a folder is ticked while all of its playlists are. */
internal const val FOLDER_TICKS = """<script>(function(){var all=[].slice.call(document.querySelectorAll('input[data-of]')),
fs=all.filter(function(i){return i.name==='f'}),ps=all.filter(function(i){return i.name==='p'});
function path(i){return i.getAttribute('data-of').split(' ')}
function own(f){var p=path(f);return p[p.length-1]}
function step(){fs.forEach(function(f){var l=ps.filter(function(p){return path(p).indexOf(own(f))>=0});f.checked=l.length>0&&l.every(function(p){return p.checked})})}
fs.forEach(function(f){f.addEventListener('change',function(){ps.forEach(function(p){if(path(p).indexOf(own(f))>=0)p.checked=f.checked});step()})});
ps.forEach(function(p){p.addEventListener('change',step)})})()</script>"""

/** The ways a copy of playlists in folders can go, under the service it goes to. [example]: one of them. [profile]: following it is what its link was pasted for. */
internal fun Web.folderWays(targets: List<MusicProvider>, example: Playlist, profile: Boolean = false): String {
    val makers = targets.filter { it.makesFolders }
    fun way(name: String, text: String, about: String, on: Boolean) = """<label class="check"><input type="checkbox" name="$name"${if (on) " checked" else ""}> <span>${h(text)}<br><span class="muted">${h(about)}</span></span></label>"""
    return (if (makers.isEmpty()) "" else way("infolders", env.text("transfer_folder_put"), makers.joinToString(", ") { it.label(env) }, true)) +
        way("folderprefix", env.text("transfer_folder_prefix"), env.text("transfer_folder_prefix_desc", PlaylistFolders.path(example.folders) + " / " + example.name), false) +
        way("followfolders", env.text(if (profile) "profile_keep" else "transfer_folder_keep"), env.text(if (profile) "profile_keep_desc" else "transfer_folder_keep_desc"), profile)
}

/** Somebody's public profile on [p], from its link: its playlists, all ticked, to copy and to follow. The form goes where the one of a service's playlists goes. */
internal fun Web.profilePage(r: Web.Req, p: MusicProvider, of: PublicProfile) {
    val base = "/playlists/${q(p.id)}"
    val here = "$base?profile=${q(of.id)}"
    val all = r.query["all"] != "0"
    val targets = Providers.connectors().filter { usable(it) && !it.linkOnly && it.canWrite && it.id != p.id }.sortedBy { it.id == LocalFilesProvider.id }
    // The button says how many are ticked, as the app's; without scripts, how many were when the page was made.
    fun run(n: Int) = env.plural("transfer_run", n, n)
    val count = """<script>(function(){var w=${JsonArray((0..of.playlists.size).map { JsonPrimitive(run(it)) }).toString().replace("<", "\\u003c")},b=document.getElementById('run'),f=b.form;function s(){var n=f.querySelectorAll('input[name=p]:checked').length;b.textContent=w[n]||w[0];b.disabled=!n}f.addEventListener('change',s);window.addEventListener('pageshow',s)})()</script>"""
    val body = StringBuilder(notice(r))
    body.append("""<form method="post" action="$base/transfer"><input type="hidden" name="profile" value="${h(of.id)}"><div class="card"><div class="who">${logo(p.id, 40)}<div><b>${h(of.name)}</b><br><span class="muted">${h(p.label(env))} · ${h(env.plural("collection_playlists_n", of.playlists.size, of.playlists.size))}</span></div></div><p class="muted">${h(env.text("profile_lists", of.name))}</p>""")
    if (of.playlists.size > 1) body.append("""<p class="muted"><a href="$here">${th("transfer_select_all")}</a> · <a href="$here&amp;all=0">${th("sched_none")}</a></p>""")
    body.append("</div><div data-find-rows>")
    val data = env.store.data
    for (pl in of.playlists) {
        val uses = com.xlollx.songport.sync.PlaylistTwins.usesOf(data, p.id, pl.id)
        val usedBy = if (uses.isEmpty()) "" else """<span class="muted">${th("web_used_by")} ${uses.joinToString(", ") { """<a href="/syncs/${q(it.jobId)}">${h(it.name)}</a>""" }}</span>"""
        body.append("""<div class="card row"><label class="check" style="margin:0"><input type="checkbox" name="p" value="${h(pl.id)}"${if (all) " checked" else ""}> <b>${h(pl.name)}</b></label><span class="muted">${if (pl.trackCount >= 0) th("web_tracks", pl.trackCount) else ""}</span>$usedBy</div>""")
    }
    body.append("</div>")
    body.append(if (targets.isEmpty()) """<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""" else """<div class="card"><label>${th("web_copy_the_ticked_playlists_to")}</label><select name="to">${targets.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }}</select>${folderWays(targets, of.playlists.first(), profile = true)}<p><button id="run">${h(run(if (all) of.playlists.size else 0))}</button></p></div>$count""")
    send(r.ex, 200, page(env.text("profile_title"), body.append("</form>").toString()))
}

// ------------------------------------------------------------------ the page of the playlists' news

/** The playlists that came to a folder; those that wait have their two answers under them. */
internal fun Web.folderRows(e: PlaylistNotices.Entry): String {
    val ask = e.kind == PlaylistNotices.Kind.FOLDER_ASK
    fun names(l: List<Track>, more: Int = 0) = "<ul>" + l.joinToString("") { "<li>${h(it.title)}</li>" } + (if (more > 0) """<li class="muted">${h(env.text("notices_more", more))}</li>""" else "") + "</ul>"
    val shown = if (ask) FolderSyncs.NAMES else e.came.size
    val list = if (e.came.size <= shown) names(e.came, e.more('c')) else names(e.came.take(shown)) +
        """<details style="margin-bottom:12px"><summary>${h(env.text("notices_more", e.came.size - shown + e.more('c')))}</summary>${names(e.came.drop(shown), e.more('c'))}</details>"""
    if (!ask) return list
    val looks = FolderSyncs.looks(env).associateBy { it.id }
    val asked = FolderSyncs.list(env).filter { it.provider == e.provider && it.folderId == e.playlistId && looks[it.id]?.waiting?.isNotEmpty() == true }
    return """<p class="muted">${h(env.text("folder_wait_desc"))}</p>$list""" + asked.joinToString("") { k ->
        val to = if (asked.size > 1) " → " + label(k.target) else ""
        """<div class="actions">${Html.postButton(PlaylistNews.PATH, env.text("folder_wait_yes") + to, "", mapOf("action" to "folderyes", "folder" to k.id))} ${Html.postButton(PlaylistNews.PATH, env.text("folder_wait_no") + to, "secondary", mapOf("action" to "folderno", "folder" to k.id))}</div>"""
    }
}

/** The folders kept in sync, how the last look at each went, and the way to stop; nothing where there is none. */
internal fun Web.foldersCard(): String {
    val all = FolderSyncs.list(env).ifEmpty { return "" }
    val looks = FolderSyncs.looks(env).associateBy { it.id }
    val body = StringBuilder("""<h2 id="folders">${h(env.text("folder_kept_title"))}</h2><p class="muted">${h(env.text("folder_kept_desc"))}</p>""")
    for (k in all) {
        val l = looks[k.id]
        val how = when { l == null -> ""; l.failing > 0 -> " · " + env.text("watch_failing", Html.date(l.failing), l.why); l.at > 0 -> " · " + env.text("watch_last", Html.date(l.at)); else -> "" }
        body.append("""<div class="card row"><div class="who">${logo(k.provider, 32)}<div><b>${h(if (k.kind == KeptKind.ACCOUNT) env.text("whole_title") else k.name)}</b><br><span class="muted">${h(label(k.provider))} → ${h(label(k.target))}${h(how)}</span></div></div>${Html.postButton(PlaylistNews.PATH, env.text("folder_stop"), "secondary", mapOf("action" to "folderstop", "folder" to k.id))}${if (k.kind == KeptKind.ACCOUNT) wholeStop(k) else ""}</div>""")
    }
    return body.append("<p>${Html.postButton(PlaylistNews.PATH, env.text("watch_look"), "secondary", mapOf("action" to "folderlook"))}</p>").toString()
}

/** The buttons above; false for any other. */
internal fun Web.folderPost(r: Web.Req): Boolean {
    val id = r.form["folder"].orEmpty()
    fun answer(r2: Result<String>) = redirect(r.ex, PlaylistNews.PATH + "?" + r2.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    when (r.form["action"]) {
        "folderyes", "folderno" -> answer(runCatching {
            val made = FoldersServer.start(this, runBlocking { FolderSyncs.answer(env, id, r.form["action"] == "folderyes") }).size
            if (made > 0) env.plural("folder_new", made, made) else ""
        })
        "folderstop" -> { val name = FolderSyncs.of(env, id)?.name; FolderSyncs.stop(env, id); answer(Result.success(name?.let { env.text("folder_stopped", it) }.orEmpty())) }
        "wholeback" -> wholeBack(r)
        "folderlook" -> { val t = FoldersServer.look(this); redirect(r.ex, if (t == null) PlaylistNews.PATH else "/tools/task/${q(t.id)}") }
        else -> return false
    }
    return true
}

/** GET/POST /folders, GET /folders/profile and /folders/account, POST /folders/{folder}/takeback, POST /folders/look, POST /folders/{folder}/answer, DELETE /folders/{folder}. False for any other call. */
internal fun Web.apiFolders(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "folders") return false
    fun none() = error(404, "Not one of the folders kept in sync: see GET /api/v1/folders.")
    when {
        rest.size == 1 && method == "GET" -> {
            val looks = FolderSyncs.looks(env).associateBy { it.id }
            json(200, buildJsonObject { put("most", FolderSyncs.MAX); put("folders", JsonArray(FolderSyncs.list(env).map { FoldersServer.json(env, it, looks[it.id]) })) })
        }
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"service\", \"folder\", \"to\"} or {\"link\", \"to\"} or {\"account\", \"to\"}.") }
            val link = b.text("link")
            val account = b.text("account")
            runCatching { runBlocking { if (!account.isNullOrBlank()) FoldersServer.account(this@apiFolders, account, b.text("to"), b.text("schedule"), b.text("placing"), b["removals"] == kotlinx.serialization.json.JsonPrimitive(true)) else if (!link.isNullOrBlank()) FoldersServer.follow(this@apiFolders, link, b.text("to"), b.text("schedule"), b.text("placing")) else FoldersServer.keep(this@apiFolders, b.text("service"), b.text("folder"), b.text("to"), b.text("schedule"), b.text("placing")) } }
                .onSuccess { (k, made) -> json(201, JsonObject(FoldersServer.json(env, k, FolderSyncs.look(env, k)) + ("syncs" to JsonArray(made.map { kotlinx.serialization.json.JsonPrimitive(it.id) })))) }
                .onFailure { error(if (it is IllegalArgumentException) 400 else if (it is ProviderException) 409 else 502, it.message ?: tx("web_error")) }
        }
        rest == listOf("folders", "profile") && method == "GET" -> runCatching { runBlocking { FoldersServer.profile(this@apiFolders, query["link"].orEmpty()) } }
            .onSuccess { (p, of) -> json(200, buildJsonObject {
                put("service", p.id); put("profile", of.id); put("name", of.name)
                put("playlists", JsonArray(of.playlists.map { l -> buildJsonObject { put("id", l.id); put("name", l.name); put("tracks", l.trackCount) } }))
            }) }
            .onFailure { error(if (it is IllegalArgumentException) 400 else if (it is ProviderException) 409 else 502, it.message ?: tx("web_error")) }
        rest == listOf("folders", "account") && method == "GET" -> runCatching { runBlocking { wholeServices(query["service"], query["to"]).let { (p, to) -> WholeAccountServer.json(p, to, WholeAccount.plan(env, p, to)) } } }
            .onSuccess { json(200, it) }.onFailure { error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) }
        rest.size == 3 && rest[2] == "takeback" && method == "POST" -> {
            FolderSyncs.of(env, rest[1])?.takeIf { it.kind == KeptKind.ACCOUNT } ?: return true.also { error(404, "Not a whole account kept in sync: see GET /api/v1/folders.") }
            runCatching { runBlocking { WholeAccountServer.takeBack(this@apiFolders, rest[1], body()?.get("copies") == kotlinx.serialization.json.JsonPrimitive(true)) } }
                .onSuccess { t -> json(200, buildJsonObject { put("syncs", t.syncs.size); put("playlists", t.playlists); put("byHand", t.staying.byHand); put("shared", t.staying.shared); put("failed", t.failed) }) }.onFailure { error(502, it.message ?: tx("web_error")) }
        }
        rest == listOf("folders", "look") && method == "POST" -> { val t = FoldersServer.look(this) ?: return true.also { error(409, "Already looking.") }; json(202, buildJsonObject { put("task", t.id) }) }
        rest.size == 3 && rest[2] == "answer" && method == "POST" -> {
            FolderSyncs.of(env, rest[1]) ?: return true.also { none() }
            val yes = when (body()?.text("answer")) { "yes" -> true; "no" -> false; else -> return true.also { error(400, "Send JSON: {\"answer\": \"yes\" | \"no\"}.") } }
            runCatching { FoldersServer.start(this, runBlocking { FolderSyncs.answer(env, rest[1], yes) }) }
                .onSuccess { made -> json(200, buildJsonObject { put("syncs", JsonArray(made.map { kotlinx.serialization.json.JsonPrimitive(it.id) })) }) }
                .onFailure { error(502, it.message ?: tx("web_error")) }
        }
        rest.size == 2 && method == "DELETE" -> if (FolderSyncs.stop(env, rest[1])) json(200, buildJsonObject { put("deleted", rest[1]) }) else none()
        else -> error(404, "Unknown call.")
    }
    return true
}
