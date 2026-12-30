package com.xlollx.songport.phone

import kotlinx.cinterop.ExperimentalForeignApi

import com.xlollx.songport.net.json
import com.xlollx.songport.server.PhoneFace
import com.xlollx.songport.server.PhoneView
import com.xlollx.songport.server.PhoneViewEvents
import com.xlollx.songport.server.PhoneViews
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/** The views of the tests on this machine, a Chrome behind prove/viste.py: only when its test asks for them. */
@OptIn(ExperimentalForeignApi::class)
internal fun webViews(): PhoneViews? = if (platform.posix.getenv("TRACKHOP_VIEWS") == null) null else Views

private object Views : PhoneViews {
    private val http = OkHttpClient.Builder().readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
    /** "views.test" is nobody: the tests' own server answers for every host ([PhoneServer.pretend]). */
    fun ask(what: String, raw: String = "", vararg with: Pair<String, String>): JsonElement {
        val url = "https://views.test/$what?" + with.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
        val r = http.newCall(Request.Builder().url(url).post(raw.toRequestBody("text/plain".toMediaType())).build()).execute()
        return r.use { check(it.isSuccessful) { "$what: ${it.code}" }; json.parseToJsonElement(it.body!!.string()) }
    }

    override val version = "Linux"
    override fun cookies(profile: String) = ask("cookies", "", "profile" to profile).toString()
    override fun putCookies(profile: String, cookies: String) { ask("put", cookies, "profile" to profile) }
    override fun forget(profile: String) { ask("forget", "", "profile" to profile) }
    override fun open(profile: String, title: String?, face: PhoneFace, wide: Boolean, on: PhoneViewEvents): PhoneView {
        val given = listOfNotNull("profile" to profile, title?.let { "title" to it }, "face" to face.name, "wide" to "$wide")
        val id = "view" to ask("open", "", *given.toTypedArray()).jsonObject.getValue("view").jsonPrimitive.content
        java.lang.Thread({
            var open = true
            while (open) runCatching {
                for (e in ask("events", "", id).jsonArray.map { it.jsonArray }) when (e[0].jsonPrimitive.content) {
                    "arrived" -> on.arrived(e[1].jsonPrimitive.content)
                    "loaded" -> on.loaded()
                    "failed" -> on.failed(e[1].jsonPrimitive.content)
                    "said" -> on.said(e[1].jsonPrimitive.content)
                    "closed" -> on.closed(e[1].jsonPrimitive.booleanOrNull == true)
                    "over" -> open = false
                }
            }.onFailure { open = false }
        }, "view").start()
        return object : PhoneView {
            override val address: String? get() = ask("at", "", id).jsonObject["at"]?.takeIf { it != JsonNull }?.jsonPrimitive?.content
            override fun load(url: String) { ask("load", url, id) }
            override fun blank(origin: String) { ask("blank", origin, id) }
            override fun show(html: String, address: String) { ask("show", address + "\n" + html, id) }
            override fun script(source: String) { ask("script", source, id) }
            override fun listen() { ask("listen", "", id) }
            override fun ask(expression: String): String? = Views.ask("ask", expression, id).jsonObject["value"]?.takeIf { it != JsonNull }?.toString()
            override fun close() { runCatching { ask("close", "", id) } }
        }
    }
}
