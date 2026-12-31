package com.xlollx.songport.providers

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env

/**
 * What is known here of the services that may take the day of a like ([MusicProvider.likeDateStep]): one that
 * refused it is not asked again until the next sign-in, so no run repeats an error that is known.
 */
internal object LikeDates {
    private const val BOOK = "like_dates"
    private const val TAKEN = "taken"
    private const val REFUSED = "refused"
    /** The service does not know the call, or not for this app, or not with a day in it. A limit or a fault of its own says nothing. */
    private val NO = setOf(400, 403, 404, 405, 410, 422)

    fun refuses(e: ProviderException): Boolean = e.code in NO
    fun refused(ctx: Env, who: String): Boolean = ctx.keyValues(BOOK)[who] == REFUSED
    fun taken(ctx: Env, who: String): Boolean = ctx.keyValues(BOOK)[who] == TAKEN
    fun note(ctx: Env, who: String, taken: Boolean) {
        val kv = ctx.keyValues(BOOK)
        (if (taken) TAKEN else REFUSED).let { if (kv[who] != it) kv[who] = it }
    }
    /** A new sign-in: the app may have another access now. */
    fun forget(ctx: Env, who: String) { ctx.keyValues(BOOK).let { if (it[who] != null) it[who] = "" } }

    /** Trackhop wrote likes with a day of the past on the service of [providerId]: there an old date is no proof that the service changed an entry (sync/SongSwaps). */
    fun wroteOn(ctx: Env, providerId: String): Boolean = taken(ctx, wroteKey(providerId))
    fun wrote(ctx: Env, providerId: String) = note(ctx, wroteKey(providerId), taken = true)
    private fun wroteKey(providerId: String) = "wrote:${FileStore.service(providerId)}"
}
