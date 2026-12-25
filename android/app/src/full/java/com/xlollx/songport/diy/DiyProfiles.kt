package com.xlollx.songport.diy

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import com.xlollx.songport.ytmbridge.Slots

/**
 * Where the browser keeps the sign-in of each do-it-yourself service: a profile of its own, with cookies and storage no other service and no
 * connector sees. A profile has a number that never changes and is never given twice; what changes is whose it is, so a trial that becomes a service
 * keeps its sign-in, and a service being taught again lends its own to the guide.
 *
 * A WebView too old to keep profiles apart has one jar for all: there only the cookies of the service's own hosts are forgotten.
 *
 * In `diy_web` (never in a backup): `custom.1` → `7`, and `signed custom.1` once the user said they signed in.
 */
class DiyProfiles(ctx: Context, private val supported: () -> Boolean = { Slots.supported() }, private val wipe: (DiyProfiles, String, Set<String>) -> Unit = { p, n, hosts -> p.empty(n, hosts) }) {
    private val kv = ctx.applicationContext.getSharedPreferences("diy_web", Context.MODE_PRIVATE)

    /** The browser's name and slot for [service]'s sign-in ([Slots]), made if it has none. */
    @Synchronized fun of(service: String): Pair<String, String> = place(kv.getString(service, null) ?: new(service))

    private fun place(number: String) = if (supported()) SERVICE to number else "$SERVICE-$number" to Slots.PRIMARY

    private fun new(service: String): String {
        val n = kv.getInt(LAST, 0) + 1
        kv.edit().putInt(LAST, n).putString(service, n.toString()).commit()
        return n.toString()
    }

    fun signedIn(service: String): Boolean = kv.getBoolean(SIGNED + service, false)

    /** The user said so, on the site's own page. */
    @Synchronized fun signed(service: String) { of(service); kv.edit().putBoolean(SIGNED + service, true).commit() }

    /** The hosts [service] was seen on: what to forget where all the sites share one jar. */
    @Synchronized fun seen(service: String, hosts: Collection<String>) {
        val n = kv.getString(service, null) ?: return
        val all = kv.getStringSet(HOSTS + n, null).orEmpty() + hosts
        kv.edit().putStringSet(HOSTS + n, all.toList().takeLast(60).toSet()).commit()
    }

    @Synchronized fun move(from: String, to: String) {
        val n = kv.getString(from, null) ?: return
        val before = kv.getString(to, null)
        kv.edit().putString(to, n).putBoolean(SIGNED + to, signedIn(from)).remove(from).remove(SIGNED + from).commit()
        if (before != null && before != n) drop(before)
    }

    /** [to] uses [from]'s sign-in until [move] or [forget]: a service being taught again. */
    @Synchronized fun lend(from: String, to: String) {
        forget(to)
        of(from).let { kv.edit().putString(to, kv.getString(from, null)).putBoolean(SIGNED + to, signedIn(from)).commit() }
    }

    @Synchronized fun forget(service: String) {
        val n = kv.getString(service, null)
        kv.edit().remove(service).remove(SIGNED + service).commit()
        if (n != null) drop(n)
    }

    /** What the profile [n] holds goes, unless it is still somebody's. */
    private fun drop(n: String) {
        if (kv.all.any { (k, v) -> k.startsWith(DiyServices.PREFIX) && v == n }) return
        val hosts = kv.getStringSet(HOSTS + n, null).orEmpty()
        kv.edit().remove(HOSTS + n).commit()
        wipe(this, n, hosts)
    }

    @android.annotation.SuppressLint("RequiresFeature") // guarded by supported(), which lint does not follow
    private fun empty(n: String, hosts: Set<String>) {
        val (service, slot) = place(n)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val go = Runnable {
            runCatching {
                if (slot.isNotEmpty()) {
                    // The profile cannot go while the process has it open: what is in it does.
                    val p = ProfileStore.getInstance().getOrCreateProfile(Slots.profileName(service, slot))
                    p.cookieManager.removeAllCookies(null)
                    p.cookieManager.flush()
                    p.webStorage.deleteAllData()
                } else {
                    val jar = CookieManager.getInstance()
                    for (h in hosts) {
                        val names = jar.getCookie("https://$h").orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
                        for (name in names) for (d in listOf(null, h, DiyGuide.siteOf(h)))
                            jar.setCookie("https://$h", "$name=; Max-Age=0; Path=/; Secure" + (d?.let { "; Domain=$it" } ?: ""))
                        WebStorage.getInstance().deleteOrigin("https://$h")
                    }
                    jar.flush()
                }
            }
        }
        if (android.os.Looper.getMainLooper().isCurrentThread) go.run() else main.post(go)
    }

    /** Puts [web] in [service]'s profile, before it loads anything. */
    fun apply(web: WebView, service: String) { val (s, slot) = of(service); Slots.apply(web, s, slot) }

    fun cookies(service: String): CookieManager { val (s, slot) = of(service); return Slots.cookies(s, slot) }

    private companion object {
        const val SERVICE = "diy"
        const val LAST = "last"
        const val SIGNED = "signed "
        const val HOSTS = "hosts "
    }
}
