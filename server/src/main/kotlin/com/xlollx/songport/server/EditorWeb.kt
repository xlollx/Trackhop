package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.plugins.PluginSources
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.PlaylistSearch
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.sync.WrongSource

/**
 * The form of a sync, new or being changed, as the app's editor (ui/SyncsScreen.kt): three numbered cards, Source, Target
 * and Options; a playlist shown with its picture, its service and its length, and "Change", which opens the page where one
 * is chosen ([pickPage]: the services in a row, a search, the playlists with their pictures). That page is asked for with
 * every field of the form in its address and gives them back with the playlist chosen, so nothing typed is lost, nothing
 * is kept on the server and no script is needed. On a wide window a new sync keeps its menus: see [NewSyncForm.settled].
 */

/** What is typed in the form this page came from. */
internal fun Web.typedIn(r: Web.Req): NewSyncForm = NewSyncForm(NewSyncForm.settled(parsePairs(r.ex.requestURI.rawQuery.orEmpty())))

/** One of the form's numbered cards. On a wide window it is only a part of the one card. */
internal fun step(n: Int, title: String, help: String, body: String, /** "ph" where a wide window has another look. */ only: String = ""): String =
    """<section class="step"><h3 class="st-h $only"><b>$n</b><span>${th(title)}</span>$help</h3>$body</section>"""

/** The field a playlist is chosen in: its picture, its name, where it is and how long; the whole of it leads to [pick] for the end [which] ("src", "dst"). Null [pick]: it stays the one it is. */
internal fun Web.playlistField(which: String, pick: String?, provider: MusicProvider?, title: String?, sub: String, thumb: String, placeholder: String = tx("editor_choose_playlist"), label: String = tx("editor_playlist")): String {
    val inside = """$thumb<span class="pf-t"><small>${h(label)}</small>${if (title != null) "<b>${h(title)}</b>" else "<span>${h(placeholder)}</span>"}""" +
        (if (provider == null || title == null) "" else """<small class="pf-w">${logo(provider.id, 16)}<span>${h(sub)}</span></small>""") + "</span>" +
        (if (pick == null) "" else if (title != null) """<i>${th("share_sheet_change")}</i>""" else """<i class="open" aria-hidden="true"></i>""")
    return if (pick == null) """<div class="pf">$inside</div>""" else """<button class="pf" formaction="${h(pick)}" formmethod="get" formnovalidate name="$PICK" value="$which">$inside</button>"""
}

/** "Spotify · 60 tracks". */
internal fun Web.whereSaid(p: MusicProvider?, tracks: Int): String = listOfNotNull(p?.label(env), tracksSaid(tracks).takeIf { it.isNotEmpty() }).joinToString(" · ")

/** Asks [pickPage] for one end of the sync. */
private const val PICK = "pick"
/** Its own fields: the service looked at, the words searched for, the library's part, a pasted link, "read again". */
private val PICK_OWN = arrayOf(PICK, "svc", "q", "lib", "fold", "link", "again", NewSyncForm.KEPT, "err")
private const val LINK = "link:"

/** The services a sync can read from: those added and connected, those that open public links, File, the web plugins and the user's own ([with]: one more, a page sent here with it). */
internal fun Web.sourceServices(with: MusicProvider? = null): List<MusicProvider> =
    (multiConnectors().filter(::usable).filter { !RadioConnectors.isRadio(it.id) || env.may(Permissions.RADIO) } +
        Providers.services().filter { it.opensPublicLinks || it is LocalFilesProvider } + listOfNotNull(with?.takeIf(::usable)) + Providers.pluginSourcesOffered() + Providers.diySourcesOffered().filter(::usable))
        .distinctBy { it.id }

/** Only a pasted link can be the source there (SoundCloud without an account too). */
internal fun Web.onlyLinks(p: MusicProvider): Boolean = p.linkOnly || p.opensPublicLinks && !usable(p)

/** Links are read there beside the account's own playlists. */
internal fun Web.alsoLinks(p: MusicProvider): Boolean = p.opensPublicLinks || Providers.plugins()?.readsLinks(p.id) == true

/** One end as the form shows it. */
internal class EditorEnd(val provider: MusicProvider?, val id: String, val name: String?, val tracks: Int = -1, val link: String = "")

/** The source [typed]: its playlist's name and length from what was read a moment ago. */
internal fun Web.sourceEnd(p: MusicProvider?, typed: NewSyncForm): EditorEnd {
    val id = typed["srcPlaylist"]; val link = typed["srcLink"]
    if (p != null && link.isNotBlank()) return shelf.opened(p.id, link).let { EditorEnd(p, id, it?.name?.takeIf(String::isNotBlank) ?: link, it?.trackCount ?: -1, link) }
    if (p == null || id.isEmpty()) return EditorEnd(p, "", null)
    val known = shelf.find(p.id, id) ?: runCatching { runBlocking { shelf.lists(env, p, PlaylistShelf.KEEP) } }.let { read ->
        // Read, and it is not there: nothing is chosen, and what the address said is not repeated.
        if (read.isSuccess) read.getOrThrow().from.firstOrNull { it.id == id } ?: return EditorEnd(p, "", null) else null
    }
    return EditorEnd(p, id, known?.let { playlistSaid(id, it.name) } ?: playlistSaid(id, id), known?.trackCount ?: -1)
}

internal fun Web.targetEnd(p: MusicProvider?, typed: NewSyncForm): EditorEnd {
    val id = typed["dstPlaylist"].takeIf { it != NewSyncForm.NONE }.orEmpty()
    val known = if (p == null || id.isEmpty()) null else shelf.find(p.id, id)
    return EditorEnd(p, id, if (id.isEmpty()) null else playlistSaid(id, known?.name ?: id), known?.trackCount ?: -1)
}

/** Card 1. [wide]: the menu of a wide window. */
internal fun Web.sourceStep(end: EditorEnd, pick: String?, wide: String): String {
    val sub = listOfNotNull(whereSaid(end.provider, end.tracks).takeIf { it.isNotEmpty() }, tx("editor_source_link").takeIf { end.link.isNotEmpty() }).joinToString(" · ")
    return step(1, "editor_source", Help.button("source"), """<div class="${if (wide.isEmpty()) "" else "ph"}">${playlistField("src", pick, end.provider, end.name, sub, playlistThumb(end.provider?.id, end.id, end.name, end.provider?.isLikes(end.id) == true))}</div>$wide""", if (wide.isEmpty()) "" else "ph")
}

/**
 * Card 2: the playlist, or a new one with the switch "Create a new playlist" and its name. Both are here, and the switch
 * shows the one it says, with no script. [none]: an existing one is wanted, and none is chosen yet.
 */
internal fun Web.targetStep(end: EditorEnd, none: Boolean, pick: String?, newName: String, sourceName: String?, wide: String): String {
    val p = end.provider
    val only = if (wide.isEmpty()) "" else "ph"
    if (p == null) return step(2, "editor_target", Help.button("target"), """<div class="$only">${playlistField("dst", pick, null, null, "", playlistThumb(null, null, null))}</div>$wide""", only)
    val can = p.canCreatePlaylists
    val new = end.id.isEmpty() && !none && can
    fun off(o: Boolean) = if (o) " t-off" else ""
    val old = playlistField("dst", pick, p, end.name, whereSaid(p, end.tracks), playlistThumb(p.id, end.id, end.name, p.isLikes(end.id)))
    val fresh = playlistField("dst", pick, p, newName.ifBlank { sourceName ?: tx("editor_new_playlist") }, p.label(env), NEW_THUMB)
    val switch = if (pick == null) "" else """<div class="$only"><label class="check"><input type="checkbox" name="${NewSyncForm.PHONE}new"${if (new) " checked" else ""}${if (can) "" else " disabled"}> <span>${th("editor_new_playlist")}</span>${Help.button("new")}</label></div>""" +
        if (can) "" else """<p class="muted ph">${h(env.text("error_create_unsupported", p.label(env)))}</p>"""
    val name = if (!can || pick == null) "" else """<div class="t-name${off(!new)}"><label for="newName">${th("editor_new_playlist_name")}</label><input type="text" id="newName" name="newName" value="${h(newName)}" placeholder="${h(sourceName.orEmpty())}"><p class="muted">${th("editor_new_playlist_name_hint")}</p></div>"""
    return step(2, "editor_target", Help.button("target"), """<div class="$only"><div class="t-old${off(new)}">$old</div><div class="t-new${off(!new)}">$fresh</div></div>$wide$switch$name""", only)
}

/** What the form had for the destination when it was made, for [NewSyncForm.settled]. */
internal fun wasTarget(id: String): String = """<input type="hidden" name="${NewSyncForm.WAS}dstPlaylist" value="${h(id)}">"""

/** The colours to choose from: the app's row of dots. The one [job] wears is ticked. */
internal fun Web.swatches(job: SyncJob?): String {
    val labels = env.store.data.settings.labels
    val label = job?.label ?: job?.color?.takeIf { it in Html.JOB_COLORS }
    fun dot(value: String, on: Boolean, name: String, style: String, none: Boolean = false) =
        """<label title="${h(name)}"><input type="radio" name="color" value="${h(value)}"${if (on) " checked" else ""} aria-label="${h(name)}"><span class="dot${if (none) " none" else ""}"${if (style.isEmpty()) "" else """ style="background:${h(style)}""""}></span></label>"""
    val own = Html.customColor(job?.color).takeIf { job?.label == null }
    return """<div class="swatches" id="colour">${dot("", job?.color == null, tx("account_color_none"), "", none = true)}${Html.JOB_COLORS.entries.joinToString("") { (k, v) -> dot(k, label == k, labels.firstOrNull { it.id == k }?.name?.takeIf { it.isNotEmpty() } ?: colourSaid(k), v.first) }}${labels.filter { !Labels.isBase(it.id) }.joinToString("") { l -> dot("label:${l.id}", label == l.id, l.name, l.color) }}<label title="${th("job_color_custom")}"><input type="radio" name="color" value="custom"${if (own != null) " checked" else ""} aria-label="${th("job_color_custom")}"><input type="color" name="customColor" value="${h((own ?: "#0B84E8").lowercase())}" aria-label="${th("web_pick_your_own_colour")}" onchange="this.previousElementSibling.checked=true"></label></div>"""
}

/** Colour and tags on the editor's Options. The colour's name is not here (as in the app: it is under Style), so it is left alone. */
internal fun Web.lookFields(job: SyncJob?): String =
    """<label>${th("job_color")}</label>${swatches(job)}<input type="hidden" name="tagged" value="1">""" +
        fold("tags", tx("tags_title"), job?.tags?.entries?.joinToString(" · ") { (k, v) -> if (v.isEmpty()) k else "$k: $v" }.orEmpty(), job?.tags?.isNotEmpty() == true,
            """<label for="tags" class="wd">${th("tags_title")}</label><p class="muted ph">${th("tags_hint")}</p><input type="text" id="tags" name="tags" value="${h(job?.tags?.let(::tagsTyped).orEmpty())}" placeholder="genre=metal, mood=gym, kids" aria-label="${th("tags_title")}"><p class="muted">${th("web_separated_by_commas_the_value_after", usedTags(job))}</p>""")

internal fun tagsTyped(tags: Map<String, String>): String = tags.entries.joinToString(", ") { (k, v) -> if (v.isEmpty()) k else "$k=$v" }

internal fun tagsOf(text: String?): Map<String, String> = Labels.cleanTags(text.orEmpty().split(',').mapNotNull { Labels.parseTag(it) }.associate { it.first to it.second.orEmpty() })

/** A part folded on a phone until its name is tapped, as the app's; on a wide window always open. No script: a box without a name, which sends nothing. */
internal fun fold(id: String, title: String, about: String, open: Boolean, body: String): String =
    """<div class="fold"><input type="checkbox" class="ph fold-c" id="fold-$id" aria-label="${h(title)}"${if (open) " checked" else ""}><label class="ph fold-t" for="fold-$id"><span><b>${h(title)}</b>${if (about.isEmpty()) "" else "<small>${h(about)}</small>"}</span></label><div class="fold-b">$body</div></div>"""

/** A box's words: [wide] on a wide window, and on a phone the app's own, a title with a line under it. */
internal fun words(wide: String, title: String, about: String = ""): String =
    """<span class="wd">$wide</span><span class="ph tt">${h(title)}${if (about.isEmpty()) "" else "<small>${h(about)}</small>"}</span>"""

/** The chips a phone has for how often: the app's six. The rest is the menu's, which a script turns into the app's slider. */
internal fun Web.whenChips(every: Int, days: List<Int>, manual: Boolean): String {
    val now = when { days.size >= 2 -> NewSyncForm.DAYS; days.size == 1 || every >= 10080 -> "10080"; every in listOf(0, 60, 360, 1440) -> "$every"; else -> "" }
    fun chip(v: String, text: String) = """<label class="check day"><input type="radio" name="${NewSyncForm.PHONE}when" value="$v"${if (v == now) " checked" else ""}> <span>${h(text)}</span></label>"""
    return """<div class="ph chips-w" role="group" aria-label="${th("editor_schedule")}">""" +
        (if (manual) chip("0", tx("schedule_manual")) else "") + chip("60", tx("schedule_hourly")) + chip("360", tx("timing_every_hours", 6)) + chip("1440", tx("schedule_daily")) + chip("10080", tx("schedule_weekly")) + chip(NewSyncForm.DAYS, tx("timing_custom_days")) +
        """</div><input type="hidden" name="${NewSyncForm.WAS}when" value="$now"><input type="hidden" name="${NewSyncForm.WAS}every" value="$every">"""
}

/** The schedule of a form: a saved one, where there are some, or the timing set by hand; on a phone one or the other, as in the app. */
internal fun Web.scheduleFields(job: SyncJob?, every: Int = 1440): String {
    val title = """<h4 class="ph sub"><span>${th("editor_schedule")}</span>${Help.button("schedule")}</h4>"""
    val saved = savedScheduleField(job)
    if (saved.isEmpty()) return title + timingFields(job, every = every)
    val linked = job?.scheduleId.orEmpty()
    fun tab(v: String, text: String, on: Boolean) = """<label><input type="radio" name="${NewSyncForm.PHONE}sched" value="$v"${if (on) " checked" else ""}><span>${th(text)}</span></label>"""
    return """$title<div class="sched"><div class="ph seg">${tab("saved", "sched_saved_tab", linked.isNotEmpty())}${tab("hand", "sched_by_hand_tab", linked.isEmpty())}</div><input type="hidden" name="${NewSyncForm.WAS}scheduleId" value="${h(linked)}"><div class="s-saved">$saved</div>${timingFields(job, every = every)}</div>"""
}

/** The tags other syncs use, as a hint under the field. */
internal fun Web.usedTags(job: SyncJob?): String {
    val others = env.store.data.jobs.filter { it.id != job?.id }
    val used = Labels.keysInUse(others).joinToString(", ") { k -> Labels.valuesInUse(others, k).let { vs -> if (vs.isEmpty()) k else vs.joinToString(", ") { "$k=$it" } } }
    return if (used.isEmpty()) "" else " ${th("web_in_use", h(used))}"
}

// ------------------------------------------------------------------ which two playlists

/** The playlist a pasted [link] opens on [p], read now; throws what to say when it is not one, or is private. */
internal fun Web.linkedOn(p: MusicProvider, link: String): Playlist {
    val path = runBlocking { linkedPlaylist(p, link) } ?: throw IllegalArgumentException(wrongSourceHint(p, link) ?: tx("web_not_a_link_to_a_public", p.label(env)))
    return runBlocking { p.playlistInfo(env, path) }.also { shelf.open(p.id, link, it) }
}

/**
 * The two playlists [form] names, each one its service lists: an id is also a path or a part of an address for some
 * services (a file's name), never something typed in. [job]: the sync being changed, whose own two are not asked about
 * again. Throws with what to say.
 */
internal fun Web.endsOf(form: Map<String, String>, job: SyncJob? = null): Pair<PlaylistRef, PlaylistRef> {
    fun <T> ask(p: MusicProvider, block: suspend () -> T): T = runCatching { runBlocking { block() } }.getOrElse { throw IllegalArgumentException("${p.label(env)}: ${it.message}") }
    val link = form["srcLink"].orEmpty().trim()
    val srcId = form["srcPlaylist"].orEmpty()
    val source = if (job != null && ("src" !in form || form["src"] == job.source.provider && (if (link.isEmpty()) srcId == job.source.playlistId else link == job.source.link))) job.source else {
        val src = Providers.byId(form["src"].orEmpty()) ?: throw IllegalArgumentException(tx("web_pick_a_source"))
        if (onlyLinks(src) || link.isNotEmpty()) linkedOn(src, link).let { PlaylistRef(src.id, it.id, it.name, link = link.takeIf { usable(src) && !alsoLinks(src) }) }
        else {
            if (srcId.isBlank()) throw IllegalArgumentException(tx("web_pick_a_playlist"))
            val name = ask(src) { (src.libraryEntries(env, false) + src.playlists(env)).firstOrNull { it.id == srcId }?.name } ?: throw IllegalArgumentException(tx("web_pick_a_playlist"))
            PlaylistRef(src.id, srcId, name)
        }
    }
    val dst = Providers.byId(form["dst"] ?: job?.target?.provider.orEmpty()) ?: throw IllegalArgumentException(tx("web_pick_a_destination"))
    val dstId = form["dstPlaylist"].orEmpty()
    val newName = form["newName"].orEmpty().trim()
    if (dstId == NewSyncForm.NONE || dstId.isBlank() && !dst.canCreatePlaylists) throw IllegalArgumentException(tx("web_pick_a_playlist"))
    // As in the app: two playlists of one account are fine (an archive of Discover Weekly), and so are two accounts of one
    // service (two Jellyfin servers); one playlist onto itself is not.
    if (source.provider == dst.id && dstId == source.playlistId) throw IllegalArgumentException(env.text("error_same_playlist"))
    val same = job != null && ("dst" !in form || form["dst"] == job.target.provider && dstId == job.target.playlistId.orEmpty())
    val target = when {
        same && (dstId.isNotBlank() || newName.isEmpty()) -> job!!.target
        dstId.isBlank() -> PlaylistRef(dst.id, null, newName.ifEmpty { source.playlistName })
        else -> PlaylistRef(dst.id, dstId, ask(dst) { (dst.libraryEntries(env, true) + dst.playlists(env).filter { it.ownedByMe }).firstOrNull { it.id == dstId }?.name } ?: throw IllegalArgumentException(tx("web_pick_a_playlist")))
    }
    return source to target
}

/** [job] with these two playlists: what its last run knew of the others is no longer about them. */
internal fun movedTo(job: SyncJob, ends: Pair<PlaylistRef, PlaylistRef>): SyncJob =
    if (job.source == ends.first && job.target == ends.second) job else job.copy(source = ends.first, target = ends.second, sourceVersion = null, targetVersion = null)

// ------------------------------------------------------------------ the page where one is chosen

/** The playlists of [service] already in the syncs, the newest sync first: "Recent". */
private fun Web.recentIds(service: String): List<String> =
    env.store.data.jobs.asReversed().flatMap { listOf(it.source, it.target) }.filter { it.provider == service }.mapNotNull { it.playlistId }.distinct()

/** One row of a list to choose from: a button that sends [name]=[value] with the rest of its form. */
internal fun pickRow(name: String, value: String, thumb: String, title: String, about: String, on: Boolean = false, off: Boolean = false, within: String = "", mine: Boolean = true): String =
    """<button class="plr${if (on) " on" else ""}" name="${h(name)}" value="${h(value)}"${if (on) " aria-current=\"true\"" else ""}${if (off) " disabled" else ""}${if (within.isEmpty()) "" else """ data-in="${h(within)}""""}${if (mine) "" else " data-others"}>$thumb<span><b>${h(title)}</b>${if (about.isEmpty()) "" else "<small>${h(about)}</small>"}</span></button>"""

/** What is chosen from: a list of a service's playlists, with its search and, where the service has them, the two parts. */
internal class PickList(
    val provider: MusicProvider, val playlists: List<Playlist>, val field: String, val chosen: String,
    /** Where a choice goes, where the search and the parts go (this page), and the fields that travel with either. */
    val action: String, val here: String, val hidden: String, val query: String, val library: Boolean,
    /** Rows of the page's own above the list ("Create a new playlist"), and after it. */
    val first: String = "", val last: String = "", val post: Boolean = false,
    /** What a row says under its name besides its length; null for a playlist that can be chosen as any other. */
    val note: (Playlist) -> String? = { null },
    /** The folder looked in, by its id; empty: all of them. */
    val folder: String = "",
)

internal fun Web.pickList(l: PickList): String {
    fun section(p: Playlist) = MusicProvider.isLibrary(p.id) && p.id != MusicProvider.LIKED_ID
    val (library, own) = l.playlists.partition(::section)
    val inLibrary = l.library && library.isNotEmpty()
    val shown = if (inLibrary) library else own
    val folders = if (inLibrary) emptyList() else PlaylistFolders.groups(own)
    val within = folders.firstOrNull { it.id == l.folder }
    val found = PlaylistSearch.filter(within?.playlists ?: shown, l.query, { it.ownedByMe }) { listOf(playlistSaid(it.id, it.name), PlaylistFolders.path(it.folders)).joinToString(" ").trim() }
    fun row(p: Playlist): String {
        val name = playlistSaid(p.id, p.name)
        return pickRow(l.field, p.id, playlistThumb(l.provider.id, p.id, p.name.ifBlank { name }, l.provider.isLikes(p.id)), name, listOfNotNull(l.note(p), PlaylistFolders.path(p.folders).takeIf { it.isNotEmpty() }, tracksSaid(p.trackCount).takeIf { it.isNotEmpty() }).joinToString(" · "), p.id == l.chosen, within = PlaylistFolders.path(p.folders), mine = p.ownedByMe)
    }
    val svc = """<input type="hidden" name="svc" value="${h(l.provider.id)}">"""
    val search = if (l.playlists.size <= 6 && l.query.isEmpty()) "" else
        """<div class="pl-find">${PhoneLook.icon("search")}<input type="search" name="q" value="${h(l.query)}" placeholder="${th("unmatched_search")}" aria-label="${th("unmatched_search")}" autocomplete="off" data-rows><button class="secondary">${th("sonic_find")}</button></div>""" +
            if (own.all { it.ownedByMe }) "" else """<p class="muted pl-own">${th("search_owner_hint", PlaylistSearch.MINE)}</p>"""
    fun part(lib: Boolean, text: String) = """<button class="chip${if (lib == inLibrary) " on" else ""}" name="lib" value="${if (lib) "1" else "0"}"${if (lib == inLibrary) " aria-current=\"true\"" else ""}>${th(text)}</button>"""
    val parts = if (library.isEmpty()) "" else """<div class="chips">${part(false, "editor_section_playlists")}${part(true, "editor_section_library")}</div>"""
    fun fold(id: String, text: String) = """<button class="chip${if (id == within?.id.orEmpty()) " on" else ""}" name="fold" value="${h(id)}"${if (id == within?.id.orEmpty()) " aria-current=\"true\"" else ""}>${h(text)}</button>"""
    val chips = if (folders.isEmpty()) "" else """<div class="chips">${fold("", env.text("folder_all"))}${folders.joinToString("") { fold(it.id, it.name) }}</div>"""
    // The folder looked in stays while its playlists are searched; a chip pressed comes after it, and counts.
    val inFold = if (within == null) "" else """<input type="hidden" name="fold" value="${h(within.id)}">"""
    val tools = if (search.isEmpty() && parts.isEmpty() && chips.isEmpty()) "" else """<form method="get" action="${h(l.here)}" role="search">${l.hidden}$svc$inFold$search$parts$chips</form>"""
    val recent = if (l.query.isNotBlank() || within != null || inLibrary || shown.size < 8) emptyList() else recentIds(l.provider.id).mapNotNull { id -> shown.firstOrNull { it.id == id } }.take(3)
    return """$tools<form method="${if (l.post) "post" else "get"}" action="${h(l.action)}" class="pl-list" data-list>${l.hidden}${if (l.post) "" else """<input type="hidden" name="${NewSyncForm.KEPT}" value="1">"""}${if (l.query.isBlank()) l.first else ""}""" +
        (if (recent.isEmpty()) "" else """<div data-recent><h3 class="pl-h">${th("picker_recent")}</h3>${recent.joinToString("") { row(it) }}<h3 class="pl-h">${th("picker_all", shown.size)}</h3></div>""") +
        """<div data-all>${found.joinToString("") { row(it) }}</div><p class="muted pl-none"${if (found.isEmpty()) "" else " hidden"}>${th(if (shown.isEmpty()) "transfer_none" else "unmatched_no_results")}</p>${if (l.query.isBlank()) l.last else ""}</form>"""
}

/** The services in a row, as the app's: each a button that opens its list here. */
private fun Web.serviceStrip(here: String, hidden: String, services: List<MusicProvider>, now: String, link: Boolean, more: String): String {
    fun tile(id: String, name: String, mark: String) = """<button class="tile-s${if (id == now) " on" else ""}" name="svc" value="${h(id)}"${if (id == now) " aria-current=\"true\"" else ""}>$mark<span>${h(name)}</span></button>"""
    return """<form method="get" action="${h(here)}" class="strip">$hidden${services.joinToString("") { tile(it.id, it.label(env), logo(it.id, 48)) }}${if (link) tile(LINK, tx("editor_source_link"), """<span class="mk-s">${PhoneLook.icon("link")}</span>""") else ""}$more</form>"""
}

/** What did not answer, with the ways on: again, and its sign-in. */
internal fun Web.pickFailed(p: MusicProvider, why: String?, again: String): String =
    """<div class="card err"><p>${h(p.label(env))}: ${h(why ?: tx("web_error"))}</p><p class="actions"><a class="button secondary" href="${h(again)}">${th("artists_retry")}</a>${if (p.requiresAuth) """ <a class="button secondary" href="/connectors/${q(p.id)}">${th("sign_in_again")}</a>""" else ""}</p></div>"""

/** GET /syncs/new/pick and /syncs/{id}/pick: the source or the target of the form whose fields are in the address. */
internal fun Web.pickPage(r: Web.Req, job: SyncJob?) {
    val typed = typedIn(r).without(*PICK_OWN)
    val form = if (job == null) "/syncs/new" else "/syncs/${q(job.id)}/edit"
    val here = if (job == null) "/syncs/new/pick" else "/syncs/${q(job.id)}/pick"
    val target = r.query[PICK] == "dst"
    val end = if (target) "dst" else "src"
    val back = form + "?" + listOf(typed.query(), "${NewSyncForm.KEPT}=1").filter { it.isNotEmpty() }.joinToString("&")
    val src = typed["src"].let { Providers.byId(it) }
    val all = sourceServices(src)
    // The radios and Shazam make syncs of their own kind: from a new sync only.
    val services = (if (target) all.filter { it.canWrite && usable(it) && (typed["srcPlaylist"].isEmpty() || src !is LocalFilesProvider || it.canCreatePlaylists) } else all)
        .filter { job == null && !target || !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM }
    val asked = r.query["svc"] ?: if (!target && typed["srcLink"].isNotBlank() && src?.let(::onlyLinks) != true) LINK else typed[end].takeIf { typed.chosen(end) }
        ?: if (target) services.singleOrNull()?.id.orEmpty() else services.firstOrNull { !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM }?.id.orEmpty()
    val dstOf = typed["dst"].takeIf { it.isNotEmpty() }?.let { "dst=${q(it)}" }.orEmpty()
    if (!target && job == null && RadioConnectors.isRadio(asked)) return redirect(r.ex, "/syncs/radio?connector=${q(asked)}&$dstOf")
    if (!target && job == null && asked == RadioConnectors.SHAZAM) return redirect(r.ex, "/syncs/shazam?$dstOf")
    val p = services.firstOrNull { it.id == asked }
    val body = StringBuilder(notice(r))
    val kept = typed.hidden { false } + """<input type="hidden" name="$PICK" value="$end">"""
    val more = if (target || job != null) """<a class="tile-s" href="/connectors/add"><span class="mk-s">${PhoneLook.icon("add")}</span><span>${th("connect")}</span></a>""" else
        (if (services.none { it.id == RadioConnectors.SHAZAM }) """<a class="tile-s" href="/syncs/shazam?$dstOf"><span class="mk-s">${PhoneLook.icon("search")}</span><span>${th("editor_source_shazam")}</span></a>""" else "") +
            (if (env.may(Permissions.RADIO) && services.none { RadioConnectors.isRadio(it.id) }) """<a class="tile-s" href="/syncs/radio?$dstOf"><span class="mk-s">${PhoneLook.icon("radio")}</span><span>${th("editor_source_radio")}</span></a>""" else "") +
            """<a class="tile-s" href="/connectors/add"><span class="mk-s">${PhoneLook.icon("add")}</span><span>${th("connect")}</span></a>"""
    body.append(serviceStrip(here, kept, services, asked, !target, more))
    val link = r.query["link"].orEmpty().trim()
    if (link.isNotEmpty() && !target) {
        // The playlist it opens is read now: the form shows its name, and a private one is said here.
        runCatching { val on = if (asked == LINK) linkService(link, services) else p ?: throw IllegalArgumentException(tx("web_unknown_service")); on to linkedOn(on, link) }.onSuccess { (on, pl) ->
            return redirect(r.ex, "$form?" + NewSyncForm(typed.without("src", "srcPlaylist", "srcLink").choosing("src").fields + listOf("src" to on.id, "srcPlaylist" to pl.id, "srcLink" to link)).query() + "&${NewSyncForm.KEPT}=1")
        }.onFailure { body.append("""<div class="card err">${h(it.message ?: tx("link_invalid"))}</div>""") }
    }
    fun linkForm(hint: String) = """<form method="get" action="$here" class="card">$kept<input type="hidden" name="svc" value="${h(asked)}"><label for="pick-link">${th("link_paste")}</label><input type="url" id="pick-link" name="link" required value="${h(link.ifEmpty { typed["srcLink"] })}" placeholder="${h(hint)}"><p><button>${th("link_use")}</button></p></form>"""
    if (!target && asked == LINK) body.append(linkForm("https://"))
    else if (!target && p != null && onlyLinks(p)) body.append(linkForm(linkHint(p)))
    else if (p != null) {
        val lists = runCatching { runBlocking { shelf.lists(env, p, if (r.query["again"] == "1") 0 else PlaylistShelf.CHOOSING) } }
        val chosen = typed.takeIf { it[end] == p.id }
        val field = if (target) "dstPlaylist" else "srcPlaylist"
        val hidden = typed.choosing(end).hidden { it == end || it == field || !target && it == "srcLink" }
        lists.exceptionOrNull()?.let { body.append(pickFailed(p, it.message, "$here?${listOf(typed.query(), "$PICK=$end", "svc=${q(p.id)}", "again=1").filter { s -> s.isNotEmpty() }.joinToString("&")}")) }
        val new = if (!target || !p.canCreatePlaylists) "" else pickRow(field, "", NEW_THUMB, tx("editor_new_playlist"), "", on = chosen != null && chosen["dstPlaylist"].isEmpty())
        body.append(pickList(PickList(
            p, lists.getOrNull()?.let { if (target) it.to else runBlocking { shelf.inFolders(env, p, it.from) } }.orEmpty(), field, chosen?.get(field).orEmpty(), form, here,
            hidden + """<input type="hidden" name="$end" value="${h(p.id)}">""" + """<input type="hidden" name="$PICK" value="$end">""", r.query["q"].orEmpty(), r.query["lib"]?.let { it == "1" } ?: (chosen?.get(field)?.let { MusicProvider.isLibrary(it) && it != MusicProvider.LIKED_ID } == true),
            first = new, folder = r.query["fold"].orEmpty(),
        )))
        if (!target && alsoLinks(p)) body.append(linkForm(linkHint(p)))
    }
    send(r.ex, 200, page(tx(if (target) "editor_target" else "editor_source"), body.toString(), back = back))
}

/** The service that opens [link]: among [services], the one its address belongs to; a short link is followed first. */
private fun Web.linkService(link: String, services: List<MusicProvider>): MusicProvider {
    val ref = PlaylistLinks.parse(link) ?: runBlocking { Providers.plugins()?.resolve(env, link) } ?: Regex("""https?://[^\s<>"']+""").find(link)?.value?.let { url ->
        runCatching { runBlocking { com.xlollx.songport.net.Http.follow(url) } }.getOrNull()?.let { PlaylistLinks.parse(it.url) ?: PlaylistLinks.parseAll(it.page).firstOrNull() }
    }
    val on = ref?.let { services.filter { p -> p.serviceId == it.providerId || WrongSource.linkId(p.serviceId) == it.providerId || p.id == it.providerId } }.orEmpty()
    return on.firstOrNull { it.canRead(env, ref!!.playlistId) } ?: on.firstOrNull()
        ?: throw IllegalArgumentException(ref?.let { tx("link_not_connected", Providers.services().firstOrNull { p -> WrongSource.linkId(p.serviceId) == it.providerId }?.displayName ?: it.providerId) } ?: tx("link_invalid"))
}

// ------------------------------------------------------------------ a sync being changed

/** The fields a sync's form shows, from the sync itself. */
private fun formOf(job: SyncJob): List<Pair<String, String>> = listOf(
    "src" to job.source.provider, "srcPlaylist" to job.source.playlistId.orEmpty(), "srcLink" to job.source.link.orEmpty(),
    "dst" to job.target.provider, "dstPlaylist" to job.target.playlistId.orEmpty(), "newName" to if (job.target.playlistId == null) job.target.playlistName else "",
)

/** The sync a form asks for, for the fields that show its choices: [typed] on [job], or on a new one. Never saved. */
internal fun Web.typedJob(r: Web.Req, typed: NewSyncForm, job: SyncJob?, src: MusicProvider?, dst: MusicProvider?): SyncJob {
    val form = Web.Req(r.ex, r.method, r.path, r.query, typed.map, rawForm = typed.fields)
    val base = job ?: SyncJob("", "", PlaylistRef(""), PlaylistRef(""))
    val to = typed["dstPlaylist"].takeIf { it.isNotEmpty() && it != NewSyncForm.NONE }
    val now = base.copy(name = typed["name"], source = if (job?.radio != null) base.source else PlaylistRef(src?.id.orEmpty(), typed["srcPlaylist"], "", link = typed["srcLink"].takeIf { it.isNotEmpty() }), target = PlaylistRef(dst?.id.orEmpty(), to, ""))
    return withMatching(withWeekly(withOwnFiles(withCover(withRatings(withChanges(withSavedSchedule(withTiming(now, form), typed.map), form), form), form), form), form), typed.map)
}

/** GET /syncs/{id}/edit: the app's editor for a sync there is already; back from choosing a playlist it holds what was typed. */
internal fun Web.editPage(r: Web.Req, job: SyncJob) {
    val sent = typedIn(r)
    val typed = NewSyncForm(sent.fields + formOf(job).filter { (k, _) -> sent.fields.none { it.first == k } })
    val id = q(job.id)
    val src = Providers.byId(typed["src"]); val dst = Providers.byId(typed["dst"])
    // The "↔" half follows the other one, a radio its station, a list of the AI's or of the ratings what made it: their ends stay.
    val twin = twinOriginal(job) != null
    val fixed = twin || job.radio != null || job.shazam || job.aiPrompt != null || job.starsOnly
    val was = if ("changes" in typed.map) typedJob(r, typed, job, src, dst) else job
    val name = if (sent["name"].isNotEmpty()) sent["name"] else job.name
    val same = typed["src"] == job.source.provider && typed["srcPlaylist"] == job.source.playlistId.orEmpty()
    val source = if (job.radio != null) EditorEnd(src, "", job.radio!!.station) else if (same && typed["srcLink"] == job.source.link.orEmpty()) EditorEnd(src, typed["srcPlaylist"], playlistSaid(job.source.playlistId, job.source.playlistName), shelf.find(job.source.provider, job.source.playlistId)?.trackCount ?: -1, job.source.link.orEmpty())
        else sourceEnd(src, typed)
    val kept = typed["dst"] == job.target.provider && typed["dstPlaylist"] == job.target.playlistId.orEmpty()
    val target = if (kept && job.target.playlistId != null) EditorEnd(dst, job.target.playlistId!!, playlistSaid(job.target.playlistId, job.target.playlistName), shelf.find(job.target.provider, job.target.playlistId)?.trackCount ?: -1) else targetEnd(dst, typed)
    val pick = "/syncs/$id/pick"
    fun hidden(vararg names: String) = names.joinToString("") { """<input type="hidden" name="$it" value="${h(typed[it])}">""" }
    val ends = (if (fixed) "" else hidden("src", "srcPlaylist", "srcLink")) + (if (twin) "" else hidden("dst", "dstPlaylist") + wasTarget(typed["dstPlaylist"]))
    val body = StringBuilder(notice(r))
    twinOriginal(job)?.let { body.append("""<div class="card">${h(env.text("editor_twin_note", it.name))}</div>""") }
    val options = """<label for="name">${th("editor_name")}</label><input type="text" id="name" name="name" value="${h(name)}">${lookFields(if (sent.fields.any { it.first == "tagged" }) typedLook(typed, job) else job)}""" +
        (if (job.radio != null) """<input type="hidden" name="schedule" value="MANUAL">""" else scheduleFields(was) + synologyField(dst, acked = typed["synologyAck"] == "on") + optionFields(was, src, dst, pair = if (sent["pair"] == "1") (sent["twoWay"] == "on") to (sent["twoWayRemovals"] == "on") else null)) +
        """<input type="hidden" name="enabledIs" value="1"><label class="check"><input type="checkbox" name="enabled"${if (sent["enabledIs"] == "1") (if (sent["enabled"] == "on") " checked" else "") else if (job.enabled) " checked" else ""}> <span>${th("editor_enabled")}</span></label>""" +
        (if (job.radio != null) "" else matchingFields(was, order = false))
    body.append("""<div class="steps"><form method="post" action="/syncs/$id/schedule">${NewSyncForm.ENTER}<div class="card">$ends${sourceStep(source, if (fixed) null else pick, "")}${targetStep(target, typed["dstPlaylist"] == NewSyncForm.NONE, if (twin) null else pick, typed["newName"], source.name, "")}${step(3, "editor_step_options", "", options)}
<p class="pin"><button>${th("web_lidarr_save")}</button> <a class="button secondary" href="/syncs/$id">${th("cancel")}</a></p></div></form></div>""")
    send(r.ex, 200, page(tx("editor_title_edit"), body.toString()))
}

/** The options of a classic sync after its timing: the app's switches. */
internal fun Web.optionFields(was: SyncJob?, src: MusicProvider?, dst: MusicProvider?, new: Boolean = false, pair: Pair<Boolean, Boolean>? = null, first: String = "add"): String =
    changesFields(was, first) + orderField(was, dst) + coverField(was.takeIf { !new }, dst, was) + weeklyField(was, dst, new) + ratingsField(was, src, dst) + ownFilesField(was, src, dst, new) + pairFields(was.takeIf { !new }, pair)

/** [typed]'s colour and tags on [job], for the fields that show them. */
internal fun Web.typedLook(typed: NewSyncForm, job: SyncJob?): SyncJob {
    val base = job ?: SyncJob("", "", PlaylistRef(""), PlaylistRef(""))
    val pick = pickedColour(typed.map)
    return base.copy(color = if (pick == null || Labels.isCustom(pick)) pick else Labels.find(env.store.data.settings.labels, pick)?.color ?: pick, label = pick?.takeUnless { Labels.isCustom(it) }, tags = tagsOf(typed["tags"]))
}

/** Says how often a timing is, for the script that keeps the phone's schedule in step: chips, slider, days. */
internal object WhenScript {
    fun of(body: String): String = if ("class=\"when\"" in body) script() else ""

    /** A step as the app names it, whatever the page's menu says ("Daily", "Every 3 hours"). */
    private fun stepNamed(m: Int): String = when { m <= 0 -> tx("schedule_manual"); m == 60 -> tx("schedule_hourly"); m < 1440 -> tx("timing_every_hours", m / 60); m == 1440 -> tx("schedule_daily"); m < 10080 -> tx("timing_every_days", m / 1440); else -> tx("schedule_weekly") }

    private fun script(): String {
        val days = (1..7).joinToString(",") { "'" + Html.js(java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.FULL, Language.locale)) + "'" }
        val steps = Timing.STEPS.joinToString(",") { "$it:'" + Html.js(stepNamed(it)) + "'" }
        val weekly = Html.js(tx("timing_weekly_on", "%d", "%t")); val at = Html.js(tx("timing_at", "%d", "%t"))
        return """<script>(function(){var D=[$days],S={$steps};
function name(o){return o?S[o.value]||o.text:''}
[].forEach.call(document.querySelectorAll('.when'),function(w){
function all(s){return [].slice.call(w.querySelectorAll(s))}
var sel=w.querySelector('select[name=every]'),range=w.querySelector('.w-range'),said=w.querySelector('.w-said'),time=w.querySelector('input[name=at]'),chips=all('input[name="p.when"]'),boxes=all('input[name=day]');
if(!sel||!range||!said||!chips.length)return;
var opts=[].slice.call(sel.options).filter(function(o){return !o.disabled}),today=(new Date().getDay()+6)%7+1;
function days(){return boxes.filter(function(b){return b.checked}).map(function(b){return +b.value})}
function set(d){boxes.forEach(function(b){b.checked=d.indexOf(+b.value)>=0})}
function draw(){var d=days(),e=+sel.value,now=d.length>1?'days':d.length===1||e>=10080?'10080':String(e),day=d.length>0,i=0;
chips.forEach(function(c){c.checked=c.value===now});opts.forEach(function(o,k){if(o.value===sel.value)i=k});range.value=i;range.hidden=day;
range.setAttribute('aria-valuetext',name(opts[i]));
said.textContent=d.length===1?'$weekly'.replace('%d',D[d[0]-1]).replace('%t',time.value):d.length?'$at'.replace('%d',boxes.filter(function(b){return b.checked}).map(function(b){return b.parentNode.textContent.trim()}).join(', ')).replace('%t',time.value):name(opts[i]);
w.classList.toggle('nt',!day&&e<1440);w.classList.toggle('nd',!day)}
chips.forEach(function(c){c.addEventListener('change',function(){var d=days();
if(c.value==='days'){var f=d[0]||today;sel.value='1440';if(d.length<2)set([f,f%7+1])}else if(c.value==='10080'){sel.value='10080';set([d[0]||today])}else{sel.value=c.value;set([])}draw()})});
range.min=0;range.max=opts.length-1;range.step=1;
range.addEventListener('input',function(){var o=opts[+range.value];if(!o)return;sel.value=o.value;set(+o.value>=10080?[today]:[]);draw()});
boxes.forEach(function(b){b.addEventListener('change',function(){if(!window.matchMedia||!matchMedia('${PhoneLook.PHONE}').matches)return draw();var d=days(),one=+sel.value>=10080;
if(one){set([+b.value])}else if(d.length===7){set([]);sel.value='1440'}else if(!d.length){set([today]);sel.value='10080'}else if(d.length===1){sel.value='10080'}draw()})});
time.addEventListener('input',draw);sel.addEventListener('change',draw);said.hidden=false;w.classList.add('js');draw()})})()</script>"""
    }
}

/** While one types in a list's search, the rows that do not match go: the page already has them all. Without scripts the button asks the server. */
internal object PickScript {
    fun of(body: String): String = if (" data-rows" in body) """<script>(function(){if(!''.normalize)return;
${MenuFind.FOLD}
var f=document.querySelector('[data-rows]'),l=document.querySelector('[data-list]');if(!f||!l||f.value)return;
var rows=[].slice.call(l.querySelectorAll('[data-all] .plr')),names=rows.map(function(r){return fold(r.querySelector('b').textContent+' '+(r.getAttribute('data-in')||''))}),rest=[].slice.call(l.children).filter(function(c){return c.tagName!=='INPUT'&&!c.hasAttribute('data-all')&&!c.classList.contains('pl-none')}),none=l.querySelector('.pl-none'),was=none.hidden;
f.parentNode.classList.add('live');
f.addEventListener('input',function(){var a=who(f.value),q=fold(a[0]),n=0;rows.forEach(function(r,i){var on=names[i].indexOf(q)>=0&&(a[1]===null||a[1]!==r.hasAttribute('data-others'));r.hidden=!on;if(on)n++});q=q||a[1]!==null;rest.forEach(function(c){c.hidden=!!q});none.hidden=q?n>0:was});
f.addEventListener('keydown',function(e){if(e.key==='Enter'){e.preventDefault();f.blur()}})})()</script>""" else ""
}

/** GET and POST /syncs/{id}/style: the app's "Style" of a card, its colour with the colour's name, and the star. */
internal fun Web.stylePage(r: Web.Req, job: SyncJob) =
    send(r.ex, 200, page(tx("job_style"), """<form method="post" action="/syncs/${q(job.id)}/style" class="card">${colourFields(job)}
<label class="check"><input type="checkbox" name="favorite"${if (job.favorite) " checked" else ""}> ${th("web_favourite_shown_first")}</label>
<p class="pin"><button>${th("web_lidarr_save")}</button>${PhoneLook.cancel("/#sync-${q(job.id)}")}</p></form>"""))

/** The editor's own look. "§§" is the <html> of any style, as in [LookCss]. */
internal object EditorCss {
    /** Material's pictures, by the names used below. */
    private val PICTURES = mapOf(
        "NOTE" to "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z",
        "HEART" to "M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z",
        "SHELF" to "M20 2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-2 5h-3v5.5c0 1.38-1.12 2.5-2.5 2.5S10 13.88 10 12.5s1.12-2.5 2.5-2.5c.57 0 1.08.19 1.5.51V5h4v2zM4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6z",
        "ADD" to "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z",
        "DOWN" to "M7 10l5 5 5-5z",
        "OUT" to "M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z",
        "TICK" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z",
    )
    private fun drawn(css: String): String = PICTURES.entries.fold(css) { all, (name, path) -> all.replace(Regex("\\b$name\\b"), "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='$path'/%3E%3C/svg%3E\")") }

    /** The page where a playlist is chosen is the same at any width; the form's cards take the phone's look only there. */
    val EVERYWHERE: String get() = drawn(""".set-h{margin:22px 16px 8px;font-size:16px;font-weight:600;color:var(--link)}§§ .card.set-c{padding:6px 0;margin-bottom:0}
.set-r{display:flex;align-items:center;gap:16px;min-height:56px;box-sizing:border-box;margin:0;padding:8px 16px;color:var(--ink);font-weight:400;text-decoration:none;cursor:pointer;list-style:none}.set-r::-webkit-details-marker{display:none}
.set-r>.mi{flex:none;width:40px;height:40px;box-sizing:border-box;padding:10px;border-radius:50%;background:var(--sel-flat);color:var(--sel-ink)}.set-r:focus-visible{outline:3px solid var(--link);outline-offset:-3px}.set-r:hover .set-t>b{color:var(--link)}
.set-t{flex:1;min-width:0;overflow-wrap:anywhere}.set-t>b{display:block;font-weight:500;font-size:16px}.set-t>small{display:block;font-size:13px;line-height:1.4;color:var(--ink-3)}
summary.set-r::after,a.set-r::after{content:"";flex:none;width:24px;height:24px;background:var(--ink-3);-webkit-mask:DOWN center/24px no-repeat;mask:DOWN center/24px no-repeat}a.set-r::after{transform:rotate(-90deg)}a.set-out::after{transform:none;-webkit-mask:OUT center/18px no-repeat;mask:OUT center/18px no-repeat}
.set-d{margin:-4px 16px 8px;font-size:13px;line-height:1.4;color:var(--ink-3)}.set-c+.set-d{margin-top:8px}form.set{margin:0}
§§ button.set-r,§§ button.set-r:hover{width:100%;border:0;border-radius:0;background:none;box-shadow:none;filter:none;color:var(--ink);font:inherit;text-align:start}button.set-r::after{content:"";flex:none;width:24px;height:24px;background:var(--ink-3);-webkit-mask:DOWN center/24px no-repeat;mask:DOWN center/24px no-repeat;transform:rotate(-90deg)}
§§ .set-yes,§§ .set-no{margin:0;padding:0;list-style:none}§§ .set-c>.set-yes,§§ .set-c>.set-no{padding:8px 16px}§§ .card>.set-yes>li,§§ .card>.set-no>li{position:relative;margin:0;padding:6px 0 6px 30px;line-height:1.45}.set-yes>li::before,.set-no>li::before{content:"✓";position:absolute;left:2px;font-weight:700;color:var(--link)}.set-no>li::before{content:"✕";color:var(--ink-3)}
§§ .set-add{display:flex;align-items:center;gap:8px}§§ .set-add>input{flex:1;min-width:0;margin:0}§§ .set-add>button{flex:none;margin:0}
§§ a.set-rm .set-t>b{color:var(--err)}a.set-rm::after{display:none}§§ .set-warn{font-size:13px;line-height:1.45}
.set-own{padding-top:12px}.set[open]>.set-r::after{transform:rotate(180deg)}.set-b{padding:0 16px 12px 72px}.set-r>input[type=checkbox]{flex:none;width:20px;height:20px;margin:0}.set noscript>p{margin:0 16px 10px 72px}
.th{position:relative;flex:none;display:inline-flex;align-items:center;justify-content:center;width:48px;height:48px;border-radius:10px;overflow:hidden;color:rgba(255,255,255,.9)}
.th img{position:absolute;top:0;left:0;width:100%;height:100%;object-fit:cover}
.th::before{content:"";width:22px;height:22px;background:currentColor;-webkit-mask:var(--g) center/22px no-repeat;mask:var(--g) center/22px no-repeat;--g:NOTE}.th.heart::before{--g:HEART}.th.shelf::before{--g:SHELF}
.th.new{background:linear-gradient(135deg,#2FB67A,#0E7C56);color:#fff}.th.new::before,.th.none::before{--g:ADD}.th.none{border:1.5px dashed var(--ink-3);color:var(--link)}
§§ .pf{display:flex;align-items:center;gap:12px;width:100%;box-sizing:border-box;min-height:72px;margin:0;padding:10px 14px 10px 12px;border-radius:16px;background:var(--surface-2);color:var(--ink);box-shadow:none;font:inherit;text-align:start}§§ button.pf:hover{filter:none;background:var(--surface-2)}button.pf:focus-visible,.plr:focus-visible,.tile-s:focus-visible{outline:3px solid var(--link);outline-offset:2px}
.pf-t{flex:1;min-width:0;display:flex;flex-direction:column;font-weight:400}.pf-t>small{font-size:12px;font-weight:500;color:var(--link)}.pf-t>b,.pf-t>span{overflow:hidden;white-space:nowrap;text-overflow:ellipsis;font-size:16px}.pf-t>b{font-weight:600}.pf-t>span{color:var(--ink-3)}
.pf-t>.pf-w{display:flex;align-items:center;gap:6px;font-size:13px;font-weight:400;color:var(--ink-3)}.pf-w>span:last-child{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.pf>i{flex:none;font-style:normal;font-weight:600;font-size:14px;color:var(--link)}.pf>.open{width:24px;height:24px;background:var(--ink-3);-webkit-mask:DOWN center/24px no-repeat;mask:DOWN center/24px no-repeat}
.t-off{display:none}@supports selector(:has(*)){.t-old,.t-new,.t-name{display:block}.step:has(input[name="p.new"]:checked) .t-old,.step:has(input[name="p.new"]:not(:checked)) .t-new,.step:has(input[name="p.new"]:not(:checked)) .t-name{display:none}}
.steps .st-h{display:flex;align-items:center;gap:10px;margin:18px 0 10px}.steps .st-h.ph{display:none}.st-h>b{display:inline-flex;align-items:center;justify-content:center;flex:none;width:24px;height:24px;border-radius:50%;background:var(--accent-2);color:var(--accent-2-ink);font-size:12px}.st-h>span{flex:1}
.step>div>.pf,.step .t-old>.pf,.step .t-new>.pf{margin-bottom:10px}
.tt small{display:block;font-size:13px;line-height:1.4;font-weight:400;color:var(--ink-3)}
.strip{display:flex;gap:4px;overflow-x:auto;scrollbar-width:thin;margin:0 0 12px;padding:2px 0 6px}
§§ .tile-s{flex:0 0 76px;display:flex;flex-direction:column;align-items:center;justify-content:flex-start;gap:4px;min-width:0;margin:0;padding:4px 2px;background:none;box-shadow:none;color:var(--ink);font:inherit;font-size:12px;font-weight:500;line-height:1.3;text-align:center;text-decoration:none;border-radius:16px}§§ .tile-s:hover{filter:none;background:var(--surface-2)}
.tile-s>span:last-child{max-width:100%;overflow:hidden;overflow-wrap:anywhere;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2}.tile-s>.logo,.mk-s{margin:4px}.tile-s.on>.logo,.tile-s.on>.mk-s{outline:3px solid var(--accent);outline-offset:2px}.tile-s.on{font-weight:700}
.mk-s{display:flex;align-items:center;justify-content:center;width:48px;height:48px;border-radius:50%;background:var(--surface-2);color:var(--ink)}.mk-s .mi{width:24px;height:24px}
.pl-find{position:relative;display:flex;gap:8px;margin:0 0 8px}.pl-find .mi{position:absolute;left:16px;top:50%;width:22px;height:22px;margin-top:-11px;color:var(--ink-3);pointer-events:none}.pl-find input[type=search]{flex:1;min-width:0;min-height:48px;margin:0;padding:10px 16px 10px 48px;border:0;border-radius:24px;background:var(--surface-2);color:var(--ink);font:inherit;font-size:16px}.pl-find.live button{display:none}.pl-own{display:none;margin:-2px 16px 8px;font-size:13px}.pl-find:focus-within+.pl-own{display:block}
§§ button.chip{margin:0;padding:6px 14px;background:none;color:var(--ink);box-shadow:none;font-weight:500}§§ button.chip.on{background:var(--ink);color:var(--bg)}
.pl-list{margin:0 -8px}.pl-h{margin:10px 8px 4px;font-size:14px;color:var(--ink-3)}.pl-none{padding:8px}
§§ .plr{display:flex;align-items:center;gap:14px;width:100%;min-height:64px;margin:0;padding:8px;border-radius:16px;background:none;box-shadow:none;color:var(--ink);font:inherit;text-align:start;content-visibility:auto;contain-intrinsic-size:auto 64px}§§ .plr:hover{filter:none;background:var(--surface-2)}.plr[hidden]{display:none!important}
.plr>span:last-child{flex:1;min-width:0}.plr b{display:block;font-weight:500;font-size:16px;line-height:1.35;overflow-wrap:anywhere}.plr small{display:block;font-size:13px;color:var(--ink-3)}§§ .plr.on{background:var(--accent-2);color:var(--accent-2-ink)}.plr.on small{color:inherit}.plr.on::after{content:"";flex:none;width:24px;height:24px;border-radius:50%;background:var(--accent);-webkit-mask:TICK center/24px no-repeat;mask:TICK center/24px no-repeat}
§§ .irow{display:flex;align-items:center;gap:16px;width:100%;min-height:64px;margin:0;padding:8px 0;background:none;box-shadow:none;border-radius:12px;color:var(--ink);font:inherit;text-align:start}§§ .irow:hover{filter:none}.irow:focus-visible{outline:3px solid var(--link);outline-offset:2px}.irow>span:not(.logo):not(.mk-s){flex:1;min-width:0}.irow b{display:block;font-weight:500;font-size:16px;overflow-wrap:anywhere}.irow small{display:block;font-size:14px;color:var(--ink-3)}.irow .mk-s{flex:none;width:40px;height:40px;margin:0;background:var(--sel-flat);color:var(--sel-ink)}.irow>.mi{flex:none;width:24px;height:24px;color:var(--ink-3)}.irow>.open{flex:none;width:24px;height:24px;transform:rotate(-90deg);background:var(--ink-3);-webkit-mask:DOWN center/24px no-repeat;mask:DOWN center/24px no-repeat}§§ .irow.bad{color:var(--err)}.rows-b{margin:12px 0 0;padding-top:4px;border-top:1px solid var(--line)}
.plr:disabled{opacity:.6;cursor:default}
""")

    val PHONE: String get() = drawn("""
§§ .steps>form>.card{padding:0!important;margin:0!important;background:none;box-shadow:none;border-radius:0}
§§ .steps .step{margin:0 0 12px;padding:16px;border-radius:var(--card-r);background:var(--surface);box-shadow:var(--card-sh)}
§§ .steps .st-h,§§ .steps .st-h.ph{display:flex;min-height:32px;margin:0 0 10px;font-size:14px;font-weight:600;color:var(--link)}
§§ .qm{flex:none;display:flex;align-items:center;justify-content:center;width:44px;height:44px;margin:-6px -8px;color:var(--ink-3)}§§ .qm .mi{width:20px;height:20px}§§ .st-h>.qm{margin:-6px -6px -6px auto}
§§ .sub{display:flex;align-items:center;justify-content:space-between;margin:14px 0 6px;font-size:14px;font-weight:600}§§ label.sw>.qm{position:absolute;right:60px;top:50%;margin:-22px 0 0}§§ .tt{display:block;padding-inline-end:46px}
§§ .steps .pin{margin:0 -16px!important}§§ .pin>.wd{display:none}
§§ .fold-c{position:absolute;opacity:0;width:1px;height:1px}§§ .fold-t{display:flex!important;align-items:center;gap:12px;min-height:48px;margin:6px 0 0}§§ .fold-t>span{flex:1;min-width:0}§§ .fold-t small{display:block;font-size:13px;font-weight:400;color:var(--ink-3)}
§§ .fold-t::after{content:"";flex:none;width:24px;height:24px;background:var(--ink-3);-webkit-mask:DOWN center/24px no-repeat;mask:DOWN center/24px no-repeat}§§ .fold-c:checked~.fold-t::after{transform:rotate(180deg)}§§ .fold-c:focus-visible~.fold-t{outline:3px solid var(--link);outline-offset:2px}
§§ .fold-c:not(:checked)~.fold-b{display:none}
§§ .chips-w,§§ .pks{display:flex;flex-wrap:wrap;gap:2px 0}§§ .steps .day,§§ .when .day{margin:0 6px 8px 0!important}
§§ .pk{position:relative;margin:0 6px 8px 0!important;padding:0!important;min-height:0!important;display:inline-flex!important}§§ .pk>span{position:relative;pointer-events:none;padding:7px 14px;font-size:14px;font-weight:500;line-height:20px}
§§ .day>input[type=radio],§§ .pk>input[type=radio]{position:absolute;top:0;right:0;bottom:0;left:0;width:100%;height:100%;-webkit-appearance:none;appearance:none;margin:0;border:1px solid var(--ring);border-radius:18px;cursor:pointer}
§§ .day>input[type=radio]:checked,§§ .pk>input[type=radio]:checked{background:var(--accent-2);border-color:transparent;box-shadow:0 0 0 1px var(--ink)}§§ .day>input[type=radio]:focus-visible,§§ .pk>input[type=radio]:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§ .w-said{margin:4px 0;font-size:16px;font-weight:600}§§ .w-range{width:100%;height:32px;margin:4px 0;accent-color:var(--accent)}§§ .when.js .w-every{display:none}§§ .when.nt .w-at,§§ .when.nd .w-days{display:none}
@supports selector(:has(*)){§§ label.sw:not(:has(.qm)) .tt{padding-inline-end:0}§§ .when:has(input[value="0"]:checked) .w-at,§§ .when:has(input[value="60"]:checked) .w-at,§§ .when:has(input[value="360"]:checked) .w-at,§§ .when:has(input[value="0"]:checked) .w-days,§§ .when:has(input[value="60"]:checked) .w-days,§§ .when:has(input[value="360"]:checked) .w-days,§§ .when:has(input[value="1440"]:checked) .w-days{display:none}
§§ .sched:has(input[value=hand]:checked) .s-saved,§§ .sched:has(input[value=saved]:checked) .when{display:none}
§§ .chg:has(input[name="p.archive"]:checked) .c-mirror,§§ .chg:has(input[name="p.archive"]:checked) .c-follows,§§ .chg:has(input[name="p.mirror"]:not(:checked)) .c-follows,§§ .chg:has(input[name="p.archive"]:checked)+.c-order,§§ .step:has(input[name=twoWay]:not(:checked)) .c-removals{display:none}}
§§ .seg{display:flex;border:1px solid var(--ring);border-radius:24px;overflow:hidden;margin:0 0 10px}§§ .seg>label{position:relative;flex:1;margin:0;text-align:center}§§ .seg>label+label{border-inline-start:1px solid var(--ring)}§§ .seg input{position:absolute;opacity:0;width:1px;height:1px}§§ .seg span{display:flex;align-items:center;justify-content:center;gap:6px;min-height:44px;padding:4px 10px;font-weight:600;font-size:14px}§§ .seg input:checked+span{background:var(--accent-2);color:var(--accent-2-ink)}§§ .seg input:checked+span::before{content:"✓"}§§ .seg input:focus-visible+span{outline:3px solid var(--link);outline-offset:-3px}
§§ .two{display:flex;flex-direction:column}§§ .two small{font-size:13px;font-weight:400;letter-spacing:0;opacity:.75;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
§§ .card.mv-top,§§ .card.mv{padding:0!important;margin-bottom:8px;background:none;box-shadow:none;border-radius:0}§§ .mv-find{position:relative}§§ .mv-find .mi{position:absolute;left:14px;top:50%;margin-top:-12px;color:var(--ink-3);pointer-events:none}§§ .mv-find input[type=search]{width:100%;padding-inline-start:48px}
§§ .mv-part{display:flex;align-items:center;gap:8px}§§ .mv-part>small{flex:1;font-size:13px;line-height:1.4;color:var(--ink-3)}§§ .mv-part form{margin:0;flex:none}§§ button.txt{padding:12px 4px;background:none;box-shadow:none;color:var(--link)}§§ .pl-find>button{display:none}
§§ .mv .lines tr{position:relative;display:grid;grid-template:"a h m" auto "b h m" auto/minmax(0,1fr) auto auto;gap:0 8px;align-items:center;min-height:64px;padding:8px 0}§§ .mv .lines td.main{order:0;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}§§ .mv td.main:first-child{grid-area:a;align-self:end;font-size:15px}§§ .mv td.to{grid-area:b;align-self:start;font-size:13px;color:var(--ink-3)}§§ .mv td:nth-child(3){grid-area:h;text-align:end}§§ .mv td.act{grid-area:m;position:relative;margin-block:0}
§§ .mv .main>br{display:none}§§ .mv .by{font-size:inherit}§§ .mv .by::before{content:" · "}§§ .mv .len{font-size:12px}§§ .mv .main a{color:inherit;text-decoration:none}§§ .over-row{position:absolute;top:0;right:44px;bottom:0;left:0}
§§ .mv-chips .chip{white-space:pre}§§ .mv-chips .chip.on{background:var(--accent-2);color:var(--accent-2-ink);border-color:transparent;box-shadow:none}§§ .badge.warn{background:var(--cup);color:var(--cup-ink)}§§ .first-note{background:var(--accent-2);color:var(--accent-2-ink);box-shadow:none;font-size:14px;line-height:1.45}
§§ .act-t{display:flex;align-items:center;min-height:44px;padding:0 8px;color:var(--link);font-weight:600;font-size:14px;text-decoration:none}
§§ .card.set-c{padding:6px 0!important}§§ .set-b{padding:0 16px 12px}§§ .set-own{padding-top:8px}§§ .set-r>.mi{width:40px;height:40px}§§ label.set-r.sw{display:flex;padding:8px 80px 8px 16px}§§ label.set-r.sw>input[type=checkbox]{right:16px;width:52px;height:32px}§§ main>h2.set-h{margin:24px 16px 8px;color:var(--link)}
§§ .card.ask{position:fixed;z-index:60;right:0;bottom:0;left:0;max-width:640px;max-height:85vh;margin:0 auto!important;overflow:auto;padding:40px 24px calc(24px + env(safe-area-inset-bottom))!important;border-radius:28px 28px 0 0;background:var(--surface)}§§ .card.ask::before{content:"";position:absolute;top:16px;left:50%;width:32px;height:4px;margin-left:-16px;border-radius:2px;background:var(--ink-3)}§§ .card.ask>h3{font-size:22px}§§ .ask .two-b{display:flex;gap:8px;margin:16px 0 0}§§ .ask .two-b>*{flex:1;margin:0;text-align:center}§§ .ask .two-b>button{order:1}
§§ main>h2.set-1{color:var(--sec3)}§§ main>h2.set-2{color:var(--sec)}§§ main>h2.set-3{color:var(--sec4)}§§ main>h2.set-4{color:var(--sec2)}§§ .set-1::before,§§ .set-2::before,§§ .set-3::before,§§ .set-4::before{content:"";display:inline-block;width:4px;height:18px;margin-inline-end:8px;border-radius:2px;background:currentColor;vertical-align:-3px}
§§ .swatches{gap:10px}§§ .swatches .dot,§§ .swatches input[type=color]{width:40px;height:40px}
§§ .strip{margin:0 -16px 8px;padding:2px 12px 6px;scrollbar-width:none}
§§ .help{padding-left:0;padding-right:0}§§ .help>p,§§ .help>h3{margin:0 0 10px;padding:0 24px;font-size:15px}§§ .help>h3{margin-top:14px;font-size:14px;color:var(--link)}§§ .help>.t{padding:0 24px 8px}§§ .exa{margin:0 24px 12px;padding:12px;border-radius:12px;background:var(--surface-2)}§§ .exa b{display:block;font-size:13px;color:var(--link)}
""")
}
