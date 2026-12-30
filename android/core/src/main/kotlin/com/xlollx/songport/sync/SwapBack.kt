package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import kotlin.math.abs

/**
 * "Put mine back" for a song the service swapped ([SongSwaps]): the version the person had, if the
 * service still has it, goes in the place of the one it put there. Only when the person asks, one song
 * at a time, and it can be undone ([LibraryTools.undoUnplayable]).
 */
object SwapBack {
    enum class Outcome {
        /** Mine is back, and the other one out. */
        DONE,
        /** Mine is back; the other one stays, for this service would take out every copy of it, or none. */
        ADDED,
        /** Mine was there already, or the other one is not there any more: nothing was changed. */
        NOTHING,
        /** The service does not have it any more. Nothing was changed. */
        NOT_THERE,
    }

    /**
     * [song]: what went in. [atEnd]: at the end of the playlist, where this service cannot move songs.
     * [why]: mine is in, and the service failed to take the other one out, with this answer.
     */
    data class Result(val outcome: Outcome, val song: Track? = null, val fix: UnplayableFix? = null, val atEnd: Boolean = false, val why: Exception? = null) {
        /** What came of it, in words; [said]: the app says an answer of the service in its own way. */
        fun words(env: Env, pair: PlaylistNotices.Pair, service: String, said: (Exception) -> String = { it.message.orEmpty() }): String {
            val name = (song ?: pair.was).title
            return when (outcome) {
                Outcome.DONE -> env.text(if (atEnd) "notices_back_end" else "notices_back_done", name) + why?.let { " " + env.text("unplayable_to_do", 1, said(it)).trim() }.orEmpty()
                Outcome.ADDED -> env.text("notices_back_added", name)
                Outcome.NOTHING -> env.text("notices_back_nothing")
                Outcome.NOT_THERE -> env.text("notices_back_not_there", service)
            }
        }
    }

    /**
     * The recording [pair] had, as the service has it now: the very song where it still offers it, else
     * the same recording under another id (out again on another album). Null: not found. Never a version
     * that is only like it.
     */
    suspend fun find(env: Env, provider: MusicProvider, playlistId: String, pair: PlaylistNotices.Pair): Track? {
        val was = pair.was
        // The id is still in the playlist, and what is behind it is the very problem.
        val spent = pair.why == SongSwaps.SERVICE || pair.why == SongSwaps.SAME_ID
        val offer = if (spent) Offer.UNAVAILABLE else provider.offer(env, was.id)
        if (offer == Offer.PLAYABLE) return was
        val found = provider.searchFor(env, was, playlistId)
            .filter { it.available != false && it.id != pair.now.id && (it.id != was.id || offer != Offer.UNAVAILABLE) && same(was, it) }
        found.firstOrNull { it.id == was.id }?.let { return it }
        found.minWithOrNull(compareBy({ it.isrcNorm == null || it.isrcNorm != was.isrcNorm }, { Matcher.titleSimilarity(it.album, was.album) < 0.9 }, { abs(it.durationMs - was.durationMs) }))?.let { return it }
        // A service without a lookup of its own that names the song and says it plays.
        return if (offer == Offer.UNAVAILABLE) null else provider.track(env, was.id)?.takeIf { it.available == true && same(was, it) }
    }

    /** Surely the same recording, where [SongSwaps.sameRecording] is content with "it may be". */
    private fun same(was: Track, other: Track): Boolean = when {
        Matcher.explicitOf(was) == true && Matcher.explicitOf(other) == false -> false
        was.isrcNorm != null && was.isrcNorm == other.isrcNorm && Matcher.idTrusted(was, other) -> true
        else -> SongSwaps.sameSong(was, other) && SongSwaps.sameRecording(was, other) &&
            was.durationMs > 0 && other.durationMs > 0 && Matcher.closeLength(was.durationMs, other.durationMs)
    }

    suspend fun run(env: Env, provider: MusicProvider, playlistId: String, name: String, pair: PlaylistNotices.Pair): Result {
        // As a sync does: one writer at a time, here and on the devices that agree through the server.
        val keys = listOfNotNull(TargetLocks.key(PlaylistRef(provider.id, playlistId)))
        TargetLocks.lockRun(keys)?.let { throw ProviderException(env.text("note_running_elsewhere", it.holder)) }
        try {
            val coordinator = env.targetCoordinator
            return if (coordinator == null) go(env, provider, playlistId, name, pair) else coordinator.holding(keys) { go(env, provider, playlistId, name, pair) }
        } finally {
            TargetLocks.unlockRun(keys)
        }
    }

    private suspend fun go(env: Env, provider: MusicProvider, playlistId: String, name: String, pair: PlaylistNotices.Pair): Result {
        val read = WholeListing.read(env, provider, playlistId, PlaylistHistory.head(env, provider.id, playlistId)?.newest?.count ?: 0, certain = true)
        if (read.gone || !provider.canWrite || (!MusicProvider.isLibrary(playlistId) && read.entry?.ownedByMe != true)) throw ProviderException(env.text("time_machine_cannot"))
        // The entry to take out: with the service's own swap, the person's song is what the playlist lists.
        val outId = if (pair.why == SongSwaps.SERVICE) pair.was.id else pair.now.id
        val at = pair.index.takeIf { read.tracks.getOrNull(it)?.id == outId } ?: read.tracks.indexOfFirst { it.id == outId }
        fun done(r: Result): Result { PlaylistNotices.drop(env, PlaylistNotices.Kind.SWAPPED, provider.id, playlistId, pair.was.id); return r }
        if (at < 0) return done(Result(Outcome.NOTHING))
        val mine = find(env, provider, playlistId, pair) ?: return Result(Outcome.NOT_THERE)
        if (read.tracks.any { it.id == mine.id }) return done(Result(Outcome.NOTHING, mine))
        // Every copy would go where songs are taken out by their id: then the other one stays.
        val single = provider.canRemoveTracks && (provider.removesSingleEntry || read.tracks.count { it.id == outId } == 1)
        // What it was is on the disk before a song goes.
        PlaylistHistory.settle()
        val playlist = read.entry ?: com.xlollx.songport.model.Playlist(playlistId, name)
        val r = LibraryTools.applyHeld(env, provider, playlist, listOf(UnplayableEntry(read.tracks[at], at) to provider.rehydrate(mine)), emptyList(), remove = single, putIn = false)
        TimeMachine.forgetRemovals(env, provider.id, playlistId, setOf(mine.id))
        return done(Result(if (single) Outcome.DONE else Outcome.ADDED, mine, r.fix, r.atEnd, r.why))
    }
}
