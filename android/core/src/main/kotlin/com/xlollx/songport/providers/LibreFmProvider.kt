package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env

/**
 * Libre.fm (https://libre.fm), the free scrobbling service that runs GNU FM: the same Audioscrobbler
 * 2.0 API as Last.fm, at https://libre.fm/2.0/ ([AudioscrobblerProvider]). The loved tracks and the
 * recent tracks of a user are sources (the profile is public: the user name is enough); signed in with
 * the password too, Loved tracks is a target as well (track.love / track.unlove).
 *
 * What differs from Last.fm: no key to ask for (GNU FM takes any 32 character api_key, and no shared
 * secret is checked), so [KEY] is Trackhop's own placeholder and nothing is stored or shipped that
 * could be misused; the session is asked for with `authToken` = md5(user + md5(password)) (the mobile
 * way of the Audioscrobbler spec, which GNU FM answers) and the password never leaves in clear. The
 * period charts (Wrapped) and a month's top tracks are not offered: GNU FM does not serve them.
 */
class LibreFmProvider(slot: String = "") : AudioscrobblerProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "Libre.fm"
    override val base = "https://libre.fm/2.0/"
    override val prefix = "librefm"
    override val brandColor = 0xFF4C9A2A
    override val noteName = "provider_note_librefm"
    override val beta = true
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = true, secretLabelName = "login_password_lastfm",
        hintName = "login_hint_librefm", secretOptional = true,
    )

    override fun apiKey(ctx: Env): String = KEY
    override fun sharedSecret(ctx: Env): String = SECRET
    override fun sessionParams(user: String, password: String) = mapOf("username" to user, "authToken" to authToken(user, password))

    companion object {
        const val SERVICE = "librefm"
        /** Any 32 characters do for GNU FM: this one only says the client is Trackhop. */
        val KEY: String = "trackhop".padEnd(32, '0')
        private const val SECRET = "trackhop-librefm"

        private fun md5(s: String) =
            java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        /** The Audioscrobbler mobile authToken: md5(username + md5(password)). */
        fun authToken(user: String, password: String): String = md5(user + md5(password))
    }
}
