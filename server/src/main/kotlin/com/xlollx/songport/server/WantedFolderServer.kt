package com.xlollx.songport.server

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.sync.WantedFolder
import java.io.File

/**
 * "Also save to a folder" (Tools › Missing on my server): the list written to a folder of the server
 * after every sync that changes it, at startup and when the setting is saved. Nothing in here ever
 * fails a sync: a problem is one log line and a note on the page ([problem]).
 */
internal object WantedFolderServer {
    /** The files go to [dir] whole: written beside, then renamed ([AtomicFiles]). */
    class DirSink(private val dir: File) : WantedFolder.Sink {
        override fun names() = dir.listFiles { f -> f.isFile }.orEmpty().map { it.name }.toSet()
        override fun write(name: String, mime: String, bytes: ByteArray) = AtomicFiles.write(File(dir, name), bytes)
        override fun delete(name: String) { File(dir, name).delete() }
    }

    private fun kv(env: ServerEnv) = env.keyValues("wanted_folder_state")

    /** What went wrong the last time, for the page and the API; null when all is well. */
    fun problem(env: ServerEnv): String? = kv(env)["problem"]?.takeIf { it.isNotEmpty() }

    private fun remember(env: ServerEnv, problem: String?) {
        if (problem == null) { kv(env)["problem"] = ""; kv(env)["ok"] = System.currentTimeMillis().toString() }
        else if (problem != kv(env)["problem"]) {
            // One line in the log per new trouble, not one per sync.
            env.log("wanted-folder", problem)
            kv(env)["problem"] = problem
        }
    }

    /** Why [folder] cannot hold the files (the server's own checks), or null. */
    fun folderProblem(folder: String): String? {
        val dir = File(folder)
        if (!dir.isDirectory) return "$folder is not a folder here: create it (or mount it, with Docker) first."
        if (!dir.canWrite()) return "$folder is not a folder Trackhop can write to."
        return null
    }

    /** Writes what the settings ask for. Never throws; the outcome is in [problem]. */
    fun run(env: ServerEnv): Unit = synchronized(env) {
        try {
            val s = env.store.data.settings
            val folder = s.wantedFolder.trim()
            if (folder.isEmpty()) { kv(env)["problem"] = ""; return }
            if (!env.may(Permissions.FOLDERS)) return
            folderProblem(folder)?.let { return remember(env, it) }
            val r = WantedFolder.sync(env.store.data, env, DirSink(File(folder)), where = folder) ?: return
            remember(env, when {
                r.foreign.isNotEmpty() -> "Left alone, Trackhop did not make ${r.foreign.joinToString(", ")}: rename or remove it and it will be written."
                r.error != null -> "Could not write to $folder: ${r.error}"
                else -> null
            })
            if (r.written.isNotEmpty() || r.removed.isNotEmpty()) env.log("wanted-folder", "wrote ${r.written.size} files to $folder" + if (r.removed.isNotEmpty()) ", removed ${r.removed.size}" else "")
        } catch (e: Exception) {
            remember(env, "Could not write the list to its folder: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}
