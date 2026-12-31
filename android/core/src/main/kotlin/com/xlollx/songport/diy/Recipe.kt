package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonElement

/**
 * The do-it-yourself connector: how a music site's own pages ask for the user's playlists and their songs,
 * as data. This file is what its parts agree on: the search for the lists fills a [ListMap], [RecipeFormat]
 * reads and writes a [Recipe], [RecipeRunner] carries it out. Nothing here is a script, and nothing in it is a secret:
 * [Session.headers] has the names only, [local] (the user's own number on the site) stays on the device and in its backup.
 */
data class Recipe(
    /** What the user calls the service. */
    val name: String,
    /** Two capital letters, or "". */
    val country: String = "",
    val site: Site,
    val session: Session = Session(),
    val pace: Pace = Pace(),
    val playlists: ReadCall,
    val tracks: ReadCall,
    /** The songs the user likes, where the site gives them as a list. */
    val liked: ReadCall? = null,
    /** `me.1` to `me.9`: what is this user's alone and a request needs. */
    val local: Map<String, String> = emptyMap(),
) {
    /** Every call it can make, for the page that shows them before a recipe from a file is allowed ([DiyServices.allow]). */
    val calls: List<CallTemplate> get() = listOfNotNull(playlists, tracks, liked).flatMap { listOfNotNull(it.request, it.details?.request) }

    /** [start]: the page the user opened. [hosts]: the only names a call may go to, whole (`api.example.com`, never `*.example.com`). [desktop]: the site as a computer sees it. */
    data class Site(val start: String, val hosts: List<String>, val desktop: Boolean = false)

    /** What a call carries of the user's sign-in: the site's cookies, and the values its own page gives the [headers] of these names (lower case). */
    data class Session(val cookies: Boolean = true, val headers: List<String> = emptyList())

    /** Slower than Trackhop's own pace if it says so, never faster. */
    data class Pace(val everyMs: Long = RecipeLimits.EVERY_MS, val maxCallsPerRun: Int = RecipeLimits.CALLS_PER_RUN)

    companion object {
        /** The newest format this version reads. */
        const val FORMAT = 1
    }
}

/** One thing a recipe reads: the call, and where the list is in its answer. [details]: for a list of songs that is codes only, or some of whose rows are. */
data class ReadCall(val request: CallTemplate, val map: ListMap, val details: Details? = null)

/**
 * The songs behind the codes: rows of [map] with no title (or no artist, where [fields] has it) take what they lack from the row of [list] whose
 * [RowField.ID] is the same as theirs. The order, the [RowField.ENTRY] and the songs listed twice stay those of the first list.
 *
 * With a [request] they come from other calls, made once the first list is whole: each for at most [batch] different codes, which go where it says
 * `{ids}`, put together as [join] says. Without one they stand beside the codes, in the same answer.
 */
data class Details(val list: JsonPath, val fields: Map<RowField, JsonPath>, val request: CallTemplate? = null, val batch: Int = MAX_BATCH, val join: Join = Join.COMMA) {
    /** How several codes are written in one address or one form's value: with this between them, or ([REPEAT], in an address only) the parameter once for each. */
    enum class Join(val key: String) { COMMA(","), SEMICOLON(";"), PIPE("|"), SPACE(" "), REPEAT("repeat") }

    companion object { const val MAX_BATCH = 200 }
}

/**
 * A call with [Placeholder]s in it, written `{offset}`: in the path and the query of [url] (never in the host), in the
 * texts of [json] and in the values of [form]. At most one of [json] and [form], with [Method.POST] only.
 *
 * In [json] a text that is a placeholder and nothing else takes the value's own kind: `"{offset}"` and `"{page}"` become a number,
 * `"{cursor}"` null on the first page, and `"{playlist.id#}"` (with the #) a number where the site wants one.
 * In [url] a parameter that is `{cursor}` and nothing else is left out on the first page.
 * `{ids}`, in the [Details]' own call only: in [json] a text that is nothing else becomes a list of texts, `"{ids#}"` one of numbers.
 */
data class CallTemplate(val method: Method, val url: String, val json: JsonElement? = null, val form: Map<String, String>? = null) {
    enum class Method { GET, POST }
}

/** "This list, these fields, this paging": [list] from the top of the answer, each of [fields] from one of its rows. A row that is a code and nothing else has its [RowField.ID] at `.`. */
data class ListMap(val list: JsonPath, val fields: Map<RowField, JsonPath>, val paging: Paging = Paging.None, val answer: AnswerKind = AnswerKind.JSON)

/** What an answer is. HTML pages, read by selectors, will be another one, with their own paths. */
enum class AnswerKind(val key: String) { JSON("json") }

/** What a row gives, and its name in a recipe. */
enum class RowField(val key: String, internal val ofPlaylist: Boolean, internal val ofTrack: Boolean) {
    /** Text or whole number. */
    ID("id", true, true),
    NAME("name", true, false),
    /** How many songs the site says the playlist has. */
    COUNT("count", true, false),
    TITLE("title", false, true),
    /** One text, or several (`artists[*].name`). */
    ARTISTS("artists", false, true),
    ALBUM("album", false, true),
    /** The length: at most one of these three. "3:45" or "1:02:03" for the last. */
    DURATION_MS("durationMs", false, true),
    DURATION_SEC("durationSec", false, true),
    DURATION_TEXT("durationText", false, true),
    ISRC("isrc", false, true),
    /** The row's own code, different for a song listed twice. */
    ENTRY("entry", false, true),
    /** Whatever else a later request needs of this row: `{playlist.x1}`. */
    X1("x1", true, true),
    X2("x2", true, true),
    X3("x3", true, true),
    ;

    companion object {
        fun of(key: String): RowField? = entries.firstOrNull { it.key == key }
    }
}

/** How the next page is asked for. [total]: how many rows the site says the whole list has. */
sealed interface Paging {
    val total: JsonPath?

    /** The whole list in one answer. */
    data object None : Paging { override val total: JsonPath? get() = null }

    /** `{offset}`: 0, then [size] more at each page. [size]: the rows a full page really has, whatever number the request asks for. */
    data class Offset(val size: Int, override val total: JsonPath? = null) : Paging

    /** `{page}`: [first], then one more at each page. */
    data class Page(val first: Int = 1, val size: Int? = null, override val total: JsonPath? = null) : Paging

    /**
     * `{cursor}`: the value at [next] of the page before. The end is no value there, or false at [more].
     * [param]: where [next] is a whole address, the name of its parameter that is the cursor. [first]: what the first page is
     * asked with, where the site wants something ("0", "*").
     */
    data class Cursor(val next: JsonPath, val more: JsonPath? = null, override val total: JsonPath? = null, val param: String? = null, val first: String? = null) : Paging
}

/** What nobody's recipe may pass. */
object RecipeLimits {
    const val MAX_CHARS = 32 * 1024
    const val MAX_HOSTS = 12
    const val MAX_HEADERS = 12
    const val EVERY_MS = 1_200L
    const val CALLS_PER_RUN = 400
    /** Of one list: with 50 rows a page, 10,000 songs. */
    const val PAGES = 200
    const val ANSWER_BYTES = 5L * 1024 * 1024
    const val ERRORS_IN_A_ROW = 3
    const val PAUSE_MS = 60L * 60 * 1000
    /** A list longer than this is refused, never cut. */
    const val ROWS = 20_000
}
