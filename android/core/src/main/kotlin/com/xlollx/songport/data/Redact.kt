package com.xlollx.songport.data

/**
 * Takes secrets out of a technical report before it leaves the device (Export log, Share technical
 * details, Report on GitHub): tokens, cookies, passwords, sign-in parameters in addresses, e-mail
 * addresses, the addresses of the user's own servers and the user's name in folder paths. The log is written not to hold them, but a
 * service's raw answer or a URL can carry one: this is the net under it.
 */
object Redact {
    private const val HIDDEN = "[hidden]"

    private val bearer = Regex("""(?i)\b(Bearer|Basic|MediaBrowser[^"\n]*?Token=|Token)\s*[:=]?\s*"?[A-Za-z0-9._~+/=-]{12,}"?""")
    // SoundCloud's web sign-in sends "Authorization: OAuth <token>" (a token always has digits in it).
    private val oauth = Regex("""\bOAuth\s+(?=[A-Za-z0-9._~+/=-]*\d)[A-Za-z0-9._~+/=-]{12,}""")
    // A header that holds sign-ins: its whole value, to the end of the line or a log's " -> " (a Cookie line has many pairs).
    private val headerLine = Regex("""(?im)\b((?:proxy-)?authorization|set-cookie|cookie)([ \t]*:[ \t]*)[^\r\n]+?(?=[ \t]+->|[ \t]*$)""")
    private val jwt = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}""")
    // A URL's sign-in parameters (Subsonic's u/t/s/p, Plex's token, keys, codes, signatures).
    private val query = Regex("""(?i)([?&](?:access_token|refresh_token|id_token|token|api_key|apikey|key|client_secret|secret|code|password|pw|sig|signature|auth|session|sid|x-plex-token|oauth_token|oauth_token_secret|oauth_signature|oauth_consumer_key|g_access_token|g_token|t|s|p|u)=)[^&\s"'<>]+""")
    // (Audiomack's web sign-in: its requests carry oauth_token, oauth_signature and oauth_consumer_key in the address, its answer oauth_token_secret.)
    // JSON fields and header-like lines that hold a secret.
    private val field = Regex("""(?i)("?(?:access_?token|refresh_?token|id_?token|token|password|pw|secret|client_?secret|api_?key|cookie|authorization|session(?:_?token)?|sp_dc|arl|media-user-token|x-plex-token|x-gotify-key|oauth_token|oauth_token_secret|oauth_signature|g_access_token|g_token)"?\s*[:=]\s*)("[^"]*"|[^\s,;}&]+)""")
    // Cookie pairs of the services' sign-ins (sessionid, csrftoken: last.fm's web session, #134; also its form's CSRF field).
    private val cookie = Regex("""(?i)\b(sp_dc|sp_key|sp_t|media-user-token|myacinfo|SAPISID|SID|HSID|SSID|APISID|__Secure-[\w-]+|LOGIN_INFO|at-main|sess-at-main|ubid-main|session-id|session-token|x-main|arl|sid|oauth_token|oauth_token_secret|otoken|osecret|PHPSESSID|sessionid|csrftoken|csrfmiddlewaretoken)=([^;\s"']+)""")
    // Notification channels: webhook addresses carry their own secret, as do bot tokens and Pushover's keys.
    private val discord = Regex("""(?i)(discord(?:app)?\.com/api/webhooks/\d+/)[\w-]+""")
    private val slack = Regex("""(?i)(hooks\.slack\.com/services/)\S+""")
    private val botToken = Regex("""\b(?:bot)?\d{6,}:[A-Za-z0-9_-]{30,}""")
    // Trackhop's own: the server's API token (th_…) and a shared playlist's mailbox key (thg_…), also in an invite link;
    // and an ntfy server's access token (tk_…), the sign-in to a protected ntfy server.
    private val trackhopKey = Regex("""\b(?:thg?|tk)_[A-Za-z0-9_-]{20,}""")
    private val pushoverUser = Regex("""(?i)\b(user=)[^&\s"']+""")
    private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    // Addresses on a home network: private IPs and local names.
    private val localHost = Regex("""(?i)\b(?:https?://)?(?:(?:10|127)\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:local|lan|home|internal|localdomain|home\.arpa))(?::\d{2,5})?""")

    // A folder under the user's home: the user name in it (Linux, macOS, Windows; also as a URL path).
    private val homePath = Regex("""(?i)(/home/|/Users/|[A-Z]:\\\\?Users\\\\?|[A-Z]:/Users/)([^/\\\s"'<>:]+)""")

    /**
     * [text] without its secrets; [servers] are the user's own server addresses, hidden wherever they appear.
     * [secrets] are values hidden as they are wherever they appear: the extra headers of the user's
     * servers (#135), with those the connectors registered in this run ([ServerHeaders.values]).
     */
    fun text(text: String, servers: Collection<String> = emptyList(), secrets: Collection<String> = emptyList()): String {
        var t = text
        // A value with a scheme ("Basic dXNl…"): its credential alone too.
        (secrets + com.xlollx.songport.net.ServerHeaders.values()).map { it.trim() }
            .flatMap { v -> listOfNotNull(v.takeIf { it.length >= 4 }, v.substringAfterLast(' ').takeIf { ' ' in v && it.length >= 8 }) }.distinct().sortedByDescending { it.length }.forEach { s ->
            t = t.replace(s, HIDDEN)
        }
        servers.map { it.trim().trimEnd('/') }.filter { it.length > 6 }.sortedByDescending { it.length }.forEach { s ->
            t = t.replace(s, "[server]", ignoreCase = true)
            val bare = s.substringAfter("://")
            if (bare.length > 6) t = t.replace(bare, "[server]", ignoreCase = true)
        }
        t = headerLine.replace(t) { m -> m.groupValues[1] + m.groupValues[2] + HIDDEN }
        t = oauth.replace(t, "OAuth $HIDDEN")
        t = discord.replace(t) { m -> m.groupValues[1] + HIDDEN }
        t = slack.replace(t) { m -> m.groupValues[1] + HIDDEN }
        t = botToken.replace(t, HIDDEN)
        t = trackhopKey.replace(t, HIDDEN)
        t = pushoverUser.replace(t) { m -> m.groupValues[1] + HIDDEN }
        t = jwt.replace(t, HIDDEN)
        t = bearer.replace(t) { m -> m.groupValues[1] + " " + HIDDEN }
        t = query.replace(t) { m -> m.groupValues[1] + HIDDEN }
        t = cookie.replace(t) { m -> m.groupValues[1] + "=" + HIDDEN }
        t = field.replace(t) { m -> m.groupValues[1] + if (m.groupValues[2].startsWith("\"")) "\"$HIDDEN\"" else HIDDEN }
        t = email.replace(t, "[email]")
        t = localHost.replace(t, "[server]")
        t = homePath.replace(t) { m -> m.groupValues[1] + "[user]" }
        return t
    }
}
