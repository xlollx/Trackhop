package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress

/**
 * What a phone may do on Desktop (PhoneRules.kt) and the links it may send (PhoneLinks.kt). The pages' own
 * source is read here: a form added tomorrow makes these tests fail until it is allowed or refused on purpose.
 */
class PhoneRulesTest {
    private val src = File("src/main/kotlin/com/xlollx/songport/server")
    /** Files whose forms are all on pages a phone never gets: accounts of a shared server, a server's sign-in, the API, the set-up file, plugins, updates, this switch. */
    private val never = setOf("MultiUser.kt", "Api.kt", "OAuthWeb.kt", "ConfigWeb.kt", "PluginsWeb.kt", "CommunityWeb.kt", "UpdaterWeb.kt", "NotifyWeb.kt", "DataReset.kt", "LyricsWeb.kt", "PhoneAccessWeb.kt", "PhoneRules.kt", "PasswordWeb.kt")
    private val pages = src.listFiles()!!.filter { it.extension == "kt" && it.name !in never }.associate { it.name to it.readText() }
    /** `$back` and the like, where a form's address starts with one. */
    private val bases = mapOf("Review.kt" to "/syncs/x/review/x", "MultiWeb.kt" to "/multi/x", "RemovalsWeb.kt" to "/syncs/x", "ConnectionTestWeb.kt" to "/connectors/x", "PlaylistsWeb.kt" to "/playlists/x", "WrappedWeb.kt" to "/tools/hopback/x/")

    private fun plain(address: String, file: String): List<String> {
        val based = if (address.startsWith("$")) bases[file].orEmpty() + address.replaceFirst(Regex("""^\$(\{at}|\w+)"""), "") else address
        return Regex("""\$\{(?:[^{}]|\{[^{}]*})*}|\$\w+""").replace(based.substringBefore('?').substringBefore('#'), "x").split('/').filter { it.isNotEmpty() }
    }

    @Test fun everyFormOfThePagesIsAllowedOrRefusedOnPurpose() {
        val seen = mutableSetOf<String>()
        val nowhere = mutableListOf<String>()
        for ((file, text) in pages) {
            val sent = Regex("""postButton\("((?:/|\$\{?\w+}?/?)[^",]*)",""").findAll(text).map { it.groupValues[1] } +
                Regex("""<form method="post" action="([^"]*(?:\$\{q\([^)]*\)}[^"]*)*)"""").findAll(text).map { it.groupValues[1] } +
                Regex("""<button[^>]*formaction="([^"]*)"(?! formmethod="get")""").findAll(text).map { it.groupValues[1] }
            for (a in sent) {
                if (a.startsWith("$") && '/' !in a) continue // The page's own address: the names of its actions are looked at below.
                val path = plain(a, file)
                if (path.isEmpty() || path[0] == "phone" || path[0] == "login") continue
                seen += path.joinToString("/")
                // Refused is fine when it has its own words: "not thought about" is what must not happen.
                val why = PhoneRules.path("POST", path)
                if (why == PhoneRules.PROGRAM && path != listOf("quit")) nowhere += "$file: ${path.joinToString("/")}"
            }
        }
        assertTrue(seen.toString(), seen.size > 60 && "syncs/x/run" in seen && "tools/dedupe" in seen && "multi/x/way" in seen && "syncs/x/review/x/discard-many" in seen)
        assertEquals("a form in no list", emptyList<String>(), nowhere)
    }

    @Test fun everyActionNameIsInAList() {
        val known = PhoneRules.FORMS.values.flatten().toSet() + PhoneRules.FORMS_REFUSED.values.flatMap { it.keys }
        val unknown = pages.flatMap { (file, text) ->
            (Regex(""""action" to "([^"$]+)"""").findAll(text) + Regex("""name="action" value="([^"$]+)"""").findAll(text) + Regex("""form\["action"] (?:==|!=) "([^"]+)"""").findAll(text))
                .map { it.groupValues[1] }.filter { it !in known }.map { "$file: $it" }
        }
        assertEquals("an action in neither list", emptyList<String>(), unknown.distinct())
    }

    @Test fun aFormIsAllowedByNameAndNothingElseIs() {
        fun form(at: String, vararg f: Pair<String, String>) = PhoneRules.form(at.split('/'), f.toMap())
        assertNull(form("tools/ai", "action" to "generate")); assertEquals(PhoneRules.SECRETS, form("tools/ai", "action" to "settings"))
        assertEquals("a new form", PhoneRules.PROGRAM, form("tools/ai", "action" to "something-new")); assertNotNull("none at all", form("tools/ai"))
        assertEquals(PhoneRules.FOLDERS, form("tools/wanted", "action" to "folder")); assertNotNull(form("tools/wanted", "action" to "lidarr-anything"))
        assertNull(form("files/bulk", "action" to "zip")); assertNotNull("the exact address before the general one", form("files/bulk", "action" to "delete-all"))
        assertNull(form("syncs/abc/run")); assertNotNull(form("syncs/abc/run", "action" to "x"))
        assertEquals(PhoneRules.SERVICES, PhoneRules.path("GET", listOf("connectors", "add"))); assertEquals(PhoneRules.SERVICES, PhoneRules.path("POST", listOf("connectors", "station")))
        for (p in listOf("syncs/abc/something-new", "tools/task/abc", "health", "log", "settings/phone", "files/a/b", "hopback/x")) assertNotNull(p, PhoneRules.path("POST", p.split('/')))
        assertNotNull(PhoneRules.path("POST", emptyList()))
    }

    // ------------------------------------------------------------------ the links

    private val names = mapOf("lists.example" to "93.184.216.34", "nas" to "192.168.1.9", "rebind.example" to "127.0.0.1", "both.example" to "93.184.216.34,10.0.0.1")
    private fun links(dir: File, owners: Set<String> = emptySet()) =
        PhoneLinks(dir, { owners }) { n -> names[n]?.split(',')?.map { InetAddress.getByName(it) } ?: throw java.net.UnknownHostException(n) }

    @Test fun aLinkIntoTheHomeIsFoundHoweverItIsWritten() {
        val dir = createTempDirectory()
        val l = links(dir)
        for (bad in listOf(
            "http://127.0.0.1:8642/settings/notifications?x=.m3u", "HTTP://LOCALHOST:8642/x.m3u", "http://192.168.1.1/a.m3u", "http://nas/a.m3u", "http://rebind.example/a.m3u", "http://both.example/a.m3u",
            "http://2130706433/a.m3u", "http://0x7f.1/a.m3u", "http://127.1/a.m3u", "http://[::1]:8642/a.m3u", "http://a@127.0.0.1/a.m3u", "http:\\\\127.0.0.1\\a.m3u", "http:/\\/127.0.0.1/a.m3u", "http://100.64.0.7/a.m3u", "http://169.254.169.254/a.m3u",
            "look: http://127.0.0.1/a.m3u there", "https://lists.example/?to=http://127.0.0.1/a.m3u", "https://lists.example/?to=http%3A%2F%2F127.0.0.1%2Fa.m3u", "/syncs/new?srcLink=http%253A%252F%252F127.0.0.1%252Fa", "http://printer.local/a.m3u",
        )) assertEquals(bad, PhoneLinks.INSIDE, l.refuse(sequenceOf(bad)))
        assertTrue("nothing noted down", dir.listFiles()!!.isEmpty())
        for (fine in listOf("", "Song http", "http:", "/tools/compat?a=1", "Road trip 100%", "AC/DC")) assertNull(fine, l.refuse(sequenceOf(fine)))
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun aLinkToTheInternetIsTakenAndHeldToItForEver() {
        val dir = createTempDirectory()
        val l = links(dir)
        assertNull(l.refuse(sequenceOf("https://lists.example/a.m3u?v=1", "https://gone.example/b.m3u")))
        fun held(p: PhoneLinks, u: String) = p.held(PhoneLinks.found(u).single().second)
        for (p in listOf(l, links(dir))) {
            assertTrue("another page of the same address too", held(p, "https://lists.example/other"))
            assertTrue("a name nobody answered for is judged when it is opened", held(p, "https://gone.example/b.m3u"))
            assertEquals(false, held(p, "https://owner.example/x.m3u"))
        }
        File(dir, PhoneLinks.FILE).writeText("{")
        assertTrue("a file that cannot be read holds everything", held(links(dir), "https://owner.example/x.m3u"))
    }

    @Test fun theOwnersOwnLinksGoOnFromAPhone() {
        val dir = createTempDirectory()
        val mine = "http://nas/Road%20trip.m3u"
        val l = links(dir, setOf(mine))
        assertNull(l.refuse(sequenceOf(mine))); assertNull("in an address of ours", l.refuse(sequenceOf("/playlists/playlisturl/" + java.net.URLEncoder.encode(mine, "UTF-8"))))
        assertTrue("not a phone's", dir.listFiles()!!.isEmpty())
        assertEquals("another file of the same place is the phone's idea", PhoneLinks.INSIDE, l.refuse(sequenceOf("http://nas/admin?x=.m3u")))
    }

    @Test fun aLinkThatCannotBeNotedDownIsNotUsed() {
        val file = File(createTempDirectory(), "not-a-folder").apply { writeText("x") }
        assertNotNull(links(file).refuse(sequenceOf("https://lists.example/a.m3u")))
        assertNotNull("not a flood of them", links(createTempDirectory()).refuse((1..60).asSequence().map { "https://h$it.example/" }))
    }

    private fun createTempDirectory(): File = java.nio.file.Files.createTempDirectory("phone").toFile().apply { deleteOnExit() }
}
