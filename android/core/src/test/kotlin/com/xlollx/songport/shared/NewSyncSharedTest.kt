package com.xlollx.songport.shared

import com.xlollx.songport.shared.NewSyncShared.End
import com.xlollx.songport.shared.NewSyncShared.Left
import com.xlollx.songport.shared.NwayEdit.Item
import com.xlollx.songport.shared.NwayEdit.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The switch of a new sync's page: what goes from one kind to the other, what stays, and that there and back changes nothing. */
class NewSyncSharedTest {
    private val a = End("sa", "a", "Road trip", 8, true)
    private val b = End("sb", "b", "Workout", 3, true)
    private val c = End("sc", "c", "Evening", 5, true)
    private val empty = NewSyncShared()
    private fun left(now: NewSyncShared, was: NewSyncShared = empty) = Left(1, now, was, true)

    @Test fun whatWasEnteredGoesAlong() {
        val now = empty.copy(name = "Mine", color = "red", tags = listOf("", "", "mood", "gym"), wifiOnly = true, source = a, target = b)
        assertEquals(now, empty.taking(left(now)))
    }

    @Test fun whatWasNotTouchedDoesNotReplaceTheOtherKindsOwn() {
        // The multi sync starts hourly, the classic one by hand: neither default goes across.
        val hourly = empty.copy(timing = NewSyncShared.Timing(every = 60))
        assertEquals(60, hourly.taking(left(empty.copy(name = "Mine"))).timing.every)
        assertEquals(1440, hourly.taking(left(empty.copy(timing = NewSyncShared.Timing(every = 1440)))).timing.every)
        // A name taken away is a change too.
        assertEquals("", empty.copy(name = "Mine").taking(left(empty, empty.copy(name = "Mine"))).name)
    }

    @Test fun aSourceWithNoPlaceInTheOtherKindIsStillThereOnTheWayBack() {
        val link = empty.copy(sourceHeld = true)
        // Nothing chosen meanwhile, or the same as before: the link stays.
        assertEquals(link, link.taking(left(empty)))
        assertEquals(link, link.taking(left(empty.copy(source = a), empty.copy(source = a))))
        // Another playlist chosen meanwhile takes its place.
        val chosen = link.taking(left(empty.copy(source = a)))
        assertEquals(a, chosen.source)
        assertTrue(!chosen.sourceHeld)
        // And it never empties the other side.
        assertEquals(a, empty.copy(source = a).taking(left(link)).source)
    }

    @Test fun anEmptyEndIsFilledEvenIfItWasNotJustChosen() {
        assertEquals(a, empty.taking(left(empty.copy(source = a), empty.copy(source = a))).source)
    }

    @Test fun itSurvivesTheSavedState() {
        val l = left(empty.copy(name = "Mine", source = a, target = End("sb", null), sourceHeld = true))
        assertEquals(l, NewSyncShared.decodeLeft(NewSyncShared.encodeLeft(l)))
        assertEquals(l.now, NewSyncShared.decode(NewSyncShared.encode(l.now)))
        assertNull(NewSyncShared.decodeLeft("not this"))
    }

    // ---- the multi sync's two

    private fun item(e: End, mode: Mode = Mode.KEEP) = e.item.copy(mode = mode)
    private fun ids(f: NwayForm) = f.items.map { it.playlistId to it.mode }

    @Test fun sourceAndTargetBecomeStartsHereAndReceive() {
        val f = NwayForm(emptyList(), false).withPair(a.item, b.item)
        assertEquals(listOf("a" to Mode.TWO_WAY, "b" to Mode.KEEP), ids(f))
        assertEquals("a", f.start?.playlistId)
        val equal = NwayForm(emptyList(), true).withPair(a.item, b.item)
        assertEquals(listOf("a" to Mode.TWO_WAY, "b" to Mode.TWO_WAY), ids(equal))
        // One end alone.
        assertEquals(listOf("b" to Mode.KEEP), ids(NwayForm(emptyList(), false).withPair(null, b.item)))
    }

    @Test fun thereAndBackLeavesTheFormAsItWas() {
        for (equal in listOf(false, true)) {
            val f = NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT), item(c)), equal)
            val (s, t) = f.pair()
            assertSame(f, f.withPair(NewSyncShared.of(s!!).item, NewSyncShared.of(t!!).item))
        }
    }

    @Test fun anotherSourceOrTargetTakesThePlaceAndTheOthersStay() {
        val d = End("sd", "d", "Late", 2, true)
        val f = NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT), item(c, Mode.EXACT)), false)
        assertEquals(listOf("d" to Mode.TWO_WAY, "b" to Mode.EXACT, "c" to Mode.EXACT), ids(f.withPair(d.item, b.item)))
        assertEquals(listOf("a" to Mode.TWO_WAY, "d" to Mode.KEEP, "c" to Mode.EXACT), ids(f.withPair(a.item, d.item)))
        // The two swapped, and the third made the source: nobody twice.
        assertEquals(listOf("b" to Mode.TWO_WAY, "a" to Mode.KEEP, "c" to Mode.EXACT), ids(f.withPair(b.item, a.item)))
        assertEquals(listOf("c", "b"), f.withPair(c.item, b.item).items.map { it.playlistId })
    }

    @Test fun amongEqualsTheFirstThatHasSongsIsTheSource() {
        val new = Item("sb", null, "", mode = Mode.TWO_WAY)
        val f = NwayForm(listOf(new, item(a, Mode.TWO_WAY)), true)
        assertEquals("a" to null, f.pair().let { it.first?.playlistId to it.second?.playlistId })
        assertEquals("sb", f.pair().second?.provider)
        assertSame(f, f.withPair(a.item, End("sb", null).item))
    }
}
