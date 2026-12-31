package com.xlollx.songport.server

import com.xlollx.songport.sync.WantedFolder
import com.xlollx.songport.notify.Notify
import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.NamePatterns
import com.xlollx.songport.sync.NewReleases
import com.xlollx.songport.providers.NewReleasesProvider
import com.xlollx.songport.sync.OpenOn
import com.xlollx.songport.sync.PlaylistFiles
import com.xlollx.songport.sync.TrackLinks
import com.xlollx.songport.sync.UsageStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.ZoneId

/**
 * The rest of the page through /api/v1: the File playlists (delete, a .zip of several, how names in
 * imported files are read, #49), the set-up file brought back in, the webhook's settings, the
 * notification channels, the settings the page offers, a search on a service, a track carried from
 * one service to another, the Tools (duplicates, export, numbers), the background tasks and, for the
 * admin, the log. Each with the page's own checks and permissions.
 */
internal fun Web.apiMore(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    fun body(): JsonObject? = apiJson(ex)
    fun badJson() = error(400, "Send JSON (see GET /api/v1/openapi.json).")
    when {
        // ---------------------------------------------------------------- files
        // Before files/<name>: the playlist files all end in .csv, so these names are never one.
        rest == listOf("files", "settings") && method == "GET" -> json(200, fileSettings())
        rest == listOf("files", "settings") && (method == "PUT" || method == "PATCH") -> {
            val b = body() ?: return true.also { badJson() }
            val patterns = (b["patterns"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: b.text("patterns")?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
            patterns?.forEachIndexed { i, l -> NamePatterns.compile(l).exceptionOrNull()?.let { return true.also { _ -> error(400, "Pattern ${i + 1}: ${it.message}") } } }
            val layout = b.text("layout")?.uppercase()?.let { l ->
                PlaylistFiles.NameLayout.entries.firstOrNull { it.name == l } ?: return true.also { error(400, "\"layout\" is one of ${PlaylistFiles.NameLayout.entries.joinToString(", ") { it.name }}.") }
            }
            if (layout == PlaylistFiles.NameLayout.CUSTOM && (patterns ?: env.store.data.settings.fileNamePatterns).isEmpty()) return true.also { error(400, "CUSTOM needs at least one pattern.") }
            env.store.updateSettings { s -> s.copy(fileNameLayout = layout?.name ?: s.fileNameLayout, fileNamePatterns = patterns ?: s.fileNamePatterns) }
            json(200, fileSettings())
        }
        rest == listOf("files", "try") && method == "POST" -> {
            val b = body() ?: return true.also { badJson() }
            val sample = b.text("sample") ?: return true.also { error(400, "\"sample\" is needed: a line or a path from a playlist file.") }
            val lines = (b["patterns"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: b.text("patterns")?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: env.store.data.settings.fileNamePatterns
            lines.forEachIndexed { i, l -> NamePatterns.compile(l).exceptionOrNull()?.let { return true.also { _ -> error(400, "Pattern ${i + 1}: ${it.message}") } } }
            // Tried only, never saved: PUT files/settings saves.
            val read = NamePatterns.read(sample, NamePatterns.compileAll(lines))
            json(200, buildJsonObject {
                put("matched", read != null)
                read?.let {
                    put("artist", it.artist); put("album", it.album); put("title", it.title)
                    // Only what the pattern read (#92).
                    if (it.composer.isNotEmpty()) put("composer", it.composer)
                    if (it.genre.isNotEmpty()) put("genre", it.genre)
                    if (it.year > 0) put("year", it.year)
                }
            })
        }
        rest == listOf("files", "zip") && method == "POST" -> {
            val b = body() ?: return true.also { badJson() }
            val names = (b["files"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
            val files = csvFiles().filter { names == null || it.name in names || it.nameWithoutExtension in names }
            if (files.isEmpty()) return true.also { error(404, "None of those files is here: see GET /api/v1/files.") }
            ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"Trackhop playlists.zip\"")
            sendBytes(ex, 200, zipOf(files, ExportFormat.of(b.text("format"))), "application/zip")
        }
        rest.size == 3 && rest[0] == "files" && rest[2] == "undo" && method == "POST" -> apiFileUndo(rest[1], json, error)
        rest.size == 2 && rest[0] == "files" && method == "DELETE" -> {
            val f = csvFiles().firstOrNull { it.name == rest[1] || it.nameWithoutExtension == rest[1] } ?: return true.also { error(404, "No such file.") }
            com.xlollx.songport.providers.LocalFilesProvider.delete(env, f.nameWithoutExtension)
            env.log("files", "deleted ${f.name} through the API")
            json(200, buildJsonObject { put("deleted", f.name) })
        }
        // ---------------------------------------------------------------- set-up
        rest == listOf("config") && method == "POST" -> {
            val limit = SetUpFile.limit()
            val read = try { SetUpFile.read(env, ex.requestBody, limit) ?: return true.also { error(413, SetUpFile.tooLarge(limit)) } }
                catch (e: IllegalArgumentException) { return true.also { error(400, e.message ?: "Not a Trackhop configuration file.") } }
            val (snapshot, channels) = when (read) {
                is com.xlollx.songport.data.EncryptedBackup.Plain -> read.snapshot to read.channels
                // An encrypted full backup (1.18): its password in a header; without the feature, a clear word.
                is com.xlollx.songport.data.EncryptedBackup.Locked -> return true.also { read.use { configEncrypted(ex, it, query, json, error) } }
            }
            val s = ConfigBackup.summary(snapshot)
            fun summary(imported: Boolean, paused: Int = 0, missing: List<com.xlollx.songport.plugins.PluginNeeds.Missing>, again: ConfigBackup.Again = ConfigBackup.Again()) = buildJsonObject {
                put("imported", imported)
                // Scheduled syncs written by another device, turned off here so they do not run on both.
                put("paused", paused)
                put("writtenBy", s.writtenBy); put("writtenAt", s.writtenAt)
                // "matches": all of them, as always; "chosenMatches": those a person chose.
                put("syncs", s.syncs); put("matches", s.matches); put("chosenMatches", s.chosen); put("files", s.files); put("runs", s.runs); put("channels", channels.size)
                if (s.plugins > 0) put("plugins", s.plugins)
                // What the file's syncs need and is not here, in words; left out when nothing is.
                FullBackupServer.missingJson(missing)?.let { put("missing", it) }
                FullBackupServer.againJson(env, again)?.let { put("chooseAgain", it) }
            }
            // A dry run says what the file holds, as the page does before its Import button.
            if (query["dryRun"] == "true") return true.also { json(200, summary(false, missing = com.xlollx.songport.plugins.PluginNeeds.missing(env, snapshot, before = true))) }
            val done = ConfigBackup.import(env, snapshot)
            Notify.restore(env, channels)
            env.log("config", "imported ${s.syncs} syncs, ${s.files} files from ${s.writtenBy} through the API")
            json(200, summary(true, done.paused, done.missing, done.again))
        }
        // The set-up with its sign-ins, sealed with the body's password (1.18; Features.hidesCall keeps it hidden without).
        rest == listOf("config", "encrypted") && method == "POST" -> {
            if (unprotected) return true.also { error(403, NEEDS_PASSWORD) }
            val b = body() ?: return true.also { badJson() }
            val password = (b["password"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()
            if (password.length < com.xlollx.songport.data.EncryptedBackup.MIN_PASSWORD) return true.also { error(400, "\"password\" needs at least ${com.xlollx.songport.data.EncryptedBackup.MIN_PASSWORD} characters.") }
            val (file, _) = FullBackupServer.export(env, "$productName $version (API)", history = b.flag("history") == true, password = password.toCharArray(), apiToken = b.flag("apiToken") == true)
            ex.responseHeaders.add("Content-Disposition", "attachment; filename=\"${ConfigBackup.fileName()}\"")
            sendFile(ex, file, "application/json; charset=utf-8")
        }
        // ---------------------------------------------------------------- webhook
        rest == listOf("webhook") && method == "GET" -> json(200, webhookJson())
        rest == listOf("webhook") && (method == "PUT" || method == "PATCH") -> {
            val b = body() ?: return true.also { badJson() }
            val url = b.text("url") ?: if (method == "PATCH") Api.webhook(env) else ""
            if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) return true.also { error(400, "The address starts with http:// or https://.") }
            internalAddressProblem(url)?.let { return true.also { _ -> error(403, it) } }
            val events = (b["events"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
            events?.firstOrNull { it !in Api.EVENTS }?.let { return true.also { _ -> error(400, "Unknown event $it: ${Api.EVENTS.joinToString(", ")}.") } }
            Api.setWebhook(env, url, b.text("secret"), events)
            json(200, webhookJson())
        }
        rest == listOf("webhook") && method == "DELETE" -> {
            Api.setWebhook(env, "", null)
            json(200, webhookJson())
        }
        // ---------------------------------------------------------------- notification channels
        rest == listOf("notifications", "kinds") && method == "GET" -> json(200, buildJsonObject {
            put("events", JsonArray(Notify.Event.entries.map { e -> buildJsonObject { put("key", e.key); put("label", e.label) } }))
            put("kinds", JsonArray(Notify.Kind.entries.map { k ->
                buildJsonObject {
                    put("id", k.id); put("name", k.label); put("help", k.help)
                    put("settings", JsonArray(k.fields.map { f ->
                        buildJsonObject { put("key", f.key); put("label", f.label); put("secret", f.secret); put("optional", f.optional); put("default", f.default); put("address", f.url) }
                    }))
                }
            }))
        })
        rest == listOf("notifications") && method == "POST" -> saveChannel(null, body(), json, error)
        rest.size == 2 && rest[0] == "notifications" && method == "PATCH" -> {
            val old = Notify.channel(env, rest[1]) ?: return true.also { error(404, "No notification channel with that id.") }
            saveChannel(old, body(), json, error)
        }
        rest.size == 2 && rest[0] == "notifications" && method == "DELETE" -> {
            val c = Notify.channel(env, rest[1]) ?: return true.also { error(404, "No notification channel with that id.") }
            Notify.remove(env, c.id)
            env.log("notify", "removed ${c.name} (${c.kind.label}) through the API")
            json(200, buildJsonObject { put("deleted", c.id) })
        }
        // ---------------------------------------------------------------- saved matches
        // The saved matches as a CSV, streamed (Tools › Saved matches › Export): kind, to and q narrow it as the page's filters do.
        rest == listOf("matches", "export") && method == "GET" -> {
            val kind = try { com.xlollx.songport.sync.SavedMatchesCsv.kindOf(query["kind"]) } catch (e: IllegalArgumentException) { return true.also { _ -> error(400, e.message.orEmpty()) } }
            streamSavedMatchesCsv(ex, kind, query["to"]?.trim()?.takeIf { it.isNotEmpty() }, query["q"].orEmpty())
        }
        // Every saved match to one service at once (#95: a library imported anew gave its songs new ids).
        rest == listOf("matches") && method == "DELETE" -> {
            val to = query["to"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "Say which service: ?to= its id (GET /api/v1/services), e.g. to=subsonic.") }
            val service = com.xlollx.songport.data.FileStore.family(to).substringBefore('#')
            val n = com.xlollx.songport.sync.SavedMatches.forgetAllTo(env.store, service)
            env.log("matches", "every saved match to $service forgotten through the API ($n)")
            json(200, buildJsonObject { put("to", service); put("forgotten", n) })
        }
        // ---------------------------------------------------------------- settings
        rest == listOf("settings") && method == "GET" -> json(200, settingsJson())
        rest == listOf("settings") && (method == "PATCH" || method == "PUT") -> {
            val b = body() ?: return true.also { badJson() }
            b.text("theme")?.let { t -> if (Theme.ALL.none { it.first == t }) return true.also { error(400, "\"theme\" is one of ${Theme.ALL.joinToString(", ") { it.first }}.") } }
            b.text("style")?.let { t -> if (!Look.accepts(t)) return true.also { error(400, "\"style\" is one of ${Look.STYLES.joinToString(", ") { it.first }}.") } }
            val schedule = b.text("backupSchedule")?.uppercase()?.let { s ->
                Schedule.entries.firstOrNull { it.name == s && it in listOf(Schedule.MANUAL, Schedule.DAILY, Schedule.WEEKLY) }
                    ?: return true.also { error(400, "\"backupSchedule\" is manual, daily or weekly.") }
            }
            // An assistant's change ([Mcp]): it points Trackhop at no folder out of the place set for that.
            if (query["inBase"] == "true") Mcp.FOLDERS.mapNotNull { b.text(it)?.trim() }.firstOrNull { it.isNotEmpty() && !WatchedFolderServer.inBase(it) }
                ?.let { return true.also { _ -> error(400, "$it is not in ${WatchedFolderServer.base ?: "a place set for that"} (${WatchedFolderServer.BASE}): an assistant chooses only a folder in there, the user any on the Trackhop page.") } }
            val folder = if (b.containsKey("backupFolder")) b.text("backupFolder").orEmpty() else null
            folder?.takeIf { it.isNotEmpty() }?.let { f -> backupFolderProblem(f, env.store.data.settings.backupFolder)?.let { return true.also { _ -> error(400, it) } } }
            val keepDays = if (b.containsKey("backupKeepDays")) b.text("backupKeepDays")?.toIntOrNull()?.takeIf { it in 0..BACKUP_KEEP_MOST } ?: return true.also { error(400, "\"backupKeepDays\" is a number of days, up to $BACKUP_KEEP_MOST; 0 keeps every copy.") } else null
            // "Also save to a folder" (Tools › Missing on my server): the folder, its formats, one file per sync.
            val wFolder = if (b.containsKey("wantedFolder")) b.text("wantedFolder").orEmpty().trim() else null
            val touchesWanted = wFolder != null || b.containsKey("wantedFolderFormats") || b.containsKey("wantedFolderPerSync")
            if (touchesWanted && !env.may(Permissions.FOLDERS)) return true.also { error(403, "Folders on the server are not turned on for you: ask the admin.") }
            wFolder?.takeIf { it.isNotEmpty() }?.let { f -> wantedFolderProblem(f, env.store.data.settings.wantedFolder)?.let { return true.also { _ -> error(400, it) } } }
            val wFormats = if (b.containsKey("wantedFolderFormats")) {
                val given = (b["wantedFolderFormats"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: b.text("wantedFolderFormats").orEmpty().split(',')
                val names = given.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                if (names.any { n -> WantedFolder.parseFormats(n).isEmpty() }) return true.also { error(400, "\"wantedFolderFormats\" is some of csv, simple_csv, m3u, text, json, lidarr.") }
                WantedFolder.formatsString(WantedFolder.parseFormats(names.joinToString(",")))
            } else null
            val wPerSync = b.flag("wantedFolderPerSync")
            // The games folder (osu! and Beat Saber as targets): where their files go.
            val gFolder = if (b.containsKey("gamesFolder")) b.text("gamesFolder").orEmpty().trim() else null
            if (gFolder != null && !env.may(Permissions.FOLDERS)) return true.also { error(403, "Folders on the server are not turned on for you: ask the admin.") }
            gFolder?.takeIf { it.isNotEmpty() }?.let { f -> wantedFolderProblem(f, env.store.data.settings.gamesFolder)?.let { return true.also { _ -> error(400, it) } } }
            // The File playlists' watched folder (#267), only read.
            val watch = if (b.containsKey("watchedFolder")) b.text("watchedFolder").orEmpty().trim() else null
            if (watch != null && !env.may(Permissions.FOLDERS)) return true.also { error(403, "Folders on the server are not turned on for you: ask the admin.") }
            watch?.takeIf { it.isNotEmpty() }?.let { f ->
                if (WatchedFolderServer.base != null && WatchedFolderServer.chooses(env) && !WatchedFolderServer.inBase(f)) return true.also { error(400, "Through the API the watched folder is ${WatchedFolderServer.base} (${WatchedFolderServer.BASE}) or one in it; on the page (File playlists) any can be chosen.") }
                WatchedFolderServer.problem(env, f)?.let { return true.also { _ -> error(400, it) } }
                // One of the others may be chosen in the same request.
                if (com.xlollx.songport.sync.FolderWatch.writesIn(env.store.data.settings.let { s -> s.copy(backupFolder = folder ?: s.backupFolder, wantedFolder = wFolder ?: s.wantedFolder, gamesFolder = gFolder ?: s.gamesFolder) }, f)) return true.also { error(400, tx("fwatch_own")) }
            }
            val openOn = if (b.containsKey("openOn")) openOnId(b.text("openOn").orEmpty()) ?: return true.also { error(400, "\"openOn\" is off or one of ${OpenOn.CHOICES.joinToString { it.id }}.") } else null
            val updates = b.flag("updatesCheck")
            if (updates != null && !seesUpdates()) return true.also { error(403, "The update check is the admin's.") }
            // "Send to Lidarr" (LidarrWeb.kt): the address is checked like the webhook's; the key is only ever written here, never shown.
            val lidarr = LidarrSettings.change(LidarrSettings.read(env), b)
            lidarr.problem?.let { return true.also { _ -> error(lidarr.status, it) } }
            if (b.containsKey("lidarrUrl")) internalAddressProblem(lidarr.config?.url)?.let { return true.also { _ -> error(403, it) } }
            // Among tracks that are the same recording: the album's edition, and on YouTube the song or its video.
            val edition = b.text("edition")?.lowercase(); val media = b.text("media")?.lowercase()
            for ((k, v, words) in listOf(Triple("edition", edition, com.xlollx.songport.model.MatchPolicy.EDITIONS), Triple("media", media, com.xlollx.songport.model.MatchPolicy.MEDIA)))
                if (v != null && v !in words) return true.also { error(400, "\"$k\" is ${words.joinToString(", ")}.") }
            b.text("theme")?.let { Theme.set(env, it) }
            if (b.containsKey("style") || b.containsKey("texture") || b.containsKey("fillCards"))
                Look.set(env, b.text("style") ?: Look.style(env), b.flag("texture") ?: Look.texture(env), b.flag("fillCards") ?: Look.fill(env))
            val isrc = b.flag("isrcLookup")
            val signature = b.flag("descriptionSignature")
            val counts = b.flag("playHistory")
            b.flag("hopbackNotice")?.let { com.xlollx.songport.sync.HopbackNotice.turn(env, it) }
            // The Plex accounts whose own star ratings a sync may change (StarsWeb.kt).
            if (b.containsKey("replaceStars")) {
                val ids = (b["replaceStars"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: b.text("replaceStars").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                try { env.store.update { replaceStars(it, ids) } } catch (e: IllegalArgumentException) { return true.also { error(400, e.message.orEmpty()) } }
            }
            env.store.updateSettings { s ->
                s.copy(
                    backupSchedule = schedule ?: s.backupSchedule, backupFolder = folder ?: s.backupFolder, backupKeepDays = keepDays ?: s.backupKeepDays,
                    wantedFolder = wFolder ?: s.wantedFolder, gamesFolder = gFolder ?: s.gamesFolder, wantedFolderFormats = wFormats ?: s.wantedFolderFormats, wantedFolderPerSync = wPerSync ?: s.wantedFolderPerSync,
                    isrcLookup = isrc ?: s.isrcLookup, descriptionSignature = signature ?: s.descriptionSignature,
                    playHistory = counts ?: s.playHistory, edition = edition ?: s.edition, media = media ?: s.media, openOn = openOn ?: s.openOn,
                )
            }
            if (touchesWanted) WantedFolderServer.run(env)
            watch?.let { setWatchedFolder(it) }
            updates?.let { Updates.setEnabled(it) }
            b.flag("siteNotices")?.let { setSiteNotices(it) }
            lidarr.config?.let { LidarrSettings.save(env, it) }
            json(200, settingsJson())
        }
        // "Remove the sentence from my playlists" (Settings): "Synced with Trackhop" taken off the end of the descriptions it was added to, as a task; the setting is turned off too.
        rest == listOf("settings", "descriptionSignature", "remove") && method == "POST" -> {
            val task = SignatureServer.startRemoval(env) ?: return true.also { error(409, "The line is already being taken off: see GET /api/v1/tasks.") }
            json(202, buildJsonObject { put("task", task.id) })
        }
        // "Delete the copies kept" (Settings): the monthly copies of the servers' play counts.
        rest == listOf("settings", "playHistory", "copies") && method == "DELETE" ->
            json(200, buildJsonObject { put("deleted", com.xlollx.songport.sync.PlayHistory.deleteAll(env)) })
        // "Check now" (Settings › Updates): asks GitHub at once, as the page's button does; the admin's, and only while the check is on.
        rest == listOf("updates", "check") && method == "POST" -> {
            if (!seesUpdates()) return true.also { error(403, "The update check is the admin's.") }
            if (!Updates.enabled) return true.also { error(409, "The update check is off: turn it on first (PATCH /api/v1/settings with updatesCheck: true; not possible when SONGPORT_UPDATE_CHECK=false).") }
            val answered = runBlocking { Updates.check() }
            val a = Updates.available()
            json(200, buildJsonObject {
                put("answered", answered); put("version", Updates.version)
                put("checkedAt", Updates.checkedAt.takeIf { it > 0 }); put("latest", a?.version); put("url", a?.url)
            })
        }
        // ---------------------------------------------------------------- services
        rest.size == 2 && rest[0] == "services" && method == "GET" -> {
            val p = Providers.byId(rest[1]) ?: return true.also { error(404, "No service with that id: see GET /api/v1/services.") }
            json(200, serviceJson(p))
        }
        // "Reconnect": the session renewed now; when it cannot be, the account is signed out and "signIn" says where to sign in again.
        rest.size == 3 && rest[0] == "services" && rest[2] == "reconnect" && method == "POST" -> {
            val p = Providers.byId(rest[1])?.takeIf { it.id in env.store.data.settings.connectors } ?: return true.also { error(404, "No service with that id: see GET /api/v1/services.") }
            val done = runBlocking { SessionsKeepAlive.reconnect(env, p) }
            json(200, buildJsonObject {
                put("renewed", done.renewed); put("signedOut", done.signedOut); put("message", done.message)
                if (done.signedOut) put("signIn", "${env.baseUrl}/connectors/${java.net.URLEncoder.encode(p.id, "UTF-8")}")
            })
        }
        // Signing in with the browser: how it stands; POST opens the window, or ends it ({"done": true}, {"cancel": true}).
        rest.size == 3 && rest[0] == "services" && rest[2] == "signin" && (method == "GET" || method == "POST") -> browserSignInApi(rest[1], method, ::body, json, error)
        // YouTube Music (web): the profiles (own channel, brand accounts) the account can act as, with how
        // much music each holds and which one the music seems to be on; POST picks one.
        rest.size == 3 && rest[0] == "services" && rest[2] == "channels" && method == "GET" -> {
            val p = connected(rest[1], error) ?: return true
            if (p !is YtmServerProvider) return true.also { error(400, "Only YouTube Music (web) has profiles to choose from.") }
            val list = runCatching { runBlocking { p.channels(env, library = query["library"] != "false") } }
                .getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            val better = p.betterChannel(env, list)
            json(200, buildJsonObject {
                put("current", p.channel(env).orEmpty())
                put("suggested", better?.id)
                put("channels", JsonArray(list.map { c ->
                    buildJsonObject {
                        put("id", c.id); put("name", c.name); put("byline", c.byline); put("own", c.id.isEmpty()); put("selected", c.selected)
                        put("playlists", c.playlists.takeIf { it >= 0 }); put("likedSongs", c.likedSongs.takeIf { it >= 0 })
                    }
                }))
            })
        }
        rest.size == 3 && rest[0] == "services" && rest[2] == "channels" && method == "POST" -> {
            val p = connected(rest[1], error) ?: return true
            if (p !is YtmServerProvider) return true.also { error(400, "Only YouTube Music (web) has profiles to choose from.") }
            val b = body() ?: return true.also { badJson() }
            val id = b.text("id")?.trim() ?: return true.also { error(400, "\"id\" is needed: a profile's id from GET, \"\" for the account's own channel.") }
            val list = runCatching { runBlocking { p.channels(env) } }.getOrElse { emptyList() }
            val c = list.firstOrNull { it.id == id }
            if (c == null && id.isNotEmpty()) return true.also { error(404, "No profile with that id on this account: see GET.") }
            runCatching { runBlocking { p.setChannel(env, id, c?.name) } }
                .getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, buildJsonObject { put("current", id); put("name", c?.name) })
        }
        // Deezer (web) on a Family account: the profiles, and the one the account acts as (#82).
        rest.size == 3 && rest[0] == "services" && rest[2] == "profile" && (method == "GET" || method == "PUT") -> {
            val p = connected(rest[1], error) ?: return true
            val dz = p as? DeezerWebServerProvider ?: return true.also { error(400, "${p.label(env)} has no profiles: only Deezer (web) on a Family account.") }
            val chosen = if (method == "PUT") {
                val b = body() ?: return true.also { badJson() }
                val want = b.text("profile") ?: return true.also { error(400, "\"profile\" is the profile's id or name: see GET.") }
                runCatching { runBlocking { dz.setProfile(env, want) } }.getOrElse { return true.also { _ -> error(409, it.message ?: it.javaClass.simpleName) } }
            } else null
            val list = runCatching { runBlocking { dz.profiles(env) } }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, buildJsonObject {
                put("family", list.isNotEmpty())
                put("profiles", JsonArray(list.map { pr -> buildJsonObject {
                    put("id", pr.id); put("name", pr.name); put("picture", pr.picture?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("holder", pr.holder); put("selected", if (chosen != null) pr.id == chosen.id else pr.selected)
                } }))
            })
        }
        // A personal server's second address (2.2): {"away": "https://…"}, or null / "" to take it away.
        rest.size == 3 && rest[0] == "services" && rest[2] == "address" && (method == "PUT" || method == "PATCH") -> {
            val p = (connected(rest[1], error) ?: return true) as? com.xlollx.songport.providers.CredentialsProvider
            if (p == null || !p.offersSecondAddress) return true.also { error(400, "Only a personal server reached at an address has a second one.") }
            val b = body() ?: return true.also { badJson() }
            internalAddressProblem(b.text("away"))?.let { return true.also { _ -> error(403, it) } }
            p.setAwayAddress(env, b.text("away"))
            env.log("auth", "${p.id}: second address ${if (p.awayAddress(env) == null) "taken away" else "set"} through the API")
            json(200, serviceJson(p))
        }
        // A server behind an authenticating proxy (#135): {"headers": "Name: value\nName: value"}, or null / "" to take them away.
        // The answer names the headers, never their values.
        rest.size == 3 && rest[0] == "services" && rest[2] == "headers" && (method == "PUT" || method == "PATCH") -> {
            val p = (connected(rest[1], error) ?: return true) as? com.xlollx.songport.providers.CredentialsProvider
            if (p == null || !p.offersExtraHeaders) return true.also { error(400, "Only a personal server reached at an address has extra headers.") }
            val b = body() ?: return true.also { badJson() }
            runCatching { p.setExtraHeaders(env, b.text("headers")) }.exceptionOrNull()?.let { return true.also { _ -> error(400, it.message ?: it.javaClass.simpleName) } }
            env.log("auth", "${p.id}: extra headers ${if (p.extraHeaders(env) == null) "taken away" else "set"} through the API")
            json(200, serviceJson(p))
        }
        rest.size == 3 && rest[0] == "services" && rest[2] == "search" && method == "GET" -> {
            val p = connected(rest[1], error) ?: return true
            val q = query["q"]?.trim().orEmpty().ifEmpty { return true.also { error(400, "Say what to look for: ?q=Artist - Title (or a link).") } }
            val limit = (query["limit"]?.toIntOrNull() ?: 20).coerceIn(1, 100)
            val found = runCatching {
                runBlocking {
                    val asked = ApiPlaylists.asWanted(JsonPrimitive(q)) ?: JsonObject(emptyMap())
                    val src = ApiPlaylists.source(env, asked) ?: Track(id = "", title = q)
                    p.search(env, src).map { it to Matcher.score(src, it) }.sortedByDescending { it.second }.take(limit)
                }
            }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, JsonArray(found.map { (t, score) -> buildJsonObject { ApiPlaylists.track(t).forEach { (k, v) -> put(k, v) }; put("score", score) } }))
        }
        rest.size == 6 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "duplicates" && rest[5] == "remove" && method == "POST" -> {
            val p = connected(rest[1], error) ?: return true
            if (!p.canRemoveTracks) return true.also { error(405, "${p.label(env)} does not let apps remove tracks.") }
            val playlist = rest[3]
            val task = Tasks.start("Remove duplicates", "/tools/dedupe?service=${q(p.id)}&playlist=${q(playlist)}", { env.log("dedupe", it) }, env.owner, env.marks) { t ->
                val n = LibraryTools.removeDuplicates(env, p, playlist) { pr -> t.progress = "${pr.done}/${pr.total}" }
                env.log("dedupe", "${p.label(env)} / $playlist: $n removed")
                "<div class=\"card ok\">Removed $n extra copies.</div>"
            }
            json(202, buildJsonObject { put("task", task.id) })
        }
        rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "duplicates" && method == "GET" -> {
            val p = connected(rest[1], error) ?: return true
            val groups = runCatching { runBlocking { LibraryTools.findDuplicates(env, p, rest[3]) } }
                .getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, buildJsonObject {
                put("extraCopies", groups.sumOf { it.size - 1 })
                put("canRemove", p.canRemoveTracks)
                put("groups", JsonArray(groups.map { g -> buildJsonObject { put("track", trackRef(g.first())); put("copies", g.size); put("ids", buildJsonArray { g.forEach { add(it.id) } }) } }))
            })
        }
        rest.size == 5 && rest[0] == "services" && rest[2] == "playlists" && rest[4] == "export" && method == "GET" -> {
            val p = connected(rest[1], error) ?: return true
            val format = ExportFormat.of(query["format"])
            val (name, tracks) = runCatching {
                runBlocking {
                    val name = (p.libraryEntries(env, false) + p.playlists(env)).firstOrNull { it.id == rest[3] }?.name ?: rest[3]
                    name to p.tracks(env, rest[3])
                }
            }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            val file = name.replace(Regex("""[\\/:*?"<>|]"""), "_") + "." + format.ext
            ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"${file.replace(Regex("[^A-Za-z0-9._ ()-]"), "_")}\"")
            send(ex, 200, format.render(env, name, tracks, { p.trackUrl(env, it.id) }, com.xlollx.songport.data.FileStore.family(p.id)), format.mime)
        }
        rest == listOf("convert") && (method == "GET" || method == "POST") -> {
            val b = if (method == "POST") body() ?: return true.also { badJson() } else JsonObject(emptyMap())
            val to = (b.text("to") ?: query["to"]) ?: return true.also { error(400, "Say on which service: \"to\" (see GET /api/v1/services).") }
            val p = connected(to, error) ?: return true
            val asked: List<JsonElement> = (b["tracks"] as? JsonArray)?.toList()
                ?: listOfNotNull((b["track"] ?: query["track"]?.let { JsonPrimitive(it) }))
            if (asked.isEmpty()) return true.also { error(400, "Say which track: ?track=Artist - Title (or a link), or {\"tracks\": […]}.") }
            val answers = runCatching {
                runBlocking {
                    asked.mapNotNull { ApiPlaylists.asWanted(it) }.map { o ->
                        val src = ApiPlaylists.source(env, o)
                        val hit = src?.let { s -> Matcher.bestScored(s, p.search(env, s)) }
                        buildJsonObject {
                            put("asked", ApiPlaylists.describe(o))
                            put("source", src?.let { trackRef(it) } ?: JsonNull)
                            put("match", hit?.let { ApiPlaylists.track(it.track) } ?: JsonNull)
                            put("score", hit?.score?.let { JsonPrimitive(it) } ?: JsonNull)
                        }
                    }
                }
            }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, if (method == "GET" && b["tracks"] == null) answers.first() else JsonArray(answers))
        }
        // ---------------------------------------------------------------- new releases
        // What the artists of a playlist released lately (Deezer and MusicBrainz, cached a day per artist).
        rest == listOf("releases") && method == "GET" -> {
            val asked = query["playlist"]?.trim().orEmpty().ifEmpty { return true.also { error(400, "Say which playlist: ?service=spotify&playlist=<id> (or ?playlist=spotify:<id>).") } }
            val serviceId = query["service"] ?: asked.substringBefore(':', "").ifEmpty { return true.also { error(400, "Say on which service: ?service= (see GET /api/v1/services).") } }
            val playlistId = if (query["service"] != null) asked else asked.substringAfter(':')
            val p = connected(serviceId, error) ?: return true
            val days = (query["days"] ?: "30").toIntOrNull()?.takeIf { it in 1..365 } ?: return true.also { error(400, "\"days\" is a number of days, 1 to 365 (7, 30 or 90 in the app).") }
            val upcoming = query["upcoming"] == "true"
            val max = (query["artists"]?.toIntOrNull() ?: NewReleases.MAX_ARTISTS).coerceIn(1, 100)
            val (found, tracks) = runCatching {
                runBlocking {
                    val found = NewReleases.find(env, NewReleases.artists(p.tracks(env, playlistId), max), days, upcoming)
                    found to (if (query["tracks"] == "true") NewReleases.tracksOf(env, found.releases) else null)
                }
            }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            json(200, buildJsonObject {
                put("service", p.id); put("playlist", playlistId); put("days", days); put("upcoming", upcoming)
                put("artists", buildJsonArray { found.artists.forEach { add(it) } })
                // Artists neither catalogue answered for now (busy): ask again later.
                put("unanswered", found.unanswered)
                put("releases", JsonArray(found.releases.map { releaseJson(it) }))
                tracks?.let { list -> put("tracks", JsonArray(list.map { trackRef(it) })) }
                // The source of a weekly "New releases" sync (POST /api/v1/syncs with "archive" and "schedule": "weekly").
                put("source", buildJsonObject { put("service", NewReleasesProvider.SERVICE); put("playlist", NewReleasesProvider.id(days, p.id, playlistId)) })
            })
        }
        // ---------------------------------------------------------------- tools and the rest
        // The songs of a personal server (Navidrome, Jellyfin, Emby, Plex) without MusicBrainz tags: read, never written.
        rest == listOf("tools", "mbtags") && method == "GET" -> {
            val able = Providers.connectors().filter { it.matchesByMbid && (!it.requiresAuth || it.isConnected(env)) }
            val asked = query["service"] ?: query["connector"]
            val p = if (asked != null) connected(asked, error) ?: return true
                else able.singleOrNull() ?: return true.also {
                    error(400, if (able.isEmpty()) "No connected service keeps MusicBrainz tags (Navidrome, Jellyfin, Emby, Plex)." else "Say which service: ?service= one of ${able.joinToString(", ") { it.id }}.")
                }
            if (!p.matchesByMbid) return true.also { error(400, "${p.label(env)} does not keep MusicBrainz tags: this is for Navidrome, Jellyfin, Emby and Plex.") }
            val tags = runCatching { runBlocking { LibraryTools.untaggedSongs(env, p) } }
                .getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
            env.log("mbtags", "${p.label(env)}: ${tags.untagged.size} of ${tags.total} songs without MusicBrainz tags")
            json(200, buildJsonObject {
                put("service", p.id)
                put("songs", tags.total)
                put("untagged", tags.untagged.size)
                put("tracks", JsonArray(tags.untagged.map { trackRef(it) }))
                put("guide", LibraryTools.PICARD_GUIDE)
            })
        }
        rest == listOf("stats") && method == "GET" -> json(200, statsJson())
        rest == listOf("tasks") && method == "GET" -> json(200, JsonArray(Tasks.all(env.sees).map { t ->
            buildJsonObject {
                put("id", t.id); put("title", t.title); put("done", t.done); put("progress", t.progress)
                put("error", t.error?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        } + env.marks.interrupted().filter { it.kind == RunMarks.TASK }.map { interruptedTask(it) }))
        rest == listOf("log") && method == "GET" -> {
            // One log for the whole server: other people's lines are in it, so it is the admin's.
            if (!env.may(Permissions.ADMIN)) return true.also { error(403, "The log is the admin's.") }
            val n = (query["lines"]?.toIntOrNull() ?: 200).coerceIn(1, 2000)
            json(200, JsonArray(Log.recent().takeLast(n).map { JsonPrimitive(it) }))
        }
        else -> return false
    }
    return true
}

private fun Web.connected(id: String, error: (Int, String) -> Unit): MusicProvider? {
    val p = Providers.byId(id) ?: return null.also { error(404, "No service with that id: see GET /api/v1/services.") }
    if (p.requiresAuth && !p.isConnected(env)) return null.also { error(409, "${p.label(env)} is not connected.") }
    return p
}

/** A new release as the API shows it. */
internal fun releaseJson(r: NewReleases.Release) = buildJsonObject {
    put("artist", r.artist); put("title", r.title); put("type", r.type.name.lowercase()); put("date", r.date)
    put("upcoming", NewReleases.isUpcoming(r))
    put("link", r.link)
    put("deezerId", r.deezerId?.let { JsonPrimitive(it) } ?: JsonNull)
    put("musicbrainzId", r.mbid?.let { JsonPrimitive(it) } ?: JsonNull)
    put("cover", r.cover?.let { JsonPrimitive(it) } ?: JsonNull)
}

internal fun Web.serviceJson(p: MusicProvider) = buildJsonObject {
    put("id", p.id); put("name", p.label(env))
    put("serviceId", p.serviceId); put("slot", p.slot)
    // SoundCloud without an account: public links only, said as it always was.
    val links = p.linkOnly || p.opensPublicLinks && !usable(p)
    put("connected", links || usable(p))
    put("account", p.accountName(env)?.let { JsonPrimitive(it) } ?: JsonNull)
    // What it can do: a script asks before it tries.
    put("canWrite", p.canWrite && !links); put("canCreatePlaylists", p.canCreatePlaylists && !links); put("canRenamePlaylists", p.canRenamePlaylists && !links)
    put("canDeletePlaylists", p.canDeletePlaylists && !links); put("canRemoveTracks", p.canRemoveTracks && !links); put("linkOnly", links); put("canSetCover", p.canSetCover && !links)
    // YouTube (official API): the day's quota this Trackhop used.
    quotaJson(p)?.let { put("quota", it) }
    // A personal server's addresses (2.2): the second one, away from home, and the one requests go to now.
    if (p is com.xlollx.songport.providers.CredentialsProvider && p.offersSecondAddress && p.isConnected(env)) {
        put("awayAddress", p.awayAddress(env)?.let { JsonPrimitive(it) } ?: JsonNull)
        put("addressInUse", p.addressInUse(env)?.let { JsonPrimitive(it) } ?: JsonNull)
    }
    // Its extra headers (#135): the names only, the values stay with its sign-in.
    if (p is com.xlollx.songport.providers.CredentialsProvider && p.offersExtraHeaders && p.isConnected(env)) {
        put("extraHeaders", JsonArray(p.extraHeaderNames(env).map { JsonPrimitive(it) }))
    }
}

private fun Web.fileSettings() = buildJsonObject {
    put("layout", PlaylistFiles.NameLayout.of(env.store.data.settings.fileNameLayout).name)
    put("layouts", buildJsonArray { PlaylistFiles.NameLayout.entries.forEach { add(it.name) } })
    put("patterns", buildJsonArray { env.store.data.settings.fileNamePatterns.forEach { add(it) } })
}

private fun Web.webhookJson() = buildJsonObject {
    put("url", Api.webhook(env))
    // Whether one is set, never the secret itself.
    put("secret", Api.hasSecret(env))
    put("events", buildJsonArray { Api.EVENTS.filter { it in Api.events(env) }.forEach { add(it) } })
    put("available", buildJsonArray { Api.EVENTS.forEach { add(it) } })
}

private fun Web.settingsJson() = buildJsonObject {
    val s = env.store.data.settings
    put("theme", Theme.of(env))
    put("style", Look.style(env)); put("texture", Look.texture(env)); put("fillCards", Look.fill(env))
    put("backupSchedule", s.backupSchedule.name.lowercase())
    if (env.may(Permissions.FOLDERS)) {
        put("backupFolder", s.backupFolder)
        put("backupKeepDays", s.backupKeepDays)
        put("wantedFolder", s.wantedFolder)
        put("gamesFolder", s.gamesFolder)
        put("watchedFolder", s.watchedFolder)
        WatchedFolderServer.base?.let { put("foldersBase", it.path) }
        if (s.watchedFolder.isNotBlank()) put("watchedFolderState", WatchedFolderServer.json(env))
        put("wantedFolderFormats", buildJsonArray { WantedFolder.parseFormats(s.wantedFolderFormats).let { f -> WantedFolder.FORMATS.filter { it in f }.forEach { add(it.name.lowercase()) } } })
        put("wantedFolderPerSync", s.wantedFolderPerSync)
        put("wantedFolderProblem", WantedFolderServer.problem(env).orEmpty())
    }
    put("fileNameLayout", PlaylistFiles.NameLayout.of(s.fileNameLayout).name)
    put("fileNamePatterns", buildJsonArray { s.fileNamePatterns.forEach { add(it) } })
    if (seesUpdates()) put("updatesCheck", Updates.enabled)
    put("siteNotices", ServerNotices.on(env))
    put("openOn", s.openOn)
    put("descriptionSignature", s.descriptionSignature)
    put("isrcLookup", s.isrcLookup)
    // Among tracks that are the same recording, for the syncs that say nothing themselves: the album's edition, and on YouTube the song or its video.
    put("edition", s.edition)
    put("media", s.media)
    put("playHistory", s.playHistory)
    put("hopbackNotice", s.hopbackNotice)
    put("replaceStars", buildJsonArray { s.starsReplace.sorted().forEach { add(it) } })
    put("playHistoryCopies", com.xlollx.songport.sync.PlayHistory.count(env))
    // Send to Lidarr: the address and the choices, and only whether the API key is set (never the key).
    LidarrSettings.putInto(env, this)
}

/**
 * On a shared server, why someone who is not the admin may not have the server call [url]: it is this
 * machine itself or a link-local address (a cloud's metadata service, 169.254.169.254). Null when it
 * may, and for a name that does not resolve (the call fails by itself). The admin and a single-user
 * server are never asked.
 */
internal fun Web.internalAddressProblem(url: String?): String? {
    if (sharedRoot == null) return null
    return internalAddress(url)?.let { "$it is the server's own address or a link-local one: on a shared server only the admin can use it." }
}

/** The host of [url] when it is this machine itself or a link-local address; null for any other, and for a name that does not resolve. */
internal fun internalAddress(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val u = url.trim().let { if ("://" in it) it else "http://$it" }
    val host = runCatching { java.net.URI(u).host }.getOrNull()?.removePrefix("[")?.removeSuffix("]")?.takeIf { it.isNotEmpty() } ?: return null
    val all = runCatching { java.net.InetAddress.getAllByName(host) }.getOrNull() ?: return null
    return host.takeIf { all.any { it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress } }
}

/** [internalAddressProblem] of the first of a notification channel's settings that is an address. */
internal fun Web.internalAddressProblem(c: Notify.Channel): String? =
    c.values.values.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }.firstNotNullOfOrNull { internalAddressProblem(it) }

/** Why [folder] cannot take the backups' copies, or null when it can (the page's own checks). [now]: the one chosen already. */
internal fun Web.backupFolderProblem(folder: String, now: String): String? {
    if (!env.may(Permissions.FOLDERS)) return "Folders on the server are not turned on for you: ask the admin."
    // Before anything is said of what there is on the server.
    WatchedFolderServer.outside(env, folder, now)?.let { return it }
    if (!java.io.File(folder).isDirectory) return "$folder is not a folder here."
    WatchedFolderServer.taken(env, folder)?.let { return it }
    return sharedRootProblem(folder)
}

/** On a server shared by several people, nobody uses the others' part of the data volume. */
internal fun Web.sharedRootProblem(folder: String): String? {
    // On a server shared by several people, nobody copies files into the others' part of the data volume.
    if (sharedRoot != null) {
        val f = java.io.File(folder).canonicalFile
        if (f.startsWith(sharedRoot.canonicalFile) && !f.startsWith(env.dataDir.canonicalFile)) return "$folder is part of Trackhop's own data: choose another folder, such as /backups/${account?.name ?: "you"}."
    }
    return null
}

private fun Web.saveChannel(old: Notify.Channel?, b: JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    if (b == null) return error(400, "Send JSON: {\"kind\": \"ntfy\", \"name\": \"…\", \"settings\": {…}} (see GET /api/v1/notifications/kinds).")
    val kind = (b.text("kind")?.let { Notify.Kind.of(it) ?: return error(400, "Unknown kind: see GET /api/v1/notifications/kinds.") }) ?: old?.kind
        ?: return error(400, "\"kind\" is needed: see GET /api/v1/notifications/kinds.")
    val events = (b["events"] as? JsonArray)?.map { e ->
        Notify.Event.of((e as? JsonPrimitive)?.contentOrNull) ?: return error(400, "Unknown event: ${Notify.Event.entries.joinToString(", ") { it.key }}.")
    }?.toSet() ?: old?.events ?: Notify.Event.entries.toSet()
    val given = (b["settings"] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
    // A change keeps what it does not name; a secret left out keeps its value (Notify.build).
    val values = kind.fields.associate { f -> f.key to (given[f.key] ?: if (f.secret) "" else old?.takeIf { it.kind == kind }?.value(f.key) ?: f.default) }
    val c = Notify.build(old?.id ?: Notify.newId(), kind, b.text("name") ?: old?.name ?: kind.label, b.flag("enabled") ?: old?.enabled ?: true, events, values, old)
        .getOrElse { return error(400, it.message ?: "Not saved.") }
    internalAddressProblem(c)?.let { return error(403, it) }
    Notify.put(env, c)
    env.log("notify", "${if (old == null) "added" else "changed"} ${c.name} (${c.kind.label}) through the API")
    json(if (old == null) 201 else 200, Notify.shown(c))
}

private fun Web.statsJson() = buildJsonObject {
    val s = UsageStats.compute(env.store.data, System.currentTimeMillis(), ZoneId.systemDefault())
    put("runs", s.runs); put("since", s.sinceEpoch); put("historyCapped", s.historyCapped)
    put("added", s.added); put("addedThisMonth", s.addedThisMonth); put("syncs", s.syncs)
    put("secondsSaved", s.secondsSaved)
    put("matchFound", s.matchFound); put("matchSearched", s.matchSearched)
    put("matchPercent", s.matchPercent?.let { JsonPrimitive(it) } ?: JsonNull)
    put("busiestRoute", s.route?.let { r -> buildJsonObject { put("source", r.sourceProvider); put("target", r.targetProvider); put("runs", r.runs); put("added", r.added) } } ?: JsonNull)
    put("biggestPlaylist", s.longest?.let { l -> buildJsonObject { put("syncId", l.jobId); put("name", l.name); put("tracks", l.tracks) } } ?: JsonNull)
    put("topArtists", JsonArray(s.topArtists.map { a -> buildJsonObject { put("name", a.name); put("tracks", a.tracks) } }))
}

/** [files] in one .zip, each in [format], names made unique. */
internal fun zipOf(files: List<java.io.File>, format: ExportFormat): ByteArray {
    val bytes = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bytes).use { zip ->
        val used = HashSet<String>()
        files.forEach { f ->
            val text = if (format == ExportFormat.CSV) f.readText() else format.encode(f.nameWithoutExtension, CsvCodec.parse(f.readText()))
            var entry = "${f.nameWithoutExtension}.${format.ext}"
            var n = 2
            while (!used.add(entry)) entry = "${f.nameWithoutExtension} (${n++}).${format.ext}"
            zip.putNextEntry(java.util.zip.ZipEntry(entry))
            zip.write(text.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

/**
 * The password of an encrypted file, as the request carries it, in the order to try: the
 * `X-Backup-Password-Base64` header (the Base64 of its UTF-8 bytes: any language's password, through
 * any client), else `X-Backup-Password`. The server reads a header's bytes as Latin-1: UTF-8 sent
 * raw (curl) is read back first, then the header as it came (the old way).
 */
internal fun backupPasswords(plain: String?, base64: String?): List<String> {
    if (!base64.isNullOrBlank()) return listOfNotNull(runCatching { String(java.util.Base64.getDecoder().decode(base64.trim()), Charsets.UTF_8) }.getOrNull())
    if (plain.isNullOrEmpty()) return emptyList()
    return listOf(String(plain.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8), plain).distinct()
}

/**
 * `POST /config` with an encrypted file: its password in the `X-Backup-Password` header (never in
 * the address, where logs keep it); `replacesDevice=true` keeps the file's scheduled syncs on,
 * `replaceSignIns=true` replaces the sign-ins already here, `dryRun=true` only says what it holds.
 */
private fun Web.configEncrypted(ex: HttpExchange, file: com.xlollx.songport.data.EncryptedBackup.Locked, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    if (!Features.v2) return error(400, FullBackupServer.NEWER)
    val tries = backupPasswords(ex.requestHeaders.getFirst("X-Backup-Password"), ex.requestHeaders.getFirst("X-Backup-Password-Base64"))
    if (tries.isEmpty()) return error(400, "This file is encrypted: send its password in the X-Backup-Password header.")
    val opened = try {
        try {
            FullBackupServer.open(env, file, tries.first().toCharArray())
        } catch (e: com.xlollx.songport.data.EncryptedBackup.WrongPassword) {
            FullBackupServer.open(env, file, (tries.getOrNull(1) ?: throw e).toCharArray())
        }
    } catch (e: IllegalArgumentException) {
        return error(400, e.message ?: "Not a Trackhop configuration file.")
    }
    val s = ConfigBackup.summary(opened.snapshot)
    val web = opened.secrets.web
    fun summary(imported: Boolean, done: FullBackupServer.Imported? = null) = buildJsonObject {
        put("imported", imported)
        put("encrypted", true)
        put("paused", done?.summary?.paused ?: 0)
        put("writtenBy", s.writtenBy); put("writtenAt", s.writtenAt)
        put("syncs", s.syncs); put("matches", s.matches); put("chosenMatches", s.chosen); put("files", s.files); put("runs", s.runs); put("channels", opened.channels.size)
        if (s.plugins > 0) put("plugins", s.plugins)
        FullBackupServer.missingJson(done?.summary?.missing ?: com.xlollx.songport.plugins.PluginNeeds.missing(env, opened.snapshot, before = true))?.let { put("missing", it) }
        done?.let { FullBackupServer.againJson(env, it.summary.again) }?.let { put("chooseAgain", it) }
        put("signIns", opened.secrets.count)
        opened.secrets.server?.let { put("webhook", !it["webhook"].isNullOrEmpty()); put("apiToken", !it["token"].isNullOrEmpty()) }
        put("webSignIns", web?.accounts?.size ?: 0)
        // A phone's Bridge sessions (or cookies this person may not use) are left out here.
        put("webUsable", web == null || web.platform == FullBackupServer.webHere(env))
        put("conflicts", kotlinx.serialization.json.JsonArray(opened.conflicts.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        if (done != null) { put("restored", done.restored.signIns); put("kept", done.restored.kept.size); put("webSkipped", done.restored.webSkipped) }
    }
    if (query["dryRun"] == "true") return json(200, summary(false))
    val done = FullBackupServer.import(env, opened, replacesDevice = query["replacesDevice"] == "true", replaceSignIns = query["replaceSignIns"] == "true", channels = true) { internalAddressProblem(it) != null }
    json(200, summary(true, done))
}

/** A tool a restart of Trackhop cut short ([RunMarks]), as the tasks' calls give it: ended, with that as its error. */
internal fun interruptedTask(m: RunMarks.Mark): JsonObject = buildJsonObject {
    put("id", m.id); put("title", m.title); put("done", true); put("progress", RunMarks.TEXT)
    put("error", "${RunMarks.TEXT} of Trackhop: it did not finish and is not started again by itself. Start it again when you want.")
    put("interrupted", true)
    put("finished", JsonNull)
}
