package com.xlollx.songport.data

import com.xlollx.songport.diy.DiyNames
import com.xlollx.songport.net.ServiceHosts
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.AddedPlugins
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.B64
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NtfyKey
import com.xlollx.songport.shared.SharedTransports
import com.xlollx.songport.sync.ServerLocks

/**
 * What a technical report must not say and this device or server knows: the addresses of the user's
 * own servers, the keys and passwords it keeps, and the names of the accounts and people in it. One
 * place for the app's report and the server's, for [Redact.text]; never shown, never logged. A part
 * that cannot be read is left out: the report still goes, with [Redact]'s own rules.
 */
class PrivateData(val servers: List<String>, val secrets: List<String>, val people: List<String>, private val plugins: AddedPlugins? = null, private val diy: DiyNames? = null) {
    /** [text] as a report may say it. */
    fun clean(text: String): String = Redact.text(unplugged(text), servers, secrets, people)

    /** [text] without the web plugins added by their address and the do-it-yourself services: [clean] does it too, and it goes before anything that hides a word of their names. */
    fun unplugged(text: String): String = (diy?.hide(text) ?: text).let { plugins?.hide(it) ?: it }

    companion object {
        /** [own]: for the person alone (their own automations on this device), who wants to know which plugin failed. */
        fun of(env: Env, own: Boolean = false): PrivateData {
            val servers = LinkedHashSet<String>()
            val secrets = LinkedHashSet<String>()
            val people = LinkedHashSet<String>()
            fun part(read: () -> Unit) { runCatching(read) }

            // Every sign-in kept: services, personal servers, the AI's and Lidarr's keys, the shared playlists'.
            val ids = Providers.all().map { it.id } + runCatching { env.tokens.ids() }.getOrDefault(emptySet())
            ids.distinct().forEach { id ->
                part {
                    val t = env.tokens.get(id) ?: return@part
                    // Not a service's own address (the AI's "https://api.openai.com/v1").
                    for (key in ADDRESSES) t.extra[key]?.takeUnless { ServiceHosts.known(it.substringAfter("://").substringBefore('/').substringBefore(':')) }?.let { servers += it }
                    secrets += CredentialsProvider.headerValuesOf(t.extra)
                    (listOfNotNull(t.accessToken, t.refreshToken) + t.extra.filterKeys { it !in PLAIN && it !in ADDRESSES }.values).forEach { secrets += parts(it) }
                    listOf(t.userName, t.userId, t.extra["channelName"].orEmpty()).forEach { n ->
                        people += n
                        if ('@' in n) people += n.substringBefore('@')
                    }
                }
            }
            // A connector of the plugin says its account's name, its sign-in stays there.
            Providers.connectors().filter { it.requiresAuth }.forEach { p -> part { p.accountName(env)?.let { people += it } } }
            // The notification channels' servers and webhooks (a webhook's address is its key), topics, chats and names.
            part {
                Notify.channels(env).forEach { c ->
                    servers += c.addresses()
                    secrets += c.secrets()
                    secrets += listOf(c.value("chat"), c.value("room"))
                    if (c.name != c.kind.label) people += c.name
                }
            }
            // The web plugins: those on the user's own servers always, those no list has where a report leaves.
            part { Providers.plugins()?.let { servers += it.ownServers() } }
            val plugins = if (own) null else AddedPlugins.of(env).also { servers += it.addresses }
            // The user's own Telegram bot and the chats that wrote to it.
            part { com.xlollx.songport.chat.MusicChats.secrets(env).let { (ids, names) -> secrets += ids; people += names } }
            // Coordinate with my server: its addresses, and its API token should an answer ever echo it.
            part { ServerLocks.config(env)?.let { c -> servers += listOfNotNull(c.address, c.away); secrets += c.token } }
            // Shared playlists: the server a group meets on, its key and channel, the folder's name and the member's own.
            part {
                val d = env.store.data
                (d.groups + d.collections.map { it.list }).forEach { g ->
                    when {
                        // A cloud's link opens the file, or the folder, to whoever holds it.
                        g.transport == Invite.CLOUD || g.transport == Invite.DAV -> {
                            part { val s = com.xlollx.songport.shared.CloudFileTransport.load(env, g.id); secrets += (s.links.values.map { it.url } + s.given + s.own + g.folder).filter { it.isNotBlank() } }
                            part { SharedTransports.linkPassword(env, g).takeIf { it.isNotEmpty() }?.let { secrets += it } }
                            servers += g.folder; people += g.cloudFile
                        }
                        Invite.byAddress(g.transport) -> servers += g.folder
                        else -> people += g.folderName
                    }
                    people += g.myName
                    part { SharedTransports.groupKey(env, g)?.let { k -> secrets += k; B64.decode(k)?.let { secrets += NtfyKey(it).topic } } }
                }
                // A connector the user gave a name of their own ("Spotify Anna"): the words that are not a service's.
                d.settings.connectorNames.values.forEach { n -> people += n.split(' ').filter { it.length >= 3 } }
            }
            val services = Providers.all().flatMap { it.displayName.split(' ', '(', ')') + it.displayName + it.id }.map { it.lowercase() }.toSet()
            return PrivateData(servers.filter { it.isNotBlank() }, secrets.toList(), people.filter { it.trim().lowercase() !in services }, plugins, DiyNames.of(env))
        }

        private val ADDRESSES = listOf("url", CredentialsProvider.AWAY_URL, "baseUrl", "address", "away")

        /** What an account keeps besides its keys, and says nothing: versions, models, countries, the browser. */
        private val PLAIN = setOf(CredentialsProvider.HEADERS, "vendor", "model", "imageModel", "quality", "metadata", "root", "auto", "storefront", "country", "v",
            "type", "auth", "device", "userAgent", "webUserAgent", "webSessionEnded", "channelName")

        /**
         * [value] and, of a line of cookies, each one's value: only those long or mixed enough not to
         * be a word of the log ("anonymous", a version, a service's address in a cookie).
         */
        private fun parts(value: String): List<String> =
            (if (';' in value) value.split(';').map { it.substringAfter('=').trim() } + value else listOf(value)).filter { v ->
                v.length >= 5 && v.any { it.isDigit() } && !v.all { it.isDigit() || it == '.' } && "://" !in v || v.length >= 16 && ' ' !in v && "://" !in v || v.length >= 8 && v.any { it.isUpperCase() } && v.any { it.isLowerCase() } && v.all { it.isLetter() } && !v.drop(1).all { it.isLowerCase() }
            }
    }
}
