package com.xlollx.songport.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Google's Play libraries (com.google.android.play: the update check, the review prompt) are the Google
 * Play build's alone: F-Droid refuses an app that carries one, and the GitHub and AppGallery builds have
 * no use for them. They are declared as playImplementation, and only src/play uses them; the other builds
 * get the empty twins (src/full, shared by the F-Droid build, and src/appgallery).
 */
class PlayLibrariesGatingTest {
    private val src = File("src")
    private val gradle = File("build.gradle").readText()

    @Test fun everyPlayLibraryIsDeclaredForThePlayBuildOnly() {
        val lines = gradle.lines().filter { it.contains("com.google.android.play:") && !it.trimStart().startsWith("//") }
        assertTrue("the review prompt and the update check are declared", lines.size >= 2)
        for (l in lines) assertTrue(l, l.trimStart().startsWith("playImplementation "))
        assertTrue(lines.any { it.contains("com.google.android.play:review:") })
    }

    @Test fun onlyThePlaySourcesUseThem() {
        val code = Regex("""\bcom\.google\.android\.play\b""")
        val offenders = src.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "pro") }
            .map { it.invariantSeparatorsPath }
            .filter { !it.startsWith("src/play/") && !it.startsWith("src/test") && !it.startsWith("src/androidTest") }
            .filter { path ->
                File(path).readLines().any { l ->
                    val t = l.trimStart()
                    !t.startsWith("//") && !t.startsWith("*") && !t.startsWith("/*") && code.containsMatchIn(t)
                }
            }.toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test fun theOtherBuildsHaveEmptyTwins() {
        for (twin in listOf("full", "appgallery")) {
            val text = File(src, "$twin/java/com/xlollx/songport/update/StoreReview.kt").readText()
            assertTrue(twin, text.contains("const val enabled = false"))
            assertTrue(twin, !text.contains("ReviewManager") && !text.contains("getSharedPreferences"))
        }
        assertTrue(File(src, "play/java/com/xlollx/songport/update/StoreReview.kt").readText().contains("const val enabled = true"))
    }
}
