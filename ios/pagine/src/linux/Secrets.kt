package com.xlollx.songport.phone

import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.net.json
import java.io.File

/** In the Keychain's place on this machine: a file beside the app's folder, not in it, so it outlives the app as the Keychain does. */
internal fun secrets(dir: File): Secrets = object : Secrets {
    private val file = File(dir.path + ".keychain")
    private fun all(): Map<String, String> = if (file.exists()) json.decodeFromString<Map<String, String>>(file.readText()) else emptyMap()
    private fun keep(m: Map<String, String>) = com.xlollx.songport.data.AtomicFiles.write(file, json.encodeToString<Map<String, String>>(m))
    override fun read(name: String) = all()[name]
    override fun write(name: String, text: String) = keep(all() + (name to text))
    override fun delete(name: String) = keep(all() - name)
    override fun names() = all().keys
}

internal fun webViews(): com.xlollx.songport.server.PhoneViews? = null
