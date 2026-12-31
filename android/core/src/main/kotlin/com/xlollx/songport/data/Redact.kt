package com.xlollx.songport.data

import com.xlollx.songport.net.Http
import com.xlollx.songport.net.ServerHeaders
import com.xlollx.songport.net.ServiceHosts

/**
 * Takes what is private out of a technical report before it leaves the device (Export log, Share
 * technical details, Report on GitHub, the server's diagnostics): reports end up on public pages.
 *
 *  - Secrets: by the name of their field, header, cookie or address parameter, and by their shape
 *    where no name says so. Ids of songs and playlists stay (except in a pasted link's line).
 *  - Servers: the user's own in every form ([Known]), and any host that is not a service Trackhop
 *    talks to ([ServiceHosts]): "[server]" for the user's own and home networks, "[host]" for others.
 *  - People: e-mails, phone numbers, account names, the names in folder paths and in a service's answer.
 *
 * It cannot know everything: song titles, artists and playlist names can stay, and the texts around
 * the report say so. One line at a time, in passes that only look where a line has something for
 * them: a log of some MB takes about a second (RedactTest).
 */
object Redact {
    internal const val HIDDEN = "[hidden]"
    internal const val SERVER = "[server]"
    internal const val HOST = "[host]"
    internal const val USER = "[user]"

    /**
     * [text] without its secrets; [servers] are the user's own server addresses, hidden in whatever
     * form an error writes them. [secrets] are values hidden as they are wherever they appear: the
     * extra headers of the user's servers (#135), with those the connectors registered in this run
     * ([ServerHeaders.values]). [people]: names of accounts and people the caller knows ([PrivateData]).
     */
    fun text(text: String, servers: Collection<String> = emptyList(), secrets: Collection<String> = emptyList(), people: Collection<String> = emptyList()): String =
        cleaned(text, servers, secrets, people, own = false)

    /**
     * [text] for the person's own eyes (an error on a sync's card, or sent to their own channel): secrets, e-mails and
     * home addresses go as in [text]; public hosts, people and folders stay, or they could not tell which server failed.
     */
    fun own(text: String): String = cleaned(text, emptyList(), emptyList(), emptyList(), own = true)

    private fun cleaned(text: String, servers: Collection<String>, secrets: Collection<String>, people: Collection<String>, own: Boolean): String {
        val known = Needles(knownSecrets(secrets + ServerHeaders.values()) + servers.flatMap(::serverNeedles) + people.mapNotNull(::personNeedle))
        val lines = known.hide(text).split('\n')
        val out = StringBuilder(text.length)
        var i = 0
        while (i < lines.size) {
            if (i > 0) out.append('\n')
            var line = lines[i++]
            // A secret's name at the end of a line: its value is on the next one.
            while (i < lines.size && endsWithSecretName(line)) line += "\n" + lines[i++]
            cleanLine(cut(line), out, own)
        }
        return out.toString()
    }

    /** Longer than any line the log writes: past it some expressions take seconds. Cut between two words, so that no secret is left in half. */
    private const val MAX_LINE = 8_000

    internal fun cut(line: String, most: Int = MAX_LINE): String {
        if (line.length <= most) return line
        val space = line.lastIndexOf(' ', most)
        val at = if (space > most / 2) space else most
        return line.substring(0, at) + " (${line.length - at} characters left out here)"
    }

    // ------------------------------------------------------------------ what the caller knows

    /** Words of the log itself: a name, a password or a one-word host equal to one of them says nothing, and hiding it would spoil every line. */
    private val COMMON = ("the a an and or of to in is on for from user users admin root guest test demo default me my you name names account accounts " +
        "token tokens password secret key session cookie music song songs track tracks title titles album albums artist artists playlist playlists library " +
        "sync syncs shared server servers host localhost local home app web log logs error errors failed file files folder data source target engine " +
        "trackhop songport bridge spotify apple amazon youtube ytm tidal deezer qobuz soundcloud pandora anghami gaana jamendo audius audiomack " +
        "navidrome subsonic airsonic gonic ampache jellyfin emby plex koel funkwhale lyrion kodi mopidy maloja synology lidarr ntfy gotify apprise " +
        "listenbrainz musicbrainz lastfm discogs matrix telegram discord slack pushover openai ollama openrouter anthropic gemini groq " +
        "nas media docker proxy nginx caddy traefik api http https new old all none null true false yes no weekly daily hourly manual scheduled " +
        "phone tablet desktop laptop watch channel group family work friends " +
        "connected line lines open radio charts rock pop rap metal jazz liked likes favorites favourites private public").split(' ').toSet()

    internal fun common(word: String): Boolean = word.lowercase() in COMMON

    private fun knownSecrets(values: Collection<String>): List<Needle> = values.map { it.trim() }
        // A value with a scheme ("Basic dXNl…"): its credential alone too.
        .flatMap { v -> listOfNotNull(v.takeIf { it.length >= 4 }, v.substringAfterLast(' ').takeIf { ' ' in v && it.length >= 8 }) }
        .distinct().filter { !common(it) }.map { Needle(it, HIDDEN, ignoreCase = false, whole = it.length < 8) }

    private fun personNeedle(name: String): Needle? {
        val n = name.trim()
        if (n.length < 3 || common(n) || n.all { it.isDigit() } && n.length < 5) return null
        return Needle(n, USER, whole = true)
    }

    /** Suffixes under which strangers' names sit side by side: a parent like these is nobody's own domain. */
    private val SHARED_SUFFIXES = ("duckdns.org ddns.net no-ip.org no-ip.com noip.me hopto.org zapto.org sytes.net myftp.org dynu.net dynv6.net freeddns.org " +
        "synology.me myds.me dscloud.me dscloud.biz diskstation.me quickconnect.to myqnapcloud.com ts.net trycloudflare.com ngrok.io ngrok.app ngrok-free.app " +
        "fritz.box myfritz.net plex.direct github.io workers.dev pages.dev fly.dev onrender.com herokuapp.com home.arpa " +
        "co.uk org.uk com.au net.au co.nz co.jp com.br com.mx com.tr com.pl com.cn com.tw co.kr co.in co.za com.ar example.org example.com example.net").split(' ').toSet()

    /** One of the user's servers as an error may write it: whole, its host with and without what is before it, both spellings of an international name. */
    private fun serverNeedles(address: String): List<Needle> {
        val full = address.trim().trimEnd('/')
        if (full.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        fun add(s: String) { if (s.length > 6) out += s }
        add(full)
        val bare = full.substringAfter("://")
        add(bare)
        if (full.none { it == '.' || it == ':' || it == '/' }) return listOfNotNull(oneWord(full)) + out.map { Needle(it, SERVER) }
        val authority = bare.substringBefore('/').substringBefore('?').substringAfterLast('@')
        val host = (if (authority.startsWith("[")) authority.substringAfter('[').substringBefore(']') else authority.replace(PORT_END, "")).trimEnd('.')
        val single = ArrayList<Needle>()
        if (host.isNotEmpty() && !ServiceHosts.known(host)) {
            val names = listOfNotNull(host, runCatching { java.net.IDN.toASCII(host) }.getOrNull(), runCatching { java.net.IDN.toUnicode(host) }.getOrNull()).distinct()
            for (h in names) {
                if ('.' !in h && ':' !in h) { oneWord(h)?.let { single += it }; continue }
                single += Needle(h, SERVER, whole = h.length <= 6, isHost = true)
                if (h.all { it.isDigit() || it == '.' }) { single += Needle(h.replace('.', '-'), SERVER, whole = true); continue }
                // The domain it is under, with whatever other name the user has there.
                val parent = h.substringAfter('.')
                if ('.' in parent && parent.lowercase() !in SHARED_SUFFIXES && !ServiceHosts.known(parent)) single += Needle(parent, SERVER, whole = true, isHost = true)
            }
        }
        return out.map { Needle(it, SERVER) } + single
    }

    private val PORT_END = Regex(""":\d{1,5}$""")

    /** A host of one word ("raspberrypi"): hidden anywhere unless it is a word of the log ("navidrome", "server"), then only where a host is written. */
    private fun oneWord(h: String): Needle? = if (h.length < 4 || common(h)) null else Needle(h, SERVER, whole = true, isHost = true)

    /** A text to hide: [whole] words only, or anywhere; [isHost]: with the names, scheme and sign-in before it and its port. */
    class Needle(val text: String, val with: String, val ignoreCase: Boolean = true, val whole: Boolean = false, val isHost: Boolean = false)

    /** Many texts looked for at once, in one read of the text whatever their number. */
    class Needles(all: List<Needle>) {
        private val buckets = arrayOfNulls<ArrayList<Needle>>(SIZE)
        private val empty: Boolean

        init {
            val real = all.filter { it.text.length >= 2 }
            empty = real.isEmpty()
            real.sortedByDescending { it.text.length }.forEach { n ->
                val at = slot(n.text[0], n.text[1])
                (buckets[at] ?: ArrayList<Needle>().also { buckets[at] = it }) += n
            }
        }

        private fun low(c: Char) = if (c in 'A'..'Z') c + 32 else if (c.code < 128) c else c.uppercaseChar().lowercaseChar()
        private fun slot(a: Char, b: Char) = (low(a).code * 31 + low(b).code) and (SIZE - 1)

        fun hide(s: String): String {
            if (empty) return s
            val e = Edit(s)
            var i = 0
            val end = s.length - 1
            while (i < end) {
                val n = buckets[slot(s[i], s[i + 1])]?.firstOrNull { it.fits(s, i) }
                if (n == null) { i++; continue }
                var to = i + n.text.length
                var from = i
                if (n.isHost) { from = hostStart(s, i, e.done); to = portEnd(s, to) }
                e.put(from, to, n.with)
                i = to
            }
            return e.text()
        }

        private fun Needle.fits(s: String, at: Int): Boolean {
            if (!s.regionMatches(at, text, 0, text.length, ignoreCase)) return false
            if (!whole) return true
            val end = at + text.length
            return !(text[0].isLetterOrDigit() && at > 0 && s[at - 1].isLetterOrDigit() && !escapeEnds(s, at)) &&
                !(text.last().isLetterOrDigit() && end < s.length && s[end].isLetterOrDigit())
        }

        private companion object { const val SIZE = 4096 }
    }

    /** [s] with some of its parts replaced, from left to right; the same object when nothing was. */
    private class Edit(private val s: String) {
        private var out: StringBuilder? = null
        var done = 0; private set
        fun put(from: Int, to: Int, with: String) {
            val b = out ?: StringBuilder(s.length).also { out = it }
            b.append(s, done, from).append(with)
            done = to
        }
        fun text(): String = out?.append(s, done, s.length)?.toString() ?: s
    }

    /** The text before [at] ends with a percent escape ("%2F"): its letters are no part of the word that follows. */
    private fun escapeEnds(s: String, at: Int) = at >= 3 && s[at - 3] == '%' && hex(s[at - 1]) && hex(s[at - 2])

    private fun hex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
    private fun nameChar(c: Char) = c.isLetterOrDigit() || c == '-' || c == '_'

    /** Where the address of the host at [at] starts: the names before it ("jf." of jf.example.org), the sign-in and the web scheme. */
    private fun hostStart(s: String, at: Int, min: Int): Int {
        var i = at
        while (i > min && s[i - 1] == '.' && i - 1 > min && nameChar(s[i - 2])) {
            i--
            while (i > min && nameChar(s[i - 1]) && !escapeEnds(s, i)) i--
        }
        for (scheme in WEB) if (i - scheme.length >= min && s.regionMatches(i - scheme.length, scheme, 0, scheme.length, true)) return i - scheme.length
        return i
    }

    private val WEB = listOf("https://", "http://")

    /** The end of the port written at [at] (":4533"), or [at]. */
    private fun portEnd(s: String, at: Int): Int {
        if (at >= s.length || s[at] != ':') return at
        var i = at + 1
        while (i < s.length && i - at <= 6 && s[i] in '0'..'9') i++
        return if (i - at in 3..6 && (i == s.length || !s[i].isLetterOrDigit())) i else at
    }

    // ------------------------------------------------------------------ one line

    /** The time a log line starts with, and its tag: "2026-12-22 09:00:00 [engine] ". */
    private val LINE_START = Regex("""\s*\d{4}-\d\d-\d\d[ T]\d\d:\d\d(?::\d\d)?(?:\.\d+)?Z?(?: \[([\w@.:/ -]{1,40})])? ?""")

    /** Lines about artists' own shops and dates: their hosts come from public databases, not from the user. */
    private val PUBLIC_TAGS = setOf("merch", "concerts", "records")

    private fun cleanLine(line: String, out: StringBuilder, own: Boolean) {
        if (line.length < 4) { out.append(line); return }
        val start = if (line.length > 16 && (line[0].isDigit() || line[0] == ' ')) LINE_START.matchAt(line, 0) else null
        val from = start?.range?.let { it.last + 1 } ?: 0
        out.append(line, 0, from)
        val tag = start?.groupValues?.get(1).orEmpty()
        out.append(clean(line.substring(from), tag, own))
    }

    private fun clean(line: String, tag: String, own: Boolean): String {
        var s = line
        val low = s.lowercase()
        val colon = ':' in s; val equals = '=' in s; val slash = '/' in s
        // --- secrets by name
        if (colon && ("authorization" in low || "cookie" in low)) s = headerLine.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + HIDDEN }
        if ("oauth" in low) s = oauth.replace(s, "OAuth $HIDDEN")
        if ("api/webhooks/" in low) s = discord.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if ("hooks.slack.com" in low) s = slack.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if ("ntfy.sh/" in low) s = ntfyTopic.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if (colon) s = botToken.replace(s, HIDDEN)
        if ("th_" in low || "thg_" in low || "thd_" in low || "thc_" in low || "tk_" in low) s = trackhopKey.replace(s, HIDDEN)
        if ("eyj" in low) s = jwt.replace(s, HIDDEN)
        if ("bearer" in low || "basic" in low || "mediabrowser" in low || "token" in low) s = scheme.replace(s) { m ->
            // A quote that closes what came before ("Authorization: \"Bearer x\"") stays.
            if (credential(m.groupValues[1], m.groupValues[2], m.groupValues[4])) m.groupValues[1] + " " + HIDDEN + (if (m.groupValues[3].isEmpty()) m.groupValues[5] else "") else m.value
        }
        if ("sapisid" in low) s = sapisidHash.replace(s) { m -> m.groupValues[1] + " " + HIDDEN }
        if (colon || equals) s = fields(s)
        // --- a service's answer or data inside an exception's message
        if ("json input" in low) s = jsonInput.replace(s) { m -> m.groupValues[1] + "[data]" }
        if (" near \"" in low || " near '" in low) s = nearData.replace(s) { m -> m.groupValues[1] + "[data]" }
        // --- people
        if ("://" in s) s = signIn.replace(s) { m -> m.groupValues[1] + HIDDEN + "@" }
        if ('@' in s || "%40" in s) s = email.replace(s, "[email]")
        if (!own && '@' in s) s = handle.replace(s) { m -> m.groupValues[1] + USER }
        if (!own) s = people(s, low)
        if (!own && '+' in s) s = phone.replace(s) { m -> if (m.value.count { it.isDigit() } in 8..15) "[phone]" else m.value }
        // --- folders, then hosts (a folder's name can look like one)
        if (own) { if (slash || '\\' in s) s = homeUser.replace(s) { m -> m.groupValues[1] + USER } }
        else if (slash || '\\' in s) s = paths(s, low)
        if (!own && "cn=" in low) s = certName.replace(s) { m -> if (m.groupValues[2].startsWith("[") || ServiceHosts.known(m.groupValues[2].removePrefix("*."))) m.value else m.groupValues[1] + if (m.value.startsWith("CN")) HOST else "[name]" }
        if (!own && "subjectaltnames" in low) s = altNames.replace(s) { m ->
            m.groupValues[1] + m.groupValues[2].split(',').joinToString(", ") { n -> n.trim().let { if (it.isEmpty() || it.startsWith("[") || ServiceHosts.known(it.removePrefix("*."))) it else HOST } } + "]"
        }
        if ("sha256/" in low || "sha1/" in low) s = pin.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if (colon) s = ipv6(s)
        if ('.' in s || "//" in s || "host" in low || "connect" in low) s = hosts(s, own || tag in PUBLIC_TAGS)
        return shapes(s, tag)
    }

    // ------------------------------------------------------------------ secrets by name

    // A header that holds sign-ins: its whole value, to the end of the line or a log's " -> " (a Cookie line has many pairs).
    // Not "new token from cookie:<its name>", the connectors' own words.
    private val headerLine = Regex("""(?im)(?<!\bfrom )\b((?:proxy-)?authorization|set-cookie|cookie)([ \t]*:[ \t]*)[^\r\n]+?(?=[ \t]+->|[ \t]*$)""")
    // SoundCloud's web sign-in sends "Authorization: OAuth <token>" (a token always has digits in it).
    private val oauth = Regex("""\bOAuth\s+(?=[A-Za-z0-9._~+/=-]*\d)[A-Za-z0-9._~+/=-]{12,}""")
    private val scheme = Regex("""(?i)\b(Bearer|Basic|MediaBrowser[^"\n]{0,300}?Token=|Token)(\s*[:=]?\s*)("?)([A-Za-z0-9._~+/=-]{12,})("?)""")
    private val jwt = Regex("""(?<![A-Za-z0-9])eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}""")
    private val sapisidHash = Regex("""(?i)\b(SAPISID\w*HASH)[ \t]+[\w.]{8,}""")
    // Notification channels: webhook addresses carry their own secret, as do bot tokens; an ntfy.sh topic is its own key.
    private val discord = Regex("""(?i)(discord(?:app)?\.com/api/webhooks/\d+/)[\w-]+""")
    private val slack = Regex("""(?i)(hooks\.slack\.com/services/)[^\s"'<>]+""")
    private val ntfyTopic = Regex("""(?i)(\bntfy\.sh/)[\w-]+""")
    private val botToken = Regex("""\b(?:bot)?\d{6,}:[A-Za-z0-9_-]{30,}""")
    // Trackhop's own: the server's API token (th_…) and a shared playlist's mailbox key (thg_…), also in an invite link;
    // an app's own access to a server (thd_…) and the code that gives it (thc_…, ServerCode); and an ntfy server's
    // access token (tk_…), the sign-in to a protected ntfy server.
    private val trackhopKey = Regex("""\b(?:th[gdc]?|tk)_[A-Za-z0-9_-]{20,}""")

    /** What follows a scheme's name is a credential: always after "Bearer" or a sign, else only if it is no word or address ("Sleep Token www.sleep-token.com"). */
    private fun credential(name: String, sep: String, value: String): Boolean {
        if (name.equals("Bearer", true) || name.length > 6 || ':' in sep || '=' in sep) return true
        if (dottedHost(value.substringBefore('/'))) return false
        return value.any { it.isDigit() } || value.endsWith("=") || random(value.filter { it.isLetterOrDigit() })
    }

    /** Names (without case, "-" and "_") of a field, header or cookie that holds a secret, whatever is before them ("x-api-key"). */
    private val SECRET_ENDS = listOf("token", "tokensecret", "password", "passwd", "passphrase", "secret", "apikey", "cookie", "authorization", "sessionid",
        "sessionkey", "sessiontoken", "signature", "privatekey", "consumerkey", "encryptionkey", "gotifykey", "credential", "credentials", "clientidentifier")
    private val SECRET_NAMES = setOf("pw", "pwd", "arl", "session", "spdc", "spkey", "jwt", "apisig", "bearer", "csrf", "xsrf", "webhook", "webhookurl")

    /** Cookies of the services' sign-ins, always followed by "=" (sessionid, csrftoken: last.fm's web session, #134; also its form's CSRF field). */
    private val COOKIES = setOf("spt", "myacinfo", "sapisid", "sid", "hsid", "ssid", "apisid", "logininfo", "atmain", "sessatmain", "ubidmain", "xmain",
        "otoken", "osecret", "phpsessid", "csrfmiddlewaretoken", "gtoken", "gaccesstoken", "user", "cfclearance", "datadome")

    /** Names that say a secret only as a quoted name of a JSON answer: too common in a sentence. */
    private val JSON_SECRETS = setOf("key", "sk", "sig", "pin", "otp", "auth", "pass", "topic", "chatid", "chat", "nonce")

    /** Address parameters besides [Http.CREDENTIAL_PARAMS]: sign-in codes and signatures, and what a share link says of who shared it. */
    private val PARAMS = setOf("code", "sig", "session", "pw", "state", "si", "pt", "user", "expires", "policy", "hash", "hmac", "usp", "fbclid", "gclid", "igsh", "context_id", "nd")

    /** Fields that name or describe a person, in an answer ("display_name":"…") or after "=". */
    private val PERSON = setOf("user", "username", "userdisplayname", "displayname", "screenname", "nickname", "nick", "login", "loginname", "owner", "ownername",
        "ownerdisplayname", "firstname", "lastname", "fullname", "realname", "familyname", "givenname", "email", "mail", "phone", "phonenumber", "mobile",
        "birthday", "birthdate", "birthyear", "birth", "gender", "city", "address", "street", "zip", "postalcode", "ip", "ipaddress", "clientip", "userid",
        "accountid", "customerid", "profileid", "profilename", "accountname", "devicename", "urlslug", "handle", "account", "profile", "member", "friendlyname", "servername", "machinename", "hostname")

    /** Values that hide nothing: what a log says of a field. */
    private val HARMLESS = setOf("null", "true", "false", "none", "absent", "present", "missing", "expired", "invalid", "empty", "yes", "no", "unknown", "required",
        "ok", "refused", "wrong", "me", "self", "-", "0", "1", "undefined", "renewed", "kept", "not", "the", "is")

    private fun norm(name: String): String {
        if (name.none { it == '-' || it == '_' || it in 'A'..'Z' }) return name
        return buildString(name.length) { for (c in name) if (c != '-' && c != '_') append(c.lowercaseChar()) }
    }

    private fun secretName(n: String) = n in SECRET_NAMES || SECRET_ENDS.any { n.endsWith(it) } || n.startsWith("secure") && (n.endsWith("sid") || n.endsWith("sidts") || n.endsWith("sidcc"))

    private fun endsWithSecretName(line: String): Boolean {
        val t = line.trimEnd()
        if (t.isEmpty() || t.last() != ':' && t.last() != '=') return false
        return secretName(norm(t.dropLast(1).trimEnd('"', ' ', '\'').takeLastWhile { nameChar(it) }))
    }

    /**
     * The value of every "name: value", "name=value" and "name":"value" whose name says it is a secret
     * or a person's. Read by hand from each sign backwards: one pass, whatever the number of names.
     */
    private fun fields(s: String): String {
        val e = Edit(s)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != ':' && c != '=') { i++; continue }
            var j = i - 1
            while (j >= e.done && s[j] == ' ' && i - j < 4) j--
            val quoted = j >= e.done && (s[j] == '"' || s[j] == '\'')
            if (quoted) { j--; if (j >= 0 && s[j] == '\\') j-- }
            val end = j + 1
            while (j >= e.done && nameChar(s[j]) && end - j <= 40) j--
            // "%3Ftoken%3D": an address inside another. Only the plain sign is read; shapes() sees the rest.
            val raw = s.substring(j + 1, end)
            val before = if (j >= 0) s[j] else ' '
            val hide = if (raw.isEmpty()) null else fieldKind(raw, c, quoted, before, s, j)
            if (hide == null) { i++; continue }
            var from = i + 1
            while (from < s.length && (s[from] == ' ' || s[from] == '\t' || s[from] == '\n') && from - i < 8) from++
            i = maxOf(hideValue(s, from, hide, inQuery = c == '=' && (before == '?' || before == '&'), e), i + 1)
        }
        return e.text()
    }

    /** What the value of field [raw] is replaced with; null: it stays. */
    private fun fieldKind(raw: String, sign: Char, quoted: Boolean, before: Char, s: String, at: Int): String? {
        val n = norm(raw)
        val query = sign == '=' && (before == '?' || before == '&' || before == ';')
        if (query && (raw.lowercase() in Http.CREDENTIAL_PARAMS || raw.lowercase() in PARAMS)) return HIDDEN
        if (secretName(n)) return if (sign == ':' && !quoted && s.regionMatches(at - 4, "from", 0, 4)) null else HIDDEN
        if (n == "key" && s.regionMatches(at - 3, "api ", 0, 4, true)) return HIDDEN
        if (sign == '=' && n in COOKIES) return HIDDEN
        if (quoted && n in JSON_SECRETS) return HIDDEN
        if ((quoted || sign == '=') && n in PERSON) return USER
        if (quoted && sign == ':' && n == "name") return "$USER?"
        return null
    }

    private fun hideValue(s: String, from: Int, with: String, inQuery: Boolean, e: Edit): Int {
        if (from >= s.length) return from
        val escaped = s.startsWith("\\\"", from)
        val quote = if (escaped) '"' else s[from]
        if (escaped || quote == '"') {
            val start = from + if (escaped) 2 else 1
            var end = start
            while (end < s.length && !(s[end] == '"' && (escaped || s[end - 1] != '\\' || end == start))) end++
            val stop = if (escaped && end > start && s[end - 1] == '\\') end - 1 else end
            val value = s.substring(start, stop)
            if (value.isBlank() || value.startsWith("[") && value.endsWith("]") || value.lowercase() in HARMLESS) return end
            // "name" alone: of a person, a device, a playlist; an error's name stays.
            if (with == "$USER?") { if (errorName(value)) return end; e.put(start, stop, "[name]") } else e.put(start, stop, with)
            return end
        }
        if (with == "$USER?") return from
        if (quote == '{') {
            // "user":{"id":…,"name":…}: the whole of it.
            if (with != USER) return from
            var depth = 0; var end = from
            while (end < s.length) { if (s[end] == '{') depth++ else if (s[end] == '}' && --depth == 0) break; end++ }
            e.put(from, minOf(end + 1, s.length), "{$USER}")
            return minOf(end + 1, s.length)
        }
        if (quote == '[') return from
        var end = from
        while (end < s.length && !s[end].isWhitespace() && s[end] != '"' && s[end] != '&' && !(if (inQuery) s[end] in "'<>" else s[end] in ",;}")) end++
        // "authorization: Bearer x": the scheme and what follows it.
        if (s.substring(from, end).lowercase() in setOf("bearer", "basic", "oauth", "token") && end + 1 < s.length) {
            end++
            while (end < s.length && !s[end].isWhitespace() && s[end] !in ",;}&\"") end++
        }
        while (end > from + 1 && s[end - 1] in ":.)") end-- // the sentence's, not the value's
        val value = s.substring(from, end)
        if (value.isEmpty() || value.lowercase() in HARMLESS || value.startsWith("[")) return end
        // "did not hand out an access token: sign in again": a sentence goes on, no value.
        if (s[from - 1] == ' ' && value.length < 12 && value.all { it in 'a'..'z' } && s.startsWith(" ", end) && end + 1 < s.length && s[end + 1].isLetter() &&
            !s.regionMatches(from - 6, "word", 0, 4, true)) return end
        e.put(from, end, with)
        return end
    }

    private fun errorName(v: String) = v.endsWith("Error") || v.endsWith("Exception") || v.all { it.isUpperCase() || it == '_' || it.isDigit() }

    // ------------------------------------------------------------------ people

    private val signIn = Regex("""(://)[^/\s@"'<>?#]{1,200}@""")
    private val email = Regex("""[\p{L}\p{N}._+'-]{1,64}(?:@|%40)(?:[\p{L}\p{N}-]{1,63}\.){1,8}[\p{L}]{2,24}""")
    private val handle = Regex("""((?:/|\bat |\bto |\bby )@)[\p{L}\p{N}._-]{2,60}""")
    private val phone = Regex("""(?<![\w+.])\+\d{1,3}(?:[ .-]?\(?\d{1,5}\)?){2,6}(?!\w)""")
    private val accountTag = Regex("""(?i)(\baccount )(?:\+?\d[\d ().-]{5,}\d|[^\s()"]{1,4}…)|(\(account )[^()\n]{1,80}(?=\))""")
    private val copiedTo = Regex("""( copied to ).{1,120}?(?= \(\d+ (?:songs|tracks)\))""")
    private val signedInAs = Regex("""(?i)\b((?:signed|logged) in as )(?!\[)[^\s,;()]+(?: \p{Lu}[^\s,;()]*){0,2}""")
    private val device = Regex("""(?i)(\bdevice (?:named )?)(\\?["'“])[^"”\n]{1,80}?(\\?["'”])""")
    private val topic = Regex("""(?i)(\btopic )(?!(?:is|not|and|or|name|already|reserved|was|has|for|in|on|id)\b)["']?[\w-]{3,64}["']?""")
    private val chat = Regex("""(?i)(\bchat(?: id)?:? )-?\d{5,}|(?<![\w-])-100\d{8,}""")
    private val matrixId = Regex("""[@!#][\w.=/+-]{1,80}:(?=[\w-]+\.[\w.-]+)""")
    private val jsonInput = Regex("""(?i)(json input:).*?(?= @ [\w.$]+:\d+| \| caused by |$)""")
    private val nearData = Regex("""(?i)( near )["'].*?(?= @ [\w.$]+:\d+| \| caused by |$)""")
    /** "user mario.rossi", "User Giulia Bianchi (7c9e…)": a quoted name, a word with a sign or a digit in it, or words with a capital. */
    private val userWord = Regex("""(\b[Uu]ser(?:name)? )(?:(["'“])[^"'”\n]{1,80}["'”]|(?=[\w.@+-]*[\d._@+-][\w@])[\w.@+-]+|(?!(?:$USER_WORDS)\b)\p{Lu}[\p{L}'’.-]*(?: \p{Lu}[\p{L}'’.-]*){0,2})(?: \([\w-]{6,}\))?""")
    private val userGone = Regex("""(\b[Uu]ser )(?!\[)([^\s"']{2,60})(?= (?:not found|does not exist|doesn't exist|is not|has no|was not|cannot|is private|is disabled|unknown)\b)""")
    private const val USER_WORDS = "Agent|Not|Is|Id|ID|Name|Data|Has|Does|Token|Error|Unauthorized|Account|Profile|Must|Cannot|Could|Rate|Access|Authentication|Info|Limit|Service|API|Library|Playlist|Playlists|Session"
    private val USER_PLAIN = setOf("agent", "account", "id", "name", "token", "data", "session", "that", "it", "this", "playlist", "library", "profile", "key", "who", "itself")

    /** The other device a server names, and who let a client in. */
    private val otherSide = Regex("""(?i)((?:\breserved|\ballowed) by )(?!\[|the |another )[^:\n]{1,80}?(?=:|\.? *$| \()""")
    private val refusedTo = Regex("""(?i)(\b(?:log|sign)[ -]?in (?:failed|refused|error) (?:for|of) )(?!\[)["']?[^\s"',;:]+["']?""")

    private fun people(s0: String, low: String): String {
        var s = s0
        if ("served by " in low || "allowed by " in low) s = otherSide.replace(s) { m -> m.groupValues[1] + USER }
        if ("in failed " in low || "in refused " in low || "in error " in low) s = refusedTo.replace(s) { m -> m.groupValues[1] + USER }
        if ("account " in low) s = accountTag.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + USER }
        if (" copied to " in low) s = copiedTo.replace(s) { m -> m.groupValues[1] + USER }
        if (" in as " in low) s = signedInAs.replace(s) { m -> m.groupValues[1] + USER }
        if ("device" in low) s = device.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + "[name]" + m.groupValues[3] }
        if ("topic " in low) s = topic.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if ("chat" in low || "-100" in low) s = chat.replace(s) { m -> m.groupValues[1] + HIDDEN }
        if ("matrix" in low || '@' in s && ':' in s) s = matrixId.replace(s, "$USER:")
        if ("user" in low) {
            s = userWord.replace(s) { m -> m.groupValues[1] + USER }
            s = userGone.replace(s) { m -> if (m.groupValues[2].lowercase() in USER_PLAIN) m.value else m.groupValues[1] + USER }
        }
        if ("/user" in low || "/profile/" in low || "/people/" in low || "soundcloud.com/" in low || "/s/playlist/" in low) s = personPath.replace(s) { m ->
            val name = m.groupValues[2]
            // "/data/user/0/<package>" is Android's own folder.
            if (name.length <= 2 && name.all { it.isDigit() } || name.lowercase() in PATH_WORDS || name.startsWith("[")) m.value else m.groupValues[1] + USER
        }
        return s
    }

    /** The person in a service's address: /users/<id>, last.fm/user/<name>, soundcloud.com/<name>/sets. */
    private val personPath = Regex("""((?:(?<![\w\]])|(?<=[\w\]]))/(?:users?|profile|people|s/playlist)/|\bsoundcloud\.com/)([^/\s"'<>?&#,;)]+)""", RegexOption.IGNORE_CASE)
    private val PATH_WORDS = setOf("me", "playlists", "playlist", "library", "libraries", "favorites", "favourites", "favorite", "loved", "tracks", "albums", "artists", "likes", "liked",
        "public", "authenticatebyname", "views", "token", "settings", "info", "items", "history", "get", "login", "search", "discover", "charts", "oauth", "player", "subscriptions",
        "stream", "you", "connect", "collection", "subscription", "account", "profile", "current", "self", "data", "follow", "following", "listens", "songs")

    // ------------------------------------------------------------------ folders

    private val pathRoot = Regex("""content://[\w.]+/|/storage/(?:emulated/\d+|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}|self/primary)|/sdcard\b|/run/media/|/media/|/mnt/|/Volumes/|/volume\d+/|/(?:home|Users|users)/|(?<![A-Za-z0-9])[A-Za-z]:(?=\\|/[^/])|(?<![\\:\w])(?:\\){2,4}(?=[\w.-]+\\)""")

    /** The user's name in a home folder, all [own] takes out of a path. */
    private val homeUser = Regex("""(?i)(/home/|/Users/|\b[A-Z]:(?:\\){1,2}Users(?:\\){1,2}|\b[A-Z]:/Users/)([^/\\\s"'<>:]+)""")

    /** Folder names every device has, or a program makes: they help, and say nothing of anybody. */
    private val FOLDERS = ("music musik musica música musique muzyka download downloads documents documenti dokumente documentos desktop pictures movies videos podcasts audiobooks " +
        "library appdata local locallow roaming program files (x86) programdata trackhop songport android data media obb cache temp tmp logs config playlists playlist " +
        "users public onedrive dropbox icloud drive mobile clone hero songs beatsaber customlevels osu! itunes navidrome jellyfin plex server applications application support " +
        "containers volumes var lib docker share usr local opt etc items lyrics covers backup backups exports").split(' ').toSet() + "program files" + "program files (x86)" + "clone hero" + "application support" + "mobile documents"

    private val FILE_END = Regex("""\.[A-Za-z0-9]{2,12}(?=$|[\s"',;:)\]])""")
    private val PLAIN_FILE = Regex("""[a-z0-9._-]{1,40}""")
    private val LAST_FOLDER = Regex("""^[^\s"']+(?: (?:\p{Lu}|\d|- |& )[^\s"',;:]*)*""")
    private val PATH_STOP = Regex("""["<>|\n\t*?]| -> | \(|[;,] |:(?=[\s/]|$)|'(?=[\s,;:)]|$)""")

    /** Folder paths: where they start and the file's kind stay; the user's, the disk's and the folders' own names do not. */
    private fun paths(s: String, low: String): String {
        val e = Edit(s)
        var at = 0
        while (at < s.length) {
            val m = pathRoot.find(s, at) ?: break
            val root = m.value
            var i = m.range.last + 1
            if (root.startsWith("content://")) {
                while (i < s.length && !s[i].isWhitespace() && s[i] !in "\"'<>") i++
                e.put(m.range.last + 1, i, "[path]"); at = i; continue
            }
            // An address of a service's API ("/v1/users/<id>/playlists"): only the person, already out.
            if (root == "/users/") { at = i; continue }
            val stop = PATH_STOP.find(s, i)?.range?.first ?: s.length
            // How many of the first folders are a person's or a disk's: /home/<user>, /media/<user>/<disk>, \\<host>\<share>.
            val first: List<String> = when {
                root.startsWith("/home") || root.startsWith("/Users") -> listOf(USER)
                root.endsWith("media/") -> listOf(USER, "[disk]")
                root == "/Volumes/" -> listOf("[disk]")
                root.startsWith("\\\\") -> listOf(HOST)
                else -> emptyList()
            }
            if (root.startsWith("/storage/") && '-' in root) e.put(m.range.first, i, "/storage/[disk]")
            val drive = root.length == 2 && root[1] == ':'
            val back = drive && i < s.length && s[i] == '\\' || root.startsWith("\\\\")
            // At Users\ of a drive the next folder is a person's.
            var person = false
            var n = 0
            fun sep(p: Int) = p < stop && (if (back) s[p] == '\\' else s[p] == '/')
            while (sep(i)) i++
            while (i < stop) {
                var end = i
                while (end < stop && !sep(end) && end - i < 120) end++
                var last = end >= stop
                var seg = s.substring(i, end)
                if (!last && seg.endsWith(" ")) { end = i + seg.substringBefore(' ').length; seg = s.substring(i, end); last = true }
                var file = false
                if (last || seg.length != end - i) {
                    val dot = FILE_END.find(seg)
                    seg = if (dot != null) seg.substring(0, dot.range.last + 1).also { file = true } else LAST_FOLDER.find(seg)?.value ?: ""
                    end = i + seg.length
                }
                if (seg.isEmpty()) break
                val with = when {
                    seg.startsWith("[") -> null
                    person -> USER
                    n < first.size -> first[n]
                    file -> if (PLAIN_FILE.matches(seg)) null else "[file]" + seg.substring(seg.lastIndexOf('.'))
                    seg.lowercase() in FOLDERS || seg.startsWith("com.") -> null
                    else -> "[folder]"
                }
                if (with != null) e.put(i, end, with)
                person = drive && n == 0 && seg.equals("Users", true)
                n++
                i = end
                if (!sep(i)) break
                while (sep(i)) i++
            }
            at = maxOf(i, m.range.last + 1)
        }
        return musicFile.replace(e.text()) { m ->
            val parts = m.value.split('/')
            parts.mapIndexed { k, p ->
                when {
                    p.isEmpty() || p.startsWith("[") || k < parts.size - 1 && p.lowercase() in FOLDERS -> p
                    k < parts.size - 1 -> "[folder]"
                    parts.size <= 2 || PLAIN_FILE.matches(p) -> p
                    else -> "[file]" + p.substring(p.lastIndexOf('.'))
                }
            }.joinToString("/")
        }
    }

    /** A music or playlist file in any other folder ("/music/…", "~/…"), but the server's own (/data) and an address's path. */
    private val musicFile = Regex("""(?<![\w:/.\])}%\\-])/(?!(?:data|config|app|apex|system|vendor|proc|sys|rest|api|storage|home|Users|Volumes|media|mnt|v\d)\b)[^/\s"'<>:|?&=][^"'<>|\n?&=:]{0,200}?\.(?:m3u8?|xspf|pls|csv|jspf|wpl|zpl|mp3|flac|m4a|aac|ogg|opus|wav|wma|aiff?|lrc)\b""")

    // ------------------------------------------------------------------ hosts and IP addresses

    private val certName = Regex("""\b((?:CN|OU?|ST|L|EMAILADDRESS)=)(\[\w+]|(?:(?! {2}|,|\+|]|subjectAlt|DN:)[^\n"])+)""")
    private val altNames = Regex("""(?i)(subjectAltNames: ?\[)([^\]\n]*(?:\[(?:host|server)][^\]\n]*)*)]""")
    private val pin = Regex("""(?i)\b(sha(?:1|256)/)[A-Za-z0-9+/=]{20,}""")

    /** IPv6 addresses: runs of hex digits and ":" that read as one (a time, "09:00:03", does not). */
    private fun ipv6(s: String): String {
        var e: Edit? = null
        var i = s.indexOf(':')
        while (i in 0 until s.length) {
            var a = i
            while (a > 0 && hex(s[a - 1])) a--
            var b = i
            while (b < s.length && (hex(s[b]) || s[b] == ':' || s[b] == '.')) b++
            while (b > i + 1 && (s[b - 1] == '.' || s[b - 1] == ':' && s[b - 2] != ':')) b--
            val run = s.substring(a, b)
            val colons = run.count { it == ':' }
            val free = (a == 0 || !s[a - 1].isLetterOrDigit() || escapeEnds(s, a)) && (b >= s.length || !s[b].isLetterOrDigit())
            if (free && run.length > 2 && (colons in 7..8 && "::" !in run && run.split(':').all { it.length in 1..5 } ||
                    colons >= 2 && run.indexOf("::") >= 0 && run.indexOf("::") == run.lastIndexOf("::") && run.any { hex(it) } && run.split(':').all { it.length <= 5 || '.' in it }) ||
                free && colons == 5 && run.split(':').all { it.length == 2 }) {
                if (b < s.length && s[b] == '%') { b++; while (b < s.length && nameChar(s[b])) b++ }
                (e ?: Edit(s).also { e = it }).put(a, b, HOST)
            }
            i = s.indexOf(':', maxOf(b, i + 1))
        }
        return e?.text() ?: s
    }

    /** Last labels that make a dotted word a host: countries, common endings, home networks. */
    private val TLDS: Set<String> = ("ac ad ae af ag ai al am ao aq ar as at au aw ax az ba bb bd be bf bg bh bi bj bm bn bo br bs bt bw by bz ca cc cd cf cg ch ci ck cl cm cn co cr cu cv cw cx cy cz " +
        "de dj dk dm do dz ec ee eg er es et eu fi fj fk fm fo fr ga gb gd ge gf gg gh gi gl gm gn gp gq gr gs gt gu gw gy hk hm hn hr ht hu id ie il im in io iq ir is it je jm jo jp " +
        "ke kg kh ki km kn kp kr kw ky kz la lb lc li lk lr ls lt lu lv ly ma mc md me mg mh mk ml mm mn mo mp mq mr ms mt mu mv mw mx my mz na nc ne nf ng ni nl no np nr nu nz om " +
        "pa pe pf pg ph pk pl pm pn pr ps pt pw py qa re ro rs ru rw sa sb sc sd se sg sh si sk sl sm sn so sr ss st su sv sx sy sz tc td tf tg th tj tk tl tm tn to tr tt tv tw tz " +
        "ua ug uk us uy uz va vc ve vg vi vn vu wf ws ye yt za zm zw " +
        "com org net edu gov mil int info biz name pro mobi app dev xyz online site website cloud space tech store shop blog live life world club fun link page digital network systems " +
        "host hosting server email media social family house home studio audio band agency company group team zone one top win vip icu click ninja rocks wtf lol party events works email run codes " +
        "local lan localdomain internal intranet private corp box arpa direct example test invalid localhost onion").split(' ').toSet()
    private val LOCAL_ENDS = setOf("local", "lan", "home", "internal", "localdomain", "arpa", "box", "intranet", "private", "corp", "direct")

    /** Endings that are also those of files: a name of two words with one of them is a file. */
    private val FILE_LIKE = setOf("sh", "py", "md", "rs", "so", "ps", "zip", "mov", "app", "link", "store", "page")

    /** First words of package names and code: "com.google.android.youtube", "java.net", "track.id" are no hosts. */
    private val CODE = ("com org net io java javax kotlin kotlinx android androidx dalvik okhttp okhttp3 okio sun jdk libcore retrofit2 de it dev me app " +
        "track tracks playlist playlists item items user users data album artist owner error response result this file files song songs meta window document event node " +
        "json http https config settings system lib libart plugin").split(' ').toSet()

    /** Programs whose version, of four numbers, follows a "/" or a space. */
    private val VERSIONED = setOf("chrome", "chromium", "safari", "version", "edg", "opr", "firefox", "mozilla", "applewebkit", "headlesschrome", "webview", "java", "android",
        "v", "release", "build", "versionname", "update", "trackhop", "bridge", "emby", "jellyfin", "plex", "navidrome", "lyrion", "kodi", "windows", "client", "app", "kernel", "linux")

    /** Before a word that is a host whatever it looks like. */
    private val HOST_BEFORE = listOf("resolve host \"", "resolve host ", "connect to ", "connecting to ", "hostname ", "host \"", "unknownhostexception: ", "getaddrinfo ", "lookup ", "host: ", "connection to ")

    private val NO_HOST_SCHEMES = setOf("content", "file", "spotify", "songport", "trackhop", "about", "blob", "data", "intent", "market", "app", "resource", "chrome-extension")

    private fun dottedHost(word: String): Boolean {
        val w = word.trimEnd('.')
        val dot = w.lastIndexOf('.')
        return dot > 0 && w.substring(dot + 1).lowercase() in TLDS
    }

    /** Every host that is not a service's, and every IPv4 address: read word by word, so a package, a file or a version is not taken for one. */
    private fun hosts(s: String, publicHosts: Boolean): String {
        val e = Edit(s)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && hex(s[i + 1]) && hex(s[i + 2])) { i += 3; continue }
            if (!c.isLetterOrDigit()) { i++; continue }
            var end = i
            while (end < s.length && (nameChar(s[end]) || s[end] == '.')) end++
            var stop = end
            while (stop > i && !s[stop - 1].isLetterOrDigit()) stop--
            val word = s.substring(i, stop)
            val with = hostAs(s, i, stop, word, publicHosts)
            if (with != null) {
                val after = if (with == SERVER) portEnd(s, stop) else stop
                val from = if (with == SERVER) WEB.firstOrNull { i - it.length >= e.done && s.regionMatches(i - it.length, it, 0, it.length, true) }?.let { i - it.length } ?: i else i
                e.put(from, after, with)
                i = maxOf(after, end)
            } else i = end
        }
        return e.text()
    }

    private fun hostAs(s: String, at: Int, end: Int, word: String, publicHosts: Boolean): String? {
        val scheme = schemeBefore(s, at)
        val next = if (end < s.length) s[end] else ' '
        val prev = if (at > 0) s[at - 1] else ' '
        val dots = word.count { it == '.' }
        if (dots == 3 && word.all { it.isDigit() || it == '.' }) return ipv4(s, at, word, scheme != null)
        if (scheme != null) return if (scheme in NO_HOST_SCHEMES || ServiceHosts.known(word) || publicHosts && dots > 0 && !local(word)) null else kind(word)
        if (dots == 0) {
            if (word.length > 63 || !hostContext(s, at)) return null
            val quoted = prev == '"' && next == '"'
            val address = next == '/' && end + 1 < s.length && (s[end + 1].isDigit() || s[end + 1] == '[') || next == ':' && end + 1 < s.length && s[end + 1].isDigit()
            val alone = !word.equals("the", true) && (s.startsWith(" not verified", end) || s.regionMatches(at - 22, "UnknownHostException: ", 0, 22, true))
            return if (quoted || address || alone) SERVER else null
        }
        if (prev == '$' || prev == '(' && next == ':' && word.endsWith(".kt") || next == '(' || prev == '_' || '_' in word && !hostContext(s, at)) return null
        if (ServiceHosts.known(word)) return null
        val last = word.substringAfterLast('.')
        val first = word.substringBefore('.')
        if (hostContext(s, at) && last.any { it.isLetter() } && word[0].isLetterOrDigit() && !word.startsWith("java.")) return if (publicHosts && !local(word)) null else kind(word)
        // Followed by its address: "nas.casa/93.41.12.7".
        val withIp = next == '/' && end + 1 < s.length && (s[end + 1].isDigit() || s[end + 1] == '[')
        val withPort = portEnd(s, end) - end >= 4
        val lower = word.none { it in 'A'..'Z' } || word.none { it in 'a'..'z' }
        if (last.lowercase() !in TLDS) return if (lower && first.length >= 3 && last.length >= 3 && last.all { it.isLetter() } && (withIp && s[end + 1].isDigit() && ipAt(s, end + 1) || portEnd(s, end) - end >= 5)) kind(word) else null
        if (first.lowercase() in CODE && !withPort) return null
        if (!lower && last.any { it in 'A'..'Z' }) return null
        if (dots == 1 && last.lowercase() in FILE_LIKE && !withPort && !withIp) return null
        // "will.i.am", "t.a.t.u.": initials, not a host.
        if (word.split('.').dropLast(1).any { it.isEmpty() } || dots >= 2 && word.split('.').drop(1).dropLast(1).all { it.length == 1 }) return null
        if (publicHosts && !local(word)) return null
        return kind(word)
    }

    private fun local(host: String) = host.substringAfterLast('.').lowercase() in LOCAL_ENDS || SHARED_SUFFIXES.any { host.endsWith(".$it", true) && !it.startsWith("example") && '.' in it && it.length > 6 }
    private fun kind(host: String) = if ('.' !in host || host.substringAfterLast('.').lowercase() in LOCAL_ENDS) SERVER else HOST

    private fun ipAt(s: String, at: Int): Boolean {
        var i = at; var dots = 0
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) { if (s[i] == '.') dots++; i++ }
        return dots >= 3
    }

    /** The scheme of the address whose host starts at [at] ("https", also with "/" escaped), or null. */
    private fun schemeBefore(s: String, at: Int): String? {
        val sign = when {
            s.startsWith("://", at - 3) && at >= 3 -> at - 3
            at >= 5 && s.startsWith(":\\/\\/", at - 5) -> at - 5
            at >= 9 && s.regionMatches(at - 9, "%3A%2F%2F", 0, 9, true) -> at - 9
            // After a sign-in already hidden: "https://[hidden]@host".
            at >= HIDDEN.length + 4 && s.startsWith("://$HIDDEN@", at - HIDDEN.length - 4) -> at - HIDDEN.length - 4
            else -> return null
        }
        var i = sign
        while (i > 0 && (nameChar(s[i - 1]) || s[i - 1] == '+')) i--
        return s.substring(i, sign).lowercase()
    }

    private fun hostContext(s: String, at: Int): Boolean = HOST_BEFORE.any { at >= it.length && s.regionMatches(at - it.length, it, 0, it.length, true) }

    private fun ipv4(s: String, at: Int, word: String, scheme: Boolean): String? {
        val p = word.split('.').map { it.toIntOrNull() ?: return null }
        if (p.any { it > 255 } || word.split('.').any { it.length > 3 }) return null
        val home = p[0] == 10 || p[0] == 127 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31
        if (!scheme && at >= 2 && portEnd(s, at + word.length) == at + word.length) {
            // "Chrome/128.0.0.0", "Java 17.0.8.1", "version":"4.8.0.80": a version.
            val before = s.substring(maxOf(0, at - 24), at)
            val name = before.trimEnd('/', ' ', '"', ':', '=', '(').takeLastWhile { it.isLetter() }.lowercase()
            if (name.isNotEmpty() && name in VERSIONED && (!home || "version" in name || before.endsWith("/")) || name.endsWith("version")) return null
        }
        return if (home) SERVER else HOST
    }

    // ------------------------------------------------------------------ secrets by shape

    /** Words before an id of a song, an album or a playlist: it is public, and says which one a line is about. */
    private val PUBLIC_WORDS = setOf("track", "tracks", "playlist", "playlists", "album", "albums", "artist", "artists", "song", "songs", "video", "videos", "list", "listid", "playlistid",
        "videoid", "browseid", "trackid", "albumid", "artistid", "ids", "uris", "recording", "recordings", "release", "releases", "isrc", "item", "items", "itemids", "ratingkey", "episode", "show", "mbid", "sha256", "digest", "commit")

    private fun shapes(s: String, tag: String): String {
        if (s.length < 20) return s
        val e = Edit(s)
        val link = tag == "link"
        var i = 0
        var kept = -1 // where the last public id ended: "ids=a,b,c"
        while (i < s.length) {
            if (s[i] == '%' && i + 2 < s.length && hex(s[i + 1]) && hex(s[i + 2])) { i += 3; continue }
            if (!token(s[i])) { i++; continue }
            var end = i
            while (end < s.length && token(s[end])) end++
            if (end - i >= 20 && (secretShape(s, i, end) || link && (i until end).any { s[it].isDigit() })) {
                val public = !link && (publicId(s, i, end) || kept >= 0 && i - kept == 1 && s[kept] == ',') || s.startsWith("37i9dQZ", i)
                if (public) kept = end else e.put(i, end, if (link) "[id]" else HIDDEN)
            }
            i = end
        }
        return e.text()
    }

    private fun token(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_'

    private fun secretShape(s: String, from: Int, to: Int): Boolean {
        if (from >= 2 && s.startsWith("0x", from - 2) || from >= 3 && s.startsWith("pc ", from - 3)) return false
        if (to - from == 36 && uuid(s, from)) return true
        // Long parts of one kind of character: a word, a class, a number. "the-quick-brown-fox-2024" is a name, "xYz1AbC2dEf3" is not.
        if (to - from >= 24 && (from until to).all { hex(s[it]) } && (from until to).any { s[it].isDigit() } && (from until to).any { !s[it].isDigit() }) return true
        var a = from
        var long = false
        while (a < to) {
            var b = a
            while (b < to && s[b] != '-' && s[b] != '_') b++
            if (b - a >= 10 && random(s.substring(a, b))) long = true
            a = b + 1
        }
        return long
    }

    private fun uuid(s: String, at: Int): Boolean {
        for (k in 0 until 36) { val c = s[at + k]; if (k == 8 || k == 13 || k == 18 || k == 23) { if (c != '-') return false } else if (!hex(c)) return false }
        return true
    }

    /** [t] changes kind of character (word, capitals, digits) too often to be words: a key, a token, an id. */
    internal fun random(t: String): Boolean {
        if (t.length < 10 || t.all { it.isDigit() }) return false
        var runs = 0
        var last = 0
        for ((k, c) in t.withIndex()) {
            val kind = if (c in '0'..'9') 1 else if (c in 'A'..'Z') 2 else 3
            // A capital and the small letters after it are one word.
            if (kind != last && !(kind == 3 && last == 2 && (k < 2 || t[k - 2] !in 'A'..'Z'))) runs++
            last = kind
        }
        return runs * 3.4 > t.length && t.any { it.isDigit() } || runs * 3 > t.length && t.length >= 16
    }

    private fun publicId(s: String, from: Int, to: Int): Boolean {
        val len = to - from
        // YouTube's playlists: PL…, albums OLAK5uy_…, mixes RD…; Spotify's own lists.
        if (s.startsWith("PL", from) && len in 18..42 || s.startsWith("VLPL", from) || s.startsWith("OLAK5uy_", from) || s.startsWith("RD", from) && len >= 24 && s.startsWith("CLAK", from + 2)) return true
        var a = from
        while (a > 0 && s[a - 1] in " :/=\"'(.\\") a--
        // Apple Music: "pl.<id>", "pl.u-<id>".
        if (a == from - 1 && s[a] == '.' && (s.startsWith("pl.", a - 2) || s.startsWith("p.", a - 1) || s.startsWith("i.", a - 1))) return true
        var b = a
        while (b > 0 && nameChar(s[b - 1]) && a - b < 20) b--
        val word = s.substring(b, a).lowercase()
        if (word in PUBLIC_WORDS) return true
        if (word == "id" && len == 22) return true
        // MusicBrainz' ids are public.
        return len == 36 && (word == "for" || word == "id") && s.lastIndexOf("MusicBrainz", from) >= 0
    }
}
