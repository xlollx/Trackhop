package com.xlollx.songport.server

import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.plugins.PluginNeeds
import com.xlollx.songport.providers.Providers
import java.io.File

/**
 * The server's side of the encrypted full backup ([EncryptedBackup], 1.18 behind [Features.v2]):
 * the plain set-up with tokens.json, the client secrets and the cookies pasted for the web
 * connectors, sealed with a password. The same file as the app's: a phone's Bridge sessions are
 * not used here, and this server's cookies are not used on a phone.
 */
internal object FullBackupServer {
    /** A vault entry of a web connector (cookies pasted from a browser): it travels as web sign-ins. */
    fun isWeb(id: String): Boolean {
        if (Providers.byId(id) is CookieConnector) return true
        val service = id.substringBefore('@')
        return Providers.all().any { it is CookieConnector && it.serviceId == service }
    }

    /** A vault id or a client secret ([EncryptedBackup.conflicts]) as people read it. */
    fun name(id: String): String = when {
        id.startsWith(EncryptedBackup.CLIENT_SECRET) -> id.removePrefix(EncryptedBackup.CLIENT_SECRET).let { k -> (Providers.byId(k)?.displayName ?: k) + " ${tx("web_client_secret")}" }
        id.startsWith("notify:") -> tx("bell_title")
        id == LidarrSettings.VAULT -> "Lidarr"
        else -> Providers.byId(id)?.displayName ?: id.trim('_')
    }

    /** The web sign-ins this person may bring in: only with the unofficial connectors allowed (Permissions). */
    fun webHere(env: ServerEnv): String? = if (env.may(Permissions.UNOFFICIAL)) EncryptedBackup.WEB_SERVER else null

    /** The file, whole on disk before any of it is sent (the caller deletes it), and how many sign-ins went in. [apiToken]: the API's goes in too. [password] is cleared here. */
    fun export(env: ServerEnv, writtenBy: String, history: Boolean, password: CharArray, apiToken: Boolean = false): Pair<File, Int> {
        val file = SetUpFile.temporary(env)
        var done = false
        try {
            val web = EncryptedBackup.serverWeb(env, ::isWeb, ::name)
            val secrets = EncryptedBackup.collect(env, web, ::isWeb).let { if (env.may(Permissions.API)) it.copy(server = Api.forBackup(env, apiToken)) else it }
            val count = secrets.count + (web?.accounts?.size ?: 0)
            file.outputStream().buffered().use { EncryptedBackup.write(env, it, writtenBy, secrets, password, history) }
            env.log("config", "encrypted set-up written: $count sign-ins")
            done = true
            return file to count
        } finally {
            password.fill('\u0000')
            if (!done) file.delete()
        }
    }

    /** What the person reads before the import, and what [import] needs. */
    class Opened(val snapshot: ConfigBackup.Snapshot, val channels: List<Notify.Channel>, val secrets: EncryptedBackup.Secrets, val conflicts: List<String>)

    /** [locked] opened with [password] (cleared here); throws as [EncryptedBackup.Locked.open] does. */
    fun open(env: ServerEnv, locked: EncryptedBackup.Locked, password: CharArray): Opened {
        try {
            val o = locked.contents(password)
            return Opened(o.snapshot, o.channels, o.secrets, EncryptedBackup.conflicts(env, o.secrets, webHere(env)).map(::name) + (if (env.may(Permissions.API)) Api.conflicts(env, o.secrets.server) else emptyList()))
        } finally {
            password.fill('\u0000')
        }
    }

    /** How many sign-ins the file holds, web ones included. */
    fun count(s: EncryptedBackup.Secrets): Int = s.count + (s.web?.accounts?.size ?: 0)

    class Imported(val summary: ConfigBackup.Summary, val restored: EncryptedBackup.Restored)

    /** Brings [o] in: the set-up as a plain file is, the channels, the webhook (unless [refused]) and the API's token when [channels], then the secrets. */
    fun import(env: ServerEnv, o: Opened, replacesDevice: Boolean, replaceSignIns: Boolean, channels: Boolean, refused: (String) -> Boolean = { false }): Imported {
        val s = ConfigBackup.import(env, o.snapshot, replacesOther = replacesDevice)
        if (channels) Notify.restore(env, o.channels)
        val api = if (channels) Api.restore(env, o.secrets.server, replaceSignIns, refused) else 0 to emptyList()
        val r = EncryptedBackup.restore(env, o.secrets, replaceSignIns, webHere(env)).let { EncryptedBackup.Restored(it.signIns, it.kept + api.second, it.webSkipped, it.web) }
        env.log("config", "imported ${s.syncs} syncs, ${s.files} files and ${r.signIns} sign-ins from ${s.writtenBy} (encrypted)${if (r.kept.isNotEmpty()) ", ${tx("web_sign_ins_kept_as_they_were", r.kept.size)}" else ""}")
        // Looked at again: the web plugins' keys are back by now.
        return Imported(s.copy(missing = com.xlollx.songport.plugins.PluginNeeds.missing(env, o.snapshot)), r)
    }

    /** What to say after an import: the web sign-ins left out, the other device to turn off. */
    fun notes(env: ServerEnv, i: Imported, replacesDevice: Boolean): String = buildString {
        append(" ${tx("web_sign_ins_restored", i.restored.signIns)}")
        if (i.restored.kept.isNotEmpty()) append(" ${tx("web_this_servers_own_sign_ins_kept", i.restored.kept.size)}")
        if (i.restored.webSkipped) append(" ${tx("web_the_web_sign_ins_in_the")}")
        append(pluginsNote(i.summary))
        append(againNote(env, i.summary.again))
        if (replacesDevice) append(" ${tx("backup_full_reminder")}")
        append(" ${tx("backup_full_note")}")
    }

    /** What a set-up needs and is not here, a sentence each with what to do; as the app's missingLines. */
    fun missingLines(missing: List<PluginNeeds.Missing>): List<String> = missing.mapNotNull { m ->
        val what = m.names.joinToString(", ") + if (m.more > 0) " ${tx("web_and_more", m.more)}" else ""
        val wait = m.syncs
        when (m.kind) {
            PluginNeeds.Kind.APP -> tx("web_the_connector_plugin_for_is_not", what, wait)
            PluginNeeds.Kind.WEB -> tx("web_the_web_plugin_is_not_here", what, wait)
            PluginNeeds.Kind.OFF -> tx("web_the_web_plugin_is_off_syncs", what, wait)
            PluginNeeds.Kind.KEY -> tx("web_the_web_plugin_needs_its_key", what, wait)
            PluginNeeds.Kind.SERVICE -> tx("web_this_trackhop_does_not_have_syncs", what, m.syncs)
            PluginNeeds.Kind.BUILT_IN -> tx("restore_missing_community", what)
            PluginNeeds.Kind.SIGN_IN -> tx("web_needs_you_to_sign_in_again", what, wait)
            // The plugin list confirms it by itself.
            PluginNeeds.Kind.LIST -> null
        }
    }

    /** For the API: [missingLines] under "missing", left out when nothing is. */
    fun missingJson(missing: List<PluginNeeds.Missing>): kotlinx.serialization.json.JsonArray? =
        missingLines(missing).takeIf { it.isNotEmpty() }?.let { l -> kotlinx.serialization.json.JsonArray(l.map { kotlinx.serialization.json.JsonPrimitive(it) }) }

    /** The web plugins a file brought in: those that wait for the user; then what is missing here. */
    fun pluginsNote(s: ConfigBackup.Summary): String =
        (if (s.plugins == 0) "" else " ${tx("web_web_plugins_restored_they_are_off", s.plugins)}") + missingLines(s.missing).joinToString("") { " $it" }

    /** What was in use where the file comes from and is to be chosen again here, a sentence each with where; as the app's window after a restore. */
    fun againLines(env: ServerEnv, a: ConfigBackup.Again): List<String> = buildList {
        val mayFolders = env.may(Permissions.FOLDERS)
        a.backups?.let { add(tx("web_automatic_backups_were_on_where_the", it.name.lowercase())) }
        if (ConfigBackup.Folder.BACKUPS in a.folders && mayFolders) add(tx("web_there_the_backups_were_also_copied"))
        val others = a.folders.mapNotNull {
            when (it) {
                ConfigBackup.Folder.BACKUPS -> null
                ConfigBackup.Folder.MISSING_SONGS -> tx("web_lidarr_page_title")
                ConfigBackup.Folder.GAMES -> "osu!, Beat Saber"
                ConfigBackup.Folder.CLONE_HERO -> "Clone Hero"
                ConfigBackup.Folder.STEPMANIA -> "StepMania"
                ConfigBackup.Folder.KODI -> "Kodi"
                ConfigBackup.Folder.WATCHED -> tx("files_title")
            }
        }
        if (others.isNotEmpty() && mayFolders) add(tx("again_folders", others.joinToString(", ")))
        if (env.may(Permissions.API)) {
            if ("webhook" in a.server && Api.webhook(env).isEmpty()) add(tx("web_a_webhook_was_set_where_the"))
            if ("token" in a.server && !Api.enabled(env)) add(tx("web_scripts_or_apps_used_an_api"))
        }
        if (a.shared > 0) add(tx("web_playlists_shared_with_other_people_2", a.shared))
    }

    fun againNote(env: ServerEnv, a: ConfigBackup.Again): String = againLines(env, a).joinToString("") { "\n$it" }

    /** For the API: [againLines] under "chooseAgain", left out when there are none. */
    fun againJson(env: ServerEnv, a: ConfigBackup.Again): kotlinx.serialization.json.JsonArray? =
        againLines(env, a).takeIf { it.isNotEmpty() }?.let { l -> kotlinx.serialization.json.JsonArray(l.map { kotlinx.serialization.json.JsonPrimitive(it) }) }

    val NEWER get() = tx("web_this_file_is_an_encrypted_backup")
}
