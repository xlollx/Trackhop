package com.xlollx.songport.server

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptFolder
import com.xlollx.songport.sync.KeptKind
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.WholeAccount
import com.xlollx.songport.server.Html.h
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** "The whole account" ([WholeAccount]) on these pages: offered with a service's playlists, said in full before it starts, stopped or taken back where the folders kept in sync are. */
internal object WholeAccountServer {
    fun json(from: MusicProvider, to: MusicProvider, plan: WholeAccount.Plan): JsonObject = buildJsonObject {
        put("service", from.id); put("to", to.id); put("songs", plan.songs); put("hours", Math.round(plan.ms / 3_600_000.0)); put("synced", plan.had)
        put("playlists", JsonArray(plan.playlists.map { l -> buildJsonObject { put("id", l.id); put("name", l.name); put("tracks", l.trackCount) } }))
        put("library", JsonArray(plan.library.map { l -> buildJsonObject { put("id", l.id); put("name", l.name) } }))
    }

    /** The syncs [WholeAccount.takeBack] names, deleted here; what was done, in words. */
    suspend fun takeBack(web: Web, id: String, copies: Boolean): WholeAccount.Taken {
        val env = web.env
        return WholeAccount.takeBack(env, id, copies) { env.text("twins_deleted_copy", it) }.also { if (!env.store.deleteJobs(it.syncs)) throw ProviderException(env.text("bulk_not_saved")) }
    }

    fun words(web: Web, t: WholeAccount.Taken): String = listOfNotNull(
        web.env.plural("whole_taken", t.syncs.size, t.syncs.size), if (t.playlists > 0) web.env.plural("whole_gone", t.playlists, t.playlists) else null,
    ).joinToString(" · ")
}

/** Whether all of [p] can be copied: a service of the user's own, not the files. */
private fun Web.wholeFrom(p: MusicProvider) = p.id != LocalFilesProvider.id && !p.linkOnly && usable(p)
private fun Web.wholeTo(from: MusicProvider) = Providers.connectors().filter { usable(it) && !it.linkOnly && it.canWrite && it.canCreatePlaylists && it.id != from.id }.sortedBy { it.id == LocalFilesProvider.id }

/** Closed until it is opened, above a service's playlists; nothing where there is nowhere to copy to. */
internal fun Web.wholeAccountCard(from: MusicProvider): String {
    val targets = if (wholeFrom(from)) wholeTo(from) else emptyList()
    if (targets.isEmpty()) return ""
    return """<details class="card"><summary>${h(env.text("whole_title"))}</summary><form method="get" action="/playlists/${q(from.id)}/account"><p class="muted">${h(env.text("whole_desc", from.label(env)))}</p>
<label>${h(env.text("transfer_to"))}</label><select name="to">${targets.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }}</select><p><button class="secondary">${h(env.text("whole_see"))}</button></p></form></details>"""
}

/** GET: what would be copied, how much and about how long, and the ways. POST: it starts. */
internal fun Web.wholeAccount(r: Web.Req, from: MusicProvider) {
    val base = "/playlists/${q(from.id)}"
    fun back(why: String) = redirect(r.ex, "$base?err=${q(why)}")
    val to = wholeTo(from).takeIf { wholeFrom(from) }?.firstOrNull { it.id == (r.form["to"] ?: r.query["to"]) } ?: return back(tx("web_pick_a_service_that_can_create"))
    val plan = runCatching { runBlocking { WholeAccount.plan(env, from, to) } }.getOrElse { return back(it.message ?: tx("web_error")) }
    if (r.method == "POST") {
        val (_, jobs) = WholeAccount.start(env, from, to, plan, placing = FolderChoice(r.rawForm).placing(to), removals = r.form["removals"] == "on")
            ?: return redirect(r.ex, "${PlaylistNews.PATH}?err=${q(env.text("folder_full", FolderSyncs.MAX))}")
        FoldersServer.start(this, jobs)
        return redirect(r.ex, "${PlaylistNews.PATH}?ok=${q(env.text("whole_started"))}#folders")
    }
    val body = StringBuilder(notice(r))
    body.append("""<form method="post" action="$base/account"><input type="hidden" name="to" value="${h(to.id)}"><div class="card"><div class="who">${logo(from.id, 40)}<div><b>${h(from.label(env))} → ${h(to.label(env))}</b><br><span class="muted">${h(env.text("whole_desc", from.label(env)))}</span></div></div></div><div class="card">""")
    if (plan.empty) body.append("<p>${h(env.text("whole_nothing"))}</p>")
    if (plan.playlists.isNotEmpty()) body.append("""<p><b>${h(env.plural("collection_playlists_n", plan.playlists.size, plan.playlists.size))} · ${h(env.plural("library_songs", plan.songs, "%,d".format(env.locale, plan.songs)))}</b></p>""")
    if (plan.library.isNotEmpty()) body.append("<p>${h(env.text("whole_also", plan.library.joinToString(", ") { it.name }))}</p>")
    if (!plan.empty) body.append("<p>${h(env.text("whole_time", WholeAccount.words(env, plan.ms)))}</p>")
    if (plan.had > 0) body.append("""<p class="muted">${h(env.plural("whole_had", plan.had, plan.had))}</p>""")
    val example = plan.playlists.firstOrNull { it.folders.isNotEmpty() }
    if (example != null) {
        if (to.makesFolders) body.append("""<label class="check"><input type="checkbox" name="infolders" checked> <span>${h(env.text("transfer_folder_put"))}</span></label>""")
        body.append("""<label class="check"><input type="checkbox" name="folderprefix"> <span>${h(env.text("transfer_folder_prefix"))}<br><span class="muted">${h(env.text("transfer_folder_prefix_desc", PlaylistFolders.path(example.folders) + " / " + example.name))}</span></span></label>""")
    }
    if (to.canRemoveTracks) body.append("""<label class="check"><input type="checkbox" name="removals"> <span>${h(env.text("whole_removals"))}<br><span class="muted">${h(env.text("whole_removals_desc"))}</span></span></label>""")
    body.append("""<div class="actions"><button>${h(env.text("whole_start"))}</button> <a class="button secondary" href="$base">${h(env.text("cancel"))}</a></div></div></form>""")
    send(r.ex, 200, page(env.text("whole_title"), body.toString()))
}

/** Under a whole account on the page of the playlists' news: stop, or take all of it back. */
internal fun Web.wholeStop(k: KeptFolder): String {
    val n = WholeAccount.syncs(env, k).size
    val copies = Providers.byId(k.target)?.canDeletePlaylists == true
    return """<details><summary>${h(env.text("whole_take_back"))}</summary><form method="post" action="${PlaylistNews.PATH}"><input type="hidden" name="action" value="wholeback"><input type="hidden" name="folder" value="${h(k.id)}">
<p class="muted">${h(env.plural("whole_take_back_desc", n, n))}</p>${if (copies) """<label class="check"><input type="checkbox" name="copies"> <span>${h(env.text("whole_copies"))}<br><span class="muted">${h(env.text("whole_copies_desc"))}</span></span></label>""" else ""}
<p><button class="danger">${h(env.text("whole_take_back"))}</button></p></form></details>"""
}

/** The button of [wholeStop]. Deleting the copies reads each of them first: that goes on in the background, on a page of its own. */
internal fun Web.wholeBack(r: Web.Req) {
    val k = FolderSyncs.of(env, r.form["folder"].orEmpty())?.takeIf { it.kind == KeptKind.ACCOUNT } ?: return redirect(r.ex, PlaylistNews.PATH)
    if (r.form["copies"] != "on") return redirect(r.ex, PlaylistNews.PATH + "?" + runCatching { runBlocking { WholeAccountServer.takeBack(this@wholeBack, k.id, false) } }.fold({ "ok=${q(WholeAccountServer.words(this, it))}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    val t = Tasks.startOnce(env.text("whole_take_back"), "${PlaylistNews.PATH}#folders", { env.log("folders", it) }, env.owner, env.marks) {
        val done = WholeAccountServer.takeBack(this, k.id, true)
        """<div class="card ok">${h(WholeAccountServer.words(this, done))}</div><p><a href="${PlaylistNews.PATH}">${h(env.text("notices_title"))}</a></p>"""
    }
    redirect(r.ex, if (t == null) PlaylistNews.PATH else "/tools/task/${q(t.id)}")
}

/** The two services of a call: from and to, as the page would take them. */
internal fun Web.wholeServices(from: String?, to: String?): Pair<MusicProvider, MusicProvider> {
    val p = from?.let { Providers.byId(it) }?.takeIf { wholeFrom(it) } ?: throw IllegalArgumentException(tx("web_no_connected_service_with_that_id"))
    return p to (wholeTo(p).firstOrNull { it.id == to } ?: throw IllegalArgumentException(tx("web_pick_a_service_that_can_create")))
}
