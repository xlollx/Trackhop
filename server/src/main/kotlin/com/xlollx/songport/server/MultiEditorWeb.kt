package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayKind
import com.xlollx.songport.shared.NwayPlaces
import com.xlollx.songport.shared.SharedGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

/**
 * The form of a multi sync, new or being changed, as the app's editor (ui/NwayEditor.kt): its playlists in groups by what
 * happens to them, one row each, "Add a playlist", and a row's own page with the one question about it; then the options.
 * A playlist is chosen on a page of its own ([multiPick]), as a classic sync's is, and what was typed goes there and back.
 * On a wide window a new one keeps the list of services to tick. Both are one form: the ticks are its fields.
 */

private const val ITEM = "item"
private const val DROP = "drop"
private const val ADD = "add"
private const val START = "start"

/** The ticked playlists of [typed], each by its field's name ("spotify", "spotify#2"), without the one just taken out. */
private fun NewSyncForm.dropped(): NewSyncForm = this[DROP].let { k -> if (k.isEmpty()) this else NewSyncForm(fields.filter { (n, v) -> n != DROP && !(n == "target" && v == k) && n != "pl.$k" && n != "way.$k" }) }

/** A list read, or what went wrong. All at once: a service that is slow does not hold the others back. */
private fun Web.readAll(list: List<MusicProvider>, read: suspend (MusicProvider) -> List<Playlist>): Map<String, Result<List<Playlist>>> =
    runBlocking { list.map { p -> async(Dispatchers.IO) { p.id to runCatching { read(p) } } }.awaitAll() }.toMap()

/** What a ticked playlist does: as its form says, else what its kind of multi sync starts with. */
private fun Web.wayNow(typed: NewSyncForm, key: String, equal: Boolean): NwayEdit.Mode =
    wayOf(typed["way.$key"]) ?: if (equal && Providers.byId(NewSyncForm.serviceOf(key))?.let { NwayEdit.Mode.TWO_WAY in waysOf(it) } == true) NwayEdit.Mode.TWO_WAY else NwayEdit.Mode.KEEP

/** A row of the phone's form: a playlist's service, its name, and what it does or how long it is; it leads to [to] with [name]=[value]. */
private fun Web.itemRow(service: String, title: String, about: String, to: String, name: String, value: String, more: Boolean): String =
    """<button class="irow" formaction="$to" formmethod="get" formnovalidate name="$name" value="${h(value)}">${logo(service, 40)}<span><b>${h(title)}</b><small>${h(about)}</small></span>${if (more) PhoneLook.icon("more") else """<i class="open" aria-hidden="true"></i>"""}</button>"""

private fun addRow(to: String, name: String, value: String, text: String, icon: String = "list-add"): String =
    """<button class="irow" formaction="$to" formmethod="get" formnovalidate name="$name" value="$value"><span class="mk-s">${PhoneLook.icon(icon)}</span><span><b>${h(text)}</b></span></button>"""

/** What the first sync of equals does, its first words in bold as in the app. */
private fun Web.firstNote(): String = h(env.text("nway_first_note", "\u0001")).replace("\u0001", "<b>${h(env.text("nway_first_time"))}</b>")

/** The playlists of a new multi sync as a phone shows them. */
private fun Web.phoneItems(typed: NewSyncForm, src: MusicProvider?, equal: Boolean): String {
    val pick = "/multi/new/pick"
    fun row(key: String): String {
        val p = Providers.byId(NewSyncForm.serviceOf(key)) ?: return ""
        val id = typed["pl.$key"]
        val known = shelf.find(p.id, id)
        val way = wayNow(typed, key, equal)
        val tracks = tracksSaid(known?.trackCount ?: -1)
        return itemRow(p.id, if (id.isEmpty()) env.text("nway_new_playlist") else playlistSaid(id, known?.name ?: id), listOf(p.label(env), if (way == NwayEdit.Mode.TWO_WAY) tracks else wayName(way)).filter { it.isNotEmpty() }.joinToString(" · "), "/multi/new/item", ITEM, key, more = true)
    }
    val add = addRow(pick, "pick", ADD, env.text("nway_add"))
    fun block(title: String, rows: String, count: Int = -1, edge: Boolean = false) = """<section class="card nway-block${if (edge) " edge" else ""}"><h3>${h(env.text(title))}${if (count >= 0) """ <span class="badge">$count</span>""" else ""}</h3>$rows</section>"""
    val down = """<div class="nway-down" aria-hidden="true">↓</div>"""
    if (!equal) {
        val known = src?.let { shelf.find(it.id, typed["srcPlaylist"]) }
        val start = if (src == null || typed["srcPlaylist"].isEmpty()) addRow(pick, "pick", START, env.text("nway_choose_start"), "list") else
            itemRow(src.id, playlistSaid(typed["srcPlaylist"], known?.name ?: typed["srcPlaylist"]), whereSaid(src, known?.trackCount ?: -1), pick, "pick", START, more = false)
        return block("nway_starts_here", start) + down + block("nway_receive", typed.targets.joinToString("") { row(it) } + add)
    }
    val (up, rest) = typed.targets.partition { wayNow(typed, it, equal = true) == NwayEdit.Mode.TWO_WAY }
    return block("nway_update_each_other", up.joinToString("") { row(it) } + add, up.size, edge = true) + (if (rest.isEmpty()) "" else down + block("nway_only_receive", rest.joinToString("") { row(it) }, rest.size))
}

/**
 * "Multi sync" of the New sync form, with the app's choice at the top. "Copy from one": the service
 * it starts from first, then its playlist and those that receive. "Keep them equal": the playlists at once.
 */
internal fun Web.multiNew(r: Web.Req) {
    val body = StringBuilder(notice(r))
    val writable = writableServices()
    val sent = typedIn(r).dropped()
    val equal = sent.multi == NewSyncForm.Kind.EQUAL
    val typed = sent.arrived(sent.multi, writable.map { it.id }.toSet())
    val all = givingServices()
    val title = env.text("nway_editor_new")
    if (all.isEmpty()) return send(r.ex, 200, page(title, body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""").toString()))
    val src = if (equal || !typed.chosen("src")) null else Providers.byId(typed["src"])?.takeIf { it in all }
    val first = !equal && src == null
    if (first) {
        // What else was typed waits for the start to be chosen; the destination that was only shown stays that. A phone has the whole form below.
        val rest = listOf(typed.query("src", "srcPlaylist", NewSyncForm.OPEN), if (typed["dst"].isNotEmpty() && !typed.chosen("dst")) "${NewSyncForm.OPEN}=dst" else "").filter { it.isNotEmpty() }
        body.append("""<div class="wd">""").append(newSyncKinds("one", link = typed)).append(startServices(all, h("/multi/new?" + rest.joinToString("") { "$it&" } + "src="))).append("</div>")
    }
    val age = if (r.query[NewSyncForm.KEPT] == "1") PlaylistShelf.KEEP else 0
    val sb = StringBuilder("""<form method="post" action="/multi">${NewSyncForm.ENTER}${newSyncKinds(if (equal) "equal" else "one")}""")
    val own = setOf("target", "kind", "synologyAck", "name", "every", "at", "day", "scheduleId", "color", "customColor", "tagged", "tags", ITEM, "pick") + if (equal) emptySet() else setOf("src", "srcPlaylist")
    sb.append(typed.hidden { it in own || NewSyncForm.isService(it) })
    if (equal) sb.append("""<input type="hidden" name="kind" value="equal">""")
    fun chosenToo(lists: List<Playlist>, id: String) = if (id.isEmpty() || lists.any { it.id == id }) "" else """<option value="${h(id)}" selected>${h(id)}</option>"""
    if (first) {
        // No list is read before there is a start; the ticked ones travel as they are.
        sb.append(typed.fields.filter { it.first == "target" || NewSyncForm.isService(it.first) }.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" })
        sb.append(phoneItems(typed, null, equal = false))
    } else {
        sb.append("""<div class="ph">${phoneItems(typed, src, equal)}</div><div class="wd">""")
        if (src != null) {
            val srcLists = runCatching { runBlocking { givingLists(src, age) } }
            srcLists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(src.label(env))}: ${h(it.message)}</div>""") }
            val lists = srcLists.getOrDefault(emptyList())
            sb.append("""<input type="hidden" name="src" value="${h(src.id)}"><section class="card nway-block"><h3>${h(env.text("nway_starts_here"))}</h3><div class="who">${logo(src.id, 32)}<b>${h(src.label(env))}</b></div>
<label for="nway-start">${h(env.text("nway_choose_start"))}</label><select id="nway-start" name="srcPlaylist" data-find><option value=""${if (typed["srcPlaylist"].isEmpty()) " selected" else ""}>${th("editor_choose_playlist")}</option>${chosenToo(lists, typed["srcPlaylist"])}${lists.joinToString("") { p ->
                """<option value="${h(p.id)}"${if (p.id == typed["srcPlaylist"]) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>"""
            }}</select></section><div class="nway-down" aria-hidden="true">↓</div>""")
        }
        // Each service with its playlist and its question, folded until it is ticked where the browser can. The ticked ones first, in their order.
        val ticked = typed.targets
        val spots = NwayPlaces.of(env, writable)
        val read = readAll(spots.map { it.provider }) { offeredLists(it, if (it.id == src?.id) PlaylistShelf.CHOOSING else age) }
        fun one(p: MusicProvider, key: String, start: NwayEdit.Mode): String {
            val lists = read[p.id]?.getOrNull() ?: return """<p class="err">${h(p.label(env))}: ${h(read[p.id]?.exceptionOrNull()?.message)}</p>""" +
                // What was chosen there before it stopped answering is still sent.
                if (key in ticked) listOf("target" to key, "pl.$key" to typed["pl.$key"], "way.$key" to typed["way.$key"]).joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" } else ""
            val k = h(key)
            val chosen = typed["pl.$key"]
            return """<div class="nway-row nway-tick"><label class="check"><input type="checkbox" name="target" value="$k"${if (key in ticked) " checked" else ""}> ${logo(p.id, 28)} <b>${h(p.label(env))}</b></label><div class="nway-more">
<label>${th("editor_playlist")}</label><select name="pl.$k" data-find aria-label="${th("web_playlist", h(p.label(env)))}">${if (p.canCreatePlaylists) """<option value="">${h(env.text("nway_new_playlist"))}</option>""" else ""}${chosenToo(lists, chosen)}${lists.joinToString("") { pl -> """<option value="${h(pl.id)}"${if (pl.id == chosen) " selected" else ""}>${h(pl.name)}</option>""" }}</select>
${answers(p.id, null, wayOf(typed["way.$key"]) ?: start, "way.$k")}${synologyField(p, optional = true)}</div></div>"""
        }
        fun services(list: List<MusicProvider>, start: NwayEdit.Mode) = list.flatMap { p -> listOf(p.id) + ticked.filter { it != p.id && NewSyncForm.serviceOf(it) == p.id } }
            .sortedBy { key -> ticked.indexOf(key).let { if (it < 0) ticked.size else it } }.joinToString("") { key -> one(Providers.byId(NewSyncForm.serviceOf(key))!!, key, start) }
        if (equal) {
            val (can, receive) = spots.partition { it.place == NwayPlaces.Place.EQUAL }
            sb.append("""<section class="card nway-block edge"><h3>${h(env.text("nway_update_each_other"))}</h3>${services(can.map { it.provider }, NwayEdit.Mode.TWO_WAY)}</section>""")
            if (receive.isNotEmpty()) sb.append("""<div class="nway-down" aria-hidden="true">↓</div><section class="card nway-block"><h3>${h(env.text("nway_only_receive"))}</h3>${services(receive.map { it.provider }, NwayEdit.Mode.KEEP)}</section>""")
        } else sb.append("""<section class="card nway-block"><h3>${h(env.text("nway_receive"))}</h3>${services(spots.map { it.provider }, NwayEdit.Mode.KEEP)}</section>""")
        sb.append("</div>")
        // On a phone the warning about a server of Synology's is on the playlist's own page; here is its answer.
        if (equal) sb.append("""<p class="card first-note">${firstNote()}</p>""")
    }
    sb.append("""<section class="card nway-block"><h3>${h(env.text("editor_step_options"))}</h3><label for="nway-name">${h(env.text("editor_name"))}</label><input type="text" id="nway-name" name="name" maxlength="${com.xlollx.songport.shared.Invite.MAX_NAME}" value="${h(typed["name"])}">
${lookFields(if (typed.map["tagged"] == "1") typedLook(typed, null) else null)}${scheduleFields(typedTiming(typed)?.let { withSavedSchedule(it, typed.map) })}</section>
<p class="pin"><button class="wd">${h(env.text("nway_create_sync"))}</button> <button class="secondary save" name="$SEE" value="1">${h(env.text("preview"))}</button> <a class="button secondary" href="${if (equal || first) "/" else "/multi/new"}">${h(env.text("cancel"))}</a></p></form>""")
    // Without a start there is nothing a wide window could do with this form: it has its own first step above.
    body.append(if (first) """<div class="ph">$sb</div>""" else sb)
    send(r.ex, 200, page(title, body.toString()))
}

/** The address a page of one playlist goes back to: the form with what was typed. */
private fun formAt(typed: NewSyncForm): String = "/multi/new?" + listOf(typed.query(), "${NewSyncForm.KEPT}=1").filter { it.isNotEmpty() }.joinToString("&")

/** GET /multi/new/pick: where the sync starts ("start"), one more playlist ("add"), or another in the place of one of them (its field's name). The service first, then its playlist. */
internal fun Web.multiPick(r: Web.Req) {
    val what = r.query["pick"] ?: ADD
    val sent = typedIn(r).without("pick", "svc", "q", "lib", "again", ITEM, NewSyncForm.KEPT, "err")
    val equal = sent.multi == NewSyncForm.Kind.EQUAL
    val start = what == START
    val typed = sent
    val here = "/multi/new/pick"
    val title = env.text(if (start) "nway_choose_start" else if (what == ADD) "nway_add" else "nway_change_playlist")
    val asked = listOf(typed.query(), "pick=${q(what)}").filter { it.isNotEmpty() }.joinToString("&")
    val offered = if (start) givingServices() else writableServices()
    val p = r.query["svc"]?.let { id -> offered.firstOrNull { it.id == id } }
    if (p == null) {
        val to = h("$here?$asked&svc=")
        return send(r.ex, 200, page(title, notice(r) + if (start) startServices(offered, to) else servicesByPlace(equal, to), back = formAt(typed)))
    }
    val lists = runCatching { runBlocking { if (start) givingLists(p, if (r.query["again"] == "1") 0 else PlaylistShelf.CHOOSING) else offeredLists(p, if (r.query["again"] == "1") 0 else PlaylistShelf.CHOOSING) } }
    val body = StringBuilder(notice(r))
    lists.exceptionOrNull()?.let { body.append(pickFailed(p, it.message, "$here?$asked&svc=${q(p.id)}&again=1")) }
    // Where it goes in the form: the start, the place of the one it replaces, or one more of its service.
    val key = if (start) "" else if (NewSyncForm.serviceOf(what) == p.id) what else generateSequence(1) { it + 1 }.map { if (it == 1) p.id else "${p.id}#$it" }.first { it !in typed.targets }
    val field = if (start) "srcPlaylist" else "pl.$key"
    val now = if (start) typed["srcPlaylist"].takeIf { typed["src"] == p.id }.orEmpty() else typed["pl.$key"].takeIf { key == what }.orEmpty()
    val next = when {
        start -> typed.without("src", "srcPlaylist", "srcLink").choosing("src").let { NewSyncForm(it.fields + ("src" to p.id)) }
        what == ADD -> NewSyncForm(typed.fields + ("target" to key))
        else -> NewSyncForm(typed.fields.map { (n, v) -> if (n == "target" && v == what) n to key else if (n == "way.$what") "way.$key" to v else n to v }.filter { it.first != "pl.$what" && it.first != field })
    }
    // Playlists already in cannot be there twice; one that can only receive among equals says so.
    val taken = typed.targets.filter { it != what && NewSyncForm.serviceOf(it) == p.id }.map { typed["pl.$it"] }.filter { it.isNotEmpty() } + listOfNotNull(typed["srcPlaylist"].takeIf { !start && !equal && typed["src"] == p.id })
    val hidden = next.hidden { it == field } + """<input type="hidden" name="pick" value="${h(what)}">"""
    val off = lists.getOrDefault(emptyList()).filter { it.id in taken }
    val new = if (start || !p.canCreatePlaylists) "" else pickRow(field, "", NEW_THUMB, typed["name"].let { if (it.isBlank()) env.text("nway_new_playlist") else env.text("nway_new_playlist_named", it) }, "", on = what == key && now.isEmpty())
    body.append(pickList(PickList(p, lists.getOrDefault(emptyList()) - off.toSet(), field, now, "/multi/new", here, hidden, r.query["q"].orEmpty(), r.query["lib"] == "1", first = new,
        last = if (off.isEmpty()) "" else """<h3 class="pl-h">${h(env.text("nway_cant_here"))}</h3>${off.joinToString("") { pickRow(field, it.id, playlistThumb(p.id, it.id, it.name), playlistSaid(it.id, it.name), env.text("nway_in_sync"), off = true) }}""",
        note = { pl -> if (!start && equal && NwayEdit.Mode.TWO_WAY in waysOf(p)) roleOf(env, p, pl).noEqual?.text(env, p.label(env)) else null },
    )))
    send(r.ex, 200, page(p.label(env), body.toString(), back = "$here?$asked"))
}

/** GET /multi/new/item: one of the playlists of the form: what happens when it changes, another in its place, or out. */
internal fun Web.multiItem(r: Web.Req) {
    val typed = typedIn(r).without("pick", ITEM, NewSyncForm.KEPT)
    val key = r.query[ITEM].orEmpty()
    val p = Providers.byId(NewSyncForm.serviceOf(key))
    if (p == null || key !in typed.targets) return redirect(r.ex, formAt(typed))
    val equal = typed.multi == NewSyncForm.Kind.EQUAL
    val id = typed["pl.$key"]
    val name = if (id.isEmpty()) env.text("nway_new_playlist") else playlistSaid(id, shelf.find(p.id, id)?.name ?: id)
    // No menu of wide windows here: the question is asked of this very playlist.
    val body = """<form method="get" action="/multi/new" class="card">${typed.hidden { it == "way.$key" }}<input type="hidden" name="${NewSyncForm.KEPT}" value="1"><div class="who">${logo(p.id, 40)}<div><b>${h(name)}</b><br><span class="muted">${h(whereSaid(p, shelf.find(p.id, id)?.trackCount ?: -1))}</span></div></div>
${answers(p.id, id.ifEmpty { null }, wayNow(typed, key, equal), "way.$key")}${synologyField(p, acked = typed["synologyAck"] == "on")}
<div class="rows-b"><button class="irow" formaction="/multi/new/pick" formnovalidate name="pick" value="${h(key)}"><span class="mk-s">${PhoneLook.icon("list")}</span><span><b>${h(env.text("nway_change_playlist"))}</b></span></button><button class="irow bad" formnovalidate name="$DROP" value="${h(key)}"><span class="mk-s">${PhoneLook.icon("bin")}</span><span><b>${h(env.text("nway_remove_target"))}</b></span></button></div>
<p class="pin"><button>${h(env.text("save"))}</button> <a class="button secondary" href="${h(formAt(typed))}">${h(env.text("cancel"))}</a></p></form>"""
    send(r.ex, 200, page(p.label(env), body, back = formAt(typed)))
}

/** GET /multi/{id}/edit: the app's editor for a multi sync there is already. A playlist's change is said and confirmed by itself; the options are saved together. */
internal fun Web.multiEditPage(r: Web.Req, group: SharedGroup) {
    val back = "/multi/${q(group.id)}"
    val members = multiMembers(group)
    val anchor = members.firstOrNull()?.down
    if (anchor == null || runner.isGroupRunning(group.id)) return redirect(r.ex, back)
    val equal = NwayKind.of(members) != NwayKind.FROM_ONE
    val on = members.flatMap { listOfNotNull(it.down, it.up) }.any { it.enabled }
    val body = notice(r) + choice(equal, "$back/choice?to=${if (equal) "one" else "equal"}") + multiBlocks(group, members, null, com.xlollx.songport.shared.NwayHistory.batches(env.store.data.reports, members)) +
        """<form method="post" action="$back/schedule"><section class="card nway-block"><h3>${h(env.text("editor_step_options"))}</h3><label for="nway-name">${h(env.text("editor_name"))}</label><input type="text" id="nway-name" name="name" maxlength="${com.xlollx.songport.shared.Invite.MAX_NAME}" value="${h(group.name)}">
${lookFields(anchor)}${scheduleFields(anchor)}
<input type="hidden" name="enabledIs" value="1"><label class="check"><input type="checkbox" name="enabled"${if (on) " checked" else ""}> <span>${th("editor_enabled")}</span></label></section>
<p class="actions"><a class="button danger" href="$back/delete">${th("web_delete_multi_sync")}</a></p>
<p class="pin"><button>${th("web_lidarr_save")}</button> <a class="button secondary" href="$back">${th("cancel")}</a></p></form>"""
    send(r.ex, 200, page(env.text("nway_editor_edit"), body))
}

/** "+ Add a playlist": the service first, then its playlist (or a new one named after the multi sync) and what it does. [instead]: in the place of that one, doing the same. */
internal fun Web.multiAddPage(r: Web.Req, group: SharedGroup, instead: NwayEdit.Item? = null) {
    val back = "/multi/${q(group.id)}"
    val path = "$back/${if (instead == null) "add" else "change"}"
    val member = instead?.let { "member=${q(it.downId.orEmpty())}&" }.orEmpty()
    val here = "$path?${member}service="
    val title = env.text(if (instead == null) "nway_add" else "nway_change_playlist")
    val equal = formOf(group).equal
    val body = StringBuilder(notice(r))
    // The one "Copy from one" starts from: any that gives its songs, and never a new one, which has none.
    val starts = instead != null && !equal && instead.mode == NwayEdit.Mode.TWO_WAY
    val giving = if (starts) givingServices() else emptyList()
    val service = r.query["service"]?.let { Providers.byId(it) }?.takeIf { it in if (starts) giving else writableServices() }
    if (service == null) {
        body.append(if (starts) startServices(giving, here) else servicesByPlace(equal, here)).append("""<p><a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    // On a phone the playlist is chosen from the list first, and then its question is asked of it.
    val chosen = r.query["playlist"]
    val age = if (r.query["again"] != "1" && (chosen != null || "q" in r.query || "lib" in r.query)) PlaylistShelf.CHOOSING else 0
    val lists = runCatching { runBlocking { if (starts) givingLists(service, age) else offeredLists(service, age) } }
    val taken = Nway.members(env.store.data.jobs, group.id).filter { it.playlist.provider == service.id }.mapNotNull { it.playlist.playlistId }.toSet()
    val fresh = service.canCreatePlaylists && !starts
    fun options(of: List<Playlist>) = of.joinToString("") { p -> """<option value="${h(p.id)}"${if (p.id == chosen) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    val (off, free) = lists.getOrDefault(emptyList()).partition { it.id in taken }
    // On a service that can be equal, the lists that can't (Liked songs it doesn't count) stand apart, each with why.
    val apart = if (starts || !equal || NwayEdit.Mode.TWO_WAY !in waysOf(service)) emptyMap() else free.mapNotNull { p -> roleOf(env, service, p).noEqual?.let { p to it.text(env, service.label(env)) } }.toMap()
    val opts = options(free.filter { it !in apart }) + if (apart.isEmpty()) "" else """<optgroup label="${h(env.text("nway_only_receive"))}">${options(apart.keys.toList())}</optgroup>"""
    val reasons = apart.entries.groupBy({ it.value }, { it.key.name }).entries.joinToString("") { (why, names) -> """<p class="muted"><b>${h(names.joinToString(", "))}</b>: ${h(why)}</p>""" }
    val hidden = if (instead == null) "" else """<input type="hidden" name="member" value="${h(instead.downId)}">"""
    val svc = """<input type="hidden" name="service" value="${h(service.id)}">$hidden"""
    val of = chosen?.takeIf { it.isNotEmpty() }?.let { id -> free.firstOrNull { it.id == id } }
    val phone = if (chosen != null && (of != null || chosen.isEmpty() && fresh)) "" else (lists.exceptionOrNull()?.let { pickFailed(service, it.message, "$here${q(service.id)}&again=1") }.orEmpty()) + pickList(PickList(
        service, free, "playlist", "", path, path, svc, r.query["q"].orEmpty(), r.query["lib"] == "1",
        first = if (fresh) pickRow("playlist", "", NEW_THUMB, env.text("nway_new_playlist_named", group.name), "") else "",
        last = if (off.isEmpty()) "" else """<h3 class="pl-h">${h(env.text("nway_cant_here"))}</h3>${off.joinToString("") { pickRow("playlist", it.id, playlistThumb(service.id, it.id, it.name), playlistSaid(it.id, it.name), env.text("nway_in_sync"), off = true) }}""",
        note = { apart[it] },
    ))
    lists.exceptionOrNull()?.let { body.append("""<div class="card err wd">${h(service.label(env))}: ${h(it.message)}</div>""") }
    if (phone.isNotEmpty()) body.append("""<div class="ph">$phone</div>""")
    val way = if (equal && NwayEdit.Mode.TWO_WAY in waysOf(service) && (of == null || of !in apart)) NwayEdit.Mode.TWO_WAY else NwayEdit.Mode.KEEP
    val shown = if (phone.isNotEmpty()) "" else """<div class="ph">${playlistField("", null, service, of?.let { playlistSaid(it.id, it.name) } ?: env.text("nway_new_playlist_named", group.name), whereSaid(service, of?.trackCount ?: -1), if (of == null) NEW_THUMB else playlistThumb(service.id, of.id, of.name))}</div>"""
    body.append("""<form method="post" action="$path" class="card${if (phone.isEmpty()) "" else " wd"}">$svc
<div class="who${if (shown.isEmpty()) "" else " wd"}">${logo(service.id, 32)}<b>${h(service.label(env))}</b></div>$shown
<div class="wd"><label for="nway-playlist">${th("editor_playlist")}</label><select id="nway-playlist" name="playlist" data-find>${if (fresh) """<option value="">${h(env.text("nway_new_playlist_named", group.name))}</option>""" else ""}$opts</select>$reasons</div>
${if (instead == null) answers(service.id, of?.id, way) else ""}
${if (instead == null && equal) """<p class="muted">${firstNote()}</p>""" else ""}
${if (starts) "" else synologyField(service)}
<p class="pin"><button>${h(env.text(if (instead == null) "nway_add" else "save"))}</button> <a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p></form>""")
    send(r.ex, 200, page(title, body.toString(), back = if (chosen != null) "$here${q(service.id)}" else "$path${member.trimEnd('&').let { if (it.isEmpty()) "" else "?$it" }}"))
}
