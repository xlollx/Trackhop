package com.xlollx.songport.ytmbridge

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * A session's storage: [encrypted] (the Keystore's), or, when the Keystore does not answer in this
 * process, the plain file `<name>_plain`, said in the log. Once the encrypted one opens again, what
 * the plain file holds (a sign-in made meanwhile, so newer) is moved into it and the plain file is
 * deleted: a session's cookies never stay on the phone unencrypted and forgotten.
 */
internal object PlainFallback {
    /** The sessions this process keeps in their plain file. */
    private val plain: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Whether the session [name] is kept unencrypted now: the status calls say it, so its card does not call it encrypted. */
    fun inUse(name: String): Boolean = name in plain

    fun open(ctx: Context, name: String, tag: String, encrypted: () -> SharedPreferences): SharedPreferences {
        val enc = try { encrypted() } catch (e: Exception) {
            plain += name
            BridgeNet.log(tag, "the secure storage could not be opened (${e.javaClass.simpleName}): the session is kept unencrypted until it opens again")
            return plainFile(ctx, name)
        }
        return try {
            adopt(ctx, enc, "${name}_plain", tag)
            plain -= name
            enc
        } catch (e: Exception) {
            // The plain file still holds the newer session: it stays the one in use, and its card says so.
            plain += name
            BridgeNet.log(tag, "the session kept unencrypted could not be moved into the secure storage (${if (e is NotMoved) e.message else e.javaClass.simpleName}): it stays unencrypted until the next start")
            plainFile(ctx, name)
        }
    }

    /**
     * The person signed out of the session [name]. Kept unencrypted now, it may have an older one behind it, in
     * the encrypted file that did not open: that goes too, or it would come back at the next start that opens it.
     */
    fun signedOut(ctx: Context, name: String, tag: String) {
        if (inUse(name) && !ctx.deleteSharedPreferences(name)) BridgeNet.log(tag, "signed out, but the older encrypted session could not be deleted")
    }

    private fun plainFile(ctx: Context, name: String): SharedPreferences = ctx.getSharedPreferences("${name}_plain", Context.MODE_PRIVATE)

    private class NotMoved(why: String) : java.io.IOException(why)

    /**
     * Moves the plain file [plainName] into [into] and deletes it; how many values it held (0: no such
     * file). Fails, with the plain file left as it is, when [into] did not keep them; and when the file
     * could not be deleted.
     */
    fun adopt(ctx: Context, into: SharedPreferences, plainName: String, tag: String): Int {
        val dir = File(ctx.applicationInfo.dataDir, "shared_prefs")
        // The .bak is Android's own copy, all there is after a write cut short.
        if (listOf("$plainName.xml", "$plainName.xml.bak").none { File(dir, it).exists() }) return 0
        val kept = ctx.getSharedPreferences(plainName, Context.MODE_PRIVATE)
        val values = kept.all
        // A sign-in made meanwhile is whole as it is, and may be another account's: nothing of the older one stays beside it.
        if (values.isNotEmpty() && !SessionTransfer.write(into, values, replace = values["cookies"] != null)) throw NotMoved("not written")
        val emptied = kept.edit().clear().commit()
        val deleted = ctx.deleteSharedPreferences(plainName)
        if (!emptied && !deleted) throw NotMoved("the plain file was not deleted")
        BridgeNet.log(tag, "the secure storage opens again: ${values.size} values kept unencrypted meanwhile moved into it, the plain file deleted")
        return values.size
    }
}
