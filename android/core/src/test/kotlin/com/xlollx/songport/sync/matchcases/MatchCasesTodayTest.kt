package com.xlollx.songport.sync.matchcases

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Writes [MatchCasesToday]'s measurements to build/matchcases/today.md. It only measures: green whatever the scores are. */
class MatchCasesTodayTest {
    @Test fun writesTodaysScores() {
        val text = MatchCasesToday.report()
        File("build/matchcases").mkdirs()
        File("build/matchcases/today.md").writeText(text)
        val missing = MatchCases.cases.filter { "| ${it.id} |" !in text }
        assertTrue("pairs without a row: ${missing.map { it.id }}", missing.isEmpty())
    }
}
