package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One song that is several tracks elsewhere, told from what only looks like it ([SplitSong]). Invented songs. */
class SplitSongTest {
    private fun t(title: String, len: String, no: Int = 0, album: String = "Thin Weather", by: String = "Marrowbrook", disc: Int = 0) =
        Track(id = "$title|$by|$album|$no|$disc", title = title, artists = listOf(by), album = album, durationMs = len.split(':').let { (it[0].toLong() * 60 + it[1].toLong()) * 1000 }, trackNo = no, discNo = disc)
    private fun check(one: Track, vararg found: Track) = SplitSong.of(one, found.toList())?.tracks?.map { it.title }

    private val one = t("Lantern Street / Copper Rain", "8:13", 3)

    // ---- three that are
    @Test fun twoInARow() {
        assertEquals(listOf("Lantern Street", "Copper Rain"), check(one, t("Copper Rain", "4:20", 4), t("Lantern Street", "3:52", 3)))
        assertEquals(true, SplitSong.of(one, listOf(t("Copper Rain", "4:20", 4), t("Lantern Street", "3:52", 3)))!!.numbered)
    }
    @Test fun threeInARow() = assertEquals(listOf("Harbour Glass", "Velvet Compass", "Orchard Signal"),
        check(t("Harbour Glass / Velvet Compass / Orchard Signal", "10:03", 7), t("Harbour Glass", "3:20", 8), t("Velvet Compass", "3:00", 9), t("Orchard Signal", "3:40", 10)))
    @Test fun withoutNumbersTheNamesAndTheLengthsSayIt() {
        val found = SplitSong.of(one, listOf(t("Lantern Street", "3:52"), t("Copper Rain", "4:20")))!!
        assertEquals(false, found.numbered)
    }
    @Test fun theSongsOwnAlbumFirst() = assertEquals(listOf("Thin Weather"),
        SplitSong.of(one, listOf(t("Lantern Street", "3:52", 1, "Best Of"), t("Copper Rain", "4:20", 2, "Best Of"), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))!!.tracks.map { it.album }.distinct())

    // ---- nine that are not
    @Test fun onTwoAlbums() = assertNull(check(one, t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4, "Other Rooms")))
    @Test fun lengthsThatDoNotAddUp() = assertNull(check(one, t("Lantern Street", "3:52", 3), t("Copper Rain", "3:20", 4)))
    @Test fun notInARow() = assertNull(check(one, t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 9)))
    @Test fun inARowTheOtherWayRound() = assertNull(check(one, t("Lantern Street", "3:52", 4), t("Copper Rain", "4:20", 3)))
    @Test fun onTwoDiscs() = assertNull(check(one, t("Lantern Street", "3:52", 3, disc = 1), t("Copper Rain", "4:20", 4, disc = 2)))
    @Test fun aLiveMedley() {
        assertNull(check(t("Lantern Street / Copper Rain (Live)", "8:13"), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))
        assertNull(check(one.copy(album = "Live at the Old Mill"), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))
    }
    @Test fun aSlashInsideAWord() = assertNull(check(t("Mask/Unmask", "8:13"), t("Mask", "3:52", 3), t("Unmask", "4:20", 4)))
    @Test fun aDashOrAnAnd() {
        for (j in listOf(" - ", " & ", " + ", ", ")) assertNull(j, check(one.copy(title = "Lantern Street${j}Copper Rain"), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))
    }
    @Test fun anotherArtist() = assertNull(check(one, t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4, by = "Lumenfall")))
    /** A name inside another is not the same artist. */
    @Test fun anArtistInsideAnother() = assertNull(check(one.copy(artists = listOf("Row")), t("Lantern Street", "3:52", 3, by = "Marrowbrook"), t("Copper Rain", "4:20", 4, by = "Marrowbrook")))
    /** Which is which cannot be told: "Copper Rain / Copper Rain (feat. Ada Finch)". */
    @Test fun twoTitlesThatReadTheSame() = assertNull(check(one.copy(title = "Copper Rain / Copper Rain (feat. Ada Finch)"), t("Copper Rain", "3:52", 3), t("Copper Rain (feat. Ada Finch)", "4:20", 4)))
    @Test fun theSongIsThereAsOne() = assertNull(check(one, one.copy(id = "x", durationMs = 480_000), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))
    @Test fun withoutALengthNothingIsProven() {
        assertNull(check(one.copy(durationMs = 0), t("Lantern Street", "3:52", 3), t("Copper Rain", "4:20", 4)))
        assertNull(check(one, t("Lantern Street", "3:52", 3), t("Copper Rain", "0:00", 4)))
    }
}
