package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * A server with something on every page, all of it invented and in memory: four services, syncs that went well and
 * less well, a multi sync, a song to review, notices not read, a playlist file. Nothing outside this computer is
 * reached: every other address goes to a door that is shut. For [PhoneLookTest], and to look at the pages by hand
 * ([main], on the port given).
 */
internal class PhoneFixture(data: File, port: Int = 0, /** Put after every text that comes from outside (names, titles, addresses, a service's words). */ private val mark: String = "", /** The browser's Accept-Language; null: it says none, and the pages are in English. */ @Volatile var language: String? = null) : AutoCloseable {
    private inner class Service(override val serviceId: String, name: String, override val brandColor: Long) : MusicProvider {
        override val displayName = name + mark
        val lists = LinkedHashMap<String, MutableList<Track>>()
        override val noteName = ""
        override val requiresAuth = false
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "someone$mark"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, id, t.size, ownedByMe = true, description = "A few songs$mark", imageUrl = mark.ifEmpty { null }?.let { "https://pictures.invalid/$it" }) } }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() ?: throw IllegalStateException("no playlist $playlistId") }
        override suspend fun search(ctx: Env, track: Track): List<Track> = synchronized(lists) { lists.values.flatten().filter { it.title == track.title } }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
        override val canRemoveTracks = true
    }

    private val songs = listOf("Slow Tram" to "The Paper Lanterns", "Blue Kettle" to "Mira Holt", "Harbour Lights Again" to "North Pier", "Seven Umbrellas" to "Odd Weather Club", "A Very Long Song Title That Goes On and On (Live at the Old Mill, 2019 Remaster)" to "The Unreasonably Long Band Name Orchestra", "Rooftop" to "Lena Mars", "Ghost Bicycle" to "Tin Parade", "Winter Oranges" to "Mira Holt").map { (t, a) -> t + mark to a + mark }
    private fun track(service: String, n: Int) = songs[n % songs.size].let { (t, a) -> Track("$service$n$mark", t, listOf(a), "Album ${n % 3 + 1}$mark", 200_000) }

    private val names = listOf("Rainy evening", "Road songs$mark", "Old favourites$mark", "New this week").map { it + mark }
    private val told = listOf("+4 songs, 2 removed", "1 match to review", "Jellyfin did not answer: is the server on?").map { it + mark }
    private val oldSelector = ProxySelector.getDefault()
    private val oldRequest = Http.onRequest
    val env: ServerEnv
    val runner: Runner
    private val server: HttpServer
    val base: String
    private val client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build()

    init {
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) = listOf(if (uri.host in setOf("127.0.0.1", "localhost")) Proxy.NO_PROXY else Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9)))
            override fun connectFailed(uri: URI, sa: SocketAddress, e: java.io.IOException) {}
        })
        // A client another test of this run has made already asks the selector it was born with: its requests stop here.
        Http.onRequest = { host -> if (host !in setOf("127.0.0.1", "localhost")) throw java.io.IOException("the door is shut") }
        Features.v2 = true
        installServerConnectors()
        val services = listOf(Service("spotify", "Spotify", 0xFF1DB954), Service("deezer", "Deezer", 0xFFA238FF), Service("tidal", "TIDAL", 0xFF000000), Service("jellyfin", "Jellyfin", 0xFF00A4DC))
        for (s in services) names.forEachIndexed { i, name -> s.lists[name] = (0..5 + i).map { track(s.serviceId, it) }.toMutableList() }
        Providers.testDoubles = services
        env = ServerEnv(data, Strings.english, "http://127.0.0.1")
        val now = 1_798_200_000_000L.coerceAtMost(System.currentTimeMillis())
        fun ref(s: Int, name: String) = PlaylistRef(services[s].id, name, name)
        fun sync(id: String, name: String, from: Int, to: Int, color: String?, report: SyncReport?) {
            val job = SyncJob(id, name, ref(from, name), ref(to, name), Schedule.DAILY, at = "09:00", color = color, lastRunEpoch = report?.startedEpoch ?: 0, lastReportId = report?.id)
            report?.let { env.store.addReport(it.of(job)) }
            env.store.upsertJob(job)
        }
        fun report(id: String, job: String, name: String, hoursAgo: Int) = SyncReport(id, job, name, now - hoursAgo * 3_600_000L, 42_000, sourceCount = 40, targetCount = 38)
        // How Road songs was on Deezer the day before its last run: the way back on that run's card.
        com.xlollx.songport.sync.PlaylistHistory.record(env, services[1], names[1], names[1], (2..7).map { track("deezer", it) }, now - 26 * 3_600_000L)
        // Runs before the last: what the cards draw under it.
        for (d in 6 downTo 2) env.store.addReport(report("road$d", "road", "Road songs$mark", 24 * d).copy(added = d % 3, removed = d / 5, error = if (d == 4) told[2] else null))
        for (d in 3 downTo 2) env.store.addReport(report("old$d", "old", "Old favourites$mark", 24 * d).copy(added = 2))
        sync("road", "Road songs$mark", 0, 1, "blue", report("r1", "road", "Road songs$mark", 2).copy(added = 4, removed = 2, unmatched = listOf(songs[4].let { "${it.second} - ${it.first}" }), unmatchedTracks = listOf(track("spotify", 4)), reviewTracks = listOf(MatchReview(track("spotify", 1), track("deezer", 2), 0.6))))
        sync("old", "Old favourites$mark", 1, 2, null, report("r2", "old", "Old favourites$mark", 5).copy(added = 1))
        sync("week", "New this week$mark", 2, 3, "orange", report("r3", "week", "New this week$mark", 26).copy(error = told[2]))
        sync("fresh", LONG_NAME, 3, 0, null, null)
        NotifyHistory.of(env).run {
            add("sync", "Road songs$mark", told[0], NotifTarget.Sync("road"))
            add("review", "Road songs$mark", told[1], NotifTarget.Review("road", "r1"))
            add("failed", "New this week$mark", told[2], NotifTarget.Sync("week"))
        }
        env.log("sync", "Road songs: +4, 2 removed, 1 not found$mark")
        if (mark.isNotEmpty()) env.store.updateSettings { s -> s.copy(labels = listOf(com.xlollx.songport.model.Label("l1", "blue$mark", "Mine$mark"))) }
        if (mark.isNotEmpty()) env.store.job("old")?.let { env.store.upsertJob(it.copy(label = "l1", tags = mapOf("genre$mark" to "folk$mark"), color = "red$mark")) }
        // What only a restored settings file can bring: a sync of services that are not here, with an id of its own.
        if (mark.isNotEmpty()) env.store.upsertJob(SyncJob("lost$mark", "Lost$mark", PlaylistRef("old$mark", "p$mark", "There$mark"), PlaylistRef("gone$mark", "q$mark", "Gone$mark"), Schedule.DAILY, at = "9$mark", color = "#$mark", label = "none$mark", lastRunEpoch = now, lastReportId = "r9$mark"))
        if (mark.isNotEmpty()) env.store.addReport(report("r9$mark", "lost$mark", "Lost$mark", 3).copy(unmatched = listOf("x$mark"), unmatchedTracks = listOf(track("old$mark", 3)), reviewTracks = listOf(MatchReview(track("old$mark", 1), track("gone$mark", 2), 0.6)), notes = listOf("A note$mark"), copyWarning = "A copy$mark"))
        runner = Runner(env)
        server = Web(env, runner, Auth(env), null, "test").start(port)
        base = "http://127.0.0.1:${server.address.port}"
        for (id in services.map { it.id } + "csv") post("/connectors/add", "service=$id")
        File(data, "csv").mkdirs()
        File(data, "csv/Sunday picnic.csv").writeText("title,artist\n" + songs.joinToString("\n") { "\"${it.first.replace("\"", "\"\"")}\",\"${it.second.replace("\"", "\"\"")}\"" } + "\n")
        post("/multi", "src=spotify&srcPlaylist=Rainy+evening&name=Rainy+evening&target=deezer&pl.deezer=Rainy+evening&way.deezer=two_way&target=tidal&pl.tidal=Rainy+evening&way.tidal=two_way&every=1440&at=09%3A00&exactOk=yes".replace("Rainy+evening", java.net.URLEncoder.encode(names[0], "UTF-8")))
    }

    /** The window's own, where the pages are the iPhone app's (Auth.appRedirect). */
    @Volatile var cookie: String? = null
    fun get(path: String, language: String? = this.language): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI(base + path)).header("Accept", "text/html").apply { language?.let { header("Accept-Language", it) }; cookie?.let { header("Cookie", it) } }.build(), HttpResponse.BodyHandlers.ofString())
    fun post(path: String, form: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Origin", base).header("Accept", "text/html").header("Content-Type", "application/x-www-form-urlencoded").apply { language?.let { header("Accept-Language", it) }; cookie?.let { header("Cookie", it) } }.POST(HttpRequest.BodyPublishers.ofString(form)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /**
     * Every page a person can reach by links from the five places, with one example for each kind: the names in an
     * address (a sync's, a playlist's) are taken as one, and so are the choices after "?". With [forms], also where the forms
     * that only ask (GET) lead, sent as they stand.
     */
    fun pages(limit: Int = 600, forms: Boolean = false): List<String> {
        val seen = LinkedHashMap<String, String>()
        val queue = ArrayDeque(listOf("/", "/connectors", "/discover", "/tools", "/settings", "/log", "/notifications", "/no-such-page", "/tools/no-such-tool"))
        fun kind(u: String) = u.substringBefore('?') + u.substringAfter('?', "").split('&').map { it.substringBefore('=') }.sorted().joinToString("&", "?")
        while (queue.isNotEmpty() && seen.size < limit) {
            val at = queue.removeFirst()
            if (kind(at) in seen) continue
            val r = get(at)
            r.headers().firstValue("Location").orElse(null)?.let { if (it.startsWith("/")) queue += it }
            if (r.statusCode() in 300..399 || !r.headers().firstValue("Content-Type").orElse("").startsWith("text/html") || "<html" !in r.body()) { seen[kind(at)] = ""; continue }
            seen[kind(at)] = at
            Regex("""(?:href|formaction)="(/[^"]*)"""").findAll(r.body()).map { it.groupValues[1].substringBefore('#').replace("&amp;", "&").replace("&#39;", "'") }.filterTo(queue) { !it.startsWith("//") }
            if (forms) queue += Regex("""(?s)<form method="get" action="(/[^"#]*)[^>]*>(.*?)</form>""").findAll(r.body()).map { m -> m.groupValues[1] + "?" + sent(m.groupValues[2]) }
        }
        return seen.values.filter { it.isNotEmpty() }
    }

    /** What a form's fields would send, as they stand: a field nobody wrote in says a song of this place. */
    private fun sent(form: String): String {
        fun attr(tag: String, name: String) = Regex("""\b$name="([^"]*)"""").find(tag)?.groupValues?.get(1)?.replace("&amp;", "&")
        val fields = Regex("""(?s)<input\b[^>]*>|<select\b[^>]*>.*?</select>""").findAll(form).mapNotNull { m ->
            val name = attr(m.value.substringBefore('>'), "name") ?: return@mapNotNull null
            val type = attr(m.value, "type")
            if (m.value.startsWith("<select")) {
                val options = Regex("""<option\b[^>]*>""").findAll(m.value).map { it.value }.toList()
                return@mapNotNull name to ((options.firstOrNull { " selected" in it } ?: options.firstOrNull { !attr(it, "value").isNullOrEmpty() })?.let { attr(it, "value") } ?: "")
            }
            if (type in listOf("checkbox", "radio") && " checked" !in m.value) null
            else name to (attr(m.value, "value")?.takeIf { it.isNotEmpty() } ?: if (type == "url") "https://open.spotify.com/track/none" else songs[1].first)
        }
        return fields.joinToString("&") { (k, v) -> "$k=${java.net.URLEncoder.encode(v, "UTF-8")}" }
    }

    /** With a playlist shared in a folder too (nothing goes out for it), a friend in it. For the pages of a group: other tests count what is there without it. */
    fun withSharedPlaylist(): PhoneFixture {
        val met = File(env.dataDir.parentFile, env.dataDir.name + "-met").apply { mkdirs() }
        val g = SharedGroups.create(env, "Friday dinners", met.path, "Friday dinners", "Ana", "Jellyfin", PlaylistRef("jellyfin", names[0], names[0]))
        SharedGroups.add(env, g, (0..3).map { track("jellyfin", it) })
        val friend = ServerEnv(File(env.dataDir.parentFile, env.dataDir.name + "-friend").apply { mkdirs() }, Strings.english, "http://127.0.0.1")
        SharedGroups.refresh(friend, SharedGroups.join(friend, Invite.parse(SharedTransports.invite(env, g).link())!!, met.path, "", "Ben", "TIDAL", PlaylistRef("tidal", names[0], names[0])).first)
        SharedGroups.refresh(env, g)
        // The friend's settings were the last read: the services shown are this one's again.
        env.store.data.settings.let { Providers.configure(it.extraAccounts, it.connectorNames, it.connectors) }
        return this
    }

    /** Waits for the first run of the multi sync, started as it was made, to be over: until then the pages change by themselves. */
    fun settled(): PhoneFixture {
        val end = System.currentTimeMillis() + 60_000
        val group = env.store.data.groups.single { com.xlollx.songport.shared.Nway.isGroup(it) }.id
        while (com.xlollx.songport.shared.Nway.jobsOf(env.store.data, group).any { it.lastReportId == null } || runner.isGroupRunning(group) || com.xlollx.songport.sync.SyncState.running.value.isNotEmpty()) {
            check(System.currentTimeMillis() < end) { "the multi sync's first run does not end" }
            Thread.sleep(50)
        }
        return this
    }

    /** Every name it made up: what a page shows of them is nobody's sentence. */
    val invented: List<String> get() = (songs.flatMap { listOf(it.first, it.second) } + names + told + "Friday dinners" + "Ana" + "Ben" + LONG_NAME + "Sunday picnic").sortedByDescending { it.length }

    private companion object { const val LONG_NAME = "A playlist with a rather long name, to see where it goes" }

    override fun close() {
        server.stop(0)
        runner.stop()
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(10_000) { runner.ended() } }
        Providers.testDoubles = emptyList()
        Features.v2 = Features.START
        ProxySelector.setDefault(oldSelector)
        Http.onRequest = oldRequest
    }
}

/** The fixture's server, left on for whoever looks at it: its folder and its port. */
fun main(args: Array<String>) {
    val f = PhoneFixture(File(args[0]).apply { mkdirs() }, args[1].toInt()).withSharedPlaylist()
    // To look at by hand too: a notice from us about Deezer, a Discogs wantlist.
    NoticesSite()
    kotlinx.coroutines.runBlocking { ServerNotices.tick(f.env, asked = true) }
    com.xlollx.songport.sync.Records.saveToken(f.env, "TOKEN")
    com.xlollx.songport.sync.Discogs.run {
        keep(f.env, com.xlollx.songport.sync.Discogs.Wantlist("tester", listOf("Harbour Lights" to "North Pier", "Blue Kettle" to "Mira Holt", "Rooftop" to "Lena Mars", "Ghost Bicycle" to "Tin Parade")
            .mapIndexed { i, (t, a) -> com.xlollx.songport.sync.Discogs.Item(100L + i, t, a, 1976 + 7 * i, formats = listOf("Vinyl", "LP")) }, at = System.currentTimeMillis()))
    }
    File(args[0], "pages.txt").writeText(f.pages().joinToString("\n"))
    // A run that did change something, for the page of its way back.
    Providers.byId("jellyfin")!!.let { p -> kotlinx.coroutines.runBlocking { p.removeTracks(f.env, "Old favourites", p.tracks(f.env, "Old favourites").take(2)) } }
    f.env.store.upsertJob(SyncJob("back", "Road songs", PlaylistRef("spotify", "Road songs", "Road songs"), PlaylistRef("jellyfin", "Old favourites", "Old favourites"), Schedule.DAILY, at = "09:00", mirrorRemovals = true, unconfirmedExact = false))
    println(kotlinx.coroutines.runBlocking { com.xlollx.songport.sync.SyncEngine(f.env).run(f.env.store.job("back")!!) }.let { "back: ${it.id} +${it.added} -${it.removed} ${it.error}" })
    println(f.base)
    Thread.currentThread().join()
}
