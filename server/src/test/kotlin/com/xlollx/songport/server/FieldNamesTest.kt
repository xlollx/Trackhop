package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A field's name is tied to the field: a screen reader says it, a tap on it goes there. */
class FieldNamesTest {
    @Test fun aNameRightBeforeItsFieldIsTiedToIt() {
        assertEquals(
            """<form><label for="field-1">Name</label><input id="field-1" name="name"><label for="field-2">Service</label>
<select id="field-2" name="s"><option>A</option></select><label for="field-3">Note</label><textarea id="field-3" name="n"></textarea></form>""",
            Html.named("""<form><label>Name</label><input name="name"><label>Service</label>
<select name="s"><option>A</option></select><label>Note</label><textarea name="n"></textarea></form>"""),
        )
    }

    /** "Add a playlist file", what it takes, then the field: without this a screen reader said only "choose a file". */
    @Test fun anExplanationMayStandBetween() {
        assertEquals("""<label for="field-1">A file</label><p class="muted">CSV or <b>M3U</b>.</p>
<p>As big as it is.</p><input id="field-1" type="file" name="file">""", Html.named("""<label>A file</label><p class="muted">CSV or <b>M3U</b>.</p>
<p>As big as it is.</p><input type="file" name="file">"""))
        for (html in listOf("""<label>Days</label><p><label class="day"><input type="checkbox"></label></p><input name="q">""", """<label>One</label><p>Which</p><input type="radio" name="a">""", "<label>A</label><p>cut"))
            assertEquals(html, Html.named(html))
    }

    @Test fun aFieldKeepsItsOwnId() =
        assertEquals("""<label for="find">Find</label><input name="q" id="find">""", Html.named("""<label>Find</label><input name="q" id="find">"""))

    /** A name around its field, one that says its field, one over a group of choices, and a page without names. */
    @Test fun theOthersStayAsTheyAre() {
        for (html in listOf(
            """<label><input type="checkbox" name="a"> Every week</label>""", """<label for="x">X</label><input id="x">""",
            """<label>Colour</label><div class="swatches"><label title="None"><input type="radio"></label></div>""", "<p>No fields</p>", "<label>cut",
        )) assertEquals(html, Html.named(html))
        val plain = "<p>nothing</p>"
        assertSame(plain, Html.named(plain))
    }

    @Test fun aVeryLongPageIsQuick() {
        val body = "<label>Name</label><input name=\"n\">".repeat(20_000)
        val before = System.nanoTime()
        assertTrue(Html.named(body).endsWith("id=\"field-20000\" name=\"n\">"))
        assertTrue((System.nanoTime() - before) / 1_000_000 < 3_000)
    }

    /** The page's script names what is left: its fields are not called as those named here, or one name would be two fields'. */
    @Test fun theScriptsNamesAreNotTheseOnes() {
        assertTrue("f.id='said-'" in Html.FIELD_NAMES && "field-" !in Html.FIELD_NAMES)
        assertTrue(Html.named("<label>A</label><input name=\"a\">").contains("id=\"field-1\""))
    }
}
