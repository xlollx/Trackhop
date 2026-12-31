package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What "Where is this song?" ([SongFinder]) says, the same on the phone, on the pages, in the command line and to an assistant. */
object FinderWords {
    /** "read today", "read yesterday", "read 5 days ago", by the days of the calendar here. */
    fun read(env: Env, at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(at).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return when {
            days <= 0 -> env.text("finder_read_today")
            days == 1L -> env.text("finder_read_yesterday")
            else -> env.plural("finder_read_days", days.toInt(), days.toInt())
        }
    }

    fun service(env: Env, id: String): String = Providers.byId(id)?.label(env) ?: id

    /** Under a playlist that has the song: its service, where in it, how fresh that is, and which version it is when it is another one. */
    fun place(env: Env, p: SongFinder.Place, now: Long = System.currentTimeMillis()): String =
        listOf(service(env, p.list.provider), env.text("finder_position", p.position), read(env, p.list.readAt, now)).joinToString(" · ") +
            if (p.other.isEmpty()) "" else "\n" + env.text("finder_other", p.other)

    /** Under a playlist that lacks it. */
    fun missing(env: Env, k: SongFinder.Known, now: Long = System.currentTimeMillis()): String = service(env, k.provider) + " · " + read(env, k.readAt, now)

    /** What the answer was made from, and what is wrong with it. */
    fun notes(env: Env, a: SongFinder.Answer): List<String> = listOfNotNull(
        if (a.lists > 0 && a.old > 0) env.plural("finder_old", a.old, a.old) else null,
        if (a.more) env.text("finder_more") else null,
    )

    /** Before a song is taken out: the question, and what follows from a yes. */
    fun ask(env: Env, r: SongFinder.Removal): List<String> = listOfNotNull(
        env.text("finder_remove_ask", r.entry?.toString().orEmpty(), r.list.name),
        if (r.all) env.text("finder_remove_all", r.copies) else null,
        if (r.putBack.isNotEmpty()) env.text("finder_put_back", r.putBack.joinToString(", ")) else null,
        if (r.reach.isNotEmpty()) env.text("finder_reach", r.reach.joinToString(", ")) else null,
    )

    /** Why there is nothing to ask before taking it out; null when there is a question. */
    fun refusal(env: Env, r: SongFinder.Removal): String? = r.problem ?: if (r.entry == null) env.text("finder_not_there", r.list.name) else null

    /** Why it is not added; null when there is a song to ask about. */
    fun refusal(env: Env, a: SongFinder.Adding): String? = a.problem ?: when {
        a.already -> env.text("finder_already", a.list.name)
        a.track == null -> env.text("finder_not_sure", service(env, a.list.provider))
        else -> null
    }

    /** How a reading of the playlists went. */
    fun refreshed(env: Env, r: SongFinder.Refreshed): String = listOfNotNull(
        env.plural("finder_read_done", r.read, r.read),
        if (r.later > 0) env.text("finder_later", r.later) else null,
        if (r.failed.isEmpty()) null else env.text("finder_failed", r.failed.take(5).joinToString(", ") { it.first } + if (r.failed.size > 5) ", …" else ""),
    ).joinToString(" ")
}
