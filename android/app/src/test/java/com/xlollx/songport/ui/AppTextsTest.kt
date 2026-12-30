package com.xlollx.songport.ui

import com.xlollx.songport.ui.hopback.wheelDigit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the app writes follows the language chosen in it: its digits, its plurals and every screen of its own. */
class AppTextsTest {
    @Test fun theWheelsReadEveryScriptsDigits() {
        for (years in listOf("123", "١٢٣", "۱۲۳", "१२३")) assertEquals(years, listOf(1, 2, 3), years.map { wheelDigit(it) })
    }

    /** Polish and Russian say 2, 5 and 22 each their own way: "other" alone is the fractions' form there. */
    @Test fun polishAndRussianPluralsHaveFewAndMany() {
        val plurals = Regex("""<plurals name="(\w+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
        for (file in listOf("main", "storeCommon").flatMap { set -> listOf("pl", "ru").map { File("src/$set/res/values-$it/strings.xml") } }) {
            val short = plurals.findAll(file.readText())
                .filter { m -> listOf("one", "few", "many", "other").any { !m.groupValues[2].contains("quantity=\"$it\"") } }
                .map { it.groupValues[1] }.toList()
            assertEquals(file.path, emptyList<String>(), short)
        }
    }

    /** A text that asks for another value than the English one, or in another form, closes the app in that language alone. */
    @Test fun everyLanguageTakesTheSameValues() {
        val text = Regex("""<string name="(\w+)"[^>]*>(.*?)</string>|<plurals name="(\w+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
        val item = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
        val value = Regex("""%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([a-zA-Z%])""")
        /** Each value's place and kind; a % that is none of them is "?" (only in a text that takes values: the others are not formatted). */
        fun values(t: String): Set<String> {
            var next = 0
            val found = value.findAll(t).filter { it.groupValues[2] != "%" }.map { m -> (m.groupValues[1].ifEmpty { "${++next}" }) + m.groupValues[2] }.toSet()
            return if (found.isNotEmpty() && '%' in value.replace(t, "")) found + "?" else found
        }
        /** Name, or name and quantity, to the values it takes. */
        fun read(file: File): Map<String, Set<String>> = text.findAll(file.readText()).flatMap { m ->
            if (m.groupValues[1].isNotEmpty()) sequenceOf(m.groupValues[1] to values(m.groupValues[2]))
            else item.findAll(m.groupValues[4]).map { "${m.groupValues[3]}:${it.groupValues[1]}" to values(it.groupValues[2]) }
        }.toMap()
        val folders = File("src").listFiles()!!.map { File(it, "res") }.filter { File(it, "values/strings.xml").isFile }
        assertTrue(folders.size >= 3)
        var languages = 0
        for (res in folders) {
            val english = read(File(res, "values/strings.xml"))
            for (file in res.listFiles()!!.filter { it.name.startsWith("values-") }.map { File(it, "strings.xml") }.filter { it.isFile }) {
                languages++
                val wrong = read(file).mapNotNull { (name, takes) ->
                    val same = english[if (':' in name) name.substringBefore(':') + ":other" else name] ?: return@mapNotNull null
                    // "One playlist" may leave its number out; nothing may ask for more than it is given.
                    if (takes == same || (name.endsWith(":one") && same.containsAll(takes))) null else "$name takes $takes, not $same"
                }
                assertEquals(file.path, emptyList<String>(), wrong)
            }
        }
        assertTrue(languages >= 11)
    }

    /** A screen that forgets AppLocale speaks the phone's language beside an app set to another. */
    @Test fun everyScreenOfTextTakesTheAppsLanguage() {
        val screens = File("src").walkTopDown().filter { it.extension == "kt" && !it.invariantSeparatorsPath.startsWith("src/test") && !it.invariantSeparatorsPath.startsWith("src/androidTest") }
            .map { it.name to it.readText() }
            .filter { (_, t) -> Regex("""class \w+ : ComponentActivity\(\)""").containsMatchIn(t) && t.contains("setContent") }.toList()
        assertTrue(screens.size >= 5)
        assertEquals(emptyList<String>(), screens.filter { (_, t) -> !t.contains("AppLocale.wrap(newBase)") }.map { it.first })
    }
}
