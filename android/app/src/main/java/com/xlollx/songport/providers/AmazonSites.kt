package com.xlollx.songport.providers

import android.content.Context
import java.util.Locale

/**
 * The Amazon Music sites an account can belong to (accounts of one site cannot sign in on another),
 * for the "Amazon store" choice before sign-in. The same list as the Bridge's own, which :app cannot
 * reach in the store flavors; a test of the full flavor checks the two stay equal.
 */
object AmazonSites {
    /** Site host to its country (ISO 3166-1 alpha-2). */
    val SITES: Map<String, String> = linkedMapOf(
        "music.amazon.com" to "US", "music.amazon.com.mx" to "MX", "music.amazon.com.br" to "BR", "music.amazon.ca" to "CA",
        "music.amazon.co.uk" to "GB", "music.amazon.de" to "DE", "music.amazon.fr" to "FR", "music.amazon.it" to "IT",
        "music.amazon.es" to "ES", "music.amazon.nl" to "NL", "music.amazon.se" to "SE", "music.amazon.pl" to "PL",
        "music.amazon.in" to "IN", "music.amazon.sa" to "SA", "music.amazon.ae" to "AE",
        "music.amazon.co.jp" to "JP", "music.amazon.com.au" to "AU",
    )
    const val DEFAULT = "music.amazon.com"

    /** The site of the first of [countries] that has one, else [DEFAULT]. */
    fun startSite(vararg countries: String?): String =
        countries.firstNotNullOfOrNull { c -> c?.uppercase()?.let { u -> SITES.entries.firstOrNull { it.value == u }?.key } } ?: DEFAULT

    /**
     * The prefilled site: the device's country, the SIM or network one before the locale's, as the
     * sign-in screen does: a phone in English (US) with a Japanese SIM belongs to amazon.co.jp (#10).
     */
    fun forDevice(ctx: Context): String = startSite(telephonyCountry(ctx), Locale.getDefault().country)

    /** "Japan (amazon.co.jp)", the country in [locale]'s language: short enough for the dropdown's one line. */
    fun label(host: String, locale: Locale): String =
        "${Locale("", SITES[host] ?: "US").getDisplayCountry(locale)} (${host.removePrefix("music.")})"

    private fun telephonyCountry(ctx: Context): String? = runCatching {
        val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
        tm.simCountryIso.takeIf { it.isNotBlank() } ?: tm.networkCountryIso.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** The store chosen in the connect dialog, taken by the next sign-in ([AmazonBridgeProvider.startAuth]). */
    @Volatile var chosen: String? = null
}
