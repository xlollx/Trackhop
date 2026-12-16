package com.xlollx.songport.sync

import kotlin.math.roundToInt

/**
 * The Hopback told as a story of cards (records, grooves, a turntable): which cards a [Wrapped.Saved]
 * has and in which variant, and the few figures they say that are not kept as they are. Pure, so the
 * app, the server and the site tell the same story from the same Hopback.
 */
object HopbackDeck {
    /** The cards, in their order. [LABEL] is also the picture shared (9:16; its 1:1 cut is drawn from the same figures). */
    enum class Card { REWIND, NEEDLE, ROTATION, TOP_SONGS, TOP_ARTISTS, COUNTER, GROOVES, SPEED, SIDES, LABEL }

    /** Picks offered on "Drop the needle": the top artists, shuffled. */
    const val NEEDLE_PICKS = 3

    /**
     * The record speed a musical age plays at: the younger the ears, the faster the record. Up to the
     * first of [SPEED_AGES] 78 rpm, up to the second 45, older 33⅓. The one place the rule lives.
     */
    enum class Speed(val label: String, val rpm: Float) { RPM_33("33⅓", 100f / 3), RPM_45("45", 45f), RPM_78("78", 78f) }

    /** The highest age of 78 rpm and of 45 rpm (older: 33⅓). */
    val SPEED_AGES: Pair<Int, Int> = 25 to 40

    fun speed(age: Int): Speed = when {
        age <= SPEED_AGES.first -> Speed.RPM_78
        age <= SPEED_AGES.second -> Speed.RPM_45
        else -> Speed.RPM_33
    }

    /** What side B of "Side A / Side B" tells: the artists new in the period, the songs at both ends (the oldest, the one added last), or nothing. */
    enum class SideB { DISCOVERIES, SONGS, NONE }

    fun sideB(w: Wrapped.Saved): SideB = when {
        w.listening && w.allDiscoveries.isNotEmpty() -> SideB.DISCOVERIES
        w.oldest != null || (!w.listening && w.newest != null) -> SideB.SONGS
        else -> SideB.NONE
    }

    /** The cards of [w], in order: a card with nothing to say is left out. */
    fun cards(w: Wrapped.Saved): List<Card> = buildList {
        add(Card.REWIND)
        if (w.topArtists.size >= NEEDLE_PICKS) add(Card.NEEDLE)
        if (w.topArtists.isNotEmpty()) add(Card.ROTATION)
        // The songs played most (listening); else the artists, played most or most present (a library), when there are more than the No. 1.
        if (w.topTracks.isNotEmpty()) add(Card.TOP_SONGS) else if (w.topArtists.size >= 2) add(Card.TOP_ARTISTS)
        if (w.trackCount > 0 || w.plays > 0 || w.artistCount > 0) add(Card.COUNTER)
        if (w.decades.isNotEmpty()) add(Card.GROOVES)
        // No musical age (fewer than Wrapped.MIN_DATED dated songs): the speed card tells the top decade instead.
        if (w.age != null || w.decades.isNotEmpty()) add(Card.SPEED)
        if (w.topArtists.isNotEmpty()) add(Card.SIDES)
        add(Card.LABEL)
    }

    /** The speed card tells the top decade, not the age: there is no age. */
    fun speedTellsDecade(w: Wrapped.Saved): Boolean = w.age == null

    /** The artists counted by songs (a library Hopback, or one of listening whose service ranked without counting). */
    fun artistsBySongs(w: Wrapped.Saved): Boolean = !w.listening

    /**
     * "About 1 in every N things you played": N for [artist] among [w]'s plays, only when [w]'s plays are every
     * play of the period ([Wrapped.Saved.playsExact]) and the artist's are counted. Null otherwise, or when the
     * figures do not hold together (more plays for the artist than in all).
     */
    fun oneIn(w: Wrapped.Saved, artist: Wrapped.Artist): Int? {
        if (!w.playsExact || w.plays <= 0 || artist.plays <= 0 || artist.plays > w.plays) return null
        return (w.plays.toDouble() / artist.plays).roundToInt().coerceAtLeast(1)
    }

    /** Plays a day over the period, when the plays are every play of a period of known length; null otherwise or under one a day. */
    fun perDay(w: Wrapped.Saved): Int? {
        val days = Listening.Period.of(w.period)?.days ?: return null
        if (!w.playsExact || days <= 0 || w.plays <= 0) return null
        return (w.plays.toDouble() / days).roundToInt().takeIf { it >= 1 }
    }

    /** The No. 1 artist's song played most: the first of the top songs that is theirs; null when none is. */
    fun topSongOf(w: Wrapped.Saved, artist: Wrapped.Artist): Wrapped.Song? {
        val k = Matcher.normalizeArtist(artist.name)
        return w.topTracks.firstOrNull { Matcher.normalizeArtist(it.artist) == k }
    }

    /** The share of the dated songs in decades past the ones kept ("Other decades together"), in whole percent; 0 when none. */
    fun otherDecades(w: Wrapped.Saved): Int = (100 - w.decades.sumOf { it.percent }).coerceAtLeast(0)

    /**
     * The three picks of "Drop the needle": the first [NEEDLE_PICKS] top artists in an order that depends on the
     * Hopback alone ([Wrapped.Saved.id]), so it stays the same each time it is shown, and seldom puts the answer first.
     */
    fun needlePicks(w: Wrapped.Saved): List<Wrapped.Artist> {
        val top = w.topArtists.take(NEEDLE_PICKS)
        if (top.size < 2) return top
        val r = java.util.Random(w.id.hashCode().toLong())
        val shuffled = top.shuffled(r)
        // The No. 1 in the middle or on the right: on the left it is the first thing tapped.
        return if (shuffled.first() == top.first()) shuffled.drop(1) + shuffled.first() else shuffled
    }
}
