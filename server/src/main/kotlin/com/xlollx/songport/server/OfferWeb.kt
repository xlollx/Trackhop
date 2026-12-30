package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PartsOffers

/** The card of a song that is several tracks on the other service, or the other way round, as the search recognised it ([PartsOffers]): the app's OfferCard.kt. */
internal object OfferWeb {
    private fun len(ms: Long): String = if (ms <= 0) "" else ((ms + 500) / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
    private fun line(t: Track) = listOf(t.title, len(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · ")

    /** [button]: a form's button for "together" or "not-together" with its text and style. [canWrite]: false where the server only reads. */
    fun card(o: PartsOffers.Shown, service: String, canWrite: Boolean, button: (action: String, text: String, style: String) -> String): String {
        val place = if (o.album.isBlank()) "" else if (o.numbers.isEmpty()) o.album else tx("parts_offer_numbers", o.album, o.numbers.joinToString(", "))
        val sum = if (o.together <= 0 || o.one.durationMs <= 0) "" else tx("parts_offer_sum", len(o.together), len(o.one.durationMs))
        val add = if (o.merge) tx("parts_offer_add_one") else if (o.parts.size == 2) tx("parts_offer_add_both") else tx("parts_offer_add_all", o.parts.size.toString())
        return """<div class="card offer"><b>${h(tx(if (o.merge) "parts_offer_merge" else "parts_offer_split", service, o.parts.size.toString()))}</b><br>${h(listOf(o.one.artistLine, line(o.one)).filter { it.isNotBlank() }.joinToString(" – "))}""" +
            """<ol>${o.parts.joinToString("") { "<li>${h(line(it))}</li>" }}</ol>""" +
            listOf(place, sum).filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isEmpty()) "" else """<p class="muted">${h(it)}</p>""" } +
            """<div class="actions">${if (canWrite) button("together", add, "") + " " else ""}${button("not-together", tx("parts_offer_no"), "secondary")}</div></div>"""
    }
}
