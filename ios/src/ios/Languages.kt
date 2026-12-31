@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import platform.Foundation.NSCalendar
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterFullStyle
import platform.Foundation.NSDateFormatterLongStyle
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDiacriticInsensitiveSearch
import platform.Foundation.NSCaseInsensitiveSearch
import platform.Foundation.NSLocale
import platform.Foundation.availableLocaleIdentifiers
import platform.Foundation.compare
import platform.Foundation.currencyCode
import platform.Foundation.localizedStringForCountryCode
import platform.Foundation.localizedStringForLanguageCode

// The names of countries, languages, days and months are the phone's own.
internal fun countryName(code: String, language: String): String = NSLocale(language).localizedStringForCountryCode(code) ?: code
internal fun languageName(code: String, language: String): String = NSLocale(language).localizedStringForLanguageCode(code) ?: code
/** As "it-IT": the ones with a writing system in the middle are left out. */
internal fun languages(): List<String> = NSLocale.availableLocaleIdentifiers.map { (it as String).replace('_', '-') }.filter { it.count { c -> c == '-' } < 2 && it.substringAfter('-', "").length != 4 }
internal fun currencyOf(country: String): String? = NSLocale("en_$country").currencyCode
/** Java sorts by letter first, then accents, then case; the phone does too, in its own language. */
internal fun inOrder(a: String, b: String, strength: Int): Int {
    val how = if (strength == 0) NSDiacriticInsensitiveSearch or NSCaseInsensitiveSearch else if (strength == 1) NSCaseInsensitiveSearch else 0uL
    @Suppress("CAST_NEVER_SUCCEEDS") val s = a as platform.Foundation.NSString
    return s.compare(b, how, platform.Foundation.NSMakeRange(0u, a.length.toULong()), NSLocale(phoneLocale().toLanguageTag())).toInt()
}
internal fun calendarNames(days: Boolean, short: Boolean, language: String): List<String> = NSDateFormatter().run {
    locale = NSLocale(language)
    val all = (if (days) (if (short) shortWeekdaySymbols else weekdaySymbols) else (if (short) shortMonthSymbols else monthSymbols)).map { it as String }
    if (days) all.drop(1) + all.first() else all // Sunday is the first there.
}
internal fun dateInWords(p: Dates.Parts, style: Int, language: String): String = NSDateFormatter().run {
    locale = NSLocale(language)
    dateStyle = listOf(NSDateFormatterShortStyle, NSDateFormatterMediumStyle, NSDateFormatterLongStyle, NSDateFormatterFullStyle)[style]
    timeStyle = platform.Foundation.NSDateFormatterNoStyle
    val c = NSDateComponents().apply { year = p.year.toLong(); month = p.month.toLong(); day = p.day.toLong(); hour = 12 }
    stringFromDate(NSCalendar(platform.Foundation.NSCalendarIdentifierGregorian).dateFromComponents(c)!!)
}
