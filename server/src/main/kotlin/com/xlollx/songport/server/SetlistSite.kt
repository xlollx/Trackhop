package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.SetlistImport
import com.xlollx.songport.sync.Setlists
import java.util.concurrent.ConcurrentHashMap

/**
 * setlist.fm's own site, browsed by the person in the iPhone app, for who has no setlist.fm key: as Android's window
 * (SetlistSiteActivity). Only the concert's page they had open when they pressed "Done" is read, once. Null [open]
 * (Docker and Desktop, which have no such window): nothing of this is offered.
 */
internal object SetlistSite {
    /** The page the person chose: its address, and what it shows as the page's script gives it (JSON). */
    class Page(val address: String, val dom: String)
    /** Shows the site from this address until the person is done; null when they closed it without a choice. */
    @Volatile var open: ((url: String) -> Page?)? = null
    /** The setlists read this way: there is no key to ask for them again when one becomes a playlist. */
    private val read = ConcurrentHashMap<String, Setlists.Setlist>()

    fun kept(id: String): Setlists.Setlist? = read[id]
    fun offered(env: ServerEnv): Boolean = open != null && Setlists.key(env) == null
    fun start(artist: String?): String = Setlists.HOME.trimEnd('/') + "/" + if (artist.isNullOrBlank()) "" else "search?query=" + java.net.URLEncoder.encode(artist.trim(), "UTF-8").replace("+", "%20")

    /** The setlist of the page they had open; an error in words when it shows none. */
    fun take(page: Page, env: ServerEnv): Setlists.Setlist =
        (if (SetlistImport.isLink(page.address)) runCatching { SetlistImport.fromDom(page.dom, page.address) }.getOrNull() else null)?.also { read[it.id] = it }
            ?: throw IllegalStateException(env.text("ios_setlists_browse_unread"))
}

/** "Browse setlist.fm", with an artist to start from if they like. */
internal fun Web.setlistSiteCard(): String = if (!SetlistSite.offered(env)) "" else
    """<form method="post" action="/tools/setlists" class="card wt-form"><input type="hidden" name="action" value="browse"><p class="muted">${h(env.text("ios_setlists_browse_hint"))}</p>
<label for="sa">${h(env.text("tools_make_split_artist"))}</label><input type="text" id="sa" name="artist"><p class="wt-do"><button class="secondary">${h(env.text("ios_setlists_browse"))}</button></p></form>"""
