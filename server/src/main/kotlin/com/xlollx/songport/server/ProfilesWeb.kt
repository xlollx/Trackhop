package com.xlollx.songport.server

import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.BulkEdit
import com.xlollx.songport.sync.ProfileChanges
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import com.xlollx.songport.sync.SyncProfiles.Part
import com.xlollx.songport.sync.Timing

/**
 * Profiles for syncs (the app's Settings › Sync profiles, [SyncProfiles]): their list, the editor of one,
 * the page that gives one to the ticked syncs, and the choice on a new sync's form. The API is in ProfilesApi.kt.
 * Wi-Fi is the phone's own: a profile that came from the app keeps what it says of it, and here it changes no sync.
 */

private const val PAGE = "/settings/profiles"

internal fun weekday(): Int = java.time.LocalDate.now().dayOfWeek.value

/** [p] as it is given to a sync of this server. */
internal fun given(p: SyncProfile): SyncProfile = p.copy(wifiOnly = null)

// ------------------------------------------------------------------ in words

private fun onOff(v: Boolean) = tx(if (v) "bulk_on" else "bulk_off")
private fun filterSaid(m: FilterMode) = tx(when (m) { FilterMode.FOLLOW -> "filter_follow"; FilterMode.ON -> "filter_always"; FilterMode.OFF -> "filter_never" })
private fun changesSaid(c: ProfileChanges) = tx(when (c) { ProfileChanges.ADD -> "bulk_add_only"; ProfileChanges.MIRROR -> "editor_mirror"; ProfileChanges.ARCHIVE -> "editor_changes_archive" })
private fun ratingsSaid(r: BulkEdit.Ratings) = tx(when (r) { BulkEdit.Ratings.OFF -> "bulk_off"; BulkEdit.Ratings.OWN -> "bulk_ratings_own"; BulkEdit.Ratings.ALL -> "editor_copy_computed_ratings" })

/** The name of a part, as the sync editor calls that option. */
internal fun partSaid(part: Part): String = tx(when (part) {
    Part.TIMING -> "bulk_schedule"
    Part.WIFI -> "editor_wifi_only"
    Part.CHANGES -> "bulk_removals"
    Part.RENEWS -> "prof_renews"
    Part.ORDER -> "editor_keep_order"
    Part.MATCHING -> "policy_title"
    Part.BLOCKLIST -> "filter_blocklist"
    Part.AI -> "filter_ai"
    Part.COVER -> "editor_copy_cover"
    Part.RATINGS -> "editor_copy_ratings"
})

/** What [p] has for a part: "Daily at 07:30", "Mirror removals", "Strict, Same album: On". */
internal fun Web.partValue(p: SyncProfile, part: Part): String = when (part) {
    Part.TIMING -> SyncProfiles.schedule(env.store.data, p)?.takeIf { it.name.isNotBlank() }?.let { "${it.name} (${timingOf(p)})" } ?: timingOf(p)
    Part.WIFI -> onOff(p.wifiOnly == true)
    Part.CHANGES -> changesSaid(p.changes!!)
    Part.RENEWS -> onOff(p.renews == true)
    Part.ORDER -> onOff(p.keepOrder == true)
    Part.MATCHING -> listOfNotNull(
        p.strictness?.let { tx(if (it < 0) "policy_loose" else if (it > 0) "policy_strict" else "policy_normal") },
        p.explicit?.let { tx("policy_explicit") + ": " + tx(if (it > 0) "policy_explicit_yes" else if (it < 0) "policy_explicit_clean" else "policy_explicit_any") },
        if (p.explicitOnly) tx("policy_explicit_only") else null,
        p.sameAlbum?.let { tx("policy_same_album") + ": " + onOff(it) },
        p.studioOnly?.let { tx("policy_studio") + ": " + onOff(it) },
        p.artistsMayDiffer?.let { tx("policy_artists_differ") + ": " + onOff(it) },
    ).joinToString(", ")
    Part.BLOCKLIST -> filterSaid(p.blocklist!!)
    Part.AI -> filterSaid(p.aiFilter!!)
    Part.COVER -> onOff(p.copyCover == true)
    Part.RATINGS -> ratingsSaid(p.ratings!!)
}

private fun Web.timingOf(p: SyncProfile): String = SyncProfiles.timing(env.store.data, p)!!.let { t -> timingSaid(Timing.apply(BLANK, t.everyMinutes, t.at, t.days)) }

private val BLANK = SyncJob("", "", PlaylistRef(""), PlaylistRef(""))

/** A profile in a list, as the app's row: its name and, in a line or two, what it holds. */
private fun Web.profileFace(p: SyncProfile): String {
    val parts = SyncProfiles.parts(p)
    val said = parts.take(3).joinToString(" · ") { partSaid(it) + ": " + partValue(p, it) } + if (parts.size > 3) " · " + tx("prof_more", parts.size - 3) else ""
    return """<span class="pr-t"><b>${h(p.name)}</b><small>${h(said)}</small>${if (p.removes) """<small class="err">${th("prof_can_remove")}</small>""" else ""}</span>"""
}

/** The names of [jobs], five at most: "Road songs, Rainy evening and 3 more". */
internal fun syncNames(jobs: List<SyncJob>): String =
    jobs.take(5).joinToString(", ") { it.name.ifBlank { it.source.playlistName } } + if (jobs.size > 5) " " + tx("prof_more", jobs.size - 5) else ""

/** A browser without :has() shows every field, and says "after your yes" also once the tick is on. */
private const val STYLE = """<style>.pr-c{display:flex;align-items:center;gap:12px;min-height:48px;color:var(--ink);text-decoration:none}label.pr-c{cursor:pointer}.pr-c>input{flex:none}
.pr-t{flex:1;min-width:0;overflow-wrap:anywhere}.pr-t b,.pr-t small{display:block}.pr-t small{color:var(--ink-3);font-size:13px;font-weight:400;margin-top:2px}.pr-t small.err{color:var(--err)}
.pr-o{margin:16px 0 0}.pr-o>b{display:block;margin:0 0 6px;font-size:14px}.pr-o>.muted{margin:4px 0 0}.pr-o .pks{display:flex;flex-wrap:wrap;gap:2px 14px}.pr-o .pk{margin:0}.pr-w>.ph.sub{display:none!important}
.pr-yes{display:none}.pr-r{margin:0 0 10px}.pr-r small{display:block;color:var(--ink-3);font-size:13px}
@supports selector(:has(*)){.pr-c:has(input:checked){box-shadow:inset 0 0 0 2px var(--link)}form:has(input[name=removals]:checked) .pr-no{display:none}form:has(input[name=removals]:checked) .pr-yes{display:inline}
.pr-o:has(input[name=timing][value=""]:checked) .pr-w,.pr-f:has(input[name=changes][value=add]:checked) .pr-n,.pr-f:has(input[name=changes][value=archive]:checked) .pr-n,.pr-f:has(input[name=changes][value=archive]:checked) .pr-k,.pr-f:has(input[name=explicit][value=""]:checked) .pr-x,.pr-f:has(input[name=explicit][value="0"]:checked) .pr-x{display:none}}</style>"""

// ------------------------------------------------------------------ the list and the editor

/** GET and POST /settings/profiles: the list; with edit=, new= or from= (a sync's id) the editor. */
internal fun Web.profilesPage(r: Web.Req) {
    val d = env.store.data
    if (r.method == "POST") {
        val old = SyncProfiles.find(d, r.form["id"])
        if (r.form["action"] == "delete") {
            if (old != null) env.store.update { SyncProfiles.delete(it, old.id) }
            return redirect(r.ex, "$PAGE?ok=${q(tx("web_prof_deleted"))}")
        }
        val p = profileSent(r, old)
        val made = SyncProfiles.clean(p)
        val why = if (!SyncProfiles.valid(made)) tx("web_prof_needs") else if (SyncProfiles.taken(d, made)) tx("prof_name_taken") else null
        if (why != null) return profileEditor(r, p, old, why)
        env.store.update { SyncProfiles.save(it, made) }
        return redirect(r.ex, "$PAGE?ok=${q(tx("web_prof_saved", made.name))}")
    }
    SyncProfiles.find(d, r.query["edit"])?.let { return profileEditor(r, it, it) }
    r.query["from"]?.let { env.store.job(it) }?.let { j -> return profileEditor(r, SyncProfiles.from(j, "").copy(wifiOnly = null), null) }
    if ("new" in r.query) return profileEditor(r, SyncProfile(""), null)
    val body = StringBuilder(notice(r)).append(STYLE).append("""<p class="muted">${th("prof_intro")}</p>""")
    if (d.settings.syncProfiles.isEmpty()) body.append("""<p>${th("prof_empty")}</p>""")
    d.settings.syncProfiles.forEach { body.append("""<a class="card pr-c" href="$PAGE?edit=${q(it.id)}">${profileFace(it)}</a>""") }
    body.append("""<p><a class="button secondary" href="$PAGE?new=1">${th("prof_new")}</a></p>""")
    send(r.ex, 200, page(tx("prof_title"), body.toString()))
}

/** One option of the editor: "Leave as is" ("") or one of [choices]. */
private fun option(name: String, label: String, now: String?, choices: List<Pair<String, String>>, about: String = "", more: String = "", css: String = ""): String {
    fun chip(value: String, text: String) = """<label class="check pk"><input type="radio" name="$name" value="$value"${if (value == now.orEmpty()) " checked" else ""}> <span>${h(text)}</span></label>"""
    return """<div class="pr-o${if (css.isEmpty()) "" else " $css"}"><b id="po-$name">${h(label)}</b><div class="pks" role="radiogroup" aria-labelledby="po-$name">${chip("", tx("bulk_leave"))}${choices.joinToString("") { (v, t) -> chip(v, t) }}</div>${if (about.isEmpty()) "" else """<p class="muted">${h(about)}</p>"""}$more</div>"""
}

private fun switched(name: String, label: String, now: Boolean?, about: String = "", css: String = "") =
    option(name, label, now?.let { if (it) "on" else "off" }, listOf("on" to tx("bulk_on"), "off" to tx("bulk_off")), about, css = css)

/** A part of the editor, folded on a phone as the sync's own are: its name and how many of its options are set. */
private fun part(id: String, title: String, set: Int, body: String) = """<h2 class="wd">${h(title)}</h2>""" + fold(id, title, if (set > 0) tx("prof_n_set", set) else "", false, body)

private fun Web.profileEditor(r: Web.Req, p: SyncProfile, old: SyncProfile?, refused: String? = null) {
    val timed = p.everyMinutes?.let { Timing.apply(BLANK, it, p.at, p.days).copy(scheduleId = p.scheduleId?.takeIf { id -> Schedules.find(env.store.data, id) != null }) }
    val filters = FilterMode.entries.map { it.name to filterSaid(it) }
    val form = option("timing", tx("bulk_schedule"), if (timed != null) "set" else null, listOf("set" to tx("prof_set")), more = """<div class="pr-w">${scheduleFields(timed)}</div>""") +
        option("changes", tx("bulk_removals"), p.changes?.name?.lowercase(), ProfileChanges.entries.map { it.name.lowercase() to changesSaid(it) }, tx("editor_mirror") + ": " + tx("editor_mirror_desc") + " " + tx("prof_removes_later")) +
        switched("renews", tx("prof_renews"), p.renews, tx("editor_follows_desc"), "pr-n") +
        switched("keepOrder", tx("editor_keep_order"), p.keepOrder, css = "pr-k") +
        part("matching", tx("policy_title"), p.matchingSet, option("strictness", tx("policy_strictness"), p.strictness?.toString(), listOf("-1" to tx("policy_loose"), "0" to tx("policy_normal"), "1" to tx("policy_strict"))) +
        option("explicit", tx("policy_explicit"), p.explicit?.toString(), listOf("0" to tx("policy_explicit_any"), "1" to tx("policy_explicit_yes"), "-1" to tx("policy_explicit_clean")),
            more = """<label class="check pr-x"><input type="checkbox" name="explicitOnly"${if (p.explicitOnly) " checked" else ""}> <span class="tt">${th("policy_explicit_only")}<small class="muted" style="display:block">${th("policy_explicit_only_desc")}</small></span></label>""") +
        switched("sameAlbum", tx("policy_same_album"), p.sameAlbum) + switched("studioOnly", tx("policy_studio"), p.studioOnly) + switched("artists", tx("policy_artists_differ"), p.artistsMayDiffer)) +
        part("filters", tx("filters_title"), p.filtersSet, option("blocklist", tx("filter_blocklist"), p.blocklist?.name, filters) + option("aiFilter", tx("filter_ai"), p.aiFilter?.name, filters)) +
        part("target", tx("prof_where_taken"), p.targetSet, switched("copyCover", tx("editor_copy_cover"), p.copyCover) +
        option("ratings", tx("editor_copy_ratings"), p.ratings?.name, BulkEdit.Ratings.entries.map { it.name to ratingsSaid(it) }, tx("bulk_ratings_skipped")))
    val delete = if (old == null) "" else Html.postButton(PAGE, tx("prof_delete"), "danger", mapOf("action" to "delete", "id" to old.id), confirm = tx("prof_delete_keep"))
    send(r.ex, if (refused != null) 400 else 200, page(tx(if (old == null) "prof_new" else "prof_edit"), (refused?.let { """<div class="card err" role="alert">${h(it)}</div>""" } ?: notice(r)) + STYLE +
        """<form method="post" action="$PAGE" class="card pr-f">${old?.let { """<input type="hidden" name="id" value="${h(it.id)}">""" }.orEmpty()}<label for="pname">${th("prof_name")}</label><input type="text" id="pname" name="name" maxlength="${SyncProfiles.MAX_NAME}" value="${h(p.name)}" required>
<p class="muted">${th("prof_editor_intro")}</p>$form
<p class="pin"><button>${th("save")}</button> <a class="button secondary" href="$PAGE">${th("cancel")}</a></p></form>$delete"""))
}

/** The editor's form as a profile, on [old] or a new one; what "Leave as is" stands at is not in it. */
private fun Web.profileSent(r: Web.Req, old: SyncProfile?): SyncProfile {
    val f = r.form
    fun flag(k: String): Boolean? = when (f[k]) { "on" -> true; "off" -> false; else -> null }
    fun level(k: String): Int? = f[k]?.toIntOrNull()?.takeIf { it in -1..1 }
    val timed = if (f["timing"] != "set") null else withSavedSchedule(withTiming(BLANK, r), f)
    val t = timed?.let { Schedules.specOf(it) }
    return SyncProfile(
        old?.id ?: SyncProfiles.newId(), f["name"].orEmpty().trim(), t?.everyMinutes, t?.at, t?.days.orEmpty(), timed?.scheduleId, wifiOnly = old?.wifiOnly,
        changes = ProfileChanges.entries.firstOrNull { it.name.equals(f["changes"], ignoreCase = true) }, renews = flag("renews"), ratings = BulkEdit.Ratings.entries.firstOrNull { it.name == f["ratings"] },
        keepOrder = flag("keepOrder"), strictness = level("strictness"), explicit = level("explicit"), explicitOnly = f["explicitOnly"] == "on",
        sameAlbum = flag("sameAlbum"), studioOnly = flag("studioOnly"), artistsMayDiffer = flag("artists"),
        blocklist = FilterMode.entries.firstOrNull { it.name == f["blocklist"] }, aiFilter = FilterMode.entries.firstOrNull { it.name == f["aiFilter"] }, copyCover = flag("copyCover"),
    )
}

// ------------------------------------------------------------------ onto the ticked syncs

/** What lets syncs remove songs, by the syncs' names: the sentences the tick answers. */
internal fun removalsSaid(plan: SyncProfiles.Plan): List<String> = listOfNotNull(
    plan.startRemoving.takeIf { it.isNotEmpty() }?.let { tp("prof_start_removing", it.size, it.size, syncNames(it)) },
    plan.removeFreely.takeIf { it.isNotEmpty() }?.let { tp("prof_remove_freely", it.size, it.size, syncNames(it)) },
)

/** The syncs [removalsSaid] speaks of, as a form keeps them: a yes holds for those that were named, not for others added since. */
private fun named(plan: SyncProfiles.Plan) = "${plan.startRemoving.joinToString(",") { it.id }};${plan.removeFreely.joinToString(",") { it.id }}"

/** The bar's "Apply a profile": which one, then what it would change on how many of the ticked syncs. Nothing is saved here. */
internal fun Web.profileApplyPage(r: Web.Req, ticked: List<SyncJob>, refused: String? = null) {
    val d = env.store.data
    val jobs = BulkEdit.selected(d, ticked.map { it.id }.toSet())
    if (jobs.isEmpty()) return redirect(r.ex, "/?select=1&err=${q(tx("web_these_syncs_are_changed_from_their"))}")
    val p = SyncProfiles.find(d, r.form["profile"])
    val plan = p?.let { SyncProfiles.plan(d, jobs.map { j -> j.id }.toSet(), given(it), removals = false, weekday()) }
    val n = tp("status_syncs", jobs.size, jobs.size)
    val body = StringBuilder(refused?.let { """<div class="card err" role="alert">${h(it)}</div>""" }.orEmpty()).append(STYLE)
    body.append("""<form method="post" action="/syncs/bulk">${jobs.joinToString("") { """<input type="hidden" name="job" value="${h(it.id)}">""" }}<input type="hidden" name="action" value="profile"><p class="muted">${h(n)}: ${h(jobs.joinToString(", ") { it.name })}</p>""")
    if (d.settings.syncProfiles.isEmpty()) body.append("""<p>${th("prof_empty")}</p>""")
    d.settings.syncProfiles.forEach { body.append("""<label class="card pr-c"><input type="radio" name="profile" value="${h(it.id)}"${if (it.id == p?.id) " checked" else ""} onchange="this.form.submit()">${profileFace(it)}</label>""") }
    if (d.settings.syncProfiles.isNotEmpty()) body.append("""<noscript><p><button class="secondary" formnovalidate>${th("web_prof_see")}</button></p></noscript>""")
    body.append("""<p>${if (jobs.size == 1) """<a href="$PAGE?from=${q(jobs[0].id)}">${th("prof_from_sync")}</a> · """ else ""}<a href="$PAGE">${th("sched_manage")}</a></p>""")
    if (p != null && plan != null) {
        body.append("""<div class="card"><h2>${th("prof_what_changes")}</h2>""")
        plan.rows.forEach { row ->
            val said = listOfNotNull(
                row.changes.takeIf { it > 0 }?.let { tp("prof_row_changes", it, it) }, row.waits.takeIf { it > 0 }?.let { tp("prof_row_waits", it, it) }, row.same.takeIf { it > 0 }?.let { tp("prof_row_same", it, it) },
            ) + row.why.map { (why, n) -> tp("prof_row_keeps", n, n, tx("prof_why_" + why.name.lowercase())) }
            body.append("""<p class="pr-r">${h(partSaid(row.part))}: ${h(partValue(p, row.part))}${said.joinToString("") { "<small>${h(it)}</small>" }}</p>""")
        }
        if (p.ratings != null && p.ratings != BulkEdit.Ratings.OFF) body.append(starsLoved(starsTargets(jobs.filter { BulkEdit.takesRatings(it) })))
        body.append("</div>")
        val nothing = plan.changed.isEmpty()
        if (plan.asks) body.append("""<div class="card err"><input type="hidden" name="named" value="${h(named(plan))}">${removalsSaid(plan).joinToString("") { "<p>${h(it)}</p>" }}<label class="check"><input type="checkbox" name="removals"${if (nothing) " required" else ""}> <b>${th("prof_removals_yes")}</b></label><p class="muted">${th("prof_without_yes")}</p></div>""")
        body.append("""<p class="muted">${th(if (nothing) (if (plan.asks) "prof_nothing_else" else "prof_nothing") else "prof_copy_note")}</p>""")
        if (!nothing || plan.asks) body.append("""<p class="pin"><button name="action" value="profile-apply">${applyWords(plan.changed.size.takeIf { it > 0 } ?: jobs.size, SyncProfiles.plan(d, jobs.map { it.id }.toSet(), given(p), removals = true, weekday()).changed.size)}</button> <a class="button secondary" href="/?select=1">${th("cancel")}</a></p>""")
    }
    send(r.ex, 200, page(tx("prof_apply"), body.append("</form>").toString()))
}

/** The button's words, "Apply to 3 syncs": as it stands, and with the tick to the removals ([yes]) if that makes them more. */
private fun applyWords(n: Int, yes: Int): String {
    fun said(k: Int) = h(if (k == 1) tx("style_apply") else tp("bulk_apply_n", k, k))
    return if (yes <= n) said(n) else """<span class="pr-no">${said(n)}</span><span class="pr-yes">${said(yes)}</span>"""
}

/** The page above, answered: the profile's options copied onto the syncs, the removals only with their tick. */
internal fun Web.profileApply(r: Web.Req, ticked: List<SyncJob>) {
    val ids = ticked.map { it.id }.toSet()
    val p = SyncProfiles.find(env.store.data, r.form["profile"])?.let(::given) ?: return profileApplyPage(r, ticked)
    val yes = r.form["removals"] == "on"
    // Another sync would remove by now than those the sentence named: said again, with the tick to give again.
    if (yes && r.form["named"] != named(SyncProfiles.plan(env.store.data, ids, p, false, weekday()))) return profileApplyPage(r, ticked)
    var plan: SyncProfiles.Plan? = null
    env.store.update { d -> SyncProfiles.plan(d, ids, p, yes, weekday()).also { plan = it }.after }
    val done = plan!!
    if (done.changed.isEmpty()) return profileApplyPage(r, ticked, tx(if (done.asks) "web_prof_yes_first" else "prof_nothing"))
    redirect(r.ex, "/?ok=${q(tp("bulk_done", done.changed.size, done.changed.size))}")
}

// ------------------------------------------------------------------ on a new sync's form

/** A new sync's options with a profile on them, and the choice of one as the form shows it. */
internal class ProfileStart(val job: SyncJob?, val html: String)

/**
 * "Start from a profile" on the form of a new sync, whose options are [was] so far (null: nothing sent yet). A profile's
 * button sends the form back here with what was typed; its options are filled in, but the removals: these have a tick of their own.
 */
internal fun Web.profileStart(r: Web.Req, typed: NewSyncForm, was: SyncJob?, src: MusicProvider?, dst: MusicProvider?): ProfileStart {
    val d = env.store.data
    if (d.settings.syncProfiles.isEmpty() || src == null || dst == null) return ProfileStart(was, "")
    val sent = typed.map
    val p = SyncProfiles.find(d, listOf("profileYes", "profileNo", "profile", "profileUsed").firstNotNullOfOrNull { k -> sent[k]?.takeIf { it.isNotEmpty() } })
    var yes = p != null && sent["profileYes"] == p.id
    var job = was
    if (p != null && sent["profileUsed"] != p.id || yes || "profileNo" in sent) {
        var base = was ?: typedJob(r, typed, null, src, dst)
        if ("profileNo" in sent) base = base.copy(mirrorRemovals = false, followsChanges = false)
        job = SyncProfiles.onNew(d, base, given(p!!), yes, weekday())
    } else if (p != null) yes = was?.mirrorRemovals == true && (p.renews != true || was.followsChanges)
    fun again(name: String, value: String, css: String, text: String, more: String = "") = """<button class="$css" name="$name" value="${h(value)}" formaction="/syncs/new" formmethod="get" formnovalidate$more>${h(text)}</button>"""
    val chips = d.settings.syncProfiles.joinToString("") { again("profile", it.id, if (it.id == p?.id) "chip on" else "chip", it.name, if (it.id == p?.id) " aria-pressed=\"true\"" else "") }
    val html = StringBuilder("""$STYLE<div class="pr-o"><b>${th("prof_start_from")}</b><div class="chips-w" style="display:flex;flex-wrap:wrap;gap:6px">$chips</div>""")
    if (p != null) {
        html.append("""<input type="hidden" name="profileUsed" value="${h(p.id)}"><p class="muted">${th("prof_used")}</p>""")
        if (p.changes == ProfileChanges.MIRROR || p.renews == true && job?.mirrorRemovals == true) {
            val why = listOfNotNull(if (p.changes == ProfileChanges.MIRROR) tx("prof_new_removes") else null, if (p.renews == true) tx("prof_new_removes_freely") else null).joinToString(" ")
            val name = if (yes) "profileNo" else "profileYes"
            html.append("""<div class="card err"><p>${h(why)}</p><label class="check"><input type="checkbox"${if (yes) " checked" else ""} onchange="document.getElementById('prof-yes').click()"> <b>${th("prof_removals_yes")}</b></label>${again(name, p.id, "secondary", tx("prof_removals_yes"), " id=\"prof-yes\" hidden")}<noscript>${again(name, p.id, "secondary", tx(if (yes) "bulk_undo" else "prof_removals_yes"))}</noscript></div>""")
        }
    }
    return ProfileStart(job, html.append("</div>").toString())
}
