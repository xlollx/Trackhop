package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h

/**
 * The playlist a tool works on, chosen as in the app (ui/PlaylistSheet.kt) and in the sync's form ([EditorWeb]): one field
 * with its picture, its name and its service, which opens a page with the services in a row, a search and the playlists.
 * That page is the tool's own address with [CHOOSE] and every field of the form in it; the choice comes back to the form
 * with [service] and [playlist]. No script is needed, and what the form sends in the end has the names it always had.
 */
internal class ToolPick(
    /** The tool's address, and the services it can read. */
    val action: String, val services: List<MusicProvider>,
    /** The names its form gives the two halves of the choice. */
    val service: String = "service", val playlist: String = "playlist",
    val label: String = tx("editor_playlist"),
    /** The name the choice comes back under, where [playlist] in an address already starts something. */
    val into: String = playlist,
    /** Only playlists that can be changed. */
    val writes: Boolean = false,
    /** What else a playlist of a service (its id) must be. */
    val fits: (String, Playlist) -> Boolean = { _, _ -> true },
    /** The choice is sent at once, with these fields: there is no form to go back to. */
    val post: Map<String, String>? = null,
) {
    companion object {
        /** Which of the form's playlists is being chosen: its field's name. The artists' boxes have "pick" already. */
        const val CHOOSE = "choose"
        /** The chooser's own fields: they do not go back to the form. */
        private val OWN = arrayOf(CHOOSE, "svc", "q", "lib", "fold", "again", NewSyncForm.KEPT, "err", "ok")
        /** The artists ticked are those of the playlist that was chosen before. */
        private val OF_THE_LAST = setOf("artist", "find")

        /** Answers with the page to choose from, when one of [picks] is being chosen; false when the tool's own page is asked for. */
        fun answered(web: Web, r: Web.Req, vararg picks: ToolPick): Boolean {
            if (r.method != "GET") return false
            val asked = r.query[CHOOSE] ?: return false
            val pick = picks.firstOrNull { it.playlist == asked } ?: return false
            web.send(r.ex, 200, web.choosePage(r, pick, NewSyncForm(web.parsePairs(r.ex.requestURI.rawQuery.orEmpty())).without(*OWN)))
            return true
        }

        private fun Web.choosePage(r: Web.Req, t: ToolPick, typed: NewSyncForm): String {
            val back = t.action + typed.query().let { if (it.isEmpty()) "" else "?$it" }
            val chosen = typed[t.service]
            val p = (r.query["svc"] ?: chosen).let { id -> t.services.firstOrNull { it.id == id } } ?: t.services.firstOrNull()
            val asks = """<input type="hidden" name="$CHOOSE" value="${h(t.playlist)}">"""
            val body = StringBuilder(notice(r)).append(serviceStrip(t.action, typed.hidden { false } + asks, t.services, p?.id.orEmpty(), false,
                """<a class="tile-s" href="/connectors/add"><span class="mk-s">${PhoneLook.icon("add")}</span><span>${th("connect")}</span></a>"""))
            if (p != null) {
                val lists = runCatching { runBlocking { shelf.lists(env, p, if (r.query["again"] == "1") 0 else PlaylistShelf.CHOOSING) } }
                lists.exceptionOrNull()?.let { body.append(pickFailed(p, it.message, "${t.action}?${listOf(typed.query(), "$CHOOSE=${q(t.playlist)}", "svc=${q(p.id)}", "again=1").filter { s -> s.isNotEmpty() }.joinToString("&")}")) }
                val now = typed[t.into].ifEmpty { typed[t.playlist] }.takeIf { chosen == p.id }.orEmpty()
                val fields = if (t.post != null) t.post.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" } else typed.hidden { it == t.service || it == t.playlist || it == t.into || it in OF_THE_LAST }
                if (lists.isSuccess) body.append(pickList(PickList(
                    p, runBlocking { shelf.inFolders(env, p, lists.getOrThrow().let { if (t.writes) it.to else it.from }) }.filter { t.fits(p.id, it) }, t.into, now, t.action, t.action,
                    fields + """<input type="hidden" name="${h(t.service)}" value="${h(p.id)}">""", r.query["q"].orEmpty(),
                    r.query["lib"]?.let { it == "1" } ?: (MusicProvider.isLibrary(now) && now != MusicProvider.LIKED_ID),
                    post = t.post != null, folder = r.query["fold"].orEmpty(), seeking = asks,
                )))
            }
            return page(t.label, body.toString(), back = back)
        }
    }
}

/** The field of [t] in the tool's form, with what is chosen in it: the names the form sends, and the way to another choice. */
internal fun Web.toolField(t: ToolPick, service: MusicProvider?, playlist: Playlist?): String {
    fun kept(name: String, value: String?) = if (value == null) "" else """<input type="hidden" name="${h(name)}" value="${h(value)}">"""
    val name = playlist?.let { playlistSaid(it.id, it.name) }
    return kept(t.service, service?.id) + kept(t.playlist, playlist?.id) + playlistField(
        t.playlist, t.action, service, name, whereSaid(service, playlist?.trackCount ?: -1),
        playlistThumb(service?.id, playlist?.id, name, playlist != null && service?.isLikes(playlist.id) == true), label = t.label, name = ToolPick.CHOOSE,
    )
}

/** A tool that works on a whole service: the services as the app's tiles, each a press. */
internal fun Web.serviceTiles(action: String, services: List<MusicProvider>, name: String = "service"): String =
    """<form method="get" action="${h(action)}" class="card wt-form"><p class="wt-lab"><b>${th("editor_provider")}</b></p><div class="wt-tiles">""" +
        services.joinToString("") { """<button class="tile-s" name="$name" value="${h(it.id)}">${logo(it.id, 48)}<span>${h(it.label(env))}</span></button>""" } + "</div></form>"

/** The service a form sends, as the app's tiles: one is always on. */
internal fun Web.serviceRadios(name: String, label: String, services: List<MusicProvider>, on: String?): String {
    val now = services.firstOrNull { it.id == on } ?: services.firstOrNull()
    return """<p class="wt-lab wt-q"><b>${h(label)}</b></p><div class="wt-tiles" role="radiogroup" aria-label="${h(label)}">""" +
        services.joinToString("") { """<label class="tile-s"><input type="radio" name="$name" value="${h(it.id)}"${if (it === now) " checked" else ""}>${logo(it.id, 48)}<span>${h(it.label(env))}</span></label>""" } + "</div>"
}
