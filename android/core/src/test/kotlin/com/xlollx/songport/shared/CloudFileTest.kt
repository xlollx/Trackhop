package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Groups that meet through a file in each writer's cloud, and through a folder with a public link. */
class CloudFileTest {
    private var now = 1_800_000_000_000L
    private val disk = Files.createTempDirectory("songport-cloud").toFile()

    /** What answers at an address instead of the file: a page, an older copy, an error. */
    private val instead = HashMap<String, () -> MockResponse>()
    private val asked = ArrayList<RecordedRequest>()
    private val dav = HashMap<String, ByteArray>()
    private var davPassword = ""
    private var davWrites = true
    /** Which of the three addresses this server knows. */
    private var davAt = "/public.php/dav/files/FolderToken1/"

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request
                val path = request.path!!.substringBefore('?')
                instead[path]?.let { return it() }
                if (path.startsWith("/f/")) {
                    val f = File(disk, path.removePrefix("/f/"))
                    return if (f.isFile) MockResponse().setBody(Buffer().write(f.readBytes())) else MockResponse().setResponseCode(404)
                }
                if (path.startsWith(davAt)) return folder(request, path.removePrefix(davAt))
                return MockResponse().setResponseCode(404)
            }
        }
        start()
    }

    private fun folder(r: RecordedRequest, name: String): MockResponse {
        if (r.getHeader("X-Requested-With") != "XMLHttpRequest") return MockResponse().setResponseCode(401)
        val user = if (davAt.contains("webdav")) "FolderToken1" else if (davAt.contains("remote")) "public" else "anonymous"
        if ((davPassword.isNotEmpty() || user == "FolderToken1") && r.getHeader("Authorization") != okhttp3.Credentials.basic(user, davPassword)) return MockResponse().setResponseCode(401)
        return when (r.method) {
            "PROPFIND" -> MockResponse().setResponseCode(207).setBody(
                """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""" + (listOf("") + dav.keys).joinToString("") { "<d:response><d:href>$davAt$it</d:href><d:propstat/></d:response>" } + "</d:multistatus>",
            )
            "GET" -> dav[name]?.let { MockResponse().setBody(Buffer().write(it)) } ?: MockResponse().setResponseCode(404)
            "PUT" -> if (davWrites) { dav[name] = r.body.readByteArray(); MockResponse().setResponseCode(201) } else MockResponse().setResponseCode(403)
            "DELETE" -> { dav.remove(name); MockResponse().setResponseCode(204) }
            else -> MockResponse().setResponseCode(405)
        }
    }

    private inner class Member(val name: String) {
        val env = ContractEnv()
        lateinit var groupId: String
        val group: SharedGroup get() = SharedGroups.group(env, groupId)!!
        val file = File(disk, name.lowercase())
        val link = server.url("/f/${name.lowercase()}").toString()
        val state: GroupState get() = SharedGroups.load(env, groupId)
        val cloud: CloudState get() = CloudFileTransport.load(env, groupId)
        val songs: Set<String> get() = GroupLog(groupId, group.creator).live(state.events).mapTo(HashSet()) { it.title.removePrefix("Song ") }
        val local = PlaylistRef("mtidal", name.lowercase(), name)
        fun refresh() = SharedGroups.refresh(env, group)
        fun add(vararg n: Int) = SharedGroups.add(env, group, n.map { song(it) })
        fun join(invite: Invite) { groupId = SharedGroups.join(env, invite, "", "", name, "Spotify", local).first.id }
    }

    private fun song(n: Int) = Track("t$n", "Song $n", listOf("Artist $n"), "Album", 200_000L, isrc = "QZABC26" + "$n".padStart(5, '0'))

    private val ana = Member("Ana")
    private val ben = Member("Ben")
    private val cleo = Member("Cleo")

    @Before fun setUp() { SigCache.clear(); SharedGroups.clock = { now++ }; CloudNet.testing = true }

    @After fun tearDown() {
        CloudNet.testing = false
        SharedGroups.clock = { System.currentTimeMillis() }
        Providers.testDoubles = emptyList()
        Features.build = false
        server.shutdown()
        disk.deleteRecursively()
    }

    private fun create(m: Member): Invite {
        CloudFiles.prepare(m.file.path)
        assertEquals(CloudFiles.Link.OK, CloudFiles.check(m.file.path, m.link))
        m.groupId = SharedGroups.create(m.env, "Road trip", m.link, "", m.name, "TIDAL", m.local, transport = Invite.CLOUD, cloudFile = m.file.path).id
        return invite(m)
    }

    private fun invite(m: Member) = Invite.parse(SharedTransports.invite(m.env, m.group).link())!!

    @Test fun onePersonSharesAndAnotherFollowsByTheLinkAlone() {
        val invite = create(ana)
        ana.add(1, 2)
        ben.join(invite)
        assertEquals(setOf("1", "2"), ben.songs)
        ana.add(3)
        ben.refresh()
        assertEquals(setOf("1", "2", "3"), ben.songs)
        SharedGroups.remove(ana.env, ana.group, listOf(song(1)))
        ben.refresh()
        assertEquals(setOf("2", "3"), ben.songs)
        // Who follows writes nowhere, and nothing they do reaches the server but the reading.
        assertTrue(asked.all { it.method == "GET" })
        assertEquals(1, disk.list()!!.size)
    }

    @Test fun aPlaylistToFollowEndsWithoutLeavingItsSongsInTheCloud() {
        CloudFiles.prepare(ana.file.path)
        ana.groupId = PlaylistFollow.open(ana.env, ana.local, "TIDAL", "", Invite.CLOUD, ana.link, cloudFile = ana.file.path).id
        ana.add(1, 2)
        val invite = Invite.parse(Invite.BASE + PlaylistFollow.invitation(ana.env, ana.group))!!
        assertTrue(invite.follow && invite.transport == Invite.CLOUD)
        ben.join(invite)
        assertEquals(setOf("1", "2"), ben.songs)
        assertTrue(asked.all { it.method == "GET" })
        SharedGroups.leave(ana.env, ana.group)
        ben.refresh()
        assertEquals("the copy stays", setOf("1", "2"), ben.songs)
        assertTrue(SharedGroups.members(ben.group, SharedGroups.load(ben.env, ben.groupId)).single { it.creator }.left)
        cleo.join(invite)
        assertEquals("nothing for who comes later", emptySet<String>(), cleo.songs)
    }

    @Test fun theFileSaysNothingToWhoHasNoInvite() {
        create(ana)
        ana.add(1)
        val text = ana.file.readText()
        listOf("Road trip", "Ana", "Song", "Artist", ana.group.creator, "/f/ana").forEach { assertFalse(it, it in text) }
    }

    @Test fun anUnchangedPlaylistDoesNotRewriteTheFile() {
        create(ana)
        ana.add(1)
        val before = ana.file.readText()
        ana.refresh(); ana.refresh()
        assertEquals(before, ana.file.readText())
        // Emptied by somebody: written again.
        ana.file.writeText("")
        ana.refresh()
        assertNotNull(CloudBundle.parse(ana.file.readBytes())!!.groups[ana.groupId])
    }

    @Test fun aSecondCuratorWithAFileOfTheirOwnIsFoundFromOneLink() {
        val invite = create(ana)
        ana.add(1)
        ben.join(invite)
        cleo.join(invite)
        // Ben makes a file and gives Ana its link once.
        CloudFiles.prepare(ben.file.path)
        SharedGroups.setCloudFile(ben.env, ben.group, ben.file.path, ben.link)
        assertTrue(SharedGroups.addCloudLink(ana.env, ana.group, ben.link))
        val member = SharedGroups.members(ana.group, ana.state).single { it.name == "Ben" }
        SharedGroups.setCurator(ana.env, ana.group, member.id, true)
        ben.refresh()
        ben.add(2)
        // Cleo holds Ana's link only.
        cleo.refresh()
        assertEquals(setOf("1", "2"), cleo.songs)
        ana.refresh()
        assertEquals(setOf("1", "2"), ana.songs)
        // Ben's invite leads to everybody too.
        val dan = Member("Dan").apply { join(invite(ben)) }
        assertEquals(setOf("1", "2"), dan.songs)
        // Ana's file gone: the group goes on through Ben's.
        ana.file.delete()
        ben.add(3)
        cleo.refresh()
        assertEquals(setOf("1", "2", "3"), cleo.songs)
        assertEquals(CloudState.GONE, cleo.cloud.trouble[ana.link])
    }

    @Test fun anOlderCopyIsLeftOut() {
        val invite = create(ana)
        ana.add(1)
        val old = ana.file.readBytes()
        ana.add(2)
        ben.join(invite)
        instead["/f/ana"] = { MockResponse().setBody(Buffer().write(old)) }
        ben.refresh()
        assertEquals(setOf("1", "2"), ben.songs)
        assertEquals(CloudState.OLD, ben.cloud.trouble[ana.link])
        instead.clear()
        ben.refresh()
        assertTrue(ben.cloud.trouble.isEmpty())
    }

    @Test fun anOlderCopyIsSaidAfterADay() {
        val invite = create(ana)
        ana.add(1)
        val old = ana.file.readBytes()
        ana.add(2)
        ben.join(invite)
        instead["/f/ana"] = { MockResponse().setBody(Buffer().write(old)) }
        ben.refresh()
        assertEquals("", CloudFileTransport.troubled(ben.env, ben.groupId))
        now += 25 * 60 * 60 * 1000L
        ben.refresh()
        assertEquals(CloudLinks.service(ana.link), CloudFileTransport.troubled(ben.env, ben.groupId))
        instead.clear()
        ben.refresh()
        assertEquals("", CloudFileTransport.troubled(ben.env, ben.groupId))
    }

    /** Ben, who follows, with a file of his own that Ana was given the link of; a curator when [curator]. */
    private fun withFile(m: Member, invite: Invite, curator: Boolean) {
        m.join(invite)
        CloudFiles.prepare(m.file.path)
        SharedGroups.setCloudFile(m.env, m.group, m.file.path, m.link)
        assertTrue(SharedGroups.addCloudLink(ana.env, ana.group, m.link))
        if (curator) { SharedGroups.setCurator(ana.env, ana.group, m.group.me, true); m.refresh() }
    }

    private fun stateFile(m: Member) = File(File(File(m.env.dataDir, "shared"), "cloud"), "${m.groupId}.json")

    @Test fun aStateThatCannotBeReadIsKeptAsideAndFoundAgain() {
        val invite = create(ana)
        ana.add(1)
        withFile(ben, invite, curator = true)
        ana.refresh()
        for (m in listOf(ana, ben)) {
            stateFile(m).writeText("""{"links":{"""")
            assertEquals("", m.cloud.own)
            val aside = stateFile(m).parentFile.listFiles { f -> ".damaged-" in f.name }!!
            assertEquals("""{"links":{"""", aside.single().readText())
            assertNotNull(SharedGroups.unreadable[m.groupId])
            assertTrue(m.env.logs.any { "could not be read" in it })
            SharedGroups.unreadable.remove(m.groupId)
        }
        // Ben's own link is his, never the address the group came with; and each still leads to the other.
        ben.add(2)
        assertEquals(ben.link, ben.cloud.own)
        assertEquals(ben.link, ben.cloud.links[ben.group.me]!!.url)
        ana.refresh()
        assertEquals(ana.link, ana.cloud.own)
        assertEquals(setOf("1", "2"), ana.songs)
        cleo.join(invite)
        assertEquals(setOf("1", "2"), cleo.songs)
        // Nothing left that says it: not guessed, and the user makes the file again.
        stateFile(ben).writeText("no"); ben.cloud
        ben.file.delete(); ana.file.delete()
        instead["/f/ana"] = { MockResponse().setResponseCode(503) }
        try { ben.add(3); fail() } catch (e: ProviderException) { assertTrue(e.message, e.message!!.startsWith("shared_error_cloud_")) }
        assertFalse("not Ana's address as Ben's", ben.cloud.own == ana.link)
    }

    @Test fun whoHoldsTheOldLinkFindsTheNewFile() {
        val invite = create(ana)
        ana.add(1)
        ben.join(invite)
        val other = Member("Elsewhere")
        CloudFiles.prepare(other.file.path)
        SharedGroups.setCloudFile(ana.env, ana.group, other.file.path, other.link)
        ana.add(2)
        ben.refresh()
        assertEquals(setOf("1", "2"), ben.songs)
        cleo.join(invite)
        assertEquals("the old invite too", setOf("1", "2"), cleo.songs)
        // The old file is not one that has stopped: nothing to say of it, also once it is gone.
        now += 48 * 60 * 60 * 1000L
        ben.refresh(); now += 48 * 60 * 60 * 1000L; ben.refresh()
        assertEquals("", CloudFileTransport.troubled(ben.env, ben.groupId))
        ana.file.delete()
        ana.add(3)
        assertFalse("not made again", ana.file.exists())
        ben.refresh()
        assertEquals(setOf("1", "2", "3"), ben.songs)
        assertEquals("", CloudFileTransport.troubled(ben.env, ben.groupId))
    }

    @Test fun membersWhoAreNoCuratorsTakeLittleRoom() {
        val invite = create(ana)
        ana.add(1)
        withFile(ben, invite, curator = true)
        withFile(cleo, invite, curator = true)
        ana.refresh()
        // Cleo is no curator any more, and her file names many others, all of them later than anybody's.
        SharedGroups.setCurator(ana.env, ana.group, cleo.group.me, false)
        val many = (1..30).associate { n -> Identity.create().let { it.id to CloudLink(it.id, server.url("/f/none$n").toString(), now + 1_000_000 + n).signed(ana.groupId, it) } }
        CloudFileTransport.save(cleo.env, cleo.groupId, cleo.cloud.copy(links = many + cleo.cloud.links, wrote = ""))
        val key = SharedGroups.identity(cleo.env, cleo.group)
        CloudFileTransport(cleo.env, cleo.group, cleo.group.folder, SharedTransports.groupKey(cleo.env, cleo.group)!!, key, cleo.file.path)
            .publish(key.id, MemberFile(card = MemberCard(cleo.groupId, key.id, "Cleo", "", now).signed(key), roster = cleo.state.roster, events = cleo.state.events), 0)
        val dan = Member("Dan").apply { join(invite) }
        asked.clear()
        dan.refresh(); ana.refresh()
        assertTrue(asked.joinToString { it.path!! }, asked.none { "/f/none" in it.path!! })
        for (m in listOf(ana, dan)) assertTrue(m.cloud.links.keys.containsAll(listOf(ben.group.me)) && m.cloud.links.keys.none { it in many })
        ben.add(2)
        dan.refresh()
        assertEquals(setOf("1", "2"), dan.songs)
        // Named by a curator's file, a few at most.
        CloudFileTransport.save(ana.env, ana.groupId, ana.cloud.copy(links = ana.cloud.links + many, wrote = ""))
        asked.clear()
        ana.refresh(); dan.refresh()
        assertTrue(asked.count { "/f/none" in it.path!! } <= 2 * CloudFileTransport.MAX_OTHERS)
        assertTrue(ben.group.me in dan.cloud.links && ben.group.me in ana.cloud.links)
    }

    @Test fun aFileBegunAgainOnAServerHasItsLinkTried() {
        ana.env.onServer = true
        val invite = create(ana)
        ana.add(1)
        ben.join(invite)
        ana.file.delete()
        instead["/f/ana"] = { MockResponse().setResponseCode(404) }
        try { ana.add(2); fail() } catch (e: ProviderException) { assertEquals("shared_error_cloud_own(Road trip)", e.message) }
        try { ana.refresh(); fail() } catch (e: ProviderException) { assertEquals("shared_error_cloud_own(Road trip)", e.message) }
        // The cloud's program caught up, or the file kept its link after all.
        instead.clear()
        ana.refresh()
        assertEquals(0L, ana.cloud.begun)
        ben.refresh()
        assertEquals(setOf("1", "2"), ben.songs)
    }

    @Test fun aDeviceRestoredFromAnOldBackupIsStillHeard() {
        val invite = create(ana)
        val then = ana.cloud
        repeat(5) { ana.add(10 + it) }
        ben.join(invite)
        CloudFileTransport.save(ana.env, ana.groupId, then)
        now += 60_000
        ana.add(30)
        ben.refresh()
        assertTrue("30" in ben.songs)
    }

    @Test fun whoHoldsTheKeyCannotSpeakForAnother() {
        val invite = create(ana)
        ana.add(1)
        ben.join(invite)
        // Ben, a follower, puts songs of his in a file under his own name, and offers it in place of Ana's.
        CloudFiles.prepare(ben.file.path)
        SharedGroups.setCloudFile(ben.env, ben.group, ben.file.path, ben.link)
        runCatching { ben.add(66) }
        instead["/f/ana"] = { MockResponse().setBody(Buffer().write(ben.file.readBytes())) }
        cleo.join(invite)
        assertFalse("66" in cleo.songs)
        // An entry changed on its way does not open; one signed by another key is not taken.
        val key = NtfyKey.of(invite.key)!!
        val aad = canon("trackhop-cloud-1", ana.groupId)
        val real = CloudBundle.parse(ana.file.readBytes())!!.groups[ana.groupId]!!
        val entry = CloudBundle.codec.decodeFromString(CloudEntry.serializer(), NtfyWire.gunzip(key.open(B64.decode(real)!!, aad)!!, 1 shl 20)!!.toString(Charsets.UTF_8))
        assertTrue(entry.good(ana.groupId))
        assertFalse(entry.copy(seq = entry.seq + 100).good(ana.groupId))
        assertFalse(entry.good("0000000000000000"))
    }

    @Test fun aLinkThatIsNotOpenIsSaidBeforeTheGroupIsMade() {
        CloudFiles.prepare(ana.file.path)
        instead["/f/ana"] = { MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Sign in</html>") }
        assertEquals(CloudFiles.Link.NOT_OPEN, CloudFiles.check(ana.file.path, ana.link))
        instead["/f/ana"] = { MockResponse().setResponseCode(403) }
        assertEquals(CloudFiles.Link.NOT_OPEN, CloudFiles.check(ana.file.path, ana.link))
        instead["/f/ana"] = { MockResponse().setResponseCode(503) }
        assertEquals(CloudFiles.Link.UNREACHABLE, CloudFiles.check(ana.file.path, ana.link))
        instead.clear()
        CloudFiles.prepare(ben.file.path)
        assertEquals(CloudFiles.Link.OTHER_FILE, CloudFiles.check(ana.file.path, ben.link))
        assertEquals(CloudFiles.Link.INVALID, CloudFiles.check(ana.file.path, "http://files.example.org/a"))
        // A file of the user's own, chosen by mistake, is not written over.
        val photo = File(disk, "photo").apply { writeText("a picture") }
        try { CloudFiles.prepare(photo.path); fail() } catch (e: java.io.IOException) { assertEquals("a picture", photo.readText()) }
        // Too large to be read, it is still somebody's.
        java.io.RandomAccessFile(photo, "rw").use { it.setLength(CloudBundle.MAX_BYTES + 1L) }
        try { CloudFiles.prepare(photo.path); fail() } catch (e: java.io.IOException) { assertEquals(CloudBundle.MAX_BYTES + 1L, photo.length()) }
        // Put later in the place of the file Trackhop wrote: left alone too. A write of Trackhop's cut short is not that.
        val mine = File(disk, "place")
        CloudFiles.prepare(mine.path)
        mine.writeText("my shopping list")
        try { CloudFiles.update(mine.path, "g", "x"); fail() } catch (e: java.io.IOException) { assertEquals("my shopping list", mine.readText()) }
        mine.writeText(CloudBundle.HEAD.take(9))
        CloudFiles.update(mine.path, "g", "x")
        assertEquals(mapOf("g" to "x"), CloudBundle.parse(mine.readBytes())!!.groups)
    }

    @Test fun redirectsAreFollowedAndCheckedOneByOne() {
        val invite = create(ana)
        ana.add(1)
        instead["/f/ana"] = { MockResponse().setResponseCode(302).setHeader("Location", "/f/real") }
        val real = ana.file.readBytes()
        instead["/f/real"] = { MockResponse().setBody(Buffer().write(real)) }
        ben.join(invite)
        assertEquals(setOf("1"), ben.songs)
        for (to in listOf("http://192.168.1.10/f", "https://192.168.1.10/f", "https://printer.local/f", "http://files.example.org/f", "https://user:pw@files.example.org/f")) {
            instead["/f/ana"] = { MockResponse().setResponseCode(302).setHeader("Location", to) }
            try { CloudNet().get(ana.link.toHttpUrl(), 1000); fail(to) } catch (e: CloudNet.Refused) { }
        }
        instead["/f/ana"] = { MockResponse().setResponseCode(302).setHeader("Location", "/f/ana") }
        try { CloudNet().get(ana.link.toHttpUrl(), 1000); fail() } catch (e: java.io.IOException) { }
        instead["/f/ana"] = { MockResponse().setBody("x".repeat(2000)) }
        try { CloudNet().get(ana.link.toHttpUrl(), 1000); fail() } catch (e: java.io.IOException) { }
        // Who only reads and finds nothing is told whose link does not answer.
        try { ben.refresh(); fail() } catch (e: ProviderException) { }
    }

    @Test fun addressesAnInviteMayNotCarry() {
        CloudNet.testing = false
        listOf(
            "http://files.example.org/a", "https://localhost/a", "https://127.0.0.1/a", "https://10.0.0.1/a", "https://[::1]/a", "https://nas.local/a",
            "https://user:pw@files.example.org/a", "file:///etc/hosts", "ftp://files.example.org/a", "", "https://files.example.org/" + "a".repeat(700),
        ).forEach { assertFalse(it, CloudLinks.valid(it)) }
        assertTrue(CloudLinks.valid("https://files.example.org/a?b=c"))
        val link = Invite("0123456789abcdef", "Road trip", Identity.create().id, transport = Invite.CLOUD, server = "https://10.0.0.1/a", key = SharedTransports.newGroupKey()).link()
        assertNull(Invite.parse(link))
        assertNotNull(Invite.parse(link.replace("10.0.0.1", "files.example.org")))
    }

    @Test fun aKnownCloudsPageAddressBecomesTheFiles() {
        fun direct(l: String) = CloudLinks.direct(l).toString()
        val id = "INVENTEDinvented_-0123456789"
        assertEquals("https://drive.google.com/uc?export=download&id=$id", direct("https://drive.google.com/file/d/$id/view?usp=sharing"))
        assertEquals("https://drive.google.com/uc?export=download&id=$id", direct("https://drive.google.com/open?id=$id"))
        assertEquals("https://drive.google.com/uc?export=download&id=$id&resourcekey=0-abc", direct("https://drive.google.com/file/d/$id/view?usp=drive_link&resourcekey=0-abc"))
        assertEquals("https://www.dropbox.com/scl/fi/invented/a.trackhop?rlkey=inv&st=x&dl=1", direct("https://www.dropbox.com/scl/fi/invented/a.trackhop?rlkey=inv&st=x&dl=0"))
        assertEquals("https://www.dropbox.com/s/invented/a.trackhop?dl=1", direct("https://www.dropbox.com/s/invented/a.trackhop?raw=1"))
        assertEquals("https://cloud.example.org/s/AbCdEf123/download", direct("https://cloud.example.org/s/AbCdEf123"))
        assertEquals("https://cloud.example.org/nc/s/AbCdEf123/download", direct("https://cloud.example.org/nc/index.php/s/AbCdEf123/"))
        assertEquals("https://files.example.org/s/a/b.trackhop", direct("https://files.example.org/s/a/b.trackhop"))
        assertEquals("Google Drive", CloudLinks.service("https://drive.google.com/open?id=$id"))
        assertEquals("cloud.example.org", CloudLinks.service("https://cloud.example.org/s/AbCdEf123"))
        // Not a look-alike's.
        assertEquals("dropbox.com.example.org", CloudLinks.service("https://dropbox.com.example.org/s/x"))
    }

    // ---------------------------------------------------------------- the folder by its link

    private fun folderInvite(password: String = ""): Invite {
        val link = server.url("/s/FolderToken1").toString()
        assertNull(DavFolder.trouble(link, password))
        ana.groupId = SharedGroups.create(ana.env, "Road trip", link, "", "Ana", "TIDAL", ana.local, transport = Invite.DAV, linkPassword = password).id
        return invite(ana)
    }

    @Test fun everybodyWritesInAFolderWithOneLink() {
        for ((at, password) in listOf("/public.php/dav/files/FolderToken1/" to "", "/remote.php/dav/public-files/FolderToken1/" to "ice cream & 1", "/public.php/webdav/" to "")) {
            davAt = at; davPassword = password; dav.clear()
            val invite = folderInvite(password)
            ana.add(1)
            val ben = Member("Ben").apply { join(invite) }
            assertEquals(setOf("1"), ben.songs)
            ana.refresh()
            SharedGroups.setCurator(ana.env, ana.group, SharedGroups.members(ana.group, ana.state).single { it.name == "Ben" }.id, true)
            ben.refresh()
            ben.add(2)
            ana.refresh()
            assertEquals(at, setOf("1", "2"), ana.songs)
            assertEquals(2, dav.size)
            // The cloud reads nothing.
            dav.values.forEach { b -> assertFalse("Road trip" in b.toString(Charsets.UTF_8)); assertFalse("events" in b.toString(Charsets.UTF_8)) }
        }
    }

    @Test fun aFolderThatCannotBeWrittenIsSaidBeforeTheGroupIsMade() {
        val link = server.url("/s/FolderToken1").toString()
        davWrites = false
        assertTrue(DavFolder.trouble(link, "") is DavFolder.Closed)
        davWrites = true; davPassword = "x"
        assertTrue(DavFolder.trouble(link, "") is DavFolder.Closed)
        assertTrue(DavFolder.trouble("https://files.example.org/folder", "") is DavFolder.Closed)
    }

    @Test fun onlyTheFolderOwnFilesAreListed() {
        val at = "https://cloud.example.org/public.php/dav/files/T0ken/".toHttpUrl()
        val xml = listOf("", "trackhop-a.json", "sub/deep.json", "../other/x.json", "https://evil.example.org/public.php/dav/files/T0ken/y.json").joinToString("") {
            "<D:href>" + (if (it.startsWith("https")) it else "/public.php/dav/files/T0ken/$it") + "</D:href>"
        }
        assertTrue("trackhop-a.json" in DavFolder.names(xml, at))
        assertFalse("deep.json" in DavFolder.names(xml, at))
    }

    // ---------------------------------------------------------------- collections, and versions

    @Test fun aCollectionKeepsAllItsPlaylistsInOneFile() = runBlocking {
        Features.build = true
        val tidal = MemoryService("mtidal").apply { catalogue += (1..5).map { song(it) }; lists["One"] = mutableListOf(song(1)); lists["Two"] = mutableListOf(song(2), song(3)) }
        val other = MemoryService("mspot").apply { catalogue += (1..5).map { song(it) } }
        Providers.testDoubles = listOf(tidal, other)
        CloudFiles.prepare(ana.file.path)
        val (c, made) = Collections.create(
            ana.env, "Summer", "Ana", "mtidal", listOf(Playlist("One", "One", 1), Playlist("Two", "Two", 2)),
            ana.link, "", Invite.CLOUD, cloudFile = ana.file.path,
        )
        assertTrue(made.failed.toString(), made.complete)
        Collections.groups(ana.env, c).forEach { g -> SharedGroups.add(ana.env, g, listOf(song(if (g.name == "One") 1 else 2))) }
        assertEquals(3, CloudBundle.parse(ana.file.readBytes())!!.groups.size)
        val mine = Collections.join(ben.env, Invite.parse(Collections.invite(ana.env, c).link())!!, "", "", "Ben")
        assertEquals(setOf("One", "Two"), Collections.entries(ben.env, mine).mapTo(HashSet()) { it.name })
        val taken = Collections.choose(ben.env, mine.id, "all", listOf("mspot"), true, emptySet())
        assertTrue(taken.failed.toString(), taken.complete)
        val one = Collections.groups(ben.env, mine).single { it.name == "One" }
        assertEquals(listOf("Song 1"), GroupLog(one.id, one.creator).live(SharedGroups.load(ben.env, one.id).events).map { it.title })
    }

    @Test fun theOtherWaysInvitesReadAsBefore() {
        val id = Identity.create().id
        val folder = Invite("0123456789abcdef", "Road trip", id, "Music")
        assertEquals(folder, Invite.parse(folder.link()))
        val ntfy = Invite("0123456789abcdef", "Road trip", id, transport = Invite.NTFY, server = "https://ntfy.sh", key = SharedTransports.newGroupKey())
        assertEquals(ntfy, Invite.parse(ntfy.link()))
        val withPassword = Invite("0123456789abcdef", "Road trip", id, transport = Invite.DAV, server = "https://cloud.example.org/s/AbCdEf123", key = SharedTransports.newGroupKey(), password = "a&b=c d")
        assertEquals(withPassword, Invite.parse(withPassword.link()))
        // Not a folder's public link.
        assertNull(Invite.parse(withPassword.link().replace("AbCdEf123", "a%2Fb")))
    }
}
