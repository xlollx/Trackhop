package com.xlollx.songport.providers

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Track
import kotlin.math.roundToInt

/**
 * StepMania, ITGmania and Project OutFox as a read-only source: the Songs folder holds a folder for each pack,
 * with a folder for each song and in it an `.ssc`, `.sm` or `.dwi` file (the formats of StepMania's own Docs
 * folder). Every song is one playlist and each pack one more; with the game's main folder chosen, so are its
 * courses that name their songs. Read: title, artist, genre and tempo; the files do not say the length.
 */
class StepManiaProvider(slot: String = "") : SongsFolderProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "StepMania / ITGmania"
    override val brandColor = 0xFF1C7C8C
    override val noteName = "provider_note_stepmania"
    override val catalogInfo get() = ServiceCatalog.Info(ServiceCatalog.Category.GAMES, aliases = listOf("ITGmania", "Project OutFox", "Etterna", "In The Groove"))
    override val allName = NAME
    override fun folder(s: Settings) = s.stepManiaFolder
    override fun withFolder(s: Settings, folder: String) = s.copy(stepManiaFolder = folder)
    override val folderDesc = "stepmania_folder_desc"
    override val folderMissing = "stepmania_folder_missing"
    override fun wanted(name: String) = kind(name) in SONG_FILES || kind(name) == COURSE
    // The main folder has the game's own files too, and copies of the songs' ones in its cache.
    override fun inside(folders: List<String>) = if (folders.none { it.lowercase() in SONG_FOLDERS }) folders else folders.filter { it.lowercase() in SONG_FOLDERS + COURSE_FOLDERS }

    override fun songs(entries: List<Entry>): List<Pair<Entry, Track>> = entries.filter { kind(it.file) in SONG_FILES }.groupBy { it.dir }.values.mapNotNull { same ->
        // One song, often in two formats: the newest one that can be read.
        same.sortedBy { SONG_FILES.indexOf(kind(it.file)) }.firstNotNullOfOrNull { e -> parse(e)?.let { e to it } }
    }

    /** The pack: the folder that holds the song's. */
    override fun group(e: Entry) = e.dir.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotEmpty() && it.lowercase() !in SONG_FOLDERS }

    override fun lists(entries: List<Entry>, songs: List<Pair<Entry, Track>>): List<Triple<String, String, List<Track>>> {
        val courses = entries.filter { kind(it.file) == COURSE }.ifEmpty { return emptyList() }
        val byFolder = songs.groupBy { (e, _) -> e.dir.substringAfterLast('/').lowercase() }
        val byTitle = songs.groupBy { it.second.title.lowercase() }
        /** "Pack/Song" or "Song"; a song the game picks by itself ("*", "BEST1", "Pack/\*") is nobody's in particular. */
        fun find(wanted: String): Track? {
            val song = wanted.substringAfterLast('/').trim().lowercase()
            val found = byFolder[song] ?: byTitle[song] ?: return null
            if ('/' !in wanted) return found.first().second
            val pack = wanted.substringBeforeLast('/').substringAfterLast('/').trim()
            return found.firstOrNull { group(it.first).equals(pack, true) }?.second
        }
        return courses.mapNotNull { c ->
            val tags = tags(c.text)
            val list = tags.filter { it.first == "SONG" }.mapNotNull { it.second.firstOrNull()?.let(::find) }
            if (list.isEmpty()) null
            else Triple("$COURSE_ID${c.dir}/${c.file}", tags.firstOrNull { it.first == "COURSE" }?.second?.firstOrNull()?.ifEmpty { null } ?: c.file.substringBeforeLast('.'), list)
        }
    }

    companion object {
        const val SERVICE = "stepmania"
        const val NAME = "StepMania songs"
        private const val COURSE = "crs"
        private const val COURSE_ID = "course:"
        /** The formats of a song, the one to prefer first. */
        private val SONG_FILES = listOf("ssc", "sm", "dwi")
        private val SONG_FOLDERS = setOf("songs", "additionalsongs")
        private val COURSE_FOLDERS = setOf("courses", "additionalcourses")
        /** Where the steps begin: nothing after says what the song is. */
        private val STEPS = setOf("NOTES", "NOTES2", "NOTEDATA", "SINGLE", "DOUBLE", "COUPLE", "SOLO")

        private fun kind(name: String) = name.substringAfterLast('.', "").lowercase()

        /**
         * The tags of a file, `#NAME:value:value;`, up to the steps. As the game reads them: `//` starts a comment,
         * `\` keeps the next letter as it is, and a `#` that starts a line ends a value whose `;` was forgotten.
         */
        internal fun tags(text: String): List<Pair<String, List<String>>> {
            val out = ArrayList<Pair<String, List<String>>>()
            var parts: MutableList<StringBuilder>? = null
            var lineStart = true
            fun end() { parts?.let { p -> out += p.first().toString().trim().uppercase() to p.drop(1).map { it.toString().trim() } }; parts = null }
            var i = 0
            while (i < text.length) {
                val c = text[i]
                val now = parts
                when {
                    c == '/' && text.getOrNull(i + 1) == '/' -> { while (i < text.length && text[i] != '\n') i++; continue }
                    c == '#' && (now == null || lineStart) -> { end(); if (out.lastOrNull()?.first in STEPS) return out; parts = mutableListOf(StringBuilder()) }
                    now == null -> if (c == '\\') i++
                    c == ';' -> { end(); if (out.last().first in STEPS) return out }
                    c == ':' -> { if (now.size == 1 && now[0].toString().trim().uppercase() in STEPS) return out; now += StringBuilder() }
                    c == '\\' && i + 1 < text.length -> now.last().append(text[++i])
                    else -> now.last().append(c)
                }
                lineStart = c == '\n' || c == '\r' || lineStart && (c == ' ' || c == '\t')
                i++
            }
            end()
            return out
        }

        /** The song a file describes; null without a title. */
        fun parse(e: Entry): Track? {
            val tags = tags(e.text)
            fun v(k: String) = tags.firstOrNull { it.first == k }?.second?.firstOrNull().orEmpty()
            val title = v("TITLE").ifEmpty { return null }
            return Track(
                id = "sm:${e.dir}", title = GameTitles.title("$title ${v("SUBTITLE")}".trim()), artists = GameTitles.artists(v("ARTIST")),
                genre = v("GENRE"), bpm = tempo(tags.firstOrNull { it.first == "DISPLAYBPM" }?.second?.singleOrNull().orEmpty(), v("BPMS").ifEmpty { v("BPM") }),
            )
        }

        /** Beats a minute: the ones the game shows ("90:180" and "*" are not one), else those of the song when they never change; 0 when there is not one number. */
        private fun tempo(shown: String, all: String): Int =
            (shown.toDoubleOrNull() ?: all.split(',').mapNotNull { it.substringAfter('=').trim().toDoubleOrNull() }.distinct().singleOrNull())
                ?.takeIf { it in 20.0..999.0 }?.roundToInt() ?: 0
    }
}
