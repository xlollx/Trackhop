package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamePatternsTest {

    private fun read(name: String, vararg lines: String) = NamePatterns.read(name, NamePatterns.compileAll(lines.toList()))

    @Test fun templatesReadPathsFromTheEnd() {
        val r = read("F9FF-3A77/Music/Sault/SAULT - 'NINE'/SAULT - 'NINE' - 02 London Gangs.mp3", "{artist} - {album} - {track} {title}")!!
        assertEquals(NamePatterns.Reading("SAULT", "'NINE'", "London Gangs"), r)
        val p = read("Music/Childish Gambino/2016.12 - Awaken, My Love!/06 Redbone.m4a", "{artist}/{year} - {album}/{track} {title}")!!
        assertEquals(NamePatterns.Reading("Childish Gambino", "Awaken, My Love!", "Redbone", year = 2016), p)
        assertEquals("Pretty Vacant", read("x/10. Pretty Vacant.mp3", "{track} {title}")!!.title)
    }

    @Test fun theFirstMatchingPatternWinsAndOthersFallThrough() {
        val lines = arrayOf("{title} ({artist})", "{artist} - {title}")
        assertEquals(NamePatterns.Reading("Muse", "", "Hysteria"), read("Hysteria (Muse)", *lines))
        assertEquals(NamePatterns.Reading("Muse", "", "Hysteria"), read("Muse - Hysteria", *lines))
        assertNull(read("Hysteria", *lines))
    }

    @Test fun regularExpressionsWithNamedGroups() {
        val r = read("Muse _ Hysteria", "re:^(?<artist>.+?) _ (?<title>.+)$")!!
        assertEquals(NamePatterns.Reading("Muse", "", "Hysteria"), r)
    }

    @Test fun badPatternsSayWhy() {
        assertTrue(NamePatterns.compile("{artist} - {album}").exceptionOrNull()!!.message!!.contains("{title}"))
        assertTrue(NamePatterns.compile("re:(?<title>[").isFailure)
        assertEquals(1, NamePatterns.compileAll(listOf("", "{artist} - {title}", "re:((")).size)
    }

    @Test fun customLayoutInAFile() {
        val m3u = "#EXTM3U\nMusic/Muse/Absolution/Muse - Absolution - 03 Hysteria.mp3\nMusic/Odd/odd name.mp3\n"
        val t = PlaylistFiles.parse("x.m3u", m3u, PlaylistFiles.NameLayout.CUSTOM, NamePatterns.compileAll(listOf("{artist} - {album} - {track} {title}")))
        assertEquals(listOf("Hysteria", "odd name"), t.map { it.title })
        assertEquals("Absolution", t[0].album)
        // Patterns are used only in CUSTOM.
        val auto = PlaylistFiles.parse("x.txt", "Hysteria (Muse)\n", PlaylistFiles.NameLayout.AUTO, NamePatterns.compileAll(listOf("{title} ({artist})")))
        assertEquals("Hysteria (Muse)", auto[0].title)
    }

    @Test fun loosePatternsForHowPeopleNameThings() {
        // Any number of folders, an optional disc folder, a year, a dot after the number.
        val deep = "Music/{artist}/**/{year} - {album}/[(Disc {disc}) */]{track} {title}"
        assertEquals(
            NamePatterns.Reading("Deftones", "(Like) Linus", "Like (Linus) -A", year = 1993),
            read("F9FF-3A77/Music/Deftones/Deftones - Discography/Demo albums/1993 - (Like) Linus/01 - Like (Linus) -A.mp3", "Music/{artist}/**/{year} - {album}/{track} - {title}"),
        )
        assertEquals("Pretty Vacant", read("Music/Sex Pistols/1977 - Never Mind/(Disc 1) Original/10. Pretty Vacant.mp3", deep)?.title)
        // The same placeholder twice is read once; dashes and underscores are loose.
        assertEquals(NamePatterns.Reading("Muse", "Absolution", "Hysteria"), read("Muse/Absolution/Muse – Hysteria.flac", "{artist}/{album}/{artist} - {title}"))
        assertEquals(NamePatterns.Reading("Muse", "", "Time is Running Out"), read("muse_-_time_is_running_out.ogg", "{artist} - {title}").let { it?.copy(artist = it.artist.replaceFirstChar(Char::uppercase), title = "Time is Running Out".takeIf { _ -> it.title.equals("time is running out", true) } ?: it.title) })
        // Unknown placeholders are skipped; album artist stands in for a missing artist.
        assertEquals(NamePatterns.Reading("Various", "Hits", "Song"), read("Various/Hits/Pop/03 Song.mp3", "{albumartist}/{album}/{mood}/{track} {title}"))
        // Optional parts, literal brackets.
        val opt = "[{track} ]{title} \\[{year}\\]"
        assertEquals("Song", read("07 Song [1999]", opt)?.title)
        assertEquals("Song", read("Song [1999]", opt)?.title)
        // A dot in a title is not an extension.
        assertEquals("Pt.II", read("Band - Pt.II", "{artist} - {title}")?.title)
    }

    @Test fun composerGenreAndYearAreRead() {
        // #92: classical music kept by composer and genre.
        val r = read("Music/Classical/Bach/Glenn Gould/1981 - Goldberg Variations/01 Aria.flac", "{genre}/{composer}/{artist}/{year} - {album}/{track} {title}")!!
        assertEquals(NamePatterns.Reading("Glenn Gould", "Goldberg Variations", "Aria", composer = "Bach", genre = "Classical", year = 1981), r)
        val t = r.track()
        assertEquals(listOf("Glenn Gould"), t.artists)
        assertEquals("Bach", t.composer)
        assertEquals("Classical", t.genre)
        assertEquals(1981, t.year)
        // A year with a month is read as its year; the placeholder twice is read the first time.
        assertEquals(2016, read("2016.12 - Album/2016 - Song", "{year} - {album}/{year} - {title}")?.year)
        assertEquals(0, read("Band - Song", "{artist} - {title}[ ({year})]")?.year)
        assertEquals(1999, read("Band - Song (1999)", "{artist} - {title}[ ({year})]")?.year)
        // Named groups in a regular expression.
        val re = read("Jazz | Monk | Blue Monk", "re:^(?<genre>[^|]+) \\| (?<composer>[^|]+) \\| (?<title>.+)$")!!
        assertEquals(NamePatterns.Reading("", "", "Blue Monk", composer = "Monk", genre = "Jazz"), re)
    }

    @Test fun composerAndGenreGoThroughAFileIntoItsCsv() {
        val m3u = "#EXTM3U\nMusic/Jazz/Monk/Thelonious Monk/Blue Monk.mp3\n"
        val t = PlaylistFiles.parse("x.m3u", m3u, PlaylistFiles.NameLayout.CUSTOM, NamePatterns.compileAll(listOf("{genre}/{composer}/{artist}/{title}"))).single()
        assertEquals("Jazz", t.genre)
        assertEquals("Monk", t.composer)
        val back = CsvCodec.parse(CsvCodec.encode(listOf(t))).single()
        assertEquals("Jazz" to "Monk", back.genre to back.composer)
        // Not part of the id: the same song read without them is the same song.
        assertEquals(CsvCodec.withStableId(t.copy(genre = "", composer = "")).id, back.id)
    }

    @Test fun unbalancedBracketsSayWhy() {
        assertTrue(NamePatterns.compile("[{title}").isFailure)
        assertTrue(NamePatterns.compile("{title}]").isFailure)
    }
}
