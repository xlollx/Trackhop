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
            override fun parse(s: String): Date? = daScrivere("dates in words (NSDateFormatter)")
        }
        fun getDateInstance(date: Int): DateFormat = daScrivere("dates in words (NSDateFormatter)")
    }
}
class SimpleDateFormat(val pattern: String, val locale: Locale) : DateFormat() {
    override fun format(d: Date): String = com.xlollx.songport.ios.Dates.run { format(pattern, parts(d.time)) }
    override fun parse(s: String): Date? = daScrivere("dates by a pattern (NSDateFormatter)")
}

class Collator { var strength: Int = 0
    fun compare(a: String, b: String): Int = daScrivere("alphabetical order (NSString compare)")
    companion object { const val PRIMARY = 0; const val SECONDARY = 1; fun getInstance(l: Locale) = Collator() } }
