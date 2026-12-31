package com.xlollx.songport.sync

import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Matcher.Norm
import kotlin.math.abs
import kotlin.math.max

/**
 * What the weighed score ([Matcher.weigh]) cannot tell, because it is one number made by multiplying:
 *
 * - **caps**: another version said by a word of the subtitle, another piece, another act. However
 *   alike the rest, they are never sure: refused, or taken and asked about;
 * - **lifts**: five things say whether two tracks are one song (title, artist, album, length, and the
 *   place on the album where both sides give it). When one of them disagrees, the others agree and
 *   nothing says "another version", it is the song. A title is forgiven one word, and only by all the
 *   other four. Editions number their songs each their own way: another place says nothing by itself.
 *
 * The same file, ISRC or MusicBrainz recording stays above all of it.
 */
object MatchRules {
    /** Two lengths of one recording, as [Matcher.durationFactor] has it. */
    private const val LENGTH_AGREES_MS = 2_500L

    /** Which rule had the last word on a pair. */
    enum class Rule {
        /** The candidate is another version of the wanted song ("(Extended Version)"): offered, never taken. */
        OTHER_VERSION,
        /** The wanted song is a version the candidate is not ("Title: Some Edition" and the plain title): asked about. */
        PLAIN_SONG,
        /** A number only one title has ("Song 2" for "Song"): another piece, never taken. */
        OTHER_PIECE,
        /** Other words only one title has, and the artist or the length does not agree: asked about. */
        MORE_WORDS,
        /** Plainly another act: never taken, or asked about when title, album and length agree. */
        OTHER_ARTIST,
        /** A word of the title is another word, and the place on the album does not say it is the same song: asked about. */
        OTHER_WORD,
        /** Title, album and length agree: the artist written another way, "Various Artists", or the album's own artist, is forgiven. */
        ARTIST_FORGIVEN,
        /** Title, artist and album are the same on a personal server, and the album holds one track of that title: the length is forgiven. */
        LENGTH_FORGIVEN,
        /** Artist, album, length and place on the album are the same: one word of the title is forgiven. */
        WORD_FORGIVEN,
    }

    class Verdict(val score: Double, val rule: Rule?)

    // ------------------------------------------------------------------ versions told by the subtitle

    /**
     * Who sings or where a song comes from, written in the subtitle: "(feat. French Montana)", "(with The
     * Piano Guys)", "(From The English Teacher)". The words in there are names, and say nothing of the version.
     */
    private val NAMES = Regex(
        """[(\[]\s*(?:feat\.?|ft\.?|featuring|with|con|w/|avec|mit|com|part\.|prod\.?|produced by|from)\s[^)\]]*[)\]]|\s(?:[-–—]\s+)?(?:feat\.?|ft\.?|featuring|prod\.?(?: by)?)\s+[^(\[]+?(?=\s+[-–—]\s|\s*[(\[]|$)|\s[-–—]\s+from\s.*$""",
        RegexOption.IGNORE_CASE,
    )

    /** What comes after the title proper, as written: brackets, a spaced dash, or a colon ("Nightjar: Synthwave Edition"). */
    private fun rawSubtitle(title: String): String {
        val own = NAMES.replace(title, " ")
        val colon = own.indexOf(": ").takeIf { it > 0 }?.let { own.substring(it + 2) }.orEmpty()
        return (Matcher.subtitleOf(own) + " " + colon).trim().lowercase()
    }

    private fun fold(text: String) = Matcher.stripDiacritics(text).lowercase().replace('’', '\'')

    /** [t]'s title without its own artist's name before it ("Marrowbrook - Piano Stairs", a video's or a file's): what follows that dash is the title proper. */
    fun proper(t: Track): String {
        // Every one of them is tried: the act's own name may have a dash or two spaces in it.
        val dash = DASH.findAll(t.title).firstOrNull { d ->
            val before = Matcher.normalizeArtist(t.title.substring(0, d.range.first))
            before.isNotEmpty() && t.artists.any { Matcher.normalizeArtist(it) == before }
        } ?: return t.title
        val rest = t.title.substring(dash.range.last + 1).trim().ifEmpty { return t.title }
        // "Marrowbrook - Low Tide - 04 - Piano Stairs", a file's name whole: the album and the track's number too.
        return FILE_ALBUM.replace(rest, "")
    }

    /** What parts an act's name from a title after it: a spaced dash or bar, or more spaces than one. */
    private val DASH = Regex("""\s[-–—|]\s|\s{2,}""")
    private val FILE_ALBUM = Regex("""^\S.*?\s[-–—]\s\d{1,3}\s?[-–—.]\s(?=\S)""")

    /** A "… version" that is the same recording: "(Album Version)", "(Single Version)". */
    private val SAME_VERSION = setOf(
        "album", "single", "original", "radio", "explicit", "clean", "mono", "stereo", "remastered", "remaster", "lp", "video", "official", "main", "studio", "standard", "digital",
        "the", "this", "soundtrack", "film", "movie", "ost", "picture",
    )
    /** An edition of the release, not of the song: "(Deluxe Edition)" in a title says nothing of the recording. */
    private val RELEASE_EDITION = SAME_VERSION + setOf(
        "deluxe", "special", "anniversary", "expanded", "collectors", "collector", "limited", "japan", "japanese", "international", "platinum", "gold", "legacy", "complete", "tour",
        "bonus", "reissue", "vinyl", "cd", "new", "first", "second", "track", "tracks", "ultimate", "uk", "us", "usa", "eu", "european", "american", "german", "french", "italian", "spanish", "tv", "disc",
        "super", "edition", "exclusive", "definitive", "remasters", "re", "issue", "ep", "extra", "bonustrack",
    )
    private val EDITION = Regex("""\b([\p{L}\p{N}']+) edition\b""")
    private val VERSION = Regex("""\b([\p{L}\p{N}']+) (?:version|versione|mix)\b""")
    private const val TONGUE = "(?:english|italian[ao]?|spanish|espanol[a]?|french|francaise?|german|deutsche?|japanese|korean|portuguese|portugues[a]?|chinese|mandarin|cantonese|russian|arabic|hindi)"
    private val WORDS: List<Pair<String, Regex>> = listOf(
        // In words the matcher's own list lacks: that one also names the songs of the shared lists, and stays as it is.
        "live" to """\bkonzertmitschnitt\b|\ben public\b|\bdirecto\b|живое выступление|ライヴ""",
        "instrumental" to """\binst\b|\bstrumentale\b|\boff vocal\b|\bminus one\b|инструментал""",
        "acoustic" to """акустика|不插电""",
        "remix" to """ремикс|\bmash-?up\b""",
        "extended" to """\bextended\b|\bversione estesa\b|\blong version\b|\bfull length\b""",
        "revisited" to """\brevisited\b|\bredux\b|\bre-?imagined\b|\breworked\b|\brivisitat[oa]\b|\brevisitad[oa]\b""",
        "reprise" to """\breprise\b""",
        "interlude" to """\binterlude\b|\bintro\b|\boutro\b|\bskit\b""",
        "piano" to """\bpiano\b|\borchestral\b|\bsymphonic\b|\bstripped\b|\bstrings\b""",
        "alternate" to """\balternate\b|\balternative\b|\bouttake\b|\btake \d+\b|\bsession\b""",
        // Not the language alone: "(Japanese Bonus Track)", "(German Radio Edit)" say where a release came out.
        "language" to """\b$TONGUE (?:\p{L}+ )?(?:version|versione|ver|lyrics|vocals?)\b|\b(?:version|versione|versao|fassung|ver)(?: \p{L}+)? $TONGUE\b|[(\[]\s*$TONGUE\s*[)\]]""",
    ).map { (k, v) -> k to Regex(v) }

    /** Told apart from the song, and still the very recording as often as not: where title, album and length agree the person is asked, not refused. */
    private val PLACES = setOf("interlude")
    /** "En Vivo" at the end of a title, without a bracket. */
    private val LIVE_TAIL = Regex("""\s(?:en vivo|ao vivo|dal vivo)\s*$""")

    /** The words of [title]'s subtitle that always name another version, and that [Matcher.versionMarkers] does not know. */
    fun moreMarkers(title: String): Set<String> {
        val raw = rawSubtitle(title); val sub = fold(raw)
        val out = WORDS.filter { it.second.containsMatchIn(sub) || it.second.containsMatchIn(raw) }.mapTo(LinkedHashSet()) { it.first }
        if (LIVE_TAIL.containsMatchIn(fold(title))) out += "live"
        // "(2011 Edition)", "(20th Edition)" is the release's too.
        EDITION.findAll(sub).map { it.groupValues[1].replace("'", "") }.filter { it !in RELEASE_EDITION && !it[0].isDigit() }.forEach { out += "$it edition" }
        return out
    }

    /**
     * A "… version" or "… mix" by a word nothing else knows ("Nevermind Version", "Club Mix"): another
     * version unless the artist and the length agree, when it is the same recording under a longer name.
     */
    fun looseMarkers(title: String): Set<String> {
        val sub = fold(rawSubtitle(title)).ifEmpty { return emptySet() }
        val known = Matcher.versionMarkers(title)
        if ("rerecord" in known) return emptySet()
        val named = moreMarkers(title)
        return VERSION.findAll(sub).map { it.groupValues[1].replace("'", "") }
            .filter { w -> w.isNotEmpty() && w !in SAME_VERSION && w !in known && named.none { it.startsWith(w) } && !w.all(Char::isDigit) }.mapTo(LinkedHashSet()) { "$it version" }
    }

    /** The pieces of a title a version is written in: each bracket, what follows a spaced dash, what follows a colon. */
    private val PIECE = Regex("""[(\[]([^)\]]*)[)\]]|\s[-–—]\s+([^(\[]+)|:\s+([^(\[]+)""")

    private fun tells(piece: String) = "x ($piece)".let { Matcher.allMarkers(it) + looseMarkers(it) }

    /** The version [title] names, as it writes it: "Extended Version" of "Song (Extended Version)"; "" when it names none in its subtitle. */
    fun versionWords(title: String): String =
        PIECE.findAll(NAMES.replace(title, " ")).map { m -> m.groupValues.drop(1).joinToString("").trim() }.firstOrNull { it.isNotEmpty() && tells(it).isNotEmpty() }.orEmpty()

    /** [title] without the pieces that name a version: "Song (Revisited)" is "Song". */
    private fun withoutVersion(title: String): String =
        PIECE.replace(title) { m -> if (tells(m.groupValues.drop(1).joinToString("")).isEmpty()) m.value else " " }.trim().ifEmpty { title }

    // ------------------------------------------------------------------ one name written two ways

    /** "and" as titles and names write it: "Bugie & Cortesia" is "Bugie e cortesia". */
    private val AND = setOf("and", "e", "ed", "y", "et", "und")

    private fun words(normalized: String): List<String> = normalized.split(' ').filter { it.isNotEmpty() }

    private fun sameButForAnd(a: List<String>, b: List<String>): Boolean =
        a.size == b.size && a.size >= 3 && a.indices.all { a[it] == b[it] || (a[it] in AND && b[it] in AND) }

    /** The same title: as the matcher reads it, or with another word for "and". */
    internal fun sameTitle(s: Norm, c: Norm): Boolean = when {
        s.title.isEmpty() || c.title.isEmpty() -> false
        s.title == c.title -> true
        // On the names as [Norm] keeps them: this is asked of every two songs of an album.
        else -> Matcher.spacedSame(s.title, c.title) || sameButForAnd(words(s.title), words(c.title))
    }

    /** The same title by the same artist once the versions they name are left out: what the review lists before every other title. */
    fun sameSongOtherVersion(src: Track, cand: Track): Boolean {
        val s = Matcher.norm(src.copy(title = withoutVersion(src.title))).read
        val c = Matcher.norm(cand.copy(title = withoutVersion(cand.title))).read
        return sameTitle(s, c) && artistAgrees(s, c)
    }

    /** The one word of a title of three or more that is another word, on each side; null when the titles differ otherwise. */
    fun oneWordApart(srcTitle: String, candTitle: String): Pair<String, String>? =
        oneWordApart(words(Matcher.normalizeTitle(srcTitle)), words(Matcher.normalizeTitle(candTitle)))

    private fun oneWordApart(a: List<String>, b: List<String>): Pair<String, String>? = onlyWord(a, b)?.takeIf { (x, y) -> anotherWord(x, y) }

    /** The only word that is not the same in two titles of three or more. */
    private fun onlyWord(a: List<String>, b: List<String>): Pair<String, String>? {
        if (a.size != b.size || a.size < 3) return null
        val at = a.indices.filter { a[it] != b[it] }.singleOrNull() ?: return null
        return a[at] to b[at]
    }

    /**
     * One word as titles shorten or misspell it: "Sgt." and "Sergeant", "Nite" and "Night". Only what [oneSpelling]'s letters
     * do not tell, and never two words of their own ("Right", "Rite").
     */
    private val SHORT_FORMS = listOf(
        setOf("sgt", "sergeant", "serjeant"), setOf("capt", "captain"), setOf("mrs", "missus"), setOf("bros", "brothers"), setOf("vol", "volume"),
        setOf("maj", "major"), setOf("min", "minor"), setOf("mvt", "movement"), setOf("num", "number"), setOf("xmas", "christmas"),
        setOf("til", "till", "until"), setOf("nite", "night"), setOf("tonite", "tonight"), setOf("thru", "through"), setOf("luv", "love"), setOf("cuz", "coz", "cos", "cause", "because"),
        setOf("mtn", "mountain"), setOf("ave", "avenue"), setOf("blvd", "boulevard"), setOf("hwy", "highway"), setOf("jnr", "junior"), setOf("orch", "orchestra"), setOf("yrs", "years"), setOf("mins", "minutes"),
        // British and American.
        setOf("fiber", "fibre"), setOf("meter", "metre"), setOf("liter", "litre"), setOf("saber", "sabre"), setOf("plow", "plough"), setOf("check", "cheque"), setOf("donut", "doughnut"),
        // As they are sung.
        setOf("yer", "your"), setOf("lil", "little"), setOf("tho", "though"), setOf("lite", "light"), setOf("brite", "bright"), setOf("dat", "that"), setOf("dis", "this"), setOf("dem", "them"),
        setOf("neva", "never"), setOf("eva", "ever"), setOf("ova", "over"), setOf("wut", "what"), setOf("wuz", "was"), setOf("sez", "says"), setOf("nuff", "enough"), setOf("sumthin", "something"),
        setOf("muzik", "music"), setOf("momma", "mama"),
    )

    /** A word that can tell two titles apart; a number is told by other rules. */
    private fun aWord(w: String) = w.length >= 3 && w.all { it.isLetter() } && Matcher.roman(w) == null

    /** One word written two ways: a letter or two apart ("livin", "living"), its short form, or in two scripts. */
    private fun oneSpelling(x: String, y: String): Boolean =
        Translit.foreign(x) != Translit.foreign(y) || shortForm(x, y) || x.replace("ß", "ss") == y.replace("ß", "ss") ||
            Matcher.levenshtein(x, y) <= if (max(x.length, y.length) <= 5) 1 else 2

    private fun shortForm(x: String, y: String) = SHORT_FORMS.any { x in it && y in it }

    private fun anotherWord(x: String, y: String) = aWord(x) && aWord(y) && !oneSpelling(x, y)

    /**
     * The words each of two normalised titles has and the other has in no spelling; null when only one has
     * some ("Brine" and "Brine Over Gravel"), or the two are one title spaced otherwise. Two single letters
     * count too ("Side A", "Side B").
     */
    internal fun wordsOfTheirOwn(srcTitle: String, candTitle: String): Pair<List<String>, List<String>>? {
        val a = words(srcTitle); val b = words(candTitle)
        if (a.joinToString("") == b.joinToString("")) return null
        val x = a - b.toSet(); val y = b - a.toSet()
        fun letter(w: String) = w.length == 1 && w[0].isLetter()
        val letters = x.any(::letter) && y.any(::letter)
        fun own(of: List<String>, other: List<String>) = of.filter { w -> letters && letter(w) || aWord(w) && other.none { oneSpelling(w, it) } }
        return (own(x, y) to own(y, x)).takeIf { it.first.isNotEmpty() && it.second.isNotEmpty() }
    }

    private const val SIGNS = "?!*@#"

    /** A sign in a name stands for one letter or for nothing: "Qu?nto", "Quinto" and "Qunto" are one name. */
    internal fun signedSame(a: String, b: String): Boolean {
        fun reads(signed: String, plain: String): Boolean {
            if (signed.none { it in SIGNS }) return false
            val x = Matcher.stripDiacritics(signed).lowercase().filter { it.isLetterOrDigit() || it in SIGNS }
            val y = compact(plain)
            if (x.count { it.isLetterOrDigit() } < 2 || y.isEmpty()) return false
            return x.filter { it !in SIGNS } == y || (x.length == y.length && x.indices.all { x[it] in SIGNS || x[it] == y[it] })
        }
        return reads(a, b) || reads(b, a)
    }

    private fun compact(name: String) = Matcher.normalizeArtist(name).replace(" ", "")

    /** One act written two ways: a sign for a letter, another word for "and", or a name and its short form ("tha Zenith", "thazen"). */
    private fun sameAct(a: String, b: String): Boolean {
        if (signedSame(a, b) || sameButForAnd(words(Matcher.normalizeArtist(a)), words(Matcher.normalizeArtist(b)))) return true
        val x = compact(a); val y = compact(b)
        val (short, long) = if (x.length <= y.length) x to y else y to x
        return short.length >= 5 && long.startsWith(short)
    }

    private val NOBODY = setOf("various artists", "various", "va", "artisti vari", "aa vv", "vv aa", "varios artistas", "verschiedene interpreten", "unknown artist", "unknown")

    /** [c] names nobody in particular: a compilation's "Various Artists". */
    private fun namesNobody(c: Norm): Boolean = c.artists.isNotEmpty() && c.artists.all { it in NOBODY }

    /**
     * [c] names the artist of the album in place of the song's own, as files of a compilation do: the very
     * act [s]'s service says the album is by. Told by the side that names the song's own artist: on an act's own
     * album every song is by the album's artist, so a cover on an album of the same name would vouch for itself.
     */
    private fun namesAlbumArtist(s: Norm, c: Norm): Boolean {
        val of = s.albumArtist
        fun same(name: String) = name == of || Matcher.sameName(name, of)
        if (of.isEmpty() || of in NOBODY || c.artists.isEmpty() || (c.albumArtist.isNotEmpty() && !same(c.albumArtist))) return false
        return c.artists.all(::same) || c.artists.joinToString(" ") == of
    }

    internal fun artistAgrees(s: Norm, c: Norm): Boolean =
        Matcher.artistScore(s.track.artists, c.track.artists) >= 0.9 || s.track.artists.any { a -> c.track.artists.any { b -> sameAct(a, b) } }

    /**
     * Another act, only when it is plain: both known, nobody in common (guests and title credits count),
     * not one act written two ways nor in two scripts, no word of three letters in common, names far apart.
     */
    private fun otherAct(s: Norm, c: Norm): Boolean {
        val a = s.track; val b = c.track
        if (namesNobody(c) || !Matcher.otherArtist(a.artists, b.artists) || Matcher.scriptsDiffer(a.artists, b.artists)) return false
        if (Matcher.isBy(a.artists, b) || Matcher.isBy(b.artists, a) || artistAgrees(s, c)) return false
        fun names(n: Norm) = n.artists.flatMap(::words).filterTo(HashSet()) { it.length >= 3 && it !in AND }
        val theirs = names(c)
        return names(s).none { it in theirs } && Matcher.artistScore(a.artists, b.artists) < 0.6
    }

    /** [cand] is plainly by another act than [src] ([otherAct]), as the card says it. */
    fun otherAct(src: Track, cand: Track): Boolean = otherAct(Matcher.norm(src), Matcher.norm(cand))

    private val COLLECTION = Regex("""\b(greatest hits|best of|the best|essential|collection|anthology|hits|soundtrack|unknown album)\b""")

    /**
     * The albums agree as a proof: the same name, or one is the other with a subtitle after it, whole
     * words only. Not an album named like the song (a single says nothing more than the title did), nor
     * a collection's name.
     */
    private fun albumAgrees(s: Norm, c: Norm): Boolean {
        val a = s.album; val b = c.album
        if (s.track.album.isBlank() || c.track.album.isBlank() || a.isEmpty() || b.isEmpty()) return false
        // A live album is not the studio one it is named after, whatever is left of the name.
        if (s.liveAlbum != c.liveAlbum) return false
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (a != b && !(short.contains(' ') && long.startsWith("$short "))) return false
        return !COLLECTION.containsMatchIn(a) && !COLLECTION.containsMatchIn(b) && a != s.title && b != c.title
    }

    /** [name] with every piece kept (brackets, dash and colon tails) but those of [dropped] words only, for telling two names that are written the same. */
    private fun whole(name: String, dropped: (List<String>) -> Boolean): List<String> =
        plain(PIECE.replace(name) { m -> if (dropped(plain(m.groupValues.drop(1).joinToString("")))) " " else m.value })

    private fun plain(text: String): List<String> = words(Regex("[^\\p{L}\\p{N}]+").replace(fold(text).replace("&", " and ").replace("'", ""), " ").trim())

    private fun aYear(w: String) = w.length == 4 && w.all(Char::isDigit)
    private fun ofRelease(piece: List<String>) = piece.isNotEmpty() && piece.all { it in RELEASE_EDITION || aYear(it) || it.endsWith("th") && it.first().isDigit() }
    private val SAME_TAKE = setOf("album", "version", "original", "explicit", "remaster", "remastered", "mono", "stereo", "digital")
    private fun ofTake(piece: List<String>) = piece.isNotEmpty() && (piece.all { it in SAME_TAKE } || piece.any { it.startsWith("remaster") } && piece.all { it in SAME_TAKE || aYear(it) })

    /**
     * One album for the number a track has on it: its whole name, or an edition of its release, or one side alone writes a subtitle in brackets ("X (And Other
     * Stories)") that does not say it is another album: a sequel, the demos, the remixes.
     */
    private fun samePlaces(s: Norm, c: Norm): Boolean {
        fun bare(album: String) = whole(BRACKET.replace(album) { if (anotherAlbum(it.groupValues[1])) it.value else " " }, ::ofRelease)
        val a = whole(s.track.album, ::ofRelease); val b = whole(c.track.album, ::ofRelease)
        return a.isNotEmpty() && b.isNotEmpty() && (a == b || bare(s.track.album) == b || a == bare(c.track.album))
    }

    private val BRACKET = Regex("""[(\[]([^)\]]*)[)\]]""")
    private val ANOTHER_ALBUM = setOf(
        "vol", "volume", "part", "pt", "chapter", "act", "book", "side", "one", "two", "three", "four", "demo", "demos", "instrumental", "instrumentals", "remix", "remixes", "remixed", "mixes", "acoustic",
        "sessions", "session", "outtakes", "rarities", "sides", "bsides", "covers", "karaoke", "unplugged", "orchestral", "piano",
    )
    private fun anotherAlbum(piece: String) = tells(piece).isNotEmpty() || plain(piece).any { w -> w in ANOTHER_ALBUM || w.any(Char::isDigit) || Matcher.roman(w) != null }

    /**
     * The album itself may vouch for a track of another length: one album, or an edition of its release
     * ("(Deluxe Edition)"), never one that adds "Live", "2" or "The Remixes"; and one title as it is written,
     * for a bracket the comparison leaves out ("(12\" Version)", "(Harlow Dome 1986)") may be the very reason of the length.
     */
    private fun albumVouches(s: Norm, c: Norm): Boolean {
        val a = whole(s.track.album, ::ofRelease); val b = whole(c.track.album, ::ofRelease)
        if (a.isEmpty() || a != b) return false
        val x = whole(NAMES.replace(s.track.title, " "), ::ofTake); val y = whole(NAMES.replace(c.track.title, " "), ::ofTake)
        return x == y || sameButForAnd(x, y)
    }

    private enum class Place { SAME, OTHER, UNKNOWN }

    /**
     * Where the two are on their albums. A disc only one side says tells nothing, the first included: a file of the second
     * disc may well lack it. With none said on either side the number alone is the place.
     */
    private fun place(a: Track, b: Track): Place = when {
        a.trackNo <= 0 || b.trackNo <= 0 -> Place.UNKNOWN
        a.trackNo != b.trackNo -> Place.OTHER
        a.discNo == b.discNo -> Place.SAME
        a.discNo > 0 && b.discNo > 0 -> Place.OTHER
        else -> Place.UNKNOWN
    }

    /** The titles of [n] without the number its file has before it ("02 Ultima Lettera"), and as it is. */
    private fun unnumbered(n: Norm, other: Norm): List<List<String>> =
        (listOf(n.title) + if (n.title.firstOrNull()?.isDigit() == true) Matcher.fileTitles(n.track.title, other.track.title).map(Matcher::normalizeTitle) else emptyList()).map(::words)

    /** One word of the title is another word, however the two agree in the rest. */
    private fun oneWordApart(s: Norm, c: Norm): Boolean =
        s.title != c.title && unnumbered(s, c).any { a -> unnumbered(c, s).any { b -> oneWordApart(a, b) != null } }

    /**
     * Another song, or it may well be: a word of a longer title is another word, or the two are on one album in
     * other places, each with words of its own.
     */
    private fun otherWord(s: Norm, c: Norm): Boolean =
        !sameTitle(s, c) && (oneWordApart(s, c) || place(s.track, c.track) == Place.OTHER && albumAgrees(s, c) && wordsOfTheirOwn(s.title, c.title) != null)

    /** Everything but one word of the title is the same, the place on the album too, and neither word names a version. */
    private fun wordForgiven(s: Norm, c: Norm): Boolean {
        if (place(s.track, c.track) != Place.SAME || !lengthAgrees(s, c) || s.title == c.title || !albumAgrees(s, c)) return false
        val (x, y) = onlyWord(words(s.title), words(c.title))?.takeIf { (x, y) -> anotherWord(x, y) || shortForm(x, y) } ?: return false
        return samePlaces(s, c) && tells(x).isEmpty() && tells(y).isEmpty() && artistAgrees(s, c)
    }

    private fun lengthsKnown(s: Norm, c: Norm) = s.track.durationMs > 0 && c.track.durationMs > 0
    private fun lengthAgrees(s: Norm, c: Norm) = lengthsKnown(s, c) && abs(s.track.durationMs - c.track.durationMs) <= LENGTH_AGREES_MS

    /** The very recording, whatever the names say: the file, a trusted ISRC, the MusicBrainz id. */
    private fun sameRecording(s: Norm, c: Norm): Boolean {
        val a = s.track; val b = c.track
        return (s.isrc != null && s.isrc == c.isrc && Matcher.idTrusted(a, b)) || (a.mbids.isNotEmpty() && b.mbids.any { it in a.mbids } && Matcher.idTrusted(a, b)) ||
            (a.path != null && b.path != null && PathMatch.same(s.pathTail, c.pathTail))
    }

    /** Something the weighed score already holds against the candidate: never lifted. */
    private fun held(s: Norm, c: Norm, policy: MatchPolicy): Boolean {
        val na = Matcher.numbers(s.title); val nb = Matcher.numbers(c.title)
        val pa = Matcher.partNumber(s.track.title); val pb = Matcher.partNumber(c.track.title)
        return s.markers != c.markers || s.imitator != c.imitator || Matcher.liveAlbumFactor(s.track.album, c.track.album, policy) < 1.0 ||
            Matcher.policyFactor(s.track, c.track, policy) < 1.0 || (s.remixers.isNotEmpty() && c.remixers.isNotEmpty() && s.remixers.none { it in c.remixers }) ||
            (na.isNotEmpty() && nb.isNotEmpty() && !na.containsAll(nb) && !nb.containsAll(na)) || (pa != null && pb != null && pa != pb) || Matcher.guestsDiffer(s, c)
    }

    /** The words one title has and the other has not, when the rest is the same: none when both have some of their own. */
    private fun extraWords(s: Norm, c: Norm, policy: MatchPolicy): Set<String> {
        if (s.title == c.title || Matcher.normalizeTitle(proper(s.track)) == Matcher.normalizeTitle(proper(c.track))) return emptySet()
        // A source whose titles are its files' names ("06 - Lantern Hill Road"): the number is the track's place. One written bare only where album and length agree.
        if (Matcher.fileTitles(s.track.title, c.track.title).any { sameTitle(Matcher.norm(s.track.copy(title = it)), c) } && (FILE_NUMBER.containsMatchIn(s.track.title) || albumAgrees(s, c) && lengthAgrees(s, c))) return emptySet()
        // A server's title taken from its file's name ("06 In the End"): as the title the matcher reads in it.
        val read = if (policy.fileNames) Matcher.fileTitles(c.track.title, s.track.title).map { Matcher.norm(c.track.copy(title = it)) }.firstOrNull { sameTitle(s, it) } ?: c else c
        // Each without its own act's name before it, and a guest written without a space ("feat.Name") left out: this only says
        // that the two are one title. Where it does not, the titles are compared as they are, and no word of theirs is lost.
        fun bare(n: Norm) = words(Hanzi.simplified(Matcher.normalizeTitle(TIGHT_GUEST.replace(proper(n.track), " $1. ")))).toSet()
        val x = bare(s); val y = bare(read)
        if (x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x)) && ((x - y) + (y - x)).all { it in SMALL }) return emptySet()
        val a = words(s.title).toSet(); val b = words(read.title).toSet()
        return if (a.isEmpty() || b.isEmpty() || a == b || !(a.containsAll(b) || b.containsAll(a))) emptySet() else (a - b) + (b - a)
    }

    private val TIGHT_GUEST = Regex("""\s(feat|ft)\.(?=\p{L})""", RegexOption.IGNORE_CASE)
    /** Words a title is often written without: "Killing in the Name (Of)". */
    private val SMALL = setOf("the", "a", "an", "of")

    /** A year that is a whole subtitle, the release's: "Song - 2016", "Song (2016)". Not the "1999" of a title. */
    private val YEAR_TAIL = Regex("""(?:\s[-–—]\s|[(\[])\s*((?:19|20)\d\d)\s*[)\]]?\s*(?=$|[(\[]|\sfeat|\sft)""", RegexOption.IGNORE_CASE)

    private fun looseApart(s: Norm, c: Norm): Set<String> = if (s.loose == c.loose) emptySet() else (s.loose - c.loose) + (c.loose - s.loose)

    /** A track's place before a file's title: a zero first, or a sign after it. */
    private val FILE_NUMBER = Regex("""^\s*(?:0\d|\d{1,3}(?:-\d{1,3})?\s*[.\-_)])""")
    /** Before a number that is a work's place in a catalogue, often left out: "Op. 41", "BWV 988". */
    private val CATALOGUE = setOf("op", "opus", "bwv", "k", "kv", "hwv", "rv", "woo", "hob")
    private val COUNTED = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private val PART_WORD = Regex("""\b(?:part|pt)\.? (${COUNTED.joinToString("|")})\b""")

    /** The part a title names in a word ("Part Two" → "2"), or null. */
    private fun partWord(t: Track): String? = PART_WORD.find(fold(t.title))?.let { (COUNTED.indexOf(it.groupValues[1]) + 1).toString() }

    /**
     * [w], a word only one of the two titles has, is the number of a piece: digits, but not a catalogue's
     * number, or a Roman numeral written as one, in capitals ("Lantern VI"): never "ci", "li" or a size.
     */
    private fun aNumber(w: String, s: Norm, c: Norm): Boolean {
        if (aYear(w) && listOf(s, c).any { n -> YEAR_TAIL.findAll(n.track.title).any { it.groupValues[1] == w } }) return false
        if (w.all(Char::isDigit)) return listOf(s, c).none { n -> words(n.title).zipWithNext().any { (a, b) -> b == w && a in CATALOGUE } }
        if (w.length < 2 || w == "xl" || w == "xxl" || Matcher.roman(w) == null) return false
        return listOf(s, c).any { n ->
            val raw = Regex("[^\\p{L}\\p{N}]+").split(n.track.title).filter { it.isNotEmpty() }
            // Where the whole title is in capitals only its last word is told by them.
            w.uppercase() in (if (n.track.title.any(Char::isLowerCase)) raw else raw.takeLast(1))
        }
    }

    /** What tells [c] from [s] besides the weighed score, with the words or numbers it is told by; null when nothing does. */
    private fun difference(s: Norm, c: Norm, policy: MatchPolicy): Pair<Rule, Set<String>>? {
        val x = partWord(s.track); val y = partWord(c.track)
        if (x != null || y != null) {
            val a = x ?: Matcher.partNumber(s.track.title); val b = y ?: Matcher.partNumber(c.track.title)
            if (a != b) return Rule.OTHER_PIECE to setOfNotNull(b ?: a)
        }
        (c.more - s.more - s.markers).takeIf { it.isNotEmpty() }?.let { return Rule.OTHER_VERSION to it }
        (s.more - c.more - c.markers).takeIf { it.isNotEmpty() }?.let { return Rule.PLAIN_SONG to it }
        val extra = extraWords(s, c, policy)
        extra.filterTo(LinkedHashSet()) { aNumber(it, s, c) }.takeIf { it.isNotEmpty() }?.let { return Rule.OTHER_PIECE to it }
        val loose = looseApart(s, c)
        if (extra.isEmpty() && loose.isEmpty() || artistAgrees(s, c) && lengthAgrees(s, c)) return null
        return Rule.MORE_WORDS to loose.ifEmpty { extra }
    }

    /** [difference] of two tracks, for the words of the card. */
    fun difference(src: Track, cand: Track, policy: MatchPolicy): Pair<Rule, Set<String>>? = difference(Matcher.norm(src).read, Matcher.norm(cand).read, policy)

    // ------------------------------------------------------------------ the decision

    /**
     * [weighed] with the caps and the lifts. [among]: every candidate the search brought, for the album's
     * only track of a title; null where they are not known, and the length is then never forgiven.
     */
    internal fun decide(s: Norm, c: Norm, policy: MatchPolicy, weighed: Double, among: Lazy<List<Norm>>?): Verdict {
        // Shows, albums and artists are told by other things than a song is.
        if (s.track.kind.isNotEmpty() || c.track.kind.isNotEmpty()) return Verdict(weighed, null)
        Matcher.withoutPlaceholders(s, c)?.let { (s2, c2) -> return decide(s2, c2, policy, weighed, among) }
        val check = policy.reviewThreshold - 0.01
        val refuse = policy.acceptThreshold - 0.01
        // An index scores a list's every song against another's: most pairs end here, neither capped nor lifted.
        val mayLift = weighed < policy.reviewThreshold && policy.strictness <= 0 && weighed > 0 && sameTitle(s, c) && albumAgrees(s, c)
        val byPlace = weighed < policy.reviewThreshold && policy.strictness <= 0 && weighed > 0 && wordForgiven(s, c)
        if ((weighed <= refuse && !mayLift && !byPlace) || sameRecording(s, c)) return Verdict(weighed, null)

        var score = weighed
        var rule: Rule? = null
        fun cap(at: Double, by: Rule) { if (score > at) { score = at; rule = by } }
        val apart = difference(s, c, policy)
        when (apart?.first) {
            null -> {}
            // An edition nobody knows, or a track's place on its album, is asked about where nothing else differs.
            Rule.OTHER_VERSION -> cap(if (apart.second.all { it.endsWith(" edition") || it in PLACES && albumAgrees(s, c) && lengthAgrees(s, c) }) check else refuse, apart.first)
            Rule.OTHER_PIECE -> cap(refuse, apart.first)
            else -> cap(check, apart.first)
        }
        val ofAlbum = (namesAlbumArtist(s, c) || namesAlbumArtist(c, s)) && lengthAgrees(s, c) && albumAgrees(s, c) && sameTitle(s, c)
        val other = !policy.artistsMayDiffer && !ofAlbum && otherAct(s, c)
        if (other) cap(if (lengthAgrees(s, c) && albumAgrees(s, c) && sameTitle(s, c)) check else refuse, Rule.OTHER_ARTIST)
        if (score > check && otherWord(s, c) && !wordForgiven(s, c)) cap(check, Rule.OTHER_WORD)

        if ((!mayLift && !byPlace) || apart != null || other || s.more.isNotEmpty() || c.more.isNotEmpty() || looseApart(s, c).isNotEmpty() || held(s, c, policy)) return Verdict(score, rule)
        val artist = artistAgrees(s, c)
        val forgiven = when {
            byPlace -> Rule.WORD_FORGIVEN
            lengthAgrees(s, c) && (artist || namesNobody(c) || ofAlbum) -> Rule.ARTIST_FORGIVEN
            artist && lengthsKnown(s, c) && !lengthAgrees(s, c) && policy.fileNames && among != null && albumVouches(s, c) && onlyOneOnItsAlbum(s, c, among.value) -> Rule.LENGTH_FORGIVEN
            else -> return Verdict(score, rule)
        }
        return Verdict(max(score, policy.reviewThreshold), forgiven)
    }

    /** [c] is the only track of [s]'s title, by that artist, that its album has in [among]. */
    private fun onlyOneOnItsAlbum(s: Norm, c: Norm, among: List<Norm>): Boolean =
        among.none { it.track.id != c.track.id && it.read.album == c.album && sameTitle(s, it.read) && artistAgrees(s, it.read) }
}
