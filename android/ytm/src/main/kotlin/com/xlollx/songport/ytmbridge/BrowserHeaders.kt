package com.xlollx.songport.ytmbridge

import okhttp3.Interceptor

/**
 * Puts the headers that say which browser is calling (user agent, client hints, language) in place of
 * the ones a client sets, on every request: [identity] is what the browser that signed in really
 * sends. A session born in one browser and used by a client that names another is what services refuse
 * most. Empty, as in the app and for a session whose browser is not known: the request goes as it is.
 */
class BrowserHeaders(private val identity: () -> Map<String, String>) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val own = identity()
        if (own.isEmpty()) return chain.proceed(chain.request())
        val b = chain.request().newBuilder()
        own.forEach { (name, value) -> b.header(name, value) }
        return chain.proceed(b.build())
    }
}
