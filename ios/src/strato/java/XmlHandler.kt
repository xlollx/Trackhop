package org.xml.sax.helpers

open class DefaultHandler {
    open fun startElement(uri: String?, local: String?, q: String, a: org.xml.sax.Attributes?) {}
    open fun endElement(uri: String?, local: String?, q: String) {}
    open fun characters(ch: CharArray, start: Int, length: Int) {}
}
