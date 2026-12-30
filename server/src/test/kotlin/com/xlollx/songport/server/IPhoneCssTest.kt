package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * The page on iPhones, old ones included: the mistakes a real iPhone SE with iOS 15.4 showed on the site, kept out
 * of the server's pages. It reads the sources (every .kt, .css and .js of the page), so a new page is looked at too.
 */
class IPhoneCssTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sources: Map<String, String> by lazy {
        (File("src/main/kotlin/com/xlollx/songport/server").walk() + File("src/main/resources/hopback").walk())
            .filter { it.isFile && it.extension in setOf("kt", "css", "js") }
            .associate { it.name to it.readText().replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").lines().filterNot { l -> l.trimStart().startsWith("//") }.joinToString("\n") }
            .also { assertTrue("the sources are not where this test looks", "Html.kt" in it && "hopback-story.css" in it) }
    }

    /** [css] without its "@supports (… [feature]…){…}" blocks. */
    private fun outside(css: String, feature: String): String {
        val out = StringBuilder(); var from = 0
        for (m in Regex("""@supports[^{]*""").findAll(css)) {
            if (m.range.first < from || feature !in m.value) continue
            out.append(css, from, m.range.first)
            var depth = 0; var i = m.range.last + 1
            do { if (css[i] == '{') depth++ else if (css[i] == '}') depth--; i++ } while (depth > 0 && i < css.length)
            from = i
        }
        return out.append(css, from, css.length).toString()
    }

    private fun none(what: String, find: (String) -> List<String>) =
        assertEquals(what, emptyMap<String, List<String>>(), sources.mapValues { find(it.value) }.filterValues { it.isNotEmpty() })

    /** "selector" to "declarations" of every rule in [css] (a source's other braces give harmless pairs). */
    private fun rules(css: String) = Regex("""([^{};<>"]+)\{([^{}]*)\}""").findAll(css).map { it.groupValues[1].trim() to it.groupValues[2] }

    @Test fun colorMixIsOnlyInsideSupports() = none("color-mix() is unknown before Safari 16.2 and, with a var(), empties the whole property: give a plain value, then color-mix() inside @supports (background:color-mix(in srgb,red 50%,blue)){…}") { css ->
        Regex(""".{0,60}color-mix\(""").findAll(outside(css, "color-mix(")).map { it.value }.toList()
    }

    @Test fun containerUnitsAreOnlyInsideSupports() = none("cqw and its kin are unknown before Safari 16: put them inside @supports (width: 1cqw){…}") { css ->
        Regex(""".{0,60}\dcq(w|h|i|b|min|max)\b""").findAll(outside(css, "1cqw")).map { it.value }.toList()
    }

    @Test fun backdropFilterHasItsWebkitTwin() = none("backdrop-filter needs -webkit- until Safari 18") { css ->
        rules(css).filter { (_, d) -> Regex("""(^|[;\s])backdrop-filter:""").containsMatchIn(d) && "-webkit-backdrop-filter:" !in d }.map { it.first }.toList()
    }

    @Test fun dynamicViewportUnitsHaveAPlainOneFirst() = none("dvh is unknown before Safari 15.4: the same property with vh goes before it") { css ->
        rules(css).flatMap { (sel, d) ->
            val all = d.split(';').map { it.trim() }
            all.withIndex().filter { (i, one) -> Regex("""\d[dsl]vh""").containsMatchIn(one) && all.take(i).none { it.substringBefore(':') == one.substringBefore(':') } }.map { "$sel{${it.value}}" }
        }.toList()
    }

    @Test fun flexButtonsSayTheirAlignItems() = none("a <button> laid out as flex or grid takes align-items: flex-start in older Safari, and children without a width become 0 px wide: write align-items (or place-items)") { css ->
        rules(css).filter { (sel, d) ->
            sel.split(',').any { Regex("""(^|[\s>+~}])button[^\s>+~]*$""").containsMatchIn(it.trim()) } &&
                Regex("""display:\s*(inline-)?(flex|grid)""").containsMatchIn(d) && !Regex("""(align|place)-items:""").containsMatchIn(d)
        }.map { it.first }.toList()
    }

    /** :has() came with Safari 15.4 (and Firefox 121): where it decides what is seen there must be another way, as the split's script. */
    @Test fun hasIsNotTheOnlyWay() {
        // PhoneLook's sheet holds the editor's (EditorWeb.kt), whose rules are all inside "@supports selector(:has(*))".
        val known = setOf("PlaylistOpsWeb.kt")
        assertEquals("a new :has(): give a way without it, then add the file here", emptySet<String>(), sources.filterValues { ":has(" in outside(it, ":has(") }.keys - known)
        assertTrue(sources.getValue("PlaylistOpsWeb.kt").contains(".mk-old[data-by=artist] .mk-artist"))
    }

    @Test fun roundRectIsGivenToSafariBefore16() {
        val using = sources.filterKeys { it.endsWith(".js") }.filterValues { ".roundRect(" in it }
        assertTrue(using.isNotEmpty())
        assertEquals(emptySet<String>(), using.filterValues { "C.prototype.roundRect = function" !in it }.keys)
    }

    /** A field under 16 px makes Safari on iPhone zoom in and stay there; elsewhere the fields keep their size. */
    @Test fun fieldsAreSixteenPixelsOnIPhones() {
        assertTrue(Html.CSS.contains("@supports (-webkit-touch-callout:none){input,select,textarea{font-size:max(16px,1em)!important}}"))
        none("nothing else may force a field's size") { css ->
            rules(css).filter { (sel, d) -> Regex("""(input|select|textarea)[^\s]*$""").containsMatchIn(sel) && Regex("""font(-size)?:[^;]*!important""").containsMatchIn(d) && "16px" !in d }.map { it.first }.toList()
        }
    }

    /** Navigation and buttons are 44 px high where a finger touches them, and only there: with a mouse the pages stay as they are. */
    @Test fun touchScreensHaveTallerButtonsAndComputersDoNot() {
        val start = Html.CSS.indexOf("@media (pointer:coarse){")
        assertTrue("no block for touch screens", start >= 0)
        assertEquals("one block for touch screens", start, Html.CSS.lastIndexOf("@media (pointer:coarse){"))
        var depth = 0; var end = start
        do { if (Html.CSS[end] == '{') depth++ else if (Html.CSS[end] == '}') depth--; end++ } while (depth > 0 || '{' !in Html.CSS.substring(start, end))
        val touch = Html.CSS.substring(start, end)
        val computer = Html.CSS.removeRange(start, end)
        for (rule in listOf(
            ".top nav a{display:inline-flex;align-items:center;min-height:44px}",
            "button,.button{padding:13px 18px}",
            ":where(input[type=search]){width:100%;",
            "th{overflow-wrap:normal}",
        )) {
            assertTrue("missing on touch screens: $rule", rule in touch)
            assertTrue("also on computers: $rule", rule !in computer)
        }
        assertTrue("the computer's own sizes", ".top nav a{color:#fff;text-decoration:none;padding:6px 14px;" in computer && "border-radius:999px;padding:9px 18px;background:var(--accent)" in computer)
    }

    @Test fun textFollowsTheSizeChosenOnThePhoneAndOnlyThere() {
        val page = Html.page("T", "", "test")
        assertTrue("not in the head", page.substringBefore("</head>").contains("webkitTextSizeAdjust"))
        assertTrue("a computer without a touch screen is left alone", "if(!navigator.maxTouchPoints||" in page)
    }

    /** The app on the home screen has no address bar and no Back: a page without its sign-in says where to go. Scripts get the bare line, as always. */
    @Test fun aRequestWithoutItsSignInAnswersABrowserWithAWayOn() {
        installServerConnectors()
        fun ask(base: String, method: String, path: String, accept: String?): HttpResponse<String> = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI(base + path)).apply { accept?.let { header("Accept", it) } }.method(method, HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        val html = "text/html,application/xhtml+xml,*/*;q=0.8"
        val env = ServerEnv(tmp.newFolder("one"), Strings(emptyMap()), "http://127.0.0.1")
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val r = ask(base, "GET", "/", html)
            assertEquals(401, r.statusCode())
            assertTrue(r.headers().firstValue("WWW-Authenticate").get().startsWith("Basic "))
            assertTrue(r.body(), r.body().contains("""<a href="/""""))
            assertTrue("nothing that would ask for the password again", "stylesheet" !in r.body())
            assertEquals("Password required", ask(base, "GET", "/", null).body())
            assertEquals("Password required", ask(base, "GET", "/", "application/json").body())
        } finally { server.stop(0) }
        val vars = mapOf("SONGPORT_DATA" to tmp.newFolder("many").path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        val hub = MultiUser.serve(Config(vars), vars)
        try {
            val base = "http://127.0.0.1:${hub.server!!.address.port}"
            val r = ask(base, "POST", "/syncs/x/run", html)
            assertEquals(401, r.statusCode())
            assertTrue(r.body(), r.body().contains("""<a href="/login""""))
            assertEquals("Sign in first", ask(base, "POST", "/syncs/x/run", null).body())
        } finally { hub.stop(); LocalKey.reset() }
    }
}
