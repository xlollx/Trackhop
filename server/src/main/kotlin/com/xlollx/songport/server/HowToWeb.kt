package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Labels

/**
 * How to, as in the app (ui/HowTo.kt): the same short guides, in the app's own words, with its search. A text is lines: "# " starts
 * a heading, "•" a bullet (Chinese writes no space after it), anything else is a paragraph, the same number of lines in each language. What a guide says of the phone
 * alone (Android's battery, a card held and dragged, the phone's folders) is left out here, or said as it is on these pages.
 */
internal object HowTo {
    const val PATH = "/settings/howto"

    /** One text of a guide: the app's [key], without the lines [out], with those of [put] in the place of its own; of the lines [cut], only the sentences that name no screen of the app ("›"). */
    private class Part(val key: String, val out: Set<Int> = emptySet(), val put: Map<Int, () -> String> = emptyMap(), val cut: Set<Int> = emptySet(), val shown: () -> Boolean = { true })

    class Guide private constructor(val id: String, private val key: String, val icon: String, private val parts: List<Any>) {
        companion object {
            private fun of(id: String, icon: String, vararg parts: Any, key: String = id.replace('-', '_')) = Guide(id, key, icon, parts.toList())
            private val held = { tx("web_howto_held") }
            private val preview = { tx("web_howto_preview", tx("preview")) }

            /** In the app's order. Left out: "Your Trackhop server" and "Plugins", which tell a phone's owner about them. */
            val ALL = listOf(
                of("first-sync", "play_circle", Part("howto_first_sync_body", put = mapOf(
                    2 to { tx("web_howto_connect", tx("tab_accounts").let { if (Auth.appRedirect != null) it else "$it / ${tx("discover_wrapped_services")}" }) }, 5 to { tx("web_howto_target") }, 8 to preview, 10 to { tx("web_howto_run", tx("run_now")) }))),
                of("modes", "sync_alt", Part("howto_modes_body", out = setOf(6), put = mapOf(5 to { "• " + held() }))),
                of("schedules", "schedule", Part("howto_schedules_body", out = setOf(4, 6)), Part("howto_schedules_body2", out = setOf(0, 2)), Part("howto_schedules_channels")),
                of("preview", "eye", Part("howto_preview_body", out = setOf(3, 4, 10, 11), put = mapOf(0 to preview, 7 to held))),
                of("review", "search", Part("howto_review_body", out = setOf(0, 2, 3, 7, 8), put = mapOf(1 to { tx("help_to_fix_body") }, 6 to { tx("web_howto_search") }))),
                of("organise", "star", Part("howto_organise_body", out = setOf(12, 13), put = mapOf(
                    9 to { tx("web_howto_order", tx("sync_menu_move_to").trimEnd('…', '.'), tx("edit")) }, 11 to { tx("web_howto_cards", tx("tab_settings"), tx("settings_section_appearance"), tx("settings_card_style")) }))),
                of("backups", "backup", Part("howto_backups_body", out = setOf(6), put = mapOf(
                    3 to { tx("web_on_the_schedule_every_connected") }, 5 to { tx("web_howto_restore", tx("tab_tools"), tx("files_title")) }))),
                of("tools", "tools", Part("howto_tools_body", out = setOf(13, 14), put = mapOf(6 to { "• " + tx("tools_unplayable_title") + ": " + tx("tools_unplayable_desc") })),
                    Part("howto_tools_more"), Part("howto_tools_more_v2", out = setOf(2))),
                of("discover", "discover", Part("howto_discover_body", put = mapOf(14 to { tx("web_howto_discover", tx("rules_order"), tx("discover_order_reset")) }), cut = setOf(12))),
                // This side joins a group; it is made in the app.
                of("shared", "people", Part("howto_shared_body", out = setOf(1, 3, 4, 6), put = mapOf(2 to { tx("web_a_playlist_shared_with_friends") }))),
                of("alexa", "speaker", Part("howto_alexa_body", out = setOf(3))),
                of("accounts", "account", Part("howto_accounts_body", out = setOf(4, 5)), Part("howto_accounts_full", shown = { !ServerPlugins.storeRules }),
                    Part("howto_accounts_body2", out = setOf(3), put = mapOf(8 to { tx(if (Auth.appRedirect != null) "onboarding_security" else "on_server_accounts_intro") }))),
            )
        }

        val title: String get() = tx("howto_${key}_title")
        val summary: String get() = tx("howto_${key}_summary")
        val lines: List<String> get() = parts.filterIsInstance<Part>().filter { it.shown() }.flatMap { p ->
            tx(p.key).lines().mapIndexedNotNull { i, line ->
                when {
                    i in p.out -> null
                    i in p.put -> p.put.getValue(i)()
                    i in p.cut -> Help.leaveOut(line, "›")
                    else -> Help.here(line)
                }
            }
        }.map { it.trim() }.filter { it.isNotEmpty() }

        /** Every word of [query] is in it: case, accents and Turkish's dotless ı do not count (the app's HowToSearch). */
        fun has(query: String): Boolean = fold((listOf(title, summary) + lines).joinToString("\n")).let { all -> words(query).all { it in all } }
    }

    private fun fold(s: String): String = Labels.fold(s).replace('ı', 'i')
    private fun words(query: String): List<String> = fold(query).split(' ').filter { it.isNotEmpty() }

    val CSS = "\n" + """
.howto{max-width:640px;font-size:16px;line-height:1.55}.howto h2{margin:22px 0 6px;font-size:17px;font-weight:600;letter-spacing:normal;text-transform:none;color:var(--link)}.howto p{margin:0 0 8px}.howto ul{margin:0 0 8px;padding-left:20px}.howto li{margin:0 0 8px}
.howto-q{display:flex;align-items:center;gap:8px;max-width:640px;margin:0 0 12px}.howto-q input{flex:1;min-width:0;margin:0}
""".trim()

    fun html(lines: List<String>): String = buildString {
        var list = false
        for (line in lines) {
            val bullet = line.startsWith("•")
            if (bullet != list) { append(if (bullet) "<ul>" else "</ul>"); list = bullet }
            append(when { bullet -> "<li>${h(line.drop(1).trim())}</li>"; line.startsWith("# ") -> "<h2>${h(line.drop(2))}</h2>"; else -> "<p>${h(line)}</p>" })
        }
        if (list) append("</ul>")
    }
}

/** GET /settings/howto: the guides and their search; /settings/howto/[id]: one of them. */
internal fun Web.howToPage(r: Web.Req, id: String?) {
    if (id != null) {
        val guide = HowTo.Guide.ALL.firstOrNull { it.id == id } ?: return redirect(r.ex, HowTo.PATH)
        return send(r.ex, 200, page(guide.title, """<div class="howto">${HowTo.html(guide.lines)}</div>"""))
    }
    val query = r.query["q"].orEmpty().trim().take(100)
    val found = HowTo.Guide.ALL.filter { it.has(query) }
    val body = StringBuilder("""<form method="get" action="${HowTo.PATH}" class="howto-q" role="search"><input type="text" inputmode="search" enterkeyhint="search" name="q" value="${h(query)}" placeholder="${th("howto_search")}" aria-label="${th("howto_search")}"><button class="secondary">${th("unmatched_search")}</button></form>""")
    if (query.isEmpty()) body.append("""<p class="muted">${th(if (Auth.appRedirect != null) "howto_intro" else "howto_summary")}</p>""")
    body.append(if (found.isEmpty()) """<p role="status">${h(tx("howto_search_none", query))}</p>""" else SettingsRows.section(tx("howto_guides"), found.map { SettingsRows.link("${HowTo.PATH}/${it.id}", it.icon, it.title, it.summary) }, 1))
    // The site's own, longer and about installing too.
    body.append("""<p><a href="${Html.GUIDES}" target="_blank" rel="noopener noreferrer">trackhop.org/guide</a></p>""")
    send(r.ex, 200, page(tx("howto_title"), body.toString()))
}
