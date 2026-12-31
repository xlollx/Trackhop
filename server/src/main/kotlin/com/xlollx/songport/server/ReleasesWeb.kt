package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.NewReleasesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.NewReleases
import java.util.UUID

/**
 * Tools › New releases, as the app's Discover page: a playlist of a connected service, a window of
 * 7, 30 or 90 days and, if wanted, what is announced; the albums, EPs and singles its artists put
 * out ([NewReleases]). The search runs as a [Tasks] task (a minute for fifty artists: MusicBrainz
 * answers once a second). From the result: the tracks saved as a File playlist to send to any
 * service, or a weekly sync that fills a new playlist there ([NewReleasesProvider]).
 */
internal fun Web.releasesTool(r: Web.Req) {
    val title = tx("releases_label")
    val note = tx("web_the_new_albums_eps_and_singles_2")
    val sources = Providers.connectors().filter { it.requiresAuth && it.isConnected(env) && !it.linkOnly && it.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING }
    val params = if (r.method == "POST") r.form else r.query
    val service = params["service"]?.let { id -> sources.firstOrNull { it.id == id } }
        ?: return send(r.ex, 200, page(title, notice(r) + ToolLook.look(serviceFormFor("/tools/releases", sources) + ToolLook.about(h(note)))))
    val lists = runCatching { runBlocking { service.libraryEntries(env, false) + service.playlists(env) } }
        .getOrElse { return send(r.ex, 200, page(title, """<div class="card err">${h(service.label(env))}: ${h(it.message)}</div>""")) }
    val playlist = params["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    val days = params["days"]?.toIntOrNull()?.takeIf { it in NewReleases.WINDOWS } ?: 30
    val upcoming = params["upcoming"] == "on" || params["upcoming"] == "true"
    if (playlist == null) {
        val opts = lists.joinToString("") { p -> """<option value="${h(p.id)}">${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
        val windows = NewReleases.WINDOWS.joinToString("") { d -> """<option value="$d"${if (d == days) " selected" else ""}>${th("web_last_days", d)}</option>""" }
        return send(r.ex, 200, page(title, notice(r) + ToolLook.look("""<form method="post" action="/tools/releases" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find>$opts</select>
<label>${th("web_released_in_the")}</label><select name="days">$windows</select>
<label class="check"><input type="checkbox" name="upcoming"> ${th("web_also_what_is_announced_coming_soon")}</label>
<p class="wt-do"><button>${th("releases_find")}</button> <a class="button secondary" href="/tools/releases">${th("nav_back")}</a></p></form>""" + ToolLook.about(h(note)))))
    }
    if (r.method != "POST") return redirect(r.ex, "/tools/releases?service=${q(service.id)}")
    val name = env.text("releases_playlist_name", playlist.name)
    val back = "/tools/releases?service=${q(service.id)}"
    when (r.form["action"]) {
        // Every week: a sync from the "New releases" source to a new playlist, keeping every track it ever added.
        "weekly" -> {
            val dst = Providers.byId(r.form["target"].orEmpty())?.takeIf { usable(it) && it.canWrite && it.canCreatePlaylists }
                ?: return redirect(r.ex, "$back&err=${q(tx("web_pick_a_service_that_can_make"))}")
            val job = SyncJob(
                id = UUID.randomUUID().toString(), name = name,
                source = PlaylistRef(NewReleasesProvider.SERVICE, NewReleasesProvider.id(days, service.id, playlist.id), name),
                target = PlaylistRef(dst.id, null, name),
                schedule = Schedule.WEEKLY, archive = true,
            )
            env.store.upsertJob(job)
            env.log("releases", "weekly sync ${job.name} to ${dst.label(env)}")
            return redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(tx("web_sync_created_every_week_it_adds", dst.label(env)))}")
        }
        // Now: the tracks of the releases, as a File playlist that "Send to a service" takes anywhere.
        "file" -> {
            val task = Tasks.start(title, back, { env.log("releases", it) }, env.owner, env.marks) { t ->
                val found = NewReleases.find(env, NewReleases.artists(service.tracks(env, playlist.id)), days, upcoming = false) { done, total -> t.progress = tx("web_checking_artists_of", done, total) }
                val tracks = NewReleases.tracksOf(env, found.releases) { done, total -> t.progress = tx("web_reading_the_tracks_of", done, total) }
                if (tracks.isEmpty()) return@start """<div class="card">${th("releases_no_tracks")}</div>"""
                val id = LocalFilesProvider.importTracks(env, name, tracks)
                env.log("releases", "${tracks.size} tracks saved as $id")
                """<div class="card ok"><p>${th("web_tracks_saved_as_the_file_playlist", tracks.size, h(id))}</p>
<p><a class="button" href="/syncs/new?src=${q(LocalFilesProvider.id)}&srcPlaylist=${q(id)}">${th("web_send_it_to_a_service")}</a></p></div>"""
            }
            return redirect(r.ex, "/tools/task/${q(task.id)}")
        }
    }
    val targets = Providers.connectors().filter { usable(it) && it.canWrite && it.canCreatePlaylists && it.id != LocalFilesProvider.id }
    val task = Tasks.start(title, back, { env.log("releases", it) }, env.owner, env.marks) { t ->
        val artists = NewReleases.artists(service.tracks(env, playlist.id))
        val found = NewReleases.find(env, artists, days, upcoming) { done, total -> t.progress = tx("web_checking_artists_of", done, total) }
        releasesResult(service.id, playlist.id, playlist.name, days, found, targets.map { it.id to it.label(env) })
    }
    redirect(r.ex, "/tools/task/${q(task.id)}")
}

private fun Web.serviceFormFor(action: String, providers: List<com.xlollx.songport.providers.MusicProvider>): String {
    if (providers.isEmpty()) return """<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>"""
    val opts = providers.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
    return """<form method="get" action="$action" class="card wt-form"><label>${th("editor_provider")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>"""
}

private fun releasesResult(
    service: String, playlist: String, playlistName: String, days: Int, found: NewReleases.Result, targets: List<Pair<String, String>>,
): String {
    val sb = StringBuilder()
    if (found.unanswered > 0) sb.append("""<div class="card err">${th("web_of_artists_could_not_be_checked", found.unanswered, found.artists.size)}</div>""")
    if (found.releases.isEmpty()) sb.append("""<div class="card">${th("web_nothing_new_from_the_artists_of", found.artists.size, h(playlistName), days)}</div>""")
    else {
        val fields = mapOf("service" to service, "playlist" to playlist, "days" to days.toString())
        sb.append(ToolLook.top(
            found.releases.size, "", Html.postButton("/tools/releases", tx("web_save_the_tracks_as_a_file"), fields = fields + ("action" to "file")),
            html = th("web_new_releases_from_the_artists_of", found.releases.size, found.artists.size, h(playlistName), days),
        ))
        sb.append(ToolLook.rows(found.releases.map { r ->
            val tag = if (NewReleases.isUpcoming(r)) """<span class="badge">${th("web_coming_soon")}</span>""" else ""
            """<div class="wt-s wt-e"><span><b><a href="${h(r.link)}" target="_blank" rel="noopener">${h(r.title)}</a></b><small>${h(r.artist)} · ${r.type.name.lowercase()} · ${h(r.date)}</small></span>$tag</div>"""
        }))
    }
    if (targets.isNotEmpty()) {
        val opts = targets.joinToString("") { (id, label) -> """<option value="${h(id)}">${h(label)}</option>""" }
        sb.append("""<form method="post" action="/tools/releases" class="card wt-form wt-gap"><p>${th("web_every_week_a_sync_adds_what", days)}</p>
<input type="hidden" name="action" value="weekly"><input type="hidden" name="service" value="${h(service)}"><input type="hidden" name="playlist" value="${h(playlist)}"><input type="hidden" name="days" value="$days">
<label>${th("bulk_on")}</label><select name="target">$opts</select><p class="wt-do"><button class="secondary">${th("web_stats_backup_weekly")}</button></p></form>""")
    }
    return ToolLook.look(sb.toString())
}
