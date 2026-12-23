package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Listening

/**
 * A personal server that counts the plays of every song it holds, for the signed-in user
 * (Subsonic's `playCount`, Jellyfin's and Emby's `UserData.PlayCount`, Plex's `viewCount`, Lyrion's
 * `playcount`). Over all time: a server keeps a count, not a history. Read through each server's
 * documented API, with the sign-in the connector already has.
 */
interface PlayCounts {
    /** Every song of [playlistId] (a library id too, where the connector reads one), with the plays the server counted. */
    suspend fun playlistPlays(ctx: Env, playlistId: String): List<Listening.Play>

    /**
     * The songs the user played on the server, the most played first, with their counts: every one
     * ([Listening.Counted.all]), or the first [n] or so where there are more. Where the API cannot sort songs by plays
     * they are gathered from the albums it ranks most played (Subsonic) or from the whole library (Lyrion); for a few
     * ([n] up to [Listening.TOP], a poster's), from its [FEW_ALBUMS] most played albums or as many as it takes.
     * [onProgress] gets the songs found so far.
     */
    suspend fun topPlays(ctx: Env, n: Int = Listening.MAX_PLAYED, onProgress: (Int) -> Unit = {}): Listening.Counted
}

/** The albums played most whose songs are read, at least, before the songs found are enough: a song played a lot may be on a less played album. */
internal const val FEW_ALBUMS = 20

/**
 * The songs of a list the server sorts by plays, read [size] at a time ([page]: from where, how many; null for an entry
 * that is no song) up to the first one never played, the list's end, or [n]. A song met twice means the list moved
 * meanwhile and another was missed: not all of them, then.
 */
internal suspend fun playedPages(n: Int, size: Int, onProgress: (Int) -> Unit, page: suspend (start: Int, size: Int) -> List<Listening.Play?>): Listening.Counted {
    val out = LinkedHashMap<String, Listening.Play>()
    var start = 0
    var twice = false
    while (start < n) {
        val ask = minOf(size, n - start)
        val got = page(start, ask)
        start += got.size
        val played = got.filterNotNull().filter { it.plays > 0 }
        played.forEach { if (out.putIfAbsent(it.track.id, it) != null) twice = true }
        onProgress(out.size)
        if (got.size < ask || got.any { it?.plays == 0 }) return Listening.Counted(out.values.toList(), all = !twice)
    }
    return Listening.Counted(out.values.toList(), all = false)
}
