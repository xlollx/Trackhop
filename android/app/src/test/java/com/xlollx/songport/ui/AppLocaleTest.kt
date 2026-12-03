package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** The language the system holds for the app, as the entry of the Settings list that shows chosen. */
class AppLocaleTest {
    @Test fun brazilianPortugueseIsItsOwnEntry() {
        // Android 13+ gives back "pt-BR": its language alone ("pt") matched no entry, so none looked chosen.
        assertEquals("pt-BR", AppLocale.choice(Locale.forLanguageTag("pt-BR")))
        assertEquals("pt-BR", AppLocale.choice(Locale.forLanguageTag("pt-br")))
    }

    @Test fun aRegionTheListHasNotFallsBackToTheLanguage() {
        assertEquals("zh", AppLocale.choice(Locale.forLanguageTag("zh-CN")))
        assertEquals("de", AppLocale.choice(Locale.forLanguageTag("de-AT")))
        assertEquals("it", AppLocale.choice(Locale.forLanguageTag("it")))
        // Set from the system's settings, not offered here: as before, its language.
        assertEquals("pt", AppLocale.choice(Locale.forLanguageTag("pt-PT")))
    }
}
