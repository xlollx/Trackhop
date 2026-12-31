package com.xlollx.songport.notify

import com.xlollx.songport.plugins.FakeRegistry
import com.xlollx.songport.plugins.PluginNet
import com.xlollx.songport.plugins.RegistryFiles
import com.xlollx.songport.plugins.RegistryProblem
import com.xlollx.songport.plugins.SignedFile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/** The notices from us: what is taken from the file, how often it is read, and what a file by somebody else could do. */
class SiteNoticesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val site = FakeRegistry()
    private val dir by lazy { File(tmp.root, "site-notices") }
    private val day = 24 * 60 * 60 * 1000L
    private val start = at("2027-01-10T09:00:00Z")

    private fun at(s: String) = Instant.parse(s).toEpochMilli()

    @Before fun begin() { SiteNotices.testing = SiteNotices.Source(site.base, listOf(site.publicKey), PluginNet.forTests()) }

    @After fun end() {
        runBlocking { SiteNotices.look(false, dir, "2.6.0", SiteNotices.Place.APP) }
        SiteNotices.testing = null
        site.close()
    }

    private fun notice(
        id: String = "one", from: String = "2.5.0", to: String = "2.6.1", until: String = "2027-01-20", places: String = "\"app\",\"server\"",
        text: String = """{"en":"The service changed something, a fix is on its way.","it":"Il servizio ha cambiato qualcosa."}""", more: String = "",
    ) = """{"id":"$id","services":["alpha"],"from":"$from","to":"$to","until":"$until","in":[$places],"text":$text$more}"""

    private fun file(vararg notices: String, generated: String = "2027-01-10T08:00:00Z") = """{"format":1,"generated":"$generated","notices":[${notices.joinToString(",")}]}"""

    private fun publish(text: String, signature: String = site.sign(SiteNotices.SIGNED_AS + text)) = site.publish(SiteNotices.FILE, text, signature)

    private fun read(json: String, version: String = "2.6.0", place: SiteNotices.Place = SiteNotices.Place.APP, now: Long = start) = SiteNotices.parse(json, version, place, now)

    private fun look(now: Long = start, on: Boolean = true) = runBlocking { SiteNotices.look(on, dir, "2.6.0", SiteNotices.Place.APP, now); SiteNotices.current.value }

    // ---------------------------------------------------------------- what is taken from the file

    @Test fun onlyTheVersionsNamedReadIt() {
        val f = file(notice())
        assertEquals(1, read(f).size)
        assertEquals(1, read(f, "2.5.0").size)
        assertEquals(1, read(f, "2.6.1").size)
        assertEquals(0, read(f, "2.4.9").size)
        assertEquals("fixed there", 0, read(f, "2.6.2").size)
        assertEquals("a build with no number is nobody's", 0, read(f, "dev").size)
    }

    @Test fun itIsGoneTheDayAfterItsLast() {
        val f = file(notice(until = "2027-01-10"))
        assertEquals(1, read(f, now = at("2027-01-10T23:59:00Z")).size)
        assertEquals(0, read(f, now = at("2027-01-11T00:00:00Z")).size)
    }

    @Test fun aStoresBuildReadsOnlyWhatIsWrittenForIt() {
        assertEquals(0, read(file(notice()), place = SiteNotices.Place.STORE).size)
        assertEquals(1, read(file(notice(places = "\"store\"")), place = SiteNotices.Place.STORE).size)
        assertEquals(0, read(file(notice(places = "\"store\""))).size)
    }

    @Test fun theWordsAreInTheReadersLanguageElseInEnglish() {
        val n = read(file(notice(text = """{"en":"Hello","it":"Ciao","pt-BR":"Olá"}"""))).single()
        assertEquals("Ciao", n.words("it-IT"))
        assertEquals("Olá", n.words("pt-BR"))
        assertEquals("Olá", n.words("pt-PT"))
        assertEquals("Hello", n.words("fr"))
        assertEquals("without English it is not written well", 0, read(file(notice(text = """{"it":"Ciao"}"""))).size)
    }

    @Test fun onlyPlainWordsAndALinkToOurPages() {
        for (bad in listOf("Go to https://example.org", "Go to WWW.example.org", " ", "x".repeat(SiteNotices.MAX_TEXT + 1)))
            assertEquals(bad.take(20), 0, read(file(notice(text = """{"en":"$bad"}"""))).size)
        // Marks that turn the words round or hide some are taken out, a new line is a space.
        assertEquals("ab c", read(file(notice(text = """{"en":"a\u202eb\nc\u0000"}"""))).single().words("en"))
        // HTML is words like any other: whoever shows it escapes it.
        assertEquals("<b>x</b>", read(file(notice(text = """{"en":"<b>x</b>"}"""))).single().words("en"))
        for (ok in listOf("https://trackhop.org/whats-new", "https://trackhop.org/")) assertTrue(ok, SiteNotices.ours(ok))
        for (bad in listOf(
            "http://trackhop.org/", "https://trackhop.org.example.org/", "https://example.org/trackhop.org", "https://trackhop.org@example.org/", "https://user:pw@trackhop.org/",
            "https://trackhop.org:8443/", "https://github.com/xlollx/Trackhop", "https://trackhop.org.",
            "javascript:alert(1)", "intent://trackhop.org#Intent;end", "https://sub.trackhop.org/",
        )) {
            assertFalse(bad, SiteNotices.ours(bad))
            assertEquals(bad, 0, read(file(notice(more = ""","link":"$bad""""))).size)
        }
    }

    @Test fun oneWrittenBadlyDoesNotTakeTheOthersAway() {
        assertEquals(listOf("two"), read(file(notice(id = "Not An Id"), """{"id":"x"}""", "7", notice(id = "two"))).map { it.id })
        assertEquals(0, read("not a file").size)
        assertEquals("a later format", 0, read(file(notice()).replace("\"format\":1", "\"format\":2")).size)
        assertEquals(5, read(file(*Array(9) { notice(id = "n$it") })).size)
    }

    // ---------------------------------------------------------------- the read

    @Test fun oneReadADayAtMostWithNothingAboutThePerson() {
        publish(file(notice()))
        assertEquals(1, look().size)
        val asked = site.requests.size
        for (h in 1..23) look(start + h * 60 * 60 * 1000L)
        assertEquals(asked, site.requests.size)
        look(start + day)
        assertTrue(site.requests.size > asked)
        repeat(site.server.requestCount) {
            val r = site.server.takeRequest()
            assertEquals("GET", r.method)
            assertNull(r.requestUrl!!.query)
            assertEquals(setOf("host", "connection", "accept-encoding", "user-agent", "accept"), r.headers.names().map { it.lowercase() }.toSet())
            assertEquals("Trackhop (plugin API 1)", r.getHeader("User-Agent"))
        }
    }

    @Test fun offNothingIsAskedAndNothingStays() {
        publish(file(notice()))
        assertEquals(0, look(on = false).size)
        assertEquals(0, site.requests.size)
        assertEquals(1, look().size)
        assertEquals(0, look(on = false).size)
    }

    @Test fun withoutAKeyNothingIsAsked() {
        SiteNotices.testing = SiteNotices.Source(site.base, emptyList(), PluginNet.forTests())
        publish(file(notice()))
        assertEquals(0, look().size)
        assertEquals(0, site.requests.size)
    }

    /** One key signs the plugin list and the notices: neither may pass for the other, under any name. */
    @Test fun aSignedListIsNotANoticeNorTheOtherWayRound() {
        val text = file(notice())
        publish(text, signature = site.sign(text))
        assertEquals("signed as a list is", 0, look().size)
        publish(text)
        assertEquals(1, look(start + day).size)
        fun asList(signature: String) = runBlocking {
            site.publish("index.json", text, signature)
            SignedFile(File(tmp.root, "list"), "index.json", site.base, listOf(site.publicKey), PluginNet.forTests(), { start }, 50_000, { 1L }).refresh(force = true, maxAgeMs = 0).problem
        }
        assertEquals(RegistryProblem.BAD_SIGNATURE, asList(site.sign(SiteNotices.SIGNED_AS + text)))
        assertNull(asList(site.sign(text)))
    }

    /** The real address and the key of the build, and a file signed as the list's repository signs it (its make_signed_fixture.sh). */
    @Test fun whatTheRepositorySignsIsRead() {
        assertEquals("https://xlollx.github.io/trackhop-plugins", SiteNotices.BASE)
        val signed = File(RegistryFiles.root ?: return, "tests/fixtures/signed")
        val key = java.util.Base64.getDecoder().decode(File(signed, "key.pub").readText().trim())
        SiteNotices.testing = SiteNotices.Source(site.base, listOf(key), PluginNet.forTests())
        publish(File(signed, "notices.json").readText(), File(signed, "notices.json.sig").readText())
        assertEquals("example", look(at("2027-01-05T09:00:00Z")).single().services.single())
    }

    @Test fun aFileThatSomebodyElseWroteSaysNothing() {
        publish(file(notice()))
        assertEquals("one", look().single().id)
        // Whoever has the site but not the key: other words under the old signature, or no signature.
        publish(file(notice(id = "theirs"), generated = "2027-01-11T08:00:00Z"), signature = site.sign("else"))
        assertEquals("one", look(start + day).single().id)
        site.sigs.clear()
        assertEquals("one", look(start + 2 * day).single().id)
        // An older file of ours, served again.
        publish(file(notice(id = "older"), generated = "2027-01-01T08:00:00Z"))
        assertEquals("one", look(start + 3 * day).single().id)
        publish(file(generated = "2027-01-14T08:00:00Z"))
        assertEquals("taken back by us", 0, look(start + 4 * day).size)
    }

    @Test fun withoutAConnectionTheLastOneStaysAndItIsTriedAgainInAnHour() {
        publish(file(notice(until = "2027-01-11")))
        assertEquals(1, look().size)
        site.close()
        assertEquals("still there", 1, look(start + day).size)
        assertEquals(start + day + 60 * 60 * 1000L, File(dir, SiteNotices.FILE + ".next").readText().toLong())
        assertEquals("it ends by itself", 0, look(start + 2 * day).size)
    }

    // ---------------------------------------------------------------- the bell

    @Test fun onceInTheBellAndGoneWhenItEnds() {
        val history = NotifyHistory(File(tmp.root, NotifyHistory.FILE)) { start }
        fun entries() = history.run { settle(); entries.value }
        history.add("sync", "A sync")
        publish(file(notice(more = ""","link":"https://trackhop.org/whats-new"""")))
        look()
        repeat(2) { SiteNotices.post(history, "From Trackhop", "it") }
        val e = entries().single { it.kind == SiteNotices.KIND }
        assertEquals("Il servizio ha cambiato qualcosa.", e.text)
        assertEquals(NotifTarget.Link("https://trackhop.org/whats-new"), NotifTarget.parse(e.target))
        // Cleared by the person: it does not come back.
        history.clear()
        SiteNotices.post(history, "From Trackhop", "it")
        assertEquals(0, entries().size)
        history.add("sync", "Another sync")
        publish(file(notice(id = "two"), generated = "2027-01-11T08:00:00Z"))
        look(start + day)
        SiteNotices.post(history, "From Trackhop", "en")
        assertEquals(2, entries().size)
        look(start + 12 * day)
        SiteNotices.post(history, "From Trackhop", "en")
        assertEquals("the others stay", listOf("Another sync"), entries().map { it.title })
    }
}
