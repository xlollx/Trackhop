package com.xlollx.songport.data

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers

/**
 * The names a technical report leaves out unless asked: each sync's (as "[sync N]", N its place in the list,
 * so lines about the same sync still read as one), its playlists', the shared playlists' and collections',
 * and with [songs] the tracks, artists and albums of the last runs. Without [own], none of these: Trackhop Community
 * looks for them its own way (community/HiddenNames.kt). [people]: more names, of any
 * length, as "[user]" (those of a shared server). Whole words only, and never a service's own name.
 */
class ReportNames(env: Env, people: Collection<String> = emptyList(), private val songs: Boolean = true, own: Boolean = true) {
    private val needles: Redact.Needles

    init {
        val map = LinkedHashMap<String, String>()
        val d = env.store.data
        val services = Providers.all().flatMap { listOf(it.id, it.displayName, it.label(env)) }.map { it.lowercase() }.toSet()
        fun add(name: String?, placeholder: String) {
            val n = name?.trim().orEmpty()
            if (n.length >= 3 && n.lowercase() !in services && n.lowercase() !in map) map[n.lowercase()] = placeholder
        }
        if (own) d.jobs.forEachIndexed { i, j -> add(j.name, "[sync ${i + 1}]") }
        if (own) d.jobs.forEach { j -> add(j.source.playlistName, "[a playlist]"); add(j.target.playlistName, "[a playlist]") }
        if (own) d.reports.take(50).forEach { r ->
            add(r.jobName, "[sync]")
            if (songs) (r.unmatchedTracks + r.addedTracks + r.removedTracks + r.keptOut.map { it.track } + r.reviewTracks.flatMap { listOf(it.source, it.chosen) }).forEach { t ->
                add(t.title, "[track]"); t.artists.forEach { add(it, "[artist]") }; add(t.artistLine, "[artist]"); add(t.album, "[album]")
            }
        }
        // Shared playlists and collections, with what a collection holds.
        if (own) d.groups.forEach { add(it.name, "[a playlist]") }
        if (own) d.collections.forEach { c -> add(c.list.name, "[a collection]") }
        // The playlists the user keeps an eye on, others' too, and what changed in the user's own.
        if (own) d.settings.watched.forEach { add(it.name, "[a playlist]") }
        if (own) d.settings.linkCopies.forEach { add(it.name, "[a playlist]") }
        if (own) runCatching { com.xlollx.songport.sync.LinkUpdates.list(env) }.getOrDefault(emptyList()).forEach { add(it.name, "[a playlist]") }
        if (own) (d.settings.keptFolders.flatMap { k -> k.folder.map { it.name } } + d.settings.fileFolders.values.flatten() + d.jobs.flatMap { it.target.folders }).toSet().forEach { add(it, "[a folder]") }
        if (own) runCatching { com.xlollx.songport.sync.PlaylistNotices.entries(env) }.getOrDefault(emptyList()).forEach { e ->
            add(e.name, "[a playlist]")
            if (songs) (e.came + e.went + e.pairs.flatMap { listOf(it.was, it.now) }).forEach { t ->
                add(t.title, "[track]"); t.artists.forEach { add(it, "[artist]") }; add(t.artistLine, "[artist]"); add(t.album, "[album]")
            }
        }
        people.forEach { p ->
            val n = p.trim().lowercase()
            if (n.length >= 2 && n !in services && n !in map) map[n] = "[user]"
        }
        needles = Redact.Needles(map.map { (n, placeholder) -> Redact.Needle(n, placeholder, whole = true) })
    }

    fun hide(text: String): String =
        (if (songs) SAID + SONGS else SAID).fold(needles.hide(text)) { t, (said, with) -> said.replace(t) { m -> m.groupValues[1] + with } }

    private companion object {
        /**
         * Names in the engine's own words that the store may not hold (any more): a playlist renamed, one
         * taken out of a collection, a file known by its name alone, a radio station.
         */
        val SAID = listOf(
            Regex("""( is now called | the source is now )"[^"\n]*"""") to "\"[a playlist]\"",
            Regex("""((?m)^.{20,}?\[shared] [^"\n]*: )"[^"\n]*"""") to "\"[a playlist]\"",
            Regex("""( listening to )[^\n:]+""") to "[a station]",
            Regex("""( only in the other version on [^:\n]{1,60}: )[^\n]+""") to "[track]",
        )

        /** The songs of an older run. */
        val SONGS = listOf(
            Regex("""()"[^"\n]{1,120} – [^"\n]{1,160}"""") to "\"[track]\"",
            Regex("""((?:: |; ))[^:;"\n]{1,120} – [^;"\n]{1,160}(?=;|\n|$)""") to "[track]",
        )
    }
}
