package com.xlollx.songport.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Yandex Music connector lives in a module of its own (:yandex, texts included), which only the
 * full and fdroid builds use: nothing the Google Play and AppGallery builds are made of has its name.
 */
class OwnModuleGatingTest {
    private val name = Regex("yandex|яндекс", RegexOption.IGNORE_CASE)
    private val gradle = File("build.gradle").readText()

    @Test fun onlyFullAndFdroidUseTheModule() {
        val lines = gradle.lines().map { it.trim() }.filter { name.containsMatchIn(it) }
        assertEquals(
            setOf(
                "fullImplementation project(':yandex')", "fdroidImplementation project(':yandex')",
                "res.srcDirs += ['src/selfupdate/res', '../yandex/src/texts']", "res.srcDirs += ['src/full/res', '../yandex/src/texts']",
            ),
            lines.toSet(),
        )
        for (flavor in listOf("play", "appgallery")) {
            val blocks = Regex("""\n\s*$flavor\w* \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).findAll(gradle).map { it.groupValues[1] }.toList()
            assertTrue(flavor, blocks.any { "src/storeCommon/java" in it })
            assertTrue(flavor, blocks.none { name.containsMatchIn(it) || "src/full/" in it || "src/selfupdate/" in it })
        }
    }

    @Test fun nothingInTheStoreBuildsNamesIt() {
        val roots = listOf("main", "storeCommon", "play", "appgallery", "mlkit", "nomlkit").map { File("src/$it") } +
            listOf(File("../core/src/main"), File("proguard-rules.pro"))
        val found = roots.flatMap { it.walkTopDown().filter { f -> f.isFile } }
            .filterNot { it.extension in setOf("png", "webp", "jpg", "ttf", "otf", "mp3", "ogg") }
            .flatMap { f -> f.readLines().filter { name.containsMatchIn(it) }.map { "${f.name}: ${it.trim()}" } + listOf(f.name).filter { name.containsMatchIn(it) } }
        // Older than the connector and in every build: one of the sites "Search it on…" can open in the browser.
        assertEquals(listOf("""ServiceSearch.kt: Site("yandex", "Yandex Music", "https://music.yandex.com/search?text={q}"),"""), found)
    }
}
