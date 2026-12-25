package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale

/** The server's own pages in the app's twelve languages (Texts.kt): which one, whole pages in it, and nothing of a sentence left open. */
class PagesLanguageTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture

    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")) }
    @After fun stop() { f.close(); Language.loaded.clear() }

    private fun lang(page: String) = page.substringAfter("<html lang=\"").substringBefore('"')

    @Test fun whichLanguage() {
        assertEquals("it", Language.asked("it-IT,it;q=0.9,en;q=0.8"))
        assertEquals("pt-BR", Language.asked("pt-PT"))
        assertEquals("zh", Language.asked("zh-Hant-TW, en;q=0.5"))
        assertEquals("one Trackhop does not have gives way to the next", "de", Language.asked("sv,de;q=0.7,en;q=0.9".replace("en;q=0.9", "en;q=0.5")))
        assertEquals("the weights count, not the order", "fr", Language.asked("en;q=0.2, fr;q=0.9"))
        for (none in listOf(null, "", "*", "sv", ";;,,q=", "it;q=0")) assertNull(none, Language.asked(none))

        assertEquals("en", lang(f.get("/settings").body()))
        assertEquals("it", lang(f.get("/settings", "it-IT,it;q=0.9").body()))
        assertEquals("en", lang(f.get("/settings", "sv").body()))
        assertTrue(f.get("/settings", "de").body().contains("<h1>Einstellungen</h1>"))
        // The choice in Settings comes first, is said at once in its own language, and goes away with "System language".
        assertTrue(f.post("/settings", "action=language&language=ja").headers().firstValue("Location").get().let { "language" in it && "%E" in it })
        assertEquals("ja", lang(f.get("/", "it").body()))
        f.post("/settings", "action=language&language=xx")
        assertEquals("it", lang(f.get("/", "it").body()))
    }

    @Test fun aServerToldItsLanguageSpeaksItToEveryBrowser() {
        val env = ServerEnv(tmp.newFolder("told"), Strings.load("it"), "http://127.0.0.1")
        assertEquals("it", Language.page(env, "de").locale.language)
        assertEquals("it", Language.unasked(env)?.locale?.language)
        Language.choose(env, "fr")
        assertEquals("fr", Language.page(env, "de").locale.language)
        val english = ServerEnv(tmp.newFolder("english"), Strings.english, "http://127.0.0.1", toldLanguage = true)
        assertEquals("en", Language.page(english, "de").locale.language)
        // Told one Trackhop does not have (a computer in Swedish): the browser's, else English with the computer's dates, as before.
        val swedish = ServerEnv(tmp.newFolder("swedish"), Strings.load("sv-SE"), "http://127.0.0.1")
        assertEquals("de", Language.page(swedish, "de").locale.language)
        assertEquals("sv", Language.page(swedish, "sv").locale.language)
        assertEquals("nobody said a language: what nobody asked for stays as it was", null, Language.unasked(f.env))
    }

    /** What programs read says the same whoever asks. */
    @Test fun theApiDoesNotSpeakTheBrowsersLanguage() {
        for (path in listOf("/api/v1/status", "/api/v1/syncs", "/health")) assertEquals(path, f.get(path).body(), f.get(path, "de").body())
    }

    /** Every sentence of the server's own is in every language, with the same arguments and the same tags. */
    @Test fun everySentenceIsInEveryLanguage() {
        fun file(folder: String) = Strings.parse(javaClass.getResourceAsStream("/connector-texts/$folder/strings.xml")!!)
        fun parts(s: String) = Regex("%\\d?\\$?[sd]").findAll(s).map { it.value }.toSortedSet() to Regex("</?[a-z]+>").findAll(s).map { it.value }.sorted().toList()
        val wrong = ArrayList<String>()
        val en = file("values")
        for (tag in Language.ALL - "en") {
            val own = file(Strings.folders(Locale.forLanguageTag(tag)).first())
            en.names.filter { it !in own.names }.mapTo(wrong) { "$tag: no $it" }
            own.names.filter { it !in en.names }.mapTo(wrong) { "$tag: $it is not in English" }
            for (name in en.names intersect own.names) if (en.has(name) && parts(en.text(name)) != parts(own.text(name))) wrong += "$tag: $name"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** A language in which every letter of a text has a hat: what has none on a page was not taken from the texts, or came from outside. */
    private fun hats() = Strings.english.changed(Locale.ITALIAN) { s ->
        Regex("%\\d?\\$?[sd]|%%|</?[a-z]+>|[A-Za-z]").replace(s) { m -> m.value.singleOrNull()?.let { c -> if (c.isUpperCase()) "\u00c2" else "\u00e2" } ?: m.value }
    }

    private fun words(html: String): List<String> {
        val page = html.replace(Regex("(?s)<(script|style|svg|pre|code|textarea)\\b.*?</\\1>"), " ").replace(Regex("(?s)<!--.*?-->|<!doctype[^>]*>"), " ")
        val said = Regex("""\s(?:title|placeholder|aria-label|alt)="([^"]*)"""").findAll(page).map { it.groupValues[1] } +
            Regex("""return confirm\('(.*?)'\)"""").findAll(page).map { it.groupValues[1] }
        val inline = page.replace(Regex("</?(?:a|b|strong|em|i|small|u|s|span)\\b[^>]*>"), "")
        return (inline.split(Regex("<[^>]*>")).asSequence() + said)
            .map { it.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim() }
            .filter { s -> Regex("[A-Za-z]{2,}").containsMatchIn(NAMES.fold(s) { all, n -> all.replace(n, "") }) }.distinct().toList()
    }

    /** Pages whole in one language: whatever is still in plain letters is a name, or a sentence nobody translated. */
    @Test fun noPageHasASentenceInEnglish() {
        Language.loaded["it"] = hats()
        f.language = "it"
        val left = LinkedHashMap<String, MutableList<String>>()
        val pages = f.pages()
        for (at in pages) for (w in words(f.get(at).body())) left.getOrPut(w) { ArrayList() } += at
        java.io.File(System.getProperty("java.io.tmpdir"), "pages-left.txt").writeText(left.entries.joinToString("\n") { (w, at) -> "${at.first()} (${at.size})\t$w" })
        assertEquals("${pages.size} pages", "", left.entries.joinToString("\n") { (w, at) -> "$w   <- ${at.first()}" })
    }

    private companion object {
        /** Names, which every language writes the same, and what the fixture made up. */
        val NAMES = listOf("Trackhop")
    }
}
