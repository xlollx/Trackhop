package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.YouTubeProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A service that lets the app read and change the description of a playlist, in memory. */
class DescribedService(id: String, private val limit: Int = 300) : MemoryService(id) {
    val descriptions = HashMap<String, String>()
    val reads = ArrayList<String>()
    val writes = ArrayList<Pair<String, String>>()
    val creations = ArrayList<Pair<String, String>>()
    /** Thrown by [setDescription] when set: a service that refuses the change. */
    var writeFailure: Exception? = null
    /** Thrown once the change is made: the service did it, and its answer never came. */
    var lostAnswer: Exception? = null
    /** [playlistDescription] answers "cannot tell" while set. */
    var unreadable = false

    override val canSetDescription: Boolean get() = true
    override val descriptionLimit: Int get() = limit

    override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
        reads += playlistId
        if (unreadable || playlistId !in lists) return null
        return descriptions[playlistId].orEmpty()
    }

    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        writeFailure?.let { throw it }
        descriptions[playlistId] = description
        writes += playlistId to description
        lostAnswer?.let { throw it }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val made = super.createPlaylist(ctx, name, description)
        descriptions[made.id] = description
        creations += name to description
        return made
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        Playlist(playlistId, names[playlistId] ?: playlistId, imageUrl = coverUrls[playlistId], description = descriptions[playlistId].orEmpty())
}

/** The sentence's text rules: what is recognised, what is put after a description, what is taken off its end. */
class SignatureTextTest {
    @Test fun theSentenceGoesOnALineOfItsOwnAfterTheText() {
        assertEquals("Synced with Trackhop", Signature.sign(""))
        assertEquals("Synced with Trackhop", Signature.sign("  \n "))
        assertEquals("Road trip mix\n\nSynced with Trackhop", Signature.sign("Road trip mix"))
        assertEquals("trailing blank space goes, the text stays", "Road trip mix\n\nSynced with Trackhop", Signature.sign("Road trip mix \n\n"))
        assertEquals("  leading space is the person's", "  Road trip\n\nSynced with Trackhop", Signature.sign("  Road trip"))
    }

    @Test fun itIsRecognisedWhereverItIsAsAWordOfItsOwn() {
        assertTrue(Signature.has("Synced with Trackhop"))
        assertTrue(Signature.has("Mix\n\nSynced with Trackhop"))
        assertTrue(Signature.has("Synced with Trackhop. Enjoy"))
        assertTrue("the older name", Signature.has("Mix\n\nSynced with Songport"))
        assertTrue("the preview flavour's", Signature.has("Mix\n\nSynced with Trackhop Preview"))
        assertFalse(Signature.has("Mix of the year"))
        assertFalse("not a word of its own", Signature.has("NotSynced with Trackhop"))
        assertFalse("another app", Signature.has("Synced with Trackhopper"))
        assertFalse("another name", Signature.has("Synced with Spotify"))
    }

    @Test fun onlyATrailingSentenceIsTakenOff() {
        assertEquals("Mix", Signature.stripTrailing("Mix\n\nSynced with Trackhop"))
        assertEquals("", Signature.stripTrailing("Synced with Trackhop"))
        assertEquals("Mix", Signature.stripTrailing("Mix\n\nSynced with Trackhop \n"))
        assertEquals("a service that flattened the line break", "Mix", Signature.stripTrailing("Mix Synced with Trackhop"))
        assertEquals("Mix", Signature.stripTrailing("Mix\r\n\r\nSynced with Trackhop"))
        assertEquals("the older name", "Mix", Signature.stripTrailing("Mix\n\nSynced with Songport"))
        assertEquals("the preview flavour's", "Mix", Signature.stripTrailing("Mix\n\nSynced with Trackhop Preview"))
        assertEquals("only the last line", "Synced with Trackhop\n\nMine", Signature.stripTrailing("Synced with Trackhop\n\nMine\n\nSynced with Trackhop"))
        assertNull("in the middle is the person's", Signature.stripTrailing("Synced with Trackhop and then some"))
        assertNull(Signature.stripTrailing("Mix of the year"))
        assertNull("not a word of its own", Signature.stripTrailing("NotSynced with Trackhop"))
        assertNull("another app", Signature.stripTrailing("Synced with Trackhopper"))
        assertNull("lower case is somebody's sentence", Signature.stripTrailing("Playlist synced with Trackhop"))
    }

    @Test fun putOnAndTakenOffTheTextComesBackAsItWas() {
        val own = "Songs for the road.\nLine two with ümlauts and 日本語."
        assertEquals(own, Signature.stripTrailing(Signature.sign(own)))
    }

    private val service = DescribedService("x")

    @Test fun planWritesTheTextWholeWithTheSentenceAfterIt() {
        val step = Signature.plan(service, "Road trip mix")
        assertEquals("Road trip mix\n\nSynced with Trackhop", (step as Signature.Step.Write).text)
        assertEquals("Synced with Trackhop", (Signature.plan(service, "") as Signature.Step.Write).text)
    }

    @Test fun planLeavesWhatHasTheSentenceAndWhatHasNoRoomForIt() {
        assertTrue(Signature.plan(service, "Mix\n\nSynced with Trackhop") === Signature.Step.Present)
        // 300 is the limit of the service: 281 characters and the sentence (22) make 303.
        assertTrue(Signature.plan(service, "x".repeat(281)) is Signature.Step.Leave)
        assertTrue("exactly fitting", Signature.plan(service, "x".repeat(278)) is Signature.Step.Write)
    }

    @Test fun spotifyEscapesAreReadOnceAndMarkupIsNotWrittenBack() {
        assertEquals("Rock & Roll 'n' roll / more \"x\"", SpotifyProvider.plainText("Rock &amp; Roll &#x27;n&#x27; roll &#x2F; more &quot;x&quot;"))
        assertEquals("once, not twice", "&lt;b&gt; & a", SpotifyProvider.plainText("&amp;lt;b&amp;gt; &amp; a"))
        assertEquals("a < b", SpotifyProvider.plainText("a &lt; b"))
        assertEquals("numbers", "é ♫ 😀", SpotifyProvider.plainText("&#233; &#x266B; &#128512;"))
        assertEquals("not an escape", "AT&T; &bogus; &#zz;", SpotifyProvider.plainText("AT&T; &bogus; &#zz;"))
        assertNull("a link in the text is markup", SpotifyProvider.plainText("Hear <a href=\"https://x\">this</a>"))
    }

    @Test fun youTubeTakesNeitherAngleBracketsNorMoreThanFiveThousandBytes() {
        val yt = YouTubeProvider()
        assertTrue(yt.takesDescription("Road trip\n\nSynced with Trackhop"))
        assertFalse(yt.takesDescription("a < b"))
        assertFalse(yt.takesDescription("a > b"))
        assertTrue(yt.takesDescription("x".repeat(5000)))
        assertFalse(yt.takesDescription("x".repeat(5001)))
        assertTrue("bytes, not characters: 1666 three-byte characters", yt.takesDescription("日".repeat(1666)))
        assertFalse(yt.takesDescription("日".repeat(1667)))
    }

    @Test fun theNewTargetsDescriptionCarriesTheSourcesTextOnce() {
        val env = ContractEnv()
        val dst = DescribedService("d")
        assertEquals("Synced with Trackhop", Signature.forNewTarget(env, dst, null))
        assertEquals("Synced with Trackhop", Signature.forNewTarget(env, dst, ""))
        assertEquals("Road trip\n\nSynced with Trackhop", Signature.forNewTarget(env, dst, "Road trip"))
        assertEquals("its own sentence is not carried twice", "Road trip\n\nSynced with Trackhop", Signature.forNewTarget(env, dst, "Road trip\n\nSynced with Trackhop"))
        assertEquals("the sentence alone, not doubled", "Synced with Trackhop", Signature.forNewTarget(env, dst, "Synced with Trackhop"))
        assertEquals("tags go, as before", "Hear this\n\nSynced with Trackhop", Signature.forNewTarget(env, dst, "Hear <a href=\"x\">this</a>"))
        // The older name and the preview's are the sentence too.
        assertEquals("Mix\n\nSynced with Trackhop", Signature.forNewTarget(env, dst, "Mix\n\nSynced with Songport"))
        assertEquals("Mix\n\nSynced with Trackhop", Signature.forNewTarget(env, dst, "Mix\n\nSynced with Trackhop Preview"))
        // No room: the text alone, never shortened for it (the source's own text is cut to 300 as ever).
        val long = "y".repeat(290)
        assertEquals(long, Signature.forNewTarget(env, dst, long))
    }

    @Test fun turnedOffTheNewTargetGetsTheTextOnly() {
        val env = ContractEnv()
        env.store.updateSettings { it.copy(descriptionSignature = false) }
        val dst = DescribedService("d")
        assertEquals("", Signature.forNewTarget(env, dst, null))
        assertEquals("Road trip", Signature.forNewTarget(env, dst, "Road trip"))
        assertEquals("not carried over either", "Road trip", Signature.forNewTarget(env, dst, "Road trip\n\nSynced with Trackhop"))
        assertEquals("", Signature.forNew(env))
    }

    @Test fun theSettingIsOnByDefaultAndTravelsInAConfigurationFile() {
        val env = ContractEnv()
        assertTrue(env.store.data.settings.descriptionSignature)
        assertEquals("Synced with Trackhop", Signature.forNew(env))
        env.store.updateSettings { it.copy(descriptionSignature = false) }
        val other = ContractEnv()
        assertTrue(other.store.data.settings.descriptionSignature)
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")))
        assertFalse("off travels", other.store.data.settings.descriptionSignature)
    }
}

/** The sentence on the playlists a sync writes to: where it goes, where it does not, and that it goes once. */
class DescriptionSignatureTest {
    private lateinit var env: ContractEnv
    private lateinit var src: DescribedService
    private lateinit var dst: DescribedService
    private lateinit var engine: SyncEngine

    private fun t(id: String, title: String) = Track(id = id, title = title, artists = listOf("Band"), album = "Album", durationMs = 200_000)

    @Before fun setUp() {
        env = ContractEnv()
        src = DescribedService("dsrc")
        dst = DescribedService("ddst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        src.lists["p"] = mutableListOf(t("a", "Alpha"))
        dst.catalogue += t("da", "Alpha")
        dst.lists["t"] = ArrayList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(id: String = "job-sig", targetId: String? = "t", name: String = "t") =
        SyncJob(id = id, name = "test", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("ddst", targetId, name))
            .also { env.store.upsertJob(it) }

    private fun run(j: SyncJob) = runBlocking { engine.run(env.store.job(j.id)!!) }.also { assertNull(it.error) }

    @Test fun theSentenceIsAddedAfterTheDescriptionThePlaylistHas() {
        dst.descriptions["t"] = "My road trip mix"
        run(job())
        assertEquals("My road trip mix\n\nSynced with Trackhop", dst.descriptions["t"])
        assertEquals(listOf("t" to "My road trip mix\n\nSynced with Trackhop"), dst.writes)
        assertEquals(1, dst.lists["t"]!!.size)
    }

    @Test fun anEmptyDescriptionGetsTheSentenceAlone() {
        run(job())
        assertEquals("Synced with Trackhop", dst.descriptions["t"])
        assertEquals(1, dst.writes.size)
    }

    @Test fun aDescriptionThatHasItIsNotWrittenAtAll() {
        dst.descriptions["t"] = "Mix\n\nSynced with Trackhop"
        run(job())
        assertTrue(dst.writes.isEmpty())
        assertEquals("Mix\n\nSynced with Trackhop", dst.descriptions["t"])
        assertTrue("settled: not looked at again", env.store.signedState("ddst", "t") > 0)
    }

    @Test fun theOlderNamesAreTheSentenceToo() {
        dst.descriptions["t"] = "Mix\n\nSynced with Songport"
        run(job())
        assertTrue("not signed a second time", dst.writes.isEmpty())
        assertEquals("Mix\n\nSynced with Songport", dst.descriptions["t"])
    }

    @Test fun oneReadAndOneWriteInAllNotOnEveryRun() {
        dst.descriptions["t"] = "Mix"
        val j = job()
        run(j); run(j); run(j)
        assertEquals(1, dst.writes.size)
        assertEquals("one read, the next runs go by what was settled", 1, dst.reads.size)
        assertEquals("Mix\n\nSynced with Trackhop", dst.descriptions["t"])
    }

    @Test fun aSentenceTakenOffByHandIsNotPutBack() {
        val j = job()
        run(j)
        assertEquals("Synced with Trackhop", dst.descriptions["t"])
        dst.descriptions["t"] = "Mine now"
        run(j)
        assertEquals("Mine now", dst.descriptions["t"])
        assertEquals(1, dst.writes.size)
    }

    @Test fun aDescriptionTooLongForTheSentenceIsLeftAsItIs() {
        val long = "z".repeat(290)
        dst.descriptions["t"] = long
        val j = job()
        run(j); run(j)
        assertTrue(dst.writes.isEmpty())
        assertEquals("never shortened", long, dst.descriptions["t"])
        assertEquals("not asked again on every run", 1, dst.reads.size)
        assertTrue("looked at again in a fortnight", env.store.signedState("ddst", "t") < 0)
    }

    @Test fun aServiceWithRoomForMoreTakesIt() {
        val roomy = DescribedService("ddst", limit = 5000)
        Providers.testDoubles = listOf(src, roomy)
        roomy.catalogue += t("da", "Alpha")
        roomy.lists["t"] = ArrayList()
        roomy.descriptions["t"] = "z".repeat(1000)
        run(job())
        assertEquals("z".repeat(1000) + "\n\nSynced with Trackhop", roomy.descriptions["t"])
    }

    @Test fun aDescriptionThatCannotBeReadIsNeverWrittenOver() {
        dst.descriptions["t"] = "Precious words"
        dst.unreadable = true
        val j = job()
        run(j)
        assertTrue(dst.writes.isEmpty())
        assertEquals("Precious words", dst.descriptions["t"])
        // It waits a day, not a run.
        dst.unreadable = false
        run(j)
        assertTrue(dst.writes.isEmpty())
        assertEquals(1, dst.reads.size)
    }

    @Test fun aRefusalDoesNotFailTheSyncAndIsNotTriedAgainAtOnce() {
        dst.writeFailure = ProviderException("ddst API 403: forbidden", code = 403)
        val j = job()
        val report = run(j)
        assertEquals("the tracks went in", 1, dst.lists["t"]!!.size)
        assertNull(report.error)
        assertTrue(dst.writes.isEmpty())
        assertTrue(env.logs.any { it.startsWith("[signature]") && "not added" in it })
        val state = env.store.signedState("ddst", "t")
        assertTrue("a fortnight for a refusal", state < 0 && -state > System.currentTimeMillis() + 13L * 24 * 3600 * 1000)
        dst.writeFailure = null
        run(j)
        assertTrue("not tried again before its time", dst.writes.isEmpty())
        assertEquals(1, dst.reads.size)
    }

    @Test fun aTemporaryFailureIsTriedAgainAfterADay() {
        dst.writeFailure = ProviderException("ddst: quota", code = 0)
        val j = job()
        run(j)
        val state = env.store.signedState("ddst", "t")
        assertTrue(state < 0)
        assertTrue("a day, not a fortnight", -state < System.currentTimeMillis() + 2L * 24 * 3600 * 1000)
        // The day passes.
        env.store.putSigned("ddst", "t", -1L)
        dst.writeFailure = null
        run(j)
        assertEquals(listOf("t" to "Synced with Trackhop"), dst.writes)
        assertTrue(env.store.signedState("ddst", "t") > 0)
    }

    @Test fun aSourceIsNeverSigned() {
        src.descriptions["p"] = "Their words"
        run(job())
        assertTrue(src.writes.isEmpty())
        assertTrue("not even read", src.reads.isEmpty())
        assertEquals("Their words", src.descriptions["p"])
    }

    @Test fun aSyncThatMakesItsTargetGivesItTheSentenceAtOnce() {
        val j = job(targetId = null, name = "Fresh")
        run(j)
        assertEquals(listOf("Fresh" to "Synced with Trackhop"), dst.creations)
        assertTrue("no second call for it", dst.writes.isEmpty() && dst.reads.isEmpty())
        assertTrue(env.store.signedState("ddst", "Fresh") > 0)
    }

    @Test fun aSyncThatMakesItsTargetCarriesTheSourcesDescriptionAndTheSentence() {
        src.descriptions["p"] = "Road trip"
        run(job(targetId = null, name = "Fresh"))
        assertEquals(listOf("Fresh" to "Road trip\n\nSynced with Trackhop"), dst.creations)
    }

    @Test fun aSourceThatIsSignedPassesItsTextOnWithOneSentence() {
        src.descriptions["p"] = "Road trip\n\nSynced with Trackhop"
        run(job(targetId = null, name = "Fresh"))
        assertEquals(listOf("Fresh" to "Road trip\n\nSynced with Trackhop"), dst.creations)
    }

    @Test fun aNewTargetWithNoRoomForItGetsTheTextAlone() {
        src.descriptions["p"] = "q".repeat(295)
        run(job(targetId = null, name = "Fresh"))
        assertEquals(listOf("Fresh" to "q".repeat(295)), dst.creations)
        assertTrue("left as it is, looked at again in a fortnight", dst.writes.isEmpty() && env.store.signedState("ddst", "Fresh") < 0)
    }

    @Test fun turnedOffNothingIsAddedAndANewTargetGetsNoSentence() {
        env.store.updateSettings { it.copy(descriptionSignature = false) }
        dst.descriptions["t"] = "Mine"
        run(job())
        assertTrue(dst.writes.isEmpty() && dst.reads.isEmpty())
        assertEquals("Mine", dst.descriptions["t"])
        run(job(id = "job-new", targetId = null, name = "Fresh"))
        assertEquals(listOf("Fresh" to ""), dst.creations)
    }

    @Test fun aServiceThatCannotChangeADescriptionIsLeftAlone() {
        val plain = object : MemoryService("plain") {
            var asked = 0
            override suspend fun playlistDescription(ctx: Env, playlistId: String): String? { asked++; return "x" }
            override suspend fun setDescription(ctx: Env, playlistId: String, description: String) { asked++ }
        }
        Providers.testDoubles = listOf(src, plain)
        plain.catalogue += t("da", "Alpha")
        plain.lists["t"] = ArrayList()
        val j = SyncJob(id = "job-plain", name = "test", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("plain", "t", "t")).also { env.store.upsertJob(it) }
        run(j)
        assertEquals(0, plain.asked)
        assertTrue(env.store.data.signed.isEmpty())
    }

    @Test fun theLibraryAndTheStarsAreNoPlaylistToSign() = runBlocking {
        val liked = SyncJob(id = "job-likes", name = "likes", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("ddst", MusicProvider.LIKED_ID, "Liked"))
        Signature.signTarget(env, liked, dst)
        val stars = SyncJob(id = "job-stars", name = "stars", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("ddst", "t", "t"), starsOnly = true)
        Signature.signTarget(env, stars, dst)
        assertTrue(dst.reads.isEmpty() && dst.writes.isEmpty())
        assertTrue(env.store.data.signed.isEmpty())
    }

    @Test fun twoWayPairsDoNotHandTheSentenceBackAndForth() {
        val a = src
        val b = dst
        a.descriptions["p"] = "Alpha side"
        b.lists["q"] = ArrayList()
        b.descriptions["q"] = ""
        a.catalogue += t("a", "Alpha")
        val fwd = SyncJob(id = "job-f", name = "Pair", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("ddst", "q", "q"), linkedJobId = "job-b")
        val back = SyncJob(id = "job-b", name = "Pair ↔", source = PlaylistRef("ddst", "q", "q"), target = PlaylistRef("dsrc", "p", "p"), linkedJobId = "job-f", twin = true)
        env.store.upsertJob(fwd); env.store.upsertJob(back)
        repeat(3) { run(fwd); run(back) }
        assertEquals("Alpha side\n\nSynced with Trackhop", a.descriptions["p"])
        assertEquals("Synced with Trackhop", b.descriptions["q"])
        assertEquals("each side was written once", 1, a.writes.size)
        assertEquals(1, b.writes.size)
        assertEquals(1, Regex("Synced with Trackhop").findAll(a.descriptions["p"]!!).count())
        assertEquals(1, Regex("Synced with Trackhop").findAll(b.descriptions["q"]!!).count())
    }

    @Test fun aPlaylistMadeFromASignedOneIsNotSignedTwiceAndTheNewSideCarriesOneSentence() {
        // A signed A synced to a new B and, back, B to A: A keeps one sentence, B has one.
        src.descriptions["p"] = "Alpha side\n\nSynced with Trackhop"
        val fwd = job(id = "job-f", targetId = null, name = "B")
        run(fwd)
        val madeId = env.store.job("job-f")!!.target.playlistId!!
        assertEquals("Alpha side\n\nSynced with Trackhop", dst.descriptions[madeId])
        val back = SyncJob(id = "job-b", name = "B ↔", source = PlaylistRef("ddst", madeId, "B"), target = PlaylistRef("dsrc", "p", "p"), linkedJobId = "job-f", twin = true)
            .also { env.store.upsertJob(it) }
        src.catalogue += t("a", "Alpha")
        run(back)
        assertEquals("Alpha side\n\nSynced with Trackhop", src.descriptions["p"])
        assertTrue("no write on A: it had the sentence", src.writes.isEmpty())
        assertTrue(dst.writes.isEmpty())
    }

    // ---- "Remove the sentence from my playlists" --------------------------------------------

    @Test fun theRemovalTakesOnlyTheTrailingSentenceAndTurnsTheSettingOff() = runBlocking {
        dst.lists["t2"] = ArrayList(); dst.lists["t3"] = ArrayList(); dst.lists["t4"] = ArrayList(); dst.lists["t5"] = ArrayList()
        dst.descriptions["t"] = "Mix\n\nSynced with Trackhop"
        dst.descriptions["t2"] = "Synced with Trackhop"
        dst.descriptions["t3"] = "Only mine"
        dst.descriptions["t4"] = "Synced with Trackhop in the middle\n\nand mine at the end"
        dst.descriptions["t5"] = "Old\n\nSynced with Songport"
        src.descriptions["p"] = "Theirs\n\nSynced with Trackhop"
        for ((i, id) in listOf("t", "t2", "t3", "t4", "t5").withIndex()) {
            SyncJob(id = "job-$i", name = "n$i", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("ddst", id, id)).also { env.store.upsertJob(it) }
        }
        val progress = ArrayList<Pair<Int, Int>>()
        val r = Signature.removeAll(env, pauseMs = 0) { d, n -> progress += d to n }
        assertEquals(Signature.Removal(removed = 3, without = 2, failed = 0, skipped = 0), r)
        assertEquals("Mix", dst.descriptions["t"])
        assertEquals("only the sentence: empty, not left with it", "", dst.descriptions["t2"])
        assertTrue("the empty text was really sent", dst.writes.contains("t2" to ""))
        assertEquals("Only mine", dst.descriptions["t3"])
        assertEquals("Synced with Trackhop in the middle\n\nand mine at the end", dst.descriptions["t4"])
        assertEquals("Old", dst.descriptions["t5"])
        assertEquals("a source is theirs", "Theirs\n\nSynced with Trackhop", src.descriptions["p"])
        assertTrue(src.writes.isEmpty() && src.reads.isEmpty())
        assertEquals(3, dst.writes.size)
        assertFalse(env.store.data.settings.descriptionSignature)
        assertEquals(5 to 5, progress.last())
    }

    @Test fun afterTheRemovalASyncDoesNotPutItBack() {
        dst.descriptions["t"] = "Mix\n\nSynced with Trackhop"
        val j = job()
        runBlocking { Signature.removeAll(env, pauseMs = 0) }
        assertEquals("Mix", dst.descriptions["t"])
        run(j)
        assertEquals("Mix", dst.descriptions["t"])
        // Turned on again, the playlists it was taken from are signed anew.
        env.store.updateSettings { it.copy(descriptionSignature = true) }
        run(j)
        assertEquals("Mix\n\nSynced with Trackhop", dst.descriptions["t"])
    }

    @Test fun theRemovalFindsAPlaylistAToolMadeAndANewTarget() = runBlocking {
        val made = LibraryTools.createWith(env, dst, "Tool made", Signature.forNew(env), emptyList())
        assertEquals("Synced with Trackhop", dst.descriptions[made.playlist.id])
        run(job(id = "job-new", targetId = null, name = "Fresh"))
        val r = Signature.removeAll(env, pauseMs = 0)
        assertEquals(2, r.removed)
        assertEquals("", dst.descriptions[made.playlist.id])
        assertEquals("", dst.descriptions["Fresh"])
    }

    @Test fun theRemovalCountsWhatItCouldNotChangeAndGoesOn() = runBlocking {
        dst.lists["t2"] = ArrayList()
        dst.descriptions["t"] = "A\n\nSynced with Trackhop"
        dst.descriptions["t2"] = "B\n\nSynced with Trackhop"
        job(id = "j1", targetId = "t"); job(id = "j2", targetId = "t2")
        dst.writeFailure = ProviderException("ddst API 500", code = 500)
        val r = Signature.removeAll(env, pauseMs = 0)
        assertEquals(Signature.Removal(removed = 0, without = 0, failed = 2, skipped = 0), r)
        assertEquals("A\n\nSynced with Trackhop", dst.descriptions["t"])
    }

    @Test fun theRemovalSkipsServicesThatCannotChangeADescription() = runBlocking {
        val plain = MemoryService("plain2")
        Providers.testDoubles = listOf(src, dst, plain)
        plain.lists["t"] = ArrayList()
        SyncJob(id = "job-plain", name = "p", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("plain2", "t", "t")).also { env.store.upsertJob(it) }
        SyncJob(id = "job-gone", name = "g", source = PlaylistRef("dsrc", "p", "p"), target = PlaylistRef("nowhere", "t", "t")).also { env.store.upsertJob(it) }
        val r = Signature.removeAll(env, pauseMs = 0)
        assertEquals(Signature.Removal(removed = 0, without = 0, failed = 0, skipped = 2), r)
    }

    @Test fun theRemovalLeavesWhatItCannotReadAlone() = runBlocking {
        dst.descriptions["t"] = "A\n\nSynced with Trackhop"
        job()
        dst.unreadable = true
        val r = Signature.removeAll(env, pauseMs = 0)
        assertEquals(1, r.failed)
        assertEquals("A\n\nSynced with Trackhop", dst.descriptions["t"])
        assertTrue(dst.writes.isEmpty())
    }

}
