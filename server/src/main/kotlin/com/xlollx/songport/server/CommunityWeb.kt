package com.xlollx.songport.server

import com.xlollx.songport.community.Community
import com.xlollx.songport.community.CommunityAnswer
import com.xlollx.songport.community.CommunityLinks
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.community.SentReport
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.ConcurrentHashMap

/**
 * "Report a problem" of the plugin Trackhop Community on Desktop and Docker (docs-dev/community-plugin.md): its
 * pages under /settings/plugins/community, the API's /community and `trackhop community`, over the app's own
 * engine (android/core/.../community).
 *
 * What the person reads is what is sent: the text is built once, held here under a token ([Draft]) and shown
 * whole; the token sends that text, once, within 15 minutes, and nothing a browser or a client sends can put
 * another in its place. A server several people use has none of it ([alone]): its log is about all of them. No
 * assistant has it: there is no MCP tool, and the API's calls that change something need full access.
 */
internal object ServerCommunity {
    private val all = ConcurrentHashMap<String, Community>()
    private val drafts = LinkedHashMap<String, Draft>()
    private val random = SecureRandom()
    private const val WAIT_MS = 15 * 60 * 1000L
    private const val MAX_DRAFTS = 20

    /** A text built and shown, and not sent. */
    class Draft(val owner: String, val built: ReportText.Built, val until: Long)

    fun of(env: ServerEnv): Community = all.getOrPut(env.owner) { Community(env, ServerPlugins.store(env), { alone(env) }) }

    /** Has [alone] note now whether there are several people, for a report later on. Nothing is looked at while plugins are switched off. */
    fun noteWhoIsHere(env: ServerEnv) { if (PluginsSwitch.shown) alone(env) }

    /**
     * Whether the log is about one person: nobody but the admin has a Trackhop on this server, nor had one in the
     * hours a report's log covers. When the last of the others went is kept in the data folder; asked when the
     * server starts and when a person is added or removed ([MultiUser]), so it is not missed. While plugins are
     * switched off nothing is written: then the day `users.json` was last written tells it.
     */
    fun alone(env: ServerEnv, now: Long = System.currentTimeMillis()): Boolean {
        if (env.permissions != null) return false
        val file = java.io.File(env.dataDir, "several-people")
        val kept = runCatching { file.readText().trim() }.getOrNull()
        fun keep(what: String) { if (PluginsSwitch.shown && what != kept) runCatching { file.writeText(what) } }
        if (MultiUser.others?.let { (root, any) -> root == env.dataDir && any() } == true) { keep("now"); return false }
        // Nothing kept, and yet people in the folder: before this version, or added while it was not running.
        val users = java.io.File(env.dataDir, "users.json")
        val before = kept != null || runCatching { users.readText().contains('"') }.getOrDefault(false)
        if (!before) return now - users.lastModified() >= ReportText.SINCE_MS
        val gone = kept?.toLongOrNull() ?: now.also { keep(it.toString()) }
        return now - gone >= ReportText.SINCE_MS
    }

    fun build(web: Web, choice: ReportText.Choice): Pair<String, ReportText.Built> {
        val built = ReportText.build(web.env, source(web), choice)
        return hold(web.env, built) to built
    }

    private fun source(web: Web) = ReportText.Source(
        version = web.version,
        product = "${web.productName} ${web.version}",
        build = when {
            Auth.appRedirect != null -> "ios"
            ServerPlugins.storeRules -> "msstore"
            web.edition == Html.Edition.DESKTOP -> desktopBuild(System.getenv())
            else -> "docker"
        },
        system = "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")} · Java ${System.getProperty("java.version")}",
        log = { Log.since(System.currentTimeMillis() - ReportText.SINCE_MS) },
        people = { Diagnostics.people(web.env) },
        plugins = { ServerPlugins.reportLines(web.env) },
    )

    /** Which package of Trackhop Desktop this is, as [Updates.desktopUpdater] tells them. */
    internal fun desktopBuild(env: Map<String, String>) = when { env["FLATPAK_ID"] != null -> "flatpak"; env["SNAP_NAME"] != null -> "snap"; else -> "desktop" }

    fun hold(env: ServerEnv, built: ReportText.Built): String = synchronized(drafts) {
        val now = System.currentTimeMillis()
        drafts.values.removeIf { it.until < now }
        while (drafts.size >= MAX_DRAFTS) drafts.remove(drafts.keys.first())
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        drafts[token] = Draft(env.owner, built, now + WAIT_MS)
        token
    }

    /** The text held under [token], which is then used up: the same page cannot send it twice. */
    fun take(env: ServerEnv, token: String): ReportText.Built? = synchronized(drafts) {
        if (drafts[token]?.owner != env.owner) return null
        drafts.remove(token)?.takeIf { it.until >= System.currentTimeMillis() }?.built
    }

    fun clear() = synchronized(drafts) { drafts.clear(); all.clear() }
}

private const val COMMUNITY = "/settings/plugins/community"
private val Web.community: Community get() = ServerCommunity.of(env)

private fun Web.t(name: String, vararg args: Any) = env.text("community_$name", *args)
/** Why a server of several people sends no report. */
internal fun Web.sharedReason() = t("shared").removeSuffix(":").removeSuffix("：").trim()

/** What happened, on the pages about reports: of these few words of ours, never a text or a number from the address (a link could write one there). */
private fun Web.communityNotice(r: Web.Req): String {
    val (ok, text) = when (r.query["done"]) {
        "deleted" -> true to t("deleted")
        "gone" -> true to t("gone")
        "offline" -> false to t("delete_offline")
        "failed" -> false to t("delete_failed")
        "not_yet" -> false to t("not_there_yet")
        "never" -> true to t("never_arrived")
        "partial" -> community.sent().size.let { if (it == 0) return "" else false to t("remove_partial", it) }
        else -> return ""
    }
    return """<div class="card ${if (ok) "ok" else "err"}">${h(text)}</div>"""
}

private fun Web.day(iso: String): String = runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(env.locale)) }.getOrDefault(iso)
private fun Web.day(epoch: Long): String = day(Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate().toString())
private fun kb(text: String) = maxOf(1, (text.toByteArray(Charsets.UTF_8).size + 512) / 1024)

/** What the person reads when a report did not leave, or may not have. */
private fun outcome(s: Community.Sent) = when (s) {
    is Community.Sent.Ok -> "sent_title"
    Community.Sent.Offline -> "offline"
    Community.Sent.Unavailable -> "unavailable_desc"
    Community.Sent.Busy -> "busy"
    Community.Sent.DayFull -> "day_full"
    Community.Sent.Refused -> "refused"
    Community.Sent.NotKept -> "not_kept"
    is Community.Sent.Unknown -> "unknown_outcome"
}

private fun deletion(d: Community.Deleted) = when (d) {
    Community.Deleted.DONE -> "deleted"
    Community.Deleted.GONE -> "gone"
    Community.Deleted.OFFLINE -> "delete_offline"
    Community.Deleted.FAILED -> "delete_failed"
    Community.Deleted.NOT_YET -> "not_there_yet"
    Community.Deleted.NEVER_ARRIVED -> "never_arrived"
}

private fun done(d: Community.Deleted) = when (d) {
    Community.Deleted.DONE -> "deleted"
    Community.Deleted.GONE -> "gone"
    Community.Deleted.OFFLINE -> "offline"
    Community.Deleted.FAILED -> "failed"
    Community.Deleted.NOT_YET -> "not_yet"
    Community.Deleted.NEVER_ARRIVED -> "never"
}

private fun Web.stateText(a: CommunityAnswer): String = env.text(a.state.textName, *(if (a.state == CommunityAnswer.State.FIXED) arrayOf<Any>(a.fixedIn ?: "…") else emptyArray()))

/** The question in this app's own words; one a newer Trackhop knows says to update. */
private fun Web.questionText(a: CommunityAnswer): String? = a.questionText?.let { env.text(it) } ?: t("state_newer").takeIf { a.unknownQuestion }

// ---------------------------------------------------------------------------------------- pages

/** [path] after /settings/plugins/community. False when this server has no such page: it answers as any unknown address. */
internal fun Web.communityPages(r: Web.Req, path: List<String>): Boolean {
    if (!Community.offered) return false
    if (!env.may(Permissions.ADMIN)) { send(r.ex, 403, page(t("report"), NOT_ALLOWED)); return true }
    val post = r.method == "POST"
    when {
        path == listOf("what") && !post -> send(r.ex, 200, page(t("what"), communityNotice(r) + whatIsSent()))
        path == listOf("remove") -> removePage(r)
        // Deleting works with the plugin off too: the reports are the person's.
        path == listOf("sent") && post && r.form["action"] != "check" ->
            redirect(r.ex, "$COMMUNITY/what?done=${done(runBlocking { community.delete(r.form["code"].orEmpty()) })}")
        path == listOf("sent") -> {
            // The database is asked when the button is pressed. Opening the page asks nobody: a link on any site could open it.
            val code = (if (post) r.form["code"] else r.query["code"]).orEmpty()
            val read = (if (post) runBlocking { community.answer(code) } else community.known(code)) ?: return true.also { redirect(r.ex, "$COMMUNITY/what?done=gone") }
            send(r.ex, 200, page(titleOf(read.report), sentPage(read, !post && r.query["new"] == "1", asked = post)))
        }
        path.isNotEmpty() -> return false
        !ServerCommunity.alone(env) -> send(r.ex, 200, page(t("report"), unavailable("shared")))
        !community.active -> redirect(r.ex, "/settings/plugins")
        // Said before the person reads and writes, not after.
        community.dayFull -> send(r.ex, 200, page(t("report"), unavailable("day_full")))
        post && r.form["action"] == "send" -> sendPage(r)
        // A link can say which sync or which answer the report is about, never a word of it nor what is shown in it: those are the form's.
        else -> {
            if (!community.open) runBlocking { community.refreshStatus() }
            if (!community.open) { send(r.ex, 200, page(t("report"), unavailable("unavailable_desc"))); return true }
            val form = if (post) r.form else emptyMap()
            val choice = ReportText.Choice(
                hideNames = !post || form["hide"] == "1", includeLog = !post || form["log"] == "1",
                job = (form["job"] ?: r.query["job"])?.takeIf { env.store.job(it) != null }, about = (form["about"] ?: r.query["about"])?.takeIf { community.report(it)?.pending == false },
            )
            val (token, built) = ServerCommunity.build(this, choice)
            send(r.ex, 200, page(t("report"), reportPage(token, built, form["note"].orEmpty(), null)))
        }
    }
    return true
}

private fun Web.sendPage(r: Web.Req) {
    val note = ReportText.note(r.form["note"].orEmpty())
    val built = ServerCommunity.take(env, r.form["token"].orEmpty())
    if (built == null) {
        // Never a text the person has not just read: another one is made, and shown.
        val (token, again) = ServerCommunity.build(this, ReportText.Choice())
        return send(r.ex, 200, page(t("report"), reportPage(token, again, note, t("text_expired"))))
    }
    when (val s = runBlocking { community.send(built, note) }) {
        is Community.Sent.Ok -> redirect(r.ex, "$COMMUNITY/sent?new=1&code=${q(s.report.code)}")
        // Its own page says what is known, and looks for it or withdraws it.
        is Community.Sent.Unknown -> redirect(r.ex, "$COMMUNITY/sent?code=${q(s.report.code)}")
        Community.Sent.Unavailable, Community.Sent.Refused, Community.Sent.DayFull -> send(r.ex, 200, page(t("report"), unavailable(outcome(s))))
        else -> send(r.ex, 200, page(t("report"), reportPage(ServerCommunity.hold(env, built), built, note, t(outcome(s)))))
    }
}

private fun Web.unavailable(why: String) = """<div class="card"><h3>${h(t("unavailable"))}</h3><p>${h(t(why))}</p>
<p><a class="button" href="${h(issueUrl())}" target="_blank" rel="noopener">${h(env.text("report_issue"))}</a> <a class="button secondary" href="/log">${h(env.text("diag_export"))}</a></p></div>"""

private fun Web.reportPage(token: String, built: ReportText.Built, note: String, problem: String?): String {
    val c = built.choice
    fun keep() = listOfNotNull(c.job?.let { "job" to it }, c.about?.let { "about" to it }).joinToString("") { (k, v) -> """<input type="hidden" name="$k" value="${h(v)}">""" }
    // The places to look at are marked in the text itself: every one of them is a piece of it, escaped like the rest.
    val text = StringBuilder()
    var at = 0
    built.points.forEachIndexed { i, p ->
        text.append(h(built.text.substring(at, p.first))).append("""<mark id="p${i + 1}">""").append(h(built.text.substring(p.first, p.last + 1))).append("</mark>")
        at = p.last + 1
    }
    text.append(h(built.text.substring(at)))
    return """${problem?.let { """<div class="card err">${h(it)}</div>""" } ?: ""}<p>${h(t("intro"))}</p>
<form method="post" action="$COMMUNITY">${keep()}
<div class="card set-c"><label class="check sw set-r">${SettingsRows.face("", t("hide_names"), t("hide_names_desc"))}<input type="checkbox" name="hide" value="1"${if (c.hideNames) " checked" else ""} onchange="this.form.note.value=document.getElementById('note').value;this.form.submit()"></label>
<label class="check sw set-r">${SettingsRows.face("", t("include_log"), t("include_log_desc"))}<input type="checkbox" name="log" value="1"${if (c.includeLog) " checked" else ""} onchange="this.form.note.value=document.getElementById('note').value;this.form.submit()"></label></div>
<input type="hidden" name="note" value="${h(note)}"><noscript><button class="secondary">OK</button></noscript></form>
<p class="warn set-warn">${h(t("warning"))}</p>
<div class="card"><h3>${h(t("text_title"))}</h3><p class="muted">${h(t("text_size", built.lines, kb(built.text)))}${if (built.points.isEmpty()) "" else " · ${h(t("points", built.points.size))} " + built.points.indices.joinToString(" ") { """<a href="#p${it + 1}">${it + 1}</a>""" }}</p>
<pre id="text">$text</pre></div>
<form method="post" action="$COMMUNITY" class="card" onsubmit="this.querySelector('button').disabled=true"><input type="hidden" name="action" value="send"><input type="hidden" name="token" value="${h(token)}">
<label for="note">${h(t("note_label"))}</label><code>${h(ReportText.NOTE_LABEL)}</code><textarea id="note" name="note" maxlength="${ReportText.MAX_NOTE}" rows="4">${h(note)}</textarea>
<p class="muted">${h(t("note_help"))}</p>
<p><button>${h(t("send"))}</button> <a class="button secondary" href="/settings/plugins">${h(env.text("cancel"))}</a></p></form>
<p><a href="$COMMUNITY/what">${h(t("what"))}</a></p>"""
}

/** What a report is called: its code, or that nobody knows whether it has one. */
private fun Web.titleOf(s: SentReport) = if (s.pending) t(if (s.gone) "not_arrived" else "pending") else s.shown

/** What is known of a report whose answer never came; [asked]: it was just looked for. */
private fun Web.pendingText(read: Community.Read, asked: Boolean) =
    t(when { read.report.gone -> "never_arrived"; !asked -> "unknown_outcome"; read.fresh -> "not_there_yet"; else -> "not_looked" })

private fun Web.sentPage(read: Community.Read, new: Boolean, asked: Boolean): String {
    val s = read.report
    val a = s.answer
    val b = StringBuilder()
    if (s.pending) {
        b.append("""<p class="muted">${h(day(s.sentAt))} · ${kb(s.text)} KB</p><div class="card"><p>${h(pendingText(read, asked))}</p>""")
        if (!s.gone) b.append(Html.postButton("$COMMUNITY/sent", t("look"), "", mapOf("action" to "check", "code" to s.code)))
        b.append("</div>")
    }
    else if (new) b.append("""<div class="card"><h3>${h(t("sent_title"))}</h3><p>${h(t("your_code"))}: <b>${h(s.shown)}</b></p>
<p class="${if (s.identical) "ok" else "err"}">${h(t(if (s.identical) "identical" else "not_identical"))}</p><p>${h(t("code_desc"))}</p>
<p><b>${h(t("expires", day(s.expires)))}</b><br>${h(t("expires_desc"))}</p></div>""")
    else {
        b.append("""<p class="muted">${h(t("sent_on", day(s.sentAt), kb(s.text), day(s.expires)))}</p><div class="card"><h3>${h(t("answer_title"))}</h3>""")
        when {
            s.gone -> b.append("<p>${h(t("gone"))}</p>")
            // Not asked yet: only the button below.
            a == null -> if (asked || s.checkedAt > 0) b.append("<p>${h(t(if (read.fresh) "answer_none" else "answer_stale"))}</p>")
            else -> {
                b.append("<p><b>${h(stateText(a))}</b></p>")
                questionText(a)?.takeIf { it != stateText(a) }?.let { b.append("<p>${h(it)}</p>") }
                a.on?.let { b.append("""<p class="muted">${h(t("answer_on", day(it)))}</p>""") }
                if (!read.fresh) b.append("""<p class="muted">${h(t("answer_stale"))}</p>""")
                if (a.state == CommunityAnswer.State.NEED_INFO && community.active) b.append("""<p><a class="button" href="$COMMUNITY?about=${q(s.code)}">${h(t("answer_reply"))}</a></p>""")
            }
        }
        if (!s.gone) b.append(Html.postButton("$COMMUNITY/sent", t("answer_check"), if (a == null) "" else "secondary", mapOf("action" to "check", "code" to s.code)))
        b.append("""<p class="muted">${h(t("answer_safety"))}</p></div>""")
    }
    b.append("""<details class="card"><summary>${h(t("see_text"))}</summary><pre>${h(s.text)}</pre>${s.note?.let { "<p>${h(t("note_label"))}</p><pre>${h(it)}</pre>" } ?: ""}</details>""")
    if (!s.gone) b.append(Html.postButton("$COMMUNITY/sent", t("delete_mine"), "secondary", mapOf("code" to s.code), confirm = t("delete_confirm")))
    b.append(""" <a class="button secondary" href="$COMMUNITY/what">${h(t("already_sent"))}</a>""")
    return b.toString()
}

private fun Web.whatIsSent(): String {
    fun list(kind: String, vararg names: String) = names.joinToString("", """<ul class="$kind">""", "</ul>") { "<li>${h(t(it))}</li>" }
    fun card(title: String, body: String) = SettingsRows.section(t(title), listOf(body))
    fun words(vararg names: String) = names.joinToString("", """<div class="set-b set-own">""", "</div>") { "<p>${h(t(it))}</p>" }
    val sent = community.sent()
    return SettingsRows.section(t("already_sent"), if (sent.isEmpty()) listOf("""<div class="set-b set-own">${h(t("sent_none"))}</div>""") else sent.map { s ->
        SettingsRows.link("$COMMUNITY/sent?code=${q(s.code)}", "forum", titleOf(s), "${day(s.sentAt)} · ${kb(s.text)} KB${s.answer?.let { " · " + stateText(it) } ?: ""}")
    }, 3) +
        card("leaves", list("set-yes", "leaves_1", "leaves_2", "leaves_3", "leaves_4", "leaves_5", "leaves_6", "leaves_7")) +
        card("never", list("set-no", "never_1", "never_2", "never_3", "never_4")) +
        card("where", words("where_1", "where_2")) +
        card("how_long", words("how_long_1", "how_long_2")) +
        card("ip", words("ip_1")) +
        SettingsRows.section(t("check"), listOf(SettingsRows.link(CommunityLinks.TEXT, "", t("check_text"), "", out = true), SettingsRows.link(CommunityLinks.DATABASE, "", t("check_database"), "", out = true))) +
        """<p><a class="button secondary" href="/settings/plugins">${h(env.text("plugins24_title"))}</a></p>"""
}

/** Removing the plugin while reports are in the database: what happens to them is asked first. */
private fun Web.removePage(r: Web.Req) {
    val store = ServerPlugins.store(env)
    if (store.get(Community.ID) == null) return redirect(r.ex, "/settings/plugins")
    if (r.method == "POST") {
        val left = if (r.form["reports"] == "1") runBlocking { community.deleteAll() } else 0
        if (left > 0) return redirect(r.ex, "$COMMUNITY/what?done=partial")
        store.remove(Community.ID)
        return redirect(r.ex, ServerPlugins.say(env, true, tx("web_removed_with_everything_it_kept")))
    }
    val n = community.sent().size
    send(r.ex, 200, page(tx("web_trackhop_community"), """<form method="post" action="$COMMUNITY/remove" class="card">${
        if (n == 0) "" else """<label class="check"><input type="checkbox" name="reports" value="1" checked> ${h(t("remove_sent", n))}</label><p class="muted">${h(t("remove_keep"))}</p>"""
    }<p><button>${h(env.text("remove"))}</button> <a class="button secondary" href="/settings/plugins">${h(env.text("cancel"))}</a></p></form>"""))
}

/** Its card on the plugins page: installed, or to add. Empty while this build does not offer it. */
internal fun Web.communityCard(snapshot: com.xlollx.songport.plugins.PluginCatalog.Snapshot): String {
    val installed = ServerPlugins.store(env).get(Community.ID)
    val alone = ServerCommunity.alone(env)
    if (!Community.offered || installed == null && !alone || installed == null && PluginInstaller(ServerPlugins.policy(this)).community(snapshot) == null) return ""
    val state = when { installed == null -> null; !alone -> sharedReason(); installed.delisted -> tx("web_taken_out_of_the_list_off"); else -> null }
    val name = tx("web_trackhop_community")
    val back = "/settings/plugins"
    return SettingsRows.section(name, listOf(
        when {
            installed == null -> SettingsRows.button(back, "extension", env.text("plugins24_add"), "", mapOf("action" to "find", "address" to Community.ID))
            state != null && (installed.delisted || !alone) -> """<div class="set set-r">${SettingsRows.face("extension", name, state)}</div>"""
            else -> SettingsRows.switch("community", "extension", name, "", "toggle", "on", installed.enabled, mapOf("id" to Community.ID), to = back)
        },
        if (community.active) SettingsRows.link(COMMUNITY, "bug_report", t("report"), "") else "",
        SettingsRows.link("$COMMUNITY/what", "forum", t("what"), if (installed != null) t("already_sent") else ""),
        if (installed == null) "" else """<a class="set set-r set-rm" href="$COMMUNITY/remove">${SettingsRows.face("", env.text("remove"), "")}</a>""",
    ), 3, t("official") + " · " + t("desc"))
}

/** The consent: what adding it does and does not do. Allowing it sends nothing. */
internal fun Web.communityConsent(back: String, token: String): String = """${shade(back)}<div class="card ask"><h3>${h(t("sheet_title"))}</h3><p class="muted">${h(t("sheet_by"))}</p>
<p><b>${h(t("can"))}</b></p><ul class="set-yes"><li>${h(t("can_1"))}</li><li>${h(t("can_2"))}</li></ul>
<p><b>${h(t("cannot"))}</b></p><ul class="set-no"><li>${h(t("cannot_1"))}</li><li>${h(t("cannot_2"))}</li><li>${h(t("cannot_3"))}</li></ul>
<p>${h(t("sheet_where"))} <a href="$COMMUNITY/what">${h(t("what"))}</a></p>
<form method="post" action="$back"><input type="hidden" name="action" value="allow"><input type="hidden" name="token" value="${h(token)}"><input type="hidden" name="cap" value="report">
<p class="two-b"><button>${h(env.text("plugins24_add"))}</button> <a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p></form></div>"""

/** "Report a problem" where something went wrong (the log's page, a sync whose last run failed): only once the plugin is added. */
internal fun Web.communityButton(job: String? = null): String =
    if (!Community.offered || !env.may(Permissions.ADMIN) || !community.active) "" else """<a class="button${if (job == null) "" else " secondary"}" href="$COMMUNITY${job?.let { "?job=${q(it)}" } ?: ""}">${h(t("report"))}</a>"""

// ---------------------------------------------------------------------------------------- API

private fun Web.sentJson(s: SentReport, whole: Boolean = false) = buildJsonObject {
    put("code", s.shown)
    put("sentAt", s.sentAt)
    put("expires", s.expires)
    put("identical", s.identical)
    put("gone", s.gone)
    put("pending", s.pending)
    put("answer", s.answer?.let { a ->
        buildJsonObject {
            put("state", a.state.key.ifEmpty { "newer" }); put("text", stateText(a)); put("question", questionText(a)?.let(::JsonPrimitive) ?: JsonNull)
            put("fixedIn", a.fixedIn); put("on", a.on)
        }
    } ?: JsonNull)
    if (whole) { put("text", s.text); put("note", s.note) }
}

private fun code(text: String) = text.trim().uppercase().replace("-", "")

/** /community: GET what was sent; POST draft (the text, and a token for it) and send; GET and DELETE /community/{code}. */
internal fun Web.apiCommunity(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "community" || rest.size > 2 || !Community.offered) return false
    if (!env.may(Permissions.ADMIN)) return true.also { error(403, "The log is the admin's.") }
    when {
        rest.size == 1 && method == "GET" -> json(200, buildJsonObject {
            put("added", ServerPlugins.store(env).get(Community.ID) != null)
            put("active", community.active)
            put("open", community.open)
            if (!ServerCommunity.alone(env)) put("refused", sharedReason())
            put("sent", buildJsonArray { community.sent().forEach { add(sentJson(it)) } })
        })
        rest.size == 2 && method == "POST" && rest[1] in setOf("draft", "send") && !ServerCommunity.alone(env) -> error(403, sharedReason())
        rest.size == 2 && method == "POST" && rest[1] in setOf("draft", "send") && !community.active -> error(409, "Trackhop Community is not added here, or it is off: POST /plugins/find with \"${Community.ID}\".")
        rest.size == 2 && method == "POST" && rest[1] in setOf("draft", "send") && community.dayFull -> error(429, t("day_full").removeSuffix(":"))
        rest.size == 2 && method == "POST" && rest[1] == "draft" -> {
            if (!community.open) runBlocking { community.refreshStatus() }
            if (!community.open) return true.also { error(503, t("unavailable_desc").removeSuffix(":")) }
            val b = body() ?: JsonObject(emptyMap())
            val job = b.text("sync")?.let { env.store.job(it)?.id ?: return true.also { error(404, "No sync with this id.") } }
            val about = b.text("about")?.let { community.report(code(it))?.takeIf { !it.pending }?.code ?: return true.also { error(404, "No report with this code.") } }
            val (token, built) = ServerCommunity.build(this, ReportText.Choice(b.flag("names") != true, b.flag("log") != false, job, about))
            json(200, buildJsonObject {
                put("token", token); put("text", built.text); put("sha256", built.sha256); put("lines", built.lines); put("build", built.build); put("app", built.app)
                put("lookAt", buildJsonArray { built.points.forEach { add(built.text.substring(it)) } })
            })
        }
        rest.size == 2 && method == "POST" && rest[1] == "send" -> {
            val b = body()
            val built = ServerCommunity.take(env, b?.text("token").orEmpty()) ?: return true.also { error(404, t("text_expired")) }
            // Whoever sends has the text: its fingerprint is the word for "I have shown this".
            if (b?.text("sha256") != built.sha256) return true.also { error(409, "\"sha256\" is the SHA-256 of the text that was shown: ask for the text again.") }
            when (val s = runBlocking { community.send(built, b.text("note")?.let(ReportText::note)) }) {
                is Community.Sent.Ok -> json(201, sentJson(s.report))
                Community.Sent.Busy, Community.Sent.DayFull -> error(429, t(outcome(s)).removeSuffix(":"))
                Community.Sent.Refused -> error(422, t(outcome(s)).removeSuffix(":"))
                is Community.Sent.Unknown -> error(502, "${t(outcome(s))} ${s.report.shown}: GET, DELETE /community/${s.report.shown} (trackhop community show, delete)")
                else -> error(503, t(outcome(s)).removeSuffix(":"))
            }
        }
        rest.size == 2 && method == "GET" -> {
            val read = runBlocking { community.answer(code(rest[1])) } ?: return true.also { error(404, "No report with this code.") }
            json(200, buildJsonObject { sentJson(read.report, whole = true).forEach { (k, v) -> put(k, v) }; put("fresh", read.fresh); if (read.report.pending) put("message", pendingText(read, asked = true)) })
        }
        rest.size == 2 && method == "DELETE" -> {
            if (community.report(code(rest[1])) == null) return true.also { error(404, "No report with this code.") }
            when (val d = runBlocking { community.delete(code(rest[1])) }) {
                Community.Deleted.DONE, Community.Deleted.GONE, Community.Deleted.NEVER_ARRIVED -> json(200, buildJsonObject { put("deleted", d == Community.Deleted.DONE); put("message", t(deletion(d))) })
                Community.Deleted.NOT_YET -> error(409, t(deletion(d)))
                else -> error(503, t(deletion(d)))
            }
        }
        else -> error(405, "GET /community, /community/{code}; POST /community/draft, /community/send; DELETE /community/{code}.")
    }
    return true
}

/** Before DELETE /plugins/org.trackhop.community: what to do with the reports is said by [reports] ("delete" or "leave"). Null: go on. */
internal fun Web.communityRemoval(reports: String?): Pair<Int, String>? {
    val n = community.sent().size
    if (n == 0 || reports == "leave") return null
    if (reports != "delete") return 409 to "Reports sent from here are still in the database ($n): add ?reports=delete to delete them too, or ?reports=leave (they delete themselves on their date, and nobody can delete them earlier)."
    val left = runBlocking { community.deleteAll() }
    return if (left == 0) null else 503 to t("remove_partial", left)
}

/** Their lines in the API's description (ApiDocs): none while the plugin is not offered. */
internal val COMMUNITY_CALLS: List<ApiDocs.Call> get() = if (Community.offered) ALL_COMMUNITY_CALLS else emptyList()

private val ALL_COMMUNITY_CALLS = listOf(
    ApiDocs.Call("GET", "/community", "Settings", "The plugin Trackhop Community: added, active, open (whether its database takes reports now) and the reports sent from here with the developer's last read answer. Admin only on a shared server."),
    ApiDocs.Call("POST", "/community/draft", "Settings", "The exact text of a problem report, for you to read: text, its sha256, lookAt (what may be a name or a number) and a token valid 15 minutes. Sends nothing. Refused on a server several people use (403): the log is about all of them; and once 5 reports left from here in a day (429). names: true leaves the playlists' names in; log: false leaves the log out.", body = "{\"names\"?, \"log\"?, \"sync\"?: \"<sync id>\", \"about\"?: \"<code>\"}"),
    ApiDocs.Call("POST", "/community/send", "Settings", "Send the text of token to Trackhop's developer, once. sha256 is that of the text you read. note goes as \"Note: \" and what you wrote. Answers with the report's code and the day it deletes itself; 502 when no answer came: the message then has the name (U…) to look for it or withdraw it with.", body = "{\"token\", \"sha256\", \"note\"?}"),
    ApiDocs.Call("GET", "/community/{code}", "Settings", "One report sent from here: its text, and the developer's answer, asked of the database at most once every 6 hours (fresh: false when it could not be). One with pending: true is looked for at every call; once found it comes back with its real code. It needs full access, though it is a GET."),
    ApiDocs.Call("DELETE", "/community/{code}", "Settings", "Delete a report from the database, at once. 409: one with pending: true is not there now, but may still arrive in the next minutes."),
)

// ---------------------------------------------------------------------------------------- CLI

/** `trackhop community`: the same function in a terminal. The whole text is printed and the yes is typed there: a script cannot say it. */
internal class CliCommunity(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> get() = if (Community.offered) ALL else emptyList()
        val flags: Set<String> get() = if (Community.offered) setOf("no-log") else emptySet()

        /** The terminal: asks a question and reads a line. Null without one. */
        @Volatile internal var terminal: () -> ((String) -> String?)? = { System.console()?.let { t -> { q: String -> t.readLine("%s", q) } } }

        private val ALL = listOf(
            Cli.Cmd("community", "Settings", listOf("community", "community report [<sync>] [--names] [--no-log]", "community show <code>", "community delete <code>"),
                "Trackhop Community: report a problem to the developer, read the answer, delete it",
                "report prints the exact text that would leave, asks for a note, and sends it only when you type yes.\n" +
                    "--names leaves your playlists' names in it, --no-log leaves the log out. It needs a terminal: a\n" +
                    "script cannot approve for you. show reads the developer's answer; delete takes the report out of\n" +
                    "the database at once. To add the plugin: trackhop plugins add ${Community.ID}", listOf("report", "show", "delete")),
        )
    }

    private fun s(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    fun run(command: String, p: List<String>, o: Cli.Opts): Int? {
        if (command != "community" || !Community.offered) return null
        val out = c.out
        fun code() = java.net.URLEncoder.encode(p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: throw Cli.Failure(2, "usage: trackhop community ${p[0]} <code>"), Charsets.UTF_8)
        fun answer(r: JsonObject) = (r["answer"] as? JsonObject)?.let { a -> listOfNotNull(s(a, "text"), s(a, "question")?.takeIf { it != s(a, "text") }).joinToString(": ") } ?: if (s(r, "pending") == "true") Texts.t(if (s(r, "gone") == "true") "community_not_arrived" else "community_pending") else if (s(r, "gone") == "true") "no longer in the database" else "no answer yet"
        val r: JsonElement = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("community").also { e ->
                if (c.asJson) return@also
                val r = e.jsonObject
                if (s(r, "refused") != null) out.println(s(r, "refused"))
                else if (s(r, "added") != "true") out.println("Not added: trackhop plugins add ${Community.ID}")
                else if (s(r, "active") != "true") out.println("Off: trackhop plugins on ${Community.ID}")
                val sent = r["sent"]!!.jsonArray.map { it.jsonObject }
                if (sent.isEmpty()) out.println("No report sent.")
                sent.forEach { out.println("${s(it, "code")}  sent ${Html.date(s(it, "sentAt")!!.toLong())}, ${if (s(it, "pending") == "true") "" else "deletes itself on ${s(it, "expires")}  "}${answer(it)}") }
            }
            "report" -> {
                val ask = terminal() ?: throw Cli.Failure(2, "A report is read and approved on a terminal (with Docker: docker exec -it): a script cannot send one.")
                val sync = p.drop(1).joinToString(" ").takeIf { it.isNotBlank() }?.let { s(c.sync(it), "id") }
                val draft = c.api.post("community/draft", buildJsonObject { put("names", o.has("names")); put("log", !o.has("no-log")); sync?.let { put("sync", it) } }).jsonObject
                val text = s(draft, "text")!!
                // Checked here too: what is printed is what the fingerprint is of.
                val sha = ReportText.sha256(text)
                out.println("--- the text that is sent, all of it ---")
                out.println(text)
                out.println("--- end (${s(draft, "lines")} lines) ---")
                out.println(Texts.t("community_warning"))
                (draft["lookAt"] as? kotlinx.serialization.json.JsonArray)?.takeIf { it.isNotEmpty() }?.let { l -> out.println(Texts.t("community_points", l.size) + "\n" + l.joinToString("\n") { "  " + (it as JsonPrimitive).content }) }
                val note = ask("What happened? (optional, one line) ")
                ReportText.noteSent(note)?.let { out.println("--- your note, as it is sent ---\n$it") }
                if (ask("Send this text to Trackhop's developer? Type yes: ")?.trim()?.lowercase() != "yes") { out.println("Nothing was sent."); return 1 }
                c.api.post("community/send", buildJsonObject { put("token", s(draft, "token")); put("sha256", sha); note?.let { put("note", it) } }).also {
                    if (!c.asJson) {
                        out.println("Sent. Its code: ${s(it.jsonObject, "code")}. It deletes itself on ${s(it.jsonObject, "expires")}.")
                        if (s(it.jsonObject, "identical") != "true") out.println(Texts.t("community_not_identical"))
                        out.println("The answer: trackhop community show ${s(it.jsonObject, "code")}")
                    }
                }
            }
            "show" -> c.api.get("community/${code()}").also { e ->
                if (c.asJson) return@also
                val r = e.jsonObject
                out.println("${s(r, "code")}, sent ${Html.date(s(r, "sentAt")!!.toLong())}" + if (s(r, "pending") == "true") "" else ", deletes itself on ${s(r, "expires")}")
                out.println(s(r, "message") ?: answer(r) + if (s(r, "fresh") != "true") " (it could not be checked now)" else "")
                out.println(Texts.t("community_answer_safety"))
                out.println("--- the text you sent ---\n${s(r, "text")}")
                s(r, "note")?.let { out.println("--- your note ---\n$it") }
            }
            "delete", "rm" -> c.api.send("DELETE", "community/${code()}").also { if (!c.asJson) out.println(s(it.jsonObject, "message")) }
            else -> throw Cli.Failure(2, "usage: trackhop community [report|show|delete]")
        }
        if (c.asJson) out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), r))
        return 0
    }
}
