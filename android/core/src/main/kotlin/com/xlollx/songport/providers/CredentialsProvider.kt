package com.xlollx.songport.providers

import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.OwnCerts
import com.xlollx.songport.net.ServerAddresses
import com.xlollx.songport.net.ServerHeaders
import com.xlollx.songport.net.TypedAddress

/** Campi richiesti dalla schermata di accesso di un servizio "a credenziali" (server personali, username). */
data class LoginForm(
    val needsUrl: Boolean,
    val needsUser: Boolean,
    val needsSecret: Boolean,
    /** Names of strings in strings.xml. */
    val secretLabelName: String = "login_password",
    val hintName: String,
    /** The secret field is shown but may stay empty (a token that only some features need). */
    val secretOptional: Boolean = false,
    /** The user field is shown but may stay empty (a server that asks for a sign-in only when protected). */
    val userOptional: Boolean = false,
    /**
     * A second way in, chosen on the form: an API key in place of the user and password
     * ([CredentialsProvider.loginWithApiKey]). The form then shows the address and the key only.
     */
    val offersApiKey: Boolean = false,
)

/**
 * Servizi senza OAuth: server personali (Subsonic/Navidrome, Jellyfin, Plex) e sorgenti che si
 * leggono con il solo nome utente (Last.fm, ListenBrainz). Le credenziali restano cifrate sul
 * telefono come i token OAuth e l'app parla soltanto con il server indicato dall'utente.
 */
abstract class CredentialsProvider : MusicProvider {
    abstract val loginForm: LoginForm

    /** Verifica le credenziali contro il servizio e, se valide, le salva. Lancia se non valide. */
    abstract suspend fun login(ctx: Env, url: String, user: String, secret: String)

    /** Signs in with an API key instead of a password, where [LoginForm.offersApiKey] says the service has one. */
    open suspend fun loginWithApiKey(ctx: Env, url: String, apiKey: String): Unit =
        throw ProviderException(ctx.text("error_read_only", displayName))

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = ctx.tokens.get(id) != null
    override fun accountName(ctx: Env): String? =
        ctx.tokens.get(id)?.let { t -> t.userName.ifBlank { null } ?: t.extra["url"]?.removePrefix("https://")?.removePrefix("http://") }

    override fun startAuth(ctx: Env) {
        ctx.startAuth(this, AuthMode.CREDENTIALS)
    }

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) { ctx.tokens.clear(id); OwnCerts.tidy() }

    /** The account's sign-in; with a second address, the pair is known to [ServerAddresses] before any request. */
    protected fun creds(ctx: Env): Tokens {
        val t = ctx.tokens.get(id) ?: throw ProviderException(ctx.text("error_not_connected", displayName))
        val home = t.extra["url"]
        val away = t.extra[AWAY_URL]
        if (!home.isNullOrBlank() && !away.isNullOrBlank()) ServerAddresses.register(home, away, displayName)
        registerHeaders(t.extra)
        return t
    }

    /**
     * A new sign-in keeps the second address and the extra headers the account had (the form sets
     * them again, or takes them away, right after).
     */
    protected fun save(ctx: Env, t: Tokens) {
        val before = ctx.tokens.get(id)?.extra.orEmpty()
        val kept = listOf(AWAY_URL, HEADERS).mapNotNull { k -> before[k]?.takeIf { k !in t.extra }?.let { k to it } }
        ctx.tokens.set(id, if (kept.isEmpty()) t else t.copy(extra = t.extra + kept))
    }

    // ------------------------------------------------------------------ Extra headers (#135)

    /** A server reached at an address the user gives, which can sit behind an authenticating proxy: extra headers on every request. */
    open val offersExtraHeaders: Boolean get() = false

    /** The headers this connector sets itself for its sign-in: never replaced by the extra ones (any case). */
    open val ownHeaders: Set<String> get() = emptySet()

    /** [text] as header pairs, or a [ProviderException] that names the line and what is wrong with it. */
    fun parseHeaders(ctx: Env, text: String?): List<Pair<String, String>> = try {
        ServerHeaders.parse(text, ownHeaders)
    } catch (e: ServerHeaders.Invalid) {
        throw ProviderException(
            if (e.kind == ServerHeaders.Kind.RESERVED) ctx.text("login_headers_reserved", e.line, e.name) else ctx.text("login_headers_invalid", e.line),
        )
    }

    /** The account's extra headers as written (`Name: value` per line), or null. Secret: shown only on its own sign-in form. */
    fun extraHeaders(ctx: Env): String? = ctx.tokens.get(id)?.extra?.get(HEADERS)?.takeIf { it.isNotBlank() }

    /** The names of the account's extra headers, never their values (what an API or a page may show). */
    fun extraHeaderNames(ctx: Env): List<String> =
        runCatching { ServerHeaders.parse(extraHeaders(ctx)).map { it.first } }.getOrDefault(emptyList())

    /** Sets (or, blank, takes away) the account's extra headers: checked, kept with its sign-in, used at once. */
    fun setExtraHeaders(ctx: Env, text: String?) {
        val t = ctx.tokens.get(id) ?: throw ProviderException(ctx.text("error_not_connected", displayName))
        val parsed = parseHeaders(ctx, text)
        val extra = if (parsed.isEmpty()) t.extra - HEADERS else t.extra + (HEADERS to ServerHeaders.format(parsed))
        ctx.tokens.set(id, t.copy(extra = extra))
        registerHeaders(extra)
    }

    /**
     * Before a sign-in: [text] checked and registered for [url] and [away], so the first request already
     * carries them. Null changes nothing. Returns what was registered before, for [restoreHeaders].
     */
    fun useHeaders(ctx: Env, url: String, away: String?, text: String?): List<Pair<String, List<Pair<String, String>>?>> {
        if (text == null || !offersExtraHeaders) return emptyList()
        val parsed = parseHeaders(ctx, text)
        return listOfNotNull(url.takeIf { it.isNotBlank() }, away?.takeIf { it.isNotBlank() }).map { normalizeUrl(it) }.map { b ->
            (b to ServerHeaders.of(b)).also { ServerHeaders.register(b, parsed) }
        }
    }

    /** Puts back what [useHeaders] replaced (a sign-in that failed). */
    fun restoreHeaders(before: List<Pair<String, List<Pair<String, String>>?>>) =
        before.forEach { (b, h) -> ServerHeaders.register(b, h.orEmpty()) }

    private fun registerHeaders(extra: Map<String, String>) {
        if (!offersExtraHeaders) return
        val parsed = runCatching { ServerHeaders.parse(extra[HEADERS], ownHeaders) }.getOrDefault(emptyList())
        addressesOf(extra).filter { it.isNotBlank() }.forEach { ServerHeaders.register(it, parsed) }
    }

    /**
     * A refusal (401 / 403) that is an HTML page, not the server's API answer: the proxy in front of it
     * (Pangolin, Cloudflare Access, Authelia…) refused the request. Said so, for the connection test and the sign-in.
     */
    fun proxyRefusal(ctx: Env, code: Int, body: String, contentType: String? = null): ProviderException? {
        if (code != 401 && code != 403) return null
        val html = contentType?.contains("html", ignoreCase = true) == true ||
            body.trimStart().let { it.startsWith("<!doctype html", ignoreCase = true) || it.startsWith("<html", ignoreCase = true) }
        return if (html) ProviderException(ctx.text("error_proxy_refused", displayName), code = code) else null
    }

    /** Throws [proxyRefusal]'s error when [resp] is the proxy's refusal page. */
    protected fun checkProxy(ctx: Env, resp: com.xlollx.songport.net.HttpResponse) {
        proxyRefusal(ctx, resp.code, resp.body, resp.header("Content-Type"))?.let { throw it }
    }

    /** A server reached at an address the user gives: it can have a second one (2.2, home and away). */
    open val offersSecondAddress: Boolean get() = loginForm.needsUrl

    /** The second address of the account, if any. */
    fun awayAddress(ctx: Env): String? = ctx.tokens.get(id)?.extra?.get(AWAY_URL)?.takeIf { it.isNotBlank() }

    /** The address requests go to now: the home one, or the away one when that is where the server answered last. */
    fun addressInUse(ctx: Env): String? {
        val t = ctx.tokens.get(id) ?: return null
        val home = t.extra["url"]?.takeIf { it.isNotBlank() } ?: return null
        val away = t.extra[AWAY_URL]
        if (away.isNullOrBlank()) return home
        ServerAddresses.register(home, away, displayName)
        return ServerAddresses.current(home)
    }

    /**
     * The address that answered last: what "at home" / "away" says, never a guess from the kind of
     * network. Null without a second address, or when neither has answered yet (or the last try reached neither).
     */
    fun addressAnswered(ctx: Env): String? {
        val t = ctx.tokens.get(id) ?: return null
        val home = t.extra["url"]?.takeIf { it.isNotBlank() } ?: return null
        val away = t.extra[AWAY_URL]?.takeIf { it.isNotBlank() } ?: return null
        ServerAddresses.register(home, away, displayName)
        return ServerAddresses.answeredLast(home)
    }

    /** Tries the account's two addresses one after the other and says what each did (empty without a second address). Blocking. */
    fun tryAddresses(ctx: Env): List<ServerAddresses.Attempt> {
        val t = ctx.tokens.get(id) ?: return emptyList()
        val home = t.extra["url"]?.takeIf { it.isNotBlank() } ?: return emptyList()
        val away = t.extra[AWAY_URL]?.takeIf { it.isNotBlank() } ?: return emptyList()
        ServerAddresses.register(home, away, displayName)
        return ServerAddresses.tryBoth(com.xlollx.songport.net.Http.client, home)
    }

    /** Sets (or, blank, takes away) the account's second address. Nothing is checked: from home the away one may not answer. */
    fun setAwayAddress(ctx: Env, url: String?) {
        val t = ctx.tokens.get(id) ?: throw ProviderException(ctx.text("error_not_connected", displayName))
        val home = t.extra["url"].orEmpty()
        val away = url?.trim()?.takeIf { it.isNotEmpty() }?.let { normalizeUrl(it) }
        if (away == null || away == home) {
            if (home.isNotEmpty()) ServerAddresses.unregister(home)
            ctx.tokens.set(id, t.copy(extra = t.extra - AWAY_URL))
        } else {
            ctx.tokens.set(id, t.copy(extra = t.extra + (AWAY_URL to away)))
            if (home.isNotEmpty()) ServerAddresses.register(home, away, displayName)
        }
        OwnCerts.tidy()
    }

    /**
     * Signs in with a second address (2.2): known before the first request, so a sign-in made away
     * from home reaches the server by the away one. Then kept on the account.
     */
    suspend fun loginWithAddresses(ctx: Env, url: String, away: String?, user: String, secret: String, apiKey: String? = null, headers: String? = null) {
        // Typed without http:// or https://: at home the one the server speaks (TypedAddress).
        val a = away?.trim()?.takeIf { it.isNotEmpty() }?.let { TypedAddress.resolve(it) }
        val h = url.takeIf { it.isNotBlank() }?.let { TypedAddress.resolve(it) }
        // The extra headers (#135); null: those the account has. Checked before anything is sent.
        val headersBefore = h?.let { useHeaders(ctx, it, a, headers ?: extraHeaders(ctx)) }.orEmpty()
        val before = h?.let { ServerAddresses.awayOf(it) }
        if (a != null && h != null) ServerAddresses.register(h, a, displayName)
        try {
            if (apiKey != null) loginWithApiKey(ctx, h ?: url, apiKey) else login(ctx, h ?: url, user, secret)
        } catch (e: Throwable) {
            // A sign-in that failed leaves the addresses as they were: a retry without the away one goes home.
            if (a != null && h != null && a != before) { if (before != null) ServerAddresses.register(h, before) else ServerAddresses.unregister(h) }
            restoreHeaders(headersBefore)
            throw sayNoHttps(ctx, h, e)
        }
        if (offersSecondAddress) setAwayAddress(ctx, a)
        if (offersExtraHeaders && headers != null) setExtraHeaders(ctx, headers)
    }

    /** "navidrome.casa.lan:4533" -> "https://navidrome.casa.lan:4533", senza barra finale. A sign-in asks [TypedAddress.resolve] first. */
    protected fun normalizeUrl(url: String): String = TypedAddress.withHttps(url)

    /** [e] of a sign-in to [base], in words a person can act on when the server there has no https (the platform's say "Unsupported or unrecognized SSL message"). */
    protected fun sayNoHttps(ctx: Env, base: String?, e: Throwable): Throwable =
        if (base == null || !TypedAddress.noHttps(e)) e
        else ProviderException(ctx.text("login_no_https", base.removePrefix("https://").substringBefore('/')), e)

    protected fun unsupported(ctx: Env): Nothing =
        throw ProviderException(ctx.text("error_read_only", displayName))

    companion object {
        /** Where an account keeps its second address (away from home). */
        const val AWAY_URL = "url2"

        /** Where an account keeps its extra HTTP headers (#135), `Name: value` per line: with its sign-in, never in a log. */
        const val HEADERS = "headers"

        /** The values of an account's extra headers, for the redaction of reports. */
        fun headerValuesOf(extra: Map<String, String>?): List<String> =
            runCatching { ServerHeaders.parse(extra?.get(HEADERS)).map { it.second } }.getOrDefault(emptyList())

        /** The addresses an account's token carries (home and away), for the redaction lists of reports. */
        fun addressesOf(extra: Map<String, String>?): List<String> = listOfNotNull(extra?.get("url"), extra?.get(AWAY_URL))

        /**
         * A personal server refused a signed-in call (401: the password changed, the device removed by
         * its admin): said in the words [KeepAlive.sessionGone] reads, so "sign in again" follows. The
         * account is kept: its address and user are what the new sign-in needs.
         */
        fun sessionRefused(name: String): com.xlollx.songport.model.ProviderException =
            com.xlollx.songport.model.ProviderException("$name: the server refused the sign-in (HTTP 401): the session has expired, sign in again", code = 401)
    }
}
