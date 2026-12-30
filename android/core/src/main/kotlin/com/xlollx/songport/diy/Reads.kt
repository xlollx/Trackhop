package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Which calls only read. A service of the user's is only ever read, so nothing else is found, kept or sent: a GET that does not call
 * itself an action, or a POST that carries GraphQL queries and nothing but queries. Asked by the search, by [RecipeFormat] and, on what is about to leave, by [RecipeRunner].
 */
internal object Reads {
    fun only(a: Asked): Boolean = a.call.let { c -> only(c.method, c.url, if (a.body == Asked.Body.JSON) Asked.inside(c.body!!) else null, if (a.body == Asked.Body.FORM) form(c.body!!.trim()) else null, a.body != Asked.Body.NONE) }

    fun only(q: CallTemplate): Boolean = only(q.method.name, q.url, q.json, q.form, q.json != null || q.form != null)

    /** As it leaves: [body] with everything in its place. */
    fun only(method: String, url: String, body: String?, isJson: Boolean): Boolean =
        only(method, url, if (isJson) body?.let(Asked::inside) else null, if (!isJson && body != null) form(body) else null, body != null)

    private fun only(method: String, url: String, json: JsonElement?, form: Map<String, String>?, body: Boolean): Boolean {
        val rest = url.substringAfter("://").substringBefore('#')
        val path = rest.substringBefore('?').split('/').drop(1).map(Asked::dec)
        val asked = form(rest.substringAfter('?', ""))
        if (path.any { acts(it, alone = true) } || !plain(asked)) return false
        return when (method.uppercase()) {
            "GET" -> !body
            "POST" -> when {
                json is JsonArray -> json.isNotEmpty() && json.all { it is JsonObject && graph(it) }
                json is JsonObject -> graph(json)
                form != null -> plain(form) && form["query"]?.let(::queries) == true
                else -> false
            }
            else -> false
        }
    }

    /** Parameters that name no action and hold no other GraphQL than queries. */
    private fun plain(p: Map<String, String>): Boolean = p.none { (k, v) ->
        val name = k.lowercase()
        name in METHOD || name in OPERATION && acts(v, alone = false) || name == "query" && '{' in v && WRITES.containsMatchIn(v) && !queries(v)
    }

    /** One GraphQL call: its text, or the name and the fingerprint of a text the site has. */
    private fun graph(o: JsonObject): Boolean {
        val name = text(o["operationName"])
        if (name != null && acts(name, alone = false)) return false
        val query = o["query"]
        if (query != null && query !is JsonNull) return text(query)?.let(::queries) == true
        return name != null && ((o["extensions"] as? JsonObject)?.get("persistedQuery") as? JsonObject)?.get("sha256Hash") is JsonPrimitive
    }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

    private fun form(s: String): Map<String, String> = s.split('&').filter { it.isNotEmpty() }.associate { Asked.dec(it.substringBefore('=')) to Asked.dec(it.substringAfter('=', "")) }

    /** Whether [document] is GraphQL whose every operation is a query. What stands in texts, comments and brackets says nothing of it. */
    fun queries(document: String): Boolean {
        val top = StringBuilder()
        var depth = 0; var blocks = 0; var i = 0
        while (i < document.length) {
            val c = document[i]
            when {
                c == '#' -> { i = document.indexOf('\n', i).let { if (it < 0) document.length else it }; continue }
                document.startsWith("\"\"\"", i) -> { i = document.indexOf("\"\"\"", i + 3).let { if (it < 0) return false else it + 3 }; continue }
                c == '"' -> {
                    i++
                    while (i < document.length && document[i] != '"') { if (document[i] == '\n') return false; i += if (document[i] == '\\') 2 else 1 }
                    if (i >= document.length) return false
                }
                c == '{' || c == '(' || c == '[' -> { if (depth == 0 && c == '{') { blocks++; top.append('{') }; depth++ }
                c == '}' || c == ')' || c == ']' -> if (--depth < 0) return false
                depth == 0 -> top.append(c)
            }
            i++
        }
        if (depth != 0 || blocks == 0) return false
        val heads = top.split('{')
        // After the last one, nothing.
        return heads.last().isBlank() && heads.dropLast(1).all { h -> h.trim().let { it.isEmpty() || FIRST.find(it)?.value.let { w -> w == "query" || w == "fragment" } } }
    }

    /** Whether the way to a list says that what was asked for changed something: `$.data.deletePlaylist.tracks`. */
    fun only(list: JsonPath): Boolean = list.steps.none { it is JsonPath.Name && acts(it.name, alone = true) }

    /**
     * Whether [name] is an action's: it begins or ends with its word, as `addToPlaylist`, `playlist.addSongs`, `playlist_delete`. [alone]: a piece of a path or of an
     * answer, which may as well be a title ("move-your-body") or a thing ("share", "set"): there only the plain words count, and only at its beginning.
     */
    private fun acts(name: String, alone: Boolean): Boolean {
        if (alone && (name.length > 60 || ' ' in name || '-' in name)) return false
        return name.split('.', ':', '/', '|').any { piece ->
            val words = WORDS.findAll(piece).map { it.value.lowercase() }.toList()
            words.firstOrNull().let { it in PLAIN || !alone && it in ACTIONS } || !alone && words.lastOrNull() in PLAIN
        }
    }

    private val METHOD = setOf("_method", "x-http-method-override", "http_method")
    private val OPERATION = setOf("operationname", "operation", "op", "method", "action", "cmd", "do", "fn", "func", "request_type", "requesttype")
    private val WRITES = Regex("""\b(?:mutation|subscription)\b""")
    private val FIRST = Regex("^[A-Za-z_]+")
    /** `addToList2` is add, To, List, 2: a code that happens to begin with the letters is one piece with its figures ("add7x"). */
    private val WORDS = Regex("[A-Z]+(?![a-z0-9])|[A-Z]?[a-z]++(?![0-9])|[A-Za-z0-9]+")
    /** What no list is called by. */
    private val PLAIN = setOf(
        "add", "append", "insert", "remove", "delete", "destroy", "erase", "create", "update", "edit", "modify", "rename", "reorder", "replace", "unlike", "unlove", "unfavorite", "unfavourite", "unfollow", "unsubscribe", "unsave",
        "unshare", "unpublish", "toggle", "logout", "signout", "logoff", "revoke", "mutate", "mutation",
    )
    /** What an operation does when its name begins with one. */
    private val ACTIONS = setOf(
        "clear", "make", "set", "put", "patch", "save", "write", "submit", "send", "upload", "import", "move", "merge", "duplicate", "like", "dislike", "love", "favorite", "favourite", "follow", "subscribe", "join", "leave",
        "share", "publish", "enable", "disable", "mark", "rate", "vote", "block", "unblock", "invite", "accept", "reject", "cancel", "buy", "purchase", "pay", "register", "login", "signin", "signup", "reset", "scrobble",
    )
}
