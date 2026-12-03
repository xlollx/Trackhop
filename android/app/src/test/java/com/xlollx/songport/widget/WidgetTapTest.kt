package com.xlollx.songport.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** A widget row opens its own card by id; a sync and a multi sync of the same name never get mixed up. */
class WidgetTapTest {
    @Test fun aClassicSyncIsFocusedByItsOwnId() {
        val t = WidgetTap.of("job-1", null)
        assertEquals("job-1", t.jobId)
        assertEquals("trackhop://sync/job-1", t.uri)
    }

    @Test fun aMultiSyncIsFocusedOnItsAnchorCardAndAddressedByItsGroup() {
        val t = WidgetTap.of("anchor-7", "grp-3")
        assertEquals("anchor-7", t.jobId)
        assertEquals("trackhop://group/grp-3", t.uri)
    }

    @Test fun rowsAddressDifferentlyEvenWithEqualIds() {
        assertNotEquals(WidgetTap.of("x", null).uri, WidgetTap.of("x", "x").uri)
    }
}
