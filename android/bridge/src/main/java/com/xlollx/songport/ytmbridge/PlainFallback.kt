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
    fun open(ctx: Context, name: String, tag: String, encrypted: () -> SharedPreferences): SharedPreferences = try {
        encrypted().also { enc -> runCatching { adopt(ctx, enc, "${name}_plain", tag) } }
    } catch (e: Exception) {
        BridgeNet.log(tag, "the secure storage could not be opened (${e.javaClass.simpleName}): the session is kept unencrypted until it opens again")
        ctx.getSharedPreferences("${name}_plain", Context.MODE_PRIVATE)
    }

    /** Moves the plain file [plainName] into [into] and deletes it; how many values it held (0: no such file). */
    fun adopt(ctx: Context, into: SharedPreferences, plainName: String, tag: String): Int {
        if (!File(File(ctx.applicationInfo.dataDir, "shared_prefs"), "$plainName.xml").exists()) return 0
        val plain = ctx.getSharedPreferences(plainName, Context.MODE_PRIVATE)
        val values = plain.all
        if (values.isNotEmpty()) SessionTransfer.write(into, values)
        plain.edit().clear().commit()
        ctx.deleteSharedPreferences(plainName)
        BridgeNet.log(tag, "the secure storage opens again: ${values.size} values kept unencrypted meanwhile moved into it, the plain file deleted")
        return values.size
    }
}
