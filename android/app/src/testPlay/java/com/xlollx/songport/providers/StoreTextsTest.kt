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

    /** What a new person reads on the way in: the File card, the first sheet, the steps of a key. No service a store build doesn't have. */
    @Test fun theFirstStepsNameNoServiceThisBuildLacks() {
        val lacking = Regex("Amazon|Qobuz|SoundCloud|Anghami|Gaana|Audiomack|" + elsewhere.pattern)
        val wrong = File("src/main/res").listFiles()!!.filter { File(it, "strings.xml").exists() }.map { it.name }.flatMap { lang ->
            val said = texts(File("src/main/res/$lang/strings.xml")) + texts(File("src/storeCommon/res/$lang/strings.xml"))
            val names = said.keys.filter { it == "provider_note_files" || it.startsWith("first_") || it.startsWith("key_") || it.startsWith("help_share_key") }
            assertTrue(lang, names.size > 30)
            names.mapNotNull { n -> lacking.find(said.getValue(n))?.let { "$lang $n: ${it.value}" } }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
