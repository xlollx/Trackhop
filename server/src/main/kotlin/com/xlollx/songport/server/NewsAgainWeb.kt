package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaysAgain

/** The songs that did not play and play again, on the page of the playlists' news (the app's AgainRows): each with its question, or the one line that says there is nothing to do. */
internal fun Web.againRows(e: PlaylistNotices.Entry): String {
    val (asked, plays) = e.pairs.partition(PlaysAgain::asks)
    fun buttons(song: String?, yes: String, no: String): String {
        fun button(action: String, label: String, style: String) = Html.postButton(PlaylistNews.PATH, env.text(label), style, mapOf("action" to action, "id" to e.id) + (song?.let { mapOf("song" to it) } ?: emptyMap()))
        return """<div class="actions">${button("yes", yes, "")} ${button("no", no, "secondary")}</div>"""
    }
    return (if (asked.size > 1) """<div class="again">${buttons(null, "again_yes_all", "again_no_all")}</div>""" else "") +
        asked.joinToString("") { p ->
            """<div class="again"><p>${h(PlaysAgain.words(env, e, p))}</p>""" +
                PlaysAgain.version(env, p).let { if (it.isEmpty()) "" else """<p class="muted">${h(it)}</p>""" } + buttons(p.was.id, "yes", "no") + "</div>"
        } + plays.joinToString("") { "<p>${h(PlaysAgain.words(env, e, it))}</p>" } + PlaylistNews.songs(env, null, emptyList(), e.more('p'))
}

/** The songs of [e] an answer is about: [song], or every one that is asked about. */
internal fun againAsked(e: PlaylistNotices.Entry, song: String?): List<String> =
    e.pairs.filter { PlaysAgain.asks(it) && (song == null || it.was.id == song) }.map { it.was.id }

/** A button of these cards. */
internal fun Web.againAction(r: Web.Req, e: PlaylistNotices.Entry) {
    val songs = againAsked(e, r.form["song"]).ifEmpty { return redirect(r.ex, PlaylistNews.PATH) }
    when (r.form["action"]) {
        "no" -> { PlaysAgain.no(env, e.provider, e.playlistId, songs); redirect(r.ex, "${PlaylistNews.PATH}#n-${q(e.id)}") }
        "yes" -> runCatching { runBlocking { againYes(e, songs) } }.fold(
            { redirect(r.ex, "${PlaylistNews.PATH}?ok=${q(againWords(e, it))}" + if (it.fix != null) "&undo=${q(e.provider)}&playlist=${q(e.playlistId)}" else "") },
            { redirect(r.ex, "${PlaylistNews.PATH}?err=${q(it.message ?: tx("web_error"))}") },
        )
        else -> redirect(r.ex, PlaylistNews.PATH)
    }
}

/** A yes, from the page or the API. */
internal suspend fun Web.againYes(e: PlaylistNotices.Entry, songs: List<String>): PlaysAgain.Result {
    val service = Providers.byId(e.provider)?.takeIf { it.isConnected(env) } ?: throw IllegalStateException(tx("web_is_not_connected", e.provider))
    return PlaysAgain.yes(env, service, e.playlistId, songs)
}

internal fun Web.againWords(e: PlaylistNotices.Entry, r: PlaysAgain.Result): String = r.words(env, Providers.byId(e.provider)?.label(env) ?: e.provider)

/** The way back from a no: under the switches. */
internal fun Web.againRefused(): String = PlaysAgain.refused(env).size.let { n ->
    if (n == 0) "" else """<div class="card row"><span class="muted">${h(env.text("again_refused", n))}</span>${Html.postButton(PlaylistNews.PATH, env.text("unplayable_fine_again"), "secondary", mapOf("action" to "ask_again"))}</div>"""
}
