package com.xlollx.songport

import com.xlollx.songport.shared.Invite
import com.xlollx.songport.sync.ServerCode

/**
 * The addresses of Trackhop's own that the browser and other apps open in it (an ACTION_VIEW's data):
 * an invite to a shared playlist, as https://trackhop.org/join#… (a verified App Link: the address of
 * the join page and what its QR code holds; see the manifest and docs/.well-known/assetlinks.json) or
 * as songport://join#… (the page's button, for browsers that do not hand the link over). Read here,
 * apart from the activity, so that what the manifest lets in and what the app takes have one place and
 * a test. In the same two ways, the code that connects the app to the user's own Trackhop server
 * (https://trackhop.org/connect#…, songport://connect#…; [ServerCode]): asked about before anything is sent.
 *
 * Only these shapes count: https, the host exactly trackhop.org (no look-alike such as
 * trackhop.org.example.com or example.com/trackhop.org/join), the path exactly /join or /connect. An address is
 * text to read: nothing here opens or fetches it, and one that is not ours is left to the other readers
 * of a VIEW (the music links).
 */
object AppLinks {
    /** An invite is well under 2 KB: a longer address is damaged, and too long for the saved state of the form it opens. */
    const val MAX_LENGTH = 4096

    sealed interface Link {
        /** An invite to a shared playlist: [text] is the address, which the join form reads (and checks) again. */
        data class Join(val text: String) : Link

        /** One of the join addresses with no readable invite in it: cut, changed on its way, too long. */
        data object Damaged : Link

        /** A server's code, whole and with an address that may be asked about. */
        data class Server(val code: ServerCode) : Link

        /** One of the connect addresses with no code that can be used: cut, changed, or leading to where none may. */
        data object DamagedServer : Link
    }

    private val JOIN = listOf("https://trackhop.org/join", "songport://join")

    /** The join address alone, or followed by "#" or "?" and the invite: not /joined, not /join/x. */
    private fun isJoin(data: String) = JOIN.any { p ->
        data.startsWith(p) && (data.length == p.length || data[p.length] == '#' || data[p.length] == '?')
    }

    /** What the address [data] is; null when it is none of Trackhop's own (the caller goes on with it as it did before). */
    fun of(data: String?): Link? {
        if (data != null && ServerCode.isLink(data)) return ServerCode.parse(data)?.let { Link.Server(it) } ?: Link.DamagedServer
        if (data == null || !isJoin(data)) return null
        return if (data.length <= MAX_LENGTH && Invite.parse(data) != null) Link.Join(data) else Link.Damaged
    }
}
