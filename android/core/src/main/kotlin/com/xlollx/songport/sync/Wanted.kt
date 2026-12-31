package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.data.WantedImport
import com.xlollx.songport.data.WantedMark
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * "Missing on my server": one list, without doubles, of the tracks the user's streaming playlists
 * hold and their own server (Navidrome and the other Subsonic servers, Jellyfin, Emby, Plex, Lyrion,
 * Mopidy) does not, to buy or rip. It is made from what the syncs already keep: the not found of
 * each sync's last complete run towards such a server ([SyncReport.unmatchedTracks]). A track
 * several syncs miss is one entry naming them all; two services' copies of it are one entry too
 * (same ISRC, or the same artist and title once written alike).
 *
 * The only memory of its own is [StoreData.wanted]: when each entry first showed up and whether
 * the user ticked it ("got it": hidden from then on). MusicBrainz ids come from the cache of the
 * lookups the syncs already made ([MusicBrainz.known]); this list never asks MusicBrainz anything.
 * Nothing is downloaded or bought here: it is only a list.
 */
object Wanted {
    /** The services that are the user's own server. */
    val SERVERS = setOf("subsonic", "koel", "funkwhale", "synology", "jellyfin", "emby", "plex", "lyrion", "mopidy", "kodi")

    /** The sync id of an entry sent by another device is this plus its origin ("app"): never a sync of this server. */
    const val ORIGIN_PREFIX = "origin:"
    private const val ORIGIN_NAME = "Trackhop app"
    /** The most entries one device may send, and the longest text kept of a field. */
    const val MAX_IMPORT = 5000
    const val MAX_FIELD = 300

    /**
     * Replaces what [origin] sent before with [tracks] (cleaned: blank titles dropped, texts and
     * the count cut; doubles are merged when the list is made, as for any entry). Returns how many
     * entries are kept.
     */
    /** The origin of a send from a device: "app", or "app:<device>" (letters, digits, dashes; 40 at most), so two phones never replace each other. */
    fun originOf(device: String?): String {
        val d = device.orEmpty().lowercase().replace(Regex("[^a-z0-9-]+"), "").take(40)
        return if (d.isEmpty()) "app" else "app:$d"
    }

    private const val MAX_ORIGINS = 10

    fun importFrom(store: FileStore, origin: String, tracks: List<Track>, now: Long = System.currentTimeMillis()): Int {
        val clean = tracks.filter { it.kind.isEmpty() && it.title.isNotBlank() }.take(MAX_IMPORT).map {
            WantedImport(origin, it.title.take(MAX_FIELD), it.artists.take(20).map { a -> a.take(MAX_FIELD) }, it.album.take(MAX_FIELD), it.durationMs.coerceAtLeast(0), it.isrcNorm, now)
        }
        store.update { d ->
            val others = d.wantedImports.filter { it.origin != origin }
            // At most MAX_ORIGINS devices: the one that sent longest ago makes room.
            val keep = others.groupBy { it.origin }.entries.sortedByDescending { e -> e.value.maxOf { it.at } }.take(MAX_ORIGINS - 1).flatMap { it.value }
            d.copy(wantedImports = keep + clean)
        }
        return clean.size
    }

    fun isServer(providerId: String) = providerId.substringBefore('@') in SERVERS

    /** A sync that misses the track: its id and name, and its two services (provider ids). */
    data class From(val syncId: String, val syncName: String, val source: String, val target: String)

    data class Want(
        val id: String,
        val title: String,
        val artists: List<String>,
        val album: String,
        val durationMs: Long,
        val isrc: String?,
        /** The MusicBrainz recording, when the syncs' lookups found exactly one; null otherwise. */
        val recordingMbid: String?,
        /** The recording's artists on MusicBrainz, when known. */
        val artistMbids: List<String>,
        val syncs: List<From>,
        val firstSeen: Long,
        val got: Boolean,
        /** Every key the entry answers to (its ISRCs, its artist and title): a mark saved under any of them is its own. */
        internal val keys: Set<String> = emptySet(),
        /** [isrc] was looked up in Deezer's catalogue, not given by a service ([Track.isrcDerived]). */
        val isrcDerived: Boolean = false,
    ) {
        val artistLine: String get() = artists.joinToString(", ")
        fun track() = Track(id = id, title = title, artists = artists, album = album, durationMs = durationMs, isrc = isrc, isrcDerived = isrcDerived && isrc != null)
        override fun toString() = if (artists.isEmpty()) title else "$artistLine – $title"
    }

    /** An album's entries, for the list by album: [album] is "" for the tracks whose album is not known. */
    data class Album(val artist: String, val album: String, val wants: List<Want>)

    /**
     * What a list call asks for: one sync (its id or name), one service (a sync's source or target,
     * by provider id like "jellyfin@2" or by service like "jellyfin"), entries first seen at or after
     * [since] (epoch ms), and whether the ticked ones are listed too.
     */
    data class Filter(
        val sync: String? = null,
        val service: String? = null,
        val since: Long = 0,
        val withGot: Boolean = false,
        /** [Scope.ALL]: the not found of every sync, whatever its target (issue #73); the servers' list otherwise. */
        val scope: Scope = Scope.SERVERS,
        /** Only what is missing on this target (a provider id like "spotify" or "jellyfin@2", or a service like "jellyfin"). */
        val on: String? = null,
    )

    /**
     * Whose not found are listed: [SERVERS] is "Missing on my server" (with its memory of first
     * sightings and ticks); [ALL] is every sync's, on any service, for "Export the songs not found"
     * (no memory: an entry is as old as the run that missed it, and nothing is ticked).
     */
    enum class Scope {
        SERVERS, ALL;

        companion object {
            /** By name ("servers", "all" or "everywhere"); [SERVERS] when not given, null when unknown. */
            fun of(s: String?): Scope? = when (s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }) {
                null, "servers", "server" -> SERVERS
                "all", "everywhere" -> ALL
                else -> null
            }
        }
    }

    // ------------------------------------------------------------------ the list

    /**
     * The list, sorted by artist and title ("The" left aside). [known] gives what MusicBrainz said of
     * an ISRC, from the cache only; [catalogue] completes an entry with no ISRC from what the
     * catalogue said of it before ([IsrcOracle.cached]). Neither changes an entry's id.
     */
    fun list(data: StoreData, known: (String?) -> MusicBrainz.Known? = { null }, filter: Filter = Filter(), catalogue: (Track) -> Track = { it }): List<Want> =
        // A sync that is off asks for nothing; one asked for by name is answered, off or not.
        collect(data, known, filter.scope, filter.on, catalogue, offToo = !filter.sync.isNullOrBlank()).filter { w -> keep(w, filter, data.syncs) }

    /**
     * [list] with everything this device already looked up (never a request): MusicBrainz's ids and
     * the catalogue's ISRC, album and length, whichever run found them. What the screens, the
     * exports, the folder and the server get.
     */
    fun list(env: Env, data: StoreData = env.store.data, filter: Filter = Filter()): List<Want> =
        list(data, { MusicBrainz.known(env, it) }, filter) { IsrcOracle.cached(env, it) }

    /**
     * The services something is missing on, for [Scope.ALL]: each target service (the part of a
     * provider id before '@') with how many entries miss there, most first.
     */
    fun missingOn(data: StoreData): List<Pair<String, Int>> =
        data.syncs.map { it.target.provider.substringBefore('@') }.distinct().filter { it != com.xlollx.songport.shared.SharedProvider.ID }
            .map { s -> s to collect(data, { null }, Scope.ALL, s).size }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }

    private fun sameService(p: String, s: String) = p.lowercase() == s || (!s.contains('@') && p.substringBefore('@').lowercase() == s)

    private fun keep(w: Want, f: Filter, jobs: List<SyncJob>): Boolean {
        if (!f.withGot && w.got) return false
        if (w.firstSeen < f.since) return false
        f.sync?.trim()?.takeIf { it.isNotEmpty() }?.let { s ->
            val ids = jobs.filter { it.id == s || it.name.equals(s, ignoreCase = true) }.map { it.id }.toSet()
            if (w.syncs.none { it.syncId in ids }) return false
        }
        f.service?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { s ->
            if (w.syncs.none { sameService(it.source, s) || sameService(it.target, s) }) return false
        }
        return true
    }

    /** The newest complete run of [job] that read its source: a run skipped as unchanged lists nothing and says nothing. */
    private fun lastRun(data: StoreData, job: SyncJob): SyncReport? =
        data.reports.firstOrNull { it.jobId == job.id && !it.partial && it.ok && (it.sourceCount > 0 || it.sourceEmpty) }

    private class Item(val track: Track, val from: From, val seen: Long)

    private fun collect(data: StoreData, known: (String?) -> MusicBrainz.Known?, scope: Scope = Scope.SERVERS, on: String? = null, catalogue: (Track) -> Track = { it }, offToo: Boolean = false): List<Want> {
        val items = ArrayList<Item>()
        val target = on?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        for (job in data.syncs) {
            if (!job.enabled && !offToo) continue
            if (scope == Scope.SERVERS && !isServer(job.target.provider)) continue
            if (target != null && !sameService(job.target.provider, target)) continue
            val run = lastRun(data, job) ?: continue
            val ignored = job.ignoredSourceIds.toHashSet()
            val from = From(job.id, job.name, job.source.provider, job.target.provider)
            // A song the server refused when added (#95) is on it: not one to get.
            for (t in run.unmatchedTracks) if (t.kind.isEmpty() && t.title.isNotBlank() && t.id !in ignored && t.id !in run.rejected) items += Item(t, from, run.startedEpoch)
        }
        // What other devices sent (the phone's own missing list): entries of the servers' list, tagged by their origin.
        if (scope == Scope.SERVERS && target == null) for (i in data.wantedImports) {
            if (i.title.isBlank()) continue
            val t = Track(id = "import:${i.origin}:${i.title}", title = i.title, artists = i.artists, album = i.album, durationMs = i.durationMs, isrc = i.isrc)
            items += Item(t, From(ORIGIN_PREFIX + i.origin, ORIGIN_NAME, i.origin, "server"), i.at)
        }
        // Union by key: the same ISRC, or the same artist and title, is one entry.
        val parent = IntArray(items.size) { it }
        fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        val firstWith = HashMap<String, Int>()
        val keys = items.map { keysOf(it.track) }
        keys.forEachIndexed { i, ks -> ks.forEach { k -> firstWith.putIfAbsent(k, i)?.let { j -> parent[root(i)] = root(j) } } }
        val groups = items.indices.groupBy { root(it) }.values
        return groups.map { idx ->
            val members = idx.map { items[it] }
            val tracks = members.map { it.track }
            // The fullest copy names the entry; what it lacks comes from the others.
            // A service's own ISRC before one looked up in the catalogue.
            val best = tracks.maxBy { (if (it.isrcNorm != null) (if (it.isrcDerived) 4 else 8) else 0) + (if (it.album.isNotBlank()) 2 else 0) + (if (it.durationMs > 0) 1 else 0) }
            // None of the runs kept an ISRC: what the catalogue said of the song since (a later run, a
            // run stopped half way, an entry older than the lookups). Its id stays the one it had.
            val isrcFrom = tracks.firstOrNull { it.isrcNorm != null && !it.isrcDerived } ?: best.takeIf { it.isrcNorm != null } ?: tracks.firstOrNull { it.isrcNorm != null }
                ?: catalogue(best).takeIf { it.isrcNorm != null }
            val isrc = isrcFrom?.isrcNorm
            val allKeys = idx.flatMap { keys[it] }.toSet()
            val id = tracks.mapNotNull { it.isrcNorm }.minOrNull()?.let { "isrc:$it" } ?: allKeys.filter { it.startsWith("t:") }.min()
            // The memory is the servers' list's: the other services' not found have none.
            val mark = if (scope != Scope.SERVERS) null else data.wanted[id] ?: allKeys.firstNotNullOfOrNull { data.wanted[it] }
            val mb = (tracks.mapNotNull { it.isrcNorm } + listOfNotNull(isrc)).distinct().mapNotNull { known(it) }
            val recordings = mb.flatMap { it.recordings }.distinct()
            Want(
                id = id,
                title = best.title,
                artists = best.artists,
                album = best.album.ifBlank { tracks.firstOrNull { it.album.isNotBlank() }?.album ?: isrcFrom?.album.orEmpty() },
                durationMs = best.durationMs.takeIf { it > 0 } ?: tracks.firstOrNull { it.durationMs > 0 }?.durationMs ?: isrcFrom?.durationMs ?: 0,
                isrc = isrc,
                recordingMbid = recordings.singleOrNull(),
                artistMbids = mb.flatMap { it.artists }.distinct(),
                syncs = members.map { it.from }.distinctBy { it.syncId },
                firstSeen = mark?.firstSeen ?: members.minOf { it.seen },
                got = mark?.got == true,
                keys = allKeys + id,
                isrcDerived = isrcFrom?.isrcDerived == true,
            )
        }.sortedByKeys { listOf(sortKey(it.artistLine), sortKey(it.title)) }
    }

    private fun sortKey(s: String) = Matcher.stripDiacritics(s).lowercase().removePrefix("the ")

    /** Sorted by what [keys] says of each, asked once: a list of thousands compares tens of thousands of times, and each key is made with regexes. */
    private fun <T> List<T>.sortedByKeys(keys: (T) -> List<String>): List<T> =
        map { it to keys(it) }.sortedWith { a, b -> a.second.indices.firstNotNullOfOrNull { i -> a.second[i].compareTo(b.second[i]).takeIf { it != 0 } } ?: 0 }.map { it.first }

    /** The keys a track answers to: its ISRC, and its first artist with its title (versions kept apart: a live is not the studio take). */
    internal fun keysOf(t: Track): Set<String> {
        val out = LinkedHashSet<String>()
        t.isrcNorm?.let { out += "isrc:$it" }
        out += "t:" + titleKey(t)
        return out
    }

    /**
     * What a song is kept by where it is: the ids of these lists, and what holds a song of a playlist in its place. Read as before 2.6.0
     * ([Marks]); to say of two names that they are one song and take it, [sameNames].
     */
    internal fun titleKey(t: Track): String = key(t, Matcher::keptArtist, Matcher::keptTitle)

    /** The same first artist, title and version, letter for letter: "か" is not "が". */
    internal fun sameNames(a: Track, b: Track): Boolean = titleKey(a) == titleKey(b) && nameKey(a) == nameKey(b)

    /** [titleKey] by the names as they are compared now. Not to be written down. */
    internal fun nameKey(t: Track): String = key(t, Matcher::normalizeArtist, Matcher::normalizeTitle)

    private fun key(t: Track, plainArtist: (String) -> String, plainTitle: (String) -> String): String {
        val first = t.artists.firstOrNull().orEmpty()
        val artist = plainArtist(Matcher.primaryArtist(first) ?: first)
        val title = plainTitle(t.title).ifBlank { t.title.trim().lowercase() }
        val version = (Matcher.versionMarkers(t.title) - setOf("remaster", "mono", "stereo")).sorted().joinToString(" ")
        return "$artist|$title" + if (version.isEmpty()) "" else "|$version"
    }

    /** The list by album: one group per artist and album, the tracks without an album last for their artist. */
    fun albums(wants: List<Want>): List<Album> =
        wants.groupBy { Matcher.normalizeArtist(it.artists.firstOrNull().orEmpty()) to Matcher.normalizeTitle(it.album) }
            .map { (_, ws) -> Album(ws.first().artistLine, ws.firstOrNull { it.album.isNotBlank() }?.album.orEmpty(), ws) }
            .sortedByKeys { listOf(sortKey(it.artist), if (it.album.isEmpty()) "1" else "0", sortKey(it.album)) }

    /** A song on the page: [syncs] are those its heading does not say; [since] is null where it is the heading's. */
    data class Row(val want: Want, val syncs: List<From>, val since: LocalDate?)

    /** A heading of the page and its songs: [sync], or in the view by album [album]. [since] is the day most of them were first missed. */
    data class Section(val key: String, val sync: From?, val album: Album?, val since: LocalDate, val rows: List<Row>)

    /**
     * [wants] as the page shows them: each song once, under the first of the syncs that miss it (their order is
     * [data]'s, what other devices sent last), or under [only] (a sync's id or name) when the page was opened from
     * it; or by album, where a song names its syncs if the list has more than one.
     */
    fun sections(wants: List<Want>, data: StoreData, byAlbum: Boolean = false, only: String? = null, zone: ZoneId = ZoneId.systemDefault()): List<Section> {
        fun day(w: Want) = Instant.ofEpochMilli(w.firstSeen).atZone(zone).toLocalDate()
        fun section(key: String, sync: From?, album: Album?, ws: List<Want>, others: (Want) -> List<From>): Section {
            val days = ws.map { day(it) }
            val since = days.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).first().key
            return Section(key, sync, album, since, ws.mapIndexed { i, w -> Row(w, others(w), days[i].takeIf { it != since }) })
        }
        if (byAlbum) {
            val several = wants.asSequence().flatMap { it.syncs }.map { it.syncId }.distinct().take(2).count() > 1
            return albums(wants).map { a -> section("album:" + a.wants.first().id, null, a, a.wants) { if (several) it.syncs else emptyList() } }
        }
        val asked = only?.trim()?.takeIf { it.isNotEmpty() }?.let { s -> data.syncs.filter { it.id == s || it.name.equals(s, ignoreCase = true) }.map { it.id }.toSet() }.orEmpty()
        fun home(w: Want) = w.syncs.firstOrNull { it.syncId in asked } ?: w.syncs.first()
        val order = data.syncs.withIndex().associate { (i, j) -> j.id to i }
        return wants.groupBy { home(it).syncId }.entries.sortedBy { order[it.key] ?: Int.MAX_VALUE }
            .map { (id, ws) -> section("sync:$id", home(ws.first()), null, ws) { w -> w.syncs.filter { it.syncId != id } } }
    }

    /**
     * "Save as File playlist" (issue #73): a new playlist of the File service named [name] (a name
     * already taken gets " (2)"), holding [wants] in their order, to sync on to any service. Never a
     * playlist on the service the songs are missing on: only File. Returns the playlist made.
     */
    suspend fun saveAsFilePlaylist(env: Env, name: String, wants: List<Want>): Playlist {
        val clean = name.trim().ifEmpty { throw IllegalArgumentException("The playlist needs a name.") }
        val pl = LocalFilesProvider.createPlaylist(env, clean, "")
        val tracks = wants.map { it.track() }
        if (tracks.isNotEmpty()) LocalFilesProvider.addTracks(env, pl.id, tracks)
        return pl.copy(trackCount = LocalFilesProvider.tracks(env, pl.id).size)
    }

    // ------------------------------------------------------------------ memory

    /**
     * Brings the memory up to date with the syncs' last runs: a new entry gets today as its first
     * sighting, an entry no longer missing is forgotten (back later, it is news again). Returns the
     * new entries; none the first time ever, when everything already missing is old news. What only a sync
     * that is off misses keeps its date and its tick, and is no news: turned on again, the list is as it was.
     */
    fun refresh(store: FileStore, now: Long = System.currentTimeMillis(), known: (String?) -> MusicBrainz.Known? = { null }): List<Want> {
        var added: List<Want> = emptyList()
        store.update { d ->
            val first = d.wantedSince == 0L
            val news = ArrayList<Want>()
            val marks = HashMap<String, WantedMark>()
            val used = HashSet<String>()
            val on = d.syncs.filter { it.enabled }.mapTo(HashSet()) { it.id }
            for (w in collect(d, known, offToo = true)) {
                val from = (listOf(w.id) + w.keys).firstOrNull { it in d.wanted }
                if (from != null) used += from
                marks[w.id] = from?.let { d.wanted.getValue(it).copy(until = 0) } ?: WantedMark(if (first) w.firstSeen else now).also { if (!first && w.syncs.any { it.syncId in on }) news += w.copy(firstSeen = now) }
            }
            added = news
            // A backup's "got it", until its sync has run here.
            d.wanted.forEach { (id, m) -> if (m.until > now && id !in used && id !in marks) marks[id] = m }
            if (!first && marks == d.wanted) d else d.copy(wanted = marks, wantedSince = if (first) now else d.wantedSince)
        }
        return added
    }

    /** The syncs whose missing songs are on the servers' list. When it changes (one turned off or on, or deleted), what was saved or sent is out of date. */
    fun counted(data: StoreData): String = data.syncs.filter { it.enabled && isServer(it.target.provider) }.map { it.id }.sorted().joinToString(",")

    /** Ticks ([got]) or unticks the entries with these ids; returns how many changed. */
    fun mark(store: FileStore, ids: Collection<String>, got: Boolean): Int {
        var changed = 0
        store.update { d ->
            val wanted = ids.toSet()
            val marks = d.wanted.toMutableMap()
            changed = 0
            for (w in collect(d, { null }, offToo = true)) {
                if (w.id !in wanted || w.got == got) continue
                w.keys.forEach { marks.remove(it) }
                marks[w.id] = WantedMark(w.firstSeen, got)
                changed++
            }
            if (changed == 0) d else d.copy(wanted = marks)
        }
        return changed
    }

    /**
     * A "since" as a call writes it: epoch milliseconds, a date ("2026-11-01", UTC) or a span back
     * from [now] ("24h", "7d", "2w"). Null when it is none of these.
     */
    fun parseSince(s: String?, now: Long = System.currentTimeMillis()): Long? {
        val v = s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        v.toLongOrNull()?.let { return it }
        Regex("""(\d+)\s*([hdw])""").matchEntire(v)?.let { m ->
            val n = m.groupValues[1].toLong()
            return now - n * when (m.groupValues[2]) { "h" -> 3_600_000L; "d" -> 86_400_000L; else -> 7 * 86_400_000L }
        }
        return runCatching { LocalDate.parse(v).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
    }

    // ------------------------------------------------------------------ formats

    /**
     * The ways out: JSON (everything), CSV (Trackhop and spreadsheets read it back), M3U, plain
     * "Artist - Title" text, and Lidarr's "Custom List" import list.
     */
    enum class Format(val ext: String, val mime: String) {
        JSON("json", "application/json"),
        CSV("csv", "text/csv"),
        /** `artist,title,album,length`: the length in whole seconds, one row per track (generic list readers take it). */
        SIMPLE_CSV("csv", "text/csv"),
        M3U("m3u", "audio/x-mpegurl"),
        TEXT("txt", "text/plain"),
        /**
         * Lidarr's Settings › Import Lists › "Custom List": a GET of the list's URL answered with a
         * JSON array of artists, `[{"MusicBrainzId": "<artist MBID>"}]` (Lidarr's CustomImport reads
         * only that field and ignores the rest; ArtistName is for people reading it). Only artists
         * whose MusicBrainz id is known: Lidarr adds artists, not single tracks.
         */
        LIDARR("json", "application/json"),
        ;

        fun encode(wants: List<Want>): String = when (this) {
            JSON -> json(wants).toString()
            CSV -> csv(wants)
            SIMPLE_CSV -> simpleCsv(wants)
            M3U -> PlaylistFiles.toM3u(wants.map { it.track() })
            TEXT -> PlaylistFiles.toText(wants.map { it.track() })
            LIDARR -> lidarr(wants).toString()
        }

        /**
         * [encode], with Lidarr's list completed by name where no ISRC led to an artist's id
         * ([lidarr] with an [Env]): what the app, the server, the API and the CLI download.
         */
        suspend fun export(env: Env, wants: List<Want>): Export =
            if (this == LIDARR) lidarr(env, wants).let { Export(it.json.toString(), it.leftOut) } else Export(encode(wants), 0)

        /** [export] asking nothing: Lidarr's artists as earlier lookups found them ([lidarrKnown]). At once. */
        fun exportKnown(env: Env, wants: List<Want>): Export =
            if (this == LIDARR) lidarrKnown(env, wants).let { Export(it.json.toString(), it.leftOut) } else Export(encode(wants), 0)

        companion object {
            /** By name ("csv", "simple" or "simple_csv", "text" or "txt", "lidarr"…); JSON when not given, null when unknown. */
            fun of(s: String?): Format? {
                val v = s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return JSON
                return entries.firstOrNull { it.name.lowercase() == v } ?: when (v) {
                    "txt" -> TEXT
                    "simple", "simple-csv", "simplecsv" -> SIMPLE_CSV
                    else -> null
                }
            }
        }
    }

    fun json(w: Want): JsonObject = buildJsonObject {
        put("id", w.id)
        put("artist", w.artistLine)
        put("artists", buildJsonArray { w.artists.forEach { add(it) } })
        put("title", w.title)
        put("album", w.album)
        put("durationMs", w.durationMs)
        put("isrc", w.isrc?.let { JsonPrimitive(it) } ?: JsonNull)
        if (w.isrcDerived && w.isrc != null) put("isrcDerived", true)
        put("musicBrainzId", w.recordingMbid?.let { JsonPrimitive(it) } ?: JsonNull)
        put("artistMusicBrainzIds", buildJsonArray { w.artistMbids.forEach { add(it) } })
        put("syncs", buildJsonArray {
            w.syncs.forEach { f -> add(buildJsonObject { put("id", f.syncId); put("name", f.syncName); put("source", f.source); put("target", f.target) }) }
        })
        put("firstSeen", w.firstSeen)
        put("got", w.got)
    }

    fun json(wants: List<Want>): JsonArray = JsonArray(wants.map { json(it) })

    /** A file to save: its text, and for Lidarr's list how many artists it leaves out for want of a MusicBrainz id. */
    data class Export(val text: String, val leftOut: Int)

    /** Lidarr's list and the number of artists left out of it (no MusicBrainz id, or a name shared by several artists). */
    data class LidarrList(val json: JsonArray, val leftOut: Int)

    /**
     * Lidarr's list ([lidarr]), and for the entries whose recording led to no artist (no ISRC, or
     * one MusicBrainz does not know) their first artist found on MusicBrainz by exact name
     * ([MusicBrainz.artistByName]: a name several artists share is told apart by the entry's album,
     * or left out). One line in the log says how many artists stay out. [lookUp] false asks nothing
     * (what earlier lookups found still counts).
     */
    suspend fun lidarr(env: Env, wants: List<Want>, lookUp: Boolean = IsrcOracle.enabled, budgetMs: Long = 60_000, log: Boolean = true): LidarrList {
        // Lidarr fetches the list itself and waits so long: names not asked in time are asked on the next fetch (remembered meanwhile).
        val until = System.currentTimeMillis() + budgetMs
        return lidarrWith(env, wants, log) { name, albums ->
            // Out of time (or not to ask): what an earlier export or run already found.
            if (!lookUp || System.currentTimeMillis() > until) MusicBrainz.artistByNameKnown(env, name, albums) else try {
                MusicBrainz.artistByName(env, name, albums)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * Lidarr's list with the artists found by name before ([MusicBrainz.artistByNameKnown]), asking
     * nothing: for the folder, rewritten after every sync. The names are asked by the exports, the
     * API and the runs to a personal server.
     */
    fun lidarrKnown(env: Env, wants: List<Want>): LidarrList = lidarrWith(env, wants, log = false) { name, albums -> MusicBrainz.artistByNameKnown(env, name, albums) }

    private inline fun lidarrWith(env: Env, wants: List<Want>, log: Boolean, resolve: (String, Set<String>) -> String?): LidarrList {
        val known = byIsrc(wants)
        val names = known.values.mapTo(HashSet()) { Matcher.normalizeArtist(it.name) }
        // Each artist once, with the albums of their entries. The name as the source wrote it is asked
        // first ("Nick Cave & The Bad Seeds", never "Nick Cave"), its first name only when it is not one.
        // A credit of several people ("Guè, ANNA, Sfera Ebbasta") is never asked whole: its first name is.
        val missing = LinkedHashMap<String, Triple<String, MutableSet<String>, IntArray>>()
        for (w in wants) {
            if (w.artistMbids.isNotEmpty()) continue
            val name = w.artists.firstOrNull()?.let { credits(it).first() }.orEmpty()
            val n = Matcher.normalizeArtist(name)
            if (n.isBlank() || n in names || Matcher.primaryArtist(name)?.let { Matcher.normalizeArtist(it) in names } == true) continue
            missing.getOrPut(n) { Triple(name, LinkedHashSet(), IntArray(1)) }.apply { if (w.album.isNotBlank()) second.add(w.album); third[0]++ }
        }
        val extra = LinkedHashMap<String, Pick>()
        var leftOut = 0
        for ((whole, albums, entries) in missing.values) {
            var name = whole
            var id = resolve(whole, albums)
            val first = if (id == null) Matcher.primaryArtist(whole) else null
            if (first != null) { name = first; id = resolve(first, albums) }
            if (id == null) { leftOut++; continue }
            if (id !in known) extra.getOrPut(id) { Pick(id, name, byIsrc = false) }.entries += entries[0]
        }
        val (kept, namesakes) = oneByName(known.values + extra.values)
        leftOut += namesakes
        if (log && (missing.isNotEmpty() || namesakes > 0)) env.log("wanted", "Lidarr list: ${kept.count { it.byIsrc }} artists by ISRC, ${kept.count { !it.byIsrc }} by name, $leftOut left out (no MusicBrainz id, or a namesake)")
        return LidarrList(lidarrJson(kept), leftOut)
    }

    fun lidarr(wants: List<Want>): JsonArray = lidarrJson(oneByName(byIsrc(wants).values).first)

    /** An artist of Lidarr's list and what led to it: its entries, and those of them whose ISRC a service gave and names one recording. */
    private class Pick(val id: String, val name: String, val byIsrc: Boolean, var entries: Int = 0, var strong: Int = 0)

    /** The artists the entries' ISRCs led to, each once, named by the entry's credit (never the whole of a credit of several). */
    private fun byIsrc(wants: List<Want>): LinkedHashMap<String, Pick> {
        val seen = LinkedHashMap<String, Pick>()
        for (w in wants) {
            val names = w.artists.flatMap { credits(it) }.distinct()
            w.artistMbids.forEachIndexed { i, id ->
                val p = seen.getOrPut(id) { Pick(id, (if (w.artistMbids.size == 1) names.firstOrNull() else names.getOrNull(i)).orEmpty(), byIsrc = true) }
                p.entries++
                if (w.isrc != null && !w.isrcDerived && w.recordingMbid != null) p.strong++
            }
        }
        return seen
    }

    /**
     * One id per name: two ids under one name are mostly a wrong ISRC (a cover, a namesake), and
     * Lidarr would add the wrong artist. The one with the most evidence stays (by ISRC before by
     * name, then the service's own ISRCs, then the most entries); both stay only when each has a
     * service's ISRC of one recording behind it (two real namesakes). The kept, and how many went.
     */
    private fun oneByName(picks: Collection<Pick>): Pair<List<Pick>, Int> {
        val keep = HashSet<String>()
        for (g in picks.groupBy { Matcher.normalizeArtist(it.name).ifEmpty { "\u0000" + it.id } }.values) {
            val strong = g.filter { it.byIsrc && it.strong > 0 }
            if (g.size > 1 && strong.size > 1) strong.mapTo(keep) { it.id }
            else keep += g.maxWith(compareBy<Pick>({ it.byIsrc }, { it.strong }, { it.entries })).id
        }
        val kept = picks.filter { it.id in keep }
        return kept to picks.size - kept.size
    }

    private fun lidarrJson(picks: List<Pick>) = JsonArray(picks.map { p -> buildJsonObject { put("MusicBrainzId", p.id); if (p.name.isNotEmpty()) put("ArtistName", p.name) } })

    /** Where a credit plainly names several people: "A, B", "A; B", "A / B", "A feat. B", "A x B", "A vs. B". ("&" and "and" are often one act's.) */
    private val CREDIT_SPLIT = Regex("""\s*[,;、，]\s*|\s+/\s+|\s+(?:feat\.?|ft\.?|featuring|with|vs\.?|x)\s+""", RegexOption.IGNORE_CASE)
    /** A piece of a credit that is a role, not an artist: "Mixed By: Harvey Goldberg". */
    private val CREDIT_ROLE = Regex("""^(?:(?:re)?mixed|produced|prod\.?|arranged|remastered|written)\s+by\b""", RegexOption.IGNORE_CASE)

    /**
     * The people of an artist field, the main one first: "Guè, ANNA, Sfera Ebbasta" is three,
     * "Bronski Beat, Mixed By: Harvey Goldberg" is Bronski Beat. One name stays whole: "Tyler, The
     * Creator", "Sammy Davis, Jr.", "Earth, Wind & Fire", "Of Monsters and Men".
     */
    internal fun credits(field: String): List<String> {
        val parts = field.split(CREDIT_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2 || Matcher.oneAct(field) || parts.drop(1).any { it.startsWith("the ", ignoreCase = true) || it.trimEnd('.').length <= 2 }) return listOf(field.trim())
        return parts.filterNot { CREDIT_ROLE.containsMatchIn(it) }.ifEmpty { parts.take(1) }
    }

    /** `artist,title,album,length` (seconds, rounded; empty when unknown), CRLF rows, CSV quoting. */
    internal fun simpleCsv(wants: List<Want>): String = buildString {
        append("artist,title,album,length\r\n")
        for (w in wants) {
            val secs = if (w.durationMs > 0) ((w.durationMs + 500) / 1000).toString() else ""
            append(listOf(w.artistLine, w.title, w.album, secs).joinToString(",") { CsvCodec.quote(it) }).append("\r\n")
        }
    }

    private fun csv(wants: List<Want>): String = buildString {
        // The first five columns are the playlist CSV's: Trackhop (and other tools) read the file back as a playlist.
        append("title,artist,album,duration_ms,isrc,musicbrainz_id,syncs,first_seen\r\n")
        for (w in wants) {
            val day = Instant.ofEpochMilli(w.firstSeen).atOffset(ZoneOffset.UTC).toLocalDate().toString()
            append(listOf(w.title, w.artistLine, w.album, if (w.durationMs > 0) w.durationMs.toString() else "", w.isrc.orEmpty(), w.recordingMbid.orEmpty(), w.syncs.joinToString("; ") { it.syncName }, day)
                .joinToString(",") { CsvCodec.quote(it) }).append("\r\n")
        }
    }
}
