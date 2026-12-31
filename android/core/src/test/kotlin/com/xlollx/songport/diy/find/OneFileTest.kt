package com.xlollx.songport.diy.find

import com.xlollx.songport.diy.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A HAR file does not say where the playlists end and the one playlist begins: every call of the bench's cases is given to both steps, in the
 * order they left, as the server does. What is accepted without asking is right then too.
 */
class OneFileTest {
    private fun both(c: BenchCase) = ListFinder().apply { c.calls.forEach { (_, call) -> GuideStep.entries.forEach { add(it, call) } } }

    private fun titles(l: FoundList) = l.all.map { it.title.trim() }.filter { it.isNotEmpty() }

    @Test fun whatIsAcceptedWithoutStepsIsRight() {
        val wrong = ArrayList<String>()
        val out = StringBuilder()
        var sure = 0; var asked = 0; var right = 0
        // Beside the phone's guide, which knows the step of every call.
        val changed = ArrayList<String>()
        fun kind(f: Finding) = when (f) { is Finding.Sure -> "accepted"; is Finding.Ask -> "asked"; is Finding.None -> "not found" }
        for (n in FinderBench.names()) {
            val c = FinderBench.case(n)
            val f = both(c)
            val phone = ListFinder().apply { c.calls.forEach { (s, call) -> add(s, call) } }
            for ((what, found, truth) in listOf(Triple("playlists", f.playlists(), c.playlists), Triple("songs", f.tracks(), c.tracks))) {
                if (truth.isEmpty() && !c.negative) continue
                (if (what == "songs") phone.tracks() else phone.playlists()).let { p -> if (kind(p) != kind(found)) changed += "$n $what: ${kind(p)} on the phone, ${kind(found)} from a file" }
                val names = truth.map { it.title.trim() }
                fun ok(l: FoundList) = titles(l).let { t -> if (what == "songs") t == names else t.containsAll(names) && t.size <= names.size + 2 }
                when (found) {
                    is Finding.Sure -> { sure++; if (ok(found.list)) right++ else wrong += "$n $what: ${titles(found.list).size} for ${names.size}, ${found.list.list}" }
                    is Finding.Ask -> { asked++; if (found.lists.any(::ok)) right++ else out.append("$n $what asked, none right: ${found.lists.map { it.list.toString() + " " + titles(it).size }} for ${names.size}\n") }
                    is Finding.None -> out.append("$n $what none ${found.why} (expected ${c.expected})\n")
                }
            }
        }
        println("without steps: $sure accepted, $asked asked, $right right\n$out\nCHANGED ${changed.size}: $changed\nWRONG: $wrong")
        assertEquals(emptyList<String>(), wrong)
        assertTrue("$right", right > 0)
    }
}
