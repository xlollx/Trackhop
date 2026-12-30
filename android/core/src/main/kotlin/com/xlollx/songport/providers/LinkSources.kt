package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Relay
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.AnghamiPublic
import com.xlollx.songport.sync.AwaPublic
import com.xlollx.songport.sync.GaanaPublic
import com.xlollx.songport.sync.JioSaavnPublic
import com.xlollx.songport.sync.LineMusicPublic
import com.xlollx.songport.sync.MiguPublic
import com.xlollx.songport.sync.NeteasePublic
import com.xlollx.songport.sync.QqMusicPublic
import com.xlollx.songport.sync.TunefindPublic

/**
 * The read-only, link-only sources: a public playlist of a service Trackhop has no account route
 * for, read from a pasted link as [SoundCloudProvider] reads a set. No login and no writing, so
 * nothing of the user's is ever at stake there. Installed by the builds that carry unofficial
 * connectors (not Google Play's, not the Microsoft Store's).
 */
abstract class LinkSource : MusicProvider {
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val linkOnly = true
    override val searchParallelism = 1

    override fun label(ctx: Env): String = ctx.text("${serviceId}_label")
    /** Always where these sources run here; on Google Play, while a plugin makes their requests ([Relay]). */
    override fun isConfigured(ctx: Env) = Relay.available(ctx)
    override fun isConnected(ctx: Env) = Relay.available(ctx)
    override val pluginBased: Boolean get() = Relay.throughPlugin
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    /** Nothing to list: the source is always a pasted link. */
    override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()
    override fun canRead(ctx: Env, playlistId: String) = !MusicProvider.isLibrary(playlistId) && Relay.available(ctx)

    /** Never a destination, so never searched or written. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", displayName))
}

/** NetEase Cloud Music (网易云音乐): public playlists from a music.163.com link. */
object NeteaseProvider : LinkSource() {
    override val serviceId = NeteasePublic.SERVICE
    override val displayName = "NetEase Cloud Music"
    override val brandColor = 0xFFC20C0C
    override val noteName = "provider_note_netease"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: NeteasePublic.NotPublic) {
        throw ProviderException(ctx.text("netease_not_public"), e, 404)
    } catch (e: NeteasePublic.Changed) {
        throw ProviderException(ctx.text("netease_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) { NeteasePublic.tracks(playlistId) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { NeteasePublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { NeteasePublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${NeteasePublic.SITE}/#/search/m/?s=${Http.enc(query)}&type=1"
}

/** QQ Music: public playlists (歌单) from a y.qq.com link. */
object QqMusicProvider : LinkSource() {
    override val serviceId = QqMusicPublic.SERVICE
    override val displayName = "QQ Music"
    override val brandColor = 0xFF31C27C
    override val noteName = "provider_note_qqmusic"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: QqMusicPublic.NotPublic) {
        throw ProviderException(ctx.text("qqmusic_not_public"), e, 404)
    } catch (e: QqMusicPublic.Changed) {
        throw ProviderException(ctx.text("qqmusic_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) { QqMusicPublic.tracks(playlistId) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { QqMusicPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { QqMusicPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${QqMusicPublic.SITE}/n/ryqq/search?w=${Http.enc(query)}&t=song"
}

/** Anghami: public playlists from a link, read-only, no account (sync/AnghamiPublic). */
object AnghamiProvider : LinkSource() {
    override val serviceId = AnghamiPublic.SERVICE
    override val displayName = "Anghami"
    override val brandColor = 0xFF8D3DEB
    override val noteName = "provider_note_anghami"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: AnghamiPublic.NotPublic) {
        throw ProviderException(ctx.text("anghami_not_public"), e, 404)
    } catch (e: AnghamiPublic.Changed) {
        throw ProviderException(ctx.text("anghami_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) {
        AnghamiPublic.tracks(playlistId).also { notGiven[playlistId] = it.missing }.songs
    }
    override val givesInParts = true
    private val notGiven = java.util.concurrent.ConcurrentHashMap<String, Int>()
    override fun leftOut(playlistId: String): Int = notGiven[playlistId] ?: 0
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { AnghamiPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { AnghamiPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${AnghamiPublic.SITE}/search/${Http.enc(query)}"
}

/** JioSaavn: public playlists, albums and songs from a link, read-only, no account (sync/JioSaavnPublic). */
object JioSaavnProvider : LinkSource() {
    override val serviceId = JioSaavnPublic.SERVICE
    override val displayName = "JioSaavn"
    override val brandColor = 0xFF2BC5B4
    override val noteName = "provider_note_jiosaavn"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: JioSaavnPublic.NotPublic) {
        throw ProviderException(ctx.text("jiosaavn_not_public"), e, 404)
    } catch (e: JioSaavnPublic.Changed) {
        throw ProviderException(ctx.text("jiosaavn_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) { JioSaavnPublic.tracks(playlistId) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { JioSaavnPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { JioSaavnPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${JioSaavnPublic.SITE}/search/song/${Http.enc(query)}"
}

/** Gaana: public playlists from a link, read-only, no account (sync/GaanaPublic). */
object GaanaProvider : LinkSource() {
    override val serviceId = GaanaPublic.SERVICE
    override val displayName = "Gaana"
    override val brandColor = 0xFFE72C30
    override val noteName = "provider_note_gaana"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: GaanaPublic.NotPublic) {
        throw ProviderException(ctx.text("gaana_not_public"), e, 404)
    } catch (e: GaanaPublic.Changed) {
        throw ProviderException(ctx.text("gaana_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) { GaanaPublic.tracks(playlistId) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { GaanaPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { GaanaPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${GaanaPublic.SITE}/search/${Http.enc(query)}"
}

/**
 * Tunefind: the songs of a show, season, episode, film or game from its page's link, read-only, no
 * account (sync/TunefindPublic). The songs carry the store links the page gives, a strong hint
 * for a destination that is one of those services.
 */
object TunefindProvider : LinkSource() {
    override val serviceId = TunefindPublic.SERVICE
    override val displayName = "Tunefind"
    override val brandColor = 0xFF1DB6A8
    override val noteName = "provider_note_tunefind"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: TunefindPublic.NotPublic) {
        throw ProviderException(ctx.text("tunefind_not_public"), e, 404)
    } catch (e: TunefindPublic.Blocked) {
        throw ProviderException(ctx.text("tunefind_blocked"), e)
    } catch (e: TunefindPublic.Changed) {
        throw ProviderException(ctx.text("tunefind_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) { TunefindPublic.tracks(playlistId) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { TunefindPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { TunefindPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${TunefindPublic.SITE}/search?q=${Http.enc(query)}"
}

/** LINE MUSIC: public playlists from a link, read-only, no account (sync/LineMusicPublic). Not in the store builds at all. */
object LineMusicProvider : LinkSource() {
    override val serviceId = LineMusicPublic.SERVICE
    override val displayName = "LINE MUSIC"
    override val brandColor = 0xFF06C755
    override val noteName = "provider_note_linemusic"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: LineMusicPublic.NotPublic) {
        throw ProviderException(ctx.text("linemusic_not_public"), e, 404)
    } catch (e: LineMusicPublic.Changed) {
        throw ProviderException(ctx.text("linemusic_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) {
        LineMusicPublic.tracks(playlistId).also { notGiven[playlistId] = it.missing }.songs
    }
    private val notGiven = java.util.concurrent.ConcurrentHashMap<String, Int>()
    override fun leftOut(playlistId: String): Int = notGiven[playlistId] ?: 0
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { LineMusicPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { LineMusicPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${LineMusicPublic.SITE}/webapp/search?query=${Http.enc(query)}"
}

/** AWA: public playlists from a link, read-only, no account (sync/AwaPublic): the first 200 songs, all its page lists. Not in the store builds at all. */
object AwaProvider : LinkSource() {
    override val serviceId = AwaPublic.SERVICE
    override val displayName = "AWA"
    override val brandColor = 0xFF111111
    override val noteName = "provider_note_awa"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: AwaPublic.NotPublic) {
        throw ProviderException(ctx.text("awa_not_public"), e, 404)
    } catch (e: AwaPublic.Changed) {
        throw ProviderException(ctx.text("awa_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) {
        AwaPublic.tracks(playlistId).also { notGiven[playlistId] = it.missing }.songs
    }
    override val givesInParts = true
    private val notGiven = java.util.concurrent.ConcurrentHashMap<String, Int>()
    override fun leftOut(playlistId: String): Int = notGiven[playlistId] ?: 0
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { AwaPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { AwaPublic.version(playlistId) }.getOrNull()
}

/** Migu Music (咪咕音乐): public playlists (歌单) from a link, read-only, no account (sync/MiguPublic). Not in the store builds at all. */
object MiguProvider : LinkSource() {
    override val serviceId = MiguPublic.SERVICE
    override val displayName = "Migu Music"
    override val brandColor = 0xFFE4007F
    override val noteName = "provider_note_migu"

    private suspend fun <T> reading(ctx: Env, block: suspend () -> T): T = try {
        block()
    } catch (e: MiguPublic.NotPublic) {
        throw ProviderException(ctx.text("migu_not_public"), e, 404)
    } catch (e: MiguPublic.Changed) {
        throw ProviderException(ctx.text("migu_changed"), e)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading(ctx) {
        MiguPublic.tracks(playlistId).also { notGiven[playlistId] = it.missing }.songs
    }
    private val notGiven = java.util.concurrent.ConcurrentHashMap<String, Int>()
    override fun leftOut(playlistId: String): Int = notGiven[playlistId] ?: 0
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = reading(ctx) { MiguPublic.info(playlistId) }
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = runCatching { MiguPublic.version(playlistId) }.getOrNull()
    override fun webSearchUrl(ctx: Env, query: String): String = "${MiguPublic.SITE}/v5/#/playlist?search=${Http.enc(query)}&playlistType=ordinary"
}
