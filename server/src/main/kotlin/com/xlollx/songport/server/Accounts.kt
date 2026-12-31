package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * More than one account of a service on the web page, as the app's Accounts screen does it
 * (AccountsScreen.addConnector): the first connector of a service takes its main slot (id
 * "jellyfin"), the next ones a numbered slot ("jellyfin@2", "jellyfin@3"…), each with its own
 * sign-in in tokens.json under its id and its own name. The settings are the engine's own
 * ([com.xlollx.songport.data.Settings.extraAccounts], connectorNames, connectors): a data folder
 * without extra accounts reads exactly as before, and a configuration file carries them.
 */
internal object Accounts {
    /** What the select of the Services page sends for "another account of this service". */
    const val ANOTHER = "@new"

    /**
     * True when this server can keep a second account of [p] apart from the first. The web
     * connectors pasted from a browser ([CookieConnector]) do too: an extra account's cookies live
     * in tokens.json under its id ("spotify_bridge@2"), its client's values in a kv file of its own
     * ("spotify_web@2") and the clients' process-wide caches under its own scope ([ServerWebHost]).
     */
    fun allowsAnother(p: MusicProvider): Boolean = p.requiresAuth && p.supportsMultipleAccounts && !p.linkOnly

    /**
     * Adds a connector of [serviceId] and returns its id; null when there is no such service. With
     * [another], a new numbered account even when the main one is already there (when the service
     * allows it); without, the main one, or nothing new when it is already in the list (as before).
     * A blank [name] leaves the main account unnamed and calls a numbered one "Jellyfin 2".
     */
    fun add(store: FileStore, serviceId: String, another: Boolean, name: String?): String? {
        val service = Providers.services().firstOrNull { it.serviceId == serviceId && it.id == serviceId } ?: return null
        var id: String? = null
        store.updateSettings { s ->
            val primaryTaken = service.id in s.connectors
            if (primaryTaken && !(another && allowsAnother(service))) {
                id = service.id
                return@updateSettings s
            }
            val slot = if (!primaryTaken) "" else nextSlot(s.extraAccounts[serviceId].orEmpty())
            val newId = if (slot.isEmpty()) serviceId else "$serviceId@$slot"
            id = newId
            val given = name?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (slot.isEmpty()) null else "${service.displayName} ${s.connectors.count { c -> c == serviceId || c.startsWith("$serviceId@") } + 1}"
            s.copy(
                connectors = (s.connectors + newId).distinct(),
                connectorsInit = true,
                connectorNames = if (given == null) s.connectorNames else s.connectorNames + (newId to given),
                extraAccounts = if (slot.isEmpty()) s.extraAccounts
                else s.extraAccounts + (serviceId to s.extraAccounts[serviceId].orEmpty() + slot),
            )
        }
        return id
    }

    /** The app's numbering: after the highest numbered slot, starting at 2. */
    fun nextSlot(used: List<String>): String = ((used.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 1) + 1).toString()

    /** The syncs that read from or write to [p]: an extra account in use is not removed. */
    fun inUse(store: FileStore, p: MusicProvider): Boolean =
        store.data.jobs.any { it.source.provider == p.id || it.target.provider == p.id || it.via == p.id }

    /**
     * Takes [p] off the list. The main account goes as it always did on the server (its syncs keep
     * working, its sign-in stays). An extra account is refused while a sync uses it (the app's
     * account_remove_blocked: false is returned), else signed out and forgotten with its name.
     */
    fun remove(env: Env, p: MusicProvider): Boolean {
        val store = env.store
        // A radio station or Shazam: refused while a sync comes through it; the station goes with it.
        if (com.xlollx.songport.sync.RadioConnectors.isRadio(p.id) || p.id == com.xlollx.songport.sync.RadioConnectors.SHAZAM) {
            if (inUse(store, p)) return false
            store.updateSettings { s -> if (p.id == com.xlollx.songport.sync.RadioConnectors.SHAZAM) s.copy(connectors = s.connectors - p.id) else com.xlollx.songport.sync.RadioConnectors.remove(s, p.id) }
            return true
        }
        if (p.slot.isEmpty()) {
            store.updateSettings { it.copy(connectors = it.connectors - p.id) }
            return true
        }
        if (inUse(store, p)) return false
        runCatching { p.disconnect(env) }
        store.updateSettings { s ->
            s.copy(
                connectors = s.connectors.filter { it != p.id },
                connectorNames = s.connectorNames - p.id,
                connectorColors = s.connectorColors - p.id,
                extraAccounts = (s.extraAccounts + (p.serviceId to s.extraAccounts[p.serviceId].orEmpty().filter { it != p.slot }))
                    .filterValues { it.isNotEmpty() },
            )
        }
        return true
    }

    /**
     * The colour [p] wears round its logo ([com.xlollx.songport.data.AccountColors]): a colour's key,
     * or blank or "none" for none. False, and nothing changed, for a key that is no colour.
     */
    fun setColor(store: FileStore, p: MusicProvider, key: String?): Boolean {
        val k = key?.trim()?.lowercase().orEmpty().takeUnless { it.isEmpty() || it == "none" }
        if (k != null && com.xlollx.songport.data.AccountColors.hex(k) == null) return false
        store.updateSettings { com.xlollx.songport.data.AccountColors.set(it, p.id, k) }
        return true
    }

    /** A connector's own name: blank gives it back the service's (and account's) name. */
    fun rename(store: FileStore, p: MusicProvider, name: String) {
        val n = name.trim().take(80)
        store.updateSettings { s -> s.copy(connectorNames = if (n.isEmpty()) s.connectorNames - p.id else s.connectorNames + (p.id to n)) }
    }
}

/**
 * Jellyfin's Quick Connect on the web page: the code the server gave, kept here (in memory, a few
 * minutes) while the page asks every few seconds whether it was approved.
 */
internal class QuickConnects {
    class Pending(val providerId: String, val qc: JellyfinProvider.QuickConnect, val at: Long) {
        val lock = Any()
        /** How it ended (signed in, or the error), once it has: later questions get the same answer. */
        @Volatile var outcome: Result<Boolean>? = null
        val logged = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    private val waiting = ConcurrentHashMap<String, Pending>()

    fun put(providerId: String, qc: JellyfinProvider.QuickConnect, now: Long = System.currentTimeMillis()): String {
        waiting.entries.removeIf { now - it.value.at > TTL_MS }
        return UUID.randomUUID().toString().also { waiting[it] = Pending(providerId, qc, now) }
    }

    /** The code waiting under [token] for [providerId]; null when unknown, another connector's, or too old. */
    fun get(token: String, providerId: String, now: Long = System.currentTimeMillis()): Pending? {
        val p = waiting[token] ?: return null
        if (p.providerId != providerId) return null
        if (now - p.at > TTL_MS) { waiting.remove(token); return null }
        return p
    }

    companion object {
        /** Jellyfin forgets a code after a few minutes; the app gives up after five. */
        const val TTL_MS = 10 * 60_000L
    }
}

/**
 * What a sign-in form held when the sign-in failed, or what the account had before "Reconnect" signed
 * it out, to fill the form in again as the app does. Never a password, a key or a header's value:
 * of the extra headers only the names, to say which ones to type again.
 */
internal data class SignInDraft(
    val url: String = "", val away: String = "", val user: String = "", val headerNames: List<String> = emptyList(),
    /** The server's own certificate, which the page asks about ([certificateCard]). */
    val cert: com.xlollx.songport.net.OwnCerts.Seen? = null,
) {
    companion object {
        val NONE = SignInDraft()

        /** An address without what may be secret in it: "user:password@" and whatever follows a "?" or a "#". */
        fun address(typed: String?): String {
            val s = typed.orEmpty().trim().substringBefore('?').substringBefore('#')
            if ('@' !in s) return s.take(500)
            return (if ("://" in s) s.substringBefore("://") + "://" else "") + s.substringAfterLast('@').take(500)
        }

        fun of(form: Map<String, String>): SignInDraft = SignInDraft(
            address(form["url"]), address(form["url2"]), form["user"].orEmpty().trim().take(200),
            runCatching { com.xlollx.songport.net.ServerHeaders.parse(form["headers"]).map { it.first } }.getOrDefault(emptyList()),
        )

        /** What the account [p] is signed in with. */
        fun of(env: com.xlollx.songport.platform.Env, p: MusicProvider): SignInDraft {
            val c = p as? com.xlollx.songport.providers.CredentialsProvider ?: return NONE
            val t = env.tokens.get(p.id) ?: return NONE
            return SignInDraft(address(t.extra["url"]), address(c.awayAddress(env)), if (c.loginForm.needsUser) t.userName else "", c.extraHeaderNames(env))
        }
    }
}

/** The drafts waiting for their form: in memory only, each shown once, by a code that says nothing of what is in it. */
internal class SignInDrafts {
    private class Kept(val providerId: String, val draft: SignInDraft, val at: Long)

    private val kept = ConcurrentHashMap<String, Kept>()

    fun put(providerId: String, draft: SignInDraft, now: Long = System.currentTimeMillis()): String {
        kept.entries.removeIf { now - it.value.at > QuickConnects.TTL_MS }
        while (kept.size >= MAX) kept.entries.minByOrNull { it.value.at }?.let { kept.remove(it.key) } ?: break
        return UUID.randomUUID().toString().also { kept[it] = Kept(providerId, draft, now) }
    }

    /** The draft of [code] for [providerId], which is then forgotten; [SignInDraft.NONE] when unknown, used, another service's or older than ten minutes. */
    fun take(code: String?, providerId: String, now: Long = System.currentTimeMillis()): SignInDraft {
        val k = kept[code ?: return SignInDraft.NONE]?.takeIf { it.providerId == providerId } ?: return SignInDraft.NONE
        kept.remove(code)
        return if (now - k.at > QuickConnects.TTL_MS) SignInDraft.NONE else k.draft
    }

    private companion object { const val MAX = 50 }
}
