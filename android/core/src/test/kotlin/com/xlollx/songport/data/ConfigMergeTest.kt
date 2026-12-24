package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.sync.ArtistAlerts
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.Venues
import com.xlollx.songport.sync.Wrapped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A configuration file brought into a Trackhop that is already in use: what was made here is not lost without a word. */
class ConfigMergeTest {
    private val android = "Trackhop 2.4.6 (Android)"
    private val server = "Trackhop 2.4.6"

    private fun env(settings: (Settings) -> Settings = { it }) = ContractEnv().apply { store.updateSettings(settings) }
    private fun move(from: ContractEnv, to: ContractEnv, writtenBy: String = android) = ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(from, writtenBy)))

    /** Above all the blocklist: an entry lost in silence, and the next sync adds the song it kept out. */
    @Test fun theListsMadeHereStayBesideTheOnesOfTheFile() {
        val file = env {
            it.copy(
                blocklist = listOf(Blocklist.Entry("There"), Blocklist.Entry("Both", at = 2)),
                followedArtists = listOf(ArtistAlerts.Followed("There"), ArtistAlerts.Followed("Both", muted = true)),
                followedVenues = listOf(Venues.Venue("tm:1", "There")),
                discogsWantAlerts = mapOf("1" to Discogs.WantAlert(newCopy = true)),
                vanishedHiddenSyncs = setOf("there"), aiNotAi = listOf("there"), fileNamePatterns = listOf("%a - %t"),
                hopbackLibraries = listOf(Wrapped.LibraryPick("spotify", liked = false)),
            )
        }
        val here = env {
            it.copy(
                blocklist = listOf(Blocklist.Entry("the both", at = 1), Blocklist.Entry("Here", "A song")),
                followedArtists = listOf(ArtistAlerts.Followed("BOTH"), ArtistAlerts.Followed("Here")),
                followedVenues = listOf(Venues.Venue("tm:1", "There, as named here"), Venues.Venue("tm:2", "Here")),
                discogsWantAlerts = mapOf("1" to Discogs.WantAlert(below = 5.0), "2" to Discogs.WantAlert(below = 9.0)),
                vanishedHiddenSyncs = setOf("here"), aiNotAi = listOf("here", "there"), fileNamePatterns = listOf("%t - %a"),
                hopbackLibraries = listOf(Wrapped.LibraryPick("spotify"), Wrapped.LibraryPick("tidal")),
                concertCity = "Turin", deezerRedirectUrl = "https://here.example.org",
            )
        }
        move(file, here)
        val s = here.store.data.settings
        assertEquals(listOf("There", "Both", "Here - A song"), s.blocklist.map { it.toString() })
        assertEquals(listOf("There" to false, "Both" to true, "Here" to false), s.followedArtists.map { it.name to it.muted })
        assertEquals(listOf("There", "Here"), s.followedVenues.map { it.name })
        assertEquals(mapOf("1" to Discogs.WantAlert(newCopy = true), "2" to Discogs.WantAlert(below = 9.0)), s.discogsWantAlerts)
        assertEquals(setOf("there", "here"), s.vanishedHiddenSyncs)
        assertEquals(listOf("there", "here"), s.aiNotAi)
        assertEquals(listOf("%a - %t", "%t - %a"), s.fileNamePatterns)
        assertEquals(listOf(Wrapped.LibraryPick("spotify", liked = false), Wrapped.LibraryPick("tidal")), s.hopbackLibraries)
        assertEquals("a file with no city does not clear this one", "Turin", s.concertCity)
        assertEquals("https://here.example.org", s.deezerRedirectUrl)
    }

    /** The server has no screen for the app's look: in its file those settings are the defaults, nobody's choice. */
    @Test fun aServersFileLeavesTheAppsLookAsItIs() {
        val phone = env { it.copy(themeMode = "DARK", themeStyle = "walnut", cardSize = "small", notifyOnSync = false, automation = true, discoverOrder = listOf("concerts")) }
        move(env { it.copy(descriptionSignature = false) }, phone, server)
        val s = phone.store.data.settings
        assertEquals(listOf<Any>("DARK", "walnut", "small", false, true, listOf("concerts")), listOf<Any>(s.themeMode, s.themeStyle, s.cardSize, s.notifyOnSync, s.automation, s.discoverOrder))
        assertEquals("what a server does set comes with its file", false, s.descriptionSignature)
    }

    /** App, server, a new phone: the look the server only carried is the user's, and gets there. */
    @Test fun theAppsLookComesThroughAServer() {
        val docker = env()
        move(env { it.copy(themeMode = "DARK", cardSize = "small") }, docker)
        val phone = env()
        move(docker, phone, server)
        assertEquals("DARK" to "small", phone.store.data.settings.let { it.themeMode to it.cardSize })
    }

    /** From one phone to another the file's look wins, as before, a default one too. */
    @Test fun anotherPhonesLookReplacesThisOne() {
        val phone = env { it.copy(themeMode = "DARK") }
        move(env(), phone)
        assertEquals("SYSTEM", phone.store.data.settings.themeMode)
    }

    @Test fun anAppsFileLeavesTheServersOwnSettingsAsTheyAre() {
        val docker = env { it.copy(deviceLogDays = 60) }
        move(env(), docker)
        assertEquals(60, docker.store.data.settings.deviceLogDays)
    }

    /** The downloaded list of AI artists does not travel: "downloaded yesterday" must not either, or a new phone waits a week for it. */
    @Test fun whenTheAiListWasDownloadedIsThisDevicesOwn() {
        val phone = env()
        move(env { it.copy(skipAiArtists = true, aiListAt = 1_000L) }, phone)
        assertTrue(phone.store.data.settings.skipAiArtists)
        assertEquals(0L, phone.store.data.settings.aiListAt)
    }

    /** A match the engine found is checked again by a better matching, on the new phone as on the old one. */
    @Test fun theMatchesFoundByTheEngineAreStillItsOwnAfterARestore() {
        val old = env()
        old.store.putMatches(mapOf("a:1>b" to "auto"), auto = true)
        old.store.putMatches(mapOf("a:2>b" to "chosen"))
        val phone = env()
        move(old, phone)
        assertEquals(mapOf("a:1>b" to "auto", "a:2>b" to "chosen"), phone.store.data.matchCache)
        assertEquals(Matcher.REVISION, phone.store.autoRevision("a:1>b"))
        assertNull(phone.store.autoRevision("a:2>b"))
    }

    /** The file's own guess never takes the place of a song chosen here. */
    @Test fun aMatchFoundByTheEngineDoesNotReplaceOneChosenHere() {
        val old = env()
        old.store.putMatches(mapOf("a:1>b" to "guess", "a:2>b" to "guess"), auto = true)
        val phone = env()
        phone.store.putMatches(mapOf("a:1>b" to "chosen"))
        phone.store.putMatches(mapOf("a:2>b" to "older guess"), auto = true)
        move(old, phone)
        assertEquals(mapOf("a:1>b" to "chosen", "a:2>b" to "guess"), phone.store.data.matchCache)
        assertNull(phone.store.autoRevision("a:1>b"))
        assertEquals(Matcher.REVISION, phone.store.autoRevision("a:2>b"))
    }

    /** Another program's JSON was read as a set-up with nothing in it, and brought in it put every setting back to its start. */
    @Test fun anotherProgramsJsonIsNotASetUp() {
        for (text in listOf("{}", """{"playlists": [{"name": "A", "version": 1}]}""", "[]", "Title,Artist"))
            assertEquals(text, "Not a Trackhop configuration file.", runCatching { ConfigBackup.read(text) }.exceptionOrNull()?.message)
        // One made by hand, or by a script, without saying its format: read as before.
        assertEquals(setOf("a:1>b"), ConfigBackup.read("""{"matchCache": {"a:1>b": "x"}}""").matchCache.keys)
    }
}
