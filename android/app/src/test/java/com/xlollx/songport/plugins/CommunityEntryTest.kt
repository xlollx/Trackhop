package com.xlollx.songport.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Report a problem" is reached by taps inside Trackhop and by nothing else, and only one tap sends (docs-dev/community-plugin.md, conditions 4 and 24). */
class CommunityEntryTest {
    private val sources = listOf("src", "../core/src").flatMap { root -> File(root).walk().filter { it.extension == "kt" && "/test/" !in it.path && "/androidTest/" !in it.path } }
    private fun saying(what: String) = sources.filter { what in it.readText() }.map { it.name }.sorted()

    @Test fun noOtherAppNoLinkAndNoNoticeOpensIt() {
        assertTrue(sources.size > 100)
        assertEquals(listOf("CommunityScreen.kt", "LogScreen.kt", "SyncsScreen.kt"), saying("CommunityDialog("))
        for (f in sources.filter { it.name in setOf("CommunityScreen.kt", "LogScreen.kt") }) for (w in listOf("getStringExtra", "getStringArrayExtra", "extras", "intent.data", "getIntent")) assertFalse("${f.name}: $w", w in f.readText())
        // Opened with a page of its own and the sync's id, never with words for its field.
        val opened = sources.flatMap { f -> Regex("""CommunityDialog\(CommunityPage\.[^{]*""").findAll(f.readText()).map { it.value.trim() } }.toSet()
        assertEquals(setOf("CommunityDialog(CommunityPage.report())", "CommunityDialog(CommunityPage.report(job.id))"), opened)
        File("src").walk().filter { it.name == "AndroidManifest.xml" }.forEach { assertFalse(it.path, it.readText().contains("community", ignoreCase = true)) }
        assertFalse(File("src/main/java/com/xlollx/songport/MainActivity.kt").readText().contains("community", ignoreCase = true))
    }

    @Test fun oneTapSendsAndNoBackgroundWorkDoes() {
        assertEquals(listOf("CommunityScreen.kt"), saying("community.send("))
        assertEquals("one place", 1, Regex("""\.send\(""").findAll(sources.single { it.name == "CommunityScreen.kt" }.readText()).count())
        assertFalse(sources.single { it.name == "Scheduler.kt" }.readText().contains("community", ignoreCase = true))
    }
}
