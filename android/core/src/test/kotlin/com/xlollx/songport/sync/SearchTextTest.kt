package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer
import java.util.Locale

class SearchTextTest {
    private fun finds(query: String, name: String) = SearchText.filter(listOf(name), query) { it }.isNotEmpty()

    /** What is typed, and the name it finds; the other way round too. In the languages of the app, and some others. */
    @Test fun oneLetterWrittenInTwoWays() {
        for ((typed, name) in listOf(
            "amelie" to "Amélie (2001)", "AMÉLIE" to "Amélie", "Am\u0065\u0301lie" to "Am\u00e9lie", "canzoni perche" to "Canzoni perché", "ano novo" to "Año Novo", "coracao" to "CORAÇÃO",
            "strasse" to "Straße", "STRAẞE" to "strasse", "straße" to "Die STRASSE", "uber" to "Über Nacht",
            "zolty" to "Żółty", "lodz" to "ŁÓDŹ", "smorrebrod" to "Smørrebrød", "aegir" to "Ægir", "oeuvre" to "Œuvre", "dordevic" to "Đorđević", "thor" to "Þór",
            "isik" to "Işık", "IŞIK" to "ışık", "istanbul" to "İSTANBUL", "İstanbul" to "istanbul", "ISTANBUL" to "İstanbul",
            "елка" to "Ёлка", "ЁЛКА" to "елка",
            "カラオケ" to "ｶﾗｵｹ", "からおけ" to "カラオケ", "ガンダム" to "ｶﾞﾝﾀﾞﾑ", "ぱーてぃー" to "パーティー", "ＪＡＺＺ" to "Jazz", "jazz" to "ＪＡＺＺ 2026", "ゔぁいおりん" to "ヴァイオリン",
            "한국 가요" to "\u1112\u1161\u11ab\u1100\u116e\u11a8 가요", "音楽" to "私の音楽", "ｱ" to "あ",
            "ωμεγα" to "Ωμέγα", "ΟΔΟΣ" to "οδός", "οδοσ" to "Οδός", "nguyen" to "Nguyễn", "احمد" to "أَحْمَد", "שלום" to "שָׁלוֹם",
            "don't stop" to "Don’t Stop", "don’t" to "Don't", "rock-and-roll" to "Rock‐and‑Roll", "2010-2020" to "2010–2020", "\"heroes\"" to "“Heroes”", "fi" to "ﬁesta", "star  wars" to "Star\u00a0Wars",
        )) {
            assertTrue("$typed finds $name", finds(typed, name))
            assertEquals("in capitals too", SearchText.fold(name), SearchText.fold(name.uppercase(Locale.ROOT)))
        }
    }

    /** Two letters that only look alike, and what turns one into another, stay as they are. */
    @Test fun anotherLetterIsAnotherLetter() {
        for ((typed, name) in listOf(
            "か" to "が", "ハ" to "パ", "маи" to "май", "ї" to "і", "у" to "ў", "ขี" to "ข", "कि" to "क", "かき" to "かぎ", "a" to "а", "音" to "楽", "가" to "나", "ツ" to "ﾁ",
        )) assertFalse("$typed does not find $name", finds(typed, name))
        assertTrue(finds("กี่", "กี่ครั้ง") && finds("हिन्दी", "हिन्दी गाने") && finds("май", "МАЙ 2026") && finds("їжак", "Їжак"))
    }

    /** A letter is changed, never left out: whatever is typed looks for something. */
    @Test fun noLetterIsLost() {
        val letters = (1..0x1FFFF).filter { Character.isLetterOrDigit(it) }.map { String(Character.toChars(it)) }
        // Not the few "letters" that are an accent standing alone.
        val lost = letters.filter { SearchText.fold(it).isEmpty() && !Normalizer.normalize(it, Normalizer.Form.NFKD).startsWith(" ") }.map { it.codePointAt(0) }
        assertEquals(emptyList<String>(), lost.map { "U+%04X".format(it) })
        // In a word each keeps its place.
        for (word in listOf("Привіт", "กรุงเทพ", "नमस्ते", "日本語", "안녕하세요", "Ελλάδα", "ελληνικά", "Türkçe", "emoji 🎧 mix")) assertTrue(word, SearchText.fold(word).length >= word.length)
    }

    @Test fun blankFindsAll() {
        assertEquals(listOf("a", "b"), SearchText.filter(listOf("a", "b"), "  \u3000") { it })
        assertEquals(listOf("Été 1", "Été 2"), SearchText.filter(listOf("Été 1", "x", "Été 2"), "ete") { it })
    }

    /** The language of the device does not count: a Turkish phone lowers I to ı. */
    @Test fun theSameOnEveryDevice() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertTrue(finds("iron", "IRON MAIDEN") && finds("IRON", "iron maiden") && finds("isik", "IŞIK"))
        } finally { Locale.setDefault(before) }
    }
}
