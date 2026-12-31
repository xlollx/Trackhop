package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer

/**
 * A song that left a playlist kept equal with others: taken out by the person, or gone because its
 * service no longer has it (a server whose file was deleted, moved or not mounted, a catalogue that
 * withdrew it)? Only the first is a removal, so the service is asked for the song itself.
 */
internal object GoneSongs {
    /** [HAS]: still there, the person took it out. [LOST]: no longer there. [UNSAID]: no answer. [LATER]: not asked in this run, too many are. [FAILED]: the question failed, which is no answer: asked again by the next run. */
    enum class Word { HAS, LOST, UNSAID, LATER, FAILED }

    /** The most songs a streaming service, asked one by one, is asked about in a run. */
    const val ASKED_PER_RUN = 50

    /** A personal server: its songs come and go with its files, so one that it does not speak of is not taken for removed. */
    fun isServer(p: MusicProvider): Boolean = p.losesIds || Wanted.isServer(p.id)

    /** What [p] says of each of [ids]. A lookup that fails never fails the run; [ends] tells a failure that the next ones would repeat. */
    suspend fun ask(env: Env, p: MusicProvider, ids: Collection<String>, ends: (Exception) -> Boolean): Map<String, Word> {
        val asked = ids.distinct()
        val out = LinkedHashMap<String, Word>()
        fun failed(e: Exception) = env.log("engine", "${p.displayName}: songs that left the playlist not looked up: ${e.message?.take(160)}")
        suspend fun together(some: List<String>): Boolean {
            val lost = try { p.lostIds(env, some) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                failed(e)
                // A server's silence is told and kept as such; it asks for all its songs at once.
                if (!isServer(p)) some.associateWithTo(out) { Word.FAILED }
                null
            } ?: return false
            some.associateWithTo(out) { if (it in lost) Word.LOST else Word.HAS }
            return true
        }
        if (isServer(p)) {
            for ((i, some) in asked.take(LostMatches.MAX_CHECKED).chunked(ASKED_PER_RUN).withIndex()) {
                if (i > 0) kotlinx.coroutines.delay(LostMatches.PACE_MS)
                if (!together(some)) break
            }
        } else for ((i, id) in asked.withIndex()) {
            if (i >= ASKED_PER_RUN) { asked.drop(i).associateWithTo(out) { Word.LATER }; break }
            if (i > 0 && p.searchSpacingMs > 0) kotlinx.coroutines.delay(p.searchSpacingMs)
            val said = try { p.offer(env, id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                failed(e)
                if (ends(e)) { asked.drop(i).associateWithTo(out) { Word.FAILED }; break }
                out[id] = Word.FAILED
                continue
            }
            // No lookup of one song: the service may still tell of several at once.
            if (said == null) { together(asked.drop(i).take(ASKED_PER_RUN)); break }
            out[id] = when (said) { Offer.PLAYABLE -> Word.HAS; Offer.UNAVAILABLE -> Word.LOST; Offer.UNKNOWN -> Word.UNSAID }
        }
        return asked.associateWith { out[it] ?: Word.UNSAID }
    }

    /** The word on a song listed under [ids]: there under one of them, it is there. */
    fun of(ids: Collection<String>, words: Map<String, Word>): Word {
        val said = ids.map { words[it] ?: Word.UNSAID }
        return when {
            Word.HAS in said -> Word.HAS
            said.isNotEmpty() && said.all { it == Word.LOST } -> Word.LOST
            Word.FAILED in said -> Word.FAILED
            Word.LATER in said -> Word.LATER
            else -> Word.UNSAID
        }
    }
}
