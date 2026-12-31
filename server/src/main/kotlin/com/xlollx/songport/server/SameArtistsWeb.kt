package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ArtistPairs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * Settings › Artists with two names (the app's Settings › Syncing, [ArtistPairs]): the names the user says are one
 * artist. The page under /settings/artists, the API's /same-artists and `trackhop same-artists`; all the same list.
 */
internal const val ARTISTS_PAGE = "/settings/artists"

private fun JsonObject.need(key: String): String = text(key)?.trim()?.takeIf { it.isNotEmpty() } ?: throw Cli.Failure(2, "missing \"$key\"")

private fun Web.pairs(): List<ArtistPairs.Entry> = env.store.data.settings.artistPairs

private fun Web.pairsJson() = buildJsonObject {
    val list = pairs()
    put("count", list.size)
    put("artists", buildJsonArray { list.forEachIndexed { i, e -> add(buildJsonObject { put("n", i + 1); put("artist", e.one); put("other", e.other); put("added", e.at) }) } })
}

/** What to say when [add] did not add; null when it did, or knew them already. */
private fun refused(add: ArtistPairs.Added): String? = when (add) {
    ArtistPairs.Added.EMPTY -> tx("same_artists_empty_names")
    ArtistPairs.Added.ALIKE -> tx("same_artists_alike")
    ArtistPairs.Added.FULL -> tx("same_artists_full", ArtistPairs.MAX)
    else -> null
}

internal fun Web.sameArtistsPage(r: Web.Req) {
    if (r.method == "POST") {
        if (r.form["action"] == "remove") {
            val gone = ArtistPairs.find(pairs(), r.form["entry"].orEmpty())?.takeIf { ArtistPairs.remove(env.store, it) }
            return redirect(r.ex, if (gone == null) "$ARTISTS_PAGE?err=${q(tx("web_no_longer_on_the_list"))}" else "$ARTISTS_PAGE?ok=${q(tx("same_artists_removed"))}")
        }
        val added = ArtistPairs.add(env.store, r.form["artist"].orEmpty(), r.form["other"].orEmpty())
        return redirect(r.ex, refused(added)?.let { "$ARTISTS_PAGE?err=${q(it)}" } ?: "$ARTISTS_PAGE?ok=${q(tx(if (added == ArtistPairs.Added.KNOWN) "web_already_on_the_list" else "same_artists_added"))}")
    }
    val list = pairs()
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p class="muted">${th("same_artists_desc")}</p>
<form method="post" action="$ARTISTS_PAGE"><label for="artist">${th("diy_col_artist")}</label><input id="artist" name="artist" required maxlength="${ArtistPairs.MAX_NAME}">
<label for="other">${th("same_artists_other")}</label><input id="other" name="other" required maxlength="${ArtistPairs.MAX_NAME}">
<p><button>${th("same_artists_add")}</button></p></form></div>""")
    if (list.isEmpty()) body.append("""<div class="card">${th("same_artists_none")}</div>""")
    else body.append("""<div class="card"><ul class="hb-rows">""").append(list.withIndex().joinToString("") { (i, e) ->
        """<li><span><b>${h(e.one)}</b> <span class="muted">= ${h(e.other)}</span></span>""" + Html.postButton(ARTISTS_PAGE, tx("remove"), "secondary", mapOf("action" to "remove", "entry" to (i + 1).toString())) + "</li>"
    }).append("</ul></div>").append(ROWS_CSS)
    send(r.ex, 200, page(tx("same_artists_title"), body.toString()))
}

/** GET, POST and DELETE /same-artists; false for any other call. */
internal fun Web.apiSameArtists(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "same-artists" || rest.size > 2) return false
    when {
        rest.size == 1 && method == "GET" -> json(200, pairsJson())
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"artist\", \"other\"}.") }
            val added = ArtistPairs.add(env.store, b.text("artist").orEmpty(), b.text("other").orEmpty())
            refused(added)?.let { why -> return true.also { error(400, why) } }
            json(if (added == ArtistPairs.Added.DONE) 201 else 200, pairsJson())
        }
        rest.size == 2 && method == "DELETE" -> {
            val gone = ArtistPairs.find(pairs(), rest[1])?.takeIf { ArtistPairs.remove(env.store, it) } ?: return true.also { error(404, "No pair of names by that number: see GET /api/v1/same-artists.") }
            json(200, buildJsonObject { put("removed", gone.toString()); pairsJson().forEach { (k, v) -> put(k, v) } })
        }
        else -> error(405, "GET, POST or DELETE /same-artists/{n}.")
    }
    return true
}

internal val SAME_ARTISTS_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/same-artists", "Settings", "The names the user says are one artist, for the matching: count and artists, each with n (its number), artist, other and added. Everything else of a song (title, length, version, album) is compared as ever."),
    ApiDocs.Call("POST", "/same-artists", "Settings", "Say that two names are one artist. The songs by them that the last runs did not find are searched again on the next run. Names compared as one already are refused. Answers the list.", body = "{\"artist\", \"other\"}"),
    ApiDocs.Call("DELETE", "/same-artists/{n}", "Settings", "Take a pair of names off, by its number (n). What was matched by it stays. Answers removed and the list."),
)

internal val SAME_ARTISTS_TOOLS: List<Mcp.Tool> = listOf(
    Mcp.Tool("list_same_artists", "List the artists with two names", "The pairs of names the user says are one artist, which the matching then takes as one.", emptyList(), readOnly = true) { Mcp.Call("same-artists") },
    Mcp.Tool("add_same_artist", "Say that two names are one artist", "Tells the matching that two names are one artist (a new stage name, two spellings it cannot tell). Only what the user says themselves: ask first when it is a guess. Title, length and version are compared as ever.",
        listOf(Mcp.Param("artist", "string", "The artist's name."), Mcp.Param("other", "string", "Their other name.")), readOnly = false) { a -> Mcp.Call("same-artists", listOf("add", a.need("artist"), a.need("other"))) },
    Mcp.Tool("remove_same_artist", "Take a pair of artist names off", "Takes a pair of names off the list; what was matched by it stays.",
        listOf(Mcp.Param("n", "integer", "Its number, as list_same_artists shows it.")), readOnly = false) { a -> Mcp.Call("same-artists", listOf("rm", a.need("n"))) },
)

/** `trackhop same-artists [add <artist> <other name>|rm <n>]`. */
internal class CliSameArtists(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("same-artists", "Syncs", listOf("same-artists", "same-artists add <artist> <other name>", "same-artists rm <n>"),
                "names you say are one artist, for the matching",
                "For what Trackhop cannot tell by itself (a new stage name, two spellings). Put a name of several words in quotes. The songs\n" +
                    "by them that were not found are searched again on the next run; everything else of a song is compared as ever.", listOf("add", "rm")),
        )
    }

    fun run(command: String, p: List<String>): Int? {
        if (command != "same-artists") return null
        val usage = "usage: trackhop same-artists [add <artist> <other name>|rm <n>]"
        val r: JsonObject = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("same-artists").jsonObject
            "add" -> {
                if (p.size != 3) throw Cli.Failure(2, usage)
                c.api.post("same-artists", buildJsonObject { put("artist", p[1]); put("other", p[2]) }).jsonObject
            }
            "rm", "remove", "delete" -> c.api.send("DELETE", "same-artists/${URLEncoder.encode(p.getOrNull(1) ?: throw Cli.Failure(2, usage), Charsets.UTF_8).replace("+", "%20")}").jsonObject
            else -> throw Cli.Failure(2, usage)
        }
        if (c.asJson) c.out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), r))
        else {
            val list = r["artists"]!!.jsonArray.map { it.jsonObject }
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (list.isEmpty()) c.out.println("No names yet: trackhop same-artists add \"Artist\" \"Other name\"")
            list.forEach { e -> c.out.println("${e.s("n")}. ${e.s("artist")} = ${e.s("other")}") }
        }
        return 0
    }
}
