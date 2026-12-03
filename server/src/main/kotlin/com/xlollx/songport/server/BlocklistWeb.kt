package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.AiArtists
import com.xlollx.songport.sync.Blocklist
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * Settings › Blocklist (the app's Settings › Syncing › Blocklist, [Blocklist]): artists and songs
 * never added anywhere, by a sync, a Discover playlist, a radio or a playlist made here. The page
 * under /settings/blocklist, the API's /blocklist and `trackhop blocklist`; all the same list.
 */

private fun Web.blocklist(): List<Blocklist.Entry> = env.store.data.settings.blocklist

/** [lines] ("Artist" or "Artist - Title", one per line) added to the list: how many were new. */
internal fun Web.blockLines(lines: List<String>): Int {
    val now = System.currentTimeMillis()
    val typed = lines.flatMap { it.lines() }.mapNotNull { Blocklist.parse(it, now) }
    if (typed.isEmpty()) throw IllegalArgumentException("Write an artist, or Artist - Title for one song.")
    val before = blocklist().size
    env.store.updateSettings { it.copy(blocklist = Blocklist.added(it.blocklist, typed)) }
    return blocklist().size - before
}

/** Takes off the entry [ask] names (its number on the list, or "Artist" / "Artist - Title"); null when none. */
internal fun Web.unblock(ask: String): Blocklist.Entry? {
    val e = Blocklist.find(blocklist(), ask) ?: return null
    env.store.updateSettings { it.copy(blocklist = Blocklist.removed(it.blocklist, listOf(e))) }
    return e
}

internal fun blockJson(e: Blocklist.Entry, n: Int) = buildJsonObject {
    put("n", n)
    put("kind", if (e.isArtist) "artist" else "song")
    put("artist", e.artist)
    put("title", if (e.isArtist) JsonNull else JsonPrimitive(e.title))
    put("line", e.toString())
    put("added", e.at)
}

internal fun Web.blocklistJson() = buildJsonObject {
    val list = blocklist()
    put("count", list.size)
    put("entries", buildJsonArray { list.forEachIndexed { i, e -> add(blockJson(e, i + 1)) } })
}

internal fun Web.blocklistPage(r: Web.Req) {
    val back = "/settings/blocklist"
    if (r.method == "POST") {
        when (r.form["action"]) {
            // "Skip known AI artists": the switch, and the artists the user says are not AI (by name).
            "ai" -> {
                val on = r.form["on"] == "1"
                env.store.updateSettings { it.copy(skipAiArtists = on) }
                if (on) Thread { runCatching { kotlinx.coroutines.runBlocking { AiArtists.ensure(env.store) } } }.apply { isDaemon = true }.start()
                return redirect(r.ex, back)
            }
            "notai" -> {
                val k = AiArtists.key(r.form["artist"].orEmpty()).takeIf { it.isNotEmpty() }
                if (k != null) env.store.updateSettings { it.copy(aiNotAi = (it.aiNotAi + k).distinct()) }
                return redirect(r.ex, back)
            }
            "notai-rm" -> {
                val k = r.form["artist"].orEmpty()
                env.store.updateSettings { it.copy(aiNotAi = it.aiNotAi - k) }
                return redirect(r.ex, back)
            }
            "remove" -> {
                val gone = unblock(r.form["entry"].orEmpty()) ?: return redirect(r.ex, "$back?err=${q("No longer on the list.")}")
                return redirect(r.ex, "$back?ok=${q("Taken off: $gone. Syncs add it again where the source has it.")}")
            }
            else -> {
                val n = runCatching { blockLines(listOf(r.form["lines"].orEmpty())) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: "Error")}") }
                return redirect(r.ex, "$back?ok=${q(if (n == 0) "Already on the list." else "Added $n. Syncs no longer add ${if (n == 1) "it" else "them"}.")}")
            }
        }
    }
    val list = blocklist()
    val body = StringBuilder(notice(r))
    val st = env.store.data.settings
    val ai = AiArtists.current
    body.append("""<div class="card" id="ai-skip"><form method="post" action="$back"><input type="hidden" name="action" value="ai">
<input type="hidden" name="on" value="${if (st.skipAiArtists) "0" else "1"}"><h3>${h(env.text("ai_skip_title"))}: ${if (st.skipAiArtists) "on" else "off"}</h3>
<p class="muted">${h(env.text("ai_skip_note", ai.size, ai.updated))} <a href="${AiArtists.SOURCES_URL}">${h(env.text("ai_sources"))}</a></p>
<p><button class="secondary">${if (st.skipAiArtists) "Off" else "On"}</button></p></form>""")
    if (st.skipAiArtists) {
        body.append("""<form method="post" action="$back"><input type="hidden" name="action" value="notai"><label for="notai">${h(env.text("ai_not_ai_list"))}</label>
<input id="notai" name="artist" placeholder="Artist"> <button class="secondary">${h(env.text("blocklist_add"))}</button></form>""")
        if (st.aiNotAi.isNotEmpty()) body.append("<ul>").also { st.aiNotAi.forEach { k -> body.append("<li>${h(k)} ").append(Html.postButton(back, env.text("remove"), "secondary", mapOf("action" to "notai-rm", "artist" to k))).append("</li>") } }.append("</ul>")
    }
    body.append("</div>")
    body.append("""<div class="card"><p class="muted">${h(env.text("blocklist_desc"))}</p>
<form method="post" action="$back"><input type="hidden" name="action" value="add">
<label for="lines">${h(env.text("blocklist_hint"))}</label><textarea id="lines" name="lines" rows="3" placeholder="Artist&#10;Artist - Title"></textarea>
<p class="muted">One per line: an artist blocks all their songs (as a guest too); Artist - Title blocks one song.</p>
<p><button>${h(env.text("blocklist_add"))}</button></p></form></div>""")
    if (list.isEmpty()) body.append("""<div class="card">${h(env.text("blocklist_empty"))}</div>""")
    else {
        body.append("""<div class="card"><ul>""")
        list.forEachIndexed { i, e ->
            val what = if (e.isArtist) "${h(e.artist)} <span class=\"muted\">· ${h(env.text("blocklist_all_songs"))}</span>" else "${h(e.title)} <span class=\"muted\">· ${h(e.artist)}</span>"
            body.append("<li>$what ").append(Html.postButton(back, env.text("remove"), "secondary", mapOf("action" to "remove", "entry" to (i + 1).toString()))).append("</li>")
        }
        body.append("</ul></div>")
    }
    send(r.ex, 200, page(env.text("blocklist_title"), body.toString()))
}

/** The settings page's card that leads to the list. */
internal fun Web.blocklistCard(): String {
    val n = blocklist().size
    return """<div class="card" id="blocklist"><h3><a href="/settings/blocklist">${h(env.text("blocklist_title"))}</a></h3><p class="muted">${
        h(if (n == 0) env.text("blocklist_summary_empty") else env.text("blocklist_summary", n))
    }</p></div>"""
}

/** GET, POST and DELETE /blocklist; false for any other call. */
internal fun Web.apiBlocklist(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "blocklist" || rest.size > 2) return false
    when {
        rest.size == 1 && method == "GET" -> json(200, blocklistJson())
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, BODY) }
            val lines = buildList {
                (b["lines"] as? JsonArray)?.forEach { (it as? JsonPrimitive)?.contentOrNull?.let(::add) }
                b.text("text")?.let(::add)
                b.text("artist")?.let { a -> add(b.text("title")?.let { "$a - $it" } ?: a) }
            }
            val n = runCatching { blockLines(lines) }.getOrElse { return true.also { _ -> error(400, it.message ?: BODY) } }
            json(if (n > 0) 201 else 200, buildJsonObject { put("added", n); blocklistJson().forEach { (k, v) -> put(k, v) } })
        }
        rest.size == 2 && method == "DELETE" -> {
            val gone = unblock(rest[1]) ?: return true.also { error(404, "Nothing on the blocklist by that number or name.") }
            json(200, buildJsonObject { put("removed", gone.toString()); blocklistJson().forEach { (k, v) -> put(k, v) } })
        }
        else -> error(405, "GET, POST or DELETE /blocklist/{entry}.")
    }
    return true
}

private const val BODY = "Send JSON: {\"artist\", \"title\"?} or {\"lines\": [\"Artist\", \"Artist - Title\"]}."

/** Their lines in the API's description (ApiDocs). */
internal val BLOCKLIST_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/blocklist", "Settings", "The blocklist: artists and songs never added anywhere (a sync, a Discover playlist, a radio, a generated playlist). count and entries: n (its number), kind (artist or song), artist, title (null for an artist), line, added. Songs already on a playlist stay; a run's blocked says how many it left out."),
    ApiDocs.Call("POST", "/blocklist", "Settings", "Block an artist (all their songs, as a guest too) or one song: artist and title, or lines (\"Artist\" or \"Artist - Title\" each). Answers added (how many were new) and the list.", body = "{\"artist\", \"title\"?} | {\"lines\": [\"<line>\"]}"),
    ApiDocs.Call("DELETE", "/blocklist/{entry}", "Settings", "Take an entry off the blocklist: its number (n) or its line (\"Artist\" or \"Artist - Title\"). Answers removed and the list."),
)

/** `trackhop blocklist [add <line>...|rm <entry>]`. */
internal class CliBlocklist(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("blocklist", "Syncs", listOf("blocklist", "blocklist add <artist | artist - title>", "blocklist rm <n | artist | artist - title>"),
                "artists and songs never added anywhere: by a sync, a Discover playlist, a radio or a generated playlist",
                "An artist blocks all their songs, as a guest too; \"Artist - Title\" one song. Songs already on a playlist stay.\n" +
                    "rm takes the number blocklist shows, or the same line.", listOf("add", "rm")),
        )
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

    fun run(command: String, p: List<String>, @Suppress("UNUSED_PARAMETER") o: Cli.Opts): Int? {
        if (command != "blocklist") return null
        val out = c.out
        fun print(e: JsonElement) = out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), e))
        fun show(r: JsonObject) {
            val entries = (r["entries"] as? JsonArray).orEmpty().map { it.jsonObject }
            if (entries.isEmpty()) out.println("Nothing blocked: trackhop blocklist add \"Artist\" (or \"Artist - Title\")")
            entries.forEach { e -> out.println("${(e["n"] as? JsonPrimitive)?.contentOrNull}. ${(e["line"] as? JsonPrimitive)?.contentOrNull}${if ((e["kind"] as? JsonPrimitive)?.contentOrNull == "artist") "  (all their songs)" else ""}") }
        }
        val r: JsonObject = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("blocklist").jsonObject
            "add" -> {
                val line = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop blocklist add <artist | artist - title>") }
                c.api.post("blocklist", buildJsonObject { put("lines", JsonArray(listOf(JsonPrimitive(line)))) }).jsonObject
                    .also { if (!c.asJson) out.println(if (((it["added"] as? JsonPrimitive)?.contentOrNull ?: "0") == "0") "Already on the blocklist." else "Blocked: $line") }
            }
            "rm", "remove", "delete" -> {
                val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop blocklist rm <n | artist | artist - title>") }
                c.api.send("DELETE", "blocklist/${enc(ask)}").jsonObject
                    .also { if (!c.asJson) out.println("Taken off: ${(it["removed"] as? JsonPrimitive)?.contentOrNull}") }
            }
            else -> throw Cli.Failure(2, "usage: trackhop blocklist [add|rm]")
        }
        if (c.asJson) print(r) else show(r)
        return 0
    }
}
