package java.time.format

import com.xlollx.songport.ios.daScrivere

class DateTimeParseException(message: String? = null) : RuntimeException(message)
enum class FormatStyle { SHORT, MEDIUM, LONG, FULL }
class DateTimeFormatter private constructor(private val pattern: String) {
    fun format(t: java.time.TemporalAccessor): String = daScrivere("dates by a pattern ($pattern)")
    fun withZone(z: java.time.ZoneId): DateTimeFormatter = this
    fun withLocale(l: java.util.Locale): DateTimeFormatter = this
    companion object {
        val RFC_1123_DATE_TIME = DateTimeFormatter("EEE, d MMM yyyy HH:mm:ss 'GMT'")
        fun ofPattern(p: String) = DateTimeFormatter(p)
        fun ofPattern(p: String, l: java.util.Locale) = DateTimeFormatter(p)
        fun ofLocalizedDate(s: FormatStyle) = DateTimeFormatter("$s")
    }
}
