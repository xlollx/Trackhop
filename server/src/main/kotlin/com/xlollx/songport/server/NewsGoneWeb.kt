package com.xlollx.songport.server

import com.xlollx.songport.sync.PlaylistNotices

/** The songs of a playlist that are no longer there, on the page of the playlists' news. */
internal fun Web.goneRows(e: PlaylistNotices.Entry): String = PlaylistNews.songs(env, null, e.went, e.more('w'))

/** A button of these cards. */
internal fun Web.goneAction(r: Web.Req, @Suppress("UNUSED_PARAMETER") e: PlaylistNotices.Entry) = redirect(r.ex, PlaylistNews.PATH)
