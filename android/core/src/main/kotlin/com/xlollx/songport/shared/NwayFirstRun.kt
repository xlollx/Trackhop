package com.xlollx.songport.shared

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Matcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the first run of a multi sync not made yet would do to each playlist, for the editors' Preview: counted from their listings with the sync's own matching, no search, nothing written. */
object NwayFirstRun {
    /** A playlist of it: [playlistId] null is a new one; [main]: it gives its songs; else it receives, and an exact copy ([keepMine] false) loses what only it has. */
    class Member(val provider: String, val playlistId: String?, val main: Boolean, val keepMine: Boolean = true)

    /** The songs of the whole, what each main playlist gets ([plus]) and what each exact copy loses ([extra]), by the member's place. */
    class Figures(val group: Int, val plus: Map<Int, Int>, val extra: Map<Int, Int>)

    /** Null when a playlist could not be read. */
    suspend fun of(env: Env, members: List<Member>): Figures? = withContext(Dispatchers.IO) {
        runCatching {
            // Only the listings the figures need: the main ones, and the playlists an exact copy would take songs from.
            val read = members.mapIndexed { i, m ->
                i to if (m.playlistId != null && (m.main || !m.keepMine)) Providers.byId(m.provider)!!.tracks(env, m.playlistId) else null
            }.toMap()
            val group = ArrayList<Track>()
            members.forEachIndexed { i, m ->
                if (m.main) { val have = Matcher.TrackIndex(group.toList()); group += read[i].orEmpty().filter { have.either(it) == null } }
            }
            val all = Matcher.TrackIndex(group)
            Figures(
                group.size,
                members.indices.filter { members[it].main }.associateWith { i -> Matcher.TrackIndex(read[i].orEmpty()).let { own -> group.count { own.either(it) == null } } },
                members.indices.filter { !members[it].main && read[it] != null }.associateWith { i -> read[i].orEmpty().count { all.either(it) == null } },
            )
        }.getOrNull()
    }
}
