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

    /** A screen that forgets AppLocale speaks the phone's language beside an app set to another. */
    @Test fun everyScreenOfTextTakesTheAppsLanguage() {
        val screens = File("src").walkTopDown().filter { it.extension == "kt" && !it.invariantSeparatorsPath.startsWith("src/test") && !it.invariantSeparatorsPath.startsWith("src/androidTest") }
            .map { it.name to it.readText() }
            .filter { (_, t) -> Regex("""class \w+ : ComponentActivity\(\)""").containsMatchIn(t) && t.contains("setContent") }.toList()
        assertTrue(screens.size >= 5)
        assertEquals(emptyList<String>(), screens.filter { (_, t) -> !t.contains("AppLocale.wrap(newBase)") }.map { it.first })
    }
}
