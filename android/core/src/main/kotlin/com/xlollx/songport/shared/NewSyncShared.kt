package com.xlollx.songport.shared

import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.shared.NwayEdit.Item
import com.xlollx.songport.shared.NwayEdit.Mode
import kotlinx.serialization.Serializable

/**
 * What the two kinds of a new sync, classic and multi, have in common while its page is open (2.6.0):
 * the page's switch goes from one to the other and back, and what was entered goes along. Each kind
 * keeps the rest of its own choices to itself, and finds them again when it is shown again.
 *
 * Only what the user changed on one side is written to the other ([taking]): a link, Shazam or a radio
 * as the classic sync's source has no place in a multi sync, and is still there on the way back.
 */
@Serializable
data class NewSyncShared(
    val name: String = "",
    /** As the colour picker holds it: a ready colour, a label, or a colour of the user's own. */
    val color: String? = null,
    /** The tags' fields and the tags added, as the page keeps them. */
    val tags: List<String> = NO_TAGS,
    val timing: Timing = Timing(),
    val wifiOnly: Boolean = false,
    /** The playlist the sync starts from, and the first it writes to; null: none, or one the other kind cannot have ([sourceHeld], [targetHeld]). */
    val source: End? = null,
    val target: End? = null,
    /** This kind has a source (a target) that has no place in the other: nothing takes its place but another choice of the user's. */
    val sourceHeld: Boolean = false,
    val targetHeld: Boolean = false,
) {
    @Serializable
    data class Timing(val every: Int = 0, val at: String = "09:00", val days: String = "", val scheduleId: String? = null, val saved: Boolean = false)

    /** A playlist at one end; [playlistId] null: a new one, made on its service. */
    @Serializable
    data class End(val provider: String, val playlistId: String?, val name: String = "", val count: Int = -1, val owned: Boolean? = null) {
        fun same(o: End?) = o != null && provider == o.provider && playlistId == o.playlistId
        val item: Item get() = Item(provider, playlistId, name, count, owned = owned)
    }

    /** What the user leaves behind on one kind: [now], and [was] when that kind was shown. [unsaved]: leaving the page would lose something. [turn]: each switch is taken once. */
    @Serializable
    data class Left(val turn: Int, val now: NewSyncShared, val was: NewSyncShared, val unsaved: Boolean)

    /** This kind's own values with what was changed on the other one; an end that is empty here takes the other's all the same. */
    fun taking(left: Left): NewSyncShared {
        val (_, now, was) = left
        fun end(mine: End?, held: Boolean, n: End?, w: End?): End? =
            if (n == null || n.same(mine)) mine else if (!n.same(w) || (mine == null && !held)) n else mine
        val s = end(source, sourceHeld, now.source, was.source)
        val t = end(target, targetHeld, now.target, was.target)
        return copy(
            name = if (now.name != was.name) now.name else name,
            color = if (now.color != was.color) now.color else color,
            tags = if (now.tags != was.tags) now.tags else tags,
            timing = if (now.timing != was.timing) now.timing else timing,
            wifiOnly = if (now.wifiOnly != was.wifiOnly) now.wifiOnly else wifiOnly,
            source = s, target = t, sourceHeld = sourceHeld && s === source, targetHeld = targetHeld && t === target,
        )
    }

    companion object {
        val NO_TAGS = listOf("", "")
        fun encode(s: NewSyncShared): String = json.encodeToString(serializer(), s)
        fun decode(s: String): NewSyncShared? = runCatching { json.decodeFromString(serializer(), s) }.getOrNull()
        fun encodeLeft(l: Left): String = json.encodeToString(Left.serializer(), l)
        fun decodeLeft(s: String): Left? = runCatching { json.decodeFromString(Left.serializer(), s) }.getOrNull()
        fun of(i: Item) = End(i.provider, i.playlistId, i.name, i.count, i.owned)
    }
}

/** The two playlists of this form that a classic sync would have: the one it starts from (among equals the first that has songs), and the first of the others. */
fun NwayForm.pair(): Pair<Item?, Item?> {
    val from = if (equal) items.firstOrNull { it.playlistId != null } else start
    return from to items.firstOrNull { it !== from }
}

/**
 * This form with [source] and [target] in the places of its [pair]: what a classic sync had chosen
 * meanwhile (null: nothing to put there). The same playlists change nothing, their ways and the
 * others' stay; a playlist that was further down the list is not there twice.
 */
fun NwayForm.withPair(source: Item?, target: Item?, env: Env? = null): NwayForm {
    val (from, to) = pair()
    fun one(a: Item?, b: Item?) = a != null && b != null && a.provider == b.provider && a.playlistId == b.playlistId
    val s = if (source == null || one(from, source)) from else source.copy(
        // As the choice at the top has it (withEqual): one that cannot be equal receives, or stays for NwayEdit.problem to say why.
        mode = if (!equal) Mode.TWO_WAY else NwayEdit.modes(source, env).let { if (Mode.TWO_WAY !in it && Mode.KEEP in it) Mode.KEEP else Mode.TWO_WAY },
    )
    val t = (
        if (target == null || one(to, target)) to
        // Never an exact copy by itself: that was said of another playlist, and the classic page did not show it.
        else if (to == null || to.mode == Mode.TWO_WAY) copy(items = emptyList()).plus(target, env).items.single()
        else target.copy(mode = Mode.KEEP)
    )?.takeUnless { s != null && it.same(s) }
    if (s === from && t === to) return this
    val rest = items.filter { i -> i !== from && i !== to && listOfNotNull(s, t).none { it.same(i) } }
    return copy(items = listOfNotNull(s, t) + rest)
}
