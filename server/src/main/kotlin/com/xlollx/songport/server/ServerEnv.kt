package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.MusicProvider
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * The engine's platform on a server: everything lives in [dataDir] (the container's volume), texts
 * come from the app's strings.xml, the log goes to standard output and to a file, and a sign-in
 * is a page of the web interface rather than an Android screen.
 */
class ServerEnv(
    override val dataDir: File,
    /** The texts in the language the server was started with. */
    internal val start: Strings,
    /** Where the web interface is reached from the browser, without a trailing slash. */
    val baseUrl: String,
    /** What this person may do on a shared server ([Permissions]); null: everything. */
    val permissions: Set<String>? = null,
    /** Whether whoever started it said the language ([start]'s): then the pages follow it, not the browser. */
    toldLanguage: Boolean = start.locale.language != "en",
) : Env {
    /** [start], when it was asked for ([Language.page]). */
    internal val told: Strings? = start.takeIf { toldLanguage }

    /** The page's language, on the thread of a page or of what it began; else the server's own. */
    private val strings: Strings get() = Texts.speaking.get() ?: start

    /** One of several people on this server, and not its admin: nothing they are sent makes the server call itself ([internalAddress]). */
    @Volatile internal var outsideOnly = false
    override fun mayCall(address: String): Boolean = !outsideOnly || internalAddress(address) == null

    /** True when this person may use [permission] ([Permissions]). */
    fun may(permission: String) = permissions == null || permission in permissions

    /** Who this is among the people of a shared server: each has their own data folder. */
    val owner: String get() = dataDir.absolutePath
    /** Whose background runs ([Tasks]) this person sees: their own, or everyone's (null) for an admin. */
    val sees: String? get() = if (may(Permissions.ADMIN)) null else owner

    /** Desktop and the iPhone app may take turns with the person's own server, as the Android app ([ServerLocksWeb]); a server is the one the others ask. */
    override val targetCoordinator: com.xlollx.songport.sync.TargetCoordinator? get() = if (!ServerLocksWeb.offered) null else runCatching { com.xlollx.songport.sync.ServerLocks.of(this, ServerLocksWeb.holder) }.getOrNull()

    override val store: FileStore = FileStore(dataDir).also { FileStore.install(it) }
    override val tokens: TokenVault = JsonTokenVault.of(File(dataDir, "tokens.json")) { SessionsKeepAlive.works(this, it) }

    init {
        Texts.source = start
        store.damagedCopy?.let { Log.add("storage", "store.json (the syncs, their history and the settings) could not be read, so Trackhop started empty; the unreadable file is kept as ${it.name}") }
        store.readLenientlyCopy?.let { Log.add("storage", "store.json was written by a newer Trackhop: read with what this version does not know left at its defaults. The file as it was is kept as ${it.name}; to get it all back, go back to the newer version") }
    }

    /**
     * What went wrong with the saved state, in plain words for the pages; null when all is well: the
     * state or the sign-ins could not be read at the start (kept aside, never written over), or the
     * last write failed (a full disk), so what is on the screen is not saved yet.
     */
    fun storageTrouble(): String? = when {
        store.damagedCopy != null -> tx("web_trackhop_could_not_read_its_saved", store.damagedCopy?.name)
        (tokens as? JsonTokenVault)?.damaged == true -> tx("web_trackhop_could_not_read_its_saved_2")
        com.xlollx.songport.shared.SharedGroups.unreadable.keys.any { id -> store.data.groups.any { it.id == id } } ->
            tx("web_trackhop_could_not_read_the_saved", store.data.groups.filter { it.id in com.xlollx.songport.shared.SharedGroups.unreadable.keys }.joinToString(", ") { it.name })
        store.writeError != null && notWritable() != null -> tx("web_trackhop_cannot_save_its_changes", notWritable())
        store.writeError != null -> tx("web_trackhop_cannot_save_its_changes_2", store.writeError)
        else -> null
    }
    /**
     * Null when a file can be made in the data folder; else why not, in plain words: the folder belongs
     * to another user (a volume mounted with other owners, `--user`), not a full disk.
     */
    fun notWritable(): String? {
        val ok = runCatching { File.createTempFile(".write-check", null, dataDir).delete() }.isSuccess
        if (ok) return null
        val user = System.getProperty("user.name").orEmpty()
        val uid = runCatching { File("/proc/self/status").readLines().firstOrNull { it.startsWith("Uid:") }?.split(Regex("\\s+"))?.getOrNull(1) }.getOrNull()
        return tx("web_folder_not_writable", dataDir.absolutePath, user + (uid?.let { ", ${tx("web_uid", it)}" } ?: "")) + " " +
            if (uid != null) tx("web_in_docker_set_puid_and_pgid") else tx("web_give_that_user_the_right_to")
    }

    override val redirectUri: String get() = Auth.appRedirect ?: "$baseUrl/callback"

    /** The engine's texts that point to the app's own screens are said the way the web page works instead: "on_server_" and their name, among the server's own. */
    override fun text(name: String, vararg args: Any): String = Texts.own(name).takeIf { it != name }?.let { Texts.page(it).text(it, *args) } ?:
        "on_server_$name".let { here -> if (Strings.english.has(here)) Texts.page(here).text(here, *args) else strings.text(name, *args) }
    /** [name] as the app says it on Android, where it does. */
    fun appText(name: String): String = if (strings.has(name)) strings.text(name) else text(name)
    fun textArray(name: String): List<String> = strings.array(name)
    fun hasText(name: String) = strings.has(name)
    /** The plural form of [name] for [count] ([Strings.plural]). */
    override fun plural(name: String, count: Int, vararg args: Any): String = strings.plural(name, count, *args)
    /** The language the pages speak. */
    val locale: java.util.Locale get() = strings.locale

    override fun log(tag: String, message: String) = Log.add(tag, message)

    /** The games folder (osu!, Beat Saber as targets): a folder of the server, where folders are allowed to this user. */
    override fun gamesSink(): com.xlollx.songport.sync.WantedFolder.Sink? =
        store.data.settings.gamesFolder.trim().takeIf { it.isNotEmpty() && may(Permissions.FOLDERS) && WantedFolderServer.folderProblem(it) == null }
            ?.let { WantedFolderServer.DirSink(java.io.File(it)) }

    /** Kodi's playlists folder: a folder of the server (with Docker, a mounted volume), where folders are allowed to this user. */
    override fun kodiSink(): com.xlollx.songport.sync.WantedFolder.Sink? =
        store.data.settings.kodiFolder.trim().takeIf { it.isNotEmpty() && may(Permissions.FOLDERS) && WantedFolderServer.folderProblem(it) == null }
            ?.let { WantedFolderServer.DirSink(java.io.File(it)) }

    /** The Clone Hero / YARG songs folder: a folder of the server, read only, where folders are allowed to this user. */
    override fun songsSource(): com.xlollx.songport.providers.CloneHeroProvider.Source? =
        store.data.settings.cloneHeroFolder.trim().takeIf { it.isNotEmpty() && may(Permissions.FOLDERS) && java.io.File(it).isDirectory }
            ?.let { com.xlollx.songport.providers.CloneHeroProvider.fromDir(java.io.File(it)) }

    /** The File playlists' watched folder: a folder of the server, read only, where folders are allowed to this user. */
    override fun watchedSource(): com.xlollx.songport.sync.FolderWatch.Source? = WatchedFolderServer.source(this)

    /** "No internet" here is the server's own connection: the reports say so. */
    override val onServer: Boolean get() = true

    /**
     * A connector asks to sign in. Nothing can be opened from here: the request is noted for the web
     * page that asked ([requestedAuth]), which then shows the service's page or the credentials form.
     */
    override fun startAuth(provider: MusicProvider, mode: AuthMode) {
        requested.set(provider to mode)
    }

    private val requested = ThreadLocal<Pair<MusicProvider, AuthMode>?>()

    /** How [provider] wants to sign in, asked to the connector itself (YouTube picks its own way). */
    fun requestedAuth(provider: MusicProvider): AuthMode? {
        requested.set(null)
        provider.startAuth(this)
        return requested.get()?.second.also { requested.set(null) }
    }

    /** What the start of the server finished by itself (a song put back after "Remove duplicates" was cut short), for the Tools page; null when nothing. */
    @Volatile var startNote: String? = null

    /** What runs now, written down so the next start knows what a stop of the server cut short ([RunMarks]). */
    val marks: RunMarks by lazy { RunMarks(keyValues("running")) }

    private val kv = ConcurrentHashMap<String, KeyValues>()
    override fun keyValues(name: String): KeyValues =
        kv.getOrPut(name) { JsonKeyValues(File(File(dataDir, "kv"), "${name.replace(Regex("[^A-Za-z0-9_.-]"), "_")}.json")) }

    override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? {
        // Its size first, from the header: an image too big to hold in memory is not decoded at all.
        val pixels = runCatching {
            val iis = ImageIO.createImageInputStream(ByteArrayInputStream(raw))
            try {
                ImageIO.getImageReaders(iis).asSequence().firstOrNull()?.let { r ->
                    try { r.input = iis; r.getWidth(0).toLong() * r.getHeight(0) } finally { r.dispose() }
                }
            } finally { iis?.close() }
        }.getOrNull()
        if (pixels != null && pixels > MAX_COVER_PIXELS) return null
        val src = runCatching { ImageIO.read(ByteArrayInputStream(raw)) }.getOrNull() ?: return null
        val sq = com.xlollx.songport.sync.Covers.square(src.width, src.height, minSide, maxSide)
        val img = BufferedImage(sq.side, sq.side, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(src, 0, 0, sq.side, sq.side, sq.x, sq.y, sq.x + sq.size, sq.y + sq.size, null)
            dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull() ?: return null
        try {
            // Quality steps down until the bytes fit; a cover that never fits is not sent.
            for (q in floatArrayOf(0.85f, 0.70f, 0.55f, 0.40f)) {
                val out = ByteArrayOutputStream()
                ImageIO.createImageOutputStream(out).use { ios ->
                    writer.output = ios
                    val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = q }
                    writer.write(null, IIOImage(img, null, null), param)
                }
                if (out.size() <= maxBytes) return out.toByteArray()
            }
        } finally {
            writer.dispose()
        }
        return null
    }
}

/** The most pixels a cover sent to Trackhop may have (a 6000 × 6000 one fits): beyond, it is not decoded. */
internal const val MAX_COVER_PIXELS = 40_000_000L
