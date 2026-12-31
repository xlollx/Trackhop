package com.xlollx.songport.ytmbridge

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The Amazon Music session: cookies of the login completed in the WebView plus the regional domain
 * the account lives on (music.amazon.it, music.amazon.de, ...). Encrypted with the Android Keystore,
 * never handed to Trackhop. What each value means is [AmazonHost]'s, shared with Desktop and Docker;
 * [AppAmazon] keeps them here.
 */
object AmazonSession {
    @Volatile private var cached: SharedPreferences? = null

    private fun prefs(ctx: Context): SharedPreferences = cached ?: synchronized(this) {
        cached ?: open(ctx.applicationContext).also { cached = it }
    }

    private fun open(ctx: Context): SharedPreferences = PlainFallback.open(ctx, FILE, "amazon") {
        val key = MasterKey.Builder(ctx, "amazonbridge_master").setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "amazon_session", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun cookies(ctx: Context): String? = prefs(ctx).getString("cookies", null)
    fun domain(ctx: Context): String? = AppAmazon(ctx).domain()
    fun account(ctx: Context): String? = prefs(ctx).getString("account", null)
    fun isConnected(ctx: Context): Boolean = cookies(ctx) != null && domain(ctx) != null

    fun save(ctx: Context, cookies: String, domain: String, account: String?) {
        prefs(ctx).edit().putString("cookies", cookies).putString("domain", domain).putString("account", account ?: account(ctx)).apply()
        rememberDomain(ctx, domain)
    }

    /** Which sign-in this is: a sign-out and a sign-in change it ([SessionTurn]). */
    internal val turn = SessionTurn()

    /**
     * The regional site the last session worked on (a host, nothing secret), kept across a sign-out
     * so the next sign-in starts there: Amazon starts on music.amazon.com and moves an account to
     * its own site only afterwards, a step a sign-in could close before.
     */
    fun lastDomain(ctx: Context): String? =
        ctx.applicationContext.getSharedPreferences(REGION, Context.MODE_PRIVATE).getString(LAST_DOMAIN, null)?.takeIf { it in AmazonClient.DOMAINS }

    fun rememberDomain(ctx: Context, domain: String) {
        // music.amazon.com is where every sign-in starts anyway; kept, it would only overwrite the
        // account's own site after a sign-in that closed there too early (26/11).
        if (domain !in AmazonClient.DOMAINS || domain == "music.amazon.com") return
        ctx.applicationContext.getSharedPreferences(REGION, Context.MODE_PRIVATE).edit().putString(LAST_DOMAIN, domain).apply()
    }

    private const val FILE = "amazon_session"
    private const val REGION = "amazon_region"
    private const val LAST_DOMAIN = "last_domain"

    /** Display name of the customer, when the player's configuration revealed it. */
    fun saveAccount(ctx: Context, account: String) {
        prefs(ctx).edit().putString("account", account).apply()
    }

    /** One value of the session; the times are kept as numbers, as they always were. */
    internal fun value(ctx: Context, key: String): String? =
        if (key.endsWith("_at")) prefs(ctx).getLong(key, 0).takeIf { it != 0L }?.toString() else prefs(ctx).getString(key, null)

    /** Keeps [values] in one go; a null forgets its key. */
    internal fun keep(ctx: Context, values: Array<out Pair<String, String?>>) {
        val e = prefs(ctx).edit()
        for ((key, value) in values) when {
            value == null -> e.remove(key)
            key.endsWith("_at") -> e.putLong(key, value.toLongOrNull() ?: 0)
            else -> e.putString(key, value)
        }
        if (values.any { it.first == "api" }) e.commit() else e.apply()
    }

    fun saveHeaders(ctx: Context, headers: String, userAgent: String?, host: String?) = AppAmazon(ctx).saveHeaders(headers, userAgent, host)
    fun saveGqlHost(ctx: Context, host: String) = AppAmazon(ctx).saveGqlHost(host)
    fun gqlHost(ctx: Context): String? = AppAmazon(ctx).gqlHost()
    fun saveSkill(ctx: Context, host: String?, headers: String?, userHash: String?, userAgent: String?) = AppAmazon(ctx).saveSkill(host, headers, userHash, userAgent)
    fun skillHost(ctx: Context): String? = AppAmazon(ctx).skillHost()
    fun skillHeaders(ctx: Context): String? = AppAmazon(ctx).skillHeaders()
    fun skillUserHash(ctx: Context): String? = AppAmazon(ctx).skillUserHash()
    fun api(ctx: Context): String? = AppAmazon(ctx).api()
    fun setApi(ctx: Context, api: String) = AppAmazon(ctx).setApi(api)
    fun forgetHeaders(ctx: Context) = AppAmazon(ctx).forgetHeaders()
    fun headers(ctx: Context): String? = AppAmazon(ctx).headers()
    /** The player page the headers were seen on: the account's real regional site. */
    fun headersHost(ctx: Context): String? = AppAmazon(ctx).headersHost()
    fun headersAt(ctx: Context): Long = AppAmazon(ctx).headersAt()

    /** Its storage was opened in this process already (a file written a moment ago may not be on disk yet). */
    internal val opened: Boolean get() = cached != null

    /** Every value kept, for Trackhop's encrypted backup ([SessionTransfer]). */
    internal fun stored(ctx: Context): Map<String, *> = prefs(ctx).all

    /**
     * Puts back what [stored] gave on another device, in place of the session here: the old one is
     * forgotten first (here, in memory and its cookies in the WebView); the client reads the cookies
     * from the values while the jar has none.
     */
    internal fun restore(ctx: Context, values: Map<String, Any?>) {
        turn.next { prefs(ctx).edit().clear().commit() }
        PlainFallback.signedOut(ctx, FILE, "amazon")
        AmazonClient.forgetConfig()
        AmazonBridge.forget()
        wipeCookies()
        SessionTransfer.write(prefs(ctx), values)
    }

    /** Forgets the session here and the Amazon cookies in the WebView. */
    fun clear(ctx: Context) {
        turn.next { prefs(ctx).edit().clear().apply() }
        PlainFallback.signedOut(ctx, FILE, "amazon")
        AmazonClient.forgetConfig()
        AmazonBridge.forget()
        val n = wipeCookies()
        BridgeNet.log("amazon", "disconnected: session forgotten, $n Amazon cookies removed")
    }

    /**
     * Removes every Amazon cookie from the WebView jar, and only those (the YouTube Music and
     * Spotify sessions must survive). A cookie lives on a host or on a domain, so each name seen is
     * expired in every form it can have: host-only on the player, its API host (gql.), the store and
     * the bare domain, and set on the domain or the music subdomain. A copy left behind is sent next
     * to the new one after signing in again, and Amazon then refuses both. Returns how many it saw.
     */
    fun wipeCookies(): Int = runCatching {
        val cm = CookieManager.getInstance()
        var seen = 0
        val bases = (AmazonClient.DOMAINS.keys.map { it.removePrefix("music.") } + "amazon.com").distinct()
        for (base in bases) {
            val hosts = listOf("music.$base", "gql.music.$base", "www.$base", base)
            val names = hosts.flatMap { h -> cm.getCookie("https://$h").orEmpty().split(';').map { it.substringBefore('=').trim() } }
                .filter { it.isNotEmpty() }.distinct()
            seen += names.size
            for (h in hosts) for (name in names) {
                cm.setCookie("https://$h", "$name=; Max-Age=0; Path=/")
                cm.setCookie("https://$h", "$name=; Max-Age=0; Domain=.$base; Path=/")
                cm.setCookie("https://$h", "$name=; Max-Age=0; Domain=.music.$base; Path=/")
            }
        }
        cm.flush()
        seen
    }.getOrDefault(0)

    fun looksSignedIn(cookies: String?): Boolean = AmazonCapture.looksSignedIn(cookies)
}
