package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the official connectors say in a store build (their errors and their setup guide) sends nobody to
 * a way that build doesn't have: no "Spotify (web)", no Bridge, no other place to get the app. The texts are
 * read as the build merges them, src/storeCommon over src/main, in every language.
 */
class StoreTextsTest {
    /** The names each connector's code asks for: `text("name")` and its guide's `whyName = "name"`, `stepsArrayName = "name"`. */
    private val names: Set<String> = File("../core/src/main/kotlin/com/xlollx/songport/providers").listFiles()!!
        .filter { it.name.endsWith("Provider.kt") }
        .flatMapTo(java.util.TreeSet<String>()) { f -> Regex("""text\(\s*"(\w+)"|\w*Name = "(\w+)"""").findAll(f.readText()).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } } }

    private fun texts(file: File): Map<String, String> =
        Regex("""<(string|string-array|plurals) name="(\w+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText())
            .associate { it.groupValues[2] to it.groupValues[3] }

    private val elsewhere = Regex("""[(（](web|Web|веб|ウェブ|웹|网页)[)）]|\bBridge\b|GitHub|F-Droid|AppGallery""")

    @Test fun theOfficialConnectorsNameNoWayThisBuildLacks() {
        assertTrue(names.toString(), names.containsAll(listOf("spotify_premium_required", "yt_quota_used", "setup_steps_apple", "setup_steps_spotify")))
        val languages = File("src/main/res").listFiles()!!.filter { File(it, "strings.xml").exists() }.map { it.name }
        assertEquals(12, languages.size)
        val wrong = languages.flatMap { lang ->
            val store = File("src/storeCommon/res/$lang/strings.xml").takeIf { it.exists() }?.let(::texts).orEmpty()
            val said = texts(File("src/main/res/$lang/strings.xml")) + store
            names.mapNotNull { n -> elsewhere.find(said[n].orEmpty())?.let { "$lang $n: ${it.value}" } }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
