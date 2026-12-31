package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.SyncEngine

/**
 * A sync's page beyond its timing and changes, as the app's editor and sync menu: the matching
 * choices (how close a match must be, explicit versions, same album, studio versions only) and the
 * source's order kept; and the preview, what a run would do now, without changing anything.
 */

/** The "Matching" part of a sync's form; nothing for a radio sync, whose songs come as they play. */
internal fun Web.matchingFields(job: SyncJob?, /** False where "Keep the source's order" stands among the options ([orderField]). */ order: Boolean = true,
    /** Where the songs go: YouTube has a choice of its own. */ dst: com.xlollx.songport.providers.MusicProvider? = job?.let { com.xlollx.songport.providers.Providers.byId(it.target.provider) }): String {
    if (job?.radio != null) return ""
    val p = job?.policy ?: com.xlollx.songport.model.MatchPolicy()
    // Chips on a phone, as in the app.
    fun radio(name: String, value: Int, now: Int, text: String, chip: String) =
        """<label class="check pk"><input type="radio" name="$name" value="$value"${if (value == now) " checked" else ""}> <span class="wd">${h(text)}</span><span class="ph">${th(chip)}</span></label>"""
    fun box(name: String, on: Boolean, wide: String, title: String, about: String, help: String = "") =
        """<label class="check"><input type="checkbox" name="$name"${if (on) " checked" else ""}> ${words(th(wide), tx(title), tx(about))}$help</label>"""
    return """
<input type="hidden" name="matching" value="1">""" + fold("matching", tx("policy_title"), tx("policy_desc"), p != com.xlollx.songport.model.MatchPolicy(), """<fieldset style="border:0;padding:0;margin:12px 0 0"><legend class="wd" style="font-weight:600;font-size:14px">${th("policy_title")}</legend>
<label class="wd">${th("web_how_close_a_match_must_be")}</label><h4 class="ph sub"><span>${th("policy_strictness")}</span>${Help.button("strictness")}</h4>
<div class="pks">${radio("strictness", -1, p.strictness, tx("web_lenient_more_songs_found_more_of"), "policy_loose")}
${radio("strictness", 0, p.strictness, tx("policy_normal"), "policy_normal")}
${radio("strictness", 1, p.strictness, tx("web_strict_only_very_close_matches"), "policy_strict")}</div><p class="muted ph">${th("policy_strictness_desc")}</p>
<label class="wd">${th("policy_explicit")}</label><h4 class="ph sub"><span>${th("policy_explicit")}</span>${Help.button("explicit")}</h4>
<div class="pks">${radio("explicit", -1, p.explicit, tx("web_prefer_the_clean_version"), "policy_explicit_clean")}
${radio("explicit", 0, p.explicit, tx("policy_explicit_any"), "policy_explicit_any")}
${radio("explicit", 1, p.explicit, tx("web_prefer_the_explicit_version"), "policy_explicit_yes")}</div>
${box("explicitOnly", p.explicitOnly, "web_only_that_version_never_the_other", "policy_explicit_only", "policy_explicit_only_desc")}
${box("sameAlbum", p.sameAlbum, "web_same_album_a_song_from_another", "policy_same_album", "policy_same_album_desc", Help.button("album"))}
${box("studioOnly", p.studioOnly, "web_studio_versions_only_never_a_live", "policy_studio", "policy_studio_desc")}
${box("artistNamesCanDiffer", p.artistsMayDiffer, "web_artist_names_can_differ_the_same", "policy_artists_differ", "policy_artists_differ_desc")}
${preferred("edition", p.edition, true)}${if (dst?.hasVideos == true) preferred("media", p.media, true) else ""}
${if (order) box("keepOrder", job?.keepOrder == true, "web_keep_the_sources_order_in_the", "editor_keep_order", "editor_keep_order_desc", Help.button("order")) else ""}</fieldset>""") + """
<fieldset style="border:0;padding:0;margin:12px 0 0"><legend style="font-weight:600;font-size:14px;padding:0">${th("filters_title")}</legend><p class="muted ph">${th("filters_desc")}</p>
<label>${th("web_blocklist", blocklistNow(this))}</label>
${filterRadios("blocklist", job?.blocklistMode)}
<label>${th("filter_ai")}</label>
${filterRadios("aiFilter", job?.aiFilterMode)}</fieldset>"""
}

/** The names of what a sync may prefer among tracks that are the same recording ([com.xlollx.songport.sync.SameSong]), as the app has them. */
private val PREFERRED = mapOf(
    com.xlollx.songport.model.MatchPolicy.ANY to "edition_any", com.xlollx.songport.model.MatchPolicy.ORIGINAL to "edition_original", com.xlollx.songport.model.MatchPolicy.DELUXE to "edition_deluxe",
    com.xlollx.songport.model.MatchPolicy.SONG to "media_song", com.xlollx.songport.model.MatchPolicy.VIDEO to "media_video",
)

/** The words of [name] ("edition" or "media") in Settings now. */
internal fun Web.preferredNow(name: String): String = env.store.data.settings.let { tx(PREFERRED[if (name == "edition") it.edition else it.media] ?: "edition_any") }

/** The choice [name] ("edition", "media") with [now] ticked; [own]: a sync's, which may also follow Settings (""). */
internal fun Web.preferred(name: String, now: String?, own: Boolean): String {
    val words = if (name == "edition") com.xlollx.songport.model.MatchPolicy.EDITIONS else com.xlollx.songport.model.MatchPolicy.MEDIA
    fun one(value: String, text: String) = """<label class="check pk"><input type="radio" name="$name" value="$value"${if (value == now.orEmpty()) " checked" else ""}> <span>${h(text)}</span></label>"""
    val head = if (own) """<label class="wd">${th("policy_$name")}</label><h4 class="ph sub"><span>${th("policy_$name")}</span></h4>""" else ""
    return head + """<div class="pks">${if (own) one("", tx("choice_as_settings", preferredNow(name))) else ""}${words.joinToString("\n") { one(it, tx(PREFERRED.getValue(it))) }}</div><p class="muted">${th("policy_${name}_desc")}</p>"""
}

/** "Keep the source order" among the options, as the app's editor has it: where the destination can put its songs in order, or when none is chosen yet. */
internal fun Web.orderField(job: SyncJob?, dst: com.xlollx.songport.providers.MusicProvider?): String =
    if (dst != null && !com.xlollx.songport.Features.reorderOn(dst) && dst.addSpacingMs(com.xlollx.songport.providers.MusicProvider.LIKED_ID) <= 0) "" else
        """<div class="c-order"><label class="check"><input type="checkbox" name="keepOrder"${if (job?.keepOrder == true) " checked" else ""}> ${words(th("web_keep_the_sources_order_in_the"), tx("editor_keep_order"), tx("editor_keep_order_desc"))}${Help.button("order")}</label></div>"""

/** Liked songs into Liked songs, as [typed] says. */
internal fun bothLikes(typed: NewSyncForm): Boolean = com.xlollx.songport.providers.MusicProvider.LIKED_ID.let { typed["srcPlaylist"] == it && typed["dstPlaylist"] == it }

/**
 * Under the order, for a sync from Liked songs to those of [dst] ([likes]; null: the menus of this page say it, read with CSS
 * alone): whether [dst] takes the day of a like, and a playlist of all the likes by date, made and started with one press.
 */
internal fun Web.likesByDate(dst: com.xlollx.songport.providers.MusicProvider?, likes: Boolean?): String {
    if (dst == null || likes == false || !dst.supportsLikedTarget) return ""
    val liked = com.xlollx.songport.providers.MusicProvider.LIKED_ID
    val takes = dst.takesLikeDates(env)
    val unordered = !takes && dst.addSpacingMs(liked) > 0
    val make = if (!dst.canWrite || !dst.canCreatePlaylists) "" else """<p class="muted">${th("likes_date_make_desc", dst.displayName)}</p>
<p><button class="secondary" formaction="/syncs/likes-by-date" formnovalidate name="likesOn" value="${h(dst.id)}">${th("recipe_all_likes_title")}</button></p>"""
    return """<div class="likes-day"><p class="muted${if (unordered) " in-order" else ""}">${th(if (takes) "likes_date_taken" else "likes_date_not_taken", dst.displayName)}</p>$make</div>""" +
        // A browser without :has() (Safari before 15.4) shows the text and the button always: nothing is out of reach there.
        if (!unordered && likes != null) "" else """<style>@supports selector(:has(*)){${if (unordered) "form:has(input[name=keepOrder]:not(:checked)) .likes-day .in-order{display:none}" else ""}${
            if (likes == null) "form:not(:has(select[name=srcPlaylist] option[value='$liked']:checked)) .likes-day,form:not(:has(select[name=dstPlaylist] option[value='$liked']:checked)) .likes-day{display:none}" else ""}}</style>"""
}

/** POST /syncs/likes-by-date: that playlist, its rules and its sync ([KeptMerge.likesByDate]), with the first run started: to the sync's page, which says what was made. */
internal fun Web.likesByDatePost(r: Web.Req) {
    val p = r.form["likesOn"]?.let { com.xlollx.songport.providers.Providers.byId(it) }?.takeIf { usable(it) } ?: return redirect(r.ex, "/?err=${q(tx("web_error"))}")
    runCatching { com.xlollx.songport.sync.KeptMerge.likesByDate(env, p, "") { com.xlollx.songport.sync.Timing.apply(it, com.xlollx.songport.sync.KeptMerge.EVERY, null, emptyList()) } }.fold({ job ->
        runner.start(job)
        redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(com.xlollx.songport.sync.KeptMerge.likesSaid(env, job, timingSaid(job)))}")
    }, { redirect(r.ex, "/?err=${q(it.message ?: tx("web_error"))}") })
}

private fun blocklistNow(w: Web): String = w.env.store.data.settings.blocklist.let { if (it.isEmpty()) " ${th("web_settings_off_the_list_is_empty")}" else " ${th("web_settings_on_on_the_list", it.size)}" }

private fun filterRadios(name: String, now: com.xlollx.songport.model.FilterMode?): String {
    val cur = now ?: com.xlollx.songport.model.FilterMode.FOLLOW
    fun r(m: com.xlollx.songport.model.FilterMode, text: String) =
        """<label class="check"><input type="radio" name="$name" value="${m.name}"${if (m == cur) " checked" else ""}> ${h(text)}</label>"""
    return r(com.xlollx.songport.model.FilterMode.FOLLOW, tx("filter_follow")) + r(com.xlollx.songport.model.FilterMode.ON, tx("filter_always")) + r(com.xlollx.songport.model.FilterMode.OFF, tx("web_stats_never"))
}

/** [job] with the choices of [matchingFields], when its form had them. */
internal fun withMatching(job: SyncJob, form: Map<String, String>): SyncJob {
    if (form["matching"] != "1" || job.radio != null) return job
    fun level(k: String, now: Int) = form[k]?.toIntOrNull()?.takeIf { it in -1..1 } ?: now
    val p = job.policy.copy(
        strictness = level("strictness", job.policy.strictness),
        explicit = level("explicit", job.policy.explicit),
        sameAlbum = form["sameAlbum"] == "on",
        studioOnly = form["studioOnly"] == "on",
        artistsMayDiffer = form["artistNamesCanDiffer"] == "on",
        explicitOnly = form["explicitOnly"] == "on",
        // A form without the choice (YouTube's, for another service) leaves it as it is.
        edition = form["edition"]?.let { v -> v.takeIf { it in com.xlollx.songport.model.MatchPolicy.EDITIONS } } ?: job.policy.edition.takeIf { form["edition"] == null },
        media = form["media"]?.let { v -> v.takeIf { it in com.xlollx.songport.model.MatchPolicy.MEDIA } } ?: job.policy.media.takeIf { form["media"] == null },
    )
    fun mode(k: String, now: com.xlollx.songport.model.FilterMode) = form[k]?.let { v -> com.xlollx.songport.model.FilterMode.values().firstOrNull { it.name == v } } ?: now
    return job.copy(policy = p, keepOrder = form["keepOrder"] == "on", blocklistMode = mode("blocklist", job.blocklistMode), aiFilterMode = mode("aiFilter", job.aiFilterMode))
}

/** Preview on a sync's page: what a run would do now, read in the background (both playlists are read), shown on the task's page. */
internal fun Web.startPreview(r: Web.Req, job: SyncJob) {
    val back = "/syncs/${q(job.id)}"
    if (job.radio != null) return redirect(r.ex, "$back?err=${q(tx("web_a_radio_syncs_songs_come_from"))}")
    val task = Tasks.startOnce(tx("web_preview_of", job.name), back, { env.log("preview", it) }, env.owner) { t ->
        t.progress = tx("web_reading_both_playlists")
        // As the app's preview: every removal is shown, with whether a run would hold it back; nothing is changed.
        val plan = SyncEngine(env).plan(job, createTarget = false, interactive = true)
        previewHtml(job, plan)
    } ?: return redirect(r.ex, "$back?err=${q(tx("web_its_preview_is_already_being_read"))}")
    redirect(r.ex, "/tools/task/${q(task.id)}")
}

private fun Web.previewHtml(job: SyncJob, plan: com.xlollx.songport.model.SyncPlan): String {
    fun songs(title: String, tracks: List<Track>, open: Boolean = true, block: Boolean = false): String {
        if (tracks.isEmpty()) return ""
        // "Will add" rows: put the song or its artist on the blocklist (the app's blacklist actions).
        fun blockButtons(t: Track) = if (!block || t.artists.isEmpty()) "" else " " +
            Html.postButton("/settings/blocklist", env.text("blacklist_track"), "secondary", mapOf("lines" to "${t.artists.first()} - ${t.title}")) + " " +
            Html.postButton("/settings/blocklist", env.text("blacklist_artist"), "secondary", mapOf("lines" to t.artists.first()))
        val shown = tracks.take(200).joinToString("") { "<li>${h(it.artistLine)} – ${h(it.title)}${blockButtons(it)}</li>" }
        val more = if (tracks.size > 200) """<li class="muted">…${th("web_and_more", tracks.size - 200)}</li>""" else ""
        return """<details${if (open) " open" else ""}><summary><b>$title (${tracks.size})</b></summary><ul>$shown$more</ul></details>"""
    }
    val id = q(job.id)
    val held = if (plan.toRemove.isNotEmpty() && plan.removalsNeedConfirmation) """<p class="muted">${th("web_a_run_holds_these_removals_back")}</p>""" else ""
    val shrunk = plan.targetShrunkFrom.takeIf { it > 0 }?.let {
        // The server's library changed: the rebuild is the run anyway, asked for here. Emptied in part,
        // it says how many went; the run puts the playlist back in the source's order.
        if (plan.targetEmptied) """<p class="err">${h(if (plan.targetCount > 0) env.text("error_target_library_changed_part", label(job.target.provider), it - plan.targetCount)
            else env.text("error_target_library_changed", label(job.target.provider)))}</p>""" +
            Html.postButton("/syncs/${q(job.id)}/run-anyway", tx("web_rebuild"), "secondary")
        else """<p class="err">${th("web_the_destination_had_songs_at_the", it, plan.targetCount)}</p>"""
    }.orEmpty()
    val nothing = if (plan.toAdd.isEmpty() && plan.toRemove.isEmpty() && plan.unmatched.isEmpty() && plan.uncertain.isEmpty()) """<p class="ok">${th("web_nothing_to_do_the_destination_is")}</p>""" else ""
    return """<div class="card"><h2 style="margin-top:0">${h(job.name)}</h2><p class="muted">${h(label(job.source.provider))}: ${h(job.source.playlistName)} → ${h(label(job.target.provider))}: ${h(job.target.playlistName.ifBlank { th("web_new_playlist") })}</p>
<div class="stats"><p class="stat"><b>${plan.sourceCount}</b><span class="muted">${th("web_in_the_source")}</span></p><p class="stat"><b>${plan.alreadyPresent}</b><span class="muted">${th("preview_tile_present")}</span></p><p class="stat"><b>${plan.ignored}</b><span class="muted">${th("saved_matches_ignored_line")}</span></p></div>
$nothing$shrunk${songs(tx("web_will_add"), plan.toAdd, block = true)}${songs(tx("web_will_remove"), plan.toRemove)}$held${songs(tx("web_stats_col_not_found"), plan.unmatched, open = false)}${songs(tx("web_to_check"), plan.uncertain.map { it.source }, open = false)}
${(plan.notes + listOfNotNull(env.text("resume_preview").takeIf { plan.dailyStop != null && job.enabled })).joinToString("") { """<p class="muted">${h(it)}</p>""" }}
<p class="muted">${th("web_nothing_was_changed_a_run_may")}</p>
<div class="actions">${Html.postButton("/syncs/$id/run", tx("run_now"))} <a class="button secondary" href="/syncs/$id">${th("web_back_to_the_sync")}</a></div></div>"""
}
