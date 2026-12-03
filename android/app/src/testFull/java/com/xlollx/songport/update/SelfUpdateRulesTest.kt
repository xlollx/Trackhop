package com.xlollx.songport.update

import com.xlollx.songport.update.SelfUpdateRules.Archive
import com.xlollx.songport.update.SelfUpdateRules.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The GitHub build's self-update: which asset it takes, and that only the published, same-key APK is installed. */
class SelfUpdateRulesTest {
    private val sha = "a".repeat(64)

    private fun release(
        tag: String = "v2.3.0", apk: String = "Trackhop-v2.3.0.apk", digest: String? = "sha256:$sha",
        url: String = "https://github.com/xlollx/Trackhop/releases/download/v2.3.0/Trackhop-v2.3.0.apk", prerelease: Boolean = false,
    ) = """{"tag_name":"$tag","prerelease":$prerelease,"draft":false,"html_url":"https://github.com/xlollx/Trackhop/releases/tag/$tag","published_at":"2026-12-01T10:00:00Z",
        "body":"## What's new\n- Faster syncs","assets":[
        {"name":"Trackhop-$tag-play.aab","browser_download_url":"https://github.com/xlollx/Trackhop/releases/download/$tag/Trackhop-$tag-play.aab","digest":"sha256:${"b".repeat(64)}"},
        {"name":"$apk","size":41234567,"browser_download_url":"$url"${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}]}"""

    @Test fun takesTheReleaseApkWithItsDigestAndNotes() {
        val r = SelfUpdateRules.parse(release())!!
        assertEquals("2.3.0", r.versionName)
        assertEquals("https://github.com/xlollx/Trackhop/releases/download/v2.3.0/Trackhop-v2.3.0.apk", r.apkUrl)
        assertEquals(sha, r.sha256)
        assertTrue(r.notes.contains("Faster syncs"))
        assertEquals(java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), r.publishedAt)
        assertEquals(41234567L, r.size)
    }

    @Test fun nothingToInstallWithoutSomethingToCheckIt() {
        assertNull("no digest", SelfUpdateRules.parse(release(digest = null)))
        assertNull("not sha256", SelfUpdateRules.parse(release(digest = "md5:abc")))
        assertNull("short digest", SelfUpdateRules.parse(release(digest = "sha256:abc")))
        assertNull("another host", SelfUpdateRules.parse(release(url = "https://example.com/Trackhop-v2.3.0.apk")))
        assertNull("another repository", SelfUpdateRules.parse(release(url = "https://github.com/someone/Trackhop/releases/download/v2.3.0/Trackhop-v2.3.0.apk")))
        assertNull("only the fdroid build", SelfUpdateRules.parse(release(apk = "Trackhop-v2.3.0-fdroid.apk")))
        assertNull("prerelease", SelfUpdateRules.parse(release(prerelease = true)))
        assertNull("not JSON", SelfUpdateRules.parse("<html>rate limited</html>"))
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(UpdateState.newer("2.10.0", "2.9.9"))
        assertTrue(UpdateState.newer("2.3.0", "2.2.7"))
        assertFalse(UpdateState.newer("2.2.7", "2.2.7"))
        assertFalse(UpdateState.newer("2.2.6", "2.2.7"))
    }

    private val own = setOf("c0ffee")
    private val r = SelfUpdateRules.Release("2.3.0", "", "u", sha, null)
    private fun verify(a: Archive) = SelfUpdateRules.verify(r, a, "com.xlollx.songport", 185, own)

    @Test fun installsOnlyThePublishedFileSignedWithTheSameKey() {
        assertEquals(Verdict.OK, verify(Archive(sha.uppercase(), "com.xlollx.songport", 186, own)))
        assertEquals(Verdict.BAD_HASH, verify(Archive("0".repeat(64), "com.xlollx.songport", 186, own)))
        assertEquals(Verdict.BAD_SIGNATURE, verify(Archive(sha, "com.xlollx.songport", 186, setOf("bad"))))
        assertEquals(Verdict.BAD_SIGNATURE, verify(Archive(sha, "com.xlollx.songport", 186, own + "extra")))
        assertEquals(Verdict.BAD_SIGNATURE, verify(Archive(sha, "com.xlollx.songport", 186, emptySet())))
        assertEquals(Verdict.BAD_SIGNATURE, SelfUpdateRules.verify(r, Archive(sha, "com.xlollx.songport", 186, emptySet()), "com.xlollx.songport", 185, emptySet()))
        assertEquals(Verdict.WRONG_APP, verify(Archive(sha, "com.xlollx.songport.preview", 186, own)))
        assertEquals(Verdict.WRONG_APP, verify(Archive(sha, null, 0, emptySet())))
        assertEquals(Verdict.NOT_NEWER, verify(Archive(sha, "com.xlollx.songport", 185, own)))
    }

    /** A rotated key is told apart from a foreign one: a clear message instead of a silent block. */
    @Test fun aNewKeyWithTheOldOneInItsLineageIsSaidSo() {
        assertEquals(Verdict.KEY_ROTATED, verify(Archive(sha, "com.xlollx.songport", 186, setOf("new"), history = own + "new")))
        assertEquals(Verdict.BAD_SIGNATURE, verify(Archive(sha, "com.xlollx.songport", 186, setOf("new"), history = setOf("other", "new"))))
    }

    /** The install session gets exactly the bytes whose hash was checked; anything else is abandoned. */
    @Test fun theBytesWrittenAreTheOnesHashed() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val out = java.io.ByteArrayOutputStream()
        assertTrue(SelfUpdateRules.copyChecked("abc".byteInputStream(), out, abc))
        assertEquals("abc", out.toString())
        assertFalse(SelfUpdateRules.copyChecked("abd".byteInputStream(), java.io.ByteArrayOutputStream(), abc))
    }

    private val day = 24 * 60 * 60 * 1000L
    private val t0 = 1_800_000_000_000L

    /** Silent installs take only releases out for 3 days: a bad one can be pulled first. */
    @Test fun quietOnlyAfterThreeDays() {
        assertFalse(SelfUpdateRules.quietDue(t0, t0 + 3 * day - 1))
        assertTrue(SelfUpdateRules.quietDue(t0, t0 + 3 * day))
        assertFalse("no date, never", SelfUpdateRules.quietDue(0, t0))
    }

    private fun conditions(
        autoOn: Boolean = true, debug: Boolean = false, ownInstaller: Boolean = true, installerAllowed: Boolean = true,
        age: Long = 4 * day, charging: Boolean = true, unmetered: Boolean = true, foreground: Boolean = false, syncing: Boolean = false,
    ) = SelfUpdateRules.Conditions(autoOn, true, debug, true, ownInstaller, installerAllowed, t0, t0 + age, charging, unmetered, foreground, syncing)

    @Test fun quietInstallIsOptInAndWaitsForTheRightMoment() {
        assertEquals(SelfUpdateRules.Quiet.GO, SelfUpdateRules.quiet(conditions()))
        assertEquals("opt-in", SelfUpdateRules.Quiet.SKIP, SelfUpdateRules.quiet(conditions(autoOn = false)))
        assertEquals(SelfUpdateRules.Quiet.SKIP, SelfUpdateRules.quiet(conditions(debug = true)))
        assertEquals(SelfUpdateRules.Quiet.SKIP, SelfUpdateRules.quiet(conditions(ownInstaller = false)))
        assertEquals(SelfUpdateRules.Quiet.SKIP, SelfUpdateRules.quiet(conditions(installerAllowed = false)))
        assertEquals(SelfUpdateRules.Quiet.LATER, SelfUpdateRules.quiet(conditions(age = day)))
        assertEquals(SelfUpdateRules.Quiet.LATER, SelfUpdateRules.quiet(conditions(charging = false)))
        assertEquals(SelfUpdateRules.Quiet.LATER, SelfUpdateRules.quiet(conditions(unmetered = false)))
        assertEquals("in use", SelfUpdateRules.Quiet.LATER, SelfUpdateRules.quiet(conditions(foreground = true)))
        assertEquals(SelfUpdateRules.Quiet.LATER, SelfUpdateRules.quiet(conditions(syncing = true)))
    }

    /** A refused version keeps its verdict for 12 hours: no download every check. */
    @Test fun noNewDownloadOfARefusedVersionFor12Hours() {
        assertFalse(SelfUpdateRules.mayRetry("2.3.0", t0, "2.3.0", t0 + 11 * 60 * 60 * 1000L))
        assertTrue(SelfUpdateRules.mayRetry("2.3.0", t0, "2.3.0", t0 + 12 * 60 * 60 * 1000L))
        assertTrue("another version", SelfUpdateRules.mayRetry("2.3.0", t0, "2.3.1", t0))
        assertTrue(SelfUpdateRules.mayRetry(null, 0, "2.3.0", t0))
    }

    /** Only the GitHub APK installs itself; a copy another app installed (IzzyOnDroid, a store) only gets the notice. */
    @Test fun onlyTheGithubInstallUpdatesItself() {
        val own = "com.xlollx.songport"
        assertTrue("adb", SelfUpdateRules.installerAllowed(null, own, false))
        assertTrue("itself", SelfUpdateRules.installerAllowed(own, own, false))
        assertTrue("browser download", SelfUpdateRules.installerAllowed("com.google.android.packageinstaller", own, true))
        assertFalse("F-Droid client with IzzyOnDroid", SelfUpdateRules.installerAllowed("com.looker.droidify", own, false))
        assertFalse("unknown client", SelfUpdateRules.installerAllowed("com.example.store", own, false))
        assertFalse("preinstalled store", SelfUpdateRules.installerAllowed("com.sec.android.app.samsungapps", own, true))
        assertFalse(SelfUpdateRules.installerAllowed("com.android.vending", own, true))
    }

    @Test fun sha256OfTheBytes() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", SelfUpdateRules.copyHashing("".byteInputStream(), java.io.ByteArrayOutputStream()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SelfUpdateRules.copyHashing("abc".byteInputStream(), java.io.ByteArrayOutputStream()))
    }
}
