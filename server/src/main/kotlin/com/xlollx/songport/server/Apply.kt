package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Label
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.sync.DestinationCopies
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.PlaylistCheck
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * `trackhop apply file.yaml`: a server's whole set-up written in one file (syncs, multi syncs, playlists
 * by rules, profiles, saved schedules, labels, notification channels, settings), compared with what is
 * here and brought to what the file says. The fields are those of the API ([SetupWords]) and so are the
 * checks: each part goes through the function its own call goes through.
 *
 * - The whole file is checked first, services asked included: one bad line and nothing is applied, every
 *   problem said with its line ([Problems]).
 * - What the file does not say stays as it is, and nothing is deleted, but for what an earlier apply made
 *   ([com.xlollx.songport.data.Settings.madeByFile]) and the file no longer has, when asked ([prune]).
 * - Never a secret in the file: a channel's token is named by an environment variable ([secret]), an
 *   account by its id or its name here.
 *
 * What is here is found by "id" when the file gives one, else by name. [plan] only looks; [run] does it.
 */
internal class Apply(private val web: Web, private val root: YamlDoc.Part, private val secrets: Map<String, String> = emptyMap(), private val prune: Boolean = false) {
    /** What is wrong with the file, every line of it: nothing was applied. */
    class Problems(val all: List<YamlDoc.Wrong>) : Exception(all.joinToString("\n") { said(it) }) {
        companion object { fun said(w: YamlDoc.Wrong) = if (w.line > 0) "Line ${w.line}: ${w.why}" else w.why }
    }

    /** Something failed while the plan was carried out: what was done before stays. */
    class Stopped(val step: Step, val done: List<Step>, why: String) : Exception(why)

    enum class Action { MAKE, CHANGE, SAME, LEFT, DELETE }

    class Change(val field: String, val from: JsonElement?, val to: JsonElement?)

    /** One thing of the plan. [run] does it and gives the id of what it made, null when it made nothing. */
    class Step(val kind: String, val name: String, val action: Action, val line: Int = 0, val changes: List<Change> = emptyList(), val notes: List<String> = emptyList(), val madeByFile: Boolean = false, val run: () -> String? = { null })

    private val env = web.env
    private val problems = ArrayList<YamlDoc.Wrong>()
    private val steps = ArrayList<Step>()

    /** What is here, with what the plan makes of it so far: a sync finds the schedule written above it. */
    private var d: StoreData = env.store.data

    /** "sync:<id>" of everything the file names, so that the rest is what it does not have. */
    private val named = HashSet<String>()
    private val seen = HashMap<String, Int>()

    /** Each service's playlists, read once however many syncs name them. */
    private val read = HashMap<Pair<String, Boolean>, List<Playlist>>()
    private fun lists(p: MusicProvider, target: Boolean): List<Playlist> =
        if (p === RulesProvider) d.settings.ruleLists.map { Playlist(it.id, it.name) } else read.getOrPut(p.id to target) { web.sideLists(p, target) }

    // ------------------------------------------------------------------ the file's shape

    private fun wrong(p: YamlDoc.Part, why: String, key: String? = null): Nothing = throw YamlDoc.Wrong(key?.let { p.keys[it] } ?: p.line, why)

    /** [p] as the API's body, every name in it known and of its kind: a mistyped word is an error, never left out in silence. */
    private fun body(p: YamlDoc.Part, words: Map<String, SetupWords.Kind>, what: String): JsonObject {
        val f = p.fields ?: wrong(p, "$what is written as \"name: value\" lines.")
        (f.keys - words.keys).firstOrNull()?.let { k -> wrong(p, "$what has no \"$k\". It takes: ${words.keys.joinToString(", ")}.", k) }
        return JsonObject(f.entries.associate { (k, v) ->
            val kind = words.getValue(k)
            if (v.empty) { if (kind.none) return@associate k to JsonNull else wrong(p, "\"$k\" is empty.", k) }
            k to when (kind.type) {
                SetupWords.Type.TEXT -> JsonPrimitive(v.text?.takeIf { it.isNotBlank() || kind.none } ?: wrong(p, "\"$k\" is a text.", k))
                SetupWords.Type.FLAG -> JsonPrimitive(v.text?.toBooleanStrictOrNull() ?: wrong(p, "\"$k\" is true or false.", k))
                SetupWords.Type.NUMBER -> JsonPrimitive(v.text?.toIntOrNull() ?: wrong(p, "\"$k\" is a whole number.", k))
                SetupWords.Type.TEXTS -> JsonArray((v.items ?: wrong(p, "\"$k\" is a list: [one, two].", k)).map { JsonPrimitive(it.text ?: wrong(it, "\"$k\" is a list of texts.")) })
                SetupWords.Type.DAYS -> JsonArray((v.items ?: wrong(p, "\"$k\" is a list of days: [mon, fri].", k)).map { JsonPrimitive(SetupWords.day(it.text) ?: wrong(it, "A day is mon, tue, wed, thu, fri, sat or sun (or 1, Monday, to 7).")) })
                SetupWords.Type.MAP -> if (kind.words == null) JsonObject((v.fields ?: wrong(p, "\"$k\" is written as \"name: value\" lines.", k)).mapValues { (_, x) -> if (x.items != null || x.fields != null) wrong(x, "\"$k\" holds only texts.") else JsonPrimitive(x.text.orEmpty()) })
                    else body(v, kind.words, "\"$k\"")
                SetupWords.Type.LIST -> JsonArray((v.items ?: wrong(p, "\"$k\" is a list, each item after a dash.", k)).map { body(it, kind.words!!, "Each item of \"$k\"") })
            }
        })
    }

    /** One item of the file: what is wrong with it is noted with its line, and the next is looked at. */
    private fun item(p: YamlDoc.Part, look: () -> Unit) {
        try { look() } catch (e: YamlDoc.Wrong) { problems += e } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            // The engine's own words begin with the field they are about: its line, else the item's.
            var at = p
            var line = p.line
            Regex("^\"([A-Za-z.]+)\"").find(why)?.groupValues?.get(1)?.split('.')?.forEach { k -> at.keys[k]?.let { line = it }; at.fields?.get(k)?.let { at = it } }
            problems += YamlDoc.Wrong(line, why)
        }
    }

    private fun section(name: String): List<YamlDoc.Part> {
        val s = root.fields?.get(name) ?: return emptyList()
        if (s.empty) return emptyList()
        return s.items ?: emptyList<YamlDoc.Part>().also { problems += YamlDoc.Wrong(root.keys[name] ?: 0, "\"$name\" is a list, each item after a dash.") }
    }

    /** The name [p] goes by, once in its section. */
    private fun nameOf(kind: String, p: YamlDoc.Part, b: JsonObject): String {
        val name = b.text("name") ?: wrong(p, "\"name\" is needed: it is how this is found again the next time.")
        val key = "$kind:" + (b.text("id") ?: name.lowercase())
        seen.put(key, p.line)?.let { wrong(p, "There is already one called \"$name\" on line $it. Give each a name of its own, or an \"id\".") }
        return name
    }

    /** The one of [all] the file means: by "id" when it gives one, else by its name; null: none yet. */
    private fun <T> theOne(p: YamlDoc.Part, b: JsonObject, name: String, all: List<T>, id: (T) -> String, called: (T) -> String): T? {
        b.text("id")?.let { i -> return all.firstOrNull { id(it) == i } }
        val same = all.filter { called(it).trim().equals(name, ignoreCase = true) }
        if (same.size > 1) wrong(p, "${same.size} here are called \"$name\": give the \"id\" too (${same.joinToString(", ") { id(it) }}).", "name")
        return same.firstOrNull()
    }

    // ------------------------------------------------------------------ the plan

    /** Everything the file asks for, compared with what is here; throws [Problems]. Nothing is changed. */
    fun plan(): List<Step> {
        val f = root.fields ?: throw Problems(listOf(YamlDoc.Wrong(root.line, "This is not a set-up: it is written as \"syncs:\", \"settings:\" and so on. trackhop export-config writes one from what is here.")))
        (f.keys - SetupWords.SECTIONS).forEach { k -> problems += YamlDoc.Wrong(root.keys[k] ?: 0, "\"$k\" is not part of a set-up. It has: ${SetupWords.SECTIONS.joinToString(", ")}.") }
        f["trackhop"]?.let { v -> if (v.text != SetupWords.VERSION) problems += YamlDoc.Wrong(root.keys["trackhop"] ?: 0, if ((v.text?.toIntOrNull() ?: 0) > SetupWords.VERSION.toInt()) "This file is for a newer Trackhop: update this one first." else "\"trackhop\" is the file's version: ${SetupWords.VERSION}.") }
        section("schedules").forEach { p -> item(p) { schedule(p) } }
        section("labels").forEach { p -> item(p) { label(p) } }
        section("profiles").forEach { p -> item(p) { profile(p) } }
        rules(section("rules"))
        section("syncs").forEach { p -> item(p) { sync(p) } }
        section("multi").forEach { p -> item(p) { multi(p) } }
        section("notifications").forEach { p -> item(p) { channel(p) } }
        f["webhook"]?.takeIf { !it.empty }?.let { p -> item(p) { webhook(p) } }
        f["settings"]?.takeIf { !it.empty }?.let { p -> item(p) { settings(p) } }
        f["blocklist"]?.takeIf { !it.empty }?.let { p -> item(p) { blocklist(p) } }
        if (problems.isNotEmpty()) throw Problems(problems.sortedBy { it.line }.distinctBy { it.line to it.why })
        rest()
        return steps
    }

    /** Carries [plan] out, in its order; throws [Stopped] at the first that fails. */
    fun run(plan: List<Step>, removals: Boolean): List<Step> {
        val done = ArrayList<Step>()
        for (s in plan) {
            if (s.action == Action.SAME || s.action == Action.LEFT || s.action == Action.DELETE && !removals) continue
            try {
                s.run()?.let { id -> if (s.action == Action.MAKE) noted(s.kind, id) }
            } catch (e: Exception) { throw Stopped(s, done, e.message ?: e.javaClass.simpleName) }
            done += s
        }
        env.log("apply", "a set-up file was applied: ${done.count { it.action == Action.MAKE }} made, ${done.count { it.action == Action.CHANGE }} changed, ${done.count { it.action == Action.DELETE }} deleted")
        return done
    }

    private fun noted(kind: String, id: String) = env.store.updateSettings { it.copy(madeByFile = it.madeByFile + "$kind:$id") }
    private fun ours(kind: String, id: String) = "$kind:$id" in env.store.data.settings.madeByFile

    /** [change] on what is stored at that moment; throws when it cannot be written. */
    private fun commit(change: (StoreData) -> StoreData) { if (!env.store.commit(change)) throw IllegalStateException(tx("web_the_change_could_not_be_saved")) }

    /**
     * One item of the plan: [now] and [then] are its fields as the file writes them ([SetupExport]), so
     * what differs is what the user reads. [now] null: it is made.
     */
    private fun step(kind: String, id: String, name: String, p: YamlDoc.Part, now: JsonObject?, then: JsonObject, notes: List<String> = emptyList(), run: () -> Unit) {
        named += "$kind:$id"
        val changes = if (now == null) emptyList() else (now.keys + then.keys).filter { now[it] != then[it] }.map { Change(it, now[it], then[it]) }
        val action = if (now == null) Action.MAKE else if (changes.isEmpty()) Action.SAME else Action.CHANGE
        steps += Step(kind, name, action, p.line, changes, notes, run = { run(); id })
    }

    // ------------------------------------------------------------------ schedules, labels, profiles

    /** A weekly timing with its days: without them it would be today's, another one at each apply. */
    private fun timing(p: YamlDoc.Part, b: JsonObject) {
        b.number("every")?.let { if (it != 0 && it !in 60..10080) wrong(p, "\"every\" is minutes: 0 (only by hand) or 60 to 10080 (1440 is a day, 10080 a week).", "every") }
        val key = if ((b.number("every") ?: 0) >= 10080) "every" else if (b.text("schedule").equals("weekly", true)) "schedule" else return
        if ((b["days"] as? JsonArray).isNullOrEmpty()) wrong(p, "\"days\" is needed for a weekly one: days: [mon].", key)
        if (listOf("schedule", "every").all { it in b }) wrong(p, "\"schedule\" and \"every\" say the same thing: keep one.", "every")
    }

    /** [b] with the saved schedule it names by its id: the file calls it by name, or by its times when it has none. */
    private fun linked(p: YamlDoc.Part, b: JsonObject): JsonObject {
        timing(p, b)
        val times = listOf("schedule", "every", "at", "days")
        // Times of its own: a sync that followed a saved schedule no longer does.
        val ask = b.text("savedSchedule") ?: return if ("savedSchedule" !in b && times.any { it in b }) JsonObject(b + ("savedSchedule" to JsonNull)) else b
        times.firstOrNull { it in b }?.let { wrong(p, "\"savedSchedule\" has its own times: take \"$it\" out, or \"savedSchedule\".", it) }
        val s = web.findSchedule(ask, d) ?: d.settings.savedSchedules.firstOrNull { Schedules.title(it).equals(ask, ignoreCase = true) }
            ?: wrong(p, "No saved schedule is called \"$ask\", here or in this file.", "savedSchedule")
        return JsonObject(b + ("savedSchedule" to JsonPrimitive(s.id)))
    }

    private fun schedule(p: YamlDoc.Part) {
        val b = body(p, SetupWords.SCHEDULE, "A saved schedule")
        val name = nameOf("schedule", p, b)
        timing(p, b)
        val all = d.settings.savedSchedules
        val cur = theOne(p, b, name, all, SavedSchedule::id, SavedSchedule::name) ?: all.firstOrNull { it.name.isBlank() && Schedules.title(it).equals(name, ignoreCase = true) }
        val next = checkedSchedule(cur, name.takeUnless { cur != null && cur.name.isBlank() && Schedules.title(cur).equals(it, ignoreCase = true) }, b.number("every"), b.text("at"), SetupWords.days(b))
            .let { s -> if (cur == null) b.text("id")?.let { s.copy(id = it) } ?: s else s }
        step("schedule", next.id, name, p, cur?.let(SetupExport::schedule), SetupExport.schedule(next)) { commit { Schedules.save(it, next) } }
        d = Schedules.save(d, next)
    }

    private fun label(p: YamlDoc.Part) {
        val b = body(p, SetupWords.LABEL, "A label")
        val name = nameOf("label", p, b)
        val c = b.text("color") ?: wrong(p, "\"color\" is needed: ${Labels.BASE.joinToString(", ")}, or \"#RRGGBB\".")
        val color = c.lowercase().takeIf { Labels.isBase(it) } ?: Html.customColor(c) ?: wrong(p, "\"color\" is one of ${Labels.BASE.joinToString(", ")}, or \"#RRGGBB\" (in quotes).", "color")
        val all = d.settings.labels
        // A ready colour is its own label: naming it is all there is to do.
        val cur: Label? = if (Labels.isBase(color)) all.firstOrNull { it.id == color } else theOne(p, b, name, all.filter { !Labels.isBase(it.id) }, Label::id, Label::name)
        val newId = "l-" + UUID.randomUUID().toString().take(8)
        val change: (StoreData) -> StoreData = { s ->
            if (cur == null) Labels.save(s, color, name) { newId }.first
            else Labels.rename(if (Labels.isBase(cur.id)) s else Labels.recolor(s, cur.id, color), cur.id, name)
        }
        val after = change(d)
        val made = after.settings.labels.firstOrNull { l -> if (cur != null) l.id == cur.id else l !in all } ?: wrong(p, "There is already a label like this one, with another name or colour.")
        step("label", made.id, name, p, cur?.let(SetupExport::label), SetupExport.label(made)) { commit(change) }
        d = after
    }

    private fun profile(p: YamlDoc.Part) {
        val b = body(p, SetupWords.PROFILE, "A profile")
        val name = nameOf("profile", p, b)
        val cur = theOne(p, b, name, d.settings.syncProfiles, SyncProfile::id, SyncProfile::name)
        val asked = JsonObject(linked(p, b) - "id")
        val next = web.checkedProfile(web.profileFrom(cur ?: SyncProfile(b.text("id") ?: SyncProfiles.newId()), asked, d), d)
        step("profile", next.id, name, p, cur?.let { SetupExport.profile(web, it, d) }, SetupExport.profile(web, next, d)) { commit { SyncProfiles.save(it, next) } }
        d = SyncProfiles.save(d, next)
    }

    /** [b] with the options of the profile it names, under those it gives itself. A two-way sync has its own switch for removals. */
    private fun withProfile(p: YamlDoc.Part, b: JsonObject): JsonObject {
        val ask = b.text("profile") ?: return b
        val pr = SyncProfiles.named(d, ask) ?: wrong(p, "No profile is called \"$ask\", here or in this file.", "profile")
        val from = SetupExport.asSync(web.profileJson(pr, d), twoWay = b.flag("twoWay") == true)
        val times = setOf("every", "at", "days", "savedSchedule", "schedule")
        val own = if (times.any { it in b }) times else emptySet()
        val matching = JsonObject((from["matching"] as? JsonObject).orEmpty() + (b["matching"] as? JsonObject).orEmpty())
        return JsonObject(from.filterKeys { it !in own } + b.filterKeys { it != "profile" } + if (matching.isEmpty()) emptyMap() else mapOf("matching" to matching))
    }

    // ------------------------------------------------------------------ services and playlists

    /** The service or account the file calls [ask]: its id (spotify, spotify@2) or its name here. */
    private fun service(p: YamlDoc.Part, ask: String?): MusicProvider {
        if (ask == null) wrong(p, "\"service\" is needed: spotify, tidal, csv… or the account's name here.")
        val here = multiConnectors()
        val called = here.filter { it.label(env).equals(ask, ignoreCase = true) }
        if (called.size > 1) wrong(p, "${called.size} accounts are called \"$ask\": use the id (${called.joinToString(", ") { it.id }}).", "service")
        return Providers.byId(ask) ?: called.firstOrNull()
            ?: wrong(p, "No service or account here is called \"$ask\". Here: ${here.joinToString(", ") { it.id }}. Accounts are signed in on Trackhop's page, never in this file.", "service")
    }

    /** What [side] of the file says: the service, and the playlist by its id; a playlist given by name is looked up there. */
    private class Side(val service: MusicProvider, val playlist: String?, val name: String?, val link: String?) {
        val json: JsonObject get() = buildJsonObject { put("service", service.id); playlist?.let { put("playlist", it) }; link?.let { put("link", it) } }
    }

    private fun side(p: YamlDoc.Part, key: String, now: PlaylistRef?, target: Boolean): Side {
        val at = p.fields?.get(key) ?: wrong(p, "\"$key\" is needed: its \"service\" and its \"playlist\".")
        return side(at, now, target)
    }

    /** [now]: what is here already; a playlist that is still the same one is not asked for again, so that an apply that changes nothing asks no service. */
    private fun side(at: YamlDoc.Part, now: PlaylistRef?, target: Boolean): Side {
        val f = at.fields ?: wrong(at, "A playlist is written as \"service: …\" and \"playlist: …\".")
        fun t(k: String) = f[k]?.text?.trim()?.takeIf { it.isNotEmpty() }
        val s = service(at, t("service"))
        val name = t("name")
        t("playlist")?.let { return Side(s, it, name, null) }
        t("link")?.let { return Side(s, null, name, it) }
        if (name == null) { if (target) return Side(s, null, null, null) else wrong(at, "\"playlist\" is needed: its id on ${s.label(env)} (trackhop playlists ${s.id}), or its \"name\".") }
        if (now != null && now.provider == s.id && now.playlistId != null && now.playlistName.equals(name, ignoreCase = true)) return Side(s, now.playlistId, name, null)
        if (!web.usable(s)) wrong(at, "${s.label(env)} is not connected.", "service")
        val found = lists(s, target).filter { it.name.trim().equals(name, ignoreCase = true) }
        if (found.size > 1) wrong(at, "${s.label(env)} has ${found.size} playlists called \"$name\": give the \"playlist\" (${found.joinToString(", ") { it.id }}).", "name")
        val id = found.firstOrNull()?.id ?: wrong(at, "${s.label(env)} has no playlist${if (target) " of yours" else ""} called \"$name\"." + if (target) " For a new one, leave \"name\" out: it is made at the first run." else "", "name")
        return Side(s, id, name, null)
    }

    /** Whether [ref] is the playlist [s] says. A target with no playlist named is whichever one was made for it. */
    private fun same(ref: PlaylistRef, s: Side, target: Boolean): Boolean {
        if (ref.provider != s.service.id) return false
        if (s.playlist != null) return ref.playlistId == s.playlist || !target && s.service.linkOnly && runBlocking { web.linkedPlaylist(s.service, s.playlist) } == ref.playlistId
        if (s.link != null) return ref.link == s.link || runBlocking { web.linkedPlaylist(s.service, s.link) } == ref.playlistId
        return target
    }

    private fun moved(p: YamlDoc.Part, key: String, what: String, name: String, ref: PlaylistRef): Nothing {
        val now = Providers.byId(ref.provider)?.label(env) ?: ref.provider
        wrong(p, "$what \"$name\" is here with another $key ($now: ${ref.playlistName}). A file does not move it to other playlists: give this one another name, or change that one in Trackhop.", key)
    }

    // ------------------------------------------------------------------ playlists by rules

    private fun rules(all: List<YamlDoc.Part>) {
        class Entry(val p: YamlDoc.Part, val b: JsonObject, val name: String, val cur: RuleList?, val id: String)
        // All of them known by name first: one may read another written further down.
        val list = ArrayList<Entry>()
        for (p in all) item(p) {
            val b = body(p, SetupWords.RULES, "A playlist by rules")
            val name = nameOf("rules", p, b)
            val cur = theOne(p, b, name, d.settings.ruleLists, RuleList::id, RuleList::name)
            val id = cur?.id ?: b.text("id")?.also { if (!GIVEN_ID.matches(it)) wrong(p, "\"id\" is letters, digits, - and _ (at most 100).", "id") } ?: UUID.randomUUID().toString()
            list += Entry(p, b, name, cur, id)
        }
        fun put(l: RuleList) { d = d.copy(settings = d.settings.copy(ruleLists = d.settings.ruleLists.filter { it.id != l.id } + l)) }
        list.filter { it.cur == null }.forEach { put(RuleList(it.id, it.name)) }
        val made = ArrayList<Pair<Entry, RuleList>>()
        for (e in list) item(e.p) {
            val base = e.cur ?: RuleList(e.id, e.name)
            fun inputs(key: String, now: List<RuleInput>): List<RuleInput> {
                val parts = e.p.fields?.get(key)?.items ?: return now
                return parts.map { at ->
                    val s = service(at, at.fields?.get("service")?.text)
                    val asked = at.fields?.get("playlist")?.text ?: at.fields?.get("name")?.text
                    now.firstOrNull { it.provider == s.id && (it.playlistId == asked || at.fields?.get("playlist") == null && it.name.equals(asked, ignoreCase = true)) } ?: run {
                        val x = side(at, null, target = false)
                        if (!web.usable(s)) wrong(at, "${s.label(env)} is not connected.", "service")
                        val found = lists(s, false).firstOrNull { it.id == x.playlist } ?: wrong(at, tx("web_has_no_playlist_with_the_id", s.id, x.playlist.orEmpty()), "playlist")
                        RuleInput(s.id, found.id, found.name)
                    }
                }
            }
            val from = inputs("from", base.from)
            val minus = inputs("minus", base.minus)
            val next = RulesServer.checked(env, RulesServer.changed(web, base, JsonObject(e.b - setOf("from", "minus", "id"))).copy(name = e.name, from = from, minus = minus))
            put(next)
            made += e to next
        }
        val byId = d.settings.ruleLists.associateBy { it.id }
        fun reaches(l: RuleList, id: String, been: MutableSet<String>): Boolean = l.lists.any { i -> i.provider == RulesProvider.SERVICE && (i.playlistId == id || been.add(i.playlistId) && byId[i.playlistId]?.let { reaches(it, id, been) } == true) }
        for ((e, l) in made) item(e.p) {
            if (reaches(l, l.id, HashSet())) wrong(e.p, env.text("rules_error_loop"), "from")
            step("rules", l.id, e.name, e.p, e.cur?.let { SetupExport.rules(env, it, byId.values) }, SetupExport.rules(env, l, byId.values)) {
                commit { s -> s.copy(settings = s.settings.copy(ruleLists = if (s.settings.ruleLists.any { it.id == l.id }) s.settings.ruleLists.map { if (it.id == l.id) l else it } else s.settings.ruleLists + l)) }
            }
        }
    }

    // ------------------------------------------------------------------ syncs

    private fun sync(p: YamlDoc.Part) {
        val b0 = body(p, SetupWords.SYNC, "A sync")
        val name = nameOf("sync", p, b0)
        val own = d.jobs.filter { web.twinOriginal(it) == null && SharedGroups.sharedSide(it) == null }
        val cur = theOne(p, b0, name, own, SyncJob::id, SyncJob::name)
        if (cur == null) d.jobs.firstOrNull { it !in own && if (b0.text("id") != null) it.id == b0.text("id") else it.name.equals(name, ignoreCase = true) }?.let { j ->
            web.twinOriginal(j)?.let { wrong(p, "\"$name\" is the ↔ half of \"${it.name}\": write that one, with \"twoWay: true\".", "name") }
            wrong(p, "\"$name\" is part of the multi sync or shared playlist \"${web.multiOf(j)?.name ?: j.name}\": a multi sync goes under \"multi\".", "name")
        }
        val src = side(p, "source", cur?.source, target = false)
        val dst = side(p, "target", cur?.target, target = true)
        val b = JsonObject(linked(p, withProfile(p, b0)) - setOf("id", "source", "target"))
        val listens = cur?.radio != null || cur == null && RadioConnectors.isRadio(src.service.id)
        if (listens) SetupWords.NOT_RADIO.firstOrNull { it in b0 }?.let { wrong(p, "A radio sync has no \"$it\": it listens in its window (\"radio\": days, start, end) and only adds.", it) }
        else if ("radio" in b0) wrong(p, "\"radio\" is for a sync whose source is a radio station.", "radio")
        if (cur == null) {
            val id = b0.text("id")
            if (id != null && !GIVEN_ID.matches(id)) wrong(p, "\"id\" is letters, digits, - and _ (at most 100).", "id")
            val job = web.newSyncFrom(JsonObject(b + mapOf("name" to JsonPrimitive(name), "source" to src.json, "target" to dst.json)), id, d, ::lists)
            step("sync", job.id, name, p, null, SetupExport.sync(env, job, d), listOfNotNull(removes(null, job), if (dst.playlist == null) "a new playlist is made on ${dst.service.label(env)} at its first run" else null, web.conflictWarning(job))) {
                if (job.radio != null || job.shazam) web.keepListening(job)
                else { env.store.upsertJob(job); env.store.job(job.id)?.let { web.settlePair(null, it) } }
            }
            d = d.copy(jobs = d.jobs + job)
            return
        }
        // A sync from Shazam reads the playlist Shazam fills: that is its source here.
        if (!(cur.shazam && src.service.id == RadioConnectors.SHAZAM) && !(cur.via != null && cur.via == src.service.id) && !same(cur.source, src, target = false)) moved(p, "source", "The sync", name, cur.source)
        if (!same(cur.target, dst, target = true)) moved(p, "target", "The sync", name, cur.target)
        val edited = web.editedSync(cur, b, d)
        val paired = cur.linkedJobId?.let { env.store.job(it) } != null
        val two = b.flag("twoWay")?.takeIf { it != paired }
        val back = b.flag("twoWayRemovals")?.takeIf { it != cur.twoWayRemovals }
        val next = if (two == null && back == null) edited else web.pairing(edited, two, back)
        step("sync", cur.id, name, p, SetupExport.sync(env, cur, d), SetupExport.sync(env, next, d), listOfNotNull(removes(cur, next))) {
            // Made again on the sync as it is by then: a run may have ended in between.
            env.store.changeJob(cur.id) { j -> web.editedSync(j, b).copy(linkedJobId = next.linkedJobId, twoWayRemovals = next.twoWayRemovals) }
            env.store.job(cur.id)?.let { web.settlePair(cur, it) }
        }
        d = d.copy(jobs = d.jobs.map { if (it.id == cur.id) next else it })
    }

    /** A word for a sync that will take songs away and did not before. */
    private fun removes(was: SyncJob?, now: SyncJob): String? = when {
        now.mirrorRemovals && was?.mirrorRemovals != true && now.target.playlistId != null -> "from now on it takes out of ${now.target.playlistName} the songs its source does not have"
        now.twoWayRemovals && was?.twoWayRemovals != true -> "from now on a song taken out of one of the two playlists leaves the other too"
        else -> null
    }

    // ------------------------------------------------------------------ multi syncs

    private fun multi(p: YamlDoc.Part) {
        val b0 = body(p, SetupWords.MULTI, "A multi sync")
        val name = nameOf("multi", p, b0)
        val group = theOne(p, b0, name, d.groups.filter { Nway.isGroup(it) }, SharedGroup::id, SharedGroup::name)
        val b = linked(p, b0)
        val members = group?.let { web.multiMembers(it) }.orEmpty()
        val source = members.firstOrNull()?.takeIf { it.main }
        val src = side(p, "source", source?.playlist, target = false)
        val targets = p.fields?.get("targets")?.items?.takeIf { it.isNotEmpty() } ?: wrong(p, "\"targets\" is needed: one or more playlists, each after a dash.")
        val saved = b.text("savedSchedule")?.let { Schedules.find(d, it) }
        fun way(at: YamlDoc.Part) = at.fields?.get("way")?.text?.let { wayOf(it) ?: wrong(at, "\"way\" is exact, keep or two_way.", "way") }
        fun agreed(at: YamlDoc.Part) = at.fields?.get("confirm")?.text == "true"
        /** Written by hand as the API's, so that a list by rules of this same file can be the source. */
        fun itemOf(s: Side, at: YamlDoc.Part, asSource: Boolean): NwayEdit.Item =
            if (s.service === RulesProvider) NwayEdit.Item(s.service.id, s.playlist, lists(s.service, false).firstOrNull { it.id == s.playlist }?.name ?: wrong(at, "No playlist by rules has that id."), mode = NwayEdit.Mode.TWO_WAY, owned = true)
            else web.itemOf(JsonObject(s.json + if (asSource) emptyMap() else mapOf("way" to JsonPrimitive(wayKey(way(at) ?: NwayEdit.Mode.KEEP)), "confirm" to JsonPrimitive(agreed(at)))), asSource)
        val waits = "the songs only that playlist has stay until you say they may go: on the multi sync's page, or \"confirm: true\" here"
        if (group == null) {
            val sides = targets.map { at -> var s: Side? = null; item(at) { s = side(at, null, target = true) }; at to (s ?: return) }
            val timed = timed(BLANK, JsonObject(b - "savedSchedule"))
            val spec = MultiSpec(name, itemOf(src, p.fields.getValue("source"), true), sides.map { (at, s) -> itemOf(s, at, false) }, Timing.interval(timed), timed.at, timed.days, b.flag("enabled") ?: true, b0.text("id"), schedule = saved)
            web.checkedMulti(spec)
            val notes = sides.filter { it.second.playlist == null }.map { "a new playlist is made on ${it.second.service.label(env)}" } +
                if (spec.targets.any { it.mode == NwayEdit.Mode.EXACT && it.asked != true && it.playlistId != null }) listOf(waits) else emptyList()
            steps += Step("multi", name, Action.MAKE, p.line, notes = notes) {
                val made = web.createMulti(spec)
                Nway.members(env.store.data.jobs, made.id).filter { it.down.id != made.jobId }.forEach { noted("target", it.down.id) }
                made.id
            }
            return
        }
        named += "multi:${group.id}"
        if (source == null || !same(source.playlist, src, target = false)) moved(p, "source", "The multi sync", name, source?.playlist ?: PlaylistRef("", null, ""))
        val left = members.filter { it !== source }.toMutableList()
        val changes = ArrayList<Change>()
        val notes = ArrayList<String>()
        val todo = ArrayList<() -> Unit>()
        val before = NwayEdit.draftOf(group, Nway.members(d.jobs, group.id))
        var after = before
        fun group() = web.multiGroup(group.id) ?: throw IllegalStateException("The multi sync is gone.")
        // The ones that name their playlist first: one without takes what is left on its service.
        for (at in targets.sortedBy { t -> if (listOf("playlist", "name").any { t.fields?.containsKey(it) == true }) 0 else 1 }) item(at) {
            val ask = service(at, at.fields?.get("service")?.text)
            val known = left.firstOrNull { m -> m.playlist.provider == ask.id && at.fields?.get("playlist")?.text.let { it == null || it == m.playlist.playlistId } && (at.fields?.containsKey("playlist") == true || at.fields?.get("name")?.text.let { it == null || it.equals(m.playlist.playlistName, ignoreCase = true) }) }
            if (known == null) {
                val i = itemOf(side(at, null, target = true), at, false)
                val label = "${ask.label(env)}: ${i.name.ifEmpty { "a new playlist" }}"
                changes += Change("target", null, JsonPrimitive(label))
                if (i.mode == NwayEdit.Mode.EXACT && i.asked != true && i.playlistId != null) notes += waits
                after = after.copy(targets = after.targets + i)
                todo += {
                    val had = Nway.members(env.store.data.jobs, group.id).map { it.down.id }.toSet()
                    web.addTarget(group(), i.provider, i.playlistId, i.mode, asked = i.asked)
                    Nway.members(env.store.data.jobs, group.id).map { it.down.id }.filter { it !in had }.forEach { noted("target", it) }
                }
                return@item
            }
            left -= known
            named += "target:${known.down.id}"
            val way = way(at) ?: return@item
            val now = NwayEdit.modeOf(known)
            if (way != now) {
                changes += Change("way of ${web.memberName(known)}", JsonPrimitive(wayKey(now)), JsonPrimitive(wayKey(way)))
                if (way == NwayEdit.Mode.EXACT && !agreed(at)) notes += waits
                after = after.copy(targets = after.targets.map { if (it.downId == known.down.id) it.copy(mode = way, asked = agreed(at)) else it })
                todo += { web.setWay(group(), known.down.id, way, asked = agreed(at)) }
            } else if (known.down.unconfirmedExact && agreed(at)) {
                changes += Change("the yes for ${web.memberName(known)}", JsonPrimitive(false), JsonPrimitive(true))
                todo += { web.setWay(group(), known.down.id, way, asked = true) }
            }
        }
        if (after != before) runBlocking { NwayEdit.checked(env, after, before) }
        val anchor = source.down
        val timed = web.linked(timed(anchor, b), b, d)
        val (was, will) = SetupExport.timing(anchor, d) to SetupExport.timing(timed, d)
        if (was != will) {
            (was.keys + will.keys).filter { was[it] != will[it] }.forEach { changes += Change(it, was[it], will[it]) }
            todo += { commit { NwayEdit.scheduled(it, group.id, timed.scheduleId, Schedules.specOf(timed)) } }
        }
        val on = members.flatMap { listOfNotNull(it.down, it.up) }.any { it.enabled }
        b.flag("enabled")?.takeIf { it != on }?.let { v ->
            changes += Change("enabled", JsonPrimitive(on), JsonPrimitive(v))
            todo += { commit { s -> s.copy(jobs = s.jobs.map { if (SharedGroups.sharedSide(it) == group.id) it.copy(enabled = v, scheduledOn = if (v) null else it.scheduledOn) else it }) } }
        }
        val gone = left.filter { prune && ours("target", it.down.id) }
        gone.forEach { m -> steps += Step("target", "$name: ${web.memberName(m)}", Action.DELETE, p.line, notes = listOf("its playlist stays as it is"), madeByFile = true) { web.removeTarget(group(), m.down.id); null } }
        (left - gone.toSet()).forEach { m -> notes += "${web.memberName(m)} is one of its targets and not in the file: it stays" }
        if ((todo.isNotEmpty() || gone.isNotEmpty()) && web.runner.isGroupRunning(group.id)) wrong(p, "\"$name\" is running now: apply the file once it has finished.")
        steps += Step("multi", name, if (changes.isEmpty()) Action.SAME else Action.CHANGE, p.line, changes, notes.distinct()) { todo.forEach { it() }; group.id }
    }

    // ------------------------------------------------------------------ notifications and the webhook

    /**
     * The value of the environment variable the file names under [key]: what the command line sent with the
     * file (its own environment), else the server's. Only names that begin with [SetupWords.SECRET]: a file
     * must not have the server send any other variable of its own to an address the file chooses. On a server
     * shared by several people only the admin's file reads the server's.
     */
    private fun secret(p: YamlDoc.Part, key: String, name: String): String? {
        if (!SetupWords.SECRET_NAME.matches(name)) wrong(p, "\"$key\" is the name of an environment variable that begins with ${SetupWords.SECRET} (${SetupWords.SECRET}PHONE), never the value itself.", key)
        return (secrets[name] ?: if (web.sharedRoot == null) environment(name) else null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun channel(p: YamlDoc.Part) {
        val b = body(p, SetupWords.CHANNEL, "A notification channel")
        val name = nameOf("channel", p, b)
        val cur = theOne(p, b, name, Notify.channels(env), Notify.Channel::id, Notify.Channel::name)
        val kind = Notify.Kind.of(b.text("kind") ?: cur?.kind?.id) ?: wrong(p, "\"kind\" is one of ${Notify.Kind.entries.joinToString(", ") { it.id }}.", "kind")
        if (cur != null && cur.kind != kind) wrong(p, "\"$name\" is here as ${cur.kind.label}: give this one another name.", "kind")
        val events = (b["events"] as? JsonArray)?.map { e -> (e as JsonPrimitive).content.let { k -> Notify.Event.of(k) ?: wrong(p, "\"events\" has no $k: ${Notify.Event.entries.joinToString(", ") { it.key }}.", "events") } }?.toSet() ?: cur?.events ?: Notify.Event.entries.toSet()
        val at = p.fields?.get("settings")
        val given = at?.fields.orEmpty().mapValues { it.value.text?.trim().orEmpty() }
        val fresh = HashMap<String, String>()
        val notes = ArrayList<String>()
        for ((k, v) in given) {
            val f = kind.fields.firstOrNull { it.key == k.removeSuffix("Env") }?.takeIf { it.secret == k.endsWith("Env") }
            if (f == null) {
                if (kind.fields.any { it.key == k }) wrong(at!!, "\"$k\" is a secret: it does not go in a file. Put it in an environment variable and write ${k}Env: ${SetupWords.SECRET}${k.uppercase()}.", k)
                wrong(at!!, "${kind.label} has no \"$k\". It takes: ${kind.fields.joinToString(", ") { if (it.secret) it.key + "Env" else it.key }}.", k)
            }
            if (!f.secret) { if (f.url && Regex("://[^/]*@").containsMatchIn(v)) wrong(at!!, "\"$k\" has a password in it: it does not go in a file.", k); fresh[f.key] = v; continue }
            secret(at!!, k, v)?.let { fresh[f.key] = it } ?: run {
                if (cur == null || cur.value(f.key).isEmpty()) wrong(at, "The environment variable $v is not set, for this command or for the server.", k)
                notes += "$v is not set: the ${f.label.lowercase()} saved here stays"
            }
        }
        val values = kind.fields.associate { f -> f.key to (fresh[f.key] ?: if (f.secret) "" else cur?.value(f.key) ?: f.default) }
        val id = cur?.id ?: b.text("id") ?: Notify.newId()
        // A secret the file does not name and is not here yet: the rest is checked, and the channel waits for it, off.
        val want = b.flag("enabled") ?: cur?.enabled ?: true
        val lacking = kind.fields.filter { f -> f.secret && !f.optional && values.getValue(f.key).isEmpty() && cur?.value(f.key).isNullOrEmpty() }
        val checked = Notify.build(id, kind, name, want, events, values + lacking.associate { it.key to if (it.url) "https://example.invalid/" else "0" }, cur).getOrThrow()
        val next = if (lacking.isEmpty()) checked else checked.copy(enabled = false, values = checked.values + lacking.associate { it.key to "" })
        if (lacking.isNotEmpty()) notes += "off until its ${lacking.joinToString(" and ") { it.label.lowercase() }} is given: in Settings › Notifications, or with ${lacking.joinToString(" and ") { it.key + "Env" }} here"
        web.internalAddressProblem(next)?.let { wrong(at ?: p, it) }
        val now = cur?.let(SetupExport::channel)
        val news = kind.fields.filter { f -> f.secret && cur != null && next.value(f.key) != cur.value(f.key) }.map { "settings.${it.key}" to JsonPrimitive("a new value") }
        step("channel", id, name, p, now, JsonObject(SetupExport.channel(next) + news), notes) {
            Notify.put(env, if (cur == null) next else Notify.channel(env, id)?.let { was -> next.copy(values = next.values.mapValues { (k, v) -> if (v == cur.value(k)) was.value(k) else v }) } ?: next)
        }
    }

    private fun webhook(p: YamlDoc.Part) {
        val b = body(p, SetupWords.WEBHOOK, "The webhook")
        val notes = ArrayList<String>()
        fun value(key: String, has: Boolean): String? = b.text(key)?.let { n -> secret(p, key, n) ?: if (has) { notes += "$n is not set: what is saved here stays"; null } else wrong(p, "The environment variable $n is not set, for this command or for the server.", key) }
        val was = Api.webhook(env)
        val url = value("urlEnv", was.isNotEmpty()) ?: was
        val word = value("secretEnv", Api.hasSecret(env))
        if (url.isEmpty()) wrong(p, "\"urlEnv\" is needed: the environment variable with the webhook's address (it often opens a door by itself, so it does not go in the file).")
        val given = buildJsonObject { word?.let { put("secret", it) }; b["events"]?.let { put("events", it) } }
        web.changeWebhook(url, given, true) { _, why -> throw IllegalArgumentException(why) }
        val now = SetupExport.webhook(env)
        val then = now?.let { JsonObject(it + listOfNotNull(b["events"]?.let { e -> "events" to SetupExport.sorted(e as JsonArray, Api.EVENTS) }, ("address" to JsonPrimitive("a new value")).takeIf { url != was }, ("secret" to JsonPrimitive("a new value")).takeIf { word != null && !Api.secretIs(env, word) })) }
        steps += if (then == null) Step("webhook", "webhook", Action.MAKE, p.line, notes = notes) { web.changeWebhook(url, given, false) { _, why -> throw IllegalStateException(why) }; null }
            else (then.keys.filter { then[it] != now[it] }.map { Change(it, now[it], then[it]) }).let { c -> Step("webhook", "webhook", if (c.isEmpty()) Action.SAME else Action.CHANGE, p.line, c, notes) { web.changeWebhook(url, given, false) { _, why -> throw IllegalStateException(why) }; null } }
    }

    // ------------------------------------------------------------------ settings

    private fun settings(p: YamlDoc.Part) {
        val b = body(p, SetupWords.SETTINGS, "\"settings\"")
        val now = SetupExport.settings(web)
        val notes = ArrayList<String>()
        fun plain(e: JsonElement?): String = when (e) { is JsonArray -> e.map { plain(it) }.sorted().joinToString("|", "[", "]"); is JsonPrimitive -> e.contentOrNull.orEmpty().trim().trimEnd('/'); else -> "" }
        val change = LinkedHashMap(b.filterKeys { it != "lidarrApiKeyEnv" }.filter { (k, v) -> k !in now || if (k == "fileNamePatterns") v != now[k] else plain(v) != plain(now[k]) }.mapValues { (_, v) -> if (v is JsonNull) JsonPrimitive("") else v })
        // Fewer kept is some deleted at once: a file never deletes, so that is done on its page.
        for (k in listOf("destinationCopies", "historyDays")) (change[k] as? JsonPrimitive)?.content?.toIntOrNull()?.let { n ->
            val choices = if (k == "historyDays") PlaylistHistory.DAY_CHOICES else DestinationCopies.KEEP_CHOICES
            if (n !in choices) wrong(p, "\"$k\" is one of ${choices.joinToString(", ")}.", k)
            if (n < (now[k] as JsonPrimitive).content.toInt()) { change -= k; notes += "\"$k\" stays ${plain(now[k])}: $n would delete some of what is kept, and only its page does that" }
        }
        b.text("lidarrApiKeyEnv")?.let { n ->
            val saved = LidarrSettings.read(env).apiKey
            val v = secret(p, "lidarrApiKeyEnv", n)
            if (v == null) { if (saved.isEmpty()) wrong(p, "The environment variable $n is not set, for this command or for the server.", "lidarrApiKeyEnv"); notes += "$n is not set: the key saved here stays" }
            else if (v != saved) change["lidarrApiKey"] = JsonPrimitive(v)
        }
        val names = JsonObject(listOf("fileNameLayout" to "layout", "fileNamePatterns" to "patterns").mapNotNull { (k, api) -> change[k]?.let { api to it } }.toMap())
        val rest = JsonObject(change.filterKeys { it !in SetupWords.OWN_SETTINGS })
        val no: (Int, String) -> Unit = { _, why -> throw IllegalArgumentException(why) }
        if (names.isNotEmpty()) web.changeFileNames(names, true, no)
        if (rest.isNotEmpty()) web.changeSettings(rest, true, { _, _ -> }, no)
        val changes = change.map { (k, v) -> if (k == "lidarrApiKey") Change(k, null, JsonPrimitive("a new value")) else Change(k, now[k], v) }
        steps += Step("settings", "settings", if (changes.isEmpty()) Action.SAME else Action.CHANGE, p.line, changes, notes) {
            if (names.isNotEmpty()) web.changeFileNames(names, false, no)
            (change["destinationCopies"] as? JsonPrimitive)?.content?.toIntOrNull()?.let { DestinationCopies.setKeep(env, it) }
            (change["historyDays"] as? JsonPrimitive)?.content?.toIntOrNull()?.let { PlaylistHistory.setDays(env, it) }
            JsonObject(change).flag("unplayableWeekly")?.let { PlaylistCheck.set(env, it) }
            if (rest.isNotEmpty()) web.changeSettings(rest, false, { _, _ -> }, no)
            null
        }
    }

    /** The artists and songs never added: those the file has are put on the list, none is taken off it. */
    private fun blocklist(p: YamlDoc.Part) {
        val lines = (p.items ?: wrong(p, "\"blocklist\" is a list: Artist, or Artist - Title, each after a dash.")).map { i -> i.text?.takeIf { Blocklist.parse(it) != null } ?: wrong(i, "This is an artist, or \"Artist - Title\".") }
        val all = d.settings.blocklist
        val news = lines.filter { Blocklist.find(all, it) == null }
        steps += Step("blocklist", "blocklist", if (news.isEmpty()) Action.SAME else Action.CHANGE, p.line, news.map { Change("blocked", null, JsonPrimitive(it)) }) { web.blockLines(news); null }
    }

    // ------------------------------------------------------------------ what the file does not have

    /** What is here and not in the file: it stays, but for what an earlier apply made when [prune] is asked. */
    private fun rest() {
        val used = LinkedHashSet<String>()
        fun over(kind: String, id: String, name: String, why: String? = null, delete: () -> Unit) {
            if ("$kind:$id" in named) return
            val ours = ours(kind, id)
            val go = prune && ours && why == null
            if (go) used += "$kind:$id"
            steps += Step(kind, name, if (go) Action.DELETE else Action.LEFT, notes = listOfNotNull(why), madeByFile = ours) { delete(); env.store.updateSettings { it.copy(madeByFile = it.madeByFile - "$kind:$id") }; null }
        }
        d.jobs.filter { web.twinOriginal(it) == null && SharedGroups.sharedSide(it) == null }.forEach { j -> over("sync", j.id, j.name) { env.store.job(j.id)?.let(web::deletePair) } }
        env.store.data.groups.filter { Nway.isGroup(it) }.forEach { g ->
            over("multi", g.id, g.name, if (prune && ours("multi", g.id) && web.runner.isGroupRunning(g.id)) "it is running now: apply the file again once it has finished" else null) { Nway.delete(env, g) }
        }
        // One still read by a sync or by another list stays: they would only fail.
        for (l in d.settings.ruleLists.reversed()) {
            val by = d.jobs.filter { "sync:${it.id}" !in used && it.source.provider == RulesProvider.SERVICE && it.source.playlistId == l.id }.map { it.name } +
                d.settings.ruleLists.filter { o -> "rules:${o.id}" !in used && o.id != l.id && o.lists.any { it.provider == RulesProvider.SERVICE && it.playlistId == l.id } }.map { it.name }
            over("rules", l.id, l.name, if (prune && by.isNotEmpty() && ours("rules", l.id)) env.text("rules_error_used", by.joinToString(", ")) else null) { RulesProvider.delete(env, l.id) }
        }
        d.settings.syncProfiles.forEach { x -> over("profile", x.id, x.name) { commit { SyncProfiles.delete(it, x.id) } } }
        d.settings.savedSchedules.forEach { x -> over("schedule", x.id, Schedules.title(x)) { commit { Schedules.delete(it, x.id) } } }
        d.settings.labels.forEach { x -> over("label", x.id, x.name) { commit { Labels.delete(it, x.id) } } }
        Notify.channels(env).forEach { c -> over("channel", c.id, c.name) { Notify.remove(env, c.id) } }
    }

    companion object {
        /** A new multi sync's times: every day, unless the file says others. */
        private val BLANK = Timing.apply(SyncJob("", "", PlaylistRef(""), PlaylistRef("")), 1440, null, emptyList())

        /** The server's environment; a test's own. */
        internal var environment: (String) -> String? = System::getenv

        /** One file at a time: two would each plan on what the other is changing. */
        private val ONE = Any()

        /** The plan of [text], and with [go] what was done of it. */
        fun <T> with(web: Web, text: String, secrets: Map<String, String>, prune: Boolean, use: (Apply, List<Step>) -> T): T = synchronized(ONE) {
            val root = try { YamlDoc.read(text) } catch (e: YamlDoc.Wrong) { throw Problems(listOf(e)) }
            val a = Apply(web, root, secrets, prune)
            use(a, a.plan())
        }

        private fun <T> runBlocking(b: suspend () -> T): T = kotlinx.coroutines.runBlocking { b() }
    }
}
