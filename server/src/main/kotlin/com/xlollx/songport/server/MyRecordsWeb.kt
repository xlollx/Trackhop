package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The most records one removal takes off a list. */
private const val MAX_REMOVE = 100

private class BadCall(message: String) : Exception(message)

private fun itemJson(i: Discogs.Item) = buildJsonObject {
    put("release", i.id); put("title", i.title); put("artist", i.artist)
    put("year", i.year?.let { JsonPrimitive(it) } ?: JsonNull); put("formats", JsonArray(i.formats.map { JsonPrimitive(it) }))
    put("url", i.url); put("thumb", i.thumb)
    if (i.instance > 0) { put("instance", i.instance); put("folder", i.folder) }
}

/** A copy or wanted record named by a form's or the API's numbers: "release:instance:folder" (the last two for a collection's). */
private fun pickOf(s: String): Discogs.Item? {
    val p = s.split(':')
    val release = p.getOrNull(0)?.toLongOrNull() ?: return null
    return Discogs.Item(release, "Discogs #$release", "", instance = p.getOrNull(1)?.toLongOrNull() ?: 0, folder = p.getOrNull(2)?.toLongOrNull() ?: 0)
}

/**
 * My records (the app's MyRecordsPage, [Discogs]): your Discogs collection, with what it is worth,
 * and your wantlist, with the copies for sale, read with your own Discogs token. The collection's
 * songs can become a playlist.
 */
private fun discogsLink(i: Discogs.Item, extra: String = "") = """<li><a href="${h(i.url)}" target="_blank" rel="noopener">${h(i.title)}</a> <span class="muted">· ${h(i.artist)}${i.year?.let { " · $it" } ?: ""}${if (i.formats.isNotEmpty()) " · ${h(i.formats.joinToString(", "))}" else ""}$extra</span></li>"""

internal fun Web.myRecordsPage(r: Web.Req) {
    val back = "/tools/myrecords"
    val wants = (if (r.method == "POST") r.form else r.query)["kind"] == "wantlist"
    val here = if (wants) "$back?kind=wantlist" else back
    if (Records.token(env) == null) {
        return send(r.ex, 200, page("My records", """<div class="card"><p>Your Discogs collection and wantlist, read with your own Discogs token.</p><p><a href="/settings#discogs">Add your Discogs token</a> (Discogs › Settings › Developers › Generate new token).</p></div>"""))
    }
    if (r.method == "POST" && r.form["action"] in setOf("add", "bought", "remove-ask", "remove")) return myRecordsWrite(r, here, wants)
    if (r.method == "POST") {
        val currency = Records.currencyFor()
        val title = if (r.form["action"] == "playlist") "My records as a playlist" else "Reading Discogs"
        val task = Tasks.startOnce(title, here, { env.log("discogs", it) }, env.owner, env.marks) { t ->
            if (r.form["action"] == "playlist") {
                val tracks = Discogs.collectionTracks(env) { d, n -> t.progress = "Record $d of $n" }
                val id = LocalFilesProvider.importTracks(env, "My records", tracks)
                """<div class="card ok">${tracks.size} songs of your records saved as the File playlist <b>${h(id)}</b>. <a href="/syncs/new?src=csv&amp;srcPlaylist=${q(id)}">Send it to a service</a></div>"""
            } else {
                if (wants) Discogs.wantlist(env, currency, env.store.data.settings.discogsWantAlerts.keys, refresh = true) { d, n -> t.progress = "Page $d of $n" }
                else Discogs.collection(env, refresh = true) { d, n -> t.progress = "Page $d of $n" }
                """<div class="card ok">Read. <a href="${h(here)}">See them</a></div>"""
            }
        } ?: return redirect(r.ex, "$here${if ('?' in here) "&" else "?"}err=${q("Already reading.")}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    // Find a record to add (artist and title, or a barcode).
    val find = r.query["find"]?.trim().orEmpty()
    body.append("""<form method="get" action="${h(back)}" class="card"><label>Find a record on Discogs <input name="find" value="${h(find)}" placeholder="Artist and title, or the barcode"></label> <button>Search</button>${if (wants) """<input type="hidden" name="kind" value="wantlist">""" else ""}</form>""")
    if (find.isNotEmpty()) {
        val found = runCatching { runBlocking { Discogs.search(env, find) } }
        found.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message ?: "Error")}</div>""") }
        found.getOrNull()?.let { list ->
            if (list.isEmpty()) body.append("""<div class="card"><p class="muted">Discogs found nothing for this.</p></div>""")
            else body.append("""<div class="card"><ul>${list.joinToString("") { i ->
                discogsLink(i, " " + Html.postButton(back, "Add to wantlist", "secondary", mapOf("action" to "add", "kind" to "wantlist", "release" to i.id.toString())) +
                    Html.postButton(back, "Add to collection", "secondary", mapOf("action" to "add", "kind" to "collection", "release" to i.id.toString())))
            }}</ul></div>""")
        }
    }
    fun chip(text: String, on: Boolean, href: String) = """<a class="chip${if (on) " on" else ""}" href="$href"${if (on) " aria-current=\"true\"" else ""}>$text</a>"""
    val c = Discogs.keptCollection(env)
    val w = Discogs.keptWantlist(env)
    body.append("""<p class="chips">${chip("Collection${c?.let { " (${it.items.size})" } ?: ""}", !wants, back)}${chip("Wantlist${w?.let { " (${it.items.size})" } ?: ""}", wants, "$back?kind=wantlist")}</p>""")
    val refresh = Html.postButton(back, if ((if (wants) w else c) == null) "Read it from Discogs" else "Read it again", "secondary", if (wants) mapOf("kind" to "wantlist") else emptyMap())
    if (!wants) {
        if (c == null) body.append("""<div class="card"><p>Your Discogs collection, with what it is worth.</p>$refresh</div>""")
        else {
            body.append("""<div class="card"><p><b>${h(c.user)}</b>: ${c.items.size} records${c.value?.let { v -> " · worth ${h(v.minimum)} to ${h(v.maximum)} (median ${h(v.median)})" } ?: ""}. <span class="muted">Read ${Html.date(c.at)}.</span></p>
<div class="actions">$refresh ${Html.postButton(back, "Make a playlist of their songs", "secondary", mapOf("action" to "playlist"))}</div>
<form method="post" action="${h(back)}"><input type="hidden" name="action" value="remove-ask"><ul>${c.items.take(500).joinToString("") { i ->
                """<li><label><input type="checkbox" name="pick" value="${i.id}:${i.instance}:${i.folder}"${if (i.instance > 0) "" else " disabled"}> <a href="${h(i.url)}" target="_blank" rel="noopener">${h(i.title)}</a></label> <span class="muted">· ${h(i.artist)}${i.year?.let { " · $it" } ?: ""}</span></li>"""
            }}</ul><p><button class="secondary">Remove the ticked from my collection…</button> <span class="muted">You are asked first; only the ticked copies come off.</span></p></form></div>""")
        }
    } else {
        if (w == null) body.append("""<div class="card"><p>Your Discogs wantlist, with the copies for sale.</p>$refresh</div>""")
        else body.append("""<div class="card"><p><b>${h(w.user)}</b>: ${w.items.size} wanted. <span class="muted">Read ${Html.date(w.at)}.</span></p>$refresh
<form method="post" action="${h(back)}"><input type="hidden" name="action" value="remove-ask"><input type="hidden" name="kind" value="wantlist"><ul>${w.items.take(500).joinToString("") { i ->
            val market = w.markets[i.id.toString()]?.let { m -> " · ${m.forSale} for sale" + (m.lowest?.let { p -> " from ${"%.2f".format(p)} ${h(m.currency.orEmpty())}" } ?: "") } ?: ""
            """<li><label><input type="checkbox" name="pick" value="${i.id}"> <a href="${h(i.url)}" target="_blank" rel="noopener">${h(i.title)}</a></label> <span class="muted">· ${h(i.artist)}${i.year?.let { " · $it" } ?: ""}$market</span></li>"""
        }}</ul><p><button class="secondary">Remove the ticked from my wantlist…</button> <span class="muted">You are asked first.</span></p></form>
<p class="muted">Bought one? ${w.items.take(500).joinToString(" ") { i -> Html.postButton(back, "Bought: ${i.title}", "link", mapOf("action" to "bought", "kind" to "wantlist", "release" to i.id.toString())) }}</p></div>""")
    }
    send(r.ex, 200, page("My records", body.toString()))
}

/** GET /records/mine?kind=collection|wantlist&refresh=true */
internal fun Web.apiMyRecords(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("records", "mine") || method != "GET") return false
    val kind = query["kind"] ?: "collection"
    if (kind !in setOf("collection", "wantlist")) return true.also { error(400, "kind= is collection or wantlist.") }
    if (Records.token(env) == null) return true.also { error(409, "Add your Discogs token first (Settings).") }
    val refresh = query["refresh"] == "true"
    val r = runCatching {
        runBlocking {
            if (kind == "wantlist") Json.encodeToJsonElement(Discogs.Wantlist.serializer(), if (!refresh) Discogs.keptWantlist(env) ?: Discogs.wantlist(env, Records.currencyFor(), env.store.data.settings.discogsWantAlerts.keys) else Discogs.wantlist(env, Records.currencyFor(), env.store.data.settings.discogsWantAlerts.keys, refresh = true))
            else Json.encodeToJsonElement(Discogs.Collection.serializer(), if (!refresh) Discogs.keptCollection(env) ?: Discogs.collection(env) else Discogs.collection(env, refresh = true))
        }
    }.getOrElse { return true.also { _ -> error(502, it.message ?: "Error") } }
    json(200, r)
    return true
}


/** The page's changes to the Discogs lists: add, bought, and the two steps of a removal (the question, then the answer). */
private fun Web.myRecordsWrite(r: Web.Req, here: String, wants: Boolean) {
    fun back(msg: String, err: Boolean = false) = redirect(r.ex, "$here${if ('?' in here) "&" else "?"}${if (err) "err" else "ok"}=${q(msg)}")
    val kind = if (r.form["kind"] == "wantlist") "wantlist" else "collection"
    val release = r.form["release"]?.toLongOrNull()
    try {
        when (r.form["action"]) {
            "add" -> {
                val id = release ?: return back("No record picked.", true)
                val item = runBlocking { Discogs.release(env, id) }
                if (kind == "wantlist") runBlocking { Discogs.addToWantlist(env, item) } else runBlocking { Discogs.addToCollection(env, item) }
                back("${item.title} is ${if (kind == "wantlist") "on your wantlist" else "in your collection"}.")
            }
            "bought" -> {
                val id = release ?: return back("No record picked.", true)
                val item = Discogs.keptWantlist(env)?.items?.firstOrNull { it.id == id } ?: runBlocking { Discogs.release(env, id) }
                val b = runBlocking { Discogs.bought(env, item) }
                // Discogs asked to slow down before it came off the wantlist: the next open of the wantlist does it.
                back(if (b.wantlistPending) "${item.title} moved to your collection; I'll remove it from the wantlist as soon as Discogs allows." else "${item.title} moved to your collection.")
            }
            "remove-ask", "remove" -> {
                // Only what was ticked, as the lists as last read name it; never more than MAX_REMOVE.
                val picks = r.rawForm.filter { it.first == "pick" }.mapNotNull { pickOf(it.second) }.distinctBy { it.id to it.instance }
                if (picks.isEmpty()) return back("Tick the records to remove.", true)
                if (picks.size > MAX_REMOVE) return back("At most $MAX_REMOVE at a time.", true)
                val known = if (kind == "wantlist") Discogs.keptWantlist(env)?.items.orEmpty() else Discogs.keptCollection(env)?.items.orEmpty()
                val items = picks.mapNotNull { p -> known.firstOrNull { it.id == p.id && (kind == "wantlist" || it.instance == p.instance) } }
                if (items.isEmpty()) return back("Read the list again first.", true)
                if (r.form["action"] == "remove-ask") {
                    val what = if (kind == "wantlist") "wantlist" else "collection"
                    val note = if (kind == "wantlist") "They come off your Discogs wantlist; the records stay on Discogs." else "Only the copies listed come off your Discogs collection; another copy of the same record stays. This cannot be undone here."
                    val hidden = items.joinToString("") { """<input type="hidden" name="pick" value="${it.id}:${it.instance}:${it.folder}">""" }
                    return send(r.ex, 200, page("My records", """<div class="card"><h3>Remove ${items.size} record${if (items.size == 1) "" else "s"} from your $what?</h3><ul>${items.joinToString("") { "<li>${h(it.title)} <span class=\"muted\">· ${h(it.artist)}</span></li>" }}</ul><p class="muted">$note</p>
<form method="post" action="${h(here)}" class="inline"><input type="hidden" name="action" value="remove"><input type="hidden" name="kind" value="$kind">$hidden<button class="danger">Remove</button></form> <a href="${h(here)}">Cancel</a></div>"""))
                }
                val gone = runBlocking { if (kind == "wantlist") Discogs.removeFromWantlist(env, items) else Discogs.removeFromCollection(env, items) }
                if (kind == "wantlist") env.store.updateSettings { s -> s.copy(discogsWantAlerts = s.discogsWantAlerts - gone.map { it.id.toString() }.toSet()) }
                back("${gone.size} record${if (gone.size == 1) "" else "s"} removed.")
            }
        }
    } catch (e: Exception) { back(e.message ?: "Error", true) }
}

/**
 * GET /records/search?q= ; POST /records/mine {kind, release} to add, /records/mine/bought {release},
 * /records/mine/remove {kind, items, confirm: true}. A removal without "confirm": true takes nothing off.
 */
internal fun Web.apiMyRecordsWrite(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "records") return false
    if (rest == listOf("records", "search") && method == "GET") {
        if (Records.token(env) == null) return true.also { error(409, "Add your Discogs token first (Settings).") }
        val q = query["q"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "q= artist and title, or a barcode.") }
        val found = runCatching { runBlocking { Discogs.search(env, q) } }.getOrElse { return true.also { _ -> error(502, it.message ?: "Error") } }
        json(200, JsonArray(found.map(::itemJson)))
        return true
    }
    val action = when {
        rest == listOf("records", "mine") && method == "POST" -> "add"
        rest == listOf("records", "mine", "bought") && method == "POST" -> "bought"
        rest == listOf("records", "mine", "remove") && method == "POST" -> "remove"
        else -> return false
    }
    if (Records.token(env) == null) return true.also { error(409, "Add your Discogs token first (Settings).") }
    val b = body() ?: return true.also { error(400, "Send JSON.") }
    val kind = b.text("kind") ?: "collection"
    if (kind !in setOf("collection", "wantlist")) return true.also { error(400, "kind is collection or wantlist.") }
    val result = try {
        runBlocking {
            when (action) {
                "add" -> {
                    val item = Discogs.release(env, b.text("release")?.toLongOrNull() ?: throw BadCall("\"release\": the Discogs release number."))
                    if (kind == "wantlist") { Discogs.addToWantlist(env, item); itemJson(item) } else itemJson(Discogs.addToCollection(env, item))
                }
                "bought" -> {
                    val id = b.text("release")?.toLongOrNull() ?: throw BadCall("\"release\": the Discogs release number.")
                    val item = Discogs.keptWantlist(env)?.items?.firstOrNull { it.id == id } ?: Discogs.release(env, id)
                    val bought = Discogs.bought(env, item)
                    // "wantlistPending": in the collection, off the wantlist once Discogs allows (the next read of the wantlist).
                    JsonObject(itemJson(bought.item) + ("wantlistPending" to JsonPrimitive(bought.wantlistPending)))
                }
                else -> {
                    if (b.flag("confirm") != true) throw BadCall("Removing needs \"confirm\": true. Nothing was removed.")
                    val given = (b["items"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
                    if (given.isEmpty() || given.size > MAX_REMOVE) throw BadCall("\"items\": 1 to $MAX_REMOVE records, each {\"release\"${if (kind == "collection") ", \"instance\", \"folder\"?" else ""}}.")
                    val picks = given.map { g ->
                        Discogs.Item(g.text("release")?.toLongOrNull() ?: throw BadCall("Every item needs its \"release\"."), "", "",
                            instance = g.text("instance")?.toLongOrNull() ?: 0, folder = g.text("folder")?.toLongOrNull() ?: 0)
                    }
                    if (kind == "collection" && picks.any { it.instance <= 0 }) throw BadCall("A copy is named by its \"instance\" (GET /records/mine shows it). Nothing was removed.")
                    val gone = if (kind == "wantlist") Discogs.removeFromWantlist(env, picks) else Discogs.removeFromCollection(env, picks)
                    if (kind == "wantlist") env.store.updateSettings { s -> s.copy(discogsWantAlerts = s.discogsWantAlerts - gone.map { it.id.toString() }.toSet()) }
                    buildJsonObject { put("removed", gone.size) }
                }
            }
        }
    } catch (e: BadCall) { return true.also { error(400, e.message.orEmpty()) } } catch (e: Exception) { return true.also { error(502, e.message ?: "Error") } }
    json(if (action == "add") 201 else 200, result)
    return true
}
