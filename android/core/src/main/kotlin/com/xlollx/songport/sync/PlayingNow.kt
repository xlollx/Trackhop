package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.NowPlaying
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Add the song that is playing": what the connected accounts say is playing now ([NowPlaying]) or, when none says
 * anything, the song played last by those that keep the latest plays. The device itself is never listened to: that
 * would take the access to its notifications, which Trackhop does not ask for.
 */
object PlayingNow {
    /** [track] as [provider] has it; [now]: playing at this moment, else played last, [at] (0: not said); [who]: see [com.xlollx.songport.providers.Playing]. */
    data class Heard(val provider: String, val track: Track, val now: Boolean, val at: Long = 0, val who: String = "")

    data class NotRead(val provider: String, val why: String)

    /** [heard]: what plays now, or the one song played last; [asked]: how many accounts can say; [notRead]: those that did not answer. */
    data class Answer(val heard: List<Heard>, val asked: Int, val notRead: List<NotRead>)

    /** Those of [all] that can say what plays, or what was played last. */
    fun sources(env: Env, all: List<MusicProvider>): List<MusicProvider> =
        all.filter { (it is NowPlaying || it.supportsRecent) && (!it.requiresAuth || it.isConnected(env)) }

    suspend fun read(env: Env, all: List<MusicProvider>): Answer {
        val sources = sources(env, all)
        val notRead = LinkedHashMap<String, String>()
        val now = each(env, sources.filter { it is NowPlaying }, notRead) { p ->
            (p as NowPlaying).nowPlaying(env).filter { it.track.title.isNotBlank() }.map { Heard(p.id, it.track, now = true, who = it.who) }
        }
        // The same song told by two accounts (a server that scrobbles to Last.fm) is one: the one with an id to add comes first.
        val heard = now.sortedBy { h -> all.firstOrNull { it.id == h.provider }?.canCreatePlaylists != true }.distinctBy { SongFinder.songKey(it.track) }
        if (heard.isNotEmpty()) return Answer(heard, sources.size, notRead.map { NotRead(it.key, it.value) })
        val last = each(env, sources.filter { it.supportsRecent && it.id !in notRead }, notRead) { p ->
            listOfNotNull(p.tracks(env, MusicProvider.RECENT_ID).firstOrNull { it.title.isNotBlank() }?.let { Heard(p.id, it, now = false, at = it.addedAt) })
        }
        return Answer(listOfNotNull(last.maxByOrNull { it.at }), sources.size, notRead.map { NotRead(it.key, it.value) })
    }

    /** All asked together, each for a while only: this is looked at with a song playing. */
    private suspend fun each(env: Env, from: List<MusicProvider>, notRead: MutableMap<String, String>, ask: suspend (MusicProvider) -> List<Heard>): List<Heard> = coroutineScope {
        from.map { p ->
            async {
                try {
                    withTimeoutOrNull(askMs) { ask(p) } to env.text("play_no_answer")
                } catch (e: CancellationException) { throw e } catch (e: Exception) { null to (e.message ?: e.javaClass.simpleName) }
            }
        }.awaitAll().flatMapIndexed { i, (got, why) -> got ?: emptyList<Heard>().also { notRead[from[i].id] = why } }
    }

    /** What [add] did: [added], or [already] there; [track] as the service has it. */
    data class Added(val track: Track, val list: String, val already: Boolean)

    /**
     * [heard] into the playlist [playlistId] of [provider], when that service has the same song for sure: a question nobody is there to
     * answer (a script, an assistant) is not guessed.
     */
    suspend fun add(env: Env, heard: Heard, provider: String, playlistId: String): Added {
        val a = SongFinder.adding(env, provider, playlistId, heard.track, heard.provider)
        a.problem?.let { throw ProviderException(it) }
        val service = Providers.byId(provider)
        val t = a.track ?: if (a.already) heard.track else throw ProviderException(env.text("play_not_found", heard.track.toString(), service?.label(env) ?: provider))
        val done = !a.already && SongFinder.add(env, provider, playlistId, t)
        return Added(t, a.list.name, !done)
    }

    internal var askMs = 12_000L
}
