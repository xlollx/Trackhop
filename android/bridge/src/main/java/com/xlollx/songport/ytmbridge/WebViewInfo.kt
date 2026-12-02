package com.xlollx.songport.ytmbridge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import com.xlollx.songport.shared.WebViewAge

/** The system WebView in use, for the "may be outdated" notice of the sign-in screen (same rule as the app's). */
object WebViewInfo {
    /** The WebView in use: package and version name; null when unknown. */
    fun current(): Pair<String, String?>? = runCatching {
        WebView.getCurrentWebViewPackage()?.let { it.packageName to it.versionName }
    }.getOrNull()

    /** The notice text and, when the WebView has a Play page, the action that opens it; null when the WebView is not old. */
    fun noticeFor(ctx: Context): Pair<String, (() -> Unit)?>? {
        val (pkg, ver) = current() ?: return null
        if (!WebViewAge.isOutdated(ver)) return null
        val open: (() -> Unit)? = if (WebViewAge.hasPlayPage(pkg)) ({
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WebViewAge.playUrl(pkg)))) }
            Unit
        }) else null
        return ctx.getString(R.string.webview_old_notice, ver.orEmpty()) to open
    }
}
