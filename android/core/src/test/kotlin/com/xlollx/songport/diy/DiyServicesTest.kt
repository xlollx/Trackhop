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

    @Test fun aBackupBringsTheRecipeAndNeverTheSignIn() {
        val from = Device()
        from.here { add(); sync("j", "custom.1"); env.tokens.set("custom.1", RecipeSession(mapOf("api.musicablu.example" to "sid=s3cr3t")).toTokens()) }
        val text = from.export()
        assertTrue("the user's own number comes too", "u-4711" in text)
        assertFalse("s3cr3t" in text)
        assertFalse(from.here { EncryptedBackup.collect(env) }.vault.keys.toString(), from.here { EncryptedBackup.collect(env) }.vault.keys.any { it.startsWith("custom") })
        val to = Device()
        val dry = to.here { PluginNeeds.missing(env, ConfigBackup.read(text), before = true) }
        assertEquals(listOf(PluginNeeds.Missing(PluginNeeds.Kind.SIGN_IN, listOf("Musica Blu"), 1)), dry)
        val s = to.import(text)
        assertEquals(dry, s.missing)
        assertEquals(DiyService.State.RECEIVED, to.services.get(1)!!.state)
        val job = to.env.store.job("j")!!
        assertTrue("its schedule waits", to.here { PluginNeeds.waits(env, job) })
        to.services.allow(1)
        assertEquals(DiyService.State.SIGN_IN, to.services.get(1)!!.state)
        assertTrue("still", to.here { PluginNeeds.waits(env, job) })
        to.site.signedIn += "custom.1"
        assertFalse("and goes on by itself once signed in", to.here { PluginNeeds.waits(env, job) })
    }

    /** Anybody can have written the file: with a sign-in there already, its recipe is still not run. */
    @Test fun aReceivedRecipeSendsNothingUntilTheUserAllowsIt() = runBlocking {
        val from = Device()
        from.here { add() }
        val text = from.export()
        assertFalse("the file cannot say it is allowed", "received" in text)
        val to = Device()
        to.import(text)
        to.site.signedIn += "custom.1"
        to.site.playlist("p1", "Jazz", "a")
        fun read() = to.here { runBlocking { runCatching { Providers.byId("custom.1")!!.playlists(env) } } }
        repeat(2) {
            assertEquals("diy_sign_in(Musica Blu)", read().exceptionOrNull()!!.message)
            assertNull(to.services.runner(1))
            assertFalse(to.here { Providers.byId("custom.1")!!.isConnected(env) })
            // A restart, a sign-in and the same file again change nothing.
            to.services = to.open(); to.services.mended(1); to.import(text)
            assertEquals(DiyService.State.RECEIVED, to.services.get(1)!!.state)
        }
        assertEquals(0, to.site.calls.size)
        to.services.allow(1)
        assertEquals(1, read().getOrThrow().size)
        // Allowed here once: the same file does not ask again, and one taught here never did.
        to.import(text); from.import(text)
        assertEquals(listOf(DiyService.State.READY, DiyService.State.READY), listOf(to, from).map { it.services.get(1)!!.state })
        // Taught again here, it is the user's own.
        val other = Device()
        other.import(text)
        other.site.signedIn += DiyServices.TRIAL
        other.services.replace(1, FakeSite.recipe)
        assertEquals(DiyService.State.READY, other.services.get(1)!!.state)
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

    @Test fun whatIsNoRecipeInAFileIsLeftOut() {
        val from = Device()
        from.here { add() }
        val to = Device()
        to.import(from.export().replace("\"api.musicablu.example\"", "\"192.168.1.1\"").replace("https://api.musicablu.example", "https://192.168.1.1"))
        assertTrue(to.services.all().isEmpty())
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
