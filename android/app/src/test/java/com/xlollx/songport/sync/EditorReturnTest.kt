package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.EditorReturn.Arrival
import com.xlollx.songport.sync.EditorReturn.Choices
import com.xlollx.songport.sync.EditorReturn.Place
import com.xlollx.songport.sync.EditorReturn.Side
import com.xlollx.songport.sync.EditorReturn.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The trip of the sync editor to Accounts to connect a service (the first one, or a second): when it is
 * back, where the new service goes, what is kept. The editor's own choices stay in its saved state; these
 * are the rules around that.
 */
class EditorReturnTest {
    private fun job(id: String = "j1") = SyncJob(id, "", PlaylistRef("spotify", "p1", "Road Trip"), PlaylistRef(provider = ""))

    private fun trip(signedIn: List<String>, picked: String? = null, side: Side? = null) =
        Trip(job = job(), tab = 0, side = side, picked = picked, signedIn = signedIn)

    // ------------------------------------------------------------------------------ the service that arrived

    @Test
    fun nothingNewIsNotBack() {
        assertNull(EditorReturn.arrived(trip(listOf("spotify")), listOf("spotify")))
        assertNull(EditorReturn.arrived(trip(emptyList()), emptyList()))
    }

    @Test
    fun theFirstServiceSignedInIsTheOneThatArrived() {
        assertEquals("spotify", EditorReturn.arrived(trip(emptyList()), listOf("spotify")))
    }

    @Test
    fun aSecondServiceIsTheOneNotThereBefore() {
        assertEquals("deezer", EditorReturn.arrived(trip(listOf("spotify")), listOf("spotify", "deezer")))
        // The order of the answers does not matter.
        assertEquals("deezer", EditorReturn.arrived(trip(listOf("spotify")), listOf("deezer", "spotify")))
    }

    @Test
    fun aServiceSignedOutMeanwhileIsNotAnArrival() {
        assertNull(EditorReturn.arrived(trip(listOf("spotify", "deezer")), listOf("spotify")))
        // And does not hide one that came: only what is new counts.
        assertEquals("ytm", EditorReturn.arrived(trip(listOf("spotify", "deezer")), listOf("spotify", "ytm")))
    }

    @Test
    fun anAccountThatWasAddedButIsNotSignedInYetIsNotThere() {
        // Accounts adds the connector first and signs it in after: only the signed-in ones are asked about.
        val signedIn = listOf("spotify")
        assertNull(EditorReturn.arrived(trip(signedIn), signedIn))
    }

    @Test
    fun theServicePickedInTheChooserIsTheOneTheTripWasFor() {
        val t = trip(listOf("spotify"), picked = "deezer")
        assertEquals("deezer", EditorReturn.arrived(t, listOf("spotify", "ytm", "deezer")))
        // A second account of the service picked ("spotify@2" for "spotify").
        val second = trip(listOf("spotify", "deezer"), picked = "spotify")
        assertEquals("spotify@2", EditorReturn.arrived(second, listOf("spotify", "deezer", "ytm", "spotify@2")))
        // Nothing of what was picked: the first that is new.
        assertEquals("ytm", EditorReturn.arrived(trip(listOf("spotify"), picked = "jellyfin"), listOf("spotify", "ytm", "deezer")))
    }

    @Test
    fun aRepeatedAnswerIsOneArrival() {
        assertEquals("deezer", EditorReturn.arrived(trip(listOf("spotify")), listOf("spotify", "deezer", "deezer")))
    }

    // ------------------------------------------------------------------------------ the way back

    @Test
    fun theWayBackLastsWhileTheUserIsOnAccountsWithNoEditorOpen() {
        assertTrue(EditorReturn.stillWanted(onAccounts = true, editorOpen = false))
        // Another tab, or another sync's editor: let go.
        assertFalse(EditorReturn.stillWanted(onAccounts = false, editorOpen = false))
        assertFalse(EditorReturn.stillWanted(onAccounts = true, editorOpen = true))
        assertFalse(EditorReturn.stillWanted(onAccounts = false, editorOpen = true))
    }

    @Test
    fun eachSyncKeepsItsEditorInItsOwnPlace() {
        assertEquals(EditorReturn.holderKey(job("a")), EditorReturn.holderKey(job("a")))
        assertNotEquals(EditorReturn.holderKey(job("a")), EditorReturn.holderKey(job("b")))
        assertTrue(EditorReturn.holderKey(job("a")).contains("a"))
    }

    // ------------------------------------------------------------------------------ where the service goes

    private val fresh = Choices(sourceChosen = false, targetFree = true)
    private val sourceOnly = Choices(sourceChosen = true, targetFree = true)
    private val both = Choices(sourceChosen = true, targetFree = false)

    @Test
    fun theFirstServiceFromAnEmptyEditorIsTheSource() {
        assertEquals(Place.SOURCE, EditorReturn.place(null, canWrite = true, c = fresh))
        // Even one that only reads: a source needs no writing.
        assertEquals(Place.SOURCE, EditorReturn.place(null, canWrite = false, c = fresh))
    }

    @Test
    fun withASourceChosenTheServiceIsTheTargetWhileThatIsFree() {
        assertEquals(Place.TARGET, EditorReturn.place(null, canWrite = true, c = sourceOnly))
        // One that cannot be written to is left among the accounts.
        assertEquals(Place.NONE, EditorReturn.place(null, canWrite = false, c = sourceOnly))
    }

    @Test
    fun whatTheUserChoseIsNeverTakenFromThem() {
        assertEquals(Place.NONE, EditorReturn.place(null, canWrite = true, c = both))
        assertEquals(Place.NONE, EditorReturn.place(null, canWrite = false, c = both))
    }

    @Test
    fun askedFromAPickerItGoesWhereThePickerWas() {
        // The user was choosing the source: the new service is it, whatever was there.
        assertEquals(Place.SOURCE, EditorReturn.place(Side.SOURCE, canWrite = true, c = both))
        assertEquals(Place.SOURCE, EditorReturn.place(Side.SOURCE, canWrite = false, c = fresh))
        // The target: the same, if it can be written to.
        assertEquals(Place.TARGET, EditorReturn.place(Side.TARGET, canWrite = true, c = both))
        assertEquals(Place.TARGET, EditorReturn.place(Side.TARGET, canWrite = true, c = fresh))
        assertEquals(Place.NONE, EditorReturn.place(Side.TARGET, canWrite = false, c = sourceOnly))
    }

    // ------------------------------------------------------------------------------ the target nobody chose

    @Test
    fun noTargetYetIsFree() {
        assertTrue(EditorReturn.targetFree("", connected = false, playlistChosen = false, createNew = true, nameTyped = false))
        assertTrue(EditorReturn.targetFree("", connected = false, playlistChosen = false, createNew = false, nameTyped = true))
    }

    @Test
    fun theFileTheEditorPutThereAloneIsFreeAsLongAsNothingMoreIsChosenAboutIt() {
        val files = LocalFilesProvider.id
        assertTrue(EditorReturn.targetFree(files, connected = true, playlistChosen = false, createNew = true, nameTyped = false))
        // A file playlist picked, "new playlist" turned off, a name typed: the user's own.
        assertFalse(EditorReturn.targetFree(files, connected = true, playlistChosen = true, createNew = false, nameTyped = false))
        assertFalse(EditorReturn.targetFree(files, connected = true, playlistChosen = false, createNew = false, nameTyped = false))
        assertFalse(EditorReturn.targetFree(files, connected = true, playlistChosen = false, createNew = true, nameTyped = true))
    }

    @Test
    fun aTargetOnAServiceNotSignedInIsFreeToo() {
        // A shared link's own service is offered as the place to write to when nothing is connected.
        assertTrue(EditorReturn.targetFree("spotify", connected = false, playlistChosen = false, createNew = true, nameTyped = false))
        assertFalse(EditorReturn.targetFree("spotify", connected = false, playlistChosen = true, createNew = false, nameTyped = false))
    }

    @Test
    fun aTargetOnAServiceSignedInIsTheUsersChoice() {
        assertFalse(EditorReturn.targetFree("deezer", connected = true, playlistChosen = false, createNew = true, nameTyped = false))
        assertFalse(EditorReturn.targetFree("deezer", connected = true, playlistChosen = true, createNew = false, nameTyped = false))
    }

    @Test
    fun aSingleServiceThenASecondOneFromTheHintFillsTheTargetOnly() {
        // The hint's button, with Spotify as the source and the File the editor chose as the target.
        val c = Choices(
            sourceChosen = true,
            targetFree = EditorReturn.targetFree(LocalFilesProvider.id, connected = true, playlistChosen = false, createNew = true, nameTyped = false),
        )
        assertEquals(Place.TARGET, EditorReturn.place(null, canWrite = true, c = c))
    }

    // ------------------------------------------------------------------------------ the saved instance state

    @Test
    fun aTripSurvivesTheSavedInstanceState() {
        val t = Trip(
            job = SyncJob("j9", "Road Trip", PlaylistRef("spotify", "p1", "Road Trip"), PlaylistRef("deezer", null, "Road Trip à \"quoted\" \u001f")),
            tab = 0, side = Side.TARGET, picked = "deezer", signedIn = listOf("spotify", "spotify@2"),
        )
        assertEquals(t, EditorReturn.decodeTrip(EditorReturn.encodeTrip(t)))
        val plain = Trip(job = job(), tab = 1, signedIn = emptyList())
        assertEquals(plain, EditorReturn.decodeTrip(EditorReturn.encodeTrip(plain)))
    }

    @Test
    fun anArrivalSurvivesTheSavedInstanceState() {
        listOf(Arrival("deezer", Side.SOURCE), Arrival("spotify@2", null), Arrival(null, Side.TARGET), Arrival(null, null)).forEach {
            assertEquals(it, EditorReturn.decodeArrival(EditorReturn.encodeArrival(it)))
        }
    }

    @Test
    fun whatCannotBeReadIsNothingNotACrash() {
        assertNull(EditorReturn.decodeTrip(""))
        assertNull(EditorReturn.decodeTrip("{not json"))
        assertNull(EditorReturn.decodeArrival("[]"))
    }

    @Test fun aKeyPageLeftGoesBackToTheEditorOnlyWhenTheServiceWasPickedThere() {
        val job = SyncJob("j", "Road Trip", PlaylistRef("spotify", "a", "A"), PlaylistRef("tidal", "b", "B"))
        assertTrue(EditorReturn.backFromKey(EditorReturn.Trip(job, tab = 0, side = EditorReturn.Side.TARGET, picked = "tidal")))
        assertFalse("picked in Accounts' own list", EditorReturn.backFromKey(EditorReturn.Trip(job, tab = 0)))
        assertFalse("no editor waiting", EditorReturn.backFromKey(null))
    }
}
