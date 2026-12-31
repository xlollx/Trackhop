package java.time.zone

import kotlinx.datetime.offsetAt

class ZoneRules internal constructor(private val z: java.time.ZoneId) {
    fun getOffset(at: java.time.Instant): java.time.ZoneOffset = java.time.ZoneOffset.seconds(z.zone.offsetAt(kotlin.time.Instant.fromEpochMilliseconds(at.toEpochMilli())).totalSeconds)
}
