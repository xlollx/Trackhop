package com.xlollx.songport.sync

/**
 * Traktor's .nml: its collection, an exported playlist (right click › Export Playlist) or a played set out of
 * its History folder. An `NML` root with a `COLLECTION` of `ENTRY`s (TITLE, ARTIST, and inside it `LOCATION`,
 * `ALBUM`, `INFO`) and a `PLAYLISTS` tree of `NODE`s, folders and playlists, whose entries name a file by its
 * `PRIMARYKEY`: the disk, the folders and the file joined as Traktor writes them ("C:/:Music/:Set/:one.mp3").
 * Traktor publishes no description of it: the layout is the one its own files have and that open readers
 * (Mixxx's traktorfeature.cpp, dj-data-converter, traktor-nml-utils) agree on.
 *
 * Read a piece at a time through [XmlTokens] into the same model as an Apple Music library ([ItunesLibrary]),
 * as [RekordboxXml] does. A played set keeps the order it was played in, a song played twice twice. Beat
 * grids, cue points and fingerprints go by unread. A file cut short is refused.
 */
object TraktorNml {
    private const val ROOT = "NML"
    /** Between two folders, in a path as Traktor writes it. */
    internal const val SEPARATOR = "/:"
    /** Apple's name for the disk a Mac starts from, unless its owner changed it. */
    internal const val MAC_DISK = "Macintosh HD"
    /** Playlists Traktor makes by itself. */
    private val OWN_LISTS = setOf("_LOOPS", "_RECORDINGS")
    /** Folders inside folders: a file with more is not one of Traktor's. */
    private const val MAX_DEPTH = 200

    /** True when the start of a file ([head], a few KB) is a Traktor NML: told by its root element, whatever its name. */
    fun looksLike(head: String): Boolean {
        val h = head.removePrefix("\uFEFF").trimStart()
        return h.startsWith("<") && Regex("<$ROOT[\\s>]").containsMatchIn(h)
    }

    fun read(text: String): ItunesLibrary = read(CharSource(text.reader()))

    /**
     * Where a file is, from the [disk], the folders and the file of a Traktor key: "C:/Music/one.mp3" on Windows; on a
     * Mac "/Users/…" for the disk it starts from, "/Volumes/<disk>/…" for any other. Null without folders or a file.
     */
    internal fun path(disk: String, dir: String, file: String): String? {
        if (file.isBlank() || !dir.startsWith(SEPARATOR)) return null
        val folders = dir.split(SEPARATOR).filter { it.isNotEmpty() }
        val rest = (folders + file).joinToString("/")
        return when {
            disk.isBlank() -> null
            disk.length == 2 && disk[1] == ':' -> "$disk/$rest"
            disk == MAC_DISK || folders.firstOrNull() == "Users" -> "/$rest"
            else -> "/Volumes/$disk/$rest"
        }
    }

    /** [path] of a whole key ("Macintosh HD/:Users/:x/:one.mp3"). */
    private fun path(key: String): String? {
        val parts = key.split(SEPARATOR)
        return if (parts.size < 2) null else path(parts.first(), parts.subList(1, parts.size - 1).joinToString("") { SEPARATOR + it } + SEPARATOR, parts.last())
    }

    private class Entry(val title: String, val artist: String) {
        var album = ""; var genre = ""; var ms = 0L; var year = 0; var plays = 0; var added = 0; var bpm = 0
        var key: String? = null; var location: String? = null; var file = ""
    }

    private class Node(val folder: Boolean, val name: String, val parent: String?) { val ids = ItunesLibrary.IntList() }

    internal fun read(source: CharSource): ItunesLibrary {
        if (!looksLike(source.head())) throw DjFiles.Refused(DjFiles.Why.NOT_NML)
        val tracks = LinkedHashMap<Int, ItunesLibrary.Info>()
        val byKey = HashMap<String, Int>()
        val nodes = ArrayList<Node>()
        val open = ArrayList<Node?>() // the NODEs being read; null is the root folder
        var inCollection = false
        var inPlaylists = false
        var entry: Entry? = null

        /** A song by its file alone: an entry without a title, or one a playlist names and the collection does not have. */
        fun byFile(path: String): ItunesLibrary.Info? = PlaylistFiles.fromPath(path).takeIf { it.title.isNotBlank() }
            ?.let { ItunesLibrary.Info(title = it.title, artist = it.artistLine, album = it.album, durationMs = 0, location = path) }

        fun keep(e: Entry) {
            val named = if (e.title.isEmpty()) byFile(e.location ?: e.file) ?: return else null
            val id = tracks.size + 1
            tracks[id] = ItunesLibrary.Info(
                title = named?.title ?: e.title, artist = e.artist.ifEmpty { named?.artist.orEmpty() }, album = e.album.ifEmpty { named?.album.orEmpty() },
                durationMs = e.ms, location = e.location, genre = e.genre.intern(), year = e.year, playCount = e.plays, addedDay = e.added, bpm = e.bpm,
            )
            e.key?.let { byKey.putIfAbsent(it, id) }
        }

        val xml = XmlTokens(source)
        xml.run(object : XmlTokens.Handler {
            override fun open(name: String, attrs: String, selfClosing: Boolean) {
                when {
                    name == "COLLECTION" -> inCollection = !selfClosing
                    name == "PLAYLISTS" -> inPlaylists = !selfClosing
                    inCollection -> inEntry(name, attrs, selfClosing)
                    inPlaylists && name == "NODE" -> {
                        if (selfClosing) return
                        if (open.size >= MAX_DEPTH) throw DjFiles.Refused(DjFiles.Why.NOT_NML)
                        val a = XmlTokens.attributes(attrs)
                        // The first NODE is the root folder ("$ROOT"). A smart list holds rules, no songs: as a folder, never offered.
                        open += if (open.isEmpty()) null else Node(a["TYPE"] != "PLAYLIST", a["NAME"]?.trim().orEmpty().ifEmpty { "Playlist" }, open.lastOrNull()?.name).also { nodes += it }
                    }
                    inPlaylists && name == "PRIMARYKEY" -> {
                        val node = open.lastOrNull()?.takeIf { !it.folder } ?: return
                        val key = XmlTokens.attributes(attrs)["KEY"]?.takeIf { it.isNotBlank() } ?: return
                        val id = byKey[key] ?: path(key)?.let(::byFile)?.let { info -> (tracks.size + 1).also { tracks[it] = info; byKey[key] = it } } ?: return
                        node.ids.add(id)
                    }
                }
            }

            private fun inEntry(name: String, attrs: String, selfClosing: Boolean) {
                if (name == "ENTRY") {
                    val a = XmlTokens.attributes(attrs)
                    entry = Entry(a["TITLE"]?.trim().orEmpty(), a["ARTIST"]?.trim().orEmpty())
                    if (selfClosing) { entry?.let(::keep); entry = null }
                    return
                }
                val e = entry ?: return
                when (name) {
                    "LOCATION" -> XmlTokens.attributes(attrs).let { a ->
                        val disk = a["VOLUME"].orEmpty(); val dir = a["DIR"].orEmpty(); val file = a["FILE"].orEmpty()
                        e.file = file
                        e.location = path(disk, dir, file)
                        if (file.isNotEmpty()) e.key = disk + dir + file
                    }
                    "ALBUM" -> e.album = XmlTokens.attributes(attrs)["TITLE"]?.trim().orEmpty()
                    "INFO" -> XmlTokens.attributes(attrs).let { a ->
                        e.genre = a["GENRE"]?.trim().orEmpty()
                        e.ms = ((a["PLAYTIME_FLOAT"] ?: a["PLAYTIME"])?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it < 1e7 } ?: 0.0).let { (it * 1000).toLong() }
                        e.year = a["RELEASE_DATE"]?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it in 1..9999 } ?: 0
                        e.plays = a["PLAYCOUNT"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                        // "2019/6/30", as LibraryFilter reads a day: 2019-06-30.
                        e.added = LibraryFilter.dayOf(a["IMPORT_DATE"]?.split('/')?.takeIf { it.size == 3 }?.joinToString("-") { it.padStart(2, '0') })
                    }
                    "TEMPO" -> e.bpm = XmlTokens.attributes(attrs)["BPM"]?.trim()?.toDoubleOrNull()?.let { Math.round(it).toInt() }?.coerceAtLeast(0) ?: 0
                }
            }

            override fun close(name: String) {
                when (name) {
                    "COLLECTION" -> inCollection = false
                    "PLAYLISTS" -> inPlaylists = false
                    "ENTRY" -> if (inCollection) { entry?.let(::keep); entry = null }
                    "NODE" -> if (inPlaylists && open.isNotEmpty()) open.removeAt(open.size - 1)
                }
            }
        })
        if (!xml.whole) throw ItunesLibrary.Incomplete("The file ends before its list does: it is incomplete. Export it again, or upload it again.", apple = false)
        return ItunesLibrary.of(tracks, nodes.mapIndexed { i, n ->
            ItunesLibrary.Playlist("#$i", n.name, if (n.folder) ItunesLibrary.Kind.FOLDER else if (n.name in OWN_LISTS) ItunesLibrary.Kind.SYSTEM else ItunesLibrary.Kind.USER, n.parent, n.ids.toArray())
        })
    }
}
