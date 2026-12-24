package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps
import com.xlollx.songport.sync.SwapBack
import kotlinx.coroutines.runBlocking

/** The songs a service put in the place of the ones that were chosen, on the page of the playlists' news: then and now side by side, and the two answers. */
internal fun Web.swappedRows(e: PlaylistNotices.Entry): String {
    val service = Providers.byId(e.provider)
    // What a person cannot be told for sure comes last.
    return e.pairs.sortedBy { it.why == SongSwaps.UNSURE }.joinToString("") { p ->
        fun button(action: String, label: String, style: String) = Html.postButton(PlaylistNews.PATH, env.text(label), style, mapOf("action" to action, "id" to e.id, "song" to p.was.id))
        """<div class="swap">${version("notices_yours", p.was, p.now)}${version("notices_today", p.now, p.was)}<div class="actions">""" +
            (if (service?.canWrite == true) button("back", "notices_put_back", "") + " " else "") + button("fine", "notices_fine", "secondary") + "</div>" +
            (if (p.why == SongSwaps.UNSURE) """<p class="muted">${h(env.text("notices_unsure", service?.label(env) ?: e.provider))}</p>""" else "") + "</div>"
    } + PlaylistNews.songs(env, null, emptyList(), e.more('p'))
}

/** One of the two versions; what the [other] has otherwise is in bold. */
private fun Web.version(head: String, t: Track, other: Track): String {
    fun line(text: String, theirs: String) = if (text.isBlank()) "" else "<br>" + if (text != theirs) "<b>${h(text)}</b>" else h(text)
    return """<div><span class="muted">${h(env.text(head))}</span>${line(t.title, other.title)}${line(t.artistLine, other.artistLine)}${line(t.album, other.album)}${line(facts(t), facts(other))}</div>"""
}

/** "3:42 · explicit": the length, and which version it is where the service says. */
private fun Web.facts(t: Track): String = listOfNotNull(
    if (t.durationMs > 0) SongSwaps.length(t) else null,
    when (Matcher.explicitOf(t)) { true -> env.text("notices_explicit"); false -> env.text("notices_clean"); null -> null },
).joinToString(" · ")

/** A button of these cards. */
internal fun Web.swappedAction(r: Web.Req, e: PlaylistNotices.Entry) {
    val pair = e.pairs.firstOrNull { it.was.id == r.form["song"] } ?: return redirect(r.ex, PlaylistNews.PATH)
    when (r.form["action"]) {
        "fine" -> { SongSwaps.accept(env, e.provider, e.playlistId, pair); redirect(r.ex, "${PlaylistNews.PATH}#n-${q(e.id)}") }
        "back" -> runCatching { runBlocking { putBack(e, pair) } }.fold(
            { redirect(r.ex, "${PlaylistNews.PATH}?ok=${q(backWords(e, pair, it))}" + if (it.fix != null) "&undo=${q(e.provider)}&playlist=${q(e.playlistId)}" else "") },
            { redirect(r.ex, "${PlaylistNews.PATH}?err=${q(it.message ?: "Error")}") },
        )
        else -> redirect(r.ex, PlaylistNews.PATH)
    }
}

/** "Put mine back", from the page or the API. */
internal suspend fun Web.putBack(e: PlaylistNotices.Entry, pair: PlaylistNotices.Pair): SwapBack.Result {
    val service = Providers.byId(e.provider)?.takeIf { it.isConnected(env) } ?: throw IllegalStateException("${e.provider} is not connected.")
    return SwapBack.run(env, service, e.playlistId, e.name, pair)
}

internal fun Web.backWords(e: PlaylistNotices.Entry, pair: PlaylistNotices.Pair, r: SwapBack.Result): String {
    val name = (r.song ?: pair.was).title
    return when (r.outcome) {
        SwapBack.Outcome.DONE -> env.text(if (r.atEnd) "notices_back_end" else "notices_back_done", name)
        SwapBack.Outcome.ADDED -> env.text("notices_back_added", name)
        SwapBack.Outcome.NOTHING -> env.text("notices_back_nothing")
        SwapBack.Outcome.NOT_THERE -> env.text("notices_back_not_there", Providers.byId(e.provider)?.label(env) ?: e.provider)
    }
}
