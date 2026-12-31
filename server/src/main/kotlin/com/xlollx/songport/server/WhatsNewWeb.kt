package com.xlollx.songport.server

import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.server.Html.h

/**
 * What's new, as in the app (ui/WhatsNew.kt): a few highlights of each release that brings something, in the app's own words.
 * It opens by itself once, over the first page, after an update to a release with an entry (never on a new Trackhop), for each
 * person; it can be read again from Settings › About. The whole changelog stays behind "All changes".
 */
internal object WhatsNew {
    const val PATH = "/settings/whats-new"

    /** At most this many releases at once, for who skipped several (the app's MAX_SHOWN). */
    private const val MAX_SHOWN = 3
    private const val KEY = "whatsNew"

    /** A highlight: its icon in [color] (the app's JobColor), the texts "whats_new_[key]_title" and "_body", and with [more] all the release's short lines ("whats_new_26_more_…"). [own]: not where only the official connectors are. */
    class Item(val icon: String, val color: String, val key: String, val more: Boolean = false, val own: Boolean = false)
    class Release(val version: String, val items: List<Item>)

    /** Newest first; from 2.6, the first the server shows. What is said of the app's screens alone is left out ([APP_ONLY]). */
    val releases = listOf(
        Release("2.6", listOf(
            Item("checklist", "yellow", "26_match"), Item("sync", "purple", "26_multi"), Item("swap_horiz", "red", "26_swapped"), Item("filter_list", "teal", "26_rules"),
            Item("search", "blue", "26_finder"), Item("history", "green", "26_changed"),
            Item("auto_awesome", "orange", "26_small", more = true),
            Item("library_music", "yellow", "26_apps", own = true), Item("devices", "green", "26_browser", own = true),
        )),
    )
    private val APP_ONLY = setOf("whats_new_26_more_titles")
    /** What the app's Play build does not say either (ui/OwnWhatsNew.kt): not where only the official connectors are. */
    private val OWN = setOf("whats_new_26_more_anghami")
    /** Nothing says a word of the plugins while they are switched off. */
    private const val PLUGINS = "whats_new_26_more_plugins"

    /** The short lines of [item]'s release, all those the app has: one added there is told here too, unless it speaks of Android. */
    fun more(item: Item): List<String> = if (!item.more) emptyList() else "whats_new_${item.key.substringBefore('_')}_more_".let { start -> Strings.english.names.filter { it.startsWith(start) && it !in APP_ONLY && "Android" !in Strings.english.text(it) && (it !in OWN || !ServerPlugins.storeRules) && (it != PLUGINS || PluginsSwitch.shown) }.sorted() }

    val newest: String get() = releases.first().version

    /** The app's JobColor, light and dark: the light one a third darker, so that it reads on its own pale tile. */
    private val COLORS = mapOf("red" to "#99302F|#FF7A7A", "orange" to "#A5470E|#FF9A5C", "yellow" to "#7A5A00|#FFCB47", "green" to "#1F6941|#5BD18F", "teal" to "#0C6E63|#3DD6C3", "blue" to "#07589B|#63B3FF", "purple" to "#5F3484|#B98AF0")

    /** Said at each start; the first one decides: a new Trackhop has nothing new to be told, one that was [updated] has seen nothing yet. */
    fun atStart(env: ServerEnv, updated: Boolean) {
        val ui = env.keyValues("ui")
        if (ui[KEY] == null) ui[KEY] = if (updated) "0" else newest
    }

    /** The releases this person was not told about. */
    fun due(env: ServerEnv): List<Release> = env.keyValues("ui")[KEY]?.let { seen -> releases.filter { Updates.newer(it.version, seen) }.take(MAX_SHOWN) }.orEmpty()

    fun seen(env: ServerEnv) { env.keyValues("ui")[KEY] = newest }

    private fun icon(name: String): String = if (name in setOf("checklist", "swap_horiz", "filter_list")) ToolIcons.svg(name, "mi") else SettingsRows.icon(name)

    /** [shown]'s highlights, each release under its name when there are several. */
    fun rows(shown: List<Release>): String = shown.joinToString("") { r ->
        (if (shown.size > 1) "<h3>${th("whats_new_release", r.version)}</h3>" else "") + r.items.filter { !it.own || !ServerPlugins.storeRules }.joinToString("") { i ->
            val lines = (listOf("whats_new_${i.key}_body") + more(i)).flatMap { tx(it).lines() }.filter { it.isNotBlank() }
            """<div class="wn-r"><span class="wn-i wn-${i.color}">${icon(i.icon)}</span><div><b>${th("whats_new_${i.key}_title")}</b><p>${lines.joinToString("<br>") { h(it.trim()) }}</p></div></div>"""
        }
    }

    val allChanges: String get() = """<a class="button secondary" href="${h(Updates.RELEASES)}" target="_blank" rel="noopener noreferrer">${th("whats_new_all_changes")}</a>"""

    /** For every width: over the first page it is a sheet from the bottom, a dialog in the middle of a wide window. */
    val CSS: String get() = "\n" + """
.wn-r{display:flex;align-items:flex-start;gap:16px;margin:0 0 18px}.wn-r b{display:block;font-size:16px;font-weight:600}.wn-r p{margin:2px 0 0;color:var(--ink-2);font-size:14px;line-height:1.5}
.wn-i{position:relative;display:grid;place-items:center;flex:none;width:44px;height:44px;border-radius:12px;overflow:hidden}.wn-i::before{content:"";position:absolute;top:0;right:0;bottom:0;left:0;background:currentColor;opacity:.16}.wn-i svg{position:relative;width:24px;height:24px}
.wn-shade{position:fixed;z-index:79;top:0;right:0;bottom:0;left:0;background:rgba(0,0,0,.5)}
.wn-sheet{position:fixed;z-index:80;left:0;right:0;top:50%;transform:translateY(-50%);box-sizing:border-box;max-width:560px;max-height:85vh;margin:0 auto;overflow:auto;padding:24px 24px 0;border-radius:28px;background:var(--surface);color:var(--ink)}
.wn-h{display:flex;align-items:center;gap:14px;margin:0 0 20px;padding:20px;border-radius:24px;background:#17181B;color:#fff}.wn-h .tile{flex:none;width:44px;height:44px}.wn-h .tile svg{width:100%;height:100%}§§ .wn-h h2{margin:0 0 2px;font-size:20px;font-weight:700;letter-spacing:normal;text-transform:none;color:#fff}.wn-h p{margin:0;font-size:14px;color:#C3C7CD}
.wn-end{position:sticky;bottom:-1px;display:flex;flex-wrap:wrap;gap:8px;margin:0 -24px;padding:12px 24px calc(16px + env(safe-area-inset-bottom));background:var(--surface)}.wn-end form{margin:0}
@media (max-width:599px){.wn-sheet{top:auto;bottom:0;transform:none;border-radius:28px 28px 0 0;padding:28px 16px 0}.wn-end{margin:0 -16px;padding-left:16px;padding-right:16px}.wn-end form,.wn-end .button{flex:1;text-align:center}.wn-end form button{width:100%}}
""".trim() + "\n" + COLORS.entries.joinToString("") { (name, c) -> val (light, dark) = c.split('|')
        ".wn-$name{color:$light}@media (prefers-color-scheme:dark){:root:not([data-theme=light]) .wn-$name{color:$dark}}:root[data-theme=dark] .wn-$name{color:$dark}" } + "\n"
}

/** The sheet over the first page, until it is closed; "" when there is nothing to tell. */
internal fun Web.whatsNewSheet(): String {
    val shown = WhatsNew.due(env).ifEmpty { return "" }
    return """<div class="wn-shade"></div><section class="wn-sheet" role="dialog" aria-modal="true" aria-labelledby="wn-t"><div class="wn-h">${Html.MARK_TILE}<div><h2 id="wn-t">${th("whats_new_title", shown.first().version)}</h2><p>${th("whats_new_subtitle")}</p></div></div>${WhatsNew.rows(shown)}
<div class="wn-end"><form method="post" action="${WhatsNew.PATH}"><button autofocus>${th("whats_new_got_it")}</button></form> ${WhatsNew.allChanges}</div></section>"""
}

/** GET: the newest release's highlights, to read again. POST: the sheet was read. */
internal fun Web.whatsNewPage(r: Web.Req) {
    WhatsNew.seen(env)
    if (r.method == "POST") return redirect(r.ex, "/")
    send(r.ex, 200, page(tx("whats_new_title", WhatsNew.newest), """<div class="card">${WhatsNew.rows(WhatsNew.releases.take(1))}<p>${WhatsNew.allChanges}</p></div>"""))
}
