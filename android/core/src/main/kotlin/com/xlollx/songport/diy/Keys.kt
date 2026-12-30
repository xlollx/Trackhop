package com.xlollx.songport.diy

/**
 * What in an address or a body is a key of the user's session, or may be one: by the name the site gives it, or by its look. No recipe carries
 * one, so a list that is asked for with one is not kept ([NotFound.KEY]). What is this user's and no secret, a number or a name, is told apart ([Recipe.local]).
 */
internal object Keys {
    fun isKey(name: String, value: String): Boolean = plain(name) !in EVERYBODYS && (value.length >= 8 && isNamed(name) || isRandom(value))

    /** Whether [name] says that what it holds is one. */
    fun isNamed(name: String): Boolean = plain(name).let { n -> n in NAMES || ENDS.any { n.endsWith(it) } }

    private fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /** Long, and neither words nor a number: its kinds of letters and its figures change too often for either. */
    fun isRandom(v: String): Boolean {
        if (v.length < LONG || !v.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_.~+/=:%" }) return false
        var figures = 0; var changes = 0; var signs = 0
        for (i in v.indices) {
            val k = kind(v[i])
            if (k == 0) { signs++; continue }
            if (i == 0) continue
            val before = kind(v[i - 1])
            if (before == 0 || before == k) continue
            changes++
            if (k == 3 || before == 3) figures++
        }
        return figures >= 3 || changes * 100 > (v.length - signs) * 45
    }

    private fun kind(c: Char) = when (c) { in 'a'..'z' -> 1; in 'A'..'Z' -> 2; in '0'..'9' -> 3; else -> 0 }

    private const val LONG = 20
    /** The app's or the question's, the same for everybody. */
    private val EVERYBODYS = setOf("clientid", "appid", "applicationid", "sha256hash", "docid", "queryid", "queryhash")
    private val NAMES = setOf("key", "auth", "authorization", "sid", "sess", "session", "sessionid", "jwt", "sig", "sign", "hmac", "pass", "pwd", "ticket", "credential", "credentials", "bearer", "cookie", "nonce")
    private val ENDS = listOf("token", "secret", "session", "sessionid", "sessid", "signature", "password", "passwd", "apikey", "authkey", "accesskey", "userkey", "csrf", "xsrf", "authcode")
}
