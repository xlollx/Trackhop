package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * Whether a song says it is a Christmas one: by its title, its album or its genre, in the languages of the app
 * and a few more. No service says it for us, so a carol whose title, album and genre tell nothing is not found:
 * the page says what it goes by. For lists the user makes and for Hopback; never for matching.
 */
object Christmas {
    /** A word that begins so ("Christmassy", "Weihnachtslied", "рождественская"). */
    private val BEGINS = listOf(
        "christmas", "xmas", "weihnacht", "navidad", "navideñ", "villancico", "рождеств", "kerstmis", "kerstlied", "kerstfeest", "kerstnacht", "kerstmuziek", "kersthit", "świąteczn", "kolęd", "karácsony", "vánoč", "vánoc", "julsång", "julelåt", "jultomt",
    )
    /** A whole word, or words one after the other. */
    private val WORDS = listOf(
        "x mas", "natale", "natalizia", "natalizie", "natalizi", "noël", "noëls", "joyeux noel", "petit papa noel", "père noel", "vive le vent", "feliz natal", "é natal", "de natal", "do natal", "no natal", "natalina", "natalinas",
        "boże narodzenie", "bożego narodzenia", "god jul", "noel şarkıları", "kerst",
        "santa claus", "santa baby", "saint nicholas", "jingle bell", "jingle bells", "silent night", "stille nacht", "astro del ciel", "noche de paz", "douce nuit", "o holy night", "minuit chrétiens",
        "o tannenbaum", "let it snow", "winter wonderland", "sleigh ride", "frosty the snowman", "rudolph the red", "little drummer boy", "deck the halls", "deck the hall", "mistletoe",
        "tu scendi dalle stelle", "bianco natale", "adeste fideles", "o come all ye faithful", "hark the herald", "we three kings", "away in a manger", "carol of the bells",
    )
    /** Written without spaces between the words: anywhere in the text. */
    private val WITHIN = listOf("クリスマス", "크리스마스", "圣诞", "聖誕")
    /** The genre a store gives them ("Holiday" is Apple's); "Holiday" in a title is only a holiday. */
    private val GENRES = setOf("holiday", "holidays", "holiday music", "carols")

    private val BEGIN = Regex("(?<![\\p{L}\\p{N}])(?:" + BEGINS.joinToString("|", transform = Regex::escape) + ")")
    private val WORD = Regex("(?<![\\p{L}\\p{N}])(?:" + WORDS.joinToString("|", transform = Regex::escape) + ")(?![\\p{L}\\p{N}])")
    /** Without its dots it is a man's name too: only where the text ends with it ("The First Noel"), never "Noel Gallagher". */
    private val PLAIN_NOEL = Regex("(?<![\\p{L}\\p{N}])(?:first|joyeux|un|le|de|mon|ce) noel$")
    private val SPACE = Regex("[\\s\\p{Pd}_.,'’!?&/()\\[\\]\"]+")

    /** [text] (a title, an album, a genre) names Christmas. */
    fun named(text: String): Boolean {
        if (text.isBlank()) return false
        val s = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT).replace(SPACE, " ").trim()
        return BEGIN.containsMatchIn(s) || WORD.containsMatchIn(s) || PLAIN_NOEL.containsMatchIn(s) || WITHIN.any { it in s }
    }

    fun about(t: Track): Boolean = named(t.title) || named(t.album) || named(t.genre) ||
        t.genre.split(';', ',', '/').any { it.trim().lowercase(java.util.Locale.ROOT) in GENRES }
}
