package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.server.Html.h

/**
 * What Android's sign-ins to a web player ask first (Disclaimer): the same words, accepted once, kept on this phone
 * only. Desktop and Docker say it on the connector's page. Amazon Music has a longer one of its own ([AmazonNotice]).
 */
internal object PhoneNotice {
    /** Android's version of the text: another one is asked again. */
    private const val VERSION = "2"
    private fun kept(env: Env): KeyValues = env.keyValues("web_notice")
    fun asks(env: Env, p: CookieConnector): Boolean = BrowserEngine.place?.phone == true && p !is AmazonWebServerProvider && kept(env)["version"] != VERSION
    fun accept(env: Env) { kept(env)["version"] = VERSION }
}

internal fun Web.phoneNotice(p: CookieConnector): String = """<form method="post" action="/connectors/${q(p.id)}/notice-accept" class="card"><h3>${h(env.text("ios_disclaimer_title"))}</h3>
${env.text("ios_disclaimer_body").split("\n\n").joinToString("") { "<p>${h(it)}</p>" }}<p><button>${h(env.text("ios_disclaimer_accept"))}</button></p></form>"""
