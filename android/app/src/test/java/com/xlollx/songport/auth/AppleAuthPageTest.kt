package com.xlollx.songport.auth

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The Apple Music sign-in page has no words of its own: the app gives them, in its language. */
class AppleAuthPageTest {
    private val page = File("src/main/assets/applemusic/auth.html").readText()

    @Test fun nothingIsWrittenInThePage() {
        val body = page.substringAfter("<body>").replace(Regex("(?s)<script.*?</script>|<!--.*?-->"), "")
        assertEquals("Apple Music", body.replace(Regex("<[^>]+>"), "").trim())
    }

    @Test fun theAppGivesEveryWordThePageAsksFor() {
        val activity = File("src/main/java/com/xlollx/songport/auth/AppleAuthActivity.kt").readText()
        val given = Regex(""""(\w+)" to ctx\.""").findAll(activity).map { it.groupValues[1] }.toSet()
        assertEquals(Regex("""words\.(\w+)""").findAll(page).map { it.groupValues[1] }.toSet(), given)
    }
}
