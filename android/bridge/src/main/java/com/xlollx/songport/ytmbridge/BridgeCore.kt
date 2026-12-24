package com.xlollx.songport.ytmbridge

import android.content.Context
import android.os.Bundle
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * The connectors' methods, the same the Trackhop Bridge app answers through its ContentProvider
 * (`status`, `playlists`, `tracks`, `search`, `add`, `amazon.*`, `spotify.*`, `apple.*`, `deezer.*`,
 * `soundcloud.*`, `anghami.*`, `qobuz.*`, `gaana.*`, `audiomack.*`, `ticketone.read`, `vivaticket.read`...), called by
 * Trackhop in-process. No caller check is needed: nothing outside this app can reach it. The two
 * methods that hand out the sessions themselves (`sessions.export`, `sessions.import`, Trackhop's
 * encrypted backup) check their caller anyway, wherever this runs ([SessionTransfer.callerOk]).
 * Callers block, so this is never called on the main thread.
 */
object BridgeCore {
    /** Reported as "version" by the status calls: the built-in connectors have every feature. */
    const val VERSION = 1000
    const val PAGE = 400
    /** The user's own files a page of a Spotify listing carries at most, beside its tracks. */
    private const val FILES = 200
    /** The extra of the `setCover` methods: the playlist's picture, a JPEG. */
    const val COVER = "jpeg"
    /** Trackhop's ids for the library objects, the same on every connector. */
    const val ALBUMS = "__albums__"
    const val ARTISTS = "__artists__"
    const val PURCHASED = "__purchased__"
    const val RECENT = "__recent__"
    /** Followed podcasts on YouTube Music: read, followed and unfollowed (a like on the show's playlist). */
    const val PODCASTS = "__podcasts__"
    /** Saved albums and followed artists on the older skill API: none mapped. */
    private const val AMAZON_NO_PURCHASED = "Amazon Music: purchased music is not available for this account's player (the older skill API)"
    private const val AMAZON_NO_LIBRARY = "Amazon Music: saved albums and followed artists are not available for this account's player (the older skill API)"

    private const val AMAZON_OWN_LIST = "Amazon Music keeps this playlist for your liked songs: it cannot be renamed, deleted or shared"

    /**
     * Saves or removes Amazon Music albums ([ALBUMS]), follows or unfollows artists ([ARTISTS]), one at
     * a time as the player does; returns the ids Amazon did not confirm.
     */
    private fun amazonLibrary(ctx: Context, kind: String, ids: Array<String>, on: Boolean): List<String> =
        AmazonRoute.run(ctx, { c ->
            ids.filterNot { id ->
                (if (kind == ALBUMS) c.setAlbumSaved(id, saved = on) else c.setArtistFollowed(id, follow = on)).also { Thread.sleep(150) }
            }
        }, { throw BridgeException(AMAZON_NO_LIBRARY) })

    /** The services whose extra accounts ([Slots]) this answers; the others serve one account. */
    private val SLOT_SERVICES = setOf("", "spotify", "apple", "deezer", "anghami", "qobuz", "gaana", "audiomack", "liveone")
    const val ONE_ACCOUNT = "this connector serves one account"

    /** The namespace of [method]: "" for YouTube Music, "spotify" for `spotify.status`... */
    private fun serviceOf(method: String): String = method.substringBefore('.', "")

    /** Whether [method]'s service takes a slot on this device (reported as `slots` by its status call). */
    fun slotsFor(method: String): Boolean = serviceOf(method) in SLOT_SERVICES && Slots.supported()

    /** Closes the hidden pages of the web players that no call is using; the next call opens its own again. */
    fun releaseIdle() { YtmWeb.releaseIdle(); WebEngine.releaseIdle(); AmazonBridge.releaseIdle() }

    fun call(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle {
        val answer = answer(ctx, method, arg, extras)
        // The phone's secure storage did not open: the session is in a plain file, and the app says so on its card.
        if ((method == "status" || method.endsWith(".status")) && PlainFallback.inUse(SessionTransfer.fileOf(serviceOf(method).ifEmpty { "ytm" }, Slots.of(extras)))) answer.putBoolean("plain", true)
        return answer
    }

    private fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle {
        BridgeNet.attach(ctx.filesDir)
        // The account the call is about: absent (every Trackhop before 1.15) means the primary one.
        val slot = Slots.of(extras)
        if (slot.isNotEmpty() && serviceOf(method) !in SLOT_SERVICES) return err(ONE_ACCOUNT)
        // The sessions themselves, for Trackhop's encrypted backup: their own caller check (see [SessionTransfer]).
        if (method == SessionTransfer.EXPORT || method == SessionTransfer.IMPORT) return SessionTransfer.call(ctx, method, extras)
        // "Start over": the disconnect, then the sites' stored data too (see [WebReset]).
        if (method.endsWith(".reset")) return runCatching { reset(ctx, method, arg, extras, slot) }.getOrElse { err(it.message ?: it.javaClass.simpleName) }
        // A listing asked for fresh (the poster made again from scratch): the one kept for it goes first.
        if (arg != null && extras?.getBoolean("fresh") == true && extras.getInt("offset") == 0) dropListing(method, arg, slot)
        return try {
            val client = YtmClient(ctx, slot)
            val ytm = Session.forSlot(slot)
            when (method) {
                "status" -> Bundle().apply {
                    putBoolean("connected", ytm.isConnected(ctx))
                    putString("account", ytm.account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                    // The channel the calls are made as (a brand account), and that this Bridge offers the choice.
                    putBoolean("channels", true)
                    ytm.channel(ctx)?.let { putString("channel", it); putString("channelName", ytm.channelName(ctx)) }
                }
                "disconnect" -> { ytm.clear(ctx); Bundle() }
                // Trackhop's background keep-alive: the player's page run once so Google rotates the
                // session's cookies (see [YtmRenewal]), and whether the session is gone. An older
                // connector answers "unknown method", which Trackhop ignores.
                "keepAlive" -> {
                    val outcome = YtmRenewal.keepAlive(ctx, slot)
                    Bundle().apply {
                        putBoolean("renewed", outcome == YtmRenewal.Outcome.RENEWED)
                        putBoolean("connected", ytm.isConnected(ctx))
                        putBoolean("expired", outcome == YtmRenewal.Outcome.SIGNED_OUT)
                    }
                }
                // The channels the account can act as; the chosen one is marked by the stored choice, not by Google's switcher.
                // With the extra "library", each channel also says how much music it holds (after sign-in, in the choice).
                "channels" -> {
                    val chosen = ytm.channel(ctx).orEmpty()
                    val list = if (extras?.getBoolean("library") == true) client.channelsWithLibrary() else client.channels()
                    ok(json.encodeToString(list.map { it.copy(selected = it.id == chosen) }))
                }
                // Keeps the chosen channel (arg: its page id, "" or absent for the account's own) and names the account as it.
                "channel" -> {
                    val pageId = arg?.trim().orEmpty()
                    val name = extras?.getString("name")
                    ytm.setChannel(ctx, pageId, name)
                    val turn = ytm.turn.now
                    if (ytm.isConnected(ctx)) runCatching { YtmClient(ctx, slot).accountName() }.getOrNull()?.let { ytm.name(ctx, turn, it) }
                    Bundle().apply { putString("channel", ytm.channel(ctx)); putString("channelName", ytm.channelName(ctx)); putString("account", ytm.account(ctx)) }
                }
                "playlists" -> ok(json.encodeToString(client.playlists()))
                "playlistInfo" -> ok(json.encodeToString(client.playlistInfo(arg ?: return err("missing playlist id"))))
                "tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val offset = extras?.getInt("offset") ?: 0
                    val all = cachedTracks(client, id, slot)
                    val page = all.drop(offset).take(PAGE)
                    Bundle().apply {
                        putString("json", json.encodeToString(page))
                        putInt("total", all.size)
                        if (offset + PAGE < all.size) putInt("next", offset + PAGE)
                    }
                }
                // The entries holding some tracks (a removal needs their set ids): from the listing read a
                // moment ago when there is one, otherwise read only until they have all turned up.
                "find" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toSet() ?: emptySet()
                    val listed = freshTracks(id, slot) ?: if (id.startsWith("__")) cachedTracks(client, id, slot) else null
                    ok(json.encodeToString(listed?.filter { it.id in ids } ?: client.findEntries(id, ids)))
                }
                "search" -> {
                    val kind = extras?.getString("kind")
                    ok(json.encodeToString(if (kind == "album" || kind == "artist") client.searchKind(arg ?: "", kind) else client.search(arg ?: "", extras?.getBoolean("videos") == true)))
                }
                "stats" -> Bundle().apply { putString("stats", YtmClient.Stats.summary()) }
                // The song in an audio file (a TikTok "original sound"): title, artist, album, ISRC; "{}" when none.
                "audio.recognize" -> ok(AudioRecognition.recognize(ctx, arg ?: return err("missing address"))?.let {
                    jsonObj("title" to it.title, "artist" to it.artist, "album" to it.album, "isrc" to it.isrc).toString()
                } ?: "{}")
                // A page of TicketOne read in a browser engine out of sight, for Concerts (see [TicketOnePage]).
                "ticketone.read" -> ok(TicketOnePage.read(ctx, arg ?: return err("missing address")))
                // An answer of Vivaticket's gateway, for Concerts in the builds that do not ask it themselves (see [VivaticketRead]).
                "vivaticket.read" -> VivaticketRead.read(arg ?: return err("missing address"), extras)
                "log" -> Bundle().apply { putString("log", BridgeNet.recent(extras?.getInt("lines")?.takeIf { it > 0 } ?: 300)) }
                "create" -> ok(json.encodeToString(client.createPlaylist(extras?.getString("name") ?: "Playlist", extras?.getString("description") ?: "")))
                "add" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    // Liked, but said by YouTube to go to Liked videos, or already in the playlist: Trackhop
                    // counts them as present, not added. Some refused and the rest added: "refused" (with
                    // "refusedWhy", the same order) lists those not added, which are not to be tried again.
                    var refused: Map<String, String> = emptyMap()
                    val elsewhere = try {
                        when (id) {
                            ALBUMS -> { client.rateAlbums(ids, extras?.getStringArray("uris")?.toList() ?: emptyList(), like = true); emptySet() }
                            ARTISTS -> { client.subscribeArtists(ids, on = true); emptySet() }
                            PODCASTS -> { client.savePodcasts(ids, on = true); emptySet() }
                            else -> client.addTracks(id, ids)
                        }
                    } catch (e: YtmClient.PartlyAdded) {
                        refused = e.refused
                        e.present
                    } finally {
                        // Whatever the write answered: a failure may come after YouTube took it, and the
                        // engine then reads the playlist again to add only what is missing.
                        invalidate(id, slot)
                    }
                    Bundle().apply {
                        if (elsewhere.isNotEmpty()) putStringArray("present", elsewhere.toTypedArray())
                        if (refused.isNotEmpty()) {
                            putStringArray("refused", refused.keys.toTypedArray())
                            putStringArray("refusedWhy", refused.values.toTypedArray())
                        }
                    }
                }
                "rename" -> { client.renamePlaylist(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "delete" -> { val id = arg ?: return err("missing playlist id"); try { client.deletePlaylist(id) } finally { invalidate(id, slot) }; Bundle() }
                "visibility" -> { client.setPrivacy(arg ?: return err("missing playlist id"), extras?.getBoolean("public") ?: false); Bundle() }
                // A playlist's picture (extra `jpeg`: square, at least 360 px). An older connector answers "unknown method": no cover.
                "setCover" -> { client.setCover(arg ?: return err("missing playlist id"), extras?.getByteArray(COVER) ?: return err("missing image")); Bundle() }
                "reorder" -> {
                    val pid = arg ?: return err("missing playlist id")
                    val items = extras?.getStringArray("items") ?: emptyArray()
                    val before = extras?.getStringArray("before") ?: emptyArray()
                    try { client.moveBefore(pid, items.indices.map { items[it] to before[it] }) } finally { invalidate(pid, slot) }
                    Bundle()
                }
                "remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    try {
                        when (id) {
                            ALBUMS -> client.rateAlbums(extras?.getStringArray("ids")?.toList() ?: emptyList(), extras?.getStringArray("uris")?.toList() ?: emptyList(), like = false)
                            ARTISTS -> client.subscribeArtists(extras?.getStringArray("ids")?.toList() ?: emptyList(), on = false)
                            PODCASTS -> client.savePodcasts(extras?.getStringArray("ids")?.toList() ?: emptyList(), on = false)
                            else -> client.removeTracks(id, json.decodeFromString<List<RemoveItem>>(extras?.getString("json") ?: "[]"))
                        }
                    } finally {
                        invalidate(id, slot)
                    }
                    Bundle()
                }
                // ---- Amazon Music (experimental): only what the protocol mapping covers so far.
                "amazon.status" -> Bundle().apply {
                    putBoolean("connected", AmazonSession.isConnected(ctx))
                    putString("account", AmazonSession.account(ctx))
                    putString("domain", AmazonSession.domain(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "amazon.disconnect" -> { AmazonSession.clear(ctx); Bundle() }
                // GraphQL for most accounts; the older skill API for the players still on it (issue #35).
                // Albums (kind "album", for saved albums) from the albums search, artists (kind "artist", for
                // followed artists) from the artists search; the skill API has neither mapped: nothing rather
                // than songs that share their name.
                "amazon.search" -> ok(json.encodeToString(
                    when (extras?.getString("kind")) {
                        "album" -> AmazonRoute.run(ctx, { it.searchAlbums(arg ?: "") }, { emptyList() })
                        "artist" -> AmazonRoute.run(ctx, { it.searchArtists(arg ?: "") }, { emptyList() })
                        else -> AmazonRoute.run(ctx, { it.searchTracks(arg ?: "") }, { it.searchTracks(arg ?: "") })
                    },
                ))
                "amazon.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    // ALBUMS, ARTISTS: the saved albums, the followed artists (GraphQL only; Trackhop asks from Bridge 1.11.0 on).
                    if (id == ALBUMS) return ok(json.encodeToString(AmazonRoute.run(ctx, { it.savedAlbums() }, { throw BridgeException(AMAZON_NO_LIBRARY) })))
                    if (id == ARTISTS) return ok(json.encodeToString(AmazonRoute.run(ctx, { it.followedArtists() }, { throw BridgeException(AMAZON_NO_LIBRARY) })))
                    // PURCHASED: the purchased music, read only (GraphQL only; Trackhop lists it where "amazon.purchased" answers).
                    if (id == PURCHASED) return ok(json.encodeToString(AmazonRoute.run(ctx, { it.purchasedTracks() }, { throw BridgeException(AMAZON_NO_PURCHASED) })))
                    ok(json.encodeToString(AmazonRoute.run(ctx, { it.playlistTracks(id) }, { it.playlistTracks(id) })))
                }
                "amazon.playlists" -> ok(json.encodeToString(AmazonRoute.run(ctx, { it.libraryPlaylists() }, { it.libraryPlaylists() })))
                "amazon.create" -> {
                    val name = extras?.getString("name") ?: "Playlist"
                    ok(json.encodeToString(AmazonRoute.run(ctx, { it.createPlaylist(name) }, { it.createPlaylist(name) })))
                }
                "amazon.add" -> {
                    val pid = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids") ?: emptyArray()
                    val titles = extras?.getStringArray("titles") ?: emptyArray()
                    // ALBUMS, ARTISTS: each album saved ("liked"), each artist followed; one Amazon does not
                    // confirm fails the call, so it is never counted as added.
                    if (pid == ALBUMS || pid == ARTISTS) {
                        val refused = amazonLibrary(ctx, pid, ids, on = true)
                        val what = if (pid == ALBUMS) "save ${refused.size} of ${ids.size} albums" else "follow ${refused.size} of ${ids.size} artists"
                        if (refused.isNotEmpty()) return err("Amazon Music did not $what (${refused.take(5).joinToString()})")
                        return Bundle().apply { putStringArray("duplicates", emptyArray()) }
                    }
                    // Amazon's own playlist of liked songs takes a song by its heart only. An app that asks for it
                    // ("partial") gets the songs refused ("refused", "refusedWhy") and those left once Amazon limited
                    // the requests ("notAdded", "notAddedWhy"); an older one gets the first of either as an error.
                    if (AmazonClient.isMyLikes(pid)) {
                        val likes = AmazonRoute.run(ctx, { it.likeTracks(pid, ids.toList(), on = true, titles = titles.toList()) },
                            { c -> AmazonClient.Likes(present = ids.filterIndexed { i, id -> !c.addTrack(pid, id, titles.getOrNull(i) ?: "").also { Thread.sleep(150) } }) })
                        if (extras?.getBoolean("partial") != true) (likes.why ?: likes.refused.values.firstOrNull())?.let { return err(it) }
                        return Bundle().apply {
                            putStringArray("duplicates", likes.present.toTypedArray())
                            putStringArray("refused", likes.refused.keys.toTypedArray())
                            putStringArray("refusedWhy", likes.refused.values.toTypedArray())
                            putStringArray("notAdded", likes.left.toTypedArray())
                            putString("notAddedWhy", likes.why)
                        }
                    }
                    // Tracks Amazon refused as already in the playlist: Trackhop counts them as present, not added.
                    val duplicates = AmazonRoute.run(ctx,
                        { c -> ids.filterIndexed { i, id -> !c.addTrack(pid, id, titles.getOrNull(i) ?: "").also { Thread.sleep(150) } } },
                        { c -> ids.filterIndexed { i, id -> !c.addTrack(pid, id, titles.getOrNull(i) ?: "").also { Thread.sleep(150) } } },
                    )
                    Bundle().apply { putStringArray("duplicates", duplicates.toTypedArray()) }
                }
                // Whether the purchased music can be read here: "count", the tracks on its first page (0: nothing bought).
                "amazon.purchased" -> Bundle().apply {
                    putInt("count", AmazonRoute.run(ctx, { it.purchasedFirstPage() }, { throw BridgeException(AMAZON_NO_PURCHASED) }))
                }
                // The skill API's rename where the account is on it, as before; on GraphQL (and where the skill API
                // fails and GraphQL was seen) the GraphQL player's updatePlaylistDetails.
                "amazon.rename" -> {
                    val id = arg ?: return err("missing playlist id")
                    if (AmazonClient.isMyLikes(id)) return err(AMAZON_OWN_LIST)
                    val name = extras?.getString("name") ?: ""
                    AmazonRoute.run(ctx, { it.renamePlaylist(id, name) }, { it.renamePlaylist(id, name) }); Bundle()
                }
                "amazon.delete" -> {
                    val id = arg ?: return err("missing playlist id")
                    if (AmazonClient.isMyLikes(id)) return err(AMAZON_OWN_LIST)
                    AmazonRoute.run(ctx, { it.removePlaylist(id) }, { it.removePlaylist(id) }); Bundle()
                }
                "amazon.visibility" -> {
                    val id = arg ?: return err("missing playlist id")
                    if (AmazonClient.isMyLikes(id)) return err(AMAZON_OWN_LIST)
                    if (AmazonSession.api(ctx) != AmazonRoute.SKILL) return err("Amazon Music: visibility cannot be changed from the current web player")
                    AmazonSkillClient(ctx).setVisibility(id, extras?.getBoolean("public") ?: false); Bundle()
                }
                "amazon.remove" -> {
                    val pid = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids") ?: emptyArray()
                    val entries = extras?.getStringArray("entryIds") ?: emptyArray()
                    // ALBUMS, ARTISTS: each album un-liked, each artist unfollowed; the ones Amazon did not confirm go back as "kept".
                    if (pid == ALBUMS || pid == ARTISTS) {
                        return Bundle().apply { putStringArray("kept", amazonLibrary(ctx, pid, ids, on = false).toTypedArray()) }
                    }
                    // Liked songs: the heart taken off each; what Amazon refused goes back as "kept". What a limit
                    // left was never refused: "left" and "leftWhy" for an app that asks ("partial"), else an error.
                    if (AmazonClient.isMyLikes(pid)) {
                        val likes = AmazonRoute.run(ctx,
                            { it.likeTracks(pid, ids.toList(), on = false) },
                            { c -> AmazonClient.Likes(refused = c.removeEntries(pid, ids.toList(), entries.toList()).associateWith { "" }) },
                        )
                        if (extras?.getBoolean("partial") != true) likes.why?.let { return err(it) }
                        return Bundle().apply {
                            putStringArray("kept", likes.refused.keys.toTypedArray())
                            putStringArray("left", likes.left.toTypedArray())
                            putString("leftWhy", likes.why)
                        }
                    }
                    // Checked against the playlist afterwards: the entries Amazon still lists go back
                    // as "kept", and Trackhop counts them as not removed. GraphQL removes by cursor,
                    // highest index first; the skill API by trackEntryId.
                    val kept = AmazonRoute.run(ctx,
                        { it.removeEntries(pid, ids.toList(), entries.toList()) },
                        { it.removeEntries(pid, ids.toList(), entries.toList()) },
                    )
                    Bundle().apply { putStringArray("kept", kept.toTypedArray()) }
                }
                // ---- Spotify web session: Trackhop gets a short-lived Web API token, never the cookies.
                "spotify.status" -> Bundle().apply {
                    putBoolean("connected", SpotifyBridge.session(slot).isConnected(ctx))
                    putString("account", SpotifyBridge.session(slot).account(ctx))
                    putString("userId", SpotifyBridge.session(slot).get(ctx, "userId"))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "spotify.disconnect" -> { SpotifyBridge.session(slot).clear(ctx); SpotifyBridge.invalidateToken(slot); Bundle() }
                "spotify.playlists" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).libraryPlaylists()))
                "spotify.version" -> Bundle().apply { SpotifyWebClient(ctx, slot).version(arg ?: return err("missing playlist id"))?.let { putString("version", it) } }
                "spotify.playlistInfo" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).playlistInfo(arg ?: return err("missing playlist id"))))
                "spotify.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val offset = extras?.getInt("offset") ?: 0
                    val all = cachedSpotifyTracks(ctx, id, slot)
                    val page = all.drop(offset).take(PAGE)
                    Bundle().apply {
                        putString("json", json.encodeToString(page))
                        putInt("total", all.size)
                        if (offset + PAGE < all.size) putInt("next", offset + PAGE)
                    }.withCount(all, offset)
                }
                "spotify.find" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toSet() ?: emptySet()
                    val listed = freshSpotify(id, slot) ?: if (id.startsWith("__")) cachedSpotifyTracks(ctx, id, slot) else null
                    ok(json.encodeToString(listed?.filter { it.id in ids } ?: SpotifyWebClient(ctx, slot).findEntries(id, ids)))
                }
                "spotify.search" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).search(arg ?: "", extras?.getString("kind"))))
                "spotify.track" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).track(arg ?: return err("missing track id"))))
                // What the user plays most, as the player's profile shows it; arg: SHORT_TERM, MID_TERM or LONG_TERM.
                "spotify.top" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).top(arg ?: "SHORT_TERM")))
                // An artist's upcoming concerts on Spotify (arg: the artist's name; [] when the search finds no artist of
                // that name), and one concert's venue and country (arg: its uri). Concerts' Spotify source, unofficial.
                "spotify.concerts" -> {
                    val c = SpotifyWebClient(ctx, slot)
                    ok(json.encodeToString(c.artistUri(arg ?: return err("missing artist"))?.let { c.concerts(it) } ?: emptyList()))
                }
                // What the artist's page says of their own site (arg: the artist's name; null when the search finds no
                // artist of that name): its links and its merch shelf. Merch's and Concerts' look for the official site.
                "spotify.artist" -> {
                    val c = SpotifyWebClient(ctx, slot)
                    ok(json.encodeToString(c.artistUri(arg ?: return err("missing artist"))?.let { c.artistSites(it) }))
                }
                // The player's "What's new": the latest releases of the artists followed on Spotify (read only;
                // never marked as seen). Followed artists' alerts take them as one more source.
                "spotify.whatsNew" -> ok(kotlinx.serialization.json.JsonArray(SpotifyWebClient(ctx, slot).whatsNew().map { it.toJson() }).toString())
                // charts.spotify.com (Spotify Charts source, unofficial, signed-in session): the overview of a country
                // (arg: COUNTRY or GLOBAL), one chart's latest entries (arg: its alias), whether the account used the
                // site before, and the first-visit step (only after the person accepted the site's terms in Trackhop).
                "spotify.chartsOverview" -> ok(SpotifyWebClient(ctx, slot).chartsOverview(arg ?: return err("missing country")).toString())
                "spotify.chart" -> ok(SpotifyWebClient(ctx, slot).chart(arg ?: return err("missing chart")).toString())
                "spotify.chartsOnboarded" -> Bundle().apply { putBoolean("onboarded", SpotifyWebClient(ctx, slot).chartsOnboarded()) }
                "spotify.chartsAccept" -> { SpotifyWebClient(ctx, slot).chartsAccept(); ok("{}") }
                "spotify.concert" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).concert(arg ?: return err("missing concert"))))
                "spotify.create" -> ok(json.encodeToString(SpotifyWebClient(ctx, slot).createPlaylist(extras?.getString("name") ?: "Playlist", extras?.getString("description") ?: "")))
                "spotify.add" -> {
                    val id = arg ?: return err("missing playlist id")
                    val uris = extras?.getStringArray("uris")?.toList() ?: emptyList()
                    val c = SpotifyWebClient(ctx, slot)
                    // The listing goes whatever the write answered: Spotify may have taken an add it then
                    // failed (a 5xx, "outcome unknown"), and the engine reads the playlist again to add
                    // only what is missing. Served from here, that read would be the one from before.
                    try {
                        when (id) {
                            "__liked__", "__albums__", "__artists__" -> c.addToLibrary(uris)
                            else -> c.addToPlaylist(id, uris)
                        }
                    } finally {
                        invalidateSpotify(id, slot)
                    }
                    Bundle()
                }
                "spotify.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val c = SpotifyWebClient(ctx, slot)
                    try {
                        when (id) {
                            "__liked__", "__albums__", "__artists__" -> c.removeFromLibrary(extras?.getStringArray("uris")?.toList() ?: emptyList())
                            else -> c.removeFromPlaylist(id, json.decodeFromString<List<RemoveItem>>(extras?.getString("json") ?: "[]"))
                        }
                    } finally {
                        invalidateSpotify(id, slot)
                    }
                    Bundle()
                }
                "spotify.rename" -> { SpotifyWebClient(ctx, slot).renamePlaylist(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "spotify.delete" -> { val id = arg ?: return err("missing playlist id"); try { SpotifyWebClient(ctx, slot).deletePlaylist(id) } finally { invalidateSpotify(id, slot) }; Bundle() }
                "spotify.setCover" -> { SpotifyWebClient(ctx, slot).setCover(arg ?: return err("missing playlist id"), extras?.getByteArray(COVER) ?: return err("missing image")); Bundle() }
                "spotify.visibility" -> { SpotifyWebClient(ctx, slot).setPublic(arg ?: return err("missing playlist id"), extras?.getBoolean("public") ?: false); Bundle() }
                "spotify.reorder" -> {
                    val pid = arg ?: return err("missing playlist id")
                    val from = extras?.getIntArray("from") ?: IntArray(0)
                    val to = extras?.getIntArray("to") ?: IntArray(0)
                    try { SpotifyWebClient(ctx, slot).moveItems(pid, from.indices.map { from[it] to to[it] }) } finally { invalidateSpotify(pid, slot) }
                    Bundle()
                }
                "spotify.token" -> {
                    val t = SpotifyBridge.token(ctx, slot)
                    val sess = SpotifyBridge.session(slot)
                    val turn = sess.turn.now
                    if (sess.get(ctx, "userId") == null) runCatching {
                        val (id, name) = SpotifyBridge.accountInfo(ctx, slot)
                        sess.turn.during(turn) { id?.let { sess.put(ctx, "userId", it) }; sess.name(ctx, turn, name) }
                    }
                    Bundle().apply {
                        putString("token", t.value)
                        putLong("expiresAt", t.expiresAt)
                        putString("userId", sess.get(ctx, "userId"))
                        putString("account", sess.account(ctx))
                    }
                }
                // ---- Apple Music web session: Apple's web developer token plus the user's music user token.
                "apple.status" -> Bundle().apply {
                    putBoolean("connected", AppleBridge.session(slot).isConnected(ctx))
                    putString("account", AppleBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "apple.disconnect" -> { AppleBridge.session(slot).clear(ctx); Bundle() }
                "apple.tokens" -> {
                    val user = AppleBridge.userToken(AppleBridge.session(slot).cookies(ctx)) ?: return err("not connected")
                    Bundle().apply {
                        putString("developerToken", AppleBridge.developerToken(ctx, slot))
                        putString("userToken", user)
                        putString("storefront", runCatching { AppleBridge.storefront(ctx, slot) }.getOrNull())
                    }
                }
                // The user token Apple refused (arg): renewed from the player's own session in a hidden page.
                // An older Bridge answers "unknown method": the app then asks for a sign-in, as before.
                "apple.renew" -> Bundle().apply { putBoolean("renewed", AppleBridge.renewal.renew(ctx, slot, arg)) }
                // ---- Deezer web session: the web player's gateway; catalogue search through the public API.
                "deezer.status" -> Bundle().apply {
                    val sess = DeezerBridge.session(slot)
                    putBoolean("connected", sess.isConnected(ctx))
                    putString("account", sess.account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                    // Family profiles: this Bridge offers the choice; whether the account is a Family one
                    // (once known), the chosen profile, and its name when it is not the holder's own.
                    putBoolean("profiles", true)
                    sess.get(ctx, DeezerWebClient.FAMILY)?.let { putBoolean("family", it == "1") }
                    sess.get(ctx, DeezerWebClient.PROFILE)?.let { chosen ->
                        putString("profile", chosen)
                        if (chosen != sess.get(ctx, DeezerWebClient.HOLDER)) putString("profileName", sess.account(ctx))
                    }
                }
                // The profiles of a Deezer Family account, the chosen one marked (empty: not a Family account).
                "deezer.profiles" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).profiles()))
                // Moves the account's calls to Family profile arg (its id) and names the account as it;
                // a refusal keeps the profile before. Nothing read from the other profile is reused.
                "deezer.profile" -> {
                    val sess = DeezerBridge.session(slot)
                    val turn = sess.turn.now
                    val user = DeezerWebClient(ctx, slot).setProfile(arg)
                    deezerCache.clear()
                    user.name?.let { sess.name(ctx, turn, it) }
                    Bundle().apply { putString("profile", arg); putString("account", sess.account(ctx)) }
                }
                "deezer.disconnect" -> { DeezerBridge.session(slot).clear(ctx); DeezerWebClient.forget(slot); deezerCache.clear(); Bundle() }
                "deezer.playlists" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).libraryPlaylists()))
                "deezer.playlistInfo" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).playlistInfo(arg ?: return err("missing playlist id"))))
                "deezer.version" -> Bundle().apply { DeezerWebClient(ctx, slot).version(arg ?: return err("missing playlist id"))?.let { putString("version", it) } }
                "deezer.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val all = deezerCache.get(ck(slot, id)) { val c = DeezerWebClient(ctx, slot); if (id == LIKED) counted(c.liked()) else c.playlistTracks(id) }
                    paged(json.encodeToString(all.drop(extras?.getInt("offset") ?: 0).take(PAGE)), all.size, extras?.getInt("offset") ?: 0).withCount(all, extras?.getInt("offset") ?: 0)
                }
                "deezer.search" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).search(arg ?: "", extras?.getString("isrc"))))
                "deezer.track" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).track(arg ?: return err("missing track id"))))
                "deezer.create" -> ok(json.encodeToString(DeezerWebClient(ctx, slot).createPlaylist(extras?.getString("name") ?: "Playlist", extras?.getString("description") ?: "")))
                "deezer.add" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    // Likes Deezer stopped taking part way (its limit): an app that asks for it ("partial",
                    // Trackhop 2.1.4 on) gets those not added as "notAdded", with Deezer's answer as
                    // "notAddedWhy", and leaves them for its next run. An older app gets the error, as before.
                    // An older app is answered as before: the first refusal, at once, without waiting.
                    val partial = extras?.getBoolean("partial") == true
                    val liked = try {
                        if (id == LIKED) DeezerWebClient(ctx, slot).like(ids, on = true, patient = partial) else { DeezerWebClient(ctx, slot).addToPlaylist(id, ids); null }
                    } finally { deezerCache.invalidate(ck(slot, id)) }
                    if (liked != null && liked.left.isNotEmpty()) {
                        return Bundle().apply {
                            putStringArray("notAdded", liked.left.toTypedArray())
                            putString("notAddedWhy", liked.why)
                        }
                    }
                    Bundle()
                }
                "deezer.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    try {
                        if (id == LIKED) DeezerWebClient(ctx, slot).like(ids, on = false).also { l ->
                            // Not all taken off: the sync must not count them as removed.
                            if (l.left.isNotEmpty()) return err(l.why ?: "Deezer did not remove every favourite")
                        } else DeezerWebClient(ctx, slot).removeFromPlaylist(id, ids)
                    } finally { deezerCache.invalidate(ck(slot, id)) }
                    Bundle()
                }
                "deezer.rename" -> { DeezerWebClient(ctx, slot).renamePlaylist(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "deezer.delete" -> { val id = arg ?: return err("missing playlist id"); try { DeezerWebClient(ctx, slot).deletePlaylist(id) } finally { deezerCache.invalidate(ck(slot, id)) }; Bundle() }
                // ---- Relay for the Google Play build's read-only link sources and TikTok lookups (NetRelay).
                "net.status" -> Bundle().apply { putBoolean("ok", true); putInt("version", VERSION); putBoolean("slots", Slots.supported()) }
                "net.fetch" -> NetRelay.fetch(arg ?: return err("missing address"), extras)
                "net.chunk" -> NetRelay.chunk(arg ?: return err("missing id"), extras?.getInt("offset") ?: 0)
                // ---- Anghami web session: the web player's gateway with its sid; the liked songs as "__liked__".
                "anghami.status" -> Bundle().apply {
                    putBoolean("connected", AnghamiBridge.session(slot).isConnected(ctx))
                    putString("account", AnghamiBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "anghami.disconnect" -> { AnghamiBridge.session(slot).clear(ctx); anghamiCache.clear(); WebEngine.reset("anghami", slot); Bundle() }
                "anghami.playlists" -> ok(json.encodeToString(AnghamiWebClient(ctx, slot).playlists()))
                "anghami.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val all = anghamiCache.get(ck(slot, id)) { val c = AnghamiWebClient(ctx, slot); if (id == LIKED) counted(c.likedCounted()) else c.tracks(id) }
                    paged(json.encodeToString(all.drop(extras?.getInt("offset") ?: 0).take(PAGE)), all.size, extras?.getInt("offset") ?: 0).withCount(all, extras?.getInt("offset") ?: 0)
                }
                "anghami.search" -> ok(json.encodeToString(AnghamiWebClient(ctx, slot).search(arg ?: "")))
                "anghami.create" -> ok(json.encodeToString(AnghamiWebClient(ctx, slot).create(extras?.getString("name") ?: "Playlist")))
                "anghami.add", "anghami.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    val on = method == "anghami.add"
                    val c = AnghamiWebClient(ctx, slot)
                    try {
                        when { id == LIKED -> c.like(ids, on); on -> c.add(id, ids); else -> c.remove(id, ids) }
                    } finally {
                        anghamiCache.invalidate(ck(slot, id))
                    }
                    Bundle()
                }
                "anghami.rename" -> { AnghamiWebClient(ctx, slot).rename(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "anghami.delete" -> { val id = arg ?: return err("missing playlist id"); try { AnghamiWebClient(ctx, slot).delete(id) } finally { anghamiCache.invalidate(ck(slot, id)) }; Bundle() }
                // ---- Qobuz web session: the web player's API with its user token and app id; the favourite tracks as "__liked__".
                "qobuz.status" -> Bundle().apply {
                    putBoolean("connected", QobuzBridge.session(slot).isConnected(ctx))
                    putString("account", QobuzBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "qobuz.disconnect" -> { QobuzBridge.session(slot).clear(ctx); qobuzCache.clear(); Bundle() }
                "qobuz.playlists" -> ok(json.encodeToString(QobuzWebClient(ctx, slot).playlists()))
                "qobuz.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val offset = extras?.getInt("offset") ?: 0
                    val all = qobuzCache.get(ck(slot, id)) { val c = QobuzWebClient(ctx, slot); if (id == LIKED) c.favourites().let { Counted(it.tracks, it.total, it.skipped) } else c.tracks(id) }
                    paged(json.encodeToString(all.drop(offset).take(PAGE)), all.size, offset).withCount(all, offset)
                }
                // A favourite gone from the list, looked up by id (track/get): "offer" is "playable",
                // "unavailable" or "unknown"; a failure says Qobuz's HTTP status as "status" where it has one.
                // A Bridge from before answers "unknown method": Trackhop then has no lookup and keeps its bound.
                "qobuz.offer" -> {
                    val id = arg ?: return err("missing track id")
                    try {
                        Bundle().apply { putString("offer", QobuzWebClient(ctx, slot).offer(id).name.lowercase()) }
                    } catch (e: QobuzWebClient.Failed) {
                        err(NetWords.of(e)).apply { if (e.status != 0) putInt("status", e.status) }
                    }
                }
                "qobuz.find" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toSet() ?: emptySet()
                    val listed = qobuzCache.peek(ck(slot, id)) ?: if (id == LIKED) qobuzCache.get(ck(slot, id)) { QobuzWebClient(ctx, slot).favourites().let { Counted(it.tracks, it.total, it.skipped) } } else null
                    ok(json.encodeToString(listed?.filter { it.id in ids } ?: QobuzWebClient(ctx, slot).findEntries(id, ids)))
                }
                "qobuz.search" -> ok(json.encodeToString(QobuzWebClient(ctx, slot).search(arg ?: "", extras?.getString("isrc"))))
                // Other editions of a refused track's album: album rows ("kind" "album"), from a search for
                // the text in arg and the discography of the artist of the track in "track". A Bridge from
                // before answers "unknown method": Trackhop then searches as it did.
                "qobuz.editions" -> QobuzWebClient(ctx, slot).editions(arg ?: "", extras?.getString("track")).let { e -> ok(json.encodeToString(e.albums)).apply { putString("said", e.said); e.own?.let { putString("own", it) } } }
                // One album's tracks, by its id (an edition above, or an album's link pasted in the review).
                "qobuz.album" -> ok(json.encodeToString(QobuzWebClient(ctx, slot).album(arg ?: return err("missing album id"))))
                "qobuz.create" -> ok(json.encodeToString(QobuzWebClient(ctx, slot).create(extras?.getString("name") ?: "Playlist", extras?.getString("description") ?: "", extras?.getBoolean("public") ?: false)))
                "qobuz.add", "qobuz.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    // Removing from a playlist goes by entry (playlist_track_id); "" where the caller had none.
                    val items = extras?.getStringArray("items")?.map { it.ifEmpty { null } } ?: emptyList()
                    val on = method == "qobuz.add"
                    val c = QobuzWebClient(ctx, slot)
                    try {
                        when { id == LIKED -> c.like(ids, on); on -> c.add(id, ids); else -> c.remove(id, ids, items) }
                    } finally {
                        qobuzCache.invalidate(ck(slot, id))
                    }
                    Bundle()
                }
                "qobuz.rename" -> { QobuzWebClient(ctx, slot).rename(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "qobuz.visibility" -> { QobuzWebClient(ctx, slot).setPublic(arg ?: return err("missing playlist id"), extras?.getBoolean("public") ?: false); Bundle() }
                "qobuz.delete" -> { val id = arg ?: return err("missing playlist id"); try { QobuzWebClient(ctx, slot).delete(id) } finally { qobuzCache.invalidate(ck(slot, id)) }; Bundle() }
                // ---- Tunefind web session (the site's cookies): the songs favourited and the new songs of followed titles.
                "tunefind.status" -> Bundle().apply {
                    putBoolean("connected", TunefindBridge.session(slot).isConnected(ctx))
                    putString("account", TunefindBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", false)
                }
                "tunefind.disconnect" -> { TunefindBridge.session(slot).clear(ctx); tunefindCache.clear(); Bundle() }
                "tunefind.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val all = tunefindCache.get(ck(slot, id)) { val c = TunefindWebClient(ctx, slot); if (id == "following") c.newSongs() else c.favourites() }
                    paged(json.encodeToString(all.drop(extras?.getInt("offset") ?: 0).take(PAGE)), all.size, extras?.getInt("offset") ?: 0)
                }
                // ---- Gaana web session: the site's API with its user token; the favourite songs as "__liked__".
                "gaana.status" -> Bundle().apply {
                    putBoolean("connected", GaanaBridge.session(slot).isConnected(ctx))
                    putString("account", GaanaBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "gaana.disconnect" -> { GaanaBridge.session(slot).clear(ctx); gaanaCache.clear(); Bundle() }
                "gaana.playlists" -> ok(json.encodeToString(GaanaWebClient(ctx, slot).playlists()))
                "gaana.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val all = gaanaCache.get(ck(slot, id)) { val c = GaanaWebClient(ctx, slot); if (id == LIKED) c.liked() else c.tracks(id) }
                    paged(json.encodeToString(all.drop(extras?.getInt("offset") ?: 0).take(PAGE)), all.size, extras?.getInt("offset") ?: 0)
                }
                "gaana.search" -> ok(json.encodeToString(GaanaWebClient(ctx, slot).search(arg ?: "", extras?.getString("isrc"))))
                "gaana.create" -> ok(json.encodeToString(GaanaWebClient(ctx, slot).create(extras?.getString("name") ?: "Playlist", extras?.getBoolean("public") ?: false)))
                "gaana.add", "gaana.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    val on = method == "gaana.add"
                    val c = GaanaWebClient(ctx, slot)
                    try {
                        when { id == LIKED -> c.like(ids, on); on -> c.add(id, ids); else -> c.remove(id, ids) }
                    } finally {
                        gaanaCache.invalidate(ck(slot, id))
                    }
                    Bundle()
                }
                "gaana.rename" -> { GaanaWebClient(ctx, slot).rename(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "gaana.delete" -> { val id = arg ?: return err("missing playlist id"); try { GaanaWebClient(ctx, slot).delete(id) } finally { gaanaCache.invalidate(ck(slot, id)) }; Bundle() }
                // ---- Audiomack web session: the site's API signed as its player does; the favourites as "__liked__".
                "audiomack.status" -> Bundle().apply {
                    putBoolean("connected", AudiomackBridge.session(slot).isConnected(ctx))
                    putString("account", AudiomackBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "audiomack.disconnect" -> { AudiomackBridge.session(slot).clear(ctx); audiomackCache.clear(); Bundle() }
                "audiomack.playlists" -> ok(json.encodeToString(AudiomackWebClient(ctx, slot).playlists()))
                "audiomack.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val all = audiomackCache.get(ck(slot, id)) { val c = AudiomackWebClient(ctx, slot); if (id == LIKED) c.liked() else c.tracks(id) }
                    paged(json.encodeToString(all.drop(extras?.getInt("offset") ?: 0).take(PAGE)), all.size, extras?.getInt("offset") ?: 0)
                }
                "audiomack.search" -> ok(json.encodeToString(AudiomackWebClient(ctx, slot).search(arg ?: "")))
                "audiomack.create" -> ok(json.encodeToString(AudiomackWebClient(ctx, slot).create(extras?.getString("name") ?: "Playlist", extras?.getBoolean("public") ?: false)))
                "audiomack.add", "audiomack.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    val ids = extras?.getStringArray("ids")?.toList() ?: emptyList()
                    val on = method == "audiomack.add"
                    val c = AudiomackWebClient(ctx, slot)
                    try {
                        when { id == LIKED -> c.like(ids, on); on -> c.add(id, ids); else -> c.remove(id, ids) }
                    } finally {
                        audiomackCache.invalidate(ck(slot, id))
                    }
                    Bundle()
                }
                "audiomack.delete" -> { val id = arg ?: return err("missing playlist id"); try { AudiomackWebClient(ctx, slot).delete(id) } finally { audiomackCache.invalidate(ck(slot, id)) }; Bundle() }
                // ---- LiveOne web session: the presets (as liked songs), read whole and added to; search without an account.
                "liveone.status" -> Bundle().apply {
                    putBoolean("connected", LiveOneBridge.session(slot).isConnected(ctx))
                    putString("account", LiveOneBridge.session(slot).account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                }
                "liveone.disconnect" -> { LiveOneBridge.session(slot).clear(ctx); Bundle() }
                "liveone.presets" -> ok(json.encodeToString(LiveOneWebClient(ctx, slot).presets()))
                "liveone.search" -> ok(json.encodeToString(LiveOneWebClient(ctx, slot).search(arg ?: "")))
                "liveone.add" -> { LiveOneWebClient(ctx, slot).addPresets(extras?.getStringArray("ids")?.toList() ?: emptyList()); Bundle() }
                // ---- Trackhop's twice-daily keep-alive of each web session ("Reconnect" asks the same): one
                // cheap signed-in call, which renews a refused session the way that connector's calls do (a
                // hidden page of the service's site, the player's page, a refresh token), answering as
                // `soundcloud.keepAlive` does. Not signed in: nothing is done. An older Bridge answers
                // "unknown method", which Trackhop skips.
                "spotify.keepAlive" -> keepAlive("spotify", slot, { SpotifyBridge.session(slot).isConnected(ctx) }) {
                    // A fresh Web API token from the account's cookies, as the player gets one.
                    SpotifyBridge.invalidateToken(slot); SpotifyBridge.token(ctx, slot)
                }
                "deezer.keepAlive" -> keepAlive("deezer", slot, { DeezerBridge.session(slot).isConnected(ctx) }) {
                    DeezerWebClient(ctx, slot).user(refresh = true)
                }
                "qobuz.keepAlive" -> keepAlive("qobuz", slot, { QobuzBridge.session(slot).isConnected(ctx) }) {
                    QobuzWebClient(ctx, slot).probe()
                }
                "anghami.keepAlive" -> keepAlive("anghami", slot, { AnghamiBridge.session(slot).isConnected(ctx) }) {
                    AnghamiWebClient(ctx, slot).probe()
                }
                "gaana.keepAlive" -> keepAlive("gaana", slot, { GaanaBridge.session(slot).isConnected(ctx) }) {
                    GaanaWebClient(ctx, slot).probe()
                }
                "audiomack.keepAlive" -> keepAlive("audiomack", slot, { AudiomackBridge.session(slot).isConnected(ctx) }) {
                    AudiomackWebClient(ctx, slot).probe()
                }
                "liveone.keepAlive" -> keepAlive("liveone", slot, { LiveOneBridge.session(slot).isConnected(ctx) }) {
                    // The session renewed from its refresh token, as the player does (the token rotates).
                    LiveOneWebClient(ctx, slot).wsToken(renew = true)
                }
                "apple.keepAlive" -> keepAlive("apple", slot, { AppleBridge.session(slot).isConnected(ctx) }) {
                    AppleBridge.keepAlive(ctx, slot)
                }
                "amazon.keepAlive" -> keepAlive("amazon", slot, { AmazonSession.isConnected(ctx) }) {
                    // On the account's own regional site (the saved domain), the player's page renewed on a refusal.
                    AmazonRoute.run(ctx, { it.libraryPlaylists() }, { it.libraryPlaylists() })
                }
                // ---- SoundCloud web session: api-v2 with the web app's client id and the account's OAuth token.
                // Tracks travel as SoundCloud's own track objects, trimmed: Trackhop parses them like its public links.
                "soundcloud.status" -> Bundle().apply {
                    putBoolean("connected", SoundCloudBridge.session.isConnected(ctx))
                    putString("account", SoundCloudBridge.session.account(ctx))
                    putInt("version", VERSION)
                    putBoolean("slots", slotsFor(method))
                    SoundCloudRenewal.expiredAt(ctx)?.let { putString("expiredAt", it) }
                }
                // Trackhop's background keep-alive: the site's session renewed once, and whether it is gone (and since when).
                "soundcloud.keepAlive" -> Bundle().apply {
                    putBoolean("renewed", SoundCloudRenewal.keepAlive(ctx))
                    putBoolean("connected", SoundCloudBridge.session.isConnected(ctx))
                    SoundCloudRenewal.expiredAt(ctx)?.let { putString("expiredAt", it) }
                }
                "soundcloud.disconnect" -> { SoundCloudBridge.session.clear(ctx); SoundCloudBridge.forgetWebStorage(); SoundCloudRenewal.forget(); soundCloudCache.clear(); Bundle() }
                "soundcloud.playlists" -> ok(json.encodeToString(SoundCloudWebClient(ctx).libraryPlaylists()))
                "soundcloud.playlistInfo" -> ok(json.encodeToString(SoundCloudWebClient(ctx).playlistInfo(arg ?: return err("missing playlist id"))))
                "soundcloud.version" -> Bundle().apply { SoundCloudWebClient(ctx).version(arg ?: return err("missing playlist id"))?.let { putString("version", it) } }
                "soundcloud.tracks" -> {
                    val id = arg ?: return err("missing playlist id")
                    val offset = extras?.getInt("offset") ?: 0
                    val all = soundCloudCache.get(id) { val c = SoundCloudWebClient(ctx); if (id == LIKED) c.likedCounted().let { Counted(it.tracks, it.total, it.skipped) } else c.tracks(id) }
                    paged(kotlinx.serialization.json.JsonArray(all.drop(offset).take(PAGE)).toString(), all.size, offset).withCount(all, offset)
                }
                "soundcloud.search" -> ok(kotlinx.serialization.json.JsonArray(SoundCloudWebClient(ctx).search(arg ?: "")).toString())
                "soundcloud.create" -> ok(json.encodeToString(SoundCloudWebClient(ctx).createPlaylist(extras?.getString("name") ?: "Playlist", extras?.getString("description") ?: "")))
                "soundcloud.add" -> {
                    val id = arg ?: return err("missing playlist id")
                    try { SoundCloudWebClient(ctx).add(id, extras?.getStringArray("ids")?.toList() ?: emptyList()) } finally { soundCloudCache.invalidate(id) }
                    Bundle()
                }
                "soundcloud.remove" -> {
                    val id = arg ?: return err("missing playlist id")
                    try { SoundCloudWebClient(ctx).remove(id, extras?.getStringArray("ids")?.toList() ?: emptyList()) } finally { soundCloudCache.invalidate(id) }
                    Bundle()
                }
                "soundcloud.reorder" -> {
                    val id = arg ?: return err("missing playlist id")
                    try { SoundCloudWebClient(ctx).reorder(id, extras?.getStringArray("ids")?.toList() ?: emptyList()) } finally { soundCloudCache.invalidate(id) }
                    Bundle()
                }
                "soundcloud.rename" -> { SoundCloudWebClient(ctx).rename(arg ?: return err("missing playlist id"), extras?.getString("name") ?: ""); Bundle() }
                "soundcloud.visibility" -> { SoundCloudWebClient(ctx).setPublic(arg ?: return err("missing playlist id"), extras?.getBoolean("public") ?: false); Bundle() }
                "soundcloud.setCover" -> { SoundCloudWebClient(ctx).setArtwork(arg ?: return err("missing playlist id"), extras?.getByteArray(COVER) ?: return err("missing image")); Bundle() }
                "soundcloud.delete" -> { val id = arg ?: return err("missing playlist id"); try { SoundCloudWebClient(ctx).delete(id) } finally { soundCloudCache.invalidate(id) }; Bundle() }
                else -> err("unknown method $method")
            }
        } catch (e: Exception) {
            err(NetWords.of(e)).apply {
                // A SoundCloud session found gone: since when, so Trackhop tells it once.
                if (method.startsWith("soundcloud.")) SoundCloudRenewal.expiredAt(ctx)?.let { putString("expiredAt", it) }
            }
        }
    }

    // A playlist is fetched once and served in pages (Binder transactions are capped at ~1 MB): see [ListCache].
    private val ytmCache = ListCache<TrackDto>()

    /** A cache key that tells the accounts apart: the same playlist id in two slots is two listings. */
    private fun ck(slot: String, id: String): String = if (slot.isEmpty()) id else "$slot@$id"

    @Synchronized
    private fun cachedTracks(client: YtmClient, id: String, slot: String): List<TrackDto> {
        return ytmCache.get(ck(slot, id)) {
            when (id) { ALBUMS -> client.libraryAlbums(); ARTISTS -> client.librarySubscriptions(); PODCASTS -> client.libraryPodcasts(); RECENT -> client.history(); else -> client.tracks(id) }
        }
    }

    @Synchronized
    private fun freshTracks(id: String, slot: String): List<TrackDto>? = ytmCache.peek(ck(slot, id))

    @Synchronized
    private fun freshSpotify(id: String, slot: String): List<TrackDto>? = spotifyCache.peek(ck(slot, id))

    @Synchronized
    private fun invalidate(id: String, slot: String) { ytmCache.invalidate(ck(slot, id)) }

    private val spotifyCache = ListCache<TrackDto>()

    @Synchronized
    private fun cachedSpotifyTracks(ctx: Context, id: String, slot: String): List<TrackDto> {
        return spotifyCache.get(ck(slot, id)) {
            val c = SpotifyWebClient(ctx, slot)
            when (id) {
                "__liked__" -> counted(c.liked())
                "__albums__" -> c.libraryItems("album")
                "__artists__" -> c.libraryItems("artist")
                else -> c.playlist(id).let { Counted(it.tracks, null, emptyList(), it.files) }
            }
        }
    }

    @Synchronized
    private fun invalidateSpotify(id: String, slot: String) { spotifyCache.invalidate(ck(slot, id)) }

    private const val LIKED = "__liked__"

    /** Drops the listing kept for [id] by [method]'s connector (a `tracks` read), so the next page 0 reads it again. */
    private fun dropListing(method: String, id: String, slot: String) {
        when (method) {
            "tracks" -> invalidate(id, slot)
            "spotify.tracks" -> invalidateSpotify(id, slot)
            "deezer.tracks" -> deezerCache.invalidate(ck(slot, id))
            "anghami.tracks" -> anghamiCache.invalidate(ck(slot, id))
            "qobuz.tracks" -> qobuzCache.invalidate(ck(slot, id))
            "gaana.tracks" -> gaanaCache.invalidate(ck(slot, id))
            "audiomack.tracks" -> audiomackCache.invalidate(ck(slot, id))
            "tunefind.tracks" -> tunefindCache.invalidate(ck(slot, id))
            "soundcloud.tracks" -> soundCloudCache.invalidate(id)
        }
    }

    private val deezerCache = ListCache<TrackDto>()
    private val anghamiCache = ListCache<TrackDto>()
    private val qobuzCache = ListCache<TrackDto>()
    private val gaanaCache = ListCache<TrackDto>()
    private val audiomackCache = ListCache<TrackDto>()
    private val tunefindCache = ListCache<TrackDto>()
    private val soundCloudCache = ListCache<kotlinx.serialization.json.JsonObject>()

    /**
     * The liked songs as a cache keeps them, with what the service counted of that very listing (its
     * [total], null where it gave none, and the entries it listed that could not be read), which the
     * first page of the `tracks` method gives ([withCount]): a page served later never pairs one
     * listing with another's count.
     */
    private class Counted<T>(list: List<T>, val total: Int?, val skipped: List<TrackDto>, val files: List<OwnFileDto> = emptyList()) : List<T> by list

    private fun counted(read: LikedRead) = Counted(read.tracks, read.total, read.skipped, read.files)

    /**
     * The liked songs as the service counts them, with the first page of their listing, for a two-way
     * pair's Liked songs: its total (`likedTotal`) and the entries it gave that cannot be read
     * (`likedSkipped`). In keys of their own ("total" stays the entries listed): an older Trackhop
     * ignores them. Trackhop removes nothing on a listing short of the total. A Spotify playlist's
     * own files (`ownFiles`, [OwnFileDto]) come beside the tracks, [FILES] with each page; where they
     * are more than the pages of tracks hold, empty pages follow, which an older Trackhop reads as such.
     */
    private fun Bundle.withCount(all: List<*>, offset: Int): Bundle = apply {
        val read = all as? Counted<*> ?: return@apply
        // As many of the user's files a page as keep it well under the megabyte Android carries between two apps.
        val from = offset / PAGE * FILES
        if (from < read.files.size) putString("ownFiles", json.encodeToString(read.files.drop(from).take(FILES)))
        if (from + FILES < read.files.size) putInt("next", offset + PAGE)
        if (offset != 0) return@apply
        read.total?.let { putInt("likedTotal", it) }
        if (read.skipped.isNotEmpty()) putString("likedSkipped", json.encodeToString(read.skipped))
    }

    /** One page of a Spotify playlist's [tracks] and own [files], for the test of its size. */
    internal fun pageOf(tracks: List<TrackDto>, files: List<OwnFileDto>, offset: Int): Bundle =
        paged(json.encodeToString(tracks.drop(offset).take(PAGE)), tracks.size, offset).withCount(Counted(tracks, null, emptyList(), files), offset)

    /** One page of a listing, as the `tracks` methods answer: the page, the total, and where the next one starts. */
    private fun paged(pageJson: String, total: Int, offset: Int) = Bundle().apply {
        putString("json", pageJson)
        putInt("total", total)
        if (offset + PAGE < total) putInt("next", offset + PAGE)
    }

    /**
     * One keep-alive ([service] the log tag): not [connected], nothing is done; otherwise [probe],
     * one signed-in call. `renewed`: the session works; `expired`: the service ended it (its error
     * says so, or the account is signed out after the call); neither: not renewed this time (the
     * network, an outage), with `problem`. One log line, never a token or a cookie.
     */
    internal fun keepAlive(service: String, slot: String, connected: () -> Boolean, probe: () -> Unit): Bundle {
        val who = if (slot.isEmpty()) "" else " (account $slot)"
        if (!connected()) return Bundle().apply { putBoolean("renewed", false); putBoolean("connected", false); putBoolean("expired", false) }
        return try {
            probe()
            BridgeNet.log(service, "keep-alive$who: the session works")
            Bundle().apply { putBoolean("renewed", true); putBoolean("connected", true); putBoolean("expired", false) }
        } catch (e: Exception) {
            val why = NetWords.of(e)
            val still = runCatching { connected() }.getOrDefault(true)
            val gone = !still || (NetWords.transport(e) == null && sessionGone(why))
            BridgeNet.log(service, "keep-alive$who: " + if (gone) "the session is gone, a new sign-in is needed" else "not renewed this time ($why)")
            Bundle().apply {
                putBoolean("renewed", false); putBoolean("connected", still); putBoolean("expired", gone)
                if (!gone) putString("problem", why)
            }
        }
    }

    /** What a web connector says when its session is gone for good (Trackhop's app reads the same words). */
    private val GONE_WORDS = listOf(
        "rejected the session (401)",
        "web session has expired",
        "session has ended",
        "session has expired",
        "no longer accepts the session",
        "no longer opens the player",
        "served the player to a signed-out visitor",
    )

    internal fun sessionGone(error: String?): Boolean = error != null && GONE_WORDS.any { error.contains(it, ignoreCase = true) }

    private fun ok(jsonText: String) = Bundle().apply { putString("json", jsonText) }
    private fun err(message: String) = Bundle().apply { putString("error", message) }

    /**
     * Forgets what is kept in memory for [service]'s [slot] (listings, tokens, the player's page) once
     * its session was replaced by one from a backup ([SessionTransfer]), as a disconnect does.
     */
    internal fun forgetCached(service: String, slot: String) {
        runCatching {
            when (service) {
                "ytm" -> ytmCache.clear()
                "spotify" -> { SpotifyBridge.invalidateToken(slot); spotifyCache.clear() }
                "deezer" -> { DeezerWebClient.forget(slot); deezerCache.clear() }
                "anghami" -> { anghamiCache.clear(); WebEngine.reset("anghami", slot) }
                "qobuz" -> qobuzCache.clear()
                "gaana" -> gaanaCache.clear()
                "audiomack" -> audiomackCache.clear()
                "tunefind" -> tunefindCache.clear()
                "soundcloud" -> { SoundCloudBridge.forgetWebStorage(); SoundCloudRenewal.forget(); soundCloudCache.clear() }
            }
        }
    }

    /** The web connectors a start over applies to, with the session of [slot]. YouTube Music and Amazon are not among them. */
    fun resettable(service: String, slot: String): WebSession? = when (service) {
        "anghami" -> AnghamiBridge.session(slot)
        "qobuz" -> QobuzBridge.session(slot)
        "gaana" -> GaanaBridge.session(slot)
        "audiomack" -> AudiomackBridge.session(slot)
        "liveone" -> LiveOneBridge.session(slot)
        "deezer" -> DeezerBridge.session(slot)
        "spotify" -> SpotifyBridge.session(slot)
        "apple" -> AppleBridge.session(slot)
        "soundcloud" -> SoundCloudBridge.session
        else -> null
    }

    private fun reset(ctx: Context, method: String, arg: String?, extras: Bundle?, slot: String): Bundle {
        val svc = serviceOf(method)
        val session = resettable(svc, slot) ?: return err("unknown method $method")
        val cookies = WebReset.cookieCount(session)
        val out = call(ctx, "$svc.disconnect", arg, extras)
        if (out.containsKey("error")) return out
        val sites = WebReset.forgetStorage(session)
        BridgeNet.log(svc, "start over${if (slot.isEmpty()) "" else " (account $slot)"}: session forgotten, $cookies cookies and the data of $sites sites cleared")
        return Bundle().apply { putInt("cookies", cookies); putInt("sites", sites) }
    }
}
