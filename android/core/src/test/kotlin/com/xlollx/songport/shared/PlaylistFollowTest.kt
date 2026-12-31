package com.xlollx.songport.shared

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.LinkTwins
import com.xlollx.songport.sync.ServerLocks
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * A playlist others follow from a link (#268): Ana lets whoever has it follow hers, Ben follows without
 * a name, Cleo with one, each with their own Trackhop, over a fake ntfy server and a fake Trackhop server.
 */
class PlaylistFollowTest {
    private var now = 1_800_000_000_000L
    private val ntfy = FakeNtfy({ now })
    private val channel = MockWebServer().apply { dispatcher = ntfy; start() }
    private val address = channel.url("/").toString()
    // Built at run time: nothing shaped like a real secret in the sources.
    private val apiToken = "th_" + "a".repeat(32)
    private val mailboxes = FakeMailboxServer(apiToken)
    private val box = MockWebServer().apply { dispatcher = mailboxes; start() }
    private val boxAddress = box.url("/").toString().trimEnd('/')

    private class Member(val name: String) {
        val env = ContractEnv()
        lateinit var groupId: String
        val group: SharedGroup get() = SharedGroups.group(env, groupId)!!
        fun refresh() = SharedGroups.refresh(env, group)
        val songs: List<String> get() = GroupLog(groupId, group.creator).live(SharedGroups.load(env, groupId).events).map { it.title.removePrefix("Song ") }.sorted()
        val seen: List<String> get() = SharedGroups.members(group, SharedGroups.load(env, groupId)).map { it.name }.sorted()
        val local = PlaylistRef("mtidal", "list-$name", "Road trip")
    }

    private fun song(n: String) = Track("t$n", "Song $n", listOf("Band"), "Album", 200_000, isrc = "QZABC26" + n.padStart(5, '0'))
    private fun Member.add(vararg n: String) = SharedGroups.add(env, group, n.map { song(it) })
    private fun Member.remove(vararg n: String) = SharedGroups.remove(env, group, n.map { song(it) })

    private val ana = Member("Ana")
    private val ben = Member("Ben")
    private val cleo = Member("Cleo")

    @Before fun setUp() { SigCache.clear(); SharedGroups.clock = { now } }

    @After fun tearDown() {
        SharedGroups.clock = { System.currentTimeMillis() }
        channel.shutdown(); box.shutdown()
    }

    /** Ana's playlist, followed from the universal link she sends in a message. */
    private fun share(transport: String, vararg songs: String): String {
        if (transport == Invite.SERVER) ServerLocks.save(ana.env, ServerLocks.Config(boxAddress, apiToken))
        val g = PlaylistFollow.open(ana.env, ana.local, "TIDAL", "", transport, if (transport == Invite.SERVER) boxAddress else address)
        ana.groupId = g.id
        ana.add(*songs)
        val link = UniversalLink.buildParts("Road trip", songs.map { song(it) }, twins = listOf(LinkTwins.Twin("deezer", "1234567890")), follow = PlaylistFollow.invitation(ana.env, g)).single().url
        return "Road trip: $link have a listen"
    }

    private fun follow(m: Member, message: String, name: String = ""): Boolean {
        val (g, found) = SharedGroups.join(m.env, Invite.parse(message)!!, "", "", name, "Spotify", m.local)
        m.groupId = g.id
        return found
    }

    @Test fun whoFollowsGetsThePlaylistAndSendsNothing() {
        val message = share(Invite.NTFY, "1", "2", "3")
        val before = ntfy.published
        assertTrue(follow(ben, message))
        assertEquals(listOf("1", "2", "3"), ben.songs)
        assertEquals(SharedGroups.Role.FOLLOWER, SharedGroups.role(ben.group, SharedGroups.load(ben.env, ben.groupId)))
        ana.add("4"); ana.remove("1")
        now += 3_600_000
        ben.refresh(); ben.refresh()
        assertEquals(listOf("2", "3", "4"), ben.songs)
        // A song Ben adds to his copy, and his leaving, are nobody's business.
        ben.add("9")
        SharedGroups.leave(ben.env, ben.group)
        assertEquals("only what Ana wrote", before + 2, ntfy.published)
        ana.refresh()
        assertEquals(listOf("2", "3", "4"), ana.songs)
        assertEquals(1, SharedGroups.load(ana.env, ana.groupId).members.size)
    }

    @Test fun whatCameAndWhatLeftNamesNobody() {
        follow(ben, share(Invite.NTFY, "1", "2", "3"))
        now += 3_600_000; ana.add("4", "5")
        now += 3_600_000; ana.remove("4")
        ben.refresh()
        fun said(m: Member) = SharedGroups.changes(SharedGroups.load(m.env, m.groupId)).map { c -> Triple(c.first, c.came.map { it.title }, c.went.map { it.title }) }
        val all = said(ben)
        assertEquals("the newest first", Triple(0, emptyList<String>(), listOf("Song 4")), all.first())
        assertTrue("Song 5" in all[1].second)
        assertEquals("the first copy is one line", Triple(3, emptyList<String>(), emptyList<String>()), all.last())
        assertEquals("who shares it reads the same", all, said(ana))
        // A sync that writes in blocks, some seconds apart, is still one change; in the order the songs were given.
        now += 3_600_000; ana.add("7", "6"); now += 20_000; ana.add("8")
        assertEquals(Triple(0, listOf("Song 7", "Song 6", "Song 8"), emptyList<String>()), said(ana).first())
        assertEquals(all, said(ana).drop(1))
    }

    @Test fun aNameIsSaidOnceAndOnlyToWhoShares() {
        val message = share(Invite.NTFY, "1")
        val before = ntfy.published
        follow(cleo, message, "Cleo")
        assertEquals("one small message", before + 1, ntfy.published)
        now += 7 * 3_600_000L
        cleo.refresh(); cleo.refresh()
        assertEquals("never the snapshot a member sends on a quiet channel", before + 1, ntfy.published)
        ana.refresh()
        assertEquals(listOf("", "Cleo"), ana.seen)
        // Ana's file, sent again, does not carry Cleo's name on, and Ben keeps none even where he could still read it.
        now += 6 * 3_600_000L
        ana.refresh()
        assertTrue(follow(ben, message))
        assertEquals(listOf("1"), ben.songs)
        assertFalse("Cleo" in ben.seen)
        assertFalse("Cleo" in File(ben.env.dataDir, "shared/${ben.groupId}.json").readText())
        SharedGroups.leave(cleo.env, cleo.group)
        ana.refresh()
        assertTrue(SharedGroups.members(ana.group, SharedGroups.load(ana.env, ana.groupId)).first { it.name == "Cleo" }.left)
    }

    /** What anybody with the link can read on the channel, or in the mailbox, with their own software. */
    @Test fun whoHoldsTheLinkCannotReadTheNamesNorTheServices() {
        for (way in listOf(Invite.NTFY, Invite.SERVER)) {
            val ana = Member("Ana"); val cleo = Member("Cleo"); val mallory = Member("Mallory")
            if (way == Invite.SERVER) ServerLocks.save(ana.env, ServerLocks.Config(boxAddress, apiToken))
            val g = PlaylistFollow.open(ana.env, ana.local, "TIDAL", "", way, if (way == Invite.SERVER) boxAddress else address)
            ana.groupId = g.id; ana.add("1")
            val message = PlaylistFollow.invitation(ana.env, g).let { Invite.BASE + it }
            follow(cleo, message, "Cleo")
            follow(mallory, message)
            val invite = Invite.parse(message)!!
            val spy = if (way == Invite.NTFY) NtfyTransport(ContractEnv(), g.id, address, invite.key) else ServerGroupTransport(ContractEnv(), g.id, boxAddress, invite.key)
            val read = spy.readAll().joinToString("\n") { MemberFile.write(it) }
            assertTrue("the songs are read", "Song 1" in read)
            for (word in listOf("Cleo", "Spotify", "TIDAL")) assertFalse("$way: $word", word in read)
            ana.refresh()
            assertEquals("$way: whoever shares it reads it", listOf("", "Cleo"), ana.seen)
            // On the device of another follower: nothing of who else follows.
            val cards = SharedGroups.load(cleo.env, g.id).members.map { it.member } - SharedGroups.load(ana.env, g.id).roster!!.curators
            mallory.refresh()
            val kept = File(mallory.env.dataDir, "shared").walk().filter { it.isFile }.joinToString("\n") { it.readText() }
            for (c in cards) assertFalse("$way: the card of another follower is kept", c in kept)
        }
    }

    /** A mailbox full of names, or one of a server from before them: the songs come all the same, and the name when it can. */
    @Test fun aNameThatCannotBeSaidHoldsUpNothing() {
        val message = share(Invite.SERVER, "1")
        mailboxes.full = true
        follow(cleo, message, "Cleo")
        assertEquals(listOf("1"), cleo.songs)
        mailboxes.full = false
        cleo.refresh(); ana.refresh()
        assertEquals(listOf("", "Cleo"), ana.seen)
    }

    /** Somebody else's sealed name on one's own card says nothing. */
    @Test fun aNameCannotBeTakenForOnesOwn() {
        follow(cleo, share(Invite.NTFY, "1"), "Cleo")
        val key = SharedTransports.groupKey(cleo.env, cleo.group)!!
        val hers = NtfyTransport(ContractEnv(), cleo.groupId, address, key).readAll().map { it.card }.first { it.member == cleo.group.me }
        val other = Identity.create()
        NtfyTransport(ContractEnv(), cleo.groupId, address, key).introduce(hers.copy(member = other.id).signed(other))
        ana.refresh()
        assertEquals(listOf("", "", "Cleo"), ana.seen)
    }

    @Test fun whoHoldsTheKeyCannotWriteToThePlaylist() {
        val message = share(Invite.NTFY, "1", "2")
        follow(ben, message)
        // Ben bends his own Trackhop: songs and a curators' list of his, put on the channel by hand.
        val me = Identity.of(ben.env.tokens.get(SharedGroups.tokenKey(ben.groupId))!!.accessToken)!!
        val forged = SharedEvent.of(SharedEvent.REMOVE, song("1"), me.id, 1, now + 1).signed(ben.groupId, me)
        val roster = Roster(ben.groupId, 9, now, listOf(Grant(me.id))).signed(me)
        val card = MemberCard(ben.groupId, me.id, "Ana", "TIDAL", now).signed(me)
        NtfyTransport(ben.env, ben.groupId, address, SharedTransports.groupKey(ben.env, ben.group)!!).publish(me.id, MemberFile(card = card, roster = roster, events = listOf(forged)), 0)
        ana.refresh()
        assertEquals(listOf("1", "2"), ana.songs)
        follow(cleo, message)
        assertEquals(listOf("1", "2"), cleo.songs)
        assertEquals("a name made up by another follower is not kept", listOf(""), cleo.seen.distinct())
        assertTrue("nobody is made a curator", runCatching { SharedGroups.setCurator(ana.env, ana.group, me.id, true) }.isFailure)
    }

    @Test fun onAnOwnServerTheLinkStopsWithTheSharing() {
        val message = share(Invite.SERVER, "1", "2")
        assertTrue(follow(ben, message))
        assertEquals(listOf("1", "2"), ben.songs)
        SharedGroups.leave(ana.env, ana.group)
        assertTrue("the mailbox is gone", runCatching { ben.refresh() }.isFailure)
        assertTrue(runCatching { follow(cleo, message) }.isFailure)
        // What Ben has stays his.
        assertEquals(listOf("1", "2"), ben.songs)
    }

    @Test fun oneLinkForEachPlaylistAndTheKeyIsNeverLogged() {
        val message = share(Invite.NTFY, "1")
        assertEquals(ana.groupId, PlaylistFollow.open(ana.env, ana.local, "TIDAL", "", Invite.NTFY, address).id)
        assertEquals(ana.groupId, PlaylistFollow.of(ana.env.store.data, "mtidal", "list-Ana")?.id)
        assertNull(PlaylistFollow.of(ana.env.store.data, "mtidal", "another"))
        follow(ben, message)
        assertNull("a follower's copy is not the original", PlaylistFollow.of(ben.env.store.data, "mtidal", "list-Ben"))
        val key = SharedTransports.groupKey(ana.env, ana.group)!!
        val logs = (ana.env.logs + ben.env.logs).joinToString("\n")
        for (secret in listOf(key, NtfyKey.of(key)!!.topic, message.substringAfter('#').take(40))) assertFalse(secret in logs)
    }

    /** The same strings the page's test reads (docs/assets/tools/open.fixtures.json). */
    @Test fun theInvitationsOfOurLinks() {
        val all = Json.parseToJsonElement(File("../../docs/assets/tools/open.fixtures.json").readText()).jsonObject.getValue("follow").jsonArray.map { it.jsonObject }
        assertEquals(9, all.size)
        for (f in all) {
            fun s(k: String) = f.getValue(k).jsonPrimitive.content
            val link = UniversalLink.BASE + "#" + s("fragment")
            val invite = Invite.parse("Look: $link !")
            assertEquals(s("what"), s("reads"), if (invite != null) "ok" else if (Invite.newer(link)) "newer" else "none")
            val shared = UniversalLink.parse(link)!!
            assertEquals("the songs are there whatever the invitation says", listOf("Tall Grass", "Perché no"), shared.items.map { it.title })
            assertEquals(f.getValue("twins").jsonPrimitive.int, shared.twins.size)
            if (invite == null) continue
            assertTrue(invite.follow)
            assertEquals(s("fields"), invite.fields)
            assertEquals(s("fragment"), UniversalLink.encode(shared))
            // The short address of the QR code reads the same; under a letter a Trackhop from before 2.6.0 does not take for a group's.
            assertEquals(invite, Invite.parse(invite.link()))
            assertFalse(Regex("[#&][gc]=").containsMatchIn(invite.link()))
        }
        assertFalse(Invite.newer("https://trackhop.org/join#hello"))
    }

    @Test fun aLongPlaylistCarriesTheInvitationInEveryPartWithinTheLimit() {
        val invite = Invite("0123456789abcdef", "Road trip", "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo", transport = Invite.NTFY, server = "https://ntfy.example", key = "A".repeat(43), follow = true)
        val parts = UniversalLink.buildParts("Road trip", (1..700).map { song("$it") }, follow = invite.fields)
        assertTrue(parts.size > 1)
        assertEquals(700, parts.sumOf { it.included })
        for (p in parts) {
            assertTrue(p.url.length - UniversalLink.BASE.length - 1 <= UniversalLink.PART_FRAGMENT)
            assertEquals(invite, Invite.parse(p.url))
        }
    }
}
