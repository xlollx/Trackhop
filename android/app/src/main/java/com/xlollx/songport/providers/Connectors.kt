package com.xlollx.songport.providers

import android.content.Context
import com.xlollx.songport.providers.Providers.Factory

/**
 * The connectors of the Android app, in the order the service picker shows them: the engine's,
 * with the web connectors (built in, or through a plugin app) next to their official route.
 * SoundCloud is one service: the account (web connector) and the public links it has always read,
 * which the builds without built-in connectors reach only through a plugin (see [linkProvider]).
 */
fun installConnectors() = Providers.install(
    listOfNotNull(
        Factory(SpotifyProvider.SERVICE) { SpotifyProvider(it) },
        Factory(SpotifyBridgeProvider.SERVICE) { SpotifyBridgeProvider(it) },
        Factory(AppleMusicProvider.SERVICE) { AppleMusicProvider(it) },
        Factory(AppleBridgeProvider.SERVICE) { AppleBridgeProvider(it) },
        Factory(YouTubeBridgeProvider.SERVICE) { YouTubeBridgeProvider(it) },
        Factory(YouTubeProvider.SERVICE) { YouTubeProvider(it) },
        Factory(AmazonBridgeProvider.SERVICE) { AmazonBridgeProvider(it) },
        Factory(TidalProvider.SERVICE) { TidalProvider(it) },
        Factory(IBroadcastProvider.SERVICE) { IBroadcastProvider(it) },
        Factory(DeezerProvider.SERVICE) { DeezerProvider(it) },
        Factory(DeezerBridgeProvider.SERVICE) { DeezerBridgeProvider(it) },
        Factory(JamendoProvider.SERVICE) { JamendoProvider(it) },
        Factory(AudiusProvider.SERVICE) { AudiusProvider(it) },
        // LiveOne, Anghami, Qobuz, Gaana, Audiomack and QQ Music have no official route: built in, or (Google Play) through a plugin that has them.
        Factory(LiveOneBridgeProvider.SERVICE) { LiveOneBridgeProvider(it) },
        Factory(AnghamiBridgeProvider.SERVICE) { AnghamiBridgeProvider(it) },
        Factory(QobuzBridgeProvider.SERVICE) { QobuzBridgeProvider(it) },
        Factory(GaanaBridgeProvider.SERVICE) { GaanaBridgeProvider(it) },
        Factory(AudiomackBridgeProvider.SERVICE) { AudiomackBridgeProvider(it) },
        Factory(QqMusicBridgeProvider.SERVICE) { QqMusicBridgeProvider(it) },
        Factory(com.xlollx.songport.sync.SoundCloudPublic.SERVICE) { SoundCloudBridgeProvider(it) },
        // Tunefind with an account (favourites, followed titles): built in only, never offered on Google Play.
        Factory(TunefindBridgeProvider.SERVICE) { TunefindBridgeProvider(it) }.takeIf { BridgePlugin.builtIn },
        Factory(SubsonicProvider.SERVICE) { SubsonicProvider(it) },
        Factory(KoelProvider.SERVICE) { KoelProvider(it) },
        Factory(FunkwhaleProvider.SERVICE) { FunkwhaleProvider(it) },
        Factory(SynologyProvider.SERVICE) { SynologyProvider(it) },
        Factory(JellyfinProvider.SERVICE) { JellyfinProvider(it) },
        Factory(EmbyProvider.SERVICE) { EmbyProvider(it) },
        Factory(PlexProvider.SERVICE) { PlexProvider(it) },
        Factory(LyrionProvider.SERVICE) { LyrionProvider(it) },
        Factory(MopidyProvider.SERVICE) { MopidyProvider(it) },
        Factory(KodiProvider.SERVICE) { KodiProvider(it) },
        Factory(MalojaProvider.SERVICE) { MalojaProvider(it) },
        Factory(LastFmProvider.SERVICE) { LastFmProvider(it) },
        Factory(LibreFmProvider.SERVICE) { LibreFmProvider(it) },
        Factory(ListenBrainzProvider.SERVICE) { ListenBrainzProvider(it) },
        Factory(AlbumsGeneratorProvider.SERVICE) { AlbumsGeneratorProvider(it) },
        // Games (2.3): osu!'s official API and the public ScoreSaber/BeatLeader APIs, so in every build.
        Factory(OsuProvider.SERVICE) { OsuProvider(it) },
        Factory(BeatSaberProvider.SERVICE) { BeatSaberProvider(it) },
        Factory(CloneHeroProvider.SERVICE) { CloneHeroProvider(it) },
        Factory(KkboxProvider.SERVICE) { KkboxProvider(it) },
        // A radio station, one connector per station (2.2): titles the station sends, so in every build.
        Factory(com.xlollx.songport.sync.RadioConnectors.SERVICE) { RadioProvider(it) },
    ) + BuiltIn.ownConnectors(),
    // The read-only link sources with no official route (NetEase Cloud Music, QQ Music, Anghami, JioSaavn, Gaana): read
    // here by the builds that carry unofficial connectors; on Google Play only through a plugin that
    // relays their requests (PluginRelay), and not offered without one.
    // A playlist file kept online (2.2) is no service at all: in every build.
    singletons = listOf(LocalFilesProvider, ChartsProvider, ShazamProvider, PlaylistUrlProvider, NeteaseProvider, AnghamiProvider, QqMusicProvider, JioSaavnProvider, GaanaProvider, TunefindProvider),
)

/**
 * The connector a pasted playlist link of [providerId] opens with in this build, or null: a service
 * that only a plugin serves (SoundCloud in the Google Play build) is no link this build can use
 * until a plugin serves it.
 */
fun linkProvider(ctx: Context, providerId: String): MusicProvider? =
    Providers.byId(providerId)?.takeIf { !it.pluginBased || BridgePlugin.builtIn || it.isConfigured(ctx) }

/** A source whose own error (a private set) is all there is to say about a pasted link: shown at once. */
fun MusicProvider.reportsLinkErrors(playlistId: String): Boolean =
    linkOnly || com.xlollx.songport.plugins.PluginSources.isPlugin(serviceId) || (serviceId == com.xlollx.songport.sync.SoundCloudPublic.SERVICE && SoundCloudAccountProvider.isPage(playlistId))
