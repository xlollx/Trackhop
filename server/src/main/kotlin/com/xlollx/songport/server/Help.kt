package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * The app's "?" on a phone (ui/Help.kt): a small button that opens a sheet from the bottom with the app's own words.
 * Only a link and a sheet in the same page (":target", no script); what is typed in the page stays. Here are the
 * explanations that are true of these pages: those about Android's battery, its widgets or keys "on this phone" are not.
 */
internal object Help {
    /** One explanation: its [title] and [body], one more part, an example. */
    private class Topic(val title: String, val body: String, val extra: String? = null, val example: String? = null)

    /** A sheet by the name its buttons use: what it is about in all, when it has several parts, and the parts. */
    private val SHEETS: Map<String, Pair<String?, List<Topic>>> = mapOf(
        "source" to ("editor_source" to listOf(Topic("help_library_title", "help_library_body"), Topic("editor_source_link", "help_link_body"))),
        "target" to ("editor_target" to listOf(Topic("editor_target", "help_target_body"), Topic("liked_songs", "help_liked_body", example = "help_liked_example"))),
        "new" to (null to listOf(Topic("editor_new_playlist", "help_new_playlist_body"))),
        "schedule" to (null to listOf(Topic("editor_schedule", "help_schedule_body", example = "help_schedule_example"))),
        "mirror" to (null to listOf(Topic("editor_mirror", "help_mirror_body", example = "help_mirror_example"))),
        "order" to (null to listOf(Topic("editor_keep_order", "help_keep_order_body"))),
        "two-way" to (null to listOf(Topic("editor_bidirectional", "help_two_way_body"))),
        "strictness" to (null to listOf(Topic("policy_strictness", "help_strictness_body", example = "help_strictness_example"))),
        "explicit" to (null to listOf(Topic("policy_explicit", "help_explicit_body"))),
        "album" to (null to listOf(Topic("policy_same_album", "help_same_album_body", example = "help_same_album_example"))),
        "cards" to ("help_cards_title" to listOf(Topic("help_route_title", "help_route_body"), Topic("help_to_fix_title", "help_to_fix_body"), Topic("run_now", "help_run_now_body"))),
        "preview" to ("preview" to listOf(Topic("preview", "help_preview_body"), Topic("run_now", "help_preview_run_body"), Topic("help_removals_title", "help_removals_body"), Topic("help_uncertain_title", "help_uncertain_body"))),
        "review" to ("help_review_title" to listOf(Topic("review_change", "help_change_body"), Topic("search_suggested", "help_proposal_body", example = "help_proposal_example"))),
        "routes" to (null to listOf(Topic("help_routes_title", "help_routes_body"))),
        "export" to (null to listOf(Topic("help_export_title", "help_export_body"))),
        "make" to (null to listOf(Topic("tools_make_title", "help_make_body", example = "help_make_example"))),
        "transfer" to (null to listOf(Topic("tools_transfer_title", "tools_transfer_desc", extra = "help_transfer_body", example = "help_transfer_example"))),
        "dedupe" to (null to listOf(Topic("tools_dedupe_title", "help_dedupe_body"))),
        "unplayable" to (null to listOf(Topic("tools_unplayable_title", "help_unplayable_body"))),
        "ask-ai" to (null to listOf(Topic("search_ask_ai", "help_ask_ai_body"))),
        "isrc" to (null to listOf(Topic("settings_isrc", "settings_isrc_desc"))),
    )

    private fun title(name: String): String = SHEETS.getValue(name).let { (all, topics) -> tx(all ?: topics.first().title) }

    /** The "?" that opens [name]'s sheet. */
    fun button(name: String): String = """<a class="qm ph" href="#help-$name" aria-label="${h(tx("help_cd", title(name)))}">${PhoneLook.icon("help")}</a>"""

    /** [html] without its "?", for who turned them off (Settings › Help buttons). */
    fun without(html: String): String = if ("class=\"qm ph\"" !in html) html else html.replace(BUTTON, "")
    private val BUTTON = Regex("""<a class="qm ph".*?</a>""", RegexOption.DOT_MATCHES_ALL)

    private val ASKED = Regex("""href="#help-([a-z-]+)"""")

    /** The sheets of the buttons [page] has, each once, for its end. */
    fun sheets(page: String): String = if ("href=\"#help-" !in page) "" else ASKED.findAll(page).map { it.groupValues[1] }.distinct().filter { it in SHEETS }.joinToString("") { sheet(it) }

    /** The app's text without its sentences about Android ("Android picks the exact moment…"): here the server runs the syncs. The name is written the same in the 12 languages. */
    internal fun here(text: String): String = leaveOut(text, "Android")
    /** [text] without its sentences that have [mark]. */
    internal fun leaveOut(text: String, mark: String): String = if (mark !in text) text else text.split(SENTENCE).filter { mark !in it }.joinToString("")
    private val SENTENCE = Regex("""(?<=[.!?] )|(?<=[。！？])""")

    private fun sheet(name: String): String {
        val (all, topics) = SHEETS.getValue(name)
        val id = "help-$name"
        val body = topics.joinToString("") { t ->
            (if (all == null) "" else "<h3>${th(t.title)}</h3>") + "<p>${h(here(tx(t.body)))}</p>" + (t.extra?.let { "<p>${th(it)}</p>" } ?: "") +
                (t.example?.let { """<div class="exa"><b>${th("help_example")}</b><i>${th(it)}</i></div>""" } ?: "")
        }
        return """<div class="sheet ph" id="$id"><a class="shade" href="#closed" aria-label="${th("alexa_close")}"></a><div class="over help" role="dialog" aria-labelledby="$id-t"><h2 id="$id-t" class="t">${h(title(name))}</h2>$body</div></div>"""
    }
}
