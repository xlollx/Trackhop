package com.xlollx.songport.plugins

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The links a plugin reads (`urlPatterns` in its manifest): `https://<host>/<path>`, where the host
 * is a name or `*.` and a domain (any sub-domain of it), and `*` in the path stands for any run of
 * characters. Never a regular expression: a manifest's text is matched by the plain glob below,
 * so a pattern cannot be slow or match more than it reads.
 *
 * What a pattern may not be ([check]): another scheme, a port, a user, a query or fragment, an IP
 * address, a wildcard anywhere but the leftmost label, a wildcard on a bare suffix (`*.com`,
 * `*.co.uk`), more than [MAX_STARS] wildcards in the path.
 */
object UrlPatterns {
    const val MAX_LENGTH = 200
    const val MAX_STARS = 4

    private val label = Regex("""[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?""")
    private val tld = Regex("""[a-z]{2,63}|xn--[a-z0-9-]{1,59}""")
    private val pathChars = Regex("""/[A-Za-z0-9._~!$&'()*+,;=:@%/-]*""")

    // Second-level labels that registries hand out under a country code (co.uk, com.au...): `*.co.uk` is a whole country.
    private val publicSecondLevel = setOf("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "nic", "mil", "info", "biz", "web", "ltd", "plc", "nom", "sch")

    /** Why [pattern] is refused, or null when it is a valid pattern. */
    fun check(pattern: String): String? {
        if (pattern.length > MAX_LENGTH) return "longer than $MAX_LENGTH characters"
        if (!pattern.startsWith("https://")) return "must start with https://"
        val rest = pattern.removePrefix("https://")
        val slash = rest.indexOf('/')
        if (slash <= 0) return "needs a host and a path (https://host/path)"
        val host = rest.substring(0, slash)
        val path = rest.substring(slash)
        hostProblem(host)?.let { return it }
        if (!pathChars.matches(path)) return "the path has characters a link path cannot have (no query, no fragment)"
        if (path.count { it == '*' } > MAX_STARS) return "more than $MAX_STARS wildcards in the path"
        return null
    }

    private fun hostProblem(host: String): String? {
        if (host.any { it == ':' || it == '@' || it == '[' }) return "no port, user or IP address in the host"
        val wild = host.startsWith("*.")
        val name = if (wild) host.removePrefix("*.") else host
        if ('*' in name) return "a wildcard only as the whole first label (*.example.org)"
        val labels = name.split('.')
        if (labels.size < 2) return "the host needs a domain (example.org)"
        if (labels.any { !label.matches(it) }) return "the host is not a domain name in lower case"
        if (labels.all { l -> l.all { it.isDigit() } } || labels.last().all { it.isDigit() }) return "no IP address in the host"
        if (!tld.matches(labels.last())) return "the host does not end in a domain"
        if (wild && labels.size == 2 && labels[0] in publicSecondLevel && labels[1].length == 2) return "a wildcard over a whole country's domain"
        return null
    }

    /**
     * [link] in the form sent to a plugin: https (an http link is read as https), host in lower case,
     * no user, no fragment, the default port only. Null when it is not such a web link.
     */
    fun normalize(link: String): String? {
        val t = link.trim()
        if (t.length > 2_000 || t.any { it.isWhitespace() || it.isISOControl() }) return null
        val https = when {
            t.startsWith("https://", ignoreCase = true) -> t
            t.startsWith("http://", ignoreCase = true) -> "https://" + t.substring(7)
            else -> return null
        }
        val u = https.toHttpUrlOrNull() ?: return null
        if (u.username.isNotEmpty() || u.password.isNotEmpty() || u.port != 443) return null
        return u.newBuilder().fragment(null).build().toString()
    }

    /** Whether [link] is one of [patterns] (each valid by [check]; invalid ones never match). */
    fun matches(patterns: List<String>, link: String): Boolean {
        val u = normalize(link)?.toHttpUrlOrNull() ?: return false
        return patterns.any { p -> check(p) == null && matchOne(p, u.host, u.encodedPath) }
    }

    private fun matchOne(pattern: String, host: String, path: String): Boolean {
        val rest = pattern.removePrefix("https://")
        val hostPart = rest.substringBefore('/')
        val pathPart = rest.substring(hostPart.length)
        val hostOk = if (hostPart.startsWith("*.")) {
            val domain = hostPart.removePrefix("*.")
            host.endsWith(".$domain") && host.length > domain.length + 1
        } else host == hostPart
        return hostOk && glob(pathPart, path)
    }

    /** `*` matches any run of characters (slashes too); everything else matches itself. Linear, no backtracking blow-up. */
    internal fun glob(pattern: String, text: String): Boolean {
        var p = 0
        var t = 0
        var star = -1
        var mark = 0
        while (t < text.length) {
            when {
                p < pattern.length && pattern[p] != '*' && pattern[p] == text[t] -> { p++; t++ }
                p < pattern.length && pattern[p] == '*' -> { star = p++; mark = t }
                star >= 0 -> { p = star + 1; t = ++mark }
                else -> return false
            }
        }
        while (p < pattern.length && pattern[p] == '*') p++
        return p == pattern.length
    }
}
