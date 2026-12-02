package com.xlollx.songport.server

import java.io.File

/**
 * The logs the Trackhop app sends (POST /api/v1/device-logs, Log › Send to my server): one folder per
 * device in the data folder (`device-logs/<device>/<epoch ms>-<trigger>.log`, the report as the app
 * cleaned it), the device's name in `name.txt`. Kept for [Settings.deviceLogDays] days and at most
 * [KEEP_PER_DEVICE] a device and [MAX_DEVICES] devices; shown on Tools › Device logs, never sent anywhere.
 */
object DeviceLogs {
    /** The most bytes of one log the server takes (the app sends at most about 800 KB). */
    const val MAX_BYTES = 1_000_000
    const val KEEP_PER_DEVICE = 20
    const val MAX_DEVICES = 20
    const val DEFAULT_DAYS = 14
    const val MAX_DAYS = 365

    class Entry(val device: String, val at: Long, val trigger: String, val size: Long, val file: File)
    class Device(val id: String, val name: String, val entries: List<Entry>) {
        val last: Long get() = entries.maxOfOrNull { it.at } ?: 0L
        val bytes: Long get() = entries.sumOf { it.size }
    }

    private val TRIGGERS = setOf("manual", "failed-sync")

    private fun root(env: ServerEnv) = File(env.dataDir, "device-logs")

    /** A device id as it is kept: letters, digits and dashes, 40 at most; null when nothing is left. */
    fun clean(device: String?): String? = device.orEmpty().lowercase().replace(Regex("[^a-z0-9-]+"), "").take(40).takeIf { it.isNotEmpty() }

    private fun cleanName(name: String?): String = name.orEmpty().filter { !it.isISOControl() }.trim().take(60)

    fun days(env: ServerEnv): Int = env.store.data.settings.deviceLogDays.coerceIn(1, MAX_DAYS)

    /** Keeps [text] for [device] (named [name] when it has none yet); returns the new entry. */
    @Synchronized fun save(env: ServerEnv, device: String, name: String?, trigger: String?, text: String, now: Long = System.currentTimeMillis()): Entry {
        val dir = File(root(env), device).apply { mkdirs() }
        cleanName(name).takeIf { it.isNotEmpty() && !File(dir, "name.txt").exists() }?.let { File(dir, "name.txt").writeText(it) }
        val t = trigger?.takeIf { it in TRIGGERS } ?: "manual"
        var at = now
        while (File(dir, "$at-$t.log").exists()) at++
        val f = File(dir, "$at-$t.log").also { it.writeText(text) }
        prune(env, now)
        return Entry(device, at, t, f.length(), f)
    }

    private val NAME = Regex("""(\d{10,})-([a-z-]+)\.log""")

    private fun entriesOf(dir: File): List<Entry> = dir.listFiles().orEmpty().mapNotNull { f ->
        NAME.matchEntire(f.name)?.let { m -> Entry(dir.name, m.groupValues[1].toLong(), m.groupValues[2], f.length(), f) }
    }.sortedByDescending { it.at }

    /** The devices, the one that sent last first. */
    @Synchronized fun devices(env: ServerEnv): List<Device> = root(env).listFiles { f -> f.isDirectory }.orEmpty().map { d ->
        Device(d.name, File(d, "name.txt").takeIf { it.isFile }?.readText()?.trim().orEmpty().ifEmpty { d.name }, entriesOf(d))
    }.filter { it.entries.isNotEmpty() }.sortedByDescending { it.last }

    @Synchronized fun device(env: ServerEnv, id: String): Device? = clean(id)?.let { c -> devices(env).firstOrNull { it.id == c } }

    @Synchronized fun read(env: ServerEnv, device: String, at: Long): String? = device(env, device)?.entries?.firstOrNull { it.at == at }?.file?.readText()

    @Synchronized fun rename(env: ServerEnv, device: String, name: String): Boolean {
        val d = device(env, device) ?: return false
        val n = cleanName(name)
        File(root(env), d.id).let { dir -> if (n.isEmpty()) File(dir, "name.txt").delete() else File(dir, "name.txt").writeText(n) }
        return true
    }

    /** Deletes one log ([at]) or all of [device]'s; how many logs went. */
    @Synchronized fun delete(env: ServerEnv, device: String, at: Long? = null): Int {
        val d = device(env, device) ?: return 0
        val gone = d.entries.filter { at == null || it.at == at }.count { it.file.delete() }
        if (at == null || device(env, device) == null) File(root(env), d.id).deleteRecursively()
        return gone
    }

    /** Retention: what is older than the days chosen, more than [KEEP_PER_DEVICE] a device, and the devices past [MAX_DEVICES] (the stalest). */
    @Synchronized fun prune(env: ServerEnv, now: Long = System.currentTimeMillis()): Int {
        var gone = 0
        val limit = now - days(env) * 86_400_000L
        for (d in devices(env)) {
            d.entries.filter { it.at < limit }.forEach { if (it.file.delete()) gone++ }
            entriesOf(File(root(env), d.id)).drop(KEEP_PER_DEVICE).forEach { if (it.file.delete()) gone++ }
        }
        val left = devices(env)
        left.drop(MAX_DEVICES).forEach { d -> gone += d.entries.size; File(root(env), d.id).deleteRecursively() }
        // A folder with no log left goes too (its name with it).
        root(env).listFiles { f -> f.isDirectory }.orEmpty().filter { entriesOf(it).isEmpty() }.forEach { it.deleteRecursively() }
        return gone
    }
}
