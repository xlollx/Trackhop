package com.xlollx.songport.ai

import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import kotlinx.coroutines.CancellationException

/** "Ask the AI" over the results of a song's search, the same in the app and on the server's pages. */
object AskAi {
    /** [found]: the results with its choice first and those of its own searches last. [pick]: the id of the one it takes for the song. [note]: its words. */
    data class Answer(val found: TargetSearch, val pick: String?, val note: String, /** It had neither a choice, nor another search, nor a word. */ val nothing: Boolean)

    /**
     * [ask] is given the results already [seen]; what it would search for instead is looked for with [search], and
     * a search that fails is left out. A link among them is not followed: an album's would add its songs unasked.
     */
    suspend fun over(seen: TargetSearch, ask: suspend (List<Track>) -> AiClient.Suggestion, search: suspend (String) -> TargetSearch): Answer {
        val s = ask(seen.hits.map { it.track })
        val picked = s.match?.let { seen.hits.getOrNull(it - 1) }
        val queries = s.queries.filterNot { "://" in it }
        val more = queries.flatMap { q -> try { search(q).hits } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() } }
        return Answer(seen.copy(hits = (listOfNotNull(picked) + seen.hits + more).distinctBy { it.track.id }), picked?.track?.id, s.note, picked == null && queries.isEmpty() && s.note.isBlank())
    }
}
