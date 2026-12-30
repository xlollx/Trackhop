package com.xlollx.songport.ui

import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.toConfirm

/**
 * How a multi sync stands, from its services' last runs, by the rules of every other card
 * ([cardStatus]): each of its syncs is read as a card would read it, and the most serious thing left
 * for the user is what the group says, with the service it is about. Kotlin puro: coperto dai test.
 */
internal object NwayStatus {
    /** One service of the group: the state its card would show, the sync and the run it comes from, and the count that goes with it. */
    data class Member(
        val member: Nway.Member, val status: CardStatus, val job: SyncJob, val report: SyncReport?,
        /** Removals on hold ([CardStatus.HELD_BACK], [CardStatus.TO_CONFIRM]: 0 where no run has counted them yet), songs in doubt ([Nway.inDoubt]), songs to add next run ([CardStatus.NOT_ADDED]), not found ([CardStatus.NOT_FOUND]) or matches to check ([CardStatus.TO_CHECK]); else 0. */
        val count: Int = 0,
        /** Songs its own last runs did not find, whatever its state says first, and the run that left most of them. */
        val notFound: Int = 0, val notFoundReport: SyncReport? = null,
        /**
         * Among [notFound], and among [count] with [CardStatus.NOT_FOUND] ([refusedCount]), the songs its service
         * found and refused when they were added (SyncReport.rejected): to fix all the same, said apart.
         */
        val refused: Int = 0, val refusedCount: Int = 0,
    ) {
        val provider: String get() = member.playlist.provider
    }

    /**
     * The group: [status] is its most serious state, [about] the services in it (one: the card names
     * it), [count] their removals on hold, songs not found or matches to check added up.
     */
    data class Group(
        val status: CardStatus, val about: List<Member>, val count: Int, val members: List<Member>,
        val last: Long, val paused: Boolean,
        /** Otherwise up to date, only some targets left songs not found ("Updated · 1 not found (Amazon Music)"). */
        val updatedButNotFound: Boolean = false,
        /** Among [count] of songs not found, those the services refused when they were added ([Member.refused]). */
        val refused: Int = 0,
    ) {
        /** The one service the state is about, when it is one. */
        val provider: String? get() = about.map { it.provider }.distinct().singleOrNull()
    }

    /**
     * What waits for the user first, then what needs nothing from them. A real failure comes before
     * removals on hold, as on a card; no internet is not a failure (the sync runs again by itself),
     * so it only shows when nothing else is waiting.
     */
    private val SERIOUS = listOf(CardStatus.ERROR, CardStatus.TO_CONFIRM, CardStatus.HELD_BACK, CardStatus.INCOMPLETE, CardStatus.NOT_ADDED, CardStatus.NOT_FOUND, CardStatus.TO_CHECK, CardStatus.OFFLINE, CardStatus.GOES_ON)

    private fun rank(s: CardStatus): Int = SERIOUS.indexOf(s).let { if (it < 0) SERIOUS.size else it }

    private fun report(d: StoreData, job: SyncJob): SyncReport? = d.reports.firstOrNull { it.id == job.lastReportId }

    /** One sync of a member, at rest. An empty source is no news here: a new playlist that only receives sends nothing. */
    private fun one(d: StoreData, job: SyncJob): Triple<CardStatus, SyncJob, SyncReport?> {
        val r = report(d, job)
        return Triple(cardStatus(isRunning = false, enabled = true, report = r, radio = true, goesOn = DailyResume.active(d, job.id) != null), job, r)
    }

    /** [m] at rest: the more serious of its two syncs (a target has one). One turned off asks for nothing; both off, the service is. */
    fun member(d: StoreData, m: Nway.Member): Member {
        val on = listOfNotNull(m.down, m.up).filter { it.enabled }
        val worst = on.map { one(d, it) }.minByOrNull { rank(it.first) } ?: return Member(m, CardStatus.DISABLED, m.down, report(d, m.down), 0, 0, null)
        // An exact copy nobody has said yes to: its own songs wait, counted by a run or not. Only a failure comes before.
        // Songs that its service may only hide: they wait as well, for as long as that is not settled, and its own sync's preview lists them.
        val doubt = if (m.up in on) Nway.inDoubt(d, m) else 0
        val (status, job, r) = when {
            m.toConfirm && m.down in on && rank(worst.first) > rank(CardStatus.TO_CONFIRM) -> Triple(CardStatus.TO_CONFIRM, m.down, report(d, m.down))
            doubt > 0 && rank(worst.first) > rank(CardStatus.HELD_BACK) -> Triple(CardStatus.TO_CONFIRM, m.up!!, report(d, m.up!!))
            else -> worst
        }
        val count = when (status) {
            CardStatus.HELD_BACK -> on.mapNotNull { report(d, it) }.maxOf { it.heldBack }
            CardStatus.TO_CONFIRM -> if (job.id == m.down.id) r?.heldBack ?: 0 else doubt
            // Matched songs the service did not take this time: the next run adds them.
            CardStatus.NOT_ADDED -> r?.notAdded?.size ?: 0
            // What the service lacks is in the report of the sync that brings the group to it.
            CardStatus.NOT_FOUND -> r?.unmatchedTracks?.size ?: 0
            // Matches to double-check, as a card counts them (SyncFilter's "to fix" counts them too).
            CardStatus.TO_CHECK -> r?.reviewTracks?.size ?: 0
            CardStatus.ADDS_WAIT -> r?.addsWaiting ?: 0
            else -> 0
        }
        // Counted as the card counts them: the structured list, else the names (older or plain reports).
        fun nfOf(x: SyncReport) = maxOf(x.unmatchedTracks.size, x.unmatched.size)
        val nf = on.mapNotNull { report(d, it) }.filter { nfOf(it) > 0 }
        val refusedCount = if (status == CardStatus.NOT_FOUND) r?.refusedTracks?.size ?: 0 else 0
        return Member(m, status, job, r, count, nf.sumOf { nfOf(it) }, nf.maxByOrNull { nfOf(it) }, nf.sumOf { it.refusedTracks.size }, refusedCount)
    }

    fun group(d: StoreData, members: List<Nway.Member>): Group {
        val jobs = members.flatMap { listOfNotNull(it.down, it.up) }
        val all = members.map { member(d, it) }
        val last = jobs.maxOfOrNull { it.lastRunEpoch } ?: 0L
        val paused = jobs.isNotEmpty() && jobs.none { it.enabled }
        val worst = all.minByOrNull { rank(it.status) }?.status
        val status = when {
            paused -> CardStatus.DISABLED
            worst == null || all.filter { it.status != CardStatus.DISABLED }.all { it.status == CardStatus.NEVER } -> CardStatus.NEVER
            worst in SERIOUS -> worst
            else -> CardStatus.OK
        }
        // At rest and otherwise fine, but a target's own runs left songs not found: the group says so, and where.
        val lacking = all.filter { it.notFound > 0 }
        if (status == CardStatus.OK && lacking.isNotEmpty()) {
            return Group(CardStatus.NOT_FOUND, lacking, lacking.sumOf { it.notFound }, all, last, paused, updatedButNotFound = true, refused = lacking.sumOf { it.refused })
        }
        val about = if (status in SERIOUS) all.filter { it.status == status } else emptyList()
        return Group(status, about, about.sumOf { it.count }, all, last, paused, refused = about.sumOf { it.refusedCount })
    }

    /** The services that failed: the group's page lists them first, each leading to its fix. */
    fun failing(g: Group): List<Member> = g.members.filter { it.status == CardStatus.ERROR }
}
