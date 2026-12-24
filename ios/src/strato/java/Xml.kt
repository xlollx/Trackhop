// XML as the server's pages and the engine read it: their own text files and the sheets of a listening history. No DTD, no
// outside entity, ever.
package org.xml.sax

interface Attributes { fun getValue(name: String): String? }
class SAXException(message: String) : Exception(message)
