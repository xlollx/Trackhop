package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What stands under a Hopback, as in the app ([HopbackMonth]): its month next to the one before, its songs sent to a
 * service as a playlist, and the way to the all-time stats. The API's, the command line's and the assistants' too.
 */
internal object ServerHopbackMonth {
    /** "+120", "−45", "±0": the plays more or fewer than the month before. */
    fun signed(n: Int): String = HopbackMonth.sign(n) + "%,d".format(kotlin.math.abs(n))

    /** "Plays: 1,234. The month before: 1,100 (+134)." and who was played most then; none where the service does not tell. */
    fun lines(w: Wrapped.Saved): List<String> {
        val c = HopbackMonth.change(w) ?: return emptyList()
        return listOfNotNull(
            tx("hopback_vs_plays", "%,d".format(c.plays), "%,d".format(c.before), signed(c.more)),
            c.topBefore?.let { tx("hopback_vs_artist", it) },
        )
    }

    /** The playlist's name when none is given: "Hopback · Last month · 30 Dec 2026". */
    fun name(w: Wrapped.Saved): String =
        listOfNotNull(ServerWrapped.NAME, Listening.Period.of(w.period)?.let { ServerWrapped.periodLabel(it) }, day(w.madeAt)).joinToString(" · ")

    private fun day(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Language.locale))

    fun changeJson(w: Wrapped.Saved): JsonElement = HopbackMonth.change(w)?.let { c ->
        buildJsonObject { put("plays", c.plays); put("playsBefore", c.before); put("difference", c.more); put("topArtistBefore", c.topBefore?.let { JsonPrimitive(it) } ?: JsonNull) }
    } ?: JsonNull

    fun songsJson(env: ServerEnv, w: Wrapped.Saved): JsonObject = buildJsonObject {
        put("hopback", w.id); put("name", name(w))
        put("songs", JsonArray(HopbackMonth.songs(env, w.id).map { t ->
            buildJsonObject {
                put("title", t.title); put("artists", JsonArray(t.artists.map { JsonPrimitive(it) })); put("album", t.album)
                put("isrc", t.isrc?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        }))
    }
}

/** [w]'s songs as a File playlist, sent once to the service [to]; only the File playlist when [to] is empty or "csv". Its name, and the transfer. */
internal fun Web.hopbackPlaylist(w: Wrapped.Saved, to: String, name: String = ""): Pair<String, SyncJob?> {
    val songs = HopbackMonth.songs(env, w.id)
    if (songs.isEmpty()) throw IllegalArgumentException(if (HopbackMonth.tooOld(w, songs)) tx("hopback_songs_old") else tx("web_error"))
    val here = to.isBlank() || to == LocalFilesProvider.id
    if (!here && !canTransferTo(to)) throw IllegalArgumentException(tx("web_pick_a_connected_service_that_can_2"))
    val title = name.trim().ifEmpty { ServerHopbackMonth.name(w) }
    val file = LocalFilesProvider.importTracks(env, title, songs)
    env.log("hopback", "${songs.size} songs of ${w.id} saved as a File playlist")
    return file to if (here) null else transferOnce(file, title, to)
}

/** Under the story of [w]: the month before, its songs as a playlist, the all-time stats. */
internal fun Web.hopbackMore(w: Wrapped.Saved): String = buildString {
    val at = "/tools/hopback/${q(w.id)}/"
    val lines = ServerHopbackMonth.lines(w)
    if (lines.isNotEmpty()) append("""<div class="card" id="hb-before"><h3>${th("hopback_vs_title")}</h3>${lines.joinToString("") { "<p>${h(it)}</p>" }}</div>""")
    val songs = HopbackMonth.songs(env, w.id)
    if (songs.isNotEmpty()) {
        val opts = transferOptions() + """<option value="${LocalFilesProvider.id}">${h(label(LocalFilesProvider.id))}</option>"""
        append("""<div class="card" id="hb-songs"><h3>${th("hopback_songs_title")}</h3><p class="muted">${thp("hopback_songs_desc", songs.size, songs.size)}</p>""")
        append("""<form method="post" action="${at}playlist" class="finder"><label for="hb-to" style="margin:0">${th("web_make_it_a_playlist_on")}</label> <select id="hb-to" name="to" style="width:auto;max-width:100%">$opts</select> <button>${th("setlists_make_go")}</button></form></div>""")
    } else if (HopbackMonth.tooOld(w, songs)) append("""<p class="muted">${th("hopback_songs_old")}</p>""")
    append("""<div class="card"><h3><a href="/tools/lifetime">${th("discover_lifetime_title")}</a></h3><p class="muted">${th("hopback_to_lifetime")}</p></div>""")
}

/** GET /hopback/{hopback}/songs and POST /hopback/{hopback}/playlist; false for the other calls. */
internal fun Web.apiHopbackSongs(method: String, w: Wrapped.Saved, what: String, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    when {
        what == "songs" && method == "GET" -> json(200, ServerHopbackMonth.songsJson(env, w))
        what == "playlist" && method == "POST" -> {
            if (HopbackMonth.songs(env, w.id).isEmpty())
                return true.also { error(409, "This Hopback's songs were not kept: it was made from playlists, from artists alone, or before Trackhop kept them. Make a new one from a listening service.") }
            val b = body() ?: JsonObject(emptyMap())
            val (file, job) = try { hopbackPlaylist(w, b.text("to").orEmpty(), b.text("name").orEmpty()) }
                catch (e: IllegalArgumentException) { return true.also { error(400, e.message ?: "Wrong request.") } }
            json(if (job == null) 200 else 202, buildJsonObject { put("file", file); put("transfer", job?.let { transferJson(it) } ?: JsonNull) })
        }
        else -> return false
    }
    return true
}
