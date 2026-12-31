package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A playlist for a DJ program, made only of the person's own files: a rekordbox XML, a Serato crate or a Traktor
 * .nml, and beside it the list of the songs with no file. Where a file is, is said by what the person has here
 * already (a library imported into File, an M3U of paths) or by their own server (Navidrome with real paths,
 * Jellyfin, Emby, Plex…); a path is never guessed, nothing is opened, nothing is downloaded. No tempo or key is
 * written: the DJ program works them out from the files.
 *
 * rekordbox: "XML file format for playlists sharing" (rekordbox.com/en/support/developer). Serato and Traktor
 * publish none: only the parts are written that their own files have and that open readers agree on, see
 * [DjFiles] and [TraktorNml].
 */
object DjExport {
    /** What a Mac calls its own disk until its owner changes it. */
    const val MAC_DISK = TraktorNml.MAC_DISK

    enum class Format(val id: String, val label: String, val ext: String) {
        REKORDBOX("rekordbox", "rekordbox", "xml"), SERATO("serato", "Serato", "crate"), TRAKTOR("traktor", "Traktor", "nml");
        companion object { fun of(id: String?): Format? = entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } }
    }

    /** One song of the playlist and what is known of its file: [path] whole ("C:/Music/a.mp3", "/Music/a.mp3") or, when it is not [whole], from some folder on. Null: no file. */
    class Song(val track: Track, val file: Track?, val path: String?) { val whole: Boolean get() = path != null && isWhole(path) }

    /** What [look] found, before any choice of format or folder. */
    class Found(val name: String, val songs: List<Song>) {
        val withFile: Int get() = songs.count { it.whole }
        /** Songs whose path starts at some folder nobody names: in only once the person says which ([Folders]). */
        val inPart: Int get() = songs.count { it.path != null && !it.whole }
        /** The folder all the whole paths are in ("C:/Music"), empty when they share none: what a change of folder starts from. */
        fun commonFolder(): String {
            val all = songs.filter { it.whole }.map { it.path!!.split('/').dropLast(1) }
            var n = 0
            val first = all.firstOrNull() ?: return ""
            while (n < first.size && all.all { it.size > n && it[n] == first[n] }) n++
            return first.take(n).joinToString("/")
        }
    }

    /**
     * The same music in another place on the DJ computer: [from], the folder as the paths have it (empty: the paths
     * that are not whole start there), and [to], the same folder there. [IllegalArgumentException] when [to] is no whole folder.
     */
    class Folders(from: String, to: String) {
        private val from = folder(from)
        private val to = folder(to)
        val given: Boolean get() = to.isNotEmpty()
        init { require(this.to.isEmpty() || this.to == "/" || isWhole(this.to + "/")) { NOT_A_FOLDER } }

        internal fun apply(path: String): String? {
            if (!given) return path.takeIf(::isWhole)
            val base = if (to == "/") "" else to
            if (from.isEmpty()) return if (isWhole(path)) path else "$base/$path"
            val lead = if (from == "/") "/" else "$from/"
            return (if (path.startsWith(lead, ignoreCase = from.getOrNull(1) == ':')) "$base/" + path.substring(lead.length) else path).takeIf(::isWhole)
        }

        companion object {
            const val NOT_A_FOLDER = "Write the whole folder, for example C:\\Music or /Users/you/Music."
            private fun folder(s: String): String {
                val f = s.trim().replace('\\', '/').trimEnd('/')
                return if (f.isEmpty() && s.isNotBlank()) "/" else if (f.isEmpty()) "" else clean("$f/x")?.removeSuffix("/x") ?: throw IllegalArgumentException(NOT_A_FOLDER)
            }
        }
    }

    /** The files made, the songs that are [inside] and those [without] a file, in the playlist's order. */
    class Made(val name: String, val files: List<Pair<String, ByteArray>>, val inside: Int, val without: List<Track>) {
        /** All of it in one .zip, with the list of the songs without a file as [list].txt when there are any. */
        fun zip(list: String): ByteArray = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
                files.forEach { (n, b) -> put(n, b) }
                if (without.isNotEmpty()) put(CsvCodec.safeName(list) + ".txt", PlaylistFiles.toText(without).toByteArray())
            }
        }.toByteArray()
    }

    /**
     * Where the file of each of the [tracks] is: said by the song itself, by a song of [here] (what File holds), or by
     * one of the person's own [servers], asked song by song. A match the rules are not sure of is no file: a wrong version in a set is worse than one missing.
     */
    suspend fun look(ctx: Env, name: String, from: MusicProvider?, tracks: List<Track>, servers: List<MusicProvider> = emptyList(), here: List<Track> = located(ctx), onProgress: (Int, Int) -> Unit = { _, _ -> }): Found {
        fun said(t: Track, by: MusicProvider?) = clean(t.path)?.takeIf { isWhole(it) || !makesUp(t, by) }
        val index = lazy { Matcher.TrackIndex(here.filter { t -> clean(t.path)?.let(::isWhole) == true }) }
        val parts = lazy { Matcher.TrackIndex(here.filter { t -> said(t, null)?.let { !isWhole(it) } == true }) }
        val songs = tracks.filter { it.title.isNotBlank() }.let { list ->
            list.mapIndexed { i, t ->
                onProgress(i, list.size)
                val own = said(t, from)?.let { Song(t, t, it) }
                if (own?.whole == true) return@mapIndexed own
                fun of(f: Track?, by: MusicProvider?) = f?.let { said(it, by) }?.let { Song(t, f, it) }
                of(index.value.best(t, Matcher.REVIEW_THRESHOLD), null)
                    ?: servers.firstNotNullOfOrNull { s -> if (s.id == from?.id) null else of(ask(ctx, s, t), s)?.takeIf { it.whole } }
                    ?: own ?: of(parts.value.best(t, Matcher.REVIEW_THRESHOLD), null) ?: Song(t, null, null)
            }.also { onProgress(list.size, list.size) }
        }
        return Found(name, songs)
    }

    /** The person's own servers that say where a song's file is, those connected. */
    fun servers(ctx: Env): List<MusicProvider> = Providers.connectors().filter { it.matchesByPath && it.isConnected(ctx) }

    /** What File holds with a path, every playlist of it: an imported library, lists of paths. Dated backups left out, their paths may be old. */
    fun located(ctx: Env): List<Track> = LocalFilesProvider.locatedTracks(ctx)

    private suspend fun ask(ctx: Env, server: MusicProvider, t: Track): Track? {
        // Once more after a stumble; a server that is down stops it all, rather than call every song missing.
        val found = try { server.search(ctx, t) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { kotlinx.coroutines.delay(500); server.search(ctx, t) }
        return Matcher.bestScored(t, found.filter { clean(it.path) != null }, Matcher.REVIEW_THRESHOLD)?.track
    }

    /**
     * True for a path that says nothing of where the file is: Navidrome and others of its kind make one up from the
     * tags unless told to report the real one, and only the real one is whole.
     */
    private fun makesUp(t: Track, by: MusicProvider?) = by?.serviceId == "subsonic" || t.idOn?.startsWith("subsonic:") == true || PathMatch.synthetic(t.path)

    /** Thrown by [make] when no song has a file. */
    class Nothing(val songs: Int) : IllegalArgumentException("None of the $songs songs has a file of yours that Trackhop knows the place of.")

    /** The files for [format]. [disk]: what the Mac's own disk is called, which Traktor writes in every path. */
    fun make(found: Found, format: Format, folders: Folders = Folders("", ""), disk: String = TraktorNml.MAC_DISK): Made {
        val inside = ArrayList<Pair<Song, String>>()
        val without = ArrayList<Track>()
        for (s in found.songs) {
            val p = s.path?.let(folders::apply)
            if (p == null || format == Format.TRAKTOR && p.split('/').any { it.startsWith(":") }) without += s.track else inside += s to p
        }
        if (inside.isEmpty()) throw Nothing(found.songs.size)
        val title = found.name.trim().ifEmpty { "Playlist" }
        val file = CsvCodec.safeName(title)
        val files = when (format) {
            Format.REKORDBOX -> listOf("$file.xml" to rekordbox(title, inside).toByteArray())
            Format.TRAKTOR -> listOf("$file.nml" to traktor(title, inside, disk.trim().ifEmpty { TraktorNml.MAC_DISK }).toByteArray())
            Format.SERATO -> {
                // Two percent signs in a crate's name mean a crate inside another.
                val crate = file.replace(Regex("%{2,}"), "%") + ".crate"
                val disks = inside.map { diskOf(it.second) }.groupBy({ it.first }, { it.second })
                disks.map { (d, paths) -> (if (disks.size == 1) "" else CsvCodec.safeName(d.ifEmpty { "Computer" }) + "/") + crate to crate(paths.distinct()) }
            }
        }
        return Made(file, files, inside.size, without)
    }

    // ---------------------------------------------------------------- paths

    /** True for a path that starts at a disk: "C:/…", "/…". */
    internal fun isWhole(path: String): Boolean = path.startsWith("/") || DRIVE.containsMatchIn(path)

    private val DRIVE = Regex("""^[A-Za-z]:/""")
    private val SCHEME = Regex("""^[A-Za-z][\w+.-]+:""")
    private const val MAX_PATH = 4096

    /**
     * [raw] with "/" between the folders and nothing else changed, or null for what is not a file of a disk: a web
     * address, a shared folder of the network (DJ programs know only disks), a path that goes up, control characters.
     */
    internal fun clean(raw: String?): String? {
        var p = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_PATH } ?: return null
        if (p.startsWith("file:", ignoreCase = true)) {
            p = p.substring(5)
            if (p.startsWith("//")) {
                val host = p.substring(2).substringBefore('/')
                if (host.isNotEmpty() && !host.equals("localhost", ignoreCase = true)) return null
                p = p.substring(2 + host.length)
            }
            p = PathMatch.decoded(p)
            // "file:///C:/Music" has a "/" in front of the disk.
            if (p.startsWith("/") && DRIVE.containsMatchIn(p.substring(1).replace('\\', '/'))) p = p.substring(1)
        } else if (SCHEME.containsMatchIn(p)) return null
        if (p.startsWith("\\\\") || p.startsWith("//")) return null
        // A "\" separates folders on Windows only: on the others it is a letter like any other.
        if (!p.startsWith("/")) p = p.replace('\\', '/')
        if (p.any { it.code < 32 || it.code == 127 || it.code >= 0xFFFE }) return null
        val lead = if (p.startsWith("/")) "/" else ""
        val parts = p.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." } || p.endsWith("/") || parts.size == 1 && parts[0].endsWith(":")) return null
        return (lead + parts.joinToString("/")).let { if (DRIVE.containsMatchIn(it)) it[0].uppercase() + it.substring(1) else it }
    }

    /** The disk of a whole [path] and the rest from its root: "C:" and "Music/a.mp3"; a Mac's other disks are in /Volumes; "" is the computer's own. */
    private fun diskOf(path: String): Pair<String, String> = when {
        DRIVE.containsMatchIn(path) -> path.substring(0, 2) to path.substring(3)
        path.startsWith("/Volumes/") && path.count { it == '/' } > 2 -> path.substring(9).let { it.substringBefore('/') to it.substringAfter('/') }
        else -> "" to path.substring(1)
    }

    // ---------------------------------------------------------------- writing

    /** What is written of a song: its file's own words, the playlist's where the file has none. */
    private fun Song.told(): Track = file?.takeIf { it.title.isNotBlank() && it !== track }?.let { f ->
        f.copy(artists = f.artists.ifEmpty { track.artists }, album = f.album.ifBlank { track.album }, durationMs = if (f.durationMs > 0) f.durationMs else track.durationMs, year = if (f.year > 0) f.year else track.year, genre = f.genre.ifBlank { track.genre })
    } ?: track

    private fun a(name: String, value: String): String = " $name=\"${PlaylistFiles.xmlAttr(value)}\""
    /** A path is written letter by letter: two spaces in a file's name are two. */
    private fun exact(name: String, path: String): String = " $name=\"${PlaylistFiles.escapeXml(path)}\""
    private fun seconds(t: Track): String = Math.round(t.durationMs / 1000.0).toString()

    private fun rekordbox(name: String, songs: List<Pair<Song, String>>): String = buildString {
        val ids = LinkedHashMap<String, Int>()
        val first = LinkedHashMap<Int, Pair<Song, String>>()
        for (s in songs) ids.getOrPut(s.second) { (ids.size + 1).also { first[it] = s } }
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<DJ_PLAYLISTS Version=\"1.0.0\">\n  <PRODUCT Name=\"Trackhop\" Version=\"1.0\" Company=\"Trackhop\"/>\n")
        append("  <COLLECTION Entries=\"${first.size}\">\n")
        for ((id, s) in first) {
            val t = s.first.told()
            append("    <TRACK").append(a("TrackID", id.toString())).append(a("Name", t.title)).append(a("Artist", t.artistLine)).append(a("Album", t.album))
            if (t.genre.isNotBlank()) append(a("Genre", t.genre))
            if (t.composer.isNotBlank()) append(a("Composer", t.composer))
            if (t.durationMs > 0) append(a("TotalTime", seconds(t)))
            if (t.year > 0) append(a("Year", t.year.toString()))
            append(a("Location", "file://localhost/" + s.second.removePrefix("/").split('/').joinToString("/", transform = ::escaped))).append("/>\n")
        }
        append("  </COLLECTION>\n  <PLAYLISTS>\n    <NODE Type=\"0\" Name=\"ROOT\" Count=\"1\">\n      <NODE").append(a("Name", name)).append(" Type=\"1\" KeyType=\"0\" Entries=\"${songs.size}\">\n")
        for (s in songs) append("        <TRACK Key=\"${ids[s.second]}\"/>\n")
        append("      </NODE>\n    </NODE>\n  </PLAYLISTS>\n</DJ_PLAYLISTS>\n")
    }

    /** One folder's name in an address: everything but plain letters and digits as %XX of its UTF-8; the ":" of a disk stays. */
    private fun escaped(part: String): String = if (part.length == 2 && part[1] == ':') part else buildString {
        for (b in part.toByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~()") append(c) else append('%').append("%02X".format(b.toInt() and 0xFF))
        }
    }

    private fun traktor(name: String, songs: List<Pair<Song, String>>, mac: String): String = buildString {
        class Place(val volume: String, val dir: String, val file: String) { val key get() = volume + dir + file }
        fun place(path: String): Place {
            val (disk, rest) = diskOf(path)
            val parts = rest.split('/')
            return Place(disk.ifEmpty { mac }, TraktorNml.SEPARATOR + parts.dropLast(1).joinToString("") { it + TraktorNml.SEPARATOR }, parts.last())
        }
        val once = songs.distinctBy { it.second }
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\" ?>\n<NML VERSION=\"19\"><HEAD COMPANY=\"www.native-instruments.com\" PROGRAM=\"Traktor\"></HEAD>\n<MUSICFOLDERS></MUSICFOLDERS>\n")
        append("<COLLECTION ENTRIES=\"${once.size}\">")
        for ((s, path) in once) {
            val t = s.told(); val p = place(path)
            append("<ENTRY").append(a("TITLE", t.title)).append(a("ARTIST", t.artistLine)).append("><LOCATION").append(exact("DIR", p.dir)).append(exact("FILE", p.file)).append(exact("VOLUME", p.volume))
            // On Windows the id is the disk's serial number, which nobody here knows: left out rather than made up.
            if (!DRIVE.containsMatchIn(path)) append(exact("VOLUMEID", p.volume))
            append("></LOCATION>\n")
            if (t.album.isNotBlank()) append("<ALBUM").append(a("TITLE", t.album)).append("></ALBUM>\n")
            append("<INFO")
            if (t.genre.isNotBlank()) append(a("GENRE", t.genre))
            if (t.durationMs > 0) append(a("PLAYTIME", seconds(t)))
            if (t.year > 0) append(a("RELEASE_DATE", "${t.year}/1/1"))
            append("></INFO>\n</ENTRY>\n")
        }
        append("</COLLECTION>\n<SETS ENTRIES=\"0\"></SETS>\n<PLAYLISTS><NODE TYPE=\"FOLDER\" NAME=\"\$ROOT\"><SUBNODES COUNT=\"1\"><NODE TYPE=\"PLAYLIST\"").append(a("NAME", name))
        val id = java.util.UUID.nameUUIDFromBytes((name + "\n" + songs.joinToString("\n") { it.second }).toByteArray()).toString().replace("-", "")
        append("><PLAYLIST ENTRIES=\"${songs.size}\" TYPE=\"LIST\" UUID=\"$id\">")
        for ((_, path) in songs) append("<ENTRY><PRIMARYKEY TYPE=\"TRACK\"").append(exact("KEY", place(path).key)).append("></PRIMARYKEY>\n</ENTRY>\n")
        append("</PLAYLIST>\n</NODE>\n</SUBNODES>\n</NODE>\n</PLAYLISTS>\n</NML>\n")
    }

    private fun crate(paths: List<String>): ByteArray {
        fun record(name: String, body: ByteArray) = ByteArrayOutputStream(body.size + 8).also { o -> DataOutputStream(o).run { writeBytes(name); writeInt(body.size); write(body) } }.toByteArray()
        fun text(name: String, s: String) = record(name, s.toByteArray(Charsets.UTF_16BE))
        return ByteArrayOutputStream().also { o ->
            o.write(text("vrsn", "1.0/Serato ScratchLive Crate"))
            o.write(record("osrt", text("tvcn", "#") + record("brev", byteArrayOf(0))))
            for (c in listOf("song", "artist", "album", "length")) o.write(record("ovct", text("tvcn", c) + text("tvcw", "0")))
            for (p in paths) o.write(record("otrk", text("ptrk", p)))
        }.toByteArray()
    }
}
