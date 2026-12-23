package com.xlollx.songport.ui

import android.content.Context
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A screen of the way to a key: the question, the ways on after a "No", someone else's key, or a step. */
internal enum class KeyStage { QUESTION, NO_PREMIUM, SHARED, STEP }

/** Where the person is: [step] counts from 1 on [KeyStage.STEP], 0 elsewhere. */
internal data class KeyPlace(val stage: KeyStage, val step: Int = 0) {
    /** As kept in the saved instance state and in [KeyProgress]. */
    val key: String get() = if (stage == KeyStage.STEP) "step:$step" else stage.name.lowercase()

    companion object {
        /** Null for anything that names no screen; a step past the last (an older or newer version's) is the last. */
        fun of(key: String?): KeyPlace? {
            if (key == null) return null
            if (key.startsWith("step:")) return key.removePrefix("step:").toIntOrNull()?.takeIf { it >= 1 }?.let { KeyPlace(KeyStage.STEP, it.coerceAtMost(KeySteps.COUNT)) }
            return KeyStage.entries.firstOrNull { it != KeyStage.STEP && it.name.lowercase() == key }?.let { KeyPlace(it) }
        }
    }
}

/** What is kept of a key begun and not saved yet: the screen, and what was typed. */
@Serializable
internal data class KeyProgress(
    val service: String,
    val place: String,
    val clientId: String = "",
    val secret: String = "",
    val at: Long = 0,
    /** Its card on the Syncs tab was closed: the steps are still there on the key page. */
    val hidden: Boolean = false,
)

/** The way to a key of one's own, one screen at a time: which services have it, and what comes before what. */
internal object KeySteps {
    /** Every service's way has five steps. */
    const val COUNT = 5
    /** Older than this, nobody is in the middle of it any more: from the start. */
    private const val KEPT_MS = 90L * 24 * 3600 * 1000

    private val SERVICES = setOf(SpotifyProvider.SERVICE, YouTubeProvider.SERVICE, TidalProvider.SERVICE)
    private val json = Json { ignoreUnknownKeys = true }

    /** The steps are for making a key; one already saved is changed on the plain page, with its fields. */
    fun apply(serviceId: String, ownKey: Boolean): Boolean = serviceId in SERVICES && !ownKey

    /** Spotify gives keys to Premium accounts alone, so that is asked before anything else. */
    fun first(serviceId: String): KeyPlace = if (serviceId == SpotifyProvider.SERVICE) KeyPlace(KeyStage.QUESTION) else KeyPlace(KeyStage.STEP, 1)

    /** One screen back; null leaves the page. */
    fun back(serviceId: String, place: KeyPlace): KeyPlace? = when {
        place == first(serviceId) -> null
        place.stage == KeyStage.SHARED -> KeyPlace(KeyStage.NO_PREMIUM)
        place.stage == KeyStage.STEP && place.step > 1 -> KeyPlace(KeyStage.STEP, place.step - 1)
        else -> first(serviceId)
    }

    fun next(place: KeyPlace): KeyPlace = place.copy(step = (place.step + 1).coerceAtMost(COUNT))

    /** Whether there is something to come back to: a step or someone else's key, not the question alone. */
    fun begun(p: KeyProgress): Boolean = KeyPlace.of(p.place)?.stage.let { it == KeyStage.STEP || it == KeyStage.SHARED }

    fun encode(p: KeyProgress): String = json.encodeToString(p)

    /** Null for anything unreadable, of a service without steps, of a screen that is not there, or too old. */
    fun decode(text: String?, now: Long): KeyProgress? {
        val p = text?.let { runCatching { json.decodeFromString<KeyProgress>(it) }.getOrNull() } ?: return null
        if (p.service !in SERVICES || now - p.at > KEPT_MS) return null
        val place = KeyPlace.of(p.place) ?: return null
        // The question is Spotify's alone.
        if (place.stage != KeyStage.STEP && p.service != SpotifyProvider.SERVICE) return null
        return p.copy(place = place.key)
    }

    /** The one the Syncs tab offers to continue: the last touched, of a service still without a key ([hasKey]) and not put away. */
    fun toContinue(all: Collection<KeyProgress>, hasKey: (String) -> Boolean): KeyProgress? =
        all.filter { begun(it) && !it.hidden && !hasKey(it.service) }.maxByOrNull { it.at }
}

/** What was put in the Client ID field: the id, or why it cannot be one. Refuses only what no service would take. */
internal object KeyId {
    private const val GOOGLE_SECRET = "GOCSPX-"
    private val SPOTIFY = Regex("(?<![0-9A-Za-z])[0-9a-fA-F]{32}(?![0-9A-Za-z])")
    private val GOOGLE = Regex("""(?<![\w.-])\d+(-\w+)?\.apps\.googleusercontent\.com(?![\w-])""")

    /**
     * The id in [text]: the text itself, or the only id a longer text holds (the address of the app's
     * page, the line it was copied with). Null when there is none, or more than one to choose from.
     */
    fun of(service: String, text: String): String? {
        val t = text.trim()
        val alone = t.isNotEmpty() && t.none { it.isWhitespace() } && "://" !in t
        val form = when (service) { SpotifyProvider.SERVICE -> SPOTIFY; YouTubeProvider.SERVICE -> GOOGLE; else -> null }
        // Google's form is not asked of an id by itself: the sign-in never did.
        if (alone && (if (service == SpotifyProvider.SERVICE) SPOTIFY.matches(t) else !isSecret(service, t))) return t
        // Spotify's secret has the form of its id: a line that names a secret is not trusted.
        if (service == SpotifyProvider.SERVICE && t.contains("secret", ignoreCase = true)) return null
        return form?.findAll(t)?.map { it.value }?.distinct()?.singleOrNull()
    }

    /** Google's secrets say what they are. */
    fun isSecret(service: String, text: String): Boolean = service == YouTubeProvider.SERVICE && GOOGLE_SECRET in text
}

/**
 * The keys begun and not saved, on this phone: a trip to the browser, Android closing the app and a
 * restart all come back to the same step with the same text. In the app's private storage, where
 * the saved keys are too, and gone once the key is saved or its service removed from Accounts.
 */
internal class KeyProgressStore private constructor(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("key_steps", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Map<String, KeyProgress>> = _state

    private fun read(): Map<String, KeyProgress> {
        val now = System.currentTimeMillis()
        return prefs.all.values.mapNotNull { KeySteps.decode(it as? String, now) }.associateBy { it.service }
    }

    operator fun get(service: String): KeyProgress? = _state.value[service]

    fun save(p: KeyProgress) {
        prefs.edit().putString(p.service, KeySteps.encode(p)).apply()
        _state.value += (p.service to p)
    }

    fun hide(service: String) { get(service)?.let { save(it.copy(hidden = true)) } }

    fun clear(service: String) {
        prefs.edit().remove(service).apply()
        _state.value -= service
    }

    /** What a new process finds. */
    internal fun reload() { _state.value = read() }

    companion object {
        @Volatile private var instance: KeyProgressStore? = null
        fun of(ctx: Context): KeyProgressStore = instance ?: synchronized(this) { instance ?: KeyProgressStore(ctx).also { instance = it } }
    }
}
