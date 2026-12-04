package com.xlollx.songport.update

import com.xlollx.songport.net.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The update arrow's download is the full build's APK, never another build of the same version. */
class AppUpdatesTest {
    private fun release(vararg names: String) = parseJson(
        """{"tag_name":"v2.3.0","assets":[${names.joinToString(",") { """{"name":"$it","browser_download_url":"https://github.com/xlollx/Trackhop/releases/download/v2.3.0/$it"}""" }}]}""",
    )

    @Test fun picksTheFullApkByItsExactName() {
        val r = release("Trackhop-v2.3.0-fdroid.apk", "Trackhop-v2.3.0-appgallery.apk", "Trackhop-v2.3.0-play.aab", "Trackhop-v2.3.0.apk")
        assertEquals("https://github.com/xlollx/Trackhop/releases/download/v2.3.0/Trackhop-v2.3.0.apk", AppUpdates.apkUrl(r, "v2.3.0"))
    }

    @Test fun noFullApkMeansNoDownload() {
        assertNull(AppUpdates.apkUrl(release("Trackhop-v2.3.0-fdroid.apk"), "v2.3.0"))
    }
}
