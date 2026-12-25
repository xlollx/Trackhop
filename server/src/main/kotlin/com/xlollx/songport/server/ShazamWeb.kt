package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceMarks
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ShazamLibrary
import java.util.UUID

/** Shazam's mark on a Shazam sync's card, as the radio marks a radio sync (Simple Icons, CC0). */
internal val SHAZAM_ICON get() = """<svg class="kind" viewBox="0 0 24 24" width="18" height="18" aria-label="${th("shazam_badge_desc")}" role="img"><path fill="#0088FF" d="${ServiceMarks.SHAZAM}"/></svg>"""

/** Shazam's playlist on a connected account, or why it was not found. */
private class ShazamFind(val host: MusicProvider?, val playlist: Playlist?, val hosts: List<MusicProvider>, val errors: List<String>)

/**
 * Looks for the playlist the Shazam app fills ("My Shazam Tracks") on every connected account that
 * can hold it. On the server that is Spotify, with its key or through the web player; Apple Music
 * signs in only in the app.
 */
private fun Web.findShazam(): ShazamFind {
    val hosts = Providers.connectors().filter { ShazamLibrary.canHost(it.serviceId) && it.isConnected(env) }
    val errors = ArrayList<String>()
    for (p in hosts) {
        val lists = runCatching { runBlocking { p.playlists(env) } }
        lists.exceptionOrNull()?.let { errors += "${p.label(env)}: ${it.message}" }
        ShazamLibrary.find(lists.getOrDefault(emptyList()))?.let { return ShazamFind(p, it, hosts, errors) }
    }
    return ShazamFind(null, null, hosts, errors)
}

/**
 * New Shazam sync: Shazam's playlist found on a connected Spotify (or how to have Shazam keep one),
 * then the service and the playlist to bring the Shazams to. Hourly unless changed.
 */
internal fun Web.shazamNew(r: Web.Req) {
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p>${th("web_every_song_you_shazam_in_a", SHAZAM_ICON)}</p></div>""")
    val found = findShazam()
    found.errors.forEach { body.append("""<div class="card err">${h(it)}</div>""") }
    val src = found.host
    val shazam = found.playlist
    if (src == null || shazam == null) {
        body.append(
            """<div class="card"><h3>${th("shazam_howto_title")}</h3>
<p>${th("web_in_the_shazam_app_open_settings", h(ShazamLibrary.NAME))}</p>
${if (found.hosts.isEmpty()) """<p>${th("web_then_connect_the_same_spotify", """<a href="/connectors">""")}</p>""" else ""}
<p class="muted">${th("web_apple_music_works_too_in_the")}</p>
<p><a class="button" href="/syncs/shazam">${th("shazam_howto_retry")}</a></p></div>""",
        )
        return send(r.ex, 200, page(tx("web_new_shazam_sync_2"), body.toString()))
    }
    val count = if (shazam.trackCount >= 0) " (${shazam.trackCount} ${if (shazam.trackCount == 1) "track" else "tracks"})" else ""
    body.append("""<div class="card"><p>${th("web_your_shazams_on", SHAZAM_ICON, h(shazam.name), h(src.label(env)), count)}</p></div>""")
    val dst = r.query["dst"]?.let { Providers.byId(it) }?.takeIf { it.canWrite }
    if (dst == null) {
        val options = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && it.canWrite }
            .joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append("""<form method="get" action="/syncs/shazam" class="card"><label>${th("web_bring_them_to")}</label><select name="dst">$options</select><p><button>${th("diy_next")}</button></p></form>""")
        return send(r.ex, 200, page(tx("web_new_shazam_sync_2"), body.toString()))
    }
    val lists = runCatching { runBlocking { dst.libraryEntries(env, true) + dst.playlists(env).filter { it.ownedByMe } } }
    lists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(dst.label(env))}: ${h(it.message)}</div>""") }
    fun opts(ps: List<Playlist>) = ps.filterNot { it.id == shazam.id && dst.id == src.id }
        .joinToString("") { """<option value="${h(it.id)}">${h(it.name)}${if (it.trackCount >= 0) " (${it.trackCount})" else ""}</option>""" }
    val schedules = Schedule.values().joinToString("") { """<option value="${it.name}"${if (it == Schedule.HOURLY) " selected" else ""}>${h(scheduleName(it))}</option>""" }
    body.append(
        """<form method="post" action="/syncs/shazam" class="card">
<input type="hidden" name="src" value="${h(src.id)}"><input type="hidden" name="srcPlaylist" value="${h(shazam.id)}"><input type="hidden" name="dst" value="${h(dst.id)}">
<label>${th("web_to_service", h(dst.label(env)))}</label><select name="dstPlaylist" data-find>${if (dst.canCreatePlaylists) """<option value="">${th("web_a_new_playlist_2", h(shazam.name))}</option>""" else ""}${opts(lists.getOrDefault(emptyList()))}</select>
${synologyField(dst)}
<label>${th("web_name_of_the_sync_optional")}</label><input type="text" name="name" placeholder="${h(shazam.name)}">
<label>${th("bulk_schedule")}</label><select name="schedule">$schedules</select>
<label class="check"><input type="checkbox" name="mirror"> ${th("web_mirror_removals_a_song_removed_from")}</label>
<p class="pin"><button>${th("tools_make_run")}</button> <a class="button secondary" href="/syncs/shazam">${th("nav_back")}</a></p></form>""",
    )
    send(r.ex, 200, page(tx("web_new_shazam_sync_2"), body.toString()))
}

internal fun Web.shazamCreate(r: Web.Req) {
    val src = Providers.byId(r.form["src"].orEmpty())?.takeIf { ShazamLibrary.canHost(it.serviceId) && it.isConnected(env) }
        ?: return redirect(r.ex, "/syncs/shazam?err=${q(tx("web_connect_the_spotify_account_shazam"))}")
    val dst = Providers.byId(r.form["dst"].orEmpty())?.takeIf { it.canWrite }
        ?: return redirect(r.ex, "/syncs/shazam?err=${q(tx("web_pick_where_to_bring_your_shazams"))}")
    val back = "/syncs/shazam?dst=${q(dst.id)}"
    // Only Shazam's own playlist, as the service lists it: the id is never taken as typed.
    val shazam = runCatching { runBlocking { ShazamLibrary.find(src.playlists(env)) } }
        .getOrElse { return redirect(r.ex, "$back&err=${q("${src.label(env)}: ${it.message}")}") }
        ?.takeIf { it.id == r.form["srcPlaylist"] }
        ?: return redirect(r.ex, "/syncs/shazam?err=${q(tx("web_shazams_playlist_is_not_on_any", src.label(env)))}")
    if (writesToSynology(dst) && r.form["synologyAck"] != "on") return redirect(r.ex, "$back&err=${q(env.text("synology_write_warning_body") + " " + env.text("synology_write_understand") + "?")}")
    val dstId = r.form["dstPlaylist"].orEmpty().ifBlank { null }
    if (dstId == null && !dst.canCreatePlaylists) return redirect(r.ex, "$back&err=${q(tx("web_pick_a_playlist"))}")
    if (dstId == shazam.id && dst.id == src.id) return redirect(r.ex, "$back&err=${q(tx("web_pick_another_playlist"))}")
    val dstName = dstId?.let { id ->
        runCatching { runBlocking { (dst.libraryEntries(env, true) + dst.playlists(env).filter { it.ownedByMe }).firstOrNull { it.id == id }?.name } }
            .getOrElse { return redirect(r.ex, "$back&err=${q("${dst.label(env)}: ${it.message}")}") }
            ?: return redirect(r.ex, "$back&err=${q(tx("web_pick_a_playlist"))}")
    } ?: shazam.name
    val job = SyncJob(
        id = UUID.randomUUID().toString(),
        name = r.form["name"].orEmpty().trim().ifBlank { shazam.name },
        source = PlaylistRef(src.id, shazam.id, shazam.name),
        target = PlaylistRef(dst.id, dstId, dstName),
        schedule = runCatching { Schedule.valueOf(r.form["schedule"].orEmpty()) }.getOrDefault(Schedule.HOURLY),
        mirrorRemovals = r.form["mirror"] == "on",
        shazam = true,
    )
    env.store.upsertJob(job)
    env.log("web", "new Shazam sync: ${src.label(env)}: ${shazam.name} → ${dst.label(env)}: $dstName")
    redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(tx("web_created_every_song_you_shazam", dstName))}")
}
