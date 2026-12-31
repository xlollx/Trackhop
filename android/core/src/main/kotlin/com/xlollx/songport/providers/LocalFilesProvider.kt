package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.FileUpdate
import com.xlollx.songport.sync.NamePatterns
import com.xlollx.songport.sync.PlaylistFiles
import java.io.File

/**
 * "Servizio" locale: playlist come file nella cartella privata dell'app.
 * E' il ponte per i servizi senza API aperta (Amazon Music, Qobuz, SoundCloud…): si importa
 * qui quello che loro sanno esportare (CSV, M3U, XML di Apple Music/iTunes, JSON, elenchi di
 * testo) e lo si sincronizza verso Spotify, Apple Music, YouTube Music, TIDAL o Deezer — e
 * viceversa, esportando qualsiasi playlist in CSV o M3U.
 *
 * L'id resta "csv" per compatibilita' con le sync gia' salvate.
 */
object LocalFilesProvider : MusicProvider {
    override val serviceId = "csv"
    override val supportsMultipleAccounts = false
    override val displayName = "File"
    override val brandColor = 0xFF607D8B
    override val noteName = "provider_note_files"
    override val requiresAuth = false

    fun dir(ctx: Env): File = File(ctx.dataDir, "csv").apply { if (!com.xlollx.songport.data.AtomicFiles.stopped) mkdirs() }
    /**
     * [id]'s file. An id is a file name in [dir]: one that leads anywhere else ("../x", "a/b", another
     * user's part of a shared server) is refused, so no call reads, writes or deletes outside it.
     */
    private fun file(ctx: Env, id: String): File {
        val folder = dir(ctx)
        val f = File(folder, "$id.csv")
        // A name the system cannot even resolve (Windows: a drive letter inside a path) is refused too.
        if (runCatching { f.canonicalFile.parentFile == folder.canonicalFile }.getOrDefault(false).not()) throw com.xlollx.songport.model.ProviderException("$displayName: no playlist \"$id\" in the File folder")
        return f
    }

    /**
     * [f] with [text], swapped in whole: a sync reading the file meanwhile (a radio sync adds songs
     * to its source while a run reads it) sees the old content or the new, never an empty file.
     */
    private fun write(f: File, text: String) {
        synchronized(lockOf(f)) {
            com.xlollx.songport.data.AtomicFiles.refuseIfStopped()
            val tmp = File(f.parentFile, ".${f.name}.tmp")
            tmp.writeText(text)
            busyRetry(f) {
                try {
                    java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                    java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }

    /**
     * One lock per file: two writers of one playlist (two AI extensions, a radio adding songs while
     * a sync writes) take turns, so neither drops the other's songs nor moves the other's temp file.
     */
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun lockOf(f: File): Any = locks.computeIfAbsent(f.absolutePath) { Any() }

    /** [f]'s text. On Windows a file being swapped in by [write] cannot be opened for an instant: tried again. */
    private fun read(f: File): String = busyRetry(f) { f.readText() }

    /**
     * [block], tried again for up to a second while Windows has [f] in use (a reader holds it while
     * [write] replaces it, or the other way round). Elsewhere the first try succeeds. A file that is
     * not there is not waited for. (The error's text is in the system's language: not looked at.)
     */
    private fun <T> busyRetry(f: File, block: () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: java.io.IOException) {
                val gone = e is java.nio.file.NoSuchFileException || (e is java.io.FileNotFoundException && !f.exists())
                if (gone || ++attempt >= 100) throw e
                Thread.sleep(10)
            }
        }
    }

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    override suspend fun playlists(ctx: Env): List<Playlist> =
        dir(ctx).listFiles { f -> f.extension == "csv" }.orEmpty().sortedBy { it.name.lowercase() }.map { f ->
            Playlist(id = f.nameWithoutExtension, name = f.nameWithoutExtension, trackCount = CsvCodec.parse(read(f)).size)
        }

    // ---- folders: a playlist of a library file (iTunes, rekordbox) keeps the ones it was in, by name

    override val readsFolders: Boolean get() = true
    override val makesFolders: Boolean get() = true

    override suspend fun playlistFolders(ctx: Env): MusicProvider.FolderMap = MusicProvider.FolderMap(
        ctx.store.data.settings.fileFolders.filterKeys { file(ctx, it).exists() }.mapValues { (_, names) ->
            names.mapIndexed { i, n -> com.xlollx.songport.model.PlaylistFolder(names.take(i + 1).joinToString("/") { it.replace("/", "//") }, n) }
        },
    )

    /** Says which folders the playlist [id] is in ([names], the outermost first; empty: none). */
    fun putInFolder(ctx: Env, id: String, names: List<String>) {
        if (ctx.store.data.settings.fileFolders[id].orEmpty() == names) return
        ctx.store.updateSettings { s -> s.copy(fileFolders = if (names.isEmpty()) s.fileFolders - id else s.fileFolders + (id to names)) }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == ALL_ID) return allTracks(ctx)
        val f = file(ctx, playlistId)
        return if (f.exists()) CsvCodec.parse(read(f)) else emptyList()
    }

    /**
     * The source of "Copy stars for the whole library" (#102): every File playlist read as one list,
     * never a file of its own (not listed, no version).
     */
    const val ALL_ID = "__all_files__"

    /**
     * Every song of every File playlist once, the newest file first ([ALL_ID]): an iTunes library
     * imported whole, as its playlists, or both. A song in several files keeps the newest copy that
     * has stars. Dated backups of other services' playlists are left out.
     */
    fun allTracks(ctx: Env): List<Track> {
        val out = LinkedHashMap<String, Track>()
        fun rated(t: Track) = t.rating > 0 || t.albumRating > 0 || t.computedRating > 0
        dir(ctx).listFiles { f -> f.extension == "csv" && !STAMP_TAIL.containsMatchIn(f.nameWithoutExtension) }.orEmpty()
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name })
            .forEach { f ->
                val tracks = try { CsvCodec.parse(read(f)) } catch (e: java.io.IOException) { return@forEach }
                for (t in tracks) {
                    val had = out[t.id]
                    if (had == null || (!rated(had) && rated(t))) out[t.id] = t
                }
            }
        return out.values.toList()
    }

    /** The file's content, summed up (CRC-32 and length): a scheduled sync skips a file that did not change. */
    fun has(ctx: Env, playlistId: String): Boolean = runCatching { file(ctx, playlistId).isFile }.getOrDefault(false)

    /** The songs of [playlistId] as its file has them. */
    fun songs(ctx: Env, playlistId: String): List<Track> = CsvCodec.parse(read(file(ctx, playlistId)))

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? {
        if (MusicProvider.isLibrary(playlistId)) return null
        val f = file(ctx, playlistId).takeIf { it.exists() } ?: return null
        val bytes = runCatching { f.readBytes() }.getOrNull() ?: return null
        return java.util.zip.CRC32().apply { update(bytes) }.value.toString(16) + "|" + bytes.size
    }

    /** Un file puo' "contenere" qualunque brano: il candidato e' il brano stesso con id stabile. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = listOf(CsvCodec.withStableId(track))

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val candidate = freeName(ctx, CsvCodec.safeName(name))
        write(file(ctx, candidate), CsvCodec.encode(emptyList()))
        putInFolder(ctx, candidate, MusicProvider.folderToMakeIn())
        return Playlist(candidate, candidate, 0)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val f = file(ctx, playlistId)
        synchronized(lockOf(f)) {
            val current = if (f.exists()) CsvCodec.parse(read(f)) else emptyList()
            val ids = current.map { it.id }.toHashSet()
            val merged = current + tracks.map { CsvCodec.withStableId(it) }.filter { ids.add(it.id) }
            write(f, CsvCodec.encode(merged))
        }
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        val f = file(ctx, playlistId)
        if (!f.exists()) return
        val base = CsvCodec.safeName(name)
        var candidate = base
        var n = 2
        while (candidate != playlistId && file(ctx, candidate).exists()) { candidate = "$base ($n)"; n++ }
        if (candidate == playlistId) return
        if (!f.renameTo(file(ctx, candidate))) throw com.xlollx.songport.model.ProviderException("$displayName: rename failed")
        // What undoes its last update goes with it, and never stays behind for another playlist of the old name.
        forgetUpdate(ctx, candidate)
        if (updatedAt(ctx, playlistId) != null) { beforeFile(ctx, playlistId).renameTo(beforeFile(ctx, candidate)); wroteFile(ctx, playlistId).renameTo(wroteFile(ctx, candidate)) }
        com.xlollx.songport.sync.FolderWatch.renamed(ctx, playlistId, candidate)
        ctx.store.data.settings.fileFolders[playlistId]?.let { putInFolder(ctx, candidate, it); putInFolder(ctx, playlistId, emptyList()) }
        // Syncs point at the file by name: follow it.
        val store = ctx.store
        store.data.jobs.filter { j -> (j.source.provider == id && j.source.playlistId == playlistId) || (j.target.provider == id && j.target.playlistId == playlistId) }
            .forEach { j ->
                store.upsertJob(j.copy(
                    source = if (j.source.provider == id && j.source.playlistId == playlistId) j.source.copy(playlistId = candidate, playlistName = candidate) else j.source,
                    target = if (j.target.provider == id && j.target.playlistId == playlistId) j.target.copy(playlistId = candidate, playlistName = candidate) else j.target,
                ))
            }
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) = delete(ctx, playlistId)

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val f = file(ctx, playlistId)
        if (!f.exists()) return
        val remove = tracks.map { it.id }.toHashSet()
        synchronized(lockOf(f)) { write(f, CsvCodec.encode(CsvCodec.parse(read(f)).filter { it.id !in remove })) }
    }

    // --- update from file (#267, see FileUpdate) ---

    /** The name a file imported as a playlist takes. */
    fun nameOf(fileName: String): String = CsvCodec.safeName(fileName.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').ifBlank { "playlist" })

    /** [base], or "base (2)"… when a playlist has that name; what an earlier one of the name left to undo goes. */
    private fun freeName(ctx: Env, base: String): String {
        var candidate = base
        var n = 2
        while (file(ctx, candidate).exists()) { candidate = "$base ($n)"; n++ }
        forgetUpdate(ctx, candidate)
        // The folders of an earlier one of the name, whose file went without us.
        putInFolder(ctx, candidate, emptyList())
        return candidate
    }

    /** The playlist an import called [name] would be a second "name (2)" of, or null. A dated backup is never one. */
    fun namesake(ctx: Env, name: String): String? = CsvCodec.safeName(name.ifBlank { "playlist" }).takeIf { !isBackup(it) && file(ctx, it).exists() }

    /** Beside [dir], so nothing that lists the playlists sees it: the content before the last update, and the ids that update wrote. */
    private fun beforeDir(ctx: Env) = File(ctx.dataDir, "csv-before")
    private fun beforeFile(ctx: Env, id: String) = File(beforeDir(ctx), "${file(ctx, id).nameWithoutExtension}.csv")
    private fun wroteFile(ctx: Env, id: String) = File(beforeDir(ctx), "${file(ctx, id).nameWithoutExtension}.ids")

    private fun forgetUpdate(ctx: Env, id: String) { beforeFile(ctx, id).delete(); wroteFile(ctx, id).delete() }

    private fun versionOf(text: String): String = text.toByteArray(Charsets.UTF_8).let { b -> java.util.zip.CRC32().apply { update(b) }.value.toString(16) + "|" + b.size }

    /** What [playlistId] holds now, as [FileUpdate.Plan.version] says it; null when it is not here. */
    fun contentVersion(ctx: Env, playlistId: String): String? = file(ctx, playlistId).takeIf { it.exists() }?.let { versionOf(read(it)) }

    /** What an update of [playlistId] with [read] would do; nothing is written. */
    fun planUpdate(ctx: Env, playlistId: String, fileName: String, read: FileUpdate.Read): FileUpdate.Plan {
        val f = file(ctx, playlistId)
        if (!f.exists()) throw FileUpdate.Refused(FileUpdate.Why.GONE, message = "$displayName: no playlist \"$playlistId\"")
        val text = read(f)
        return FileUpdate.plan(playlistId, fileName, CsvCodec.parse(text), versionOf(text), read)
    }

    /**
     * [plan] written in one go, the content it replaces kept for [undoUpdate]. A playlist that changed since the plan
     * was made (a radio added a song, a sync wrote it) throws [FileUpdate.Changed] and stays as it is.
     */
    fun update(ctx: Env, plan: FileUpdate.Plan): Playlist {
        val f = file(ctx, plan.playlistId)
        synchronized(lockOf(f)) {
            if (!f.exists()) throw FileUpdate.Refused(FileUpdate.Why.GONE, message = "$displayName: no playlist \"${plan.playlistId}\"")
            val text = read(f)
            if (versionOf(text) != plan.version) throw FileUpdate.Changed()
            if (!plan.nothingNew) {
                // First what undoes it: stopped in between, the playlist is as it was.
                forgetUpdate(ctx, plan.playlistId)
                com.xlollx.songport.data.AtomicFiles.write(wroteFile(ctx, plan.playlistId), plan.tracks.joinToString("\n") { it.id })
                com.xlollx.songport.data.AtomicFiles.write(beforeFile(ctx, plan.playlistId), text)
                write(f, CsvCodec.encode(plan.tracks))
            }
        }
        // The videos the file says, never over a match that is there already: it may be the person's.
        if (plan.videos.isNotEmpty()) ctx.store.putMatches(
            plan.tracks.mapNotNull { t -> plan.videos[t.id]?.let { com.xlollx.songport.data.FileStore.cacheKey(serviceId, t.id, "youtube") to it } }
                .filter { (k, _) -> k !in ctx.store.data.matchCache }.toMap(),
            auto = true,
        )
        return Playlist(plan.playlistId, plan.playlistId, plan.tracks.size)
    }

    /** When [playlistId] was last updated from a file, while that can be undone; else null. */
    fun updatedAt(ctx: Env, playlistId: String): Long? =
        beforeFile(ctx, playlistId).takeIf { it.exists() && wroteFile(ctx, playlistId).exists() }?.lastModified()

    /** The songs [playlistId] had before its last update from a file, back in one go ([FileUpdate.undone]); null when there is nothing to undo. */
    fun undoUpdate(ctx: Env, playlistId: String): Playlist? {
        val f = file(ctx, playlistId)
        synchronized(lockOf(f)) {
            if (!f.exists() || updatedAt(ctx, playlistId) == null) return null
            val before = read(beforeFile(ctx, playlistId))
            val wrote = read(wroteFile(ctx, playlistId)).lines().toHashSet()
            val tracks = FileUpdate.undone(CsvCodec.parse(before), wrote, CsvCodec.parse(read(f)))
            write(f, CsvCodec.encode(tracks))
            forgetUpdate(ctx, playlistId)
            return Playlist(playlistId, playlistId, tracks.size)
        }
    }

    // --- import/export per la UI (Storage Access Framework) ---

    /** Importa un file in qualsiasi formato riconosciuto. @return numero di brani importati. */
    fun importFile(ctx: Env, fileName: String, text: String): Int = importFileAsPlaylist(ctx, fileName, text).trackCount

    /**
     * Come [importFile], ma restituisce anche la playlist creata: l'id serve per usarla subito
     * come origine di una sync (inviare un file importato a un servizio senza sceglierlo a mano).
     */
    fun importFileAsPlaylist(ctx: Env, fileName: String, text: String): Playlist = importStream(ctx, fileName, text.reader())

    /**
     * As [importFileAsPlaylist], for a file of any size read a piece at a time (#67, see
     * [PlaylistFiles.readStream]). The file is written whole once the reading has ended: a file cut
     * short, a read that fails or one stopped through [cancelled] throws and adds nothing.
     */
    fun importStream(ctx: Env, fileName: String, reader: java.io.Reader, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }, onLeftOut: (com.xlollx.songport.sync.ItunesLibrary.LeftOut) -> Unit = {}): Playlist {
        val settings = ctx.store.data.settings
        val tracks = PlaylistFiles.readStream(fileName, reader, PlaylistFiles.NameLayout.of(settings.fileNameLayout), NamePatterns.compileAll(settings.fileNamePatterns), progress, cancelled, onLeftOut)
        // Stopped while the last piece was read: still nothing is added.
        if (cancelled()) throw java.util.concurrent.CancellationException("reading stopped")
        val candidate = freeName(ctx, nameOf(fileName))
        write(file(ctx, candidate), CsvCodec.encode(tracks))
        return Playlist(candidate, candidate, tracks.size)
    }

    /** Salva una lista di brani come nuovo file (nome reso unico). @return id della playlist creata. */
    fun importTracks(ctx: Env, name: String, tracks: List<Track>): String {
        val candidate = freeName(ctx, CsvCodec.safeName(name.ifBlank { "playlist" }))
        write(file(ctx, candidate), CsvCodec.encode(tracks))
        return candidate
    }

    /** The same for [tracks] of [library], whose songs may come with their video on YouTube: kept as a sync keeps what it found. */
    fun importTracks(ctx: Env, name: String, library: com.xlollx.songport.sync.ItunesLibrary, tracks: List<Track>): String = importTracks(ctx, name, tracks, library.videos)

    /** The same for the playlist [of] of [library], which stays in the folders it has there. */
    fun importTracks(ctx: Env, of: com.xlollx.songport.sync.ItunesLibrary.Playlist, library: com.xlollx.songport.sync.ItunesLibrary, tracks: List<Track>): String =
        importTracks(ctx, of.name, library, tracks).also { putInFolder(ctx, it, of.folders) }

    /** The same with the videos ([known], by the songs' ids) of an [FileUpdate.Read]. */
    fun importTracks(ctx: Env, name: String, tracks: List<Track>, known: Map<String, String>): String {
        val file = importTracks(ctx, name, tracks)
        if (known.isNotEmpty()) ctx.store.putMatches(tracks.mapNotNull { t -> known[t.id]?.let { com.xlollx.songport.data.FileStore.cacheKey(serviceId, t.id, "youtube") to it } }.toMap(), auto = true)
        return file
    }

    enum class Export(val mime: String, val extension: String) {
        CSV("text/csv", "csv"),
        M3U("audio/x-mpegurl", "m3u8"),
        JSPF("application/json", "jspf"),
        XSPF("application/xspf+xml", "xspf"),
        /** Windows Media Player's playlist, and Zune's: the same list under two headers. */
        WPL("application/vnd.ms-wpl", "wpl"),
        ZPL("application/vnd.ms-wpl", "zpl"),
        TXT("text/plain", "txt"),
        /** A JSON list Soundiiz imports (2.2). */
        SOUNDIIZ("application/json", "json"),
        /** Podcast subscriptions, for AntennaPod, Pocket Casts, Podcast Addict: only for followed podcasts (see [forShows]). */
        OPML("text/x-opml", "opml"),
        ;

        /**
         * Il testo del file in questo formato; [name] serve ai formati che hanno un titolo. [link] is each
         * track's page on its service (#150), written by CSV, JSPF, XSPF and Soundiiz JSON so songs with the
         * same title and artist can be told apart; without it the text is as before. [from]: the service the tracks are
         * read from, for the exact ids of the CSV ([CsvCodec.encode]).
         */
        fun encode(name: String, tracks: List<Track>, link: (Track) -> String? = { null }, from: String? = null): String = when (this) {
            CSV -> CsvCodec.encode(tracks, link, from)
            M3U -> PlaylistFiles.toM3u(tracks)
            JSPF -> PlaylistFiles.toJspf(name, tracks, link)
            XSPF -> PlaylistFiles.toXspf(name, tracks, link)
            WPL -> PlaylistFiles.toWpl(name, tracks)
            ZPL -> PlaylistFiles.toWpl(name, tracks, zune = true)
            TXT -> PlaylistFiles.toText(tracks)
            SOUNDIIZ -> PlaylistFiles.toSoundiizJson(tracks, link)
            OPML -> PlaylistFiles.toOpml(name, tracks)
        }

        companion object {
            /** The formats offered for a list: every format as before, and OPML first where it holds shows ([shows]). */
            fun forShows(shows: Boolean): List<Export> = entries.filter { it != OPML }.let { if (shows && com.xlollx.songport.Features.v2) listOf(OPML) + it else it }

            /** Every format offered for File playlists: OPML is 1.18's ([com.xlollx.songport.Features]). */
            fun offered(): List<Export> = entries.filter { it != OPML || com.xlollx.songport.Features.v2 }

            /** Whether [playlistId] or the [tracks] read from it are followed podcasts. */
            fun isShows(playlistId: String?, tracks: List<Track> = emptyList()): Boolean =
                playlistId == MusicProvider.PODCASTS_ID || (tracks.isNotEmpty() && tracks.all { it.kind == Track.KIND_PODCAST || !it.feedUrl.isNullOrBlank() })
        }
    }

    /**
     * The text of [tracks] as [format], with the feeds an OPML file needs looked up first (see
     * [com.xlollx.songport.sync.Podcasts.withFeeds]); [onProgress] gets the lookups done and to do.
     * Answers the text and how many shows are written without a feed. [link] and [from] as in [Export.encode].
     */
    suspend fun encodeLooked(
        ctx: Env, format: Export, name: String, tracks: List<Track>,
        link: (Track) -> String? = { null }, from: String? = null, onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Pair<String, Int> {
        if (format != Export.OPML) return format.encode(name, tracks, link, from) to 0
        val shows = com.xlollx.songport.sync.Podcasts.withFeeds(ctx, tracks, onProgress)
        return format.encode(name, shows) to shows.count { it.feedUrl.isNullOrBlank() }
    }

    fun exportText(ctx: Env, playlistId: String, format: Export): String {
        val tracks = file(ctx, playlistId).takeIf { it.exists() }?.let { read(it) }?.let { CsvCodec.parse(it) } ?: emptyList()
        return format.encode(playlistId, tracks)
    }

    fun delete(ctx: Env, playlistId: String) { file(ctx, playlistId).delete(); forgetUpdate(ctx, playlistId); putInFolder(ctx, playlistId, emptyList()) }

    // --- backups: one version per run, dated, with retention ---

    /** How many versions of one playlist's backup are kept; older ones are removed at the next backup. */
    const val KEEP_VERSIONS = 5

    /**
     * A file playlist as the Files screen shows it. Backups are "Service - Playlist (yyyy-MM-dd HH.mm)";
     * [service] and [base] come from the name, [writtenAt] from the stamp, or from the file when the
     * name has none (imports, and backups made before versions existed).
     */
    data class Entry(
        val id: String, val name: String, val trackCount: Int,
        val service: String?, val base: String, val stamped: Boolean, val writtenAt: Long,
    ) {
        /** The playlist's own name, without the service prefix and the stamp. */
        val title: String get() = if (service == null) base else base.substringAfter(" - ").trim()
    }

    /** A fresh formatter per use: SimpleDateFormat is not thread-safe, and backups and the Files screen may overlap. */
    private fun stamp() = java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.ROOT)
    /** The stamp, and the number a second version written in the same minute takes ("… (2026-11-11 19.41) (2)"). */
    private val STAMP_TAIL = Regex(""" \((\d{4}-\d{2}-\d{2} \d{2}\.\d{2})\)(?: \((\d+)\))?$""")
    private val COPY_TAIL = Regex(""" \(\d+\)$""")

    /** The playlist [id] is a dated backup, not a list the user keeps. */
    fun isBackup(id: String): Boolean = STAMP_TAIL.containsMatchIn(id)

    fun entries(ctx: Env): List<Entry> =
        dir(ctx).listFiles { f -> f.extension == "csv" }.orEmpty().map { f ->
            val name = f.nameWithoutExtension
            val tail = STAMP_TAIL.find(name)
            // A second version of the same minute sorts after the first: a millisecond per number.
            val stampedAt = tail?.let { runCatching { stamp().parse(it.groupValues[1])?.time }.getOrNull() }
                ?.plus((tail.groupValues[2].toIntOrNull() ?: 1) - 1)
            val base = COPY_TAIL.replace(STAMP_TAIL.replace(name, ""), "")
            Entry(
                id = name, name = name, trackCount = CsvCodec.parse(read(f)).size,
                service = base.substringBefore(" - ", "").trim().takeIf { it.isNotEmpty() },
                base = base, stamped = stampedAt != null, writtenAt = stampedAt ?: f.lastModified(),
            )
        }

    /** [KEPT]: the listing came back empty where the newest version has tracks, and that version stays the newest. */
    enum class BackupOutcome { WRITTEN, UNCHANGED, KEPT }

    /**
     * Writes one dated version of a service playlist's backup, unless the newest version already has
     * exactly these tracks, then trims that playlist's versions to [KEEP_VERSIONS]. Files a sync reads
     * or writes ([protectedIds]) are never removed, whatever their age. An empty listing over a
     * newest version that has tracks is not written: far likelier a section the service did not
     * hand over than a library emptied, and written it would push a good version out and read, in
     * Vanished songs, as everything gone.
     */
    fun writeBackup(ctx: Env, service: String, playlistName: String, tracks: List<Track>, protectedIds: Set<String>, now: Long = System.currentTimeMillis()): BackupOutcome {
        val base = CsvCodec.safeName("$service - $playlistName")
        val versions = entries(ctx).filter { it.base == base && it.service != null }.sortedByDescending { it.writtenAt }
        if (tracks.isEmpty() && (versions.firstOrNull()?.trackCount ?: 0) > 0) return BackupOutcome.KEPT
        val text = CsvCodec.encode(tracks)
        if (versions.firstOrNull()?.let { read(file(ctx, it.id)) } == text) return BackupOutcome.UNCHANGED
        val when_ = stamp().format(java.util.Date(now))
        var id = "$base ($when_)"
        var n = 2
        while (file(ctx, id).exists()) { id = "$base ($when_) ($n)"; n++ }
        write(file(ctx, id), text)
        versions.drop(KEEP_VERSIONS - 1).filter { it.id !in protectedIds }.forEach { file(ctx, it.id).delete() }
        return BackupOutcome.WRITTEN
    }

    /** The dated backups of one service playlist, by the name [writeBackup] gave them, with their songs. Reads only its own files. */
    fun versionsOf(ctx: Env, service: String, playlistName: String): List<Pair<Long, List<Track>>> {
        val base = CsvCodec.safeName("$service - $playlistName")
        return dir(ctx).listFiles { f -> f.extension == "csv" && f.name.startsWith(base) }.orEmpty().mapNotNull { f ->
            val tail = STAMP_TAIL.find(f.nameWithoutExtension) ?: return@mapNotNull null
            if (STAMP_TAIL.replace(f.nameWithoutExtension, "") != base) return@mapNotNull null
            val at = runCatching { stamp().parse(tail.groupValues[1])?.time }.getOrNull() ?: return@mapNotNull null
            at + (tail.groupValues[2].toIntOrNull() ?: 1) - 1 to CsvCodec.parse(read(f))
        }
    }

    /** Ids of the file playlists some sync reads or writes: retention leaves them alone. */
    fun protectedIds(ctx: Env): Set<String> =
        ctx.store.data.jobs.flatMap { j ->
            listOfNotNull(j.source.takeIf { it.provider == serviceId }?.playlistId, j.target.takeIf { it.provider == serviceId }?.playlistId)
        }.toSet()
}
