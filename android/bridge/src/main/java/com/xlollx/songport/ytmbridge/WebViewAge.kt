package com.xlollx.songport.ytmbridge

/**
 * How old the phone's system WebView (or the Chrome that serves as one) is, for the "may be outdated"
 * notice and the report. Pure functions: the Android side reads the package and passes the version.
 * Only ever a notice, never a block.
 */
/** A copy of :core's WebViewAge: the Bridge repo has no :core. WebViewAgeAgreeTest (app, full) keeps the two equal. */
object WebViewAge {
    /**
     * The oldest major version that is not flagged: about the last 3 stable majors. Raised at each
     * release (Chrome ships a major every 4 weeks); a version below it is "old".
     */
    const val MIN_MAJOR = 157

    /** The packages that have a Google Play page, so that the notice can offer a button to it. */
    private val PLAY_PACKAGES = setOf(
        "com.google.android.webview", "com.google.android.webview.beta", "com.google.android.webview.dev", "com.google.android.webview.canary",
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
    )

    /** "159.0.7339.51" -> 159; null when the version does not start with a number. */
    fun major(versionName: String?): Int? =
        versionName?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }

    /** True when the version is known and below [minMajor]. An unknown version is never flagged. */
    fun isOutdated(versionName: String?, minMajor: Int = MIN_MAJOR): Boolean =
        major(versionName)?.let { it < minMajor } ?: false

    /** Whether [packageName] (the WebView in use) has a Play page; Vanadium, the AOSP WebView and the like have none: text only. */
    fun hasPlayPage(packageName: String?): Boolean = packageName in PLAY_PACKAGES

    /** The Play page of [packageName], as a web address. */
    fun playUrl(packageName: String): String = "https://play.google.com/store/apps/details?id=$packageName"

    /**
     * Whether a page's title reads like the service's own error page that an old WebView is blamed
     * for ("Oops! Something went wrong" on Spotify's sign-in). A hint only; the notice also needs an old version.
     */
    fun looksLikeSignInError(title: String?): Boolean {
        val t = title?.lowercase() ?: return false
        return "oops" in t || "something went wrong" in t
    }

    /**
     * The rule of the notice on a sign-in screen: the sign-in went wrong (an error page, an HTTP error on the page,
     * "Done" with no session) and the WebView is below [minMajor]. In Accounts the notice shows on age alone.
     */
    fun showAfterFailure(versionName: String?, failed: Boolean, minMajor: Int = MIN_MAJOR): Boolean =
        failed && isOutdated(versionName, minMajor)
}
