package com.xlollx.songport.diy

/**
 * What a field's place says of it, read from names alone: `track.artists[*].name` is the name of an artist, `ALB_TITLE`
 * an album's title, `songId` a song's code. Values have the last word ([RowFields]); names tell apart what values cannot.
 */
internal class Meaning(val of: Thing?, val attribute: Attribute?, val words: List<String>, val inside: Set<Thing>) {
    enum class Thing { SONG, ARTIST, ALBUM, PLAYLIST, PERSON, OTHER }
    enum class Attribute { TITLE, LESSER_TITLE, ID, LINK, SLUG, TEXT, COUNT, LENGTH, ISRC, KIND, PLACE, OTHER }

    companion object {
        private val things = mapOf(
            "song" to Thing.SONG, "track" to Thing.SONG, "sng" to Thing.SONG, "recording" to Thing.SONG, "video" to Thing.SONG,
            "artist" to Thing.ARTIST, "performer" to Thing.ARTIST, "singer" to Thing.ARTIST, "interpret" to Thing.ARTIST, "band" to Thing.ARTIST, "contributor" to Thing.ARTIST,
            "creator" to Thing.ARTIST, "author" to Thing.ARTIST, "composer" to Thing.ARTIST,
            "album" to Thing.ALBUM, "alb" to Thing.ALBUM, "release" to Thing.ALBUM, "record" to Thing.ALBUM,
            "playlist" to Thing.PLAYLIST, "collection" to Thing.PLAYLIST, "setlist" to Thing.PLAYLIST,
            "user" to Thing.PERSON, "owner" to Thing.PERSON, "uploader" to Thing.PERSON, "channel" to Thing.PERSON, "curator" to Thing.PERSON, "member" to Thing.PERSON,
            "genre" to Thing.OTHER, "tag" to Thing.OTHER, "label" to Thing.OTHER, "publisher" to Thing.OTHER, "image" to Thing.OTHER, "cover" to Thing.OTHER, "artwork" to Thing.OTHER,
            "picture" to Thing.OTHER, "thumbnail" to Thing.OTHER, "badge" to Thing.OTHER, "offer" to Thing.OTHER, "store" to Thing.OTHER, "license" to Thing.OTHER, "language" to Thing.OTHER,
            "mood" to Thing.OTHER, "category" to Thing.OTHER, "station" to Thing.OTHER, "format" to Thing.OTHER, "price" to Thing.OTHER, "comment" to Thing.OTHER, "rights" to Thing.OTHER,
        )
        private val ids = setOf("id", "uuid", "guid", "uid", "gid", "mid", "urn", "uri", "key", "asin", "identifier", "mbid", "hash", "ref")
        private val links = setOf("url", "href", "link", "permalink", "src", "path")
        private val lengths = setOf("duration", "dur", "length", "len", "runtime", "interval", "playtime", "seconds", "secs", "millis", "milliseconds", "ms", "time", "dt")
        private val counts = setOf("count", "nb", "num", "number", "total", "size", "quantity", "amount")
        private val lesser = setOf("sub", "subtitle", "short", "sort", "sorted", "original", "alt", "alternative", "normalized", "clean", "search", "display", "seo", "parent", "section", "translated", "file", "filename", "version", "mix", "remix")
        private val kinds = setOf("type", "kind", "typename", "object", "role")
        private val places = setOf("position", "index", "rank", "ranking", "order", "no", "row", "disc", "disk", "year", "bpm", "popularity", "score", "rating", "plays", "views")

        /** Words that names written in one piece are made of ("songname", "albumid"). */
        private val joined = (things.keys + setOf("name", "title", "id", "url", "count", "time", "list", "music", "type", "date", "number", "total", "uri", "link", "key", "image", "pic", "of", "by", "main", "all", "in"))
            .filter { it.length > 1 }.sortedByDescending { it.length }
        private val cut = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|[^A-Za-z0-9]+|(?<=[a-z])(?=[0-9])")

        /** `NB_SONG` as nb, song; `trackDurationMs` as track, duration, ms; `songname` as song, name. Plurals lose their s. */
        fun words(name: String): List<String> = name.split(cut).filter { it.isNotEmpty() }.flatMap { apart(singular(it.lowercase())) }

        private fun singular(w: String) = when {
            w == "series" || w == "ms" || w == "sms" || w.length < 4 || w.endsWith("ss") || w.endsWith("us") || w.endsWith("is") -> w
            w == "secs" || w == "seconds" || w == "millis" || w == "milliseconds" || w == "plays" || w == "views" || w == "rights" -> w
            w.endsWith("ies") -> w.dropLast(3) + "y"
            w.endsWith("s") -> w.dropLast(1)
            else -> w
        }

        private fun apart(w: String): List<String> {
            if (w.length < 6 || w in joined || w in lengths || w in ids || w in lesser || w in places || w in counts) return listOf(w)
            for (first in joined) if (w.startsWith(first) && w.length > first.length) {
                val rest = singular(w.substring(first.length))
                if (rest in joined || rest in lengths || rest in ids || rest in counts) return listOf(first, rest)
            }
            return listOf(w)
        }

        fun of(path: JsonPath): Meaning = of(path.steps.filterIsInstance<JsonPath.Name>().map { it.name })

        private val holders = setOf("text", "content", "value", "string", "body", "label", "raw", "plain", "simpletext", "displayname", "datetime")

        fun of(names: List<String>): Meaning {
            val last = words(names.lastOrNull().orEmpty())
            // `duration.content`, `title.text`: what holds the value adds nothing to what it is.
            if (names.size > 1 && last.size <= 2 && last.joinToString("") in holders) of(names.dropLast(1)).let { up ->
                if (up.attribute in setOf(Attribute.TITLE, Attribute.LESSER_TITLE, Attribute.ID, Attribute.LENGTH, Attribute.COUNT, Attribute.ISRC, Attribute.PLACE)) return up
            }
            // The attribute is the last word that names one; what is before it, there or further up, says whose it is.
            var attribute: Attribute? = null
            var rest = last
            val end = last.lastOrNull()
            when {
                end == null -> {}
                "isrc" in last -> attribute = Attribute.ISRC
                end in kinds -> { attribute = Attribute.KIND; rest = last.dropLast(1) }
                // "songCount", "nb_tracks", "numberOfTracks", "tracksTotal"
                last.any { it in counts } && last.none { it == "id" || it == "duration" } -> { attribute = if (end == "number" && last.size > 1 && last[0] in things && "of" !in last) Attribute.PLACE else Attribute.COUNT; rest = last.filter { it !in counts } }
                last.any { it in lengths } && end !in ids -> { attribute = Attribute.LENGTH; rest = last.filter { it !in lengths } }
                end in ids -> { attribute = Attribute.ID; rest = last.dropLast(1) }
                end in links -> { attribute = Attribute.LINK; rest = last.dropLast(1) }
                end == "slug" || end == "seokey" || end == "handle" -> { attribute = Attribute.SLUG; rest = last.dropLast(1) }
                end in places -> { attribute = Attribute.PLACE; rest = last.dropLast(1) }
                end == "title" || end == "name" || end == "heading" || end == "headline" || end == "username" || end == "nickname" -> {
                    attribute = if (last.any { it in lesser }) Attribute.LESSER_TITLE else Attribute.TITLE
                    rest = if (end == "username" || end == "nickname") listOf("user") else last.dropLast(1)
                }
                last.any { it in lesser } && things[end] == null -> { attribute = Attribute.LESSER_TITLE; rest = emptyList() }
                end == "text" || end == "value" || end == "string" || end == "content" || end == "body" -> { attribute = Attribute.TEXT; rest = last.dropLast(1) }
                things[end] != null -> {}
                end == "art" && last.size == 1 -> attribute = Attribute.OTHER
                else -> attribute = Attribute.OTHER
            }
            // Deezer's way: ART_NAME is the artist's name, never the artwork's.
            fun thing(w: List<String>): Thing? = w.asReversed().firstNotNullOfOrNull { x -> things[x] ?: Thing.ARTIST.takeIf { x == "art" } }
            val here = thing(rest)
            val above = names.dropLast(1).asReversed().map { thing(words(it)) }
            val whose = here ?: above.firstOrNull { it != null }
            return Meaning(whose, attribute, last, (listOf(here) + above).filterNotNull().drop(1).toSet())
        }

        // What says that a list is not the user's own: ideas of the site, not a choice of theirs.
        private val notTheirs = setOf(
            "recommend", "recommended", "recommendation", "recommender", "suggest", "suggested", "suggestion", "similar", "related", "featured", "feature", "discover", "discovery", "explore", "chart", "top",
            "trending", "trend", "popular", "editorial", "promo", "promotion", "promoted", "advert", "advertisement", "sponsored", "banner", "radio", "station", "search", "autocomplete", "genre", "mood", "browse",
            "hot", "upsell", "queue", "upnext", "autoplay", "inspired", "seed", "pick", "highlight", "spotlight", "history", "recent", "recently", "fans", "foryou", "newest", "hits",
        )
        private val theirs = setOf("my", "mine", "me", "library", "own", "owned", "user", "account", "profile", "collection", "saved", "self", "current", "favorite", "favourite", "myplaylist", "mymusic", "personal")

        fun notTheirs(text: String): Boolean = words(text).let { w -> w.any { it in notTheirs || it.startsWith("recommend") } || w.zipWithNext().any { (a, b) -> a == "for" && b == "you" || a == "up" && b == "next" } }
        /** The front page of a site has a bit of everything on it, the user's own playlists seldom. */
        fun front(text: String): Boolean = words(text).any { it == "home" || it == "homepage" || it == "feed" || it == "landing" }
        fun theirs(text: String): Boolean = words(text).any { it in theirs || it.startsWith("my") && it.drop(2) in joined }
        fun playlists(text: String): Boolean = words(text).any { it == "playlist" || it == "setlist" || it == "mixtape" }
        fun songs(text: String): Boolean = words(text).any { things[it] == Thing.SONG }
        fun things(text: String): Set<Thing> = words(text).mapNotNull { things[it] }.toSet()
    }
}
