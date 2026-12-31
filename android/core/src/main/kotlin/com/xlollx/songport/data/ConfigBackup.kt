package com.xlollx.songport.data

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ArtistAlerts
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.sync.Wrapped
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Trackhop's whole set-up in one file (`.trackhop`), to move it to another phone or between the
 * app, Docker and Trackhop Desktop, which keep the same data: the syncs, the services added (not
 * signed in), the matches chosen by hand and the tracks ignored, the settings, the File playlists
 * and, if asked, the run history.
 *
 * Never in it: sign-ins and passwords (the token vault), client secrets, the app lock, and what only
 * means something on the device that wrote it (the Android backup folder, caches of failed
 * searches). After an import the services are signed in again, and the syncs carry on where they were.
 */
object ConfigBackup {
    const val FORMAT = "trackhop-config"
    const val VERSION = 1
    const val EXTENSION = "trackhop"

    /** How long a "got it" from a file waits for a run here to find its song missing again. */
    private const val GOT_MS = 90 * 86_400_000L

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class Snapshot(
        val format: String = FORMAT,
        val version: Int = VERSION,
        /** Who wrote it: "Trackhop 1.3.9 (Android)", "Trackhop server 0.4.0"… for the import's message. */
        val writtenBy: String = "",
        val writtenAt: Long = 0,
        val jobs: List<SyncJob> = emptyList(),
        val reports: List<SyncReport> = emptyList(),
        val matchCache: Map<String, String> = emptyMap(),
        val ignoredTracks: Set<String> = emptySet(),
        /** The review's choices with when each was made ([StoreData.reviewDecisions]); none in files of 2.4.5 and older. */
        val reviewDecisions: Map<String, com.xlollx.songport.sync.ReviewDecision> = emptyMap(),
        /** As [StoreData.twoSongs]; left out when none (and unknown to 2.5.0 and older). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val twoSongs: Map<String, Long> = emptyMap(),
        /** Of [StoreData.partsOffers] those with a "Not this"; the others are found again. Left out when none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val partsOffers: Map<String, com.xlollx.songport.sync.PartsOffer> = emptyMap(),
        val settings: Settings = Settings(),
        /** File playlists: name (without .csv) -> the CSV's text. */
        val files: Map<String, String> = emptyMap(),
        /** The Wrapped history, with the run history only (it is the user's own past, like the runs). */
        val wrapped: List<Wrapped.Saved> = emptyList(),
        /** A few dated copies of the servers' play counts, by file name ([com.xlollx.songport.sync.PlayHistory.forBackup]); left out when none (and unknown to 2.5.0 and older). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val playCounts: Map<String, String> = emptyMap(),
        /** The installation that wrote it ([Settings.deviceId]) and how it calls itself ("Pixel 8"); "" in older files. */
        val device: String = "",
        val deviceName: String = "",
        /** The groups of the user's own playlists (shared/Nway), without their lists: the members fill them again. */
        val groups: List<com.xlollx.songport.shared.SharedGroup> = emptyList(),
        /** As [StoreData.serverKeys]: 0 in a file from before each server of one's own had its keys (2.4.5 and older). */
        val serverKeys: Int = 0,
        /**
         * The matches of [matchCache] the engine found by itself, as [StoreData.autoMatches]: a later matching
         * checks them again on the next device too. Left out when there are none; in a file without it (2.4.6
         * and older) every match counts as chosen by the user, as it did.
         */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val autoMatches: Map<String, String> = emptyMap(),
        /** The web plugins installed, without their keys; left out when there are none (and unknown to older versions). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val plugins: List<com.xlollx.songport.plugins.SavedPlugin>? = null,
        /** Every plugin in use, plugin apps too, and what needs it; left out when there is none (and unknown to 2.4.6 and older). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val pluginsUsed: List<com.xlollx.songport.plugins.UsedPlugin>? = null,
        /** The do-it-yourself services, what is this user's in them too, never their sign-ins; left out when there are none (and unknown to 2.4.6 and older). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val diy: List<com.xlollx.songport.diy.SavedDiy>? = null,
        /** How many playlists shared with other people stayed where the file was written: their keys do not travel. Left out when none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val sharedLeft: Int = 0,
        /** Which folders were chosen there ([Folder.key]), never where they are: they mean nothing on another device. Left out when none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val folders: List<String> = emptyList(),
        // Of 2.6.0, each left out when there is nothing to say (and unknown to 2.5.0 and older).
        /** The missing songs ticked "got it" ([StoreData.wanted]), with when each was first seen. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val got: Map<String, Long> = emptyMap(),
        /** The playlists that have had the sentence in their description, as [StoreData.signed]: one taken away by hand is not put back. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val signed: Map<String, Long> = emptyMap(),
        /** The songs added by every run there has been, those no longer in the history too (Your numbers' total). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val added: Int = 0,
        /** The app's language, when one was chosen in it ("it", "pt-BR"). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val language: String = "",
        /** The look of a server's pages and the country of its concerts ([PAGES]). A phone does not use it, and hands it on. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val pages: Map<String, String> = emptyMap(),
        /** What a server's API had that this file does not carry: "webhook", "token". The encrypted one may ([EncryptedBackup.Secrets.server]). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val serverLeft: List<String> = emptyList(),
        /**
         * As [StoreData.ownFiles]: the target's songs that a sync holds for the user's own files. Without them the next
         * device could take such a song off, once its file is gone. Left out when there are none (2.5.0 and older read past it).
         */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val ownFiles: Map<String, Set<String>> = emptyMap(),
        /** As [StoreData.descriptions]: without it a description Trackhop wrote would pass for a person's, and be left as it is. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val descriptions: Map<String, com.xlollx.songport.sync.DescriptionFollow.State> = emptyMap(),
        /** As [StoreData.ownFilesRemovals]: what the syncs that [jobs] says only add remove as well, for 2.6.0 and later. Left out when there are none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val ownFilesRemovals: Map<String, com.xlollx.songport.sync.OwnFiles.Removes> = emptyMap(),
        /** The songs that did not play and were kept or taken out, to be looked for again ([com.xlollx.songport.sync.PlaysAgain]). Left out when there are none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val playsAgain: List<com.xlollx.songport.sync.PlaysAgain.Song> = emptyList(),
        /** The versions "Unplayable tracks" put in the place of songs that do not play ([com.xlollx.songport.sync.PutIn]), song ids only. Left out when there are none. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val putIn: Map<String, String> = emptyMap(),
    )

    /** The entries of a server's key-value store "ui" that travel. */
    private val PAGES = setOf("theme", "side", "sideCards", "style", "texture", "fill", "concertsCountry")

    /** The folders a device has of its own, by the setting that holds each. */
    enum class Folder(val key: String, val of: (Settings) -> String) {
        BACKUPS("backups", { it.backupFolder }),
        MISSING_SONGS("missing-songs", { it.wantedFolder }),
        GAMES("games", { it.gamesFolder }),
        CLONE_HERO("clone-hero", { it.cloneHeroFolder }),
        KODI("kodi", { it.kodiFolder }),
        WATCHED("watched", { it.watchedFolder }),
    }

    /**
     * What was in use where a file comes from and does not come with it, so it is to be chosen again here:
     * when the automatic backups run ([backups]; an older file says it too), which [folders] (an older file
     * does not say), and the playlists shared with other people, to join again ([shared]). [language]: the app's
     * there, for a phone that speaks another one. [server]: as [Snapshot.serverLeft], for a server.
     */
    data class Again(val backups: com.xlollx.songport.model.Schedule? = null, val folders: Set<Folder> = emptySet(), val shared: Int = 0, val language: String = "", val server: List<String> = emptyList()) {
        val any: Boolean get() = backups != null || folders.isNotEmpty() || shared > 0

        /** Without what has been chosen here by now. */
        fun left(here: Settings) = copy(
            backups = backups.takeIf { here.backupSchedule == com.xlollx.songport.model.Schedule.MANUAL },
            folders = folders.filterTo(LinkedHashSet()) { it.of(here).isBlank() },
        )
    }

    private fun again(env: Env, s: Snapshot) = Again(
        s.settings.backupSchedule.takeIf { it != com.xlollx.songport.model.Schedule.MANUAL },
        Folder.entries.filterTo(LinkedHashSet()) { it.key in s.folders },
        // On the device that wrote it they are still there.
        if (s.device == deviceId(env)) 0 else s.sharedLeft,
        s.language, s.serverLeft,
    ).left(env.store.data.settings)

    /** The playlists shared with other people, that a backup leaves here ([Snapshot.sharedLeft]); a collection not taken up yet counts too. */
    fun sharedLeft(d: StoreData): Int {
        val others = d.groups.filterNot { com.xlollx.songport.shared.Nway.isGroup(it) }
        return others.size + d.collections.count { c -> others.none { it.collectionId == c.id } }
    }

    /** Why a file cannot be brought in; [text] is the server's word, the app has its own. */
    enum class Unread(val text: String) {
        NOT_OURS("Not a Trackhop configuration file."),
        NOT_WHOLE("This file is not whole: it was cut short, or changed after it was saved. Take it again from where it was saved."),
        NEWER("This file comes from a newer Trackhop: update this one first."),
        TOO_LARGE("This file is too large for the memory Trackhop has here. The File playlists weigh the most: where it was saved, delete the copies you do not need and save it again."),
    }

    class Unreadable(val why: Unread) : IllegalArgumentException(why.text)

    /** Why [text], that [e] stopped the reading of, cannot be read. */
    internal fun unreadable(text: String, e: Throwable): Unreadable = Unreadable(when {
        e is OutOfMemoryError -> Unread.TOO_LARGE
        // What a save that failed leaves behind.
        text.isBlank() -> Unread.NOT_WHOLE
        FORMAT !in text || !text.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("{") -> Unread.NOT_OURS
        // Whole, and ours: something in it is of a version this one does not know.
        runCatching { Json.parseToJsonElement(text.removePrefix("\uFEFF")) }.isSuccess -> Unread.NEWER
        else -> Unread.NOT_WHOLE
    })

    /**
     * [paused]: scheduled syncs that came from another device and were turned off here, so they do
     * not run on both; [from] is how that device calls itself, for the notice.
     */
    data class Summary(
        val syncs: Int, val matches: Int, val files: Int, val runs: Int, val writtenBy: String, val writtenAt: Long,
        val paused: Int = 0, val from: String = "",
        /** Web plugins the file holds, or brought in. */
        val plugins: Int = 0,
        /** What the file's syncs and accounts need and this device does not have. */
        val missing: List<com.xlollx.songport.plugins.PluginNeeds.Missing> = emptyList(),
        /** Of [matches], those a person chose; the others the engine found by itself (a file of 2.4.6 or older does not tell them apart). */
        val chosen: Int = matches,
        /** What was in use there and is to be chosen again here. */
        val again: Again = Again(),
    )

    /** This installation's id, made on first use. */
    fun deviceId(env: Env): String {
        env.store.data.settings.deviceId.takeIf { it.isNotBlank() }?.let { return it }
        env.store.updateSettings { if (it.deviceId.isBlank()) it.copy(deviceId = java.util.UUID.randomUUID().toString()) else it }
        return env.store.data.settings.deviceId
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    /** The set-up as the file's text. */
    fun export(env: Env, writtenBy: String, history: Boolean = false, now: Long = System.currentTimeMillis(), deviceName: String = "", language: String = ""): String =
        json.encodeToString(Snapshot.serializer(), snapshot(env, writtenBy, history, now, deviceName, language))

    /** The set-up as a plain file, with the notification channels (never their secrets), to [out]: as [export], but a piece at a time. */
    fun write(env: Env, out: OutputStream, writtenBy: String, history: Boolean = false, deviceName: String = "", language: String = "") =
        write(env, out, writtenBy, history, deviceName, language, listOfNotNull(Notify.forBackup(env)?.let { "notifications" to it }).toMap(), json)

    /** The set-up to [to], with [beside] it what this file does not know of (the channels, the secrets). Each File playlist is read when its turn comes. */
    @OptIn(ExperimentalSerializationApi::class)
    internal fun write(env: Env, to: OutputStream, writtenBy: String, history: Boolean, deviceName: String, language: String, beside: Map<String, JsonElement>, json: Json = compact) {
        val out = to.buffered(64 * 1024)
        json.encodeToStream(Snapshot.serializer(), snapshot(env, writtenBy, history, System.currentTimeMillis(), deviceName, language), object : FilterOutputStream(out) {
            // The last byte is kept back: it closes the object, and what is beside goes before it.
            private var held = -1
            override fun write(b: Int) { if (held >= 0) out.write(held); held = b and 0xff }
            override fun write(b: ByteArray, off: Int, len: Int) { if (len == 0) return; if (held >= 0) out.write(held); out.write(b, off, len - 1); held = b[off + len - 1].toInt() and 0xff }
        })
        beside.forEach { (k, v) -> out.write(",${JsonPrimitive(k)}:$v".toByteArray()) }
        out.write('}'.code)
        out.flush()
    }

    private val compact = Json(json) { prettyPrint = false }

    /** The File playlists: each one's text is read when its turn comes, not all before the first is written. One deleted meanwhile is left out. */
    private class OnDisk(private val list: List<File>) : AbstractMap<String, String>() {
        override val entries: Set<Map.Entry<String, String>> = object : AbstractSet<Map.Entry<String, String>>() {
            override val size get() = list.size
            override fun iterator() = list.asSequence().mapNotNull { f ->
                try { java.util.AbstractMap.SimpleImmutableEntry(f.nameWithoutExtension, f.readText()) } catch (e: java.io.IOException) { if (f.exists()) throw e else null }
            }.iterator()
        }
    }

    private fun snapshot(env: Env, writtenBy: String, history: Boolean, now: Long, deviceName: String, language: String): Snapshot {
        val device = deviceId(env)
        val d = env.store.data
        val files = OnDisk(LocalFilesProvider.dir(env).listFiles { f -> f.isFile && f.extension == "csv" }.orEmpty().toList())
        // A group of the user's own playlists travels with its syncs; one shared with other people stays.
        val own = d.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }
        val ownIds = own.mapTo(HashSet()) { it.id }
        // A shared playlist's syncs stay: the group's key is this device's, and does not travel.
        val syncs = d.syncs.filter { com.xlollx.songport.shared.SharedGroups.sharedSide(it).let { g -> g == null || g in ownIds } }.let { jobs -> if (history) jobs else jobs.map { it.copy(lastReportId = null) } }
        // An older version that brings the file in removes nothing for the syncs that take the user's own files.
        val (jobs, removals) = com.xlollx.songport.sync.OwnFiles.forOlder(syncs, d.ownFiles)
        return Snapshot(
            writtenBy = writtenBy, writtenAt = now, groups = own, jobs = jobs, ownFilesRemovals = removals,
            reports = if (history) d.reports else emptyList(),
            matchCache = d.matchCache, autoMatches = d.autoMatches.filterKeys { env.store.autoRevision(it) != null }, ignoredTracks = d.ignoredTracks, reviewDecisions = d.reviewDecisions, twoSongs = d.twoSongs, partsOffers = d.partsOffers.filterValues { it.refused },
            settings = portable(d.settings), files = files,
            wrapped = if (history) d.wrapped else emptyList(), playCounts = com.xlollx.songport.sync.PlayHistory.forBackup(env),
            putIn = com.xlollx.songport.sync.PutIn.forBackup(env),
            device = device, deviceName = deviceName, serverKeys = d.serverKeys, plugins = Providers.plugins()?.saved(),
            pluginsUsed = com.xlollx.songport.plugins.PluginNeeds.used(env, syncs, d.settings.connectors),
            ownFiles = syncs.mapNotNull { j -> d.ownFiles[j.id]?.let { j.id to it } }.toMap(),
            descriptions = syncs.mapNotNull { j -> d.descriptions[j.id]?.let { j.id to it } }.toMap(),
            diy = Providers.diy()?.saved(),
            sharedLeft = sharedLeft(d), folders = Folder.entries.filter { it.of(d.settings).isNotBlank() }.map { it.key },
            got = d.wanted.filterValues { it.got }.mapValues { it.value.firstSeen }, signed = d.signed.filterValues { it > 0 },
            added = com.xlollx.songport.sync.UsageStats.added(d), language = language,
            pages = env.keyValues("ui").let { ui -> PAGES.mapNotNull { k -> ui[k]?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap() },
            serverLeft = env.keyValues("api").let { api -> listOf("webhook", "token").filter { !api[it].isNullOrEmpty() } },
            playsAgain = com.xlollx.songport.sync.PlaysAgain.forBackup(env),
        )
    }

    /** What a file holds, without changing anything; throws [Unreadable], with a readable message, if it is not one. */
    fun read(text: String): Snapshot {
        // An encrypted full backup is read by EncryptedBackup first: here it only gets a clear word.
        if (EncryptedBackup.isEncrypted(text)) throw EncryptedBackup.EncryptedFile()
        val s = runCatching { json.decodeFromString(Snapshot.serializer(), text.removePrefix("﻿")) }.getOrElse { throw unreadable(text, it) }
        // Any JSON object is a set-up of defaults to the decoder: brought in, it would reset the settings.
        // One written by hand without its format, but with something of ours in it, is taken as it was.
        if (s.format != FORMAT || (FORMAT !in text && s == Snapshot())) throw Unreadable(Unread.NOT_OURS)
        if (s.version > VERSION) throw Unreadable(Unread.NEWER)
        return s
    }

    /** The plain set-up in [file] with its channels, its text never whole in memory. Throws as the other [read]. */
    fun read(file: File): Pair<Snapshot, List<Notify.Channel>> = try {
        val s = file.inputStream().use { i -> runCatching { stream(i) }.getOrElse { if (it is OutOfMemoryError) throw it else null } }
        val start = file.reader().use { r -> CharArray(200).let { String(it, 0, r.read(it).coerceAtLeast(0)) } }
        if (s != null && s.format == FORMAT && FORMAT in start && s.version <= VERSION) s to file.inputStream().use { beside(it) }.channels()
        // Not one at first sight: the other way takes what is odd in it, or says why it cannot be read.
        else file.readText().let { read(it) to Notify.inBackup(it) }
    } catch (e: OutOfMemoryError) {
        throw Unreadable(Unread.TOO_LARGE)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun stream(s: InputStream): Snapshot = json.decodeFromStream(Snapshot.serializer(), s)

    /** A set-up known to be whole and Trackhop's (it was sealed): what cannot be read in it is of a later version. */
    internal fun readWhole(s: InputStream): Snapshot =
        runCatching { stream(s) }.getOrElse { throw if (it is OutOfMemoryError) it else Unreadable(Unread.NEWER) }.also { if (it.version > VERSION) throw Unreadable(Unread.NEWER) }

    /** What a file holds beside the set-up, for who knows of it. */
    @Serializable
    internal class Beside(val notifications: JsonElement? = null, val secrets: JsonElement? = null) {
        fun channels(): List<Notify.Channel> = Notify.fromBackup(notifications)
    }

    @OptIn(ExperimentalSerializationApi::class)
    internal fun beside(s: InputStream): Beside = json.decodeFromStream(Beside.serializer(), s)

    fun summary(s: Snapshot) = Summary(s.jobs.size, s.matchCache.size, s.files.size, s.reports.size, s.writtenBy, s.writtenAt, plugins = if (Providers.plugins() == null) 0 else s.plugins.orEmpty().size, chosen = chosen(s))

    private fun chosen(s: Snapshot) = s.matchCache.keys.count { it !in s.autoMatches }

    /**
     * Brings [s] in: its syncs replace those with the same id and join the others; matches, ignored
     * tracks and services added are merged; its settings replace these except what belongs to this
     * device, what its writer never sets ([chosen]) and the lists made here, which join the file's; its File playlists are added, a name already here kept as it is.
     *
     * The review's choices of both are kept, the newest for each track (as with the user's own
     * server, sync/ReviewDecisions). A track whose choice here is the newest, or the only one (an
     * older file carries none), keeps its match and its "ignored" as they are here: the file's match
     * for it is the one that choice replaced, and would put the wrong song back. Nor does a match the
     * file's engine found by itself ([Snapshot.autoMatches]) replace one that was chosen here.
     *
     * A file written by another device brings its scheduled syncs turned off ([SyncJob.scheduledOn]):
     * left on, they would run here and there, and both would add what is missing. One already on
     * here stays on: that choice was made. A file this device wrote itself comes back as it is, and
     * so does one whose device this one replaces ([replacesOther], asked by the encrypted full backup:
     * the other device is to be turned off).
     */
    fun import(env: Env, snapshot: Snapshot, replacesOther: Boolean = false): Summary {
        // An older file's keys, shared by the servers of one kind, as this version keeps them (sync/ServerKeys).
        // Its do-it-yourself services first: one may get another number here, and its syncs and matches follow it.
        val s = com.xlollx.songport.sync.ServerKeys.normalized(snapshot).let { f ->
            com.xlollx.songport.sync.ServerKeys.renamed(f, f.diy?.let { Providers.diy()?.restore(it) }.orEmpty())
        }.let { it.copy(jobs = com.xlollx.songport.sync.OwnFiles.asChosen(it.jobs, it.ownFilesRemovals)) }
        val foreign = s.device != deviceId(env) && !replacesOther
        val from = s.deviceName.ifBlank { s.writtenBy }
        var paused = 0
        val dir = LocalFilesProvider.dir(env)
        var files = 0
        for ((name, text) in s.files) {
            val safe = CsvCodec.safeName(name)
            val f = File(dir, "$safe.csv")
            // Whole or not at all: a restore stopped half way must not leave a file cut short, which the
            // next restore would take for one "already here" and keep.
            if (!f.exists()) { AtomicFiles.write(f, text); files++ }
        }
        env.store.update { d ->
            val ids = s.jobs.map { it.id }.toSet()
            val reportIds = d.reports.map { it.id }.toSet()
            // A file from before labels and tags has none: the store takes its colours as labels (FileStore.update).
            val here = d.jobs.associateBy { it.id }
            paused = 0
            val incoming = s.jobs.map { j ->
                val runsByItself = j.enabled && (Timing.interval(j) > 0 || j.days.isNotEmpty() || j.radio != null)
                when {
                    !foreign || !runsByItself -> j
                    here[j.id]?.enabled == true -> j.copy(scheduledOn = null)
                    else -> j.copy(enabled = false, scheduledOn = from).also { paused++ }
                }
            }
            val merged = (d.reports + s.reports.filter { it.id !in reportIds }).sortedByDescending { it.startedEpoch }
            val choices = com.xlollx.songport.sync.ReviewDecisions.merge(d.reviewDecisions, s.reviewDecisions)
            val mine = d.reviewDecisions.filter { (k, v) -> choices[k] == v }.keys
            // The file's newer choice of a song for a track ignored here takes it out of the ignored ones.
            val matches = s.matchCache.filterKeys { k -> k !in mine && (k !in s.autoMatches || k !in d.matchCache || k in d.autoMatches) }
            val matchedThere = s.reviewDecisions.filter { (k, v) -> k !in mine && v.kind != com.xlollx.songport.sync.DecisionKind.IGNORE }.keys
            val reports = merged.take(FileStore.MAX_REPORTS)
            val dropped = d.droppedAdded + merged.drop(FileStore.MAX_REPORTS).filter { !it.partial }.sumOf { it.added }
            d.copy(
                jobs = d.jobs.filter { it.id !in ids } + incoming,
                // Not run here yet: what its source counts and does not list is not known on this device.
                listingGaps = d.listingGaps + incoming.filter { it.id !in here && it.lastRunEpoch > 0 }
                    .associate { it.id to com.xlollx.songport.sync.ListingGap(FileStore.sideKey(it.source.provider, it.source.playlistId)) },
                reports = reports,
                // The larger of the two totals, never their sum: the same file brought in twice counts once.
                droppedAdded = maxOf(dropped, s.added - com.xlollx.songport.sync.UsageStats.added(reports)),
                // Ticked on either is ticked; one not listed here yet waits for its sync's first run (Wanted.refresh).
                wanted = d.wanted + s.got.mapValues { (id, seen) -> d.wanted[id]?.copy(got = true) ?: WantedMark(seen, got = true, until = System.currentTimeMillis() + GOT_MS) },
                // A try that failed here (negative) says less than a sentence written there.
                signed = d.signed + s.signed.filterKeys { (d.signed[it] ?: 0) <= 0 },
                matchCache = d.matchCache + matches,
                autoMatches = d.autoMatches - matches.keys + s.autoMatches.filterKeys { it in matches },
                ignoredTracks = d.ignoredTracks - matchedThere + s.ignoredTracks.filter { it !in mine },
                reviewDecisions = com.xlollx.songport.sync.ReviewDecisions.bounded(choices),
                // What this device wrote since is newer than the file.
                descriptions = s.descriptions.filterKeys { it in ids } + d.descriptions,
                partsOffers = com.xlollx.songport.sync.PartsOffers.with(d.partsOffers, s.partsOffers.filterValues { it.refused }),
                // Together with those known here: what is held for a file is never removed for it.
                ownFiles = d.ownFiles + s.ownFiles.filterKeys { it in ids }.mapValues { (id, held) -> held + d.ownFiles[id].orEmpty() },
                settings = merged(d.settings, chosen(d.settings, Looks.migrated(s.settings), s.writtenBy)),
                wrapped = s.wrapped.fold(d.wrapped) { h, w -> Wrapped.remember(h, w) },
            ).let { com.xlollx.songport.sync.SongParts.healed(FileStore.settled(it, s.twoSongs)) }
        }
        if (s.pages.isNotEmpty()) env.keyValues("ui").let { ui -> s.pages.forEach { (k, v) -> if (k in PAGES) ui[k] = v } }
        com.xlollx.songport.shared.Nway.restore(env, s.groups)
        val plugins = Providers.plugins()?.restore(s.plugins.orEmpty()) ?: 0
        // The services added come with it: the connector list follows the new settings at once.
        env.store.data.settings.let { st -> Providers.configure(st.extraAccounts, st.connectorNames, st.connectors) }
        // Those whose plugin is not here wait for it (PluginNeeds.waits), rather than fail at every scheduled run.
        val waiting = com.xlollx.songport.plugins.PluginNeeds.waiting(env, s.jobs)
        env.store.update { d -> d.copy(pluginWaits = d.jobs.mapTo(HashSet()) { it.id }.let { ids -> (d.pluginWaits - s.jobs.map { it.id }.toSet() + waiting).filterTo(LinkedHashSet()) { it in ids } }) }
        if (waiting.isNotEmpty()) env.log("config", "${waiting.size} of the syncs brought in wait for a plugin that is not here")
        com.xlollx.songport.sync.PlayHistory.restore(env, s.playCounts)
        com.xlollx.songport.sync.PlaysAgain.restore(env, s.playsAgain)
        com.xlollx.songport.sync.PutIn.restore(env, s.putIn)
        // What the file leaves out of Hopback goes from those made here too.
        if (s.settings.hopbackLeftOut.isNotEmpty()) com.xlollx.songport.sync.HopbackMonth.redo(env)
        env.store.flush()
        return Summary(s.jobs.size, s.matchCache.size, files, s.reports.size, s.writtenBy, s.writtenAt, paused, from, plugins, com.xlollx.songport.plugins.PluginNeeds.missing(env, s), chosen(s), again(env, s))
    }

    /** The settings without what is secret or only means something on this device. */
    private fun portable(st: Settings) = st.copy(
        clientSecrets = emptyMap(), appLock = false, backupFolder = "", backupKeepDays = 0, wantedFolder = "", gamesFolder = "", cloneHeroFolder = "", kodiFolder = "", watchedFolder = "",
        supportPromptReport = null, appOpens = 0, supportNudgeSeen = 0, deviceId = "",
        // Which "What's new" this phone has shown: the phone that imports the file keeps its own.
        whatsNewSeen = "",
        // The 1.18 preview is a developer's choice on one device.
        preview2 = false,
        // When this device downloaded the list of AI artists: the list itself stays here.
        aiListAt = 0,
    )

    /** What only the app has a screen for: a server's file has it at its default, unless it came from an app before. */
    internal val APP_SETTINGS = setOf(
        "notifyOnSync", "notifyWanted", "developerOptions", "automation", "captureUnlocked", "discoverImagesWifiOnly", "shareTarget",
        "themeMode", "wallpaperAccents", "themeStyle", "themeTexture", "widgetStyle", "themeFillCards", "cardAccent",
        "routeGlowMode", "newLook",
        "hopbackLabelDark", "hopbackLabelInk", "hopbackLabelSongs", "hopbackLabelTape", "artistAlertsWifiOnly", "concertAlerts", "synologyWriteAck",
    )

    /**
     * What a server has a screen for only since 2.6: the file of one from before holds the defaults, which nobody chose
     * there. At its default such a setting still leaves what is here; any other value was chosen, and comes.
     */
    internal val NEW_ON_SERVER = setOf("cardSize", "cardStatusPlace", "discoverImages", "minimalSyncs", "runHistoryStyle", "favoritesOnTop", "helpButtons", "discoverOrder")

    /** What only the server has a screen for. */
    internal val SERVER_SETTINGS = setOf("deviceLogDays")

    /**
     * [incoming] as whoever wrote the file chose it: a setting [writtenBy] (the app or a server) has no
     * screen for is nobody's choice while it is at its default, and [current]'s stays. A server's file
     * does not reset the app's look; one that carries the look an app gave it does bring it.
     */
    private fun chosen(current: Settings, incoming: Settings, writtenBy: String): Settings {
        val unset = when { writtenBy.isBlank() -> return incoming; writtenBy.endsWith("(Android)") -> SERVER_SETTINGS; else -> APP_SETTINGS + NEW_ON_SERVER }
        fun fields(s: Settings) = json.encodeToJsonElement(Settings.serializer(), s).jsonObject
        val default = fields(Looks.migrated(Settings()))
        val here = fields(current)
        return json.decodeFromJsonElement(Settings.serializer(), JsonObject(fields(incoming).mapValues { (k, v) -> if (k in unset && v == default[k]) here.getValue(k) else v }))
    }

    /** [incoming]'s settings over [current], keeping this device's own. */
    private fun merged(current: Settings, incoming: Settings) = incoming.copy(
        clientSecrets = current.clientSecrets,
        appLock = current.appLock,
        backupFolder = current.backupFolder, backupKeepDays = current.backupKeepDays,
        wantedFolder = current.wantedFolder, gamesFolder = current.gamesFolder, cloneHeroFolder = current.cloneHeroFolder, kodiFolder = current.kodiFolder, watchedFolder = current.watchedFolder, wantedFolderFormats = current.wantedFolderFormats, wantedFolderPerSync = current.wantedFolderPerSync, wantedSendToServer = current.wantedSendToServer, logsToServer = current.logsToServer,
        backupSchedule = current.backupSchedule,
        connectors = (current.connectors + incoming.connectors).distinct(),
        connectorNames = current.connectorNames + incoming.connectorNames,
        connectorColors = current.connectorColors + incoming.connectorColors,
        // The file's stations win by id: a sync here whose station the file gave another one's id
        // is moved to a connector of its own station by the store (sync/RadioConnectors).
        radioStations = current.radioStations + incoming.radioStations,
        extraAccounts = (current.extraAccounts.keys + incoming.extraAccounts.keys).associateWith { k ->
            ((current.extraAccounts[k] ?: emptyList()) + (incoming.extraAccounts[k] ?: emptyList())).distinct()
        },
        clientIds = current.clientIds + incoming.clientIds,
        connectorsInit = true,
        onboardingDone = current.onboardingDone || incoming.onboardingDone,
        tourDone = current.tourDone || incoming.tourDone,
        tipsPillDismissed = current.tipsPillDismissed || incoming.tipsPillDismissed,
        supportPromptReport = current.supportPromptReport,
        supportPromptDone = current.supportPromptDone,
        appOpens = current.appOpens,
        supportNudgeSeen = current.supportNudgeSeen,
        whatsNewSeen = current.whatsNewSeen,
        preview2 = current.preview2,
        aiListAt = current.aiListAt,
        // What was typed, followed or ticked entry by entry is kept from both, the file's where both have it.
        // Above all the blocklist: with an entry lost in silence, the next sync adds the song it kept out.
        blocklist = (incoming.blocklist + current.blocklist).distinctBy(Blocklist::key),
        followedArtists = (incoming.followedArtists + current.followedArtists).distinctBy { ArtistAlerts.key(it.name) },
        followedVenues = (incoming.followedVenues + current.followedVenues).distinctBy { it.id },
        discogsWantAlerts = current.discogsWantAlerts + incoming.discogsWantAlerts,
        vanishedHiddenSyncs = current.vanishedHiddenSyncs + incoming.vanishedHiddenSyncs,
        aiNotAi = (incoming.aiNotAi + current.aiNotAi).distinct(),
        fileNamePatterns = (incoming.fileNamePatterns + current.fileNamePatterns).distinct(),
        hopbackLeftOut = (current.hopbackLeftOut + incoming.hopbackLeftOut).distinctBy { it.key },
        hopbackLibraries = (incoming.hopbackLibraries + current.hopbackLibraries).distinctBy { it.connector },
        concertCity = incoming.concertCity.ifBlank { current.concertCity },
        deezerRedirectUrl = incoming.deezerRedirectUrl.ifBlank { current.deezerRedirectUrl },
        // The labels of both: the file's win by id, this device's others stay for the syncs that wear them.
        labels = incoming.labels + current.labels.filter { c -> incoming.labels.none { it.id == c.id } },
        // The saved schedules of both, as the labels: the file's win by id (the syncs linked to them follow).
        savedSchedules = incoming.savedSchedules + current.savedSchedules.filter { c -> incoming.savedSchedules.none { it.id == c.id } },
        // The sync profiles of both, the same: no sync depends on one, but each was put together by hand.
        syncProfiles = incoming.syncProfiles + current.syncProfiles.filter { c -> incoming.syncProfiles.none { it.id == c.id } },
        // The playlists by rules of both, as the schedules: this device's others are still read by its syncs.
        ruleLists = incoming.ruleLists + current.ruleLists.filter { c -> incoming.ruleLists.none { it.id == c.id } },
        // The music chats of both, by their notification channel, which comes with the file too (off until its token is given).
        musicChats = incoming.musicChats + current.musicChats.filter { c -> incoming.musicChats.none { it.channel == c.channel } },
        // The watched playlists of both; past the most there can be, this device's are the ones left out.
        watched = (incoming.watched + current.watched).distinctBy { it.ref }.take(com.xlollx.songport.sync.WatchedPlaylists.MAX),
        // Not chosen in the file is no answer: a "no" given here stays.
        siteNotices = incoming.siteNotices ?: current.siteNotices,
        openOn = incoming.openOn.ifEmpty { current.openOn },
        // The copies of playlists that came by link, of both; of the same playlist, the one with the later message.
        linkCopies = (incoming.linkCopies + current.linkCopies).sortedByDescending { it.number }.distinctBy { it.id }.take(com.xlollx.songport.sync.LinkUpdates.MAX_COPIES),
        // The folders kept in sync of both: one folder to one service once, this device's list of what it has done kept.
        keptFolders = (current.keptFolders + incoming.keptFolders).groupBy { it.key }.values.map { l -> l[0].copy(known = l.flatMap { it.known }.distinct()) }.take(com.xlollx.songport.sync.FolderSyncs.MAX),
        fileFolders = current.fileFolders + incoming.fileFolders,
        deviceId = current.deviceId,
    )

    /** The file's name: trackhop-2026-10-30.trackhop. */
    fun fileName(now: Long = System.currentTimeMillis()): String =
        "trackhop-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(now)) + ".$EXTENSION"
}
