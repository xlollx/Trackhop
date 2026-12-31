package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedGroups
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * The target's description goes on following the source's after the playlist was made ([SyncJob.followDescription], off unless asked for).
 *
 * What it promises:
 *  - Only a text Trackhop put there is ever replaced. What was written is remembered; when the target says anything else, a person
 *    wrote it: it stays, the sync says so once and stops. Turned off and on again, it looks anew.
 *  - A target Trackhop has written nothing on yet is taken over only where it is empty or already has the source's text. That text
 *    is never a person's change, whatever was noted: a second device wrote it, or a write whose answer was lost.
 *  - A source with no description, or whose service does not give it, changes nothing: the target is never emptied.
 *  - "Synced with Trackhop" stays as it was: kept where the target has it, not put back where it was taken off (see [Signature]).
 *  - One side leads: in a two-way pair its first half; of two syncs that write to one playlist, the first that wrote.
 *  - Never a failure of a sync: a refusal, a quota or a lost connection is noted in the log and tried again later.
 */
object DescriptionFollow {
    /**
     * What a sync knows of its target's description. [target], [source]: the playlists it is about. [text]: the source's text last
     * dealt with, null before the first. [sent], [seen]: what was written and how the service gave it back, without the sentence.
     * [before]: the same two of the write before that one, which a service that is slow to change may still show.
     * [stopped]: a person wrote there. [waitUntil]: a try failed, none before this time.
     */
    @Serializable
    data class State(
        val target: String, val source: String, val text: String? = null, val sent: String? = null, val seen: String? = null,
        val stopped: Boolean = false, val waitUntil: Long = 0, val before: List<String> = emptyList(),
    )

    /** Whether a sync from [source] to [target] may have the choice: both are playlists, and the target's service lets a description be read and changed. [half]: the reverse half of a pair. */
    fun offered(source: MusicProvider?, sourceId: String?, target: MusicProvider?, targetId: String?, half: Boolean = false): Boolean =
        !half && source != null && target != null && target.canSetDescription && target.canWrite &&
            !MusicProvider.isLibrary(sourceId.orEmpty()) && !MusicProvider.isLibrary(targetId.orEmpty())

    fun offered(job: SyncJob): Boolean = !job.starsOnly && !job.oneOff && job.radio == null && SharedGroups.sharedSide(job) == null &&
        offered(Providers.byId(job.source.provider), job.source.playlistId, Providers.byId(job.target.provider), job.target.playlistId, job.twin && job.linkedJobId != null)

    /** [d] without what is known for syncs that are gone or no longer follow: turned on again, one starts anew. */
    fun tidy(d: StoreData): StoreData {
        if (d.descriptions.isEmpty()) return d
        val on = d.jobs.mapNotNullTo(HashSet()) { j -> j.id.takeIf { j.followDescription } }
        return if (d.descriptions.keys.all { it in on }) d else d.copy(descriptions = d.descriptions.filterKeys { it in on })
    }

    /** One line, as the service's page shows it: services change the spaces, the line ends and the signs of markup. */
    private fun plain(text: String?) = MusicProvider.plainDescription(text, Int.MAX_VALUE)
    private fun own(text: String?) = plain(text?.let { Signature.stripTrailing(it) ?: it })

    /** After a run of [job] that went through. Answers the line for the report when it has just stopped; null otherwise. */
    suspend fun follow(env: Env, job: SyncJob, src: MusicProvider, dst: MusicProvider, now: Long = System.currentTimeMillis()): String? {
        if (!job.followDescription || !offered(job)) return null
        val from = job.source.playlistId ?: return null
        val to = job.target.playlistId ?: return null
        val target = FileStore.signedKey(dst.id, to)
        val source = FileStore.signedKey(src.id, from)
        val fresh = State(target, source)
        val state = env.store.data.descriptions[job.id]?.takeIf { it.target == target && it.source == source } ?: fresh
        if (state.stopped || now < state.waitUntil) return null
        val last = listOfNotNull(state.seen, state.sent).distinct()
        // The text on its way to the service, until it has answered: with the answer lost, it may have arrived.
        var going: String? = null
        fun save(s: State) = env.store.update { d -> tidy(d.copy(descriptions = d.descriptions + (job.id to s))) }
        try {
            val given = src.playlistInfo(env, from).description.let { Signature.stripTrailing(it) ?: it }
            val text = MusicProvider.plainDescription(given, dst.descriptionLimit)
            if (text.isBlank() || text == state.text) return null
            if (env.store.data.descriptions.any { (id, s) -> id != job.id && s.target == target && !s.stopped && s.text != null }) {
                env.log("description", "${job.name}: another sync keeps this playlist's description, left to it")
                return null
            }
            val raw = dst.playlistDescription(env, to) ?: return null
            val there = own(raw)
            // The source's text now, whole or as it is copied when the playlist is made ([Signature.forNewTarget]); or one of ours.
            val ours = there == plain(text) || there == plain(MusicProvider.plainDescription(given)) || (state.text == null && there.isEmpty()) ||
                (listOfNotNull(state.sent, state.seen) + state.before).any { there == plain(it) }
            if (!ours) {
                save(state.copy(stopped = true))
                env.log("description", "${job.name}: the target has a description of its own, not touched")
                return env.text("note_description_yours", dst.displayName)
            }
            if (there == plain(text)) { save(state.copy(text = text, sent = text, seen = there, before = last)); return null }
            val signed = Signature.sign(text).takeIf { Signature.has(raw) && dst.takesDescription(it) }
            val whole = signed ?: text
            // Refused for more than its length: it waits for the source's next one.
            if (!dst.takesDescription(whole)) { save(state.copy(text = text)); return null }
            going = text
            dst.setDescription(env, to, whole)
            val written = state.copy(text = text, sent = text, seen = text, waitUntil = 0, before = last)
            save(written)
            going = null
            env.log("description", "${job.name}: the target has the source's new description")
            // As the service gives it back: it may write a sign its own way. An answer from before the change says nothing.
            runCatching { dst.playlistDescription(env, to) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                ?.let { own(it) }?.takeIf { it.isNotEmpty() && it != there }?.let { save(written.copy(seen = it)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val wait = now + Signature.retryAfter(e)
            save(going?.let { state.copy(sent = it, before = last, waitUntil = wait) } ?: state.copy(waitUntil = wait))
            env.log("description", "${job.name}: the description was not changed: ${(e as? ProviderException)?.message?.take(160) ?: e.javaClass.simpleName}")
        }
        return null
    }
}
