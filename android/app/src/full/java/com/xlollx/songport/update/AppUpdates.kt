package com.xlollx.songport.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.ui.openUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The GitHub build's update check: at most twice a day, one plain GET to GitHub's API for the
 * latest app release (no account, no identifiers, a fixed User-Agent). A newer one puts an arrow in
 * the top bar; a tap downloads its APK. Not done at all when an app store or updater installed
 * Trackhop (F-Droid, Obtainium…): they update it themselves, and F-Droid's own build lags GitHub's.
 * The user can turn it off in Settings › About.
 */
object AppUpdates {
    /** This build has a setting for it (the Play build follows Google Play). */
    const val configurable = true

    /** The GitHub build installs its own checked update ([SelfUpdate]); the F-Droid build has a no-op twin. */
    val selfInstall: Boolean get() = SelfUpdate.supported

    /** Settings' "Install updates by itself" (title, summary), only where [selfInstall]. */
    fun autoInstallTexts(ctx: Context): Pair<String, String>? = SelfUpdate.settingTexts(ctx)
    fun autoInstall(ctx: Context): Boolean = SelfUpdate.autoInstall(ctx)
    fun setAutoInstall(ctx: Context, on: Boolean) = SelfUpdate.setAutoInstall(ctx, on)
    fun installPermissionMissing(ctx: Context): Boolean = SelfUpdate.installPermissionMissing(ctx)
    fun installPermissionTexts(ctx: Context): Pair<String, String>? = SelfUpdate.permissionTexts(ctx)
    fun openInstallSetting(ctx: Context) = SelfUpdate.openInstallSetting(ctx)

    /** No store page to rate on (GitHub, F-Droid, Obtainium). */
    const val rateInStore = false

    /** The link "Share Trackhop" sends. */
    fun shareUrl(ctx: Context) = "https://trackhop.org"

    private const val API = "https://api.github.com/repos/xlollx/Trackhop/releases/latest"
    private const val RELEASES = "https://github.com/xlollx/Trackhop/releases/latest"
    private const val EVERY_MS = 12 * 60 * 60 * 1000L

    /** Installers that keep Trackhop up to date on their own, by the name the user knows them by. */
    private val UPDATERS = mapOf(
        "org.fdroid.fdroid" to "F-Droid", "org.fdroid.basic" to "F-Droid", "com.looker.droidify" to "Droid-ify",
        "com.machiav3lli.fdroid" to "Neo Store", "dev.imranr.obtainium" to "Obtainium", "dev.imranr.obtainium.fdroid" to "Obtainium",
        "in.sunilpaulmathew.izzyondroid" to "IzzyOnDroid", "eu.bubu1.fdroidclassic" to "F-Droid Classic", "nya.kitsunyan.foxydroid" to "Foxy Droid", "com.android.vending" to "Google Play",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app_updates", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("enabled", true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("enabled", on).apply()
        if (!on) UpdateState.set(null)
    }

    /** The app that installed Trackhop, or null (a browser download, adb). */
    private fun installer(ctx: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
    }.getOrNull()

    /** True when an app store or updater installed Trackhop: no check, that app tells about updates. */
    fun handledElsewhere(ctx: Context): Boolean = updatedBy(ctx) != null

    /** The app store or updater that installed Trackhop and updates it, or null. */
    fun updatedBy(ctx: Context): String? = UPDATERS[installer(ctx)]

    /** Shows what the last check found, then asks GitHub again when the last answer is old (or [force]). */
    suspend fun check(ctx: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        // An app store or updater installed Trackhop (F-Droid lags GitHub a lot): no check, no notice (UpdateState.checksHere).
        if (!enabled(ctx) || !UpdateState.checksHere(updatedBy(ctx))) { UpdateState.set(null); return@withContext }
        fetch(ctx, force)
    }

    /**
     * Settings › About › "Check now": asks GitHub at once, whatever the switch and the time of the last
     * check say (the person asked), and says what it found. An answer GitHub did not give (no connection,
     * its rate limit) is [UpdateState.CheckResult.FAILED], never "you have the latest version".
     */
    suspend fun checkNow(ctx: Context): UpdateState.CheckResult = withContext(Dispatchers.IO) {
        if (!UpdateState.checksHere(updatedBy(ctx))) return@withContext UpdateState.CheckResult.FAILED
        val before = prefs(ctx).getLong("checked", 0)
        fetch(ctx, force = true)
        UpdateState.resultOf(prefs(ctx).getLong("checked", 0) != before, UpdateState.available.value)
    }

    /**
     * The app that keeps Trackhop up to date, when it is not Trackhop itself: the installer ([updatedBy]), or F-Droid
     * for the F-Droid build, which no GitHub check serves (its own build comes later than GitHub's). Null: the check is here.
     */
    fun updateElsewhere(ctx: Context): String? = updatedBy(ctx) ?: if (!selfInstall) "F-Droid" else null

    /**
     * Trackhop's page in the app of [updateElsewhere] (the page of the store listing, else the app itself); the F-Droid
     * build with no known installer opens its page on f-droid.org, which F-Droid's app takes over when it is installed.
     * True when something opened.
     */
    fun openUpdater(ctx: Context): Boolean {
        val pkg = ctx.packageName
        installer(ctx)?.takeIf { it in UPDATERS }?.let { app ->
            val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(page) }.isSuccess) return true
            val launch = ctx.packageManager.getLaunchIntentForPackage(app)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null && runCatching { ctx.startActivity(launch) }.isSuccess) return true
        }
        if (selfInstall) return false
        return runCatching { openUrl(ctx, "https://f-droid.org/packages/$pkg/") }.isSuccess
    }

    /** One question to GitHub and what comes of it: the version and its address kept, then shown. */
    private suspend fun fetch(ctx: Context, force: Boolean) {
        val p = prefs(ctx)
        fun publish() {
            val name = p.getString("name", null)
            UpdateState.set(name?.takeIf { UpdateState.newer(it, BuildConfig.VERSION_NAME) }?.let { UpdateState.Available(it, p.getString("url", null)) })
        }
        publish()
        if (!force && System.currentTimeMillis() - p.getLong("checked", 0) < EVERY_MS) return
        val r = runCatching { Http.send("GET", API, mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Trackhop")) }.getOrNull()
        // A refusal (403/429 is GitHub's rate limit) or no network: tried again next time.
        if (r == null || !r.ok) return
        val j = runCatching { parseJson(r.body) }.getOrNull() ?: return
        val tag = j["tag_name"].str ?: return
        val name = tag.removePrefix("v")
        val apk = apkUrl(j, tag)
        SelfUpdate.found(ctx, r.body)
        p.edit().putString("name", name).putString("url", apk ?: j["html_url"].str ?: RELEASES).putLong("checked", System.currentTimeMillis()).apply()
        publish()
    }

    /**
     * The release's own APK, "Trackhop-<tag>.apk" exactly: never "-fdroid.apk" or "-appgallery.apk"
     * (their own prerelease), which a name that merely contains the version could match.
     */
    internal fun apkUrl(release: kotlinx.serialization.json.JsonElement, tag: String): String? =
        release["assets"].arr.firstOrNull { it["name"].str == "Trackhop-$tag.apk" }?.get("browser_download_url").str

    /**
     * The update screen that downloads, checks and installs it (GitHub build), else the new version's
     * APK in the browser (Android then offers to install it).
     */
    fun open(ctx: Context) {
        if (!SelfUpdate.open(ctx)) openUrl(ctx, UpdateState.available.value?.url ?: RELEASES)
    }
}
