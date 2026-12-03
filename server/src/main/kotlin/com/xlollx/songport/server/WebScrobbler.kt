package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The Web Scrobbler browser extension's "Webhook" scrobbler (it can only be given a URL): POST
 * /api/v1/webscrobbler/<secret> with its JSON. "scrobble" adds the song to the File playlist
 * "Listened (Web Scrobbler)", "loved" to "Loved (Web Scrobbler)"; "nowplaying" and the rest are
 * ignored. A song is kept once per playlist (the File service's stable id). The secret lives in
 * the address, so there is no header to send; "regenerate" on the Settings page replaces it.
 */
internal object WebScrobbler {
    private const val VAULT = "__webscrobbler__"
    const val LISTENED = "Listened (Web Scrobbler)"
    const val LOVED = "Loved (Web Scrobbler)"

    fun secret(env: ServerEnv): String = env.tokens.get(VAULT)?.accessToken?.takeIf { it.length >= 32 } ?: rotate(env)

    fun rotate(env: ServerEnv): String {
        val t = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        env.tokens.set(VAULT, com.xlollx.songport.data.Tokens(accessToken = t))
        return t
    }

    fun matches(env: ServerEnv, given: String?): Boolean {
        val t = env.tokens.get(VAULT)?.accessToken?.takeIf { it.length >= 32 } ?: return false
        return given != null && java.security.MessageDigest.isEqual(t.toByteArray(), given.toByteArray())
    }

    fun url(env: ServerEnv) = "${env.baseUrl.trimEnd('/')}/api/v1/webscrobbler/${secret(env)}"

    /** The song of an event, from {"eventName", "data": {"song": {"processed"|"parsed": {artist, track, album, duration}}}}; null when there is none. */
    fun song(body: JsonObject): Track? {
        val song = (body["data"] as? JsonObject)?.get("song") as? JsonObject ?: body["song"] as? JsonObject ?: return null
        fun obj(k: String) = song[k] as? JsonObject
        fun field(k: String) = listOf("processed", "parsed").firstNotNullOfOrNull { obj(it)?.get(k)?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { v -> v.isNotEmpty() } }
        val artist = field("artist") ?: return null
        val title = field("track") ?: return null
        val seconds = listOf("processed", "parsed").firstNotNullOfOrNull { obj(it)?.get("duration")?.jsonPrimitive?.doubleOrNull }
        return Track(id = "", title = title, artists = listOf(artist), album = field("album").orEmpty(), durationMs = ((seconds ?: 0.0) * 1000).toLong())
    }

    /** Handles one event; returns what was done: "scrobble", "loved" or "ignored". */
    fun record(env: ServerEnv, text: String): String {
        val body = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return "invalid"
        val name = when (body["eventName"]?.jsonPrimitive?.contentOrNull) { "scrobble" -> LISTENED; "loved" -> LOVED; else -> return "ignored" }
        val track = song(body) ?: return "ignored"
        runBlocking {
            val id = LocalFilesProvider.playlists(env).firstOrNull { it.name == name }?.id ?: LocalFilesProvider.createPlaylist(env, name, "").id
            LocalFilesProvider.addTracks(env, id, listOf(track))
        }
        return if (name == LISTENED) "scrobble" else "loved"
    }

    fun card(env: ServerEnv): String = """<div class="card" id="webscrobbler"><h3>Web Scrobbler</h3><p class="muted">In the <a href="https://web-scrobbler.com" rel="noopener noreferrer" target="_blank">Web Scrobbler</a> extension, add a Webhook scrobbler and paste this address: what you listen to goes to the File playlist "$LISTENED", what you love to "$LOVED".</p>
<p><input id="ws-url" readonly value="${Html.h(url(env))}" onclick="this.select()"> <button type="button" class="secondary" onclick="navigator.clipboard.writeText(document.getElementById('ws-url').value)">Copy</button></p>
<p class="muted">The address holds a secret: who has it can add songs. "Regenerate" makes the old one stop working.</p>
<div class="actions">${Html.postButton("/settings", "Regenerate", "secondary", mapOf("action" to "webscrobbler-new"), confirm = "Make a new address? The extension needs the new one.")}</div></div>"""
}
