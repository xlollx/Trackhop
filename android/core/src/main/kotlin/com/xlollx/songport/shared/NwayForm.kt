package com.xlollx.songport.shared

import com.xlollx.songport.platform.Env
import com.xlollx.songport.shared.NwayEdit.Draft
import com.xlollx.songport.shared.NwayEdit.Item
import com.xlollx.songport.shared.NwayEdit.Mode

/**
 * What a multi sync does, said by what happens to its playlists (2.5.0): one gives and the others
 * receive, all update each other, or some do and the rest only receive. Told from its playlists'
 * ways alone, so every multi sync made before has its place and nothing is stored anew.
 */
enum class NwayKind {
    /** One playlist passes its changes on, the others receive. */
    FROM_ONE,
    /** Every playlist passes its changes on to all the others. */
    EQUAL,
    /** Two or more update each other, the others only receive. */
    MIXED;

    companion object {
        /** [updating]: how many playlists pass their changes on, of [all]. */
        fun of(updating: Int, all: Int): NwayKind = if (updating <= 1) FROM_ONE else if (updating >= all) EQUAL else MIXED

        fun of(members: List<Nway.Member>): NwayKind = of(members.count { it.main }, members.size)
    }
}

/** The songs that only this exact copy has stay there until the user says they may go ([SyncJob.unconfirmedExact]). */
val Nway.Member.toConfirm: Boolean get() = !main && !keepMine && down.unconfirmedExact

/**
 * The multi sync's editor (2.5.0) over [NwayEdit.Draft]: the choice of two at its top ([equal]) and
 * one flat list of playlists. An item that is [Mode.TWO_WAY] passes its changes on: with "Copy from
 * one" it is the only one, the playlist the sync starts from; with "Keep them equal" they update each
 * other. The others receive, keeping what the user adds there or as an exact copy.
 *
 * Which playlist can be what is [NwayEdit.role]'s to say, never this class's: [Env] is what it asks
 * it about, null for the service's own facts alone.
 */
data class NwayForm(val items: List<Item>, val equal: Boolean) {
    /** The playlists that update each other; with "Copy from one", the one the sync starts from. */
    val updating: List<Item> get() = items.filter { it.mode == Mode.TWO_WAY }
    val receiving: List<Item> get() = items.filter { it.mode != Mode.TWO_WAY }

    val kind: NwayKind get() = if (!equal) NwayKind.FROM_ONE else if (receiving.isEmpty()) NwayKind.EQUAL else NwayKind.MIXED

    /** The playlist "Copy from one" starts from; null while none is chosen. */
    val start: Item? get() = if (equal) null else updating.firstOrNull()

    /** "Keep them equal" with fewer than two playlists that update each other: nothing to keep equal yet. */
    val needsEquals: Boolean get() = equal && updating.size < 2

    /** What the engine saves: its source is the first playlist that updates the others and exists already, the rest its targets in their order. */
    fun draft(name: String): Draft {
        val source = items.firstOrNull { it.mode == Mode.TWO_WAY && it.playlistId != null } ?: items.firstOrNull { it.mode == Mode.TWO_WAY }
        return Draft(name, source, items.filter { it !== source })
    }

    /**
     * The other choice at the top. To "Keep them equal": every playlist that can updates the others,
     * the others go on as they were. One the sync started from that cannot be kept equal receives like
     * them; where it cannot even do that (a chart, a friend's playlist) it stays, for
     * [NwayEdit.problem] to say why this cannot be saved. To "Copy from one": the first of the list is where the sync
     * starts, and the others receive and keep the user's additions, so nothing is taken from them.
     */
    fun withEqual(to: Boolean, env: Env? = null): NwayForm = when {
        to == equal -> this
        to -> NwayForm(items.map { i ->
            val can = NwayEdit.modes(i, env)
            if (Mode.TWO_WAY in can) i.copy(mode = Mode.TWO_WAY) else if (i.mode == Mode.TWO_WAY && Mode.KEEP in can) i.copy(mode = Mode.KEEP) else i
        }, true)
        else -> {
            val first = items.indexOfFirst { it.mode == Mode.TWO_WAY && it.playlistId != null }
            NwayForm(items.mapIndexed { i, x -> if (i != first && x.mode == Mode.TWO_WAY) x.copy(mode = Mode.KEEP) else x }.startFirst(), false)
        }
    }

    /**
     * The answer to "If you change something in this playlist?" for the one at [index]. A playlist of
     * "Copy from one" whose changes reach all the others makes the sync one of equals: it and the one
     * the sync started from update each other.
     */
    fun withMode(index: Int, mode: Mode): NwayForm {
        val item = items.getOrNull(index) ?: return this
        return NwayForm(items.toMutableList().also { it[index] = item.copy(mode = mode) }, equal || (mode == Mode.TWO_WAY && item != start))
    }

    /** This form where one change is saved at once, with no choice at a top: equals left with only one that gives are "Copy from one". */
    fun settled(): NwayForm = if (equal && updating.size == 1) copy(equal = false) else this

    /**
     * This form with what the user answered about the songs that only an exact copy has ([Item.asked]):
     * [yes] for each playlist that becomes one by saving it, all of them named by the question that was
     * answered. No question, no yes. One that is an exact copy already keeps the answer it has.
     * [changes]: what saving it changes; null for a new multi sync, where all of it is new.
     */
    fun answered(yes: Boolean, changes: List<NwayEdit.Change>? = null): NwayForm {
        val now = losing(changes)
        return copy(items = items.map { i -> if (now.any { it === i }) i.copy(asked = yes) else i })
    }

    /** The playlists that exist and become an exact copy by saving this form ([changes] as [answered] has it), not agreed to yet: the question names them. */
    fun losing(changes: List<NwayEdit.Change>? = null): List<Item> =
        (if (changes == null) items.filter { it.mode == Mode.EXACT && it.playlistId != null } else changes.filter(::takesSongs).map { it.item }).filter { it.asked != true }

    /** The user has just been told what an exact copy takes out of the playlist [downId], and said yes ([Item.asked]). Of the others nothing was said: a mark a script left on them stays. */
    fun agreed(downId: String?): NwayForm = copy(items = items.map { if (downId != null && it.downId == downId) it.copy(asked = true) else it })

    /** One more playlist, as the choice at the top takes it: equal to the others where it can be, else receiving and keeping the user's additions. */
    fun plus(item: Item, env: Env? = null): NwayForm = copy(items = items + item.copy(mode = if (equal && Mode.TWO_WAY in NwayEdit.modes(item, env)) Mode.TWO_WAY else Mode.KEEP))

    /** [item] in place of the one at [index], its way kept where the new playlist can go it. */
    fun replaced(index: Int, item: Item, env: Env? = null): NwayForm {
        val old = items.getOrNull(index) ?: return this
        // What starts the sync only has to give its songs, whatever else it can.
        return copy(items = items.toMutableList().also { it[index] = if (old === start) item.copy(mode = Mode.TWO_WAY) else NwayEdit.fitted(item, old.mode, env) })
    }

    fun without(index: Int): NwayForm = copy(items = items.filterIndexed { i, _ -> i != index })

    /**
     * "Copy from one" starting from [item]. One that is in the sync already trades places with the old
     * start, which then receives and keeps the user's additions (one that cannot be written to leaves
     * the sync); one from outside takes the old start's place.
     */
    fun startingFrom(item: Item, env: Env? = null): NwayForm {
        val old = start
        val at = items.indexOfFirst { it === item || (it.downId != null && it.downId == item.downId) || it.same(item) }
        if (old != null && at >= 0 && items[at] === old) return this
        val rest = items.filterIndexed { i, x -> i != at && x !== old }
        val traded = if (at >= 0 && old != null && Mode.KEEP in NwayEdit.modes(old, env)) listOf(old.copy(mode = Mode.KEEP)) else emptyList()
        return NwayForm(listOf((if (at >= 0) items[at] else item).copy(mode = Mode.TWO_WAY)) + traded + rest, false)
    }

    /** This form with whose the playlist it starts from is, asked where nobody did: whether it can receive once another takes its place. */
    suspend fun lookedStart(env: Env): NwayForm {
        val s = start?.takeIf { it.owned == null } ?: return this
        val owned = NwayEdit.looked(env, Draft("", null, listOf(s.copy(mode = Mode.KEEP)))).targets.single().owned ?: return this
        return copy(items = items.map { if (it === s) it.copy(owned = owned) else it })
    }

    /**
     * What saving this form changes in [group], in the form's own words. Among equals no playlist is
     * first: the one the engine starts from moving to another is no news, unless that one only received
     * until now. With "Copy from one" the playlist the sync now starts from is one line.
     */
    fun changes(group: SharedGroup, members: List<Nway.Member>, name: String): List<NwayEdit.Change> {
        val was = NwayEdit.draftOf(group, members).items.associateBy { it.downId }
        val all = NwayEdit.changes(group, members, draft(name))
        return if (equal) all.mapNotNull { c ->
            if (c.kind != NwayEdit.Change.Kind.SOURCE) return@mapNotNull c
            // A new one has its own line already.
            was[c.item.downId]?.mode?.takeIf { it != Mode.TWO_WAY }?.let { NwayEdit.Change(c.item, NwayEdit.Change.Kind.MODE, it) }
        } else all.filterNot { c -> c.kind == NwayEdit.Change.Kind.ADDED && c.item === start && all.any { it.kind == NwayEdit.Change.Kind.SOURCE } }
    }

    companion object {
        /** A new multi sync: from [start] when one is chosen already. */
        fun new(start: Item? = null) = NwayForm(listOfNotNull(start?.copy(mode = Mode.TWO_WAY)), false)

        /** A saved one as it is: two or more playlists that update each other are "Keep them equal", else "Copy from one". */
        fun of(d: Draft): NwayForm = NwayForm(d.items, d.items.count { it.mode == Mode.TWO_WAY } > 1)

        /** A change that makes a playlist that exists an exact copy: the songs only it has go, once the user has said so. */
        fun takesSongs(c: NwayEdit.Change): Boolean = c.item.mode == Mode.EXACT && c.item.playlistId != null &&
            (c.kind == NwayEdit.Change.Kind.MODE || c.kind == NwayEdit.Change.Kind.ADDED)

        private fun List<Item>.startFirst(): List<Item> = sortedBy { it.mode != Mode.TWO_WAY }

        /**
         * What the next runs do because of [changes], beyond each playlist's own line: [MERGES] when a
         * playlist starts to update the others (their songs are merged, and one removed in the past can
         * come back), [STOPS] when one no longer does, [REMOVES] when one becomes an exact copy.
         */
        fun consequences(changes: List<NwayEdit.Change>): Set<Consequence> = buildSet {
            for (c in changes) when (c.kind) {
                NwayEdit.Change.Kind.ADDED, NwayEdit.Change.Kind.MODE -> {
                    if (c.item.mode == Mode.TWO_WAY) add(Consequence.MERGES)
                    if (takesSongs(c)) add(Consequence.REMOVES)
                    if (c.was == Mode.TWO_WAY) add(Consequence.STOPS)
                }
                else -> Unit
            }
        }
    }

    enum class Consequence { MERGES, STOPS, REMOVES }
}
