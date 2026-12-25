package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps

/** The songs of a playlist that no longer play, on the page of the playlists' news: each fine as it is, or a version that plays in its place, chosen on Tools › Unplayable tracks. */
internal fun Web.goneRows(e: PlaylistNotices.Entry): String = e.went.joinToString("") { t ->
    """<div class="swap one"><div>${h(t.title)}<br><span class="muted">${h(t.artistLine)}</span></div>""" +
        Html.postButton(PlaylistNews.PATH, env.text("notices_fine"), "secondary", mapOf("action" to "fine", "id" to e.id, "song" to t.id)) + "</div>"
} + PlaylistNews.songs(env, null, emptyList(), e.more('w')) + if (Providers.byId(e.provider)?.let { it.isConnected(env) && it.canWrite } != true) "" else
    "<p>" + Html.postButton("/tools/unplayable", env.text("notices_replace"), fields = mapOf("service" to e.provider, "action" to "scan", "playlist" to e.playlistId)) + "</p>"

/** A button of these cards. */
internal fun Web.goneAction(r: Web.Req, e: PlaylistNotices.Entry) {
    val song = r.form["song"]?.takeIf { id -> r.form["action"] == "fine" && e.went.any { it.id == id } } ?: return redirect(r.ex, PlaylistNews.PATH)
    SongSwaps.acceptGone(env, e.provider, e.playlistId, song)
    redirect(r.ex, "${PlaylistNews.PATH}#n-${q(e.id)}")
}
