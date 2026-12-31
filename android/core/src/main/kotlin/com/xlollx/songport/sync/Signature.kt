package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException

/**
 * "Synced with Trackhop" on the last line of the description of the playlists a sync writes to
 * ([com.xlollx.songport.data.Settings.descriptionSignature], on unless turned off).
 *
 * What it promises:
 *  - What a person wrote is never replaced and never shortened: the sentence goes after it, on a
 *    line of its own ("text", a blank line, the sentence), or alone where there was nothing. A
 *    description is changed only after it was read, and only to what it was plus the sentence; one
 *    that has no room for the sentence, or that cannot be told apart from markup, stays as it is.
 *  - Once: a description that has the sentence is not written again, and each playlist is looked at
 *    once ([FileStore.signedState]): one the sentence was taken from by hand is not signed again.
 *  - Only playlists Trackhop writes to (a sync's target, a playlist a tool made), never a source, and
 *    only on the services that let it read and change a description ([MusicProvider.canSetDescription]);
 *    the others get it when the playlist is made, where they take a description at all.
 *  - A sentence that came with a description copied from a source is not carried over: a playlist
 *    this app signed and then synced from is not signed twice, a two-way pair never hands it back
 *    and forth ([forNewTarget], [stripTrailing]).
 *  - Never a failure of a sync: a refusal, a quota or a lost connection is noted, tried again later.
 */
object Signature {
    /** The sentence, in English whatever the language of the app: it is a signature, and it is searched for. */
    const val SENTENCE = "Synced with Trackhop"

    private const val SEPARATOR = "\n\n"

    /** The sentence anywhere in a description (a word of its own), as this app has written it under its names so far. */
    private val ANYWHERE = Regex("(?<![\\p{L}\\p{N}])Synced with (?:Trackhop|Songport)(?![\\p{L}\\p{N}])")

    /** The sentence at the very end of a description; the older flavours of it too ("Synced with Songport", the preview's name). */
    private val AT_END = Regex("(?<![\\p{L}\\p{N}])Synced with (?:Trackhop(?: Preview)?|Songport)$")

    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** A try that failed for a reason that may pass (the connection, a quota, a busy service) is made again after this long. */
    internal const val RETRY_TRANSIENT_MS = DAY_MS
    /** A playlist the service refused to change (not ours to edit, gone, no room for the sentence) is looked at again after this long. */
    internal const val RETRY_REFUSED_MS = 14 * DAY_MS

    /** Pause between two playlists of [removeAll], so as not to hammer a service. */
    private const val REMOVAL_PAUSE_MS = 300L

    fun enabled(env: Env): Boolean = env.store.data.settings.descriptionSignature

    // ---- Recognising and putting it on ------------------------------------------------------

    /** [text] has the sentence somewhere: whatever else is said around it, it is not added again. */
    fun has(text: String): Boolean = ANYWHERE.containsMatchIn(text)

    /**
     * [text] without the sentence at its end and the blank space before it; null when the sentence is
     * not at the end. Only a trailing sentence goes: one in the middle of a text is the person's.
     */
    fun stripTrailing(text: String): String? {
        val trimmed = text.trimEnd()
        val m = AT_END.find(trimmed) ?: return null
        return trimmed.substring(0, m.range.first).trimEnd()
    }

    /** [own] with the sentence on a line of its own after it; the sentence alone where [own] is empty. */
    fun sign(own: String): String = if (own.isBlank()) SENTENCE else own.trimEnd() + SEPARATOR + SENTENCE

    // ---- Playlists that are made ------------------------------------------------------------

    /** The description of a playlist a tool makes by itself (an AI playlist, a mix, a shared one): the sentence, or none when it is turned off. */
    fun forNew(env: Env): String = if (enabled(env)) SENTENCE else ""

    /**
     * The description of a playlist a sync makes, from the description its source has ([raw], as the
     * source gives it): the source's text, without a sentence of ours it carries, and the sentence
     * after it where there is room. A source with none gives the sentence alone. Where it is turned
     * off, the text only: the sentence is not carried over either.
     */
    fun forNewTarget(env: Env, dst: MusicProvider, raw: String?): String {
        val own = MusicProvider.plainDescription(raw?.let { stripTrailing(it) ?: it })
        if (!enabled(env)) return own
        val signed = sign(own)
        return if (dst.takesDescription(signed)) signed else own
    }

    /**
     * A playlist was made on [provider] with [description]: when that has the sentence, it is noted, so
     * the playlist is not signed again and "Remove the sentence from my playlists" finds it.
     */
    fun noteCreated(env: Env, provider: MusicProvider, playlistId: String, description: String) {
        WholeAccount.noteMade(env, provider.id, playlistId)
        if (!provider.canSetDescription || MusicProvider.isLibrary(playlistId) || !has(description)) return
        runCatching { env.store.putSigned(provider.id, playlistId, System.currentTimeMillis()) }
    }

    // ---- Playlists that exist ---------------------------------------------------------------

    /** What to do with a description read from a service. */
    internal sealed interface Step {
        /** It has the sentence. */
        object Present : Step
        /** It stays as it is: [why] (for the log). */
        class Leave(val why: String) : Step
        /** Written, whole: the person's text, then the sentence. */
        class Write(val text: String) : Step
    }

    /** [raw], a description of a playlist of [p] as [MusicProvider.playlistDescription] gave it, and what to do with it. */
    internal fun plan(p: MusicProvider, raw: String): Step {
        if (has(raw)) return Step.Present
        val own = p.writableDescription(raw) ?: return Step.Leave("the description has markup that would not come back as it is")
        val text = sign(own)
        if (!p.takesDescription(text)) return Step.Leave("no room for the sentence")
        return Step.Write(text)
    }

    /** What [FileStore.signedState] says: 0 nothing yet; > 0 settled for good; < 0 failed, to be tried again from the figure's absolute value. */
    private fun due(state: Long, now: Long): Boolean = state == 0L || (state < 0 && now >= -state)

    /** How long after a failure [e] the next try waits: a refusal of the request itself (4xx, but a busy service) is not worth asking again soon. */
    private fun retryAfter(e: Throwable): Long {
        val code = (e as? ProviderException)?.code ?: 0
        return if (code in 400..499 && code != 408 && code != 429) RETRY_REFUSED_MS else RETRY_TRANSIENT_MS
    }

    /**
     * After a run of [job] that went through: the sentence on its target, once. Quiet: it reads the
     * description and writes at most once per playlist, and a failure only delays the next try; it
     * never makes the sync fail.
     */
    suspend fun signTarget(env: Env, job: SyncJob, dst: MusicProvider, now: Long = System.currentTimeMillis()) {
        val id = job.target.playlistId ?: return
        if (job.starsOnly || !enabled(env) || MusicProvider.isLibrary(id) || !dst.canSetDescription || !dst.canWrite) return
        if (!due(env.store.signedState(dst.id, id), now)) return
        try {
            val raw = dst.playlistDescription(env, id)
            if (raw == null) {
                env.store.putSigned(dst.id, id, -(now + RETRY_TRANSIENT_MS))
                env.log("signature", "${job.name}: the description of the target could not be read, the sentence waits")
                return
            }
            when (val step = plan(dst, raw)) {
                Step.Present -> env.store.putSigned(dst.id, id, now)
                is Step.Leave -> {
                    env.store.putSigned(dst.id, id, -(now + RETRY_REFUSED_MS))
                    env.log("signature", "${job.name}: target left as it is: ${step.why}")
                }
                is Step.Write -> {
                    dst.setDescription(env, id, step.text)
                    env.store.putSigned(dst.id, id, now)
                    env.log("signature", "${job.name}: the sentence is on the target now")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { env.store.putSigned(dst.id, id, -(now + retryAfter(e))) }
            env.log("signature", "${job.name}: the sentence was not added: ${e.message?.take(160)}")
        }
    }

    // ---- Taking it away ---------------------------------------------------------------------

    /**
     * What [removeAll] did, in playlists: [removed] had the sentence at the end and have lost it;
     * [without] had none; [failed] could not be read or changed (a refusal, no connection); [skipped]
     * are on a service that does not let Trackhop change a description, or that is not connected.
     */
    data class Removal(val removed: Int = 0, val without: Int = 0, val failed: Int = 0, val skipped: Int = 0)

    /**
     * "Remove the sentence from my playlists": turns the setting off (a sentence taken away is not put
     * back by the next sync), then goes through every playlist Trackhop has written to or made (the
     * targets of the syncs, the one-off transfers included, and the ones noted when they were made),
     * and takes the sentence off the end of the description of those that carry it. Nothing else in a
     * description is touched: what comes before the sentence is written back as it was read, and a
     * description that was only the sentence becomes empty.
     */
    suspend fun removeAll(env: Env, pauseMs: Long = REMOVAL_PAUSE_MS, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Removal {
        env.store.updateSettings { it.copy(descriptionSignature = false) }
        val data = env.store.data
        val places = LinkedHashSet<Pair<String, String>>()
        for (j in data.jobs) j.target.playlistId?.let { places += j.target.provider to it }
        for (k in data.signed.keys) k.substringBefore('|').takeIf { it.isNotEmpty() }?.let { places += it to k.substringAfter('|') }
        places.removeAll { it.second.isEmpty() || MusicProvider.isLibrary(it.second) }
        var removed = 0
        var without = 0
        var failed = 0
        var skipped = 0
        val taken = ArrayList<String>()
        var done = 0
        onProgress(0, places.size)
        for ((providerId, playlistId) in places) {
            val p = Providers.byId(providerId)
            if (p == null || !p.canSetDescription || !p.canWrite || !p.isConnected(env)) {
                skipped++
            } else {
                try {
                    val raw = p.playlistDescription(env, playlistId)
                    val own = raw?.let { p.writableDescription(it) }
                    val rest = own?.let { stripTrailing(it) }
                    when {
                        raw == null -> failed++
                        own == null -> if (has(raw)) failed++ else without++
                        rest == null -> without++
                        else -> {
                            // "" included: a description that was only the sentence is emptied, not left with it.
                            p.setDescription(env, playlistId, rest)
                            removed++
                            taken += FileStore.signedKey(providerId, playlistId)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    env.log("signature", "$providerId: the sentence was not taken off a playlist: ${e.message?.take(160)}")
                }
                if (pauseMs > 0) kotlinx.coroutines.delay(pauseMs)
            }
            onProgress(++done, places.size)
        }
        // Forgotten, not settled: turned on again later, a playlist it was taken from is signed anew.
        env.store.forgetSigned(taken)
        env.log("signature", "taken off: $removed playlists, none on $without, failed $failed, not possible on $skipped")
        return Removal(removed, without, failed, skipped)
    }
}
