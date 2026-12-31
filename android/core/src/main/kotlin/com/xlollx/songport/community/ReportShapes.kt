package com.xlollx.songport.community

import com.xlollx.songport.data.Redact
import com.xlollx.songport.net.ServiceHosts
import com.xlollx.songport.providers.Providers
import java.util.Locale

/**
 * What a report takes out of a line beside what every log of Trackhop loses ([com.xlollx.songport.data.Redact]): a report
 * is sent, so here a doubt is hidden, even if a developer would have read it. Shapes only, each found by the reviews of
 * December 2026; the values Trackhop knows are out before ([ReportText]).
 */
internal object ReportShapes {
    const val PLAYLIST_ID = "[a playlist id]"

    // ------------------------------------------------------------------ playlists

    /** What follows "playlist", "list=", "/playlist/": an id. */
    private val LIST_ID = Regex("""(?i)(\b(?:playlists?|list)(?:[ _-]?ids?)?(?:["'\s:=/(\[\\]|%3A|%2F|%3D|%22){1,6})((?:pl\.)?[\w-]{16,})""")
    /** YouTube's playlists and Apple Music's shared ones, wherever they are. */
    private val OPEN_ID = Regex("""(?<![\w-])(?:(?:VL|RDAMPL)?PL(?=[\w-]*[a-z])(?=[\w-]*\d)[\w-]{14,42}|pl\.u-\w{8,})(?![\w-])""")
    /** Lists the services themselves publish: Spotify's, YouTube's albums, charts and mixes, Apple Music's. */
    private val PUBLISHED = Regex("""(?i)^(?:37i9dQZ|OLAK5uy_|RDCLAK|RDAMVM|pl\.(?!u-))""")

    /** [s] without the ids of playlists that may be a person's: an unlisted one opens with its id alone. */
    fun playlists(s: String): String = OPEN_ID.replace(LIST_ID.replace(s) { m ->
        val id = m.groupValues[2]
        // "playlist something-with-a-long-name": words, not an id.
        if (PUBLISHED.containsMatchIn(id) || id.none { it.isDigit() } && (id.none { it.isUpperCase() } || id.none { it.isLowerCase() })) m.value else m.groupValues[1] + PLAYLIST_ID
    }, PLAYLIST_ID)

    // ------------------------------------------------------------------ a line

    /** [line], of which the first [start] characters are the log's own: its time and its [area]. */
    fun clean(line: String, start: Int, area: String?): String = line.substring(0, start) + homes(people(secrets(line.substring(start))), area)

    // ------------------------------------------------------------------ secrets without a name Redact knows, or cut short

    private val NAMED = Regex("""(?i)\b((?:sp_dc|sp_key|(?:__secure-[13]p)?(?:api|a)?sapisid|__secure-[13]psid(?:ts|cc)?|login_info|visitor_info1_live|visitordata|at-main|x-main|x-amzn-csrf|csrf-(?:rnd|ts|token)|x-goog-pageid)["']?[ :=]+["']?)(?=[^\s;,"']*\d)(?!\[)[^\s;,"']{4,}""")
    private val BEARER = Regex("""(?i)\b(bearer )(?=\S*[\dA-Z])(?!\[)[\w.~+/=-]{6,}""")
    private val JWT_PIECE = Regex("""(?<![\w-])eyJ[\w-]{8,}""")
    private val AWS_KEY = Regex("""(?<![\w-])A[KS]IA[0-9A-Z]{12,}(?![\w-])""")
    /** Base64 to its last sign. */
    private val PADDED = Regex("""(?<![\w+/=-])[\w+/-]{12,}={1,2}(?![\w="'\[])""")
    /** Pieces that are no words, held together by the signs Redact stops at. */
    private val PIECES = Regex("""(?<![\w%-])[A-Za-z0-9_-]{8,}(?:(?:[.+/]|%2[BbFf])[A-Za-z0-9_-]{8,})+(?:=|%3[Dd]){0,2}(?![\w-])""")
    private val SEPARATOR = Regex("""[.+/]|%2[BbFf]""")
    /** Between a word and the 20 characters Redact asks for. */
    private val SHORT = Regex("""(?<![\w-])[A-Za-z0-9]{16,19}(?![\w-])""")
    private val PASSWORD = Regex("""(?i)\b((?:pass(?:word|phrase|wd)?|pwd|psw)(?:[:=] ?| ))(?=[^\s;]*\d)(?!\[)[^\s;"']{4,}""")
    private val QUOTED_PASSWORD = Regex("""(?i)\b((?:pass(?:word|phrase|wd)?|pwd|psw)[:=]? ?["'“])[^"'”\n]{3,80}(?=["'”])""")

    private const val HIDDEN = "[hidden]"

    private fun mixed(s: String) = s.any { it.isUpperCase() } && s.any { it.isLowerCase() } && s.any { it.isDigit() }

    private fun secrets(s: String): String {
        var t = BEARER.replace(NAMED.replace(s) { it.groupValues[1] + HIDDEN }) { it.groupValues[1] + HIDDEN }
        t = AWS_KEY.replace(JWT_PIECE.replace(t, HIDDEN), HIDDEN)
        t = PADDED.replace(t) { if (mixed(it.value)) HIDDEN else it.value }
        t = PIECES.replace(t) { m -> if (m.value.trimEnd('=').removeSuffix("%3D").split(SEPARATOR).all(Redact::random)) HIDDEN else m.value }
        t = SHORT.replace(t) { m -> if (m.value.count { it.isDigit() } > 2 && Redact.random(m.value)) HIDDEN else m.value }
        return QUOTED_PASSWORD.replace(PASSWORD.replace(t) { it.groupValues[1] + HIDDEN }) { it.groupValues[1] + HIDDEN }
    }

    // ------------------------------------------------------------------ people

    private val USER_URI = Regex("""(?i)((?::|%3A)user(?::|%3A))(?!\[)[^:%\s"'<>,;)]+""")
    private val USER_SAID = Regex("""(?i)\b(user(?:name)?: ["']?)(?!\[|(?:none|null|no|not|unknown|agent)\b)[^\s"',;)]{3,}""")
    /** An id, after the word that says whose. */
    private val PERSON_ID = Regex("""(?i)\b((?:owner|customer|gaia|page|profile|member|directed|creator|curator|device[ _-]?id)(?:[ _-]?id)?["']?[ :=]+["']?)(?=[\w.-]*\d)[\w.-]{7,}""")
    private val AMAZON_ID = Regex("""\bamzn1\.account\.\w+""")
    private val PERMALINK = Regex("""(?i)\b(permalink["']?[ :=]+["']?)(?!\[)[\w-]{3,}""")
    /** The rest of a name whose first word was the account's: "Customer [user] Rossi". */
    private val SURNAME = Regex("""\[user] (\p{Lu}\p{Ll}[\p{L}'’-]*)(?![\w.:])""")
    private val NETWORK = Regex("""(?i)\b((?:wi-?fi|ssid)(?: network)?:? ["“'])[^"”'\n]{1,64}(?=["”'])""")
    private val SSID = Regex("""\b(SSID[ :=]+)(?!\[)(?=\S*[\p{Lu}\d_-])[^\s,;"'“]{2,32}""")

    private fun people(s: String): String {
        var t = USER_SAID.replace(USER_URI.replace(s) { it.groupValues[1] + "[user]" }) { it.groupValues[1] + "[user]" }
        t = PERSON_ID.replace(AMAZON_ID.replace(t, "[id]")) { it.groupValues[1] + "[id]" }
        t = PERMALINK.replace(t) { it.groupValues[1] + "[name]" }
        t = SURNAME.replace(t) { m -> if (ordinary(m.groupValues[1])) m.value else "[user]" }
        return SSID.replace(NETWORK.replace(t) { it.groupValues[1] + "[name]" }) { it.groupValues[1] + "[name]" }
    }

    // ------------------------------------------------------------------ servers at home

    /** The areas a server at home speaks in: there a lone word that "is down" is its name. */
    private val HOME = setOf("navidrome", "subsonic", "jellyfin", "emby", "plex", "lyrion", "koel", "funkwhale", "mopidy", "kodi", "synology", "maloja", "koito", "lidarr", "server", "net", "auth")
    private val THINGS = setOf("wi-fi", "wifi", "vpn", "proxy", "router", "gateway", "ipv4", "ipv6", "cellular", "website")
    /** A word or a name with dots. One class and not a group for each piece: Java reads a repeated group with its stack, and a long line ends it. */
    private const val NAME = """[\p{L}\p{N}](?:[\p{L}\p{N}.-]*[\p{L}\p{N}])?"""
    private const val WORD_START = """(?<![\p{L}\p{N}\[\]./\\@${'$'}_:-])"""
    private val DOWN = Regex("""$WORD_START($NAME)(?=(?::\d{1,5})? (?:(refused|timed out|not trusted|(?:does|did) not answer)|(?:is |was )?(?:down|unreachable|not reachable|not trusted))\b)""")
    private val TOWARDS = Regex("""\b((?:talking to|certificate (?:for|of)|no answer from|reach(?:ing)?|peer) )([\p{L}\p{N}][\p{L}\p{N}-]*\.[\p{L}\p{N}.-]*[\p{L}\p{N}])(?![\p{L}\p{N}(])""")
    /** A dotted name in another alphabet: no program is called so. */
    private val OTHER_SCRIPT = Regex("""$WORD_START$NAME\.[\p{L}&&[^\u0000-\u024F]]{2,}(?![\p{L}\p{N}(])""")
    /** The start of an IPv6 address, cut. */
    private val IPV6_CUT = Regex("""(?<![\w:.])(?=[\d:]*[a-fA-F])[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){3,6}:?(?![\w:])""")
    /** "BridgePlugin.call", "tracks.addAll": code. */
    private val CODE = Regex("""[a-z][A-Z]""")

    /** Hosts Redact cannot tell, for they have no address's form: a saved one is out already. "tracks.list", ordinary words alone, is a call. */
    private fun homes(s: String, area: String?): String {
        fun host(word: String) = '.' in word && word.any { it.isLetter() } && !ServiceHosts.known(word) && !CODE.containsMatchIn(word) && !word.split('.').filter { it.isNotEmpty() }.all(::ordinary)
        var t = DOWN.replace(s) { m ->
            val word = m.groupValues[1]
            // One word: only where servers speak, and never before "refused", which is said of anything.
            val one = '.' !in word && m.groupValues[2].isEmpty() && word.length >= 4 && (area == null || area in HOME) && word.any { it.isLetter() } && !ordinary(word) && word.lowercase(Locale.ROOT) !in THINGS
            if (one || host(word)) "[host]" else m.value
        }
        t = TOWARDS.replace(t) { m -> if (host(m.groupValues[2])) m.groupValues[1] + "[host]" else m.value }
        return IPV6_CUT.replace(OTHER_SCRIPT.replace(t, "[host]"), "[host]")
    }

    /** A word of the log's own sentences or a service's name: neither a person nor a server. */
    private fun ordinary(word: String): Boolean = HiddenNames.ordinary(word) || word.lowercase(Locale.ROOT).let { w ->
        Providers.all().any { p -> p.id.lowercase(Locale.ROOT) == w || w in p.displayName.lowercase(Locale.ROOT).split(' ') }
    }

    // ------------------------------------------------------------------ the plugin app

    /** Not named in a text a store build shows: not in a class's or a package's name either. */
    private val BRIDGE = Regex("""[Yy]tmbridge|YTMBRIDGE|(?i:_bridge)\b|\b(?i:bridge)(?=s?\b)|Bridge(?=[A-Z])|(?<=[a-z])Bridge(?![a-z])""")

    fun noBridge(s: String): String = BRIDGE.replace(s) { m ->
        when {
            m.value.length > 7 -> "addon"
            m.value[0] == '_' -> "_web"
            s.getOrNull(m.range.last + 1)?.isUpperCase() == true || s.getOrNull(m.range.first - 1)?.isLetter() == true -> "AddOn"
            else -> "add-on"
        }
    }
}
