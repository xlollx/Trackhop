package com.xlollx.songport.sync

import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob

/**
 * The step from the keys every account of a service shared ([FileStore.service], until 2.4.5) to a
 * family per server of one's own ([FileStore.family]): "spotify:X>plex" was read and written by the
 * syncs to "plex" and to "plex@2" alike, although the two servers number their songs each their own way.
 *
 * Nothing in an old key says which server wrote it, so:
 *  - the first server (no slot) keeps every old key: they are its keys still, nothing moves;
 *  - a further one ("plex@2") starts with no saved match and searches once more. A target id saved
 *    for the other server is never handed to it. The choices made for it in the review are found
 *    again by the engine, by the names kept with them (SyncEngine.plan, sharedChoice);
 *  - what the user ignored carries no id of the server (the source track is not wanted there): it is
 *    copied to every further server, where it held until now too, and can be taken back on each;
 *  - where a further server is the only one in use (the first was removed, no sync names it), the old
 *    keys can only be its own: they are moved to it, with everything.
 * A source side that is a further server ("plex@2:Y>spotify") gets nothing copied: Y is another song there.
 *
 * Done once, when a state or a configuration file from before is read ([StoreData.serverKeys],
 * [ConfigBackup.Snapshot.serverKeys]). Pure Kotlin.
 */
object ServerKeys {
    const val REVISION = 1

    /** [d] with its keys per server; the same state when they already are. */
    fun normalized(d: StoreData): StoreData {
        if (d.serverKeys >= REVISION) return d
        val plan = plan(d.settings, d.jobs) ?: return d.copy(serverKeys = REVISION)
        return d.copy(
            matchCache = plan.keys(d.matchCache),
            autoMatches = plan.keys(d.autoMatches),
            matchUsed = plan.keys(d.matchUsed),
            missCache = plan.keys(d.missCache),
            ignoredTracks = plan.ignored(d.ignoredTracks),
            reviewDecisions = ReviewDecisions.bounded(plan.decisions(d.reviewDecisions)),
            serverKeys = REVISION,
        )
    }

    /** A configuration file's keys per server, by the connectors and syncs the file itself names. */
    fun normalized(s: ConfigBackup.Snapshot): ConfigBackup.Snapshot {
        if (s.serverKeys >= REVISION) return s
        val plan = plan(s.settings, s.jobs) ?: return s.copy(serverKeys = REVISION)
        return s.copy(matchCache = plan.keys(s.matchCache), autoMatches = plan.keys(s.autoMatches), ignoredTracks = plan.ignored(s.ignoredTracks), reviewDecisions = plan.decisions(s.reviewDecisions), serverKeys = REVISION)
    }

    /** [s] with the sources of [moved] under their new ids, in its syncs, its names for them and every key (a do-it-yourself service whose number is another's here). */
    fun renamed(s: ConfigBackup.Snapshot, moved: Map<String, String>): ConfigBackup.Snapshot {
        if (moved.isEmpty()) return s
        val plan = Plan(moved, emptyMap())
        return s.copy(
            jobs = s.jobs.map { j -> moved[j.source.provider]?.let { j.copy(source = j.source.copy(provider = it)) } ?: j },
            matchCache = plan.keys(s.matchCache), autoMatches = plan.keys(s.autoMatches), ignoredTracks = plan.ignored(s.ignoredTracks), reviewDecisions = plan.keys(s.reviewDecisions),
            settings = s.settings.copy(connectorNames = s.settings.connectorNames.mapKeys { moved[it.key] ?: it.key }, connectorColors = s.settings.connectorColors.mapKeys { moved[it.key] ?: it.key }),
        )
    }

    /**
     * What to do per kind of server: [moved], the only account in use, a further one, takes the old
     * keys; [copied], the further accounts next to others, get what was ignored.
     */
    private class Plan(val moved: Map<String, String>, val copied: Map<String, List<String>>) {
        private fun side(s: String, to: Map<String, String>): String? {
            val base = s.substringBefore('#')
            return to[base]?.let { it + s.substring(base.length) }
        }

        /** [key] with each side that is an old key of a moved server under that server's own family; null when neither is. */
        private fun moved(key: String): String? {
            val colon = key.indexOf(':')
            val arrow = key.lastIndexOf('>')
            if (colon <= 0 || arrow <= colon) return null
            val src = side(key.substring(0, colon), moved)
            val dst = side(key.substring(arrow + 1), moved)
            if (src == null && dst == null) return null
            return (src ?: key.substring(0, colon)) + key.substring(colon, arrow + 1) + (dst ?: key.substring(arrow + 1))
        }

        /** [key] for each further server of its target's kind; none when its source is such a server's old key too. */
        private fun copies(key: String): List<String> {
            val colon = key.indexOf(':')
            val arrow = key.lastIndexOf('>')
            if (colon <= 0 || arrow <= colon) return emptyList()
            val dst = key.substring(arrow + 1)
            val to = copied[dst.substringBefore('#')] ?: return emptyList()
            if (key.substring(0, colon) in copied) return emptyList()
            return to.map { key.substring(0, arrow + 1) + it + dst.substring(dst.substringBefore('#').length) }
        }

        /** A cache with its keys moved, in the order it had; a key already there under the new name keeps its entry. */
        fun <V> keys(m: Map<String, V>): Map<String, V> {
            if (moved.isEmpty() || m.keys.none { moved(it) != null }) return m
            val out = LinkedHashMap<String, V>(m.size * 4 / 3 + 1)
            for ((k, v) in m) if (moved(k) == null) out[k] = v
            for ((k, v) in m) moved(k)?.let { out.putIfAbsent(it, v) }
            return out
        }

        fun ignored(set: Set<String>): Set<String> {
            val out = LinkedHashSet<String>(set.size * 4 / 3 + 1)
            for (k in set) { out += moved(k) ?: k; out += copies(k) }
            return if (out == set) set else out
        }

        fun decisions(m: Map<String, ReviewDecision>): Map<String, ReviewDecision> {
            val out = LinkedHashMap(keys(m))
            for ((k, v) in m) if (v.kind == DecisionKind.IGNORE) copies(k).forEach { out.putIfAbsent(it, v) }
            return if (out.size == m.size && out.keys == m.keys) m else out
        }
    }

    private fun plan(settings: Settings, jobs: List<SyncJob>): Plan? {
        val named = (settings.connectors + settings.extraAccounts.flatMap { (service, slots) -> slots.map { "$service@$it" } } +
            jobs.flatMap { listOfNotNull(it.source.provider, it.target.provider, it.via) }).toSet()
        val moved = HashMap<String, String>()
        val copied = HashMap<String, List<String>>()
        for (service in Wanted.SERVERS) {
            val further = named.filter { it.substringBefore('@') == service && '@' in it }.sorted()
            if (further.isEmpty()) continue
            // Connectors not listed yet (a state from before they were): the first server may well be in use.
            val first = service in named || !settings.connectorsInit
            if (!first && further.size == 1) moved[service] = further.single() else copied[service] = further
        }
        return if (moved.isEmpty() && copied.isEmpty()) null else Plan(moved, copied)
    }
}
