package com.xlollx.songport.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The words of a set-up file ([Apply], [SetupExport]): its sections and what each holds, named as in the API. */
internal object SetupWords {
    const val VERSION = "1"

    enum class Type { TEXT, FLAG, NUMBER, DAYS, TEXTS, MAP, LIST }

    /** [none]: may be written empty (or null), for "no label", "no schedule of its own". [words]: what a map, or each item of a list, holds. */
    class Kind(val type: Type, val none: Boolean = false, val words: Map<String, Kind>? = null)

    private val text = Kind(Type.TEXT)
    private val textOrNone = Kind(Type.TEXT, none = true)
    private val flag = Kind(Type.FLAG)
    private val number = Kind(Type.NUMBER)
    private val texts = Kind(Type.TEXTS)
    private val days = Kind(Type.DAYS)

    val SECTIONS = listOf("trackhop", "schedules", "labels", "profiles", "rules", "syncs", "multi", "notifications", "webhook", "blocklist", "settings")

    val SCHEDULE = mapOf("name" to text, "id" to text, "every" to number, "at" to text, "days" to days)
    val LABEL = mapOf("name" to text, "id" to text, "color" to text)

    /** The options of a profile ([PROFILE_OPTIONS]); null takes one out of it. */
    val PROFILE: Map<String, Kind> = mapOf("name" to text, "id" to text) + PROFILE_OPTIONS.associateWith {
        Kind(when (it) {
            "every" -> Type.NUMBER
            "days" -> Type.DAYS
            "at", "savedSchedule", "changes", "strictness", "explicit", "blocklist", "aiFilter", "ratings" -> Type.TEXT
            else -> Type.FLAG
        }, none = it != "days" && it != "at" && it != "savedSchedule")
    }

    private val LIST = mapOf("service" to text, "playlist" to text, "name" to text)
    private val SOURCE = LIST + ("link" to text)
    private val TIMING = mapOf("schedule" to text, "every" to number, "at" to text, "days" to days, "savedSchedule" to textOrNone)
    private val MATCHING = mapOf("strictness" to text, "explicit" to text, "explicitOnly" to flag, "sameAlbum" to flag, "studioOnly" to flag, "artistNamesCanDiffer" to flag)

    val RULES = mapOf(
        "name" to text, "id" to text, "from" to Kind(Type.LIST, words = LIST), "in" to text, "minus" to Kind(Type.LIST, words = LIST),
        "artists" to texts, "notArtists" to texts, "genres" to texts, "yearFrom" to number, "yearTo" to number, "addedDays" to number,
        "explicit" to Kind(Type.FLAG, none = true), "unjudged" to text, "limit" to number, "order" to text,
    )

    val SYNC = mapOf(
        "name" to text, "id" to text, "source" to Kind(Type.MAP, words = SOURCE), "target" to Kind(Type.MAP, words = LIST), "profile" to text, "enabled" to flag,
    ) + TIMING + mapOf(
        "changes" to text, "follows" to flag, "twoWay" to flag, "twoWayRemovals" to flag, "keepOrder" to flag, "matching" to Kind(Type.MAP, words = MATCHING),
        "blocklist" to text, "aiFilter" to text, "copyCover" to flag, "copyRatings" to flag, "copyComputedRatings" to flag, "ownFiles" to flag,
        "label" to textOrNone, "color" to textOrNone, "favorite" to flag, "tags" to Kind(Type.MAP, none = true),
        "radio" to Kind(Type.MAP, words = mapOf("days" to days, "start" to text, "end" to text)),
    )

    /** What a radio sync has none of: it is timed by its window, and only adds. */
    val NOT_RADIO = TIMING.keys + setOf("profile", "changes", "follows", "twoWay", "twoWayRemovals", "keepOrder", "matching", "blocklist", "aiFilter", "copyCover", "copyRatings", "copyComputedRatings", "ownFiles")

    val MULTI = mapOf(
        "name" to text, "id" to text, "source" to Kind(Type.MAP, words = LIST), "targets" to Kind(Type.LIST, words = LIST + mapOf("way" to text, "confirm" to flag)), "enabled" to flag,
    ) + TIMING

    /** "settings": the kind's own, a secret one as its key and "Env" ([Apply]). */
    val CHANNEL = mapOf("name" to text, "id" to text, "kind" to text, "enabled" to flag, "events" to texts, "settings" to Kind(Type.MAP))
    val WEBHOOK = mapOf("urlEnv" to text, "secretEnv" to text, "events" to texts)

    /** The settings that have a call of their own rather than PATCH /settings. */
    val OWN_SETTINGS = setOf("fileNameLayout", "fileNamePatterns", "destinationCopies", "historyDays", "unplayableWeekly")

    /** What GET /settings gives and PATCH takes, by the same names, and [OWN_SETTINGS]. */
    val SETTINGS = mapOf(
        "theme" to text, "style" to text, "texture" to flag, "fillCards" to flag,
        "backupSchedule" to text, "backupFolder" to textOrNone, "backupKeepDays" to number,
        "wantedFolder" to textOrNone, "wantedFolderFormats" to texts, "wantedFolderPerSync" to flag, "gamesFolder" to textOrNone, "watchedFolder" to textOrNone,
        "fileNameLayout" to text, "fileNamePatterns" to texts, "destinationCopies" to number, "historyDays" to number, "unplayableWeekly" to flag,
        "updatesCheck" to flag, "descriptionSignature" to flag, "isrcLookup" to flag, "playHistory" to flag, "replaceStars" to texts,
        "lidarrUrl" to textOrNone, "lidarrApiKeyEnv" to text, "lidarrQualityProfile" to textOrNone, "lidarrMetadataProfile" to textOrNone, "lidarrRootFolder" to textOrNone, "lidarrAutoSend" to flag,
    )

    /** The environment variables a file may name begin with this: no other variable of the server is ever read for a file. */
    const val SECRET = "TRACKHOP_SECRET_"
    val SECRET_NAME = Regex("TRACKHOP_SECRET_[A-Z0-9_]{1,80}")
    /** Where a file's text names one ([CliApply] sends their values with it). */
    val SECRET_IN_TEXT = Regex("\\b$SECRET[A-Z0-9_]{1,80}\\b")

    val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    /** A day of the file as its number, 1 for Monday; null for anything else. */
    fun day(t: String?): Int? = t?.trim()?.lowercase()?.let { w -> w.toIntOrNull()?.takeIf { it in 1..7 } ?: (DAYS.indexOf(w.take(3)) + 1).takeIf { n -> n > 0 && (w.length == 3 || java.time.DayOfWeek.of(n).name.equals(w, true)) } }
    fun days(b: JsonObject): List<Int>? = (b["days"] as? JsonArray)?.map { (it as JsonPrimitive).contentOrNull!!.toInt() }
}
