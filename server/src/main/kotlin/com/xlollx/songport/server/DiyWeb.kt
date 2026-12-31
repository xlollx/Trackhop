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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/*
 * "A service that's missing" on Desktop and Docker: the guide at /connectors/missing (its window, where the browser is a container's, at
 * /connectors/missing/browser) and each service at /connectors/custom.N, over [ServerDiy]. The API and the command line are in ApiDiy.kt,
 * the words in DiyTexts.kt.
 */

private const val GUIDE = "/connectors/missing"

internal fun stateText(s: State) = "diy_state_" + s.name.lowercase()

internal fun Web.refusedText(w: ServerDiy.Refused): String = when (w) {
    ServerDiy.Refused.FULL -> diyText(w.text, DiyServices.MAX)
    ServerDiy.Refused.PASSWORD -> env.text(w.text)
    ServerDiy.Refused.OWNER -> LocalOwner.NEEDED
    ServerDiy.Refused.NO_BROWSER -> BrowserEngine.needed(env, "“${diyText("diy_missing_title")}”")
    else -> diyText(w.text)
}

/** The window's own reason, where it is that. None of them asks for a pasted session here: there is no such way. */
internal fun Web.troubleText(d: DiyDraft, t: DiyDraft.Trouble): String =
    if (t != DiyDraft.Trouble.WINDOW) diyText(t.text)
    else env.text((d.problem ?: "browser_error_start").let { if (it == "browser_error_start" || it == "browser_error_not_signed_in") "browser_error_only" else it }, d.host)

// ---------------------------------------------------------------------------------------- where it shows

/** The last row of "Which service?" and of the services' page. "" while there is no such thing here. */
internal fun Web.diyRow(): String = if (ServerDiy.services == null) "" else
    """<div class="card" id="missing"><b><a href="$GUIDE">${h(diyText("diy_cant_find"))}</a></b><p class="muted">${h(diyText("diy_cant_find_desc"))}</p></div>"""

/** The settings page's row. */
internal fun Web.diySettingsRow(): String = if (ServerDiy.services == null) "" else
    SettingsRows.link(GUIDE, "extension", diyText("diy_missing_title"), diyText("diy_missing_desc"))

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

/** /connectors/missing and /connectors/custom.N; false when [rest] is neither, or there is no such thing here. */
internal fun Web.diyPages(r: Web.Req, rest: List<String>): Boolean {
    val services = ServerDiy.services ?: return false
    val n = if (rest[0] == "missing") 0 else DiyServices.numberOf(rest[0]) ?: return false
    quietly(r.ex) {
        val s = if (n == 0) null else services.get(n)
        when {
            rest.size == 2 && rest[1] == "send" -> sendPage(r, services, s)
            n == 0 && rest.size > 1 && rest[1] in setOf("browser", "band") -> sitePage(r, rest.drop(1))
            rest.size > 1 || n > 0 && s == null -> send(r.ex, 404, errorPage(404))
            s == null -> guidePage(r)
            else -> servicePage(r, services, s)
        }
    }
    return true
}

/** Opens a guide's window for the person at the page; where the page goes next. A window opens only behind a password, and on a computer only for its owner, as for any sign-in ([browserRoutes]). */
private fun Web.opening(r: Web.Req, back: String, begin: (WindowStart) -> DiyDraft): String = try {
    if (unprotected) throw ServerDiy.Refusal(ServerDiy.Refused.PASSWORD)
    if (!ownerHere(r)) throw ServerDiy.Refusal(ServerDiy.Refused.OWNER)
    begin(lookOf(r))
    GUIDE
} catch (e: ServerDiy.Refusal) {
    "$back?why=${e.why.code}"
} catch (e: ServerDiy.Known) {
    "$back?has=${q(e.service.id)}"
}

private fun Web.why(r: Web.Req): String =
    ServerDiy.Refused.entries.firstOrNull { it.code == r.query["why"] }?.let { """<div class="card err">${h(refusedText(it))}</div>""" }.orEmpty() +
        r.query["has"]?.let { id -> com.xlollx.songport.providers.Providers.services().firstOrNull { it.id == id } }?.let {
            """<div class="card"><p>${h(diyText("diy_known", it.familyName))}</p><p><a class="button" href="/connectors/add?service=${q(it.id)}">${h(diyText("diy_known_connect", it.familyName))}</a></p></div>"""
        }.orEmpty()

private fun Web.guideAction(r: Web.Req): String {
    if (r.form["action"] == "begin") return opening(r, GUIDE) { ServerDiy.begin(env, r.form["address"].orEmpty(), it) }
    val d = ServerDiy.draft(env) ?: return GUIDE
    when (r.form["action"]) {
        "over" -> { ServerDiy.drop(env); return if (d.number > 0) "/connectors/${DiyServices.id(d.number)}" else GUIDE }
        "signedin" -> { d.signedIn(); d.leaves(DiyDraft.Step.SIGN_IN) }
        "next" -> d.next()
        "skip" -> d.skip()
        "choose" -> d.choose(r.form["list"]?.toIntOrNull())
        "another" -> d.another()
        "again" -> d.again()
        // It may open a window.
        "back" -> return opening(r, GUIDE) { d.back(); d }
        "swap" -> { val a = RowField.of(r.form["a"].orEmpty()); val b = RowField.of(r.form["b"].orEmpty()); if (a != null && b != null) d.swap(a, b) }
        "keep" -> return d.keep(r.form["name"].orEmpty())?.let { "/connectors/${it.id}" } ?: "$GUIDE?name=1"
    }
    return GUIDE
}

/** The window closes in a moment: the page that follows already says so. */
private fun DiyDraft.leaves(s: DiyDraft.Step) { val until = System.currentTimeMillis() + 2_000; while (step == s && System.currentTimeMillis() < until) Thread.sleep(50) }

private fun Web.over(): String = "<p>${Html.postButton(GUIDE, env.text("browser_cancel_button"), "link", mapOf("action" to "over"))}</p>"
private fun Web.shown(d: DiyDraft) = d.step.onSite && d.window != null && BrowserEngine.place?.shown == true

private fun Web.guidePage(r: Web.Req) {
    if (r.method == "POST") return redirect(r.ex, guideAction(r))
    val title = diyText("diy_missing_title")
    val d = ServerDiy.draft(env) ?: return send(r.ex, 200, page(title, why(r) + startPage()))
    val step = d.step
    if (step == DiyDraft.Step.DONE) { ServerDiy.done(env); return redirect(r.ex, "/connectors/${DiyServices.id(d.number)}") }
    if (shown(d)) return redirect(r.ex, "$GUIDE/browser")
    val body = when (step) {
        DiyDraft.Step.READING -> """<div class="card" role="status"><h3>${h(diyText("diy_reading"))}</h3><progress></progress></div>"""
        DiyDraft.Step.TROUBLE -> troublePage(d)
        DiyDraft.Step.SONGS -> songsPage(d, wrongName = r.query["name"] == "1")
        DiyDraft.Step.CHOOSE_PLAYLISTS, DiyDraft.Step.CHOOSE_SONGS -> choosePage(d)
        else -> """<p class="muted">${h(diyText("diy_server_window", d.host))}</p>""" + band(d)
    }
    send(r.ex, 200, page(title, why(r) + body + over(), refresh = if (step == DiyDraft.Step.READING) 2 else null))
}

/** Where the guide is while its user is on the site, above the site's window or beside it: kept as it is now by the page itself, without loading it again. */
private fun Web.band(d: DiyDraft): String = """<div id="diy-band">${bandHtml(d)}</div>
<script>(function(){var b=document.getElementById('diy-band'),was=null;function f(){fetch('$GUIDE/band',{credentials:'same-origin',cache:'no-store'}).then(function(r){
if(r.status!==200)return location.replace('$GUIDE');return r.text().then(function(t){if(was!==null&&t!==was)b.innerHTML=t;was=t;setTimeout(f,1200)})}).catch(function(){setTimeout(f,3000)})}f()})()</script>"""

private fun Web.bandHtml(d: DiyDraft): String {
    fun button(name: String, action: String, style: String = "") = Html.postButton(GUIDE, diyText(name), style, mapOf("action" to action))
    fun card(title: String, more: String) = """<div class="card"><h3>${h(diyText(title))}</h3>$more</div>"""
    val step = d.step
    if (step == DiyDraft.Step.SIGN_IN) return card("diy_step_1",
        (if (d.asked) """<p role="status">${h(diyText("diy_asked_sign_in"))}</p>""" else "") +
            """<p class="muted">${h(diyText("diy_step_1_note"))}${if (d.kind == DiyDraft.Kind.VISIT) "" else " " + h(diyText("diy_server_reads"))}</p><p>${button("diy_signed_in", "signedin")}</p>""")
    val playlists = step == DiyDraft.Step.PLAYLISTS
    if (!playlists && step != DiyDraft.Step.PLAYLIST) return """<div class="card" role="status"><progress></progress></div>"""
    val title = if (playlists) "diy_step_2" else "diy_step_3"
    val list = when (val f = d.found()) { is com.xlollx.songport.diy.Finding.Sure -> f.list; is com.xlollx.songport.diy.Finding.Ask -> f.lists.first(); else -> null }
    if (list != null) return card(title, """<p class="ok" role="status">✓ ${h(diyCount(if (playlists) "diy_found_playlists" else "diy_found_songs", list.rowsRead, list.rowsRead))}</p><p>${button("diy_next", "next")}</p>""")
    if (!d.stuck) return card(title, """<p class="muted">${h(diyText("diy_looking"))}</p><progress></progress>""")
    val skip = if (playlists) button("diy_skip", "skip", "secondary") else ""
    return card(title, """<p role="status">${h(diyText(notFoundText(d.reason)))}</p><p class="muted">${h(foundSoFar(d))}</p><div class="actions">$skip <a class="button secondary" href="$GUIDE/send">${h(diyText("diy_send_how"))}</a></div>""")
}

/** A list seen and not to be repeated is another thing than no list. */
private fun notFoundText(why: NotFound?) = when (why) {
    null, NotFound.NO_LIST, NotFound.NOTHING_SEEN -> "diy_no_list"
    NotFound.WRITES, NotFound.KEY, NotFound.OTHER_SITE -> "diy_not_repeated"
    else -> "diy_unreadable"
}

/** The site's window in Trackhop's page, what that page asks of it, and the guide's band alone ([band]). */
private fun Web.sitePage(r: Web.Req, rest: List<String>) {
    val d = if (unprotected) null else ServerDiy.draft(env)
    when {
        rest == listOf("band") && r.method == "GET" -> if (d == null || !d.step.onSite) empty(r.ex, 204) else send(r.ex, 200, bandHtml(d))
        rest == listOf("browser") && r.method == "GET" ->
            if (d == null || !shown(d)) redirect(r.ex, GUIDE) else send(r.ex, 200, page(diyText("diy_missing_title"), windowBox(d.host, d.window!!, band(d) + over()), wide = true))
        rest.size == 2 && rest[0] == "browser" -> windowCall(r, d?.window, rest[1])
        else -> send(r.ex, 404, errorPage(404))
    }
}

/** A form of one button that opens the browser's window: with the look of this one ([LOOK_FIELDS]). */
private fun Web.openForm(at: String, action: String, label: String, more: String = "", style: String = "", id: String = "diy-$action"): String =
    """<form method="post" action="$at" id="$id"><input type="hidden" name="action" value="$action">$LOOK_FIELDS$more<p><button class="$style">${h(label)}</button></p></form>""" + lookScript(id)

/** Whether a window can open for whoever is at the page; else what is needed for it. */
private fun Web.noWindow(): String? = when {
    !ServerDiy.hasBrowser(env) -> h(refusedText(ServerDiy.Refused.NO_BROWSER)) +
        if (BrowserEngine.place == null && BrowserEngine.missing == "container") """ <a href="https://trackhop.org/guide/docker#sign-in-with-the-browser">${h(env.text("browser_guide"))}</a>""" else ""
    unprotected -> h(refusedText(ServerDiy.Refused.PASSWORD))
    else -> null
}

private fun Web.startPage(): String {
    val intro = "<p>${h(diyText("diy_missing_desc"))}</p>"
    noWindow()?.let { return """$intro<div class="card"><p>$it</p></div>""" }
    val field = """<label for="address">${h(diyText("diy_address_field"))}</label><input id="address" type="text" name="address" inputmode="url" maxlength="500" placeholder="${h(diyText("diy_address_example"))}" autocomplete="off" autocapitalize="none" spellcheck="false" required>"""
    return """$intro<div class="card"><p>${h(diyText("diy_address_text"))}</p>${noSandbox()}${openForm(GUIDE, "begin", diyText("diy_open_site"), field)}</div>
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
        "<p>${Html.postButton(GUIDE, diyText(if (several) "diy_neither" else "diy_not_this"), "secondary", mapOf("action" to "choose", "list" to "none"))}</p>"
}

/** What was looked at, and what became of it. */
internal fun Web.foundSoFar(d: DiyDraft): String {
    // The other reasons say no more than the words beside it.
    val why = d.reason?.takeIf { it in setOf(NotFound.PAGES, NotFound.IN_PAGE, NotFound.TOO_BIG, NotFound.CODES_ONLY, NotFound.NO_CODES) }?.words
    return listOfNotNull(why, tp("web_diy_looked", d.seen, d.seen), diyText("diy_server_nothing_saved")).joinToString(" ")
}

private fun Web.troublePage(d: DiyDraft): String {
    val t = d.trouble ?: return ""
    val again = if (t.again) Html.postButton(GUIDE, diyText("diy_try_again"), "", mapOf("action" to "again")) else ""
    val sb = StringBuilder("""<div class="card" role="status"><h3>${h(troubleText(d, t))}</h3><div class="actions">$again${openForm(GUIDE, "back", diyText(if (t == DiyDraft.Trouble.SIGN_IN) "diy_sign_in_now" else "diy_open_site"), style = if (t.again) "secondary" else "")}</div></div>""")
    if (t.send) sb.append("""<div class="card"><h3>${h(diyText("diy_server_other_way"))}</h3><p>${h(diyText("diy_server_other_way_text"))}</p><p><a class="button secondary" href="/connectors/csv">${h(diyText("diy_server_other_way_button"))}</a></p><p><a class="button secondary" href="$GUIDE/send">${h(diyText("diy_send_how"))}</a></p></div>""")
    return sb.toString()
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
    if (d.kind == DiyDraft.Kind.TEACH) return sb.append("<p>${Html.postButton(GUIDE, yes, "", mapOf("action" to "keep"))}</p>").toString()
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
    when (r.form["action"]) {
        "visit" -> return opening(r, back) { ServerDiy.begin(env, DiyDraft.Kind.VISIT, s.number, it) }
        "teach" -> return opening(r, back) { ServerDiy.begin(env, DiyDraft.Kind.TEACH, s.number, it) }
        "again" -> services.mended(s.number)
        "signout" -> services.signOut(s.number)
        "answered" -> services.answered(s.number)
        "remove" -> { services.remove(s.number); return "/connectors" }
    }
    return back
}

private fun Web.servicePage(r: Web.Req, services: DiyServices, s: DiyService) {
    if (r.method == "POST") return redirect(r.ex, serviceAction(r, services, s))
    val back = "/connectors/${s.id}"
    fun button(name: String, action: String, style: String = "") = Html.postButton(back, diyText(name), style, mapOf("action" to action))
    val said = when (s.state) {
        State.READY -> diyText("diy_note")
        State.RECEIVED -> diyText("diy_received_text", s.name, DiyGuide.siteOf(s.start?.toHttpUrlOrNull()?.host.orEmpty()))
        State.SIGN_IN -> diyText("diy_text_sign_in", s.name)
        State.CHECK -> diyText("diy_check", s.name)
        State.CHANGED -> diyText("diy_text_changed", s.name)
        State.FAILING -> diyText("diy_paused", s.name)
        State.NEWER -> diyText("diy_newer", s.name)
        State.DAMAGED -> diyText("diy_text_damaged", s.name)
    }
    val closed = noWindow()
    fun open(action: String, label: String, style: String = "") = if (closed == null) openForm(back, action, diyText(label), style = style) else ""
    val ways = when (s.state) {
        State.READY -> """<div class="actions"><a class="button" href="/syncs/new?src=${s.id}">${h(diyText("diy_server_sync"))}</a> ${button("diy_server_sign_out", "signout", "secondary")}${open("teach", "diy_teach", "secondary")}</div>"""
        State.SIGN_IN -> """<div class="actions">${open("visit", "diy_sign_in_now")}${open("teach", "diy_teach", "secondary")}</div>"""
        State.CHECK -> """<div class="actions">${open("visit", "diy_open_site")}${button("diy_try_again", "again", "secondary")}</div>"""
        State.FAILING -> """<div class="actions">${button("diy_try_again", "again")}${open("teach", "diy_teach", "secondary")}</div>"""
        State.CHANGED, State.RECEIVED -> open("teach", "diy_teach")
        else -> ""
    } + if (closed != null && s.start != null) """<p class="muted">$closed</p>""" else ""
    val body = StringBuilder(why(r))
    body.append("""<div class="card"><div class="who">${logo(s.id, 40)}<div><span class="badge">${h(diyText("diy_made_by_you"))}</span><br>${stateHtml(s)}</div></div><p>${h(said)}</p>$ways</div>""")
    // After its first sync that worked, once: whatever the user answers, it is not asked again.
    if (s.state == State.READY && services.askable(s.number, env.store.data)) body.append(
        """<div class="card" id="send"><p>${h(diyText("diy_send_question", s.name))}</p><div class="actions"><a class="button secondary" href="$back/send">${h(diyText("diy_send_see"))}</a> ${button("diy_send_no", "answered", "link")}</div></div>""",
    )
    s.recipe?.let { body.append("""<details class="card"><summary>${h(diyText("diy_server_asks"))}</summary>${asksHtml(it)}</details>""") }
    val sure = diyText("diy_remove_title", s.name) + " " + diyText("diy_server_remove_text")
    body.append("<p>${Html.postButton(back, env.text("remove"), "danger", mapOf("action" to "remove"), confirm = sure)}</p>")
    send(r.ex, 200, page(s.name, body.toString()))
}

// ---------------------------------------------------------------------------------------- what would be sent

/**
 * The whole text about a site, as it is and cannot be changed, before anything leaves: of the service [s], or of the guide at hand. Then a file, or GitHub's own page with the
 * text in it, which the user posts or not. This server sends nothing.
 */
private fun Web.sendPage(r: Web.Req, services: DiyServices, s: DiyService?) {
    val back = s?.let { "/connectors/${it.id}" } ?: GUIDE
    val draft = if (s == null) ServerDiy.draft(env) else null
    val report = if (s == null) draft?.report(version, fresh = r.method == "GET") else runCatching { SiteReport.of(s.recipe!!, version) }.getOrNull()
    if (if (s == null) draft?.sends != true else !services.madeHere(s.number)) return redirect(r.ex, back)
    val title = diyText("diy_send_title")
    val cancel = """<a href="$back">${h(env.text("cancel"))}</a>"""
    if (report == null) return send(r.ex, 200, page(title, """<div class="card"><p>${h(diyText("diy_send_none"))}</p><p>$cancel</p></div>"""))
    if (r.method == "POST") {
        // Only the text that was shown: another one since (the site taught again, more of it seen) is shown first.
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
