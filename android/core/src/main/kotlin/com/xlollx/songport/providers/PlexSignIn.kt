package com.xlollx.songport.providers

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.CancellationException

/**
 * "Sign in with Plex" (2.3): Plex's own PIN sign-in instead of a pasted X-Plex-Token. A PIN is made at
 * plex.tv, the person approves it on app.plex.tv in the browser, and the PIN then holds the account's
 * token; the account's servers are listed and one picked, with its local and remote addresses as the
 * home and away ones ([ServerAddresses]). The token is never logged and ends where Plex's tokens are kept.
 */
object PlexSignIn {
    const val PRODUCT = "Trackhop"
    private const val TV = "https://plex.tv/api/v2"
    /** Plex forgets a PIN after about this long. */
    const val PIN_LIFETIME_MS = 30 * 60 * 1000L
    const val POLL_MS = 1_500L
    private const val MAX_FAILS = 5

    /** A PIN: [code] is what the browser page takes; [expiresInMs] how long it lives. */
    class Pin(val id: Long, val code: String, val expiresInMs: Long)

    sealed interface PinState {
        data object Waiting : PinState
        class Approved(val token: String) : PinState
        data object Expired : PinState
    }

    /** One connection of a Plex server: [uri] to reach it, [local] on the same network, [relay] through Plex's relay. */
    data class Connection(val uri: String, val local: Boolean, val relay: Boolean)

    /** A server of the account. [token] is the one for this server (a shared server has its own), or null for the account's. */
    class Server(val name: String, val machineId: String, val owned: Boolean, val token: String?, val connections: List<Connection>)

    /** What plex.tv answers; the real one is [Tv], tests (and the UI tests) put another in [api]. */
    interface Api {
        suspend fun createPin(clientId: String): Pin
        suspend fun pin(id: Long, code: String, clientId: String): PinState
        suspend fun servers(token: String, clientId: String): List<Server>
    }

    @Volatile var api: Api = Tv

    /** What opens the sign-in page; the app opens the browser, the server shows a link. */
    fun authUrl(clientId: String, code: String): String =
        "https://app.plex.tv/auth#?clientID=${Http.enc(clientId)}&code=${Http.enc(code)}&context%5Bdevice%5D%5Bproduct%5D=$PRODUCT"

    /** This install's identifier, made once and kept: Plex lists it as a device of the account. */
    fun clientId(ctx: Env): String {
        val kv = ctx.keyValues("plex_signin")
        kv["clientId"]?.takeIf { it.isNotBlank() }?.let { return it }
        return ("trackhop-" + java.util.UUID.randomUUID()).also { kv["clientId"] = it }
    }

    /**
     * Waits for [pin] to be approved: asks every [pollMs], a failure of the network or of plex.tv is
     * tolerated a few times in a row. Returns the account's token, null when the PIN ran out ([clock] and
     * [delay] are the time, so a test needs no waiting). Cancelling the caller stops it.
     */
    suspend fun waitForToken(
        pin: Pin, clientId: String, startedAt: Long,
        clock: () -> Long = System::currentTimeMillis,
        delay: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
        pollMs: Long = POLL_MS, service: Api = api,
    ): String? {
        var fails = 0
        while (true) {
            if (clock() - startedAt >= pin.expiresInMs) return null
            val state = try {
                service.pin(pin.id, pin.code, clientId).also { fails = 0 }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (++fails >= MAX_FAILS) throw e
                PinState.Waiting
            }
            when (state) {
                is PinState.Approved -> return state.token
                PinState.Expired -> return null
                PinState.Waiting -> delay(pollMs)
            }
        }
    }

    /**
     * The home and away addresses of [s]: the local connection and the remote one; Plex's relay (slow,
     * capped) only when there is no remote one. Without a local connection the remote one is home.
     * A direct connection is preferred to a relay, https to http of the same kind.
     */
    fun addressesOf(s: Server): Pair<String, String?>? {
        fun best(list: List<Connection>) = list.sortedBy { if (it.uri.startsWith("https://")) 0 else 1 }.firstOrNull()?.uri
        val direct = s.connections.filter { !it.relay }
        val local = best(direct.filter { it.local })
        val remote = best(direct.filter { !it.local })
        val relay = best(s.connections.filter { it.relay })
        val home = local ?: remote ?: relay ?: return null
        val away = if (local != null) (remote ?: relay) else if (remote != null) relay else null
        return home to away?.takeIf { it != home }
    }

    /** Servers (not players) of the account's resources, owned ones first. */
    fun parseServers(body: String): List<Server> = parseJson(body).arr.mapNotNull { r ->
        if (!r["provides"].str.orEmpty().split(',').contains("server")) return@mapNotNull null
        val id = r["clientIdentifier"].str ?: return@mapNotNull null
        val conns = r["connections"].arr.mapNotNull { c ->
            Connection(c["uri"].str?.trimEnd('/') ?: return@mapNotNull null, c["local"].bool == true, c["relay"].bool == true)
        }
        if (conns.isEmpty()) return@mapNotNull null
        Server(r["name"].str ?: id, id, r["owned"].bool == true, r["accessToken"].str?.takeIf { it.isNotBlank() }, conns)
    }.sortedByDescending { it.owned }

    fun parsePin(body: String): Pin {
        val j = parseJson(body)
        return Pin(j["id"].long ?: throw ProviderException("Plex: no sign-in code"), j["code"].str ?: throw ProviderException("Plex: no sign-in code"),
            (j["expiresIn"].long ?: (PIN_LIFETIME_MS / 1000)) * 1000)
    }

    /** The answer to a PIN check: approved once it has an authToken. */
    fun parsePinState(code: Int, body: String): PinState {
        if (code == 404) return PinState.Expired
        if (code !in 200..299) throw ProviderException("Plex sign-in: plex.tv answered $code")
        return parseJson(body)["authToken"].str?.takeIf { it.isNotBlank() }?.let { PinState.Approved(it) } ?: PinState.Waiting
    }

    private fun headers(clientId: String, token: String? = null) = buildMap {
        put("Accept", "application/json")
        put("X-Plex-Product", PRODUCT)
        put("X-Plex-Client-Identifier", clientId)
        put("X-Plex-Device-Name", PRODUCT)
        if (token != null) put("X-Plex-Token", token)
    }

    private object Tv : Api {
        override suspend fun createPin(clientId: String): Pin {
            val r = Http.send("POST", "$TV/pins?strong=true", headers(clientId))
            if (!r.ok) throw ProviderException("Plex sign-in: plex.tv answered ${r.code}")
            return parsePin(r.body)
        }

        override suspend fun pin(id: Long, code: String, clientId: String): PinState {
            val r = Http.send("GET", "$TV/pins/$id?code=${Http.enc(code)}", headers(clientId))
            return parsePinState(r.code, r.body)
        }

        override suspend fun servers(token: String, clientId: String): List<Server> {
            val r = Http.send("GET", "$TV/resources?includeHttps=1&includeRelay=1", headers(clientId, token))
            if (!r.ok) throw ProviderException("Plex sign-in: plex.tv answered ${r.code}")
            return parseServers(r.body)
        }
    }
}
