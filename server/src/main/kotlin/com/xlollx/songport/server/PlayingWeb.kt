package com.xlollx.songport.server

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlayingNow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val PLAYING_PATH = "/tools/playing"

private fun Web.playing(): PlayingNow.Answer = runBlocking { PlayingNow.read(env, Providers.connectors().mapNotNull { Providers.byId(it.id) }) }

/** Tools › Add the song that is playing, as the app's page ([PlayingNow]): what the connected accounts say, then the page that puts a song into a playlist of any service. */
internal fun Web.playingPage(r: Web.Req) {
    val a = playing()
    val body = StringBuilder(notice(r))
    fun name(id: String) = Providers.byId(id)?.label(env) ?: id
    a.heard.forEach { x ->
        val from = name(x.provider) + if (x.who.isBlank()) "" else " · ${x.who}"
        body.append("""<div class="card"><p class="muted">${th(if (x.now) "play_now" else "play_last", h(from))}${if (!x.now && x.at > 0) " · " + h(Html.date(x.at)) else ""}</p><p style="font-size:24px;line-height:1.25;font-weight:700;margin:4px 0">${h(x.track.title)}</p>""")
        listOf(x.track.artistLine, x.track.album).filter { it.isNotBlank() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { body.append("<p>${h(it)}</p>") }
        body.append("""<div class="actions"><a class="button" href="${h(addPlayingTo(x))}">${th("share_sheet_add")}</a></div></div>""")
    }
    if (a.asked == 0) body.append("""<div class="card">${th("play_no_account")} <a href="/connectors">${th("tools_go_accounts")}</a></div>""")
    else if (a.heard.isEmpty()) body.append("""<div class="card">${th("play_none")}</div>""")
    if (a.notRead.isNotEmpty()) body.append("""<p class="muted">${a.notRead.joinToString("<br>") { h("${name(it.provider)}: ${it.why}") }}</p>""")
    if (a.asked > 0) body.append("""<div class="actions"><a class="button secondary" href="$PLAYING_PATH">${th("play_again")}</a></div>""")
    body.append("""<p class="muted">${th("play_how")}</p>""")
    send(r.ex, 200, page(tx("play_title"), body.toString()))
}

/** What was found of the song on a service, at once: on the one the app last added to (its settings may come from a backup), else the one that plays it, else the first, as the app's sheet. */
private fun Web.addPlayingTo(x: PlayingNow.Heard): String {
    val targets = linkTargets()
    val to = targets.firstOrNull { it.id == env.store.data.settings.shareTarget } ?: targets.firstOrNull { it.id == x.provider } ?: targets.firstOrNull()
    // On the service that plays it: that very song.
    val own = if (to?.id == x.provider && x.track.id.isNotBlank()) "&track=${q(x.track.id)}" else ""
    return addLinkTo(x.provider, x.track) + (to?.let { "&service=${q(it.id)}" } ?: "") + own + "&from=playing"
}

// ---------------------------------------------------------------- the API

private fun heardJson(x: PlayingNow.Heard): JsonObject = buildJsonObject {
    put("service", x.provider); put("now", x.now); if (!x.now && x.at > 0) put("at", x.at); if (x.who.isNotBlank()) put("listener", x.who); put("song", trackRef(x.track))
}

private const val PLAYING_BODY = "Send JSON: {\"service\", \"playlist\", \"last\"?: true}: a connected service and one of your playlists there (or liked)."

/** /playing: what is playing now, or was played last; /playing/add: into a playlist. */
internal fun Web.apiPlaying(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (method == "GET" && rest == listOf("playing")) {
        val a = playing()
        json(200, buildJsonObject {
            put("playing", JsonArray(a.heard.filter { it.now }.map(::heardJson)))
            put("last", JsonArray(a.heard.filterNot { it.now }.map(::heardJson)))
            put("accounts", a.asked)
            put("notRead", JsonArray(a.notRead.map { buildJsonObject { put("service", it.provider); put("why", it.why) } }))
        })
        return true
    }
    if (method != "POST" || rest != listOf("playing", "add")) return false
    val b = body() ?: return true.also { error(400, PLAYING_BODY) }
    val p = linkTargets().firstOrNull { it.id == b.text("service") } ?: return true.also { error(400, PLAYING_BODY) }
    val playlist = b.text("playlist") ?: return true.also { error(400, PLAYING_BODY) }
    val a = playing()
    val x = a.heard.firstOrNull { it.now || b.flag("last") == true }
        ?: return true.also { error(409, tx(if (a.asked == 0) "play_no_account" else "play_none") + (a.heard.firstOrNull()?.let { " Played last: ${it.track}. To add that one, send \"last\": true." } ?: "")) }
    // Two songs at once (two listeners on one Plex server): which one is not guessed.
    if (x.now && a.heard.size > 1) return true.also { error(409, "More than one song is playing: ${a.heard.joinToString("; ") { "${it.track} (${it.provider}${if (it.who.isBlank()) "" else ", " + it.who})" }}. Add the one you mean by its name.") }
    val done = try { runBlocking { PlayingNow.add(env, x, p.id, if (playlist == "liked") MusicProvider.LIKED_ID else playlist) } }
        catch (e: ProviderException) { return true.also { error(409, e.message ?: tx("web_error")) } }
    json(200, buildJsonObject { put("heard", heardJson(x)); put("added", !done.already); put("already", done.already); put("song", trackRef(done.track)); put("playlist", done.list) })
    return true
}

/** Their lines in the API's description. */
internal val PLAYING_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/playing", "Tools", "The song playing now, as the connected accounts say (Last.fm, Libre.fm, ListenBrainz, Subsonic servers, Jellyfin, Emby, Plex): playing, each with its service and song (listener: whose it is, where the server does not say which of its users is you). With nothing playing, last: the song played last (at). notRead: the accounts that did not answer."),
    ApiDocs.Call("POST", "/playing/add", "Tools", "The song playing now into one of your playlists, on any connected service, when that service has it for sure; already: it was there. 409 when nothing is playing (last: true takes the song played last), more than one song is, or it was not found for sure.", body = "{\"service\", \"playlist\", \"last\"?: true}"),
)
