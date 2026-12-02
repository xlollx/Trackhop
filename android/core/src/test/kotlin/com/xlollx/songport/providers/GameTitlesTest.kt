package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class GameTitlesTest {
    @Test fun versionLabelsOfTheGameAreDropped() {
        assertEquals("Unravel", GameTitles.title("Unravel (TV Size)"))
        assertEquals("Blue Zenith", GameTitles.title("Blue Zenith [Cut Ver.]"))
        assertEquals("Hope", GameTitles.title("Hope (Nightcore Mix)"))
        assertEquals("Crossing Field", GameTitles.title("Crossing Field -TV Size-"))
        assertEquals("Gurenge", GameTitles.title("Gurenge (TV Ver.)"))
        assertEquals("Song", GameTitles.title("Song (Short Ver.)"))
        assertEquals("Song", GameTitles.title("Song (Sped Up)"))
    }

    @Test fun realPartsOfTheTitleStay() {
        assertEquals("Song (Remix)", GameTitles.title("Song (Remix)"))
        assertEquals("Song (feat. Someone)", GameTitles.title("Song (feat. Someone)"))
        assertEquals("Song (Full Ver.)", GameTitles.title("Song (Full Ver.)"))
        assertEquals("(TV Size)", GameTitles.title("(TV Size)"))
        assertEquals("Song (Extended Mix)", GameTitles.title("Song (Extended Mix)"))
    }

    @Test fun artistsAreSplitAtFeaturingAndVersus() {
        assertEquals(listOf("Camellia", "Nanahira"), GameTitles.artists("Camellia feat. Nanahira"))
        assertEquals(listOf("A", "B"), GameTitles.artists("A vs. B"))
        assertEquals(listOf("Kana Hanazawa"), GameTitles.artists("Kana Hanazawa (CV: Someone)"))
        assertEquals(listOf("Simon & Garfunkel"), GameTitles.artists("Simon & Garfunkel"))
        assertEquals(emptyList<String>(), GameTitles.artists(null))
    }
}
