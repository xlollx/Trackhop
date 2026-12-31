package com.xlollx.songport.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.Undo
import androidx.compose.ui.graphics.vector.ImageVector
import com.xlollx.songport.R
import com.xlollx.songport.providers.AlbumsGeneratorProvider
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.BeatSaberProvider
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.KkboxProvider
import com.xlollx.songport.providers.KodiProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.ListenBrainzProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.OAuthProvider
import com.xlollx.songport.providers.OsuProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.TunefindBridgeProvider
import com.xlollx.songport.providers.experimentalNoteRes
import com.xlollx.songport.providers.noteRes

/**
 * What the notice before connecting says ([ConnectDialog]): only what is true of that connector. A
 * server of one's own has no account elsewhere to take a permission back from, a game's connector has
 * neither a server nor an account, and a page shown inside the app is not the browser. Covered by tests.
 */
internal object ConnectNotice {
    enum class Kind {
        /** A sign-in in the browser, or on the service's page shown inside the app: a limited permission comes back. */
        BROWSER, PAGE,
        APPLE,
        /** The service's own web player: its session is kept, no limited permission. */
        WEB,
        /** A server of the user's: its address and sign-in. */
        SERVER,
        /** A public profile, a project's name or a key: said connector by connector. */
        DETAILS,
        /** A token of the user's own on a service without a public API: its own notes say what it is. */
        TOKEN,
    }

    /** A sentence and what goes in its place (%1$s), if anything does. */
    data class Line(val icon: ImageVector, val text: Int, val arg: String? = null)

    fun kind(p: MusicProvider): Kind = when {
        p.unofficial -> Kind.TOKEN
        p is CredentialsProvider -> if (p.loginForm.needsUrl) Kind.SERVER else Kind.DETAILS
        p is OAuthProvider -> if (p.loginInApp) Kind.PAGE else Kind.BROWSER
        p.serviceId == AppleMusicProvider.SERVICE -> Kind.APPLE
        p.routeNoteName in WEB_NOTES || p is TunefindBridgeProvider -> Kind.WEB
        else -> Kind.BROWSER
    }

    /** The sign-in opens in the browser: the button says so. */
    fun opensBrowser(p: MusicProvider): Boolean = kind(p) == Kind.BROWSER

    /** [site]: the host of the page the sign-in is on, where the user chooses it (Amazon's stores). */
    fun lines(p: MusicProvider, site: String? = null): List<Line> {
        val kind = kind(p)
        val host = site ?: p.authDomain ?: p.displayName
        fun where(text: Int, arg: String? = null) = Line(if (kind == Kind.DETAILS) Icons.Filled.Person else Icons.Filled.Public, text, arg)
        return listOfNotNull(
            when (kind) {
                Kind.TOKEN -> where(p.noteRes)
                Kind.BROWSER -> where(R.string.connect_where_oauth, host)
                Kind.PAGE -> where(R.string.connect_where_page, host)
                Kind.APPLE -> where(R.string.connect_where_apple)
                Kind.WEB -> where(R.string.connect_where_web, host)
                Kind.SERVER -> where(if (p is PlexProvider) R.string.connect_where_plex else R.string.connect_where_server)
                Kind.DETAILS -> details(p).let { (text, arg) -> where(text, arg) }
            },
            if (kind == Kind.TOKEN) Line(Icons.Filled.Science, p.experimentalNoteRes) else null,
            // A page inside the app starts signed out, or keeps each account's own sign-in.
            if (p.slot.isNotEmpty() && (kind == Kind.BROWSER || kind == Kind.APPLE)) Line(Icons.Filled.SwitchAccount, R.string.connect_switch_account, p.displayName) else null,
            when (kind) {
                Kind.BROWSER, Kind.PAGE, Kind.APPLE -> Line(Icons.Filled.Lock, R.string.connect_token)
                Kind.WEB -> Line(Icons.Filled.Lock, R.string.connect_session)
                else -> null
            },
            if (p is BeatSaberProvider || p is OsuProvider || p is KodiProvider) Line(Icons.Filled.Folder, R.string.connect_files) else null,
            Line(Icons.Filled.PhoneAndroid, R.string.connect_noserver, if (p is BeatSaberProvider) "ScoreSaber, BeatLeader, BeatSaver" else p.displayName),
            when {
                kind == Kind.TOKEN -> null
                p is KkboxProvider -> Line(Icons.Filled.Undo, R.string.connect_key_stays)
                // The account has a page that takes the permission back, or the sign-in is one that every service lets one take back.
                p.revokeUrl != null || kind == Kind.BROWSER || kind == Kind.PAGE -> Line(Icons.Filled.Undo, R.string.connect_revoke, p.displayName)
                else -> Line(Icons.Filled.Undo, R.string.connect_forget)
            },
        )
    }

    /** What the next screen asks for, where it is no server and no sign-in page. A new connector of this kind needs its own sentence (ConnectNoticeTest). */
    private fun details(p: MusicProvider): Pair<Int, String?> = when (p) {
        is BeatSaberProvider -> R.string.connect_player to null
        is OsuProvider -> R.string.connect_own_app to p.displayName
        is AlbumsGeneratorProvider -> R.string.connect_project to null
        is KkboxProvider -> R.string.connect_catalogue to p.displayName
        is LastFmProvider, is LibreFmProvider -> R.string.connect_optional_password to p.displayName
        is ListenBrainzProvider -> R.string.connect_optional_token to p.displayName
        else -> p.noteRes to null
    }

    private val WEB_NOTES = setOf("route_note_web", "route_note_web_only")
}
