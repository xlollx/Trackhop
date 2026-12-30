package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.PartsOffers

/** The card of a song that is several tracks on the other service, or the other way round, as the search recognised it ([PartsOffers]): the app's OfferCard.kt. */
internal object OfferWeb {
    private fun line(t: Track) = listOf(t.title, Durations.format(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · ")

    /** The songs that syncs put together by themselves ([PartsOffers.applied]), each with its undo ([undo]: the form's button for a key); on top of Saved matches. */
    fun own(all: List<Pair<String, com.xlollx.songport.sync.PartsOffer>>, service: (key: String) -> String, undo: (key: String) -> String): String {
        if (all.isEmpty()) return ""
        fun one(key: String, o: com.xlollx.songport.sync.PartsOffer) = """<div class="offer own">${body(PartsOffers.shown(key, o), service(key))}<div class="actions">${undo(key)}</div></div>"""
        val rest = all.drop(PartsOffers.OWN_SHOWN)
        return """<div class="card" id="own-parts"><b>${th("parts_own_title")}</b> <span class="badge">${all.size}</span><p class="muted">${th("parts_own_body")}</p>${all.take(PartsOffers.OWN_SHOWN).joinToString("") { (k, o) -> one(k, o) }}""" +
            (if (rest.isEmpty()) "" else """<details><summary>${th("saved_matches_more")} (${rest.size})</summary>${rest.joinToString("") { (k, o) -> one(k, o) }}</details>""") + "</div>"
    }

    /** [button]: a form's button for "together" or "not-together" with its text and style. [canWrite]: false where the server only reads. */
    fun card(o: PartsOffers.Shown, service: String, canWrite: Boolean, button: (action: String, text: String, style: String) -> String): String {
        val add = if (o.merge) tx("parts_offer_add_one") else if (o.parts.size == 2) tx("parts_offer_add_both") else tx("parts_offer_add_all", o.parts.size.toString())
        return """<div class="card offer">${body(o, service)}<div class="actions">${if (canWrite) button("together", add, "") + " " else ""}${button("not-together", tx("parts_offer_no"), "secondary")}</div></div>"""
    }

    private fun body(o: PartsOffers.Shown, service: String): String {
        val place = if (o.album.isBlank()) "" else if (o.numbers.isEmpty()) o.album else tx("parts_offer_numbers", o.album, o.numbers.joinToString(", "))
        val sum = if (o.together <= 0 || o.one.durationMs <= 0) "" else tx("parts_offer_sum", Durations.format(o.together), Durations.format(o.one.durationMs))
        return """<b>${h(tx(if (o.merge) "parts_offer_merge" else "parts_offer_split", service, o.parts.size.toString()))}</b><br>${h(listOf(o.one.artistLine, line(o.one)).filter { it.isNotBlank() }.joinToString(" – "))}""" +
            """<ol>${o.parts.joinToString("") { "<li>${h(line(it))}</li>" }}</ol>""" +
            listOf(place, sum).filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isEmpty()) "" else """<p class="muted">${h(it)}</p>""" }
    }
}
