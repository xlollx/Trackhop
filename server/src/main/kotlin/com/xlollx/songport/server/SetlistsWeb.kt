package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Setlists
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Setlists of a playlist's artists ([Setlists]) on the page (Tools › Setlists), in the API
 * (GET /api/v1/setlists) and, through it, the command line and MCP. Only when asked: nothing runs
 * on a schedule. The setlist.fm key is the server's own setting (Settings), or the container's
 * SETLISTFM_API_KEY; without one there is nothing to ask. A setlist picked on the page becomes a
 * File playlist that "Send it to a service" takes anywhere.
 */
internal object SetlistTexts {
    val QUOTA get() = tx("web_todays_setlist_fm_limit_for_this")
    val REFUSED get() = tx("web_setlist_fm_refused_the_key_check")
    val NO_KEY get() = tx("web_setlists_need_a_setlist_fm_key")
    /** setlist.fm's terms: the source, with a link, wherever its data is shown. */
    const val ATTRIBUTION = "${Setlists.ATTRIBUTION} (${Setlists.HOME})"

    fun limited(shown: Int, total: Int) = tx("web_only_the_artists_the_playlist_holds", shown, total)
    fun unanswered(n: Int) = tp("web_setlist_fm_did_not_answer_for", n, n)

    fun notes(r: Setlists.Result): List<String> = listOfNotNull(
        NO_KEY.takeIf { !r.hasKey }, QUOTA.takeIf { r.quotaHit }, REFUSED.takeIf { r.keyRefused },
        limited(r.artists.size, r.total).takeIf { r.hasKey && r.total > r.artists.size },
        unanswered(r.unanswered).takeIf { r.unanswered > 0 },
    )
}

private fun Web.canReadForSetlists(p: MusicProvider) =
    (!p.requiresAuth || p.isConnected(env)) && !p.linkOnly && p.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING

/** The services a playlist can come from: the connected ones, and File. */
private fun Web.readableForSetlists(): List<MusicProvider> =
    (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { canReadForSetlists(it) }

private suspend fun Web.playlistsFor(p: MusicProvider): List<Playlist> = p.libraryEntries(env, false) + p.playlists(env)

private suspend fun Web.setlistsOf(p: MusicProvider, playlistId: String, picked: Set<String>? = null, progress: (Int, Int) -> Unit = { _, _ -> }): Setlists.Result {
    val r = Setlists.find(env, ArtistPicks.chosen(p.tracks(env, playlistId), picked), whole = picked == null, progress = progress)
    env.log("setlists", "${p.label(env)} / $playlistId: ${r.artists.count { it.setlists.isNotEmpty() }} of ${r.artists.size} artists with setlists")
    return r
}

internal fun setlistJson(s: Setlists.Setlist): JsonObject = buildJsonObject {
    put("id", s.id); put("artist", s.artist); put("date", s.date)
    put("venue", s.venue); put("city", s.city); put("country", s.country); put("tour", s.tour)
    put("url", s.url)
    put("songs", JsonArray(s.songs.map { song ->
        buildJsonObject {
            put("title", song.title)
            song.by?.let { put("coverOf", it) }
            put("tape", song.tape); put("encore", song.encore)
        }
    }))
    // What a playlist gets: the songs played, tapes left out, "Artist - Title".
    put("tracks", JsonArray(Setlists.tracks(s).map { JsonPrimitive("${it.artists.joinToString(", ")} - ${it.title}") }))
}

internal fun setlistsJson(r: Setlists.Result): JsonObject = buildJsonObject {
    put("artistsInPlaylist", r.total)
    put("artistsLookedUp", r.artists.size)
    put("key", r.hasKey)
    put("ownKey", r.ownKey)
    put("quotaReached", r.quotaHit)
    put("keyRefused", r.keyRefused)
    put("notes", JsonArray(SetlistTexts.notes(r).map { JsonPrimitive(it) }))
    put("artists", JsonArray(r.artists.map { a ->
        buildJsonObject {
            put("artist", a.artist)
            put("setlists", JsonArray(a.setlists.map { setlistJson(it) }))
        }
    }))
    put("attribution", SetlistTexts.ATTRIBUTION)
}

/** GET /api/v1/setlists?service=&playlist= */
internal fun Web.apiSetlists(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("setlists") || method != "GET") return false
    // One concert by its setlist.fm link (the official API, with a key).
    query["link"]?.trim()?.takeIf { it.isNotEmpty() }?.let { link ->
        val id = Setlists.idFromLink(link) ?: return true.also { error(400, "Not a link to a setlist on setlist.fm.") }
        if (Setlists.key(env) == null) return true.also { error(409, SetlistTexts.NO_KEY) }
        val s = runCatching { runBlocking { Setlists.byId(env, id) } }.getOrElse { return true.also { _ -> error(404, it.message ?: "Not found.") } }
            ?: return true.also { error(409, SetlistTexts.NO_KEY) }
        json(200, buildJsonObject { put("setlist", setlistJson(s)); put("tracks", JsonArray(Setlists.tracks(s).map { JsonPrimitive("${it.artists.joinToString(", ")} - ${it.title}") })); put("attribution", SetlistTexts.ATTRIBUTION) })
        return true
    }
    val able = readableForSetlists()
    val asked = query["service"] ?: query["connector"]
    val p = if (asked != null) Providers.byId(asked)?.takeIf { canReadForSetlists(it) } ?: return true.also { error(404, "No connected service \"$asked\": see GET /api/v1/services.") }
        else able.singleOrNull() ?: return true.also { error(400, "Say which service: ?service= one of ${able.joinToString(", ") { it.id }}.") }
    val wanted = query["playlist"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "Say which playlist: ?playlist= its id or name (GET /api/v1/services/${p.id}/playlists).") }
    val r = runCatching {
        runBlocking {
            val lists = playlistsFor(p)
            val pl = lists.firstOrNull { it.id == wanted } ?: lists.filter { it.name.equals(wanted, ignoreCase = true) }.singleOrNull()
                ?: return@runBlocking null
            setlistsOf(p, pl.id, ArtistPicks.of(emptyList(), query["artists"]))
        }
    }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
        ?: return true.also { error(404, "No playlist \"$wanted\" on ${p.label(env)} (or more than one with that name: use its id).") }
    json(200, setlistsJson(r))
    return true
}

/** Tools › Setlists: a service and a playlist, then the setlists as a background task; one saved as a File playlist. */
internal fun Web.setlistsPage(r: Web.Req) {
    val title = tx("discover_setlists_title")
    val params = if (r.method == "POST") r.form else r.query
    val body = StringBuilder(notice(r))
    // A setlist picked from a result: its songs as a File playlist, to send to any service.
    if (r.method == "POST" && r.form["action"] == "file") {
        val id = r.form["setlist"].orEmpty()
        val task = Tasks.start(title, "/tools/setlists", { env.log("setlists", it) }, env.owner, env.marks) { _ ->
            val s = SetlistSite.kept(id) ?: Setlists.byId(env, id) ?: return@start """<div class="card err">${h(SetlistTexts.NO_KEY)}</div>"""
            val tracks = Setlists.tracks(s)
            val file = LocalFilesProvider.importTracks(env, Setlists.playlistName(s), tracks)
            env.log("setlists", "${tracks.size} songs of setlist ${s.id} saved as $file")
            """<div class="card ok"><p>${th("web_songs_saved_as_the_file_playlist", tracks.size, h(file))}</p>
${transferForm(file, Setlists.playlistName(s))}
<p><a href="/syncs/new?src=${q(LocalFilesProvider.id)}&srcPlaylist=${q(file)}">${th("web_or_make_it_a_sync")}</a></p>
<p class="muted">${attributionHtml()}</p></div>"""
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    // setlist.fm's own site in a window of the iPhone app, without a key.
    if (r.method == "POST" && r.form["action"] == "browse" && SetlistSite.offered(env)) {
        val from = SetlistSite.start(r.form["artist"])
        val task = Tasks.start(title, "/tools/setlists", { env.log("setlists", it) }, env.owner, env.marks) { _ ->
            val s = SetlistSite.take(SetlistSite.open?.invoke(from) ?: return@start setlistSiteCard(), env)
            setlistsHtml(tx("web_from_a_setlist_fm_link"), Setlists.Result(listOf(Setlists.ArtistSetlists(s.artist, listOf(s))), 1, true, true, false, false))
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    // The File playlist of a setlist, once, to a service: a one-off transfer (Tools › Recent transfers).
    if (r.method == "POST" && r.form["action"] == "transfer") return startTransfer(r)
    // A setlist.fm link: that concert alone (the official API, with a key).
    params["link"]?.trim()?.takeIf { it.isNotEmpty() }?.let { link ->
        val id = Setlists.idFromLink(link) ?: return redirect(r.ex, "/tools/setlists?err=${q(tx("web_not_a_link_to_a_setlist"))}")
        val task = Tasks.start(title, "/tools/setlists", { env.log("setlists", it) }, env.owner, env.marks) { _ ->
            val s = Setlists.byId(env, id) ?: return@start """<div class="card err">${h(SetlistTexts.NO_KEY)}</div>"""
            setlistsHtml(tx("web_from_a_setlist_fm_link"), Setlists.Result(listOf(Setlists.ArtistSetlists(s.artist, listOf(s))), 1, true, Setlists.ownKey(env) != null, false, false))
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val able = readableForSetlists()
    if (able.isEmpty()) {
        body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        body.append(ToolLook.look(setlistSiteCard() + setlistLinkForm()))
        return send(r.ex, 200, page(title, body.toString()))
    }
    val intro = ToolLook.about(th("web_the_latest_setlists_of_a_playlists_2", setlistKeyLine()))
    val service = params["service"]?.let { id -> able.firstOrNull { it.id == id } }
    if (service == null) {
        val opts = able.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append(ToolLook.look("""<form method="get" action="/tools/setlists" class="card wt-form"><label>${th("editor_provider")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>""" + setlistSiteCard() + setlistLinkForm() + intro))
        return send(r.ex, 200, page(title, body.toString()))
    }
    val lists = runCatching { runBlocking { playlistsFor(service) } }
        .getOrElse { return send(r.ex, 200, page(title, """<div class="card err">${h(it.message)}</div>""")) }
    val playlist = params["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    if (r.method == "POST" && playlist != null) {
        val picked = pickedArtists(r)
        val task = Tasks.start(title, "/tools/setlists?service=${q(service.id)}&playlist=${q(playlist.id)}", { env.log("setlists", it) }, env.owner, env.marks) { t ->
            t.progress = tx("web_reading_the_playlist")
            val res = setlistsOf(service, playlist.id, picked) { done, total -> t.progress = tx("web_artist_of", minOf(done + 1, total), total) }
            setlistsHtml(playlist.name, res)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val opts = lists.joinToString("") { p -> """<option value="${h(p.id)}"${if (p.id == playlist?.id) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    body.append(ToolLook.look("""<form method="post" action="/tools/setlists" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find>$opts</select>
${artistPickFields(r, service, playlist?.id)}
<p class="wt-do"><button>${th("setlists_find")}</button> <a class="button secondary" href="/tools/setlists">${th("web_another_service")}</a></p></form>${setlistSiteCard()}$intro"""))
    send(r.ex, 200, page(title, body.toString()))
}

/** "From a setlist.fm link": one concert by its link. */
private fun Web.setlistLinkForm(): String =
    """<form method="get" action="/tools/setlists" class="card wt-form"><label for="sl">${th("web_a_setlist_fm_link")}</label><input type="url" id="sl" name="link" placeholder="https://www.setlist.fm/setlist/…" required><p class="wt-do"><button class="secondary">${th("web_open_the_setlist")}</button></p>${if (Setlists.key(env) == null) """<p class="muted">${th("web_needs_a_setlist_fm_key_add", """<a href="/settings#setlistfm">""")}</p>""" else ""}</form>"""

private fun Web.setlistKeyLine(): String = when {
    Setlists.ownKey(env) != null -> tx("web_setlist_fm_your_own_key")
    Setlists.key(env) != null -> tx("web_setlist_fm_the_key_given_to")
    else -> """${th("web_no_setlist_fm_key_yet_add", """<a href="/settings#setlistfm">""")}"""
}

/** setlist.fm's terms: the source with a followed link (no nofollow). */
private fun attributionHtml() = """<a href="${Setlists.HOME}" target="_blank" rel="noopener">${h(Setlists.ATTRIBUTION)}</a>"""

/** The result of a search, as the task's page shows it. */
private fun setlistsHtml(playlist: String, r: Setlists.Result): String = ToolLook.look(setlistsFound(playlist, r))

private fun setlistsFound(playlist: String, r: Setlists.Result): String = buildString {
    append("""<p class="muted" style="margin:0 4px 12px">${h(playlist)}</p>""")
    val notes = SetlistTexts.notes(r)
    if (notes.isNotEmpty()) {
        append("""<div class="card">""")
        notes.forEach { append("""<p class="muted">${h(it)}</p>""") }
        append("""<p><a href="/settings#setlistfm">${th("setlists_key_title")}</a></p></div>""")
    }
    if (!r.hasKey) return@buildString
    val (found, without) = r.artists.partition { it.setlists.isNotEmpty() }
    if (found.isEmpty()) append("""<div class="wt-none"><span class="ei">${PhoneLook.icon("schedule")}</span><p>${th("setlists_none")}</p></div>""")
    found.forEach { a ->
        append("""<div class="wt-h"><div><h2 class="wt-t">${h(a.artist)}</h2></div></div><div class="card wt-l">""")
        a.setlists.forEach { s ->
            val where = listOf(s.venue, s.city, s.country).filter { it.isNotBlank() }.joinToString(", ")
            val n = Setlists.tracks(s).size
            append("""<details><summary class="wt-s wt-e"><span><b>${h(s.date)}</b><small>${h(where)}</small><small>${if (s.tour.isNotBlank()) h(s.tour) + " · " else ""}${thp("tools_make_n_songs", n, n)}</small></span></summary><div class="wt-in"><ol>""")
            var encore = 0
            s.songs.forEach { song ->
                if (song.encore != encore) { encore = song.encore; if (encore > 0) append("""</ol><p class="muted">${th("setlists_encore")}</p><ol>""") }
                val cover = song.by?.let { " ${th("web_cover", h(it))}" }.orEmpty()
                if (song.tape) append("""<li class="muted">${h(song.title)}$cover · ${th("setlists_tape")}</li>""") else append("""<li>${h(song.title)}$cover</li>""")
            }
            append("""</ol><div class="wt-do">""")
            if (n > 0) append(Html.postButton("/tools/setlists", tx("web_save_as_a_file_playlist"), fields = mapOf("action" to "file", "setlist" to s.id)))
            if (s.url.isNotBlank()) append(""" <a href="${h(s.url)}" target="_blank" rel="noopener">${th("setlists_open")}</a>""")
            append("</div></div></details>")
        }
        append("</div>")
    }
    append(ToolLook.about(if (without.isEmpty()) "" else th("setlists_without", h(without.joinToString(", ") { it.artist })), attributionHtml()))
}

/** Settings › setlist.fm key: the card, and its form's handling. */
internal fun Web.setlistfmKeyCard(): String {
    val own = Setlists.ownKey(env) != null
    val state = when {
        own -> tx("web_your_own_key_is_saved")
        Setlists.key(env) != null -> tx("web_using_the_key_given_to_this_2")
        else -> th("web_no_key_tools_setlists_needs_one")
    }
    return """<form method="post" action="/settings" class="card" id="setlistfm"><input type="hidden" name="action" value="setlistfm"><h3>${th("setlists_key_title")}</h3>
<p class="muted">${th("web_for_tools_setlists_and_setlist_fm", state)}</p>
<ol class="muted">
<li>${th("web_make_a_free_setlist_fm_account", """<a href="${Setlists.SIGNUP_URL}" rel="noopener noreferrer" target="_blank">""")}</li>
<li>${th("web_signed_in_open_setlist_fms_api", """<a href="${Setlists.KEY_URL}" rel="noopener noreferrer" target="_blank">""")}</li>
<li>${th("web_give_it_any_name_trackhop_is", h(Setlists.KEY_DESCRIPTION))}</li>
<li>${th("web_setlist_fm_shows_your_key_paste")}</li>
</ol>
<label>${th("web_lidarr_key")}</label><input name="key" autocomplete="off" placeholder="${if (own) th("web_updater_token_kept") else ""}">
<p class="actions"><button>${th("web_lidarr_save")}</button>${if (own) """ <button name="remove" value="1" class="secondary">${th("remove")}</button>""" else ""}</p></form>"""
}

internal fun Web.saveSetlistfmKey(form: Map<String, String>) {
    when {
        form["remove"] == "1" -> Setlists.saveKey(env, "")
        !form["key"].isNullOrBlank() -> Setlists.saveKey(env, form["key"]!!)
    }
}
