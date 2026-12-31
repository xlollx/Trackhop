package com.xlollx.songport.diy

/** Which part of the guide the user was in when the site's page made a call. The sign-in is never captured. */
enum class GuideStep {
    /** "Open the page with your playlists." */
    PLAYLISTS,

    /** "Open one playlist and scroll to its end." */
    PLAYLIST,
}

/**
 * One call the site's own page made while the user was using it, with its answer: what the search of the lists
 * ([ListFinder]) reads. The same for Android's WebView, the browser inside Desktop and Docker, and a HAR file.
 * It stays in memory and goes as soon as it was read: an answer is the user's own music, and an address may carry a token.
 *
 * What to pass on: every `fetch` and `XMLHttpRequest`, in the order the requests left (not the order the answers came), and the
 * page itself (its HTML as [answer], `text/html` as [contentType]) each time the browser loads a new one: some sites write
 * the first songs inside the page. Pictures, sound, style and script files are not needed.
 */
class Captured(
    /** `GET`, `POST`... as sent. */
    val method: String,
    /** Whole, with its query. */
    val url: String,
    /** The names only: the search has no use for a value, and what it never gets it cannot keep. */
    val headerNames: Set<String> = emptySet(),
    /** The request's body as text; null when it had none or it was not text. */
    val body: String? = null,
    val status: Int = 200,
    val contentType: String? = null,
    /** The answer as text; null when it was not text, or longer than [RecipeLimits.ANSWER_BYTES]. */
    val answer: String? = null,
    /** The address in the browser's bar at that moment, when it is known: opening a playlist often shows there, with its code. */
    val page: String? = null,
) {
    /** Never the address, the bodies or the names: this may end in a log. */
    override fun toString() = "Captured($method, $status, ${answer?.length ?: "no"} characters)"
}
