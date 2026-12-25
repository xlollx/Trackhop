package com.xlollx.songport.community

import com.xlollx.songport.data.AtomicFiles
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.time.Instant

/**
 * Whether reports are taken now: the last status file read (`{"v":1,"report":true,"at":"…"}`), kept in
 * [file]. It can only switch the function off. Missing, not readable or more than 48 hours old: off.
 */
internal class CommunityStatus(private val file: File, private val net: () -> CommunityNet, private val clock: () -> Long) {
    /** Without asking the network. */
    fun on(): Boolean = runCatching { file.readText() }.getOrNull()?.let { on(it, clock()) } == true

    /** Asks for the file. One that cannot be had leaves the last one as it is: it grows old by itself. */
    suspend fun refresh(): Boolean {
        net().status()?.takeIf { it.length <= 1000 }?.let { text -> runCatching { AtomicFiles.write(file, text) } }
        return on()
    }

    companion object {
        const val MAX_AGE_MS = 48 * 3_600_000L
        /** A clock a little behind is not a reason to close; a date far ahead would keep a file good for ever. */
        private const val AHEAD_MS = 24 * 3_600_000L

        fun on(text: String, now: Long): Boolean {
            val o = runCatching { com.xlollx.songport.plugins.StrictJson.parse(text) as? JsonObject }.getOrNull() ?: return false
            fun field(k: String) = o[k] as? JsonPrimitive
            val at = field("at")?.takeIf { it.isString }?.content?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return false
            return field("v")?.takeIf { !it.isString }?.longOrNull == 1L && field("report")?.takeIf { !it.isString }?.booleanOrNull == true && now - at in -AHEAD_MS..MAX_AGE_MS
        }
    }
}
