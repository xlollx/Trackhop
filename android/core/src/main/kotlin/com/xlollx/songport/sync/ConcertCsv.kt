package com.xlollx.songport.sync

import java.security.MessageDigest
import java.time.LocalDate

/**
 * The user's own list of concerts from a CSV file (a spreadsheet, an export of another diary): one
 * concert a row, by the names of the columns. A date and an artist are needed; the venue, the city,
 * the country (two letters) and the tour are taken where there are.
 */
object ConcertCsv {
    /** What the file gave: the [concerts], and how many rows had no artist or no date that can be read. */
    data class Read(val concerts: List<Setlists.Setlist>, val skipped: Int)

    /** The file has no column with a date, or none with an artist. */
    class NoColumns : Exception("a column with the date and one with the artist are needed")

    /** The id of a concert that came from a file; setlist.fm's never start so. */
    const val ID = "csv:"
    /** More rows than anyone's concerts: the rest of the file is not read. */
    private const val MAX = 5_000

    private val DATE = setOf("date", "data", "datum", "fecha", "day", "eventdate", "concertdate", "дата", "日付", "날짜", "tarih", "日期")
    private val ARTIST = setOf("artist", "artists", "band", "performer", "headliner", "act", "artista", "gruppo", "kunstler", "kuenstler", "interpret", "artiste", "groupe", "wykonawca", "исполнитель", "アーティスト", "아티스트", "sanatci", "艺人", "歌手")
    private val VENUE = setOf("venue", "place", "location", "luogo", "locale", "ort", "lugar", "recinto", "sala", "lieu", "salle", "miejsce", "local", "место", "площадка", "会場", "공연장", "mekan", "场地")
    private val CITY = setOf("city", "town", "citta", "stadt", "ciudad", "ville", "miasto", "cidade", "город", "都市", "도시", "sehir", "城市")
    private val COUNTRY = setOf("country", "paese", "land", "pais", "pays", "kraj", "страна", "国", "국가", "ulke", "国家")
    private val TOUR = setOf("tour", "tournee", "gira", "trasa", "turne", "тур", "ツアー", "투어", "巡演")

    /** "Città " and "citta" are one name; letters of any alphabet stay. */
    private fun name(h: String, bare: String = Matcher.stripDiacritics(h)) = bare.lowercase().replace('ı', 'i').filter { it.isLetter() }

    fun read(text: String): Read {
        val rows = CsvCodec.parseRows(text.removePrefix("\uFEFF")).take(MAX + 1)
        val header = rows.firstOrNull().orEmpty().map { name(it) }
        fun col(names: Set<String>) = header.indexOfFirst { it in names }
        val date = col(DATE); val artist = col(ARTIST)
        if (date < 0 || artist < 0) throw NoColumns()
        val venue = col(VENUE); val city = col(CITY); val country = col(COUNTRY); val tour = col(TOUR)
        val body = rows.drop(1)
        val dayFirst = dayFirst(body.mapNotNull { it.getOrNull(date) })
        var skipped = 0
        val out = LinkedHashMap<String, Setlists.Setlist>()
        for (r in body) {
            fun at(i: Int) = (if (i < 0) null else r.getOrNull(i))?.trim().orEmpty()
            val day = day(at(date), dayFirst)
            val who = at(artist)
            if (day == null || who.isEmpty()) { skipped++; continue }
            val id = ID + hash("$day|${Matcher.keptArtist(who)}|${name(at(venue), Marks.stripAll(at(venue)))}")
            out.putIfAbsent(id, Setlists.Setlist(id, who, day.toString(), at(venue), at(city), at(country).takeIf { it.length == 2 }?.uppercase().orEmpty(), at(tour)))
        }
        return Read(out.values.toList(), skipped)
    }

    private val PARTS = Regex("""^(\d{1,4})[-/. ](\d{1,2})[-/. ](\d{1,4})\.?(?:[T ].*)?$""")

    /**
     * Whether 03/04/2020 is the 3rd of April here: said by the other dates of the same file, one of which has a
     * number over 12 in the first or in the second place. When none does, day first, as most of the world writes it.
     */
    private fun dayFirst(dates: List<String>): Boolean {
        val pairs = dates.mapNotNull { PARTS.find(it.trim())?.groupValues }.filter { it[1].length <= 2 }.map { it[1].toInt() to it[2].toInt() }
        return pairs.any { it.first > 12 } || pairs.none { it.second > 12 }
    }

    private fun day(s: String, dayFirst: Boolean): LocalDate? {
        val (a, b, c) = PARTS.find(s.trim())?.destructured ?: return null
        return runCatching {
            when {
                a.length == 4 -> LocalDate.of(a.toInt(), b.toInt(), c.toInt())
                c.length != 4 -> null
                dayFirst -> LocalDate.of(c.toInt(), b.toInt(), a.toInt())
                else -> LocalDate.of(c.toInt(), a.toInt(), b.toInt())
            }
        }.getOrNull()?.takeIf { it.year in 1900..2200 }
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
}
