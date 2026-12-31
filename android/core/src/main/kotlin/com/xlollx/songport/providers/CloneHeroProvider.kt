package com.xlollx.songport.providers

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Track

/**
 * Clone Hero and YARG as a read-only source: the songs folder (each song a folder with a `song.ini`)
 * becomes the playlist "Clone Hero songs", and one more per folder of the first level (a setlist).
 * Only name, artist, album and length are read from the `song.ini` ([SongsFolderProvider]).
 */
class CloneHeroProvider(slot: String = "") : SongsFolderProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "Clone Hero / YARG"
    override val brandColor = 0xFFE8A317
    override val noteName = "provider_note_clonehero"
    override val allName = NAME
    override fun folder(s: Settings) = s.cloneHeroFolder
    override fun withFolder(s: Settings, folder: String) = s.copy(cloneHeroFolder = folder)
    override val folderDesc = "clonehero_folder_desc"
    override val folderMissing = "clonehero_folder_missing"
    override fun wanted(name: String) = name.equals("song.ini", true)
    override fun songs(entries: List<Entry>) = entries.mapNotNull { e -> parse(e)?.let { e to it } }
    override fun group(e: Entry) = e.dir.substringBefore('/', "").takeIf { e.dir.contains('/') }

    companion object {
        const val SERVICE = "clonehero"
        const val NAME = "Clone Hero songs"

        private val tags = Regex("<[^>]*>")

        /** The song a `song.ini` describes; null without a name. Section name and key case do not matter; rich-text tags are dropped. */
        fun parse(e: Entry): Track? {
            val kv = HashMap<String, String>()
            var inSong = true
            for (raw in e.text.lineSequence()) {
                val line = raw.trim()
                if (line.startsWith("[")) { inSong = line.equals("[song]", ignoreCase = true); continue }
                if (!inSong) continue
                val i = line.indexOf('=')
                if (i <= 0) continue
                kv.putIfAbsent(line.substring(0, i).trim().lowercase(), line.substring(i + 1).trim())
            }
            fun v(k: String) = kv[k]?.replace(tags, "")?.trim().orEmpty()
            val title = v("name").ifEmpty { return null }
            val artist = v("artist")
            return Track(
                id = "ch:${e.dir}", title = title, artists = listOfNotNull(artist.takeIf { it.isNotEmpty() }),
                album = v("album"), durationMs = kv["song_length"]?.trim()?.toLongOrNull()?.coerceAtLeast(0) ?: 0,
            )
        }
    }
}
