package com.xlollx.songport.sync

import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * The monthly notice of Hopback: in the first days of a month, that the month before is over and its Hopback can be made.
 * Off until the person turns it on, once a month at most, and none where a Hopback was already made in the new month.
 * It reads nothing and asks no service: the Hopback is made only when the person makes it.
 */
object HopbackNotice {
    /** The last month told of (or the one it was turned on in): of this device only. */
    private const val STATE = "hopback_notice"
    private const val TOLD = "told"
    /** The history's kind of its entry. */
    const val KIND = "hopback"
    /** Not told any more after this day: a phone long off, or a backup put back late, says nothing of a month gone by. */
    const val LAST_DAY = 7
    /** From this hour of the day on: not in the night the month changes. */
    const val FROM_HOUR = 10

    fun on(env: Env): Boolean = env.store.data.settings.hopbackNotice

    /** Turned on, it starts with the next month: whoever turns it on is on Hopback's page already. */
    fun turn(env: Env, on: Boolean, now: LocalDateTime = LocalDateTime.now()) {
        if (on && !on(env)) env.keyValues(STATE)[TOLD] = YearMonth.from(now).toString()
        env.store.updateSettings { it.copy(hopbackNotice = on) }
    }

    /** The month to tell of now, or null. */
    fun due(env: Env, now: LocalDateTime = LocalDateTime.now()): YearMonth? {
        if (!on(env) || now.dayOfMonth > LAST_DAY || now.hour < FROM_HOUR) return null
        val month = YearMonth.from(now)
        if (env.keyValues(STATE)[TOLD].orEmpty() >= month.toString()) return null
        val zone = ZoneId.systemDefault()
        if (env.store.data.wrapped.any { YearMonth.from(Instant.ofEpochMilli(it.madeAt).atZone(zone)) >= month }) return null
        return month.minusMonths(1)
    }

    fun markTold(env: Env, now: LocalDateTime = LocalDateTime.now()) { env.keyValues(STATE)[TOLD] = YearMonth.from(now).toString() }

    /** "Hopback · November" and what can be done, in the words of [env]. */
    fun message(env: Env, month: YearMonth, locale: Locale): Notify.Message = Notify.Message(
        env.text("discover_wrapped_title") + " · " + month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) },
        env.text("hopback_notice_text"),
    )

    /** The channels that take it, enabled and ready. */
    fun channels(env: Env): List<Notify.Channel> =
        runCatching { Notify.channels(env) }.getOrDefault(emptyList()).filter { it.enabled && it.missing().isEmpty() && Notify.Event.HOPBACK in it.events }

    val TARGET: NotifTarget = NotifTarget.Hopback
}
