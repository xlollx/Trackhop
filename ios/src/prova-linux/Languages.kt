package com.xlollx.songport.ios

// The names of countries, days and months are the phone's: here the codes, and English.
internal fun countryName(code: String, language: String): String = code
internal fun languageName(code: String, language: String): String = code
internal fun languages(): List<String> = listOf("en-US", "en-GB", "it-IT", "de-DE", "fr-FR", "es-ES", "ja-JP")
internal fun currencyOf(country: String): String? = mapOf("US" to "USD", "GB" to "GBP", "JP" to "JPY", "IT" to "EUR")[country]
internal fun inOrder(a: String, b: String, strength: Int): Int = a.lowercase().compareTo(b.lowercase())
internal fun calendarNames(days: Boolean, short: Boolean, language: String): List<String> = List(12) { if (days) Dates.dayName(it % 7, short, "en") else Dates.format(if (short) "MMM" else "MMMM", Dates.Parts(2000, it + 1, 1, 0, 0, 0)) }
internal fun dateInWords(p: Dates.Parts, style: Int, language: String): String = Dates.format("d MMMM yyyy", p)
