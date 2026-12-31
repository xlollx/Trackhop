package com.xlollx.songport.sync

import java.text.Normalizer
import java.util.Locale

/**
 * Text as a search compares it: "amelie" finds "Amélie", "strasse" "Straße", "isik" "Işık", and ｶﾗｵｹ, カラオケ and からおけ find
 * each other. Made one is only what a reader takes for the same letter written in another way: capitals, accents, width, the two kana, quotes
 * and dashes from a printer's case. A letter may be changed, never left out, and what makes another letter of it stays: the marks of が,
 * the breve of й, the vowels of Thai and Hindi. For looking only: nothing is saved or told apart by it (that is [Labels.fold]).
 *
 * The server's pages do the same in the browser, with these same tables (MenuFind).
 */
object SearchText {
    /** Letters and signs no normal form takes apart, each as it is typed without its key. */
    val LETTERS: Map<Char, String> = mapOf(
        'ł' to "l", 'ø' to "o", 'đ' to "d", 'ð' to "d", 'ħ' to "h", 'ŧ' to "t", 'æ' to "ae", 'œ' to "oe", 'ß' to "ss", 'þ' to "th", 'ς' to "σ",
        '\u2018' to "'", '\u2019' to "'", '\u201A' to "'", '\u201B' to "'", '\u02BC' to "'", '\u02BB' to "'", '\u2032' to "'", '`' to "'",
        '\u201C' to "\"", '\u201D' to "\"", '\u201E' to "\"", '\u201F' to "\"", '\u2033' to "\"", '«' to "\"", '»' to "\"",
        '\u2010' to "-", '\u2012' to "-", '\u2013' to "-", '\u2014' to "-", '\u2015' to "-", '\u2212' to "-",
    )

    /** What stands on a letter without making another one: accents, the points of Hebrew and of Arabic, how an emoji is drawn; and what nobody sees. */
    val MARKS: List<IntRange> = listOf(
        0x0300..0x036F, 0x0591..0x05BD, 0x05BF..0x05BF, 0x05C1..0x05C2, 0x05C4..0x05C5, 0x05C7..0x05C7, 0x064B..0x065F, 0x0670..0x0670, 0xFE00..0xFE0F,
        0x00AD..0x00AD, 0x200B..0x200F, 0x202A..0x202E, 0x2060..0x2064, 0xFEFF..0xFEFF,
    )

    /** In Cyrillic a mark makes another letter (й, ї, ў); only ё is written without its dots. */
    private fun ofCyrillic(letter: Char, mark: Char) = letter in '\u0400'..'\u052F' && !(mark == '\u0308' && (letter == 'е' || letter == 'Е'))

    fun fold(s: String): String {
        val apart = Normalizer.normalize(s, Normalizer.Form.NFKD)
        val bare = StringBuilder(apart.length)
        var letter = ' '
        for (c in apart) when {
            MARKS.none { c.code in it } -> { letter = c; bare.append(c) }
            c.code in MARKS[0] && ofCyrillic(letter, c) -> bare.append(c)
        }
        // Capitals and back: ı is I then. In no language's own way, or a Turkish phone would find another "I".
        val lower = bare.toString().uppercase(Locale.ROOT).lowercase(Locale.ROOT)
        val same = buildString(lower.length) { for (c in lower) LETTERS[c]?.let(::append) ?: append(c) }
        val out = StringBuilder(same.length)
        for (c in Normalizer.normalize(same, Normalizer.Form.NFC)) when {
            c in 'ァ'..'ヶ' || c == 'ヽ' || c == 'ヾ' -> out.append(c - KANA)
            c.isWhitespace() -> if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
            else -> out.append(c)
        }
        return out.trimEnd().toString()
    }

    /** From a letter of katakana to the same one of hiragana. */
    const val KANA = 0x60

    /** The [items] whose [text] has [query] in it, in their order; all of them for a blank one. */
    fun <T> filter(items: List<T>, query: String, text: (T) -> String): List<T> =
        fold(query).let { q -> if (q.isEmpty()) items else items.filter { q in fold(text(it)) } }
}
