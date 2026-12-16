package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistOps
import com.xlollx.songport.sync.Signature
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * "New playlist from…" (the app's MakePlaylist, [PlaylistOps]): a copy, several merged, one split
 * into parts, sorted or shuffled. Always a new playlist on the same service, so the songs' ids stay
 * valid (nothing is searched) and the original does not change.
 */
internal object PlaylistMake {
    val OPS = listOf("copy", "merge", "split", "sort", "group", "shuffle")
    val SORTS = PlaylistOps.SortKey.entries.associateBy { it.name.lowercase() }
    val GROUPS = PlaylistOps.GroupKey.entries.associateBy { it.name.lowercase() }

    /** One part of a split by artist, album or songs: songs by id or title ([songs]) or by position, from 0 ([positions]). */
    data class PartSpec(val name: String?, val artists: Set<String> = emptySet(), val albums: Set<String> = emptySet(), val songs: Set<String> = emptySet(), val positions: Set<Int> = emptySet())

    /** How to make it, besides the op: what each op reads. */
    data class Options(
        val size: Int? = null,
        val sort: PlaylistOps.SortKey = PlaylistOps.SortKey.ARTIST,
        /** The second sort level; null: the single-key sort as it always was. */
        val then: PlaylistOps.SortKey? = null,
        val group: PlaylistOps.GroupKey = PlaylistOps.GroupKey.ARTIST,
        val dropDuplicates: Boolean = true,
        /** Split by artist, album or songs instead of every [size] songs. */
        val parts: List<PartSpec> = emptyList(),
        /** With [parts]: the songs no part took become one more part (else they stay only in the original). */
        val restAsPart: Boolean = false,
    )

    /** Checks the options of [op] before anything is read: the error in words. */
    fun check(op: String, o: Options) {
        if (op !in OPS) throw IllegalArgumentException("\"op\" is one of ${OPS.joinToString(", ")}.")
        if (op == "sort" && (o.sort == PlaylistOps.SortKey.REVERSE && o.then != null || o.then == PlaylistOps.SortKey.REVERSE)) throw IllegalArgumentException("Reverse order cannot be one of two sort levels.")
        if (op == "split") {
            if (o.parts.isEmpty() && (o.size ?: 0) <= 0) throw IllegalArgumentException("Say how many songs in each part, or which artists, albums or songs go in each part.")
            if (o.parts.isNotEmpty() && o.parts.size + (if (o.restAsPart) 1 else 0) !in 2..5) throw IllegalArgumentException("Between 2 and 5 parts, the rest's included.")
        }
    }

    /** The playlists to make: name and songs, from [sources] (the first is the playlist itself). */
    fun parts(op: String, name: String, sources: List<List<Track>>, o: Options): List<Pair<String, List<Track>>> {
        check(op, o)
        val first = sources.first()
        return when (op) {
            "copy" -> listOf(name to first)
            "merge" -> { require(sources.size >= 2) { "Pick at least one more playlist to merge with." }; listOf(name to PlaylistOps.merge(sources, o.dropDuplicates)) }
            "split" -> if (o.parts.isEmpty()) PlaylistOps.split(first, o.size!!).mapIndexed { i, part -> "$name (part ${i + 1})" to part }
            else {
                val picks = o.parts.mapIndexed { i, sp ->
                    val wanted = sp.songs.map { it.trim().lowercase() }.toSet()
                    val songs = first.indices.filter { j -> j in sp.positions || first[j].id.lowercase() in wanted || first[j].title.trim().lowercase() in wanted }.toSet()
                    PlaylistOps.Part(sp.name?.trim()?.takeIf { it.isNotEmpty() } ?: "$name (part ${i + 1})", sp.artists, sp.albums, songs)
                }
                PlaylistOps.splitInto(first, picks, if (o.restAsPart) "$name (rest)" else null).parts
            }
            "sort" -> listOf(name to if (o.then == null) PlaylistOps.sort(first, o.sort) else PlaylistOps.sort(first, o.sort, o.then))
            "group" -> listOf(name to PlaylistOps.group(first, o.group))
            "shuffle" -> listOf(name to PlaylistOps.shuffle(first))
            else -> throw IllegalArgumentException("\"op\" is one of ${OPS.joinToString(", ")}.")
        }
    }

    fun defaultName(op: String, first: String, o: Options): String = when (op) {
        "copy" -> "$first (copy)"
        "merge" -> "$first (merged)"
        "sort" -> "$first (by ${o.sort.name.lowercase()}${o.then?.let { ", then ${it.name.lowercase()}" } ?: ""})"
        "group" -> "$first (grouped by ${o.group.name.lowercase()})"
        "shuffle" -> "$first (shuffled)"
        else -> first
    }

    fun sortKey(v: String?, what: String = "by"): PlaylistOps.SortKey? = v?.trim()?.takeIf { it.isNotEmpty() }?.let { SORTS[it.lowercase()] ?: throw IllegalArgumentException("\"$what\" is one of ${SORTS.keys.joinToString(", ")}.") }
    fun groupKey(v: String?): PlaylistOps.GroupKey? = v?.trim()?.takeIf { it.isNotEmpty() }?.let { GROUPS[it.lowercase()] ?: throw IllegalArgumentException("\"by\" is one of artist, album when grouping.") }
}

/** The playlists [op] would read and make, read now: the sources and the parts. Nothing is created. */
private suspend fun Web.compute(p: MusicProvider, first: Playlist, op: String, others: List<Playlist>, o: PlaylistMake.Options, name: String): Pair<List<List<Track>>, List<Pair<String, List<Track>>>> {
    val sources = (listOf(first) + if (op == "merge") others else emptyList()).map { p.tracks(env, it.id) }
    return sources to PlaylistMake.parts(op, name, sources, o)
}

private fun Web.resolveOthers(p: MusicProvider, first: Playlist, with: List<String>): List<Playlist> {
    if (with.isEmpty()) return emptyList()
    val all = runBlocking { p.libraryEntries(env, false) + p.playlists(env) }
    return with.filter { it != first.id }.map { w -> all.firstOrNull { it.id == w } ?: all.filter { it.name.equals(w, ignoreCase = true) }.singleOrNull() ?: throw IllegalArgumentException("${p.label(env)} has no playlist \"$w\".") }
}

/** What [op] would make, without making it: the list as it is and the result, for "before | after". */
internal fun Web.previewMake(p: MusicProvider, first: Playlist, op: String, with: List<String>, o: PlaylistMake.Options, name: String?): Result<Pair<List<Pair<String, List<Track>>>, List<Pair<String, List<Track>>>>> = runCatching {
    PlaylistMake.check(op, o)
    val others = resolveOthers(p, first, with)
    if (op == "merge" && others.isEmpty()) throw IllegalArgumentException("Pick at least one more playlist to merge with.")
    val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: PlaylistMake.defaultName(op, first.name, o)
    val (sources, parts) = runBlocking { compute(p, first, op, others, o, finalName) }
    val before = (listOf(first) + if (op == "merge") others else emptyList()).zip(sources).map { (pl, t) -> pl.name to t }
    before to parts
}

/** Starts the making as a background task; the task, or an error in words. */
internal fun Web.startMake(p: MusicProvider, first: Playlist, op: String, with: List<String>, o: PlaylistMake.Options, name: String?): Result<Tasks.Task> = runCatching {
    if (!p.canWrite || !p.canCreatePlaylists) throw IllegalArgumentException("${p.label(env)} cannot create playlists.")
    PlaylistMake.check(op, o)
    val others = if (op == "merge") resolveOthers(p, first, with) else emptyList()
    if (op == "merge" && others.isEmpty()) throw IllegalArgumentException("Pick at least one more playlist to merge with.")
    val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: PlaylistMake.defaultName(op, first.name, o)
    Tasks.start("New playlist from ${first.name}", "/playlists/${q(p.id)}/${q(first.id)}", { env.log("playlists", it) }, env.owner, env.marks) { t ->
        t.progress = "Reading the songs…"
        val (_, parts) = compute(p, first, op, others, o, finalName)
        if (parts.isEmpty()) throw IllegalArgumentException("No song went in any part: pick some artists, albums or songs.")
        val made = parts.map { (n, tracks) ->
            t.progress = "Creating “$n”…"
            LibraryTools.createWith(env, p, n, Signature.forNew(env), tracks) { x -> t.progress = "“$n”: adding ${x.done}/${x.total}" }
        }
        env.log("playlists", "${p.label(env)}: ${made.size} playlists made from ${first.name} ($op)")
        made.joinToString("") { m ->
            """<div class="card ok"><a href="/playlists/${q(p.id)}/${q(m.playlist.id)}"><b>${h(m.playlist.name)}</b></a> on ${h(p.label(env))}: ${m.added} songs.${if (m.failed.isNotEmpty()) """ <span class="err">Not added: ${h(m.failed.take(10).joinToString(", "))}</span>""" else ""}</div>"""
        }
    }
}

/** The playlist page's card: "New playlist from this one". [tracks]: the playlist's songs, for the split by artist, album or songs. */
internal fun Web.makeCard(p: MusicProvider, playlist: Playlist, back: String, tracks: List<Track> = emptyList()): String {
    if (!p.canWrite || !p.canCreatePlaylists) return ""
    val others = runCatching { runBlocking { p.playlists(env) } }.getOrDefault(emptyList()).filter { it.id != playlist.id }
    val otherOpts = others.joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }
    fun sortName(s: String) = s.replaceFirstChar { c -> c.uppercase() }.let { x -> if (x == "Reverse") "Reverse order" else if (x == "Added") "Date added" else x }
    val sorts = PlaylistMake.SORTS.keys.joinToString("") { """<option value="$it">${sortName(it)}</option>""" }
    val thens = """<option value="">nothing else</option>""" + PlaylistMake.SORTS.keys.filter { it != "reverse" }.joinToString("") { """<option value="$it">${sortName(it)}</option>""" }
    fun op(v: String, text: String, checked: Boolean = false) = """<label class="check"><input type="radio" name="op" value="$v"${if (checked) " checked" else ""}> $text</label>"""
    // Split by artist, album or songs: each value gets a menu of the parts, so a song can only go in one (no JavaScript needed).
    fun partMenu(kind: Char, value: String, label: String) = """<tr><td>${h(label)}</td><td><select name="pick" aria-label="The part for ${h(label)}" style="width:auto"><option value="">-</option>${(1..5).joinToString("") { """<option value="$it:$kind:${h(value)}">Part $it</option>""" }}</select></td></tr>"""
    fun pickTable(title: String, rows: String, count: Int) = if (count == 0) "" else """<details><summary>$title ($count)</summary><table>$rows</table></details>"""
    val artists = PlaylistOps.valuesOf(tracks, PlaylistOps.GroupKey.ARTIST)
    val albums = PlaylistOps.valuesOf(tracks, PlaylistOps.GroupKey.ALBUM)
    val byPicks = if (tracks.isEmpty()) "" else """${op("splitby", "Split into named parts by artist, album or song")}
<div style="margin-left:1.6em"><p class="muted">Give each artist, album or song a part: a song goes in one part only (a song picked by itself first, then its album, then its artist).</p>
${(1..5).joinToString("") { """<input type="text" name="part$it" placeholder="Part $it name" aria-label="Part $it name" style="width:12em;display:inline-block;margin:2px">""" }}
${pickTable("Artists", artists.joinToString("") { (a, n) -> partMenu('a', a, "$a ($n)") }, artists.size)}
${pickTable("Albums", albums.joinToString("") { (a, n) -> partMenu('l', a, "$a ($n)") }, albums.size)}
${pickTable("Songs", tracks.withIndex().joinToString("") { (i, t) -> partMenu('s', "$i", "${i + 1}. ${t.artists.firstOrNull().orEmpty()} - ${t.title}") }, tracks.size)}
<label class="check"><input type="checkbox" name="rest"> The songs in no part become one more part (otherwise they stay only here)</label></div>"""
    return """<details class="card"><summary><b>New playlist from this one</b></summary><form method="post" action="$back"><input type="hidden" name="action" value="make">
<p class="muted">Always a new playlist on ${h(p.label(env))}: this one stays as it is. Preview shows the list as it is next to the result, before anything is made.</p>
${op("copy", "Copy", true)}
${if (others.isNotEmpty()) op("merge", """Merge with <select name="with" multiple size="3" style="width:auto;vertical-align:top" aria-label="The playlists to merge with">$otherOpts</select> <label class="check inline"><input type="checkbox" name="dedupe" checked> without doubles</label>""") else ""}
${op("split", """Split every <input type="text" name="size" value="50" inputmode="numeric" style="width:5em" aria-label="Songs in each part"> songs""")}
$byPicks
${op("sort", """Sort by <select name="by" style="width:auto" aria-label="Sort by">$sorts</select>, then by <select name="then" style="width:auto" aria-label="Then by">$thens</select>""")}
${op("group", """Group by <select name="group" style="width:auto" aria-label="Group by"><option value="artist">Artist</option><option value="album">Album</option></select> (the songs of one artist or album brought together where the first is, in their order)""")}
${op("shuffle", "Shuffle (never two songs of the same artist in a row, where it can)")}
<label>Name (optional)</label><input type="text" name="name" placeholder="${h(playlist.name)} (copy)">
<p><button name="preview" value="1" class="secondary">Preview</button> <button>Make it</button></p></form></details>"""
}

/** The options of the playlist page's form; the op as the API knows it. */
private fun makeOptions(r: Web.Req): Pair<String, PlaylistMake.Options> {
    val formOp = r.form["op"].orEmpty()
    val parts = if (formOp != "splitby") emptyList() else {
        val picks = r.rawForm.filter { it.first == "pick" && it.second.isNotEmpty() }.mapNotNull { (_, v) -> v.split(':', limit = 3).takeIf { it.size == 3 } }
        val used = picks.mapNotNull { it[0].toIntOrNull() }.filter { it in 1..5 }.toSet()
        used.sorted().map { n ->
            val mine = picks.filter { it[0] == "$n" }
            PlaylistMake.PartSpec(
                r.form["part$n"], artists = mine.filter { it[1] == "a" }.map { it[2] }.toSet(), albums = mine.filter { it[1] == "l" }.map { it[2] }.toSet(),
                positions = mine.filter { it[1] == "s" }.mapNotNull { it[2].toIntOrNull() }.toSet(),
            )
        }.ifEmpty { throw IllegalArgumentException("Give some artists, albums or songs a part.") }
    }
    val by = PlaylistMake.sortKey(r.form["by"]) ?: PlaylistOps.SortKey.ARTIST
    val op = if (formOp == "splitby") "split" else formOp
    return op to PlaylistMake.Options(
        size = if (formOp == "split") r.form["size"]?.trim()?.toIntOrNull() else null, sort = by,
        then = PlaylistMake.sortKey(r.form["then"], "then")?.takeIf { op == "sort" }, group = PlaylistMake.groupKey(r.form["group"]) ?: PlaylistOps.GroupKey.ARTIST,
        dropDuplicates = r.form["dedupe"] == "on", parts = parts, restAsPart = r.form["rest"] == "on",
    )
}

internal fun Web.makePost(r: Web.Req, p: MusicProvider, playlist: Playlist, back: String) {
    val with = r.rawForm.filter { it.first == "with" }.map { it.second }
    val opts = runCatching { makeOptions(r) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: "Error")}") }
    if (r.form["preview"] == "1") {
        val res = previewMake(p, playlist, opts.first, with, opts.second, r.form["name"])
        return res.fold({ (before, after) ->
            // The same form again, every field kept, to make what was shown.
            val again = r.rawForm.filter { it.first != "preview" }.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }
            send(r.ex, 200, page("Preview: ${playlist.name}", previewHtml(before, after) +
                """<form method="post" action="$back" class="card">$again<p><button>Make it</button> <a class="button secondary" href="$back">Back</a></p></form>""", wide = true))
        }, { redirect(r.ex, "$back?err=${q(it.message ?: "Error")}") })
    }
    startMake(p, playlist, opts.first, with, opts.second, r.form["name"])
        .fold({ redirect(r.ex, "/tools/task/${q(it.id)}") }, { redirect(r.ex, "$back?err=${q(it.message ?: "Error")}") })
}

/**
 * "Before | after" side by side; on a narrow screen one at a time, with two tabs (radio buttons and
 * CSS, no JavaScript).
 */
internal fun previewHtml(before: List<Pair<String, List<Track>>>, after: List<Pair<String, List<Track>>>): String {
    fun list(groups: List<Pair<String, List<Track>>>) = if (groups.isEmpty()) """<p class="muted">Nothing.</p>""" else groups.joinToString("") { (name, tracks) ->
        val shown = tracks.take(500)
        """<h3>${h(name)} <span class="muted">· ${tracks.size} songs</span></h3><ol>${shown.joinToString("") { t -> "<li>${h(t.artists.firstOrNull().orEmpty())} - ${h(t.title)}${if (t.album.isNotBlank()) """ <span class="muted">· ${h(t.album)}</span>""" else ""}</li>" }}</ol>""" +
            if (tracks.size > shown.size) """<p class="muted">And ${tracks.size - shown.size} more.</p>""" else ""
    }
    return """<style>.ba-tabs{display:none}.ba{display:grid;grid-template-columns:1fr 1fr;gap:12px}.ba ol{padding-left:1.6em;margin:0}
@media (max-width:720px){.ba-tabs{display:flex;gap:8px;margin-bottom:8px}.ba{grid-template-columns:1fr}#ba-b:checked~.ba .ba-after,#ba-a:checked~.ba .ba-before{display:none}}
.ba-tabs label{padding:6px 14px;border-radius:16px;border:1px solid currentColor;cursor:pointer}#ba-b:checked~.ba-tabs label[for=ba-b],#ba-a:checked~.ba-tabs label[for=ba-a]{font-weight:bold}</style>
<div class="card"><input type="radio" name="ba" id="ba-b" checked hidden><input type="radio" name="ba" id="ba-a" hidden>
<div class="ba-tabs" role="tablist"><label for="ba-b">Before</label><label for="ba-a">After</label></div>
<div class="ba"><section class="ba-before"><h2>Before</h2>${list(before)}</section><section class="ba-after"><h2>After</h2>${list(after)}</section></div></div>"""
}

private fun JsonObject.strings(k: String): Set<String> = ((this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull(text(k))).map { it.trim() }.filter { it.isNotEmpty() }.toSet()

private fun trackJson(t: Track) = buildJsonObject { put("id", t.id); put("title", t.title); put("artist", t.artists.firstOrNull().orEmpty()); put("album", t.album) }

/** POST /services/{service}/playlists/{playlist}/new */
internal fun Web.apiMake(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!(rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "new" && method == "POST")) return false
    val p = com.xlollx.songport.providers.Providers.byId(rest[1])?.takeIf { !it.requiresAuth || it.isConnected(env) } ?: return true.also { error(404, "No connected service with that id: see GET /api/v1/services.") }
    val b = body() ?: return true.also { error(400, "Send JSON: {\"op\": \"copy\" | \"merge\" | \"split\" | \"sort\" | \"group\" | \"shuffle\", ...}.") }
    val all = runCatching { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } }.getOrElse { return true.also { _ -> error(502, it.message ?: "Error") } }
    val first = all.firstOrNull { it.id == rest[3] } ?: all.filter { it.name.equals(rest[3], ignoreCase = true) }.singleOrNull() ?: return true.also { error(404, "${p.label(env)} has no playlist \"${rest[3]}\".") }
    val with = (b["with"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull(b.text("with"))
    val op = b.text("op") ?: "copy"
    val opts = runCatching {
        val parts = (b["parts"] as? JsonArray)?.map { e ->
            val o = e as? JsonObject ?: throw IllegalArgumentException("Each of \"parts\" is {\"name\", \"artists\", \"albums\", \"songs\", \"positions\"}.")
            PlaylistMake.PartSpec(o.text("name"), o.strings("artists"), o.strings("albums"), o.strings("songs"), o.strings("positions").mapNotNull { it.toIntOrNull()?.minus(1) }.toSet())
        }.orEmpty()
        PlaylistMake.Options(
            size = b.number("size"), sort = PlaylistMake.sortKey(if (op == "group") null else b.text("by")) ?: PlaylistOps.SortKey.ARTIST, then = PlaylistMake.sortKey(b.text("then"), "then"),
            group = (if (op == "group") PlaylistMake.groupKey(b.text("by")) else null) ?: PlaylistOps.GroupKey.ARTIST,
            dropDuplicates = b.flag("dropDuplicates") ?: true, parts = parts, restAsPart = b.text("rest") == "part" || b.flag("rest") == true,
        )
    }.getOrElse { return true.also { _ -> error(400, it.message ?: "Error") } }
    if (b.flag("preview") == true) {
        previewMake(p, first, op, with, opts, b.text("name")).fold({ (before, after) ->
            json(200, buildJsonObject {
                put("before", JsonArray(before.map { (n, t) -> buildJsonObject { put("name", n); put("tracks", JsonArray(t.map(::trackJson))) } }))
                put("after", JsonArray(after.map { (n, t) -> buildJsonObject { put("name", n); put("tracks", JsonArray(t.map(::trackJson))) } }))
            })
        }, { error(400, it.message ?: "Error") })
        return true
    }
    startMake(p, first, op, with, opts, b.text("name"))
        .fold({ json(202, buildJsonObject { put("task", it.id) }) }, { error(400, it.message ?: "Error") })
    return true
}
