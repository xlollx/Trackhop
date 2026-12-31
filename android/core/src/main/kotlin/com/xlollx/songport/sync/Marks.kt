package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import java.text.Normalizer

/**
 * The marks that stand on a letter (Unicode's Mn and Mc). On a Latin, Greek or Cyrillic one they go when two names are
 * compared: "Café" is "Cafe". In Thai, Hindi and the scripts like them they are the vowels and tones of the word, in kana they make
 * another letter ("か" is not "が"): there they stay ([strip]). Until 2.6.0 every one went ([stripAll]), and two songs could be one.
 *
 * The old reading is still what a song is *kept* by: the ids that shared groups and saved lists are written with
 * ([Matcher.keptTitle], [Matcher.keptArtist]), which other versions read too, and what says that a song on a playlist is the source's
 * ([old]), so that nothing leaves a playlist, or comes twice, because the reading changed.
 */
object Marks {
    private val ALL = Regex("""\p{Mn}+""")
    private const val TATWEEL = '\u0640'
    private const val ALEF = '\u0627'

    /** Marks left out wherever they stand: accents, the points of Hebrew and the short vowels of Arabic (few write them), how a sign is drawn. */
    private fun goes(c: Int): Boolean = c in 0x0300..0x036F || c in 0x0483..0x0487 || c in 0x0591..0x05C7 || c in 0x0610..0x061A || c in 0x064B..0x065F || c == 0x0670 ||
        c in 0x06D6..0x06ED || c in 0x08CA..0x08FF || c in 0x180B..0x180F || c in 0x1AB0..0x1AFF || c in 0x1DC0..0x1DFF || c in 0x20D0..0x20FF || c in 0x302A..0x302F ||
        c in 0xFE00..0xFE0F || c in 0xFE20..0xFE2F || c in 0xE0100..0xE01EF

    /** A hamza or madda: with alef many leave it out ("أنت", "انت"), on another letter it is part of the word ("سؤال"). */
    private fun hamza(c: Int) = c in 0x0653..0x0655

    /** In Hindi the dot under a letter is often left out ("ज़िंदगी", "जिंदगी"); under these two it makes another one ("सड़क"). */
    private fun dot(c: Int, letter: Char) = c == 0x093C && letter != '\u0921' && letter != '\u0922'

    /** Whether [c] is a mark, which a word of a title may have among its letters. */
    fun isMark(c: Char): Boolean = Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

    /** [s] without the marks that make no other letter; the others put together with theirs again, one way of writing for all. */
    fun strip(s: String): String {
        val apart = Normalizer.normalize(s, Normalizer.Form.NFD)
        val out = StringBuilder(apart.length)
        // The last letter's place in [out], and whether a mark stayed on it.
        var letter = 0
        var kept = false
        fun close() {
            if (kept) { val whole = Normalizer.normalize(out.substring(letter), Normalizer.Form.NFC); out.setLength(letter); out.append(whole) }
            kept = false; letter = out.length
        }
        var i = 0
        while (i < apart.length) {
            val c = apart.codePointAt(i)
            i += Character.charCount(c)
            val type = Character.getType(c)
            when {
                c == TATWEEL.code -> {}
                type != Character.NON_SPACING_MARK.toInt() && type != Character.COMBINING_SPACING_MARK.toInt() -> { close(); out.appendCodePoint(c) }
                hamza(c) && letter < out.length && out[letter] != ALEF -> { out.appendCodePoint(c); kept = true }
                type == Character.NON_SPACING_MARK.toInt() && (goes(c) || dot(c, if (letter < out.length) out[letter] else ' ')) -> {}
                // "माँ" and "मां": one nasal, written either way.
                c == 0x0901 -> { out.append('\u0902'); kept = true }
                else -> { out.appendCodePoint(c); kept = true }
            }
        }
        close()
        return out.toString()
    }

    /** [s] without any mark, as every version before 2.6.0 read it. */
    fun stripAll(s: String): String = ALL.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")

    /** Two names folded for comparing that only such marks tell apart: two words, not two spellings of one. */
    fun apart(x: String, y: String): Boolean = x != y && (x.any(::isMark) || y.any(::isMark) || x.any { it.code in 0x3040..0x30FF }) && was(x) == was(y)

    /** [s] as names were compared before 2.6.0: a spacing mark parted a word in two. */
    private fun was(s: String): String = stripAll(s).map { if (isMark(it)) ' ' else it }.joinToString("")

    /** Whether the two readings of [s] differ; only letters after the Hebrew ones have such marks, Chinese and Korean ones none. */
    private fun differs(s: String): Boolean = s.any { it.code >= 0x0600 && it.code !in 0x3400..0x9FFF && it.code !in 0xAC00..0xD7A3 } && strip(s) != was(s)

    /** [t] with its names as they were read before 2.6.0; [t] itself where that is the same. */
    fun old(t: Track): Track =
        if (!differs(t.title) && !differs(t.album) && !differs(t.albumArtist) && t.artists.none(::differs)) t
        else t.copy(title = was(t.title), album = was(t.album), albumArtist = was(t.albumArtist), artists = t.artists.map(::was))
}
