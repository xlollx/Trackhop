@file:Suppress("UNUSED_PARAMETER")

package java.time

import com.xlollx.songport.ios.daScrivere
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Days of the calendar are worked out here; zones and texts by a pattern are IP2 (kotlinx-datetime, NSDateFormatter). */
class DateTimeException(message: String? = null) : RuntimeException(message)

interface TemporalAccessor

enum class DayOfWeek { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY; val value: Int get() = ordinal + 1 }

class Instant private constructor(private val t: kotlin.time.Instant) : Comparable<Instant>, TemporalAccessor {
    fun toEpochMilli(): Long = t.toEpochMilliseconds()
    val epochSecond: Long get() = t.epochSeconds
    fun atZone(z: ZoneId): ZonedDateTime = daScrivere("time zones")
    fun atOffset(o: ZoneOffset): OffsetDateTime = OffsetDateTime.parse(t.toString()) // UTC is the only offset there is here.
    fun plus(n: Long, unit: ChronoUnit): Instant = ofEpochMilli(toEpochMilli() + n * unit.ms)
    fun truncatedTo(unit: ChronoUnit): Instant = ofEpochMilli(toEpochMilli().floorDiv(unit.ms) * unit.ms)
    override fun compareTo(other: Instant): Int = t.compareTo(other.t)
    override fun equals(other: Any?): Boolean = other is Instant && other.t == t
    override fun hashCode(): Int = t.hashCode()
    override fun toString(): String = t.toString()
    companion object {
        fun now(): Instant = Instant(kotlin.time.Clock.System.now())
        fun ofEpochMilli(ms: Long): Instant = Instant(kotlin.time.Instant.fromEpochMilliseconds(ms))
        fun ofEpochSecond(s: Long): Instant = ofEpochMilli(s * 1000)
        fun parse(s: CharSequence): Instant = Instant(kotlin.time.Instant.parse(s))
    }
}

open class ZoneId(val id: String) {
    val rules: java.time.zone.ZoneRules get() = daScrivere("time zones")
    companion object { fun of(id: String): ZoneId = ZoneId(id); fun systemDefault(): ZoneId = daScrivere("the phone's time zone") }
}
class ZoneOffset private constructor(id: String) : ZoneId(id) { companion object { val UTC = ZoneOffset("Z") } }

class LocalDate private constructor(private val day: Long) : Comparable<LocalDate>, TemporalAccessor {
    private val ymd: IntArray by lazy {
        val z = day + 719468; val era = z.floorDiv(146097L); val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365; val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153; val m = if (mp < 10) mp + 3 else mp - 9
        intArrayOf((yoe + era * 400 + if (m <= 2) 1 else 0).toInt(), m.toInt(), (doy - (153 * mp + 2) / 5 + 1).toInt())
    }
    val year: Int get() = ymd[0]
    val monthValue: Int get() = ymd[1]
    val dayOfMonth: Int get() = ymd[2]
    val dayOfWeek: DayOfWeek get() = DayOfWeek.entries[(day + 3).mod(7L).toInt()]
    fun toEpochDay(): Long = day
    fun plusDays(n: Long) = LocalDate(day + n)
    fun minusDays(n: Long) = LocalDate(day - n)
    fun plusWeeks(n: Long) = LocalDate(day + 7 * n)
    fun plusMonths(n: Long): LocalDate { val t = year * 12L + monthValue - 1 + n; val y = t.floorDiv(12L).toInt(); val m = t.mod(12L).toInt() + 1; return of(y, m, minOf(dayOfMonth, days(y, m))) }
    fun minusMonths(n: Long) = plusMonths(-n)
    fun isAfter(o: LocalDate) = day > o.day
    fun isBefore(o: LocalDate) = day < o.day
    fun atStartOfDay(z: ZoneId): ZonedDateTime = daScrivere("time zones")
    fun atTime(t: LocalTime): LocalDateTime = LocalDateTime(this, t)
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun compareTo(other: LocalDate): Int = day.compareTo(other.day)
    override fun equals(other: Any?): Boolean = other is LocalDate && other.day == day
    override fun hashCode(): Int = day.hashCode()
    override fun toString(): String = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"
    companion object {
        val MAX: LocalDate get() = of(999_999_999, 12, 31)
        private fun days(y: Int, m: Int) = when (m) { 2 -> if (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
        fun of(y: Int, m: Int, d: Int): LocalDate {
            if (m !in 1..12 || d !in 1..days(y, m)) throw DateTimeException("not a date: $y-$m-$d")
            val yy = (if (m <= 2) y - 1 else y).toLong(); val era = yy.floorDiv(400L); val yoe = yy - era * 400
            val doy = (153L * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
            return LocalDate(era * 146097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468)
        }
        fun ofEpochDay(d: Long) = LocalDate(d)
        fun now(): LocalDate = now(ZoneId.systemDefault())
        fun now(z: ZoneId): LocalDate = daScrivere("time zones")
        private val ISO = Regex("(\\d{4})-(\\d{2})-(\\d{2})")
        fun parse(s: CharSequence): LocalDate = ISO.matchEntire(s)?.destructured?.let { (y, m, d) -> of(y.toInt(), m.toInt(), d.toInt()) } ?: throw DateTimeException("not a date: $s")
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalDate = daScrivere("dates by a pattern")
    }
}

class LocalTime private constructor(private val s: Int) : Comparable<LocalTime>, TemporalAccessor {
    val hour: Int get() = s / 3600
    val minute: Int get() = s / 60 % 60
    fun plusSeconds(n: Long) = LocalTime((s + n).mod(86400L).toInt())
    fun format(f: DateTimeFormatter): String = com.xlollx.songport.ios.Dates.format(f.pattern, com.xlollx.songport.ios.Dates.Parts(0, 0, 0, hour, minute, s % 60))
    override fun compareTo(other: LocalTime): Int = s.compareTo(other.s)
    override fun equals(other: Any?): Boolean = other is LocalTime && other.s == s
    override fun hashCode(): Int = s
    override fun toString(): String = listOfNotNull(hour, minute, (s % 60).takeIf { it > 0 }).joinToString(":") { it.toString().padStart(2, '0') }
    companion object {
        fun of(h: Int, m: Int): LocalTime { if (h !in 0..23 || m !in 0..59) throw DateTimeException("not a time: $h:$m"); return LocalTime(h * 3600 + m * 60) }
        fun now(): LocalTime = com.xlollx.songport.ios.Dates.parts(java.lang.System.currentTimeMillis()).let { LocalTime(it.hour * 3600 + it.minute * 60 + it.second) }
        private val ISO = Regex("(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)?")
        fun parse(t: CharSequence): LocalTime = ISO.matchEntire(t)?.destructured?.let { (h, m, s) -> LocalTime(of(h.toInt(), m.toInt()).s + (s.toIntOrNull() ?: 0)) } ?: throw DateTimeException("not a time: $t")
    }
}

class LocalDateTime(private val date: LocalDate, private val time: LocalTime) : TemporalAccessor {
    fun toLocalDate() = date
    fun toLocalTime() = time
    fun atZone(z: ZoneId): ZonedDateTime = daScrivere("time zones")
}
class ZonedDateTime private constructor() : TemporalAccessor {
    fun toInstant(): Instant = daScrivere("time zones")
    fun toLocalDate(): LocalDate = daScrivere("time zones")
    fun toLocalTime(): LocalTime = daScrivere("time zones")
    fun format(f: DateTimeFormatter): String = f.format(this)
    companion object { fun parse(s: CharSequence, f: DateTimeFormatter): ZonedDateTime = daScrivere("dates by a pattern") }
}
class OffsetDateTime private constructor(private val text: String) : TemporalAccessor {
    val offset: ZoneOffset get() = daScrivere("time zones")
    fun toInstant(): Instant = Instant.parse(text)
    fun toLocalDate(): LocalDate = LocalDate.parse(text.substringBefore('T'))
    fun toLocalTime(): LocalTime = LocalTime.parse(text.substringAfter('T').substringBefore('Z').substringBefore('+').substringBefore('-'))
    companion object { fun parse(s: CharSequence): OffsetDateTime { Instant.parse(s); return OffsetDateTime(s.toString()) } }
}
