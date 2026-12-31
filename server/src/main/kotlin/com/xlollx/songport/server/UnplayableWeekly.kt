package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistCheck
import com.xlollx.songport.sync.PlaysAgain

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

    /** A week (or more) since the last look, with it turned on or songs to look for again ([PlaysAgain]), and none running. */
    fun isDue(env: ServerEnv, now: Long): Boolean =
        (checkDue(env, now) || PlaysAgain.due(env, now)) && now >= retry(env) && !Tasks.running(TITLE)

    private fun checkDue(env: ServerEnv, now: Long) = PlaylistCheck.on(env) && now - (PlaylistCheck.last(env)?.at ?: 0) >= EVERY_MS

    /** Looks every service up. [all]: asked for by the person, so also the playlists read lately. What there is to say, in words. */
    suspend fun run(env: ServerEnv, all: Boolean = false, progress: (String) -> Unit = {}): String {
        // The songs that did not play and were kept or taken out are looked for also where the look itself is off, or was made this week.
        val r = if (!all && !checkDue(env, System.currentTimeMillis())) null else PlaylistCheck.run(env, all = all) { p, name -> progress(if (name.isEmpty()) tx("scan_reading", p.label(env)) else "${p.label(env)}: $name") }
        val again = PlaysAgain.look(env)
        env.keyValues("unplayable_weekly")["retry"] = (if (r?.nothingRead == true || again.nothingRead) System.currentTimeMillis() + RETRY_MS else 0).toString()
        val more = if (again.found > 0) env.plural("notices_again", again.found, again.found) + ". " else ""
        if (r == null) return more.trim().ifEmpty { env.text("notices_none") }
        if (r.nothingRead) return tx("web_nothing_could_be_read", r.failed.distinct().joinToString("; "))
        return more + PlaylistCheck.last(env)?.let { summary(it) }.orEmpty()
    }

    /** The look as a task, from the page, the API or the clock. */
    fun start(env: ServerEnv, all: Boolean): Tasks.Task = Tasks.start(TITLE, PlaylistNews.PATH, { env.log("unplayable", it) }, env.owner, env.marks.takeIf { all }) { t ->
        """<div class="card">${h(run(env, all) { t.progress = it })} <a href="${PlaylistNews.PATH}">${h(env.text("notices_title"))} ›</a></div>"""
    }

    fun summary(l: PlaylistCheck.Last): String {
        if (l.services == 0) return tx("web_no_connected_service_can_tell")
        val found = listOfNotNull(
            if (l.gone > 0) tp("web_unplayable_n", l.gone, l.gone) else null,
            if (l.swapped > 0) tp("web_swapped_n", l.swapped, l.swapped) else null,
        )
        return listOfNotNull(
            if (found.isEmpty()) tx("web_every_track_plays") else tp("web_found_in_n", l.playlists, l.playlists, if (found.size == 2) tx("web_and", found[0], found[1]) else found[0]),
            if (l.failed > 0) tx("web_could_not_be_read", l.failed) else null,
            if (l.later > 0) tp("web_wait_n", l.later, l.later) else null,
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
    val told = if (channels == 0) """${th("web_no_notification_channel_takes_news", """<a href="/settings/notifications">""")}"""
        else tp("web_told_on_notification_channels_those", channels, channels)
    val can = PlaylistCheck.services(env).map { it.label(env) }
    return """<form method="post" action="${h(path)}" class="card"><input type="hidden" name="action" value="weekly"><input type="hidden" name="both" value="1">
<label class="check"><input type="checkbox" name="weekly"${if (PlaylistCheck.on(env)) " checked" else ""}> ${h(env.text("notices_switch"))}</label>
<p class="muted">${h(env.text("notices_switch_desc"))}${if (can.isEmpty()) "" else " (${h(can.joinToString(", "))})"}</p>
<label class="check"><input type="checkbox" name="watch"${if (env.store.data.settings.watchNotices) " checked" else ""}> ${h(env.text("notices_watch_switch"))}</label>
<input type="hidden" name="has_again" value="1"><label class="check"><input type="checkbox" name="again"${if (PlaysAgain.on(env)) " checked" else ""}> ${h(env.text("again_switch"))}</label>
<p class="muted">${h(env.text("again_switch_desc"))}</p>
<p class="muted">$told${last?.let { " ${h(env.text("notices_last", Html.date(it.at)))}: ${h(UnplayableWeekly.summary(it))}" } ?: ""}</p>
<div class="actions"><button class="secondary">${th("web_lidarr_save")}</button> <button class="secondary" name="now" value="1">${h(env.text("notices_check_now"))}</button></div></form>""" + againRefused()
}

/** What that form asked for: the switches saved, or a look now. */
internal fun Web.playlistCheckAction(r: Web.Req, back: String) {
    if (r.form["now"] == "1") {
        if (Tasks.running(UnplayableWeekly.TITLE)) return redirect(r.ex, "$back?err=${q(tx("web_the_check_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(UnplayableWeekly.start(env, all = true).id)}")
    }
    PlaylistCheck.set(env, r.form["weekly"] == "on")
    if (r.form["both"] == "1") env.store.updateSettings { it.copy(watchNotices = r.form["watch"] == "on") }
    if (r.form["has_again"] == "1") env.store.updateSettings { it.copy(playsAgain = r.form["again"] == "on") }
    redirect(r.ex, "$back?ok=${q(if (PlaylistCheck.on(env)) tx("web_the_weekly_check_is_on") else tx("web_the_weekly_check_is_off"))}")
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
