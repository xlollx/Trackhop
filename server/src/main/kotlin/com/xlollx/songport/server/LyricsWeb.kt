package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import java.text.DateFormat
import java.util.Date

/** Tools › Lyrics (Docker only, for whoever runs the server): see [Lyrics]. */
internal fun Web.lyricsPage(r: Web.Req) {
    if (edition != Html.Edition.SERVER || !env.may(Permissions.ADMIN)) return send(r.ex, 403, page(Tasks.shown(Lyrics.TITLE), NOT_ALLOWED))
    val root = Lyrics.musicDir
    if (root == null) {
        return send(r.ex, 200, page(Tasks.shown(Lyrics.TITLE), """<div class="card"><p>${th("web_trackhop_can_save_lyrics_next_to")}</p>
<p>${th("web_give_it_the_music_folder_mount")}</p>
<pre>    volumes:
      - /path/to/music:/music
    environment:
      - SONGPORT_MUSIC=/music</pre>
<p><a href="https://trackhop.org/guide/docker#lyrics">${th("shared_how")}</a></p></div>"""))
    }
    if (r.method == "POST") {
        when (r.form["action"]) {
            "weekly" -> {
                Lyrics.setWeekly(env, r.form["weekly"] == "on")
                return redirect(r.ex, "/tools/lyrics?ok=${q(tx("web_lidarr_saved"))}")
            }
            else -> {
                if (Tasks.running(Lyrics.TITLE)) return redirect(r.ex, "/tools/lyrics?err=${q(tx("web_lyrics_are_already_being_looked_for"))}")
                val folder = r.form["folder"].orEmpty().trim()
                if (Lyrics.target(root, folder) == null) return redirect(r.ex, "/tools/lyrics?err=${q(tx("web_is_not_a_folder_of_the", folder))}")
                val options = Lyrics.Options(folder, syncedOnly = r.form["synced"] == "on", retryMissing = r.form["retry"] == "on")
                val task = Tasks.start(Lyrics.TITLE, "/tools/lyrics", { env.log("lyrics", it) }, env.owner, env.marks) { t -> lyricsResult(Lyrics.run(env, options) { t.progress = it }) }
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
    }
    val body = StringBuilder(notice(r))
    body.append(
        """<div class="card"><p>${th("web_for_each_music_file_in_without", h(root.path), """<a href="https://lrclib.net">""")}</p>
<p class="muted">${th("web_files_that_have_lyrics_already")}</p></div>""",
    )
    if (Tasks.running(Lyrics.TITLE)) body.append("""<div class="card"><p>${th("web_looking_for_lyrics_now")}</p></div>""")
    body.append(
        """<form method="post" action="/tools/lyrics" class="card"><input type="hidden" name="action" value="run">
<label>${th("web_folder_inside_the_library_empty_all")}</label><input type="text" name="folder" placeholder="Queen/Jazz">
<label><input type="checkbox" name="synced"> ${th("web_synced_lyrics_only")}</label>
<label><input type="checkbox" name="retry"> ${th("web_ask_again_for_the_files_not")}</label>
<p><button>${th("web_find_lyrics")}</button></p></form>""",
    )
    val weekly = if (Lyrics.weekly(env)) " checked" else ""
    body.append(
        """<form method="post" action="/tools/lyrics" class="card"><input type="hidden" name="action" value="weekly">
<label><input type="checkbox" name="weekly"$weekly> ${th("web_every_week_for_the_files_added")}</label>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""",
    )
    Lyrics.lastRun(env)?.let { s ->
        body.append("""<div class="card"><h3>${th("web_last_time")}</h3><p class="muted">${h(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.at)))}</p>${counts(s)}</div>""")
    }
    send(r.ex, 200, page(Tasks.shown(Lyrics.TITLE), body.toString()))
}

private fun counts(s: Lyrics.Summary): String = buildString {
    append("<ul>")
    append("<li>${th("web_music_files", s.files)}</li>")
    append("<li>${th("web_lyrics_saved_synced_plain", s.saved, s.synced, s.plain)}</li>")
    if (s.had > 0) append("<li>${th("web_had_lyrics_already", s.had)}</li>")
    if (s.instrumental > 0) append("<li>${th("web_instrumentals", s.instrumental)}</li>")
    append("<li>${thp("group_not_found_count", s.missing, s.missing)}</li>")
    if (s.unreadable > 0) append("<li>${th("web_without_artist_and_title_tags_or", s.unreadable)}</li>")
    append("</ul>")
}

/** The result page of a run: the counts, and the files LRCLIB did not know. */
internal fun lyricsResult(s: Lyrics.Summary): String = buildString {
    append("""<div class="card ok"><h3>${th("web_task_lyrics")}</h3>${counts(s)}</div>""")
    if (s.missingPaths.isNotEmpty()) {
        append("""<div class="card"><h3>${th("web_stats_chart_not_found")}</h3><p class="muted">${th("web_tagged_differently_from_lrclib_or")}</p><ul>""")
        s.missingPaths.take(200).forEach { append("<li>${h(it)}</li>") }
        if (s.missingPaths.size > 200) append("<li>… ${th("web_and_more", s.missingPaths.size - 200)}</li>")
        append("</ul></div>")
    }
}
