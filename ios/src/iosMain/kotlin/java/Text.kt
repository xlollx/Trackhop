@file:OptIn(kotlinx.cinterop.BetaInteropApi::class)

package java.text

import com.xlollx.songport.ios.daScrivere
import java.util.Date
import java.util.Locale
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.decomposedStringWithCompatibilityMapping
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.Foundation.precomposedStringWithCompatibilityMapping

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    fun normalize(s: CharSequence, form: Form): String {
        val n = NSString.create(string = s.toString())
        return when (form) {
            Form.NFC -> n.precomposedStringWithCanonicalMapping
            Form.NFD -> n.decomposedStringWithCanonicalMapping
            Form.NFKC -> n.precomposedStringWithCompatibilityMapping
            Form.NFKD -> n.decomposedStringWithCompatibilityMapping
        }
    }
}

abstract class DateFormat {
    var timeZone: Any? = null
    var isLenient: Boolean = true
    abstract fun format(d: Date): String
    abstract fun parse(s: String): Date?
    companion object {
        const val SHORT = 3; const val MEDIUM = 2
        fun getDateTimeInstance(date: Int, time: Int): DateFormat = daScrivere("dates in words (NSDateFormatter)")
        fun getDateInstance(date: Int): DateFormat = daScrivere("dates in words (NSDateFormatter)")
    }
}
class SimpleDateFormat(val pattern: String, val locale: Locale) : DateFormat() {
    override fun format(d: Date): String = daScrivere("dates by a pattern (NSDateFormatter)")
    override fun parse(s: String): Date? = daScrivere("dates by a pattern (NSDateFormatter)")
}

class Collator { var strength: Int = 0
    fun compare(a: String, b: String): Int = daScrivere("alphabetical order (NSString compare)")
    companion object { const val PRIMARY = 0; const val SECONDARY = 1; fun getInstance(l: Locale) = Collator() } }
