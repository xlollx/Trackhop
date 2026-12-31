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

    fun tooLarge(limit: Int = limit()) = "${tx("web_this_file_is_too_large_for", limit / 1_000_000)} " +
        tx("web_give_trackhop_more_memory_or_make")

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
        send(ex, 413, page(tx("web_too_large"), """<p>${SetUpFile.tooLarge(limit)}</p><p><a class="button secondary" href="/tools/backup">${th("backup_title")}</a></p>"""))
        return null
    } catch (e: Exception) {
        // Cut short (the browser closed, the network dropped): nothing of it is read.
        runCatching { redirect(ex, "/tools/backup?err=${q(tx("web_the_upload_stopped_before_the_end_2"))}") }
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
                if (problem != null) return redirect(r.ex, "/tools/backup?err=${q(if (problem == EncryptedBackup.PasswordProblem.SHORT) tx("web_the_password_needs_at_least", EncryptedBackup.MIN_PASSWORD) else tx("backup_full_password_mismatch"))}")
                val (file, _) = FullBackupServer.export(env, "$productName $version", history = r.form["history"] == "on", password = password.toCharArray(), apiToken = r.form["apiToken"] == "on")
                return attachment(r, ConfigBackup.fileName(), file, "application/json")
            }
            "unlock" -> {
                if (!Features.v2) return redirect(r.ex, "/tools/backup?err=${q(FullBackupServer.NEWER)}")
                val (name, file) = Pending.takeLocked(r.form["pending"].orEmpty()) ?: return redirect(r.ex, "/tools/backup?err=${q(tx("web_choose_the_file_again"))}")
                var again = false
                val opened = try {
                    FullBackupServer.open(env, file, r.form["password"].orEmpty().toCharArray())
                } catch (e: EncryptedBackup.WrongPassword) {
                    again = true
                    return send(r.ex, 200, page(tx("web_import_a_configuration"), unlockForm(name, Pending.putLocked(name, file), wrong = true)))
                } catch (e: IllegalArgumentException) {
                    return redirect(r.ex, "/tools/backup?err=${q(e.message ?: tx("web_not_a_trackhop_configuration_file"))}")
                } finally {
                    if (!again) file.close()
                }
                val s = ConfigBackup.summary(opened.snapshot)
                val token = Pending.putOpened(opened)
                val web = opened.secrets.web
                val webNote = when {
                    web == null -> ""
                    web.platform != FullBackupServer.webHere(env) -> "<li>${th("web_web_sign_ins_that_are_not", web.accounts.size)}</li>"
                    else -> "<li>${th("web_web_sign_ins", web.accounts.size, h(web.accounts.joinToString(", ")))}</li>"
                }
                val body = """<div class="card"><p><b>${h(name)}</b>${if (s.writtenBy.isNotBlank()) ", ${th("web_from_2", h(s.writtenBy))}" else ""}${if (s.writtenAt > 0) " ${th("web_on", h(Html.date(s.writtenAt)))}" else ""}:</p>
<ul><li>${th("web_syncs", s.syncs)}</li><li>${th("web_matches_chosen_by_hand", s.chosen)}</li><li>${th("web_file_playlists", s.files)}</li>${if (s.runs > 0) "<li>${th("web_past_runs", s.runs)}</li>" else ""}${if (opened.channels.isNotEmpty()) "<li>${th("web_notification_channels", opened.channels.size)}</li>" else ""}<li>${th("web_sign_ins_and_client_secrets", opened.secrets.vault.size + opened.secrets.clientSecrets.size)}</li>${if (env.may(Permissions.API)) apiNote(opened.secrets.server) else ""}$webNote</ul>${missingCard(opened.snapshot)}
<p class="muted">${th("web_sign_ins_for_services_not_connected", HOW_IT_JOINS)}</p>
<form method="post" action="/tools/config"><input type="hidden" name="action" value="import"><input type="hidden" name="pending" value="${h(token)}">
<label class="check"><input type="checkbox" name="replacesDevice"> ${th("web_this_server_replaces_the_other")}</label>
<p class="muted">${th("web_ticked_its_scheduled_syncs_stay_on")}</p>
${if (opened.conflicts.isEmpty()) "" else "<label class=\"check\"><input type=\"checkbox\" name=\"replaceSignIns\"> ${th("web_replace_the_sign_ins_already_here", h(opened.conflicts.joinToString(", ")))}</label><p class=\"muted\">${th("web_not_ticked_they_stay_as_they")}</p>"}
<p><button>${th("import_action")}</button> <a class="button secondary" href="/tools/backup">${th("cancel")}</a></p></form></div>"""
                return send(r.ex, 200, page(tx("web_import_a_configuration"), body))
            }
            "read" -> {
                val name = r.setUp?.name.orEmpty()
                val read = (r.setUp?.file ?: return redirect(r.ex, "/tools/backup?err=${q(tx("web_choose_a_trackhop_file"))}"))
                    .getOrElse { return redirect(r.ex, "/tools/backup?err=${q(it.message ?: tx("web_not_a_trackhop_configuration_file"))}") }
                val (snapshot, channels) = when (read) {
                    is EncryptedBackup.Plain -> read.snapshot to read.channels
                    // An encrypted file: its password first (1.18); without the feature, a clear word.
                    is EncryptedBackup.Locked -> {
                        if (!Features.v2) { read.close(); return redirect(r.ex, "/tools/backup?err=${q(FullBackupServer.NEWER)}") }
                        return send(r.ex, 200, page(tx("web_import_a_configuration"), unlockForm(name, Pending.putLocked(name, read), wrong = false)))
                    }
                }
                val s = ConfigBackup.summary(snapshot)
                val token = Pending.put(snapshot, channels)
                val body = """<div class="card"><p><b>${h(name)}</b>${if (s.writtenBy.isNotBlank()) ", ${th("web_from_2", h(s.writtenBy))}" else ""}${if (s.writtenAt > 0) " ${th("web_on", h(Html.date(s.writtenAt)))}" else ""}:</p>
<ul><li>${th("web_syncs", s.syncs)}</li><li>${th("web_matches_chosen_by_hand", s.chosen)}</li><li>${th("web_file_playlists", s.files)}</li>${if (s.runs > 0) "<li>${th("web_past_runs", s.runs)}</li>" else ""}${if (channels.isNotEmpty()) "<li>${th("web_notification_channels_enter_their", channels.size)}</li>" else ""}${if (s.plugins > 0) "<li>${th("web_web_plugins_without_their_keys", s.plugins)}</li>" else ""}</ul>${missingCard(snapshot)}
<p class="muted">${th("web_sign_ins_are_not_in_the", HOW_IT_JOINS)}</p>
${Html.postButton("/tools/config", tx("import_action"), fields = mapOf("action" to "import", "pending" to token))} <a class="button secondary" href="/tools/backup">${th("cancel")}</a></div>"""
                return send(r.ex, 200, page(tx("web_import_a_configuration"), body))
            }
            "import" -> {
                val token = r.form["pending"].orEmpty()
                Pending.takeOpened(token)?.let { opened ->
                    val replacesDevice = r.form["replacesDevice"] == "on"
                    val done = FullBackupServer.import(env, opened, replacesDevice, replaceSignIns = r.form["replaceSignIns"] == "on", channels = env.may(Permissions.API)) { internalAddressProblem(it) != null }
                    val s = done.summary
                    val paused = if (s.paused > 0) " " + tp("web_scheduled_turned_off_here", s.paused, s.paused, s.from.ifBlank { tx("web_the_other_device") }) else ""
                    return redirect(r.ex, "/?ok=${q(tx("web_imported_syncs", s.syncs) + FullBackupServer.notes(env, done, replacesDevice) + paused)}${toChoose(s.again)}")
                }
                val (snapshot, channels) = Pending.take(token) ?: return redirect(r.ex, "/tools/backup?err=${q(tx("web_choose_the_file_again"))}")
                val s = ConfigBackup.import(env, snapshot)
                if (env.may(Permissions.API)) Notify.restore(env, channels)
                env.log("config", "imported ${s.syncs} syncs, ${s.files} files from ${s.writtenBy}")
                // Scheduled syncs from another device arrive turned off, so they do not run here and there at once.
                val paused = if (s.paused > 0) " " + tp("web_scheduled_turned_off_here", s.paused, s.paused, s.from.ifBlank { tx("web_the_other_device") }) else ""
                return redirect(r.ex, "/?ok=${q(tx("web_imported_syncs_connect_the_services", s.syncs, paused, FullBackupServer.pluginsNote(s), FullBackupServer.againNote(env, s.again)))}${toChoose(s.again)}")
            }
        }
    }
    redirect(r.ex, "/tools/backup")
}

/** What an import does with what is here already, said before it. */
private val HOW_IT_JOINS get() = tx("web_syncs_with_the_same_id_are")

/** The home page's button to the automatic backups ([Web.notice]), when they or their folder are to be chosen [again] here. */
private fun Web.toChoose(again: ConfigBackup.Again): String =
    if (again.backups != null || (ConfigBackup.Folder.BACKUPS in again.folders && env.may(Permissions.FOLDERS))) "&fix=backups" else ""

/** What [s] needs and is not here, said before the import too. */
private fun Web.missingCard(s: ConfigBackup.Snapshot): String =
    FullBackupServer.missingLines(com.xlollx.songport.plugins.PluginNeeds.missing(env, s, before = true)).joinToString("") { "<p>${h(it)}</p>" }

/** The set-up's two cards, on the Backup & restore page (with the encrypted one's form from 1.18). */
internal val NEEDS_PASSWORD get() = tx("web_set_songport_password_first_this")

internal fun Web.configCards(): String =
    """<h2>${th("backup_config_section")}</h2><form method="get" action="/tools/config" class="card wt-form"><input type="hidden" name="download" value="1"><label class="check"><input type="checkbox" name="history"> ${th("backup_history")}</label><p class="wt-do"><button>${th("backup_config_save")}</button></p>${sharedStay()}
<p class="muted">${th("web_everything_trackhop_knows_in_one")} ${h(env.text("backup_play_counts"))}</p></form>
${if (!Features.v2) "" else if (unprotected) """<div class="card"><p><b>${th("backup_full_save")}</b></p><p class="muted">${h(NEEDS_PASSWORD)}</p></div>""" else encryptedCard()}<form method="post" action="/tools/config" enctype="multipart/form-data" class="card wt-form"><input type="hidden" name="action" value="read">
<p class="muted">${th("web_restore_one_from_this_or_another")}</p>
<input type="file" name="file" accept=".trackhop,application/json" required><p class="wt-do"><button class="secondary">${th("backup_config_restore")}</button></p></form>"""

/** The playlists shared with other people are in neither file: said before saving, when there are some. */
private fun Web.sharedStay(): String = ConfigBackup.sharedLeft(env.store.data).takeIf { it > 0 }
    ?.let { """<p class="muted">${th("web_playlists_shared_with_other_people", it)}</p>""" }.orEmpty()

/** What an encrypted file has of a server's API. */
private fun apiNote(s: Map<String, String>?): String =
    (if (s?.get("webhook").isNullOrEmpty()) "" else "<li>${th("web_the_webhook_with_its_secret")}</li>") + (if (s?.get("token").isNullOrEmpty()) "" else "<li>${th("web_the_api_token_scripts_that_use")}</li>")

/** "Include sign-ins and schedules (encrypted)": the password twice, and what losing it means. */
private fun Web.encryptedCard(): String =
    """<form method="post" action="/tools/config" class="card wt-form"><input type="hidden" name="action" value="encrypted">
<h3 class="wt-t">${th("backup_full_save")}</h3>
<p class="muted">${th("web_the_same_file_plus_the_sign", EncryptedBackup.MIN_PASSWORD)}</p>
<p class="wt-filter"><input type="password" name="password" minlength="${EncryptedBackup.MIN_PASSWORD}" autocomplete="new-password" placeholder="${th("login_password")}" required> <input type="password" name="password2" minlength="${EncryptedBackup.MIN_PASSWORD}" autocomplete="new-password" placeholder="${th("backup_full_password_again")}" required></p>
<label class="check"><input type="checkbox" name="history" checked> ${th("backup_history")}</label>${if (!Api.enabled(env) || !env.may(Permissions.API)) "" else """<label class="check"><input type="checkbox" name="apiToken"> ${th("web_also_the_api_token")}</label>
<p class="muted">${th("web_ticked_scripts_and_apps_that_use")}</p>"""}<p class="wt-do"><button>${th("web_save_the_encrypted_set_up_to")}</button></p></form>
"""

/** The password of an encrypted file being restored. */
private fun unlockForm(name: String, token: String, wrong: Boolean): String =
    """<form method="post" action="/tools/config" class="card"><input type="hidden" name="action" value="unlock"><input type="hidden" name="pending" value="${h(token)}">
<p>${th("web_is_an_encrypted_set_up_it", h(name))}</p>
${if (wrong) "<p class=\"err\">${th("backup_full_wrong_password")}</p>" else ""}
<p><input type="password" name="password" autocomplete="current-password" placeholder="${th("login_password")}" required autofocus></p>
<p><button>${th("settings_open")}</button> <a class="button secondary" href="/tools/backup">${th("cancel")}</a></p></form>"""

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
