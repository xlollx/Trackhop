package org.w3c.dom

abstract class Node { abstract val textContent: String }
class Text internal constructor(override val textContent: String) : Node()
class Element internal constructor(val tagName: String, private val attributes: Map<String, String>) : Node() {
    internal val inside = ArrayList<Node>()
    val childNodes: NodeList get() = NodeList(inside)
    override val textContent: String get() = inside.joinToString("") { it.textContent }
    fun getAttribute(name: String): String = attributes[name].orEmpty()
    fun getElementsByTagName(tag: String): NodeList = NodeList(ArrayList<Node>().also { under(tag, it) })
    private fun under(tag: String, into: MutableList<Node>) { for (n in inside) if (n is Element) { if (n.tagName == tag) into += n; n.under(tag, into) } }
}
class NodeList internal constructor(private val all: List<Node>) { val length: Int get() = all.size; fun item(i: Int): Node = all[i] }
class Document internal constructor(val documentElement: Element)
