package com.xlollx.songport.update

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * The Huawei AppGallery build: the store itself updates the app and tells the user, so Trackhop
 * checks nothing (no Google Play library here: Huawei phones have no Google services). [open] shows
 * Trackhop's page in AppGallery, should anything ever ask for it.
 */
object AppUpdates {
    /** No setting: the store decides. */
    const val configurable = false

    /** Settings › About shows "Rate Trackhop" (it opens [open], the AppGallery page). */
    const val rateInStore = true

    /** The link "Share Trackhop" sends. */
    fun shareUrl(ctx: Context) = "https://trackhop.org"

    fun enabled(ctx: Context): Boolean = true
    /** Never installs anything itself: the store does. */
    const val selfInstall = false
    fun autoInstallTexts(ctx: Context): Pair<String, String>? = null
    fun autoInstall(ctx: Context): Boolean = false
    fun setAutoInstall(ctx: Context, on: Boolean) = Unit
    fun installPermissionMissing(ctx: Context): Boolean = false
    fun installPermissionTexts(ctx: Context): Pair<String, String>? = null
    fun openInstallSetting(ctx: Context) = Unit
    fun setEnabled(ctx: Context, on: Boolean) = Unit
    fun handledElsewhere(ctx: Context): Boolean = true
    fun updatedBy(ctx: Context): String? = "AppGallery"

    /** No "Check now" here (not [configurable]): the store tells about updates. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun checkNow(ctx: Context): UpdateState.CheckResult = UpdateState.CheckResult.FAILED
    fun updateElsewhere(ctx: Context): String? = updatedBy(ctx)
    fun openUpdater(ctx: Context): Boolean { open(ctx); return true }

    @Suppress("UNUSED_PARAMETER")
    suspend fun check(ctx: Context, force: Boolean = false) = UpdateState.set(null)

    fun open(ctx: Context) {
        val pkg = ctx.packageName
        val app = "appmarket://details?id=$pkg"
        val web = "https://appgallery.huawei.com/search/$pkg"
        if (runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
