package com.xlollx.songport.sync

import com.xlollx.songport.data.Redact
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.net.BothAddressesDown
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.NetError
import com.xlollx.songport.net.ServerAddresses
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * "Send the log to my server": with "Coordinate with my server" set up, the app's technical report
 * (the one "Export log" makes, already cleaned by [Redact]: no token, cookie, e-mail or server
 * address) goes to the Trackhop server (POST /api/v1/device-logs, the token and addresses through
 * [ServerAddresses]), which keeps it per device for a number of days and shows it on Tools › Device logs.
 * On demand (Log › Send to my server) and, when the person turns it on, after a failed sync.
 * Never part of a sync: any failure is one log line.
 */
object LogsToServer {
    private val JSON = "application/json".toMediaType()
    private val client: OkHttpClient by lazy {
        Http.client.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).build()
    }

    /** Most characters of a report that leave the phone (the server takes 1 MB): the start and the newest lines. */
    const val MAX_CHARS = 200_000
    private const val HEAD_CHARS = 8_000

    /** The log lines of a report sent, and how far back they go. */
    const val LINES = 1500
    const val SPAN_MS = 24 * 3_600_000L

    /** After failed syncs one after the other (a batch), one send in this many ms: the first one's report holds the rest. */
    const val MIN_GAP_MS = 120_000L
    @Volatile private var lastAuto = 0L

    enum class Trigger(val wire: String) { MANUAL("manual"), FAILED_SYNC("failed-sync") }

    sealed class Result {
        data class Sent(val bytes: Int) : Result()
        data class Failed(val why: String) : Result()
    }

    /** [text] cut to [MAX_CHARS]: its start (versions, connectors, syncs) and its end (the newest lines), with a line saying so. */
    fun fit(text: String): String {
        if (text.length <= MAX_CHARS) return text
        val tail = MAX_CHARS - HEAD_CHARS
        return text.substring(0, HEAD_CHARS).substringBeforeLast('\n') + "\n  (${text.length - HEAD_CHARS - tail} characters left out here)\n" +
            text.substring(text.length - tail).substringAfter('\n')
    }

    /**
     * What goes: [text] cut to size and cleaned once more with the server's own addresses and token
     * ([servers]), the same [Redact] the report is cleaned with (cleaning twice changes nothing).
     */
    fun body(text: String, device: String, name: String, trigger: Trigger, servers: Collection<String> = emptyList()): JsonObject = buildJsonObject {
        put("device", device)
        if (name.isNotBlank()) put("name", name)
        put("trigger", trigger.wire)
        put("log", Redact.text(fit(text), servers))
    }

    /** One send to the server at [base] with [token]; never throws (cancellation aside). */
    suspend fun send(base: String, token: String, text: String, device: String, name: String = "", trigger: Trigger = Trigger.MANUAL, http: OkHttpClient = client): Result = try {
        withContext(Dispatchers.IO) {
            val home = ServerLocks.normalize(base)
            val body = body(text, device, name, trigger, listOfNotNull(home, token, ServerAddresses.awayOf(home))).toString()
            val req = Request.Builder().url("$home/api/v1/device-logs")
                .header("Authorization", "Bearer $token").header("Accept", "application/json")
                .post(body.toRequestBody(JSON)).build()
            ServerAddresses.execute(http, req).use { r ->
                val json: JsonElement = runCatching { parseJson(r.body?.string().orEmpty()) }.getOrDefault(JsonNull)
                when {
                    r.code in 200..299 -> Result.Sent((json as? JsonObject)?.get("size")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: body.length)
                    r.code == 401 -> Result.Failed("the token is not the server's")
                    r.code == 404 -> Result.Failed("the server is too old for this (no /device-logs)")
                    else -> Result.Failed("answered ${r.code}" + ((json as? JsonObject)?.get("error").str?.let { ": $it" } ?: ""))
                }
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        val both: BothAddressesDown? = NetError.bothDown(e)
        Result.Failed(if (both != null) "not reachable (${both.detail})" else "not reachable (${e.message ?: e.javaClass.simpleName})")
    }

    /** On demand: the report [text] to the server of "Coordinate with my server"; null when that is not set up. */
    suspend fun now(env: Env, text: String, name: String, http: OkHttpClient = client): Result? {
        val c = ServerLocks.config(env) ?: return null
        return send(c.address, c.token, text, com.xlollx.songport.data.ConfigBackup.deviceId(env).take(8), name, Trigger.MANUAL, http)
    }

    /**
     * After a sync that failed: sends the report [text] gives (asked for only when it will be sent)
     * when the option is on, "Coordinate with my server" is set up and no send went in the last
     * [MIN_GAP_MS]; null when there is nothing to do. The outcome is one log line; a failure is not an error.
     */
    suspend fun afterFailedSync(env: Env, data: StoreData, name: String, text: () -> String, http: OkHttpClient = client, now: Long = System.currentTimeMillis()): Result? {
        if (!data.settings.logsToServer) return null
        val c = ServerLocks.config(env) ?: return null
        if (now - lastAuto < MIN_GAP_MS) return null
        lastAuto = now
        val r = send(c.address, c.token, text(), com.xlollx.songport.data.ConfigBackup.deviceId(env).take(8), name, Trigger.FAILED_SYNC, http)
        if (r is Result.Failed) env.log("server", "log not sent: ${r.why}")
        return r
    }

    /** For tests: forget the last send. */
    internal fun reset() { lastAuto = 0L }
}
