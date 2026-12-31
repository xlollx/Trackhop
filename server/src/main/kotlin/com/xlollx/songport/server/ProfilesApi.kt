package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.BulkEdit
import com.xlollx.songport.sync.ProfileChanges
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Profiles for syncs on the API (the pages: ProfilesWeb.kt). An option a profile does not hold is left out; null in a PATCH takes it out. */

private val STRICTNESS = listOf("loose", "normal", "strict")
private val EXPLICIT = listOf("clean", "either", "explicit")
private const val TIMING = "\"every\" is minutes: 0 (only by hand) or 60 to 10080, with \"at\" (HH:MM) and \"days\" (1 = Monday); or \"savedSchedule\", a saved schedule's id or name."

/** A profile as the API gives it, its options named as those of a sync. */
internal fun Web.profileJson(p: SyncProfile, d: StoreData = env.store.data): JsonObject = buildJsonObject {
    put("id", p.id); put("name", p.name)
    SyncProfiles.timing(d, p)?.let { t ->
        put("every", t.everyMinutes); t.at?.let { put("at", it) }
        if (t.days.isNotEmpty()) put("days", buildJsonArray { t.days.forEach { add(it) } })
        SyncProfiles.schedule(d, p)?.let { put("savedSchedule", it.id) }
    }
    p.wifiOnly?.let { put("wifiOnly", it) }
    p.changes?.let { put("changes", it.name.lowercase()) }
    p.renews?.let { put("follows", it) }
    p.keepOrder?.let { put("keepOrder", it) }
    p.strictness?.let { put("strictness", STRICTNESS[it + 1]) }
    p.explicit?.let { put("explicit", EXPLICIT[it + 1]) }
    if (p.explicitOnly) put("explicitOnly", true)
    p.sameAlbum?.let { put("sameAlbum", it) }
    p.studioOnly?.let { put("studioOnly", it) }
    p.artistsMayDiffer?.let { put("artistsDiffer", it) }
    p.blocklist?.let { put("blocklist", Api.FILTER_WORDS.getValue(it)) }
    p.aiFilter?.let { put("aiFilter", Api.FILTER_WORDS.getValue(it)) }
    p.copyCover?.let { put("copyCover", it) }
    p.ratings?.let { put("ratings", it.name.lowercase()) }
    put("canRemove", p.removes)
}

internal val PROFILE_OPTIONS = setOf("every", "at", "days", "savedSchedule", "changes", "follows", "keepOrder", "strictness", "explicit", "explicitOnly", "sameAlbum", "studioOnly", "artistsDiffer", "blocklist", "aiFilter", "copyCover", "ratings")
private val WORDS = PROFILE_OPTIONS + setOf("name", "sync", "id", "canRemove", "wifiOnly")

/** [old] with what [b] says; throws IllegalArgumentException for what is no option of a profile, so that a typing mistake is not saved as "leave as is". */
internal fun Web.profileFrom(old: SyncProfile, b: JsonObject, d: StoreData = env.store.data): SyncProfile {
    (b.keys - WORDS).firstOrNull()?.let { throw IllegalArgumentException("A profile has no option \"$it\". It holds: ${PROFILE_OPTIONS.joinToString(", ")}. Never a playlist, a service or an account.") }
    fun out(k: String) = b[k] is JsonNull
    fun flag(k: String, now: Boolean?): Boolean? = if (out(k)) null else if (k !in b) now else b.flag(k) ?: throw IllegalArgumentException("\"$k\" is true or false (null: not in the profile).")
    fun word(k: String, words: List<String>): String? = b.text(k)?.lowercase()?.also { if (it !in words) throw IllegalArgumentException("\"$k\" is ${words.joinToString(", ")} (null: not in the profile).") }
    fun level(k: String, now: Int?, words: List<String>, also: Map<String, String> = emptyMap()): Int? =
        if (out(k)) null else word(k, words + also.keys)?.let { words.indexOf(also[it] ?: it) - 1 } ?: now
    var p = old
    b.text("name")?.let { p = p.copy(name = it) }
    if (listOf("every", "at", "days", "savedSchedule").any { it in b }) p = if (out("every")) p.copy(everyMinutes = null, at = null, days = emptyList(), scheduleId = null) else {
        b.text("every")?.let { e -> if (e.toIntOrNull().let { it == null || it != 0 && it !in 60..10080 }) throw IllegalArgumentException(TIMING) }
        val base = SyncJob("", "", PlaylistRef(""), PlaylistRef("")).let { j -> SyncProfiles.timing(d, old)?.let { t -> com.xlollx.songport.sync.Timing.apply(j, t.everyMinutes, t.at, t.days) } ?: j }
        if (old.everyMinutes == null && "every" !in b && b.text("savedSchedule") == null) throw IllegalArgumentException(TIMING)
        val job = linked(timed(base, b), b, d)
        val t = Schedules.specOf(job)
        p.copy(everyMinutes = t.everyMinutes, at = t.at, days = t.days, scheduleId = job.scheduleId)
    }
    return p.copy(
        changes = if (out("changes")) null else word("changes", ProfileChanges.entries.map { it.name.lowercase() })?.let { ProfileChanges.valueOf(it.uppercase()) } ?: p.changes,
        renews = flag("follows", p.renews), keepOrder = flag("keepOrder", p.keepOrder),
        strictness = level("strictness", p.strictness, STRICTNESS, mapOf("lenient" to "loose")), explicit = level("explicit", p.explicit, EXPLICIT, mapOf("any" to "either")),
        explicitOnly = flag("explicitOnly", p.explicitOnly) == true,
        sameAlbum = flag("sameAlbum", p.sameAlbum), studioOnly = flag("studioOnly", p.studioOnly), artistsMayDiffer = flag("artistsDiffer", p.artistsMayDiffer),
        blocklist = if (out("blocklist")) null else filterMode(b, "blocklist") ?: p.blocklist, aiFilter = if (out("aiFilter")) null else filterMode(b, "aiFilter") ?: p.aiFilter,
        copyCover = flag("copyCover", p.copyCover),
        ratings = if (out("ratings")) null else word("ratings", BulkEdit.Ratings.entries.map { it.name.lowercase() })?.let { BulkEdit.Ratings.valueOf(it.uppercase()) } ?: p.ratings,
    )
}

/** [p] saved, or why not. */
private fun Web.keepProfile(p: SyncProfile): SyncProfile {
    val c = checkedProfile(p)
    env.store.update { SyncProfiles.save(it, c) }
    return SyncProfiles.find(env.store.data, c.id)!!
}

/** [p] as it is saved, or why it cannot be. */
internal fun Web.checkedProfile(p: SyncProfile, d: StoreData = env.store.data): SyncProfile {
    val c = SyncProfiles.clean(p)
    require(c.name.isNotBlank()) { "\"name\" is needed." }
    require(SyncProfiles.parts(c).isNotEmpty()) { "A profile needs at least one option: ${PROFILE_OPTIONS.joinToString(", ")}." }
    require(!SyncProfiles.taken(d, c)) { "There is already a profile called \"${c.name}\"." }
    return c
}

private fun ids(jobs: List<SyncJob>) = JsonArray(jobs.map { j -> buildJsonObject { put("id", j.id); put("name", j.name) } })

/** POST /profiles/{profile}/apply. */
private fun Web.applyFromApi(p: SyncProfile, b: JsonObject, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val asked = (b["syncs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: return error(400, "\"syncs\" is the list of the syncs' ids.")
    asked.firstOrNull { env.store.job(it) == null }?.let { return error(404, "No sync with the id $it: nothing was changed.") }
    if (asked.isEmpty()) return error(400, "\"syncs\" is empty.")
    val yes = b.flag("removals") == true
    val dry = b.flag("dryRun") == true
    var plan = SyncProfiles.plan(env.store.data, asked, given(p), yes, weekday())
    if (!dry) env.store.update { d -> SyncProfiles.plan(d, asked, given(p), yes, weekday()).also { plan = it }.after }
    json(200, buildJsonObject {
        put("profile", p.id); put("applied", !dry); put("syncs", plan.syncs); put("changed", JsonArray(plan.changed.map { JsonPrimitive(it) }))
        put("options", JsonArray(plan.rows.map { r -> buildJsonObject { put("option", r.part.name.lowercase()); put("changes", r.changes); put("same", r.same); put("keepOwn", r.keeps); if (r.keeps > 0) put("keepOwnWhy", buildJsonObject { r.why.forEach { (why, n) -> put(why.name.lowercase(), n) } }); put("waits", r.waits) } }))
        // Named whether or not the yes came with the call; "waits" above says whether they were left out.
        put("startRemoving", ids(plan.startRemoving)); put("removeWithoutAsking", ids(plan.removeFreely))
        if (plan.asks && !yes) put("note", "The removals were left out: these syncs would remove songs from their targets. Send \"removals\": true, once the person has said yes, to let them.")
    })
}

/** The profiles' calls; false for any other. */
internal fun Web.apiProfiles(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "profiles" || rest.size > 3 || rest.size == 3 && rest[2] != "apply") return false
    fun saved(code: Int, make: () -> SyncProfile) = runCatching { keepProfile(make()) }.fold({ json(code, profileJson(it)) }, { error(400, it.message ?: "Wrong request.") })
    if (rest.size == 1) {
        when (method) {
            "GET" -> json(200, JsonArray(env.store.data.settings.syncProfiles.map { profileJson(it) }))
            "POST" -> {
                val b = body() ?: return true.also { error(400, "Send JSON: {\"name\", \"sync\"? | the options}.") }
                val from = b.text("sync")?.let { env.store.job(it) ?: return true.also { _ -> error(404, "No sync with that id.") } }
                saved(201) { profileFrom(from?.let { SyncProfiles.from(it, "").copy(wifiOnly = null) } ?: SyncProfile(SyncProfiles.newId()), b) }
            }
            else -> error(405, "GET or POST.")
        }
        return true
    }
    val p = SyncProfiles.named(env.store.data, rest[1]) ?: return true.also { error(404, "No profile with that id or name.") }
    when {
        rest.size == 3 -> if (method != "POST") error(405, "POST.") else applyFromApi(p, body() ?: return true.also { error(400, "Send JSON: {\"syncs\": [ids], \"removals\"?, \"dryRun\"?}.") }, json, error)
        method == "GET" -> json(200, profileJson(p))
        method == "PATCH" || method == "PUT" -> { val b = body() ?: return true.also { error(400, "Send JSON.") }; saved(200) { profileFrom(p, b) } }
        method == "DELETE" -> { env.store.update { SyncProfiles.delete(it, p.id) }; json(200, buildJsonObject { put("deleted", p.id) }) }
        else -> error(405, "GET, PATCH or DELETE.")
    }
    return true
}

/** A new sync on the API with "profile" (its options, under those the call gives itself) and "profileRemovals" (the yes to what lets it remove songs). */
internal fun Web.startedFrom(job: SyncJob, b: JsonObject): SyncJob {
    val ask = b.text("profile") ?: return job
    val p = SyncProfiles.named(env.store.data, ask) ?: throw IllegalArgumentException("No profile called \"$ask\": see GET /api/v1/profiles.")
    return SyncProfiles.onNew(env.store.data, job, given(p), b.flag("profileRemovals") == true, weekday())
}

/** What of its "profile" a new sync did not take for want of a yes; null when there is nothing to say. */
internal fun Web.withheld(job: SyncJob, b: JsonObject): String? {
    val p = b.text("profile")?.let { SyncProfiles.named(env.store.data, it) } ?: return null
    if (b.flag("profileRemovals") == true) return null
    val plan = SyncProfiles.plan(env.store.data.copy(jobs = listOf(job), groups = emptyList(), handedOver = emptyMap()), setOf(job.id), given(p), false, weekday())
    return if (plan.asks) "The profile's removals were left out: send \"profileRemovals\": true, once the person has said yes, or change the sync." else null
}

/** The profiles' calls as openapi.json describes them. */
internal val PROFILE_CALLS = listOf(
    ApiDocs.Call("GET", "/profiles", "Syncs", "The profiles for syncs: sets of options kept under a name, each with only the options it holds (what is not there, each sync keeps as its own). Named as a sync's: every, at, days, savedSchedule, changes, follows, keepOrder, strictness, explicit, explicitOnly, sameAlbum, studioOnly, artistsDiffer, blocklist, aiFilter, copyCover, ratings (off, own, all). canRemove: it would let a sync remove songs. Never a playlist, a service or an account."),
    ApiDocs.Call("POST", "/profiles", "Syncs", "Make a profile, from the options given or from a sync's (sync: its id; options given beside it win). No sync changes.", body = "{\"name\", \"sync\"?, \"every\"?, \"at\"?, \"days\"?, \"savedSchedule\"?, \"changes\"? (add, mirror, archive), \"follows\"?, \"keepOrder\"?, \"strictness\"? (loose, normal, strict), \"explicit\"? (either, explicit, clean), \"explicitOnly\"?, \"sameAlbum\"?, \"studioOnly\"?, \"artistsDiffer\"?, \"blocklist\"? (follow, always, never), \"aiFilter\"?, \"copyCover\"?, \"ratings\"? (off, own, all)}"),
    ApiDocs.Call("GET", "/profiles/{profile}", "Syncs", "One profile, by its id or name."),
    ApiDocs.Call("PATCH", "/profiles/{profile}", "Syncs", "Change a profile: only what is given; null takes an option out of it. The syncs it was given to stay as they are.", body = "{\"name\"?, \"changes\"?: null, …}"),
    ApiDocs.Call("DELETE", "/profiles/{profile}", "Syncs", "Delete a profile: the syncs it was given to keep their options."),
    ApiDocs.Call("POST", "/profiles/{profile}/apply", "Syncs", "Copy a profile's options onto some syncs (both halves of a two-way pair and all of a multi sync follow). dryRun=true only says what would change: options has, for each part, how many syncs change, are the same already, keepOwn (not for them; keepOwnWhy counts the reasons: multi, radio, two_way, archive, no_mirror, order, cover, stars) or wait. startRemoving and removeWithoutAsking name the syncs it would let remove songs: that part is done only with removals=true, the rest is done without it.", body = "{\"syncs\": [\"<id>\"], \"removals\"?: true, \"dryRun\"?: true}"),
)
