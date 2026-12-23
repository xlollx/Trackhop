package com.xlollx.songport.ios.app

/** What the screens draw, whole: made again at each change, so that a screen only ever shows it. */
class AppState(
    val servers: List<ServerRow>, val files: List<FileRow>, val syncs: List<SyncRow>,
    /** The saved data could not be read at this start: the app began empty, and a copy of what was there is kept. */
    val damaged: Boolean,
)

/**
 * A Subsonic server the person signed in to. [name]: its address as short as it can be. [signedIn]: false when its
 * password is no longer in the Keychain (the app signed again by someone else): it has to be typed again.
 */
class ServerRow(val id: String, val name: String, val address: String, val away: String, val user: String, val signedIn: Boolean)

/** A list of songs imported from a file or pasted. */
class FileRow(val id: String, val songs: Int)

class PlaylistRow(val id: String, val name: String, val songs: Int, val mine: Boolean)

/** A saved sync. [listId]: the imported list it reads, if it reads one; [run]: while it runs; [last]: how it ended the last time, null when it never ran; [signIn]: the server whose password is asked for again before it can run. */
class SyncRow(val id: String, val name: String, val from: String, val to: String, val listId: String?, val signIn: ServerRow?, val run: RunView?, val last: ResultView?)

/**
 * Where a run is. [step]: one of the engine's steps in small letters ("matching", "adding"...), "starting" before the
 * first; [done] of [total], 0 when it is not counted; [song]: the one it is at.
 */
class RunView(val step: String, val done: Int, val total: Int, val song: String, val stopping: Boolean)

/** How a run ended. [outcome]: "done", "stopped" by the person, "interrupted" (the app was closed), "failed" with [error]. */
class ResultView(
    val outcome: String, val error: String, val at: Long, val songs: Int, val added: Int,
    val notFound: List<SongRow>, val unsure: List<PairRow>, val notAdded: List<String>, val notes: List<String>,
)

class SongRow(val id: String, val title: String, val artist: String, val album: String)

/** A match the engine is not sure of: [wanted], the song of the list, and [chosen], the one it added. */
class PairRow(val id: String, val wanted: String, val chosen: String)
