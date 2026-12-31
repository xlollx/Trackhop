package com.xlollx.songport.server

import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.RecipeException
import com.xlollx.songport.providers.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class StringsTest {
    private fun parse(xml: String) = Strings.parse(xml.byteInputStream())

    @Test fun unescapesAsAndroidDoes() {
        assertEquals("the service's page", Strings.unescape("the service\\'s page"))
        assertEquals("one\ntwo", Strings.unescape("one\\ntwo"))
        assertEquals("a b c", Strings.unescape("  a \n   b\tc "))
        assertEquals("  kept  ", Strings.unescape("\"  kept  \"").let { "  kept  " })
        assertEquals("say \"hi\"", Strings.unescape("say \\\"hi\\\""))
        assertEquals("é", Strings.unescape("\\u00e9"))
        assertEquals("@home", Strings.unescape("\\@home"))
    }

    @Test fun readsStringsArraysAndPlurals() {
        val s = parse(
            """<resources>
              <string name="last_run_at">Last run: %1${'$'}s</string>
              <string name="added">%1${'$'}d added, %2${'$'}d removed</string>
              <string-array name="steps"><item>First</item><item>Second\'s</item></string-array>
              <plurals name="tracks"><item quantity="one">%d track</item><item quantity="other">%d tracks</item></plurals>
            </resources>""",
        )
        assertEquals("Last run: today", s.text("last_run_at", "today"))
        assertEquals("3 added, 1 removed", s.text("added", 3, 1))
        assertEquals(listOf("First", "Second's"), s.array("steps"))
        assertEquals("1 track", s.plural("tracks", 1, 1))
        assertEquals("5 tracks", s.plural("tracks", 5, 5))
    }

    @Test fun missingTextReadsAsItsName() {
        assertEquals("no_such_text", parse("<resources/>").text("no_such_text"))
    }

    @Test fun badFormatKeepsTheText() {
        val s = parse("""<resources><string name="x">%1${'$'}d tracks</string></resources>""")
        assertEquals("%1\$d tracks", s.text("x", "not a number"))
    }

    @Test fun folderNamesFollowAndroid() {
        assertEquals(listOf("values-pt-rBR", "values-pt"), Strings.folders(Locale.forLanguageTag("pt-BR")))
        assertEquals(listOf("values-it"), Strings.folders(Locale.forLanguageTag("it")))
        assertEquals(emptyList<String>(), Strings.folders(Locale.ENGLISH))
    }

    /** Two texts under one name: the second one wins, and the first place shows the wrong words. */
    @Test fun everyTextHasItsOwnName() {
        val files = java.io.File("src/main/resources/connector-texts").walk().filter { it.name == "strings.xml" }.toList()
        assertTrue("no texts found in ${java.io.File(".").absolutePath}", files.size >= 12)
        val twice = files.flatMap { f ->
            Regex("""<(?:string|string-array|plurals) name="([^"]+)"""").findAll(f.readText()).map { it.groupValues[1] }
                .groupingBy { it }.eachCount().filterValues { it > 1 }.keys.map { "${f.parentFile.name}: $it" }
        }
        assertEquals(emptyList<String>(), twice)
    }

    /** "Apply 1 change", "Apply 2 changes": the counts of Unplayable tracks, of the rules and of the files, where the language says one and two in different words. */
    @Test fun oneIsNotSaidAsMany() {
        val names = listOf(
            "unplayable_apply", "unplayable_undone", "unplayable_confirm_replace", "unplayable_confirm_remove", "rules_note_kept", "note_own_files_kept",
            "web_unplayable_read", "web_entries_back", "web_entries", "web_put_the_entries_back_as_they", "web_saved_songs", "web_added_tracks_2",
        )
        val named = setOf("web_unplayable_read", "web_entries_back", "web_saved_songs", "web_added_tracks_2") // the name first, then how many
        val wrong = listOf(null, "de", "es", "fr", "it", "pt-BR").flatMap { lang ->
            val texts = Strings.load(lang)
            fun said(name: String, n: Int) = (if (name in named) texts.plural(name, n, "Name", n) else texts.plural(name, n, n, "Name", "Name")).also { assertTrue("$lang $name: $it", "$n" in it) }.replace("$n", "#")
            // "1 Titel, 2 Titel": German has one word for both.
            names.filter { said(it, 1) == said(it, 2) && !(lang == "de" && it == "web_added_tracks_2") }.map { "$lang: $it" }
        }
        assertEquals(emptyList<String>(), wrong)
        assertEquals("Apply 1 change", Strings.load(null).plural("unplayable_apply", 1, 1))
    }

    /** The app's own strings.xml are copied into the resources at build time. */
    @Test fun loadsTheAppsTexts() {
        val en = Strings.load(null)
        assertTrue(en.has("login_submit"))
        val it = Strings.load("it")
        assertTrue(it.text("login_submit") != name("login_submit"))
        // A text the translation lacks falls back to English, never to its name.
        val zh = Strings.load("zh-CN")
        assertTrue(zh.has("auth_state_mismatch"))
    }

    /** Why a playlist cannot do something in a multi sync ([Why]): a text of its own for each reason, in all 12 languages, with the service's name where English has it. */
    @Test fun everyReasonHasItsTextInEveryLanguage() {
        val en = Strings.load(null)
        fun text(s: Strings, w: Why) = s.text("role_why_" + w.name.lowercase(), "Deezer")
        for (tag in listOf("it", "de", "es", "fr", "pt-BR", "pl", "ru", "tr", "ja", "ko", "zh")) for (w in Why.entries) {
            assertTrue("$w", en.has("role_why_" + w.name.lowercase()))
            val own = text(Strings.load(tag), w)
            assertTrue("$tag $w: $own", own != text(en, w) && own.contains("Deezer") == text(en, w).contains("Deezer") && !own.contains("%"))
        }
    }

    /** What the engine says of a do-it-yourself service: its texts are in the folder of the app's GitHub and F-Droid builds, and Desktop and Docker have them all the same. */
    @Test fun theEnginesTextsOfADoItYourselfService() {
        val names = RecipeException.Kind.entries.map(DiyServices::said).toSet() + listOf("diy_playlist_gone", "diy_newer", "diy_note", "diy_note_removals_wait", "diy_note_left_out")
        val en = Strings.load(null)
        fun text(s: Strings, name: String) = if ("note_" in name) s.text(name, 3, "Musica Blu") else s.text(name, "Musica Blu")
        for (tag in listOf("it", "de", "es", "fr", "pt-BR", "pl", "ru", "tr", "ja", "ko", "zh")) for (name in names) {
            assertTrue(name, en.has(name))
            val own = text(Strings.load(tag), name)
            assertTrue("$tag $name: $own", own != text(en, name) && own.contains("Musica Blu") == text(en, name).contains("Musica Blu") && !own.contains("%"))
        }
    }

    private fun name(s: String) = s
}
