package com.xlollx.songport.chat

import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.Notify
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The user's own Telegram bot, by the token they made with @BotFather: the few calls the music chat
 * ([MusicChats]) and the song diary ([ChatDiary]) make. There is no bot of ours, and nothing listens on
 * a port: the messages are asked for (getUpdates). A file sent in the chat is never downloaded.
 *
 * The token is part of every address: an error never carries it ([Refused.says] is scrubbed).
 */
internal class TelegramBot(token: String) {
    private val token = token.trim()

    /** Telegram's "no", or no answer at all ([code] 0). [says]: its own words, without the token. */
    class Refused(val code: Int, val says: String, val retryAfterS: Long = 0, val movedTo: Long? = null) : Exception(if (code == 0) says else "HTTP $code: $says")

    /** One call; [waitS]: how long Telegram may hold it open (long polling). Cancelled with its coroutine. */
    suspend fun call(method: String, body: JsonObject = JsonObject(emptyMap()), waitS: Int = 0): JsonElement {
        val url = Notify.telegramApi.toHttpUrl().newBuilder().addPathSegment("bot$token").addPathSegment(method).build()
        val request = Request.Builder().url(url).header("User-Agent", "Trackhop").post(body.toString().toRequestBody(JSON)).build()
        val http = if (waitS == 0) client else client.newBuilder().readTimeout(waitS + 15L, TimeUnit.SECONDS).callTimeout(waitS + 20L, TimeUnit.SECONDS).build()
        val (code, text) = try {
            exchange(http.newCall(request))
        } catch (e: IOException) {
            throw Refused(0, clean(e.message ?: e.javaClass.simpleName))
        }
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (code in 200..299 && o.flag("ok")) return o?.get("result") ?: JsonNull
        val p = o?.get("parameters") as? JsonObject
        throw Refused(if (code in 200..299) 502 else code, clean(o.str("description") ?: "no answer to read").take(200), p.num("retry_after") ?: 0, p.num("migrate_to_chat_id"))
    }

    private suspend fun exchange(call: Call): Pair<Int, String> = suspendCancellableCoroutine { go ->
        go.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (!go.isCancelled) go.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val r = runCatching { response.use { it.code to it.body?.source()?.let { s -> s.request(MAX_BODY); s.buffer.snapshot(minOf(s.buffer.size, MAX_BODY).toInt()).utf8() }.orEmpty() } }
                if (!go.isCancelled) r.fold({ go.resume(it) }, { go.resumeWithException(it as? IOException ?: IOException(it.message)) })
            }
        })
    }

    private fun clean(s: String): String = if (token.isEmpty()) s else s.replace(token, "…")

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        /** A hundred full messages fit many times over; more than this is not an answer of Telegram's. */
        private const val MAX_BODY = 16L * 1024 * 1024

        private val client by lazy {
            OkHttpClient.Builder().addInterceptor(Http.hostInterceptor)
                // The token is in the address: it goes nowhere else.
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}

internal fun JsonElement?.str(k: String): String? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.contentOrNull
internal fun JsonElement?.num(k: String): Long? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.longOrNull
internal fun JsonElement?.flag(k: String): Boolean = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.booleanOrNull == true
internal fun JsonElement?.obj(k: String): JsonObject? = (this as? JsonObject)?.get(k) as? JsonObject
