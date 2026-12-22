package com.xlollx.songport.server

/**
 * Trackhop under a path of its address (SONGPORT_URL=https://host/trackhop): what comes in loses the
 * path, when the proxy keeps it, and what goes out has it in front. One rule for the pages of an
 * engine ([Web]) and the sign-in in front of several ([MultiUser]).
 */
internal class SubPath(baseUrl: String) {
    /** "/trackhop", or "" when Trackhop is at the root of its address. */
    val prefix: String = runCatching { java.net.URI(baseUrl).path.orEmpty().trimEnd('/') }.getOrDefault("")

    /** [path] as the pages know it: the same when the proxy took the prefix off already. */
    fun strip(path: String): String = when {
        prefix.isEmpty() -> path
        path == prefix -> "/"
        path.startsWith("$prefix/") -> path.substring(prefix.length)
        else -> path
    }

    /** Where a redirect to [to] leads: a page of ours keeps the prefix, another address is as it is. */
    fun location(to: String): String = if (to.startsWith("/") && !to.startsWith("//")) prefix + to else to

    /** Root-relative links, forms, buttons, images and scripts' addresses of a page get the prefix in front. */
    fun html(html: String): String =
        if (prefix.isEmpty()) html
        else html.replace(ATTRIBUTE, "$1=$2$prefix/")
            .replace(CALL, "$1($2$prefix/")
            .replace(LOCATION, "$1$2$prefix/")
            .replace("location.href=j.next", "location.href=(j.next.charAt(0)==='/'?'$prefix':'')+j.next")

    private companion object {
        val ATTRIBUTE = Regex("""\b(href|src|action|formaction|data-poll)=(["'])/(?!/)""")
        val CALL = Regex("""\b(fetch|register)\((["'])/(?!/)""")
        val LOCATION = Regex("""\b(location\.(?:href=|replace\())(["'])/(?!/)""")
    }
}
