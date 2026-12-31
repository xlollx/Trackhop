package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Identity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * "Update by message" (#268): a playlist sent as a link and sent again when it changed. What must hold: only who
 * made the first link can update a copy, an old message does nothing, a missing one is said, and a link never takes
 * out a song it did not bring.
 */
class LinkUpdatesTest {
    private lateinit var from: ContractEnv
    private lateinit var to: ContractEnv
    private lateinit var service: MemoryService

    private val titles = listOf("Night Lanterns", "Slow Train", "Tall Grass", "Copper Moon", "Harbour Lights", "Seven Rivers", "Winter Coats", "Paper Boats")
    private fun t(n: Int) = Track(id = "s$n", title = titles.getOrElse(n) { "Number $n of the long list" }, artists = listOf("Band $n"))
    private fun songs(vararg n: Int) = n.map(::t)

    @Before fun setUp() {
        from = ContractEnv(); to = ContractEnv()
        service = MemoryService("mem").apply { catalogue += titles.indices.map { t(it).copy(id = "m$it") }; lists["Road trip"] = ArrayList() }
        Providers.install(emptyList(), singletons = listOf(LocalFilesProvider))
        Providers.testDoubles = listOf(LocalFilesProvider, service)
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun sent(env: ContractEnv = from, list: String = "p") = LinkUpdates.of(env, "svc", list) ?: LinkUpdates.start(env, "svc", list, "Road trip")
    /** The message for the playlist with [tracks], as it is handed to an app: its text. */
    private fun send(tracks: List<Track>, env: ContractEnv = from, list: String = "p"): String =
        LinkUpdates.prepare(env, sent(env, list), tracks)!!.also { LinkUpdates.commit(env, it) }.texts().joinToString("\n")

    private fun keep(text: String) = LinkUpdates.keep(to, LinkUpdates.read(to, text) as LinkUpdates.Got.New, PlaylistRef("mem", "Road trip", "Road trip"))
    private fun run(jobs: List<com.xlollx.songport.model.SyncJob>) = runBlocking { jobs.forEach { SyncEngine(to).run(to.store.job(it.id)!!) } }
    private fun update(text: String) = run(LinkUpdates.apply(to, LinkUpdates.read(to, text) as LinkUpdates.Got.Update))
    private val there get() = service.lists["Road trip"]!!.map { it.title }.sorted()
    private val file get() = LocalFilesProvider.songs(to, LinkUpdates.copies(to).single().file).map { it.title }.sorted()
    private fun names(vararg n: Int) = n.map { titles[it] }.sorted()

    @Test fun aCopyIsMadeAndTheNextLinkUpdatesIt() {
        run(keep(send(songs(0, 1, 2))))
        assertEquals(names(0, 1, 2), there)
        val got = LinkUpdates.read(to, "Look: " + send(songs(0, 2, 3))) as LinkUpdates.Got.Update
        assertEquals(listOf(titles[3]), got.add.map { it.title }); assertEquals(listOf(titles[1]), got.remove.map { it.title })
        assertEquals("reading alone changes nothing", names(0, 1, 2), file)
        run(LinkUpdates.apply(to, got))
        assertEquals(names(0, 2, 3), there)
        assertEquals(names(0, 2, 3), file)
    }

    @Test fun whatThePersonAddedOrTookOutStaysTheirs() {
        run(keep(send(songs(0, 1, 2))))
        // Their own song, and one of the link's they do not want.
        service.lists["Road trip"]!!.apply { add(t(5).copy(id = "m5")); removeAll { it.id == "m0" } }
        update(send(songs(0, 2, 3)))
        assertEquals(names(2, 3, 5), there)
        // The song they had themselves comes with the link, then leaves it: it was theirs before.
        update(send(songs(0, 2, 3, 5)))
        assertEquals(names(2, 3, 5), there)
        update(send(songs(2, 3)))
        assertEquals(names(2, 3, 5), there)
    }

    @Test fun anOldLinkOrTheSameOneDoesNothing() {
        val first = send(songs(0, 1)); run(keep(first))
        val second = send(songs(0)); update(second)
        assertTrue(LinkUpdates.read(to, first) is LinkUpdates.Got.Same)
        assertTrue(LinkUpdates.read(to, second) is LinkUpdates.Got.Same)
        // Of two in one text, the newer counts.
        val third = send(songs(0, 4))
        assertEquals(listOf(titles[4]), (LinkUpdates.read(to, "$first\n$third") as LinkUpdates.Got.Update).add.map { it.title })
    }

    @Test fun aMessageMissedIsNoMatterWhenTheWholeListComes() {
        run(keep(send(songs(0, 1, 2))))
        send(songs(0, 1)); send(songs(0, 1, 4))
        update(send(songs(1, 4, 6)))
        assertEquals(names(1, 4, 6), there)
    }

    @Test fun nobodyElseCanUpdateACopy() {
        val link = send(songs(0, 1)); run(keep(link))
        val mine = UniversalLink.parse(UniversalLink.IN_TEXT.find(link)!!.value)!!
        // The same id and a higher number, signed by a key of their own: an ordinary link, which updates nothing.
        val other = Identity.create()
        val forged = UniversalLink.encode(mine.copy(items = emptyList<UniversalLink.Item>() + mine.items.take(1), update = mine.update!!.copy(number = 9)), other)
        assertNull(UniversalLink.parse(forged)!!.update)
        assertNull(LinkUpdates.read(to, "${UniversalLink.BASE}#$forged"))
        assertFalse(LinkUpdates.isOne("${UniversalLink.BASE}#$forged"))
        // Another person's playlist is another copy, also with the same name.
        val stranger = send(songs(6), ContractEnv())
        assertTrue(LinkUpdates.read(to, stranger) is LinkUpdates.Got.New)
    }

    /** The links the page's test reads, made by another program (open.fixtures.json). */
    @Test fun theLinksThePageReads() {
        val f = listOf("../../docs", "../docs", "docs").map { File("$it/assets/tools/open.fixtures.json") }.first { it.isFile }
        for (x in Json.parseToJsonElement(f.readText()).jsonObject.getValue("update").jsonArray.map { it.jsonObject }) {
            fun s(k: String) = x.getValue(k).jsonPrimitive.content
            fun n(k: String) = x.getValue(k).jsonPrimitive.int
            val d = UniversalLink.parse(UniversalLink.BASE + "#" + s("fragment"))
            if (s("reads") == "none") { assertNull(s("what"), d); continue }
            assertEquals(s("what"), x.getValue("songs").jsonArray.map { it.jsonPrimitive.content }, d!!.items.filter { it.change >= 0 }.map { it.title })
            if (s("reads") == "plain") { assertNull(s("what"), d.update); continue }
            assertEquals(s("what"), n("number") to n("after"), d.update!!.number to d.update!!.after)
            assertEquals(s("what"), x.getValue("added").jsonArray.map { it.jsonPrimitive.content }, d.items.filter { it.change > 0 }.map { it.title })
            if (n("after") == 0) assertEquals(s("what"), n("gone") to x.getValue("removed").jsonArray.map { it.jsonPrimitive.content }, d.goneCount to d.gone)
        }
    }

    @Test fun theIdSaysNothingOfWhoMadeIt() {
        val a = sent(list = "p"); val b = sent(list = "q")
        assertNotEquals(a.id, b.id)
        val text = send(songs(0)) + send(songs(0), list = "q")
        val all = UniversalLink.IN_TEXT.findAll(text).map { UniversalLink.parse(it.value)!!.update!!.id }.toList()
        assertEquals(listOf(a.id, b.id), all)
        // Its key is not among what a backup takes, nor is the state.
        assertTrue(LinkUpdates.isKey(LinkUpdates.tokenKey("svc", "p")))
        assertNotNull(from.tokens.get(LinkUpdates.tokenKey("svc", "p")))
    }

    @Test fun aLongListTakesSeveralLinksAndThenItsChangesAlone() {
        val many = (100..1099).map(::t)
        val first = send(many)
        val links = UniversalLink.IN_TEXT.findAll(first).map { it.value }.toList()
        assertTrue("${links.size} links", links.size > 1)
        val part = LinkUpdates.read(to, links[1]) as LinkUpdates.Got.Part
        assertEquals(1 to links.size, part.have to part.of)
        links.drop(2).forEach { LinkUpdates.read(to, it) }
        val whole = LinkUpdates.read(to, links[0]) as LinkUpdates.Got.New
        assertEquals("in the order of the playlist", many.map { it.title }, whole.tracks.map { it.title })
        LinkUpdates.keep(to, whole, PlaylistRef("mem", "Road trip", "Road trip"))
        val second = send(many.drop(1) + t(3))
        assertEquals("one link is enough", 1, UniversalLink.IN_TEXT.findAll(second).count())
        val got = LinkUpdates.read(to, second) as LinkUpdates.Got.Update
        assertEquals(listOf(titles[3]) to listOf(many[0].title), got.add.map { it.title } to got.remove.map { it.title })
        // Who missed it is told so by the one after, and the whole playlist puts it right.
        val third = send(many.drop(2) + t(3))
        assertTrue(LinkUpdates.read(to, third) is LinkUpdates.Got.Missing)
        assertTrue("nor can it be started from", LinkUpdates.read(ContractEnv(), third) is LinkUpdates.Got.Missing)
        val again = LinkUpdates.prepare(from, sent(), many.drop(2) + t(3))!!.links().joinToString("\n") { it.url }
        assertEquals(2, (LinkUpdates.read(to, again) as LinkUpdates.Got.Update).remove.size)
        LinkUpdates.apply(to, got)
        LinkUpdates.apply(to, LinkUpdates.read(to, third) as LinkUpdates.Got.Update)
        assertEquals(many.size - 1, LocalFilesProvider.songs(to, LinkUpdates.copies(to).single().file).size)
    }

    @Test fun theOfferComesOnceTheListIsAnother() {
        val mine = { PlaylistNotices.entries(from).filter { it.kind == PlaylistNotices.Kind.SENT } }
        sent()
        LinkUpdates.note(from, "svc", "p", "Road trip", songs(0))
        assertEquals("nothing was sent yet", emptyList<Any>(), mine())
        send(songs(0, 1))
        LinkUpdates.note(from, "svc", "p", "Road trip", songs(0, 1))
        assertEquals(emptyList<Any>(), mine())
        LinkUpdates.note(from, "svc", "p", "Road trip", songs(0, 2, 3))
        mine().single().let { assertEquals(names(2, 3) to names(1), it.came.map { t -> t.title }.sorted() to it.went.map { t -> t.title }) }
        // A list that reads empty is a bad day of the service.
        LinkUpdates.note(from, "svc", "p", "Road trip", emptyList())
        assertEquals(1, mine().size)
        // As it was read last, without asking the service again.
        val m = LinkUpdates.prepare(from, sent())!!
        assertEquals("Road trip: + 2, − 1", m.words().lines().first())
        assertEquals(2, m.number)
        // Put aside: not offered again until it changes once more.
        LinkUpdates.notNow(from, "svc", "p")
        LinkUpdates.note(from, "svc", "p", "Road trip", songs(0, 2, 3))
        assertEquals(emptyList<Any>(), mine())
        LinkUpdates.note(from, "svc", "p", "Road trip", songs(0, 2, 3, 4))
        assertEquals(1, mine().size)
        LinkUpdates.stop(from, "svc", "p")
        assertEquals(emptyList<Any>(), mine())
        assertNull(LinkUpdates.of(from, "svc", "p"))
        // Turned on again it goes on with the same key: the copies there are still follow.
        assertEquals(1 to 2, LinkUpdates.start(from, "svc", "p", "Road trip").let { it.told to it.number })
    }

    @Test fun theSameMessageForAnotherPersonHasTheSameNumber() {
        val a = send(songs(0, 1)); val b = send(songs(0, 1))
        assertEquals(UniversalLink.IN_TEXT.find(a)!!.value, UniversalLink.IN_TEXT.find(b)!!.value)
        assertEquals(1, sent().number)
    }

    @Test fun aCopyWhoseFileOrSyncIsGoneIsNoCopy() {
        run(keep(send(songs(0, 1))))
        to.store.deleteJob(LinkUpdates.copies(to).single().jobId)
        assertTrue(LinkUpdates.read(to, send(songs(0))) is LinkUpdates.Got.New)
    }

    @Test fun theServiceIsChosenBeforehandWhereSomethingTells() {
        val env = com.xlollx.songport.contract.ContractEnv()
        assertEquals("the only one", "deezer", LinkUpdates.service(env, listOf("deezer")))
        assertNull("nothing tells", LinkUpdates.service(env, listOf("deezer", "spotify")))
        fun job(id: String, to: String, ran: Long) = com.xlollx.songport.model.SyncJob(id = id, name = id, source = com.xlollx.songport.model.PlaylistRef("x", "a", "a"), target = com.xlollx.songport.model.PlaylistRef(to, "b", "b"), lastRunEpoch = ran)
        listOf(job("1", "deezer", 5), job("2", "spotify", 9), job("3", "tidal", 20)).forEach { env.store.upsertJob(it) }
        assertEquals("the one used last, of those offered", "spotify", LinkUpdates.service(env, listOf("deezer", "spotify")))
        env.store.updateSettings { it.copy(linkCopies = listOf(LinkCopy("k", 1, "Mix", "Mix", "1"))) }
        assertEquals("where the last copy went", "deezer", LinkUpdates.service(env, listOf("deezer", "spotify")))
    }

    /** Copied by hand, scanned, opened: no button says that a link was taken. */
    @Test fun aLinkTakenWithoutTheButtonsIsFollowedByANewNumber() {
        fun shown(vararg n: Int) = LinkUpdates.prepare(from, sent(), songs(*n))!!
        run(keep(shown(0, 1).texts().single()))
        val next = shown(0, 1, 2)
        assertEquals(2, next.number)
        assertEquals(listOf(titles[2]), (LinkUpdates.read(to, next.texts().single()) as LinkUpdates.Got.Update).add.map { it.title })
        assertEquals("the same list drawn again is the same message", 2, shown(0, 1, 2).number)
        update(next.texts().single())
        assertEquals("as it was at first: still a list to update to", 3, shown(0, 1).number)
        assertEquals(listOf(titles[2]), (LinkUpdates.read(to, shown(0, 1).texts().single()) as LinkUpdates.Got.Update).remove.map { it.title })
    }

    /** Its changes alone are told from the last message known to be sent, whatever was only shown since. */
    @Test fun theChangesAloneFollowTheLastMessageSent() {
        val many = (100..1099).map(::t)
        LinkUpdates.keep(to, LinkUpdates.read(to, send(many)) as LinkUpdates.Got.New, PlaylistRef("mem", "Road trip", "Road trip"))
        LinkUpdates.prepare(from, sent(), many + t(1))
        val third = LinkUpdates.prepare(from, sent(), many + t(1) + t(2))!!
        assertEquals(3, third.number)
        assertEquals(1, UniversalLink.IN_TEXT.findAll(third.texts().joinToString("\n")).count())
        val got = LinkUpdates.read(to, third.texts().single()) as LinkUpdates.Got.Update
        assertEquals(listOf(titles[1], titles[2]), got.add.map { it.title })
    }

    /** Two answers open at once, the older one said yes to last. */
    @Test fun anAnswerThatCameLateTakesNothingBack() {
        run(keep(send(songs(0, 1))))
        val second = LinkUpdates.read(to, send(songs(0, 1, 2))) as LinkUpdates.Got.Update
        update(send(songs(0, 1, 2, 3)))
        assertEquals(emptyList<Any>(), LinkUpdates.apply(to, second))
        assertEquals(3, LinkUpdates.copies(to).single().number)
        update(send(songs(0, 1, 2)))
        assertEquals("the song of the third message can still leave", names(0, 1, 2), there)
    }

    /** A few characters can hold a book: nothing a link of ours never holds is unpacked. */
    @Test fun aLinkHoldsNoMoreThanOursDo() {
        fun link(text: String): String {
            val d = java.util.zip.Deflater(9, true).apply { setInput(text.toByteArray()); finish() }
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(4096)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            return UniversalLink.BASE + "#" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
        }
        val bomb = link("1\tP\t900000\tMix" + "\na".repeat(900_000))
        assertTrue("${bomb.length}", bomb.length < 6000)
        assertNull(UniversalLink.parse(bomb))
        assertNull(UniversalLink.parse(link("1\tP\t2001\tMix" + "\na".repeat(2001))))
        assertEquals(300, UniversalLink.parse(link("1\tP\t300\tMix" + "\na\tb".repeat(300)))!!.items.size)
        // Ours always open, also with the longest names there are.
        val long = (1..700).map { Track(id = "$it", title = "la ".repeat(400) + it, artists = listOf("na ".repeat(200))) }
        val parts = UniversalLink.buildParts("Mix", long)
        assertEquals(700, parts.sumOf { UniversalLink.parse(it.url)!!.items.size })
        // One text: as many links as a person sends.
        val one = UniversalLink.build("Mix", songs(0)).url
        assertEquals(60, SongsInText.ownLinks((1..100).joinToString("\n") { one }).second.size)
        fun found(n: Int) = kotlinx.coroutines.runBlocking { SongsInText.find(to, (1..n).joinToString("\n") { one }) }
        assertEquals("said when some are left out", false to true, found(60).tooManyLinks to found(61).tooManyLinks)
    }

    /** The longest list the guide promises goes in and comes out, a text of links at a time. */
    @Test fun aVeryLongPlaylistArrivesInSeveralTexts() {
        val many = (1..20_000).map { Track("n$it", "Number $it of the long list", listOf("Paper Owls $it")) }
        val links = LinkUpdates.prepare(from, sent(), many)!!.links().map { it.url }
        assertTrue("${links.size}", links.size in 61..LinkUpdates.MAX_PARTS)
        val texts = links.chunked(UniversalLink.MAX_LINKS).map { it.joinToString("\n") }
        for (t in texts.dropLast(1)) assertTrue(LinkUpdates.read(to, t) is LinkUpdates.Got.Part)
        assertEquals(many.size, (LinkUpdates.read(to, texts.last()) as LinkUpdates.Got.New).tracks.size)
        // Longer than that is said, not waited for.
        val more = LinkUpdates.prepare(from, sent(), (1..70_000).map { Track("m$it", "Number $it of a longer list", listOf("Paper Owls $it")) })!!.links()
        assertEquals(more.size, (LinkUpdates.read(to, more.first().url) as LinkUpdates.Got.TooLong).of)
    }

    @Test fun anOrdinaryLinkIsLeftToTheOthers() {
        assertNull(LinkUpdates.read(to, UniversalLink.build("Road trip", songs(0, 1)).url))
        assertNull(LinkUpdates.read(to, "no link at all"))
    }
}
