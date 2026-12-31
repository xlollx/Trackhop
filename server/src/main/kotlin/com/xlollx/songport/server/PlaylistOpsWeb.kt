package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.KeptMerge
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistOps
import com.xlollx.songport.sync.Signature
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
        /** That part's name; null: "<name> (rest)", as the API and the command line make it. */
        val restName: String? = null,
        /** The name of the Nth part (from 1) of a split every [size] songs; null: "<name> (part N)". */
        val sizePartName: ((Int) -> String)? = null,
        /** A merge kept up to date ([KeptMerge]): as its rules make it, each song once. */
        val keep: Boolean = false,
    )

    /** Checks the options of [op] before anything is read: the error in words. */
    fun check(op: String, o: Options) {
        if (op !in OPS) throw IllegalArgumentException("\"op\" is one of ${OPS.joinToString(", ")}.")
        if (op == "sort" && (o.sort == PlaylistOps.SortKey.REVERSE && o.then != null || o.then == PlaylistOps.SortKey.REVERSE)) throw IllegalArgumentException(tx("web_reverse_order_cannot_be_one_of"))
        if (op == "split") {
            if (o.parts.isEmpty() && (o.size ?: 0) <= 0) throw IllegalArgumentException(tx("web_say_how_many_songs_in_each"))
            if (o.parts.isNotEmpty() && o.parts.size + (if (o.restAsPart) 1 else 0) !in 2..5) throw IllegalArgumentException(tx("web_between_2_and_5_parts_the"))
        }
    }

    /** The playlists to make: name and songs, from [sources] (the first is the playlist itself). */
    fun parts(op: String, name: String, sources: List<List<Track>>, o: Options): List<Pair<String, List<Track>>> {
        check(op, o)
        val first = sources.first()
        return when (op) {
            "copy" -> listOf(name to first)
            "merge" -> { require(sources.size >= 2) { tx("web_pick_at_least_one_more_playlist") }; listOf(name to if (o.keep) KeptMerge.songs(sources) else PlaylistOps.merge(sources, o.dropDuplicates)) }
            "split" -> if (o.parts.isEmpty()) PlaylistOps.split(first, o.size!!).mapIndexed { i, part -> (o.sizePartName?.invoke(i + 1) ?: tx("web_part", name, i + 1)) to part }
            else {
                val picks = o.parts.mapIndexed { i, sp ->
                    val wanted = sp.songs.map { it.trim().lowercase() }.toSet()
                    val songs = first.indices.filter { j -> j in sp.positions || first[j].id.lowercase() in wanted || first[j].title.trim().lowercase() in wanted }.toSet()
                    PlaylistOps.Part(sp.name?.trim()?.takeIf { it.isNotEmpty() } ?: tx("web_part", name, i + 1), sp.artists, sp.albums, songs)
                }
                PlaylistOps.splitInto(first, picks, if (o.restAsPart) o.restName ?: tx("web_rest", name) else null).parts
            }
            "sort" -> listOf(name to if (o.then == null) PlaylistOps.sort(first, o.sort) else PlaylistOps.sort(first, o.sort, o.then))
            "group" -> listOf(name to PlaylistOps.group(first, o.group))
            "shuffle" -> listOf(name to PlaylistOps.shuffle(first))
            else -> throw IllegalArgumentException("\"op\" is one of ${OPS.joinToString(", ")}.")
        }
    }

    fun defaultName(op: String, first: String, o: Options): String = when (op) {
        "copy" -> tx("tools_make_copy_suffix", first)
        "merge" -> tx("web_merged", first)
        "sort" -> o.then?.let { tx("web_name_by_then", first, said(o.sort.name), said(it.name)) } ?: tx("web_name_by", first, said(o.sort.name))
        "group" -> tx("web_name_grouped_by", first, said(o.group.name))
        "shuffle" -> tx("tools_make_shuffled_suffix", first)
        else -> first
    }

    /** A key by its word in the name of a new playlist. */
    private fun said(key: String) = tx("web_key_" + key.lowercase())

    fun sortKey(v: String?, what: String = "by"): PlaylistOps.SortKey? = v?.trim()?.takeIf { it.isNotEmpty() }?.let { SORTS[it.lowercase()] ?: throw IllegalArgumentException("\"$what\" is one of ${SORTS.keys.joinToString(", ")}.") }
    fun groupKey(v: String?): PlaylistOps.GroupKey? = v?.trim()?.takeIf { it.isNotEmpty() }?.let { GROUPS[it.lowercase()] ?: throw IllegalArgumentException("\"by\" is one of artist, album when grouping.") }
}

/** The playlists [op] would read and make, read now: the sources and the parts. Nothing is created. */
private suspend fun Web.compute(p: MusicProvider, first: Playlist, op: String, others: List<Playlist>, o: PlaylistMake.Options, name: String): Pair<List<List<Track>>, List<Pair<String, List<Track>>>> {
    val sources = (listOf(first) + if (op == "merge") others else emptyList()).map { p.tracks(env, it.id) }
    return sources to PlaylistMake.parts(op, name, sources, o)
}

internal fun Web.resolveOthers(p: MusicProvider, first: Playlist, with: List<String>): List<Playlist> {
    if (with.isEmpty()) return emptyList()
    val all = runBlocking { p.libraryEntries(env, false) + p.playlists(env) }
    return with.filter { it != first.id }.map { w -> all.firstOrNull { it.id == w } ?: all.filter { it.name.equals(w, ignoreCase = true) }.singleOrNull() ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), w)) }
}

/** What [op] would make, without making it: the list as it is and the result, for "before | after". */
internal fun Web.previewMake(p: MusicProvider, first: Playlist, op: String, with: List<String>, o: PlaylistMake.Options, name: String?): Result<Pair<List<Pair<String, List<Track>>>, List<Pair<String, List<Track>>>>> = runCatching {
    PlaylistMake.check(op, o)
    val others = resolveOthers(p, first, with)
    if (op == "merge" && others.isEmpty()) throw IllegalArgumentException(tx("web_pick_at_least_one_more_playlist"))
    val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: PlaylistMake.defaultName(op, first.name, o)
    val (sources, parts) = runBlocking { compute(p, first, op, others, o, finalName) }
    val before = (listOf(first) + if (op == "merge") others else emptyList()).zip(sources).map { (pl, t) -> pl.name to t }
    before to parts
}

/** Starts the making as a background task; the task, or an error in words. */
internal fun Web.startMake(p: MusicProvider, first: Playlist, op: String, with: List<String>, o: PlaylistMake.Options, name: String?): Result<Tasks.Task> = runCatching {
    if (!p.canWrite || !p.canCreatePlaylists) throw IllegalArgumentException(tx("web_cannot_create_playlists", p.label(env)))
    PlaylistMake.check(op, o)
    val others = if (op == "merge") resolveOthers(p, first, with) else emptyList()
    if (op == "merge" && others.isEmpty()) throw IllegalArgumentException(tx("web_pick_at_least_one_more_playlist"))
    val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: PlaylistMake.defaultName(op, first.name, o)
    Tasks.start(tx("web_new_playlist_from", first.name), "/playlists/${q(p.id)}/${q(first.id)}", { env.log("playlists", it) }, env.owner, env.marks) { t ->
        t.progress = tx("web_reading_the_songs")
        val (_, parts) = compute(p, first, op, others, o, finalName)
        if (parts.isEmpty()) throw IllegalArgumentException(tx("web_no_song_went_in_any_part"))
        val made = parts.map { (n, tracks) ->
            t.progress = tx("web_creating", n)
            LibraryTools.createWith(env, p, n, Signature.forNew(env), tracks) { x -> t.progress = tx("web_adding", n, x.done, x.total) }
        }
        env.log("playlists", "${p.label(env)}: ${made.size} playlists made from ${first.name} ($op)")
        made.joinToString("") { m ->
            """<div class="card ok">${th("web_on_songs", """<a href="/playlists/${q(p.id)}/${q(m.playlist.id)}">""", h(m.playlist.name), h(p.label(env)), m.added)}${if (m.failed.isNotEmpty()) """ <span class="err">${th("live_add_failed", h(m.failed.take(10).joinToString(", ")))}</span>""" else ""}</div>"""
        }
    }
}

/**
 * The playlist page's card: "New playlist from this one". [tracks]: the playlist's songs, for the split by artist, album or
 * songs. [bySongs]: the page was asked for the songs to share out (?split=songs): the card is open there, with all of them.
 */
internal fun Web.makeCard(p: MusicProvider, playlist: Playlist, back: String, tracks: List<Track> = emptyList(), bySongs: Boolean = false, open: Boolean = false): String {
    if (!p.canWrite || !p.canCreatePlaylists) return ""
    val others = runCatching { runBlocking { p.playlists(env) } }.getOrDefault(emptyList()).filter { it.id != playlist.id }
    val otherOpts = others.joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }
    fun sortName(s: String) = when (s) {
        "reverse" -> tx("tools_make_sort_reverse"); "added" -> tx("web_date_added"); "artist" -> tx("why_axis_artist"); "title" -> tx("why_axis_title")
        "album" -> tx("why_axis_album"); "year" -> tx("library_filter_year"); "duration" -> tx("web_duration"); else -> s.replaceFirstChar { c -> c.uppercase() }
    }
    val sorts = PlaylistMake.SORTS.keys.joinToString("") { """<option value="$it">${h(sortName(it))}</option>""" }
    val thens = """<option value="">${th("web_nothing_else")}</option>""" + PlaylistMake.SORTS.keys.filter { it != "reverse" }.joinToString("") { """<option value="$it">${h(sortName(it))}</option>""" }
    fun op(v: String, text: String, checked: Boolean = false) = """<label class="check${if ("<select" in text) " mk-wrap" else ""}"><input type="radio" name="op" value="$v"${if (checked) " checked" else ""}> $text</label>"""
    return """<details class="card" id="make"${if (bySongs || open) " open" else ""}><summary><b>${th("web_new_playlist_from_this_one")}</b></summary><form method="post" action="$back" class="mk"><input type="hidden" name="action" value="make">
<p class="muted">${th("web_always_a_new_playlist_on_this", h(p.label(env)))}</p>
${op("copy", th("setup_copy"), !bySongs)}
${if (others.isNotEmpty()) op("merge", """${th("web_merge_with")} <select name="with" data-find multiple size="3" style="width:auto;vertical-align:top" aria-label="${th("web_the_playlists_to_merge_with")}">$otherOpts</select> <label class="check inline"><input type="checkbox" name="dedupe" checked> ${th("web_without_doubles")}</label>""") + keepFields(p, listOf(playlist) + others) else ""}
${op("split", h(Texts.t("tools_make_split")), bySongs)}
${splitBox(playlist, tracks, back, bySongs)}
${op("sort", """${th("web_sort_by")} <select name="by" style="width:auto" aria-label="${th("web_sort_by")}">$sorts</select>, ${th("web_then_by")} <select name="then" style="width:auto" aria-label="${th("tools_make_then")}">$thens</select>""")}
${op("group", """${th("web_group_by")} <select name="group" style="width:auto" aria-label="${th("web_group_by")}"><option value="artist">${th("diy_col_artist")}</option><option value="album">${th("diy_col_album")}</option></select> ${th("web_the_songs_of_one_artist_or")}""")}
${op("shuffle", th("web_shuffle_never_two_songs_of_the"))}
<label>${th("sched_name")}</label><input type="text" name="name" placeholder="${th("tools_make_copy_suffix", h(playlist.name))}">
<p><button name="preview" value="1" class="secondary">${th("preview")}</button> <button>${th("web_make_it")}</button></p></form></details>"""
}

/** The songs a split by hand lists, at most: a page of thousands of rows of buttons would be slow to use (the API takes any). */
private const val SONG_ROWS = 1000

/** Up to this many songs the split by songs is drawn with the page; a longer list has six buttons a song and is drawn when asked for (?split=songs). */
private const val SONG_ROWS_AT_ONCE = 100

/** A number no playlist has: put in a text in place of a count, so a script can put the real count there. */
private const val N = 987654

/**
 * Split, as the app asks it: "Split by" with four answers, each saying what it makes; then only that
 * answer's part: the artists or albums to tick (the biggest first, the top ones ticked), the songs
 * to share out among parts (a column each), or every N songs; then what becomes of the songs in no
 * part. The parts show and hide with CSS alone (a browser without :has(), Safari before 15.4, gets it from the
 * script, or every part shown); a small script adds the live "This will create…".
 */
private fun Web.splitBox(playlist: Playlist, tracks: List<Track>, back: String, bySongs: Boolean): String {
    fun t(k: String, vararg a: Any) = h(Texts.t(k, *a))
    fun songs(n: Int) = h(Texts.plural("tools_make_n_songs", n, n))
    val base = playlist.name
    val artists = PlaylistOps.ranked(tracks, PlaylistOps.GroupKey.ARTIST)
    val albums = PlaylistOps.ranked(tracks, PlaylistOps.GroupKey.ALBUM)
    fun choice(v: String, icon: String, title: String, desc: String, eg: String?) =
        """<label class="mk-choice"><input type="radio" name="splitby" value="$v"${if (bySongs && v == "songs") " checked" else ""}>${ToolIcons.svg(icon, "mk-ic")}<span><b>${h(title)}</b><span class="muted">${h(desc)}</span>${if (eg != null) """<span class="mk-eg">${h(Texts.t("tools_make_split_eg", eg))}</span>""" else ""}</span></label>"""
    fun ticks(kind: String, title: String, values: List<Pair<String, Int>>): String {
        if (values.isEmpty()) return ""
        val on = PlaylistOps.defaultPicks(values, restAsPart = true).toSet()
        fun row(v: String, n: Int) = """<label class="check mk-row"><input type="checkbox" name="$kind" value="${h(v)}" data-n="$n"${if (v in on) " checked" else ""}> <span class="mk-v">${h(v)}</span> <span class="muted">${songs(n)}</span></label>"""
        val few = 8
        val more = values.drop(few)
        return """<div class="mk-sec mk-$kind"><h4>${h(title)}</h4><p class="muted">${t("tools_make_pick_cap", PlaylistOps.maxPicks(true))}</p>
${values.take(few).joinToString("") { (v, n) -> row(v, n) }}${if (more.isNotEmpty()) """<details><summary>${t("tools_make_show_all", values.size)}</summary>${more.joinToString("") { (v, n) -> row(v, n) }}</details>""" else ""}</div>"""
    }
    // By songs: a column per part, so where each song goes reads across its row.
    val cols = PlaylistOps.MAX_PARTS
    val songGrid = if (tracks.isEmpty()) "" else if (!bySongs && tracks.size > SONG_ROWS_AT_ONCE)
        """<div class="mk-sec mk-songs"><a class="button secondary" href="$back?split=songs#make">${t("tools_make_show_all", tracks.size)}</a></div>"""
    else """<div class="mk-sec mk-songs"><div class="mk-names">${(1..cols).joinToString("") { n ->
        """<label>${t("tools_make_part_chip", n, 0).substringBefore(" ·")}<input type="text" name="part$n" placeholder="${t("tools_make_part_name", base, n)}"></label>"""
    }}</div><div class="mk-grid-wrap"><table class="mk-grid"><thead><tr><th></th><th>-</th>${(1..cols).joinToString("") { "<th>$it</th>" }}</tr></thead><tbody>${tracks.withIndex().take(SONG_ROWS).joinToString("") { (i, s) ->
        val label = "${i + 1}. ${s.title} · ${s.artists.firstOrNull().orEmpty()}"
        """<tr><td>${h(label)}</td><td><input type="radio" name="song$i" value="" checked aria-label="${h(label)}: -"></td>${(1..cols).joinToString("") { n -> """<td><input type="radio" name="song$i" value="$n" aria-label="${h(label)}: $n"></td>""" }}</tr>"""
    }}</tbody></table></div>${if (tracks.size > SONG_ROWS) """<p class="muted">${t("tools_make_more", tracks.size - SONG_ROWS)}</p>""" else ""}</div>"""
    val restTitle = Texts.t("tools_make_rest_title", N).let { h(it).replace("$N", """<span id="mk-restn"></span>""") }
    val picks = if (tracks.isEmpty()) "" else """
${ticks("artist", Texts.t("tools_make_pick_artists"), artists)}
${ticks("album", Texts.t("tools_make_pick_albums"), albums)}
$songGrid"""
    val choices = (if (tracks.isEmpty()) "" else
        choice("artist", "person", Texts.t("tools_make_split_artist"), Texts.t("tools_make_split_artist_desc"), artists.firstOrNull()?.let { Texts.t("tools_make_part_named", base, it.first) }) +
        choice("album", "disc", Texts.t("tools_make_split_album"), Texts.t("tools_make_split_album_desc"), albums.firstOrNull()?.let { Texts.t("tools_make_part_named", base, it.first) }) +
        choice("songs", "setlist", Texts.t("tools_make_split_songs"), Texts.t("tools_make_split_songs_desc"), null)) +
        choice("size", "cut", Texts.t("tools_make_split_size_title"), Texts.t("tools_make_split_size_desc"), null)
    return """<fieldset class="mk-split" data-total="${tracks.size}" data-base="${h(base)}" data-named="${t("tools_make_part_named", "{b}", "{v}")}" data-part="${t("tools_make_part_name", "{b}", N)}" data-rest="${t("tools_make_rest_name", "{b}")}"
 data-one="${h(Texts.plural("tools_make_will_create", 1, 1))}" data-many="${h(Texts.plural("tools_make_will_create", 2, N))}" data-song="${h(Texts.plural("tools_make_n_songs", 1, 1))}" data-songs="${h(Texts.plural("tools_make_n_songs", 2, N))}" data-cap="${PlaylistOps.MAX_PARTS}">
<legend>${t("tools_make_split_by")}</legend><div class="mk-choices">$choices</div>$picks
<div class="mk-sec mk-size"><label>${t("tools_make_split_size")}</label><input type="text" name="size" value="50" inputmode="numeric" style="width:6em"></div>
${if (tracks.isEmpty()) "" else """<div class="mk-rest"><h4>$restTitle</h4><label class="check"><input type="radio" name="rest" value="part" checked> ${t("tools_make_rest_keep")}</label><label class="check"><input type="radio" name="rest" value="drop"> ${t("tools_make_rest_drop", base)}</label></div>"""}
<div class="mk-sum" id="mk-sum" aria-live="polite"></div></fieldset>$SPLIT_STYLE$SPLIT_SCRIPT"""
}

private const val SPLIT_STYLE = """<style>.mk-split{border:0;padding:0;margin:4px 0 12px 1.6em}.mk-split legend{font-weight:600;padding:0;margin-bottom:6px}
.mk-choices{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:8px}
.mk-choice{display:flex;gap:10px;align-items:flex-start;padding:10px 12px;border-radius:14px;background:var(--surface-2);border:2px solid transparent;cursor:pointer;font-weight:400}
.mk-choice:has(input:checked){border-color:var(--accent);background:var(--accent-2);color:var(--accent-2-ink)}.mk-choice input{margin-top:3px}
.mk-choice>span{display:flex;flex-direction:column;gap:2px}.mk-choice .mk-eg{font-size:13px;opacity:.85}.mk-ic{width:22px;height:22px;flex:none;margin-top:1px}
.mk-sec,.mk-rest{margin-top:12px}.mk-sec h4,.mk-rest h4{margin:0 0 2px}.mk-row{padding:2px 0}.mk-row .mk-v{flex:1}
.mk-names{display:flex;flex-wrap:wrap;gap:8px}.mk-names label{display:flex;flex-direction:column;font-size:13px;width:12em}
.mk-grid-wrap{max-height:28em;overflow:auto;margin-top:8px}.mk-grid{border-collapse:collapse;width:100%}.mk-grid th{position:sticky;top:0;background:var(--surface);text-align:center}
.mk-grid td{padding:2px 4px;border-top:1px solid var(--line)}.mk-grid td:not(:first-child){text-align:center;width:2.4em}
.mk-sum{margin-top:12px}.mk-sum:empty{display:none}.mk-sum b{display:block}.mk-sum ul{margin:4px 0 0;padding-left:1.4em}
@supports selector(:has(a)){.mk-sec{display:none}}.mk-split:not(:has(input[name=splitby]:checked)) .mk-rest{display:none}
.mk-split:has(input[name=splitby][value=artist]:checked) .mk-artist,.mk-split:has(input[name=splitby][value=album]:checked) .mk-album,
.mk-split:has(input[name=splitby][value=songs]:checked) .mk-songs,.mk-split:has(input[name=splitby][value=size]:checked) .mk-size{display:block}
.mk-split:has(input[name=splitby][value=size]:checked) .mk-rest{display:none}.mk:has(input[name=op][value=split]:not(:checked)) .mk-split{display:none}
.mk-old[data-op] .mk-sec,.mk-old[data-op=""],.mk-old[data-by=""] .mk-rest,.mk-old[data-by=size] .mk-rest{display:none}
.mk-old[data-by=artist] .mk-artist,.mk-old[data-by=album] .mk-album,.mk-old[data-by=songs] .mk-songs,.mk-old[data-by=size] .mk-size{display:block}
.mk-choice.on{border-color:var(--accent);background:var(--accent-2);color:var(--accent-2-ink)}.mk-wrap{flex-wrap:wrap}</style>"""

/** The live summary and the cap: counts from the ticks (an artist's or album's songs are on its box), nothing read again. */
private const val SPLIT_SCRIPT = """<script>(function(){var S=document.querySelector('.mk-split');if(!S)return;var f=S.closest('form'),d=S.dataset,N='987654',total=+d.total,cap=+d.cap;
function songs(n){return n==1?d.song:d.songs.replace(N,n)}
function esc(s){var e=document.createElement('i');e.textContent=s;return e.innerHTML}
function upd(){var by=(f.querySelector('input[name=splitby]:checked')||{}).value,keep=(f.querySelector('input[name=rest]:checked')||{}).value!=='drop';
var base=(f.elements.name&&f.elements.name.value.trim())||d.base,rows=[],used=0;
if(by==='artist'||by==='album'){var bs=[].slice.call(S.querySelectorAll('input[name='+by+']')),on=bs.filter(function(b){return b.checked}),max=cap-(keep?1:0);
bs.forEach(function(b){b.disabled=!b.checked&&on.length>=max});on.forEach(function(b){rows.push([d.named.replace('{b}',base).replace('{v}',b.value),+b.dataset.n])})}
else if(by==='songs'){var c={};[].slice.call(S.querySelectorAll('.mk-grid input:checked')).forEach(function(r){if(r.value)c[r.value]=(c[r.value]||0)+1});
Object.keys(c).sort().forEach(function(k){var nm=f.elements['part'+k];rows.push([(nm&&nm.value.trim())||d.part.replace('{b}',base).replace(N,k),c[k]])})}
else if(by==='size'){var n=parseInt(f.elements.size.value,10)||0;if(n>0)for(var i=0,k=1;i<total;i+=n,k++)rows.push([d.part.replace('{b}',base).replace(N,k),Math.min(n,total-i)])}
rows.forEach(function(r){used+=r[1]});var rn=document.getElementById('mk-restn');
if(by&&by!=='size'){if(rn)rn.textContent=total-used;if(keep&&total-used>0)rows.push([d.rest.replace('{b}',base),total-used])}
var sum=document.getElementById('mk-sum');if(!by||!rows.length){sum.innerHTML='';return}
sum.innerHTML='<b>'+esc(rows.length==1?d.one:d.many.replace(N,rows.length))+'</b><ul>'+rows.map(function(r){return '<li>'+esc(r[0])+' <span class="muted">· '+esc(songs(r[1]))+'</span></li>'}).join('')+'</ul>'}
f.addEventListener('input',upd);f.addEventListener('change',upd);upd();
if(!window.CSS||!CSS.supports||!CSS.supports('selector(:has(a))')){S.classList.add('mk-old');
var show=function(){var o=f.querySelector('input[name=op]:checked');d.op=o&&o.value==='split'?'split':'';d.by=(f.querySelector('input[name=splitby]:checked')||{}).value||'';
[].forEach.call(S.querySelectorAll('.mk-choice'),function(l){l.classList.toggle('on',l.querySelector('input').checked)})};f.addEventListener('change',show);show()}})()</script>"""

/** The options of the playlist page's form; the op as the API knows it. */
private fun Web.makeOptions(r: Web.Req, playlist: Playlist): Pair<String, PlaylistMake.Options> {
    val formOp = r.form["op"].orEmpty()
    val base = r.form["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: playlist.name
    val splitBy = r.form["splitby"]?.trim().orEmpty()
    // The songs in no part: one more playlist ("part", and the old form's "on") or left out.
    val restAsPart = r.form["rest"] == "on" || r.form["rest"] == "part"
    val parts = when {
        // The form before "Split by": a part per number, picked by "N:a|l|s:value".
        formOp == "splitby" -> {
            val picks = r.rawForm.filter { it.first == "pick" && it.second.isNotEmpty() }.mapNotNull { (_, v) -> v.split(':', limit = 3).takeIf { it.size == 3 } }
            val used = picks.mapNotNull { it[0].toIntOrNull() }.filter { it in 1..5 }.toSet()
            used.sorted().map { n ->
                val mine = picks.filter { it[0] == "$n" }
                PlaylistMake.PartSpec(
                    r.form["part$n"], artists = mine.filter { it[1] == "a" }.map { it[2] }.toSet(), albums = mine.filter { it[1] == "l" }.map { it[2] }.toSet(),
                    positions = mine.filter { it[1] == "s" }.mapNotNull { it[2].toIntOrNull() }.toSet(),
                )
            }.ifEmpty { throw IllegalArgumentException(tx("web_give_some_artists_albums_or_songs")) }
        }
        formOp != "split" -> emptyList()
        splitBy == "" -> throw IllegalArgumentException(Texts.t("tools_make_split_by") + ": " + listOf("tools_make_split_artist", "tools_make_split_album", "tools_make_split_songs", "tools_make_split_size_title").joinToString(" / ") { Texts.t(it) } + "?")
        splitBy == "size" -> emptyList()
        // One playlist per ticked artist or album, named after it.
        splitBy == "artist" || splitBy == "album" -> r.rawForm.filter { it.first == splitBy && it.second.isNotBlank() }.map { it.second }.distinct().map { v ->
            PlaylistMake.PartSpec(Texts.t("tools_make_part_named", base, v), artists = if (splitBy == "artist") setOf(v) else emptySet(), albums = if (splitBy == "album") setOf(v) else emptySet())
        }.ifEmpty { throw IllegalArgumentException(Texts.t("tools_make_need_one")) }
        // The songs shared out by hand: "song<position>" = the part's number.
        splitBy == "songs" -> {
            val at = r.rawForm.mapNotNull { (k, v) -> k.removePrefix("song").takeIf { k.startsWith("song") }?.toIntOrNull()?.let { it to v.toIntOrNull() } }.filter { it.second != null }
            at.mapNotNull { it.second }.distinct().sorted().map { n ->
                PlaylistMake.PartSpec(r.form["part$n"]?.trim()?.takeIf { it.isNotEmpty() } ?: Texts.t("tools_make_part_name", base, n), positions = at.filter { it.second == n }.map { it.first }.toSet())
            }.ifEmpty { throw IllegalArgumentException(Texts.t("tools_make_need_one")) }
        }
        else -> throw IllegalArgumentException("\"splitby\" is one of artist, album, songs, size.")
    }
    if (parts.isNotEmpty() && formOp == "split") {
        if (parts.size + (if (restAsPart) 1 else 0) > PlaylistOps.MAX_PARTS) throw IllegalArgumentException(Texts.t("tools_make_too_many", PlaylistOps.MAX_PARTS))
        if (!PlaylistOps.canSplit(parts.size, restAsPart)) throw IllegalArgumentException(Texts.t("tools_make_need_two"))
    }
    val by = PlaylistMake.sortKey(r.form["by"]) ?: PlaylistOps.SortKey.ARTIST
    val op = if (formOp == "splitby") "split" else formOp
    return op to PlaylistMake.Options(
        size = if (formOp == "split" && splitBy == "size") r.form["size"]?.trim()?.toIntOrNull() else null, sort = by,
        then = PlaylistMake.sortKey(r.form["then"], "then")?.takeIf { op == "sort" }, group = PlaylistMake.groupKey(r.form["group"]) ?: PlaylistOps.GroupKey.ARTIST,
        dropDuplicates = r.form["dedupe"] == "on", parts = parts, restAsPart = restAsPart,
        restName = if (formOp == "split") Texts.t("tools_make_rest_name", base) else null,
        sizePartName = if (formOp == "split") { n -> Texts.t("tools_make_part_name", base, n) } else null,
        keep = op == "merge" && r.form["keep"] == "on",
    )
}

internal fun Web.makePost(r: Web.Req, p: MusicProvider, playlist: Playlist, back: String) {
    val with = r.rawForm.filter { it.first == "with" }.map { it.second }
    val opts = runCatching { makeOptions(r, playlist) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") }
    if (r.form["preview"] == "1") {
        val res = previewMake(p, playlist, opts.first, with, opts.second, r.form["name"])
        return res.fold({ (before, after) ->
            // The same form again, every field kept, to make what was shown.
            val again = r.rawForm.filter { it.first != "preview" }.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }
            // First the result in plain words: what will be created, each with its songs; then the lists.
            val result = """<div class="card"><h2>${h(Texts.plural("tools_make_will_create", after.size, after.size))}</h2><ul>${after.joinToString("") { (n, t) -> """<li><b>${h(n)}</b> <span class="muted">· ${h(Texts.plural("tools_make_n_songs", t.size, t.size))}</span></li>""" }}</ul></div>"""
            val make = if (after.size > 1) Texts.plural("tools_make_run_n", after.size, after.size) else tx("web_make_it")
            send(r.ex, 200, page(tx("preview_title", playlist.name), result + previewHtml(before, after) +
                """<form method="post" action="$back" class="card">$again<p><button>${h(make)}</button> <a class="button secondary" href="$back">${th("nav_back")}</a></p></form>""", wide = true))
        }, { redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") })
    }
    if (opts.second.keep) return keepPost(r, p, playlist, back)
    startMake(p, playlist, opts.first, with, opts.second, r.form["name"])
        .fold({ redirect(r.ex, "/tools/task/${q(it.id)}") }, { redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") })
}

/**
 * "Before | after" side by side; on a narrow screen one at a time, with two tabs (radio buttons and
 * CSS, no JavaScript).
 */
internal fun previewHtml(before: List<Pair<String, List<Track>>>, after: List<Pair<String, List<Track>>>): String {
    fun list(groups: List<Pair<String, List<Track>>>) = if (groups.isEmpty()) """<p class="muted">${th("web_nothing")}</p>""" else groups.joinToString("") { (name, tracks) ->
        val shown = tracks.take(500)
        """<h3>${h(name)} <span class="muted">· ${th("web_songs", tracks.size)}</span></h3><ol>${shown.joinToString("") { t -> "<li>${h(t.artists.firstOrNull().orEmpty())} - ${h(t.title)}${if (t.album.isNotBlank()) """ <span class="muted">· ${h(t.album)}</span>""" else ""}</li>" }}</ol>""" +
            if (tracks.size > shown.size) """<p class="muted">${th("web_and_more_2", tracks.size - shown.size)}</p>""" else ""
    }
    return """<style>.ba-tabs{display:none}.ba{display:grid;grid-template-columns:1fr 1fr;gap:12px}.ba ol{padding-left:1.6em;margin:0}
@media (max-width:720px){.ba-tabs{display:flex;gap:8px;margin-bottom:8px}.ba{grid-template-columns:1fr}#ba-b:checked~.ba .ba-after,#ba-a:checked~.ba .ba-before{display:none}}
.ba-tabs label{padding:6px 14px;border-radius:16px;border:1px solid currentColor;cursor:pointer}#ba-b:checked~.ba-tabs label[for=ba-b],#ba-a:checked~.ba-tabs label[for=ba-a]{font-weight:bold}</style>
<div class="card"><input type="radio" name="ba" id="ba-b" checked hidden><input type="radio" name="ba" id="ba-a" hidden>
<div class="ba-tabs" role="tablist"><label for="ba-b">${th("tools_make_before")}</label><label for="ba-a">${th("tools_make_after")}</label></div>
<div class="ba"><section class="ba-before"><h2>${th("tools_make_before")}</h2>${list(before)}</section><section class="ba-after"><h2>${th("tools_make_after")}</h2>${list(after)}</section></div></div>"""
}

private fun JsonObject.strings(k: String): Set<String> = ((this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull(text(k))).map { it.trim() }.filter { it.isNotEmpty() }.toSet()

private fun trackJson(t: Track) = buildJsonObject { put("id", t.id); put("title", t.title); put("artist", t.artists.firstOrNull().orEmpty()); put("album", t.album) }

/** POST /services/{service}/playlists/{playlist}/new */
internal fun Web.apiMake(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!(rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "new" && method == "POST")) return false
    val p = com.xlollx.songport.providers.Providers.byId(rest[1])?.takeIf { !it.requiresAuth || it.isConnected(env) } ?: return true.also { error(404, "No connected service with that id: see GET /api/v1/services.") }
    val b = body() ?: return true.also { error(400, "Send JSON: {\"op\": \"copy\" | \"merge\" | \"split\" | \"sort\" | \"group\" | \"shuffle\", ...}.") }
    val all = runCatching { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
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
    }.getOrElse { return true.also { _ -> error(400, it.message ?: tx("web_error")) } }
    if (b.flag("preview") == true) {
        previewMake(p, first, op, with, opts, b.text("name")).fold({ (before, after) ->
            json(200, buildJsonObject {
                put("before", JsonArray(before.map { (n, t) -> buildJsonObject { put("name", n); put("tracks", JsonArray(t.map(::trackJson))) } }))
                put("after", JsonArray(after.map { (n, t) -> buildJsonObject { put("name", n); put("tracks", JsonArray(t.map(::trackJson))) } }))
            })
        }, { error(400, it.message ?: tx("web_error")) })
        return true
    }
    startMake(p, first, op, with, opts, b.text("name"))
        .fold({ json(202, buildJsonObject { put("task", it.id) }) }, { error(400, it.message ?: tx("web_error")) })
    return true
}
