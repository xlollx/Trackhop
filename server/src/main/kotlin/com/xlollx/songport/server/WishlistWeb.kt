package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import com.xlollx.songport.sync.WishlistLink
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** My records › Wantlist › "Share as a link": the wanted records as an address of trackhop.org/wishlist ([WishlistLink]), as the app's. */
internal fun Web.wishlistCard(r: Web.Req, items: List<Discogs.Item>, back: String): String {
    if (items.isEmpty()) return ""
    val open = r.query["share"] == "1"
    val own = env.text("wishlist_name")
    val typed = r.query["name"].orEmpty().trim().take(WishlistLink.MAX_FIELD)
    val name = typed.ifEmpty { own }
    val links = WishlistLink.build(name, items.map(WishlistLink::of))
    val rows = links.joinToString("") { b ->
        val label = if (b.parts > 1) "$name (${b.part}/${b.parts})" else name
        linkRow(b.url, label, if (b.parts > 1) """<p class="muted">${h(env.text("wishlist_part", b.part, b.parts, b.first, b.last))}</p>""" else "")
    }
    val said = if (links.size > 1) env.text("wishlist_parts", links.size) else env.text("wishlist_ready", links.sumOf { it.included })
    return """<details class="card" id="share"${if (open) " open" else ""}><summary><b>${h(env.text("wishlist_share"))}</b></summary><p class="muted">${h(env.text("wishlist_desc"))}</p>
<form method="get" action="${h(back)}#share"><input type="hidden" name="kind" value="wantlist"><input type="hidden" name="share" value="1"><label>${h(env.text("wishlist_name_label"))} <input type="text" name="name" value="${h(typed)}" placeholder="${h(own)}" maxlength="${WishlistLink.MAX_FIELD}"></label> <button class="secondary">${th("web_update_the_link")}</button></form>
<p>${h(said)}</p>$rows$SHARE_SCRIPT</details>"""
}

/** GET /records/mine/link: the wantlist, or the records named by "releases", as links to trackhop.org/wishlist. */
internal fun Web.apiWishlistLink(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("records", "mine", "link") || method != "GET") return false
    val picks = query["releases"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { it.toLongOrNull() ?: return true.also { _ -> error(400, "releases: numbers of wanted records, with commas; not \"$it\".") } }
    if (Records.token(env) == null) return true.also { error(409, "Add your Discogs token first (Settings).") }
    val list = runCatching { runBlocking { Discogs.keptWantlist(env) ?: Discogs.wantlist(env, Records.currencyFor(), env.store.data.settings.discogsWantAlerts.keys) } }
        .getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }.items
    picks?.firstOrNull { n -> list.none { it.id == n } }?.let { return true.also { _ -> error(404, "Release $it is not on your wantlist.") } }
    val name = query["name"]?.trim()?.take(WishlistLink.MAX_FIELD)?.ifEmpty { null } ?: env.text("wishlist_name")
    json(200, buildJsonObject {
        put("name", name)
        put("links", JsonArray(WishlistLink.build(name, (if (picks == null) list else list.filter { it.id in picks }).map(WishlistLink::of)).map { b ->
            buildJsonObject { put("url", b.url); put("part", b.part); put("parts", b.parts); put("first", b.first); put("last", b.last); put("records", b.included); put("total", b.total); put("qr", ShareLink.qrSvg(b.url)?.let { JsonPrimitive(it) } ?: JsonNull) }
        }))
    })
    return true
}
