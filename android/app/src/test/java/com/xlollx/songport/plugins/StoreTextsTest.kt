package com.xlollx.songport.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the Google Play and AppGallery builds carry: main's texts with storeCommon's over them, all of
 * them packed in the APK, shown or not. None may name another app to install, or hint at plugins for
 * unofficial services. Runs on every flavor, the Play one included (build.yml).
 */
class StoreTextsTest {
    private fun strings(file: File): Map<String, String> = if (!file.isFile) emptyMap() else
        Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    /** "Unofficial" as each language writes it. */
    private val unofficial = mapOf(
        "values" to "unofficial", "values-it" to "non ufficial", "values-de" to "inoffiziell", "values-es" to "no oficial|extraoficial",
        "values-fr" to "non officiel|officieu", "values-pl" to "nieoficjaln", "values-pt-rBR" to "não oficia|extraoficia", "values-ru" to "неофициальн",
        "values-tr" to "resmi olmayan|resmi değil|gayriresm", "values-ja" to "非公式", "values-ko" to "비공식", "values-zh" to "非官方",
    )

    private val languages = unofficial.keys

    private fun store(language: String) = strings(File("src/main/res/$language/strings.xml")) + strings(File("src/storeCommon/res/$language/strings.xml"))

    private fun ofPlugins(name: String) = name.startsWith("plugins24_") || name.startsWith("onboarding_plugins_") || name.startsWith("community_")

    @Test fun everyLanguageIsLookedAt() {
        assertEquals(languages.sorted(), File("src/main/res").listFiles { f -> f.name.startsWith("values") && File(f, "strings.xml").isFile }!!.map { it.name }.sorted())
        for (language in languages) assertTrue(language, store(language).size > 1000)
    }

    @Test fun thePluginTextsNameNoOtherAppAndNoService() {
        val words = listOf("Bridge", "APK", "app plugin", "plugin app", "YouTube", "Amazon", "SoundCloud", "Deezer", "Spotify", "Apple", "Qobuz", "Anghami", "Gaana", "Audiomack", "LiveOne", "GitHub", "F-Droid", "install it", "store build")
        assertTrue(store("values").keys.count(::ofPlugins) > 140)
        for (language in languages) for ((name, text) in store(language)) if (ofPlugins(name)) {
            for (word in words) assertFalse("$language $name: $word", text.contains(word, ignoreCase = true))
        }
    }

    /**
     * Older texts that say "unofficial" of a connector or a page Trackhop reads (none of a plugin): they are
     * known, and only become fewer. A new text with the word fails here: it goes to src/full/res, with a plain twin in src/storeCommon/res.
     */
    private val older = setOf(
        "lastfm_web_cookies_desc", "lastfm_web_signin_desc", "soundcloud_label", "netease_label", "qqmusic_label", "anghami_label",
        "concerts_on_vivaticket", "concerts_sources_unofficial", "concerts_on_ticketone", "concerts_sources_ticketone", "concerts_on_spotify", "concerts_sources_spotify",
        "jiosaavn_label", "gaana_label", "tunefind_label", "tunefind_web_label", "howto_alexa_body",
        // In some translations only.
        "provider_note_soundcloud", "provider_note_netease", "provider_note_qqmusic", "provider_note_liveone", "route_note_web", "alexa_web_note",
    )

    @Test fun noOtherTextOfAStoreBuildSaysUnofficial() {
        for ((language, words) in unofficial) {
            val word = Regex(words, RegexOption.IGNORE_CASE)
            val names = store(language).filter { (name, text) -> word.containsMatchIn(text) || name.contains("unofficial") }.keys
            assertEquals(language, emptySet<String>(), names - older)
        }
    }

    @Test fun noTextOfAStoreBuildNamesTheBridge() {
        for (language in languages) for ((name, text) in store(language)) assertFalse("$language $name", text.contains("Bridge"))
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
