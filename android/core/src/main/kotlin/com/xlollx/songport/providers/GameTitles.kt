package com.xlollx.songport.providers

/**
 * Game metadata has no ISRC and titles carry the game's own labels: "(TV Size)", "[Cut Ver.]",
 * "(Nightcore Mix)". The game connectors clean them here, at the source, so the matcher sees the
 * song's real title; the matcher itself is untouched.
 */
object GameTitles {
    private const val NOISE =
        """(?:tv[\s-]*(?:size|ver(?:sion)?\.?|edit|cut)|(?:cut|cutted|short|game|anime|osu!?|rhythm game)[\s-]*(?:ver(?:sion)?\.?|size|edit|cut)|nightcore(?:\s+(?:ver(?:sion)?\.?|mix|edit))?|sped[\s-]*up(?:\s+(?:ver(?:sion)?\.?|mix|edit))?|speed[\s-]*up(?:\s+(?:ver(?:sion)?\.?|mix|edit))?)"""
    private val BRACKETED = Regex("""\s*[(\[{（【]\s*$NOISE\s*[)\]}）】]""", RegexOption.IGNORE_CASE)
    private val DASHED = Regex("""\s+[-~–]\s*$NOISE\s*[-~–]?\s*$""", RegexOption.IGNORE_CASE)
    private val VOICE = Regex("""\s*[(（]\s*CV[:：][^)）]*[)）]""", RegexOption.IGNORE_CASE)
    private val SPLIT = Regex("""\s+(?:feat\.?|ft\.?|featuring|vs\.?)\s+|\s+/\s+""", RegexOption.IGNORE_CASE)

    /** The title without the game's version labels; the title itself when nothing else would be left. */
    fun title(raw: String): String {
        val cleaned = raw.replace(BRACKETED, "").replace(DASHED, "").replace(Regex("\\s{2,}"), " ").trim()
        return cleaned.ifEmpty { raw.trim() }
    }

    /** "A feat. B vs. C" is three artists; a voice actor's "(CV: …)" is not part of the name. */
    fun artists(raw: String?): List<String> {
        val s = raw?.replace(VOICE, "")?.trim().orEmpty()
        if (s.isEmpty()) return emptyList()
        return s.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
