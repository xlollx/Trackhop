package com.xlollx.songport.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Web plugins follow each build's rules (docs-dev/plugins-phase1.md): the store builds read the store
 * list and add by address only its plugins (PLUGINS_ANY_WEB_URL off, a build constant); the GitHub and
 * F-Droid builds read the whole list and add any valid web plugin. No store text, in the app or on the
 * store's page, names another app to install or an unofficial service. Both flag states of the installer itself: PluginInstallerTest (core).
 */
class PluginRulesTest {
    private val gradle = File("build.gradle").readText()

    @Test fun onlyTheGitHubAndFdroidBuildsAddAnyWebPluginByAddress() {
        for ((flavor, on) in listOf("play" to false, "appgallery" to false, "full" to true, "fdroid" to true)) {
            val block = Regex("""\n\s*$flavor \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).find(gradle)?.groupValues?.get(1)
            assertTrue(flavor, block.orEmpty().contains("buildConfigField \"boolean\", \"PLUGINS_ANY_WEB_URL\", \"$on\""))
        }
    }

    @Test fun thisBuildReadsTheWholeList() {
        assertEquals(PluginCatalog.Channel.FULL, AppPlugins.policy.channel)
        assertTrue(AppPlugins.policy.anyWebByUrl)
        assertEquals(PluginPlatform.ANDROID, AppPlugins.policy.platform)
    }

    private fun strings(file: File): Map<String, String> = if (!file.isFile) emptyMap() else
        Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private val languages = File("src/main/res").listFiles { f -> f.name.startsWith("values") && File(f, "strings.xml").isFile }!!.map { it.name }

    @Test fun thePluginTextsNameNoOtherAppAndNoService() {
        val words = listOf("Bridge", "APK", "app plugin", "plugin app", "YouTube", "Amazon", "SoundCloud", "Deezer", "Spotify", "Apple", "Qobuz", "Anghami", "Gaana", "Audiomack", "LiveOne", "GitHub", "F-Droid", "install it")
        for (language in languages) {
            val ours = strings(File("src/main/res/$language/strings.xml")).filterKeys { it.startsWith("plugins24_") || it.startsWith("onboarding_plugins_") }
            if (language == "values" || language == "values-it") assertTrue(language, ours.size > 40)
            for ((name, text) in ours) for (word in words) assertFalse("$language $name: $word", text.contains(word, ignoreCase = true))
        }
    }

    /** What a store build shows is main's texts with storeCommon's over them. */
    @Test fun noTextOfAStoreBuildNamesTheBridge() {
        assertTrue(languages.size > 10)
        for (language in languages) {
            val store = strings(File("src/main/res/$language/strings.xml")) + strings(File("src/storeCommon/res/$language/strings.xml"))
            assertTrue(language, store.isNotEmpty())
            for ((name, text) in store) assertFalse("$language $name", text.contains("bridge", ignoreCase = true) || text.contains("obtainium", ignoreCase = true))
        }
        File("src/storeCommon/java").walk().filter { it.extension == "kt" }.forEach { f ->
            assertFalse(f.path, f.readText().contains("Trackhop-Bridge") || f.readText().contains("plugins24_"))
        }
    }

    @Test fun theStorePagesNameNoPluginAndNoOtherApp() {
        val texts = listOf("../../play/listing", "../../play/whatsnew").flatMap { d -> File(d).walk().filter { it.isFile }.toList() }
        assertTrue(texts.size > 50)
        val word = Regex("bridge|plug-?ins?\\b|unofficial|obtainium|f-droid|ko-?fi", RegexOption.IGNORE_CASE)
        for (f in texts) assertFalse(f.path, word.containsMatchIn(f.readText()))
    }
}
