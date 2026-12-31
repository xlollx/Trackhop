package com.xlollx.songport.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The phone's look (PhoneLook.kt) on every page of the server: the bar on the five places and a way back on all the
 * others, nothing out of reach, nothing wider than the screen, and a wide window that sees none of it. The measures
 * are taken by a real Chromium where TRACKHOP_BROWSER_TEST names one (server.yml's "browser" job).
 */
class PhoneLookTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    private val places = listOf("/", "/connectors", "/discover", "/tools", "/settings")

    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")).withSharedPlaylist() }
    @After fun stop() = f.close()

    private fun tabs(page: String) = page.substringAfter("<nav class=\"tabs ph\"", "").substringBefore("</nav>")

    @Test fun theFivePlacesHaveTheBarAndEveryOtherPageAWayBack() {
        val pages = f.pages()
        assertTrue("only ${pages.size} pages", pages.size > 100)
        for (at in pages) {
            val body = f.get(at).body()
            assertTrue("$at: no room for the phone's edges", "viewport-fit=cover" in body)
            val bar = tabs(body)
            // The introduction, asked for again, covers the whole screen and ends with its own buttons.
            if ("welcome=" in at) { assertTrue(at, bar.isEmpty() && "class=\"wlc" in body); continue }
            val bared = PhoneLook.hasBar(at.substringBefore('?').trim('/'))
            assertEquals("$at: the bar", bared, bar.isNotEmpty())
            if (at.substringBefore('?') in places) {
                assertEquals(at, places, Regex("href=\"([^\"]+)\"").findAll(bar).map { it.groupValues[1] }.toList())
                assertEquals("$at: the current place", at.substringBefore('?'), Regex("href=\"([^\"]+)\" class=\"on\" aria-current=\"page\"").findAll(bar).single().groupValues[1])
                assertFalse("$at: a place has no Back", "class=\"back" in body)
            } else {
                assertTrue("$at: no way back", "class=\"back" in body)
            }
        }
    }

    /** What the wide menu leads to is a tap or two away on a phone. */
    @Test fun nothingOfTheWideMenuIsLost() {
        val menu = f.get("/").body().substringAfter("<nav>").substringBefore("</nav>").let { m -> Regex("href=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toSet() }
        assertEquals(setOf("/", "/playlists", "/connectors", "/tools", "/log", "/notifications", "/settings"), menu)
        val home = f.get("/").body()
        assertTrue("the bell", """class="rb bell" href="/notifications" aria-label="Notifications, """ in home)
        assertTrue("sync all", """<form method="post" action="/syncs/all"><button class="rb go""" in home)
        fun rows(at: String) = f.get(at).body().substringAfter("card rows ph\">").substringBefore("</div>")
        assertTrue("/playlists" in rows("/connectors"))
        // The log is a row of Settings › Advanced, as in the app.
        assertTrue("""<a class="set set-r" href="/log">""" in f.get("/settings").body())
        val shared = PhoneLook.rows("settings", Html.Account("Someone", true))
        assertTrue("/users" in shared && "/account" in shared)
        assertFalse("/users" in PhoneLook.rows("settings", Html.Account("Someone", false)))
        // Every kind of new sync is in the sheet that "New sync" opens.
        val sheet = home.substringAfter("id=\"new-sync\"").substringBefore("</div></div>")
        for (href in listOf("/syncs/new", "/multi/new", "/syncs/radio", "/syncs/shazam")) assertTrue(href, "href=\"$href\"" in sheet)
    }

    /** As in the app: the bar stays inside Tools and Discover, and leaves the screen to a sync, a form, a review. */
    @Test fun theBarStaysWhereTheAppKeepsIt() {
        for (path in listOf("", "connectors", "discover", "tools", "settings", "tools/rules/new", "tools/timemachine", "tools/hopback", "tofix", "playlists/news", "tools/matches")) assertTrue(path, PhoneLook.hasBar(path))
        for (path in listOf("syncs/x", "syncs/new", "multi/new", "multi/x", "syncs/x/review/y", "syncs/x/matches", "log", "notifications", "settings/schedules", "settings/profiles", "tools/backup", "tools/stats", "tools/unplayable", "playlists", "files/x", "no-such-page")) assertFalse(path, PhoneLook.hasBar(path))
    }

    @Test fun eachPageKnowsItsPlace() {
        for ((path, place) in mapOf("" to "/", "syncs/x/review/y" to "/", "multi/new" to "/", "notifications" to "/", "tofix" to "/tools", "playlists/csv" to "/connectors", "files/try" to "/connectors",
            "tools/backup" to "/tools", "tools/hopback" to "/discover", "tools/concerts/x" to "/discover", "settings/plugins" to "/settings", "log" to "/settings", "users" to "/settings", "account" to "/settings")) {
            assertEquals(path, place, PhoneLook.placeOf(path))
        }
        assertNull(PhoneLook.placeOf("no-such-page"))
        assertEquals("/connectors", PhoneLook.backTo("playlists"))
        assertEquals("/discover", PhoneLook.backTo("tools/hopback"))
        assertEquals("/", PhoneLook.backTo("no-such-page"))
        assertNull("Html.backTo says it already", PhoneLook.backTo("tools/backup"))
        // Every tool of Discover is one of the Tools page's: nothing is only there, nothing leads nowhere.
        val tools = f.get("/tools").body()
        val tiles = Regex("<li><a class=\"card\" href=\"([^\"]+)\"").findAll(f.get("/discover").body()).map { it.groupValues[1] }.toList()
        assertTrue("$tiles", tiles.size > 10)
        for (href in tiles) assertTrue(href, "href=\"$href\"" in tools)
    }

    /** The service chosen on top goes with the tools that work on one, and stays chosen; what it cannot do is greyed, says so, and still opens to choose another. */
    @Test fun theToolsWorkOnTheServiceChosen() {
        fun offered(page: String) = Regex("<li><a href=\"/tools\\?service=([a-z0-9]+)\"( class=\"on\" aria-current=\"true\")?>").findAll(page).map { it.groupValues[1] to it.groupValues[2].isNotEmpty() }.toList()
        val page = f.get("/tools").body()
        assertEquals(listOf("spotify" to true, "deezer" to false, "tidal" to false, "jellyfin" to false, "csv" to false), offered(page))
        assertTrue("href=\"/tools/scan?service=spotify\"" in page && "href=\"/playlists/spotify?for=copy\"" in page)
        assertTrue(Regex("<a class=\"card tool off\" href=\"/tools/mbtags\"[^>]*>.*?<span class=\"td\">Not available on Spotify").containsMatchIn(page))
        assertTrue("href=\"/tools/scan?service=tidal\"" in f.get("/tools?service=tidal").body())
        assertEquals("tidal", offered(f.get("/tools").body()).single { it.second }.first)
        assertEquals("an unknown one changes nothing", "tidal", offered(f.get("/tools?service=nowhere").body()).single { it.second }.first)
    }

    /** The app's order (sync/DiscoverOrder), a card moved one place a touch, and the usual order back. */
    @Test fun theCardsOfDiscoverMoveAndComeBack() {
        fun order() = Regex("<li><a class=\"card\" href=\"(?:/tools)?/([^\"]+)\"").findAll(f.get("/discover").body()).map { it.groupValues[1] }.toList()
        val usual = order()
        assertEquals(listOf("releases", "playlists?for=link", "concerts", "venues", "diary", "records", "setlists", "overlap", "compat", "roast", "vanished", "poster", "alerts", "myrecords", "lifetime"), usual)
        assertFalse("Reset order" in f.get("/discover").body())
        assertTrue("aria-label=\"Move earlier\"" in f.get("/discover?order=1").body())
        f.post("/discover", "move=roast&by=-1")
        assertEquals(listOf("overlap", "roast", "compat"), order().subList(7, 10))
        assertTrue("Reset order" in f.get("/discover").body())
        f.post("/discover", "move=releases&by=-1"); f.post("/discover", "move=nonsense&by=1")
        assertEquals("releases", order().first())
        f.post("/discover", "reset=1")
        assertEquals(usual, order())
        // Dragged: the whole order at once; one that misses a card shown, or names one twice, changes nothing.
        val ids = Regex("data-id=\"([a-z]+)\"").findAll(f.get("/discover").body()).map { it.groupValues[1] }.toList()
        f.post("/discover", "order=" + (listOf(ids.last()) + ids.dropLast(1)).joinToString("%2C"))
        assertEquals(listOf("lifetime") + usual.dropLast(1), order())
        f.post("/discover", "order=releases%2Creleases%2Cnonsense")
        assertEquals("lifetime", order().first())
        f.post("/discover", "reset=1")
        assertEquals(usual, order())
    }

    /** A card dragged over the next one takes its place, with a mouse and with a finger that held it first; a tap still opens it. */
    @Test fun aCardOfDiscoverIsDragged() {
        assumeTrue("no TRACKHOP_BROWSER_TEST", chromium != null)
        // The page opens again once the order is saved, so nothing is waited for inside it.
        fun saved(first: List<String>) {
            val end = System.currentTimeMillis() + 5_000
            while (f.env.store.data.settings.discoverOrder.take(2) != first && System.currentTimeMillis() < end) Thread.sleep(50)
            assertEquals(first, f.env.store.data.settings.discoverOrder.take(2))
        }
        browser { open, js ->
            val at = "const a=[...document.querySelectorAll('.disc>li')],p=n=>{const r=a[n].getBoundingClientRect();return{x:r.left+r.width/2,y:r.top+20}},w=t=>new Promise(r=>setTimeout(r,t));"
            open("/discover", 1000, 900, false)
            js("(async()=>{${at}const u=p(0),v=p(1),m=(k,o)=>document.elementFromPoint(o.x,o.y).dispatchEvent(new MouseEvent(k,{bubbles:true,cancelable:true,button:0,clientX:o.x,clientY:o.y}));m('mousedown',u);m('mousemove',v);m('mousemove',v);m('mouseup',v);return []})()")
            saved(listOf("link", "releases"))
            open("/discover", 375, 667, true)
            val touch = "const e=a[0].querySelector('b'),m=(k,o)=>e.dispatchEvent(new TouchEvent(k,{bubbles:true,cancelable:true,touches:k==='touchend'?[]:[new Touch({identifier:1,target:e,clientX:o.x,clientY:o.y})]}));"
            // Moved at once: the page scrolls, no card moves.
            js("(async()=>{$at${touch}m('touchstart',p(0));m('touchmove',p(1));m('touchend',p(1));await w(300);return []})()")
            saved(listOf("link", "releases"))
            js("(async()=>{$at${touch}m('touchstart',p(0));await w(500);const o=p(1);m('touchmove',o);m('touchend',o);return []})()")
            // Back as it was, so nothing is kept.
            saved(emptyList())
        }
    }

    @Test fun onlyWhatIsOnOrOffIsASwitch() {
        val on = """<label class="check"><input type="checkbox" name="follows" checked> x</label><label class="check"><input type="checkbox" name="texture" value="on"> x</label>"""
        assertEquals(2, Regex("check sw").findAll(PhoneLook.switches(on)).count())
        val list = """<label class="check"><input type="checkbox" name="p" value="a"> x</label><label class="check"><input type="checkbox" name="f:a" form="bulk"> x</label><label class="check"><input type="radio" name="r" value="on"> x</label>"""
        assertEquals(list, PhoneLook.switches(list))
    }

    /** Every rule is for phones: the sheet a wide window reads ends where it always did, but for the line that hides what is a phone's. */
    @Test fun aWideWindowReadsNoneOfIt() {
        val css = Html.CSS.substringAfter("/* phones */").trim()
        assertTrue(css.startsWith(".ph{display:none}"))
        // The Discover page is new, for every width: its own two names, and nothing else.
        assertTrue(PhoneLook.DISCOVER_CSS.lines().filter { it.isNotBlank() }.all { it.startsWith(".hop") || it.startsWith(".disc") } && PhoneLook.DISCOVER_CSS.trim() in css)
        // So is the page where a playlist is chosen, with its rows and pictures: classes of its own, on nothing a page had before.
        val editor = LookCss.names(EditorCss.EVERYWHERE)
        val mine = Regex("[.](?:th|pf|pf-[a-z]|t-[a-z]+|step|steps|st-h|tt|strip|tile-s|mk-s|pl-[a-z]+|plr|irow|rows-b|set|set-[a-z]+)\\b|button[.]chip\\b")
        for (rule in Regex("[^{}]+(?=[{])").findAll(EditorCss.EVERYWHERE.replace(Regex("url[(]\"[^\"]*\"[)]"), "")).map { it.value.trim() }) if (!rule.startsWith("@supports")) for (one in rule.split(','))
            assertTrue(one, mine.containsMatchIn(one))
        assertTrue(editor.trim() in css)
        // And the welcome, a page nobody saw before: every rule on its own two names.
        val welcome = LookCss.names(Welcome.CSS)
        assertTrue(welcome.trim() in css)
        for (rule in Regex("[^{}]+(?=[{])").findAll(Welcome.CSS).map { it.value.trim() }) if (!rule.startsWith("@media")) for (one in rule.split(',')) assertTrue(one, ".wlc" in one || ".welcome " in one)
        // So are the guides and What's new.
        val guides = LookCss.names(HowTo.CSS + WhatsNew.CSS)
        assertTrue(guides.trim() in css)
        for (rule in Regex("[^{}]+(?=[{])").findAll(HowTo.CSS + WhatsNew.CSS).map { it.value.trim() }) if (!rule.startsWith("@media")) for (one in rule.split(',')) assertTrue(one, ".wn-" in one || ".howto" in one)
        // And the pages before the sign-in, which have a name of their own on their body.
        val door = DoorCss.CSS
        for (rule in Regex("[^{}]+(?=[{])").findAll(door).map { it.value.trim() }) if (!rule.startsWith("@media")) assertTrue(rule, rule.split(',').all { "body.door" in it })
        assertTrue(door.trim() in css)
        var rest = css.removePrefix(".ph{display:none}").replace(door.trim(), "").replace(PhoneLook.DISCOVER_CSS.trim(), "").replace(editor.trim(), "").replace(welcome.trim(), "").replace(guides.trim(), "").trim()
        while (rest.isNotEmpty()) {
            val query = rest.substringBefore('{')
            assertTrue(query, query.startsWith("@media ") && query.removePrefix("@media ").split(',').all { "max-width:599px" in it || ("max-width:960px" in it && "max-height:480px" in it && "pointer:coarse" in it) })
            var depth = 0; var i = 0
            do { if (rest[i] == '{') depth++ else if (rest[i] == '}') depth--; i++ } while (depth > 0 || i <= query.length)
            rest = rest.substring(i).trim()
        }
    }

    private val chromium = System.getenv("TRACKHOP_BROWSER_TEST")?.let(::File)?.takeIf { it.isFile }

    private fun <T> browser(block: (open: (path: String, w: Int, h: Int, touch: Boolean) -> Unit, js: (String) -> List<String>) -> T): T {
        val args = System.getenv("TRACKHOP_BROWSER_TEST_ARGS")?.split(' ')?.filter { it.isNotBlank() }.orEmpty() +
            listOf("--headless=new", "--remote-debugging-pipe", "--no-first-run", "--no-proxy-server", "--disable-gpu", "--user-data-dir=${tmp.newFolder("chrome")}", "about:blank")
        val process = ProcessBuilder(listOf("/bin/sh", "-c", "exec \"$0\" \"$@\" 3<&0 4>&1 </dev/null >/dev/null 2>/dev/null", chromium!!.path) + args).start()
        try {
            return Cdp.pipe(process.inputStream, process.outputStream).use { cdp ->
                val target = cdp.call("Target.createTarget", jsonOf("url" to "about:blank"))["targetId"]!!.jsonPrimitive.content
                val session = cdp.call("Target.attachToTarget", jsonOf("targetId" to target, "flatten" to true))["sessionId"]!!.jsonPrimitive.content
                val js = { code: String ->
                    val r = cdp.call("Runtime.evaluate", jsonOf("expression" to code, "returnByValue" to true, "awaitPromise" to true), session)
                    (r.obj("result")?.get("value") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: throw AssertionError("$r")
                }
                cdp.call("Network.enable", jsonOf(), session)
                val open = { path: String, w: Int, h: Int, touch: Boolean ->
                    cdp.call("Network.setExtraHTTPHeaders", jsonOf("headers" to jsonOf("Accept-Language" to (f.language ?: "en"))), session)
                    cdp.call("Emulation.setDeviceMetricsOverride", jsonOf("width" to w, "height" to h, "deviceScaleFactor" to 1, "mobile" to touch), session)
                    cdp.call("Emulation.setTouchEmulationEnabled", jsonOf("enabled" to touch), session)
                    cdp.call("Page.navigate", jsonOf("url" to f.base + path), session)
                    val until = System.currentTimeMillis() + 20_000
                    val there = "[String(document.readyState==='complete'&&location.href!=='about:blank'&&!!document.querySelector('.head')&&location.pathname+location.search===new URL(${kotlinx.serialization.json.JsonPrimitive(f.base + path)}).pathname+new URL(${kotlinx.serialization.json.JsonPrimitive(f.base + path)}).search)]"
                    while (js(there) != listOf("true")) { if (System.currentTimeMillis() > until) throw AssertionError("$path did not open"); Thread.sleep(20) }
                }
                block(open, js)
            }
        } finally {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly().waitFor()
        }
    }

    /** What is wrong with the page in the window, in words; [width]: the screen's, since a page that is too wide widens its own window. */
    private fun remarks(width: Int, side: Boolean) = """(()=>{const W=$width,H=innerHeight,out=[],tab=document.body.classList.contains('tab'),bar=tab||document.body.classList.contains('bar'),t=document.querySelector('.tabs');
if(document.documentElement.scrollWidth>W)out.push('scrolls sideways: '+document.documentElement.scrollWidth);
if(bar){const r=t.getBoundingClientRect();if(!r.height||r.left<0||r.right>W||r.bottom>H||(${side}?r.width>100:r.top<H-120))out.push('the bar is not in its place: '+[r.left,r.top,r.right,r.bottom]);
 for(const a of t.querySelectorAll('a')){const b=a.getBoundingClientRect();if(b.width<36||b.height<44)out.push('small in the bar: '+a.textContent+' '+b.width+'x'+b.height);
  const n=document.createRange();n.selectNodeContents(a);if(!a.getAttribute('aria-label')||n.getBoundingClientRect().right>b.right+1)out.push('a screen reader says '+a.textContent+' beside its icon')}}
if(!tab&&!document.querySelector('.wlc')){const b=[...document.querySelectorAll('.head .back')].filter(x=>x.getBoundingClientRect().width);if(b.length!==1||b[0].getBoundingClientRect().width<44)out.push('not one way back: '+b.length);
else{const r=document.createRange();r.selectNodeContents(b[0]);if(r.getBoundingClientRect().left>=b[0].getBoundingClientRect().right)out.push('a screen reader says Back beside its arrow')}}
if(document.querySelector('.top').getBoundingClientRect().height)out.push('the wide header shows');
scrollTo(0,document.documentElement.scrollHeight);const over=bar?t:null;
if(over&&!$side){const top=over.getBoundingClientRect().top;for(const e of document.querySelectorAll('main button,main a.button:not(.fab),main input:not([type=hidden]),main select')){if(e.closest('details:not([open])')||e.matches('.sr'))continue;const r=e.getBoundingClientRect();if(r.height&&r.bottom>top)out.push('under the bar at the end: '+(e.textContent||e.name))}}
if(document.documentElement.lang!=='${f.language ?: "en"}')out.push('in '+document.documentElement.lang);
// A word that does not fit its button, chip or place in the bar.
for(const e of document.querySelectorAll('button,a.button,a.chip,.badge,.tabs a span')){const r=e.getBoundingClientRect(),s=getComputedStyle(e);if(r.width<2||e.matches('.rb'))continue;let p=e.parentElement;while(p&&getComputedStyle(p).overflowX==='visible')p=p.parentElement;
 if((s.overflowX!=='visible'&&e.scrollWidth>e.clientWidth+1)||(s.display!=='inline'&&e.scrollWidth>e.offsetWidth+1)||(r.left<-1&&!p)||(r.right>W+1&&!p))out.push('cut: '+e.className+' '+e.textContent.trim().slice(0,60)+' '+[e.scrollWidth,e.clientWidth,Math.round(r.left),Math.round(r.right)])}
return out})()"""

    /** Each page at an iPhone SE's width, then the five places at the narrowest and on its side. */
    @Test fun everyPageFitsAPhone() = fits("en")

    /** The same in the two languages with the longest words and sentences. */
    @Test fun everyPageFitsAPhoneInGerman() = fits("de")
    @Test fun everyPageFitsAPhoneInRussian() = fits("ru")

    private fun fits(language: String) {
        f.language = language
        assumeTrue("no TRACKHOP_BROWSER_TEST", chromium != null)
        val pages = f.pages()
        val wrong = LinkedHashMap<String, List<String>>()
        browser { open, js ->
            for (at in pages) { open(at, 375, 667, true); js(remarks(375, false)).takeIf { it.isNotEmpty() }?.let { wrong[at] = it } }
            for (at in places + listOf("/syncs/new?src=spotify&dst=deezer", "/syncs/road")) {
                open(at, 320, 568, true); js(remarks(320, false)).takeIf { it.isNotEmpty() }?.let { wrong["$at at 320"] = it }
                open(at, 844, 390, true); js(remarks(844, true)).takeIf { it.isNotEmpty() }?.let { wrong["$at on its side"] = it }
            }
        }
        assertEquals("${pages.size} pages", emptyMap<String, List<String>>(), wrong)
    }

    /** With text at twice its size the status and the figure of a card go on two lines: no word broken letter by letter, none over another. */
    @Test fun aCardsWordsWrapWithLargeText() {
        f.language = "de"
        assumeTrue("no TRACKHOP_BROWSER_TEST", chromium != null)
        browser { open, js ->
            for (at in listOf("/", "/syncs/road")) {
                open(at, 390, 844, true)
                js("(()=>{const a=[...document.querySelectorAll('*')],s=a.map(e=>parseFloat(getComputedStyle(e).fontSize));a.forEach((e,i)=>{e.style.fontSize=s[i]*2+'px'});return []})()")
                // The longest word there is: "Just ran" in German.
                val wrong = js("""(()=>{const out=[],seen=[...document.querySelectorAll('.cf .ci')].filter(e=>e.getClientRects().length);if(!seen.length)out.push('no card');
for(const c of seen){const s=c.querySelector('span .st')||c.querySelector('span');s.textContent='Geradegelaufen';const k=[...c.children].map(e=>e.getBoundingClientRect()),r=c.getBoundingClientRect(),h=s.getBoundingClientRect().height;
 if(h>2*parseFloat(getComputedStyle(s).fontSize))out.push('broken: '+h);
 for(const x of k)if(x.left<r.left-1||x.right>r.right+1)out.push('outside: '+x.left+' '+x.right);
 if(k.length>1&&k[0].right>k[1].left+1&&k[0].bottom>k[1].top+1)out.push('one over the other')}return out})()""")
                assertEquals(at, emptyList<String>(), wrong)
            }
        }
    }

    @Test fun aComputerSeesThePagesAsTheyWere() {
        assumeTrue("no TRACKHOP_BROWSER_TEST", chromium != null)
        browser { open, js ->
            // A wide window, a narrow one just over a phone, and a low one with a mouse.
            for ((w, h) in listOf(1280 to 900, 600 to 900, 900 to 400)) for (at in places + "/syncs/road") {
                open(at, w, h, false)
                assertEquals("$at at $w", emptyList<String>(), js("[...document.querySelectorAll('.ph')].filter(e=>e.getClientRects().length).map(e=>e.className)"))
                assertEquals("$at at $w", listOf("7", "relative"), js("[String([...document.querySelectorAll('.top nav a')].filter(e=>e.getBoundingClientRect().height).length),getComputedStyle(document.querySelector('.top')).position]"))
            }
        }
    }

    /** While someone types, the bar and "New sync" give way to the keyboard, and come back after. */
    @Test fun theBarGivesWayToTheKeyboard() {
        assumeTrue("no TRACKHOP_BROWSER_TEST", chromium != null)
        browser { open, js ->
            open("/tools", 375, 667, true)
            val seen = "[getComputedStyle(document.querySelector('.tabs')).visibility]"
            assertEquals(listOf("hidden"), js("document.getElementById('tool-q').focus();$seen"))
            assertEquals(listOf("visible"), js("(async()=>{document.activeElement.blur();await new Promise(r=>setTimeout(r,400));return $seen})()"))
        }
    }
}
