package com.xlollx.songport.sync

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
import kotlinx.serialization.json.JsonArray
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
 * "Send to my Trackhop server": after a sync to a personal server, the phone's own "Missing on my
 * server" list goes to the Trackhop server (POST /api/v1/wanted/import, the token and addresses of
 * "Coordinate with my server" through [ServerAddresses]), which merges it into its list and rewrites
 * the folder chosen there. Never part of a sync: any failure is one log line.
 */
object WantedToServer {
    private val JSON = "application/json".toMediaType()
    private val client: OkHttpClient by lazy {
        Http.client.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS).build()
    }

    sealed class Result {
        /** [kept]: how many entries the server holds of ours now. */
        data class Sent(val kept: Int) : Result()
        data class Failed(val why: String) : Result()
    }

    /** What goes: the entries not ticked as got, at most what the server takes. */
    fun body(wants: List<Wanted.Want>, device: String = ""): JsonObject = buildJsonObject {
        if (device.isNotEmpty()) put("device", device)
        put("tracks", JsonArray(wants.filter { !it.got }.take(Wanted.MAX_IMPORT).map { w ->
            buildJsonObject {
                put("title", w.title)
                put("artists", JsonArray(w.artists.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                put("album", w.album)
                put("durationMs", w.durationMs)
                w.isrc?.let { put("isrc", it) }
            }
        }))
    }

    /** One send to the server at [base] with [token]; never throws (cancellation aside). */
    suspend fun send(base: String, token: String, wants: List<Wanted.Want>, http: OkHttpClient = client, device: String = ""): Result = try {
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${ServerLocks.normalize(base)}/api/v1/wanted/import")
                .header("Authorization", "Bearer $token").header("Accept", "application/json")
                .post(body(wants, device).toString().toRequestBody(JSON)).build()
            ServerAddresses.execute(http, req).use { r ->
                val json: JsonElement = runCatching { parseJson(r.body?.string().orEmpty()) }.getOrDefault(JsonNull)
                when {
                    r.code in 200..299 -> Result.Sent((json as? JsonObject)?.get("kept")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: 0)
                    r.code == 401 -> Result.Failed("the token is not the server's")
                    r.code == 404 -> Result.Failed("the server is too old for this (no /wanted/import)")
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

    /**
     * After a sync: sends the list of [data] when the option is on and "Coordinate with my server"
     * is set up; null when there is nothing to do. The outcome is one log line; a failure is not an error.
     */
    suspend fun afterSync(env: Env, data: StoreData, http: OkHttpClient = client): Result? {
        if (!data.settings.wantedSendToServer) return null
        val c = ServerLocks.config(env) ?: return null
        val r = send(c.address, c.token, Wanted.list(data, { null }), http, com.xlollx.songport.data.ConfigBackup.deviceId(env).take(8))
        if (r is Result.Failed) env.log("server", "missing list not sent: ${r.why}")
        return r
    }
}
