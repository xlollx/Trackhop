package com.xlollx.songport.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The self-update is the full (GitHub) build's alone: its install permissions, receiver and code live
 * in src/selfupdate, which only the full variants use. fdroid (updated by F-Droid) gets the no-op
 * twin; play and appgallery have neither, and no other source set asks to install packages.
 */
class FlavorGatingTest {
    private val src = File("src")
    private val gradle = File("build.gradle").readText()
    private val installWords = listOf("REQUEST_INSTALL_PACKAGES", "UPDATE_PACKAGES_WITHOUT_USER_ACTION", "PackageInstaller")

    @Test fun onlyTheSelfUpdateSourceSetCanInstall() {
        val manifest = File(src, "selfupdate/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        val offenders = src.walkTopDown()
            .filter { it.isFile && (it.extension == "xml" || it.extension == "kt" || it.extension == "java") }
            .filter { f -> !f.invariantSeparatorsPath.startsWith("src/selfupdate/") && !f.invariantSeparatorsPath.startsWith("src/test") }
            .filter { f -> f.readText().let { t -> installWords.any { t.contains(it) } } }
            .map { it.invariantSeparatorsPath }.toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test fun onlyTheFullVariantsUseIt() {
        val lines = gradle.lines().filter { it.contains("src/selfupdate") }
        assertTrue(lines.isNotEmpty())
        for (l in lines) assertTrue(l, Regex("""^\s*(full|fullDebug|fullPreview|fullRelease) \{|^\s*(java|res)\.srcDirs \+=""").containsMatchIn(l))
        // The srcDirs lines sit in the full block: no other flavor's block names src/selfupdate.
        for (flavor in listOf("fdroid", "play", "appgallery")) {
            for (m in Regex("""\n\s*$flavor\w* \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).findAll(gradle)) {
                assertFalse("$flavor: ${m.value}", m.groupValues[1].contains("src/selfupdate/"))
            }
        }
        val full = Regex("""\n\s*full \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).findAll(gradle).map { it.groupValues[1] }
        assertTrue(full.any { it.contains("'src/selfupdate/java'") && it.contains("'src/selfupdate/res'") })
        for (v in listOf("fullDebug", "fullPreview", "fullRelease")) assertTrue(v, gradle.contains("$v { manifest.srcFile 'src/selfupdate/AndroidManifest.xml' }"))
        val fdroid = Regex("""\n\s*fdroid \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).findAll(gradle).map { it.groupValues[1] }
        assertTrue(fdroid.any { it.contains("'src/noselfupdate/java'") })
    }

    @Test fun theFdroidTwinNeverInstalls() {
        val twin = File(src, "noselfupdate/java/com/xlollx/songport/update/SelfUpdate.kt").readText()
        assertTrue(twin.contains("const val supported = false"))
        assertFalse(twin.contains("startActivity") || twin.contains("Http"))
    }
}
