package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.URLEncoder

/**
 * The commands of the next release's features (Features.v2), as the others ([CliCommands]): calls
 * to the API, plain text for people, the API's JSON with --json (and for the MCP tools).
 * `hopback`, `poster`, `followed`, `follow`, `unfollow`.
 */
internal class CliV2(private val c: CliCommands) {
    companion object {
        /** Their help lines; none when the features are off. */
        val commands: List<Cli.Cmd>
            get() = if (!Features.v2) emptyList() else listOf(
                Cli.Cmd("hopback", "Discover", listOf(
                    "hopback",
                    "hopback new [--source lastfm | --source spotify,ytmusic | --playlists spotify:liked,spotify:<id>,ytmusic] [--period month|half_year|year]",
                    "hopback list",
                    "hopback show <hopback>",
                    "hopback card <file.png> [<hopback>]",
                    "hopback songs [<hopback>]",
                    "hopback playlist [<hopback>] [--to <service>] [--name NAME]",
                    "hopback left-out",
                    "hopback leave-out <artist> [<song title>]",
                    "hopback put-back <entry>",
                    "hopback notice [on|off]",
                ), "your Hopback from what you really played: top artists and songs, musical age, as a card",
                    "Made from a listening service connected here: Last.fm, ListenBrainz, your Navidrome, Jellyfin, Emby, Plex or Lyrion server's\n" +
                        "play counts, Spotify (official or web), Deezer, TIDAL or YouTube Music's recent plays; any other music service connected\n" +
                        "makes one from its playlists and liked songs (--source qobuz), several together split by commas (--source\n" +
                        "library:spotify,ytmusic: the same song on two counts once; library: before a service whose plays are a source too).\n" +
                        "--source picks (as trackhop hopback lists them; the best one without it), --period the span (the nearest one the\n" +
                        "service can tell). --playlists picks what each library reads: service (all of it), service:all (every playlist),\n" +
                        "service:liked (its liked songs) or service:<playlist id>; only your own playlists count. Each Hopback is kept:\n" +
                        "list and show read them back (<hopback> is its id, or latest), card saves its card as a PNG image. One made from\n" +
                        "plays keeps its songs: songs lists them, playlist makes a new playlist of them on a service (trackhop transfers says\n" +
                        "how it went), or a File playlist without --to. notice on tells you once a month, in its first days, that last month's Hopback\n" +
                        "can be made (on the Notifications page and through your channels); off unless you turn it on.",
                    listOf("new", "list", "show", "card", "songs", "playlist", "notice")),
                Cli.Cmd("poster", "Discover", listOf("poster <service> <playlist> [--layout classic|minimal|bold]"), "a playlist poster's songs (those you play most first), artists and colours",
                    "The songs you play most come from the playlist's own server, else the first listening service connected. The page draws the\n" +
                        "poster (Tools, Playlist poster); --json gives everything to draw it yourself: palette, lineup, songs, header, the words for an image AI."),
                Cli.Cmd("followed", "Discover", listOf(
                    "followed",
                    "followed check [--wait]",
                    "followed mute|unmute <artist>",
                    "followed on|off|daily|weekly",
                ), "the artists you follow, their latest news, and the look for news",
                    "The artists followed are looked up on a schedule (every day, or every week): new releases, concerts in the country picked\n" +
                        "last in Concerts, new merch and records. The news goes to your notification channels that take New releases\n" +
                        "(trackhop notify). check looks them all up now; mute keeps an artist followed with nothing said; on and off start\n" +
                        "and stop the scheduled look.",
                    listOf("check", "mute", "unmute", "on", "off", "daily", "weekly")),
                Cli.Cmd("follow", "Discover", listOf("follow <artist> [--kinds releases,concerts,merch,records]"), "follow an artist, to be told of their news",
                    "--kinds: what to be told about (your defaults without it)."),
                Cli.Cmd("unfollow", "Discover", listOf("unfollow <artist>"), "stop following an artist"),
                Cli.Cmd("nolyrics", "Services and playlists", listOf("nolyrics [<service>]"), "the songs on your Navidrome, Jellyfin, Emby, Plex or Lyrion server without lyrics",
                    "Nothing is changed. <service> can be left out when only one such server is connected. To add lyrics from LRCLIB,\n" +
                        "use the page (Tools, Synced lyrics): you see what was found before anything is written."),
            )

        /** Their options that take a value. */
        val valued: Set<String> get() = setOf("source", "period", "layout", "kinds")

        private val pretty = Json { prettyPrint = true }
    }

    private val api get() = c.api
    private val out get() = c.out
    private fun print(e: JsonElement) = out.println(pretty.encodeToString(JsonElement.serializer(), e))
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }

    /** The exit code, or null for a command that is not one of these. */
    fun run(command: String, p: List<String>, o: Cli.Opts): Int? {
        if (!Features.v2) return null
        return when (command) {
            "hopback" -> hopback(p, o)
            "poster" -> {
                if (p.size < 2) throw Cli.Failure(2, "usage: trackhop poster <service> <playlist> [--layout classic|minimal|bold]")
                poster(p[0], p.drop(1).joinToString(" "), o)
            }
            "followed" -> followed(p, o)
            "follow" -> follow(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop follow <artist> [--kinds releases,concerts,merch,records]") }, o)
            "unfollow" -> unfollow(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop unfollow <artist>") })
            "nolyrics" -> noLyrics(p.joinToString(" ").takeIf { it.isNotEmpty() })
            else -> null
        }
    }

    // ------------------------------------------------------------------ nolyrics

    private fun noLyrics(serviceAsk: String?): Int {
        val s = serviceAsk?.let { c.service(it) }
        if (!c.asJson) out.println("Reading ${s?.s("name") ?: "the library"}...")
        val r = api.get("tools/nolyrics" + (s?.let { "?service=${enc(it.s("id"))}" } ?: "")).jsonObject
        if (c.asJson) return print(r).let { 0 }
        val tracks = r.list("tracks")
        when {
            r.n("songs") == 0 -> out.println("The server did not list its songs.")
            tracks.isEmpty() -> out.println("All ${r.n("songs")} songs have lyrics.")
            else -> {
                out.println("${r.n("withoutLyrics")} of ${r.n("songs")} songs have no lyrics:")
                tracks.forEach { t -> out.println("  ${t.s("artist")} - ${t.s("title")}${t["album"].str()?.let { "  [$it]" } ?: ""}") }
                if (r.s("support") != "report") out.println("To add them from LRCLIB: Tools, Synced lyrics on the page.")
            }
        }
        return 0
    }

    // ------------------------------------------------------------------ hopback

    private fun hopback(p: List<String>, o: Cli.Opts): Int = when (p.firstOrNull()) {
        null -> {
            val r = api.get("hopback").jsonObject
            if (c.asJson) print(r).let { 0 } else {
                val sources = r.list("sources")
                if (sources.isEmpty()) out.println("No listening service connected: connect Last.fm, ListenBrainz, your own server, Spotify, Deezer, TIDAL or YouTube Music, or any music service, in Services.")
                else out.println("Services: " + sources.joinToString(", ") {
                    val periods = (it["periods"] as? JsonArray).orEmpty().joinToString("/") { e -> e.str().orEmpty() }
                    "${it.s("service")} (${it.s("source")}: ${periods.ifEmpty { "playlists and liked songs" }})"
                })
                val made = r.list("hopback")
                if (made.isEmpty()) out.println("No Hopback made yet: trackhop hopback new")
                else {
                    out.println()
                    summary(made.first())
                    if (made.size > 1) out.println("${made.size - 1} more made before: trackhop hopback list")
                }
                0
            }
        }
        "new" -> {
            if (!c.asJson) out.println("Reading what you played and looking up the songs' years and covers (this can take a minute)...")
            val picks = ServerWrapped.picksOf(o.all("playlists"))
            val w = api.post("hopback", buildJsonObject {
                o.value("source")?.let { put("source", it) }; o.value("period")?.let { put("period", it) }
                if (picks.isNotEmpty()) put("libraries", ServerWrapped.picksJson(picks))
            }).jsonObject
            if (c.asJson) print(w) else summary(w)
            0
        }
        "list" -> {
            val made = api.get("hopback").jsonObject.list("hopback")
            if (c.asJson) print(JsonArray(made)) else {
                if (made.isEmpty()) out.println("No Hopback made yet: trackhop hopback new")
                made.forEach { w -> out.println("${w.s("id")}  ${w.s("eyebrow")}  ${w.list("services").joinToString(" + ") { it.s("name").orEmpty() }.ifEmpty { "playlists" }}${w.list("topArtists").firstOrNull()?.let { "  top: ${it.s("name")}" } ?: ""}") }
            }
            0
        }
        "show" -> {
            val id = p.getOrNull(1) ?: "latest"
            val w = api.get("hopback/${enc(id)}").jsonObject
            if (c.asJson) print(w) else summary(w)
            0
        }
        "card" -> {
            val file = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop hopback card <file.png> [<hopback>]")
            val id = p.getOrNull(2) ?: "latest"
            val bytes = api.bytes("GET", "hopback/${enc(id)}/card")
            CliFiles.save(file, bytes)
            if (c.asJson) print(buildJsonObject { put("file", file); put("bytes", bytes.size) }) else out.println("Saved the card to $file.")
            0
        }
        "songs" -> {
            val r = api.get("hopback/${enc(p.getOrNull(1) ?: "latest")}/songs").jsonObject
            if (c.asJson) print(r) else {
                val songs = r.list("songs")
                if (songs.isEmpty()) out.println("No songs kept with this Hopback: it was made from playlists, or before they were kept.")
                songs.forEachIndexed { i, s -> out.println("${(i + 1).toString().padStart(3)}. ${(s["artists"] as? JsonArray).orEmpty().joinToString(", ") { it.str().orEmpty() }} - ${s.s("title")}") }
            }
            0
        }
        "playlist" -> {
            val r = api.post("hopback/${enc(p.getOrNull(1) ?: "latest")}/playlist", buildJsonObject {
                o.value("to")?.let { put("to", c.service(it).s("id")) }; o.value("name")?.let { put("name", it) }
            }).jsonObject
            if (c.asJson) print(r)
            else out.println("Saved as the File playlist ${r.s("file")}." + if (r["transfer"] is JsonObject) " Sending it: trackhop transfers shows how it went." else "")
            0
        }
        "left-out" -> leftOut(api.get("hopback/left-out").jsonObject)
        "leave-out" -> {
            val artist = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop hopback leave-out <artist> [<song title>]")
            leftOut(api.post("hopback/left-out", buildJsonObject { put("artist", artist); p.getOrNull(2)?.let { put("title", it) } }).jsonObject)
        }
        "put-back" -> leftOut(api.send("DELETE", "hopback/left-out/${enc(p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop hopback put-back <entry>"))}").jsonObject)
        "notice" -> {
            when (p.getOrNull(1)) {
                null -> {}
                "on", "off" -> api.send("PATCH", "settings", buildJsonObject { put("hopbackNotice", p[1] == "on") })
                else -> throw Cli.Failure(2, "usage: trackhop hopback notice [on|off]")
            }
            val on = api.get("settings").jsonObject.b("hopbackNotice")
            if (c.asJson) print(buildJsonObject { put("hopbackNotice", on) }) else out.println("A notice once a month that last month's Hopback can be made: ${if (on) "on" else "off"}.")
            0
        }
        else -> throw Cli.Failure(2, "usage: trackhop hopback [new|list|show|card|songs|playlist|left-out|leave-out|put-back|notice]. See: trackhop help hopback")
    }

    private fun leftOut(r: JsonObject): Int {
        if (c.asJson) print(r) else {
            val list = r.list("leftOut")
            if (list.isEmpty()) out.println("Nothing is left out of your Hopback.")
            list.forEach { e -> out.println("${e.s("id")}  ${e.s("artist")}${e["title"].str()?.let { " - $it" } ?: " (every song)"}") }
        }
        return 0
    }

    private fun plays(n: Int) = if (n == 1) "1 play" else "$n plays"

    private fun summary(w: JsonObject) {
        out.println("${w.s("eyebrow")}  (${w.s("from")}, id ${w.s("id")})")
        w["age"].str()?.let { age -> out.println("Musical age $age${w["bornIn"].str()?.let { ": you listen like someone born in $it" } ?: ""}") }
        w["covered"].str()?.let { out.println(it) }
        val artists = w.list("topArtists")
        if (artists.isNotEmpty()) {
            out.println("Top artists:")
            artists.forEachIndexed { i, a -> out.println("  ${i + 1}. ${a.s("name")}${a.n("plays").takeIf { it > 0 }?.let { "  (${plays(it)})" } ?: ""}") }
        }
        val songs = w.list("topTracks")
        if (songs.isNotEmpty()) {
            out.println("Top songs:")
            songs.forEachIndexed { i, s -> out.println("  ${i + 1}. ${s.s("artist")} - ${s.s("title")}${s.n("plays").takeIf { it > 0 }?.let { "  (${plays(it)})" } ?: ""}") }
        }
        val decades = w.list("decades")
        if (decades.isNotEmpty()) out.println("Decades: " + decades.joinToString(", ") { "${it.s("decade")}s ${it.s("percent")}%" })
        listOfNotNull(
            w.n("plays").takeIf { it > 0 }?.let { plays(it) }, w.n("artistCount").takeIf { it > 0 && w["countsExact"].str() != "false" }?.let { "$it artists" }, w["discovery"].str()?.let { "discovery: $it" },
        ).takeIf { it.isNotEmpty() }?.let { out.println(it.joinToString(", ")) }
        (w["change"] as? JsonObject)?.let { ch -> out.println("The month before: ${plays(ch.n("playsBefore"))} (${ServerHopbackMonth.signed(ch.n("difference"))})${ch["topArtistBefore"].str()?.let { ", top artist: $it" } ?: ""}") }
        ServerWrapped.unreadLine(w.n("unread"))?.let { out.println(it) }
        out.println("The card: trackhop hopback card hopback.png ${w.s("id")}")
    }

    // ------------------------------------------------------------------ poster

    private fun poster(serviceAsk: String, playlistAsk: String, o: Cli.Opts): Int {
        val s = c.service(serviceAsk)
        val pl = c.playlist(s.s("id"), playlistAsk)
        val r = api.get("poster?service=${enc(s.s("id"))}&playlist=${enc(pl.s("id"))}" + (o.value("layout")?.let { "&layout=${enc(it)}" } ?: "")).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${r.s("title")}  (${r.s("service")}, ${r.n("trackCount")} songs, ${r.s("layout")})")
        val lineup = (r["lineup"] as? JsonArray).orEmpty().mapNotNull { it.str() }
        if (lineup.isNotEmpty()) out.println(lineup.take(6).joinToString("  ·  "))
        r.list("tracks").forEachIndexed { i, t -> out.println("  ${i + 1}. ${t.s("artist")} - ${t.s("title")}${if (t.b("fromPlays")) "  *" else ""}") }
        out.println(r.s("note") + if (r.n("fromPlays") > 0) " (* the songs from your plays)" else "")
        r["palette"]?.jsonObject?.let { pa -> out.println("Colours: ground ${pa.s("ground")} to ${pa.s("groundEnd")}, ink ${pa.s("ink")}, accent ${pa.s("accent")}") }
        out.println("The poster itself: Trackhop's page, Tools, Playlist poster.")
        return 0
    }

    // ------------------------------------------------------------------ followed artists

    private fun kindsLine(k: JsonObject?) = listOf("releases", "concerts", "merch", "records").filter { k?.b(it) == true }.joinToString(", ").ifEmpty { "nothing" }

    private fun followed(p: List<String>, o: Cli.Opts): Int {
        when (p.firstOrNull()) {
            null -> {
                val r = api.get("followed").jsonObject
                if (c.asJson) return print(r).let { 0 }
                val artists = r.list("artists")
                out.println(if (r.b("enabled")) "Looked up every ${r.s("every")}, concerts in ${r.s("country")}; news to ${r.n("channels")} notification channel(s)." else "The scheduled look is off (trackhop followed on).")
                if (artists.isEmpty()) out.println("You follow no artist: trackhop follow <artist>")
                artists.forEach { a -> out.println("  ${a.s("name")}  (${kindsLine(a["kinds"]?.jsonObject)})${if (a.b("muted")) "  muted" else ""}") }
                val latest = r.list("latest")
                if (latest.isNotEmpty()) {
                    out.println("Latest news:")
                    latest.forEach { n -> out.println("  ${n.s("artist")}: ${n.s("kind")}  ${n.s("title")}${n.s("detail").takeIf { it.isNotEmpty() && n.s("kind") == "concerts" }?.let { " ($it)" } ?: ""}  ${n.s("url")}") }
                }
                return 0
            }
            "check" -> {
                val task = api.post("followed/check").jsonObject.s("task")
                return c.followTask(task, o.has("wait"), "Looking up the artists you follow")
            }
            "mute", "unmute" -> {
                val name = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop followed ${p[0]} <artist>") }
                val a = api.send("PATCH", "followed/${enc(name)}", buildJsonObject { put("muted", p[0] == "mute") }).jsonObject
                if (c.asJson) print(a) else out.println(if (a.b("muted")) "${a.s("name")}: muted (still followed)." else "${a.s("name")}: alerts on.")
                return 0
            }
            "on", "off", "daily", "weekly" -> {
                val body = buildJsonObject {
                    when (p[0]) { "on" -> put("enabled", true); "off" -> put("enabled", false); "daily" -> put("every", "day"); else -> put("every", "week") }
                }
                val r = api.send("PATCH", "followed", body).jsonObject
                if (c.asJson) print(r) else out.println(if (r.b("enabled")) "The look runs every ${r.s("every")}." else "The scheduled look is off.")
                return 0
            }
            else -> throw Cli.Failure(2, "usage: trackhop followed [check|mute|unmute|on|off|daily|weekly]. See: trackhop help followed")
        }
    }

    private fun follow(name: String, o: Cli.Opts): Int {
        val kinds = o.value("kinds")?.let { k -> ServerAlerts.kinds(k) ?: throw Cli.Failure(2, "--kinds is a list of releases, concerts, merch, records") }
        val r = api.post("followed", buildJsonObject {
            put("name", name)
            if (kinds != null) { put("releases", kinds.releases); put("concerts", kinds.concerts); put("merch", kinds.merch); put("records", kinds.records) }
        }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        val a = r["artist"]?.jsonObject
        out.println(if (r.b("followed")) "Following ${a?.s("name")} (${kindsLine(a?.get("kinds")?.jsonObject)})." else "${a?.s("name")} is followed already.")
        return 0
    }

    private fun unfollow(name: String): Int {
        val r = api.send("DELETE", "followed/${enc(name)}").jsonObject
        if (c.asJson) print(r) else out.println("No longer following ${r.s("unfollowed")}.")
        return 0
    }
}
