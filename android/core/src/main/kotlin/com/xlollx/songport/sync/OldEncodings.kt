package com.xlollx.songport.sync

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.Locale

/**
 * The encoding of a text file that is not UTF-8. Old players wrote their playlists in the encoding of
 * the computer's country, and nothing in the file says which: it is told from the characters that each
 * one would give, and from the device's language where those leave a doubt. Windows-1252 (Western
 * Europe) when nothing says otherwise.
 */
internal object OldEncodings {

    /** The encoding of [bytes], from its position to its limit (left where they are). */
    fun guess(bytes: ByteBuffer, locale: Locale = Locale.getDefault()): Charset {
        val raw = ByteArray(bytes.remaining()).also { bytes.duplicate().get(it) }
        val b = IntArray(raw.size) { raw[it].toInt() and 0xFF }
        val language = locale.language
        if (damagedUtf8(b)) return Charsets.UTF_8
        declared(raw)?.let { return it }
        japanese(b, language == "ja")?.let { return it }
        // Accents stand alone inside words of plain letters; in another writing the bytes over 127 come in long runs of their own.
        val runs = Runs(b)
        val pairs = { if (runs.length < 1.6) null else chineseOrKorean(b, locale) }
        val alphabet = { if (runs.length < 2 || runs.inWords > 0.5) null else alphabet(raw, language) }
        val own = ALPHABETS.any { language in it.languages }
        return (if (own) alphabet() ?: pairs() else pairs() ?: alphabet()) ?: latin(raw, language)
    }

    /**
     * UTF-8 with a damaged character here and there (a name cut at so many bytes, by the tool that wrote
     * the file): still UTF-8, and only those characters are lost. Text in an old encoding has a few
     * pairs of bytes that would do as UTF-8, among many more that would not.
     */
    private fun damagedUtf8(b: IntArray): Boolean {
        var whole = 0; var damaged = 0; var i = 0
        while (i < b.size) {
            val more = when (b[i]) { in 0..0x7F -> 0; in 0xC2..0xDF -> 1; in 0xE0..0xEF -> 2; in 0xF0..0xF4 -> 3; else -> -1 }
            if (more == 0) { i++; continue }
            val rest = (i + 1..i + more).takeWhile { it < b.size && b[it] in 0x80..0xBF }.size
            if (more > 0 && rest < more && i + rest + 1 == b.size) break // cut where what is looked at ends
            if (more > 0 && rest == more) { whole++; i += more + 1 } else { damaged++; i++ }
        }
        return whole >= 3 && damaged * 10 <= whole
    }

    /** What an XML file says of itself. Latin-1 is said of what is Windows-1252, which has all of it and the curly quotes too. */
    private fun declared(raw: ByteArray): Charset? =
        Regex("^\\s*<\\?xml[^>]*\\sencoding=[\"']([\\w.:-]+)").find(String(raw, 0, minOf(raw.size, 200), Charsets.ISO_8859_1))?.groupValues?.get(1)?.lowercase()
            ?.takeUnless { it == "utf-8" || it.startsWith("utf-16") }?.let { if (it == "iso-8859-1" || it == "us-ascii" || it == "latin1") "windows-1252" else it }?.let(::supported)

    /** The runs of bytes over 127: how long they are on average, and the share of them that touch a plain letter. */
    private class Runs(b: IntArray) {
        val length: Double
        val inWords: Double
        init {
            var high = 0; var runs = 0; var touching = 0; var i = 0
            fun letter(at: Int) = at in b.indices && b[at].toChar().let { it in 'a'..'z' || it in 'A'..'Z' }
            while (i < b.size) {
                if (b[i] < 0x80) { i++; continue }
                val from = i
                while (i < b.size && b[i] >= 0x80) i++
                high += i - from; runs++
                if (letter(from - 1) || letter(i)) touching++
            }
            length = if (runs == 0) 0.0 else high.toDouble() / runs
            inWords = if (runs == 0) 0.0 else touching.toDouble() / runs
        }
    }

    // ------------------------------------------------------------------ two bytes for a character

    private enum class Kind { EVERYDAY, KANA, SIGN, OTHER, ONE_BYTE }

    /** What the characters are in one of these readings. */
    private class Read(val everyday: Int, val kana: Int, val other: Int) {
        val told = everyday + kana + other
        val share = if (told == 0) 0.0 else (everyday + kana).toDouble() / told
        /** A song or two: too few characters to tell some of them apart, and the device's language settles it. */
        val few = told < 12
    }

    /** [b] read two bytes at a time: null when [kind] finds a character that cannot be. A last one cut in half is not looked at. */
    private inline fun read(b: IntArray, kind: (Int, Int) -> Kind?): Read? {
        val seen = IntArray(Kind.entries.size)
        var i = 0
        while (i < b.size) {
            if (b[i] < 0x80) { i++; continue }
            if (i + 1 >= b.size) break
            val k = kind(b[i], b[i + 1]) ?: return null
            seen[k.ordinal]++
            i += if (k == Kind.ONE_BYTE) 1 else 2
        }
        return Read(seen[Kind.EVERYDAY.ordinal], seen[Kind.KANA.ordinal], seen[Kind.OTHER.ordinal])
    }

    /** Japanese has syllables of its own among the characters: without them it is not told from the others. */
    private fun japanese(b: IntArray, own: Boolean): Charset? {
        fun Read?.good() = this?.takeIf { it.told >= 2 && it.share >= 0.85 && (own && it.few || it.kana >= 2 && it.kana * 10 >= it.told) }?.share ?: 0.0
        val sjis = read(b) { l, t ->
            when {
                l in 0xA1..0xDF -> Kind.ONE_BYTE // the half-width syllables
                l == 0x80 || l == 0xA0 || l > 0xFC || t !in 0x40..0xFC || t == 0x7F -> null
                l == 0x81 -> Kind.SIGN
                l == 0x82 && t in 0x9F..0xF1 || l == 0x83 && t <= 0x96 -> Kind.KANA
                l in 0x88..0x97 -> Kind.EVERYDAY
                else -> Kind.OTHER
            }
        }.good()
        // The first of these syllables sit where a Korean "ㅋㅋㅋ" does: some that cannot be one are asked for.
        var sure = false
        val euc = read(b) { l, t ->
            if (l == 0xA5 || l == 0xA4 && t > 0xD3) sure = true
            when {
                l < 0xA1 || t !in 0xA1..0xFE -> null
                l <= 0xA3 -> Kind.SIGN
                l <= 0xA5 -> Kind.KANA
                l in 0xB0..0xCF -> Kind.EVERYDAY
                else -> Kind.OTHER
            }
        }.takeIf { sure || own && it?.few == true }.good()
        return if (sjis == 0.0 && euc == 0.0) null else if (sjis >= euc) supported("windows-31j", "Shift_JIS") else supported("EUC-JP")
    }

    /** Korean, and Chinese in its two encodings: the everyday characters of each have first bytes of their own. */
    private fun chineseOrKorean(b: IntArray, locale: Locale): Charset? {
        fun trail(t: Int) = t in 0x40..0xFE && t != 0x7F
        // One or two characters are now and then a Spanish "¿É".
        fun Read?.good(least: Double, own: Boolean) = this?.takeIf { it.told >= (if (own) 1 else 3) && it.share >= least }?.let { it.share + if (own) 0.1 else 0.0 } ?: 0.0
        val hant = locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")
        val korean = read(b) { l, t -> if (l < 0x81 || !trail(t)) null else if (l in 0xA1..0xA4) Kind.SIGN else if (l in 0xB0..0xC8 && t >= 0xA1) Kind.EVERYDAY else Kind.OTHER }
            ?.takeUnless { it.few && locale.language == "zh" }.good(0.9, locale.language == "ko")
        val simplified = read(b) { l, t -> if (l < 0x81 || !trail(t)) null else if (l in 0xA1..0xA3) Kind.SIGN else if (l in 0xB0..0xD7 && t >= 0xA1) Kind.EVERYDAY else Kind.OTHER }
            .good(0.85, locale.language == "zh" && !hant)
        val traditional = read(b) { l, t -> if (l < 0xA1 || !trail(t) || t in 0x80..0xA0) null else if (l <= 0xA3) Kind.SIGN else if (l <= 0xC6) Kind.EVERYDAY else Kind.OTHER }
            .good(0.85, locale.language == "zh" && hant)
        return when {
            korean > 0 -> supported("windows-949", "x-windows-949", "EUC-KR")
            simplified == 0.0 && traditional == 0.0 -> null
            simplified >= traditional -> supported("GB18030", "GBK")
            else -> supported("Big5")
        }
    }

    // ------------------------------------------------------------------ another alphabet, a byte for a letter

    /** An alphabet's encodings, the languages written in it, and its letters from the most used to the least. */
    private class Alphabet(val charsets: List<String>, val languages: Set<String>, letters: String) {
        val weight: Map<Char, Double> = letters.mapIndexed { i, c -> c to 1.0 - i.toDouble() / letters.length }.toMap()
    }

    private val ALPHABETS = listOf(
        Alphabet(listOf("windows-1251", "KOI8-R"), setOf("ru", "uk", "be", "bg", "sr", "mk", "kk"), "оеаинтсрвлкімдпуяыьгзбчйхжшюцщїєэфъґёўјљњћђџ"),
        Alphabet(listOf("windows-1253"), setOf("el"), "αοιετσνηυρπκμλςωγδχθάίόέφβήξύζψώϊϋ"),
        Alphabet(listOf("windows-1255"), setOf("he", "iw", "yi"), "יוהלאתרמבשנקדכחעפגטזסצםןךףץ"),
        Alphabet(listOf("windows-1256"), setOf("ar", "fa", "ur"), "اليمونرتبةعدسفهكقحجطشصخذزضغظثأإآىئءؤچپگژ"),
        Alphabet(listOf("TIS-620"), setOf("th"), "านรอกเงม่ยลว้ดทสัตะิีปบคหุแจพชขใไูโผืธศซภถฟณฮำ็ึญฐ์"),
    )

    private fun alphabet(raw: ByteArray, language: String): Charset? =
        ALPHABETS.flatMap { a -> a.charsets.mapNotNull(::supported).map { a to it } }
            .map { (a, c) -> c to fit(String(raw, c), a) + if (language in a.languages) 0.1 else 0.0 }
            .maxByOrNull { it.second }?.takeIf { it.second > 0.45 }?.first

    /** How much [text] looks written in [a]: its letters weighed by how used they are, against what is no letter of it and the capitals in the middle of a word (what one Russian encoding read as the other gives). */
    private fun fit(text: String, a: Alphabet): Double {
        var sum = 0.0; var n = 0; var before = ' '
        for (c in text) {
            // Words all in capitals are rarer than Hebrew, which is what one Russian encoding makes of it.
            val used = (a.weight[c.lowercaseChar()] ?: -1.0) * if (c.isUpperCase()) 0.75 else 1.0
            if (c.code >= 0x80) { n++; sum += used - if (c.isUpperCase() && before.isLowerCase()) 1.0 else 0.0 }
            before = c
        }
        return if (n < 4) 0.0 else sum / n
    }

    // ------------------------------------------------------------------ Latin letters

    /** The neighbours of Windows-1252, whose accents only the device's language tells apart. */
    private val NEIGHBOURS = mapOf(
        "windows-1250" to setOf("pl", "cs", "sk", "hu", "ro", "hr", "sl", "bs", "sq"),
        "windows-1254" to setOf("tr", "az"),
        "windows-1257" to setOf("lt", "lv", "et"),
    )

    /** What Windows-1252 makes of the Polish "ł", "ą" and "ż": signs that no word has inside. */
    private val POLISH = Regex("\\p{L}[¹³¿][\\p{L}¹³¿]|\\p{L}[¹³]\\b|\\b£\\p{L}")

    private fun latin(raw: ByteArray, language: String): Charset {
        val western = supported("windows-1252") ?: Charsets.ISO_8859_1
        val near = NEIGHBOURS.entries.firstOrNull { language in it.value }?.key ?: "windows-1250".takeIf { POLISH.findAll(String(raw, western)).take(2).count() == 2 }
        return near?.let(::supported) ?: western
    }

    /** The first of [names] that this device can read. */
    private fun supported(vararg names: String): Charset? = names.firstOrNull { runCatching { Charset.isSupported(it) }.getOrDefault(false) }?.let { Charset.forName(it) }
    private fun supported(name: String): Charset? = supported(*arrayOf(name))
}
