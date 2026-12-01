package com.xlollx.songport.notify

import java.time.LocalDate

/**
 * The season's greetings, given only in the bell's history (NotifyHistory): no system notification, no
 * sound, no network. Each shows once, from its day to the day after, by the device's own date.
 */
object Greetings {
    enum class Kind(val key: String, val emoji: String, val english: String) {
        HOLIDAYS("holidays", "🎄", "Happy holidays from Trackhop"),
        NEW_YEAR("newyear", "🎆", "Happy New Year from Trackhop"),
    }

    /** The greeting due on [today]: 25 and 26 December, 1 and 2 January; none on other days. */
    fun due(today: LocalDate): Kind? = when {
        today.monthValue == 12 && today.dayOfMonth in 25..26 -> Kind.HOLIDAYS
        today.monthValue == 1 && today.dayOfMonth in 1..2 -> Kind.NEW_YEAR
        else -> null
    }

    /** The date the greetings go by; tests set it so that none depends on the real day. */
    @Volatile var today: () -> LocalDate = { LocalDate.now() }

    /** One id for the season, so that opening the app again never adds a second one. */
    fun entryId(kind: Kind, today: LocalDate): String = "greeting-${kind.key}-${today.year}"

    /** Adds the greeting due on [today] to [history], once; [text] gives its words (without the emoji) in the user's language. */
    fun post(history: NotifyHistory, today: LocalDate = this.today(), text: (Kind) -> String = { it.english }) {
        val kind = due(today) ?: return
        history.addWithId(entryId(kind, today), "greeting", kind.emoji + " " + text(kind))
    }
}
