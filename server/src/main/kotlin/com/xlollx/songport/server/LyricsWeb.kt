package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import java.text.DateFormat
import java.util.Date

/** Tools › Lyrics (Docker only, for whoever runs the server): see [Lyrics]. */
internal fun Web.lyricsPage(r: Web.Req) {
    if (edition != Html.Edition.SERVER || !env.may(Permissions.ADMIN)) return send(r.ex, 403, page(Tasks.shown(Lyrics.TITLE), NOT_ALLOWED))
    val root = Lyrics.musicDir
    if (root == null) {
        return send(r.ex, 200, page(Tasks.shown(Lyrics.TITLE), ToolLook.look("""<div class="card wt-t1"><p>${th("web_trackhop_can_save_lyrics_next_to")}</p>
<p>${th("web_give_it_the_music_folder_mount")}</p>
<pre>    volumes:
      - /path/to/music:/music
    environment:
      - SONGPORT_MUSIC=/music</pre>
<p><a href="https://trackhop.org/guide/docker#lyrics">${th("shared_how")}</a></p></div>""")))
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
    if (Tasks.running(Lyrics.TITLE)) body.append("""<div class="card"><p>${th("web_looking_for_lyrics_now")}</p></div>""")
    body.append(
        """<form method="post" action="/tools/lyrics" class="card wt-form"><input type="hidden" name="action" value="run">
<label for="folder">${th("web_folder_inside_the_library_empty_all")}</label><input type="text" id="folder" name="folder" placeholder="Queen/Jazz">
<label class="check"><input type="checkbox" name="synced"> ${th("web_synced_lyrics_only")}</label>
<label class="check"><input type="checkbox" name="retry"> ${th("web_ask_again_for_the_files_not")}</label>
<p class="wt-do"><button>${th("web_find_lyrics")}</button></p></form>""",
    )
    val weekly = if (Lyrics.weekly(env)) " checked" else ""
    body.append(
        """<form method="post" action="/tools/lyrics" class="card wt-form"><input type="hidden" name="action" value="weekly">
<label class="check"><input type="checkbox" name="weekly"$weekly> ${th("web_every_week_for_the_files_added")}</label>
<p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""",
    )
    Lyrics.lastRun(env)?.let { s ->
        body.append(ToolLook.head(tx("web_last_time"), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.at))) + counts(s))
    }
    body.append(ToolLook.about(th("web_for_each_music_file_in_without", h(root.path), """<a href="https://lrclib.net">"""), th("web_files_that_have_lyrics_already")))
    send(r.ex, 200, page(Tasks.shown(Lyrics.TITLE), ToolLook.look(body.toString())))
}

/** What a run did, a row each. */
private fun counts(s: Lyrics.Summary): String = """<div class="card wt-l">""" + listOfNotNull(
    th("web_music_files", s.files), th("web_lyrics_saved_synced_plain", s.saved, s.synced, s.plain),
    th("web_had_lyrics_already", s.had).takeIf { s.had > 0 }, th("web_instrumentals", s.instrumental).takeIf { s.instrumental > 0 },
    thp("group_not_found_count", s.missing, s.missing), th("web_without_artist_and_title_tags_or", s.unreadable).takeIf { s.unreadable > 0 },
).joinToString("") { """<div class="wt-s">$it</div>""" } + "</div>"

/** The result page of a run: the counts, and the files LRCLIB did not know. */
internal fun lyricsResult(s: Lyrics.Summary): String = ToolLook.look(ToolLook.head(tx("web_task_lyrics")) + counts(s) + if (s.missingPaths.isEmpty()) "" else
    ToolLook.head(tx("web_stats_chart_not_found")) + ToolLook.rows(s.missingPaths.take(200).map { """<div class="wt-s">${h(it)}</div>""" }, s.missingPaths.size - 200) + ToolLook.about(th("web_tagged_differently_from_lrclib_or")))
