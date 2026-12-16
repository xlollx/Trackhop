package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Track
import kotlinx.serialization.Serializable

/**
 * Artists and songs the user never wants added anywhere (Settings › Blocklist): the sync engine
 * leaves them out of every target (a sync, a Discover playlist, a radio's songs), and so do the
 * playlists Trackhop makes (AI, artist mix). One already on a target stays there: the list only
 * stops additions, it never removes. Empty, nothing changes.
 *
 * An entry with a blank [title] is the whole artist: every song that names them, as main artist or
 * as a guest ("feat."). With a title it is that one song of that artist. Names are compared the way
 * the matching compares them: case, accents, "The" and "&" do not matter.
 */
object Blocklist {
    /** How many entries the list keeps at most. */
    const val MAX = 2000
    /** The longest name kept. */
    const val MAX_NAME = 200

    @Serializable
    data class Entry(val artist: String, val title: String = "", val at: Long = 0) {
        val isArtist: Boolean get() = title.isBlank()
        /** "Artist" or "Artist - Title", as typed in a list (see [parse]). */
        override fun toString(): String = if (isArtist) artist else "$artist - $title"
    }

    internal fun artistKey(name: String): String = Hanzi.simplified(Matcher.normalizeArtist(name))
    private fun titleKey(title: String): String = Hanzi.simplified(Matcher.normalizeTitle(title))

    /** The entry's identity: two entries with the same key are one. */
    fun key(e: Entry): String = artistKey(e.artist) + "|" + if (e.isArtist) "" else titleKey(e.title)

    /** Tells whether a track is blocked; [isEmpty] when the list has nothing. */
    class Checker(entries: List<Entry>, private val ai: AiArtists.Listing? = null, private val notAi: Set<String> = emptySet()) {
        private val artists = HashSet<String>()
        private val songs = HashMap<String, MutableSet<String>>()

        init {
            for (e in entries) {
                val a = artistKey(e.artist).takeIf { it.isNotEmpty() } ?: continue
                if (e.isArtist) artists += a
                else titleKey(e.title).takeIf { it.isNotEmpty() }?.let { songs.getOrPut(a) { HashSet() } += it }
            }
        }

        val isEmpty: Boolean get() = artists.isEmpty() && songs.isEmpty() && ai == null

        /** True when [t] is by a blocked artist (main or guest) or is a blocked song. */
        fun blocks(t: Track): Boolean {
            if (isEmpty) return false
            // Every name the track gives: each artist field whole and split, and the guests its title credits.
            val people = LinkedHashSet<String>()
            t.artists.forEach { a -> artistKey(a).takeIf { it.isNotEmpty() }?.let { people += it } }
            people += Matcher.people(t)
            if (people.any { it in artists }) return true
            if (ai?.find(t, notAi) != null) return true
            if (songs.isEmpty()) return false
            val title = titleKey(t.title).takeIf { it.isNotEmpty() } ?: return false
            return people.any { p -> songs[p]?.contains(title) == true }
        }
    }

    fun checker(settings: Settings): Checker =
        Checker(settings.blocklist, if (settings.skipAiArtists) AiArtists.current else null, settings.aiNotAi.toSet())

    /** The entries [job] applies: Settings' list unless the sync says never; [FilterMode.ON] applies it as it is (empty: nothing to block). */
    fun entriesFor(settings: Settings, job: com.xlollx.songport.model.SyncJob): List<Entry> =
        if (job.blocklistMode == com.xlollx.songport.model.FilterMode.OFF) emptyList() else settings.blocklist

    /** Whether [job] skips known AI artists: Settings' switch, unless the sync says always or never. */
    fun aiFor(settings: Settings, job: com.xlollx.songport.model.SyncJob): Boolean = when (job.aiFilterMode) {
        com.xlollx.songport.model.FilterMode.ON -> true
        com.xlollx.songport.model.FilterMode.OFF -> false
        com.xlollx.songport.model.FilterMode.FOLLOW -> settings.skipAiArtists
    }

    /** The checker of one sync: its own choice over Settings' (see [entriesFor], [aiFor]). With both on follow it is [checker] of [settings]. */
    fun checker(settings: Settings, job: com.xlollx.songport.model.SyncJob): Checker =
        Checker(entriesFor(settings, job), if (aiFor(settings, job)) AiArtists.current else null, settings.aiNotAi.toSet())

    /**
     * One line of a list as typed: "Artist" blocks the artist, "Artist - Title" (also " – ", " — ")
     * one song. Null for a blank line. The first spaced dash splits, so "Jay-Z" stays one name.
     */
    fun parse(line: String, now: Long = System.currentTimeMillis()): Entry? {
        // A space in front, so a line that starts with the dash (" - Title") has no artist.
        val t = " " + (line.trim().takeIf { it.isNotEmpty() } ?: return null)
        val m = DASH.find(t)
        val artist = (if (m != null) t.substring(0, m.range.first) else t).trim().take(MAX_NAME)
        val title = (if (m != null) t.substring(m.range.last + 1) else "").trim().take(MAX_NAME)
        if (artist.isEmpty()) return null
        return Entry(artist, title, now)
    }

    /**
     * The entry a track's menu adds: the track's first artist, with its title unless [artistOnly].
     * Null for a track with no artist or no title (nothing to name).
     */
    fun entryFor(t: Track, artistOnly: Boolean, now: Long = System.currentTimeMillis()): Entry? {
        val artist = t.artists.map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(MAX_NAME) ?: return null
        if (artistOnly) return Entry(artist, "", now)
        val title = t.title.trim().take(MAX_NAME).takeIf { it.isNotEmpty() } ?: return null
        return Entry(artist, title, now)
    }

    private val DASH = Regex("""\s[-–—]\s""")

    /** [list] with [add] at the end, those it already holds (by [key]) left out; at most [MAX]. */
    fun added(list: List<Entry>, add: List<Entry>): List<Entry> {
        val seen = list.mapTo(HashSet()) { key(it) }
        val fresh = add.filter { key(it).let { k -> !k.startsWith("|") && seen.add(k) } }
        return (list + fresh).take(MAX)
    }

    /** [list] without the entries [remove] names (by [key]). */
    fun removed(list: List<Entry>, remove: Collection<Entry>): List<Entry> {
        val gone = remove.mapTo(HashSet()) { key(it) }
        return list.filter { key(it) !in gone }
    }

    /** The entry of [list] a line names ("Artist" or "Artist - Title"), or its 1-based position. */
    fun find(list: List<Entry>, ask: String): Entry? {
        ask.trim().toIntOrNull()?.let { n -> return list.getOrNull(n - 1) }
        val e = parse(ask) ?: return null
        val k = key(e)
        return list.firstOrNull { key(it) == k }
    }

    /** A hash of the list for the engine's run key; 0 when empty (an empty list changes nothing). */
    fun signature(list: List<Entry>): Int = if (list.isEmpty()) 0 else list.map { key(it) }.sorted().hashCode().let { if (it == 0) 1 else it }
}
