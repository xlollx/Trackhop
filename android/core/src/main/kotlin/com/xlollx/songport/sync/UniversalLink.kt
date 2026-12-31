package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.shared.Identity
import com.xlollx.songport.shared.KEY_TEXT
import com.xlollx.songport.shared.SIG_TEXT
import com.xlollx.songport.shared.signedBy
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
 * A playlist that is sent again when it changes ([LinkUpdates], 2.6.0) says so after all that: "update=<id>.<number>",
 * where the id is a public key made for this playlist alone and the number counts the messages; "gone=<how many>" with
 * the first few songs that left since the message before, percent-encoded, for the page to show; and last
 * "sig=", the key's signature of the whole text without that field. A song that is new since the message before has
 * "+" in a fourth field, which older readers do not look at. A list too long for one link sends its changes alone,
 * in version 2: "2" · "U:update=<id>.<number>.<the number it follows>:sig=…" · songs in the whole list · name, then
 * the new songs ("+") and those that left ("-"). Nobody else can make a link that a copy takes for the next one.
 * Tabs and line breaks inside a field become spaces. The page (docs/open.html) reads the same
 * format with DecompressionStream("deflate-raw"); keep the two in step.
 */
object UniversalLink {
    const val BASE = "https://trackhop.org/open"
    private const val VERSION = "1"
    /** The version of a link to an album or an artist, and of one with a playlist's changes alone. */
    private const val VERSION_TWO = "2"
    private const val FOLLOW = "follow="
    /** An invitation longer than this is not one of ours. */
    private const val MAX_FOLLOW = 1200
    /** A link's text at most once unpacked, in bytes and in lines: ours are made to stay below ([weight]), and a few characters cannot hold a book. */
    private const val MAX_TEXT = 256 * 1024
    private const val MAX_LINES = 2000
    /** Of one text at most this many links are read; the rest is said ([tooMany]). */
    const val MAX_LINKS = 60

    /** At most this many tracks travel in a link, and the fragment stays under [MAX_FRAGMENT] characters. */
    const val MAX_TRACKS = 300

    /** Long addresses get cut by some chat apps; about 6 KB goes through the common ones. */
    const val MAX_FRAGMENT = 6000

    /**
     * Each link of a playlist split in parts stays under this many characters, so that the whole
     * message ("name (1/3): link") fits in one Telegram message (4096 characters at most).
     */
    const val PART_FRAGMENT = 3900

    /** [change]: 1 for a song new since the message before, -1 for one that left (in a link of changes alone), 0 for the others. */
    data class Item(val title: String, val artist: String, val isrc: String? = null, val change: Int = 0)

    /** The playlist [id] as its message [number] has it; [after]: the link has only the changes since that one (0: the whole list). */
    data class Update(val id: String, val number: Int, val after: Int = 0)

    /** What makes a link the message [number] of a playlist that is sent again when it changes: its key, and what [came] (by [Track.id]) and [went] since the message [after]. */
    class Sending(val me: Identity, val number: Int, val came: Set<String> = emptySet(), val went: List<Track> = emptyList(), val after: Int = number - 1)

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
        /** Which playlist, among those sent again when they change, and which message of it. Read only with a good signature. */
        val update: Update? = null,
        /** How many songs left since the message before, and the first of them by name. */
        val goneCount: Int = 0, val gone: List<String> = emptyList(),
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
    private fun real(t: Track) = t.kind.isEmpty() && t.title.isNotBlank()

    private fun Shared.sent(by: Sending?) = if (by == null) this else copy(update = Update(by.me.id, by.number), goneCount = by.went.size, gone = by.went.take(MAX_GONE).map { clean(it.toString()).take(MAX_GONE_NAME) })

    /** How full the link [fragment] of [s] is, out of [maxChars] and of what its text may be once unpacked: over 1 it holds too much. */
    private fun weight(s: Shared, fragment: String, maxChars: Int): Double =
        maxOf(fragment.length.toDouble() / maxChars, s.items.sumOf { (it.title.length + it.artist.length) * 3 + 20 } / (MAX_TEXT * 0.9))

    /** The playlist [name] with its [tracks] (only real tracks: no albums, artists or podcasts) as a link. */
    fun build(name: String, tracks: List<Track>, maxChars: Int = MAX_FRAGMENT, twins: List<LinkTwins.Twin> = emptyList(), follow: String = ""): Built {
        val items = tracks.filter { it.kind.isEmpty() && it.title.isNotBlank() }.map(::item)
        var count = minOf(items.size, MAX_TRACKS)
        while (true) {
            val shared = Shared(clean(name), items.take(count), items.size, twins = twins, follow = follow)
            val fragment = encode(shared)
            val full = weight(shared, fragment, maxChars)
            if (full <= 1 || count <= 1) return Built("$BASE#$fragment", count, items.size)
            // Shrink in proportion to the overshoot, a little more to land under the limit in a step or two.
            count = minOf(count - 1, (count / full * 0.97).toInt()).coerceAtLeast(1)
        }
    }

    /**
     * The whole playlist as links, as many as it takes: each holds at most [MAX_TRACKS] songs and
     * stays under [maxChars] characters. A playlist that fits in one link gives one link, as [build].
     */
    fun buildParts(name: String, tracks: List<Track>, maxChars: Int = PART_FRAGMENT, twins: List<LinkTwins.Twin> = emptyList(), follow: String = "", update: Sending? = null): List<Built> {
        val items = tracks.filter(::real).map { t -> item(t).let { if (update != null && t.id in update.came) it.copy(change = 1) else it } }
        val title = clean(name)
        val me = update?.me
        if (items.isEmpty()) return listOf(Built("$BASE#" + encode(Shared(title, emptyList(), 0)), 0, 0))
        // First the cuts, with a part count as wide as it could ever be (the real one is never longer).
        val wide = items.size
        val cuts = mutableListOf<Pair<Int, Int>>()
        var from = 0
        while (from < items.size) {
            var count = minOf(items.size - from, MAX_TRACKS)
            while (true) {
                val probe = Shared(title, items.subList(from, from + count), items.size, part = wide, parts = wide, first = from + 1, twins = twins, follow = follow).sent(update)
                val full = weight(probe, encode(probe, me), maxChars)
                if (full <= 1 || count <= 1) break
                count = minOf(count - 1, (count / full * 0.97).toInt()).coerceAtLeast(1)
            }
            cuts += from to count
            from += count
        }
        return cuts.mapIndexed { i, (start, count) ->
            val shared = Shared(title, items.subList(start, start + count), items.size, part = i + 1, parts = cuts.size, first = start + 1, twins = twins, follow = follow).sent(update)
            Built("$BASE#" + encode(shared, me), count, items.size, i + 1, cuts.size, start + 1)
        }
    }

    /**
     * What changed alone, for a list too long for one link: [came] and [Sending.went] since the message [Sending.after], of a
     * playlist that now has [total] songs. Null when even that does not fit.
     */
    fun buildChanges(name: String, came: List<Track>, total: Int, by: Sending): Built? {
        val items = came.filter(::real).map { item(it).copy(change = 1) } + by.went.filter(::real).map { item(it).copy(change = -1) }
        if (items.size >= MAX_LINES) return null
        val shared = Shared(clean(name), items, total, update = Update(by.me.id, by.number, by.after))
        val fragment = encode(shared, by.me)
        return if (weight(shared, fragment, PART_FRAGMENT) > 1) null else Built("$BASE#$fragment", items.size, items.size)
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

    private const val CHANGES = "U"
    private const val UPDATE = "update="
    private const val GONE = "gone="
    private const val SIG = ":sig="
    private const val MAX_GONE = 10
    private const val MAX_GONE_NAME = 80
    /** Before the text that is signed: a signature made for a link is good for nothing else. */
    private const val SIGNED = "trackhop link update 1\n"

    private fun percent(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The link's text; [sig]: the signature of the same text without it. */
    private fun text(s: Shared, sig: String = "") = buildString {
        val one = KINDS.entries.firstOrNull { it.value == s.kind }
        val up = s.update
        append(if (one != null || up != null && up.after > 0) VERSION_TWO else VERSION).append('\t')
        when {
            one != null -> append(one.key)
            up != null && up.after > 0 -> append(CHANGES)
            s.single -> append('T')
            s.parts > 1 || s.twins.isNotEmpty() || s.follow.isNotEmpty() || up != null -> {
                append("P:${s.part}:${s.parts}:${s.first}").append(LinkTwins.write(s.twins))
                if (s.follow.isNotEmpty()) append(':').append(FOLLOW).append(s.follow)
            }
            else -> append('P')
        }
        if (up != null) {
            append(':').append(UPDATE).append(up.id).append('.').append(up.number)
            if (up.after > 0) append('.').append(up.after)
            else if (s.goneCount > 0) append(':').append(GONE).append(s.goneCount).append(s.gone.joinToString("") { "," + percent(it) })
            if (sig.isNotEmpty()) append(SIG).append(sig)
        }
        append('\t').append(s.total).append('\t').append(clean(s.name))
        for (i in s.items) {
            append('\n').append(clean(i.title)).append('\t').append(clean(i.artist)).append('\t').append(i.isrc.orEmpty())
            if (i.change != 0) append('\t').append(if (i.change > 0) '+' else '-')
        }
    }

    /** [s] as a fragment; one with an [Shared.update] is signed by [me], whose key its id is. */
    fun encode(s: Shared, me: Identity? = null): String {
        val text = if (s.update == null) text(s) else text(s, me!!.sign((SIGNED + text(s)).toByteArray(Charsets.UTF_8)))
        return pack(text)
    }

    /** [text] as a fragment: raw DEFLATE, base64url without padding. The records' wish list travels the same way ([WishlistLink]). */
    internal fun pack(text: String): String {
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

    /** The first [MAX_LINKS] links in [text] that can be read, with their fragments, in their order. */
    fun inText(text: String): List<Pair<String, Shared>> =
        IN_TEXT.findAll(text).take(MAX_LINKS).mapNotNull { m -> parse(m.groupValues[1])?.let { m.groupValues[1] to it } }.toList()

    /** Whether [text] has more links than are read of one text. */
    fun tooMany(text: String): Boolean = IN_TEXT.findAll(text).drop(MAX_LINKS).any()

    /** The update in the kind field of [raw], a link's whole text: only with the signature of the key that is its id. */
    private fun update(raw: String, kind: String): Update? {
        val sig = kind.substringAfterLast(SIG, "").takeIf { SIG_TEXT.matches(it) } ?: return null
        val f = kind.split(':').firstOrNull { it.startsWith(UPDATE) }?.removePrefix(UPDATE)?.split('.') ?: return null
        val id = f[0].takeIf { KEY_TEXT.matches(it) } ?: return null
        fun number(i: Int) = f.getOrNull(i)?.takeIf { NUMBER.matches(it) }?.toInt()
        val n = number(1) ?: return null
        val after = if (f.size > 2) number(2)?.takeIf { it < n } ?: return null else 0
        // The field sits once, at the end of the first line's second field.
        val at = raw.indexOf('\t') + 1 + kind.length - SIG.length - sig.length
        val signed = raw.removeRange(at, at + SIG.length + sig.length)
        return Update(id, n, after).takeIf { signedBy(id, (SIGNED + signed).toByteArray(Charsets.UTF_8), sig) }
    }

    private val NUMBER = Regex("[1-9][0-9]{0,6}")

    /** [link] was made by a later Trackhop: a version or a kind of link not known here. To be said as "update", not as damaged. */
    fun newer(link: String): Boolean {
        val head = unpack(link)?.substringBefore('\n')?.split('\t', limit = 4)?.takeIf { it.size == 4 } ?: return false
        val version = head[0].takeIf { Regex("[1-9][0-9]{0,3}").matches(it) }?.toInt() ?: return false
        return version > VERSION_TWO.toInt() || head[0] == VERSION_TWO && head[1] !in KINDS && head[1].substringBefore(':') != CHANGES
    }

    /** The text of a link or of its fragment alone; null when there is none in it, or more than a link of ours ever holds. */
    private fun unpack(link: String): String? = runCatching {
        val fragment = link.substringAfter('#', link).trim()
        val bytes = Base64.getUrlDecoder().decode(fragment)
        val inflater = Inflater(true)
        val out = ByteArrayOutputStream()
        try {
            inflater.setInput(bytes)
            val buf = ByteArray(4096)
            var lines = 1
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buf, 0, n)
                for (i in 0 until n) if (buf[i] == '\n'.code.toByte()) lines++
                if (out.size() > MAX_TEXT || lines > MAX_LINES) return null
            }
        } finally { inflater.end() }
        out.toString(Charsets.UTF_8.name())
    }.getOrNull()

    /** A link (or its fragment alone) back to what it carries; null when it is not one of ours. */
    fun parse(link: String): Shared? = runCatching {
        val raw = unpack(link) ?: return null
        val lines = raw.split('\n')
        fun change(f: List<String>) = when (f.getOrNull(3)) { "+" -> 1; "-" -> -1; else -> 0 }
        val head = lines.first().split('\t', limit = 4)
        if (head.size == 4 && head[0] == VERSION_TWO && head[1].substringBefore(':') == CHANGES) {
            val update = update(raw, head[1])?.takeIf { it.after > 0 } ?: return null
            val items = lines.drop(1).map { it.split('\t') }.filter { it[0].isNotBlank() && change(it) != 0 }.map { Item(it[0], it.getOrElse(1) { "" }, it.getOrNull(2)?.takeIf { i -> i.isNotBlank() }, change(it)) }
            return Shared(head[3], items, head[2].toIntOrNull() ?: 0, update = update)
        }
        if (head.size == 4 && head[0] == VERSION_TWO) {
            val f = lines.getOrNull(1)?.split('\t') ?: return null
            val kind = KINDS[head[1]]?.takeIf { f[0].isNotBlank() } ?: return null
            return Shared(head[3], listOf(Item(f[0], if (kind == Track.KIND_ARTIST) "" else f.getOrElse(1) { "" }, f.getOrNull(2)?.takeIf { UPC.matches(it) })), 1, single = true, kind = kind)
        }
        if (head.size < 4 || head[0] != VERSION) return null
        val items = lines.drop(1).map { l ->
            val f = l.split('\t')
            Item(f.getOrElse(0) { "" }, f.getOrElse(1) { "" }, f.getOrNull(2)?.takeIf { it.isNotBlank() }, change(f).coerceAtLeast(0))
        }
        val kind = head[1].split(':')
        val update = if (kind[0] == "P") update(raw, head[1])?.takeIf { it.after == 0 } else null
        val gone = if (update == null) null else kind.firstOrNull { it.startsWith(GONE) }?.removePrefix(GONE)?.split(',')
        val parts = kind.getOrNull(2)?.toIntOrNull()?.takeIf { it > 1 }
        Shared(
            head[3], items, head[2].toIntOrNull() ?: items.size, single = kind[0] == "T",
            part = if (parts != null) kind[1].toIntOrNull() ?: 1 else 1,
            parts = parts ?: 1,
            first = if (parts != null) kind.getOrNull(3)?.toIntOrNull() ?: 1 else 1,
            twins = if (kind[0] == "P") LinkTwins.read(kind.drop(4)) else emptyList(),
            follow = kind.drop(4).takeIf { kind[0] == "P" }?.firstOrNull { it.startsWith(FOLLOW) }?.removePrefix(FOLLOW)?.takeIf { it.length <= MAX_FOLLOW }.orEmpty(),
            update = update, goneCount = gone?.get(0)?.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0,
            gone = gone.orEmpty().drop(1).take(MAX_GONE).mapNotNull { g -> runCatching { java.net.URLDecoder.decode(g, "UTF-8") }.getOrNull() },
        )
    }.getOrNull()
}
