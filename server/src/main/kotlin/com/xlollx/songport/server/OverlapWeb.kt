package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.HopbackLibrary
import com.xlollx.songport.sync.LibraryOverlap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Two subscriptions (the app's TwoSubscriptions, [LibraryOverlap]): how much of the music in your
 * libraries on two services is on both (liked songs and your own playlists, up to sixty of them each),
 * with what they cost a month when you say it, and the verdict. The songs only on one side can be
 * saved as a File playlist before you leave the other.
 */
internal object Overlap {
    private const val MAX_PLAYLISTS = 60
    /** A comparison kept for its page's Save buttons: [id] tells it from a later one. */
    data class Kept(val names: String, val result: LibraryOverlap.Result) {
        val id: String = java.util.UUID.randomUUID().toString()
    }
    val last = ConcurrentHashMap<String, Kept>()

    /** The connected music services (not the scrobblers, not files). */
    fun services(env: Env) = Providers.connectors().filter { it.requiresAuth && it.isConnected(env) && it.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING && it !is LocalFilesProvider }

    /** [result], with how many of the two libraries' lists could not be read: their songs are missing from it. */
    class Compared(val result: LibraryOverlap.Result, val unread: Int)

    /** [p]'s library; a list that cannot be read is counted, and nothing read at all is the service's refusal. */
    suspend fun read(env: Env, p: MusicProvider, progress: (String) -> Unit): HopbackLibrary.Read {
        val liked = p.libraryEntries(env, asTarget = false).filter { it.id == MusicProvider.LIKED_ID }
        val lists = (liked + p.playlists(env).filter { it.ownedByMe }).take(MAX_PLAYLISTS)
        return HopbackLibrary.read(lists, { done, total -> if (done < total) progress(tx("web_playlist_of", p.label(env), done + 1, total)) }) { p.tracks(env, it.id) }.orThrow()
    }

    suspend fun compare(env: ServerEnv, a: MusicProvider, b: MusicProvider, progress: (String) -> Unit = {}): Compared {
        val ta = read(env, a, progress)
        val tb = read(env, b, progress)
        return Compared(LibraryOverlap.compute(ta.tracks, tb.tracks) { t -> env.store.cachedMatch(a.id, t.id, b.id) }, ta.unread + tb.unread)
    }

    fun verdict(r: LibraryOverlap.Result, a: String, b: String): String = when (LibraryOverlap.verdict(r)) {
        LibraryOverlap.Verdict.SAME -> tx("web_almost_the_same_music_on_both")
        LibraryOverlap.Verdict.A_IN_B -> tx("web_nearly_all_of_is_on_too", a, b)
        LibraryOverlap.Verdict.B_IN_A -> tx("web_nearly_all_of_is_on_too", b, a)
        LibraryOverlap.Verdict.PARTIAL -> tx("web_a_good_part_is_on_both")
        LibraryOverlap.Verdict.APART -> tx("web_two_different_libraries_little_is")
        null -> tx("web_one_of_them_has_no_songs")
    }
}

private fun money(v: Double) = "%.2f".format(java.util.Locale.ROOT, v)

internal fun Web.overlapPage(r: Web.Req) {
    val title = tx("web_two_subscriptions")
    val services = Overlap.services(env)
    if (r.method == "POST") {
        val key = env.owner
        if (r.form["action"] == "save") {
            val (names, res) = Overlap.last[key]?.takeIf { it.id == r.form["cmp"] } ?: return redirect(r.ex, "/tools/overlap?err=${q(tx("web_that_comparison_is_no_longer_kept"))}")
            val a = r.form["side"] == "a"
            val (na, nb) = names.split('\u0000').let { it[0] to it.getOrElse(1) { "" } }
            val tracks = if (a) res.onlyA else res.onlyB
            val id = LocalFilesProvider.importTracks(env, tx("discover_subs_only", if (a) na else nb), tracks)
            return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist_songs", id, tracks.size))}")
        }
        val a = services.firstOrNull { it.id == r.form["a"] }
        val b = services.firstOrNull { it.id == r.form["b"] }
        if (a == null || b == null || a.id == b.id) return redirect(r.ex, "/tools/overlap?err=${q(tx("web_pick_two_different_services"))}")
        val pa = r.form["priceA"]?.let { LibraryOverlap.parsePrice(it) }?.let { LibraryOverlap.monthly(it, r.form["yearlyA"] == "on") }
        val pb = r.form["priceB"]?.let { LibraryOverlap.parsePrice(it) }?.let { LibraryOverlap.monthly(it, r.form["yearlyB"] == "on") }
        val task = Tasks.startOnce(title, "/tools/overlap", { env.log("overlap", it) }, env.owner, env.marks) { t ->
            val compared = Overlap.compare(env, a, b) { t.progress = tx("web_reading", it) }
            val res = compared.result
            val kept = Overlap.Kept(a.label(env) + "\u0000" + b.label(env), res)
            Overlap.last[key] = kept
            ServerWrapped.unreadNote(compared.unread, "/tools/overlap") + overlapHtml(a.label(env), b.label(env), res, pa, pb, kept.id)
        } ?: return redirect(r.ex, "/tools/overlap?err=${q(tx("web_a_comparison_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${th("web_how_much_of_the_music_in")}</p>""")
    if (services.size < 2) {
        body.append("""<div class="card">${th("web_connect_two_music_services_first", """<a href="/connectors">""")}</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    fun opts(sel: Int) = services.mapIndexed { i, p -> """<option value="${h(p.id)}"${if (i == sel) " selected" else ""}>${h(p.label(env))}</option>""" }.joinToString("")
    body.append("""<form method="post" action="/tools/overlap" class="card">
<label>${th("web_one")}</label><select name="a">${opts(0)}</select><label>${th("web_price_optional")}</label><input type="text" name="priceA" placeholder="10.99" style="max-width:10em"> <label class="check inline"><input type="checkbox" name="yearlyA"> ${th("web_a_year")}</label>
<label>${th("web_the_other")}</label><select name="b">${opts(1)}</select><label>${th("web_price_optional")}</label><input type="text" name="priceB" placeholder="10.99" style="max-width:10em"> <label class="check inline"><input type="checkbox" name="yearlyB"> ${th("web_a_year")}</label>
<p class="muted">${th("web_up_to_sixty_playlists_of_each")}</p><p><button>${th("card_compat_run")}</button></p></form>""")
    send(r.ex, 200, page(title, body.toString()))
}

private fun overlapHtml(a: String, b: String, r: LibraryOverlap.Result, pa: Double?, pb: Double?, cmp: String): String = buildString {
    val (sa, both, sb) = r.shares
    append("""<div class="card"><div class="stats"><p class="stat"><b>${r.sizeA}</b><span class="muted">${th("web_songs_on", h(a))}</span></p><p class="stat"><b>${r.sizeB}</b><span class="muted">${th("web_songs_on", h(b))}</span></p><p class="stat"><b>${r.percent}%</b><span class="muted">${th("web_on_both", r.common.size)}</span></p></div>""")
    append("""<p>${h(Overlap.verdict(r, a, b))}</p>""")
    append("""<p class="muted">${th("web_only_on", h(a), sa)} · ${th("web_on_both_2", both)} · ${th("web_only_on_of_is_on_of", h(b), sb, r.coveredA, h(a), r.coveredB)}</p>""")
    if (pa != null || pb != null) append("""<p class="muted">${th("web_a_month", listOfNotNull(pa?.let { "${h(a)} ${money(it)}" }, pb?.let { "${h(b)} ${money(it)}" }).joinToString(" + "), if (pa != null && pb != null) " = ${money(pa + pb)}" else "")}</p>""")
    append("<div class=\"actions\">")
    if (r.onlyA.isNotEmpty()) append(Html.postButton("/tools/overlap", tx("web_save_the_only_on_as_a", r.onlyA.size, a), "secondary", mapOf("action" to "save", "side" to "a", "cmp" to cmp)))
    if (r.onlyB.isNotEmpty()) append(" " + Html.postButton("/tools/overlap", tx("web_save_the_only_on_as_a", r.onlyB.size, b), "secondary", mapOf("action" to "save", "side" to "b", "cmp" to cmp)))
    append("</div></div>")
}

/** POST /tools/overlap */
internal fun Web.apiOverlap(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tools", "overlap") || method != "POST") return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"a\": \"<service>\", \"b\": \"<service>\"}.") }
    val services = Overlap.services(env)
    val pa = services.firstOrNull { it.id == b.text("a") }
    val pb = services.firstOrNull { it.id == b.text("b") }
    if (pa == null || pb == null || pa.id == pb.id) return true.also { error(400, "\"a\" and \"b\" are two different connected music services.") }
    val compared = runCatching { runBlocking { Overlap.compare(env, pa, pb) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    val res = compared.result
    Overlap.last[env.owner] = Overlap.Kept(pa.label(env) + "\u0000" + pb.label(env), res)
    json(200, buildJsonObject {
        put("a", pa.id); put("b", pb.id); put("songsA", res.sizeA); put("songsB", res.sizeB); put("both", res.common.size); put("percent", res.percent)
        put("coveredA", res.coveredA); put("coveredB", res.coveredB); put("unread", compared.unread)
        put("verdict", LibraryOverlap.verdict(res)?.name?.lowercase()?.let { JsonPrimitive(it) } ?: JsonNull)
        put("summary", Overlap.verdict(res, pa.label(env), pb.label(env)))
        put("onlyA", JsonArray(res.onlyA.map { trackRef(it) })); put("onlyB", JsonArray(res.onlyB.map { trackRef(it) }))
    })
    return true
}
