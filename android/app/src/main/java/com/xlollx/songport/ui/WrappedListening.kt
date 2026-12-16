package com.xlollx.songport.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.ListenBrainzProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlayCounts
import com.xlollx.songport.providers.SpotifyBridgeProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.brand
import com.xlollx.songport.providers.isConnected
import com.xlollx.songport.providers.tracks
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.CancellationException

/*
 * The Wrapped of what was listened to: where it is read from (a listening service, or the
 * playlists), the period, and the top songs on the page. The reading is [WrappedRun.startListening].
 */

/** The value of [com.xlollx.songport.data.Settings.wrappedSource] that asks for the playlists. */
internal const val WRAPPED_FROM_PLAYLISTS = "playlists"

/**
 * The start of [com.xlollx.songport.data.Settings.wrappedSource] for the Hopback of one service's own
 * library (its playlists and liked songs), the connector's id after it: never read as a listening source.
 */
internal const val WRAPPED_FROM_LIBRARY = "library:"

/** The listening services connected, the best first, each with the connector that reads it (the first connected one). */
internal fun listeningSources(ctx: Context): List<Pair<Listening.Source, MusicProvider>> {
    // The Wrapped and the poster from real listening are 1.18's (Features): before it, both read the playlists, as in 1.16.
    if (!com.xlollx.songport.Features.v2) return emptyList()
    return listeningOf(Connections.connected(ctx.env, Providers.connectors().filter { it.requiresAuth }))
}

/** The listening sources among the [connected] connectors, the best first, each with the first connector that reads it in this build. */
internal fun listeningOf(
    connected: List<MusicProvider>, builtIn: Boolean = BridgePlugin.builtIn, full: Boolean = BridgePlugin.full,
): List<Pair<Listening.Source, MusicProvider>> = Listening.Source.entries.mapNotNull { s ->
    connected.firstOrNull { p -> p.serviceId == s.serviceId && listeningOffered(s, p, builtIn, full) }?.let { s to it }
}

/** This device's [hopbackChoices]: none before 1.18 (Features), whose Hopback reads the playlists only. */
internal fun hopbackChoices(ctx: Context, services: List<MusicProvider>): HopbackChoices =
    if (!com.xlollx.songport.Features.v2) HopbackChoices(emptyList(), emptyList())
    else hopbackChoices(Connections.connected(ctx.env, Providers.connectors().filter { it.requiresAuth }), services)

/** Hopback's chips: the listening sources first (one Spotify), then the library of each other music service. */
internal class HopbackChoices(val listening: List<Pair<Listening.Source, MusicProvider>>, val libraries: List<MusicProvider>)

/**
 * What a Hopback can be made from, among the [connected] connectors and the music services connected
 * ([services], those whose playlists are read): each service makes its own. One with a listening
 * source offered in this build ([listeningOffered]: TIDAL's only where the connectors are built in)
 * reads its plays; every other one its playlists and liked songs ([Listening.libraryServices]).
 */
internal fun hopbackChoices(
    connected: List<MusicProvider>, services: List<MusicProvider>,
    builtIn: Boolean = BridgePlugin.builtIn, full: Boolean = BridgePlugin.full,
): HopbackChoices {
    val listening = listeningOf(connected, builtIn, full)
    return HopbackChoices(wrappedChoices(listening), Listening.libraryServices(services, listening))
}

/**
 * Whether [p] reads [s] in this build. [builtIn]: the connectors are inside the app (the GitHub and
 * F-Droid build); [full]: they are, or an installed Bridge plugin has all of them. The store builds
 * (Google Play, AppGallery) use official APIs only: a source read through an undocumented route
 * from inside the app is the GitHub and F-Droid build's alone.
 */
internal fun listeningOffered(
    s: Listening.Source, p: MusicProvider,
    builtIn: Boolean = BridgePlugin.builtIn, full: Boolean = BridgePlugin.full,
): Boolean = when (s) {
    Listening.Source.LASTFM -> p is LastFmProvider
    Listening.Source.LISTENBRAINZ -> p is ListenBrainzProvider
    Listening.Source.SPOTIFY -> p is SpotifyProvider
    // The web player's top songs: only where the connectors are the full ones (built in, or the Bridge
    // plugin's, which makes the web call itself, outside this app).
    Listening.Source.SPOTIFY_WEB -> p is SpotifyBridgeProvider && full
    Listening.Source.DEEZER -> p is DeezerProvider
    // The top artists of TIDAL's "My activity", asked with the Open API sign-in's token from this app,
    // on api.tidal.com/v2/my-activity: not in TIDAL's documented API, so only where the connectors are
    // built in (GitHub, F-Droid). Not on [full]: a store build with the Bridge plugin would still make
    // the call itself.
    Listening.Source.TIDAL -> p is TidalProvider && builtIn
    // A personal server's own play counts.
    Listening.Source.SUBSONIC, Listening.Source.JELLYFIN, Listening.Source.EMBY,
    Listening.Source.PLEX, Listening.Source.LYRION -> p is PlayCounts
    // The recent plays: only where the connector reads them (the full build's).
    Listening.Source.YTM -> p.supportsRecent
    // The official Apple Music sign-in: its recent plays and Replay.
    Listening.Source.APPLE -> p is AppleMusicProvider && p.supportsRecent
}

/**
 * What [p] ([s]'s connector) says the user listened to in [period]: the one place each source is
 * read, for the Wrapped and the poster alike. Blocking calls: run it off the main thread.
 */
internal suspend fun readListening(ctx: Context, s: Listening.Source, p: MusicProvider, period: Listening.Period): Listening.Report {
    val env = ctx.env
    return Listening.logged(env, s, period) { when (s) {
        Listening.Source.LASTFM -> (p as LastFmProvider).listening(env, period)
        Listening.Source.LISTENBRAINZ -> (p as ListenBrainzProvider).listening(env, period)
        // One Spotify for the user: the official sign-in first; when it gives nothing (no permission
        // for the top songs yet, a refusal), the web player's sign-in, where there is one, answers.
        Listening.Source.SPOTIFY -> {
            val official = try { Result.success((p as SpotifyProvider).listening(env, period)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
            official.getOrNull()?.takeIf { it.tracks.isNotEmpty() || it.artists.isNotEmpty() }
                ?: spotifyWeb(ctx)?.let { w -> try { w.listening(env, period).takeIf { it.tracks.isNotEmpty() || it.artists.isNotEmpty() } } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
                ?: official.getOrThrow()
        }
        Listening.Source.SPOTIFY_WEB -> (p as SpotifyBridgeProvider).listening(env, period)
        Listening.Source.DEEZER -> (p as DeezerProvider).listening(env)
        Listening.Source.TIDAL -> (p as TidalProvider).listening(env, period)
        Listening.Source.SUBSONIC, Listening.Source.JELLYFIN, Listening.Source.EMBY,
        Listening.Source.PLEX, Listening.Source.LYRION -> Listening.fromCounts((p as PlayCounts).topPlays(env))
        Listening.Source.YTM -> Listening.fromHistory(p.tracks(ctx, MusicProvider.RECENT_ID))
        Listening.Source.APPLE -> (p as AppleMusicProvider).listening(env, period)
    } }
}

/** The web player's Spotify connector, signed in, where the connectors are the full ones. */
private fun spotifyWeb(ctx: Context): SpotifyBridgeProvider? =
    if (!BridgePlugin.full) null else Providers.connectors().firstOrNull { it is SpotifyBridgeProvider && it.isConnected(ctx) } as SpotifyBridgeProvider?

/** The choices on the Hopback page: one Spotify, the official one standing for both when both are connected. */
internal fun wrappedChoices(all: List<Pair<Listening.Source, MusicProvider>>): List<Pair<Listening.Source, MusicProvider>> =
    if (all.any { it.first == Listening.Source.SPOTIFY }) all.filterNot { it.first == Listening.Source.SPOTIFY_WEB } else all

internal fun periodLabel(ctx: Context, p: Listening.Period): String = ctx.getString(when (p) {
    Listening.Period.MONTH -> R.string.discover_wrapped_period_month
    Listening.Period.HALF_YEAR -> R.string.discover_wrapped_period_half
    Listening.Period.YEAR -> R.string.discover_wrapped_period_year
    Listening.Period.RECENT -> R.string.discover_wrapped_eyebrow_recent
    Listening.Period.ALL -> R.string.discover_wrapped_period_all
})

/** The card's eyebrow: the period ("My last 6 months"), or the year for a Wrapped of the playlists ("My 2026 so far"). */
internal fun wrappedEyebrow(ctx: Context, w: Wrapped.Saved): String = when (Listening.Period.of(w.period)) {
    Listening.Period.MONTH -> ctx.getString(R.string.discover_wrapped_eyebrow_month)
    Listening.Period.HALF_YEAR -> ctx.getString(R.string.discover_wrapped_eyebrow_half)
    Listening.Period.YEAR -> ctx.getString(R.string.discover_wrapped_eyebrow_year)
    Listening.Period.RECENT -> ctx.getString(R.string.discover_wrapped_eyebrow_recent)
    Listening.Period.ALL -> ctx.getString(R.string.discover_wrapped_eyebrow_all)
    null -> ctx.getString(R.string.discover_wrapped_eyebrow, w.year)
}

/** Where a Wrapped comes from, said plainly with the service's own name: "From your listening on Last.fm", "From your playlists". */
internal fun wrappedSourceLine(ctx: Context, w: Wrapped.Saved): String =
    w.services.firstOrNull()?.takeIf { w.listening }?.let { ctx.getString(R.string.discover_wrapped_from_listening, it.name) }
        // One service's own library: named, as its card's mark shows it.
        ?: w.services.singleOrNull()?.let { ctx.getString(R.string.discover_wrapped_from_library, it.name) }
        ?: ctx.getString(R.string.discover_wrapped_from_playlists)

/**
 * What the Wrapped is made from: a chip per listening service connected and one for the
 * playlists, then the period the chosen service can tell (a month, six months, a year), or a line
 * saying that one only knows the latest plays.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WrappedSourcePicker(
    sources: List<Pair<Listening.Source, MusicProvider>>,
    chosen: Listening.Source?,
    period: Listening.Period,
    enabled: Boolean,
    onSource: (Listening.Source?) -> Unit,
    onPeriod: (Listening.Period) -> Unit,
    libraries: List<MusicProvider> = emptyList(),
    chosenLibrary: MusicProvider? = null,
    onLibrary: (MusicProvider) -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ToolSection(stringResource(R.string.discover_wrapped_source), hint = stringResource(R.string.discover_wrapped_source_hint)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            sources.forEach { (s, p) ->
                val on = s == chosen && chosenLibrary == null
                FilterChip(
                    selected = on, enabled = enabled, onClick = { onSource(s) },
                    label = { Text(p.brand) },
                    leadingIcon = { ServiceLogo(p, size = 20.dp) },
                    trailingIcon = if (on) ({ Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp)) }) else null,
                )
            }
            // Every other music service: its own playlists and liked songs, that service alone.
            libraries.forEach { p ->
                val on = p.id == chosenLibrary?.id
                FilterChip(
                    selected = on, enabled = enabled, onClick = { onLibrary(p) },
                    label = { Text(p.brand) },
                    leadingIcon = { ServiceLogo(p, size = 20.dp) },
                    trailingIcon = if (on) ({ Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp)) }) else null,
                )
            }
            val on = chosen == null && chosenLibrary == null
            FilterChip(
                selected = on, enabled = enabled, onClick = { onSource(null) },
                label = { Text(stringResource(R.string.discover_wrapped_playlists)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(20.dp)) },
                trailingIcon = if (on) ({ Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp)) }) else null,
            )
        }
        if (chosenLibrary != null) {
            Text(stringResource(R.string.discover_wrapped_library_hint, chosenLibrary.brand), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (chosen != null && chosen.periods.size > 1) {
            ToolSegmented(chosen.periods.map { periodLabel(ctx, it) }, chosen.periods.indexOf(period).coerceAtLeast(0), Modifier.fillMaxWidth(), enabled = enabled) { onPeriod(chosen.periods[it]) }
        } else if (chosen != null) {
            val name = sources.firstOrNull { it.first == chosen }?.second?.brand.orEmpty()
            // A single span: the latest plays, every play a server counted, or a ranking with no span said.
            val hint = when {
                Listening.Period.RECENT in chosen.periods -> R.string.discover_wrapped_recent_hint
                chosen.counts -> R.string.discover_wrapped_all_hint_counts
                else -> R.string.discover_wrapped_all_hint_rank
            }
            Text(stringResource(hint, name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The songs played most, numbered, each with its cover (loaded from the address kept with the Wrapped) and its plays. */
@Composable
internal fun WrappedTopSongs(songs: List<Wrapped.Song>) {
    if (songs.isEmpty()) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ToolSection(stringResource(R.string.discover_wrapped_top_tracks)) {
        songs.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 28.dp))
                Spacer(Modifier.width(8.dp))
                SongCover(s, 48)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.artist.isNotBlank()) Text(s.artist, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (s.plays > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(pluralStringResource(R.plurals.discover_wrapped_plays, s.plays, s.plays), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1)
                }
            }
        }
    }
}

/** A top song's cover, [side] dp wide: the kept address, else (and until it loads) a tile in the song's colours. */
@Composable
private fun SongCover(s: Wrapped.Song, side: Int) {
    var bmp by remember(s.cover) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(s.cover) { if (s.cover.isNotBlank()) bmp = Cards.bitmap(s.cover, side * 3) }
    val b = bmp
    if (b == null) TrackCover(Track(s.title + "|" + s.artist, s.title, listOf(s.artist)), null, side.dp, load = false)
    else androidx.compose.foundation.Image(
        b.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(side.dp).clip(RoundedCornerShape(8.dp)),
    )
}

/**
 * Spotify refused the top songs: the sign-in predates the permission. Said plainly, with a
 * button to sign in again (the user's choice: nothing else changes until they do).
 */
@Composable
internal fun SpotifyScopeNote(onSignIn: () -> Unit) {
    androidx.compose.material3.Surface(Modifier.fillMaxWidth(), shape = ToolCardShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.discover_wrapped_spotify_scope), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            androidx.compose.material3.FilledTonalButton(onClick = onSignIn, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.discover_wrapped_spotify_signin))
            }
        }
    }
}

/**
 * One thing a new Hopback can be made from: a listening [source] read with [provider], one service's own [library],
 * or (neither) the playlists of the services ticked on the page.
 */
internal data class HopbackOption(val source: Listening.Source? = null, val provider: MusicProvider? = null, val library: MusicProvider? = null) {
    val playlists: Boolean get() = source == null && library == null
    fun same(other: HopbackOption): Boolean = source == other.source && library?.id == other.library?.id
}

/**
 * What "Make a new one" offers: the listening services first (as the page's chips: the best first), then each
 * other service's library, then the playlists (when there are services to read), the one used last on top.
 */
internal fun hopbackOptions(
    listening: List<Pair<Listening.Source, MusicProvider>>, libraries: List<MusicProvider>, playlists: Boolean, current: HopbackOption,
): List<HopbackOption> {
    val all = listening.map { (s, p) -> HopbackOption(s, p) } + libraries.map { HopbackOption(library = it) } + listOfNotNull(HopbackOption().takeIf { playlists })
    val first = all.firstOrNull { it.same(current) }
    return listOfNotNull(first) + all.filter { it !== first }
}

/**
 * "Make a new one" from the page's bar: which source to make it from (the one used last on top, ticked), and the
 * period for the services that tell one; picking a source starts it at once. The page's own picker still chooses
 * the same, further down.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun HopbackSourceSheet(
    options: List<HopbackOption>, current: HopbackOption, period: Listening.Period,
    onPick: (HopbackOption, Listening.Period) -> Unit, onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var chosen by remember { mutableStateOf(period) }
    // The periods any of the sources can tell (a month, six months, a year), for one choice above the list.
    val periods = options.mapNotNull { it.source }.flatMap { it.periods }.filter { it.days > 0 }.distinct().sortedBy { it.days }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.hopback_new_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
            )
            if (periods.size > 1) ToolSegmented(
                periods.map { periodLabel(ctx, it) }, periods.indexOf(chosen).coerceAtLeast(0), Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 12.dp),
            ) { chosen = periods[it] }
            options.forEach { o ->
                val on = o.same(current)
                val name = o.provider?.brand ?: o.library?.brand ?: stringResource(R.string.discover_wrapped_playlists)
                val sub = when {
                    o.source != null -> periodLabel(ctx, Listening.period(o.source, chosen))
                    o.library != null -> stringResource(R.string.hopback_new_from_library)
                    else -> null
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .clickable(onClickLabel = name) { onPick(o, chosen) }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val p = o.provider ?: o.library
                    if (p != null) ServiceLogo(p, size = 32.dp) else Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (on) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
