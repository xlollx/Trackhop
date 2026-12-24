package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.diy.CallTemplate
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyService.State
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.FoundRow
import com.xlollx.songport.diy.NotFound
import com.xlollx.songport.diy.Recipe
import com.xlollx.songport.diy.RecipeRow
import com.xlollx.songport.diy.RowField
import com.xlollx.songport.diy.SiteReport
import com.xlollx.songport.server.Html.h

/*
 * "A service that's missing" on Desktop and Docker: the pages /connectors/missing and /connectors/custom.N, over [ServerDiy].
 * The API and the command line are in ApiDiy.kt, the words in DiyTexts.kt.
 */

private const val GUIDE = "/connectors/missing"

internal fun stateText(s: State) = "diy_state_" + s.name.lowercase()

internal fun Web.refusedText(w: ServerDiy.Refused) = if (w == ServerDiy.Refused.FULL) diyText(w.text, DiyServices.MAX) else diyText(w.text)

internal fun Web.troubleText(d: DiyDraft, t: DiyDraft.Trouble) =
    if (t == DiyDraft.Trouble.KNOWN) diyText(t.text, d.known?.familyName.orEmpty()) else diyText(t.text)

// ---------------------------------------------------------------------------------------- where it shows

/** The last row of "Which service?" and of the services' page. "" while there is no such thing here. */
internal fun Web.diyRow(): String = if (ServerDiy.services == null) "" else
    """<div class="card" id="missing"><b><a href="$GUIDE">${h(diyText("diy_cant_find"))}</a></b><p class="muted">${h(diyText("diy_cant_find_desc"))}</p></div>"""

/** The settings page's card. */
internal fun Web.diyCard(): String = if (ServerDiy.services == null) "" else
    """<div class="card" id="diy"><h3><a href="$GUIDE">${h(diyText("diy_missing_title"))}</a></h3><p class="muted">${h(diyText("diy_missing_desc"))}</p></div>"""

private fun Web.stateHtml(s: DiyService) = """<span class="${if (s.state == State.READY) "ok" else "err"}">${h(diyText(stateText(s.state)))}</span>"""

/** The services the user made, on the services' page. */
internal fun Web.diyList(): String {
    val list = ServerDiy.services?.all().orEmpty().ifEmpty { return "" }
    return """<h2>${h(diyText("diy_own_services"))}</h2>""" + list.joinToString("") { s ->
        """<div class="card"><div class="who">${logo(s.id, 40)}<div><a href="/connectors/${s.id}"><b>${h(s.name)}</b></a> <span class="badge">${h(diyText("diy_made_by_you"))}</span><br>${stateHtml(s)}</div></div></div>"""
    }
}

// ---------------------------------------------------------------------------------------- the guide

/** An error here is said without the service's name, its address or a word of the file, in the log and on the page. */
private fun Web.quietly(ex: HttpExchange, what: () -> Unit) {
    try { what() } catch (e: Throwable) {
        env.log("diy", "a page could not be made: ${e.javaClass.simpleName}")
        runCatching { send(ex, 500, errorPage(500)) }
    }
}

/** A HAR file posted by one of the pages; false when [path] is not one of theirs. */
internal fun Web.diyUpload(ex: HttpExchange, path: List<String>, type: String): Boolean {
    if (ServerDiy.services == null || path.size != 3 || path[0] != "connectors" || path[2] !in setOf("file", "teach")) return false
    val number = if (path[1] == "missing") 0 else DiyServices.numberOf(path[1]) ?: return false
    quietly(ex) {
        val signIn = number > 0 && path[2] == "file"
        val page = if (number > 0) "/connectors/${DiyServices.id(number)}" else GUIDE
        val to = try {
            MultipartStream.file(type, ex.requestBody) { if (signIn) ServerDiy.signIn(env, number, it) else ServerDiy.begin(env, it, number) }
                ?: throw ServerDiy.Refusal(ServerDiy.Refused.NO_FILE)
            if (signIn) page else GUIDE
        } catch (e: ServerDiy.Refusal) {
            "$page?why=${e.why.code}"
        } catch (_: MultipartToDisk.Incomplete) {
            "$page?why=${ServerDiy.Refused.CUT.code}"
        }
        redirect(ex, to)
    }
    return true
}

/** /connectors/missing and /connectors/custom.N; false when [rest] is neither, or there is no such thing here. */
internal fun Web.diyPages(r: Web.Req, rest: List<String>): Boolean {
    val services = ServerDiy.services ?: return false
    val n = if (rest[0] == "missing") 0 else DiyServices.numberOf(rest[0]) ?: return false
    quietly(r.ex) {
        val s = if (n == 0) null else services.get(n)
        when {
            rest.size == 2 && rest[1] == "send" -> sendPage(r, services, s)
            rest.size > 1 || n > 0 && s == null -> send(r.ex, 404, errorPage(404))
            s == null -> guidePage(r)
            else -> servicePage(r, services, s)
        }
    }
    return true
}

private fun Web.why(r: Web.Req): String =
    ServerDiy.Refused.entries.firstOrNull { it.code == r.query["why"] }?.let { """<div class="card err">${h(refusedText(it))}</div>""" }.orEmpty()

private fun Web.guideAction(r: Web.Req): String {
    val d = ServerDiy.draft(env) ?: return GUIDE
    when (r.form["action"]) {
        "over" -> ServerDiy.drop(env)
        "choose" -> d.choose(r.form["list"]?.toIntOrNull())
        "another" -> d.another()
        "again" -> d.again()
        "swap" -> { val a = RowField.of(r.form["a"].orEmpty()); val b = RowField.of(r.form["b"].orEmpty()); if (a != null && b != null) d.swap(a, b) }
        "cookies" -> if (!d.paste(r.form["cookies"].orEmpty())) return "$GUIDE?why=${ServerDiy.Refused.NO_COOKIES.code}"
        "keep" -> return d.keep(r.form["name"].orEmpty())?.let { "/connectors/${it.id}" } ?: "$GUIDE?name=1"
    }
    return GUIDE
}

private fun Web.guidePage(r: Web.Req) {
    if (r.method == "POST") return redirect(r.ex, guideAction(r))
    val title = diyText("diy_missing_title")
    val d = ServerDiy.draft(env) ?: return send(r.ex, 200, page(title, why(r) + startPage()))
    if (d.step == DiyDraft.Step.READING) {
        val body = """<div class="card" role="status"><h3>${h(diyText("diy_reading"))}</h3><progress></progress></div>"""
        return send(r.ex, 200, page(title, body, refresh = 2))
    }
    val body = when (d.step) {
        DiyDraft.Step.TROUBLE -> troublePage(d)
        DiyDraft.Step.SONGS -> songsPage(d, wrongName = r.query["name"] == "1")
        else -> choosePage(d)
    }
    send(r.ex, 200, page(title, why(r) + body + "<p>${Html.postButton(GUIDE, diyText("diy_server_start_over"), "link", mapOf("action" to "over"))}</p>"))
}

private fun Web.fileForm(action: String, style: String = ""): String {
    val privacy = diyText(if (edition == Html.Edition.DESKTOP) "diy_server_privacy" else "diy_server_privacy_docker")
    return """<form method="post" action="$action" enctype="multipart/form-data"><label>${h(diyText("diy_server_file"))} <input type="file" name="file" accept=".har,application/json" required></label>
<p class="muted">${h(privacy)} ${h(diyText("diy_server_delete"))}</p><p><button class="$style">${h(diyText("diy_server_read"))}</button></p></form>"""
}

/** Four small drawings in the page's own colours: they say nothing the words beside them do not. */
private val FIGURES = listOf(
    // A site, signed in.
    """<rect x="4" y="6" width="112" height="60" rx="6"/><path d="M4 18h112"/><circle cx="11" cy="12" r="1.5"/><circle cx="17" cy="12" r="1.5"/><circle cx="60" cy="34" r="7"/><path d="M46 56c2-10 26-10 28 0"/><path d="M84 50l5 5 10-12" stroke-width="3"/>""",
    // The developer tools at the bottom of the window, their Network tab chosen.
    """<rect x="4" y="6" width="112" height="60" rx="6"/><path d="M4 18h112M4 40h112M4 50h112"/><rect x="38" y="40" width="30" height="10" fill="currentColor" fill-opacity=".35"/><path d="M12 45h18M76 45h18M12 56h70M12 61h52"/><text x="60" y="33" text-anchor="middle" font-size="11" font-weight="700" fill="currentColor" stroke="none">F12</text>""",
    // Playlists, then one of them to its end.
    """<rect x="4" y="6" width="50" height="60" rx="6"/><rect x="10" y="13" width="16" height="16" rx="2"/><rect x="32" y="13" width="16" height="16" rx="2" fill="currentColor" fill-opacity=".35"/><rect x="10" y="36" width="16" height="16" rx="2"/><rect x="32" y="36" width="16" height="16" rx="2"/><path d="M58 36h9M63 32l4 4-4 4"/><rect x="72" y="6" width="44" height="60" rx="6"/><path d="M79 16h24M79 25h24M79 34h24M79 43h24M79 52h24M110 14v42M106 52l4 5 4-5"/>""",
    // Everything in one file.
    """<path d="M42 6h28l12 12v48H42z"/><path d="M70 6v12h12"/><text x="62" y="34" text-anchor="middle" font-size="11" font-weight="700" fill="currentColor" stroke="none">HAR</text><path d="M62 40v16M55 50l7 7 7-7" stroke-width="3"/>""",
)

private fun Web.startPage(): String {
    val steps = FIGURES.mapIndexed { i, f ->
        val more = if (i == FIGURES.lastIndex) listOf("diy_server_firefox", "diy_server_chrome").joinToString("") { """<br><span class="muted">${h(diyText(it))}</span>""" } else ""
        """<li><svg viewBox="0 0 120 72" width="120" height="72" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">$f</svg><span><b>${i + 1}.</b> ${h(diyText("diy_server_step_${i + 1}"))}$more</span></li>"""
    }.joinToString("")
    return """<p>${h(diyText("diy_missing_desc"))}</p><p class="muted">${h(diyText("diy_server_intro"))}</p>
<div class="card"><ol class="diy-steps">$steps</ol></div><div class="card">${fileForm("$GUIDE/file")}</div>
<p class="muted">${h(diyText("diy_address_note"))}</p><p class="muted">${h(diyText("diy_address_terms"))}</p>"""
}

/** One row of a list that was found: a playlist with its count, or a song with its artists. */
internal fun Web.foundLine(r: FoundRow, playlists: Boolean) =
    listOfNotNull(r.title, if (playlists) r.count?.let { diyCount("diy_n_songs", it, it) } else r.artists.ifEmpty { null }).joinToString(" · ")

private fun Web.choosePage(d: DiyDraft): String {
    val playlists = d.step == DiyDraft.Step.CHOOSE_PLAYLISTS
    val choices = d.choices
    val several = choices.size > 1
    val cards = choices.mapIndexed { i, l ->
        """<div class="card"><h3>${h(diyCount(if (playlists) "diy_n_playlists" else "diy_n_songs", l.rowsRead, l.rowsRead))}</h3><ul>${l.rows.take(3).joinToString("") { "<li>${h(foundLine(it, playlists))}</li>" }}</ul>""" +
            Html.postButton(GUIDE, diyText("diy_choose_this"), "", mapOf("action" to "choose", "list" to "$i")) + "</div>"
    }
    return "<h2>${h(diyText((if (several) "diy_choose_" else "diy_confirm_") + if (playlists) "playlists" else "songs"))}</h2>" + cards.joinToString("") +
        "<p>${Html.postButton(GUIDE, diyText(if (several) "diy_neither" else "diy_songs_no"), "secondary", mapOf("action" to "choose", "list" to "none"))}</p>"
}

/** What the file did show, and what became of it: one that shows no list still says something. */
internal fun Web.foundSoFar(d: DiyDraft): String {
    // The other reasons say no more than the trouble itself.
    val why = d.reason?.takeIf { it in setOf(NotFound.PAGES, NotFound.IN_PAGE, NotFound.TOO_BIG, NotFound.CODES_ONLY, NotFound.NO_CODES) }?.words
    val seen = "I looked at ${d.calls} ${if (d.calls == 1) "request" else "requests"} of the site" +
        (d.playlistsFound?.let { " and found " + diyCount("diy_n_playlists", it, it) } ?: "") + "."
    return listOfNotNull(why, seen, diyText("diy_server_nothing_saved")).joinToString(" ")
}

private fun Web.troublePage(d: DiyDraft): String {
    val t = d.trouble ?: return ""
    val sb = StringBuilder("""<div class="card" role="status"><h3>${h(troubleText(d, t))}</h3>""")
    if (t.site) sb.append("""<p>${h(foundSoFar(d))}</p>""")
    d.known?.let { sb.append("""<p><a class="button" href="/connectors/add?service=${q(it.id)}">${h(diyText("diy_known_connect", it.familyName))}</a></p>""") }
    if (t.again) sb.append("<p>${Html.postButton(GUIDE, diyText("diy_try_again"), "", mapOf("action" to "again"))}</p>")
    sb.append("</div>")
    if (t.cookies) sb.append(cookiesForm(GUIDE, d.recipe))
    if (t != DiyDraft.Trouble.KNOWN) {
        val action = if (d.teach > 0) "/connectors/${DiyServices.id(d.teach)}/teach" else "$GUIDE/file"
        val how = if (t.cookies) """<p class="muted">${h(diyText("diy_server_chrome"))}</p>""" else ""
        val steps = if (t.record) "<ol>" + (1..4).joinToString("") { "<li>${h(diyText("diy_server_retry_$it"))}</li>" } + "</ol>" else ""
        sb.append("""<div class="card"><h3>${h(diyText(if (t.record) "diy_server_once_more" else "diy_server_new_file"))}</h3>$steps$how${fileForm(action, if (t.record) "" else "secondary")}</div>""")
    }
    val send = if (t.send) """<p><a class="button secondary" href="$GUIDE/send">${h(diyText("diy_send_how"))}</a></p>""" else ""
    if (t.site) sb.append("""<div class="card"><h3>${h(diyText("diy_server_other_way"))}</h3><p>${h(diyText("diy_server_other_way_text"))}</p><p><a class="button secondary" href="/connectors/csv">${h(diyText("diy_server_other_way_button"))}</a></p>$send</div>""")
    return sb.toString()
}

private fun Web.cookiesForm(action: String, r: Recipe?): String {
    val headers = if (r != null && r.session.headers.isNotEmpty()) """<p class="muted">${h(diyText("diy_server_paste_headers"))}</p>""" else ""
    return """<form method="post" action="$action" class="card"><input type="hidden" name="action" value="cookies"><h3>${h(diyText("diy_server_paste"))}</h3><label for="cookies">${h(diyText("diy_server_paste_hint"))}</label>
<textarea id="cookies" name="cookies" rows="3" autocomplete="off" spellcheck="false" required></textarea>$headers<p><button class="secondary">${h(diyText("diy_server_use"))}</button></p></form>"""
}

private fun columnName(f: RowField) = when (f) { RowField.TITLE -> "diy_col_title"; RowField.ARTISTS -> "diy_col_artist"; else -> "diy_col_album" }

/** The songs of the question: this many. */
internal const val DIY_SHOWN = 5

internal fun diyCell(r: RecipeRow, f: RowField) = r.values[f]?.joinToString(", ").orEmpty()

internal fun diyLength(r: RecipeRow): String {
    r[RowField.DURATION_TEXT]?.let { return it }
    val s = (r[RowField.DURATION_MS]?.toDoubleOrNull()?.div(1000) ?: r[RowField.DURATION_SEC]?.toDoubleOrNull())?.toLong() ?: return ""
    return "%d:%02d".format(s / 60, s % 60)
}

/** What was read, beside what the site counts. */
internal fun Web.countText(d: DiyDraft): String {
    val l = d.listing ?: return ""
    val total = l.total
    return diyCount("diy_songs_in", l.rows.size, l.rows.size, d.playlist) + when (total) {
        null -> " " + diyText("diy_site_counts_nothing")
        l.rows.size -> " " + diyText("diy_site_counts", total)
        else -> ""
    }
}

/** What does not add up, or null. */
internal fun Web.countTrouble(d: DiyDraft): String? {
    val l = d.listing ?: return null
    val total = l.total
    return when {
        DiyGuide.countIsRight(l) -> null
        total != null && total != l.rows.size -> diyText("diy_count_wrong", l.rows.size, total)
        else -> diyCount("diy_not_readable", l.unreadable, l.unreadable)
    }
}

private fun Web.columnHead(f: RowField, all: List<RowField>): String {
    val name = h(diyText(columnName(f)))
    val others = all.filter { it != f }.ifEmpty { return "<th>$name</th>" }
    val buttons = others.joinToString(" ") { o -> Html.postButton(GUIDE, diyText(columnName(o)), "secondary", mapOf("action" to "swap", "a" to f.key, "b" to o.key)) }
    return """<th><details><summary>$name</summary><span class="muted">${h(diyText("diy_column_is"))}</span> $buttons</details></th>"""
}

private fun Web.songsPage(d: DiyDraft, wrongName: Boolean): String {
    val columns = d.columns
    val trouble = countTrouble(d)
    val head = columns.joinToString("") { columnHead(it, columns) } + "<th>${h(diyText("diy_col_length"))}</th>"
    val rows = d.rows.take(DIY_SHOWN).joinToString("") { r ->
        "<tr>" + columns.joinToString("") { "<td>${h(diyCell(r, it).ifEmpty { "–" })}</td>" } + "<td>${h(diyLength(r).ifEmpty { "–" })}</td></tr>"
    }
    val yes = diyText(if (trouble == null) "diy_songs_yes" else "diy_count_fine")
    val sb = StringBuilder("""<div class="card"><h3>${h(diyText("diy_songs_title"))}</h3><p>${h(countText(d))}</p><div class="diy-scroll"><table class="diy-songs"><thead><tr>$head</tr></thead><tbody>$rows</tbody></table></div>""")
    if (columns.size > 1) sb.append("""<p class="muted">${h(diyText("diy_columns_hint"))}</p>""")
    trouble?.let { sb.append("""<p class="err">${h(it)}</p>""") }
    val again = if (trouble == null) "" else Html.postButton(GUIDE, diyText("diy_try_again"), "", mapOf("action" to "again"))
    sb.append("""<div class="actions">$again${Html.postButton(GUIDE, diyText("diy_songs_no"), "secondary", mapOf("action" to "another"))}</div></div>""")
    if (d.teach > 0) return sb.append("<p>${Html.postButton(GUIDE, yes, "", mapOf("action" to "keep"))}</p>").toString()
    val wrong = if (wrongName) """<p class="err">${h(diyText("diy_name_wrong"))}</p>""" else ""
    return sb.append(
        """<form method="post" action="$GUIDE" class="card"><input type="hidden" name="action" value="keep"><h3>${h(diyText("diy_name_title"))}</h3>$wrong
<label for="name">${h(diyText("diy_name_field"))}</label><input id="name" type="text" name="name" maxlength="40" value="${h(d.suggested)}" autocomplete="off" required>
<p class="muted">${h(diyText("diy_name_note", d.suggested.ifEmpty { diyText("diy_name_field") }))}</p><p><button>${h(yes)} · ${h(diyText("diy_add"))}</button></p></form>""",
    ).toString()
}

// ---------------------------------------------------------------------------------------- one service

private fun Web.serviceAction(r: Web.Req, services: DiyServices, s: DiyService): String {
    val back = "/connectors/${s.id}"
    try {
        when (r.form["action"]) {
            "allow" -> services.allow(s.number)
            "again" -> services.mended(s.number)
            "signout" -> services.signOut(s.number)
            "answered" -> services.answered(s.number)
            "cookies" -> ServerDiy.signIn(env, s.number, r.form["cookies"].orEmpty())
            "remove" -> { services.remove(s.number); return "/connectors" }
        }
    } catch (e: ServerDiy.Refusal) { return "$back?why=${e.why.code}" }
    return back
}

private fun Web.servicePage(r: Web.Req, services: DiyServices, s: DiyService) {
    if (r.method == "POST") return redirect(r.ex, serviceAction(r, services, s))
    val back = "/connectors/${s.id}"
    fun button(name: String, action: String, style: String = "") = Html.postButton(back, diyText(name), style, mapOf("action" to action))
    val said = when (s.state) {
        State.READY -> diyText("diy_note")
        State.RECEIVED -> diyText("diy_received_text", s.name)
        State.SIGN_IN -> diyText("diy_text_sign_in", s.name)
        State.CHECK -> diyText("diy_server_check", s.name)
        State.CHANGED -> diyText("diy_text_changed", s.name)
        State.FAILING -> diyText("diy_paused", s.name)
        State.NEWER -> diyText("diy_newer", s.name)
        State.DAMAGED -> diyText("diy_text_damaged", s.name)
    }
    val ways = when (s.state) {
        State.READY -> """<div class="actions"><a class="button" href="/syncs/new?src=${s.id}">${h(diyText("diy_server_sync"))}</a> ${button("diy_server_sign_out", "signout", "secondary")}</div>"""
        State.CHECK, State.FAILING -> "<p>${button("diy_try_again", "again")}</p>"
        else -> ""
    }
    val body = StringBuilder(why(r))
    body.append("""<div class="card"><div class="who">${logo(s.id, 40)}<div><span class="badge">${h(diyText("diy_made_by_you"))}</span><br>${stateHtml(s)}</div></div><p>${h(said)}</p>$ways</div>""")
    // After its first sync that worked, once: whatever the user answers, it is not asked again.
    if (s.state == State.READY && services.askable(s.number, env.store.data)) body.append(
        """<div class="card" id="send"><p>${h(diyText("diy_send_question", s.name))}</p><div class="actions"><a class="button secondary" href="$back/send">${h(diyText("diy_send_see"))}</a> ${button("diy_send_no", "answered", "link")}</div></div>""",
    )
    val recipe = s.recipe
    if (recipe != null && s.state == State.RECEIVED) body.append("""<div class="card">${asksHtml(recipe)}<p>${button("diy_allow", "allow")}</p></div>""")
    else if (recipe != null) {
        val chrome = """<p class="muted">${h(diyText("diy_server_chrome"))}</p>"""
        if (s.state == State.SIGN_IN || s.state == State.CHECK) body.append("""<div class="card"><h3>${h(diyText("diy_server_new_file"))}</h3>$chrome${fileForm("$back/file")}</div>""").append(cookiesForm(back, recipe))
        val steps = (1..4).joinToString("") { "<li>${h(diyText("diy_server_step_$it"))}</li>" }
        body.append("""<details class="card"${if (s.state == State.CHANGED) " open" else ""}><summary>${h(diyText("diy_teach"))}</summary><ol>$steps</ol><p class="muted">${h(diyText("diy_server_firefox"))}</p>$chrome${fileForm("$back/teach")}</details>""")
        body.append("""<details class="card"><summary>${h(diyText("diy_server_asks"))}</summary>${asksHtml(recipe)}</details>""")
    }
    val sure = diyText("diy_remove_title", s.name) + " " + diyText("diy_server_remove_text")
    body.append("<p>${Html.postButton(back, env.text("remove"), "danger", mapOf("action" to "remove"), confirm = sure)}</p>")
    send(r.ex, 200, page(s.name, body.toString()))
}

// ---------------------------------------------------------------------------------------- what would be sent

/**
 * The whole text about a site, as it is and cannot be changed, before anything leaves: of the service [s], or of the file at hand. Then a file, or GitHub's own page with the
 * text in it, which the user posts or not. This server sends nothing.
 */
private fun Web.sendPage(r: Web.Req, services: DiyServices, s: DiyService?) {
    val back = s?.let { "/connectors/${it.id}" } ?: GUIDE
    val draft = if (s == null) ServerDiy.draft(env) else null
    if (if (s == null) draft?.trouble?.send != true else s.recipe == null || s.state == State.RECEIVED) return redirect(r.ex, back)
    val report = if (s == null) draft?.report(version) else runCatching { SiteReport.of(s.recipe!!, version) }.getOrNull()
    val title = diyText("diy_send_title")
    val cancel = """<a class="button link" href="$back">${h(env.text("cancel"))}</a>"""
    if (report == null) return send(r.ex, 200, page(title, """<div class="card"><p>${h(diyText("diy_send_none"))}</p><p>$cancel</p></div>"""))
    if (r.method == "POST") {
        // Only the text that was shown: another one since (the site taught again, another file) is shown first.
        if (r.form["text"] != report.sha256) return redirect(r.ex, "$back/send")
        if (s != null) services.answered(s.number)
        return if (r.form["action"] == "opened") redirect(r.ex, "$back/send") else attachment(r, report.fileName, report.text, "text/plain")
    }
    val url = report.issueUrl
    // A link of its own: a proxy before this server may refuse an answer that sends to so long an address.
    val told = "fetch(location.pathname,{method:'POST',body:new URLSearchParams({action:'opened',text:'${report.sha256}'})})"
    val issue = """<a class="button secondary" href="${h(url ?: report.emptyIssueUrl)}" target="_blank" rel="noopener noreferrer" onclick="${h(told)}">${h(diyText(if (url == null) "diy_send_issue_long" else "diy_send_issue"))}</a>"""
    send(r.ex, 200, page(title, """<div class="card"><p>${h(diyText("diy_send_intro", report.site))}</p><p><b>${h(diyText("diy_send_own_site"))}</b></p><p>${h(diyText("diy_send_never"))}</p><p>${h(diyText("diy_send_left_out", report.values, report.names))}</p>
<pre id="text">${h(report.text)}</pre><p>${h(diyText("diy_send_public"))}</p>${if (url == null) "<p>${h(diyText("diy_send_long"))}</p>" else ""}
<div class="actions">${Html.postButton("$back/send", diyText("diy_send_save"), "", mapOf("action" to "save", "text" to report.sha256))} $issue $cancel</div></div>"""))
}

internal fun askText(w: DiyGuide.Asks.What) = "diy_ask_" + w.name.lowercase()

/** What a call sends, whole: its method, address and body as the recipe has them. */
internal fun sentText(c: CallTemplate): String =
    c.method.name + " " + c.url + (c.json?.let { "\n$it" } ?: c.form?.entries?.joinToString("&", "\n") { "${it.key}=${it.value}" } ?: "")

/** Where a recipe goes and what it asks: every call of [Recipe.calls]. */
private fun Web.asksHtml(r: Recipe): String {
    val hosts = r.site.hosts.joinToString("") { "<li>${h(it)}</li>" }
    val asks = DiyGuide.asks(r).joinToString("") { "<li>${h(diyText(askText(it.what)))}<br><span class=\"muted\">${h(it.host + it.path)}</span></li>" }
    val signIn = "Sign-in: " + (listOfNotNull("cookie".takeIf { r.session.cookies }) + r.session.headers).joinToString(", ")
    return """<p>${h(diyText("diy_received_hosts"))}</p><ul>$hosts</ul><p>${h(diyText("diy_received_calls"))}</p><ul>$asks</ul><p>${h(diyText("diy_received_sign_in"))}</p>
<details><summary>${h(diyText("diy_server_sent"))}</summary><pre>${h((r.calls.map(::sentText) + signIn).joinToString("\n\n"))}</pre></details>"""
}
