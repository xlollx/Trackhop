package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.Providers

/**
 * The run history as a CSV file, the same columns from the app, the server's pages, its API and its
 * command line; their names are English everywhere, so that a sheet made on one reads the others. Only
 * numbers and names: no song, no sign-in, and [write]'s clean goes over the errors. What is
 * not known (the playlists of an old run whose sync is gone, or writes elsewhere now) is left empty, never a zero.
 */
object RunsCsv {
    val HEADER = listOf(
        "started", "ended", "duration_seconds", "sync", "from_service", "from_playlist", "to_service", "to_playlist",
        "result", "added", "removed", "not_found", "to_review", "source_tracks", "runs", "error",
    )

    enum class Outcome { OK, FAILED, STOPPED, SKIPPED }

    /** One run; [runs] > 1: that many in a row that had nothing to do. [sourceTracks] null: the source was not read. */
    data class Row(
        val started: Long, val ended: Long, val sync: String, val jobId: String, val outcome: Outcome,
        val added: Int, val removed: Int, val notFound: Int, val toReview: Int, val sourceTracks: Int?, val runs: Int = 1, val error: String? = null,
        /** The playlists of then; null for a run of before they were kept: then those its sync has now, while it still writes to [targetId] (null: not known). */
        val playlists: Playlists? = null, val targetId: String? = null,
    )

    /** The services' ids and the playlists' names of a run. */
    data class Playlists(val fromService: String, val from: String, val toService: String, val to: String)

    fun playlists(r: SyncReport) = if (r.targetService.isEmpty()) null else Playlists(r.sourceService, r.sourceName, r.targetService, r.targetName)

    private fun of(j: SyncJob) = Playlists(j.source.provider, j.source.playlistName, j.target.provider, j.target.playlistName)

    fun row(r: SyncReport) = Row(
        r.startedEpoch, r.startedEpoch + r.durationMs.coerceAtLeast(0), r.jobName, r.jobId,
        when { r.stopped -> Outcome.STOPPED; !r.ok -> Outcome.FAILED; r.skipped -> Outcome.SKIPPED; else -> Outcome.OK },
        r.added, r.removed, r.unmatched.size, r.reviewTracks.size, r.sourceCount.takeIf { it > 0 }, error = r.error, playlists = playlists(r), targetId = r.targetId,
    )

    /** The runs the store keeps with their songs (the last 200), the newest first; one still going is not among them. */
    fun rows(d: StoreData): List<Row> = d.reports.filterNot { it.partial && it.error == null }.map(::row)

    /** A cell a spreadsheet would run as a formula is text with an apostrophe before it. */
    private fun cell(v: String): String {
        val one = v.replace(Regex("\\s*[\\r\\n]+\\s*"), " ").trim()
        return CsvCodec.quote(if (one.isNotEmpty() && one[0] in "=+-@\t") "'$one" else one)
    }

    /** [clean]: what an error may say outside the app ([com.xlollx.songport.data.PrivateData.clean]). */
    fun write(out: Appendable, rows: List<Row>, jobs: List<SyncJob>, clean: (String) -> String) {
        val byId = jobs.associateBy { it.id }
        fun service(id: String?) = id?.let { Providers.byId(it)?.displayName ?: it }.orEmpty()
        out.append(HEADER.joinToString(",")).append("\r\n")
        for (r in rows) {
            val p = r.playlists ?: byId[r.jobId]?.takeIf { r.targetId == null || r.targetId == it.target.playlistId }?.let(::of)
            val words = listOf(r.sync, service(p?.fromService), p?.from.orEmpty(), service(p?.toService), p?.to.orEmpty()).map(::cell)
            val numbers = listOf(r.added, r.removed, r.notFound, r.toReview, r.sourceTracks, r.runs).map { it?.toString().orEmpty() }
            val times = listOf(at(r.started), at(r.ended), ((r.ended - r.started).coerceAtLeast(0) / 1000).toString())
            out.append((times + words + r.outcome.name.lowercase() + numbers + cell(r.error?.let(clean).orEmpty())).joinToString(",")).append("\r\n")
        }
    }

    private fun at(epoch: Long) = java.time.Instant.ofEpochSecond(epoch / 1000).toString()
}
