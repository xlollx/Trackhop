package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistNotices

/** The songs a service put in the place of the ones that were chosen, on the page of the playlists' news. */
internal fun Web.swappedRows(e: PlaylistNotices.Entry): String =
    "<ul>" + e.pairs.joinToString("") { "<li>${h(it.was.artistLine)} – ${h(it.was.title)} → ${h(it.now.artistLine)} – ${h(it.now.title)}</li>" } + "</ul>" +
        PlaylistNews.songs(env, null, emptyList(), e.more('p'))

/** A button of these cards. */
internal fun Web.swappedAction(r: Web.Req, @Suppress("UNUSED_PARAMETER") e: PlaylistNotices.Entry) = redirect(r.ex, PlaylistNews.PATH)
