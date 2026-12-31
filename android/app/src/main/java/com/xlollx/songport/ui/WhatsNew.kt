package com.xlollx.songport.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.MusicVideo
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Settings
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * "What's new": a few highlights of each significant release, written for people rather than the
 * full changelog (that is on GitHub, behind "All changes"). A release is significant when it has an
 * entry in [WhatsNew.releases]: only feature releases get one, so a bug-fix update shows nothing.
 *
 * The sheet opens by itself once, on the first start after updating to a release with an entry
 * (never on a fresh install: finishing the welcome marks the newest one as seen), and on demand
 * from Settings › About. However it is closed, the newest release counts as seen.
 */
object WhatsNew {
    /** One release's highlights. [version] is the release's "major.minor", as "1.4", or a patch with features of its own, as "2.4.1". */
    data class Release(val version: String, val items: List<Item>)

    /**
     * One highlight: an icon on a tile in [color], a short title and a sentence. [tint], when set,
     * colours the icon instead of [color] (a brand's own mark, as Shazam's blue).
     */
    data class Item(
        val icon: ImageVector,
        val color: JobColor,
        @StringRes val title: Int,
        @StringRes val body: Int,
        val tint: (@Composable () -> Color)? = null,
        /** Whether this phone has the feature now: built in, or (Google Play) brought by a connector plugin. */
        val shown: (android.content.Context) -> Boolean = { true },
        /** Sentences after [body], each on a line of its own. */
        val more: List<Int> = emptyList(),
    ) {
        /** What the row says under its title, a line each. */
        val lines: List<Int> get() = listOf(body) + more
    }

    /** At most this many releases at once, for someone who skipped several. */
    const val MAX_SHOWN = 3

    /**
     * Newest first. Shown to the Google Play build too: nothing here about plugins, payments or a
     * service that build does not have. What only the GitHub and F-Droid builds have is in [ownWhatsNew].
     */
    val releases: List<Release> by lazy {
        listOf(
            // 2.6: how songs are matched, a multi sync's page, songs a service swaps, playlists by rules, the search in every
            // playlist, what changed in one (kept an eye on, and the time machine), then the rest a line each. All in every
            // build; Discover Weekly is not named, since the official connection cannot read it. Other apps' backups and
            // Desktop's sign-in are in [ownWhatsNew].
            Release(
                "2.6",
                listOf(
                    Item(Icons.Filled.Checklist, JobColor.YELLOW, R.string.whats_new_26_match_title, R.string.whats_new_26_match_body),
                    Item(Icons.Filled.Sync, JobColor.PURPLE, R.string.whats_new_26_multi_title, R.string.whats_new_26_multi_body),
                    Item(Icons.Filled.SwapHoriz, JobColor.RED, R.string.whats_new_26_swapped_title, R.string.whats_new_26_swapped_body),
                    Item(Icons.Filled.FilterList, JobColor.TEAL, R.string.whats_new_26_rules_title, R.string.whats_new_26_rules_body),
                    Item(Icons.Filled.Search, JobColor.BLUE, R.string.whats_new_26_finder_title, R.string.whats_new_26_finder_body),
                    Item(Icons.Filled.History, JobColor.GREEN, R.string.whats_new_26_changed_title, R.string.whats_new_26_changed_body),
                    Item(
                        Icons.Filled.AutoAwesome, JobColor.ORANGE, R.string.whats_new_26_small_title, R.string.whats_new_26_small_body,
                        more = listOf(
                            R.string.whats_new_26_more_likes,
                            R.string.whats_new_26_more_replaced,
                            R.string.whats_new_26_more_titles,
                            R.string.whats_new_26_more_undo,
                            R.string.whats_new_26_more_file,
                            R.string.whats_new_26_more_watch,
                            R.string.whats_new_26_more_late,
                            R.string.whats_new_26_more_edition,
                            R.string.whats_new_26_more_description,
                            R.string.whats_new_26_more_off,
                            R.string.whats_new_26_more_groups,
                            R.string.whats_new_26_more_parts,
                            R.string.whats_new_26_more_profiles,
                            R.string.whats_new_26_more_stars,
                            R.string.whats_new_26_more_ai_songs,
                            R.string.whats_new_26_more_moved,
                            R.string.whats_new_26_more_cover,
                            R.string.whats_new_26_more_play,
                            R.string.whats_new_26_more_hopback,
                            R.string.whats_new_26_more_leftout,
                        ) + listOfNotNull(R.string.whats_new_26_more_plugins.takeIf { com.xlollx.songport.plugins.PluginsSwitch.shown }) + ownMore("2.6"),
                    ),
                ),
            ),
            // 2.5: the multi sync said by what happens to its playlists, syncs that start and go on by themselves, songs found on
            // the user's own server, backups that join. All in every build.
            Release(
                "2.5",
                listOf(
                    Item(Icons.Filled.Sync, JobColor.TEAL, R.string.whats_new_25_equal_title, R.string.whats_new_25_equal_body),
                    Item(Icons.Filled.Shield, JobColor.YELLOW, R.string.whats_new_25_kept_title, R.string.whats_new_25_kept_body),
                    Item(Icons.Filled.Schedule, JobColor.PINK, R.string.whats_new_25_timed_title, R.string.whats_new_25_timed_body),
                    Item(Icons.Filled.Autorenew, JobColor.RED, R.string.whats_new_25_resume_title, R.string.whats_new_25_resume_body),
                    Item(Icons.Filled.Speed, JobColor.BLUE, R.string.whats_new_25_faster_title, R.string.whats_new_25_faster_body),
                    Item(Icons.Filled.Groups, JobColor.PURPLE, R.string.whats_new_25_shared_title, R.string.whats_new_25_shared_body),
                    Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_25_server_title, R.string.whats_new_25_server_body),
                    Item(Icons.Filled.SettingsBackupRestore, JobColor.ORANGE, R.string.whats_new_25_backup_title, R.string.whats_new_25_backup_body),
                ),
            ),
            // 2.4.1: Hopback again, so that someone who saw 2.4 hears of it: several libraries together, each with its
            // playlists (Spotify's in every build; TIDAL's is not on Google Play, so it is not named), the top songs on a
            // cassette, and the countdown to the No. 1 with trackhop.org/hopback on every card. All three in every build.
            Release(
                "2.4.1",
                listOf(
                    Item(Icons.Filled.LibraryMusic, JobColor.BLUE, R.string.whats_new_241_libraries_title, R.string.whats_new_241_libraries_body),
                    Item(Icons.Filled.QueueMusic, JobColor.RED, R.string.whats_new_241_cassette_title, R.string.whats_new_241_cassette_body),
                    Item(Icons.Filled.Celebration, JobColor.ORANGE, R.string.whats_new_241_countdown_title, R.string.whats_new_241_countdown_body),
                ),
            ),
            // 2.4: Hopback first (the Year Rewind story, shared as a picture or a video), then Vinyl as the default
            // style, Split into named parts, and the two-step service chooser. All four in every build.
            Release(
                "2.4",
                listOf(
                    Item(Icons.Filled.FastRewind, JobColor.RED, R.string.whats_new_24_hopback_title, R.string.whats_new_24_hopback_body),
                    Item(Icons.Filled.Album, JobColor.PURPLE, R.string.whats_new_24_vinyl_title, R.string.whats_new_24_vinyl_body),
                    Item(Icons.AutoMirrored.Filled.CallSplit, JobColor.GREEN, R.string.whats_new_24_split_title, R.string.whats_new_24_split_body),
                    Item(Icons.Filled.Category, JobColor.BLUE, R.string.whats_new_24_chooser_title, R.string.whats_new_24_chooser_body),
                ),
            ),
            // 2.3: five looks (Default, Classic, Satin, Vinyl, Walnut, light and dark), the new icon and opening, See
            // matches, the whole library's stars, the Blacklist, more playlist covers, universal links, games,
            // target chips with each service's own state, and self-update (only the GitHub build has it).
            Release(
                "2.3",
                listOf(
                    Item(Icons.Filled.Palette, JobColor.PURPLE, R.string.whats_new_23_looks_title, R.string.whats_new_23_looks_body),
                    Item(Icons.Filled.Album, JobColor.RED, R.string.whats_new_23_icon_title, R.string.whats_new_23_icon_body),
                    Item(Icons.Filled.Visibility, JobColor.BLUE, R.string.whats_new_23_matches_title, R.string.whats_new_23_matches_body),
                    Item(Icons.Filled.Star, JobColor.YELLOW, R.string.whats_new_23_stars_title, R.string.whats_new_23_stars_body),
                    Item(Icons.Filled.Block, JobColor.ORANGE, R.string.whats_new_23_blacklist_title, R.string.whats_new_23_blacklist_body),
                    Item(Icons.Filled.Image, JobColor.PINK, R.string.whats_new_23_covers_title, R.string.whats_new_23_covers_body),
                    Item(Icons.Filled.Link, JobColor.TEAL, R.string.whats_new_23_links_title, R.string.whats_new_23_links_body),
                    Item(Icons.Filled.SportsEsports, JobColor.GREEN, R.string.whats_new_23_games_title, R.string.whats_new_23_games_body),
                    Item(Icons.Filled.Sync, JobColor.BLUE, R.string.whats_new_23_chips_title, R.string.whats_new_23_chips_body),
                    // Only where Trackhop installs its own updates: the GitHub build, not stores or F-Droid.
                    Item(Icons.Filled.SystemUpdate, JobColor.YELLOW, R.string.whats_new_23_selfupdate_title, R.string.whats_new_23_selfupdate_body,
                        shown = { c -> com.xlollx.songport.update.AppUpdates.selfInstall && com.xlollx.songport.update.AppUpdates.configurable && !com.xlollx.songport.update.AppUpdates.handledElsewhere(c) }),
                ),
            ),
            // 2.2: the service chooser, better matching (guests, versions, editions, Chinese scripts), reruns that skip
            // what did not change, a profile check for YouTube Music, Deezer family profiles (the web sign-in, so
            // not on Google Play), ListenBrainz as a target, Plex ratings and sonic playlists, home/away addresses,
            // Apple Music removals (not on Play), files and ratings, Apprise, and Desktop/Docker catching up.
            Release(
                "2.2",
                listOf(
                    Item(Icons.Filled.Search, JobColor.BLUE, R.string.whats_new_22_chooser_title, R.string.whats_new_22_chooser_body),
                    Item(Icons.Filled.AutoAwesome, JobColor.PURPLE, R.string.whats_new_22_matching_title, R.string.whats_new_22_matching_body),
                    Item(Icons.Filled.Autorenew, JobColor.GREEN, R.string.whats_new_22_rerun_title, R.string.whats_new_22_rerun_body),
                    Item(Icons.Filled.AccountCircle, JobColor.RED, R.string.whats_new_22_ytm_title, R.string.whats_new_22_ytm_body,
                        shown = { com.xlollx.songport.providers.BridgePlugin.builtIn }),
                    Item(Icons.Filled.Group, JobColor.PINK, R.string.whats_new_22_deezer_title, R.string.whats_new_22_deezer_body,
                        shown = { com.xlollx.songport.providers.BridgePlugin.builtIn }),
                    Item(Icons.Filled.Headphones, JobColor.YELLOW, R.string.whats_new_22_listenbrainz_title, R.string.whats_new_22_listenbrainz_body),
                    // A radio station per account, Shazam as one: in every build, as the radio and Shazam syncs were.
                    Item(Icons.Filled.Radio, JobColor.ORANGE, R.string.whats_new_22_radio_title, R.string.whats_new_22_radio_body),
                    Item(Icons.Filled.Star, JobColor.ORANGE, R.string.whats_new_22_plex_title, R.string.whats_new_22_plex_body),
                    Item(Icons.Filled.Wifi, JobColor.TEAL, R.string.whats_new_22_twoaddr_title, R.string.whats_new_22_twoaddr_body),
                    Item(Icons.Filled.LibraryMusic, JobColor.RED, R.string.whats_new_22_applerem_title, R.string.whats_new_22_applerem_body,
                        shown = { com.xlollx.songport.providers.BridgePlugin.builtIn }),
                    Item(Icons.Filled.FolderOpen, JobColor.TEAL, R.string.whats_new_22_files_title, R.string.whats_new_22_files_body),
                    Item(Icons.Filled.NotificationsActive, JobColor.YELLOW, R.string.whats_new_22_apprise_title, R.string.whats_new_22_apprise_body),
                    Item(Icons.Filled.Notifications, JobColor.ORANGE, R.string.whats_new_22_bell_title, R.string.whats_new_22_bell_body),
                    Item(Icons.Filled.Bolt, JobColor.GREEN, R.string.whats_new_22_quick_title, R.string.whats_new_22_quick_body),
                    Item(Icons.Filled.Lock, JobColor.BLUE, R.string.whats_new_22_spotifykey_title, R.string.whats_new_22_spotifykey_body,
                        shown = { !com.xlollx.songport.providers.BridgePlugin.builtIn }),
                    Item(Icons.Filled.Dns, JobColor.PURPLE, R.string.whats_new_22_desktop_title, R.string.whats_new_22_desktop_body),
                ),
            ),
            // 2.1: shared collections, several syncs at once and saved schedules, one To fix list, big libraries
            // and files, interruptions handled everywhere, and the 1.18 branches merged after 2.0 (one playlist on
            // several services, the new Discover pages and tools, matching across alphabets). Gaana only where it
            // is (built in, or a connector plugin that knows it).
            Release(
                "2.1",
                listOf(
                    Item(Icons.Filled.Groups, JobColor.TEAL, R.string.whats_new_21_collections_title, R.string.whats_new_21_collections_body, shown = v2),
                    Item(Icons.Filled.Devices, JobColor.BLUE, R.string.whats_new_21_nway_title, R.string.whats_new_21_nway_body, shown = v2),
                    Item(Icons.Filled.Checklist, JobColor.PURPLE, R.string.whats_new_21_bulk_title, R.string.whats_new_21_bulk_body),
                    Item(Icons.Filled.Schedule, JobColor.GREEN, R.string.whats_new_21_schedules_title, R.string.whats_new_21_schedules_body),
                    Item(Icons.AutoMirrored.Filled.ManageSearch, JobColor.ORANGE, R.string.whats_new_21_tofix_title, R.string.whats_new_21_tofix_body, shown = v2),
                    Item(Icons.Filled.FolderOpen, JobColor.TEAL, R.string.whats_new_21_files_title, R.string.whats_new_21_files_body),
                    Item(Icons.Filled.SettingsBackupRestore, JobColor.GREEN, R.string.whats_new_21_resume_title, R.string.whats_new_21_resume_body),
                    Item(Icons.Filled.AccountCircle, JobColor.BLUE, R.string.whats_new_21_account_title, R.string.whats_new_21_account_body),
                    Item(Icons.Filled.Dns, JobColor.PURPLE, R.string.whats_new_21_koel_title, R.string.whats_new_21_koel_body),
                    Item(Icons.Filled.Album, JobColor.PINK, R.string.whats_new_21_formats_title, R.string.whats_new_21_formats_body),
                    Item(Icons.Filled.Explore, JobColor.RED, R.string.whats_new_21_discover_title, R.string.whats_new_21_discover_body, shown = v2),
                    Item(Icons.Filled.Headphones, JobColor.YELLOW, R.string.whats_new_21_tools_title, R.string.whats_new_21_tools_body, shown = v2),
                    Item(Icons.Filled.Translate, JobColor.TEAL, R.string.whats_new_21_alphabets_title, R.string.whats_new_21_alphabets_body, shown = v2),
                    Item(Icons.Filled.Widgets, JobColor.PINK, R.string.whats_new_21_widgets_title, R.string.whats_new_21_widgets_body),
                    Item(Icons.Filled.LibraryMusic, JobColor.RED, R.string.whats_new_21_gaana_title, R.string.whats_new_21_gaana_body,
                        shown = { c -> gaanaAvailable(c) }),
                ),
            ),
            // 2.0: the work planned as 1.17 and the features planned as 1.18 (until then behind the release
            // switch, com.xlollx.songport.Features), shipped together the day Trackhop arrived on Google Play.
            // There was no 1.17 release: its highlights are here. The switch's features show only where it is
            // on (every build from 2.0; a -PV2=false build shows them only with the developer preview).
            Release(
                "2.0",
                listOf(
                    Item(Icons.Filled.Celebration, JobColor.YELLOW, R.string.whats_new_20_celebrate_title, R.string.whats_new_20_celebrate_body),
                    Item(Icons.Filled.Brush, JobColor.PINK, R.string.whats_new_117_look_title, R.string.whats_new_117_look_body),
                    Item(Icons.Filled.BarChart, JobColor.PURPLE, R.string.whats_new_20_wrapped_title, R.string.whats_new_20_wrapped_body, shown = v2),
                    Item(Icons.Filled.NewReleases, JobColor.ORANGE, R.string.whats_new_118_releases_title, R.string.whats_new_118_releases_body, shown = v2),
                    Item(Icons.Filled.Event, JobColor.RED, R.string.whats_new_118_concerts_title, R.string.whats_new_118_concerts_body, shown = v2),
                    Item(Icons.Filled.Mic, JobColor.PINK, R.string.whats_new_118_setlists_title, R.string.whats_new_118_setlists_body, shown = v2),
                    Item(Icons.Filled.Album, JobColor.BLUE, R.string.whats_new_118_records_title, R.string.whats_new_118_records_body, shown = v2),
                    Item(Icons.Filled.NotificationsActive, JobColor.YELLOW, R.string.whats_new_20_alerts_title, R.string.whats_new_20_alerts_body, shown = v2),
                    Item(Icons.Filled.Groups, JobColor.TEAL, R.string.whats_new_119_shared_title, R.string.whats_new_119_shared_body, shown = v2),
                    Item(Icons.Filled.QrCode2, JobColor.BLUE, R.string.whats_new_119_invite_title, R.string.whats_new_119_invite_body, shown = v2),
                    Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_119_handover_title, R.string.whats_new_119_handover_body, shown = v2),
                    Item(Icons.Filled.Cloud, JobColor.GREEN, R.string.whats_new_119_server_title, R.string.whats_new_119_server_body, shown = v2),
                    Item(Icons.Filled.Podcasts, JobColor.PURPLE, R.string.whats_new_20_podcasts_title, R.string.whats_new_20_podcasts_body, shown = v2),
                    Item(Icons.Filled.Image, JobColor.PINK, R.string.whats_new_20_covers_title, R.string.whats_new_20_covers_body, shown = v2),
                    Item(Icons.Filled.LibraryMusic, JobColor.TEAL, R.string.whats_new_20_library_title, R.string.whats_new_20_library_body, shown = v2),
                    Item(Icons.Filled.Lock, JobColor.ORANGE, R.string.whats_new_20_backup_title, R.string.whats_new_20_backup_body, shown = v2),
                    Item(Icons.Filled.TabletAndroid, JobColor.BLUE, R.string.whats_new_117_wide_title, R.string.whats_new_117_wide_body),
                    Item(Icons.Filled.Star, JobColor.YELLOW, R.string.whats_new_117_organise_title, R.string.whats_new_117_organise_body),
                    Item(Icons.Filled.SyncAlt, JobColor.TEAL, R.string.whats_new_117_twoway_title, R.string.whats_new_117_twoway_body),
                    Item(Icons.Filled.Devices, JobColor.PURPLE, R.string.whats_new_117_devices_title, R.string.whats_new_117_devices_body),
                    Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_117_server_title, R.string.whats_new_117_server_body),
                    Item(Icons.Filled.LibraryMusic, JobColor.TEAL, R.string.whats_new_117_library_title, R.string.whats_new_117_library_body),
                    Item(Icons.Filled.Mic, JobColor.RED, R.string.whats_new_117_live_title, R.string.whats_new_117_live_body),
                    // The 2.0 text names the New releases messages too; the 1.17 one, without them, where the switch is off.
                    Item(Icons.Filled.Campaign, JobColor.ORANGE, R.string.whats_new_118_notify_title, R.string.whats_new_118_notify_body, shown = v2),
                    Item(Icons.Filled.Campaign, JobColor.ORANGE, R.string.whats_new_117_notify_title, R.string.whats_new_117_notify_body, shown = { !com.xlollx.songport.Features.v2 }),
                    // The web sign-ins (YouTube Music, Spotify web) are built in only in the GitHub and F-Droid builds.
                    Item(Icons.Filled.Autorenew, JobColor.RED, R.string.whats_new_117_sessions_title, R.string.whats_new_117_sessions_body,
                        shown = { com.xlollx.songport.providers.BridgePlugin.builtIn }),
                ),
            ),
            Release(
                "1.16",
                listOf(
                    Item(Icons.Filled.Brush, JobColor.PURPLE, R.string.whats_new_116_style_title, R.string.whats_new_116_style_body),
                    Item(Icons.Filled.ViewAgenda, JobColor.GREEN, R.string.whats_new_116_cards_title, R.string.whats_new_116_cards_body),
                    Item(Icons.Filled.FolderOpen, JobColor.TEAL, R.string.whats_new_116_files_title, R.string.whats_new_116_files_body),
                    Item(Icons.Filled.Favorite, JobColor.PINK, R.string.whats_new_116_lastfm_title, R.string.whats_new_116_lastfm_body),
                    Item(Icons.Filled.Visibility, JobColor.BLUE, R.string.whats_new_116_preview_title, R.string.whats_new_116_preview_body),
                    // Start over is offered on the web sign-ins, there only where they are (built in, or the plugin has them).
                    Item(Icons.Filled.RestartAlt, JobColor.ORANGE, R.string.whats_new_116_restart_title, R.string.whats_new_116_restart_body,
                        shown = { c -> anghamiAvailable(c) }),
                    // Only where Trackhop checks GitHub itself: stores and updaters tell about their own versions.
                    Item(Icons.Filled.NotificationsActive, JobColor.YELLOW, R.string.whats_new_116_update_title, R.string.whats_new_116_update_body,
                        shown = { c -> com.xlollx.songport.update.AppUpdates.configurable && !com.xlollx.songport.update.AppUpdates.handledElsewhere(c) }),
                ),
            ),
            Release(
                "1.15",
                listOf(
                    Item(Icons.Filled.Group, JobColor.BLUE, R.string.whats_new_115_accounts_title, R.string.whats_new_115_accounts_body),
                    Item(Icons.Filled.Event, JobColor.TEAL, R.string.whats_new_115_weekly_title, R.string.whats_new_115_weekly_body),
                    Item(Icons.Filled.Palette, JobColor.PINK, R.string.whats_new_115_colours_title, R.string.whats_new_115_colours_body),
                    Item(Icons.Filled.Checklist, JobColor.ORANGE, R.string.whats_new_115_transfer_title, R.string.whats_new_115_transfer_body),
                ),
            ),
            Release(
                "1.14",
                listOf(
                    Item(Icons.Filled.AutoAwesome, JobColor.PINK, R.string.whats_new_114_nano_title, R.string.whats_new_114_nano_body),
                    Item(Icons.Filled.Widgets, JobColor.BLUE, R.string.whats_new_114_tips_title, R.string.whats_new_114_tips_body),
                    Item(Icons.Filled.Whatshot, JobColor.ORANGE, R.string.whats_new_114_roast_title, R.string.whats_new_114_roast_body),
                ),
            ),
            Release(
                "1.13",
                listOf(
                    Item(Icons.Filled.Inventory2, JobColor.TEAL, R.string.whats_new_113_archive_title, R.string.whats_new_113_archive_body),
                    Item(Icons.Filled.Palette, JobColor.PINK, R.string.whats_new_113_covers_title, R.string.whats_new_113_covers_body),
                ),
            ),
            Release(
                "1.12",
                listOf(
                    Item(Icons.Filled.AutoAwesome, JobColor.PINK, R.string.whats_new_112_discover_title, R.string.whats_new_112_discover_body),
                    Item(Icons.Filled.QueueMusic, JobColor.TEAL, R.string.whats_new_112_mix_title, R.string.whats_new_112_mix_body),
                ),
            ),
            Release(
                "1.11",
                listOfNotNull(
                    // Built in (GitHub, F-Droid), or on Google Play when a connector plugin brings Qobuz.
                    Item(Icons.Filled.LibraryMusic, JobColor.BLUE, R.string.whats_new_111_qobuz_title, R.string.whats_new_111_qobuz_body,
                        shown = { c -> qobuzAvailable(c) }),
                ),
            ),
            Release(
                "1.10",
                listOfNotNull(
                    Item(Icons.Filled.BarChart, JobColor.ORANGE, R.string.whats_new_110_charts_title, R.string.whats_new_110_charts_body),
                    Item(Icons.Filled.Bolt, JobColor.TEAL, R.string.whats_new_110_automation_title, R.string.whats_new_110_automation_body),
                    // Where TikTok is read and a song can be recognised: built in, or on Google Play through a connector plugin.
                    Item(Icons.Filled.MusicVideo, JobColor.PINK, R.string.whats_new_110_tiktok_title, R.string.whats_new_110_tiktok_body,
                        shown = { com.xlollx.songport.sync.TikTokShare.enabled && com.xlollx.songport.sync.TikTokShare.recognizer != null }),
                ),
            ),
            Release(
                "1.9",
                listOf(
                    Item(Icons.Filled.Widgets, JobColor.BLUE, R.string.whats_new_19_widgets_title, R.string.whats_new_19_widgets_body),
                ),
            ),
            Release(
                "1.8",
                listOfNotNull(
                    Item(Icons.Filled.Schedule, JobColor.TEAL, R.string.whats_new_18_schedule_title, R.string.whats_new_18_schedule_body),
                    Item(Icons.Filled.Autorenew, JobColor.ORANGE, R.string.whats_new_18_daylist_title, R.string.whats_new_18_daylist_body),
                    Item(Icons.Filled.ThumbUp, JobColor.PINK, R.string.whats_new_18_liked_title, R.string.whats_new_18_liked_body),
                    Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_18_emby_title, R.string.whats_new_18_emby_body),
                    // Built in (GitHub, F-Droid), or on Google Play when a connector plugin brings Anghami.
                    Item(Icons.Filled.LibraryMusic, JobColor.PURPLE, R.string.whats_new_18_anghami_title, R.string.whats_new_18_anghami_body,
                        shown = { c -> anghamiAvailable(c) }),
                ),
            ),
            Release(
                "1.7",
                listOfNotNull(
                    Item(Icons.Filled.Checklist, JobColor.BLUE, R.string.whats_new_17_review_title, R.string.whats_new_17_review_body),
                    // Only where TikTok's page is read: built in, or on Google Play through a connector plugin.
                    Item(Icons.Filled.MusicVideo, JobColor.PINK, R.string.whats_new_17_tiktok_title, R.string.whats_new_17_tiktok_body,
                        shown = { com.xlollx.songport.sync.TikTokShare.enabled }),
                ),
            ),
            Release(
                "1.6",
                listOf(
                    Item(Icons.AutoMirrored.Filled.ManageSearch, JobColor.BLUE, R.string.whats_new_16_match_title, R.string.whats_new_16_match_body),
                    Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_16_servers_title, R.string.whats_new_16_servers_body),
                    Item(Icons.Filled.Lightbulb, JobColor.ORANGE, R.string.whats_new_16_idea_title, R.string.whats_new_16_idea_body),
                ),
            ),
            Release(
                "1.5",
                listOf(
                    Item(Icons.Filled.Radio, JobColor.PINK, R.string.whats_new_15_radio_title, R.string.whats_new_15_radio_body),
                    Item(Icons.Filled.Wifi, JobColor.GREEN, R.string.whats_new_15_light_title, R.string.whats_new_15_light_body),
                    Item(Icons.Filled.Speed, JobColor.BLUE, R.string.whats_new_15_parallel_title, R.string.whats_new_15_parallel_body),
                ),
            ),
            Release(
                "1.4",
                listOf(
                    Item(ShazamGlyph, JobColor.BLUE, R.string.whats_new_14_shazam_title, R.string.whats_new_14_shazam_body, tint = { shazamTint() }),
                    Item(Icons.Filled.SettingsBackupRestore, JobColor.TEAL, R.string.whats_new_14_backup_title, R.string.whats_new_14_backup_body),
                    Item(Icons.Filled.Palette, JobColor.PURPLE, R.string.whats_new_14_look_title, R.string.whats_new_14_look_body),
                    Item(Icons.AutoMirrored.Filled.Chat, JobColor.ORANGE, R.string.whats_new_14_messages_title, R.string.whats_new_14_messages_body),
                ),
            ),
        ).map { it.copy(items = it.items + ownWhatsNew(it.version)) }
    }

    /** The release switch's features are offered on this phone (com.xlollx.songport.Features). */
    private val v2: (android.content.Context) -> Boolean = { com.xlollx.songport.Features.v2 }

    private fun gaanaAvailable(ctx: android.content.Context): Boolean =
        com.xlollx.songport.providers.BridgePlugin.builtIn || (com.xlollx.songport.providers.BridgePlugin.installed(ctx) &&
            runCatching { com.xlollx.songport.providers.BridgePlugin.call(ctx, "gaana.status")?.containsKey("connected") == true }.getOrDefault(false))

    private fun anghamiAvailable(ctx: android.content.Context): Boolean =
        com.xlollx.songport.providers.BridgePlugin.builtIn || (com.xlollx.songport.providers.BridgePlugin.installed(ctx) &&
            runCatching { com.xlollx.songport.providers.BridgePlugin.call(ctx, "anghami.status")?.containsKey("connected") == true }.getOrDefault(false))

    private fun qobuzAvailable(ctx: android.content.Context): Boolean =
        com.xlollx.songport.providers.BridgePlugin.builtIn || (com.xlollx.songport.providers.BridgePlugin.installed(ctx) &&
            runCatching { com.xlollx.songport.providers.BridgePlugin.call(ctx, "qobuz.status")?.containsKey("connected") == true }.getOrDefault(false))

    /** The newest release with an entry: what closing the sheet, or finishing the welcome, marks as seen. */
    val newestVersion: String get() = releases.first().version

    /** The releases to show by themselves at this start, from the settings; empty for none. */
    fun due(settings: Settings): List<Release> {
        val versions = versionsToShow(releases.map { it.version }, settings.whatsNewSeen, settings.onboardingDone)
        return releases.filter { it.version in versions }
    }

    /**
     * Which of [newestFirst] to show, newest first, at most [max]:
     * - the welcome not done yet ([onboardingDone] false) is a fresh install: none, the welcome
     *   marks the newest as seen when it ends;
     * - nothing [seen] yet with the welcome done is an update from a version before this sheet: all;
     * - otherwise the ones newer than [seen].
     */
    fun versionsToShow(newestFirst: List<String>, seen: String, onboardingDone: Boolean, max: Int = MAX_SHOWN): List<String> {
        if (!onboardingDone) return emptyList()
        return newestFirst.filter { seen.isBlank() || compareVersions(it, seen) > 0 }.take(max)
    }

    /** "1.4" against "1.3.10", part by part as numbers; a missing part counts as 0, a blank version is the oldest. */
    fun compareVersions(a: String, b: String): Int {
        if (a.isBlank() || b.isBlank()) return a.isNotBlank().compareTo(b.isNotBlank())
        val x = a.trim().split('.').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.trim().split('.').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    /** Over 2.5's highlights, a wish for the holidays: until 6 January 2027 by the phone's date, then gone by itself. */
    fun holidays(newest: String, today: LocalDate = LocalDate.now()): Boolean = newest == "2.5" && today <= LAST_HOLIDAY

    private val LAST_HOLIDAY = LocalDate.of(2027, 1, 6)

    const val ALL_CHANGES_URL = "$SOURCE_URL/releases"
}

/**
 * The sheet: the graphite header with the title, one row per highlight, "Got it" and a link to the
 * full release notes. Scrolls when the text is large. [onClose] runs however it is closed (the
 * button, a swipe down, back, a tap outside), after the sheet has slid away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(releases: List<WhatsNew.Release>, onClose: () -> Unit) {
    if (releases.isEmpty()) return
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (WhatsNew.holidays(releases.first().version)) Text(
                stringResource(R.string.whats_new_holidays),
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            WhatsNewHeader(releases.first().version)
            releases.forEach { r ->
                // Someone who skipped releases sees each one under its name.
                if (releases.size > 1) Text(
                    stringResource(R.string.whats_new_release, r.version),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() },
                )
                r.items.filter { it.shown(ctx) }.forEach { WhatsNewRow(it) }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Button(
                    onClick = { scope.launch { state.hide() }.invokeOnCompletion { onClose() } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.whats_new_got_it)) }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { openUrl(ctx, WhatsNew.ALL_CHANGES_URL) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.whats_new_all_changes))
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

/**
 * A compact header in the site's look: graphite with a faint vinyl (grooves around an off-centre point, as
 * docs/assets/site.css draws it), the new mark's tile, the title (a heading for TalkBack) and one line under it.
 */
@Composable
private fun WhatsNewHeader(version: String) {
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Color(0xFF17181B)).vinylGrooves().padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandTile(44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.whats_new_title, version),
                    color = Color(0xFFF2F3F5), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(2.dp))
                Text(stringResource(R.string.whats_new_subtitle), color = Color(0xFFC3C7CD), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Concentric grooves around a point near the top right, fading outwards, and a darker run-out around the middle. */
private fun Modifier.vinylGrooves(): Modifier = drawBehind {
    val c = Offset(size.width * 0.92f, size.height * 0.25f)
    val reach = size.width * 0.55f
    val gap = 7.dp.toPx()
    var r = 30.dp.toPx()
    while (r < reach) {
        drawCircle(Color.White.copy(alpha = 0.06f * (1f - r / reach)), radius = r, center = c, style = Stroke(width = 1f))
        r += gap
    }
    drawCircle(Color.White.copy(alpha = 0.05f), radius = 28.dp.toPx(), center = c, style = Stroke(width = 1f))
}

/** One highlight: its icon on a tile tinted in its colour, the title and the sentence. The icon is decoration. */
@Composable
private fun WhatsNewRow(item: WhatsNew.Item) {
    val dark = LocalAppDark.current
    val accent = if (dark) item.color.dark else item.color.light
    val tile = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, accent, if (dark) 0.24f else 0.16f)
    val ink = item.tint?.invoke() ?: if (dark) accent else lerp(accent, Color.Black, 0.3f)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(item.icon, null, tint = ink, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(item.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(item.lines.map { stringResource(it) }.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
