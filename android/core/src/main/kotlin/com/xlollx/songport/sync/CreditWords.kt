package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env

/** What "Who made this song?" ([SongCredits]) says, the same on the phone, on the pages, in the command line and to an assistant. */
object CreditWords {
    /** Somebody and all they did on the song: a row. */
    data class Row(val id: String, val name: String, val did: String)

    fun role(env: Env, r: SongCredits.Role): String = env.text("credits_role_" + r.name.lowercase())

    /** The people of a song, each once, in the order of their first role. */
    fun rows(env: Env, a: SongCredits.Answer): List<Row> = a.credits.groupBy { it.id }.map { (id, l) ->
        Row(id, l[0].name, l.joinToString(" · ") { c -> role(env, c.role) + if (c.extra.isEmpty()) "" else " (" + env.text("credits_extra_" + c.extra) + ")" })
    }

    /** How the recording was found. */
    fun how(env: Env, a: SongCredits.Answer): String = env.text(
        when (a.by) {
            SongCredits.By.ID -> "credits_how_id"
            SongCredits.By.PICKED -> "credits_how_picked"
            SongCredits.By.CODE -> if (a.sure) "credits_how_code" else "credits_unsure_code"
            SongCredits.By.NAME -> "credits_unsure"
        },
    )

    /** Why there is nobody to show; null when there is. */
    fun nobody(env: Env, a: SongCredits.Answer): String? = when {
        a.song == null -> env.text("credits_none")
        a.credits.isEmpty() -> env.text("credits_nobody")
        else -> null
    }

    /** A recording in words: its artist, album, length and what tells it from the others. */
    fun line(r: SongCredits.Recording): String =
        listOf(r.artist, r.album, r.note, if (r.durationMs > 0) "%d:%02d".format(r.durationMs / 60_000, r.durationMs / 1000 % 60) else "").filter { it.isNotBlank() }.joinToString(" · ")

    /** A song of the user's with somebody: what they did there, and in how many playlists it is. */
    fun mine(env: Env, m: SongCredits.Mine, lists: Int): String = listOf(
        m.track.artistLine, m.roles.sorted().joinToString(", ") { role(env, it) }, env.plural("finder_in", lists, m.lists, lists), if (m.sure) "" else env.text("credits_unsure_short"),
    ).filter { it.isNotBlank() }.joinToString(" · ")

    fun looked(env: Env, f: SongCredits.Found): String = env.plural("credits_looked", f.lists, f.lists)

    /** What is left to look at, and what a press asks: null when nothing is. */
    fun left(env: Env, f: SongCredits.Found): String? =
        if (f.toCheck.isEmpty()) null else env.plural("credits_maybe", f.toCheck.size, f.toCheck.size) + " " + env.text("credits_check_note")

    fun check(env: Env, f: SongCredits.Found): String = minOf(f.toCheck.size, SongCredits.CHECK).let { env.plural("credits_check", it, it) }
}
