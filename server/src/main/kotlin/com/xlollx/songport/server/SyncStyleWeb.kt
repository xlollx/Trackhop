package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.Labels

/**
 * How a card looks and where it is: its colour with the colour's name, its star, its place. The same fields on a sync's
 * page and on a multi sync's, whose card stands on its first sync and wears what that one does, as in the app.
 */

/** The colours to choose from, the one [job] wears ticked, and the name of that colour. */
internal fun Web.colourFields(job: SyncJob): String {
    val labels = env.store.data.settings.labels
    return """<label>${th("job_color")}</label><div class="swatches" id="colour"><label title="${th("account_color_none")}"><input type="radio" name="color" value=""${if (job.color == null) " checked" else ""} aria-label="${th("account_color_none")}"><span class="dot none"></span></label>${Html.JOB_COLORS.entries.joinToString("") { (k, v) -> val n = h(labels.firstOrNull { it.id == k }?.name?.takeIf { it.isNotEmpty() } ?: colourSaid(k)); """<label title="$n"><input type="radio" name="color" value="$k"${if (job.label == k) " checked" else ""} aria-label="$n"><span class="dot" style="background:${v.first}"></span></label>""" }}${labels.filter { !Labels.isBase(it.id) }.joinToString("") { l -> """<label title="${h(l.name)}"><input type="radio" name="color" value="label:${h(l.id)}"${if (job.label == l.id) " checked" else ""} aria-label="${h(l.name)}"><span class="dot" style="background:${h(l.color)}"></span></label>""" }}<label title="${th("job_color_custom")}"><input type="radio" name="color" value="custom"${if (job.label == null && Html.customColor(job.color) != null) " checked" else ""} aria-label="${th("job_color_custom")}"><input type="color" name="customColor" value="${h((Html.customColor(job.color) ?: "#0B84E8").lowercase())}" aria-label="${th("web_pick_your_own_colour")}" onchange="this.previousElementSibling.checked=true"></label></div>
<input type="hidden" name="groups" value="1">
<label for="labelName">${th("label_name")}</label><input type="text" id="labelName" name="labelName" maxlength="${Labels.MAX_NAME}" value="${h(Labels.name(job, labels))}"><p class="muted">${th("web_optional_every_sync_with_this")}</p>"""
}

/** What the swatches hold: a ready colour, a saved label ("label:<id>"), a colour of one's own, or none. */
internal fun Web.pickedColour(form: Map<String, String>): String? = form["color"]?.let { c ->
    when {
        c == "custom" -> Html.customColor(form["customColor"])
        c.startsWith("label:") -> c.removePrefix("label:").takeIf { id -> env.store.data.settings.labels.any { it.id == id } }
        else -> c.takeIf { k -> k in Html.JOB_COLORS }
    }
}

/** The syncs as the list shows them, a multi sync once: the starred first, unless Settings says otherwise. Positions are places in this order. */
internal fun shownOrder(d: StoreData): List<SyncJob> = Labels.favoritesFirst(Nway.listedSyncs(d), d.settings.favoritesOnTop)

/** A place among the syncs the list shows, as a place in the stored list, which holds the multi syncs' own syncs too. */
internal fun storePlace(d: StoreData, id: String, shownIndex: Int): Int {
    val shown = Nway.listedSyncs(d)
    val at = Labels.storeIndex(shown, id, shownIndex)
    return shown.filter { it.id != id }.getOrNull(at)?.let { next -> d.jobs.filter { it.id != id }.indexOfFirst { it.id == next.id } } ?: d.jobs.size
}

/** Its place in the list, as a number: quicker than the arrows with many syncs. */
internal fun Web.placeCard(job: SyncJob): String {
    val all = shownOrder(env.store.data)
    val at = all.indexOfFirst { it.id == job.id } + 1
    if (all.size < 2 || at == 0) return ""
    return """<form method="post" action="/syncs/${q(job.id)}/move" class="card row"><label for="pos">${th("web_position_in_the_list_now_of", at, all.size)}</label><input type="number" id="pos" name="to" min="1" max="${all.size}" value="$at" style="max-width:7em"> <button class="secondary">${th("web_move")}</button></form>"""
}

/** A multi sync's "Style" on its page: the colour, its name and the star. */
internal fun Web.multiStyleCard(group: SharedGroup, anchor: SyncJob, title: Boolean = true): String =
    (if (title) "<h2>${th("job_style")}</h2>" else "") + """<form method="post" action="/multi/${q(group.id)}/style" class="card">${colourFields(anchor)}
<label class="check"><input type="checkbox" name="favorite"${if (anchor.favorite) " checked" else ""}> ${th("web_favourite_shown_first")}</label>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>"""

/** POST of [multiStyleCard], or of the star alone from the card's menu ([starOnly]). The look is the first sync's and of its other half. */
internal fun Web.saveMultiStyle(r: Web.Req, group: SharedGroup, starOnly: Boolean): Boolean {
    saveStyle(r, multiMembers(group).firstOrNull()?.down ?: return false, starOnly)
    return true
}

/** The colour, its name and the star of [anchor] and of its other half, from their form; with [starOnly] the star alone, the other way round. */
internal fun Web.saveStyle(r: Web.Req, anchor: SyncJob, starOnly: Boolean) {
    val pick = pickedColour(r.form)
    env.store.update { d ->
        val ids = d.jobs.filter { it.id == anchor.id || it.id == anchor.linkedJobId || it.linkedJobId == anchor.id }.mapTo(HashSet()) { it.id }
        val star = if (starOnly) !anchor.favorite else r.form["favorite"] != null
        val next = d.copy(jobs = d.jobs.map { if (it.id in ids) it.copy(favorite = star) else it })
        if (starOnly) next else Labels.styled(next, ids, pick, r.form["labelName"].orEmpty())
    }
}

/** The colour and the tags of an editor's form on [anchor] and its other half; the colour's name stays as it is. */
internal fun Web.saveLook(r: Web.Req, anchor: SyncJob) {
    val pick = pickedColour(r.form)
    val tags = tagsOf(r.form["tags"])
    env.store.update { d ->
        val ids = d.jobs.filter { it.id == anchor.id || it.id == anchor.linkedJobId || it.linkedJobId == anchor.id }.mapTo(HashSet()) { it.id }
        Labels.styled(d.copy(jobs = d.jobs.map { if (it.id in ids) it.copy(tags = tags) else it }), ids, pick, Labels.find(d.settings.labels, pick)?.name.orEmpty())
    }
}

/** On or off, the whole multi sync, as its schedule's own box. */
internal fun Web.toggleMulti(group: SharedGroup): Boolean = env.store.commit { d ->
    val mine = Nway.jobsOf(d, group.id)
    val on = mine.none { it.enabled }
    d.copy(jobs = d.jobs.map { j -> if (mine.any { it.id == j.id }) j.copy(enabled = on, scheduledOn = if (on) null else j.scheduledOn) else j })
}
