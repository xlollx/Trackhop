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
