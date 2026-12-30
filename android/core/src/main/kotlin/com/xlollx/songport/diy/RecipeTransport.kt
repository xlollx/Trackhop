package com.xlollx.songport.diy

import java.io.IOException

/** Why a recipe could not read. [message]: for the log, without the site's name, its address or anything it answered. */
class RecipeException(val kind: Kind, message: String, val status: Int = 0) : Exception(message) {
    enum class Kind {
        /** The site wants the user to sign in again. */
        SIGN_IN,
        /** The site wants to see that a person is there (a CAPTCHA, a check of the browser): it is for the user to answer, never for Trackhop. */
        CHECK,
        /** An answer of another shape than the recipe's: never taken for an empty list. */
        CHANGED,
        /** More pages, rows or bytes than are read: never a shorter list. */
        TOO_LONG,
        /** All the calls of the hour are made. */
        LIMIT,
        /** Left alone for a while after failing three times in a row. */
        PAUSED,
        /** The site answered with an error of its own. */
        REFUSED,
        /** An address the recipe may not reach. */
        ADDRESS,
        /** The service was taken away here. */
        GONE,
    }
}

/** One call, with everything in its place: its address is one of [hosts], and so must be wherever its answer comes from. */
class RecipeCall(
    /** Whose sign-in it goes with: `custom.1`, or [DiyServices.TRIAL]. */
    val service: String,
    val hosts: Set<String>,
    val method: String,
    val url: String,
    val body: String? = null,
    val contentType: String? = null,
    /** With the site's cookies. */
    val cookies: Boolean = true,
    /** The names of the headers whose values the transport adds, as the site's own page sends them now. */
    val headers: List<String> = emptyList(),
    /** The site as a computer sees it. */
    val desktop: Boolean = false,
    val maxBytes: Long = RecipeLimits.ANSWER_BYTES,
    val timeoutMs: Long = 30_000,
    /** The site's page the recipe starts from ([Recipe.Site.start]): what a transport that is a browser opens before it calls. */
    val start: String = "",
)

/** [url]: where the answer came from. [checks]: the site's guard answered in its place (Cloudflare's `cf-mitigated: challenge`), where the transport can tell. */
class RecipeAnswer(val code: Int, val text: String, val url: String, val checks: Boolean = false)

/**
 * What makes a recipe's calls with the user's sign-in: on Android a hidden page of the site itself (the
 * Bridge's WebEngine), on Desktop and Docker one of the browser there. It sends one call and tells what came back: no second
 * try, no other address, nothing of an answer run, opened or followed.
 *
 * - No redirect is followed to a host that is not in [RecipeCall.hosts]; the simplest is to follow none and answer with its 3xx.
 * - No more than [RecipeCall.maxBytes] are read: [RecipeException.Kind.TOO_LONG] past them.
 * - No answer at all is an [IOException], whose message names neither the site nor its address: the engine waits for the connection.
 * - The values of the headers and the cookies stay in it: not in an error, not in the log.
 */
interface RecipeTransport {
    /** Whether the sign-in of [service] is here, as far as this device knows; nobody is asked. */
    fun signedIn(service: String): Boolean

    suspend fun send(call: RecipeCall): RecipeAnswer

    /** The sign-in of [from] is [to]'s from now on: a trial that became a service. */
    fun move(from: String, to: String)

    /** Forgets the sign-in of [service]: it was taken away. */
    fun forget(service: String)
}
