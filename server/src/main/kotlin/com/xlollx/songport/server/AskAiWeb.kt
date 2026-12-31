package com.xlollx.songport.server

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.AskAi
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import com.xlollx.songport.server.Html.h

/**
 * "Ask the AI" beside the search for the right song (review, To fix), as in the app: the person's own AI looks at the
 * results, says which one the song is, or searches with other words. Only when asked, with a button that sends (POST):
 * a page that is only opened spends nobody's key.
 */
internal object AskAiWeb {
    /** The button, in the search's own form, so that the words typed go along. Nothing where no AI is set up. */
    fun Web.askAiButton(address: String): String =
        if (config() == null) "" else """ <button class="secondary" formmethod="post" formaction="${h(address)}" name="action" value="ask-ai">${SettingsRows.icon("auto_awesome")} ${th("search_ask_ai")}</button>${Help.button("ask-ai")}"""

    private fun Web.config() = AiClient.config(env)?.takeIf { it.complete }

    /** [found] as the AI leaves it, for [song] looked for on [service]. */
    suspend fun Web.askAi(found: TargetSearch, song: Track, service: String, search: suspend (String) -> TargetSearch): AskAi.Answer {
        val c = config() ?: throw IllegalArgumentException(tx("web_set_up_your_ai_first_tools"))
        val language = Language.locale.getDisplayLanguage(java.util.Locale.ENGLISH)
        return AskAi.over(found, { AiClient.suggestMatch(c, song, it, service, language) }, search)
    }

    /** What it said, above the results. */
    fun note(a: AskAi.Answer): String = (if (a.nothing) tx("search_ai_nothing") else a.note).let { if (it.isBlank()) "" else """<div class="card"><span class="badge">${th("search_tag_ai")}</span> ${h(it)}</div>""" }
}
