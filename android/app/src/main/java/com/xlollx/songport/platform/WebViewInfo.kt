package com.xlollx.songport.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.core.content.pm.PackageInfoCompat
import com.xlollx.songport.shared.WebViewAge

/** The system WebView in use and Chrome, as the report and the "may be outdated" notice read them. */
object WebViewInfo {
    data class Pkg(val packageName: String, val versionName: String?, val versionCode: Long)

    /** The WebView in use (the provider); replaced in tests to fake an old one. */
    @Volatile var provider: (Context) -> Pkg? = { ctx -> real(ctx) }

    private fun real(ctx: Context): Pkg? = runCatching {
        WebView.getCurrentWebViewPackage()?.let { Pkg(it.packageName, it.versionName, PackageInfoCompat.getLongVersionCode(it)) }
    }.getOrNull()

    fun current(ctx: Context): Pkg? = runCatching { provider(ctx) }.getOrNull()

    /** Chrome, when installed (declared in the manifest's queries). */
    fun chrome(ctx: Context): Pkg? = runCatching {
        ctx.packageManager.getPackageInfo("com.android.chrome", 0).let { Pkg(it.packageName, it.versionName, PackageInfoCompat.getLongVersionCode(it)) }
    }.getOrNull()

    /** The WebView in use when it is below the threshold, else null. */
    fun outdated(ctx: Context): Pkg? = current(ctx)?.takeIf { WebViewAge.isOutdated(it.versionName) }

    /** Opens the Play page of [pkg]; false when it has none (Vanadium, AOSP WebView) or nothing can open it. */
    fun openPlay(ctx: Context, pkg: Pkg): Boolean {
        if (!WebViewAge.hasPlayPage(pkg.packageName)) return false
        return runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WebViewAge.playUrl(pkg.packageName))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
    }
}
