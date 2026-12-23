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
     * The fewest top songs the last card can show as a cassette, in place of the record of the top artists (the
     * site's TAPE_MIN): with fewer, the record only, and no choice is offered.
     */
    const val TAPE_MIN = 3

    /** The last card offers a cassette of the top songs: [w] has [TAPE_MIN] of them or more. */
    fun offersTape(w: Wrapped.Saved): Boolean = w.topTracks.size >= TAPE_MIN

    /** The cassette's songs: the top songs, up to five. */
    fun tapeSongs(w: Wrapped.Saved): List<Wrapped.Song> = w.topTracks.take(5)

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
        // The plays, or the different songs and artists when they are real counts, not a ranking's length ([countsReal]).
        if (w.plays > 0 || (countsReal(w) && (w.trackCount > 0 || w.artistCount > 0))) add(Card.COUNTER)
        if (w.decades.isNotEmpty()) add(Card.GROOVES)
        // No musical age (fewer than Wrapped.MIN_DATED dated songs): the speed card tells the top decade instead.
        if (w.age != null || w.decades.isNotEmpty()) add(Card.SPEED)
        if (w.topArtists.isNotEmpty()) add(Card.SIDES)
        add(Card.LABEL)
    }

    /**
     * [w]'s [Wrapped.Saved.trackCount] and [Wrapped.Saved.artistCount] are the different songs and artists of the
     * period, to be said as such: a library's always; listening only when the service counted them
     * ([Wrapped.Saved.countsExact]), never the length of a ranking (Spotify's top 50). A Hopback made before the
     * flag was kept: real where its plays were every play (Last.fm's API, which also gives the totals).
     */
    fun countsReal(w: Wrapped.Saved): Boolean = !w.listening || (w.countsExact ?: w.playsExact)

    /** [w] speaks of all time, not of its year: the label prints "All time" where the year goes. */
    fun allTime(w: Wrapped.Saved): Boolean = Listening.Period.of(w.period) == Listening.Period.ALL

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

    /** The No. 1 artist's song played most: the first of the top songs that is theirs; null when none is. Asked of a [tidy] Hopback. */
    fun topSongOf(w: Wrapped.Saved, artist: Wrapped.Artist): Wrapped.Song? {
        val k = Matcher.normalizeArtist(artist.name)
        return w.topTracks.firstOrNull { Matcher.normalizeArtist(it.artist) == k }
    }

    // ------------------------------------------------------------------ video titles

    /** A video's own tag after its title: "(Official Video)", "[Official Audio]", "(Lyric Video)", "(Visualizer)"… */
    private val VIDEO_TAG = Regex(
        "\\s*[(\\[]\\s*(?:official\\s+)?(?:hd\\s+|4k\\s+)?(?:music\\s+video|lyrics?\\s+video|video\\s+oficial|video|audio|visuali[sz]er|lyrics?)(?:\\s+(?:hd|4k))?\\s*[)\\]]\\s*\\.?\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val DASH = Regex("\\s+[-–—]\\s+")
    private val TOPIC = Regex("\\s+-\\s+topic$", RegexOption.IGNORE_CASE)
    private val CHANNEL = Regex("^(.+?)\\s*(?:music|official|official channel)$", RegexOption.IGNORE_CASE)
    private val QUOTES = listOf('"' to '"', '“' to '”', '„' to '“', '«' to '»', '\'' to '\'', '‘' to '’')

    private fun squash(s: String) = Matcher.normalizeArtist(s).replace(" ", "")

    /**
     * An artist name as a video service shows it, made plain: "X - Topic" is X; "XVEVO", "X Music", "X Official"
     * are X only when X is one of [known] (an artist met elsewhere in the same Hopback), so a real name ending in
     * "Music" stays whole. The spelling is then [known]'s.
     */
    fun cleanArtist(artist: String, known: Collection<String> = emptyList()): String {
        val a = artist.trim().replace(TOPIC, "").trim()
        fun match(x: String): String? = squash(x).takeIf { it.isNotEmpty() }?.let { k -> known.firstOrNull { squash(it) == k } }
        if (a.length > 4 && a.endsWith("vevo", ignoreCase = true)) match(a.dropLast(4))?.let { return it.trim() }
        CHANNEL.matchEntire(a)?.let { m -> match(m.groupValues[1])?.let { return it.trim() } }
        return a.ifEmpty { artist.trim() }
    }

    /**
     * A song as a video service titles it, made plain: the video's tags dropped ("(Official Video)"), a leading
     * "Artist - " that repeats the artist dropped, wrapping quotes taken off; the artist through [cleanArtist]
     * ([known], with the name before " - " in the title, which tells whose channel it is). Nothing is left empty:
     * a title that would be stays as it was.
     */
    fun cleanSong(title: String, artist: String, known: Collection<String> = emptyList()): Pair<String, String> {
        fun untag(t: String): String {
            var x = t.trim()
            while (true) { val y = VIDEO_TAG.replace(x, "").trim(); if (y == x || y.isEmpty()) return x; x = y }
        }
        var t = untag(title)
        val parts = t.split(DASH, limit = 2)
        val prefix = parts.takeIf { it.size == 2 }?.get(0)?.trim()
        val a = cleanArtist(artist, known + listOfNotNull(prefix))
        if (prefix != null && squash(prefix).isNotEmpty() && (squash(prefix) == squash(a) || squash(prefix) == squash(artist))) t = untag(parts[1])
        for ((open, close) in QUOTES) {
            if (t.length > 2 && t.first() == open && t.last() == close && t.count { it == close } <= 2) { t = t.substring(1, t.length - 1).trim(); break }
        }
        return t.ifBlank { title.trim() } to a
    }

    /**
     * [w] with its songs' titles and artists made plain ([cleanSong]), its artists' channel names too: the names the
     * cards show and match on (a video service may call a song `Artist - "Song" (Official Video)` by "Artist Music").
     */
    fun tidy(w: Wrapped.Saved): Wrapped.Saved {
        val known = w.topArtists.map { it.name.trim().replace(TOPIC, "") }
        fun song(s: Wrapped.Song): Wrapped.Song =
            cleanSong(s.title, s.artist, known).let { (t, a) -> if (t == s.title && a == s.artist) s else s.copy(title = t, artist = a) }
        return w.copy(
            topArtists = w.topArtists.map { a -> cleanArtist(a.name, known - a.name.trim()).let { if (it == a.name) a else a.copy(name = it) } },
            topTracks = w.topTracks.map(::song), oldest = w.oldest?.let(::song), newest = w.newest?.let(::song),
            discovery = w.discovery?.let { cleanArtist(it, known) }, discoveries = w.discoveries.map { cleanArtist(it, known) },
        )
    }

    /** The share of the dated songs in decades past the ones kept ("Other decades together"), in whole percent; 0 when none. */
    fun otherDecades(w: Wrapped.Saved): Int = (100 - w.decades.sumOf { it.percent }).coerceAtLeast(0)

    /** A decade under this share (in percent) is not a block of its own on "Your decades": it goes into "others". */
    const val DECADE_FOLD = 3

    /** The most decades "Your decades" shows as blocks of their own (the others together make one more). */
    const val DECADE_BLOCKS = 5

    /**
     * A block of the bar of "Your decades": [decade] (0: the others together), its [percent], and its [rank] by share
     * (0: the top decade, the gold one; 1 the next; -1: the others). Its width is its [percent] of the bar's [total].
     */
    data class DecadeBlock(val decade: Int, val percent: Int, val rank: Int) {
        val other: Boolean get() = decade == 0
    }

    /**
     * The bar of "Your decades": one block per decade in the order of time, the oldest on the left, the others (decades
     * not kept, and the ones under [DECADE_FOLD] %) together in one block at the left end. The top decade is always a
     * block of its own. Empty with no decades.
     */
    fun decadeBar(w: Wrapped.Saved): List<DecadeBlock> {
        if (w.decades.isEmpty()) return emptyList()
        // Wrapped keeps them by share, the biggest first: the rank is the place there.
        val kept = w.decades.filterIndexed { i, d -> i == 0 || d.percent >= DECADE_FOLD }.take(DECADE_BLOCKS)
        val other = (100 - kept.sumOf { it.percent }).coerceAtLeast(0)
        val blocks = kept.mapIndexed { rank, d -> DecadeBlock(d.decade, d.percent, rank) }.sortedBy { it.decade }
        return if (other > 0) listOf(DecadeBlock(0, other, -1)) + blocks else blocks
    }

    /** What the bar's blocks add up to (rounded shares can make 99 or 101): a block is [DecadeBlock.percent] of it wide. */
    fun decadeTotal(bar: List<DecadeBlock>): Int = bar.sumOf { it.percent }.coerceAtLeast(1)

    /** The top decade is the Hopback's own ("this decade"), not one gone by. */
    fun decadeIsNow(w: Wrapped.Saved): Boolean = w.decades.firstOrNull()?.decade == w.year / 10 * 10

    /** A decade as a sentence says it: the 1920s to the 1990s by their last two digits (the 90s), the others whole. */
    fun decadeShort(decade: Int): Int = if (decade in 1920..1990) decade - 1900 else decade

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
