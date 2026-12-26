package com.xlollx.songport.server

import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlayHistory
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * The dated copies of a personal server's play counts (sync/PlayHistory) on the pages: the card on Settings, with the
 * switch and the button that deletes them, and since when they are kept, on Hopback. The texts are the app's own.
 */

internal fun Web.playHistoryCard(): String =
    """<div class="card" id="play-history"><h3>${h(env.text("play_history_title"))}</h3>
<form method="post" action="/settings"><input type="hidden" name="action" value="play-history">
<label class="check"><input type="checkbox" name="playHistory"${if (PlayHistory.on(env)) " checked" else ""}> ${h(env.text("play_history_note"))}</label>
<p class="actions"><button>${th("web_lidarr_save")}</button></p></form>${
        if (PlayHistory.count(env) == 0) "" else "\n" + Html.postButton("/settings", env.text("play_history_delete"), "secondary", mapOf("action" to "play-history-delete"), confirm = env.text("play_history_delete_confirm"))
    }</div>"""

/** "since 1 January 2027", for a Hopback made from two copies of a server's counts; null for any other. */
internal fun playedSince(w: com.xlollx.songport.sync.Wrapped.Saved): String? = w.since.ifEmpty { null }
    ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }?.let { tx("stats_card_since", it.format(if (Language.tag == "en") DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH) else DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Language.locale))) }

/** "Counts kept since 1 Jan 2027", for [p]; null while it has no copy. */
internal fun playHistorySince(env: ServerEnv, p: MusicProvider): String? =
    PlayHistory.since(env, p)?.let { env.text("play_history_since", it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(env.locale))) }
