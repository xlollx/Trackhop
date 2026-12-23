package com.xlollx.songport.ios.app

import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.NetError
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.model.Progress
import com.xlollx.songport.sync.PlaylistFiles
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.SyncState
import java.io.File
import java.lang.System
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * All that the iPhone app may ask of the engine: the screens call this and draw the [AppState] it gives them, nothing
 * else. Every answer comes on [main]; an error comes as a text to show, null when all went well. An error of this file is
 * a name instead ("error.no_songs"), and its text is with the screens' own (Localizable.strings).
 */
class Engine internal constructor(dataDir: File, secrets: Secrets, texts: Map<String, String>, private val main: CoroutineDispatcher) {
    private val env: PhoneEnv
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One sync at a time: the others wait for their turn. */
    private val turn = Mutex()
    /** Changed when what is not in the store changes: a sign-in, a file. */
    private val touched = MutableStateFlow(0)
    /** The syncs running, by hand: one still marked at the next start was cut short by the app's end. */
    private val marks get() = env.keyValues("running")

    init {
        com.xlollx.songport.Features.build = true
        dataDir.mkdirs()
        // Only what the alpha offers: Subsonic servers, and the files every platform has.
        Providers.install(listOf(Providers.Factory(SubsonicProvider.SERVICE) { SubsonicProvider(it) }))
        env = PhoneEnv(dataDir, secrets, texts)
        // No songs looked up in Deezer's catalogue, which nobody using the alpha chose. MusicBrainz is asked, and the app says so.
        if (env.store.data.settings.isrcLookup) env.store.updateSettings { it.copy(isrcLookup = false) }
        env.log("app", "started: ${env.store.data.jobs.size} syncs, ${servers().size} servers")
    }

    // ------------------------------------------------------------------ what the screens draw

    /** [changed] gets the state now and at each change, a few times a second at most. */
    fun observe(changed: (AppState) -> Unit) {
        scope.launch {
            combine(env.store.state, SyncState.running, SyncState.stopping, touched) { _, _, _, _ -> }.conflate().collect {
                val now = state()
                withContext(main) { changed(now) }
                delay(150)
            }
        }
    }

    /** The state as it is now, for the first screen. */
    fun state(): AppState {
        // What runs, first: a run that ends in between is drawn as still running, never as ended with the result before.
        val running = SyncState.running.value
        val data = env.store.data
        val servers = servers()
        return AppState(
            servers,
            runCatching { LocalFilesProvider.entries(env) }.getOrDefault(emptyList()).sortedBy { it.name.lowercase() }.map { FileRow(it.id, it.trackCount) },
            data.syncs.map { row(it, data, running, servers) },
            env.store.notice.value?.damaged == true,
        )
    }

    /** Address, second address and user of each server, one a line: what is shown even when the Keychain has lost the password. */
    private val places get() = env.keyValues("servers")

    private fun servers(): List<ServerRow> {
        val all = env.store.data.settings.connectors.map { it to (places[it].orEmpty() + "\n\n").split('\n') }
        return all.map { (id, p) ->
            val short = p[0].substringAfter("://")
            // Two people of one server are told apart by their name.
            val name = if (all.count { it.second[0] == p[0] } > 1) "$short (${p[2]})" else short
            ServerRow(id, name, p[0], p[1], p[2], runCatching { env.tokens.get(id) }.getOrNull() != null)
        }
    }

    private fun sideName(id: String, playlist: String, servers: List<ServerRow>): String =
        if (id == LocalFilesProvider.id) playlist else "$playlist · ${servers.firstOrNull { it.id == id }?.name ?: "?"}"

    private fun row(job: SyncJob, data: StoreData, running: Map<String, Progress?>, servers: List<ServerRow>): SyncRow {
        val run = if (job.id !in running) null else running[job.id].let { p ->
            RunView(p?.step?.name?.lowercase() ?: "starting", p?.done ?: 0, p?.total ?: 0, p?.label.orEmpty(), job.id in SyncState.stopping.value)
        }
        val report = data.reports.firstOrNull { it.jobId == job.id }
        val cut = run == null && !marks[job.id].isNullOrEmpty()
        return SyncRow(
            job.id, job.name.ifBlank { job.target.playlistName }, sideName(job.source.provider, job.source.playlistName, servers),
            sideName(job.target.provider, job.target.playlistName, servers),
            job.source.playlistId.takeIf { job.source.provider == LocalFilesProvider.id },
            servers.firstOrNull { !it.signedIn && (it.id == job.source.provider || it.id == job.target.provider) }, run, if (report == null && !cut) null else result(report, cut, marks[job.id]?.toLongOrNull() ?: 0),
        )
    }

    /** The last result drawn of each sync, kept while its report is the same: a long list is not made again at each step of a run. */
    private val drawn = java.util.concurrent.ConcurrentHashMap<String, Pair<SyncReport, ResultView>>()

    private fun result(r: SyncReport?, cut: Boolean, began: Long): ResultView {
        if (r == null || (cut && r.startedEpoch < began)) return ResultView("interrupted", "", began, 0, 0, emptyList(), emptyList(), emptyList(), emptyList())
        if (!cut) drawn[r.jobId]?.takeIf { it.first === r }?.let { return it.second }
        val outcome = when {
            cut || r.partial -> "interrupted"
            r.error == null -> "done"
            r.error == env.text("sync_stopped") -> "stopped"
            else -> "failed"
        }
        return ResultView(
            outcome, r.error.takeIf { outcome == "failed" }.orEmpty(), r.startedEpoch, r.sourceCount, r.added,
            r.unmatchedTracks.map { SongRow(it.id, it.title, it.artistLine, it.album) },
            r.reviewTracks.map { PairRow(it.source.id, it.source.toString(), it.chosen.toString()) },
            r.notAdded, r.notes,
        ).also { if (!cut) drawn[r.jobId] = r to it }
    }

    // ------------------------------------------------------------------ servers

    /**
     * Signs in to a Subsonic server and keeps it; [id]: one already there, signed in again. [away]: a second address for
     * when the person is not at home, or empty. Nothing is kept of a sign-in that fails.
     */
    fun saveServer(id: String?, url: String, away: String, user: String, password: String, done: (String?) -> Unit) = answer(done) {
        val settings = env.store.data.settings
        val service = SubsonicProvider.SERVICE
        // "subsonic", then "subsonic@2", "subsonic@3"...: the engine's own names for the accounts of one service.
        val slot = if (id != null) id.substringAfter('@', "")
            else if (service !in settings.connectors) "" else ((settings.extraAccounts[service].orEmpty().mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 1) + 1).toString()
        val p = SubsonicProvider(slot)
        p.loginWithAddresses(env, url, away, user, password)
        env.tokens.get(p.id)?.let { places[p.id] = "${it.extra["url"].orEmpty()}\n${it.extra[CredentialsProvider.AWAY_URL].orEmpty()}\n${it.userName}" }
        if (p.id !in settings.connectors) env.store.updateSettings { s ->
            s.copy(
                connectors = s.connectors + p.id, connectorsInit = true,
                extraAccounts = if (slot.isEmpty()) s.extraAccounts else s.extraAccounts + (service to (s.extraAccounts[service].orEmpty() + slot).distinct()),
            )
        }
        env.store.flush()
        env.log("app", "server saved: ${p.id}")
    }

    /** Forgets a server, with the syncs that use it: nothing changes on the server itself. */
    fun removeServer(id: String) {
        val p = Providers.byId(id) as? SubsonicProvider ?: return
        env.store.data.jobs.filter { it.source.provider == id || it.target.provider == id }.forEach { deleteSync(it.id) }
        runCatching { p.disconnect(env) }.onFailure { env.log("app", "sign-in not forgotten: ${it.message}") }
        env.store.updateSettings { s ->
            s.copy(connectors = s.connectors - id, extraAccounts = s.extraAccounts.mapValues { (k, v) -> if (k == p.serviceId) v - p.slot else v }.filterValues { it.isNotEmpty() })
        }
        places[id] = ""
        env.store.flush()
        touch()
    }

    /** The playlists of a server, by name; or an error. */
    fun playlists(serverId: String, done: (List<PlaylistRow>, String?) -> Unit) {
        var found = emptyList<PlaylistRow>()
        answer({ e -> done(found, e) }) {
            val p = Providers.byId(serverId) ?: throw ProviderException(env.text("error_not_connected", serverId))
            found = p.playlists(env).sortedBy { it.name.lowercase() }.map { PlaylistRow(it.id, it.name, it.trackCount, it.ownedByMe) }
        }
    }

    // ------------------------------------------------------------------ files

    /** Imports the file at [path], in any format the engine reads; [done] gets the list made of it, or an error. */
    fun importFile(name: String, path: String, done: (FileRow?, String?) -> Unit) = imported(done) {
        File(path).inputStream().use { LocalFilesProvider.importStream(env, name, PlaylistFiles.reader(it)) }
    }

    /** The same for a pasted text: "Artist - Title" on each line, or the content of a file. */
    fun importText(name: String, text: String, done: (FileRow?, String?) -> Unit) = imported(done) {
        // The engine tells the format by the name first: ".txt" says nothing, so the content decides.
        LocalFilesProvider.importFileAsPlaylist(env, "${name.trim().replace('/', '-')}.txt", text)
    }

    private fun imported(done: (FileRow?, String?) -> Unit, read: () -> com.xlollx.songport.model.Playlist) {
        var row: FileRow? = null
        answer({ e -> done(row, e) }) {
            val p = read()
            if (p.trackCount == 0) { LocalFilesProvider.delete(env, p.id); throw ProviderException("error.no_songs") }
            env.log("app", "list imported: ${p.trackCount} songs")
            row = FileRow(p.id, p.trackCount)
        }
    }

    /** Deletes a list no sync reads; one that is read stays. */
    fun deleteFile(id: String) {
        if (id in LocalFilesProvider.protectedIds(env)) return
        LocalFilesProvider.delete(env, id)
        touch()
    }

    // ------------------------------------------------------------------ syncs

    /**
     * Makes a sync that only ever adds. [fromServer]: null for an imported list, whose id is [fromId]; [toId]: null to
     * make a new playlist called [toName] at the first run. Answers its id.
     */
    fun createSync(fromServer: String?, fromId: String, fromName: String, toServer: String, toId: String?, toName: String): String {
        val job = SyncJob(
            java.util.UUID.randomUUID().toString(), toName.trim().ifEmpty { fromName },
            PlaylistRef(fromServer ?: LocalFilesProvider.id, fromId, fromName), PlaylistRef(toServer, toId, toName.trim().ifEmpty { fromName }),
            createdEpoch = System.currentTimeMillis(),
        )
        env.store.upsertJob(job)
        env.store.flush()
        return job.id
    }

    /** Deletes a sync, stopped first if it runs. The playlist it made stays. */
    fun deleteSync(id: String) {
        if (id in SyncState.running.value) SyncState.stop(id)
        env.store.deleteJob(id)
        marks[id] = ""
        drawn.remove(id)
        env.store.flush()
    }

    /** Runs a sync, now or as soon as the one running ends. */
    fun start(id: String) {
        if (id in SyncState.running.value) return
        SyncState.start(id)
        marks[id] = System.currentTimeMillis().toString()
        scope.launch {
            try {
                turn.withLock {
                    // Read again: deleted or stopped while it waited.
                    val job = env.store.job(id)
                    if (job != null && id !in SyncState.stopping.value) run(job)
                }
            } catch (e: Throwable) {
                // An Error too (a part of the layer not written yet): the run ends, the app goes on.
                env.log("sync", "ended by ${e::class.simpleName}: ${e.message}")
                env.store.addReport(SyncReport(java.util.UUID.randomUUID().toString(), id, "", System.currentTimeMillis(), 0, error = e.message ?: e::class.simpleName))
            } finally {
                marks[id] = ""
                SyncState.finish(id)
                env.store.flush()
            }
        }
    }

    private suspend fun run(job: SyncJob) {
        env.log("sync", "start ${job.name}")
        val r = SyncEngine(env).run(job) { p ->
            SyncState.progress(job.id, p)
            SyncState.stopCheck(env, job.id)
        }
        env.log("sync", "end ${job.name}: +${r.added} not found ${r.unmatched.size} of ${r.sourceCount}${r.error?.let { " ERR $it" }.orEmpty()}")
    }

    /** Asks a run to stop: it does at its next step, and what it added stays. */
    fun stop(id: String) = SyncState.stop(id)

    // ------------------------------------------------------------------ the rest

    /** Everything on the disk now: the app is about to be put away. */
    fun flush() = env.store.flush()

    /** The log to send with a problem, without addresses, names, passwords and keys. */
    fun report(done: (String) -> Unit) {
        scope.launch {
            val text = runCatching { PrivateData.of(env).clean(env.logText()) }.getOrElse { "The log could not be read: ${it::class.simpleName}" }
            withContext(main) { done(text) }
        }
    }

    private fun touch() = touched.update { it + 1 }

    /** [work] away from the screen; then the state is drawn again and [done] gets what went wrong, or null. */
    private fun answer(done: (String?) -> Unit, work: suspend () -> Unit) {
        scope.launch {
            val error = try { work(); null } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                env.log("app", "${e::class.simpleName}: ${e.message}")
                NetError.textName(NetError.kind(e))?.let { env.text(it) } ?: e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "?"
            }
            touch()
            withContext(main) { done(error) }
        }
    }
}
