package com.xlollx.songport.server

import com.xlollx.songport.sync.PlaylistNotices

/** What came and went in a playlist the user keeps an eye on, on the page of the playlists' news. */
internal fun Web.watchedRows(e: PlaylistNotices.Entry): String =
    PlaylistNews.songs(env, env.text("notices_came_list"), e.came, e.more('c')) + PlaylistNews.songs(env, env.text("notices_went_list"), e.went, e.more('w'))

/** A button of these cards. */
internal fun Web.watchedAction(r: Web.Req, @Suppress("UNUSED_PARAMETER") e: PlaylistNotices.Entry) = redirect(r.ex, PlaylistNews.PATH)
