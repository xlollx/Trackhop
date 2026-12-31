package javax.xml.parsers

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Text
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** One pass over the text, telling what it meets. */
private object Reading {
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|\\w+);")
    private val PAIR = Regex("([^\\s=]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private fun plain(s: String) = if ('&' !in s) s else ENTITY.replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "lt" -> "<"; "gt" -> ">"; "amp" -> "&"; "quot" -> "\""; "apos" -> "'"
            else -> if (e[0] != '#') throw SAXException("entity &$e;") else java.lang.Character.toChars(if (e[1] == 'x') e.drop(2).toInt(16) else e.drop(1).toInt()).concatToString()
        }
    }
    fun over(xml: String, open: (String, Map<String, String>) -> Unit, close: (String) -> Unit, text: (String) -> Unit) {
        val inside = ArrayList<String>(); var at = 0
        fun until(end: String, from: Int): Int = xml.indexOf(end, from).also { if (it < 0) throw SAXException("not closed: $end") }
        while (at < xml.length) {
            val lt = xml.indexOf('<', at)
            val upTo = if (lt < 0) xml.length else lt
            if (upTo > at && inside.isNotEmpty()) text(plain(xml.substring(at, upTo).replace("\r\n", "\n")))
            if (lt < 0) break
            at = when {
                xml.startsWith("<!--", lt) -> until("-->", lt) + 3
                xml.startsWith("<![CDATA[", lt) -> until("]]>", lt).also { text(xml.substring(lt + 9, it)) } + 3
                xml.startsWith("<?", lt) -> until("?>", lt) + 2
                xml.startsWith("<!", lt) -> throw SAXException("DOCTYPE is not allowed")
                xml.startsWith("</", lt) -> until(">", lt).also { e ->
                    val name = xml.substring(lt + 2, e).trim()
                    if (inside.removeLastOrNull() != name) throw SAXException("</$name> closes nothing")
                    close(name)
                } + 1
                else -> {
                    // A ">" may stand inside a value: the tag ends at the first one outside quotes.
                    var e = lt + 1; var quote = 0.toChar()
                    while (e < xml.length && (quote != 0.toChar() || xml[e] != '>')) { val c = xml[e]; if (quote == 0.toChar()) { if (c == '"' || c == '\'') quote = c } else if (c == quote) quote = 0.toChar(); e++ }
                    if (e >= xml.length) throw SAXException("a tag is not closed")
                    val body = xml.substring(lt + 1, e).removeSuffix("/"); val name = body.takeWhile { !it.isWhitespace() }
                    val pairs = HashMap<String, String>(); for (m in PAIR.findAll(body, name.length)) pairs[m.groupValues[1]] = plain(m.groupValues[2] + m.groupValues[3])
                    open(name, pairs)
                    if (xml[e - 1] == '/') close(name) else inside += name
                    e + 1
                }
            }
        }
        if (inside.isNotEmpty()) throw SAXException("<${inside.last()}> is not closed")
    }
}

class SAXParserFactory private constructor() {
    fun setFeature(name: String, on: Boolean) = Unit // Nothing of what these switch off is here.
    fun newSAXParser() = SAXParser()
    companion object { fun newInstance() = SAXParserFactory() }
}
class SAXParser internal constructor() {
    fun parse(input: java.io.InputStream, h: DefaultHandler) = Reading.over(
        input.readBytes().decodeToString().removePrefix("\uFEFF"),
        { n, a -> h.startElement(null, null, n, object : org.xml.sax.Attributes { override fun getValue(name: String) = a[name] }) },
        { h.endElement(null, null, it) }, { h.characters(it.toCharArray(), 0, it.length) },
    )
}

class DocumentBuilderFactory private constructor() {
    var isExpandEntityReferences: Boolean = false
    fun setFeature(name: String, on: Boolean) = Unit
    fun newDocumentBuilder() = DocumentBuilder()
    companion object { fun newInstance() = DocumentBuilderFactory() }
}
class DocumentBuilder internal constructor() {
    fun parse(input: java.io.InputStream): Document {
        val open = ArrayList<Element>(); var first: Element? = null
        Reading.over(input.readBytes().decodeToString().removePrefix("\uFEFF"),
            { n, a -> val e = Element(n, a); open.lastOrNull()?.inside?.add(e) ?: run { first = first ?: e }; open += e },
            { open.removeLast() }, { open.last().inside += Text(it) })
        return Document(first ?: throw SAXException("nothing in it"))
    }
}
