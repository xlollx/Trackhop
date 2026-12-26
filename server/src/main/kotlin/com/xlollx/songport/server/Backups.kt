package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LibraryTools
import java.io.File

/**
 * Full backups, as the app's Tools › Full backup and Settings › Backups: every playlist and the
 * library of each connected service saved as dated File playlists (the last versions kept), by hand
 * or on a schedule, and copied to a folder of the user's choice when one is set (a second volume, a
 * NAS share): only the files the folder does not have yet, by name, so it keeps every version.
 */
object Backups {
    const val TITLE = "Backup"

    /** The services a backup reads: connected, and not File itself. */
    fun services(env: ServerEnv): List<MusicProvider> =
        Providers.connectors().filter { it !is LocalFilesProvider && !it.linkOnly && (!it.requiresAuth || it.isConnected(env)) }

    /** Backs up [providers] (all of [services] by default); the result as HTML for the task's page. */
    suspend fun run(env: ServerEnv, providers: List<MusicProvider> = services(env), progress: (String) -> Unit = {}): String {
        val sb = StringBuilder()
        var failures = 0
        for (p in providers) {
            progress("${p.label(env)}…")
            val r = runCatching {
                LibraryTools.backupAll(env, p) { pr -> progress(tx("web_playlists", p.label(env), pr.done, pr.total)) }
            }
            r.exceptionOrNull()?.let { failures++; sb.append("""<div class="card err"><b>${h(p.label(env))}</b>: ${h(it.message)}</div>""") }
            r.getOrNull()?.let { res ->
                failures += res.failures.size
                sb.append("""<div class="card ok">${th("web_playlists_tracks", h(p.label(env)), res.playlists, res.tracks)}${if (res.unchanged > 0) " ${th("web_unchanged_since_the_last_backup", res.unchanged)}" else ""}""")
                if (res.failures.isNotEmpty()) sb.append("""<br><span class="err">${th("finder_failed", h(res.failed.joinToString(", ")))}</span>""")
                sb.append("</div>")
            }
        }
        val copied = runCatching { copyToFolder(env) }
        copied.getOrNull()?.let { if (it > 0) sb.append("""<p class="muted">${th("web_copied_new_files_to", it, h(env.store.data.settings.backupFolder))}</p>""") }
        // Only after a copy that went well: a folder that cannot be written to loses nothing.
        if (copied.isSuccess) runCatching { deleteOld(env) }.getOrNull()?.takeIf { it > 0 }?.let { sb.append("""<p class="muted">${h(env.plural("backup_keep_deleted", it, it))}</p>""") }
        copied.exceptionOrNull()?.let { sb.append("""<div class="card err">${th("web_copy_to_the_folder", h(it.message))}</div>""") }
        env.kv()["last"] = System.currentTimeMillis().toString()
        env.log("backup", "${providers.size} services backed up, $failures failures")
        Api.notifyBackup(env, providers.size, failures)
        return sb.append("""<p><a href="/connectors/csv">${th("web_see_the_files")}</a></p>""").toString()
    }

    /** Copies the File playlists the backup folder does not have yet. Returns how many. */
    fun copyToFolder(env: ServerEnv): Int {
        if (!env.may(Permissions.FOLDERS)) return 0
        val folder = env.store.data.settings.backupFolder.trim().ifEmpty { return 0 }
        val dir = File(folder)
        if (!dir.isDirectory || !dir.canWrite()) throw IllegalStateException(tx("web_is_not_a_folder_trackhop_can", folder))
        var n = 0
        LocalFilesProvider.dir(env).listFiles { f -> f.isFile && f.extension == "csv" }.orEmpty().forEach { f ->
            val out = File(dir, f.name)
            // Whole or not at all: a copy stopped half way (the server stopped, the disk full) must not
            // leave a file cut short that the next run would skip as "already there".
            if (!out.exists()) { com.xlollx.songport.data.AtomicFiles.copy(f, out); n++ }
        }
        // The set-up of the day: restoring the folder gives the syncs back, not only the playlists.
        val config = File(dir, com.xlollx.songport.data.ConfigBackup.fileName())
        if (!config.exists()) { com.xlollx.songport.data.AtomicFiles.write(config) { com.xlollx.songport.data.ConfigBackup.write(env, it, "Trackhop (scheduled backup)") }; n++ }
        return n
    }

    /** The copies in the backup folder past the days asked for (Settings.backupKeepDays; never by default): only Trackhop's own files ([OldBackups]). Returns how many went. */
    fun deleteOld(env: ServerEnv, now: Long = System.currentTimeMillis()): Int {
        val s = env.store.data.settings
        val folder = s.backupFolder.trim()
        if (s.backupKeepDays <= 0 || folder.isEmpty() || !env.may(Permissions.FOLDERS)) return 0
        val here = LocalFilesProvider.dir(env)
        // Its own data folder given as the copies' folder: those are the playlists themselves.
        if (File(folder).canonicalFile == here.canonicalFile) return 0
        val n = com.xlollx.songport.data.OldBackups.delete(File(folder), s.backupKeepDays, here.list().orEmpty().toSet(), now)
        if (n > 0) env.log("backup", "$n copies older than ${s.backupKeepDays} days deleted from the folder")
        return n
    }

    fun lastRun(env: ServerEnv): Long = env.kv()["last"]?.toLongOrNull() ?: 0

    /** True when the backup schedule says it is time. */
    fun isDue(env: ServerEnv, now: Long): Boolean {
        val s = env.store.data.settings.backupSchedule
        return s != Schedule.MANUAL && now - lastRun(env) >= s.minutes * 60_000 && !Tasks.running(TITLE)
    }

    private fun ServerEnv.kv() = keyValues("backup_state")
}
