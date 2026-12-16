package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Hopback's wordmark on the server: the same outlines as the site's SVG and the app's drawable, drawn whole. */
class HopbackMarkTest {
    private fun repoFile(path: String): File? = listOf(File("../$path"), File(path)).firstOrNull { it.isFile }

    @Test fun theOutlinesFillTheirBox() {
        val b = HopbackMark.path().bounds2D
        assertEquals(0.0, b.minX, 0.01)
        assertEquals(0.0, b.minY, 0.01)
        assertEquals(HopbackMark.WIDTH.toDouble(), b.maxX, 0.5)
        assertEquals(HopbackMark.HEIGHT.toDouble(), b.maxY, 0.01)
    }

    @Test fun theParserReadsRepeatedCommandsAndShorthands() {
        // "M x y x y" is a move then a line; H and V keep the other coordinate.
        val p = HopbackMark.parse("M0 0 10 0V5H2Z")
        val b = p.bounds2D
        assertEquals(10.0, b.maxX, 0.0)
        assertEquals(5.0, b.maxY, 0.0)
    }

    @Test fun theSameOutlinesAsTheSiteAndTheApp() {
        // Kept in step: the site's SVG and the app's drawable carry the same path (skipped where the repository is not around the server).
        repoFile("docs/assets/hopback-wordmark.svg")?.readText()?.let { assertTrue(it.contains("d=\"${HopbackMark.D}\"")) }
        repoFile("android/app/src/main/res/drawable/ic_hopback_wordmark.xml")?.readText()?.let { assertTrue(it.contains("android:pathData=\"${HopbackMark.D}\"")) }
    }

    @Test fun thePageHeadingIsTheWordmarkReadAsHopback() {
        val svg = HopbackMark.svg()
        assertTrue(svg.contains("role=\"img\"") && svg.contains("aria-label=\"Hopback\"") && svg.contains("fill=\"currentColor\""))
        val html = Html.page("Hopback", "<p>x</p>", "1.0", heading = svg)
        assertTrue(html, html.contains("<h1>$svg</h1>"))
        assertTrue(html, html.contains("<title>Hopback · Trackhop</title>"))
    }
}
