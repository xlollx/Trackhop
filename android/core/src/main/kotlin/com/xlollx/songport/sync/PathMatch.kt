package com.xlollx.songport.sync

import java.text.Normalizer

/**
 * The same file on both sides (#103): a library that knows where its files are (iTunes' `Location`,
 * rekordbox, an M3U of paths) synced to a personal server that holds those very files (Subsonic's
 * `path`, Jellyfin/Emby's `Path`, Plex's `Media.Part.file`). The two roots differ (a Mac's iTunes
 * folder, the server's /music), so only the end of a path is compared: the file's name and up to two
 * folders above it, URL-decoded (`file://`, `%20`), `/` and `\` alike, case and Unicode form folded,
 * and a folder named in brackets as Navidrome names an untagged one ("[Unknown Artist]") as without.
 * When they agree the song is found for sure, even if the file has no tags at all.
 *
 * Kotlin and java only: the same rule for the app, Desktop and Docker.
 */
object PathMatch {
    /** How many parts of a path's end are compared: the file and two folders. */
    private const val PARTS = 3
    private val SCHEME = Regex("""^[A-Za-z][\w+.-]*://""")
    private val ESCAPE = Regex("""(?:%[0-9A-Fa-f]{2})+""")
    /** The host of a `file://host/…` address ("localhost", or none). */
    private val HOST = Regex("""^//[^/]*""")

    /**
     * [entry] of a playlist file when it names a file (a path, a `file://` address), null for a
     * web address (a stream) or a bare name with no folder.
     */
    fun local(entry: String): String? {
        val e = entry.trim()
        if (e.isEmpty() || ('/' !in e && '\\' !in e)) return null
        if (SCHEME.containsMatchIn(e) && !e.startsWith("file:", ignoreCase = true)) return null
        return e
    }

    /** The last [PARTS] parts of [path], folded for comparing; empty for none. */
    fun tail(path: String?): List<String> {
        if (path.isNullOrBlank()) return emptyList()
        var p = path.trim()
        // A file:// address is URL-encoded ("%20"); a plain path is the file's name as it is.
        if (p.startsWith("file:", ignoreCase = true)) p = decode(p.substring(5).replace(HOST, ""))
        val parts = p.replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." }
        return parts.takeLast(PARTS).map { fold(it) }
    }

    /**
     * True when [a] and [b] end the same way: as many parts as the shorter one has, up to [PARTS],
     * and at least the file and its folder (a bare file name says too little: "01 Intro.mp3").
     */
    fun same(a: List<String>, b: List<String>): Boolean {
        val need = minOf(PARTS, a.size, b.size)
        if (need < 2) return false
        for (i in 1..need) if (a[a.size - i] != b[b.size - i]) return false
        return true
    }

    fun same(a: String?, b: String?): Boolean = a != null && b != null && same(tail(a), tail(b))

    /** The file's name without its extension: what a server names an untagged file, to search by. */
    fun stem(path: String?): String? {
        if (path.isNullOrBlank()) return null
        var p = path.trim()
        if (p.startsWith("file:", ignoreCase = true)) p = decode(p)
        val name = p.replace('\\', '/').substringAfterLast('/').trim()
        return name.substringBeforeLast('.').trim().ifEmpty { null }
    }

    private fun fold(part: String): String {
        val n = Normalizer.normalize(part, Normalizer.Form.NFC).lowercase()
        return if (n.length > 2 && n.startsWith('[') && n.endsWith(']')) n.substring(1, n.length - 1).trim() else n
    }

    /** `%20` and the like as UTF-8 bytes; what is not UTF-8 stays as written. */
    private fun decode(s: String): String = ESCAPE.replace(s) { m ->
        val bytes = m.value.split('%').filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
        val text = String(bytes, Charsets.UTF_8)
        if ('\uFFFD' in text) m.value else text
    }
}
