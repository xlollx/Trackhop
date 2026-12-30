package com.xlollx.songport.server

import com.xlollx.songport.ytmbridge.AnghamiWebClient
import com.xlollx.songport.ytmbridge.AppleWebClient
import com.xlollx.songport.ytmbridge.AudiomackWebClient
import com.xlollx.songport.ytmbridge.GaanaWebClient
import com.xlollx.songport.ytmbridge.LiveOneWebClient
import com.xlollx.songport.ytmbridge.QobuzWebClient
import com.xlollx.songport.ytmbridge.QqMusicWebClient
import com.xlollx.songport.ytmbridge.SoundCloudBridge
import com.xlollx.songport.ytmbridge.WebHost
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A site a web connector signs in to in the browser, and where its session is afterwards: in cookies,
 * in what the page stored, or only in the requests its own page makes. What is found is the text the
 * connector's own form takes ([CookieConnector.connect]), which checks it before anything is saved.
 */
internal class WebSite(
    val serviceId: String,
    val name: String,
    /** The first page, chosen as the app's WebView does. */
    val loginUrl: String,
    val homeUrl: String,
    /** The site's cookies the connector keeps, and the ones without which nobody is signed in (empty: only a call can tell). */
    val cookies: Cookies? = null,
    /** What the page keeps in its local storage, and the session in it. */
    val storage: Storage? = null,
    /** The session as one of the page's own requests carries it (address, headers): read by opening [homeUrl] once more. */
    val request: ((String, Map<String, String>) -> String?)? = null,
    /** The session in the whole jar, for a site whose signed-in cookies have no one name. */
    val pick: ((List<BrowserCookie>) -> String?)? = null,
) {
    /** [keep]: the only ones the connector needs, when the site has others that are better left where they are. */
    class Cookies(val domains: List<String>, val signedIn: List<String>, val keep: List<String>? = null)
    class Storage(val origin: String, val read: (Map<String, String>) -> String?)

    /** The cookies' header when they are a signed-in session's; null otherwise. */
    fun session(all: List<BrowserCookie>): String? = cookies?.let { c ->
        WebCookieJar.header(all.filter { c.keep == null || it.name in c.keep }, c.domains)?.takeIf { h -> c.signedIn.all { WebHost.cookieValue(h, it) != null } }
    } ?: pick?.invoke(all)
}

/** Every web connector of Desktop and Docker. */
internal object WebSites {
    /** The player's token is all it needs: the Apple Account's own cookies stay in the browser's profile. */
    val APPLE = WebSite(
        AppleWebServerProvider.SERVICE, "Apple Music", "https://music.apple.com/", "https://music.apple.com/",
        WebSite.Cookies(listOf("apple.com"), listOf(AppleWebClient.USER_COOKIE), keep = listOf(AppleWebClient.USER_COOKIE)),
    )
    /** The account's token and DataDome's mark of the browser that passed its checks; the page may keep the token in its storage instead. */
    val SOUNDCLOUD = WebSite(
        SoundCloudWebServerProvider.SERVICE, "SoundCloud", SoundCloudBridge.LOGIN_URL, "${SoundCloudBridge.SITE}/",
        WebSite.Cookies(listOf("soundcloud.com"), listOf("oauth_token"), keep = listOf("oauth_token", "datadome")),
        WebSite.Storage(SoundCloudBridge.SITE) { kept -> SoundCloudBridge.tokenFromStorage(JsonObject(kept.mapValues { JsonPrimitive(it.value) }).toString())?.let { "oauth_token=${it.token}" } },
    )
    /** Amazon keeps an account on its own country's store: the sign-in its player's own button opens there. */
    fun amazon(domain: String) = WebSite(AmazonWebServerProvider.SERVICE, "Amazon Music", "https://$domain/forceSignIn?useHorizonte=true", "https://$domain/", pick = { AmazonWebServerProvider.sessionIn(it, domain) })
    val SPOTIFY = WebSite(
        SpotifyWebServerProvider.SERVICE, "Spotify", "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F", "https://open.spotify.com/",
        WebSite.Cookies(listOf("spotify.com"), listOf("sp_dc")),
    )
    val YTM = WebSite(
        YtmServerProvider.SERVICE, "YouTube Music", "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F", "https://music.youtube.com/",
        WebSite.Cookies(listOf("youtube.com"), listOf("SAPISID")),
    )
    val DEEZER = WebSite(
        DeezerWebServerProvider.SERVICE, "Deezer", "https://www.deezer.com/login", "https://www.deezer.com/",
        WebSite.Cookies(listOf("deezer.com"), listOf("arl")),
    )
    val AUDIOMACK = WebSite(
        AudiomackWebServerProvider.SERVICE, "Audiomack", "https://audiomack.com/login", "https://audiomack.com/",
        WebSite.Cookies(listOf("audiomack.com"), listOf(AudiomackWebClient.TOKEN_COOKIE, AudiomackWebClient.SECRET_COOKIE)),
    )
    /** Signed in with QQ or with WeChat, the session has other names: the connector knows them, and takes nothing else of qq.com. */
    val QQMUSIC = WebSite(
        QqMusicWebServerProvider.SERVICE, "QQ Music", QqMusicWebClient.LOGIN_URL, "${QqMusicWebClient.SITE}/",
        pick = { all -> WebCookieJar.header(all, listOf("qq.com"))?.let { QqMusicWebClient.sessionIn(it) } },
    )
    /** Its cookies look the same signed in or not: only the connector's own call can tell. */
    val TUNEFIND = WebSite(
        TunefindWebServerProvider.SERVICE, "Tunefind", "https://www.tunefind.com/sign-in", "https://www.tunefind.com/",
        WebSite.Cookies(listOf("tunefind.com"), emptyList()),
    )
    val LIVEONE = WebSite(
        LiveOneWebServerProvider.SERVICE, "LiveOne", "https://account.liveone.com/login?done=https%3A%2F%2Fwww.liveone.com%2F", "https://www.liveone.com/",
        storage = WebSite.Storage("https://www.liveone.com") { kept -> kept["slackerUser"]?.takeIf { LiveOneWebClient.tokenIn(it) != null } },
    )
    val GAANA = WebSite(
        GaanaWebServerProvider.SERVICE, "Gaana", "https://gaana.com/", "https://gaana.com/",
        storage = WebSite.Storage("https://gaana.com") { kept -> kept["uToken"]?.trim()?.trim('"')?.takeIf { it.isNotEmpty() && GaanaWebClient.sessionIn(it) != null } },
        request = { url, headers -> GaanaWebClient.sessionOf(url, headers)?.let { s -> "curl '${url.replace("'", "%27")}'" + listOfNotNull(s.deviceId?.let { "deviceId: $it" }, s.country?.let { "COUNTRY: $it" }).joinToString("") { " -H '${it.replace("'", "")}'" } } },
    )
    val QOBUZ = WebSite(
        QobuzWebServerProvider.SERVICE, "Qobuz", "https://play.qobuz.com/login", "https://play.qobuz.com/",
        request = { url, headers -> QobuzWebClient.sessionOf(url, headers)?.let { (token, app) -> "curl 'https://www.qobuz.com/api.json/0.2/'" + (app?.let { " -H 'x-app-id: $it'" } ?: "") + " -H 'x-user-auth-token: $token'" } },
    )
    val ANGHAMI = WebSite(
        AnghamiWebServerProvider.SERVICE, "Anghami", "https://play.anghami.com/login", "https://play.anghami.com/",
        request = { url, _ ->
            val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty().lowercase()
            url.takeIf { (host == "anghami.com" || host.endsWith(".anghami.com")) && "/gateway.php" in url && AnghamiWebClient.sessionIn(url) != null }
        },
    )
    val all = listOf(APPLE, SOUNDCLOUD, amazon("music.amazon.com"), SPOTIFY, YTM, DEEZER, AUDIOMACK, QQMUSIC, TUNEFIND, LIVEONE, GAANA, QOBUZ, ANGHAMI)

    /** Tests put made-up sites here, served on this computer. */
    internal val forTests = java.util.concurrent.ConcurrentHashMap<String, WebSite>()

    fun of(serviceId: String): WebSite? = forTests[serviceId] ?: all.firstOrNull { it.serviceId == serviceId }
}
