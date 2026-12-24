package com.xlollx.songport.diy

import com.xlollx.songport.net.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonPathTest {
    private val answer = parseJson("""{"data": {"items": [{"n": {"id": 1, "by": [{"name": "A"}, {"name": null}, {"name": "B"}]}}, {"n": null}, {"x": 3}], "none": null}, "0": "zero"}""")

    private fun all(path: String) = JsonPath.parse(path)!!.all(answer).map { it.toString() }

    @Test fun readsWhatIsThereAndNothingElse() {
        assertEquals(listOf("1"), all("$.data.items[*].n.id"))
        assertEquals(listOf("\"A\"", "\"B\""), all("$.data.items[0].n.by[*].name"))
        assertEquals(listOf("\"zero\""), all("$.0"))
        assertEquals(emptyList<String>(), all("$.data.items[9]"))
        assertEquals(emptyList<String>(), all("$.data.none"))
        assertEquals("a name of a list is not each of its rows' name", emptyList<String>(), all("$.data.items.n"))
        assertEquals(listOf(answer.toString()), all("$"))
    }

    @Test fun oneTextForOnePath() {
        for (p in listOf("$", "$.a", "$[*].b", "$.a[0][*].b", "a", "a.b[1]", "@type", "a-b_c")) assertEquals(p, JsonPath.parse(p).toString())
        for (p in listOf("", "a.[0]", "\$a", "a[*", "a]", "[0]", "$[*][*][*]", "a[100]", "a[ 0]", "a.$", "a\nb", "ä")) assertNull(p, JsonPath.parse(p))
    }

    @Test fun builtFromItsSteps() {
        assertEquals("$.a[*].b", JsonPath.of(listOf(JsonPath.Name("a"), JsonPath.All, JsonPath.Name("b")), fromTop = true).toString())
        assertNull("a name a recipe cannot write", JsonPath.of(listOf(JsonPath.Name("a.b")), fromTop = true))
        assertNull(JsonPath.of(emptyList(), fromTop = false))
    }

    @Test fun theRowItself() {
        assertEquals(JsonPath.ROW, JsonPath.parse("."))
        assertEquals(".", JsonPath.ROW.toString())
        assertEquals(listOf("7"), JsonPath.ROW.all(parseJson("7")).map { it.toString() })
        for (p in listOf("..", ".a", "$.", ". ")) assertNull(p, JsonPath.parse(p))
    }
}
