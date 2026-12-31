package com.xlollx.songport.phone

import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.ios.Monitor
import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.net.json
import com.xlollx.songport.server.JsonTokenVault
import com.xlollx.songport.server.Log
import java.io.File

/**
 * The sign-ins (and the passwords of the person's own servers) in the iPhone's Keychain, one secret for each account, kept
 * in memory while the app runs: the engine asks for them at every call to a service.
 */
internal class PhoneVault(private val secrets: Secrets, private val saved: (String) -> Unit) : TokenVault {
    private inline fun <T> alone(block: () -> T): T { Monitor.enter(this); try { return block() } finally { Monitor.exit(this) } }
    private val all = HashMap<String, Tokens>()
    init {
        for (id in secrets.names()) if (!id.startsWith(PROBE)) secrets.read(id)?.let { t -> runCatching { json.decodeFromString(Tokens.serializer(), t) }.getOrNull() }?.let { all[id] = it }
    }
    override fun get(providerId: String): Tokens? = alone { all[providerId] }
    override fun set(providerId: String, tokens: Tokens) {
        alone { secrets.write(providerId, json.encodeToString(Tokens.serializer(), tokens)); all[providerId] = tokens }
        saved(providerId)
    }
    override fun clear(providerId: String) = alone { secrets.delete(providerId); all.remove(providerId); Unit }
    override fun ids(): Set<String> = alone { all.keys.toSet() }
    companion object { const val PROBE = "probe" }
}

/**
 * The vault of the app that keeps its data in [dir]. The Keychain outlives an app that is deleted: what is there for an app
 * installed anew goes. A tokens.json of a build before this one is moved in, and then deleted. Where the Keychain does not
 * answer (an app signed in a way that gives it none) the sign-ins stay in the app's own folder, as before, and the log says it.
 */
internal fun phoneVault(dir: File, secrets: Secrets, saved: (String) -> Unit): TokenVault {
    val file = File(dir, "tokens.json")
    val works = runCatching {
        val word = java.util.UUID.randomUUID().toString()
        secrets.write(PhoneVault.PROBE, word); check(secrets.read(PhoneVault.PROBE) == word) { "it forgot what it was told" }; secrets.delete(PhoneVault.PROBE)
    }.onFailure { Log.add("storage", "the iPhone's Keychain cannot be used (${it.message}): the sign-ins are kept in the app's own folder") }.isSuccess
    if (!works) return JsonTokenVault(file, saved)
    // Written at once, where the settings wait a moment: an app ended right after its first sign-in is not one installed anew.
    val here = File(dir, "installed")
    if (!here.exists() && !File(dir, "store.json").exists() && !file.exists()) secrets.names().forEach { secrets.delete(it) }
    runCatching { dir.mkdirs(); here.createNewFile() }
    if (file.exists()) {
        val old = JsonTokenVault(file)
        val ids = old.ids()
        // Newer than what the Keychain may have: a build that could not use it wrote here last. Nobody is told yet of what
        // is saved: who listens is still being made.
        val quiet = PhoneVault(secrets) {}
        ids.forEach { id -> old.get(id)?.let { quiet.set(id, it) } }
        val again = PhoneVault(secrets) {}
        if (!old.damaged && ids.all { again.get(it) == old.get(it) }) { file.delete(); if (ids.isNotEmpty()) Log.add("storage", "${ids.size} sign-ins moved from tokens.json to the iPhone's Keychain") }
    }
    return PhoneVault(secrets, saved)
}
