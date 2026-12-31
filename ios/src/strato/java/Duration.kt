package java.time

class Duration private constructor(private val ms: Long) : Comparable<Duration> {
    fun toMillis(): Long = ms
    fun toSeconds(): Long = ms / 1000
    fun toMinutes(): Long = ms / 60_000
    fun toHours(): Long = ms / 3_600_000
    fun toDays(): Long = ms / 86_400_000
    val seconds: Long get() = ms / 1000
    override fun compareTo(other: Duration): Int = ms.compareTo(other.ms)
    companion object {
        fun ofMillis(n: Long) = Duration(n); fun ofSeconds(n: Long) = Duration(n * 1000); fun ofMinutes(n: Long) = Duration(n * 60_000); fun ofHours(n: Long) = Duration(n * 3_600_000); fun ofDays(n: Long) = Duration(n * 86_400_000)
        fun parse(s: CharSequence): Duration = Duration((kotlin.time.Duration.parseIsoStringOrNull(s.toString()) ?: throw DateTimeException("not a duration: $s")).inWholeMilliseconds)
        fun between(a: Instant, b: Instant) = Duration(b.toEpochMilli() - a.toEpochMilli())
    }
}
