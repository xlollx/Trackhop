package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.ytmbridge.WebHost
import com.xlollx.songport.ytmbridge.YtmCookies

/**
 * A connector signed in with the cookies of a desktop browser, pasted in the web page: the server
 * has no browser engine to run a sign-in page. YouTube Music ([YtmServerProvider]), Spotify
 * ([SpotifyWebServerProvider]) and Deezer ([DeezerWebServerProvider]) through their web players:
 * unofficial and alpha, which the page says wherever it lists them, with the same form for each.
 */
interface CookieConnector : MusicProvider {
    /** The site whose cookies are copied, as the form names it. */
    val cookieSite: String
    /** The cookies that matter, as the form's placeholder shows them. */
    val cookieExample: String
    /** Its session can be copied from another browser; false where it lives in the browser here and nowhere else. */
    val pastes: Boolean get() = true
    /** The form's label for what is pasted. */
    val pasteLabel: String get() = tx("web_cookies_of", cookieSite)
    /** How to copy it, as HTML, when it is not the site's cookies; null for the cookies' own steps. */
    val pasteHelp: String? get() = null
    /** What signing in may cost with this service, where it is more than with the others: the name of its text ("…_text"), asked about first ([RiskNotice]). */
    val riskName: String? get() = null

    /**
     * Stores the pasted cookies (a `Cookie` header, cookies.txt or a JSON export) once one call has
     * shown they are signed in; a [com.xlollx.songport.model.ProviderException] says what is wrong.
     * [browser] is the browser they come from, when it is known: the session's calls say the same.
     */
    suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?)
}

/** A session pasted with the user agent of its browser typed beside it, or none. */
internal suspend fun CookieConnector.connect(ctx: Env, pasted: String, userAgent: String) = connect(ctx, pasted, BrowserIdentity.pasted(userAgent))

/** [pasted] as the `Cookie` header of [domains]; null when it does not hold the [required] cookie. */
internal fun pastedCookies(pasted: String, domains: List<String>, required: String): String? =
    YtmCookies.header(pasted, domains)?.takeIf { WebHost.cookieValue(it, required) != null }

/**
 * The server's side of the web clients compiled from the app's :bridge (SpotifyWebClient,
 * DeezerWebClient): the pasted cookies, the account and the user agent in tokens.json under [id],
 * the clients' cached values (tokens, query hashes, the gateway's sid) in [kv], no browser engine.
 * [fixed] stands in for tokens.json while new cookies are checked, before anything is saved.
 */
internal open class ServerWebHost(
    private val ctx: Env,
    private val id: String,
    private val kv: KeyValues,
    private val fixed: Tokens? = null,
) : WebHost {
    private val tokens: Tokens? get() = fixed ?: ctx.tokens.get(id)
    override fun cookies(): String? = tokens?.accessToken?.takeIf { it.isNotBlank() }
    override fun account(): String? = tokens?.userName?.takeIf { it.isNotBlank() }
    override fun get(key: String): String? = kv[key]?.takeIf { it.isNotEmpty() }
    // KeyValues holds no null: an empty value is a forgotten one.
    override fun put(key: String, value: String?) { kv[key] = value.orEmpty() }
    override val userAgent: String get() = tokens?.extra?.get(UA) ?: USER_AGENT
    override val identity: Map<String, String> get() = BrowserIdentity.headers(tokens?.extra)
    /** The account's slot, as its id names it ("spotify_bridge@2" is slot "2"). */
    override val slot: String get() = slotOf(id)
    /** This person's data folder and this account: the clients' caches never serve another. */
    override val cacheScope: String get() = scope(ctx, id)

    companion object {
        /** The browser's user agent, when the user gave it with the cookies. */
        const val UA = "userAgent"
        /** The slot of a connector id: "" for "spotify_bridge", "2" for "spotify_bridge@2". */
        fun slotOf(id: String): String = id.substringAfter('@', "")
        /** What the clients' process-wide caches are kept under for [id] in [ctx]'s data folder (see [WebHost.cacheScope]). */
        fun scope(ctx: Env, id: String): String = "${ctx.dataDir.path}:$id"
        /**
         * The kv file of one account's client values: the primary keeps the file it has always had
         * ("spotify_web"), an extra account has its own next to it ("spotify_web@2").
         */
        fun kvName(base: String, slot: String): String = if (slot.isEmpty()) base else "$base@$slot"
        /** Desktop Chrome, as the app's web connectors say they are: the players turn other browsers away. */
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    }
}
