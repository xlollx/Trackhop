package com.xlollx.songport.community

import com.xlollx.songport.data.AtomicFiles
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

/**
 * How many reports left from here today, so that one person, or a mistake of ours, does not use up the day of
 * everybody. A day and a number in a file of this device: nothing of it is ever sent, and it does not stop who means harm.
 * The day is UTC, as the database's; only today's number counts, so a clock moved either way blocks nothing for longer than a day.
 */
internal class CommunityDay(private val file: File, private val clock: () -> Long) {
    private fun today(): String = Instant.ofEpochMilli(clock()).atZone(ZoneOffset.UTC).toLocalDate().toString()

    @Synchronized fun used(): Int = runCatching {
        val (day, n) = file.readText().trim().split(' ')
        if (day == today()) n.toInt().coerceAtLeast(0) else 0
    }.getOrDefault(0)

    val full: Boolean get() = used() >= MOST

    /** Counts one before it leaves, and answers its day for [giveBack]; null when today's are used up. Fails when it cannot be written. */
    @Synchronized fun take(): String? {
        val n = used()
        if (n >= MOST) return null
        return today().also { AtomicFiles.write(file, "$it ${n + 1}") }
    }

    /** The one counted on [day] did not arrive, and that is sure. */
    @Synchronized fun giveBack(day: String) {
        if (day == today()) runCatching { AtomicFiles.write(file, "$day ${maxOf(0, used() - 1)}") }
    }

    companion object {
        /** The number is in the texts too (`community_day_full`). */
        const val MOST = 5
    }
}
