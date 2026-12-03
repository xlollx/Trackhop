package com.xlollx.songport.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.sync.SyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The GitHub build installs its own updates (never the fdroid build, which F-Droid updates, nor the
 * store builds; AppUpdates already stays quiet when F-Droid, Obtainium or a store installed it). The
 * release's APK is downloaded from GitHub, checked against the SHA-256 GitHub published for it and
 * against the installed app's signing certificates, and only then handed to Android's installer.
 * The first time the person allows "Install unknown apps" and confirms; from then on Trackhop is its
 * own installer, and on Android 12+ later updates go in without a tap, on Wi-Fi while charging,
 * never during a sync. Every outcome goes to the Log ("update").
 */
object SelfUpdate {
    const val supported = true
    internal const val EXTRA_QUIET = "quiet"
    private const val WORK = "self-update"
    private const val MAX_BYTES = 300L * 1024 * 1024

    sealed interface Step {
        data object Idle : Step
        data object Working : Step
        data class Failed(val text: Int) : Step
    }

    private val stepState = MutableStateFlow<Step>(Step.Idle)
    val step: StateFlow<Step> = stepState
    private val busy = AtomicBoolean(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("self_update", Context.MODE_PRIVATE)
    private fun log(ctx: Context, message: String) = Diagnostics.log(ctx, "update", message)

    fun autoInstall(ctx: Context): Boolean = prefs(ctx).getBoolean("auto", true)

    fun setAutoInstall(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("auto", on).apply()
        if (on) scheduleQuiet(ctx) else runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(WORK) }
    }

    fun settingTexts(ctx: Context): Pair<String, String> =
        ctx.getString(R.string.settings_update_auto) to ctx.getString(R.string.settings_update_auto_summary)

    /** AppUpdates found GitHub's latest release ([releaseJson]): kept for the update screen and the quiet install. */
    fun found(ctx: Context, releaseJson: String) {
        val r = SelfUpdateRules.parse(releaseJson)
        val e = prefs(ctx).edit()
        if (r == null) e.remove("name") else e.putString("name", r.versionName).putString("notes", r.notes)
            .putString("url", r.apkUrl).putString("sha", r.sha256).putString("page", r.pageUrl)
        e.apply()
        if (r != null && UpdateState.newer(r.versionName, BuildConfig.VERSION_NAME)) scheduleQuiet(ctx)
    }

    /** The release found last, when it is newer than the running Trackhop. */
    fun newer(ctx: Context): SelfUpdateRules.Release? {
        val p = prefs(ctx)
        val name = p.getString("name", null)?.takeIf { UpdateState.newer(it, BuildConfig.VERSION_NAME) } ?: return null
        return SelfUpdateRules.Release(
            name, p.getString("notes", null).orEmpty(), p.getString("url", null) ?: return null,
            p.getString("sha", null) ?: return null, p.getString("page", null),
        )
    }

    /** Opens the update screen (notes, Install); false when there is nothing checkable to install. */
    fun open(ctx: Context): Boolean {
        if (newer(ctx) == null) return false
        return runCatching { ctx.startActivity(Intent(ctx, SelfUpdateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /** "Install unknown apps" allowed for Trackhop. */
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Trackhop installed the running version itself: Android 12+ then lets it update without a tap. */
    private fun ownInstaller(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 31 && runCatching {
        ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName == ctx.packageName
    }.getOrDefault(false)

    /** The install that needs no tap, waiting for Wi-Fi and the charger; skipped until Trackhop is its own installer. */
    private fun scheduleQuiet(ctx: Context) {
        if (!autoInstall(ctx) || !AppUpdates.enabled(ctx) || !canInstall(ctx) || !ownInstaller(ctx)) return
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
        runCatching {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SelfUpdateWorker>().setConstraints(constraints).build(),
            )
        }
    }

    enum class Outcome { NOTHING, HANDED, LATER, FAILED }

    /**
     * Downloads the newer release, checks it and hands it to the installer. [quiet] is the background
     * run: it never asks for a tap and leaves the update for later while a sync runs.
     */
    suspend fun run(ctx: Context, quiet: Boolean): Outcome = withContext(Dispatchers.IO) {
        val r = newer(ctx) ?: return@withContext Outcome.NOTHING
        if (!busy.compareAndSet(false, true)) return@withContext Outcome.NOTHING
        stepState.value = Step.Working
        val dir = File(ctx.cacheDir, "update")
        try {
            if (quiet && SyncState.running.value.isNotEmpty()) return@withContext Outcome.LATER
            dir.deleteRecursively(); dir.mkdirs()
            val file = File(dir, "Trackhop.apk")
            if (!download(r.apkUrl, file)) {
                log(ctx, "${r.versionName}: download failed")
                stepState.value = Step.Failed(R.string.self_update_failed)
                return@withContext Outcome.FAILED
            }
            val verdict = SelfUpdateRules.verify(r, archive(ctx, file), ctx.packageName, BuildConfig.VERSION_CODE.toLong(), certs(installed(ctx)))
            if (verdict != SelfUpdateRules.Verdict.OK) {
                log(ctx, "${r.versionName}: not installed, the downloaded file failed the check ($verdict)")
                stepState.value = Step.Failed(R.string.self_update_refused)
                return@withContext Outcome.FAILED
            }
            // The install ends this process: never in the middle of a sync.
            if (quiet && SyncState.running.value.isNotEmpty()) return@withContext Outcome.LATER
            log(ctx, "${r.versionName}: checked (SHA-256 and signature), handed to Android's installer" + if (quiet) " without a tap" else "")
            commit(ctx, file, quiet)
            stepState.value = Step.Idle
            Outcome.HANDED
        } catch (e: Exception) {
            log(ctx, "${r.versionName}: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            stepState.value = Step.Failed(R.string.self_update_failed)
            Outcome.FAILED
        } finally {
            if (stepState.value == Step.Working) stepState.value = Step.Idle
            dir.deleteRecursively()
            busy.set(false)
        }
    }

    internal fun installFailed(ctx: Context, message: String) {
        log(ctx, message)
        stepState.value = Step.Failed(R.string.self_update_failed)
    }

    internal fun log(ctx: Context, message: String, idle: Boolean) {
        log(ctx, message)
        if (idle) stepState.value = Step.Idle
    }

    /** A plain GET of the release asset (GitHub redirects to its file host, https only), at most [MAX_BYTES]. */
    private fun download(url: String, dest: File): Boolean {
        if (!url.startsWith(SelfUpdateRules.DOWNLOADS)) return false
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "Trackhop")
            if (conn.responseCode != 200 || conn.url.protocol != "https") return false
            var total = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) return false
                        out.write(buf, 0, n)
                    }
                }
            }
            return total > 0
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private val certFlags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun installed(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, certFlags)

    /** The downloaded file as Android reads it: its package, version and signing certificates. */
    @Suppress("DEPRECATION")
    private fun archive(ctx: Context, file: File): SelfUpdateRules.Archive {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, certFlags)
        return SelfUpdateRules.Archive(
            file.inputStream().use { SelfUpdateRules.sha256(it) }, info?.packageName,
            info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L, certs(info),
        )
    }

    /** The current signer(s), as SHA-256 of each certificate. */
    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo?): Set<String> {
        val sigs = (if (Build.VERSION.SDK_INT >= 28) info?.signingInfo?.apkContentsSigners else null) ?: info?.signatures
        return sigs.orEmpty().map { SelfUpdateRules.certDigest(it.toByteArray()) }.toSet()
    }

    /** Writes the checked APK into an install session and commits it; the answer comes to [SelfUpdateReceiver]. */
    private fun commit(ctx: Context, file: File, quiet: Boolean) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("trackhop.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Explicit, to our own non-exported receiver; mutable because the installer adds its status.
            val answer = Intent(ctx, SelfUpdateReceiver::class.java).putExtra(EXTRA_QUIET, quiet)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, answer, flags).intentSender)
        }
    }
}

/** The installer's answer. Not exported: only Android, through our own PendingIntent, sends it. */
class SelfUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val quiet = intent.getBooleanExtra(SelfUpdate.EXTRA_QUIET, false)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                // In the background nobody is there to tap: the update notification stays for later.
                if (quiet || confirm == null) SelfUpdate.log(ctx, "the update needs a tap: left for later", idle = true)
                else runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> SelfUpdate.log(ctx, "update installed", idle = true)
            PackageInstaller.STATUS_FAILURE_ABORTED -> SelfUpdate.log(ctx, "update cancelled", idle = true)
            else -> SelfUpdate.installFailed(ctx, "update not installed: status $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        }
    }
}

/** The quiet install on Wi-Fi while charging; tried again later while a sync runs. */
class SelfUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!SelfUpdate.autoInstall(ctx) || !AppUpdates.enabled(ctx)) return Result.success()
        return if (SelfUpdate.run(ctx, quiet = true) == SelfUpdate.Outcome.LATER) Result.retry() else Result.success()
    }
}
