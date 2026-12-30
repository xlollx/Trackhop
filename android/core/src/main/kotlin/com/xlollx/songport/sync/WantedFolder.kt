package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * "Missing on my server" ([Wanted]) kept up to date in a folder the user chose, so a library tool
 * (Lidarr, a downloader, an importer) finds it there. The same logic on the phone (a folder of the
 * system picker) and on the server (a folder of its disk): only the [Sink] differs.
 *
 * Fixed names: `trackhop-missing.{csv,m3u,txt,json}`, `trackhop-missing-simple.csv` and `trackhop-missing-lidarr.json`; with one
 * file per sync, `trackhop-missing-sync-<name>.<ext>` and `trackhop-missing-sync-<name>.lidarr.json`.
 * The formats are [Wanted.Format.encode]'s, as the downloads give them. A file is rewritten only when
 * its text changed, and a file Trackhop did not make is never touched: what was written is remembered
 * (name and checksum), and a file already there under a name not remembered is left alone and reported.
 */
object WantedFolder {
    const val BASE = "trackhop-missing"

    /** The formats the settings offer, in order. */
    val FORMATS = listOf(Wanted.Format.CSV, Wanted.Format.SIMPLE_CSV, Wanted.Format.M3U, Wanted.Format.TEXT, Wanted.Format.JSON, Wanted.Format.LIDARR)

    /** Where the files go: the names it holds, and writing or removing one whole (never a file cut short under its name). */
    interface Sink {
        fun names(): Set<String>
        fun write(name: String, mime: String, bytes: ByteArray)
        fun delete(name: String)
    }

    /**
     * What a run did. [foreign]: names Trackhop left alone because something else made them.
     * [error]: why some file could not be written, or null.
     */
    data class Result(val written: List<String> = emptyList(), val unchanged: Int = 0, val removed: List<String> = emptyList(), val foreign: List<String> = emptyList(), val error: String? = null) {
        val ok get() = foreign.isEmpty() && error == null
    }

    fun parseFormats(s: String?): Set<Wanted.Format> =
        s.orEmpty().split(',').mapNotNull { v -> v.trim().lowercase().takeIf { it.isNotEmpty() }?.let { Wanted.Format.of(it) } }.toSet()

    fun formatsString(f: Collection<Wanted.Format>): String = FORMATS.filter { it in f }.joinToString(",") { it.name.lowercase() }

    /** The file name of [format]: the whole list's, or the one of the sync whose name is [slug]. */
    fun fileName(format: Wanted.Format, slug: String? = null): String = when {
        slug == null -> when (format) {
            Wanted.Format.LIDARR -> "$BASE-lidarr.json"
            Wanted.Format.SIMPLE_CSV -> "$BASE-simple.csv"
            else -> "$BASE.${format.ext}"
        }
        format == Wanted.Format.LIDARR -> "$BASE-sync-$slug.lidarr.json"
        format == Wanted.Format.SIMPLE_CSV -> "$BASE-sync-$slug.simple.csv"
        else -> "$BASE-sync-$slug.${format.ext}"
    }

    /** A sync's name as a file name part: letters and digits, the rest a dash; never empty. */
    internal fun slug(name: String): String =
        Matcher.stripDiacritics(name).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "sync" }

    /** Every file the folder should hold now: name to text. */
    fun plan(
        data: StoreData, known: (String?) -> MusicBrainz.Known?, formats: Set<Wanted.Format>, perSync: Boolean,
        catalogue: (com.xlollx.songport.model.Track) -> com.xlollx.songport.model.Track = { it },
        /** Lidarr's list of these entries: by default only the artists their ISRCs led to. */
        lidarr: (List<Wanted.Want>) -> String = { Wanted.Format.LIDARR.encode(it) },
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun encode(f: Wanted.Format, list: List<Wanted.Want>) = if (f == Wanted.Format.LIDARR) lidarr(list) else f.encode(list)
        val all = Wanted.list(data, known, catalogue = catalogue)
        for (f in FORMATS.filter { it in formats }) out[fileName(f)] = encode(f, all)
        if (perSync) {
            val used = HashSet<String>()
            for (job in data.jobs.filter { it.enabled && Wanted.isServer(it.target.provider) }) {
                var slug = slug(job.name)
                if (!used.add(slug)) { var n = 2; while (!used.add("$slug-$n")) n++; slug = "$slug-$n" }
                val list = Wanted.list(data, known, Wanted.Filter(sync = job.id), catalogue)
                for (f in FORMATS.filter { it in formats }) out[fileName(f, slug)] = encode(f, list)
            }
        }
        return out
    }

    private fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun mime(name: String) = FORMATS.firstOrNull { it.ext == name.substringAfterLast('.') }?.mime ?: "application/octet-stream"

    /**
     * Brings [sink] up to date with [files] (see [plan]). [registry] holds what Trackhop wrote there
     * under [where] (the folder's own id, so another folder starts with an empty memory).
     */
    fun apply(files: Map<String, String>, sink: Sink, registry: KeyValues, where: String): Result {
        val key = "files:$where"
        val mine = HashMap<String, String>()
        runCatching { Json.parseToJsonElement(registry[key] ?: "{}").jsonObject.forEach { (k, v) -> v.jsonPrimitive.contentOrNull?.let { mine[k] = it } } }
        val existing = sink.names()
        val written = ArrayList<String>(); val foreign = ArrayList<String>(); val removed = ArrayList<String>()
        var unchanged = 0
        var error: String? = null
        for ((name, text) in files) {
            val sum = sha(text)
            when {
                name in existing && name !in mine -> foreign += name
                name in existing && mine[name] == sum -> unchanged++
                else -> try {
                    sink.write(name, mime(name), text.toByteArray(Charsets.UTF_8))
                    mine[name] = sum; written += name
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    if (error == null) error = e.message ?: e.javaClass.simpleName
                }
            }
        }
        // A file Trackhop made for a format or a sync no longer asked for goes away (only ever one it made).
        for (name in mine.keys.toList().filter { it !in files }) {
            try { if (name in existing) sink.delete(name); mine.remove(name); removed += name }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (error == null) error = e.message ?: e.javaClass.simpleName }
        }
        registry[key] = buildJsonObject { mine.toSortedMap().forEach { (k, v) -> put(k, v) } }.toString()
        return Result(written, unchanged, removed, foreign, error)
    }

    /** [apply] for what [settings] ask: the files of [data]'s list. Nothing when no folder or no format is set. */
    fun sync(data: StoreData, env: Env, sink: Sink, where: String = data.settings.wantedFolder): Result? {
        val s: Settings = data.settings
        val formats = parseFormats(s.wantedFolderFormats)
        if (s.wantedFolder.isBlank() || formats.isEmpty()) return null
        // What this device already looked up, whichever run or export did: ISRCs, MusicBrainz ids, artists found by name.
        val files = plan(data, { MusicBrainz.known(env, it) }, formats, s.wantedFolderPerSync, { IsrcOracle.cached(env, it) }) { Wanted.lidarrKnown(env, it).json.toString() }
        return apply(files, sink, env.keyValues("wanted_folder"), where)
    }
}
