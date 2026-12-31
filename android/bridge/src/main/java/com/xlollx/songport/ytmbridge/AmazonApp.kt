package com.xlollx.songport.ytmbridge

import android.content.Context
import android.webkit.CookieManager

/*
 * Amazon Music's app side: the session kept with the Keystore ([AmazonSession]) and the player in a
 * WebView ([AmazonBridge]). The clients are shared with Desktop and Docker and take an [AmazonHost];
 * the functions here give them the app's own from a Context.
 */

internal class AppAmazon(ctx: Context) : AmazonHost {
    private val app = ctx.applicationContext
    override val turn: SessionTurn get() = AmazonSession.turn
    override fun cookies(): String? = AmazonSession.cookies(app)
    override fun account(): String? = AmazonSession.account(app)
    override fun get(key: String): String? = AmazonSession.value(app, key)
    override fun keep(vararg values: Pair<String, String?>) = AmazonSession.keep(app, values)
    override fun save(cookies: String, domain: String) = AmazonSession.save(app, cookies, domain, null)
    override val userAgent: String get() = BridgeUa.desktop(app)
    override fun liveCookies(url: String): String? = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    override val pageOpen: Boolean get() = AmazonBridge.pageOpen
    override fun forgetPlayer() = AmazonBridge.forget()
    override fun player(domain: String): AmazonPlayer = AmazonBridge.player(app, domain, refresh = true)
    override fun skillPlayer(domain: String) = AmazonBridge.skillPlayer(app, domain)
    override fun gqlInPage(domain: String, body: String): Pair<Int, String> = AmazonBridge.gqlInPage(app, domain, body)
}

fun AmazonClient(ctx: Context): AmazonClient = AmazonClient(AppAmazon(ctx))
fun AmazonSkillClient(ctx: Context): AmazonSkillClient = AmazonSkillClient(AppAmazon(ctx))
fun <T> AmazonRoute.run(ctx: Context, gql: (AmazonClient) -> T, skill: (AmazonSkillClient) -> T): T = run(AppAmazon(ctx), gql, skill)
