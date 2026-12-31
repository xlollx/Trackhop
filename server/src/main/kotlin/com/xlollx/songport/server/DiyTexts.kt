package com.xlollx.songport.server

/**
 * The words of the do-it-yourself connector's pages (DiyWeb.kt): the app's (names diy_*, in every language it has), and those
 * only a computer needs (diy_server_*), among the server's own.
 */
internal fun Web.diyText(name: String, vararg args: Any): String =
    if (env.hasText(name) && !name.startsWith("diy_server_")) env.text(name, *args) else tx(name, *args)

internal fun Web.diyCount(name: String, n: Int, vararg args: Any): String =
    env.plural(name, n, *args).takeIf { it != name } ?: tp(name, n, *args)
