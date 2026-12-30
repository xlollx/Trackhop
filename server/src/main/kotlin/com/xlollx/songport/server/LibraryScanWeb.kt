package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Duplicates
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Library scan (the app's LibraryScan): a look at a service's whole library, read only: the songs in
 * more than one of your playlists (different editions of a song too, as Duplicates finds them) and
 * the liked songs in none. One request per playlist, so on YouTube it weighs on the quota as much as
 * a full backup. Each list can be saved as a File playlist.
 */
internal object LibraryScanServer {
    data class Repeat(val track: Track, val playlists: List<String>)
    /** [playlistsUnread]: a playlist was not read, so a liked song shown in none may be in it (not a list to save). */
    data class Result(val service: String, val playlists: Int, val repeats: List<Repeat>, val orphanLiked: List<Track>, val failed: List<String>, val playlistsUnread: Boolean = false) {
        /** This scan, for the Save buttons of its page: a later scan does not answer them. */
        val scanId: String = java.util.UUID.randomUUID().toString()
    }

    val LIKED get() = tx("liked_songs")
    /** Who owns the liked songs in a scan: no playlist id is this. */
    private const val LIKED_KEY = "\u0000liked"

    /** The last scan of each service, for its Save buttons. */
    val last = ConcurrentHashMap<String, Result>()

    suspend fun run(env: Env, provider: MusicProvider, onProgress: (String) -> Unit = {}): Result {
        val lists = provider.playlists(env).filter { it.ownedByMe }
        // Each song's playlist by id: two playlists of one name are two, and a playlist named Liked songs is a playlist.
        val owner = IdentityHashMap<Track, String>()
        val names = HashMap<String, String>()
        val all = ArrayList<Track>()
        val failed = ArrayList<String>()
        var playlistsUnread = false
        var liked: List<Track> = emptyList()
        if (provider.supportsLikedSongs) {
            onProgress(LIKED)
            liked = try { provider.tracks(env, MusicProvider.LIKED_ID) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed += "$LIKED (${e.message})"; emptyList() }
            liked.forEach { owner[it] = LIKED_KEY; all += it }
        }
        for (pl in lists) {
            onProgress(pl.name)
            val tracks = try { provider.tracks(env, pl.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed += "${pl.name} (${e.message})"; playlistsUnread = true; continue }
            names[pl.id] = pl.name
            tracks.forEach { owner[it] = pl.id; all += it }
        }
        val repeats = ArrayList<Repeat>()
        val likedCovered = java.util.Collections.newSetFromMap(IdentityHashMap<Track, Boolean>())
        for (g in Duplicates.groups(all)) {
            val inPlaylists = g.mapNotNull { owner[it] }.filter { it != LIKED_KEY }.distinct()
            // The same song twice in one playlist is a duplicate, not a repeat across playlists.
            if (inPlaylists.size >= 2) repeats += Repeat(g.first { owner[it] != LIKED_KEY }, inPlaylists.map { names.getValue(it) })
            if (inPlaylists.isNotEmpty()) g.filter { owner[it] == LIKED_KEY }.forEach { likedCovered.add(it) }
        }
        return Result(provider.id, lists.size, repeats.sortedByDescending { it.playlists.size }, liked.filter { it !in likedCovered }, failed, playlistsUnread)
    }
}

private fun Web.scannable() = (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }

internal fun Web.scanPage(r: Web.Req) {
    val services = scannable()
    val title = tx("tools_scan_title")
    if (r.method == "POST") {
        val p = services.firstOrNull { it.id == r.form["service"] } ?: return redirect(r.ex, "/tools/scan?err=${q(tx("web_pick_a_connected_service"))}")
        when (r.form["action"]) {
            "save" -> {
                val res = LibraryScanServer.last[env.owner + p.id]?.takeIf { it.scanId == r.form["scan"] } ?: return redirect(r.ex, "/tools/scan?err=${q(tx("web_that_scan_is_no_longer_kept"))}")
                if (r.form["list"] != "repeats" && res.playlistsUnread) return redirect(r.ex, "/tools/scan?err=${q(tx("web_a_playlist_was_not_read_so"))}")
                val (name, tracks) = if (r.form["list"] == "repeats") tx("web_in_several_playlists", p.label(env)) to res.repeats.map { it.track } else tx("web_liked_in_no_playlist", p.label(env)) to res.orphanLiked
                val id = LocalFilesProvider.importTracks(env, name, tracks)
                return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist_songs", id, tracks.size))}")
            }
            else -> {
                val task = Tasks.startOnce(tx("web_of", title, p.label(env)), "/tools/scan", { env.log("scan", it) }, env.owner, env.marks) { t ->
                    val res = LibraryScanServer.run(env, p) { t.progress = tx("scan_reading", it) }
                    LibraryScanServer.last[env.owner + p.id] = res
                    scanHtml(p, res)
                } ?: return redirect(r.ex, "/tools/scan?err=${q(tx("web_that_library_is_already_being"))}")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
    }
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${th("web_a_look_at_a_services_whole")}</p>""")
    if (services.isEmpty()) body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
    else {
        val opts = services.joinToString("") { """<option value="${h(it.id)}"${if (it.id == r.query["service"]) " selected" else ""}>${h(it.label(env))}</option>""" }
        body.append("""<form method="post" action="/tools/scan" class="card"><label>${th("editor_provider")}</label><select name="service">$opts</select><p><button>${th("web_scan_2")}</button></p></form>""")
    }
    send(r.ex, 200, page(title, body.toString()))
}

private fun Web.scanHtml(p: MusicProvider, res: LibraryScanServer.Result): String = buildString {
    fun save(list: String) = Html.postButton("/tools/scan", tx("web_save_as_a_file_playlist"), "secondary", mapOf("action" to "save", "service" to p.id, "list" to list, "scan" to res.scanId))
    append("""<p class="muted">${th("web_playlists_read_2", h(p.label(env)), res.playlists)}</p>""")
    if (res.failed.isNotEmpty()) append("""<div class="card err">${th("finder_failed", h(res.failed.joinToString(", ")))}</div>""")
    append("""<div class="card"><h3>${th("web_in_several_playlists_2", res.repeats.size)}</h3>""")
    if (res.repeats.isEmpty()) append("""<p class="muted">${th("web_no_song_is_in_more_than")}</p>""")
    else {
        append("<ul>")
        res.repeats.take(300).forEach { append("""<li>${h(it.track.artistLine)} – ${h(it.track.title)} <span class="muted">· ${h(it.playlists.joinToString(", "))}</span></li>""") }
        if (res.repeats.size > 300) append("""<li class="muted">…${th("web_and_more", res.repeats.size - 300)}</li>""")
        append("</ul>").append(save("repeats"))
    }
    append("</div>")
    if (p.supportsLikedSongs) {
        append("""<div class="card"><h3>${th("web_liked_in_no_playlist_2", res.orphanLiked.size)}</h3>""")
        if (res.orphanLiked.isEmpty()) append("""<p class="muted">${th("web_every_liked_song_is_in_a")}</p>""")
        else {
            append("<ul>")
            res.orphanLiked.take(300).forEach { append("""<li>${h(it.artistLine)} – ${h(it.title)}</li>""") }
            if (res.orphanLiked.size > 300) append("""<li class="muted">…${th("web_and_more", res.orphanLiked.size - 300)}</li>""")
            append("</ul>")
            if (!res.playlistsUnread) append(save("liked"))
        }
        append("</div>")
    }
}

/** GET /services/{service}/scan: the scan, read now (a large library takes a while). */
internal fun Web.apiScan(method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!(rest.size == 3 && rest[0] == "services" && rest[2] == "scan" && method == "GET")) return false
    val p = scannable().firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "No connected service with that id: see GET /api/v1/services.") }
    val res = runCatching { runBlocking { LibraryScanServer.run(env, p) } }.getOrElse { return true.also { _ -> error(502, it.message ?: it.javaClass.simpleName) } }
    LibraryScanServer.last[env.owner + p.id] = res
    json(200, buildJsonObject {
        put("service", p.id); put("playlists", res.playlists)
        put("repeats", JsonArray(res.repeats.map { r -> buildJsonObject { put("track", trackRef(r.track)); put("playlists", JsonArray(r.playlists.map { JsonPrimitive(it) })) } }))
        put("likedInNoPlaylist", JsonArray(res.orphanLiked.map { trackRef(it) }))
        put("notRead", JsonArray(res.failed.map { JsonPrimitive(it) }))
    })
    return true
}
