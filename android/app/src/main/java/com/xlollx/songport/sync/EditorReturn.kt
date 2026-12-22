package com.xlollx.songport.sync

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.serialization.Serializable

/**
 * The sync editor sends the user to Accounts to connect a service ("Connect a service" on its page,
 * "Connect" in the Source and Target pickers, a sign-in the pickers ask for) and takes them back once
 * it is signed in, with what they had chosen kept and the new service where it is wanted.
 *
 * These are the rules of that trip as plain Kotlin; MainActivity holds the state, the editor applies the
 * result. Covered by tests.
 *
 * The editor is not rebuilt from a job: it keeps every choice (the kinds of source, the pickers, the
 * discard guard's starting line) in its saved state, which MainActivity holds under [holderKey] while
 * the editor is away. The [Trip] only carries what is needed to open the same editor again.
 */
object EditorReturn {
    /** The end of the sync a service is wanted for; null when it was asked from the page, not from a picker. */
    enum class Side { SOURCE, TARGET }

    /** What the editor left behind when it went to Accounts. */
    @Serializable
    data class Trip(
        /** What the editor was opened with: it comes back to the same job, its choices in the saved state. */
        val job: SyncJob,
        /** The tab the editor stood over. */
        val tab: Int,
        val side: Side? = null,
        /** The service picked in the editor's "Which service?" (its service id), which Accounts names and signs in. */
        val picked: String? = null,
        /** The connectors signed in when it left: a sign-in beyond them is what the trip was for. */
        val signedIn: List<String> = emptyList(),
    )

    /**
     * What the editor is told when it comes back: [id], the connector signed in meanwhile (null: back
     * with nothing new, by the Back button), and the end of the sync it was wanted for.
     */
    @Serializable
    data class Arrival(val id: String?, val side: Side? = null)

    /** Where the editor's saved state waits: one place for each sync, so one sync's choices never open another. */
    fun holderKey(job: SyncJob): String = "sync-editor:" + job.id

    /**
     * The connector signed in since the editor left, or null while there is none. Several (rare): the
     * one picked in the chooser, with its second accounts ("spotify@2" for "spotify"), else the first.
     */
    fun arrived(trip: Trip, signedInNow: Collection<String>): String? {
        val fresh = signedInNow.filter { it !in trip.signedIn }.distinct()
        if (fresh.isEmpty()) return null
        val picked = trip.picked ?: return fresh.first()
        return fresh.firstOrNull { it == picked } ?: fresh.firstOrNull { service(it) == service(picked) } ?: fresh.first()
    }

    private fun service(connectorId: String) = connectorId.substringBefore('@')

    /**
     * Whether the way back is still wanted: while the user is on Accounts and no editor is open. Another
     * tab, or another sync's editor, lets it go, and with it what the editor had kept.
     */
    fun stillWanted(onAccounts: Boolean, editorOpen: Boolean): Boolean = onAccounts && !editorOpen

    /**
     * Whether leaving the key page without a key goes back to the editor: when the service was picked in the
     * editor, which is where the user came from. Picked in Accounts' own list, Accounts is.
     */
    fun backFromKey(trip: Trip?): Boolean = trip?.picked != null

    /** Where a service signed in from the editor goes. */
    enum class Place { SOURCE, TARGET, NONE }

    /** What the editor holds when the service arrives. */
    data class Choices(
        /** A source is chosen: a service (the editor puts the first one there by itself), a link, Shazam or a radio. */
        val sourceChosen: Boolean,
        /** The target is [targetFree]. */
        val targetFree: Boolean,
    )

    /**
     * A target nobody has chosen: none yet, or one the editor put there by itself and the user did nothing
     * more with. That is the File beside a single service, and a service not signed in (a shared link's
     * own, which the editor offers as the one place to write to when nothing is connected).
     */
    fun targetFree(provider: String, connected: Boolean, playlistChosen: Boolean, createNew: Boolean, nameTyped: Boolean): Boolean =
        provider.isEmpty() || (!playlistChosen && createNew && !nameTyped && (provider == LocalFilesProvider.id || !connected))

    /**
     * Where the service signed in goes. Asked from a picker ([side]): there, as picking an account in it
     * does (a target needs a service that can be written to). Asked from the page: the source when none is
     * chosen yet, else the target when it is still free, else nowhere: the service is among the accounts
     * and the user's choices stay as they were.
     */
    fun place(side: Side?, canWrite: Boolean, c: Choices): Place = when (side) {
        Side.SOURCE -> Place.SOURCE
        Side.TARGET -> if (canWrite) Place.TARGET else Place.NONE
        null -> when {
            !c.sourceChosen -> Place.SOURCE
            canWrite && c.targetFree -> Place.TARGET
            else -> Place.NONE
        }
    }

    // ---- the saved instance state

    fun encodeTrip(t: Trip): String = json.encodeToString(Trip.serializer(), t)
    fun decodeTrip(s: String): Trip? = runCatching { json.decodeFromString(Trip.serializer(), s) }.getOrNull()
    fun encodeArrival(a: Arrival): String = json.encodeToString(Arrival.serializer(), a)
    fun decodeArrival(s: String): Arrival? = runCatching { json.decodeFromString(Arrival.serializer(), s) }.getOrNull()
}
