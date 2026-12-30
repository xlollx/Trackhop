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

    /** When the folder was last found as it should be, or written; null before the first time. */
    fun writtenAt(env: ServerEnv): Long? = kv(env)["ok"]?.toLongOrNull()

    private fun remember(env: ServerEnv, problem: String?) {
        if (problem == null) { kv(env)["problem"] = ""; kv(env)["ok"] = System.currentTimeMillis().toString() }
        else if (problem != kv(env)["problem"]) {
            // One line in the log per new trouble, not one per sync.
            env.log("wanted-folder", problem)
            kv(env)["problem"] = problem
        }
    }

    /** Why [folder] cannot hold the files (the server's own checks), or null. For a folder that must exist already (the games folder). */
    fun folderProblem(folder: String): String? {
        val dir = File(folder)
        if (!dir.isDirectory) return tx("web_is_not_a_folder_here_create", folder)
        if (!dir.canWrite()) return tx("web_is_not_a_folder_trackhop_can_2", folder)
        return null
    }

    /** What [run] and the page use to tell Docker; tests replace it. */
    internal var dockerCheck: () -> Boolean = ::isDocker

    /** True inside a Docker (or other container) run. */
    fun isDocker(): Boolean = File("/.dockerenv").exists() ||
        runCatching { File("/proc/1/cgroup").readText().let { "docker" in it || "containerd" in it } }.getOrDefault(false)

    /** True when [dir], or a folder above it other than "/", is a mount point: the files then reach the host. */
    fun isMounted(dir: File): Boolean {
        val points = runCatching {
            File("/proc/self/mountinfo").readLines().mapNotNull { it.split(' ').getOrNull(4)?.replace("\\040", " ") }
        }.getOrNull() ?: return true // cannot tell: do not block
        var f: File? = dir.absoluteFile.normalize()
        while (f != null && f.parent != null) { if (f.path in points) return true; f = f.parentFile }
        return false
    }

    /** The folder inside the data folder that "Use Trackhop's data folder" picks. */
    fun dataFolder(dataDir: File): File = File(dataDir, "lists")

    /** [dir] is [root] or under it, compared by path elements (Windows' "\\" and Unix's "/" alike). */
    private fun inside(dir: File, root: File): Boolean =
        dir.toPath().toAbsolutePath().normalize().startsWith(root.toPath().toAbsolutePath().normalize())

    private fun dockerHelp(folder: String) =
        "${tx("web_is_not_a_folder_from_your", folder)} " +
            "${tx("web_add_this_line_under_the_trackhop", folder)} " +
            tx("web_then_run_compose")

    /**
     * Why [folder] cannot take the list's files, or null. In Docker, a folder outside [dataDir] must be a mounted
     * volume ([mounted]); elsewhere any local folder that exists (or can be made) and is writable. With [create]
     * the folder is made when missing. [docker] and [mounted] are injectable for tests.
     */
    fun wantedProblem(folder: String, dataDir: File, create: Boolean = false, docker: Boolean = isDocker(), mounted: (File) -> Boolean = ::isMounted): String? {
        val dir = File(folder)
        if (dir.exists() && !dir.isDirectory) return tx("web_is_a_file_not_a_folder", folder)
        if (docker && !inside(dir, dataDir)) {
            if (!dir.isDirectory || !mounted(dir)) return dockerHelp(folder)
            if (!dir.canWrite()) return tx("web_is_mounted_but_trackhop_cannot", folder)
            return null
        }
        if (!dir.isDirectory) {
            var up: File? = dir.absoluteFile.parentFile
            while (up != null && !up.exists()) up = up.parentFile
            if (up == null || !up.isDirectory || !up.canWrite()) return tx("web_does_not_exist_and_cannot_be", folder)
            if (create && !dir.mkdirs() && !dir.isDirectory) return tx("web_could_not_be_created", folder)
            return null
        }
        if (!dir.canWrite()) return tx("web_is_not_a_folder_trackhop_can_2", folder)
        return null
    }

    /** Names of the list's files now in [folder], for the page after Save. */
    fun filesIn(folder: String): List<String> =
        File(folder).listFiles { f -> f.isFile && f.name.startsWith("trackhop-missing") }.orEmpty().map { it.name }.sorted()

    private val lookingUp = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ServerEnv, Boolean>())

    /** Asks MusicBrainz for the artists the Lidarr list still lacks (about one a second), within [budgetMs]. */
    internal fun lidarrPass(
        env: ServerEnv, budgetMs: Long = 4 * 60_000L,
        lookUp: suspend (ServerEnv, List<com.xlollx.songport.sync.Wanted.Want>) -> com.xlollx.songport.sync.Wanted.LidarrList =
            { e, w -> com.xlollx.songport.sync.Wanted.lidarr(e, w, lookUp = true, budgetMs = budgetMs, log = false) },
    ) {
        val wants = com.xlollx.songport.sync.Wanted.list(env)
        val r = kotlinx.coroutines.runBlocking { lookUp(env, wants) }
        env.log("wanted-folder", "Lidarr list: ${r.json.size} artists found, ${r.leftOut} left")
    }

    /** True when the Lidarr list is on and some artists are still unknown (nothing is asked). */
    internal fun lidarrIncomplete(env: ServerEnv): Boolean {
        val s = env.store.data.settings
        if (com.xlollx.songport.sync.Wanted.Format.LIDARR !in WantedFolder.parseFormats(s.wantedFolderFormats)) return false
        return com.xlollx.songport.sync.Wanted.lidarrKnown(env, com.xlollx.songport.sync.Wanted.list(env)).leftOut > 0
    }

    /** True while the background pass runs, so the page can say the list is still filling in. */
    fun lookingUp(env: ServerEnv): Boolean = synchronized(lookingUp) { env in lookingUp }

    /**
     * Looks the missing artists up in the background, one pass at a time per server (a single queue to MusicBrainz's
     * one-a-second pace: several callers at once only wait behind each other), again while a pass still finds some,
     * then rewrites the files that changed. Never blocks the caller.
     */
    internal fun startLidarrLookup(env: ServerEnv, passes: Int = 12) {
        if (!lookupEnabled || !env.store.data.settings.isrcLookup || !synchronized(lookingUp) { lookingUp.add(env) }) return
        Thread({
            try {
                var left = lidarrLeft(env)
                for (i in 1..passes) {
                    if (left <= 0) break
                    lidarrPass(env)
                    val now = lidarrLeft(env)
                    if (now >= left) break // nothing new found: the rest has no id, or MusicBrainz is not answering; the next run tries again
                    left = now
                }
                run(env, lookup = false)
            } catch (e: Exception) { env.log("wanted-folder", "Lidarr lookup stopped: ${e.message ?: e.javaClass.simpleName}") }
            finally { synchronized(lookingUp) { lookingUp.remove(env) } }
        }, "wanted-lidarr").apply { isDaemon = true }.start()
    }

    private fun lidarrLeft(env: ServerEnv) =
        com.xlollx.songport.sync.Wanted.lidarrKnown(env, com.xlollx.songport.sync.Wanted.list(env)).leftOut

    /**
     * Lidarr's list at once, with what is known (nothing is asked inside the request: lookups queue behind syncs and
     * each other on MusicBrainz's pace, so a request could wait minutes); the rest is looked up in the background.
     */
    fun lidarrNow(env: ServerEnv, wants: List<com.xlollx.songport.sync.Wanted.Want>): com.xlollx.songport.sync.Wanted.Export {
        val out = com.xlollx.songport.sync.Wanted.Format.LIDARR.exportKnown(env, wants)
        if (out.leftOut > 0) startLidarrLookup(env)
        return out
    }

    /** Tests switch the network lookups off. */
    internal var lookupEnabled = true

    /** Writes what the settings ask for. Never throws; the outcome is in [problem]. */
    fun run(env: ServerEnv, lookup: Boolean = true): Unit = synchronized(env) {
        try {
            val s = env.store.data.settings
            val folder = s.wantedFolder.trim()
            if (folder.isEmpty()) { kv(env)["problem"] = ""; return }
            if (!env.may(Permissions.FOLDERS)) return
            wantedProblem(folder, env.dataDir, create = true, docker = dockerCheck())?.let { return remember(env, it) }
            val r = WantedFolder.sync(env.store.data, env, DirSink(File(folder)), where = folder) ?: return
            remember(env, when {
                r.foreign.isNotEmpty() -> tx("web_left_alone_trackhop_did_not_make", r.foreign.joinToString(", "))
                r.error != null -> tx("web_could_not_write_to", folder, r.error)
                else -> null
            })
            if (lookup && r.error == null && lidarrIncomplete(env)) startLidarrLookup(env)
            if (r.written.isNotEmpty() || r.removed.isNotEmpty()) env.log("wanted-folder", "wrote ${r.written.size} files to $folder" + if (r.removed.isNotEmpty()) ", removed ${r.removed.size}" else "")
        } catch (e: Exception) {
            remember(env, tx("web_could_not_write_the_list_to", e.message ?: e.javaClass.simpleName))
        }
    }
}
