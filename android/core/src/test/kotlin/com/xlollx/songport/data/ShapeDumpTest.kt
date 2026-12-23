package com.xlollx.songport.data

import kotlinx.serialization.encodeToString
import org.junit.Assert.fail
import org.junit.Test

/** Prints the shape in its failure: the only output a test leaves in the log. */
class ShapeDumpTest {
    @Test fun write() = fail("SHAPE" + kotlinx.serialization.json.Json.encodeToString(SavedShape.now()) + "EPAHS")
}
