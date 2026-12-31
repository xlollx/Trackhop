package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.serialization.json.Json
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Playlists for Grayjay: a file as its own export makes them, with playlists in it and nothing else. Unlike
 * NewPipe's ([NewPipeBackup]), an import adds to what Grayjay has, so the user's own backup is not needed.
 *
 * The form is the one Grayjay's public source reads and writes (its export "version 1", December 2026), without
 * what it can do without: `stores/Playlists`, a JSON list with one text for each playlist, its name and then a
 * line for each address. Grayjay looks up each video itself while it imports. No number goes with a name: with
 * the number of a playlist it has, which list wins would be Grayjay's to say.
 */
object GrayjayBackup {
    /** What is typed in a search of services names Grayjay, from three letters on ([NewPipeBackup.named]). */
    fun named(query: String): Boolean = ServiceCatalog.normalize(query).let { it.length >= 3 && "grayjay".contains(it) }

    /** Writes [lists] to [out]: an empty one is left out, and a name that is there twice gets a number. */
    fun write(lists: List<NewPipeBackup.Entry>, out: OutputStream): List<NewPipeBackup.Added> {
        val names = HashSet<String>(); val added = ArrayList<NewPipeBackup.Added>()
        val texts = lists.mapNotNull { l ->
            val songs = l.songs.filter { NewPipeBackup.VIDEO.matches(it.id) }
            if (songs.isEmpty()) return@mapNotNull null
            val name = NewPipeBackup.free(plain(l.name), names)
            added += NewPipeBackup.Added(name, songs.size)
            (listOf(name) + songs.map(NewPipeBackup::url)).joinToString("\n")
        }
        val zip = ZipOutputStream(out)
        for ((entry, text) in listOf("exportInfo" to """{"version":"1"}""", AppBackup.GRAYJAY_LISTS to Json.encodeToString(texts))) {
            zip.putNextEntry(ZipEntry(entry)); zip.write(text.toByteArray()); zip.closeEntry()
        }
        zip.finish(); zip.flush()
        return added
    }

    /** One line, without what Grayjay reads as the end of a name (":::") or as a heading ("@/" at the start). */
    private fun plain(name: String) = name.replace(Regex("\\s+"), " ").replace(Regex(":{3,}"), ":").trim().let { if (it.startsWith("@/")) "@ " + it.drop(1) else it }

    /** Reads [playlists] of [source], finds their songs on YouTube and writes the file to [out] (nothing, when no song was found). */
    suspend fun export(
        env: Env, source: MusicProvider, playlists: List<Playlist>, out: OutputStream,
        search: MusicProvider? = NewPipeBackup.searcher(env), progress: (String, Int, Int) -> Unit = { _, _, _ -> },
    ): NewPipeBackup.Outcome = NewPipeBackup.export(env, source, playlists, search, progress) { lists ->
        write(lists, out).also { a -> env.log("grayjay", "${a.size} playlists, ${a.sumOf { it.songs }} songs written for Grayjay") }
    }
}
