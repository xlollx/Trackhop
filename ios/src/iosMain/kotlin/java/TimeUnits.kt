package java.time.temporal

enum class ChronoUnit(val ms: Long) { MILLIS(1), SECONDS(1_000), MINUTES(60_000), HOURS(3_600_000), DAYS(86_400_000) }
