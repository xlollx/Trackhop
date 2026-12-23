package com.xlollx.songport.update

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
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
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The GitHub build installs its own updates (never the fdroid build, which F-Droid updates, nor the
 * store builds; nor a copy another app installed, see [SelfUpdateRules.installerAllowed]). The
 * release's APK is downloaded from GitHub, checked against the SHA-256 GitHub published for it and
 * against the installed app's signing certificates, and only then written into an install session,
 * hashed again on the way in. A checked download is kept in the cache for its version and SHA-256: a
 * later try (the installer's dialog cancelled, the quiet install's wrong moment) hashes and checks it
 * again but never downloads it twice. The update screen (notes, Update) is always there; the install
 * without a tap is opt-in, takes only releases out for 3 days, and waits for Wi-Fi, the charger,
 * Trackhop closed and no sync. Every outcome goes to the Log ("update").
 */
object SelfUpdate {
    const val supported = true
    internal const val EXTRA_QUIET = "quiet"
    internal const val EXTRA_START = "start"
    private const val WORK = "self-update"
    private const val PENDING = "pending_session"
    private const val PENDING_AT = "pending_at"
    private const val MAX_BYTES = 300L * 1024 * 1024
    /** How long new syncs wait for the install (Android 14+ may hold it this long for a gentle moment). */
    private const val INSTALL_WINDOW_MS = 10L * 60 * 1000

    sealed interface Step {
        data object Idle : Step
        /** [progress] 0..1 while downloading, when the size is known; null otherwise. */
        data class Working(val phase: Phase, val progress: Float? = null) : Step
        data class Failed(val text: Int) : Step
        /** Handed to Android's installer from the screen: it installs and ends this process in a few seconds. */
        data object Handed : Step
    }

    enum class Phase { DOWNLOADING, CHECKING, INSTALLING }

    internal val stepState = MutableStateFlow<Step>(Step.Idle)
    val step: StateFlow<Step> = stepState
    private val busy = AtomicBoolean(false)
    private val verifiedState = MutableStateFlow<String?>(null)
    /** The version whose APK passed the SHA-256 and signature checks in this process. */
    val verified: StateFlow<String?> = verifiedState
    /** The update screen's runs: they go on when the screen goes (rotation, Home, the settings switch). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("self_update", Context.MODE_PRIVATE)
    internal fun log(ctx: Context, message: String) = Diagnostics.log(ctx, "update", message)

    /** The install without a tap: off until the person turns it on. */
    fun autoInstall(ctx: Context): Boolean = prefs(ctx).getBoolean("auto", false)

    fun setAutoInstall(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("auto", on).apply()
        if (on) scheduleQuiet(ctx) else runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(WORK) }
    }

    fun settingTexts(ctx: Context): Pair<String, String>? =
        if (installerAllowed(ctx)) ctx.getString(R.string.settings_update_auto) to ctx.getString(R.string.settings_update_auto_summary) else null

    /** AppUpdates found GitHub's latest release ([releaseJson]): kept for the update screen and the quiet install. */
    fun found(ctx: Context, releaseJson: String) {
        val r = SelfUpdateRules.parse(releaseJson)
        val p = prefs(ctx)
        val e = p.edit()
        // Another version: the notes fetched for the old one go. None newer, or another file: so does a kept download.
        if (r == null || p.getString("name", null) != r.versionName) {
            p.all.keys.filter { it.startsWith("loc_notes|") || it.startsWith("code|") }.forEach { e.remove(it) }
        }
        val newer = r != null && UpdateState.newer(r.versionName, BuildConfig.VERSION_NAME)
        if (!busy.get() && (!newer || p.getString("ready", null) != r?.let(SelfUpdateRules::readyKey))) forgetDownload(ctx, e)
        if (r == null) e.remove("name") else e.putString("name", r.versionName).putString("notes", r.notes)
            .putString("url", r.apkUrl).putString("sha", r.sha256).putString("page", r.pageUrl)
            .putLong("published", r.publishedAt).putLong("size", r.size)
        e.apply()
        if (r != null && newer) {
            scheduleQuiet(ctx)
            noticeMissingPermission(ctx, r)
        }
    }

    /**
     * The install by itself would go ahead but Android's "Install unknown apps" is off: the update notice
     * (once per version) opens the update screen, which explains it, instead of the update never coming.
     */
    private fun noticeMissingPermission(ctx: Context, r: SelfUpdateRules.Release) {
        if (!installPermissionMissing(ctx) || !AppUpdates.enabled(ctx) || BuildConfig.DEBUG) return
        val p = prefs(ctx)
        if (p.getString("perm_notified", null) == r.versionName) return
        log(ctx, "${r.versionName}: not installed by itself, \"Install unknown apps\" is off for Trackhop")
        if (Notifications.appUpdate(ctx, r.versionName, r.pageUrl)) p.edit().putString("perm_notified", r.versionName).apply()
    }

    /** The release found last, when it is newer than the running Trackhop. */
    fun newer(ctx: Context): SelfUpdateRules.Release? {
        val p = prefs(ctx)
        val name = p.getString("name", null)?.takeIf { UpdateState.newer(it, BuildConfig.VERSION_NAME) } ?: return null
        return SelfUpdateRules.Release(
            name, p.getString("notes", null).orEmpty(), p.getString("url", null) ?: return null,
            p.getString("sha", null) ?: return null, p.getString("page", null), p.getLong("published", 0), p.getLong("size", 0),
        )
    }

    /**
     * Opens the update screen; false when there is nothing checkable, or another app keeps Trackhop
     * updated. [start]: the person tapped Update (the bell, the notice "tap to download it"), so the
     * screen downloads, checks and hands it to Android's installer at once, with no second tap.
     */
    fun open(ctx: Context, start: Boolean = true): Boolean {
        if (newer(ctx) == null || !installerAllowed(ctx)) return false
        return runCatching {
            ctx.startActivity(Intent(ctx, SelfUpdateActivity::class.java).putExtra(EXTRA_START, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    /** The update screen's Update: downloads (unless kept), checks and installs, in the background of the screen. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { run(app, quiet = false) }
    }

    private fun updateDir(ctx: Context) = File(ctx.cacheDir, "update")
    private fun apkFile(ctx: Context) = File(updateDir(ctx), "Trackhop.apk")

    /** [r]'s APK is already downloaded and was checked once (it is hashed and checked again before the install). */
    fun downloaded(ctx: Context, r: SelfUpdateRules.Release): Boolean =
        prefs(ctx).getString("ready", null) == SelfUpdateRules.readyKey(r) && apkFile(ctx).isFile

    private fun forgetDownload(ctx: Context, e: android.content.SharedPreferences.Editor? = null) {
        if (e != null) e.remove("ready") else prefs(ctx).edit().remove("ready").apply()
        runCatching { updateDir(ctx).deleteRecursively() }
    }

    /**
     * The release's own notes in the app's [language]: the fastlane changelog at the release's tag
     * (the versionCode read from build.gradle there), English when that language has none. Two small
     * GETs to raw.githubusercontent.com once per version and language, then kept; null when not found
     * (the screen shows GitHub's release body, cleaned).
     */
    suspend fun localNotes(ctx: Context, r: SelfUpdateRules.Release, language: String): String? = withContext(Dispatchers.IO) {
        val p = prefs(ctx)
        val dirs = SelfUpdateRules.changelogDirs(language)
        val key = "loc_notes|${r.versionName}|${dirs.first()}"
        p.getString(key, null)?.let { return@withContext it }
        val code = p.getLong("code|${r.versionName}", 0).takeIf { it > 0 }
            ?: fetchText(SelfUpdateRules.rawUrl(r.versionName, "android/app/build.gradle"))?.let(SelfUpdateRules::versionCode)
                ?.also { p.edit().putLong("code|${r.versionName}", it).apply() }
            ?: return@withContext null
        for (d in dirs) {
            val text = fetchText(SelfUpdateRules.rawUrl(r.versionName, "fastlane/metadata/android/$d/changelogs/$code.txt"))
                ?.let { SelfUpdateRules.changelog(it, r.versionName) } ?: continue
            p.edit().putString(key, text).apply()
            return@withContext text
        }
        null
    }

    private suspend fun fetchText(url: String): String? =
        runCatching { Http.send("GET", url, mapOf("User-Agent" to "Trackhop"), maxRateLimitRetries = 0) }.getOrNull()?.takeIf { it.ok }?.body

    /** "Install unknown apps" allowed for Trackhop. */
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Settings: the install by itself is on and could go ahead, but Android's "Install unknown apps" is off for Trackhop. */
    fun installPermissionMissing(ctx: Context): Boolean = !canInstall(ctx) && autoInstall(ctx) && installerAllowed(ctx)

    /** Android's "Install unknown apps" screen for Trackhop. */
    fun permissionTexts(ctx: Context): Pair<String, String> =
        ctx.getString(com.xlollx.songport.R.string.self_update_permission) to ctx.getString(com.xlollx.songport.R.string.self_update_allow)

    fun openInstallSetting(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun installer(ctx: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
    }.getOrNull()

    /** Trackhop's own installer is nobody, itself or Android's: the GitHub APK. Else only the notice. */
    fun installerAllowed(ctx: Context): Boolean {
        val by = installer(ctx)
        val system = by != null && runCatching { ctx.packageManager.getApplicationInfo(by, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
        return SelfUpdateRules.installerAllowed(by, ctx.packageName, system)
    }

    /** Trackhop installed the running version itself: Android 12+ then lets it update without a tap. */
    private fun ownInstaller(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 31 && installer(ctx) == ctx.packageName

    private fun foreground(): Boolean = runCatching {
        ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance <=
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)

    /** Everything the quiet install needs, read now. */
    internal fun conditions(ctx: Context): SelfUpdateRules.Conditions {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return SelfUpdateRules.Conditions(
            autoOn = autoInstall(ctx), checksOn = AppUpdates.enabled(ctx), debugBuild = BuildConfig.DEBUG,
            canInstall = canInstall(ctx), ownInstaller = ownInstaller(ctx), installerAllowed = installerAllowed(ctx),
            publishedAt = newer(ctx)?.publishedAt ?: 0, now = System.currentTimeMillis(),
            charging = ctx.getSystemService(BatteryManager::class.java)?.isCharging == true,
            unmetered = cm?.activeNetwork != null && !cm.isActiveNetworkMetered,
            foreground = foreground(), syncing = SyncState.running.value.isNotEmpty(),
        )
    }

    /** True on mobile data (the update screen says how big the download is). */
    fun metered(ctx: Context): Boolean = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    /** The quiet install, waiting for Wi-Fi, the charger and the release's 3 days; conditions read again when it runs. */
    private fun scheduleQuiet(ctx: Context) {
        val c = conditions(ctx)
        if (SelfUpdateRules.quiet(c) == SelfUpdateRules.Quiet.SKIP) return
        val delay = (c.publishedAt + SelfUpdateRules.QUIET_AFTER_MS - c.now).coerceAtLeast(0)
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
        runCatching {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SelfUpdateWorker>().setConstraints(constraints).setInitialDelay(delay, TimeUnit.MILLISECONDS).build(),
            )
        }
    }

    enum class Outcome { NOTHING, HANDED, LATER, FAILED }

    private fun refusedText(v: SelfUpdateRules.Verdict) =
        if (v == SelfUpdateRules.Verdict.KEY_ROTATED) R.string.self_update_rotated else R.string.self_update_refused

    /**
     * Downloads the newer release, checks it and hands it to the installer. [quiet] is the background
     * run: it never asks for a tap, and leaves the update for later when Trackhop is open or a sync runs.
     */
    suspend fun run(ctx: Context, quiet: Boolean): Outcome = withContext(Dispatchers.IO) {
        val r = newer(ctx) ?: return@withContext Outcome.NOTHING
        val p = prefs(ctx)
        // A version refused lately keeps its verdict: no new download for 12 hours.
        if (!SelfUpdateRules.mayRetry(p.getString("refused", null), p.getLong("refused_at", 0), r.versionName, System.currentTimeMillis())) {
            val v = runCatching { SelfUpdateRules.Verdict.valueOf(p.getString("refused_verdict", null)!!) }.getOrDefault(SelfUpdateRules.Verdict.BAD_SIGNATURE)
            stepState.value = Step.Failed(refusedText(v))
            return@withContext Outcome.FAILED
        }
        if (!busy.compareAndSet(false, true)) return@withContext Outcome.NOTHING
        // Single flight (#2311): an install already waiting on Android's installer (its confirmation on
        // screen) is not handed again by a second tap, a resume or the notice: a second session made
        // Android ask twice and fail the duplicate (status 5).
        pendingSession(ctx)?.let { id ->
            busy.set(false)
            if (!quiet) stepState.value = Step.Handed
            log(ctx, "${r.versionName}: already with Android's installer (session $id), not handed again")
            return@withContext Outcome.HANDED
        }
        val dir = updateDir(ctx)
        val file = apkFile(ctx)
        var keep = false
        try {
            // A download kept from an earlier try: hashed again (the cache is only ours, but checked all the same).
            var sha: String? = null
            if (downloaded(ctx, r)) {
                stepState.value = Step.Working(Phase.CHECKING)
                sha = runCatching { file.inputStream().use { SelfUpdateRules.sha256(it) } }.getOrNull()?.takeIf { it.equals(r.sha256, ignoreCase = true) }
                if (sha != null) log(ctx, "${r.versionName}: the download kept from the last try is used")
            }
            if (sha == null) {
                forgetDownload(ctx)
                dir.mkdirs()
                stepState.value = Step.Working(Phase.DOWNLOADING)
                sha = download(r.apkUrl, file, r.size) { stepState.value = Step.Working(Phase.DOWNLOADING, it) }
            }
            if (sha == null) {
                log(ctx, "${r.versionName}: download failed")
                stepState.value = Step.Failed(R.string.self_update_failed)
                return@withContext Outcome.FAILED
            }
            stepState.value = Step.Working(Phase.CHECKING)
            val verdict = SelfUpdateRules.verify(r, archive(ctx, file, sha), ctx.packageName, BuildConfig.VERSION_CODE.toLong(), certs(installed(ctx)))
            if (verdict != SelfUpdateRules.Verdict.OK) {
                log(ctx, "${r.versionName}: not installed, the downloaded file failed the check ($verdict)")
                p.edit().putString("refused", r.versionName).putLong("refused_at", System.currentTimeMillis()).putString("refused_verdict", verdict.name).apply()
                stepState.value = Step.Failed(refusedText(verdict))
                return@withContext Outcome.FAILED
            }
            // Checked: kept for a later try (the installer's dialog cancelled, the quiet install's wrong moment).
            keep = true
            p.edit().putString("ready", SelfUpdateRules.readyKey(r)).apply()
            verifiedState.value = r.versionName
            // The install ends this process: no sync may start from here, none may be running, Trackhop not in use.
            UpdateState.installingUntil = System.currentTimeMillis() + INSTALL_WINDOW_MS
            if (quiet && SelfUpdateRules.quiet(conditions(ctx)) != SelfUpdateRules.Quiet.GO) {
                UpdateState.installingUntil = 0
                return@withContext Outcome.LATER
            }
            stepState.value = Step.Working(Phase.INSTALLING)
            if (!commit(ctx, file, r.sha256, quiet)) {
                UpdateState.installingUntil = 0
                keep = false
                log(ctx, "${r.versionName}: not installed, the bytes written differ from the release's SHA-256")
                stepState.value = Step.Failed(R.string.self_update_refused)
                return@withContext Outcome.FAILED
            }
            log(ctx, "${r.versionName}: checked (SHA-256 and signature), handed to Android's installer" + if (quiet) " without a tap" else "")
            // From the screen the button stays "Installing…" until Android ends the process (or answers, see [ended]).
            stepState.value = if (quiet) Step.Idle else Step.Handed
            Outcome.HANDED
        } catch (e: Exception) {
            UpdateState.installingUntil = 0
            // The class only: a message could carry a download address into the shareable log.
            log(ctx, "${r.versionName}: not installed (${e.javaClass.simpleName})")
            stepState.value = Step.Failed(R.string.self_update_failed)
            Outcome.FAILED
        } finally {
            if (stepState.value is Step.Working) stepState.value = Step.Idle
            if (!keep) forgetDownload(ctx)
            busy.set(false)
        }
    }

    /** The install session handed to Android and not answered yet, when it is still there and recent; null otherwise. */
    internal fun pendingSession(ctx: Context): Int? {
        val p = prefs(ctx)
        val id = p.getInt(PENDING, -1).takeIf { it >= 0 } ?: return null
        val alive = System.currentTimeMillis() - p.getLong(PENDING_AT, 0) < INSTALL_WINDOW_MS &&
            runCatching { ctx.packageManager.packageInstaller.getSessionInfo(id) != null }.getOrDefault(false)
        if (!alive) p.edit().remove(PENDING).remove(PENDING_AT).apply()
        return id.takeIf { alive }
    }

    /**
     * Handed to Android, but its installer no longer has it or never got an answer (the question left with
     * Home, [INSTALL_WINDOW_MS] ago): Update is offered again and the syncs held for it may start. The
     * screen said "Installing…" until the app's process ended.
     */
    internal fun release(ctx: Context) {
        if (stepState.value !is Step.Handed || busy.get() || pendingSession(ctx) != null) return
        if (stepState.compareAndSet(Step.Handed, Step.Idle)) UpdateState.installingUntil = 0
    }

    private fun pending(ctx: Context, id: Int) = prefs(ctx).edit().putInt(PENDING, id).putLong(PENDING_AT, System.currentTimeMillis()).apply()

    /** The answer of session [id] is another session's (an older duplicate): not the outcome of the install under way. */
    internal fun stale(ctx: Context, id: Int): Boolean = id >= 0 && prefs(ctx).getInt(PENDING, -1).let { it >= 0 && it != id }

    internal fun ended(ctx: Context, message: String, failed: Boolean, session: Int = -1) {
        val p = prefs(ctx)
        if (session < 0 || p.getInt(PENDING, -1) == session) p.edit().remove(PENDING).remove(PENDING_AT).apply()
        UpdateState.installingUntil = 0
        log(ctx, message)
        stepState.value = if (failed) Step.Failed(R.string.self_update_failed) else Step.Idle
    }

    /** A plain GET of the release asset (GitHub redirects to its file host, https only), at most [MAX_BYTES]; its SHA-256, or null. */
    private fun download(url: String, dest: File, expectedSize: Long, progress: (Float) -> Unit): String? {
        if (!url.startsWith(SelfUpdateRules.DOWNLOADS)) return null
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "Trackhop")
            if (conn.responseCode != 200 || conn.url.protocol != "https") return null
            if (conn.contentLengthLong > MAX_BYTES) return null
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
            return conn.inputStream.use { input ->
                dest.outputStream().use { out -> SelfUpdateRules.copyHashing(Capped(input, MAX_BYTES, total, progress), out) }
            }.takeIf { dest.length() > 0 }
        } finally {
            conn.disconnect()
        }
    }

    /** Stops a download that grows past [max] bytes; says how far it is, in steps of 1 %, when [size] is known. */
    private class Capped(input: java.io.InputStream, private val max: Long, private val size: Long, private val progress: (Float) -> Unit) : java.io.FilterInputStream(input) {
        private var total = 0L
        private var shown = -1
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it > 0) {
                total += it
                if (total > max) throw java.io.IOException("too large")
                if (size > 0) {
                    val pct = (total * 100 / size).toInt().coerceIn(0, 100)
                    if (pct != shown) { shown = pct; progress(pct / 100f) }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private val certFlags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun installed(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, certFlags)

    /** The downloaded file as Android reads it: its package, version, signing certificates and their lineage. */
    @Suppress("DEPRECATION")
    private fun archive(ctx: Context, file: File, sha: String): SelfUpdateRules.Archive {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, certFlags)
        val history = if (Build.VERSION.SDK_INT >= 28 && info?.signingInfo?.hasMultipleSigners() == false) info.signingInfo?.signingCertificateHistory else null
        return SelfUpdateRules.Archive(
            sha, info?.packageName, info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L, certs(info),
            history.orEmpty().map { SelfUpdateRules.certDigest(it.toByteArray()) }.toSet(),
        )
    }

    /** The current signer(s), as SHA-256 of each certificate. */
    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo?): Set<String> {
        val sigs = (if (Build.VERSION.SDK_INT >= 28) info?.signingInfo?.apkContentsSigners else null) ?: info?.signatures
        return sigs.orEmpty().map { SelfUpdateRules.certDigest(it.toByteArray()) }.toSet()
    }

    /**
     * Writes the checked APK into an install session, hashing the bytes on the way in, and commits it
     * only when they are [sha]; any error or mismatch abandons the session. False on a mismatch. The
     * answer comes to [SelfUpdateReceiver]. Quiet on Android 14+: committed when the app is not in use.
     */
    private fun commit(ctx: Context, file: File, sha: String, quiet: Boolean): Boolean {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            val same = installer.openSession(id).use { session ->
                session.openWrite("trackhop.apk", 0, file.length()).use { out ->
                    file.inputStream().use { SelfUpdateRules.copyChecked(it, out, sha) }.also { session.fsync(out) }
                }
            }
            if (!same) {
                installer.abandonSession(id)
                return false
            }
            // Explicit, to our own non-exported receiver; mutable because the installer adds its status.
            val answer = Intent(ctx, SelfUpdateReceiver::class.java).putExtra(EXTRA_QUIET, quiet)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val sender = PendingIntent.getBroadcast(ctx, id, answer, flags).intentSender
            pending(ctx, id)
            if (quiet && Build.VERSION.SDK_INT >= 34) {
                installer.commitSessionAfterInstallConstraintsAreMet(id, sender, PackageInstaller.InstallConstraints.GENTLE_UPDATE, INSTALL_WINDOW_MS)
            } else {
                installer.openSession(id).use { it.commit(sender) }
            }
            return true
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

/** The installer's answer. Not exported: only Android, through our own PendingIntent, sends it. */
class SelfUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val quiet = intent.getBooleanExtra(SelfUpdate.EXTRA_QUIET, false)
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        // An older duplicate's answer (#2311): its confirmation is not shown, its failure (most often 5,
        // the conflict with the session under way) is not the update's outcome.
        if (SelfUpdate.stale(ctx, session) && status != PackageInstaller.STATUS_SUCCESS) {
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) runCatching { ctx.packageManager.packageInstaller.abandonSession(session) }
            SelfUpdate.log(ctx, "a duplicate install session answered (status $status): ignored")
            return
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (quiet || confirm == null) {
                    // In the background nobody is there to tap: drop the session, the update notice stays.
                    val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    if (id >= 0) runCatching { ctx.packageManager.packageInstaller.abandonSession(id) }
                    SelfUpdate.ended(ctx, "the update needs a tap: left for later", failed = false, session)
                } else runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> SelfUpdate.ended(ctx, "update installed", failed = false, session)
            PackageInstaller.STATUS_FAILURE_ABORTED -> SelfUpdate.ended(ctx, "update cancelled", failed = false, session)
            // The status code only: the system's message stays out of the shareable log.
            else -> SelfUpdate.ended(ctx, "update not installed (status $status)", failed = true, session)
        }
    }
}

/** The quiet install: every condition is read again now; the wrong moment is tried again later. */
class SelfUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        return when (SelfUpdateRules.quiet(SelfUpdate.conditions(ctx))) {
            SelfUpdateRules.Quiet.SKIP -> Result.success()
            SelfUpdateRules.Quiet.LATER -> Result.retry()
            SelfUpdateRules.Quiet.GO -> if (SelfUpdate.run(ctx, quiet = true) == SelfUpdate.Outcome.LATER) Result.retry() else Result.success()
        }
    }
}
