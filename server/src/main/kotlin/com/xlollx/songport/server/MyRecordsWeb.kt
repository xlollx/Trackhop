package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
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
private fun recordName(i: Discogs.Item, more: String = ""): String {
    val line = listOf(i.artist, i.year?.toString().orEmpty(), i.formats.joinToString(", "), more).filter { it.isNotBlank() }.joinToString(" · ")
    return """<b><a href="${h(i.url)}" target="_blank" rel="noopener">${h(i.title)}</a></b>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}"""
}

/** The most records a page shows. */
private const val SHOWN = 500

internal fun Web.myRecordsPage(r: Web.Req) {
    val back = "/tools/myrecords"
    val wants = (if (r.method == "POST") r.form else r.query)["kind"] == "wantlist"
    val here = if (wants) "$back?kind=wantlist" else back
    if (Records.token(env) == null) {
        return send(r.ex, 200, page(tx("discover_myrecords_title"), ToolLook.look(ToolLook.none("album", tx("web_your_discogs_collection_and_2")) + """<div class="card">${th("web_add_your_discogs_token_discogs", """<a href="/settings#discogs">""")}</div>""")))
    }
    if (r.method == "POST" && (r.form["bought"] != null || r.form["action"] in setOf("add", "bought", "remove-ask", "remove"))) return myRecordsWrite(r, here, wants)
    if (r.method == "POST") {
        val currency = Records.currencyFor()
        val title = if (r.form["action"] == "playlist") tx("myrecords_playlist") else tx("web_reading_discogs")
        val task = Tasks.startOnce(title, here, { env.log("discogs", it) }, env.owner, env.marks) { t ->
            if (r.form["action"] == "playlist") {
                val tracks = Discogs.collectionTracks(env) { d, n -> t.progress = tx("web_record_of", d, n) }
                val id = LocalFilesProvider.importTracks(env, tx("discover_myrecords_title"), tracks)
                """<div class="card ok">${th("web_songs_of_your_records_saved_as", tracks.size, h(id), """<a href="/syncs/new?src=csv&amp;srcPlaylist=${q(id)}">""")}</div>"""
            } else {
                if (wants) Discogs.wantlist(env, currency, env.store.data.settings.discogsWantAlerts.keys, refresh = true) { d, n -> t.progress = tx("web_page_of", d, n) }
                else Discogs.collection(env, refresh = true) { d, n -> t.progress = tx("web_page_of", d, n) }
                """<div class="card ok">${th("web_read_see_them", """<a href="${h(here)}">""")}</div>"""
            }
        } ?: return redirect(r.ex, "$here${if ('?' in here) "&" else "?"}err=${q(tx("web_already_reading"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    // Find a record to add (artist and title, or a barcode).
    val find = r.query["find"]?.trim().orEmpty()
    body.append("""<form method="get" action="${h(back)}" class="card wt-form">${if (wants) """<input type="hidden" name="kind" value="wantlist">""" else ""}<label for="rfind">${th("myrecords_search_label")}</label><input type="search" id="rfind" name="find" value="${h(find)}" placeholder="${th("myrecords_search_note")}"><p class="wt-do"><button class="secondary">${th("unmatched_search")}</button></p></form>""")
    if (find.isNotEmpty()) {
        val found = runCatching { runBlocking { Discogs.search(env, find) } }
        found.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message ?: tx("web_error"))}</div>""") }
        found.getOrNull()?.let { list ->
            if (list.isEmpty()) body.append(ToolLook.none("search", tx("myrecords_search_none")))
            else body.append(ToolLook.head(env.text("myrecords_results_for", find))).append(ToolLook.rows(list.map { i ->
                fun add(kind: String, label: String) = Html.postButton(back, label, "secondary", mapOf("action" to "add", "kind" to kind, "release" to i.id.toString()))
                """<div class="wt-s">${recordName(i)}<div class="wt-two">${add("wantlist", tx("myrecords_add_want"))}${add("collection", tx("myrecords_add_collection"))}</div></div>"""
            }))
        }
    }
    val c = Discogs.keptCollection(env)
    val w = Discogs.keptWantlist(env)
    fun tab(text: String, n: Int?) = if (n == null) text else "$text ($n)"
    body.append("""<p class="chips">${ToolLook.chip(!wants, back, tab(tx("myrecords_tab_collection"), c?.items?.size))}${ToolLook.chip(wants, "$back?kind=wantlist", tab(tx("myrecords_tab_wantlist"), w?.items?.size))}</p>""")
    val at = if (wants) w?.at else c?.at
    val kind = if (wants) mapOf("kind" to "wantlist") else emptyMap()
    fun list(rows: List<String>, n: Int, button: String, note: String) = """<form method="post" action="${h(back)}"><input type="hidden" name="action" value="remove-ask">${if (wants) """<input type="hidden" name="kind" value="wantlist">""" else ""}${ToolLook.rows(rows, n - rows.size)}<div class="wt-ticked"><small class="muted">${th(note)}</small><button class="secondary">${th(button)}</button></div></form>"""
    if (at == null) body.append(ToolLook.none("album", tx(if (wants) "web_your_discogs_wantlist_with_the" else "web_your_discogs_collection_with_what_2"))).append("""<p class="wt-mid">${Html.postButton(back, tx("web_read_it_from_discogs"), "", kind)}</p>""")
    else {
        val again = """<div class="wt-h"><div><small>${th("web_read", h(Html.date(at)))}</small></div>${Html.postButton(back, tx("web_read_it_again"), "link", kind)}</div>"""
        if (!wants && c != null) {
            val worth = c.value?.let { v -> tx("web_worth_to_median", v.minimum, v.maximum, v.median) }
            body.append(ToolLook.top(c.items.size, listOfNotNull(tx("myrecords_tab_collection"), c.user, worth).joinToString(" · "), if (c.items.isEmpty()) "" else Html.postButton(back, tx("web_make_a_playlist_of_their_songs"), "", mapOf("action" to "playlist"))))
            body.append(again)
            if (c.items.isEmpty()) body.append(ToolLook.none("album", tx("myrecords_empty_collection")))
            else body.append(list(c.items.take(SHOWN).map { i ->
                """<div class="wt-r"><label class="wt-f"><input type="checkbox" name="pick" value="${i.id}:${i.instance}:${i.folder}"${if (i.instance > 0) "" else " disabled"}><span>${recordName(i)}</span></label></div>"""
            }, c.items.size, "web_remove_the_ticked_from_my", "web_you_are_asked_first_only_the"))
        } else if (w != null) {
            body.append(ToolLook.top(w.items.size, "${tx("myrecords_tab_wantlist")} · ${w.user}")).append(again)
            if (w.items.isEmpty()) body.append(ToolLook.none("album", tx("myrecords_empty_wantlist")))
            else body.append(list(w.items.take(SHOWN).map { i ->
                val market = w.markets[i.id.toString()]?.let { m -> listOfNotNull(tx("web_for_sale", m.forSale), m.lowest?.let { p -> tx("web_from_3", "%.2f".format(p), m.currency.orEmpty()) }).joinToString(" ") }.orEmpty()
                // A button of the same form: a form cannot be inside another.
                val bought = """<button class="link wt-x" name="bought" value="${i.id}" title="${th("myrecords_bought")}" aria-label="${th("web_bought", h(i.title))}">${PhoneLook.icon("check")}</button>"""
                """<div class="wt-r wt-rx"><label class="wt-f"><input type="checkbox" name="pick" value="${i.id}"><span>${recordName(i, market)}</span></label>$bought</div>"""
            }, w.items.size, "web_remove_the_ticked_from_my_wantlist", "web_you_are_asked_first")).append(wishlistCard(r, w.items, back))
        }
    }
    body.append(ToolLook.about(th("myrecords_prices_note"), th("myrecords_no_buy")))
    send(r.ex, 200, page(tx("discover_myrecords_title"), ToolLook.look(body.toString())))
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
    }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    json(200, r)
    return true
}


/** The page's changes to the Discogs lists: add, bought, and the two steps of a removal (the question, then the answer). */
private fun Web.myRecordsWrite(r: Web.Req, here: String, wants: Boolean) {
    fun back(msg: String, err: Boolean = false) = redirect(r.ex, "$here${if ('?' in here) "&" else "?"}${if (err) "err" else "ok"}=${q(msg)}")
    val kind = if (r.form["kind"] == "wantlist") "wantlist" else "collection"
    val release = (r.form["bought"] ?: r.form["release"])?.toLongOrNull()
    try {
        when (if (r.form["bought"] != null) "bought" else r.form["action"]) {
            "add" -> {
                val id = release ?: return back(tx("web_no_record_picked"), true)
                val item = runBlocking { Discogs.release(env, id) }
                if (kind == "wantlist") runBlocking { Discogs.addToWantlist(env, item) } else runBlocking { Discogs.addToCollection(env, item) }
                back(if (kind == "wantlist") tx("web_is_on_your_wantlist", item.title) else tx("web_is_in_your_collection", item.title))
            }
            "bought" -> {
                val id = release ?: return back(tx("web_no_record_picked"), true)
                val item = Discogs.keptWantlist(env)?.items?.firstOrNull { it.id == id } ?: runBlocking { Discogs.release(env, id) }
                val b = runBlocking { Discogs.bought(env, item) }
                // Discogs asked to slow down before it came off the wantlist: the next open of the wantlist does it.
                back(if (b.wantlistPending) tx("web_moved_to_your_collection_ill_remove", item.title) else tx("web_moved_to_your_collection", item.title))
            }
            "remove-ask", "remove" -> {
                // Only what was ticked, as the lists as last read name it; never more than MAX_REMOVE.
                val picks = r.rawForm.filter { it.first == "pick" }.mapNotNull { pickOf(it.second) }.distinctBy { it.id to it.instance }
                if (picks.isEmpty()) return back(tx("web_tick_the_records_to_remove"), true)
                if (picks.size > MAX_REMOVE) return back(tx("web_at_most_at_a_time", MAX_REMOVE), true)
                val known = if (kind == "wantlist") Discogs.keptWantlist(env)?.items.orEmpty() else Discogs.keptCollection(env)?.items.orEmpty()
                val items = picks.mapNotNull { p -> known.firstOrNull { it.id == p.id && (kind == "wantlist" || it.instance == p.instance) } }
                if (items.isEmpty()) return back(tx("web_read_the_list_again_first"), true)
                if (r.form["action"] == "remove-ask") {
                    val note = if (kind == "wantlist") tx("web_they_come_off_your_discogs_wantlist") else tx("web_only_the_copies_listed_come_off")
                    val hidden = items.joinToString("") { """<input type="hidden" name="pick" value="${it.id}:${it.instance}:${it.folder}">""" }
                    val title = if (kind == "wantlist") tp("myrecords_remove_wantlist_title", items.size, items.size) else tp("myrecords_remove_collection_title", items.size, items.size)
                    return send(r.ex, 200, page(tx("discover_myrecords_title"), ToolLook.look(ToolLook.head(title) + ToolLook.rows(items.map { ToolLook.song(it.title, it.artist) }) + ToolLook.about(h(note)) +
                        """<div class="wt-ticked"><a href="${h(here)}">${th("cancel")}</a><form method="post" action="${h(here)}"><input type="hidden" name="action" value="remove"><input type="hidden" name="kind" value="$kind">$hidden<button class="danger">${th("remove")}</button></form></div>"""), back = here))
                }
                val gone = runBlocking { if (kind == "wantlist") Discogs.removeFromWantlist(env, items) else Discogs.removeFromCollection(env, items) }
                if (kind == "wantlist") env.store.updateSettings { s -> s.copy(discogsWantAlerts = s.discogsWantAlerts - gone.map { it.id.toString() }.toSet()) }
                back(tp("web_records_removed", gone.size, gone.size))
            }
        }
    } catch (e: Exception) { back(e.message ?: tx("web_error"), true) }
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
        val found = runCatching { runBlocking { Discogs.search(env, q) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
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
    } catch (e: BadCall) { return true.also { error(400, e.message.orEmpty()) } } catch (e: Exception) { return true.also { error(502, e.message ?: tx("web_error")) } }
    json(if (action == "add") 201 else 200, result)
    return true
}
