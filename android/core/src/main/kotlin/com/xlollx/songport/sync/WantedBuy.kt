package com.xlollx.songport.sync

import java.net.URLEncoder

/**
 * "Buy on Bandcamp / Qobuz" for a song or an album of Missing on my server: plain search pages of
 * the stores, opened in the browser. Artist + title (or album), URL-encoded. No affiliate or referral
 * parameter, no tracking, no API call: Trackhop only builds the address.
 */
object WantedBuy {
    /** Qobuz's storefronts (country-language), as in its own address bar. */
    private val QOBUZ_LOCALES = setOf(
        "us-en", "gb-en", "fr-fr", "de-de", "es-es", "it-it", "nl-nl", "be-fr", "be-nl", "ie-en", "at-de", "ch-de", "ch-fr", "lu-fr", "au-en", "ca-en", "ca-fr", "br-pt", "pt-pt", "jp-ja", "mx-es", "se-en", "dk-en", "fi-en", "no-en",
    )
    private val BY_LANGUAGE = mapOf("fr" to "fr-fr", "de" to "de-de", "es" to "es-es", "it" to "it-it", "nl" to "nl-nl", "pt" to "br-pt", "ja" to "jp-ja", "en" to "us-en")

    /** The storefront for a phone/server language and country: the exact one when Qobuz has it, else the language's, else us-en. */
    fun qobuzLocale(language: String?, country: String?): String {
        val l = language.orEmpty().lowercase()
        val c = country.orEmpty().lowercase()
        return "$c-$l".takeIf { it in QOBUZ_LOCALES } ?: BY_LANGUAGE[l] ?: "us-en"
    }

    private fun enc(s: String) = URLEncoder.encode(s.trim().replace(Regex("\\s+"), " "), "UTF-8")
    private fun query(artist: String, what: String) = enc(listOf(artist, what).filter { it.isNotBlank() }.joinToString(" "))

    /** Bandcamp: tracks ([album] false) or albums. */
    fun bandcamp(artist: String, what: String, album: Boolean = false) =
        "https://bandcamp.com/search?q=${query(artist, what)}&item_type=${if (album) "a" else "t"}"

    fun qobuz(artist: String, what: String, locale: String = "us-en") =
        "https://www.qobuz.com/$locale/search?q=${query(artist, what)}"

    fun bandcamp(w: Wanted.Want) = bandcamp(w.artistLine, w.title)
    fun qobuz(w: Wanted.Want, locale: String = "us-en") = qobuz(w.artistLine, w.title, locale)
}
