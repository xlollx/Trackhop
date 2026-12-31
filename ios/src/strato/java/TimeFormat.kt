package java.time.format

import com.xlollx.songport.ios.Dates

class DateTimeParseException(message: String? = null) : RuntimeException(message)
enum class FormatStyle { SHORT, MEDIUM, LONG, FULL }
enum class TextStyle { SHORT, FULL, SHORT_STANDALONE, FULL_STANDALONE }
/** By a [pattern], or in the way each language writes a date ([style]). */
class DateTimeFormatter private constructor(val pattern: String, private val zone: java.time.ZoneId? = null, private val locale: java.util.Locale? = null, private val style: FormatStyle? = null) {
    fun format(t: java.time.TemporalAccessor): String {
        val at = if (t is java.time.Instant) t.atZone(zone ?: throw java.time.DateTimeException("no time zone")) else t
        val d = when (at) { is java.time.ZonedDateTime -> at.toLocalDate(); is java.time.OffsetDateTime -> at.toLocalDate(); is java.time.LocalDateTime -> at.toLocalDate(); is java.time.LocalDate -> at; else -> null }
        val h = when (at) { is java.time.ZonedDateTime -> at.toLocalTime(); is java.time.OffsetDateTime -> at.toLocalTime(); is java.time.LocalDateTime -> at.toLocalTime(); is java.time.LocalTime -> at; else -> null }
        val language = (locale ?: java.util.Locale.getDefault()).let { if (it.language.isEmpty()) "en" else it.toLanguageTag() }
        val parts = Dates.Parts(d?.year ?: 0, d?.monthValue ?: 0, d?.dayOfMonth ?: 0, h?.hour ?: 0, h?.minute ?: 0, h?.second ?: 0)
        return if (style != null) com.xlollx.songport.ios.dateInWords(parts, style.ordinal, language) else Dates.format(pattern, parts, language)
    }
    fun withZone(z: java.time.ZoneId): DateTimeFormatter = DateTimeFormatter(pattern, z, locale, style)
    fun withLocale(l: java.util.Locale): DateTimeFormatter = DateTimeFormatter(pattern, zone, l, style)
    companion object {
        val RFC_1123_DATE_TIME = DateTimeFormatter("EEE, d MMM yyyy HH:mm:ss 'GMT'", locale = java.util.Locale.ENGLISH)
        fun ofPattern(p: String) = DateTimeFormatter(p)
        fun ofPattern(p: String, l: java.util.Locale) = DateTimeFormatter(p, locale = l)
        fun ofLocalizedDate(s: FormatStyle) = DateTimeFormatter("", style = s)
    }
}
