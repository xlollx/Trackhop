package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.AudioscrobblerProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptKind
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.PublicProfile
import com.xlollx.songport.sync.PublicProfiles
import java.util.UUID

/** What someone came to these pages for, from a tool that begins with a playlist: said at the top, and that [part] of the playlist's page is open. */
private enum class PlaylistsFor(val key: String, val hint: String, val part: String?) {
    COPY("copy", "tools_row_transfer", null), MAKE("make", "tools_row_make", "make"), LINK("link", "discover_link_desc", "send")
}

/**
 * A service's playlists, as the app's Tools › Manage playlists and Transfer: list them, open one to
 * see its tracks, rename or delete it, take tracks out; or pick several and copy them to another
 * service at once (one sync each, run now, kept for later runs).
 */
internal fun Web.playlists(r: Web.Req, rest: List<String>) {
    // Somebody's public profile, opened from its link: its playlists, not the account's.
    (r.form["profile"] ?: r.query["profile"])?.let { id ->
        val p = rest.firstOrNull()?.let { Providers.byId(it) }?.takeIf { it.readsProfiles(env) }
        val of = runCatching { runBlocking { PublicProfiles.read(env, p ?: throw ProviderException(tx("web_no_connected_service_with_that_id")), id) } }
            .getOrElse { return redirect(r.ex, "${PlaylistNews.PATH}?err=${q(it.message ?: tx("web_error"))}") }
        return if (rest.getOrNull(1) == "transfer" && r.method == "POST") transfer(r, p!!, of.playlists, of) else profilePage(r, p!!, of)
    }
    val services = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }
    val service = (rest.getOrNull(0) ?: r.query["service"] ?: r.form["service"])?.let { id -> services.firstOrNull { it.id == id } }
    val want = PlaylistsFor.entries.firstOrNull { it.key == r.query["for"] }
    if (service == null) {
        val body = StringBuilder(if (want == null) "" else """<p>${th(want.hint)}</p>""")
        if (services.isEmpty()) body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        services.forEach { p -> body.append("""<div class="card"><div class="who">${logo(p.id, 40)}<div><a href="/playlists/${q(p.id)}${want?.let { "?for=${it.key}" } ?: ""}"><b>${h(p.label(env))}</b></a></div></div></div>""") }
        return send(r.ex, 200, page(tx("test_playlists"), body.toString()))
    }
    val lists = runCatching { runBlocking { service.libraryEntries(env, false) + service.playlists(env) } }
        .getOrElse { return send(r.ex, 200, page(service.label(env), """<div class="card err">${h(it.message)}</div>""")) }
    val base = "/playlists/${q(service.id)}"
    fun inFolders() = runBlocking { PlaylistFolders.inFolders(env, service, lists) }
    if (rest.size >= 2 && rest[1] == "transfer" && r.method == "POST") return transfer(r, service, if (r.rawForm.any { it.first == "f" || it.first == "infolders" || it.first == "folderprefix" }) inFolders() else lists)
    val playlist = rest.getOrNull(1)?.let { id -> lists.firstOrNull { it.id == id } }
    if (rest.size >= 2 && playlist == null) return redirect(r.ex, "$base?err=${q(tx("web_no_such_playlist"))}")
    if (playlist == null) {
        val targets = services.filter { it.canWrite && it.id != service.id }
        val body = StringBuilder(notice(r))
        if (want != null) body.append("""<p>${th(want.hint)}</p>""")
        body.append("""<form method="post" action="$base/transfer"><div class="card"><div class="who">${logo(service.id, 40)}<div><b>${h(service.label(env))}</b><br><span class="muted">${th("web_playlists_open_one_to_see_and", lists.size)}</span></div></div>""")
        // Select all / None: plain links (the page works without JavaScript), the list drawn again ticked or not.
        val all = r.query["all"] == "1"
        val foldered = inFolders()
        // One folder alone, with the ones inside it, where its name was opened.
        val only = r.query["folder"]?.let { id -> PlaylistFolders.groups(foldered).firstOrNull { it.id == id } }
        val here = base + if (only == null) "?" else "?folder=${q(only.id)}&"
        if (lists.size > 1) body.append("""<p class="muted"><a href="${here}all=1">${th("transfer_select_all")}</a> · <a href="${here.dropLast(1)}">${th("sched_none")}</a>${if (only == null) "" else """ · <a href="$base">${h(env.text("folder_all"))}</a>"""}</p>""")
        body.append("</div><div data-find-rows>")
        val data = env.store.data
        val kept = data.settings.keptFolders.filter { it.provider == service.id }.mapTo(HashSet()) { it.folderId }
        for ((g, inside) in PlaylistFolders.shelves(only?.playlists ?: foldered)) {
        // The folders around the one opened are not headings of their own.
        if (g != null && (only == null || g.path.size >= only.path.size)) body.append(folderHead(g, base, all, g.id in kept, g.path.size - (only?.path?.size ?: 1)))
        for (p in inside) {
            // The syncs that use it, each a link to its page: known before it is renamed, emptied or deleted.
            val uses = com.xlollx.songport.sync.PlaylistTwins.usesOf(data, service.id, p.id)
            val usedBy = if (uses.isEmpty()) "" else """<span class="muted">${th("web_used_by")} ${uses.joinToString(", ") { """<a href="/syncs/${q(it.jobId)}">${h(it.name)}</a>""" }}</span>"""
            val where = if (g == null) "" else """ data-in="${h(g.name)}" style="margin-inline-start:${16 * (g.path.size - (only?.path?.size ?: 1) + 1)}px""""
            body.append(
                """<div class="card row"$where><label class="check" style="margin:0"><input type="checkbox" name="p" value="${h(p.id)}"${if (g == null) "" else """ data-of="${h(p.folders.joinToString(" ") { q(it.id) })}""""}${if (all) " checked" else ""}> <a href="$base/${q(p.id)}${want?.part?.let { "?for=${want.key}#$it" } ?: ""}"><b>${h(p.name)}</b></a></label>""" +
                    """<span class="muted">${if (p.trackCount >= 0) th("web_tracks", p.trackCount) else ""}${if (!p.ownedByMe) " · followed" else ""}</span>$usedBy</div>""",
            )
        }
        }
        body.append("</div>")
        val example = (only?.playlists ?: foldered).firstOrNull { it.folders.isNotEmpty() }
        if (example != null) body.append(FOLDER_TICKS)
        if (targets.isNotEmpty()) {
            val opts = targets.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
            body.append("""<div class="card"><label>${th("web_copy_the_ticked_playlists_to")}</label><select name="to">$opts</select>
<label class="check"><input type="checkbox" name="keep"> ${th("web_keep_them_in_sync_daily")}</label>${example?.let { folderWays(targets, it) }.orEmpty()}<p><button>${th("setup_copy")}</button></p></div>""")
        }
        body.append("</form>")
        return send(r.ex, 200, page(tx("web_playlists_on", service.label(env)), body.toString()))
    }
    val back = "$base/${q(playlist.id)}"
    // "Put in order" (OrderWeb.kt): the playlist itself, on its service.
    if (rest.getOrNull(2) == "order") return orderPage(r, service, playlist, back)
    if (r.method == "POST" && r.form["action"] == "make") return makePost(r, service, playlist, back)
    if (r.method == "POST" && r.form["action"] == "openlink") return shareLinkOpen(r, service, playlist, back)
    if (r.method == "POST" && r.form["action"] in setOf("follow", "unfollow")) return shareLinkFollow(r, service, playlist, back)
    if (r.method == "POST" && r.form["action"] in setOf("tell", "untell", "told")) return tellPost(r, service, playlist.id, playlist.name, back)
    // The cover (CoversWeb.kt): drawn ones to pick from, their pictures, and putting one on the playlist.
    if (rest.getOrNull(2) == "cover.png" && r.method == "GET") return coverPng(r, service, playlist)
    if (rest.getOrNull(2) == "picture.jpg" && r.method == "GET") return savePicture(r, service, playlist, back)
    if (rest.getOrNull(2) == "cover" && r.method == "GET") return coverChoices(r, service, playlist, back)
    if (r.method == "POST" && (r.form["action"] == "cover" || r.form["action"] == "coverimage")) {
        val res = runCatching { setCover(service, playlist, r.form["variant"]?.toIntOrNull(), r.files["image"]?.bytes) }
        return redirect(r.ex, "$back?" + res.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    }
    if (r.method == "POST") {
        val result = runCatching {
            runBlocking {
                when (r.form["action"]) {
                    "rename" -> {
                        val name = r.form["name"].orEmpty().trim().ifEmpty { error("Give it a name.") }
                        service.renamePlaylist(env, playlist.id, name); tx("web_renamed_to", name)
                    }
                    "delete" -> { service.deletePlaylist(env, playlist.id); tx("web_deleted_3", playlist.name) }
                    "remove" -> {
                        val ids = r.form.filterKeys { it.startsWith("t_") }.keys.map { it.removePrefix("t_") }.toSet()
                        if (ids.isEmpty()) error("Tick the tracks to take out.")
                        val chosen = service.tracks(env, playlist.id).filter { (it.itemId ?: it.id) in ids }
                        service.removeTracks(env, playlist.id, chosen); tx("web_took_out_tracks", chosen.size)
                    }
                    else -> error("Unknown action.")
                }
            }
        }
        val to = if (r.form["action"] == "delete" && result.isSuccess) base else back
        return redirect(r.ex, "$to?" + result.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    }
    val tracks = runCatching { runBlocking { service.tracks(env, playlist.id) } }
        .getOrElse { return send(r.ex, 200, page(playlist.name, """<div class="card err">${h(it.message)}</div>""")) }
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted"><a href="$base">${h(service.label(env))}</a> · ${th("web_tracks", tracks.size)} · <a href="/tools/export?service=${q(service.id)}&playlist=${q(playlist.id)}">${th("csv_export")}</a> · <a href="/syncs/new?src=${q(service.id)}&amp;srcPlaylist=${q(playlist.id)}">${th("web_sync_it_to_another_service")}</a>${if (service is com.xlollx.songport.providers.PlexProvider && !com.xlollx.songport.providers.MusicProvider.isLibrary(playlist.id)) """ · <a href="/tools/plex?account=${q(service.id)}&amp;copy=${q(playlist.id)}#copy">${th("web_copy_to_a_plex_home_user")}</a>""" else ""}</p>""")
    val owned = playlist.ownedByMe && !MusicProvider.isLibrary(playlist.id)
    body.append(playlistOwnNews(service, playlist))
    body.append(makeCard(service, playlist, back, tracks, bySongs = r.query["split"] == "songs", open = want == PlaylistsFor.MAKE))
    body.append(orderCard(service, playlist, back))
    body.append(shareLinkCard(r, service, playlist, tracks, back, open = want == PlaylistsFor.LINK))
    body.append(shareOneCard(r, tracks))
    if (service.requiresAuth) body.append("""<div class="card row"><div><b>${h(env.text("watch_title"))}</b><br><span class="muted">${h(env.text("watch_desc"))}</span></div>${watchButton(service, playlist, back)}</div>""")
    body.append(coverCard(service, playlist, back))
    if (owned && service.canRenamePlaylists) {
        body.append("""<form method="post" action="$back" class="card"><input type="hidden" name="action" value="rename"><label>${th("editor_name")}</label><input type="text" name="name" value="${h(playlist.name)}"><p><button class="secondary">${th("manage_rename")}</button></p></form>""")
    }
    val removable = playlist.ownedByMe && service.canWrite && service.canRemoveTracks
    body.append("""<form method="post" action="$back" class="card"><input type="hidden" name="action" value="remove">""")
    // Select all / None: plain links (the page works without JavaScript), the tracks drawn again ticked or not.
    val all = removable && r.query["all"] == "1"
    if (removable && tracks.size > 1) body.append("""<p class="muted"><a href="$back?all=1">${th("transfer_select_all")}</a> · <a href="$back">${th("sched_none")}</a></p>""")
    body.append("<ol>")
    tracks.take(1000).forEach { t ->
        val key = t.itemId ?: t.id
        body.append("<li>${if (removable) """<label class="check" style="margin:0;display:inline-flex"><input type="checkbox" name="t_${h(key)}"${if (all) " checked" else ""}> """ else ""}${h(t.artistLine)} — <b>${h(t.title)}</b>${if (t.available == false) " <span class=\"badge\">${th("web_unplayable")}</span>" else ""}${if (removable) "</label>" else ""}${shareOneButton(t, back)}</li>")
    }
    if (tracks.size > 1000) body.append("<li class=\"muted\">… ${th("web_more", tracks.size - 1000)}</li>")
    body.append("</ol>")
    if (removable && tracks.isNotEmpty()) body.append("""<p><button class="danger" onclick="return confirm('${h(Html.js(tx("web_take_the_ticked_out_of", playlist.name)))}')">${th("web_take_out_the_ticked_tracks")}</button></p>""")
    body.append("</form>")
    if (owned && service.canDeletePlaylists) {
        body.append("<p>" + Html.postButton(back, tx("web_delete_this_playlist"), "danger", fields = mapOf("action" to "delete"), confirm = tx("web_delete_on_this_cannot_be_undone", playlist.name, service.label(env))) + "</p>")
    }
    send(r.ex, 200, page(playlist.name, body.toString()))
}

/** [id] is a list of the library that a service keeps as one of its own: Liked songs, albums, artists, podcasts. What was played lately is only read: it is copied as songs. */
private fun keptAsAList(id: String) = MusicProvider.isLibrary(id) && id != MusicProvider.RECENT_ID

/**
 * One sync per ticked playlist to [r]'s "to" service, run now: a new playlist there, or for Liked songs, saved albums and
 * followed artists the same list there (as the app's Transfer). [lists] may be a [profile]'s, which is then followed if that is ticked. Where the service has no such list, that is said and nothing starts.
 */
private fun Web.transfer(r: Web.Req, from: MusicProvider, lists: List<Playlist>, profile: PublicProfile? = null) {
    val back = "/playlists/${q(from.id)}?" + (if (profile != null) "profile=${q(profile.id)}&" else "") + "err="
    // The ticked ids, as the multipart or urlencoded form sent them: "p" repeated keeps only the last in a map, so the page names each.
    val ticked = r.rawForm.filter { it.first == "p" }.map { it.second }.toSet()
    val folders = FolderChoice(r.rawForm)
    val picked = lists.filter { l -> l.id in ticked || l.folders.any { it.id in folders.whole } }
    val chosen = picked.map { it.id to it.name }
    val to = Providers.byId(r.form["to"].orEmpty())
        ?.takeIf { it.canWrite && (it.canCreatePlaylists || chosen.isNotEmpty() && chosen.all { (id, _) -> keptAsAList(id) }) && (!it.requiresAuth || it.isConnected(env)) }
        ?: return redirect(r.ex, "$back${q(tx("web_pick_a_service_that_can_create"))}")
    if (chosen.isEmpty()) return redirect(r.ex, "$back${q(tx("web_tick_the_playlists_to_copy"))}")
    val keep = r.form["keep"] == "on" || if (profile != null) folders.followProfile else folders.follow
    // The lists the sync editor offers there; Last.fm offers its loved tracks before it can write them.
    val library = to.libraryEntries(env, asTarget = true).associateBy { it.id }
    val locked = (to as? AudioscrobblerProvider)?.canLove(env) == false
    val refused = chosen.filter { (id, _) -> keptAsAList(id) && (id !in library || locked) }
    if (refused.isNotEmpty()) return send(r.ex, 200, page(tx("web_copy_to", to.label(env)), notCopied(from, to, refused, chosen - refused.toSet(), keep, if (locked) library[MusicProvider.LIKED_ID]?.description else null, folders.hidden)))
    val placing = folders.placing(to)
    for (pl in picked) {
        val id = pl.id; val name = pl.name
        val there = library[id]?.takeIf { keptAsAList(id) }
        val job = SyncJob(
            id = UUID.randomUUID().toString(), name = name,
            source = PlaylistRef(from.id, id, name), target = there?.let { PlaylistRef(to.id, it.id, it.name) } ?: PlaylistFolders.target(to, pl, placing),
            schedule = if (keep) Schedule.DAILY else Schedule.MANUAL,
        )
        env.store.upsertJob(job)
        runner.start(job)
    }
    fun full() = redirect(r.ex, "${PlaylistNews.PATH}?err=${q(env.text("folder_full", FolderSyncs.MAX))}")
    // The ones left out were in front of the person: only what comes later is new.
    if (profile != null && folders.followProfile) FolderSyncs.keep(env, from.id, profile.shelf, to.id, Schedule.DAILY, placing, lists.map { it.id }, kind = KeptKind.PROFILE) ?: return full()
    // A folder inside one that is kept too comes with it.
    if (profile == null && folders.follow) PlaylistFolders.groups(lists).filter { it.id in folders.whole && it.path.dropLast(1).none { f -> f.id in folders.whole } }
        .forEach { g -> FolderSyncs.keep(env, from.id, g.path, to.id, Schedule.DAILY, placing, g.playlists.map { it.id }) ?: return full() }
    env.log("transfer", "${chosen.size} playlists from ${from.label(env)} to ${to.label(env)}")
    redirect(r.ex, "/?ok=${q(tx("web_copying_playlists_to_each_is_a", chosen.size, to.label(env)))}")
}

/** What [to] cannot take ([why], or it has no such list), before anything is copied, with a button for the [rest]. */
private fun Web.notCopied(from: MusicProvider, to: MusicProvider, refused: List<Pair<String, String>>, rest: List<Pair<String, String>>, keep: Boolean, why: String?, folders: String): String {
    val base = "/playlists/${q(from.id)}"
    val asSongs = if (why == null && to.canCreatePlaylists && refused.any { it.first == MusicProvider.LIKED_ID })
        """<p class="muted">${th("web_to_have_your_liked_songs_there", """<a href="/syncs/new?src=${q(from.id)}&amp;srcPlaylist=${q(MusicProvider.LIKED_ID)}">""")}</p>""" else ""
    val hidden = rest.joinToString("") { (id, _) -> """<input type="hidden" name="p" value="${h(id)}">""" } +
        """<input type="hidden" name="to" value="${h(to.id)}">""" + (if (keep) """<input type="hidden" name="keep" value="on">""" else "") + folders
    return """<div class="card"><p>${th("web_nothing_was_copied_cannot_take", h(to.label(env)))}</p><ul>${refused.joinToString("") { "<li>${h(it.second)}</li>" }}</ul><p class="muted">${h(why ?: tx("web_it_has_no_such_list_to"))}</p>$asSongs
<form method="post" action="$base/transfer">$hidden<div class="actions">${if (rest.isNotEmpty()) "<button>${th("web_copy_the_rest", rest.size)}</button> " else ""}<a class="button secondary" href="$base">${th("nav_back")}</a></div></form></div>"""
}
