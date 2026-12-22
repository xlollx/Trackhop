package com.xlollx.songport.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Web plugins follow each build's rules (docs-dev/plugins-phase1.md): the store builds read the store
 * list and add by address only its plugins (PLUGINS_ANY_WEB_URL off, a build constant); the GitHub and
 * F-Droid builds read the whole list and add any valid web plugin. The stores' texts: StoreTextsTest. Both
 * flag states of the installer itself: PluginInstallerTest (core).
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
}
