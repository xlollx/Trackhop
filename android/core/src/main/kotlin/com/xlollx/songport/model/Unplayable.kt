package com.xlollx.songport.model

import kotlinx.serialization.Serializable

/**
 * An entry a service lists but can no longer play: the track as listed (with what removing it needs:
 * uri, item id), its position in the playlist, why the service refuses it (see
 * [com.xlollx.songport.sync.Unplayable]; "" when it did not say), and the playable version the
 * service itself puts in its place when it has one (Spotify's relinking). [named]: [track] still says
 * which song it was; false when its words are the service's own ("Deleted video") or its substitute's.
 */
@Serializable
data class UnplayableEntry(val track: Track, val index: Int, val reason: String = "", val relinked: Track? = null, val named: Boolean = true) {
    /** Stable within one scan: an entry is its position and its id. */
    val key: String get() = "$index:${track.id}"
}

/**
 * One replacement made by the tool: what was taken out and what went in (null: only removed), and the
 * place the entry had ([index], -1 in a fix kept by a version before 2.5). [stays]: the entry is in the
 * playlist all the same (the service took the new version and did not let this one go): an undo only takes
 * the new version out. [noted]: the playlists' news had the song taken out, and an undo gives it back to them.
 * [cameBack]: the entry had left the playlist before, and [added] only came in ([com.xlollx.songport.sync.PlaysAgain]):
 * an undo takes it out, and there is nothing to put back.
 */
@Serializable
data class UnplayableSwap(val removed: Track, val added: Track? = null, val index: Int = -1, val stays: Boolean = false, val noted: Boolean = false, val cameBack: Boolean = false)

/** What the tool changed in one playlist, kept so it can be undone. [tool]: which one, "" for "Unplayable tracks" itself. */
@Serializable
data class UnplayableFix(val provider: String, val playlistId: String, val playlistName: String, val at: Long, val swaps: List<UnplayableSwap>, val tool: String = "")
