package com.xlollx.songport.diy

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.plugins.PluginNeeds
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The services somebody made: their numbers, their file, what a backup carries of them and what no report says. */
class DiyServicesTest {
    private val devices = mutableListOf<Device>()

    private inner class Device {
        val env = ContractEnv()
        val site = FakeSite()
        val time = FakeTime()
        val file = File(env.dataDir, "diy/recipes.json")
        fun open() = DiyServices(file.parentFile, site, env.keyValues("diy_state"), { env.log("diy", it) }, { time.now }, time.pause, FakeSite.DNS)
        var services = open()
        init { devices += this }
        fun <T> here(block: Device.() -> T): T { FileStore.install(env.store); Providers.diyServices = { services }; return block() }
        fun add(r: Recipe = FakeSite.recipe): DiyService { site.signedIn += DiyServices.TRIAL; return services.add(r) }
        fun export() = here { ConfigBackup.export(env, "test") }
        fun import(text: String) = here { ConfigBackup.import(env, ConfigBackup.read(text)) }
        fun sync(id: String, provider: String) = env.store.upsertJob(SyncJob(id = id, name = "S", source = PlaylistRef(provider, "p1", "Jazz"), target = PlaylistRef("csv", "f", "f")))
    }

    init { DiySwitch.force = true; Providers.testDoubles = listOf(LocalFilesProvider, SpotifyProvider()) }
    @After fun tearDown() { DiySwitch.force = null; Providers.diyServices = null; Providers.testDoubles = emptyList(); devices.forEach { it.env.dataDir.deleteRecursively() } }

    private fun named(name: String) = FakeSite.recipe.copy(name = name)

    @Test fun aNumberIsNeverGivenTwice() {
        val d = Device()
        assertEquals("custom.1", d.add().id)
        assertEquals("the trial's sign-in is the service's now", setOf("custom.1"), d.site.signedIn)
        assertEquals("custom.2", d.add(named("Altra")).id)
        d.services.remove(2)
        assertEquals("custom.3", d.add(named("Terza")).id)
        assertEquals(setOf("custom.1", "custom.3"), d.site.signedIn)
        assertEquals(listOf(1, 3), d.open().all().map { it.number })
        assertEquals("what was removed keeps its name for its syncs' errors", "Altra", d.open().byId("custom.2")!!.displayName)
        for (id in listOf("custom.4", "custom.0", "custom.01", "custom.new", "custom.", "custom.99999", "custom:1", "xcustom.1")) assertNull(id, d.services.byId(id))
    }

    @Test fun onlyARecipeIsKept() {
        val d = Device()
        val bad = FakeSite.recipe.let { it.copy(site = it.site.copy(hosts = listOf("localhost"))) }
        assertTrue(runCatching { d.add(bad) }.exceptionOrNull() is RecipeFormat.Refused)
        assertTrue(runCatching { d.services.trial(bad) }.exceptionOrNull() is RecipeFormat.Refused)
        assertFalse(d.file.exists())
    }

    @Test fun aTrialReadsBeforeAnythingIsKept() = runBlocking {
        val d = Device()
        d.site.playlist("p1", "Jazz", "a")
        assertEquals(1, d.services.trial(FakeSite.recipe).playlists().rows.size)
        assertEquals(DiyServices.TRIAL, d.site.calls.single().service)
        assertFalse(d.file.exists())
        d.services.dropTrial()
        assertTrue(d.site.signedIn.isEmpty())
    }

    @Test fun whatEachServiceNeeds() = runBlocking {
        val d = Device()
        val s = d.add()
        assertEquals(DiyService.State.READY, s.state)
        d.site.answers = { _, c -> FakeSite.json(c, "{}") }
        runCatching { d.services.runner(1)!!.playlists() }
        assertEquals(DiyService.State.CHANGED, d.services.get(1)!!.state)
        d.site.signedIn += DiyServices.TRIAL
        d.services.replace(1, named("Musica Blu 2"))
        assertEquals(listOf("Musica Blu 2", DiyService.State.READY), d.services.get(1)!!.let { listOf(it.name, it.state) })
        d.services.signOut(1)
        assertEquals(DiyService.State.SIGN_IN, d.services.get(1)!!.state)
    }

    @Test fun aFileEditedByHandGetsNoMoreThanAnyOther() {
        val d = Device()
        d.add(); d.add(named("Altra")); d.add(named("Terza"))
        d.file.writeText(d.file.readText().replaceFirst("\"api.musicablu.example\"", "\"192.168.1.1\"").let { t -> val i = t.lastIndexOf("\"format\": 1"); t.substring(0, i) + "\"format\": 2" + t.substring(i + 11) })
        val again = d.open()
        assertEquals(listOf(DiyService.State.DAMAGED, DiyService.State.READY, DiyService.State.NEWER), again.all().map { it.state })
        assertEquals(listOf("custom.2"), again.offered().map { it.id })
        // Neither is lost at the next save.
        d.services = again
        again.remove(2)
        assertEquals(listOf(1, 3), d.open().all().map { it.number })
        // Not the file at all: set aside, never written over.
        d.file.writeText("{cut short")
        d.services = d.open()
        assertTrue(d.services.all().isEmpty())
        d.add()
        assertEquals("{cut short", File(d.file.parentFile, "recipes.json.damaged").readText())
    }

    // ------------------------------------------------------------------ backups

    @Test fun aBackupBringsTheNameAndThePageAlone() {
        val from = Device()
        from.here { add(); sync("j", "custom.1"); env.tokens.set("custom.1", Tokens("", extra = mapOf("cookie api.musicablu.example" to "sid=s3cr3t"))) }
        val text = from.export()
        assertEquals(listOf(SavedDiy(1, "Musica Blu", "https://www.musicablu.example/library")), ConfigBackup.read(text).diy)
        for (w in listOf("s3cr3t", "u-4711", "api.musicablu", "graphql", "x-csrf-token", "9f2c")) assertFalse(w, w in text)
        assertFalse(from.here { EncryptedBackup.collect(env) }.vault.keys.toString(), from.here { EncryptedBackup.collect(env) }.vault.keys.any { it.startsWith("custom") })
        val to = Device()
        val dry = to.here { PluginNeeds.missing(env, ConfigBackup.read(text), before = true) }
        assertEquals(listOf(PluginNeeds.Missing(PluginNeeds.Kind.SIGN_IN, listOf("Musica Blu"), 1)), dry)
        val s = to.import(text)
        assertEquals(dry, s.missing)
        val here = to.services.get(1)!!
        assertEquals(listOf("Musica Blu", DiyService.State.RECEIVED, null, "https://www.musicablu.example/library"), listOf(here.name, here.state, here.recipe, here.start))
        val job = to.env.store.job("j")!!
        assertTrue("its schedule waits", to.here { PluginNeeds.waits(env, job) })
        to.site.signedIn += "custom.1"
        assertTrue("a sign-in alone is not enough", to.here { PluginNeeds.waits(env, job) })
        to.site.signedIn += DiyServices.TRIAL
        to.services.replace(1, FakeSite.recipe)
        assertFalse("and goes on by itself once taught again", to.here { PluginNeeds.waits(env, job) })
    }

    /** Whatever else a file says of a service, a whole recipe too, is left there. */
    @Test fun onlyANameAndAPageComeIn() {
        val from = Device()
        from.here { add() }
        val whole = from.export().replace("\"name\": \"Musica Blu\"", "\"recipe\": ${FakeSite.RECIPE}, \"received\": false, \"name\": \"Musica Blu\"")
        assertTrue("graphql" in whole)
        val to = Device()
        to.import(whole)
        assertEquals(DiyService.State.RECEIVED, to.services.get(1)!!.state)
        assertFalse("graphql" in to.file.readText())
        // Nor one written into this device's own file beside its mark.
        to.file.writeText("""{"format": 1, "last": 1, "services": [{"number": 1, "recipe": ${FakeSite.RECIPE}}], "received": [1]}""")
        assertNull(to.open().get(1)!!.recipe)
        for ((name, start) in listOf("" to "https://a.example/", "Musica\u202eBlu" to "https://a.example/", "X" to "", "X" to "http://a.example/", "X" to "https://192.168.1.1/", "X" to "https://localhost/", "X" to "https://me@a.example/", "X" to "https://a.example:8443/", "X" to "javascript:alert(1)")) {
            val other = Device()
            assertEquals("$name $start", emptyMap<String, String>(), other.services.restore(listOf(SavedDiy(1, name, start))))
            assertTrue("$name $start", other.services.all().isEmpty())
            assertNull(other.services.seen(SavedDiy(1, name, start)))
        }
    }

    /** One that came with a file sends nothing and is offered nowhere; the mark of where it came from stays until it is taught here. */
    @Test fun aReceivedServiceSendsNothingUntilItIsTaughtHere() = runBlocking {
        val from = Device()
        from.here { add() }
        val text = from.export()
        val to = Device()
        to.import(text)
        to.site.signedIn += "custom.1"
        to.site.playlist("p1", "Jazz", "a")
        fun read() = to.here { runBlocking { runCatching { Providers.byId("custom.1")!!.playlists(env) } } }
        repeat(2) {
            assertEquals("diy_teach_first(Musica Blu)", read().exceptionOrNull()!!.message)
            assertNull(to.services.runner(1))
            assertTrue(to.services.offered().isEmpty())
            assertFalse(to.here { Providers.byId("custom.1")!!.isConnected(env) })
            assertFalse(to.services.madeHere(1))
            // A restart, a sign-in and the same file again change nothing.
            to.services = to.open(); to.services.mended(1); to.import(text)
            assertEquals(listOf(DiyService.State.RECEIVED), to.services.all().map { it.state })
        }
        assertEquals("1", to.env.keyValues("diy_state")["from a file 1"])
        assertEquals(0, to.site.calls.size)
        to.site.signedIn += DiyServices.TRIAL
        to.services.replace(1, FakeSite.recipe)
        assertEquals(1, read().getOrThrow().size)
        assertTrue(to.services.madeHere(1))
        assertTrue(to.env.keyValues("diy_state")["from a file 1"].isNullOrEmpty())
        // Taught here once: the same file does not ask again, and one taught here never did.
        to.import(text); from.import(text)
        assertEquals(listOf(DiyService.State.READY, DiyService.State.READY), listOf(to, from).map { it.services.all().single().state })
    }

    /** The numbers are this device's to give: the highest one in a file does not use them up, and one past the last is refused before anything is written. */
    @Test fun theNumbersOfAFileAreNotTaken() {
        val d = Device()
        assertEquals(mapOf("custom.9999" to "custom.1"), d.services.restore(listOf(SavedDiy(9_999, "Musica Blu", "https://www.musicablu.example/library"))))
        d.services.remove(1)
        assertEquals("custom.2", d.add(named("Mia")).id)
        // This device's own file, edited by hand.
        d.file.writeText(d.file.readText().replace("\"last\": 2", "\"last\": 9999"))
        d.services = d.open(); d.site.signedIn += DiyServices.TRIAL
        val before = d.file.readText()
        assertTrue(runCatching { d.services.add(named("Terza")) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(before, d.file.readText())
        assertTrue("the trial's sign-in stays where it was", DiyServices.TRIAL in d.site.signedIn)
        assertTrue(d.services.restore(listOf(SavedDiy(1, "Quarta", "https://a.example/"))).isEmpty())
        assertEquals(1, d.services.all().size)
    }

    @Test fun aVaultEntryInAForeignFileIsNotTaken() {
        val to = Device()
        to.here { EncryptedBackup.restore(env, EncryptedBackup.Secrets(mapOf("custom.1" to Tokens("x")), emptyMap(), null, null), true, null) }
        assertTrue(to.env.tokens.ids().isEmpty())
    }

    @Test fun aNumberTakenHereMovesTheFilesSyncsAndMatches() {
        val from = Device()
        from.here {
            add(); add(named("Altra")); sync("one", "custom.1"); sync("two", "custom.2")
            env.store.putMatches(mapOf(FileStore.cacheKey("custom.1", "s1", "spotify") to "x1", FileStore.cacheKey("custom.2", "s1", "spotify") to "x2"))
        }
        val text = from.export()
        val to = Device()
        // Here number 1 is what is number 2 there.
        to.here { add(named("Altra")); sync("mine", "custom.1") }
        to.import(text)
        assertEquals(listOf("Altra", "Musica Blu"), to.services.all().map { it.name })
        assertEquals(mapOf("one" to "custom.2", "two" to "custom.1", "mine" to "custom.1"), to.env.store.data.jobs.associate { it.id to it.source.provider })
        assertEquals("x1", to.env.store.data.matchCache[FileStore.cacheKey("custom.2", "s1", "spotify")])
        assertEquals("x2", to.env.store.data.matchCache[FileStore.cacheKey("custom.1", "s1", "spotify")])
        // The same file again brings nothing new.
        to.import(text)
        assertEquals(2, to.services.all().size)
    }

    @Test fun aServiceTaughtAgainSinceTheBackupStaysAsItIsHere() {
        val d = Device()
        d.here { add(); sync("j", "custom.1") }
        val text = d.export()
        val better = FakeSite.recipe.copy(pace = Recipe.Pace(everyMs = 5_000))
        d.services.replace(1, better)
        d.import(text)
        assertEquals(listOf(better), d.services.all().map { it.recipe })
        assertEquals("custom.1", d.env.store.job("j")!!.source.provider)
    }

    @Test fun withoutServicesOrSwitchedOffTheFileIsTheOneOfBefore() {
        assertFalse("\"diy\"" in Device().export())
        val d = Device()
        d.here { add() }
        assertTrue("\"diy\"" in d.export())
        DiySwitch.force = false
        assertFalse("\"diy\"" in d.export())
    }

    // ------------------------------------------------------------------ reports

    @Test fun noFormOfItsNameOrSiteIsSaid() {
        val d = Device()
        d.here { add(); add(named("Radio")); services.remove(2); add(named("Spotify")) }
        val names = d.here { DiyNames.of(env) }
        for (t in listOf("Musica Blu: no", "musica-blu", "MUSICA_BLU", "https://api.musicablu.example/v2/users/4711?x=1", "www.musicablu.example:443", "cdn.MusicaBlu.example", "custom.1", "musicablu", "a line cut at Musica B", "a line cut at api.musicablu.ex", "Radio: no")) {
            val said = names.hide("before $t")
            assertTrue("$t: $said", "do-it-yourself service " in said)
            assertFalse("$t: $said", Regex("musica|blu|4711|Radio|custom\\.", RegexOption.IGNORE_CASE).containsMatchIn(said))
        }
        for (t in listOf("the radio plays", "Spotify: 12 rows", "musical blues", "customs.12 customer 1", "example.org", "HTTP 200"))
            assertEquals(t, names.hide(t))
        assertNotEquals("one service from the other", names.hide("Musica Blu"), names.hide("Radio"))
    }
}
