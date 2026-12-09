package com.xlollx.songport.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.xlollx.songport.providers.LastFmWebSession

/**
 * The browser engine's side of the last.fm web session (#134, #238), shared by the sign-in screen
 * ([LastFmWebLoginActivity]) and the pages read out of sight ([LastFmHiddenPage]): last.fm runs in its
 * own browser profile where the engine has profiles, so clearing it touches no other sign-in;
 * elsewhere only last.fm's cookies and storage are deleted from the shared jar. Main thread only.
 */
object LastFmWebJar {
    private const val PROFILE = "trackhop-lastfm"

    /** The sign-in screen is open: nothing else uses (or clears) the jar meanwhile. */
    @Volatile var signingIn = false

    /** [w] in last.fm's own profile, where the engine has profiles. Before anything is loaded in it. */
    @SuppressLint("RequiresFeature")
    fun ownProfile(w: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(w, PROFILE)
        }
    }

    @SuppressLint("RequiresFeature")
    private fun profile() = if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) null
        else runCatching { ProfileStore.getInstance().getOrCreateProfile(PROFILE) }.getOrNull()

    fun jar(): CookieManager = profile()?.cookieManager ?: CookieManager.getInstance()

    /** The last.fm cookies of the jar, as one `Cookie` header ("" when none). */
    fun cookies(): String = runCatching {
        val j = jar()
        LastFmWebSession.cookieHeader(*LastFmWebSession.COOKIE_URLS.map { j.getCookie(it) }.toTypedArray())
    }.getOrDefault("")

    /** The session's [header] (`a=1; b=2`) put in the jar for www.last.fm, so a page opened there is signed in. */
    fun put(header: String) {
        val j = jar()
        j.setAcceptCookie(true)
        LastFmWebSession.cookieHeader(header).split("; ").filter { '=' in it }.forEach { c ->
            j.setCookie(LastFmWebSession.COOKIE_URLS.first(), "$c; Path=/; Secure")
        }
        j.flush()
    }

    /**
     * Deletes what the engine keeps of last.fm: in its own profile, all of it; in the shared jar (no
     * profiles), last.fm's cookies one by one and its sites' stored data. Then [then], on the main thread.
     */
    fun clearSite(then: () -> Unit) {
        val p = profile()
        if (p != null) {
            runCatching { p.webStorage.deleteAllData() }
            p.cookieManager.removeAllCookies { p.cookieManager.flush(); then() }
            return
        }
        runCatching {
            val j = CookieManager.getInstance()
            for (site in LastFmWebSession.COOKIE_URLS) {
                val names = j.getCookie(site)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }.orEmpty()
                for (n in names) {
                    j.setCookie(site, "$n=; Max-Age=0; Path=/")
                    j.setCookie(site, "$n=; Max-Age=0; Path=/; Domain=.last.fm")
                }
            }
            j.flush()
            LastFmWebSession.COOKIE_URLS.forEach { WebStorage.getInstance().deleteOrigin(it) }
        }
        then()
    }
}
