package java.text

import com.xlollx.songport.ios.daScrivere
import java.util.Date
import java.util.Locale

abstract class DateFormat {
    var timeZone: Any? = null
    var isLenient: Boolean = true
    abstract fun format(d: Date): String
    abstract fun parse(s: String): Date?
    companion object {
        const val SHORT = 3; const val MEDIUM = 2
        fun getDateTimeInstance(date: Int, time: Int): DateFormat = object : DateFormat() {
            override fun format(d: Date): String = com.xlollx.songport.ios.shortDate(d.time)
            override fun parse(s: String): Date? = null // Nothing reads back a date written for people.
        }
        fun getDateInstance(date: Int): DateFormat = getDateTimeInstance(date, SHORT)
    }
}
class SimpleDateFormat(val pattern: String, val locale: Locale) : DateFormat() {
    constructor(pattern: String) : this(pattern, Locale.getDefault())
    override fun format(d: Date): String = com.xlollx.songport.ios.Dates.run { format(pattern, parts(d.time)) }
    override fun parse(s: String): Date? = com.xlollx.songport.ios.Dates.read(s, pattern).let { p -> Date(java.time.ZonedDateTime.of(p.year, p.month, p.day, p.hour, p.minute, p.second, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) }
}

class Collator { var strength: Int = 0
    fun compare(a: String, b: String): Int = com.xlollx.songport.ios.inOrder(a, b, strength)
    companion object { const val PRIMARY = 0; const val SECONDARY = 1; fun getInstance(l: Locale) = Collator() } }

/** Per cents only, always rounded down, written as in the twelve languages of the app: the sign's place, the space before it, the point or the comma. */
class NumberFormat private constructor(private val language: String) {
    var roundingMode = java.math.RoundingMode.DOWN
    var maximumFractionDigits = 0
    fun format(n: java.math.BigDecimal): String {
        // As whole numbers: a double's 0.29 times a hundred is a little less than 29.
        var unit = 10_000_000L; repeat(maximumFractionDigits) { unit /= 10 }
        val all = kotlin.math.round(n.toDouble() * 1e9).toLong() / unit
        var one = 1L; repeat(maximumFractionDigits) { one *= 10 }
        val part = (all % one).toString().padStart(maximumFractionDigits, '0').trimEnd('0')
        val said = (all / one).toString() + if (part.isEmpty() || maximumFractionDigits == 0) "" else (if (language in setOf("en", "ja", "ko", "zh")) "." else ",") + part
        return when (language) { "tr" -> "%$said"; "de", "es", "fr", "ru" -> "$said\u00A0%"; else -> "$said%" }
    }
    /** A whole number, its thousands apart as the language writes them. */
    fun format(n: Long): String {
        val apart = when (language) { "en", "ja", "ko", "zh" -> ","; "fr" -> "\u202F"; "pl", "ru" -> "\u00A0"; else -> "." }
        return (if (n < 0) "-" else "") + n.toString().removePrefix("-").reversed().chunked(3).joinToString(apart.reversed()).reversed()
    }
    fun format(n: Int): String = format(n.toLong())
    companion object { fun getPercentInstance(l: Locale) = NumberFormat(l.language); fun getIntegerInstance(l: Locale) = NumberFormat(l.language) }
}
