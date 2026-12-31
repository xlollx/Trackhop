package com.xlollx.songport.sync

/**
 * The records a person would like, as an address of a static page on trackhop.org (docs/wishlist.html) that lists
 * them for whoever is sent it, with where to look for each. As in [UniversalLink] the list travels in the address's
 * fragment, which browsers never send to the server: nothing is uploaded and nobody keeps it. The page makes
 * the same links by hand (docs/assets/tools/wishlist.js: keep the two in step, wishlist.fixtures.json is read by both tests).
 *
 * The text, packed as [UniversalLink]'s, one record per line, fields separated by tabs:
 *   line 0: "1" (format version) · "W" · total records · the list's name
 *   then:   title · artist · format ("Vinyl, LP") · year · the release's number on Discogs · a note
 * A field may be empty, and the empty ones at the end are left out. A long list takes several links: "W:part:parts:first".
 * Never in it: the account, prices, alerts, pictures.
 */
object WishlistLink {
    const val BASE = "https://trackhop.org/wishlist"

    /** As each link of a playlist in parts: chat apps cut longer ones ([UniversalLink.PART_FRAGMENT]). */
    const val MAX_FRAGMENT = UniversalLink.PART_FRAGMENT

    /** The longest a title, an artist or a note may be, and the list's name: the page cuts them there too. */
    const val MAX_FIELD = 120

    data class Entry(val title: String, val artist: String = "", val format: String = "", val year: Int? = null, val release: Long? = null, val note: String = "")

    /** What a link holds: [included] of the [total] records, from number [first]. */
    data class Built(val url: String, val included: Int, val total: Int, val part: Int, val parts: Int, val first: Int) {
        val last: Int get() = first + included - 1
    }

    fun of(i: Discogs.Item) = Entry(i.title, i.artist, i.formats.filter { it.isNotBlank() }.take(2).joinToString(", "), i.year?.takeIf { it > 0 }, i.id.takeIf { it > 0 })

    /** What ":part:parts:first" takes at most, packed: three numbers of up to five figures. */
    private const val PART_ROOM = 32

    private fun clean(s: String) = s.replace(Regex("""[\p{Cc}\u2028\u2029]+"""), " ").trim().let { if (it.length <= MAX_FIELD) it else it.take(MAX_FIELD).trimEnd().trimEnd { c -> c.isHighSurrogate() } }

    private fun line(e: Entry) = listOf(clean(e.title), clean(e.artist), clean(e.format), e.year?.toString().orEmpty(), e.release?.toString().orEmpty(), clean(e.note))
        .dropLastWhile { it.isEmpty() }.joinToString("\t")

    private fun encode(name: String, lines: List<String>, total: Int, part: Int = 1, parts: Int = 1, first: Int = 1) =
        UniversalLink.pack((listOf("1\t${if (parts > 1) "W:$part:$parts:$first" else "W"}\t$total\t${clean(name)}") + lines).joinToString("\n"))

    /** [entries] as links, as few as it takes; none for an empty list. */
    fun build(name: String, entries: List<Entry>, maxChars: Int = MAX_FRAGMENT): List<Built> {
        val lines = entries.filter { clean(it.title).isNotEmpty() }.map(::line)
        val total = lines.size
        val cuts = ArrayList<Pair<Int, Int>>()
        var from = 0
        while (from < total) {
            // The most that fits, looked for by halves: a shorter list is never longer packed than a longer one, give or take a character.
            var fits = 1
            var no = total - from + 1
            while (no - fits > 1) {
                val n = (fits + no) / 2
                // A link among several says which one it is: not known yet, so there is room left for those numbers.
                if (encode(name, lines.subList(from, from + n), total).length <= if (n == total) maxChars else maxChars - PART_ROOM) fits = n else no = n
            }
            cuts += from to fits
            from += fits
        }
        return cuts.mapIndexed { i, (start, n) -> Built("$BASE#" + encode(name, lines.subList(start, start + n), total, i + 1, cuts.size, start + 1), n, total, i + 1, cuts.size, start + 1) }
    }
}
