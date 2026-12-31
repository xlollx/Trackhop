package com.xlollx.songport.server

import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlayHistory
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * The dated copies of a personal server's play counts (sync/PlayHistory) on the pages: the row on Settings (SettingsRows.kt), and since when they are kept, on Hopback. The texts are the app's own.
 */

/** "since 1 January 2027", for a Hopback made from two copies of a server's counts; null for any other. */
internal fun playedSince(w: com.xlollx.songport.sync.Wrapped.Saved): String? = w.since.ifEmpty { null }
    ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }?.let { tx("stats_card_since", it.format(if (Language.tag == "en") DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH) else DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Language.locale))) }

/** "Counts kept since 1 Jan 2027", for [p]; null while it has no copy. */
internal fun playHistorySince(env: ServerEnv, p: MusicProvider): String? =
    PlayHistory.since(env, p)?.let { env.text("play_history_since", it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(env.locale))) }
