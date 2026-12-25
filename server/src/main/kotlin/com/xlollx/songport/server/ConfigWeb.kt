package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.server.Html.h
import java.io.File

/** The size of a set-up brought back in. */
internal object SetUpFile {
    /**
     * The largest one read: it holds every File playlist with its dated copies, so it can pass the 20 MB
     * of the other forms by far, and what this server wrote it must take back. An eighth of the [memory]
     * Trackhop may use: bringing one in takes up to twice its size, or four times when it is all one
     * playlist (measured), and in Docker a server out of memory stops. Never less than the 20 MB read
     * before 2.5.0 and what the file has gained since.
     */
    fun limit(memory: Long = Runtime.getRuntime().maxMemory()): Int = (memory / 8).coerceIn(24_000_000L, 256_000_000L).toInt()

    fun tooLarge(limit: Int = limit()) = "This file is too large for the memory Trackhop has here, which reads files up to ${limit / 1_000_000} MB. " +
        "Give Trackhop more memory, or make the file smaller: the File playlists weigh the most, so where it was saved delete the copies you do not need and save it again."

    /** Where a file waits while it is read or sent; what an earlier one left there goes. */
    fun dir(env: ServerEnv): File = LibraryUploads.dir(env).also { LibraryUploads.budget(it) }

    fun temporary(env: ServerEnv): File = File.createTempFile("set-up-", ".part", dir(env))

    /** The plain set-up of this server, whole on disk before any of it is sent (the caller deletes it). */
    fun plain(env: ServerEnv, writtenBy: String, history: Boolean): File {
        val file = temporary(env)
        try { file.outputStream().use { ConfigBackup.write(env, it, writtenBy, history) } } catch (e: Throwable) { file.delete(); throw e }
        return file
    }

    /** The set-up [input] brings, through the disk; null when it is larger than [limit]. Throws as [EncryptedBackup.read] does. */
    fun read(env: ServerEnv, input: java.io.InputStream, limit: Int = limit()): EncryptedBackup.Read? {
        val file = temporary(env)
        try {
            val read = file.outputStream().use { out ->
                val piece = ByteArray(64 * 1024)
                var n = 0L
                while (n <= limit) { val k = input.read(piece); if (k < 0) break; n += k; out.write(piece, 0, k) }
                n
            }
            return if (read > limit) null else EncryptedBackup.read(file, dir(env))
        } finally {
            file.delete()
        }
    }
}

/** The form of POST /tools/config that brings a file: its fields, and the [file] as read; null without one. */
internal class SetUpForm(val fields: Map<String, String>, val name: String, val file: Result<EncryptedBackup.Read>?)

/** That form, its file onto disk as it arrives and off it before the answer; null: answered already. */
internal fun Web.setUpUpload(ex: com.sun.net.httpserver.HttpExchange, type: String): SetUpForm? {
    val limit = SetUpFile.limit()
    val dir = SetUpFile.dir(env)
    val parts = try {
        MultipartToDisk.read(type, ex.requestBody, dir, limit.toLong())
    } catch (e: MultipartToDisk.TooLarge) {
        send(ex, 413, page("Too large", """<p>${SetUpFile.tooLarge(limit)}</p><p><a class="button secondary" href="/tools/backup">Backup &amp; restore</a></p>"""))
        return null
    } catch (e: Exception) {
        // Cut short (the browser closed, the network dropped): nothing of it is read.
        runCatching { redirect(ex, "/tools/backup?err=${q("The upload stopped before the end, so nothing was read: try again.")}") }
        return null
    }
    try {
        val f = parts.files["file"]
        return SetUpForm(parts.fields, f?.name.orEmpty(), f?.let { runCatching { EncryptedBackup.read(it.file, dir) } })
    } finally {
        parts.files.values.forEach { it.file.delete() }
    }
}

/**
 * Tools › Configuration: the whole set-up as a .trackhop file (ConfigBackup, as the app's
 * Settings › Configuration), downloaded, or brought in from another Trackhop (the app, Docker,
 * Desktop): the file is read and summed up first, then imported on confirmation.
 */
internal fun Web.configPage(r: Web.Req) {
    if (r.method == "GET" && r.query["download"] != null) {
        return attachment(r, ConfigBackup.fileName(), SetUpFile.plain(env, "$productName $version", history = r.query["history"] == "on"), "application/json")
    }
    if (r.method == "POST") {
        when (r.form["action"]) {
            // 1.18 (Features.v2): the same file with the sign-ins, sealed with the password typed twice.
            "encrypted" -> {
                if (!Features.v2) return redirect(r.ex, "/tools/backup")
                if (unprotected) return redirect(r.ex, "/tools/backup?err=${q(NEEDS_PASSWORD)}")
                if (!ownerHere(r)) return redirect(r.ex, "/tools/backup?err=${q(LocalOwner.NEEDED)}")
                val password = r.form["password"].orEmpty()
                val problem = EncryptedBackup.passwordProblem(password.toCharArray(), r.form["password2"].orEmpty().toCharArray())
                if (problem != null) return redirect(r.ex, "/tools/backup?err=${q(if (problem == EncryptedBackup.PasswordProblem.SHORT) "The password needs at least ${EncryptedBackup.MIN_PASSWORD} characters." else "The two passwords are not the same.")}")
                val (file, _) = FullBackupServer.export(env, "$productName $version", history = r.form["history"] == "on", password = password.toCharArray(), apiToken = r.form["apiToken"] == "on")
                return attachment(r, ConfigBackup.fileName(), file, "application/json")
            }
            "unlock" -> {
                if (!Features.v2) return redirect(r.ex, "/tools/backup?err=${q(FullBackupServer.NEWER)}")
                val (name, file) = Pending.takeLocked(r.form["pending"].orEmpty()) ?: return redirect(r.ex, "/tools/backup?err=${q("Choose the file again.")}")
                var again = false
                val opened = try {
                    FullBackupServer.open(env, file, r.form["password"].orEmpty().toCharArray())
                } catch (e: EncryptedBackup.WrongPassword) {
                    again = true
                    return send(r.ex, 200, page("Import a configuration", unlockForm(name, Pending.putLocked(name, file), wrong = true)))
                } catch (e: IllegalArgumentException) {
                    return redirect(r.ex, "/tools/backup?err=${q(e.message ?: "Not a Trackhop configuration file.")}")
                } finally {
                    if (!again) file.close()
                }
                val s = ConfigBackup.summary(opened.snapshot)
                val token = Pending.putOpened(opened)
                val web = opened.secrets.web
                val webNote = when {
                    web == null -> ""
                    web.platform != FullBackupServer.webHere(env) -> "<li>${web.accounts.size} web sign-ins that are not used here (they come from a phone's Trackhop Bridge, or the unofficial connectors are not allowed to you): paste those services' cookies again</li>"
                    else -> "<li>${web.accounts.size} web sign-ins (${h(web.accounts.joinToString(", "))})</li>"
                }
                val body = """<div class="card"><p><b>${h(name)}</b>${if (s.writtenBy.isNotBlank()) ", from ${h(s.writtenBy)}" else ""}${if (s.writtenAt > 0) " on ${Html.date(s.writtenAt)}" else ""}:</p>
<ul><li>${s.syncs} syncs</li><li>${s.chosen} matches chosen by hand</li><li>${s.files} File playlists</li>${if (s.runs > 0) "<li>${s.runs} past runs</li>" else ""}${if (opened.channels.isNotEmpty()) "<li>${opened.channels.size} notification channels</li>" else ""}<li>${opened.secrets.vault.size + opened.secrets.clientSecrets.size} sign-ins and client secrets</li>${if (env.may(Permissions.API)) apiNote(opened.secrets.server) else ""}$webNote</ul>${missingCard(opened.snapshot)}
<p class="muted">$HOW_IT_JOINS Sign-ins for services not connected here yet are added. A service may still ask you to sign in again: some sessions do not move to another device.</p>
<form method="post" action="/tools/config"><input type="hidden" name="action" value="import"><input type="hidden" name="pending" value="${h(token)}">
<label class="check"><input type="checkbox" name="replacesDevice"> This server replaces the other device</label>
<p class="muted">Ticked: its scheduled syncs stay on here (then turn off or uninstall Trackhop on the other device). Not ticked: they arrive turned off, so they do not run on both.</p>
${if (opened.conflicts.isEmpty()) "" else "<label class=\"check\"><input type=\"checkbox\" name=\"replaceSignIns\"> Replace the sign-ins already here: ${h(opened.conflicts.joinToString(", "))}</label><p class=\"muted\">Not ticked, they stay as they are.</p>"}
<p><button>Import</button> <a class="button secondary" href="/tools/backup">Cancel</a></p></form></div>"""
                return send(r.ex, 200, page("Import a configuration", body))
            }
            "read" -> {
                val name = r.setUp?.name.orEmpty()
                val read = (r.setUp?.file ?: return redirect(r.ex, "/tools/backup?err=${q("Choose a .trackhop file.")}"))
                    .getOrElse { return redirect(r.ex, "/tools/backup?err=${q(it.message ?: "Not a Trackhop configuration file.")}") }
                val (snapshot, channels) = when (read) {
                    is EncryptedBackup.Plain -> read.snapshot to read.channels
                    // An encrypted file: its password first (1.18); without the feature, a clear word.
                    is EncryptedBackup.Locked -> {
                        if (!Features.v2) { read.close(); return redirect(r.ex, "/tools/backup?err=${q(FullBackupServer.NEWER)}") }
                        return send(r.ex, 200, page("Import a configuration", unlockForm(name, Pending.putLocked(name, read), wrong = false)))
                    }
                }
                val s = ConfigBackup.summary(snapshot)
                val token = Pending.put(snapshot, channels)
                val body = """<div class="card"><p><b>${h(name)}</b>${if (s.writtenBy.isNotBlank()) ", from ${h(s.writtenBy)}" else ""}${if (s.writtenAt > 0) " on ${Html.date(s.writtenAt)}" else ""}:</p>
<ul><li>${s.syncs} syncs</li><li>${s.chosen} matches chosen by hand</li><li>${s.files} File playlists</li>${if (s.runs > 0) "<li>${s.runs} past runs</li>" else ""}${if (channels.isNotEmpty()) "<li>${channels.size} notification channels (enter their tokens again)</li>" else ""}${if (s.plugins > 0) "<li>${s.plugins} web plugins (without their keys)</li>" else ""}</ul>${missingCard(snapshot)}
<p class="muted">$HOW_IT_JOINS Sign-ins are not in the file: connect the services again afterwards.</p>
${Html.postButton("/tools/config", "Import", fields = mapOf("action" to "import", "pending" to token))} <a class="button secondary" href="/tools/backup">Cancel</a></div>"""
                return send(r.ex, 200, page("Import a configuration", body))
            }
            "import" -> {
                val token = r.form["pending"].orEmpty()
                Pending.takeOpened(token)?.let { opened ->
                    val replacesDevice = r.form["replacesDevice"] == "on"
                    val done = FullBackupServer.import(env, opened, replacesDevice, replaceSignIns = r.form["replaceSignIns"] == "on", channels = env.may(Permissions.API)) { internalAddressProblem(it) != null }
                    val s = done.summary
                    val paused = if (s.paused > 0) " ${s.paused} scheduled ${if (s.paused == 1) "sync was" else "syncs were"} turned off here: if ${if (s.paused == 1) "it still runs" else "they still run"} on ${s.from.ifBlank { "the other device" }}, leave ${if (s.paused == 1) "it" else "them"} off here, otherwise turn ${if (s.paused == 1) "it" else "them"} on." else ""
                    return redirect(r.ex, "/?ok=${q("Imported ${s.syncs} syncs." + FullBackupServer.notes(env, done, replacesDevice) + paused)}${toChoose(s.again)}")
                }
                val (snapshot, channels) = Pending.take(token) ?: return redirect(r.ex, "/tools/backup?err=${q("Choose the file again.")}")
                val s = ConfigBackup.import(env, snapshot)
                if (env.may(Permissions.API)) Notify.restore(env, channels)
                env.log("config", "imported ${s.syncs} syncs, ${s.files} files from ${s.writtenBy}")
                // Scheduled syncs from another device arrive turned off, so they do not run here and there at once.
                val paused = if (s.paused > 0) " ${s.paused} scheduled ${if (s.paused == 1) "sync was" else "syncs were"} turned off here: if ${if (s.paused == 1) "it still runs" else "they still run"} on ${s.from.ifBlank { "the other device" }}, leave ${if (s.paused == 1) "it" else "them"} off here, otherwise turn ${if (s.paused == 1) "it" else "them"} on." else ""
                return redirect(r.ex, "/?ok=${q("Imported ${s.syncs} syncs. Connect the services again in Services: the syncs carry on from there.$paused${FullBackupServer.pluginsNote(s)}${FullBackupServer.againNote(env, s.again)}")}${toChoose(s.again)}")
            }
        }
    }
    redirect(r.ex, "/tools/backup")
}

/** What an import does with what is here already, said before it. */
private const val HOW_IT_JOINS = "Syncs with the same id are replaced, the others added; File playlists already here are kept. The settings become the file's; lists are joined with yours: blocklist, artists and venues you follow, services, labels."

/** The home page's button to the automatic backups ([Web.notice]), when they or their folder are to be chosen [again] here. */
private fun Web.toChoose(again: ConfigBackup.Again): String =
    if (again.backups != null || (ConfigBackup.Folder.BACKUPS in again.folders && env.may(Permissions.FOLDERS))) "&fix=backups" else ""

/** What [s] needs and is not here, said before the import too. */
private fun Web.missingCard(s: ConfigBackup.Snapshot): String =
    FullBackupServer.missingLines(com.xlollx.songport.plugins.PluginNeeds.missing(env, s, before = true)).joinToString("") { "<p>${h(it)}</p>" }

/** The set-up's two cards, on the Backup & restore page (with the encrypted one's form from 1.18). */
internal const val NEEDS_PASSWORD = "Set SONGPORT_PASSWORD first: this server has no password, so anyone who reaches it could take a file with every sign-in."

internal fun Web.configCards(): String =
    """<h2>Your set-up</h2><div class="card"><p class="muted">Everything Trackhop knows, in one .trackhop file: the syncs, the services added, the matches you chose, the tracks you ignored, the settings, the notification channels and the File playlists. Not your sign-ins, passwords or tokens. The app, Docker and Trackhop Desktop all read it. ${h(env.text("backup_play_counts"))}</p>${sharedStay()}
<form method="get" action="/tools/config"><input type="hidden" name="download" value="1"><label class="check"><input type="checkbox" name="history"> Also the run history</label><p><button>Save the set-up to a file</button></p></form></div>
${if (!Features.v2) "" else if (unprotected) """<div class="card"><p><b>Include sign-ins and schedules (encrypted)</b></p><p class="muted">$NEEDS_PASSWORD</p></div>""" else encryptedCard()}<form method="post" action="/tools/config" enctype="multipart/form-data" class="card"><input type="hidden" name="action" value="read">
<p class="muted">Restore one, from this or another Trackhop, phone or computer: you see what is in it before anything changes.</p>
<input type="file" name="file" accept=".trackhop,application/json" required><p><button class="secondary">Restore a set-up from a file</button></p></form>"""

/** The playlists shared with other people are in neither file: said before saving, when there are some. */
private fun Web.sharedStay(): String = ConfigBackup.sharedLeft(env.store.data).takeIf { it > 0 }
    ?.let { """<p class="muted">Playlists shared with other people that are not in the file: $it. Their keys stay here. On another device, join them again with an invite.</p>""" }.orEmpty()

/** What an encrypted file has of a server's API. */
private fun apiNote(s: Map<String, String>?): String =
    (if (s?.get("webhook").isNullOrEmpty()) "" else "<li>the webhook, with its secret</li>") + (if (s?.get("token").isNullOrEmpty()) "" else "<li>the API token: scripts that use it go on here</li>")

/** "Include sign-ins and schedules (encrypted)": the password twice, and what losing it means. */
private fun Web.encryptedCard(): String =
    """<form method="post" action="/tools/config" class="card"><input type="hidden" name="action" value="encrypted">
<p><b>Include sign-ins and schedules (encrypted)</b></p>
<p class="muted">The same file, plus the ${if (ServerPlugins.storeRules) "sign-ins, client secrets" else "sign-ins, client secrets, pasted web cookies"} and the webhook, locked with a password of yours (at least ${EncryptedBackup.MIN_PASSWORD} characters). Keep the password safe: if you lose it, the file can never be opened, and nobody can recover it, not even Trackhop. Anyone with the file and the password can use your accounts. A service may still ask you to sign in again after a restore.</p>
<p><input type="password" name="password" minlength="${EncryptedBackup.MIN_PASSWORD}" autocomplete="new-password" placeholder="Password" required> <input type="password" name="password2" minlength="${EncryptedBackup.MIN_PASSWORD}" autocomplete="new-password" placeholder="Password again" required></p>
<label class="check"><input type="checkbox" name="history" checked> Also the run history</label>${if (!Api.enabled(env) || !env.may(Permissions.API)) "" else """<label class="check"><input type="checkbox" name="apiToken"> Also the API token</label>
<p class="muted">Ticked: scripts and apps that use this server's token go on working where you restore the file. The token itself cannot be read in it.</p>"""}<p><button>Save the encrypted set-up to a file</button></p></form>
"""

/** The password of an encrypted file being restored. */
private fun unlockForm(name: String, token: String, wrong: Boolean): String =
    """<form method="post" action="/tools/config" class="card"><input type="hidden" name="action" value="unlock"><input type="hidden" name="pending" value="${h(token)}">
<p><b>${h(name)}</b> is an encrypted set-up: it holds sign-ins. Enter its password.</p>
${if (wrong) "<p class=\"err\">Wrong password, or the file was changed. Nothing was imported.</p>" else ""}
<p><input type="password" name="password" autocomplete="current-password" placeholder="Password" required autofocus></p>
<p><button>Open</button> <a class="button secondary" href="/tools/backup">Cancel</a></p></form>"""

/** A read file waiting for its confirmation (in memory, a few minutes): a plain one, an encrypted one before or after its password. */
internal object Pending {
    private val waiting = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<ConfigBackup.Snapshot, List<Notify.Channel>>>>()
    private val locked = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<String, EncryptedBackup.Locked>>>()
    private val opened = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, FullBackupServer.Opened>>()
    private const val LOCKED_MS = 15 * 60_000L
    private const val OPENED_MS = 5 * 60_000L
    private fun token() = java.util.UUID.randomUUID().toString()
    private fun <T> tidy(m: java.util.concurrent.ConcurrentHashMap<String, Pair<Long, T>>, now: Long, ms: Long) = m.values.removeIf { now - it.first > ms }

    private fun tidyLocked(now: Long) = locked.keys.forEach { t -> locked[t]?.let { (at, v) -> if (now - at > LOCKED_MS && locked.remove(t) != null) v.second.close() } }

    /** Drops what waited too long: the locked files after [LOCKED_MS], the opened ones (with their secrets) after [OPENED_MS]. */
    fun expire(now: Long = System.currentTimeMillis()) {
        tidyLocked(now)
        tidy(opened, now, OPENED_MS)
    }

    /** How many are waiting, for the tests. */
    fun waitingSecrets(): Int = locked.size + opened.size
    fun put(s: ConfigBackup.Snapshot, channels: List<Notify.Channel>): String {
        val now = System.currentTimeMillis()
        waiting.values.removeIf { now - it.first > 15 * 60_000 }
        return java.util.UUID.randomUUID().toString().also { waiting[it] = now to (s to channels) }
    }
    fun take(token: String): Pair<ConfigBackup.Snapshot, List<Notify.Channel>>? = waiting.remove(token)?.second

    /** An encrypted file's name and its sealed bytes on disk, until its password is typed. */
    fun putLocked(name: String, file: EncryptedBackup.Locked): String {
        expire()
        return token().also { locked[it] = System.currentTimeMillis() to (name to file) }
    }
    /** The caller closes it. */
    fun takeLocked(token: String): Pair<String, EncryptedBackup.Locked>? { expire(); return locked.remove(token)?.second }

    /** An opened one, its secrets in memory for a few minutes at most. */
    fun putOpened(o: FullBackupServer.Opened): String {
        val now = System.currentTimeMillis()
        tidy(opened, now, OPENED_MS)
        return token().also { opened[it] = now to o }
    }
    fun takeOpened(token: String): FullBackupServer.Opened? = opened.remove(token)?.let { (at, o) -> o.takeIf { System.currentTimeMillis() - at <= OPENED_MS } }
}
