package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedGroups
import kotlinx.serialization.Serializable
import java.util.UUID

/** What a sync does with the songs that leave its source. */
@Serializable
enum class ProfileChanges { ADD, MIRROR, ARCHIVE }

/**
 * A set of a sync's options kept under a name (issue #68). An option at null is not part of the profile:
 * a sync that takes the profile keeps its own. It never says from where or to where a sync copies, nor
 * anything of an account.
 */
@Serializable
data class SyncProfile(
    val id: String,
    val name: String = "",
    /** How often, as [SyncJob.everyMinutes], [SyncJob.at] and [SyncJob.days]; 0 with no days: only by hand. */
    val everyMinutes: Int? = null,
    val at: String? = null,
    val days: List<Int> = emptyList(),
    /** With [everyMinutes]: the saved schedule the syncs are linked to, while there is one with this id. */
    val scheduleId: String? = null,
    val wifiOnly: Boolean? = null,
    val changes: ProfileChanges? = null,
    /** "The source renews itself": big removals go through without waiting for a yes. */
    val renews: Boolean? = null,
    val ratings: BulkEdit.Ratings? = null,
    val keepOrder: Boolean? = null,
    val strictness: Int? = null,
    val explicit: Int? = null,
    /** With [explicit] at -1 or 1: only that version. */
    val explicitOnly: Boolean = false,
    val sameAlbum: Boolean? = null,
    val studioOnly: Boolean? = null,
    val artistsMayDiffer: Boolean? = null,
    val blocklist: FilterMode? = null,
    val aiFilter: FilterMode? = null,
    val copyCover: Boolean? = null,
) {
    /** It would let a sync remove songs: shown in words, and done only with a yes of its own. */
    val removes: Boolean get() = changes == ProfileChanges.MIRROR || renews == true

    val matching: BulkEdit.MatchingChange get() = BulkEdit.MatchingChange(strictness, explicit, sameAlbum, studioOnly, artistsMayDiffer, explicitOnly.takeIf { explicit != null })

    /** How many options are set in each folded part of the editor. */
    val matchingSet: Int get() = listOfNotNull(strictness, explicit, sameAlbum, studioOnly, artistsMayDiffer).size
    val filtersSet: Int get() = listOfNotNull(blocklist, aiFilter).size
    val targetSet: Int get() = listOfNotNull(copyCover, ratings).size
}

/**
 * Profiles for syncs (Settings › Sync profiles). Applying one is a COPY made at that moment: a profile
 * changed or deleted later changes no sync. What a sync cannot take (its target has no order, it is a
 * pair, an archive…) stays as it has it, by the same rules as the selection's sheets ([BulkEdit]).
 */
object SyncProfiles {
    const val MAX_NAME = 40

    /** The parts of a profile, in the order they are listed. */
    enum class Part { TIMING, WIFI, CHANGES, RENEWS, ORDER, MATCHING, BLOCKLIST, AI, COVER, RATINGS }

    /** The parts [p] speaks of; the others are left as each sync has them. */
    fun parts(p: SyncProfile): List<Part> = Part.entries.filter {
        when (it) {
            Part.TIMING -> p.everyMinutes != null
            Part.WIFI -> p.wifiOnly != null
            Part.CHANGES -> p.changes != null
            Part.RENEWS -> p.renews != null
            Part.ORDER -> p.keepOrder != null
            Part.MATCHING -> !p.matching.isEmpty
            Part.BLOCKLIST -> p.blocklist != null
            Part.AI -> p.aiFilter != null
            Part.COVER -> p.copyCover != null
            Part.RATINGS -> p.ratings != null
        }
    }

    fun find(d: StoreData, id: String?): SyncProfile? = id?.let { i -> d.settings.syncProfiles.firstOrNull { it.id == i } }

    /** As a person names it: by its id, or by its name in any case. */
    fun named(d: StoreData, ref: String): SyncProfile? = find(d, ref) ?: d.settings.syncProfiles.firstOrNull { it.name.equals(ref.trim(), ignoreCase = true) }

    /** Another profile already has this name: two of the same could not be told apart when one is chosen. */
    fun taken(d: StoreData, p: SyncProfile): Boolean = d.settings.syncProfiles.any { it.id != p.id && it.name.equals(p.name.trim(), ignoreCase = true) }

    fun newId(): String = "p-" + UUID.randomUUID().toString().take(8)

    /** [p] with its values in bounds, and without what says nothing beside the rest. */
    fun clean(p: SyncProfile): SyncProfile {
        val t = p.everyMinutes?.let { Schedules.spec(it, p.at, p.days) }
        return p.copy(
            name = p.name.trim().take(MAX_NAME),
            everyMinutes = t?.everyMinutes, at = t?.at, days = t?.days.orEmpty(), scheduleId = p.scheduleId.takeIf { t?.automatic == true },
            // Only a sync that mirrors removals can take more of them.
            renews = p.renews.takeIf { p.changes == null || p.changes == ProfileChanges.MIRROR },
            keepOrder = p.keepOrder.takeIf { p.changes != ProfileChanges.ARCHIVE },
            strictness = p.strictness?.coerceIn(-1, 1), explicit = p.explicit?.coerceIn(-1, 1),
            explicitOnly = p.explicitOnly && (p.explicit ?: 0) != 0,
        )
    }

    /** One that can be saved: with a name, and with something to give. */
    fun valid(p: SyncProfile): Boolean = p.id.isNotBlank() && p.name.isNotBlank() && parts(p).isNotEmpty()

    /** Adds [p], or puts it in the place of the one with its id. The syncs it was applied to stay as they are. */
    fun save(d: StoreData, p: SyncProfile): StoreData {
        val c = clean(p)
        if (!valid(c) || taken(d, c)) return d
        val list = d.settings.syncProfiles
        val next = if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c
        return d.copy(settings = d.settings.copy(syncProfiles = next))
    }

    /** Deletes the profile [id]; no sync changes. */
    fun delete(d: StoreData, id: String): StoreData = d.copy(settings = d.settings.copy(syncProfiles = d.settings.syncProfiles.filter { it.id != id }))

    /** The saved schedule [p] links to, if it is still there. */
    fun schedule(d: StoreData, p: SyncProfile): SavedSchedule? = if (p.everyMinutes == null) null else Schedules.find(d, p.scheduleId)

    /** When a sync that takes [p] runs: by its saved schedule as it is now, or by the timing the profile holds; null: as each sync has it. */
    fun timing(d: StoreData, p: SyncProfile): Schedules.Spec? =
        schedule(d, p)?.let { Schedules.specOf(it) } ?: p.everyMinutes?.let { Schedules.spec(it, p.at, p.days) }

    /** [all] with the timing of the saved schedule [s] in those linked to it: what they keep once the schedule is deleted. */
    fun following(all: List<SyncProfile>, s: SavedSchedule): List<SyncProfile> =
        if (all.none { it.scheduleId == s.id }) all else all.map { if (it.scheduleId == s.id && it.everyMinutes != null) it.copy(everyMinutes = s.everyMinutes, at = s.at, days = s.days) else it }

    // ------------------------------------------------------------ from a sync

    /** The options [job] has, as a profile: only those it can take. Not its playlists, its accounts, its name or its colour. */
    fun from(job: SyncJob, name: String, id: String = newId()): SyncProfile {
        val plain = plain(job)
        val policy = job.policy.takeIf { BulkEdit.takesMatching(job) }
        val t = Schedules.specOf(job).takeIf { BulkEdit.scheduled(job) }
        return clean(SyncProfile(
            id, name,
            everyMinutes = t?.everyMinutes, at = t?.at, days = t?.days.orEmpty(), scheduleId = job.scheduleId,
            wifiOnly = job.wifiOnly,
            changes = changesOf(job).takeIf { takesChanges(job) },
            renews = job.followsChanges.takeIf { BulkEdit.takesRenews(job) },
            ratings = ratingsOf(job).takeIf { BulkEdit.takesRatings(job) },
            keepOrder = job.keepOrder.takeIf { BulkEdit.takesOrder(job) },
            strictness = policy?.strictness, explicit = policy?.explicit, explicitOnly = policy?.explicitOnly == true,
            sameAlbum = policy?.sameAlbum, studioOnly = policy?.studioOnly, artistsMayDiffer = policy?.artistsMayDiffer,
            blocklist = job.blocklistMode.takeIf { plain }, aiFilter = job.aiFilterMode.takeIf { plain },
            copyCover = job.copyCover.takeIf { takesCover(job) },
        ))
    }

    fun changesOf(job: SyncJob): ProfileChanges = if (job.archive) ProfileChanges.ARCHIVE else if (job.mirrorRemovals) ProfileChanges.MIRROR else ProfileChanges.ADD

    private fun ratingsOf(job: SyncJob) = if (!job.copyRatings) BulkEdit.Ratings.OFF else if (job.copyComputedRatings) BulkEdit.Ratings.ALL else BulkEdit.Ratings.OWN

    // ------------------------------------------------------------ onto syncs

    /** A sync of its own, not one of a multi sync or of a shared playlist, whose editor sets these. */
    private fun plain(job: SyncJob) = SharedGroups.sharedSide(job) == null

    private fun takesChanges(job: SyncJob) = plain(job) && job.radio == null && job.linkedJobId == null && !job.twin

    private fun takesCover(job: SyncJob) = plain(job) && Providers.byId(job.target.provider)?.let { Features.coversOn(it) } == true

    /**
     * One part of a profile on the chosen syncs: how many change, how many have it already, how many keep their own
     * because it is not for them ([why], with how many for each reason), and how many wait for the yes to the removals.
     */
    data class Row(val part: Part, val changes: Int, val same: Int, val waits: Int = 0, val why: Map<Why, Int> = emptyMap()) {
        val keeps: Int get() = why.values.sum()
    }

    /** Why a sync keeps its own: a multi sync's or shared playlist's editor sets it, radio syncs have their own rules, a pair's switch, an archive, no mirrored removals to renew; or the services: no order, cover or stars there. */
    enum class Why { MULTI, RADIO, TWO_WAY, ARCHIVE, NO_MIRROR, ORDER, COVER, STARS }

    /** Why [job], which does not take [part], keeps its own. */
    private fun why(part: Part, job: SyncJob): Why = when {
        part == Part.RATINGS -> Why.STARS
        !plain(job) -> Why.MULTI
        part == Part.COVER -> Why.COVER
        job.radio != null -> Why.RADIO
        job.twin || job.linkedJobId != null && part != Part.ORDER -> Why.TWO_WAY
        job.archive -> Why.ARCHIVE
        part == Part.ORDER -> Why.ORDER
        else -> Why.NO_MIRROR
    }

    /**
     * What a profile does to some syncs, worked out before anything is saved.
     * [after] is the data to save; [changed] the chosen syncs that come out different.
     * [startRemoving] would begin to remove songs from their target, [removeFreely] would no longer ask before
     * a big removal: said by name before applying, and in [after] only when the person said yes to them.
     */
    data class Plan(
        val after: StoreData, val syncs: Int, val rows: List<Row>, val changed: Set<String>,
        val startRemoving: List<SyncJob>, val removeFreely: List<SyncJob>,
    ) {
        val asks: Boolean get() = startRemoving.isNotEmpty() || removeFreely.isNotEmpty()
    }

    /**
     * [p] on the syncs [ids] (those a selection can take: [BulkEdit.selected]). [removals] is the yes to what
     * lets a sync remove songs; without it that part is left out and all the rest is done. [weekday] is the
     * day of a weekly timing that names none.
     */
    fun plan(d: StoreData, ids: Set<String>, p: SyncProfile, removals: Boolean, weekday: Int): Plan {
        val chosen = BulkEdit.selected(d, ids).map { it.id }
        val mine = chosen.toSet()
        fun jobs(s: StoreData, which: Collection<String> = chosen) = s.jobs.filter { it.id in which }
        val willMirror = if (p.changes != ProfileChanges.MIRROR) emptyList() else jobs(d).filter { plain(it) && BulkEdit.takesRemovals(it) && !it.mirrorRemovals }
        val rows = ArrayList<Row>()
        var now = d
        var freely = emptyList<SyncJob>()
        for (part in parts(p)) {
            val was = now
            val before = jobs(was)
            var waits = emptySet<String>()
            var takes: (SyncJob) -> Boolean = { true }
            now = when (part) {
                Part.TIMING -> { takes = BulkEdit::scheduled; timed(was, mine, p, weekday) }
                Part.WIFI -> BulkEdit.schedule(was, mine, BulkEdit.ScheduleChange(wifiOnly = p.wifiOnly), weekday)
                Part.CHANGES -> {
                    if (p.changes == ProfileChanges.ARCHIVE) {
                        takes = ::takesChanges
                        edited(was, before.filter(takes)) { it.copy(archive = true, mirrorRemovals = false, followsChanges = false, keepOrder = false) }
                    } else {
                        takes = { plain(it) && BulkEdit.takesRemovals(it) }
                        if (!removals) waits = willMirror.mapTo(HashSet()) { it.id }
                        BulkEdit.removals(was, before.filter { takes(it) && it.id !in waits }.mapTo(HashSet()) { it.id }, p.changes == ProfileChanges.MIRROR)
                    }
                }
                Part.RENEWS -> {
                    // Those that would mirror with the yes are counted too, so the question is whole before the answer.
                    val would = willMirror.mapTo(HashSet()) { it.id }
                    takes = { BulkEdit.takesRenews(it) }
                    if (p.renews == true) freely = before.filter { (takes(it) || it.id in would) && !it.followsChanges }
                    if (!removals) waits = freely.mapTo(HashSet()) { it.id }
                    if (p.renews == true && !removals) was else BulkEdit.renews(was, mine, p.renews == true)
                }
                Part.ORDER -> { takes = BulkEdit::takesOrder; BulkEdit.keepOrder(was, mine, p.keepOrder == true) }
                Part.MATCHING -> { takes = BulkEdit::takesMatching; BulkEdit.matching(was, mine, p.matching) }
                Part.BLOCKLIST -> { takes = ::plain; edited(was, before.filter(takes)) { it.copy(blocklistMode = p.blocklist!!) } }
                Part.AI -> { takes = ::plain; edited(was, before.filter(takes)) { it.copy(aiFilterMode = p.aiFilter!!) } }
                Part.COVER -> { takes = ::takesCover; edited(was, before.filter(takes)) { it.copy(copyCover = p.copyCover!!) } }
                Part.RATINGS -> { takes = BulkEdit::takesRatings; BulkEdit.ratings(was, mine, p.ratings!!) }
            }
            val after = now.jobs.associateBy { it.id }
            val changes = before.count { after[it.id] != it }
            val keeps = before.filter { it.id !in waits && !takes(it) }.groupingBy { why(part, it) }.eachCount().toSortedMap()
            rows += Row(part, changes, before.size - changes - keeps.values.sum() - waits.size, waits.size, keeps)
        }
        val ends = now.jobs.associateBy { it.id }
        val changed = jobs(d).filter { ends[it.id] != it }.mapTo(LinkedHashSet()) { it.id }
        return Plan(now, chosen.size, rows, changed, jobs(d, willMirror.map { it.id }), jobs(d, freely.map { it.id }))
    }

    private fun timed(d: StoreData, ids: Set<String>, p: SyncProfile, weekday: Int): StoreData {
        schedule(d, p)?.let { s -> return BulkEdit.schedule(d, ids, BulkEdit.ScheduleChange(scheduleId = s.id), weekday) }
        return BulkEdit.schedule(d, ids, BulkEdit.ScheduleChange(whole = Schedules.spec(p.everyMinutes ?: 0, p.at, p.days)), weekday)
    }

    private fun edited(d: StoreData, those: List<SyncJob>, fn: (SyncJob) -> SyncJob): StoreData {
        val ids = those.mapTo(HashSet()) { it.id }
        val jobs = d.jobs.map { if (it.id in ids) fn(it) else it }
        return if (jobs == d.jobs) d else d.copy(jobs = jobs)
    }

    /** A sync still being made, with [p]'s options: the same rules as [plan], for one sync that is not saved yet. */
    fun onNew(d: StoreData, job: SyncJob, p: SyncProfile, removals: Boolean, weekday: Int): SyncJob =
        plan(d.copy(jobs = listOf(job), handedOver = emptyMap(), groups = emptyList()), setOf(job.id), p, removals, weekday).after.jobs.single()
}
