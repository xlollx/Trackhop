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
        id.startsWith(EncryptedBackup.CLIENT_SECRET) -> id.removePrefix(EncryptedBackup.CLIENT_SECRET).let { k -> (Providers.byId(k)?.displayName ?: k) + " (client secret)" }
        id.startsWith("notify:") -> "Notifications"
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
        env.log("config", "imported ${s.syncs} syncs, ${s.files} files and ${r.signIns} sign-ins from ${s.writtenBy} (encrypted)${if (r.kept.isNotEmpty()) ", ${r.kept.size} sign-ins kept as they were" else ""}")
        // Looked at again: the web plugins' keys are back by now.
        return Imported(s.copy(missing = com.xlollx.songport.plugins.PluginNeeds.missing(env, o.snapshot)), r)
    }

    /** What to say after an import: the web sign-ins left out, the other device to turn off. */
    fun notes(env: ServerEnv, i: Imported, replacesDevice: Boolean): String = buildString {
        append(" Sign-ins restored: ${i.restored.signIns}.")
        if (i.restored.kept.isNotEmpty()) append(" This server's own sign-ins kept: ${i.restored.kept.size}.")
        if (i.restored.webSkipped) append(" The web sign-ins in the file come from a phone's Trackhop Bridge (or are not allowed here) and were not used: paste those services' cookies again.")
        append(pluginsNote(i.summary))
        append(againNote(env, i.summary.again))
        if (replacesDevice) append(" Now turn off or uninstall Trackhop on the other device, or both will run the same syncs.")
        append(" A service may still ask you to sign in again: some sessions do not move to another device.")
    }

    /** What a set-up needs and is not here, a sentence each with what to do; as the app's missingLines. */
    fun missingLines(missing: List<PluginNeeds.Missing>): List<String> = missing.mapNotNull { m ->
        val what = m.names.joinToString(", ") + if (m.more > 0) " and ${m.more} more" else ""
        val wait = "Syncs that need it: ${m.syncs}. They are kept, and their schedules wait"
        when (m.kind) {
            PluginNeeds.Kind.APP -> "The connector plugin for $what is not installed here. $wait for it."
            PluginNeeds.Kind.WEB -> "The web plugin $what is not here. $wait until you add it in Settings › Web plugins."
            PluginNeeds.Kind.OFF -> "The web plugin $what is off. $wait until you turn it on in Settings › Web plugins."
            PluginNeeds.Kind.KEY -> "The web plugin $what needs its key again. $wait until you type it in Settings › Web plugins."
            PluginNeeds.Kind.SERVICE -> "This Trackhop does not have: $what. Syncs that need it: ${m.syncs}. They are kept, but cannot run here."
            PluginNeeds.Kind.BUILT_IN -> "$what was in use where the file was saved. A backup never adds it: if you want it here too, add it in Settings › Web plugins."
            PluginNeeds.Kind.SIGN_IN -> "$what needs you to sign in again. $wait for it."
            // The plugin list confirms it by itself.
            PluginNeeds.Kind.LIST -> null
        }
    }

    /** For the API: [missingLines] under "missing", left out when nothing is. */
    fun missingJson(missing: List<PluginNeeds.Missing>): kotlinx.serialization.json.JsonArray? =
        missingLines(missing).takeIf { it.isNotEmpty() }?.let { l -> kotlinx.serialization.json.JsonArray(l.map { kotlinx.serialization.json.JsonPrimitive(it) }) }

    /** The web plugins a file brought in: those that wait for the user; then what is missing here. */
    fun pluginsNote(s: ConfigBackup.Summary): String =
        (if (s.plugins == 0) "" else " Web plugins restored: ${s.plugins}. They are off until you read what each one may do: Settings › Web plugins.") + missingLines(s.missing).joinToString("") { " $it" }

    /** What was in use where the file comes from and is to be chosen again here, a sentence each with where; as the app's window after a restore. */
    fun againLines(env: ServerEnv, a: ConfigBackup.Again): List<String> = buildList {
        val mayFolders = env.may(Permissions.FOLDERS)
        a.backups?.let { add("Automatic backups were on where the file comes from (${it.name.lowercase()}). A file never turns them on: choose when they run here in Tools › Backup & restore.") }
        if (ConfigBackup.Folder.BACKUPS in a.folders && mayFolders) add("There the backups were also copied to a folder: choose one here in Tools › Backup & restore.")
        val others = a.folders.mapNotNull {
            when (it) {
                ConfigBackup.Folder.BACKUPS -> null
                ConfigBackup.Folder.MISSING_SONGS -> "Missing on my server"
                ConfigBackup.Folder.GAMES -> "osu!, Beat Saber"
                ConfigBackup.Folder.CLONE_HERO -> "Clone Hero"
                ConfigBackup.Folder.KODI -> "Kodi"
            }
        }
        if (others.isNotEmpty() && mayFolders) add("Other folders to choose again, each on its own page: ${others.joinToString(", ")}.")
        if (env.may(Permissions.API)) {
            if ("webhook" in a.server && Api.webhook(env).isEmpty()) add("A webhook was set where the file comes from. Its address is only in an encrypted backup: enter it again in Tools › API.")
            if ("token" in a.server && !Api.enabled(env)) add("Scripts or apps used an API token there. Make a new one here in Tools › API and give it to them.")
        }
        if (a.shared > 0) add("Playlists shared with other people that stayed on the other device: ${a.shared}. Join them again here with an invite.")
    }

    fun againNote(env: ServerEnv, a: ConfigBackup.Again): String = againLines(env, a).joinToString("") { "\n$it" }

    /** For the API: [againLines] under "chooseAgain", left out when there are none. */
    fun againJson(env: ServerEnv, a: ConfigBackup.Again): kotlinx.serialization.json.JsonArray? =
        againLines(env, a).takeIf { it.isNotEmpty() }?.let { l -> kotlinx.serialization.json.JsonArray(l.map { kotlinx.serialization.json.JsonPrimitive(it) }) }

    const val NEWER = "This file is an encrypted backup with sign-ins, made by a newer Trackhop feature: this Trackhop cannot read it yet. Update it, or use a backup without sign-ins."
}
