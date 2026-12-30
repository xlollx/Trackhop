package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * The "universal link": a playlist or a track as an address of a static page on trackhop.org
 * (docs/open.html) that lists it and opens or searches each track on the receiver's own service.
 * The tracks travel in the address's fragment (after "#"), which browsers never send to the
 * server: no server keeps anything, the page only decodes what it was handed.
 *
 * Fragment: base64url (no padding) of raw DEFLATE of UTF-8 text, one record per line, fields
 * separated by tabs:
 *   line 0: "1" (format version) · "P" (playlist) or "T" (one track) · total tracks · name
 *   then:   title · artists (", ") · ISRC (may be empty)
 * A long playlist travels in several links ([buildParts]): each one's type is "P:part:parts:first"
 * ("P:2:3:301" is the second of three links, starting at the playlist's 301st song). Readers that
 * predate parts see a playlist that holds fewer songs than its total, which is still right.
 * The same playlist on streaming services ([LinkTwins]) follows the part numbers, service=id each:
 * "P:1:1:1:spotify=<id>:tidal=<id>" (a playlist whole in one link then says "part 1 of 1", which
 * readers from before 2.6.0 take for a plain "P"; none of them looks past the first song's number).
 * Every part carries them: whoever is handed one link only still gets there.
 * After them, "follow=" and an invite's fields ([com.xlollx.songport.shared.Invite.fields], percent-encoded, so without ":"):
 * whoever opens the link can follow the playlist on their own service. Off unless the user turns it on.
 * An album or an artist (2.6.0) is a link of its own, of format version 2: "2" · "A" or "R" · 1 · name, then one
 * record: the album's title · its artists · its UPC, or the artist's name alone. The version is another one because
 * readers from before 2.6.0 look at nothing else: to them a "1" would be a playlist, or a song called as the album.
 * They answer that they cannot read the link instead.
 * Tabs and line breaks inside a field become spaces. The page (docs/open.html) reads the same
 * format with DecompressionStream("deflate-raw"); keep the two in step.
 */
object UniversalLink {
    const val BASE = "https://trackhop.org/open"
    private const val VERSION = "1"
    /** The version of a link to an album or an artist. */
    private const val VERSION_ONE = "2"
    private const val FOLLOW = "follow="
    /** An invitation longer than this is not one of ours. */
    private const val MAX_FOLLOW = 1200
    /** A link's text at most once unpacked: ours stay far below. */
    private const val MAX_TEXT = 2 * 1024 * 1024

    /** At most this many tracks travel in a link, and the fragment stays under [MAX_FRAGMENT] characters. */
    const val MAX_TRACKS = 300

    /** Long addresses get cut by some chat apps; about 6 KB goes through the common ones. */
    const val MAX_FRAGMENT = 6000

    /**
     * Each link of a playlist split in parts stays under this many characters, so that the whole
     * message ("name (1/3): link") fits in one Telegram message (4096 characters at most).
     */
    const val PART_FRAGMENT = 3900

    data class Item(val title: String, val artist: String, val isrc: String? = null)

    /** What a link carries: [total] is how many tracks the playlist had, [items] the ones that fit. */
    data class Shared(
        val name: String, val items: List<Item>, val total: Int, val single: Boolean = false,
        /** Which of the playlist's links this is (1-based), out of [parts]; [first] is its first song's number. */
        val part: Int = 1, val parts: Int = 1, val first: Int = 1,
        /** The same playlist on streaming services, this one's own address first. */
        val twins: List<LinkTwins.Twin> = emptyList(),
        /** The invitation to follow the playlist as it came, not checked here ([com.xlollx.songport.shared.Invite.parse] does); "": none. */
        val follow: String = "",
        /** What the one item is, when it is no song: [Track.KIND_ALBUM] or [Track.KIND_ARTIST]. */
        val kind: String = "",
    ) {
        val capped: Boolean get() = items.size < total
    }

    /** A link ready to share, and how many of the playlist's tracks it holds. */
    data class Built(val url: String, val included: Int, val total: Int, val part: Int = 1, val parts: Int = 1, val first: Int = 1) {
        val capped: Boolean get() = included < total
        /** The number of this link's last song in the playlist. */
        val last: Int get() = first + included - 1
    }

    private fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]+"), " ").trim()

    private fun item(t: Track) = Item(clean(t.title), clean(t.artistLine), t.isrcNorm)

    /** The playlist [name] with its [tracks] (only real tracks: no albums, artists or podcasts) as a link. */
    fun build(name: String, tracks: List<Track>, maxChars: Int = MAX_FRAGMENT, twins: List<LinkTwins.Twin> = emptyList(), follow: String = ""): Built {
        val items = tracks.filter { it.kind.isEmpty() && it.title.isNotBlank() }.map(::item)
        var count = minOf(items.size, MAX_TRACKS)
        while (true) {
            val fragment = encode(Shared(clean(name), items.take(count), items.size, twins = twins, follow = follow))
            if (fragment.length <= maxChars || count <= 1) return Built("$BASE#$fragment", count, items.size)
            // Shrink in proportion to the overshoot, a little more to land under the limit in a step or two.
            count = minOf(count - 1, (count * maxChars.toDouble() / fragment.length * 0.97).toInt()).coerceAtLeast(1)
        }
    }

    /**
     * The whole playlist as links, as many as it takes: each holds at most [MAX_TRACKS] songs and
     * stays under [maxChars] characters. A playlist that fits in one link gives one link, as [build].
     */
    fun buildParts(name: String, tracks: List<Track>, maxChars: Int = PART_FRAGMENT, twins: List<LinkTwins.Twin> = emptyList(), follow: String = ""): List<Built> {
        val items = tracks.filter { it.kind.isEmpty() && it.title.isNotBlank() }.map(::item)
        val title = clean(name)
        if (items.isEmpty()) return listOf(Built("$BASE#" + encode(Shared(title, emptyList(), 0)), 0, 0))
        // First the cuts, with a part count as wide as it could ever be (the real one is never longer).
        val wide = items.size
        val cuts = mutableListOf<Pair<Int, Int>>()
        var from = 0
        while (from < items.size) {
            var count = minOf(items.size - from, MAX_TRACKS)
            while (true) {
                val probe = Shared(title, items.subList(from, from + count), items.size, part = wide, parts = wide, first = from + 1, twins = twins, follow = follow)
                val length = encode(probe).length
                if (length <= maxChars || count <= 1) break
                count = minOf(count - 1, (count * maxChars.toDouble() / length * 0.97).toInt()).coerceAtLeast(1)
            }
            cuts += from to count
            from += count
        }
        return cuts.mapIndexed { i, (start, count) ->
            val shared = Shared(title, items.subList(start, start + count), items.size, part = i + 1, parts = cuts.size, first = start + 1, twins = twins, follow = follow)
            Built("$BASE#" + encode(shared), count, items.size, i + 1, cuts.size, start + 1)
        }
    }

    /** One track as a link; an album or an artist too, by its [Track.kind]. */
    fun buildTrack(t: Track): Built {
        val artist = t.kind == Track.KIND_ARTIST
        val one = if (t.kind.isEmpty()) item(t) else Item(clean(t.title), if (artist) "" else clean(t.artistLine), t.isrc?.takeIf { !artist && UPC.matches(it) })
        val fragment = encode(Shared(clean(t.title), listOf(one), 1, single = true, kind = t.kind))
        return Built("$BASE#$fragment", 1, 1)
    }

    /** What else of the song [t] can go as a link: its album, by its first artist, and that artist. An album or an artist has nothing else. */
    fun around(t: Track): List<Track> {
        if (t.kind.isNotEmpty()) return emptyList()
        val artist = t.artists.firstOrNull { it.isNotBlank() }
        return listOfNotNull(
            t.album.takeIf { it.isNotBlank() }?.let { Track(id = "", title = it, artists = listOfNotNull(artist), kind = Track.KIND_ALBUM) },
            artist?.let { Track(id = "", title = it, artists = listOf(it), kind = Track.KIND_ARTIST) },
        )
    }

    private val UPC = Regex("[0-9]{8,14}")
    private val KINDS = mapOf("A" to Track.KIND_ALBUM, "R" to Track.KIND_ARTIST)

    fun encode(s: Shared): String {
        val text = buildString {
            val one = KINDS.entries.firstOrNull { it.value == s.kind }
            if (one != null) append(VERSION_ONE).append('\t').append(one.key) else append(VERSION).append('\t').append(if (s.single) "T" else if (s.parts > 1 || s.twins.isNotEmpty() || s.follow.isNotEmpty()) "P:${s.part}:${s.parts}:${s.first}${LinkTwins.write(s.twins)}${if (s.follow.isEmpty()) "" else ":$FOLLOW${s.follow}"}" else "P").append('\t').append(s.total).append('\t').append(clean(s.name))
            for (i in s.items) append('\n').append(clean(i.title)).append('\t').append(clean(i.artist)).append('\t').append(i.isrc.orEmpty())
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        deflater.setInput(text.toByteArray(Charsets.UTF_8)); deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    /** Our links inside a message or a text that was shared: the fragment is the first group. One longer than Trackhop makes is not opened. */
    val IN_TEXT = Regex("""https?://(?:www\.)?trackhop\.org/open(?:\.html)?/?#([A-Za-z0-9_-]{8,8000})(?![A-Za-z0-9_-])""")

    /** [link] was made by a later Trackhop: a version or a kind of link not known here. To be said as "update", not as damaged. */
    fun newer(link: String): Boolean {
        val head = unpack(link)?.substringBefore('\n')?.split('\t', limit = 4)?.takeIf { it.size == 4 } ?: return false
        val version = head[0].takeIf { Regex("[1-9][0-9]{0,3}").matches(it) }?.toInt() ?: return false
        return version > VERSION_ONE.toInt() || head[0] == VERSION_ONE && head[1] !in KINDS
    }

    /** The text of a link or of its fragment alone; null when there is none in it. */
    private fun unpack(link: String): String? = runCatching {
        val fragment = link.substringAfter('#', link).trim()
        val bytes = Base64.getUrlDecoder().decode(fragment)
        val inflater = Inflater(true)
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buf, 0, n)
            if (out.size() > MAX_TEXT) return null
        }
        inflater.end()
        out.toString(Charsets.UTF_8.name())
    }.getOrNull()

    /** A link (or its fragment alone) back to what it carries; null when it is not one of ours. */
    fun parse(link: String): Shared? = runCatching {
        val lines = unpack(link)?.split('\n') ?: return null
        val head = lines.first().split('\t', limit = 4)
        if (head.size == 4 && head[0] == VERSION_ONE) {
            val f = lines.getOrNull(1)?.split('\t') ?: return null
            val kind = KINDS[head[1]]?.takeIf { f[0].isNotBlank() } ?: return null
            return Shared(head[3], listOf(Item(f[0], if (kind == Track.KIND_ARTIST) "" else f.getOrElse(1) { "" }, f.getOrNull(2)?.takeIf { UPC.matches(it) })), 1, single = true, kind = kind)
        }
        if (head.size < 4 || head[0] != VERSION) return null
        val items = lines.drop(1).map { l ->
            val f = l.split('\t')
            Item(f.getOrElse(0) { "" }, f.getOrElse(1) { "" }, f.getOrNull(2)?.takeIf { it.isNotBlank() })
        }
        val kind = head[1].split(':')
        val parts = kind.getOrNull(2)?.toIntOrNull()?.takeIf { it > 1 }
        Shared(
            head[3], items, head[2].toIntOrNull() ?: items.size, single = kind[0] == "T",
            part = if (parts != null) kind[1].toIntOrNull() ?: 1 else 1,
            parts = parts ?: 1,
            first = if (parts != null) kind.getOrNull(3)?.toIntOrNull() ?: 1 else 1,
            twins = if (kind[0] == "P") LinkTwins.read(kind.drop(4)) else emptyList(),
            follow = kind.drop(4).takeIf { kind[0] == "P" }?.firstOrNull { it.startsWith(FOLLOW) }?.removePrefix(FOLLOW)?.takeIf { it.length <= MAX_FOLLOW }.orEmpty(),
        )
    }.getOrNull()
}
