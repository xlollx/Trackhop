package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.AskAiWeb.askAi
import com.xlollx.songport.server.AskAiWeb.askAiButton
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.SongParts
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.ToFix
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * To fix (the app's Saved matches › To fix, [ToFix]): every song the last run of every sync that is on left
 * not found or matched loosely, once per pair of services. A choice holds for every sync between
 * the two services and is written to their playlists at once ([SyncEngine.fixEverywhere]); Later
 * sets a song aside until its sync's next run. Several at once: the boxes and the bar's buttons
 * (plain forms, no JavaScript).
 */
internal object ToFixActions {
    /** Ids for the actions the page, the API and the command line take. */
    val ACTIONS = setOf("use", "ignore", "later", "back", "pick", "two")

    /** [tracks]: the songs the action was about. */
    data class Done(val done: Int, val syncs: Int, val failed: List<String>, val left: Int, val tracks: List<Track>, /** What the person should know of it, or "". */ val note: String = "")
}

/** The service a row is missing on: the destination of the first sync that lists it. */
private fun Web.targetOf(item: ToFix.Item): MusicProvider? = item.places.firstNotNullOfOrNull { p -> env.store.job(p.jobId)?.let { Providers.byId(it.target.provider) } }

private fun Web.familyName(family: String): String =
    Providers.connectors().firstOrNull { FileStore.family(it.id) == family }?.label(env) ?: Providers.byId(family)?.label(env) ?: family

/**
 * Applies [action] to the rows named by [keys] (null: every row): use (the suggestion), ignore,
 * later, back (a row set aside returns), two (the match is of two different songs), pick ([choice], the song to use instead, for one row;
 * a list: the tracks that together are it, in order; [picked]: they are those, found already).
 */
internal fun Web.toFixApply(action: String, keys: Set<String>?, choice: JsonElement? = null, picked: List<Track> = emptyList()): ToFixActions.Done {
    val all = ToFix.items(env.store.data, withLater = action == "back")
    val rows = if (keys == null) all else all.filter { it.key in keys }
    if (rows.isEmpty()) throw IllegalArgumentException("Name rows of the list (their keys, from GET /tofix).")
    val engine = SyncEngine(env)
    var syncs = 0
    val failed = ArrayList<String>()
    var done = 0
    runBlocking {
        when (action) {
            "use" -> rows.filter { it.suggestion != null }.ifEmpty { throw IllegalArgumentException(tx("web_none_of_them_has_a_suggestion")) }.forEach { item ->
                val o = engine.fixEverywhere(item, item.suggestion!!); syncs += o.syncs.size; failed += o.failed; done++
            }
            "ignore" -> rows.forEach { item -> val o = engine.ignoreEverywhere(item); syncs += o.syncs.size; failed += o.failed; done++ }
            "later" -> rows.forEach { ToFix.later(env.store, it); done++ }
            "two" -> rows.filter { it.kind == ToFix.Kind.UNCERTAIN && (keys != null || MatchExplain.maybeTwo(toFixNotes(it))) }.ifEmpty { throw IllegalArgumentException("None of them may be two songs.") }.forEach { engine.twoSongs(it); done++ }
            "back" -> rows.forEach { ToFix.undoLater(env.store, it); done++ }
            "pick" -> {
                val item = rows.singleOrNull() ?: throw IllegalArgumentException("Name one row to pick a song for.")
                val several = choice as? JsonArray
                if (several != null && several.size !in 1..SongParts.MAX) throw IllegalArgumentException(tx("error_parts_count", SongParts.MAX))
                val dst = targetOf(item) ?: throw IllegalArgumentException(tx("web_the_syncs_destination_is_not_on"))
                val chosen: List<Track> = picked.ifEmpty { null } ?: (several ?: listOf(choice)).map { one ->
                    val asked = one?.let { ApiPlaylists.asWanted(it) } ?: throw IllegalArgumentException(tx("web_say_the_song_to_use"))
                    ApiPlaylists.find(env, dst, asked) ?: throw IllegalArgumentException(tx("web_has_nothing_for", dst.label(env), ApiPlaylists.describe(asked)))
                }
                val o = engine.fixEverywhere(item, chosen); syncs += o.syncs.size; failed += o.failed; done++
            }
            else -> throw IllegalArgumentException("\"action\" is one of ${ToFixActions.ACTIONS.joinToString(", ")}.")
        }
    }
    env.store.flush()
    return ToFixActions.Done(done, syncs, failed.distinct(), ToFix.count(env.store.data), rows.filter { action != "use" || it.suggestion != null }.map { it.track },
        note = if (action == "two") exactCopiesLine(rows.flatMap { it.places }.mapNotNull { env.store.job(it.jobId) }).trim() else "")
}

/** The rows [query] asks for: q (words of the title, artist or album), why ([ToFix.Why]), sync (its id) and on (a service). */
private fun Web.toFixRows(all: List<ToFix.Item>, query: Map<String, String>): List<ToFix.Item> =
    ToFix.matching(all, query["q"].orEmpty(), whyOf(query["why"]), query["sync"], query["on"])

private fun whyOf(s: String?): ToFix.Why? = s?.takeIf { it.isNotBlank() }?.let { w ->
    ToFix.Why.entries.firstOrNull { it.name.equals(w, ignoreCase = true) } ?: throw IllegalArgumentException("\"why\" is one of ${ToFix.Why.entries.joinToString(", ") { it.name.lowercase() }}.")
}

internal fun Web.toFixJson(by: String?, query: Map<String, String> = emptyMap()): JsonObject {
    val d = env.store.data
    val listed = ToFix.items(d)
    val items = toFixRows(listed, query)
    val later = ToFix.items(d, withLater = true).filter { a -> listed.none { it.key == a.key } }
    fun item(i: ToFix.Item) = buildJsonObject {
        put("key", i.key)
        put("why", ToFix.why(i).name.lowercase())
        put("kind", if (i.kind == ToFix.Kind.NOT_FOUND) "not_found" else "to_check")
        put("track", trackRef(i.track))
        put("suggestion", i.suggestion?.let { trackRef(it) } ?: JsonNull)
        put("score", if (i.suggestion != null) JsonPrimitive(Math.round(i.score * 100)) else JsonNull)
        put("absent", i.absent)
        // Listed by the target's service, but not offered in the account's country.
        put("unavailable", i.unavailable)
        // Found, and refused by the target's service when it was added: its answer (null: not refused).
        put("rejected", i.rejected?.let { JsonPrimitive(it) } ?: JsonNull)
        put("on", familyName(i.targetService))
        put("syncs", buildJsonArray { i.places.forEach { p -> add(buildJsonObject { put("id", p.jobId); put("name", p.jobName); put("run", p.reportId) }) } })
    }
    val groups = if (by == "service") ToFix.byService(items) { familyName(it) } else ToFix.bySync(items)
    return buildJsonObject {
        put("count", items.size)
        put("groups", buildJsonArray { groups.forEach { g -> add(buildJsonObject { put("id", g.id); put("name", g.name); put("items", JsonArray(g.items.map(::item))) }) } })
        put("later", JsonArray(later.map(::item)))
    }
}

internal fun Web.apiToFix(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tofix")) return false
    when (method) {
        "GET" -> {
            if (query["by"] != null && query["by"] !in setOf("sync", "service")) return true.also { error(400, "by= is sync or service.") }
            json(200, runCatching { toFixJson(query["by"], query) }.getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } })
        }
        "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"action\": \"use\", \"keys\": [\"<key>\"]}.") }
            val action = b.text("action") ?: return true.also { error(400, "\"action\" is one of ${ToFixActions.ACTIONS.joinToString(", ")}.") }
            val keys: Set<String>? = when (val k = b["keys"]) {
                is JsonArray -> k.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
                is JsonPrimitive -> if (k.contentOrNull == "all") null else setOfNotNull(k.contentOrNull)
                else -> return true.also { error(400, "\"keys\" names the rows (from GET /tofix), or \"all\".") }
            }
            val done = runCatching { toFixApply(action, keys, b["chosen"] as? JsonArray ?: b["choice"]?.takeIf { it !is JsonArray }) }.getOrElse { e ->
                return true.also { if (e is IllegalArgumentException) error(400, e.message ?: "Wrong request.") else error(502, e.message ?: e.javaClass.simpleName) }
            }
            json(200, buildJsonObject {
                put("done", done.done); put("syncs", done.syncs); put("left", done.left)
                if (done.note.isNotEmpty()) put("note", done.note)
                put("failed", buildJsonArray { done.failed.forEach { add(it) } })
                put("tracks", buildJsonArray { done.tracks.forEach { add(trackRef(it)) } })
            })
        }
        else -> error(405, "GET or POST.")
    }
    return true
}

// ------------------------------------------------------------------ the page

private const val FORM = "tofix"

/** What the page shows is in its address: how the rows are grouped, the words, why they wait, the sync or service. */
private val TOFIX_STATE = listOf("by", "q", "why", "only")

private fun Web.toFixAddress(from: Map<String, String>, vararg more: Pair<String, String>): String =
    "/tofix" + (TOFIX_STATE.mapNotNull { k -> from[k]?.takeIf { it.isNotBlank() }?.let { k to it } } + more).joinToString("&") { (k, v) -> "$k=${q(v)}" }.let { if (it.isEmpty()) "" else "?$it" }

internal fun Web.toFixPage(r: Web.Req) {
    if (r.method == "POST") {
        val action = r.form["action"].orEmpty()
        if (action == "ask-ai") return toFixSearch(r, r.form["find"].orEmpty(), r.form)
        val keys = r.rawForm.filter { it.first == "key" }.map { it.second }.toSet()
        val back = toFixAddress(r.form)
        val sep = if ('?' in back) "&" else "?"
        r.form["offer"]?.let { key ->
            val engine = SyncEngine(env)
            if (action == "not-together") { engine.refuseOffer(key); return redirect(r.ex, "$back${sep}ok=${q(tx("web_saved_2", tx("parts_offer_no")))}") }
            val taken = runCatching { runBlocking { engine.takeOffer(key) } }.getOrElse { return redirect(r.ex, "$back${sep}err=${q(it.message ?: tx("web_error"))}") }
            return redirect(r.ex, back + sep + if (taken) "ok=${q(tx("web_fixed", 1))}" else "err=${q(tx("parts_offer_gone"))}")
        }
        if (keys.isEmpty()) return redirect(r.ex, "$back${sep}err=${q(tx("web_tick_at_least_one_song"))}")
        val choice = r.form["choice"]?.trim()?.takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) }
        val done = runCatching { toFixApply(action, keys, choice, PartsWeb.chosen(r.rawForm)) }.getOrElse { return redirect(r.ex, "$back${sep}err=${q(it.message ?: tx("web_error"))}") }
        val what = when (action) {
            "use", "pick" -> tx("web_fixed", done.done) + if (done.syncs > 0) " ${tp("web_in_playlists", done.syncs, done.syncs)}" else ""
            "two" -> tx("web_told_apart", done.done)
            "ignore" -> tx("web_ignored_not_searched_for_again", done.done)
            "later" -> tx("web_set_aside_until_their_sync_runs", done.done)
            else -> tx("web_back_in_the_list", done.done)
        }
        val failed = if (done.failed.isEmpty()) "" else " ${tx("web_could_not_be_written_now_the", done.failed.joinToString(", "))}"
        return redirect(r.ex, "$back${sep}ok=${q("$what.$failed" + if (done.note.isEmpty()) "" else " " + done.note)}")
    }
    r.query["find"]?.let { return toFixSearch(r, it) }
    val byService = r.query["by"] == "service"
    val d = env.store.data
    val all = ToFix.items(d)
    val only = r.query["only"]?.takeIf { it.isNotBlank() }
    val asked = r.query["q"].orEmpty().isNotBlank() || !r.query["why"].isNullOrBlank() || only != null
    val why = runCatching { whyOf(r.query["why"]) }.getOrNull()
    val items = ToFix.matching(all, r.query["q"].orEmpty(), why, sync = only.takeIf { !byService }, service = only.takeIf { byService })
    val later = ToFix.items(d, withLater = true).filter { a -> all.none { it.key == a.key } }
    val body = StringBuilder(notice(r))
    body.append(PhoneLook.matchTabs(all.size, saved = false))
    body.append("""<p class="muted">${th("web_the_songs_the_last_run_of", """<a href="/tools/matches">""")}</p>""")
    if (all.isEmpty() && later.isEmpty()) {
        body.append("""<div class="card ok">${th("web_nothing_to_fix_every_song_of")}</div>""")
        return send(r.ex, 200, page(tx("filter_needs_fix"), body.toString()))
    }
    fun chip(text: String, on: Boolean, href: String) = """<a class="chip${if (on) " on" else ""}" href="$href"${if (on) " aria-current=\"true\"" else ""}>${h(text)}</a>"""
    body.append("""<p class="chips">${chip(tx("to_fix_by_sync"), !byService, "/tofix")}${chip(tx("to_fix_by_service"), byService, "/tofix?by=service")}</p>""")
    // What the page shows now, carried by every button, so an action comes back to the same rows.
    val state = TOFIX_STATE.mapNotNull { k -> r.query[k]?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
    val by = state.entries.joinToString("") { (k, v) -> """<input type="hidden" name="$k" value="${h(v)}">""" }
    val tickAll = r.query["tick"] == "all"
    if (all.size >= ToFix.SEARCH_FROM || asked) {
        fun option(v: String, text: String, on: Boolean) = """<option value="${h(v)}"${if (on) " selected" else ""}>${h(text)}</option>"""
        val counts = all.groupingBy { ToFix.why(it) }.eachCount()
        val names = mapOf(ToFix.Why.SUGGESTED to "to_fix_why_suggested", ToFix.Why.NOTHING to "to_fix_why_nothing", ToFix.Why.UNCERTAIN to "to_fix_why_check", ToFix.Why.REFUSED to "to_fix_why_refused")
        val places = if (byService) ToFix.byService(all) { familyName(it) }.map { it.id to it.name } else all.flatMap { it.places }.distinctBy { it.jobId }.map { it.jobId to it.jobName }
        body.append("""<form method="get" action="/tofix" class="card">${if (byService) """<input type="hidden" name="by" value="service">""" else ""}<label for="tofix-q">${h(Texts.t("to_fix_find"))}</label><input type="text" id="tofix-q" name="q" value="${h(r.query["q"].orEmpty())}">
<div class="row"><select name="why" aria-label="${th("web_why")}">${option("", tx("web_all", all.size), why == null)}${counts.entries.sortedBy { it.key }.joinToString("") { (w, n) -> option(w.name.lowercase(), "${Texts.t(names.getValue(w))} ($n)", w == why) }}</select>
<select name="only" aria-label="${if (byService) th("editor_provider") else th("web_stats_sync")}">${option("", Texts.t(if (byService) "to_fix_all_services" else "tools_wanted_all_syncs"), only == null)}${places.joinToString("") { (id, name) -> option(id, name, id == only) }}</select>
<button class="secondary">${th("web_stats_show")}</button></div>${if (asked) """<p><a href="/tofix${if (byService) "?by=service" else ""}">${h(Texts.t("to_fix_clear"))}</a></p>""" else ""}</form>""")
        if (items.isEmpty() && asked) body.append("""<div class="card">${h(Texts.t("to_fix_none_match"))}</div>""")
    }
    if (items.isNotEmpty()) {
        body.append("""<form id="$FORM" method="post" action="/tofix" class="card">$by<p class="muted">${th("web_ticked_songs_select_all", """<a href="${h(toFixAddress(r.query, "tick" to "all"))}">""")} · <a href="${h(toFixAddress(r.query))}">${th("sched_none")}</a></p><div class="actions"><button name="action" value="use">${th("web_use_the_suggestions")}</button> <button class="secondary" name="action" value="later">${th("to_fix_later")}</button> <button class="danger" name="action" value="ignore">${th("unmatched_ignore")}</button></div></form>""")
    }
    // One song that is several tracks on the other service, as the search recognised it: over the list as it is with no filter.
    if (!asked) for ((job, o) in com.xlollx.songport.sync.PartsOffers.all(d))
        body.append(OfferWeb.card(o, label(job.target.provider), job.target.playlistId != null) { action, text, style -> Html.postButton("/tofix", text, style, state + mapOf("action" to action, "offer" to o.key)) })
    val groups = if (byService) ToFix.byService(items) { familyName(it) } else ToFix.bySync(items)
    // Many that may be another version are one line, kept with one button; the rows stay below it.
    val gathered = MatchExplain.gathered(items.filter { it.kind == ToFix.Kind.UNCERTAIN }.associateWith(::toFixNotes))
    if (gathered.isNotEmpty()) body.append(
        """<div class="card"><b>${h(Texts.t("review_maybe_title", gathered.size))}</b><p class="muted">${h(Texts.t("review_maybe_body"))}</p><form method="post" action="/tofix">$by""" +
            gathered.joinToString("") { """<input type="hidden" name="key" value="${h(it.key)}">""" } + """<button name="action" value="use">${h(Texts.t("review_keep_all"))}</button></form></div>""",
    )
    for (g in groups) {
        val sub = if (byService) th("web_missing_on", h(g.name)) else env.store.job(g.id)?.let { j -> "${h(label(j.source.provider))} → ${h(label(j.target.provider))}" }.orEmpty()
        body.append("""<h2>${h(if (byService) g.name else g.name)} <span class="muted">${if (byService) "" else sub}</span></h2>""")
        for (i in g.items) body.append(toFixRow(i, by, state, tickAll))
    }
    if (later.isNotEmpty()) {
        body.append("""<h2>${th("web_later", later.size)}</h2><p class="muted">${th("web_set_aside_until_their_sync_runs_2")}</p>""")
        for (i in later) body.append("""<div class="card"><div class="row"><span><b>${h(i.track.artistLine)} – ${h(i.track.title)}</b><br><span class="muted">${h(i.places.joinToString(", ") { it.jobName })}</span></span>${Html.postButton("/tofix", tx("web_back_to_the_list"), "secondary", mapOf("action" to "back", "key" to i.key))}</div></div>""")
    }
    send(r.ex, 200, page(tx("filter_needs_fix"), body.toString()))
}

/** Why the song proposed for [i] is to check, as its sync's review says it; "" for a row with none. */
private fun Web.toFixReasons(i: ToFix.Item): String = reasons(toFixNotes(i))

private fun Web.toFixNotes(i: ToFix.Item): List<MatchExplain.Note> {
    val job = env.store.job(i.places.first().jobId) ?: return emptyList()
    return i.suggestion?.let { MatchExplain.ofReview(env.store.data, job, MatchReview(i.track, it, i.score), SyncEngine(env).matchPolicy(job)) }.orEmpty()
}

private fun Web.toFixRow(i: ToFix.Item, by: String, state: Map<String, String>, ticked: Boolean): String {
    val job = env.store.job(i.places.first().jobId)
    val what = when {
        i.suggestion != null -> """${th("web_suggested", "${h(i.suggestion!!.artistLine)} – ${h(i.suggestion!!.title)}")}${i.suggestion!!.album.takeIf { it.isNotBlank() }?.let { " <span class=\"muted\">(${h(it)})</span>" } ?: ""} · ${Math.round(i.score * 100)}%${job?.let { openLink(targetPage(it, i.suggestion!!)) }.orEmpty()}${toFixReasons(i).let { if (it.isEmpty()) "" else "<br>${h(it)}" }}"""
        i.rejected != null -> th("web_tofix_rejected", h(familyName(i.targetService)), h(i.rejected.orEmpty()))
        i.unavailable -> th("review_unavailable", h(familyName(i.targetService)))
        i.absent -> th("to_fix_returned_nothing", h(familyName(i.targetService)))
        else -> th("to_fix_not_found_on", h(familyName(i.targetService)))
    }
    val syncs = i.places.joinToString(", ") { it.jobName }
    val key = state + ("key" to i.key)
    val use = if (i.suggestion != null) Html.postButton("/tofix", tx("web_use"), "", key + ("action" to "use")) + " " else ""
    val two = if (i.kind != ToFix.Kind.UNCERTAIN || !MatchExplain.maybeTwo(toFixNotes(i))) "" else Html.postButton("/tofix", tx("review_two_songs"), "secondary", key + ("action" to "two"),
        confirm = twoSongsWarning(i.places.mapNotNull { env.store.job(it.jobId) }, i.track, i.suggestion!!)) + " "
    return """<div class="card"><div class="row"><label class="check" style="margin:0;align-items:flex-start"><input type="checkbox" name="key" value="${h(i.key)}" form="$FORM"${if (ticked) " checked" else ""} aria-label="${th("web_select", h(i.track.title))}"> <span><b>${h(i.track.artistLine)} – ${h(i.track.title)}</b>${job?.let { openLink(sourcePage(it, i.track)) }.orEmpty()}<br><span class="muted">$what</span><br><span class="muted">${if (i.places.size > 1) "${th("web_in_syncs", i.places.size)} " else ""}${h(syncs)}</span></span></label>
<div class="actions">$use$two${Html.postButton("/tofix", tx("to_fix_later"), "secondary", key + ("action" to "later"))} ${Html.postButton("/tofix", tx("unmatched_ignore"), "danger", key + ("action" to "ignore"))}</div></div>
<details><summary>${th("web_choose_another_song")}</summary><form method="post" action="/tofix" class="finder">$by<input type="hidden" name="action" value="pick"><input type="hidden" name="key" value="${h(i.key)}"><input type="search" name="choice" placeholder="${th("web_a_link_from_any_service_or")}" aria-label="${th("web_the_song_to_use")}" required> <button class="secondary">${th("review_use_this")}</button></form><p><a class="button secondary" href="${h(toFixAddress(state, "find" to i.key))}">${th("files_search")}</a></p></details></div>"""
}

/** The song [key] looked for on the service it is missing on, as the app's To fix does: one result is it, or several ticked in their order. */
private fun Web.toFixSearch(r: Web.Req, key: String, /** What the form sent when the AI is asked about the results; null: the search alone. */ asked: Map<String, String>? = null) {
    val given = asked ?: r.query
    val back = toFixAddress(given)
    val item = ToFix.items(env.store.data).firstOrNull { it.key == key }
    val job = item?.places?.firstNotNullOfOrNull { env.store.job(it.jobId) }
        ?: return redirect(r.ex, "$back${if ('?' in back) "&" else "?"}err=${q(tx("web_that_track_is_no_longer_in"))}")
    val s = item.track
    val query = given["song"]?.takeIf { it.isNotBlank() } ?: listOf(s.artistLine, s.title).filter { it.isNotBlank() }.joinToString(" - ")
    val state = TOFIX_STATE.mapNotNull { k -> given[k]?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p><b>${h(s.title)}</b>${if (s.artistLine.isBlank()) "" else " · " + h(s.artistLine)}${openLink(sourcePage(job, s))}</p>
<form method="get" action="/tofix"><input type="hidden" name="find" value="${h(key)}">${state.entries.joinToString("") { (k, v) -> """<input type="hidden" name="$k" value="${h(v)}">""" }}
<label for="song">${th("web_search_artist_title_the_title_alone")}</label><input type="text" id="song" name="song" value="${h(query)}"><p><button>${th("files_search")}</button>${askAiButton("/tofix")} <a class="button secondary" href="${h(back)}">${th("cancel")}</a></p></form></div>""")
    val fields = state + mapOf("action" to "pick", "key" to key)
    runCatching { runBlocking { SyncEngine(env).searchOnTarget(job, query, s) } }
        .onFailure { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
        .onSuccess { found ->
            val ai = if (asked == null) null else runCatching { runBlocking { askAi(found, s, label(job.target.provider)) { q -> SyncEngine(env).searchOnTarget(job, q, s) } } }
                .onFailure { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }.getOrNull()
            ai?.let { body.append(AskAiWeb.note(it)) }
            val hits = ai?.found?.hits ?: found.hits.take(25)
            if (hits.isEmpty()) body.append("""<div class="card muted">${th("web_no_results_try_the_title_alone")}</div>""")
            val several = SongParts.offered(job)
            if (several && hits.isNotEmpty()) body.append(PartsWeb.bar("/tofix", fields, key, s.durationMs))
            for (hit in hits) {
                val t = hit.track
                val picked = t.id == ai?.pick
                val why = reasons(hit.why?.label.orEmpty())
                body.append("""<div class="card"><div class="row">${if (several) PartsWeb.tick(t) else ""}<div style="flex:1"><b>${h(t.title)}</b><br><span class="muted">${h(listOf(t.artistLine, t.album, com.xlollx.songport.sync.Durations.format(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · "))}</span> ${if (picked) """<span class="badge">${th("search_tag_ai")}</span> """ else ""}<span class="badge">${(hit.score * 100).toInt()}%</span>${openLink(targetPage(job, t))}${if (why.isEmpty()) "" else """<br><span class="muted">${h(why)}</span>"""}</div><div class="actions">""" +
                    Html.postButton("/tofix", tx("review_use_this"), if (hit.why?.likely == false && !picked) "secondary" else "", fields + ("part" to json.encodeToString(Track.serializer(), t))) + "</div></div></div>")
            }
            if (several) body.append(PartsWeb.SCRIPT)
        }
    send(r.ex, 200, page(tx("web_find_the_right_track"), body.toString()))
}
