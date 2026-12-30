package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A playlist by rules as a file: what goes in, what comes out on another phone or server, and a file from a stranger. */
class RulesFileTest {
    private lateinit var env: ContractEnv

    /** A service with its liked songs, on the account [slot]. */
    private class Service(id: String, override val slot: String = "", private val who: String = "tester") : MemoryService(id) {
        override val id get() = if (slot.isEmpty()) serviceId else "$serviceId@$slot"
        var fails = false
        override fun accountName(ctx: Env): String? = who
        override suspend fun libraryEntries(ctx: Env, asTarget: Boolean) = listOf(Playlist(MusicProvider.LIKED_ID, "Liked songs"))
        override suspend fun playlists(ctx: Env): List<Playlist> = if (fails) throw ProviderException("no network") else super.playlists(ctx)
    }

    private val one = Service("one", who = "wanda.fox@example.org")
    private val again = Service("one", "2", who = "Second")
    private val home = Service("plex")

    @Before fun setUp() {
        env = ContractEnv()
        FileStore.install(env.store)
        Providers.testDoubles = listOf(one, again, home)
        one.lists["p1"] = mutableListOf(); one.names["p1"] = "Road Trip"
        home.lists["4711"] = mutableListOf(); home.names["4711"] = "Kitchen"
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun read(text: String, services: List<MusicProvider> = listOf(one, home)) = runBlocking { RulesFile.read(env, text.toByteArray(), services) }
    private fun refused(text: String): String = runCatching { read(text) }.exceptionOrNull().let { assertTrue("$it", it is ProviderException); it!!.message!! }
    private fun file(more: String = "", from: String = """{"service":"one","playlist":"p1","name":"Road Trip"}""") =
        """{"trackhop":"rules","version":1,"name":"Mine","from":[$from]${if (more.isEmpty()) "" else ",$more"}}"""

    private val full = RuleList(
        "id-here", "Nineties", from = listOf(RuleInput("one", "p1", "Road Trip"), RuleInput("plex", "4711", "Kitchen")), inAll = true,
        minus = listOf(RuleInput("one", MusicProvider.LIKED_ID, "Liked songs")), artists = listOf("Paper Owls"), notArtists = listOf("The Long Shore"), genres = listOf("rock"),
        yearFrom = 1990, yearTo = 1999, addedDays = 30, explicit = false, keepUnjudged = true, limit = 50, order = RuleList.Order.YEAR_NEW,
    )

    @Test fun whatIsSavedOpensTheSameAndIsKeptNowhere() {
        val back = read(RulesFile.write(env, full))
        assertNotEquals(full.id, back.id)
        assertEquals(full, back.copy(id = full.id))
        assertNull(back.problem())
        assertTrue(RulesProvider.lists(env).isEmpty())
        assertEquals("Nineties.rules.json", RulesFile.fileName(full))
    }

    @Test fun theFileSaysNothingOfTheAccount() {
        val l = RuleList("id-here", "Mine", listOf(
            RuleInput("one@2", "p9", "Mix for Second"), RuleInput("one@2", MusicProvider.LIKED_ID, "Liked songs"),
            RuleInput("one", "mix:wanda.fox@example.org", "Wanda.Fox's week"), RuleInput("one", "https://example.org/x?key=k3y", "By address"), RuleInput("one", MusicProvider.LIKED_ID, "Liked songs"),
        ))
        val text = RulesFile.write(env, l)
        for (no in listOf("@", "wanda", "second", "example.org", "k3y", "id-here")) assertFalse("$no in $text", text.contains(no, ignoreCase = true))
        assertTrue(text, "p9" in text && "Mix for …" in text)
        // Whose liked songs the second ones are is for the user to say.
        val back = read(text, listOf(one))
        assertEquals(5, back.from.size)
        assertEquals(RuleInput("one", MusicProvider.LIKED_ID, "Liked songs"), back.from.last())
        assertEquals(4, back.from.count { RulesFile.toChoose(it) == "one" })
    }

    @Test fun aListThatIsNotHereIsToChooseAndNothingIsSavedUntilThen() {
        val l = read(file(from = """{"service":"one","playlist":"gone","name":"Old Songs"},{"service":"elsewhere","playlist":"p1","name":"Far"},{"service":"one","playlist":"p1","name":"Another name"}"""))
        assertEquals(listOf("one", "elsewhere", null), l.from.map { RulesFile.toChoose(it) })
        assertEquals(listOf("Old Songs", "Far", "Road Trip"), l.from.map { it.name })
        assertEquals(one, RulesFile.serviceFor(l.from[0], listOf(home, one)))
        assertNull(RulesFile.serviceFor(l.from[1], listOf(home, one)))
        assertEquals("rules_error_choose", l.problem())
        assertEquals("rules_error_choose", runCatching { RulesProvider.save(env, l) }.exceptionOrNull()?.message)
        assertEquals("rules_error_choose", runCatching { RulesFile.write(env, l) }.exceptionOrNull()?.message)
        assertTrue(RulesProvider.lists(env).isEmpty())
        // One chosen, one taken out: now it can be kept.
        RulesProvider.save(env, l.copy(from = listOf(RuleInput("one", "p1", "Road Trip"))))
        assertEquals("Mine", RulesProvider.lists(env).single().name)
    }

    /** Playlist 4711 of another server is another playlist. */
    @Test fun aServersNumberIsBelievedOnlyWithItsName() {
        fun opened(name: String) = RulesFile.toChoose(read(file(from = """{"service":"plex","playlist":"4711","name":"$name"}""")).from.single())
        assertNull(opened("Kitchen"))
        assertEquals("plex", opened("Garage"))
    }

    @Test fun likedSongsOfTwoAccountsHereAreAskedAbout() {
        val liked = file(from = """{"service":"one","playlist":"${MusicProvider.LIKED_ID}","name":"I tuoi preferiti"}""")
        assertEquals("one", read(liked, listOf(one)).from.single().provider)
        assertEquals("one", RulesFile.toChoose(read(liked, listOf(one, again)).from.single()))
    }

    @Test fun aServiceThatDoesNotAnswerLeavesItsListsToChoose() {
        one.fails = true
        assertEquals("one", RulesFile.toChoose(read(file()).from.single()))
    }

    @Test fun whatIsNotKnownIsPassedOver() {
        val l = read("\uFEFF" + file(""""mood":{"deep":[1,[2]]},"artists":null,"limit":null""", """{"service":"one","playlist":"p1","name":"Road Trip","cover":"x"}"""))
        assertEquals(RuleList(l.id, "Mine", listOf(RuleInput("one", "p1", "Road Trip"))), l)
        assertEquals("", read("""{"trackhop":"rules","version":1,"from":[{"service":"one","playlist":"p1"}]}""").name)
    }

    @Test fun anotherFileIsRefused() {
        for (no in listOf("", "hello", "[]", "\"rules\"", "{", """{"name":"x","from":[]}""", """{"trackhop":"backup","version":1}""", """{"trackhop":["rules"],"version":1}""", "[".repeat(100_000)))
            assertEquals(no.take(40), "rules_file_not", refused(no))
        assertEquals("rules_file_big", refused(file(""""x":"${"a".repeat(RulesFile.MAX_BYTES)}"""")))
        assertEquals("rules_file_newer", refused(file().replace("\"version\":1", "\"version\":2")))
    }

    @Test fun aWrongValueIsRefusedByName() {
        val long = "a".repeat(301)
        for ((more, field) in listOf(
            "\"yearFrom\":-1" to "yearFrom", "\"yearTo\":99999" to "yearTo", "\"yearFrom\":\"1990\"" to "yearFrom", "\"yearFrom\":19.5" to "yearFrom", "\"limit\":99999999999" to "limit", "\"addedDays\":[1]" to "addedDays",
            "\"in\":\"some\"" to "in", "\"order\":\"random\"" to "order", "\"unjudged\":true" to "unjudged", "\"explicit\":\"yes\"" to "explicit", "\"explicit\":\"true\"" to "explicit",
            "\"artists\":\"Paper Owls\"" to "artists", "\"genres\":[{}]" to "genres", "\"notArtists\":[\"$long\"]" to "notArtists", "\"artists\":[${List(1001) { "\"a$it\"" }.joinToString(",")}]" to "artists",
            "\"minus\":{}" to "minus", "\"minus\":[1]" to "minus", "\"minus\":[{\"playlist\":\"p\"}]" to "service", "\"minus\":[{\"service\":\"<b>\"}]" to "service", "\"minus\":[{\"service\":\"one\",\"playlist\":5}]" to "playlist",
            "\"minus\":[{\"service\":\"one\",\"playlist\":\"a\\nb\"}]" to "playlist",
        )) assertEquals(more.take(60), "rules_file_wrong($field)", refused(file(more)))
        assertEquals("rules_file_wrong(name)", refused(file().replace("Mine", "m".repeat(101))))
        assertEquals("rules_file_wrong(version)", refused(file().replace("\"version\":1", "\"version\":\"new\"")))
        // What is wrong with the rules themselves is said as in the form.
        assertEquals("rules_error_years", refused(file("\"yearFrom\":1999,\"yearTo\":1990")))
        assertEquals("rules_error_both", refused(file("\"minus\":[{\"service\":\"one\",\"playlist\":\"p1\"}]")))
        assertEquals("rules_error_no_list", refused(file(from = "")))
        assertEquals("rules_error_too_many", refused(file(from = List(21) { "{\"service\":\"one\",\"playlist\":\"x$it\"}" }.joinToString(","))))
        assertEquals("rules_error_not_songs", refused(file(from = "{\"service\":\"one\",\"playlist\":\"${MusicProvider.ALBUMS_ID}\"}")))
    }

    /** A name cannot turn the text around it, nor break its line. */
    @Test fun namesAreShownAsTheyAre() {
        val l = read(file("\"artists\":[\"a\\u202Eb\"]", """{"service":"far","playlist":"q","name":"one\ntwo\u2066"}""").replace("Mine", "Mi\\u202Ene"))
        assertEquals("one two", l.from.single().name)
        assertEquals("Mine" to listOf("ab"), l.name to l.artists)
        RulesFile.write(env, full.copy(name = "Tab\tbed", from = listOf(RuleInput("one", "p1", "Line\nend"))))
    }
}
