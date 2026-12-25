package com.xlollx.songport.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A made-up key written whole looks like a leaked one to GitHub's secret scanning, and to who reads its
 * alerts. In the test files it is cut by this mark, which [whole] takes away when the file is read.
 */
internal const val KEY_CUT = "{+}"

/** The text as the tests use it, its keys whole again. */
internal fun String.whole(): String = replace(KEY_CUT, "")

class FakeKeysTest {
    /** The forms of the keys the scanners know by their looks alone. */
    private val shapes = listOf(
        """AIza[\w-]{35}""", """GOCSPX-[\w-]{28}""", """gh[pousr]_[A-Za-z0-9]{36}""", """github_pat_\w{40,}""", """glpat-[\w-]{20}""",
        """xox[abeoprs]-\d+-[\w-]{20,}""", """AKIA[0-9A-Z]{16}""", """(?<!\d)\d{8,10}:[\w-]{35}(?![\w-])""", """sk-(ant-|proj-)?[A-Za-z0-9_-]{40,}""",
        """discord(app)?\.com/api/webhooks/\d{17,20}/[\w-]{60,}""", """hooks\.slack\.com/services/T\w{8,}/B\w{8,}/\w{20,}""",
        """eyJ[\w-]{15,}\.eyJ[\w-]{15,}\.[\w-]{20,}""",
    ).map { Regex(it) }

    private fun found(text: String) = shapes.mapNotNull { it.find(text)?.value }

    @Test fun theShapesAreRecognised() {
        assertEquals(1, found("key=" + "AIza" + "x".repeat(35)).size)
        assertEquals(1, found("bot" + "1".repeat(9) + ":" + "x".repeat(35)).size)
        assertEquals(emptyList<String>(), found("AI${KEY_CUT}za" + "x".repeat(35)))
        assertEquals("AIza", "AI${KEY_CUT}za".whole())
    }

    @Test fun noTestFileHoldsAKeyWrittenWhole() {
        val repo = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "android/core/src/test").isDirectory }
        val dirs = listOf("android/core", "android/app", "android/bridge", "android/ytm", "server").flatMap { m -> listOf("test", "androidTest").map { File(repo, "$m/src/$it") } } + File(repo, "server/e2e")
        val files = dirs.filter { it.isDirectory }.flatMap { d ->
            d.walkTopDown().onEnter { it.name != "node_modules" }.filter { it.isFile && it.extension in setOf("kt", "tsv", "txt", "json", "js", "html", "xml", "csv") }.toList()
        }
        assertTrue(files.size > 100)
        // The place only: an alert is not to be made again by the log of this test, which is public.
        val whole = files.flatMap { f -> f.readLines().withIndex().filter { found(it.value).isNotEmpty() }.map { "${f.relativeTo(repo)}:${it.index + 1}" } }
        assertEquals("", whole.joinToString("\n"))
    }
}
