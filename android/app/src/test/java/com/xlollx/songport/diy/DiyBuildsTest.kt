package com.xlollx.songport.diy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The guide is in the GitHub and F-Droid builds alone, and says the same in every language. */
class DiyBuildsTest {
    private fun texts(language: String): Map<String, List<String>> =
        Regex("""<(string|plurals) name="(diy_\w+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL).findAll(File("src/full/res/$language/strings.xml").readText())
            .associate { it.groupValues[2] to if (it.groupValues[1] == "string") listOf(it.groupValues[3]) else Regex("""<item[^>]*>(.*?)</item>""").findAll(it.groupValues[3]).map { m -> m.groupValues[1] }.toList() }

    @Test fun theStoreBuildsHaveNoneOfIt() {
        val stores = listOf("src/main", "src/storeCommon", "src/play", "src/appgallery")
        for (dir in stores) File(dir).walk().filter { it.isFile && it.extension in setOf("kt", "xml") }.forEach { f ->
            val t = f.readText()
            for (word in listOf("DiyGuideActivity", "DiyTransport", "diyServices =", "diy_cant_find", "diy_missing", "diy_send", "SiteReport", "DiySend")) assertFalse("${f.path}: $word", word in t)
        }
        // Its texts are in no folder a store build packs.
        for (name in texts("values").keys) for (dir in stores) File(dir, "res").walk().filter { it.name == "strings.xml" }.forEach { assertFalse("${it.path}: $name", "name=\"$name\"" in it.readText()) }
    }

    @Test fun everyLanguageHasEveryText() {
        val english = texts("values")
        assertTrue(english.size > 90)
        val place = Regex("""%(?:\d\$)?[ds]""")
        val languages = File("src/full/res").listFiles { f -> f.name.startsWith("values") }!!
        assertEquals(12, languages.size)
        for (l in languages) {
            val here = texts(l.name)
            assertEquals(l.name, english.keys, here.keys)
            for ((name, forms) in here) for (form in forms) assertEquals("${l.name} $name", place.findAll(english.getValue(name).last()).map { it.value }.toSet(), place.findAll(form).map { it.value }.toSet())
        }
    }
}
