package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * What a browser is shown when a change is refused because it did not come from Trackhop's own pages
 * ([sameOrigin]). The refusal itself never depends on this: it only says why. The usual reason is a
 * reverse proxy that passes on another Host; the other one is a site that really tried, so the two lines
 * that put a proxy right are not shown when the browser says that it was another site: with that site's
 * address in SONGPORT_URL its next try would be taken.
 */
internal object OriginRefused {
    /** What scripts read, as always. */
    const val PLAIN = "Cross-site request refused"

    /** A browser that opened a page: a script (curl, a page's own fetch) reads [PLAIN]. */
    fun isPage(header: (String) -> String?): Boolean = header("Accept")?.contains("text/html", ignoreCase = true) == true

    private val ORIGIN = Regex("""https?://(?:[A-Za-z0-9._-]+|\[[0-9A-Fa-f:.]+])(?::\d{1,5})?""")

    /** The page's title and body, given the request's [header]s and SONGPORT_URL ([baseUrl]). */
    fun page(header: (String) -> String?, baseUrl: String, env: ServerEnv): Pair<String, String> {
        val from = header("Origin") ?: header("Referer")?.let { r -> r.substringBefore("://") + "://" + r.substringAfter("://").substringBefore('/') }
        val origin = from?.lowercase()?.takeIf { ORIGIN.matches(it) }
        val here = listOfNotNull(header("Host"), baseUrl.substringAfter("://").substringBefore('/')).filter { it.isNotBlank() }.map { it.lowercase() }.distinct()
        val site = header("Sec-Fetch-Site")
        val body = StringBuilder("""<div class="card err"><p>${h(env.text("web_origin_text", from?.take(200) ?: "?", here.joinToString(", ") { it.take(200) }))}</p></div>""")
        if (origin != null && (site == null || site == "same-origin")) {
            val path = baseUrl.substringAfter("://").substringAfter('/', "").trimEnd('/').let { if (it.isEmpty()) "" else "/$it" }
            body.append(
                """<div class="card"><p>${h(env.text("web_origin_proxy", origin))}</p><pre style="white-space:pre-wrap">""" +
                    h("# Trackhop\nSONGPORT_URL=$origin$path\n\n# nginx\nproxy_set_header Host \$http_host;\n\n# Apache\nProxyPreserveHost On") + "</pre></div>",
            )
        }
        if (site != "same-origin") body.append("""<p class="warn">${h(env.text("web_origin_other"))}</p>""")
        return env.text("web_origin_title") to body.toString()
    }
}
