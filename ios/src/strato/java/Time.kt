@file:Suppress("UNUSED_PARAMETER")

package java.time

import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

class DateTimeException(message: String? = null) : RuntimeException(message)

interface TemporalAccessor

enum class DayOfWeek { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;
    val value: Int get() = ordinal + 1
    fun getDisplayName(s: java.time.format.TextStyle, l: java.util.Locale): String = com.xlollx.songport.ios.Dates.dayName(ordinal, s == java.time.format.TextStyle.SHORT, l.toLanguageTag())
    companion object { fun of(n: Int): DayOfWeek = entries[n - 1] }
}

class Instant private constructor(private val t: kotlin.time.Instant) : Comparable<Instant>, TemporalAccessor {
    fun toEpochMilli(): Long = t.toEpochMilliseconds()
    val epochSecond: Long get() = t.epochSeconds
    fun atZone(z: ZoneId): ZonedDateTime = ZonedDateTime(t, z)
    fun atOffset(o: ZoneOffset): OffsetDateTime = OffsetDateTime.parse(t.toString()) // UTC is the only offset there is here.
    fun isAfter(o: Instant) = t > o.t
    fun isBefore(o: Instant) = t < o.t
    fun plusMillis(n: Long): Instant = ofEpochMilli(toEpochMilli() + n)
    fun plusSeconds(n: Long): Instant = plusMillis(n * 1000)
    fun minus(n: Long, unit: ChronoUnit): Instant = plus(-n, unit)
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

/** The zones and their rules are the phone's own (kotlinx-datetime: NSTimeZone on an iPhone). */
open class ZoneId internal constructor(internal val zone: kotlinx.datetime.TimeZone) {
    val id: String get() = zone.id
    /** A zone that never changes is its distance from Greenwich. */
    fun normalized(): ZoneId = (zone as? kotlinx.datetime.FixedOffsetTimeZone)?.let { ZoneOffset.seconds(it.offset.totalSeconds) } ?: this
    val rules: java.time.zone.ZoneRules get() = java.time.zone.ZoneRules(this)
    override fun equals(other: Any?): Boolean = other is ZoneId && other.id == id
    override fun hashCode(): Int = id.hashCode()
    override fun toString(): String = id
    companion object {
        fun of(id: String): ZoneId = try { ZoneId(kotlinx.datetime.TimeZone.of(id)) } catch (e: IllegalArgumentException) { throw DateTimeException("not a time zone: $id") }
        fun getAvailableZoneIds(): Set<String> = kotlinx.datetime.TimeZone.availableZoneIds
        fun systemDefault(): ZoneId = ZoneId(kotlinx.datetime.TimeZone.currentSystemDefault())
    }
}
class ZoneOffset private constructor(private val offset: kotlinx.datetime.UtcOffset) : ZoneId(kotlinx.datetime.FixedOffsetTimeZone(offset)) {
    val totalSeconds: Int get() = offset.totalSeconds
    companion object { val UTC = ZoneOffset(kotlinx.datetime.UtcOffset.ZERO); internal fun seconds(n: Int) = ZoneOffset(kotlinx.datetime.UtcOffset(seconds = n)) }
}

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
    fun atStartOfDay(z: ZoneId): ZonedDateTime = ZonedDateTime(kotlinx.datetime.LocalDate(year, monthValue, dayOfMonth).atStartOfDayIn(z.zone), z)
    fun atTime(t: LocalTime): LocalDateTime = LocalDateTime(this, t)
    fun atTime(h: Int, m: Int): LocalDateTime = atTime(LocalTime.of(h, m))
    fun atStartOfDay(): LocalDateTime = atTime(0, 0)
    fun withDayOfMonth(d: Int): LocalDate = of(year, monthValue, d)
    fun withMonth(m: Int): LocalDate = of(year, m, minOf(dayOfMonth, days(year, m)))
    fun withDayOfYear(d: Int): LocalDate = of(year, 1, 1).plusDays(d - 1L)
    val dayOfYear: Int get() = (day - of(year, 1, 1).day + 1).toInt()
    fun plusYears(n: Long): LocalDate = plusMonths(12 * n)
    fun minusYears(n: Long): LocalDate = plusMonths(-12 * n)
    fun minusWeeks(n: Long) = LocalDate(day - 7 * n)
    fun isEqual(o: LocalDate) = day == o.day
    fun lengthOfMonth(): Int = days(year, monthValue)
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
        fun now(z: ZoneId): LocalDate = Instant.now().atZone(z).toLocalDate()
        private val ISO = Regex("(\\d{4})-(\\d{2})-(\\d{2})")
        fun parse(s: CharSequence): LocalDate = ISO.matchEntire(s)?.destructured?.let { (y, m, d) -> of(y.toInt(), m.toInt(), d.toInt()) } ?: throw DateTimeException("not a date: $s")
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalDate = com.xlollx.songport.ios.Dates.read(s.toString(), f.pattern).let { of(it.year, it.month, it.day) }
    }
}

class LocalTime private constructor(private val s: Int) : Comparable<LocalTime>, TemporalAccessor {
    val hour: Int get() = s / 3600
    val minute: Int get() = s / 60 % 60
    val second: Int get() = s % 60
    fun plusSeconds(n: Long) = LocalTime((s + n).mod(86400L).toInt())
    fun plusMinutes(n: Long) = plusSeconds(60 * n)
    fun toSecondOfDay(): Int = s
    fun isBefore(o: LocalTime) = s < o.s
    fun isAfter(o: LocalTime) = s > o.s
    fun format(f: DateTimeFormatter): String = com.xlollx.songport.ios.Dates.format(f.pattern, com.xlollx.songport.ios.Dates.Parts(0, 0, 0, hour, minute, s % 60))
    override fun compareTo(other: LocalTime): Int = s.compareTo(other.s)
    override fun equals(other: Any?): Boolean = other is LocalTime && other.s == s
    override fun hashCode(): Int = s
    override fun toString(): String = listOfNotNull(hour, minute, (s % 60).takeIf { it > 0 }).joinToString(":") { it.toString().padStart(2, '0') }
    companion object {
        internal fun ofSecond(n: Int) = LocalTime(n)
        fun ofSecondOfDay(n: Long) = LocalTime(n.toInt())
        fun of(h: Int, m: Int, s: Int): LocalTime = of(h, m).plusSeconds(s.toLong())
        val MIDNIGHT = LocalTime(0)
        fun of(h: Int, m: Int): LocalTime { if (h !in 0..23 || m !in 0..59) throw DateTimeException("not a time: $h:$m"); return LocalTime(h * 3600 + m * 60) }
        fun now(): LocalTime = com.xlollx.songport.ios.Dates.parts(java.lang.System.currentTimeMillis()).let { LocalTime(it.hour * 3600 + it.minute * 60 + it.second) }
        private val ISO = Regex("(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)?")
        fun parse(t: CharSequence): LocalTime = ISO.matchEntire(t)?.destructured?.let { (h, m, s) -> LocalTime(of(h.toInt(), m.toInt()).s + (s.toIntOrNull() ?: 0)) } ?: throw DateTimeException("not a time: $t")
    }
}

class LocalDateTime(private val date: LocalDate, private val time: LocalTime) : TemporalAccessor, Comparable<LocalDateTime> {
    val year: Int get() = date.year
    val monthValue: Int get() = date.monthValue
    val dayOfMonth: Int get() = date.dayOfMonth
    val dayOfWeek: DayOfWeek get() = date.dayOfWeek
    val hour: Int get() = time.hour
    val minute: Int get() = time.minute
    val second: Int get() = time.second
    override fun compareTo(other: LocalDateTime): Int = date.compareTo(other.date).let { if (it != 0) it else time.compareTo(other.time) }
    fun isAfter(o: LocalDateTime) = this > o
    fun isBefore(o: LocalDateTime) = this < o
    fun plusDays(n: Long) = LocalDateTime(date.plusDays(n), time)
    fun withHour(h: Int) = LocalDateTime(date, LocalTime.of(h, time.minute, time.second))
    fun minusDays(n: Long) = LocalDateTime(date.minusDays(n), time)
    private fun later(seconds: Long): LocalDateTime { val s = time.toSecondOfDay() + seconds; return LocalDateTime(date.plusDays(s.floorDiv(86_400L)), LocalTime.ofSecondOfDay(s.mod(86_400L))) }
    fun plusSeconds(n: Long) = later(n)
    fun plusMinutes(n: Long) = later(n * 60)
    fun plusHours(n: Long) = later(n * 3600)
    fun minusMinutes(n: Long) = later(-n * 60)
    fun minusHours(n: Long) = later(-n * 3600)
    fun toInstant(o: ZoneOffset): Instant = atZone(o).toInstant()
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun equals(other: Any?): Boolean = other is LocalDateTime && other.date == date && other.time == time
    override fun hashCode(): Int = date.hashCode() * 31 + time.hashCode()
    override fun toString(): String = "${date}T$time"
    fun toLocalDate() = date
    fun toLocalTime() = time
    /** Time is kept to the second here: there is nothing smaller to take away. */
    fun withNano(n: Int) = this
    fun withSecond(n: Int) = LocalDateTime(date, LocalTime.ofSecondOfDay((time.toSecondOfDay() - time.second + n).toLong()))
    companion object {
        fun of(d: LocalDate, t: LocalTime) = LocalDateTime(d, t)
        fun of(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime(LocalDate.of(y, m, d), LocalTime.of(h, min))
        fun now(): LocalDateTime = LocalDateTime(LocalDate.now(), LocalTime.now())
        fun now(z: ZoneId): LocalDateTime = Instant.now().atZone(z).toLocalDateTime()
        fun ofInstant(i: Instant, z: ZoneId): LocalDateTime = i.atZone(z).toLocalDateTime()
        fun parse(s: CharSequence) = LocalDateTime(LocalDate.parse(s.toString().substringBefore('T')), LocalTime.parse(s.toString().substringAfter('T')))
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalDateTime = com.xlollx.songport.ios.Dates.read(s.toString(), f.pattern).let { LocalDateTime(LocalDate.of(it.year, it.month, it.day), LocalTime.of(it.hour, it.minute).plusSeconds(it.second.toLong())) }
    }
    /** An hour the clocks skip becomes the one after, an hour they repeat is the first, as in Java. */
    fun atZone(z: ZoneId): ZonedDateTime = ZonedDateTime(kx(date, time).toInstant(z.zone), z)
}
class ZonedDateTime internal constructor(private val at: kotlin.time.Instant, val zone: ZoneId) : TemporalAccessor {
    private val local = at.toLocalDateTime(zone.zone)
    fun toInstant(): Instant = Instant.ofEpochMilli(at.toEpochMilliseconds())
    fun toLocalDate(): LocalDate = LocalDate.of(local.year, local.month.ordinal + 1, local.day)
    fun toLocalTime(): LocalTime = LocalTime.ofSecond(local.hour * 3600 + local.minute * 60 + local.second)
    fun toLocalDateTime(): LocalDateTime = LocalDateTime(toLocalDate(), toLocalTime())
    val year: Int get() = local.year
    val monthValue: Int get() = local.month.ordinal + 1
    val dayOfMonth: Int get() = local.day
    val dayOfWeek: DayOfWeek get() = toLocalDate().dayOfWeek
    val hour: Int get() = local.hour
    val minute: Int get() = local.minute
    val second: Int get() = local.second
    val offset: ZoneOffset get() = zone.rules.getOffset(toInstant())
    private fun same(d: LocalDate) = LocalDateTime(d, toLocalTime()).atZone(zone)
    fun withDayOfMonth(d: Int) = same(toLocalDate().withDayOfMonth(d))
    fun plusDays(n: Long) = same(toLocalDate().plusDays(n))
    fun minusDays(n: Long) = same(toLocalDate().minusDays(n))
    fun plusWeeks(n: Long) = same(toLocalDate().plusWeeks(n))
    fun plusMonths(n: Long) = same(toLocalDate().plusMonths(n))
    fun minusMonths(n: Long) = same(toLocalDate().plusMonths(-n))
    fun truncatedTo(u: ChronoUnit): ZonedDateTime = if (u == ChronoUnit.DAYS) toLocalDate().atStartOfDay(zone) else ZonedDateTime(kotlin.time.Instant.fromEpochMilliseconds(at.toEpochMilliseconds().floorDiv(u.ms) * u.ms), zone)
    fun isAfter(o: ZonedDateTime) = at > o.at
    fun isBefore(o: ZonedDateTime) = at < o.at
    fun toEpochSecond(): Long = at.epochSeconds
    fun format(f: DateTimeFormatter): String = f.format(this)
    fun withZoneSameInstant(z: ZoneId): ZonedDateTime = ZonedDateTime(at, z)
    companion object {
        fun now(): ZonedDateTime = now(ZoneId.systemDefault())
        fun now(z: ZoneId): ZonedDateTime = Instant.now().atZone(z)
        fun of(d: LocalDate, t: LocalTime, z: ZoneId): ZonedDateTime = LocalDateTime(d, t).atZone(z)
        fun of(d: LocalDateTime, z: ZoneId): ZonedDateTime = d.atZone(z)
        fun of(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int, nano: Int, z: ZoneId): ZonedDateTime = of(LocalDate.of(y, m, d), LocalTime.of(h, min).plusSeconds(s.toLong()), z)
        fun parse(s: CharSequence, f: DateTimeFormatter): ZonedDateTime = com.xlollx.songport.ios.Dates.read(s.toString(), f.pattern).let { p ->
            LocalDateTime(LocalDate.of(p.year, p.month, p.day), LocalTime.of(p.hour, p.minute).plusSeconds(p.second.toLong())).atZone(ZoneOffset.UTC)
        }
    }
}
private fun kx(d: LocalDate, t: LocalTime) = kotlinx.datetime.LocalDateTime(d.year, d.monthValue, d.dayOfMonth, t.hour, t.minute, t.second)
class OffsetDateTime private constructor(private val local: LocalDateTime, val offset: ZoneOffset, private val millis: Long) : TemporalAccessor {
    fun toInstant(): Instant = Instant.ofEpochMilli(local.toInstant(offset).toEpochMilli() + millis)
    fun toLocalDate(): LocalDate = local.toLocalDate()
    fun toLocalTime(): LocalTime = local.toLocalTime()
    companion object {
        /** The seconds may be missing, as in "2030-04-02T19:30-05:00". */
        private val ISO = Regex("([^T]+T[0-9:]+)(?:\\.([0-9]+))?(?:Z|([+-])([0-9]{2})(?::([0-9]{2}))?(?::([0-9]{2}))?)")
        fun parse(s: CharSequence): OffsetDateTime {
            val (at, part, sign, h, m, sec) = ISO.matchEntire(s.toString().uppercase())?.destructured ?: throw DateTimeException("not a date with its offset: $s")
            val away = (h.toIntOrNull() ?: 0) * 3600 + (m.toIntOrNull() ?: 0) * 60 + (sec.toIntOrNull() ?: 0)
            return OffsetDateTime(LocalDateTime.parse(at), ZoneOffset.seconds(if (sign == "-") -away else away), part.padEnd(3, '0').take(3).toLongOrNull() ?: 0)
        }
    }
}
enum class Month { JANUARY, FEBRUARY, MARCH, APRIL, MAY, JUNE, JULY, AUGUST, SEPTEMBER, OCTOBER, NOVEMBER, DECEMBER;
    val value: Int get() = ordinal + 1
    fun getDisplayName(s: java.time.format.TextStyle, l: java.util.Locale): String =
        com.xlollx.songport.ios.Dates.monthName(ordinal, s == java.time.format.TextStyle.SHORT || s == java.time.format.TextStyle.SHORT_STANDALONE, l.toLanguageTag())
}

class YearMonth private constructor(val year: Int, val monthValue: Int) : Comparable<YearMonth> {
    val month: Month get() = Month.entries[monthValue - 1]
    fun plusMonths(n: Long): YearMonth = (year * 12L + monthValue - 1 + n).let { YearMonth(it.floorDiv(12L).toInt(), it.mod(12L).toInt() + 1) }
    fun minusMonths(n: Long) = plusMonths(-n)
    fun atDay(d: Int): LocalDate = LocalDate.of(year, monthValue, d)
    override fun compareTo(other: YearMonth): Int = compareValuesBy(this, other, { it.year }, { it.monthValue })
    override fun equals(other: Any?): Boolean = other is YearMonth && compareTo(other) == 0
    override fun hashCode(): Int = year * 12 + monthValue
    override fun toString(): String = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}"
    companion object { fun of(y: Int, m: Int) = YearMonth(y, m); fun from(d: LocalDate) = YearMonth(d.year, d.monthValue); fun from(d: OffsetDateTime) = from(d.toLocalDate()); fun from(d: LocalDateTime) = from(d.toLocalDate()); fun from(d: ZonedDateTime) = from(d.toLocalDate()) }
}
