package com.xlollx.songport.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The update screen's notes (GitHub's release body made readable, the localized changelog) and its one-tap decision. */
class SelfUpdateNotesTest {
    private val h1 = "1".repeat(16) + "a".repeat(48)
    private val h2 = "2".repeat(16) + "b".repeat(48)

    /** Shaped as GitHub and virustotal.py write it (the hashes made up). */
    private val body = """
        ## What's Changed
        * feat: send Telegram notifications to a topic of a group with topics by @Doggo785 in https://github.com/xlollx/Trackhop/pull/137
        * Trackhop 2.3.4 by @xlollx in https://github.com/xlollx/Trackhop/pull/139
        * deps: bump okhttp by @dependabot[bot] in https://github.com/xlollx/Trackhop/pull/140


        **Full Changelog**: https://github.com/xlollx/Trackhop/compare/v2.3.3...v2.3.4

        <!-- virustotal -->

        **VirusTotal**: every file of this release, checked by the antivirus engines VirusTotal runs.

        | File | Result | SHA-256 |
        |---|---|---|
        | Trackhop-v2.3.4-play.aab | [clean](https://www.virustotal.com/gui/file/$h1) | `$h1` |
        | Trackhop-v2.3.4.apk | [clean](https://www.virustotal.com/gui/file/$h2) | `$h2` |

        <!-- /virustotal -->
        <!-- a note for the maintainer -->
    """.trimIndent()

    @Test fun releaseBodyBecomesPlainBullets() {
        assertEquals(
            "• feat: send Telegram notifications to a topic of a group with topics\n• Trackhop 2.3.4\n• deps: bump okhttp",
            SelfUpdateRules.cleanNotes(body),
        )
    }

    @Test fun nothingOfTheTableOrTheLinksIsLeft() {
        val out = SelfUpdateRules.cleanNotes(body.replace("\n", "\r\n"))
        for (gone in listOf(h1, h2, "VirusTotal", "https://", "@", "Full Changelog", "##", "<!--", "|", "What's Changed")) {
            assertFalse("$gone in: $out", out.contains(gone))
        }
    }

    @Test fun headingsParagraphsAndBlankLines() {
        val md = "### Fixes\n\n\n\n- **Bold** fix, see [the issue](https://github.com/x/y/issues/1)\n+ another <https://example.com>\n\nThanks to everyone!\n<!-- unterminated"
        assertEquals("Fixes\n\n• Bold fix, see the issue\n• another\n\nThanks to everyone!", SelfUpdateRules.cleanNotes(md))
    }

    @Test fun anUnterminatedVirusTotalBlockDropsTheRest() {
        assertEquals("• x", SelfUpdateRules.cleanNotes("* x\n<!-- virustotal -->\n| a | `$h1` |"))
    }

    @Test fun plainNotesStayAsTheyAre() {
        assertEquals("Faster syncs.\n\nFewer taps.", SelfUpdateRules.cleanNotes("Faster syncs.\n\nFewer taps."))
        assertEquals("", SelfUpdateRules.cleanNotes(""))
    }

    @Test fun theLocalizedChangelogMustBeThisRelease() {
        val it = "Trackhop 2.3.4. La lettura delle playlist torna a funzionare.\n"
        assertEquals("La lettura delle playlist torna a funzionare.", SelfUpdateRules.changelog(it, "2.3.4"))
        assertNull("another version's file", SelfUpdateRules.changelog("Trackhop 2.3.3. Altro.", "2.3.4"))
        assertNull("an error page", SelfUpdateRules.changelog("<html>2.3.4</html>", "2.3.4"))
        assertNull("empty", SelfUpdateRules.changelog("  ", "2.3.4"))
        assertNull("too long", SelfUpdateRules.changelog("Trackhop 2.3.4. " + "x".repeat(5000), "2.3.4"))
        assertEquals("names it later: kept whole", "Fixes for 2.3.4 only.", SelfUpdateRules.changelog("Fixes for 2.3.4 only.", "2.3.4"))
    }

    @Test fun versionCodeAndFolders() {
        val gradle = "android {\n    // versionCode 1 in a comment\n    defaultConfig {\n        versionCode 190\n        versionName \"2.3.4\"\n    }\n}"
        assertEquals(190L, SelfUpdateRules.versionCode(gradle))
        assertNull(SelfUpdateRules.versionCode("no code here"))
        assertEquals(listOf("it-IT", "en-US"), SelfUpdateRules.changelogDirs("it"))
        assertEquals(listOf("pt-BR", "en-US"), SelfUpdateRules.changelogDirs("pt"))
        assertEquals(listOf("en-US"), SelfUpdateRules.changelogDirs("en"))
        assertEquals(listOf("en-US"), SelfUpdateRules.changelogDirs("nl"))
        assertEquals(
            "https://raw.githubusercontent.com/xlollx/Trackhop/v2.3.4/fastlane/metadata/android/it-IT/changelogs/190.txt",
            SelfUpdateRules.rawUrl("2.3.4", "fastlane/metadata/android/it-IT/changelogs/190.txt"),
        )
    }

    @Test fun oneTapGoesOnByItselfOnlyWhenAskedAndAllowed() {
        fun go(asked: Boolean = true, canInstall: Boolean = true, busy: Boolean = false, metered: Boolean = false, meteredOk: Boolean = false, downloaded: Boolean = false) =
            SelfUpdateRules.goOn(asked, canInstall, busy, metered, meteredOk, downloaded)
        assertTrue("the bell's Update on Wi-Fi", go())
        assertFalse("opened without asking", go(asked = false))
        assertFalse("not allowed yet: the explanation and Allow", go(canInstall = false))
        assertTrue("back from the setting with it on", go(canInstall = true))
        assertFalse("already running: never a second download", go(busy = true))
        assertFalse("mobile data: the size first", go(metered = true))
        assertTrue("mobile data, Update tapped on the screen", go(metered = true, meteredOk = true))
        assertTrue("mobile data, nothing left to download", go(metered = true, downloaded = true))
    }

    @Test fun theKeptDownloadIsTiedToVersionAndHash() {
        val r = SelfUpdateRules.Release("2.3.4", "", "https://github.com/xlollx/Trackhop/releases/download/v2.3.4/Trackhop-v2.3.4.apk", h2.uppercase(), null)
        assertEquals("2.3.4|$h2", SelfUpdateRules.readyKey(r))
        assertFalse(SelfUpdateRules.readyKey(r) == SelfUpdateRules.readyKey(r.copy(sha256 = h1)))
        assertFalse(SelfUpdateRules.readyKey(r) == SelfUpdateRules.readyKey(r.copy(versionName = "2.3.5")))
        val bytes = "apk".toByteArray()
        assertEquals(
            SelfUpdateRules.copyHashing(bytes.inputStream(), java.io.ByteArrayOutputStream()),
            SelfUpdateRules.sha256(bytes.inputStream()),
        )
    }
}
