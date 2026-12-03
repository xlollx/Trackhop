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
    ) = """{"tag_name":"$tag","prerelease":$prerelease,"draft":false,"html_url":"https://github.com/xlollx/Trackhop/releases/tag/$tag",
        "body":"## What's new\n- Faster syncs","assets":[
        {"name":"Trackhop-$tag-play.aab","browser_download_url":"https://github.com/xlollx/Trackhop/releases/download/$tag/Trackhop-$tag-play.aab","digest":"sha256:${"b".repeat(64)}"},
        {"name":"$apk","browser_download_url":"$url"${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}]}"""

    @Test fun takesTheReleaseApkWithItsDigestAndNotes() {
        val r = SelfUpdateRules.parse(release())!!
        assertEquals("2.3.0", r.versionName)
        assertEquals("https://github.com/xlollx/Trackhop/releases/download/v2.3.0/Trackhop-v2.3.0.apk", r.apkUrl)
        assertEquals(sha, r.sha256)
        assertTrue(r.notes.contains("Faster syncs"))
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

    @Test fun sha256OfTheBytes() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", SelfUpdateRules.sha256("".byteInputStream()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SelfUpdateRules.sha256("abc".byteInputStream()))
    }
}
