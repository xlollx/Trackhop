package com.xlollx.songport.sync.reviewprobes

import com.xlollx.songport.model.Track
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.matchcases.MatchCases.song
import org.junit.Test

/** Review probes of step 2 (place on the album, album's artist): pairs of invented songs, "2.5.0 > now". */
class Step2RulesProbeTest {
    private val stream = MatchPolicy()
    private val server = Matcher.SERVER_POLICY
    private fun band(x: Double, p: MatchPolicy) = if (x >= p.reviewThreshold) "SURE" else if (x >= p.acceptThreshold) "ASK" else "NO"
    private fun Track.at(no: Int, disc: Int = 0) = copy(trackNo = no, discNo = disc)

    private fun row(name: String, s: Track, c: Track, p: MatchPolicy = stream): String {
        val old = Matcher.before(s, c, p); val v = Matcher.verdict(s, c, p); val back = Matcher.verdict(c, s, p)
        val line = "${band(old, p)} %.2f > ${band(v.score, p)} %.2f ${v.rule ?: "-"} | back ${band(back.score, p)} %.2f ${back.rule ?: "-"}".format(old, v.score, back.score)
        println("REVIEW-PROBE2|$name|$line|${s.title} #${s.discNo}.${s.trackNo} [${s.album}] / ${c.title} #${c.discNo}.${c.trackNo} [${c.album}]")
        return band(v.score, p)
    }

    @Test fun table() {
        fun t(title: String, album: String = "Thin Weather", len: String = "3:20", artist: String = "Marrowbrook") = song(title, artist, album, len)
        // lifts by place: another release whose name "agrees"
        row("lift: short title, same place", t("Love Me Tender").at(3), t("Love Me Sweet").at(3))
        row("lift: hits vs hits II", t("Love Me Tender", "Greatest Hits").at(3, 1), t("Love Me Sweet", "Greatest Hits II").at(3, 1))
        row("lift: hits vs hits vol. 2", t("Love Me Tender", "Greatest Hits").at(3, 1), t("Love Me Sweet", "Greatest Hits, Vol. 2").at(3, 1))
        row("lift: album vs album (Live)", t("Song For The Morning", "Thin Weather").at(3, 1), t("Song For The Evening", "Thin Weather (Live)").at(3, 1))
        row("lift: album vs album (Deluxe)", t("Song For The Morning", "Thin Weather").at(12, 1), t("Song For The Evening", "Thin Weather (Deluxe Edition)").at(12, 1))
        row("lift: disc not said against disc 1 (file of CD2 with no disc tag)", t("Nocturne In Flat Major", "Complete Nocturnes").at(4, 1), t("Nocturne In Flat Minor", "Complete Nocturnes").at(4, 0), server)
        row("lift: both discs not said", t("Nocturne In Flat Major", "Complete Nocturnes").at(4), t("Nocturne In Flat Minor", "Complete Nocturnes").at(4), server)
        row("lift: major/minor classical, numbers in title", t("Prelude No. 4 In E Major", "Preludes").at(4, 1), t("Prelude No. 4 In E Minor", "Preludes").at(4, 1))
        row("lift: part one / part two", t("Shine On Part One", "Thin Weather").at(1, 1), t("Shine On Part Two", "Thin Weather").at(1, 2))
        row("lift: part one / part two, disc unsaid", t("Shine On Part One", "Thin Weather").at(1, 1), t("Shine On Part Two", "Thin Weather").at(1, 0))
        row("lift: acoustic word", t("Love Me Tender Tonight", "Thin Weather").at(3), t("Love Me Acoustic Tonight", "Thin Weather").at(3))
        row("lift: demo album", t("Song For The Morning", "Thin Weather").at(3, 1), t("Song For The Evening", "Thin Weather Demos").at(3, 1))
        // caps: right pairs that were sure
        row("cap: long title, a word translated, no numbers", t("The Long Road Back To Mountain Home"), t("The Long Road Back To Mtn Home"))
        row("cap: fiber/fibre", t("Songs Of The Glass Fiber Sea"), t("Songs Of The Glass Fibre Sea"))
        row("cap: clean word", t("Never Gonna Fuck With Me Again Tonight"), t("Never Gonna Mess With Me Again Tonight"))
        row("cap: numbers differ between editions, word differs", t("The Long Road Back To Mountain Home").at(3, 1), t("The Long Road Back To Mtn Home").at(4, 1))
        row("cap: yer/your", t("Shake Yer Money Maker Tonight Again Now"), t("Shake Your Money Maker Tonight Again Now"))
        row("cap: one side adds the / drops", t("Dancing In The Moonlight Again"), t("Dancing In Tha Moonlight Again"))
        row("cap: other place, each with words of its own, same song (edition)", t("Harbour Lights Theme Reprise Song").at(3, 1), t("Harbour Lights Main Reprise Song").at(9, 1))
        // album artist
        val tape = "Forbice Mixtape, Vol. 3"
        row("album artist: file under the album's artist", song("Bugie & Cortesia", "Veltro", tape, "3:44").copy(albumArtist = "Forbice Crew"), song("Bugie & Cortesia", "Forbice Crew", tape, "3:44"), server)
        row("album artist: soundtrack composer, another act's song of that title on it", song("Main Title", "Veltro", "The Film (Original Soundtrack)", "3:44").copy(albumArtist = "Hans Brine"), song("Main Title", "Hans Brine", "The Film (Original Soundtrack)", "3:45"), server)
        row("album artist: split album, two acts, same title (cover of each other)", song("Paper Tide", "Veltro", "Split EP", "3:44").copy(albumArtist = "Veltro, Marrowbrook"), song("Paper Tide", listOf("Veltro", "Marrowbrook"), "Split EP", "3:44"), server)
        row("album artist: split, the other act's take", song("Paper Tide", "Veltro", "Split", "3:44").copy(albumArtist = "Marrowbrook"), song("Paper Tide", "Marrowbrook", "Split", "3:45"), stream)
        row("album artist: tribute album by X, original artist as source albumArtist?", song("Paper Tide", "Veltro", "Low Tide Letters", "3:44").copy(albumArtist = "Veltro"), song("Paper Tide", "Marrowbrook", "Low Tide Letters", "3:44").copy(albumArtist = "Marrowbrook"), stream)
    }

    /** 1,000 songs looked for on a playlist of 5,000, none of them there: with no place on either side, and with every song at one place of one album. */
    @Test fun whatThePlaceCostsInTheIndex() {
        val stems = listOf("amber", "brine", "cinder", "dune", "ember", "fathom", "gale", "harbour", "inlet", "juniper", "kelp", "lantern", "moss", "nettle", "orchard", "pewter", "quarry", "rook", "sorrel", "tern")
        val words = stems.flatMap { x -> stems.map { y -> x + y.take(3) } }
        fun title(i: Int) = "${words[(i * 7) % 400]} ${words[(i * 13 + 5) % 400]} ${words[(i * 29 + 11) % 400]}"
        val n = 5_000
        for (placed in listOf(false, true, false, true)) {
            val there = (0 until n).map { Track("b$it", title(it), listOf("Band ${it % 9}"), "Album ${it % 3}", 180_000L + it % 4 * 1000L, trackNo = if (placed) 1 else 0, discNo = if (placed) 1 else 0, albumArtist = if (placed) "Band 1" else "") }
            val wanted = (0 until n).map { Track("a$it", title(it + 13), listOf("Band ${it % 9}"), "Album ${it % 3}", 180_000L + it % 4 * 1000L, trackNo = if (placed) 1 else 0, discNo = if (placed) 1 else 0, albumArtist = if (placed) "Band 1" else "") }
            val index = Matcher.TrackIndex(there)
            val t = System.nanoTime(); var found = 0; wanted.take(1000).forEach { if (index.best(it) != null) found++ }
            println("REVIEW-PROBE2|cost|index 1,000 of 5,000, placed=$placed: ${(System.nanoTime() - t) / 1_000_000} ms, found $found")
        }
    }
}
