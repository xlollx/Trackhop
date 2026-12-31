package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.ProfileChanges
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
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
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Profiles for syncs on the pages (#68): made, given to the ticked syncs, chosen for a new one; the removals only with their own tick. */
class ProfilesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private fun job(id: String, name: String) = SyncJob(id, name, PlaylistRef("csv", "In", name), PlaylistRef("csv", "Out$id", name))
    private val profiles get() = env.store.data.settings.syncProfiles

    @Before fun start() {
        installServerConnectors()
        val data = tmp.newFolder("data")
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nSong,Band\n")
        File(data, "csv/Out.csv").writeText("title,artist\n")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        env.store.update { d -> d.copy(jobs = listOf(job("a", "Alpha"), job("b", "Bravo"))) }
    }

    @After fun stop() = server.stop(0)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, vararg f: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(f.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) })).build(), HttpResponse.BodyHandlers.ofString())
    private fun HttpResponse<String>.location() = URLDecoder.decode(headers().firstValue("Location").orElse(""), Charsets.UTF_8)
    private fun save(p: SyncProfile) = p.also { env.store.update { d -> SyncProfiles.save(d, p) } }
    /** The value a hidden field, or a ticked box or radio, has in [page]. */
    private fun field(page: String, name: String) = Regex("""<input type="hidden" name="${Regex.escape(name)}" value="([^"]*)"""").find(page)?.groupValues?.get(1)
    private fun ticked(page: String, name: String) = Regex("""<input type="(?:radio|checkbox)" name="${Regex.escape(name)}"(?: value="([^"]*)")? checked""").find(page)?.let { it.groupValues[1].ifEmpty { "on" } }

    @Test fun aProfileIsMadeChangedAndDeletedOnItsPage() {
        assertTrue(get("/settings").body().contains("href=\"/settings/profiles\""))
        assertTrue(get("/settings/profiles").body().contains("No profiles yet"))
        val blank = get("/settings/profiles?new=1").body()
        // Every option starts at "Leave as is".
        for (o in listOf("timing", "changes", "renews", "keepOrder", "strictness", "explicit", "sameAlbum", "studioOnly", "artists", "blocklist", "aiFilter", "copyCover", "ratings"))
            assertTrue(o, blank.contains("""<input type="radio" name="$o" value="" checked>"""))
        assertEquals(303, post("/settings/profiles", "name" to "Nightly", "timing" to "set", "every" to "1440", "at" to "03:30", "changes" to "mirror", "strictness" to "1", "explicit" to "-1", "explicitOnly" to "on", "blocklist" to "ON", "keepOrder" to "").statusCode())
        val p = profiles.single()
        assertEquals(SyncProfile(p.id, "Nightly", 1440, "03:30", changes = ProfileChanges.MIRROR, strictness = 1, explicit = -1, explicitOnly = true, blocklist = FilterMode.ON), p)
        val list = get("/settings/profiles").body()
        assertTrue(list, list.contains("Nightly") && list.contains("03:30") && list.contains("Can remove songs") && list.contains("and 1 more"))
        val edit = get("/settings/profiles?edit=${p.id}").body()
        assertEquals("set", ticked(edit, "timing")); assertEquals("mirror", ticked(edit, "changes")); assertEquals("1", ticked(edit, "strictness")); assertEquals("-1", ticked(edit, "explicit"))
        // On a phone the long parts are folded, each with how many of its options are set.
        assertTrue(edit, edit.contains("""aria-label="Matching rules"><label""") && edit.contains("<b>Matching rules</b><small>2 set</small>") && edit.contains("<b>Filters</b><small>1 set</small>") && edit.contains("<b>Only where the destination takes it</b></span>"))
        // Changed: no sync is touched by it.
        val before = env.store.data.jobs
        assertEquals(303, post("/settings/profiles", "id" to p.id, "name" to "Nights", "changes" to "add").statusCode())
        assertEquals(SyncProfile(p.id, "Nights", changes = ProfileChanges.ADD), profiles.single())
        assertEquals(before, env.store.data.jobs)
        post("/settings/profiles", "id" to p.id, "action" to "delete")
        assertTrue(profiles.isEmpty())
    }

    @Test fun whatCannotBeSavedComesBackAsItWasTyped() {
        save(SyncProfile("p1", "Mine", strictness = 1))
        val empty = post("/settings/profiles", "name" to "Nothing in it")
        assertEquals(400, empty.statusCode())
        assertTrue(empty.body().contains("Nothing in it") && empty.body().contains("at least one option"))
        val same = post("/settings/profiles", "name" to "mine", "copyCover" to "off")
        assertEquals(400, same.statusCode())
        assertTrue(same.body().contains("Another profile has this name")); assertEquals("off", ticked(same.body(), "copyCover"))
        assertEquals(1, profiles.size)
    }

    @Test fun aProfileFromASyncsOptions() {
        env.store.upsertJob(job("a", "Alpha").copy(mirrorRemovals = true, everyMinutes = 1440, at = "06:00"))
        val page = get("/settings/profiles?from=a").body()
        assertEquals("mirror", ticked(page, "changes")); assertEquals("set", ticked(page, "timing")); assertTrue(page.contains("value=\"06:00\""))
        // What a sync copies from and to is nowhere in it.
        assertFalse(page.contains("Alpha"))
    }

    @Test fun givenToTheTickedSyncsWithAWordOnWhatChangesFirst() {
        save(SyncProfile("p1", "Strict and mirrored", changes = ProfileChanges.MIRROR, strictness = 1))
        env.store.upsertJob(job("b", "Bravo").copy(mirrorRemovals = true))
        assertTrue(get("/?select=1").body().contains("""name="action" value="profile""""))
        val choose = post("/syncs/bulk", "action" to "profile", "job" to "a", "job" to "b").body()
        assertTrue(choose.contains("Strict and mirrored")); assertFalse(choose.contains("profile-apply"))
        val before = env.store.data.jobs
        val see = post("/syncs/bulk", "action" to "profile", "job" to "a", "job" to "b", "profile" to "p1").body()
        assertTrue(see, see.contains("2 syncs change") && see.contains("1 sync has it already") && see.contains("1 sync, after your yes below"))
        assertTrue("the button says how many", see.contains(">Apply to 2 syncs<") && post("/syncs/bulk", "action" to "profile", "job" to "a", "profile" to "p1").body().contains(">Apply<"))
        // Only the one that would begin to remove is named, and its box is not ticked.
        assertTrue(see.contains("1 sync would start to remove songs (Alpha)"))
        assertNull(ticked(see, "removals"))
        assertEquals("nothing is saved by looking", before, env.store.data.jobs)
        // Without the tick: the rest.
        val done = post("/syncs/bulk", "action" to "profile-apply", "job" to "a", "job" to "b", "profile" to "p1", "named" to field(see, "named")!!)
        assertEquals(303, done.statusCode())
        assertEquals(listOf(1, 1), env.store.data.jobs.map { it.policy.strictness })
        assertEquals(listOf(false, true), env.store.data.jobs.map { it.mirrorRemovals })
        // Nothing but the removals is left: refused without the tick, done with it.
        val again = post("/syncs/bulk", "action" to "profile-apply", "job" to "a", "profile" to "p1")
        assertEquals(200, again.statusCode()); assertTrue(again.body().contains("needs your tick"))
        assertFalse(env.store.job("a")!!.mirrorRemovals)
        // A yes to other names than those is no yes.
        assertEquals(200, post("/syncs/bulk", "action" to "profile-apply", "job" to "a", "profile" to "p1", "removals" to "on", "named" to "b;").statusCode())
        assertFalse(env.store.job("a")!!.mirrorRemovals)
        assertEquals(303, post("/syncs/bulk", "action" to "profile-apply", "job" to "a", "profile" to "p1", "removals" to "on", "named" to field(again.body(), "named")!!).statusCode())
        assertTrue(env.store.job("a")!!.mirrorRemovals)
        // A copy: the profile changed later leaves them.
        post("/settings/profiles", "id" to "p1", "name" to "Loose", "strictness" to "-1")
        assertEquals(1, env.store.job("a")!!.policy.strictness)
    }

    @Test fun aNewSyncStartsFromAProfile() {
        val form = "/syncs/new?src=csv&srcPlaylist=In&dst=csv&dstPlaylist=Out&name=Typed"
        assertFalse(get(form).body().contains("Start from a profile"))
        save(SyncProfile("p1", "Mirrored", everyMinutes = 1440, at = "05:15", changes = ProfileChanges.MIRROR, strictness = 1, copyCover = false, blocklist = FilterMode.OFF))
        val fresh = get(form).body()
        assertTrue(fresh.contains("Start from a profile")); assertEquals("0", ticked(fresh, "strictness"))
        val used = get("$form&changes=add&strictness=0&matching=1&profile=p1").body()
        assertTrue("what was typed stays", used.contains("value=\"Typed\""))
        assertEquals("1", ticked(used, "strictness")); assertEquals("OFF", ticked(used, "blocklist")); assertTrue(used.contains("value=\"05:15\""))
        // The removals wait for their own yes.
        assertEquals("add", ticked(used, "changes")); assertTrue(used.contains("This profile also removes songs"))
        val yes = get("$form&changes=add&strictness=1&matching=1&profileUsed=p1&profileYes=p1").body()
        assertEquals("mirror", ticked(yes, "changes"))
        assertEquals("add", ticked(get("$form&changes=mirror&strictness=1&matching=1&profileUsed=p1&profileNo=p1").body(), "changes"))
        // An option changed after the choice stays changed (a playlist chosen since, say, brings the form back).
        assertEquals("-1", ticked(get("$form&changes=add&strictness=-1&matching=1&profileUsed=p1").body(), "strictness"))
        // Saved as the form has it.
        assertEquals(303, post("/syncs", "src" to "csv", "srcPlaylist" to "In", "dst" to "csv", "dstPlaylist" to "Out", "name" to "From it", "changes" to "add", "strictness" to "1", "matching" to "1", "profileUsed" to "p1").statusCode())
        val made = env.store.data.jobs.single { it.name == "From it" }
        assertEquals(1, made.policy.strictness); assertFalse(made.mirrorRemovals)
    }
}
