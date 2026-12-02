package com.xlollx.songport.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * "Start from scratch" (Settings; the Desktop and Docker one is DataReset): everything Trackhop keeps
 * in its own private folders on this phone is deleted, its queued work and notifications are
 * cancelled, and the app starts again on the first-run screen. Nothing outside the app's own folders
 * is touched: not the folders chosen through the system's picker, not exported or backup files, not
 * the playlists on the services. [empty] says no to a folder that is not inside the app's own.
 */
object AppReset {
    /** What has to be typed to confirm (the same word as Desktop). */
    const val WORD = "RESET"

    fun confirms(typed: String): Boolean = typed.trim() == WORD

    /** Why [dir] must not be emptied (it is not strictly inside [base], the app's own data folder), null when it may. */
    fun refusal(dir: File, base: File): String? {
        val b = runCatching { base.canonicalFile.toPath() }.getOrNull() ?: return "The app folder cannot be read."
        if (b.nameCount < 2) return "The app folder $b is too broad."
        val d = runCatching { dir.canonicalFile.toPath() }.getOrNull() ?: return "$dir cannot be read."
        if (d == b || !d.startsWith(b)) return "$d is not inside the app's own folder."
        return null
    }

    /**
     * Empties [dir] (the folder itself stays), links removed as links and never followed. Returns how
     * many files and folders went; a folder that does not exist is nothing to do; throws when [refusal] says no.
     */
    fun empty(dir: File, base: File): Int {
        if (!dir.exists() && !Files.isSymbolicLink(dir.toPath())) return 0
        refusal(dir, base)?.let { throw IllegalStateException(it) }
        val root = dir.canonicalFile.toPath()
        var n = 0
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult { if (Files.deleteIfExists(file)) n++; return FileVisitResult.CONTINUE }
            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            override fun postVisitDirectory(d: Path, exc: IOException?): FileVisitResult {
                if (d != root && runCatching { Files.deleteIfExists(d) }.getOrDefault(false)) n++
                return FileVisitResult.CONTINUE
            }
        })
        return n
    }

    /** The app's own folders that are emptied: its files (the store), caches, preferences (the sign-ins) and databases. */
    internal fun ownFolders(ctx: Context): List<File> = listOfNotNull(
        ctx.filesDir, ctx.cacheDir, ctx.codeCacheDir, ctx.noBackupFilesDir,
        File(ctx.applicationInfo.dataDir, "shared_prefs"), File(ctx.applicationInfo.dataDir, "databases"),
    )

    /**
     * Everything the app keeps, gone: the work queued in WorkManager (every sync's schedule, the backups,
     * the checks) and the notifications are cancelled, the permissions to folders the person picked are
     * let go (the folders and their files stay), the app's own folders are emptied and so is the sign-ins' key.
     * Blocking: call it off the main thread. Returns how many files and folders were deleted.
     */
    fun wipe(ctx: Context): Int {
        val app = ctx.applicationContext
        runCatching { androidx.work.WorkManager.getInstance(app).also { it.cancelAllWork(); it.pruneWork() } }
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(app).cancelAll()
            val nm = app.getSystemService(android.app.NotificationManager::class.java)
            nm?.notificationChannels?.forEach { c -> runCatching { nm.deleteNotificationChannel(c.id) } }
        }
        runCatching { app.contentResolver.persistedUriPermissions.forEach { p -> runCatching { app.contentResolver.releasePersistableUriPermission(p.uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } } }
        val base = File(app.applicationInfo.dataDir)
        var n = 0
        ownFolders(app).forEach { n += runCatching { empty(it, base) }.getOrDefault(0) }
        runCatching { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("songport_master") }
        return n
    }

    /**
     * [wipe], again a moment later (whatever was being written meanwhile goes too: the store would
     * otherwise write itself back), then the app opens afresh on its first-run screen. The process
     * ends without saving what it holds. Off the main thread; [onFailed] says why when it did not work.
     */
    fun resetAndRestart(ctx: Context, onFailed: (String) -> Unit = {}) {
        val app = ctx.applicationContext
        Thread {
            try {
                wipe(app)
                Thread.sleep(700)
                wipe(app)
                val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.let { android.content.Intent.makeRestartActivityTask(it) }
                if (launch != null) app.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                Thread.sleep(300)
                android.os.Process.killProcess(android.os.Process.myPid())
            } catch (e: Throwable) {
                onFailed(e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }
}
