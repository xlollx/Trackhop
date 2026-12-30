package com.xlollx.songport.server

import org.w3c.dom.Element
import java.io.InputStream
import java.util.IllegalFormatException
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The app's texts, read from its own `res/values…/strings.xml` (copied into the server's resources
 * at build time): strings, string arrays and plurals, in the language asked for, with English
 * underneath for whatever a translation lacks. Formats are Android's (`%1$s`, `%d`), which are
 * Java's too.
 */
class Strings(
    private val strings: Map<String, String>,
    private val arrays: Map<String, List<String>> = emptyMap(),
    private val plurals: Map<String, Map<String, String>> = emptyMap(),
    val locale: Locale = Locale.ENGLISH,
) {
    /** The text named [name], formatted with [args]; the name itself when there is no such text. */
    fun text(name: String, vararg args: Any): String = text(name, *args, as_ = { it })

    /** The same, with the sentence itself passed through [as_] before its arguments go in ([th]). */
    fun text(name: String, vararg args: Any, as_: (String) -> String): String {
        val raw = strings[name] ?: return name
        return format(as_(raw), args)
    }

    fun has(name: String) = name in strings
    internal val names: Set<String> get() = strings.keys + plurals.keys

    /** The same texts with [change] made to each: a language of the tests' own ([PagesLanguageTest]). */
    internal fun changed(locale: Locale, change: (String) -> String) = Strings(
        strings.mapValues { change(it.value) }, arrays.mapValues { (_, l) -> l.map(change) },
        plurals.mapValues { (_, f) -> f.mapValues { change(it.value) } }, locale,
    )

    fun hasPlural(name: String) = name in plurals

    /** Every form of a plural, by CLDR's names, for a script that picks among them itself. */
    internal fun forms(name: String): Map<String, String> = plurals[name].orEmpty()

    fun array(name: String): List<String> = arrays[name].orEmpty()

    /** The plural form of [name] for [count], by the language's own rule, as Android picks it. */
    fun plural(name: String, count: Int, vararg args: Any): String = plural(name, count, *args, as_ = { it })

    fun plural(name: String, count: Int, vararg args: Any, as_: (String) -> String): String {
        val forms = plurals[name] ?: return name
        val raw = forms[quantity(count)] ?: forms["other"] ?: forms.values.firstOrNull() ?: return name
        return format(as_(raw), args)
    }

    /** CLDR's name for the form a whole number takes in this language. */
    private fun quantity(count: Int): String {
        val n = kotlin.math.abs(count)
        val few = n % 10 in 2..4 && n % 100 !in 12..14
        return when (locale.language) {
            "ru" -> if (n % 10 == 1 && n % 100 != 11) "one" else if (few) "few" else "many"
            "pl" -> if (n == 1) "one" else if (few) "few" else "many"
            "fr", "pt" -> if (n < 2) "one" else "other"
            else -> if (n == 1) "one" else "other"
        }
    }

    private fun format(raw: String, args: Array<out Any>): String =
        if (args.isEmpty()) raw else try { String.format(locale, raw, *args) } catch (e: IllegalFormatException) { raw }

    companion object {
        /** The English texts (what a translation lacks, and what a server started without a language falls back to). */
        val english: Strings by lazy { load(null) }

        /** Where the copied resources are on the classpath. */
        private const val ROOT = "/res"
        /** The texts of the app's GitHub and F-Droid build that the server shows too: those whose names start with [OF_FULL]. */
        private const val FULL = "/full/res"
        private const val OF_FULL = "diy_"
        /** The texts of tools and link sources the app's store builds do not have, each in a file of its own. */
        private val OF_FULL_FILES = listOf("newpipe.xml", "links.xml")
        /** Where a connector's own module keeps its texts, the same way ([com.xlollx.songport.providers.ConnectorModule]). */
        private const val MODULES = "connector-texts"

        /**
         * The texts for [tag] ("it", "pt-BR", "zh-CN"...; blank = English), from the classpath. Region
         * folders are tried first ("values-pt-rBR"), then the language alone ("values-zh").
         */
        fun load(tag: String?): Strings {
            val base = folder("values") ?: return Strings(emptyMap())
            val locale = tag?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() }?.let { Locale.forLanguageTag(it) } ?: Locale.ENGLISH
            val overlay = folders(locale).firstNotNullOfOrNull { folder(it) }
            val modules = modules("values").let { en -> folders(locale).firstNotNullOfOrNull { f -> modules(f).takeIf { it.strings.isNotEmpty() } }?.let { Strings(en.strings + it.strings, plurals = en.plurals + it.plurals) } ?: en }
            val full = listOf(full("values")) + listOfNotNull(folders(locale).firstNotNullOfOrNull { f -> full(f).takeIf { it.strings.isNotEmpty() } })
            val strings = full.fold(modules.strings + base.strings) { all, s -> all + s.strings } + overlay?.strings.orEmpty()
            return Strings(strings, base.arrays + overlay?.arrays.orEmpty(), full.fold(modules.plurals + base.plurals) { all, s -> all + s.plurals } + overlay?.plurals.orEmpty(), locale)
        }

        private fun full(folder: String): Strings {
            val s = parse(Strings::class.java.getResourceAsStream("$FULL/$folder/strings.xml") ?: return Strings(emptyMap()))
            return Strings(s.strings.filterKeys { it.startsWith(OF_FULL) }, plurals = s.plurals.filterKeys { it.startsWith(OF_FULL) })
        }

        /** The texts of one language: the app's, and those of the tools and link sources its store builds do not have ([OF_FULL_FILES]). */
        private fun folder(name: String): Strings? {
            val main = parse(Strings::class.java.getResourceAsStream("$ROOT/$name/strings.xml") ?: return null)
            val more = OF_FULL_FILES.mapNotNull { f -> Strings::class.java.getResourceAsStream("$ROOT/$name/$f")?.let { parse(it) } }
            return Strings(more.fold(main.strings) { all, s -> all + s.strings }, main.arrays, main.plurals)
        }

        /** The texts of every connector module on the class path, from its [folder]. */
        private fun modules(folder: String): Strings =
            Strings::class.java.classLoader.getResources("$MODULES/$folder/strings.xml").toList()
                .fold(Strings(emptyMap())) { all, url -> parse(url.openStream()).let { Strings(all.strings + it.strings, plurals = all.plurals + it.plurals) } }

        /** Android's resource folder names for a locale, most specific first. */
        fun folders(locale: Locale): List<String> {
            val lang = locale.language.ifEmpty { return emptyList() }
            if (lang == "en") return emptyList()
            return listOfNotNull(locale.country.takeIf { it.isNotEmpty() }?.let { "values-$lang-r$it" }, "values-$lang")
        }

        /** One strings.xml. */
        fun parse(input: InputStream): Strings {
            val factory = DocumentBuilderFactory.newInstance().apply {
                // Our own files, but an XML parser is never left open to external entities.
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                isExpandEntityReferences = false
            }
            val doc = input.use { factory.newDocumentBuilder().parse(it) }
            val strings = HashMap<String, String>()
            val arrays = HashMap<String, List<String>>()
            val plurals = HashMap<String, Map<String, String>>()
            val children = doc.documentElement.childNodes
            for (i in 0 until children.length) {
                val e = children.item(i) as? Element ?: continue
                val name = e.getAttribute("name")
                if (name.isEmpty()) continue
                when (e.tagName) {
                    "string" -> strings[name] = unescape(e.textContent)
                    "string-array" -> arrays[name] = elements(e, "item").map { unescape(it.textContent) }
                    "plurals" -> plurals[name] = elements(e, "item").associate { it.getAttribute("quantity") to unescape(it.textContent) }
                }
            }
            return Strings(strings, arrays, plurals)
        }

        private fun elements(parent: Element, tag: String): List<Element> {
            val list = parent.getElementsByTagName(tag)
            return (0 until list.length).map { list.item(it) as Element }
        }

        /**
         * Android's rules for a resource string: text in double quotes is kept as it is, otherwise
         * runs of white space become one space; then the backslash escapes (\n, \t, \', \", \\, \@,
         * \?, \uXXXX).
         */
        fun unescape(raw: String): String {
            val out = StringBuilder()
            var quoted = false
            var space = false
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                when {
                    c == '\\' && i + 1 < raw.length -> {
                        val n = raw[i + 1]
                        i++
                        when (n) {
                            'n' -> out.append('\n')
                            't' -> out.append('\t')
                            'u' -> {
                                val hex = raw.substring(i + 1, minOf(i + 5, raw.length))
                                val code = hex.takeIf { it.length == 4 }?.toIntOrNull(16)
                                if (code != null) { out.append(code.toChar()); i += 4 } else out.append('u')
                            }
                            else -> out.append(n)
                        }
                        space = false
                    }
                    c == '"' -> quoted = !quoted
                    c.isWhitespace() && !quoted -> {
                        if (!space) out.append(' ')
                        space = true
                    }
                    else -> { out.append(c); space = false }
                }
                i++
            }
            return out.toString().trim()
        }
    }
}
