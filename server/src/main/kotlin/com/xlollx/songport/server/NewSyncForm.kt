package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * What was typed in the form of a new sync, classic or multi, on its way from one kind to the other
 * (2.6.0). The switch at the top of both is a button of the form: it opens the other kind's page with
 * every field, by its own name, so nothing is kept on the server and Back works as ever. [arrived]
 * gives the two playlists of one kind their places in the other; the fields the other has no place for
 * travel along, hidden, and are there again on the way back.
 *
 * Classic: src, srcPlaylist, dst, dstPlaylist and its options. Copy from one: src, srcPlaylist, then
 * each ticked service as "target" with its "pl.<service>" and "way.<service>". Keep them equal
 * (kind=equal): ticked services alone. The first ticked is the classic one's destination, so the
 * pages show the ticked ones first.
 */
internal class NewSyncForm(val fields: List<Pair<String, String>>) {
    enum class Kind { CLASSIC, ONE, EQUAL }

    operator fun get(name: String): String = fields.firstOrNull { it.first == name }?.second.orEmpty()
    val targets: List<String> get() = fields.filter { it.first == "target" && it.second.isNotEmpty() }.map { it.second }.distinct()
    val map: Map<String, String> get() = fields.reversed().toMap()

    /** Which kind the switch was pressed on; null for a page opened any other way. */
    val from: Kind? get() = when (this[FROM].substringBefore(':').substringBefore('-')) { "classic" -> Kind.CLASSIC; "one" -> Kind.ONE; "equal" -> Kind.EQUAL; else -> null }

    /** Which multi sync the page is to show: the one its own switch says ("one-equal"), else the one these fields are of. */
    val multi: Kind get() = when (this[FROM].substringAfter('-', "")) { "equal" -> Kind.EQUAL; "one" -> Kind.ONE; else -> if (this["kind"] == "equal") Kind.EQUAL else Kind.ONE }

    /** The ends that only show the first service of their list, chosen by nobody: "src", "dst". The classic form's first step says it with its switch ("classic:src,dst"). */
    private val open: Set<String> get() = (if (from == Kind.CLASSIC) this[FROM].substringAfter(':', "") else this[OPEN]).split(',').filter { it.isNotEmpty() }.toSet()

    private fun with(vararg set: Pair<String, String?>, targets: List<String> = this.targets, ways: Boolean = true): NewSyncForm {
        val names = set.map { it.first }.toSet() + "target" + FROM
        return NewSyncForm(
            fields.filter { it.first !in names && (ways || !it.first.startsWith("way.")) } +
                set.mapNotNull { (k, v) -> v?.takeIf { it.isNotEmpty() }?.let { k to it } } + targets.map { "target" to it },
        )
    }

    /** The start and the first that receives, as the page of [kind] had them, and the other ticked ones. A start nobody can write to stays the start among equals too: it is not one of them. */
    private fun ends(kind: Kind, writable: Set<String>): Triple<String, String, List<String>> {
        val start = this["src"].takeIf { "src" !in open }.orEmpty()
        val t = targets
        if (kind != Kind.EQUAL || (start.isNotEmpty() && start !in writable)) return Triple(start, t.firstOrNull().orEmpty(), t.drop(1))
        val first = t.firstOrNull { this["pl.$it"].isNotEmpty() } ?: t.firstOrNull().orEmpty()
        return Triple(first, t.firstOrNull { it != first }.orEmpty(), (t - first).drop(1))
    }

    /** These fields as the page of [to] shows them; the same when they did not come from a switch. [writable]: the services a multi sync can write to. */
    fun arrived(to: Kind, writable: Set<String>): NewSyncForm {
        val was = from ?: return this
        if (was == to) return with()
        val ticked = targets.joinToString(",")
        if (was == Kind.CLASSIC) {
            val src = this["src"].takeIf { "src" !in open }.orEmpty()
            val dst = this["dst"].takeIf { "dst" !in open && it in writable }.orEmpty()
            // The multi sync as it was left, its two first ones replaced by what the classic form has now.
            val (_, old, rest) = ends(if (this["kind"] == "equal") Kind.EQUAL else Kind.ONE, writable)
            // A destination with no place there (File) replaces none, and comes back unless other ones are ticked meanwhile.
            val receive = if (dst.isNotEmpty()) listOf(dst) + (rest - dst) else listOf(old).filter { it.isNotEmpty() } + rest
            val equals = if (to == Kind.EQUAL && src in writable) listOf(src) + (receive - src) else receive
            return with(
                "kind" to if (to == Kind.EQUAL) "equal" else null, OPEN to open.joinToString(","), "linkOf" to src.takeIf { this["srcLink"].isNotEmpty() }, "held" to if (dst.isEmpty()) "=" + equals.joinToString(",") else null,
                *(if (dst.isEmpty()) emptyArray() else arrayOf("pl.$dst" to this["dstPlaylist"])),
                *(if (to == Kind.EQUAL && src in writable) arrayOf("pl.$src" to this["srcPlaylist"]) else emptyArray()),
                targets = equals,
            )
        }
        val (src, dst, rest) = ends(was, writable)
        val srcPlaylist = if (was == Kind.EQUAL && src in writable) this["pl.$src"].ifEmpty { this["srcPlaylist"].takeIf { this["src"] == src } } else this["srcPlaylist"]
        val chosen = setOfNotNull("src".takeIf { src.isNotEmpty() })
        return when (to) {
            Kind.CLASSIC -> {
                val back = dst.isEmpty() || this["held"] == "=$ticked"
                val open = open - chosen - setOfNotNull("dst".takeIf { !back })
                with(
                    "src" to src.ifEmpty { this["src"] }, "srcPlaylist" to srcPlaylist, OPEN to open.joinToString(","), "kind" to if (was == Kind.EQUAL) "equal" else null,
                    // The link pasted belongs to the source it was pasted for.
                    "srcLink" to this["srcLink"].takeIf { src.isEmpty() || this["linkOf"].let { l -> l.isEmpty() || l == src } },
                    "dst" to if (back) this["dst"] else dst, "dstPlaylist" to if (back) this["dstPlaylist"] else this["pl.$dst"],
                )
            }
            Kind.ONE -> with("src" to src.ifEmpty { this["src"] }, "srcPlaylist" to srcPlaylist, OPEN to (open - chosen).joinToString(","), "kind" to null, targets = (listOf(dst) + rest).filter { it.isNotEmpty() }, ways = false)
            Kind.EQUAL -> if (src !in writable) with("kind" to "equal", ways = false)
                else with("kind" to "equal", "pl.$src" to srcPlaylist, targets = listOf(src) + (targets - src), ways = false)
        }
    }

    /** Whether the start (the destination) was chosen, not only shown. */
    fun chosen(end: String) = this[end].isNotEmpty() && end !in open

    /** The fields a form does not have itself, as hidden ones. */
    fun hidden(own: (String) -> Boolean): String = fields.filter { it.first != FROM && it.first !in NOTICES && !own(it.first) && it.second.isNotEmpty() }
        .joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }

    /** The same fields in an address, but those [without]. */
    fun query(vararg without: String): String = fields.filter { it.first !in without && it.first != FROM && it.first !in NOTICES && it.second.isNotEmpty() }
        .joinToString("&") { (k, v) -> q(k) + "=" + q(v) }

    companion object {
        const val FROM = "from"
        const val OPEN = "open"
        private val NOTICES = setOf("err", "ok")
        private fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** The fields a classic form does not have, kept in it for the multi sync's. */
        fun ofMulti(name: String) = name == "target" || name == "kind" || name == "held" || name == "linkOf" || isService(name)

        /** A service's own fields in a multi sync's form: its playlist and its way. */
        fun isService(name: String) = name.startsWith("pl.") || name.startsWith("way.")

        /** Enter in a field presses a form's first button: this one, not the switch above the fields. Placed first in the form. */
        const val ENTER = """<button class="sr" tabindex="-1" aria-hidden="true">OK</button>"""
    }
}
