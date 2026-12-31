package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ChangingPlaylists
import com.xlollx.songport.sync.KeptMerge
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/*
 * "New playlist from this one" › Merge › Keep it up to date ([KeptMerge]): the playlist page's fields and
 * what they make, POST /rules/merge (trackhop newfrom … merge --keep, the MCP tool merge_playlists).
 */

/** The fields under Merge: the tick, and with it what stays and how often. They show with CSS alone (a browser without :has() shows them all). */
internal fun Web.keepFields(p: MusicProvider, playlists: List<Playlist>): String {
    fun t(k: String, vararg a: Any) = h(env.text(k, *a))
    fun answer(v: String, on: Boolean) = """<label class="check"><input type="radio" name="songs" value="$v"${if (on) " checked" else ""}> <span><b>${t("merge_keep_$v")}</b><br><span class="muted">${t("merge_keep_${v}_desc")}</span></span></label>"""
    // Through Spotify's official connection these are empty or missing, and the merge would lack them without a word.
    val blind = p.serviceId == "spotify" && playlists.any { ChangingPlaylists.madeBySpotify(it.name) }
    return """<div class="mk-keep"><label class="check"><input type="checkbox" name="keep"> <span><b>${t("merge_keep")}</b><br><span class="muted">${t("merge_keep_desc")}</span></span></label>
<div class="mk-keep-more">${if (blind) """<p class="warn">${t("spotify_own_playlists_note")}</p>""" else ""}${if (p.canRemoveTracks) answer("now", true) + answer("all", false) else """<p>${t("merge_keep_no_removals", p.displayName)}</p><input type="hidden" name="songs" value="all">"""}
<h4>${t("merge_keep_often")}</h4>${timingFields(null, manual = false)}</div></div>
<style>.mk-keep{margin:0 0 12px 1.6em}.mk-keep-more{margin-left:1.6em}@supports selector(:has(a)){.mk:has(input[name=op][value=merge]:not(:checked)) .mk-keep,.mk-keep:has(input[name=keep]:not(:checked)) .mk-keep-more{display:none}}</style>"""
}

/** The merge the playlist page's form asks for, kept up to date, with its first run started: to the sync's page, which says what was made. */
internal fun Web.keepPost(r: Web.Req, p: MusicProvider, playlist: Playlist, back: String) {
    runCatching {
        val lists = listOf(playlist) + resolveOthers(p, playlist, r.rawForm.filter { it.first == "with" }.map { it.second })
        KeptMerge.make(env, p, mergeName(r.form["name"], playlist), lists, r.form["songs"] == "all" || !p.canRemoveTracks) { withTiming(it, r) }
    }.fold({ job ->
        runner.start(job)
        redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(KeptMerge.said(env, job, timingSaid(job)))}")
    }, { redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") })
}

private fun mergeName(typed: String?, first: Playlist) = typed?.trim()?.takeIf { it.isNotEmpty() } ?: PlaylistMake.defaultName("merge", first.name, PlaylistMake.Options())

/** POST /rules/merge: the rules and the sync, in one call. The first run is POST /syncs/{sync}/run, as for any sync: a token may be allowed one and not the other. */
internal fun Web.apiKeptMerge(b: JsonObject, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val p = b.text("service")?.let { Providers.byId(it) } ?: return error(404, "No service with that id: see GET /api/v1/services.")
    if (!usable(p)) return error(409, "${p.label(env)} is not connected.")
    val names = (b["playlists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { n -> n.isNotBlank() } }.orEmpty()
    val all = when (b.text("songs")?.lowercase()) { null, "now" -> false; "all" -> true; else -> return error(400, "\"songs\" is now or all.") }
    if (names.size < 2) return error(400, env.text("merge_keep_two"))
    val listed = try { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } } catch (e: Exception) { return error(502, e.message ?: e.javaClass.simpleName) }
    val lists = names.map { n ->
        listed.firstOrNull { it.id == n } ?: listed.filter { it.name.equals(n, ignoreCase = true) }.singleOrNull() ?: return error(400, "${p.label(env)} has no playlist \"$n\".")
    }
    val job: SyncJob = try {
        KeptMerge.make(env, p, mergeName(b.text("name"), lists.first()), lists, all) {
            timed(Timing.apply(it, KeptMerge.EVERY, null, emptyList()), b).also { j -> require(Timing.scheduled(j)) { "Kept up to date, it runs by itself: \"schedule\" cannot be manual." } }
        }
    } catch (e: Exception) {
        return error(400, e.message ?: "Wrong request.")
    }
    env.log("api", "created sync ${job.name}")
    json(201, buildJsonObject {
        put("sync", Api.job(env, env.store.job(job.id) ?: job, false))
        RulesProvider.list(env, job.source.playlistId.orEmpty())?.let { put("rules", RulesServer.json(env, it)) }
        put("says", KeptMerge.said(env, job, Timing.describe(job)))
    })
}

/** POST /rules/likes: the likes of every connected service in a new playlist, by date ([KeptMerge.likesByDate]). As /rules/merge, its first run is asked for apart. */
internal fun Web.apiLikesByDate(b: JsonObject, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val p = b.text("service")?.let { Providers.byId(it) } ?: return error(404, "No service with that id: see GET /api/v1/services.")
    if (!usable(p)) return error(409, "${p.label(env)} is not connected.")
    val job: SyncJob = try {
        KeptMerge.likesByDate(env, p, b.text("name").orEmpty()) {
            timed(Timing.apply(it, KeptMerge.EVERY, null, emptyList()), b).also { j -> require(Timing.scheduled(j)) { "Kept up to date, it runs by itself: \"schedule\" cannot be manual." } }
        }
    } catch (e: Exception) {
        return error(400, e.message ?: "Wrong request.")
    }
    env.log("api", "created sync ${job.name}")
    json(201, buildJsonObject {
        put("sync", Api.job(env, env.store.job(job.id) ?: job, false))
        RulesProvider.list(env, job.source.playlistId.orEmpty())?.let { put("rules", RulesServer.json(env, it)) }
        put("says", KeptMerge.likesSaid(env, job, Timing.describe(job)))
    })
}
