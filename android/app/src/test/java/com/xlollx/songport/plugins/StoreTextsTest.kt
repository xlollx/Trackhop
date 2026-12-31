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
        "values-tr" to "resm[iî] olmayan|resm[iî] değil|gayriresm[iî]", "values-ja" to "非公式", "values-ko" to "비공식", "values-zh" to "非官方",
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

    /** The number the text says is the number that holds (community/CommunityDay.kt). */
    @Test fun theReportsOfADayAreAsManyAsTheTextSays() {
        val most = Regex("""const val MOST = (\d+)""").find(File("../core/src/main/kotlin/com/xlollx/songport/community/CommunityDay.kt").readText())!!.groupValues[1]
        for (language in languages) assertEquals(language, most, Regex("""\d+""").find(store(language).getValue("community_day_full"))?.value)
    }

    /**
     * Texts of main that say "unofficial" and that no screen of a store build shows: last.fm's own site
     * ([com.xlollx.songport.providers.BuiltIn.lastFmWebSignIn] is null there, the cookies are the server's), Tunefind
     * with an account (built in only), and the notes of services that are only a pasted link, which are never on a card.
     * A new text with the word fails here: it goes to src/full/res, or gets a plain twin in src/storeCommon/res.
     */
    private val neverShown = setOf("lastfm_web_cookies_desc", "lastfm_web_signin_desc", "tunefind_web_label", "provider_note_soundcloud", "provider_note_netease", "provider_note_qqmusic")

    @Test fun noTextAStoreBuildShowsSaysUnofficial() {
        for ((language, words) in unofficial) {
            val word = Regex(words, RegexOption.IGNORE_CASE)
            assertEquals(language, emptySet<String>(), store(language).filterValues(word::containsMatchIn).keys - neverShown)
            // Nor a name in the package, but one from before.
            assertEquals(language, setOf("concerts_sources_unofficial"), store(language).keys.filter { it.contains("unofficial") }.toSet())
        }
    }

    /** The store builds' own words for the same text keep its places and its line breaks, and are there in every language. */
    @Test fun theStoreTextsAreWholeInEveryLanguage() {
        val everywhere = strings(File("src/storeCommon/res/values/strings.xml")).keys
        assertTrue(everywhere.size > 30)
        val place = Regex("""%(\d+\$)?[sd]|\\n""")
        for (language in languages) {
            val main = strings(File("src/main/res/$language/strings.xml"))
            val store = strings(File("src/storeCommon/res/$language/strings.xml"))
            assertEquals(language, emptySet<String>(), everywhere - store.keys)
            for (name in listOf("howto_alexa_body", "route_note_web", "alexa_web_note", "provider_note_liveone")) store[name]?.let { t ->
                assertEquals("$language $name", place.findAll(main.getValue(name)).map { it.value }.toList(), place.findAll(t).map { it.value }.toList())
            }
        }
    }

    /** Playlists for NewPipe is a tool of the other builds: its texts are in src/full, whole in every language, and none is in a store build. */
    @Test fun theNewPipeToolIsNotInAStoreBuild() {
        val place = Regex("""%\d\$[sd]""")
        val english = strings(File("src/full/res/values/newpipe.xml"))
        assertTrue(english.size > 15)
        for (language in languages) {
            for ((name, text) in store(language)) assertFalse("$language $name", text.contains("NewPipe") || text.contains("Grayjay") || name.startsWith("newpipe_") || name.startsWith("grayjay_"))
            val texts = strings(File("src/full/res/$language/newpipe.xml"))
            assertEquals(language, english.keys, texts.keys)
            for ((name, text) in texts) assertEquals("$language $name", place.findAll(english.getValue(name)).map { it.value }.toList(), place.findAll(text).map { it.value }.toList())
        }
        assertTrue(File("src/storeCommon/java/com/xlollx/songport/ui/NewPipeTool.kt").readText().let { "const val here = false" in it && "fun named(query: String) = false" in it })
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
