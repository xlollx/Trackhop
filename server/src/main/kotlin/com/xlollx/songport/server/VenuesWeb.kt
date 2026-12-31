package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ConcertDiary
import com.xlollx.songport.sync.Concerts
import com.xlollx.songport.sync.Setlists
import com.xlollx.songport.sync.Venues
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Venues you follow and your concert diary (the app's VenuesPage and ConcertDiaryPage): the clubs and
 * halls you follow, with their nights in the coming weeks (Ticketmaster and MusicBrainz) and the
 * concerts in your city; and the concerts you went to, as setlist.fm lists them for your user name,
 * each night's songs ready to become a playlist.
 */
internal fun Web.venuesPage(r: Web.Req) {
    val back = "/tools/venues"
    val s = env.store.data.settings
    if (r.method == "POST") {
        when (r.form["action"]) {
            "follow" -> {
                val v = Venues.Venue(r.form["id"].orEmpty(), r.form["name"].orEmpty(), r.form["city"].orEmpty(), r.form["country"].orEmpty())
                if (v.id.isNotBlank()) env.store.updateSettings { it.copy(followedVenues = Venues.toggle(it.followedVenues, v)) }
            }
            "city" -> env.store.updateSettings { it.copy(concertCity = r.form["city"].orEmpty().trim()) }
        }
        return redirect(r.ex, back)
    }
    val body = StringBuilder(notice(r))
    // What the page is about goes at its end, after what it has (ToolLook).
    fun done() = send(r.ex, 200, page(tx("venues_tab"), ToolLook.look(body.append(ToolLook.about(th("web_the_clubs_and_halls_you_follow", Venues.WEEKS, """<a href="/tools/diary">"""))).toString())))
    // Search a venue.
    val query = r.query["q"].orEmpty()
    val country = r.query["country"]?.let { Concerts.country(it) } ?: Concerts.savedCountry(env) ?: "IT"
    body.append("""<form method="get" action="$back" class="card wt-form"><h2 class="wt-t wt-lab">${th("web_follow_a_venue")}</h2><div class="finder"><input type="search" name="q" value="${h(query)}" placeholder="${th("web_a_club_or_a_hall")}" aria-label="${th("web_find_a_venue")}"> <input type="text" name="country" value="${h(country)}" style="max-width:5em" aria-label="${th("web_country_code")}"></div><p class="wt-do"><button>${th("sonic_find")}</button></p></form>""")
    fun follow(v: Venues.Venue, label: String) = Html.postButton(back, label, "secondary", mapOf("action" to "follow", "id" to v.id, "name" to v.name, "city" to v.city, "country" to v.country))
    fun line(v: Venues.Venue) = listOf(v.city, v.country).filter { it.isNotBlank() }.joinToString(", ")
    if (query.isNotBlank()) {
        val found = runCatching { runBlocking { Venues.search(env, query, country) } }.getOrElse { emptyList() }
        if (found.isEmpty()) body.append("""<p class="muted wt-all">${th("web_nothing_found")}</p>""")
        else body.append(ToolLook.rows(found.take(15).map { v -> ToolLook.song(v.name, line(v), follow(v, if (Venues.isFollowed(s.followedVenues, v)) tx("web_unfollow") else tx("alerts_add"))) }))
    }
    body.append("""<form method="post" action="$back" class="card wt-form wt-gap"><input type="hidden" name="action" value="city"><label for="vcity">${th("web_your_city_for_the_concerts_near")}</label><input type="text" id="vcity" name="city" value="${h(s.concertCity)}" placeholder="${th("web_milan")}"><p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
    if (s.followedVenues.isEmpty() && s.concertCity.isBlank()) return done()
    fun head(words: String) = body.append("""<div class="wt-h"><h2 class="wt-t">$words</h2></div>""")
    head(th("web_venues_you_follow"))
    if (s.followedVenues.isEmpty()) body.append("""<p class="muted wt-all">${th("web_none_yet")}</p>""")
    else body.append(ToolLook.rows(s.followedVenues.map { v -> ToolLook.song(v.name, v.city, Html.postButton(back, tx("web_unfollow"), "link", mapOf("action" to "follow", "id" to v.id, "name" to v.name))) }))
    val up = runCatching { runBlocking { Venues.upcoming(env, s.followedVenues, s.concertCity, Concerts.savedCountry(env) ?: country) } }.getOrNull()
    if (up == null) body.append("""<div class="card err">${th("web_the_venues_could_not_be_read")}</div>""")
    else {
        head(th("web_the_coming_nights"))
        if (up.nights.isEmpty()) body.append("""<p class="muted wt-all">${th("web_no_date_in_the_next_weeks", Venues.WEEKS)}${if (!up.ticketmaster) " ${th("web_with_a_ticketmaster_key_settings")}" else ""}</p>""")
        else body.append(ToolLook.rows(up.nights.map { n ->
            val where = listOf(n.event.date, n.event.venue.ifBlank { n.venue?.name.orEmpty() }, n.event.city).filter { it.isNotBlank() }.joinToString(" · ")
            ToolLook.song(n.event.artist, where, if (n.event.url.isNotBlank()) """<a href="${h(n.event.url)}" target="_blank" rel="noopener">${th("web_tickets")}</a>""" else "")
        }))
        if (up.unanswered > 0) body.append("""<p class="muted wt-foot">${th("web_did_not_answer_try_again_later", up.unanswered)}</p>""")
    }
    done()
}

internal fun Web.diaryPage(r: Web.Req) {
    val back = "/tools/diary"
    if (r.method == "POST") {
        when (r.form["action"]) {
            "file" -> {
                val f = r.files["file"]?.bytes?.takeIf { it.isNotEmpty() } ?: return redirect(r.ex, "$back?err=${q(tx("web_choose_a_file"))}")
                val done = runCatching { importDiary(f) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") }
                return redirect(r.ex, "$back?ok=${q(env.text("diary_file_done", done.added, done.known, done.skipped))}")
            }
            "forget-file" -> { ConcertDiary.forgetImported(env); return redirect(r.ex, back) }
            "user" -> { ConcertDiary.saveUser(env, r.form["user"].orEmpty()); return redirect(r.ex, back) }
            "playlist" -> {
                val d = ConcertDiary.kept(env) ?: return redirect(r.ex, back)
                val s = d.concerts.firstOrNull { it.id == r.form["setlist"] } ?: return redirect(r.ex, back)
                val id = LocalFilesProvider.importTracks(env, Setlists.playlistName(s), Setlists.tracks(s))
                return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist", id))}")
            }
            "heard" -> {
                val d = ConcertDiary.kept(env) ?: return redirect(r.ex, back)
                val id = LocalFilesProvider.importTracks(env, tx("diary_playlist_heard"), ConcertDiary.heard(d.concerts))
                return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist", id))}")
            }
            else -> {
                val task = Tasks.startOnce(tx("web_concert_diary"), back, { env.log("diary", it) }, env.owner, env.marks) { t ->
                    val d = ConcertDiary.read(env, refresh = true) { done, n -> t.progress = tx("web_page_of", done, n) }
                    """<div class="card ok">${th("web_concerts_read_see_them", d.concerts.size, """<a href="$back">""")}</div>"""
                } ?: return redirect(r.ex, "$back?err=${q(tx("web_already_reading"))}")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
    }
    val body = StringBuilder(notice(r))
    if (Setlists.key(env) == null) body.append("""<div class="card">${th("web_needs_a_setlist_fm_key_add", """<a href="/settings#setlistfm">""")}</div>""")
    body.append("""<form method="post" action="$back" class="card wt-form"><input type="hidden" name="action" value="user"><label for="duser">${th("diary_user_field")}</label><input type="text" id="duser" name="user" value="${h(ConcertDiary.user(env).orEmpty())}"><p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
    val ownFile = ConcertDiary.imported(env).isNotEmpty()
    body.append("""<form method="post" action="$back" enctype="multipart/form-data" class="card wt-form"><input type="hidden" name="action" value="file"><label for="dfile">${h(env.text("diary_file_button"))}</label><input type="file" id="dfile" name="file" accept=".csv,.tsv,.txt,text/csv"><p class="wt-do"><button class="secondary">${h(env.text("diary_file_button"))}</button></p><p class="muted">${h(env.text("diary_file_hint"))}</p></form>""")
    if (ownFile) body.append("""<p>${Html.postButton(back, env.text("diary_file_remove"), "link", mapOf("action" to "forget-file"), confirm = env.text("diary_file_remove") + "?")}</p>""")
    val d = ConcertDiary.kept(env)
    if (ConcertDiary.user(env) != null) {
        body.append("""<p>${Html.postButton(back, if (d == null) tx("web_read_my_diary") else tx("web_read_it_again"), "", mapOf("action" to "read"))}</p>""")
    }
    if (d != null) {
        val st = ConcertDiary.stats(d.concerts)
        body.append("""<div class="card"><div class="stats"><p class="stat"><b>${st.concerts}</b><span class="muted">${th("diary_stat_concerts")}</span></p><p class="stat"><b>${st.artists}</b><span class="muted">${th("diary_stat_artists")}</span></p><p class="stat"><b>${st.venues}</b><span class="muted">${th("diary_stat_venues")}</span></p></div>""")
        st.topArtist?.let { body.append("""<p class="muted">${th("web_seen_most_times", h(it), st.topTimes)}${st.firstYear?.let { y -> " · ${th("stats_card_since", y)}" } ?: ""}</p>""") }
        body.append("""<p>${Html.postButton(back, tx("web_every_song_i_heard_live_as"), "secondary", mapOf("action" to "heard"))}</p></div>""")
        for ((year, list) in ConcertDiary.byYear(d.concerts)) {
            body.append("""<div class="wt-h"><h2 class="wt-t">$year</h2></div>""")
            body.append(ToolLook.rows(list.map { s ->
                val n = Setlists.tracks(s).size
                ToolLook.song(s.artist, listOf(s.venue, s.city).filter { it.isNotBlank() }.joinToString(", ") + " · ${s.date} · ${tx("web_songs", n)}",
                    if (n > 0) Html.postButton(back, tx("web_save_as_a_file_playlist"), "link", mapOf("action" to "playlist", "setlist" to s.id)) else "")
            }))
        }
    }
    send(r.ex, 200, page(tx("web_concert_diary"), ToolLook.look(body.append(ToolLook.about(th("web_the_concerts_you_went_to_as_2", """<a href="/tools/venues">"""))).toString())))
}

/** The concerts of a CSV file added to the diary; a file without the two columns it needs says so in words. */
private fun Web.importDiary(bytes: ByteArray): ConcertDiary.Imported = try {
    ConcertDiary.importCsv(env, com.xlollx.songport.sync.PlaylistFiles.decode(bytes))
} catch (e: com.xlollx.songport.sync.ConcertCsv.NoColumns) {
    throw IllegalArgumentException(env.text("diary_file_columns"))
}

/** GET/POST/DELETE /venues, GET/POST /diary */
internal fun Web.apiVenues(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    fun venue(v: Venues.Venue) = buildJsonObject { put("id", v.id); put("name", v.name); put("city", v.city); put("country", v.country) }
    when {
        rest == listOf("venues") && method == "GET" -> {
            val s = env.store.data.settings
            val nights = if (query["nights"] == "true") runCatching { runBlocking { Venues.upcoming(env, s.followedVenues, s.concertCity, Concerts.savedCountry(env) ?: "IT") } }.getOrNull() else null
            json(200, buildJsonObject {
                put("venues", JsonArray(s.followedVenues.map(::venue))); put("city", s.concertCity)
                put("nights", nights?.let { u -> JsonArray(u.nights.map { n -> buildJsonObject { put("date", n.event.date); put("artist", n.event.artist); put("venue", n.event.venue); put("city", n.event.city); put("url", n.event.url) } }) } ?: JsonNull)
            })
        }
        rest == listOf("venues", "search") && method == "GET" -> {
            val q = query["q"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "q= the venue's name.") }
            val found = runCatching { runBlocking { Venues.search(env, q, Concerts.country(query["country"]) ?: Concerts.savedCountry(env) ?: "IT") } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
            json(200, JsonArray(found.map(::venue)))
        }
        rest == listOf("venues") && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"id\", \"name\", \"city\"?, \"country\"?} (from GET /venues/search).") }
            val v = Venues.Venue(b.text("id") ?: return true.also { error(400, "\"id\" is needed (GET /venues/search).") }, b.text("name").orEmpty(), b.text("city").orEmpty(), b.text("country").orEmpty())
            env.store.updateSettings { if (Venues.isFollowed(it.followedVenues, v)) it else it.copy(followedVenues = it.followedVenues + v) }
            json(200, buildJsonObject { put("followed", venue(v)) })
        }
        rest.size == 2 && rest[0] == "venues" && method == "DELETE" -> {
            env.store.updateSettings { it.copy(followedVenues = it.followedVenues.filter { v -> v.id != rest[1] }) }
            json(200, buildJsonObject { put("unfollowed", rest[1]) })
        }
        rest == listOf("diary") && method == "POST" -> {
            val csv = body()?.text("csv") ?: return true.also { error(400, "Send JSON: {\"csv\": \"date,artist,venue,city\\n2025-06-08,Band,Hall,Rome\"}.") }
            val done = runCatching { importDiary(csv.toByteArray()) }.getOrElse { return true.also { _ -> error(400, it.message ?: tx("web_error")) } }
            json(200, buildJsonObject { put("added", done.added); put("known", done.known); put("skipped", done.skipped) })
        }
        rest == listOf("diary") && method == "DELETE" -> { ConcertDiary.forgetImported(env); json(200, buildJsonObject { put("removed", true) }) }
        rest == listOf("diary") && method == "GET" -> {
            query["user"]?.let { ConcertDiary.saveUser(env, it) }
            if (ConcertDiary.user(env) == null && ConcertDiary.imported(env).isEmpty()) return true.also { error(400, "user= your setlist.fm user name (kept for the next calls).") }
            val d = runCatching { runBlocking { ConcertDiary.read(env, refresh = query["refresh"] == "true") } }.getOrElse { return true.also { _ -> error(if (it is ConcertDiary.NoUser) 400 else 502, it.message ?: tx("web_error")) } }
            val st = ConcertDiary.stats(d.concerts)
            json(200, buildJsonObject {
                put("user", d.user); put("concerts", st.concerts); put("artists", st.artists); put("venues", st.venues)
                put("topArtist", st.topArtist?.let { JsonPrimitive(it) } ?: JsonNull)
                put("setlists", JsonArray(d.concerts.map { setlistJson(it) }))
            })
        }
        else -> return false
    }
    return true
}
