package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistCheck

/**
 * The weekly look at the playlists ([PlaylistCheck], the app's UnplayableWorker): the songs a service no
 * longer plays, and those it plays another version of. Nothing is changed: what it finds goes in the
 * list of the playlists' news ([PlaylistNews]), whose one message a day tells the notification channels.
 */
internal object UnplayableWeekly {
    const val TITLE = "Weekly unplayable check"
    const val EVERY_MS = PlaylistCheck.EVERY_MS
    /** Nothing could be read: tried again after this, not at every tick and not in a week. */
    private const val RETRY_MS = 3_600_000L

    private fun retry(env: ServerEnv) = env.keyValues("unplayable_weekly")["retry"]?.toLongOrNull() ?: 0

    /** Turned on, a week (or more) since the last look, and none running. */
    fun isDue(env: ServerEnv, now: Long): Boolean =
        PlaylistCheck.on(env) && now - (PlaylistCheck.last(env)?.at ?: 0) >= EVERY_MS && now >= retry(env) && !Tasks.running(TITLE)

    /** Looks every service up. [all]: asked for by the person, so also the playlists read lately. What there is to say, in words. */
    suspend fun run(env: ServerEnv, all: Boolean = false, progress: (String) -> Unit = {}): String {
        val r = PlaylistCheck.run(env, all = all) { p, name -> progress(if (name.isEmpty()) "Reading ${p.label(env)}…" else "${p.label(env)}: $name") }
        env.keyValues("unplayable_weekly")["retry"] = (if (r.nothingRead) System.currentTimeMillis() + RETRY_MS else 0).toString()
        if (r.nothingRead) return "Nothing could be read: ${r.failed.distinct().joinToString("; ")}"
        return PlaylistCheck.last(env)?.let { summary(it) }.orEmpty()
    }

    /** The look as a task, from the page, the API or the clock. */
    fun start(env: ServerEnv, all: Boolean): Tasks.Task = Tasks.start(TITLE, PlaylistNews.PATH, { env.log("unplayable", it) }, env.owner, env.marks.takeIf { all }) { t ->
        """<div class="card">${h(run(env, all) { t.progress = it })} <a href="${PlaylistNews.PATH}">${h(env.text("notices_title"))} ›</a></div>"""
    }

    fun summary(l: PlaylistCheck.Last): String {
        if (l.services == 0) return "No connected service can tell unplayable tracks apart."
        fun n(count: Int, one: String, more: String) = "$count ${if (count == 1) one else more}"
        val found = listOfNotNull(
            if (l.gone > 0) n(l.gone, "unplayable track", "unplayable tracks") else null,
            if (l.swapped > 0) n(l.swapped, "track swapped by its service", "tracks swapped by their service") else null,
        )
        return listOfNotNull(
            if (found.isEmpty()) "Every track plays." else "${found.joinToString(" and ")} in ${n(l.playlists, "playlist", "playlists")}.",
            if (l.failed > 0) "${l.failed} could not be read." else null,
            if (l.later > 0) "${n(l.later, "playlist waits", "playlists wait")} for the next check: a big library is looked at in turns." else null,
        ).joinToString(" ")
    }
}

/**
 * The switches of the playlists' news with the last look and one to make now, on the page of the news and
 * on Tools › Unplayable tracks ([path]: where its form goes).
 */
internal fun Web.playlistCheckCard(path: String): String {
    val last = PlaylistCheck.last(env)
    val channels = PlaylistNews.channels(env).size
    val told = if (channels == 0) """No notification channel takes "News about your playlists" yet: <a href="/settings/notifications">add or change one</a>. Until then what is found is on this page and under Notifications."""
        else "Told on $channels notification ${if (channels == 1) "channel" else "channels"} (those that take \"News about your playlists\"), once a day at most."
    val can = PlaylistCheck.services(env).map { it.label(env) }
    return """<form method="post" action="${h(path)}" class="card"><input type="hidden" name="action" value="weekly"><input type="hidden" name="both" value="1">
<label class="check"><input type="checkbox" name="weekly"${if (PlaylistCheck.on(env)) " checked" else ""}> ${h(env.text("notices_switch"))}</label>
<p class="muted">${h(env.text("notices_switch_desc"))}${if (can.isEmpty()) "" else " (${h(can.joinToString(", "))})"}</p>
<label class="check"><input type="checkbox" name="watch"${if (env.store.data.settings.watchNotices) " checked" else ""}> ${h(env.text("notices_watch_switch"))}</label>
<p class="muted">$told${last?.let { " ${h(env.text("notices_last", Html.date(it.at)))}: ${h(UnplayableWeekly.summary(it))}" } ?: ""}</p>
<div class="actions"><button class="secondary">Save</button> <button class="secondary" name="now" value="1">${h(env.text("notices_check_now"))}</button></div></form>"""
}

/** What that form asked for: the switches saved, or a look now. */
internal fun Web.playlistCheckAction(r: Web.Req, back: String) {
    if (r.form["now"] == "1") {
        if (Tasks.running(UnplayableWeekly.TITLE)) return redirect(r.ex, "$back?err=${q("The check is already running.")}")
        return redirect(r.ex, "/tools/task/${q(UnplayableWeekly.start(env, all = true).id)}")
    }
    PlaylistCheck.set(env, r.form["weekly"] == "on")
    if (r.form["both"] == "1") env.store.updateSettings { it.copy(watchNotices = r.form["watch"] == "on") }
    redirect(r.ex, "$back?ok=${q(if (PlaylistCheck.on(env)) "The weekly check is on." else "The weekly check is off.")}")
}

/** On the home page, once a sync went well and until it is answered: shall Trackhop tell when a song disappears? */
internal fun Web.playlistCheckOffer(): String = if (!PlaylistCheck.offered(env)) "" else
    """<div class="card"><b>${h(env.text("notices_offer_title"))}</b><p class="muted">${h(env.text("notices_offer_body"))}</p><div class="actions">""" +
        Html.postButton(PlaylistNews.PATH, env.text("notices_offer_yes"), fields = mapOf("action" to "offer", "answer" to "yes")) + " " +
        Html.postButton(PlaylistNews.PATH, env.text("notices_offer_no"), "secondary", mapOf("action" to "offer", "answer" to "no")) + "</div></div>"

internal fun Web.playlistCheckOfferAction(r: Web.Req) {
    if (r.form["answer"] != "yes") { PlaylistCheck.decline(env); return redirect(r.ex, "/") }
    PlaylistCheck.set(env, true)
    redirect(r.ex, "/?ok=${q(env.text("notices_offer_on", "Tools › " + env.text("notices_title")))}")
}

/** On a playlist's own page: what there is to say of it, else the switch while it is off. */
internal fun Web.playlistOwnNews(service: com.xlollx.songport.providers.MusicProvider, playlist: com.xlollx.songport.model.Playlist): String {
    if (!service.detectsUnplayable || !playlist.ownedByMe || com.xlollx.songport.providers.MusicProvider.libraryKind(playlist.id) != null) return ""
    val news = com.xlollx.songport.sync.PlaylistNotices.entries(env).filter { it.provider == service.id && it.playlistId == playlist.id && it.kind.state }
    if (news.isNotEmpty()) return """<div class="card">""" + news.joinToString("<br>") { e ->
        """<b>${h(com.xlollx.songport.sync.PlaylistNotices.words(env, e.kind, e.counts).joinToString(", "))}</b> <a href="${PlaylistNews.PATH}#n-${h(e.id)}">${h(env.text("notices_title"))} ›</a>"""
    } + "</div>"
    if (PlaylistCheck.on(env)) return ""
    return """<div class="card row"><div><b>${h(env.text("idea_gone_title"))}</b><br><span class="muted">${h(env.text("notices_switch_desc"))}</span></div>""" +
        Html.postButton(PlaylistNews.PATH, env.text("notices_offer_yes"), "secondary", mapOf("action" to "weekly", "weekly" to "on", "service" to service.id, "playlist" to playlist.id)) + "</div>"
}
