package com.xlollx.songport.ui

import com.xlollx.songport.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which "What's new" releases open by themselves at a start, from what the device has seen. */
class WhatsNewTest {
    private val releases = listOf("1.7", "1.6", "1.5", "1.4")

    @Test fun aFreshInstallSeesNothing() {
        // The welcome is still to come: it marks the newest as seen when it ends.
        assertEquals(emptyList<String>(), WhatsNew.versionsToShow(releases, seen = "", onboardingDone = false))
    }

    @Test fun anUpdateFromBeforeTheSheetSeesTheNewestThree() {
        assertEquals(listOf("1.7", "1.6", "1.5"), WhatsNew.versionsToShow(releases, seen = "", onboardingDone = true))
        assertEquals(listOf("1.4"), WhatsNew.versionsToShow(listOf("1.4"), seen = "", onboardingDone = true))
    }

    @Test fun theNewestAlreadySeenShowsNothing() {
        assertEquals(emptyList<String>(), WhatsNew.versionsToShow(releases, seen = "1.7", onboardingDone = true))
        // A release without an entry (a bug fix) after it changes nothing.
        assertEquals(emptyList<String>(), WhatsNew.versionsToShow(releases, seen = "1.7.2", onboardingDone = true))
    }

    @Test fun anOlderSeenShowsOnlyTheNewerOnes() {
        assertEquals(listOf("1.7", "1.6"), WhatsNew.versionsToShow(releases, seen = "1.5", onboardingDone = true))
        assertEquals(listOf("1.7"), WhatsNew.versionsToShow(releases, seen = "1.6.3", onboardingDone = true))
    }

    @Test fun neverMoreThanThree() {
        val many = (20 downTo 1).map { "1.$it" }
        assertEquals(listOf("1.20", "1.19", "1.18"), WhatsNew.versionsToShow(many, seen = "1.2", onboardingDone = true))
        assertEquals(WhatsNew.MAX_SHOWN, WhatsNew.versionsToShow(many, seen = "", onboardingDone = true).size)
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(WhatsNew.compareVersions("1.10", "1.9") > 0)
        assertTrue(WhatsNew.compareVersions("2.0", "1.17") > 0)
        assertTrue(WhatsNew.compareVersions("2.0", "1.16.3") > 0)
        assertEquals(0, WhatsNew.compareVersions("2.0", "2.0.0"))
        assertTrue(WhatsNew.compareVersions("2.1", "2.0") > 0)
        assertTrue(WhatsNew.compareVersions("2.1", "2.0.9") > 0)
        assertTrue(WhatsNew.compareVersions("1.4", "1.3.10") > 0)
        assertEquals(0, WhatsNew.compareVersions("1.4", "1.4.0"))
        assertTrue(WhatsNew.compareVersions("1.4", "1.4.1") < 0)
        assertTrue(WhatsNew.compareVersions("", "1.0") < 0)
        assertTrue(WhatsNew.compareVersions("1.0", "") > 0)
        assertEquals(0, WhatsNew.compareVersions("", ""))
    }

    @Test fun theAppsOwnListIsNewestFirstAndDueOnlyAfterAnUpdate() {
        val versions = WhatsNew.releases.map { it.version }
        assertEquals(versions, versions.sortedWith { a, b -> WhatsNew.compareVersions(b, a) })
        assertEquals("2.6", WhatsNew.newestVersion)
        assertTrue(WhatsNew.releases.all { it.items.isNotEmpty() })
        assertEquals(listOf(WhatsNew.newestVersion), WhatsNew.due(Settings(onboardingDone = true)).map { it.version }.take(1))
        assertTrue(WhatsNew.due(Settings(onboardingDone = false)).isEmpty())
        assertTrue(WhatsNew.due(Settings(onboardingDone = true, whatsNewSeen = WhatsNew.newestVersion)).isEmpty())
    }

    @Test fun twoPointZeroOpensWithGooglePlayAndHoldsTheUnreleasedOneSeventeen() {
        val versions = WhatsNew.releases.map { it.version }
        // 1.17 was never released on its own: its highlights are in 2.0.
        assertTrue("1.17" !in versions)
        val two = WhatsNew.releases.first { it.version == "2.0" }
        assertEquals(com.xlollx.songport.R.string.whats_new_20_celebrate_title, two.items.first().title)
        assertTrue(two.items.any { it.title == com.xlollx.songport.R.string.whats_new_117_look_title })
        assertTrue(two.items.any { it.title == com.xlollx.songport.R.string.whats_new_119_shared_title })
        // Someone coming from 1.16.3 sees the newest three.
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(versions, seen = "1.16.3", onboardingDone = true))
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(versions, seen = "", onboardingDone = true))
    }

    @Test fun twoPointOneComesAfterTwoPointZero() {
        val versions = WhatsNew.releases.map { it.version }
        assertEquals(listOf("2.6", "2.5", "2.4.1", "2.4", "2.3", "2.2", "2.1", "2.0"), versions.take(8))
        val one = WhatsNew.releases.first { it.version == "2.1" }
        assertEquals(com.xlollx.songport.R.string.whats_new_21_collections_title, one.items.first().title)
        assertTrue(one.items.any { it.title == com.xlollx.songport.R.string.whats_new_21_tofix_title })
        // Someone on 2.0.0 sees the newest three of what followed.
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(versions, seen = "2.0.0", onboardingDone = true))
    }

    @Test fun twoPointFiveSaysTheMultiSyncInPlainWords() {
        val five = WhatsNew.releases.first { it.version == "2.5" }
        assertEquals("2.5", five.version)
        assertTrue(five.items.any { it.title == com.xlollx.songport.R.string.whats_new_25_equal_title })
        assertEquals(listOf("2.6", "2.5"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.4.6", onboardingDone = true))
    }

    @Test fun twoPointSixOpensWithTheMatches() {
        val six = WhatsNew.releases.first()
        assertEquals("2.6", six.version)
        assertEquals(com.xlollx.songport.R.string.whats_new_26_match_title, six.items.first().title)
        // What only the GitHub and F-Droid builds have comes last, and the store builds have none of it (their R lacks the text).
        val own = com.xlollx.songport.ui.ownWhatsNew("2.6")
        assertEquals(7, six.items.size - own.size)
        assertEquals(own, six.items.takeLast(own.size))
        // The smaller things are a line each, those of these builds alone last.
        val small = six.items.first { it.title == com.xlollx.songport.R.string.whats_new_26_small_title }
        assertEquals(small.body, small.lines.first())
        assertEquals(com.xlollx.songport.ui.ownMore("2.6"), small.lines.takeLast(com.xlollx.songport.ui.ownMore("2.6").size))
        assertEquals(listOf("2.6"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.5", onboardingDone = true))
    }

    @Test fun twoPointFourPointOneIsAllHopback() {
        val patch = WhatsNew.releases.first { it.version == "2.4.1" }
        assertEquals("2.4.1", patch.version)
        assertEquals(
            listOf(
                com.xlollx.songport.R.string.whats_new_241_libraries_title, com.xlollx.songport.R.string.whats_new_241_cassette_title,
                com.xlollx.songport.R.string.whats_new_241_countdown_title,
            ),
            patch.items.map { it.title },
        )
        // Someone who saw 2.4 hears of 2.4.1; someone on 2.4.0 who never opened the sheet as well.
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.4", onboardingDone = true))
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.4.0", onboardingDone = true))
    }

    @Test fun twoPointFourOpensWithHopback() {
        val four = WhatsNew.releases.first { it.version == "2.4" }
        assertEquals("2.4", four.version)
        assertEquals(com.xlollx.songport.R.string.whats_new_24_hopback_title, four.items.first().title)
        assertEquals(
            listOf(
                com.xlollx.songport.R.string.whats_new_24_hopback_title, com.xlollx.songport.R.string.whats_new_24_vinyl_title,
                com.xlollx.songport.R.string.whats_new_24_split_title, com.xlollx.songport.R.string.whats_new_24_chooser_title,
            ),
            four.items.map { it.title },
        )
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.3.15", onboardingDone = true))
    }

    @Test fun twoPointThreeComesBeforeTwoPointFour() {
        val three = WhatsNew.releases.first { it.version == "2.3" }
        assertEquals(com.xlollx.songport.R.string.whats_new_23_looks_title, three.items.first().title)
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.2.7", onboardingDone = true))
    }

    @Test fun twoPointTwoComesBeforeTwoPointOne() {
        val two = WhatsNew.releases.first { it.version == "2.2" }
        assertEquals(com.xlollx.songport.R.string.whats_new_22_chooser_title, two.items.first().title)
        // Radio stations and Shazam as accounts, in every build.
        assertTrue(two.items.any { it.title == com.xlollx.songport.R.string.whats_new_22_radio_title })
        assertEquals(listOf("2.6", "2.5", "2.4.1"), WhatsNew.versionsToShow(WhatsNew.releases.map { it.version }, seen = "2.1.6", onboardingDone = true))
    }

    @Test fun theHolidayWishGoesAfterTheSixthOfJanuary() {
        assertTrue(WhatsNew.holidays("2.5", java.time.LocalDate.of(2026, 12, 25)))
        assertTrue(WhatsNew.holidays("2.5", java.time.LocalDate.of(2027, 1, 6)))
        assertEquals(false, WhatsNew.holidays("2.5", java.time.LocalDate.of(2027, 1, 7)))
        assertEquals(false, WhatsNew.holidays("2.5", java.time.LocalDate.of(2027, 12, 25)))
        // The next release has its own first line.
        assertEquals(false, WhatsNew.holidays("2.6", java.time.LocalDate.of(2027, 1, 2)))
    }
}
