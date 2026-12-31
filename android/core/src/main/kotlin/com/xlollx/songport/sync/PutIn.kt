package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The versions "Unplayable tracks" put in the place of songs that no longer play, by the account's own
 * ids: so that it never goes round in circles. One that turned out not to play either is not proposed
 * again for that song, nor is any the song had before it; one the person took out again (an undo) is
 * proposed, but not chosen for them.
 */
internal object PutIn {
    /** [from]: the songs this one took the place of, the first one too; [gave]: what was put in its place; [out]: of those, the ones an undo took out again; [dead]: put in, and listed as unplayable since. */
    @Serializable
    private data class Note(val from: List<String> = emptyList(), val gave: List<String> = emptyList(), val out: List<String> = emptyList(), val dead: Boolean = false)

    private const val MOST = 20
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private fun notes(env: Env) = env.keyValues("unplayable_put_in")
    private fun note(env: Env, provider: String, id: String): Note =
        notes(env)["$provider|$id"]?.let { runCatching { json.decodeFromString(Note.serializer(), it) }.getOrNull() } ?: Note()
    private fun keep(env: Env, provider: String, id: String, n: Note) { notes(env)["$provider|$id"] = json.encodeToString(Note.serializer(), n) }

    /** [new] is in the place of [old]. */
    fun put(env: Env, provider: String, old: String, new: String) {
        if (old == new) return
        val was = note(env, provider, old)
        keep(env, provider, old, was.copy(gave = (was.gave - new + new).takeLast(MOST), out = was.out - new))
        val now = note(env, provider, new)
        keep(env, provider, new, now.copy(from = (now.from + was.from + old - new).distinct().takeLast(MOST), dead = false))
    }

    /** Whether [id] is a version the tool put in. */
    fun has(env: Env, provider: String, id: String): Boolean = note(env, provider, id).from.isNotEmpty()

    /** [id] is listed as unplayable: noted when the tool had put it in. True then. */
    fun unplayable(env: Env, provider: String, id: String): Boolean {
        val n = note(env, provider, id)
        if (n.from.isEmpty()) return false
        if (!n.dead) keep(env, provider, id, n.copy(dead = true))
        return true
    }

    /** What the song [id] had before, and the versions put in for it that did not play: not to be proposed. */
    fun spent(env: Env, provider: String, id: String): Set<String> {
        val from = note(env, provider, id).from
        return from.toSet() + (from + id).flatMap { note(env, provider, it).gave }.filter { note(env, provider, it).dead }
    }

    /** An undo took [new] out again and put [old] back. */
    fun takenOut(env: Env, provider: String, old: String, new: String) {
        val was = note(env, provider, old)
        if (new in was.gave && new !in was.out) keep(env, provider, old, was.copy(out = (was.out + new).takeLast(MOST)))
    }

    /** The versions put in for [id] that the person took out again: theirs to choose. */
    fun outAgain(env: Env, provider: String, id: String): Set<String> = note(env, provider, id).out.toSet()

    /** All of it, as it is kept, for a backup: the services' own song ids and nothing else. */
    fun forBackup(env: Env): Map<String, String> = notes(env).let { kv -> kv.keys.sorted().mapNotNull { k -> kv[k]?.let { k to it } }.toMap() }

    /** A backup's notes join the ones here, whose word on a version put in or taken out stays. What cannot be read is left out. */
    fun restore(env: Env, saved: Map<String, String>) = saved.forEach { (key, text) ->
        val there = runCatching { json.decodeFromString(Note.serializer(), text) }.getOrNull()
        if (there == null || '|' !in key) return@forEach
        val (provider, id) = key.substringBefore('|') to key.substringAfter('|')
        val here = note(env, provider, id)
        fun join(a: List<String>, b: List<String>) = (a - b.toSet() + b).takeLast(MOST)
        val out = join(there.out - here.gave.toSet(), here.out)
        keep(env, provider, id, Note(join(there.from, here.from), join(there.gave, here.gave), out, there.dead || here.dead))
    }
}
