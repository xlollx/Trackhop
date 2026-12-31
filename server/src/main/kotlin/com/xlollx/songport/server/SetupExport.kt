package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Label
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.OwnFiles
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `trackhop export-config`: what is here, as a file `trackhop apply` takes. Never a secret: a channel's
 * token is an environment variable's name, an account its id here. Each part's fields are also what
 * [Apply] compares, so a file just written changes nothing.
 */
internal object SetupExport {
    private fun strings(l: Iterable<String>) = JsonArray(l.map { JsonPrimitive(it) })
    /** [a]'s words in the order of [all]: a list of events is a set. */
    fun sorted(a: JsonArray, all: List<String>) = strings(a.map { (it as JsonPrimitive).content }.distinct().sortedBy { all.indexOf(it) })
    private fun days(l: List<Int>) = strings(l.sorted().map { SetupWords.DAYS[it - 1] })

    // ------------------------------------------------------------------ one of each

    fun schedule(s: SavedSchedule): JsonObject = buildJsonObject {
        put("name", Schedules.title(s)); put("every", s.everyMinutes); s.at?.let { put("at", it) }
        if (s.days.isNotEmpty()) put("days", days(s.days))
    }

    fun label(l: Label): JsonObject = buildJsonObject { put("name", l.name); put("color", l.color) }

    fun timing(j: SyncJob, d: StoreData): JsonObject = buildJsonObject {
        Schedules.find(d, j.scheduleId)?.let { put("savedSchedule", Schedules.title(it)); return@buildJsonObject }
        put("every", Timing.interval(j)); j.at?.let { put("at", it) }
        if (j.days.isNotEmpty()) put("days", days(j.days))
    }

    fun profile(web: Web, p: SyncProfile, d: StoreData): JsonObject = web.profileJson(p, d).let { o ->
        val linked = SyncProfiles.schedule(d, p)
        JsonObject(o.filterKeys { k -> k !in setOf("id", "canRemove", "wifiOnly") && (linked == null || k !in setOf("every", "at", "days", "savedSchedule")) }.mapValues { (k, v) -> if (k == "days") days((v as JsonArray).map { (it as JsonPrimitive).content.toInt() }) else v } +
            listOfNotNull(linked?.let { "savedSchedule" to JsonPrimitive(Schedules.title(it)) }))
    }

    /** A profile's options ([Web.profileJson]) as those of a sync in the file. [twoWay]: the pair has its own switch for removals. */
    fun asSync(p: JsonObject, twoWay: Boolean): JsonObject = buildJsonObject {
        val times = if ("savedSchedule" in p) listOf("savedSchedule") else listOf("every", "at", "days")
        (times + listOf("keepOrder", "blocklist", "aiFilter", "copyCover") + if (twoWay) emptyList() else listOf("changes", "follows")).forEach { k -> p[k]?.let { put(k, it) } }
        val m = buildJsonObject {
            listOf("strictness", "explicit", "explicitOnly", "sameAlbum", "studioOnly").forEach { k -> p[k]?.let { put(k, it) } }
            p["artistsDiffer"]?.let { put("artistNamesCanDiffer", it) }
        }
        if (m.isNotEmpty()) put("matching", m)
        p.text("ratings")?.let { put("copyRatings", it != "off"); if (it != "off") put("copyComputedRatings", it == "all") }
    }

    private fun place(o: JsonObjectBuilder, provider: String, id: String?, name: String) {
        o.put("service", provider)
        // A list by rules is called by its name: its id is another on another server.
        if (provider == RulesProvider.SERVICE) o.put("name", name) else { id?.let { o.put("playlist", it) }; if (id != null && name.isNotBlank() && name != id) o.put("name", name) }
    }

    fun rules(env: ServerEnv, l: RuleList, all: Collection<RuleList>): JsonObject = buildJsonObject {
        val o = RulesServer.json(env, l)
        fun inputs(key: String) = JsonArray((o[key] as JsonArray).map { i -> (i as JsonObject).let { x ->
            buildJsonObject { place(this, x.text("service").orEmpty(), x.text("playlist"), (if (x.text("service") == RulesProvider.SERVICE) all.firstOrNull { it.id == x.text("playlist") }?.name else null) ?: x.text("name").orEmpty()) }
        } })
        o.filterKeys { it !in setOf("id", "usedBy") }.forEach { (k, v) -> put(k, if (k == "from" || k == "minus") inputs(k) else v) }
    }

    private fun source(j: SyncJob, d: StoreData): JsonObject = buildJsonObject {
        val r = j.source
        when {
            j.via != null -> put("service", j.via)
            j.shazam -> put("service", RadioConnectors.SHAZAM)
            r.link != null -> { put("service", r.provider); put("link", r.link) }
            else -> place(this, r.provider, r.playlistId, d.settings.ruleLists.firstOrNull { r.provider == RulesProvider.SERVICE && it.id == r.playlistId }?.name ?: r.playlistName)
        }
    }

    private fun target(r: PlaylistRef): JsonObject = buildJsonObject { place(this, r.provider, r.playlistId, r.playlistName) }

    fun sync(env: Env, job: SyncJob, d: StoreData): JsonObject = buildJsonObject {
        val j = Labels.normalized(job, d.settings.labels)
        put("name", j.name); put("source", source(j, d)); put("target", target(j.target)); put("enabled", j.enabled)
        val radio = j.radio
        if (radio == null) {
            timing(j, d).forEach { (k, v) -> put(k, v) }
            put("changes", if (j.archive) "archive" else if (j.mirrorRemovals) "mirror" else "add")
            put("follows", j.followsChanges)
            put("twoWay", j.linkedJobId != null); put("twoWayRemovals", j.twoWayRemovals)
            put("keepOrder", j.keepOrder)
            put("matching", buildJsonObject {
                val p = j.policy
                put("strictness", Api.STRICTNESS.getValue(p.strictness.coerceIn(-1, 1))); put("explicit", Api.EXPLICIT.getValue(p.explicit.coerceIn(-1, 1))); put("explicitOnly", p.explicitOnly)
                put("sameAlbum", p.sameAlbum); put("studioOnly", p.studioOnly); put("artistNamesCanDiffer", p.artistsMayDiffer)
            })
            put("blocklist", Api.FILTER_WORDS.getValue(j.blocklistMode)); put("aiFilter", Api.FILTER_WORDS.getValue(j.aiFilterMode))
            put("copyCover", j.copyCover); put("copyRatings", j.copyRatings); put("copyComputedRatings", j.copyComputedRatings)
            if (OwnFiles.offered(j.source.provider, j.target.provider, j.linkedJobId != null)) put("ownFiles", j.ownFiles)
        } else put("radio", buildJsonObject {
            put("days", days(radio.days))
            put("start", "%02d:%02d".format(radio.startMinute / 60, radio.startMinute % 60)); put("end", "%02d:%02d".format(radio.endMinute / 60, radio.endMinute % 60))
        })
        val named = Labels.of(j, d.settings.labels)?.name.orEmpty()
        put("label", if (named.isEmpty()) JsonNull else JsonPrimitive(named))
        put("color", if (named.isNotEmpty()) JsonNull else j.color?.let { JsonPrimitive(it) } ?: JsonNull)
        put("favorite", j.favorite)
        put("tags", JsonObject(j.tags.mapValues { JsonPrimitive(it.value) }))
    }

    private fun multi(web: Web, g: SharedGroup, d: StoreData): JsonObject? {
        val members = web.multiMembers(g)
        val source = members.firstOrNull()?.takeIf { it.main } ?: return null
        return buildJsonObject {
            put("name", g.name); put("source", target(source.playlist).let { t -> if (source.playlist.provider == RulesProvider.SERVICE) JsonObject(t + ("name" to JsonPrimitive(d.settings.ruleLists.firstOrNull { it.id == source.playlist.playlistId }?.name ?: source.playlist.playlistName))) else t })
            put("targets", JsonArray(members.filter { it !== source }.map { m -> JsonObject(target(m.playlist) + ("way" to JsonPrimitive(wayKey(NwayEdit.modeOf(m)))) + if (NwayEdit.modeOf(m) == NwayEdit.Mode.EXACT && !m.down.unconfirmedExact) mapOf("confirm" to JsonPrimitive(true)) else emptyMap()) }))
            timing(source.down, d).forEach { (k, v) -> put(k, v) }
            put("enabled", members.flatMap { listOfNotNull(it.down, it.up) }.any { it.enabled })
        }
    }

    /** A channel without its secrets: what [Apply] compares. */
    fun channel(c: Notify.Channel): JsonObject = buildJsonObject {
        put("name", c.name); put("kind", c.kind.id); put("enabled", c.enabled)
        put("events", strings(Notify.Event.entries.filter { it in c.events }.map { it.key }))
        put("settings", JsonObject(c.kind.fields.filter { !it.secret }.associate { it.key to JsonPrimitive(c.value(it.key)) }))
    }

    fun webhook(env: ServerEnv): JsonObject? = if (Api.webhook(env).isEmpty()) null else buildJsonObject { put("events", sorted(strings(Api.events(env)), Api.EVENTS)) }

    /** The settings by the names of the file, with what they are now. */
    fun settings(web: Web): JsonObject = buildJsonObject {
        val s = web.env.store.data.settings
        web.settingsJson().filterKeys { it in SetupWords.SETTINGS }.forEach { (k, v) -> put(k, v) }
        put("destinationCopies", s.destinationCopies); put("historyDays", s.historyDays); put("unplayableWeekly", s.unplayableCheck)
    }

    // ------------------------------------------------------------------ the whole file

    /** What a new sync has anyway: left out of the file, so that it says what somebody chose. */
    private val PLAIN: Map<String, JsonElement> = mapOf(
        "enabled" to JsonPrimitive(true), "changes" to JsonPrimitive("add"), "follows" to JsonPrimitive(false), "twoWay" to JsonPrimitive(false), "twoWayRemovals" to JsonPrimitive(false),
        "keepOrder" to JsonPrimitive(false), "blocklist" to JsonPrimitive("follow"), "aiFilter" to JsonPrimitive("follow"), "copyRatings" to JsonPrimitive(false),
        "copyComputedRatings" to JsonPrimitive(false), "ownFiles" to JsonPrimitive(false), "label" to JsonNull, "color" to JsonNull, "favorite" to JsonPrimitive(false), "tags" to JsonObject(emptyMap()),
        "copyCover" to JsonPrimitive(SyncJob("", "", PlaylistRef(""), PlaylistRef("")).copyCover),
        "in" to JsonPrimitive("any"), "minus" to JsonArray(emptyList()), "artists" to JsonArray(emptyList()), "notArtists" to JsonArray(emptyList()), "genres" to JsonArray(emptyList()),
        "yearFrom" to JsonPrimitive(0), "yearTo" to JsonPrimitive(0), "addedDays" to JsonPrimitive(0), "explicit" to JsonNull, "unjudged" to JsonPrimitive("leave"), "limit" to JsonPrimitive(0), "order" to JsonPrimitive("listed"),
    )
    private val PLAIN_MATCHING = mapOf("strictness" to "normal", "explicit" to "either", "explicitOnly" to "false", "sameAlbum" to "false", "studioOnly" to "false", "artistNamesCanDiffer" to "false")

    private fun short(o: JsonObject): JsonObject {
        val m = (o["matching"] as? JsonObject)?.filter { (k, v) -> (v as JsonPrimitive).content != PLAIN_MATCHING[k] }
        return JsonObject(o.filter { (k, v) -> PLAIN[k] != v }.let { x -> if (m == null) x else if (m.isEmpty()) x - "matching" else x + ("matching" to JsonObject(m)) })
    }

    /** With [id] when another of [all] has the same name: the name alone would not say which one it is. */
    private fun <T> each(all: List<T>, id: (T) -> String, json: (T) -> JsonObject?): List<JsonObject> {
        val made = all.mapNotNull { x -> json(x)?.let { id(x) to it } }
        val twice = made.groupingBy { it.second.text("name").orEmpty().lowercase() }.eachCount()
        return made.map { (i, o) -> if ((twice[o.text("name").orEmpty().lowercase()] ?: 0) > 1) JsonObject(mapOf("name" to o.getValue("name"), "id" to JsonPrimitive(i)) + o) else o }
    }

    /** The file. [only]: the sections asked for; empty, all of them. */
    fun text(web: Web, only: Set<String> = emptySet()): String {
        val env = web.env
        val d = env.store.data
        val out = StringBuilder()
        val left = ArrayList<String>()
        fun wants(k: String) = only.isEmpty() || k in only
        fun section(k: String, items: () -> List<JsonObject>) {
            if (!wants(k)) return
            val l = items()
            if (l.isEmpty()) return
            out.append('\n').append(k).append(":\n")
            l.forEach { YamlDoc.write(out, null, it, 2, dash = true) }
        }
        out.append("# Trackhop's set-up, written by \"trackhop export-config\". \"trackhop apply <this file> --dry-run\" says what it would do.\n")
        out.append("# Nothing secret is here: accounts are signed in on Trackhop's page, and a token is the name of an environment variable.\n")
        out.append("trackhop: ").append(SetupWords.VERSION).append('\n')
        section("schedules") { each(d.settings.savedSchedules, { it.id }, ::schedule) }
        section("labels") { each(d.settings.labels.filter { it.name.isNotBlank() }, { it.id }, ::label) }
        section("profiles") { each(d.settings.syncProfiles, { it.id }) { profile(web, it, d) } }
        section("rules") { each(d.settings.ruleLists, { it.id }) { short(rules(env, it, d.settings.ruleLists)) } }
        section("syncs") {
            val own = d.jobs.filter { web.twinOriginal(it) == null && SharedGroups.sharedSide(it) == null }
            val (told, not) = own.partition { !it.starsOnly && it.aiPrompt == null }
            not.forEach { left += "the sync \"${it.name}\" (${if (it.starsOnly) "it copies only stars" else "made from a description, in the app"})" }
            each(told, { it.id }) { short(sync(env, it, d)) }
        }
        section("multi") { each(d.groups.filter { Nway.isGroup(it) }, { it.id }) { g -> multi(web, g, d)?.let(::short) ?: null.also { left += "the multi sync \"${g.name}\" (it has no source)" } } }
        if (wants("syncs")) d.groups.filter { !Nway.isGroup(it) }.forEach { left += "the shared playlist \"${it.name}\" (it needs its invite)" }
        section("notifications") {
            val names = HashSet<String>()
            each(Notify.channels(env), { it.id }) { c ->
                val o = channel(c)
                val at = c.kind.fields.filter { !it.secret }.mapNotNull { f -> c.value(f.key).takeIf { it.isNotEmpty() }?.let { v ->
                    if (Regex("://[^/]*@").containsMatchIn(v)) null.also { left += "the ${f.label.lowercase()} of \"${c.name}\" (it has a password in it)" } else f.key to JsonPrimitive(v) } } +
                    c.kind.fields.filter { it.secret && c.value(it.key).isNotEmpty() }.map { f -> f.key + "Env" to JsonPrimitive(variable(names, c.name, f.key)) }
                JsonObject(o + ("settings" to JsonObject(at.toMap())))
            }
        }
        if (wants("webhook")) webhook(env)?.let { w ->
            out.append("\nwebhook:\n")
            YamlDoc.write(out, "urlEnv", JsonPrimitive(SetupWords.SECRET + "WEBHOOK_URL"), 2)
            if (Api.hasSecret(env)) YamlDoc.write(out, "secretEnv", JsonPrimitive(SetupWords.SECRET + "WEBHOOK_SECRET"), 2)
            w.forEach { (k, v) -> YamlDoc.write(out, k, v, 2) }
        }
        if (wants("blocklist") && d.settings.blocklist.isNotEmpty()) {
            out.append("\nblocklist:\n")
            d.settings.blocklist.forEach { YamlDoc.write(out, null, JsonPrimitive(it.toString()), 2, dash = true) }
        }
        if (wants("settings")) {
            out.append("\nsettings:\n")
            settings(web).forEach { (k, v) -> if (!(v is JsonPrimitive && v.isString && v.content.isEmpty())) YamlDoc.write(out, k, v, 2) }
            if (LidarrSettings.read(env).apiKey.isNotEmpty()) YamlDoc.write(out, "lidarrApiKeyEnv", JsonPrimitive(SetupWords.SECRET + "LIDARR"), 2)
        }
        if (left.isNotEmpty()) out.append("\n# Not in this file, and left as they are by an apply:\n").also { left.forEach { out.append("# - ").append(it.filter { c -> c >= ' ' }).append('\n') } }
        return out.toString()
    }

    /** The variable a channel's secret is asked from: TRACKHOP_SECRET_PHONE_TOKEN, each once. */
    private fun variable(used: MutableSet<String>, channel: String, field: String): String {
        val base = SetupWords.SECRET + (java.text.Normalizer.normalize(channel, java.text.Normalizer.Form.NFD).uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(40).ifEmpty { "CHANNEL" }) + "_" + field.uppercase()
        var name = base
        var n = 2
        while (!used.add(name)) name = "${base}_${n++}"
        return name
    }
}
