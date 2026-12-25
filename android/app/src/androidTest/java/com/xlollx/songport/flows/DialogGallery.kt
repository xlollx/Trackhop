package com.xlollx.songport.flows

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ui.*

/** The app's dialogs that open without a page around them, with invented data, for the tests that look at each. */
internal object DialogGallery {
    private val job = SyncJob("job-1", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))
    private val spotify get() = Providers.byId("spotify")!!
    private val road = Playlist(FakeWorld.SPOTIFY_ROAD, "Road Trip", 3)
    private val names = listOf("Road Trip", "Workout", "Sunday morning")

    /** With fields to fill in. */
    val forms: List<Pair<String, @Composable () -> Unit>> = listOf(
        "name" to { NameDialog("Spotify", "Spotify 2", {}) {} },
        "paste-list" to { PasteListDialog({}) { _, _ -> } },
        "your-ai" to { AiSetupDialog(null, {}) {} },
        "shared-create" to { CreateGroupDialog(null, {}) {} },
        "shared-join" to { JoinGroupDialog("", {}, {}, { _, _ -> }) { _, _ -> } },
        "ticketmaster-key" to { TicketmasterKeyDialog {} },
        "setlist-key" to { SetlistFmKeyDialog {} },
        "discogs-token" to { DiscogsTokenDialog {} },
        "blocklist" to { BlocklistDialog(Store.get(androidx.compose.ui.platform.LocalContext.current), emptyList()) {} },
        "server" to { ServerLocksDialog(null, {}) {} },
        "file-names" to { FilePatternsDialog(listOf("%artist% - %title%"), {}) {} },
        "start-from-scratch" to { StartFromScratchDialog(remember { SnackbarHostState() }) {} },
        "watch" to { WatchDialog {} },
        "alexa" to { AlexaShortcutDialog {} },
    )

    val others: List<Pair<String, @Composable () -> Unit>> = listOf(
        "export" to { ExportFormatDialog({}) {} },
        "add-track" to { AddTrackDialog(spotify, Track("t1", "Paper Boats", listOf("The Examples")), {}) {} },
        "send" to { SendPlaylistDialog(spotify, road, {}) {} },
        "choice" to { ChoiceDialog("Theme", listOf(1 to "Follow the phone", 2 to "Light", 3 to "Dark"), 1, {}) {} },
        "sync-style" to { JobStyleDialog("Road Trip", "blue", emptyList(), {}) { _, _, _ -> } },
        "custom-colour" to { CustomColorDialog(Color(0xFF3E63DD), {}) {} },
        "log" to { ExportLogDialog(onDismiss = {}) {} },
        "create-kind" to { CreateKindDialog({}, {}, {}) },
        "stars" to { LibraryStarsDialog({}) {} },
        "connection-test" to { ConnectionTestDialog(spotify) {} },
        "community" to { CommunityConsent({}) {} },
        "hand-over" to { HandOverDialog(job, back = false) {} },
        "time" to { RadioTimeDialog(8 * 60, {}) {} },
        "delete-many" to { BulkDeleteDialog(names, {}) {} },
        "exact-copy" to { NwayExactConfirm(names.take(1), {}) {} },
        "use-style" to { StyleConfirmDialog(ThemeStyle.of("satin"), {}) { _, _ -> } },
        "after-restore" to { RestoreMissingDialog(AfterRestore(listOf("Two playlist files are missing.")), com.xlollx.songport.data.Settings(), {}, {}) {} },
    )
}
