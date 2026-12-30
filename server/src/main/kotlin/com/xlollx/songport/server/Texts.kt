package com.xlollx.songport.server

import com.xlollx.songport.model.RadioSource
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.RadioTitles
import com.xlollx.songport.sync.Timing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asContextElement
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/**
 * The app's texts for the pages and messages that have no [ServerEnv] at hand (the Lidarr send's result
 * lines, the updater's answers): the language of the page being answered, else the one the server was
 * started with, and English underneath for whatever a translation (or a [Strings] made without texts,
 * as in the tests) lacks.
 */
internal object Texts {
    /** The server's own texts: set when a [ServerEnv] is made (one language for the whole server). */
    @Volatile
    var source: Strings = Strings(emptyMap())

    /**
     * The language of the page this thread answers, or of the work a page began ([going]). Null everywhere else: an
     * answer of the API, the command line, the log. There [tx] and [th] read in English, as before the pages spoke
     * other languages, and the engine's texts in the language the server was started with.
     */
    val speaking = ThreadLocal<Strings?>()

    fun t(name: String, vararg args: Any): String = with(speaking.get() ?: source) { (if (has(name)) this else Strings.english).text(name, *args) }

    /** The plural form of [name] for [count]; [args] are the format's arguments (the count itself is not added). */
    fun plural(name: String, count: Int, vararg args: Any): String =
        with(speaking.get() ?: source) { (if (hasPlural(name)) this else Strings.english).plural(name, count, *args) }

    /** The texts a page's own sentences come from. */
    fun page(name: String, plural: Boolean = false): Strings = speaking.get()?.takeIf { if (plural) it.hasPlural(name) else it.has(name) } ?: Strings.english

    /**
     * In the iPhone app ([Auth.appRedirect]) a sentence that speaks of the computer or the server has one of its own in its place,
     * by the name "ios_…" (server/src/phone, packed with that app alone); in the edition for Apple's shop "ios_store_…". Elsewhere the name as it is.
     */
    fun own(name: String): String = if (Auth.appRedirect == null) name else
        "ios_store_$name".takeIf { ServerPlugins.storeRules && Strings.english.has(it) } ?: "ios_$name".takeIf { Strings.english.has(it) } ?: name

    /** What a coroutine carries so that it speaks [texts] (this thread's, if not said) on whatever thread it goes on. */
    fun going(texts: Strings? = speaking.get()): CoroutineContext = speaking.asContextElement(texts)
}

/** The page's sentence [name] in the page's language, as plain text: escape it ([Html.h]) where it goes into a page. */
internal fun tx(name: String, vararg args: Any?): String = Texts.own(name).let { n -> Texts.page(n).text(n, *said(args)) }

/**
 * The same as [tx], ready for a page: the sentence is escaped here but for the bare tags it is written with (b, code…);
 * its arguments are pieces of the page already ([Html.h] on whatever came from outside).
 */
internal fun th(name: String, vararg args: Any?): String = Texts.own(name).let { n -> Texts.page(n).text(n, *said(args), as_ = ::markup) }

/** [tx] with the plural form for [count]; [args] as they are ([count] is not added). */
internal fun tp(name: String, count: Int, vararg args: Any?): String = Texts.page(name, true).plural(name, count, *said(args))

/** [th] with the plural form for [count]. */
internal fun thp(name: String, count: Int, vararg args: Any?): String = Texts.page(name, true).plural(name, count, *said(args), as_ = ::markup)

private fun said(args: Array<out Any?>): Array<Any> = Array(args.size) { args[it] ?: "null" }

private val BARE_TAG = Regex("&lt;(/?(?:b|strong|em|i|code|small|u|kbd|s)|/a)&gt;")

/** Our own sentence, as a page takes it. The apostrophe stays: a sentence goes between tags or inside double quotes. */
private fun markup(s: String): String =
    if (s.none { it == '&' || it == '<' || it == '>' || it == '"' }) s
    else s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace(BARE_TAG, "<$1>")

/** [Timing.stepName] in the page's language; in English word for word the same. */
internal fun stepSaid(minutes: Int): String = when {
    Language.tag == "en" -> Timing.stepName(minutes)
    minutes <= 0 -> tx("schedule_manual")
    minutes == 60 -> tx("schedule_hourly")
    minutes < 1440 -> tx("timing_every_hours", minutes / 60)
    minutes == 1440 -> tx("schedule_daily")
    minutes < 10080 -> tx("timing_every_days", minutes / 1440)
    else -> tx("schedule_weekly")
}

/** A word of the shared code ([english], the same on the API and in the log), said by the app's [key] in the other languages. */
internal fun said(english: String, key: String): String = if (Language.tag == "en" || !Strings.english.has(key)) english else tx(key)

/** Where a run stands, in the app's words with its numbers; null in English, where the page writes the step's own name. */
internal fun progressSaid(p: com.xlollx.songport.model.Progress): String? = if (Language.tag == "en") null else when (p.step) {
    com.xlollx.songport.model.Progress.Step.FETCH_SOURCE -> tx("progress_fetch_source")
    com.xlollx.songport.model.Progress.Step.CREATE_TARGET -> tx("progress_create_target")
    com.xlollx.songport.model.Progress.Step.FETCH_TARGET -> tx("progress_fetch_target")
    com.xlollx.songport.model.Progress.Step.MATCHING -> tx("progress_matching", p.done, p.total)
    com.xlollx.songport.model.Progress.Step.WAITING -> tx("progress_waiting", (p.total - p.done).coerceAtLeast(0))
    com.xlollx.songport.model.Progress.Step.NETWORK_RETRY -> null
    com.xlollx.songport.model.Progress.Step.ADDING -> tx("progress_adding", p.total)
    com.xlollx.songport.model.Progress.Step.REMOVING -> tx("progress_removing", p.total)
    com.xlollx.songport.model.Progress.Step.BACKUP -> tx("tools_progress_backup", p.done, p.total)
    com.xlollx.songport.model.Progress.Step.DEDUPE -> tx("tools_progress_dedupe", p.done, p.total)
    com.xlollx.songport.model.Progress.Step.ORDERING -> tx("unplayable_step_move")
    com.xlollx.songport.model.Progress.Step.HELD -> tx("unplayable_step_held")
}

/** A colour's name, by its key ("red"). */
internal fun colourSaid(key: String): String = if (Language.tag == "en" || !Strings.english.has("color_$key")) key else tx("color_$key")

/** When a sync runs ([Timing.describe], [RadioTitles.describe]) in the page's language; in English word for word the same. */
internal fun timingSaid(job: SyncJob): String {
    val days = job.days.map { DayOfWeek.of(it.coerceIn(1, 7)) }
    return when {
        Language.tag == "en" -> Timing.describe(job)
        days.size == 1 -> tx("timing_weekly_on", days[0].getDisplayName(TextStyle.FULL, Language.locale), job.at ?: "09:00")
        days.isNotEmpty() -> tx("timing_at", days.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Language.locale) }, job.at ?: "09:00")
        Timing.timed(job) && job.at != null -> tx("timing_at", stepSaid(Timing.interval(job)), job.at)
        else -> stepSaid(Timing.interval(job))
    }
}

internal fun timingSaid(radio: RadioSource): String {
    if (Language.tag == "en") return RadioTitles.describe(radio)
    val days = radio.days.sorted()
    val said = when (days) {
        listOf(1, 2, 3, 4, 5, 6, 7) -> tx("radio_every_day")
        listOf(1, 2, 3, 4, 5) -> tx("radio_weekdays")
        listOf(6, 7) -> tx("radio_weekends")
        emptyList<Int>() -> tx("web_no_day")
        else -> days.joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Language.locale) }
    }
    fun at(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
    return if (radio.startMinute == radio.endMinute) tx("radio_all_day", said) else "$said ${at(radio.startMinute)}–${at(radio.endMinute)}"
}

/** kotlinx's own, with the page's language going along to whatever thread the work moves to. */
internal fun <T> runBlocking(block: suspend CoroutineScope.() -> T): T = kotlinx.coroutines.runBlocking(Texts.going(), block)

/**
 * The language of the pages: the person's choice in Settings; else the one the server was told to speak
 * (SONGPORT_LOCALE; on Desktop, the computer's); else the first of the browser's languages (Accept-Language) that
 * Trackhop has; else English.
 */
internal object Language {
    /** The app's languages, in its order (AppLocale.CHOICES). */
    val ALL = listOf("en", "it", "fr", "de", "es", "pt-BR", "pl", "ru", "tr", "zh", "ja", "ko")
    internal val loaded = ConcurrentHashMap<String, Strings>()

    /** One of [ALL], read once. */
    fun strings(tag: String): Strings = if (tag == "en") Strings.english else loaded.getOrPut(tag) { Strings.load(tag) }

    /** The one of [ALL] that [tag] means: "it-IT" is "it", "pt-PT" "pt-BR", "zh-Hant-TW" "zh"; null when Trackhop has no such language. */
    fun of(tag: String?): String? {
        val language = tag?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotEmpty() } ?: return null
        return ALL.firstOrNull { it.substringBefore('-') == language }
    }

    /** The first language of an Accept-Language header that Trackhop has, by its weights. */
    fun asked(header: String?): String? = header?.take(500)?.split(',')?.mapNotNull { part ->
        val weight = if (';' !in part) 1.0 else part.substringAfter(';').substringAfter("q=", "1").trim().toDoubleOrNull() ?: 0.0
        of(part.substringBefore(';'))?.takeIf { weight > 0 }?.let { it to weight }
    }?.maxByOrNull { it.second }?.first

    fun chosen(env: ServerEnv): String? = env.keyValues("ui")["language"]?.takeIf { it in ALL }

    /** Keeps the choice; "" (or anything else) goes back to following the browser. */
    fun choose(env: ServerEnv, tag: String) { env.keyValues("ui")["language"] = tag.takeIf { it in ALL }.orEmpty() }

    /** The texts of a page of [env]'s person for a browser that sent [header]. */
    fun page(env: ServerEnv, header: String?): Strings = chosen(env)?.let(::strings) ?: visitor(env, header)

    /** The same for someone not known yet (the sign-in page of a shared server): nobody's choice. */
    fun visitor(env: ServerEnv, header: String?): Strings =
        env.told?.takeIf { of(it.locale.language) != null } ?: asked(header)?.takeIf { it != "en" }?.let(::strings) ?: env.start

    /** What the work nobody asked for from a page speaks (a scheduled sync, a notice): the choice, else null, as [Texts.speaking] has it. */
    fun unasked(env: ServerEnv): Strings? = chosen(env)?.let(::strings) ?: env.told

    /** The page's `lang`. */
    val tag: String get() = Texts.speaking.get()?.let { of(it.locale.language) } ?: "en"

    /** The locale a date or a number of a page is written in. */
    val locale: Locale get() = Texts.speaking.get()?.locale ?: Locale.ENGLISH

    /** A language's name in itself, as the app's list has it. */
    fun name(tag: String): String = Locale.forLanguageTag(tag).let { l -> l.getDisplayLanguage(l).replaceFirstChar { it.titlecase(l) } }
}
