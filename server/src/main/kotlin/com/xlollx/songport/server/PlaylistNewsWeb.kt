package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DailyLook
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaylistNotices.Entry
import com.xlollx.songport.sync.PlaylistNotices.Kind
import com.xlollx.songport.sync.PlaysAgain
import com.xlollx.songport.sync.SongSwaps
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId

/**
 * News about the playlists (the app's Tools › News about your playlists, [PlaylistNotices]): the page,
 * the day's one message to the notification channels, and /api/v1/playlist-notices. What a card shows
 * and offers is its kind's own: NewsWatchedWeb.kt, NewsSwappedWeb.kt, NewsGoneWeb.kt, NewsAgainWeb.kt, LinkUpdatesWeb.kt.
 */
internal object PlaylistNews {
    const val PATH = "/playlists/news"
    private const val KV = "playlist_news"

    private fun day(now: Long) = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    /** Once a day, from [PlaylistNotices.HOUR] on and not at night. */
    fun isDue(env: ServerEnv, now: Long): Boolean =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour >= PlaylistNotices.HOUR && !PlaylistNotices.night(now) && env.keyValues(KV)["day"] != day(now)

    /** The day's look: what is not told yet, told. Returns the syncs made for the playlists new in a folder, for the runner to start. */
    suspend fun run(env: ServerEnv, now: Long): List<SyncJob> {
        env.keyValues(KV)["day"] = day(now)
        // The playlists kept an eye on and the folders kept in sync first: what they have new is in the same message.
        val made = DailyLook.run(env, now)
        tell(env, now)
        return made
    }

    /** The channels that take the playlists' news, enabled and ready. */
    fun channels(env: ServerEnv): List<Notify.Channel> =
        runCatching { Notify.channels(env) }.getOrDefault(emptyList()).filter { it.enabled && it.missing().isEmpty() && Notify.Event.PLAYLISTS in it.events }

    fun tell(env: ServerEnv, now: Long = System.currentTimeMillis()) {
        val n = PlaylistNotices.notice(env, now) ?: return
        val m = Notify.Message(n.title, n.text + "\n" + env.baseUrl.trimEnd('/') + PATH)
        val to = channels(env)
        // Without a channel it is on the Notifications page all the same.
        if (to.isEmpty()) Notify.remember(env, "playlists", Notify.Message(n.title, n.text), NotifTarget.PlaylistNews, emptyList())
        else Notify.sendAll(env, to, m, "playlists", NotifTarget.PlaylistNews)
        PlaylistNotices.markTold(env, n.ids)
    }

    /** Off the list. What lasts until something is done is fine as it is then, or the next look would bring it back. */
    fun remove(env: ServerEnv, e: Entry) = when {
        // Playlists of a folder that wait for an answer: off the list is a no.
        e.kind == Kind.FOLDER_ASK -> { runBlocking { FolderSyncs.leave(env, e.provider, e.playlistId) }; PlaylistNotices.remove(env, e.id) }
        e.kind.state -> SongSwaps.acceptAll(env, e)
        else -> PlaylistNotices.remove(env, e.id)
    }

    fun json(env: ServerEnv, e: Entry): JsonObject = buildJsonObject {
        put("id", e.id); put("kind", e.kind.key); put("service", e.provider); put("playlist", e.playlistId); put("name", e.name)
        put("at", e.at); put("seen", e.seen); put("summary", PlaylistNotices.words(env, e.kind, e.counts).joinToString(", "))
        put("counts", buildJsonObject { put("came", e.counts.came); put("went", e.counts.went); put("swapped", if (e.kind == Kind.AGAIN) 0 else e.counts.pairs); if (e.kind == Kind.AGAIN) put("again", e.counts.pairs) })
        put("came", JsonArray(e.came.map { trackRef(it) })); put("went", JsonArray(e.went.map { trackRef(it) }))
        val pairs = JsonArray(e.pairs.map { p -> buildJsonObject { put("was", trackRef(p.was)); put("now", trackRef(p.now)); if (p.index >= 0) put("position", p.index + 1); if (p.why.isNotEmpty()) put("why", p.why) } })
        put("swapped", if (e.kind == Kind.AGAIN) JsonArray(emptyList()) else pairs)
        if (e.kind == Kind.AGAIN) put("again", pairs)
    }

    fun title(kind: Kind): String = when (kind) {
        Kind.WATCHED -> "notices_kind_watched"
        Kind.SWAPPED -> "notices_kind_swapped"
        Kind.GONE -> "notices_kind_gone"
        Kind.SENT -> "linkup_kind"
        Kind.FOLDER -> "folder_kind_new"
        Kind.FOLDER_ASK -> "folder_kind_wait"
        Kind.AGAIN -> "notices_kind_again"
    }

    /** Songs of a card, and how many more there are. [then]: what follows a song on its line. */
    fun songs(env: ServerEnv, title: String?, songs: List<Track>, more: Int, then: (Track) -> String = { "" }): String {
        if (songs.isEmpty() && more == 0) return ""
        return (title?.let { "<p><b>${h(it)}</b></p>" }.orEmpty()) + "<ul>" + songs.joinToString("") { "<li>${h(it.artistLine)} – ${h(it.title)}${then(it)}</li>" } +
            (if (more > 0) """<li class="muted">${h(env.text("notices_more", more))}</li>""" else "") + "</ul>"
    }
}

/** GET/POST /playlists/news. */
internal fun Web.playlistNewsPage(r: Web.Req) {
    val all = PlaylistNotices.entries(env)
    if (r.method == "POST") {
        if (watchPost(r) || folderPost(r)) return
        when (r.form["action"]) {
            "weekly" -> {
                // From a playlist's own page, back to it.
                val from = r.form["service"]?.let { s -> r.form["playlist"]?.let { "/playlists/${q(s)}/${q(it)}" } }
                return playlistCheckAction(r, from ?: PlaylistNews.PATH)
            }
            "offer" -> return playlistCheckOfferAction(r)
            "ask_again" -> { PlaysAgain.askAgain(env); return redirect(r.ex, PlaylistNews.PATH) }
        }
        val e = r.form["id"]?.let { id -> all.firstOrNull { it.id == id } } ?: return redirect(r.ex, PlaylistNews.PATH)
        if (r.form["action"] == "remove") { PlaylistNews.remove(env, e); return redirect(r.ex, PlaylistNews.PATH) }
        return when (e.kind) {
            Kind.WATCHED -> watchedAction(r, e)
            Kind.SWAPPED -> swappedAction(r, e)
            Kind.GONE -> goneAction(r, e)
            Kind.SENT -> sentAction(r, e)
            Kind.FOLDER, Kind.FOLDER_ASK -> redirect(r.ex, PlaylistNews.PATH)
            Kind.AGAIN -> againAction(r, e)
        }
    }
    val body = StringBuilder(notice(r))
    // What was put back can be undone, here and later on Tools › Unplayable tracks.
    r.query["undo"]?.let { Providers.byId(it) }?.let { p -> r.query["playlist"]?.let { LibraryTools.lastUnplayableFix(env, p, it) } }?.let { fix ->
        body.append("<p>" + Html.postButton("/tools/unplayable", env.text("unplayable_undo"), "secondary", mapOf("service" to fix.provider, "action" to "undo", "playlist" to fix.playlistId)) + "</p>")
    }
    for (kind in Kind.entries) {
        val of = all.filter { it.kind == kind }
        if (of.isEmpty()) continue
        body.append("<h2>${h(env.text(PlaylistNews.title(kind)))}</h2>")
        for (e in of) {
            val service = Providers.byId(e.provider)?.label(env) ?: e.provider
            val what = PlaylistNotices.words(env, kind, e.counts).joinToString(", ")
            val rows = when (kind) {
                Kind.WATCHED -> watchedRows(e)
                Kind.SWAPPED -> swappedRows(e)
                Kind.GONE -> goneRows(e)
                Kind.SENT -> sentRows(e)
                Kind.FOLDER, Kind.FOLDER_ASK -> folderRows(e)
                Kind.AGAIN -> againRows(e)
            }
            body.append("""<div class="card" id="n-${h(e.id)}"><div class="who">${logo(e.provider, 40)}<div><b>${h(e.name)}</b>${if (e.seen) "" else """ <span class="badge">${h(env.text("notices_unseen"))}</span>"""}<br><span class="muted">${h(service)} · ${h(Html.date(e.at))} · ${h(what)}</span></div></div>$rows""")
            if (kind == Kind.FOLDER_ASK) body.append("</div>")
            else body.append("""<div class="actions">${Html.postButton(PlaylistNews.PATH, env.text("notices_remove"), "secondary", mapOf("action" to "remove", "id" to e.id))}</div></div>""")
        }
    }
    body.append(foldersCard())
    body.append(watchCard(r))
    // The switches last, as in the app.
    body.append("<h2>${h(env.text("settings_section_notifications"))}</h2>").append(playlistCheckCard(PlaylistNews.PATH))
    body.append("""<p class="muted">${h(if (all.isEmpty()) env.text("notices_none") else env.text("notices_about", PlaylistNotices.KEEP_DAYS))}</p>""")
    // On the page, they need no message any more.
    PlaylistNotices.markSeen(env, all.map { it.id })
    send(r.ex, 200, page(env.text("notices_title"), body.toString()))
}

private const val AGAIN_HOW = "Send JSON: {\"answer\": \"yes\" | \"no\", \"song\"?: \"<the id of the song that was>\"}; without a song, all of them."

/** GET /playlist-notices, POST /playlist-notices/seen, POST /playlist-notices/{notice}/answer, DELETE /playlist-notices/{notice}. False for any other call. */
internal fun Web.apiPlaylistNotices(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "playlist-notices") return false
    when {
        rest.size == 1 && method == "GET" -> json(200, buildJsonObject { put("notices", JsonArray(PlaylistNotices.entries(env).map { PlaylistNews.json(env, it) })) })
        rest.size == 2 && rest[1] == "seen" && method == "POST" -> {
            // Not JSON is an error, never "all"; an empty body is all of them.
            val b = body() ?: return true.also { error(400, "Send JSON: {\"id\": \"<notice id>\"}, or an empty body for all of them.") }
            PlaylistNotices.markSeen(env, b.text("id")?.let { listOf(it) })
            json(200, buildJsonObject { put("unseen", PlaylistNotices.entries(env).count { !it.seen }) })
        }
        rest.size == 2 && method == "DELETE" -> {
            PlaylistNews.remove(env, PlaylistNotices.entry(env, rest[1]) ?: return true.also { error(404, "No such notice: see GET /api/v1/playlist-notices.") })
            json(200, buildJsonObject { put("deleted", rest[1]) })
        }
        rest.size == 3 && rest[2] == "answer" && method == "POST" -> {
            val e = PlaylistNotices.entry(env, rest[1])?.takeIf { it.kind == Kind.SWAPPED || it.kind == Kind.GONE || it.kind == Kind.AGAIN } ?: return true.also { error(404, "No such notice of songs swapped, gone or playing again: see GET /api/v1/playlist-notices.") }
            val how = "Send JSON: {\"answer\": \"fine\" | \"mine\", \"song\": \"<the id of the song that was>\"}; \"mine\" is for songs that were swapped."
            val b = body() ?: return true.also { error(400, if (e.kind == Kind.AGAIN) AGAIN_HOW else how) }
            val song = b.text("song")
            if (e.kind == Kind.AGAIN) {
                val songs = againAsked(e, song)
                when (b.text("answer")) {
                    "yes" -> {
                        if (songs.isEmpty()) return true.also { error(404, "No such song asked about in this notice.") }
                        val r = runCatching { runBlocking { againYes(e, songs) } }.getOrElse { x -> return true.also { error(502, x.message ?: tx("web_error")) } }
                        json(200, buildJsonObject {
                            put("outcome", if (r.songs.values.any { it == PlaysAgain.Outcome.DONE }) "done" else if (r.songs.values.any { it == PlaysAgain.Outcome.NOT_NOW }) "not_now" else "nothing")
                            put("summary", againWords(e, r)); put("songs", buildJsonObject { r.songs.forEach { (id, o) -> put(id, o.name.lowercase()) } })
                        })
                    }
                    "no" -> {
                        if (songs.isEmpty()) return true.also { error(404, "No such song asked about in this notice.") }
                        PlaysAgain.no(env, e.provider, e.playlistId, songs)
                        json(200, buildJsonObject { put("outcome", "no") })
                    }
                    else -> error(400, AGAIN_HOW)
                }
                return true
            }
            val pair = e.pairs.firstOrNull { it.was.id == song }
            if (pair == null && e.went.none { it.id == song }) return true.also { error(if (song == null) 400 else 404, if (song == null) how else "No such song in this notice.") }
            val said = when (b.text("answer")) {
                "fine" -> {
                    if (pair != null) SongSwaps.accept(env, e.provider, e.playlistId, pair) else SongSwaps.acceptGone(env, e.provider, e.playlistId, song!!)
                    buildJsonObject { put("outcome", "fine") }
                }
                "mine" -> {
                    if (pair == null) return true.also { error(400, how) }
                    val r = runCatching { runBlocking { putBack(e, pair) } }.getOrElse { x -> return true.also { error(502, x.message ?: tx("web_error")) } }
                    buildJsonObject { put("outcome", r.outcome.name.lowercase()); put("summary", backWords(e, pair, r)); r.song?.let { put("song", trackRef(it)) } }
                }
                else -> return true.also { error(400, how) }
            }
            json(200, said)
        }
        else -> error(404, "Unknown call.")
    }
    return true
}
