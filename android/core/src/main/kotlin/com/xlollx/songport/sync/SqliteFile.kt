package com.xlollx.songport.sync

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.BitSet

/**
 * A small SQLite database file in memory, with the one thing Trackhop does to another app's backup
 * ([NewPipeBackup]): add rows to its tables. Written after the published format
 * ("Database File Format" on the SQLite site), the same code on the phone and on the server, which has
 * no SQLite of its own.
 *
 * Only the tables that get rows are written: their b-trees and their indexes' are laid out again from
 * their own cells, copied as they are (long values keep their overflow pages), with the new ones in
 * their place; the root pages stay where the schema says. Every page of every other table, and the
 * schema, stay byte for byte. Anything of the format this does not handle is refused ([Unsupported])
 * before a byte changes. The tests check the result with SQLite itself.
 *
 * The file may be anybody's, and a server's process ends at the first lack of memory: whatever takes
 * memory by the size of the file asks first whether there is that much ([room]).
 */
internal class SqliteFile private constructor(private val pages: ArrayList<ByteArray>) {

    /** Not a database file, cut short, or damaged. */
    class Damaged(message: String) : Exception(message)
    /** A sound file with something this code does not write. */
    open class Unsupported(message: String) : Exception(message)
    class TooLarge : Unsupported("the file is too large")

    /** A table: its columns in order, the one that is the row's number (INTEGER PRIMARY KEY), if any. */
    class Table(val name: String, val root: Int, val columns: List<String>, val rowNumber: String?, val sql: String)
    private class Index(val root: Int, val columns: List<String>)
    private class Master(val type: String, val name: String, val table: String, val root: Int, val sql: String?)

    /** A cell as a leaf page holds it: [buf] from [from] to [to] (the page itself, not a copy). [overflow]: the first page of the rest of a long one, or 0; [length]: of its values, that rest too. */
    private class Cell(val buf: ByteArray, val from: Int, val to: Int, val row: Long, val overflow: Int, val length: Int = 0) {
        constructor(raw: ByteArray, row: Long, overflow: Int) : this(raw, 0, raw.size, row, overflow)
        val size get() = to - from
    }
    private class Tree(val cells: ArrayList<Cell>, val pages: List<Int>)

    private val header get() = pages[0]
    private val size = header.u16(16).let { if (it == 1) 65536 else it }
    private val autoVacuum = header.u32(52) != 0
    /** Pages the rewritten trees no longer use: taken first. */
    private val spare = ArrayDeque<Int>()

    /** PRAGMA user_version: the schema's version as the app counts it. */
    val userVersion: Int get() = header.u32(60)

    /** What the file takes in memory. */
    val bytes: Long get() = pages.size.toLong() * size

    private val master: List<Master> by lazy {
        tree(1, table = true).cells.also { l -> room(3 * l.sumOf { it.length.toLong() }) }.map { c ->
            val v = record(payload(c, table = true))
            Master(v[0] as? String ?: "", v[1] as? String ?: "", v[2] as? String ?: "", (v[3] as? Long ?: 0).toInt(), v[4] as? String)
        }
    }

    // ------------------------------------------------------------------ reading

    fun table(name: String): Table? {
        val m = master.firstOrNull { it.type == "table" && it.name.equals(name, ignoreCase = true) } ?: return null
        val sql = m.sql ?: throw Unsupported("no definition of $name")
        if (!sql.trimEnd().endsWith(")")) throw Unsupported("$name has table options")
        val defs = split(sql.substring(sql.indexOf('(') + 1, sql.lastIndexOf(')')))
        val columns = ArrayList<String>(); var number: String? = null
        for (d in defs) {
            if (CONSTRAINT.containsMatchIn(d)) continue
            val c = NAME.find(d)?.let { m2 -> m2.groupValues.drop(1).first { it.isNotEmpty() } } ?: throw Unsupported("a column of $name")
            columns += c
            if (Regex("""\bINTEGER\s+PRIMARY\s+KEY\b""", RegexOption.IGNORE_CASE).containsMatchIn(d)) number = c
        }
        return Table(m.name, m.root, columns, number, sql)
    }

    /** Gives [row] each row of [t], in the order of their numbers: the values (Long, Double, String, ByteArray or null) of [columns] alone, in that order. */
    fun each(t: Table, columns: List<String>, row: (List<Any?>) -> Unit) {
        val at = columns.map { if (it == t.rowNumber) -1 else t.columns.indexOf(it).also { i -> if (i < 0) throw Unsupported("no column $it in ${t.name}") } }
        val wanted = at.toSet()
        walk(t.root, table = true) { c ->
            val v = record(payload(c, table = true), wanted)
            row(at.map { if (it < 0) c.row else v.getOrNull(it) })
        }
    }

    // ------------------------------------------------------------------ writing

    /** The number the next row of [t] gets: past every number it ever had, as AUTOINCREMENT promises. */
    fun nextRow(t: Table): Long {
        var seq = 0L
        table("sqlite_sequence")?.let { s -> each(s, listOf("name", "seq")) { (name, n) -> if (name == t.name && n is Long) seq = n } }
        return maxOf(last(t), seq) + 1
    }

    private fun last(t: Table): Long { var n = 0L; walk(t.root, table = true) { n = it.row }; return n }

    /**
     * Adds [rows] to [t], numbered from [first] (past every row there), with their entries in each of
     * its indexes. A value left out of a row is NULL.
     */
    fun insert(t: Table, first: Long, rows: List<Map<String, Any?>>) {
        if (rows.isEmpty()) return
        val indexes = indexes(t)
        require(first > last(t)) { "a row's number is taken" }
        for (r in rows) require(r.keys.all { it in t.columns }) { "no such column in ${t.name}: ${r.keys - t.columns.toSet()}" }
        // One tree at a time: the cells of one are let go before the next one's are read.
        addRows(t, first, rows)
        for (ix in indexes) addEntries(ix, rows.mapIndexed { i, r -> ix.columns.map { if (it == t.rowNumber) first + i else r[it] } + (first + i) }.sortedWith(ORDER))
        if (Regex("""\bAUTOINCREMENT\b""", RegexOption.IGNORE_CASE).containsMatchIn(t.sql)) sequence(t.name, first + rows.size - 1)
    }

    private fun addRows(t: Table, first: Long, rows: List<Map<String, Any?>>) {
        val now = tree(t.root, table = true)
        spare += now.pages
        rows.forEachIndexed { i, r -> now.cells += cell(encode(t.columns.map { if (it == t.rowNumber) null else r[it] }), first + i) }
        write(t.root, now.cells, table = true)
    }

    /** [fresh], in order, among the entries of [ix]. */
    private fun addEntries(ix: Index, fresh: List<List<Any?>>) {
        val old = tree(ix.root, table = false)
        spare += old.pages
        val all = ArrayList<Cell>(old.cells.size + fresh.size); var k = 0
        for (c in old.cells) {
            val here = if (k < fresh.size) record(payload(c, table = false)) else null
            while (k < fresh.size && ORDER.compare(here!!, fresh[k]) >= 0) all += cell(encode(fresh[k++]), null)
            all += c
        }
        while (k < fresh.size) all += cell(encode(fresh[k++]), null)
        write(ix.root, all, table = false)
    }

    /** What sqlite_sequence says of [name]: the highest number ever given. */
    private fun sequence(name: String, last: Long) {
        val s = table("sqlite_sequence") ?: throw Damaged("no sqlite_sequence")
        val now = tree(s.root, table = true)
        val row = now.cells.firstOrNull { record(payload(it, table = true))[0] == name }
        val made = cell(encode(listOf(name, last)), row?.row ?: ((now.cells.lastOrNull()?.row ?: 0) + 1))
        spare += now.pages
        write(s.root, if (row == null) now.cells + made else now.cells.map { if (it === row) made else it }, table = true)
    }

    /** Writes the file as it is now to [out]. */
    fun writeTo(out: OutputStream) {
        // Pages left over go to the free list, each a page of it on its own.
        while (spare.isNotEmpty()) {
            val n = spare.removeFirst()
            val p = ByteArray(size); p.put32(0, header.u32(32)); pages[n - 1] = p
            header.put32(32, n); header.put32(36, header.u32(36) + 1)
            point(n, FREE, 0)
        }
        header.put32(28, pages.size)
        val change = header.u32(24) + 1
        header.put32(24, change); header.put32(92, change)
        for (p in pages) out.write(p)
    }

    // ------------------------------------------------------------------ the schema

    private fun indexes(t: Table): List<Index> {
        if (master.any { it.type == "trigger" && it.table.equals(t.name, ignoreCase = true) }) throw Unsupported("${t.name} has a trigger")
        return master.filter { it.type == "index" && it.table.equals(t.name, ignoreCase = true) }.map { m ->
            val list = if (m.sql != null) Regex("""^\s*CREATE\s+(?:UNIQUE\s+)?INDEX\s+.*?\sON\s+[^(]+\(([^()]*)\)\s*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(m.sql)?.groupValues?.get(1)
                // The table's own PRIMARY KEY (a, b): the only one SQLite makes by itself that is known here.
                else if (m.name.endsWith("_1") && !Regex("""\bUNIQUE\b""", RegexOption.IGNORE_CASE).containsMatchIn(t.sql)) Regex("""\bPRIMARY\s+KEY\s*\(([^()]*)\)""", RegexOption.IGNORE_CASE).find(t.sql)?.groupValues?.get(1)
                else null
            val columns = list?.split(',')?.map { c -> NAME_ONLY.matchEntire(c.trim())?.let { g -> g.groupValues.drop(1).first { it.isNotEmpty() } } }
            if (columns == null || columns.any { it == null || it !in t.columns }) throw Unsupported("the index ${m.name}")
            Index(m.root, columns.filterNotNull())
        }
    }

    private fun split(defs: String): List<String> {
        val out = ArrayList<String>(); var depth = 0; var from = 0
        defs.forEachIndexed { i, c ->
            when (c) { '(' -> depth++; ')' -> depth--; ',' -> if (depth == 0) { out += defs.substring(from, i).trim(); from = i + 1 } }
        }
        return (out + defs.substring(from).trim()).filter { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------ b-trees, read

    private fun page(n: Int): ByteArray = pages.getOrNull(n - 1) ?: throw Damaged("page $n is not there")

    /**
     * Goes through the tree at [root] in its order: [visit] gets each page's number, [cell] each cell.
     * No two cells share a byte in a sound file: more in them than the file holds is a small file made
     * to read as a huge one (thousands of cells at one place).
     */
    private fun walk(root: Int, table: Boolean, visit: (Int) -> Unit = {}, cell: (Cell) -> Unit) {
        val seen = BitSet(); var all = 0L
        fun go(n: Int, depth: Int) {
            val p = page(n); val h = if (n == 1) 100 else 0
            if (depth > 30 || seen.get(n)) throw Damaged("a tree goes in circles")
            seen.set(n); visit(n)
            val type = p[h].toInt()
            val leaf = type == (if (table) 0x0D else 0x0A)
            if (!leaf && type != (if (table) 0x05 else 0x02)) throw Damaged("page $n is of another kind")
            val count = p.u16(h + 3); val pointers = h + if (leaf) 8 else 12
            if (pointers + 2 * count > size) throw Damaged("page $n")
            for (i in 0 until count) {
                var at = p.u16(pointers + 2 * i)
                if (!leaf) { go(p.u32(at), depth + 1); at += 4; if (table) continue }
                val c = read(p, at, table)
                all += c.length
                if (all > bytes) throw Damaged("cells over each other")
                cell(c)
            }
            if (!leaf) go(p.u32(h + 8), depth + 1)
        }
        try { go(root, 0) } catch (e: IndexOutOfBoundsException) { throw Damaged("a page is cut") }
    }

    /** The whole tree at [root], to be laid out again: refused when there is no room for its cells and for its new pages. */
    private fun tree(root: Int, table: Boolean): Tree {
        var count = 0L; var used = 0L
        walk(root, table, { used++ }) { count++ }
        room(count * CELL + used * (size + 64L))
        val cells = ArrayList<Cell>(count.toInt()); val pages = ArrayList<Int>(used.toInt())
        walk(root, table, { if (it != root) pages += it }) { cells += it }
        return Tree(cells, pages)
    }

    private fun read(p: ByteArray, at: Int, table: Boolean): Cell {
        val (length, a) = varint(p, at)
        val (row, b) = if (table) varint(p, a) else 0L to a
        if (length < 0 || length > MAX) throw Damaged("a value's length")
        val local = local(length.toInt(), table)
        val end = b + local + if (local < length) 4 else 0
        if (end > p.size) throw Damaged("a cell runs over its page")
        return Cell(p, at, end, row, if (local < length) p.u32(b + local) else 0, length.toInt())
    }

    /** How many of a cell's [length] bytes stay on its page. */
    private fun local(length: Int, table: Boolean): Int {
        val most = if (table) size - 35 else (size - 12) * 64 / 255 - 23
        if (length <= most) return length
        val least = (size - 12) * 32 / 255 - 23
        val k = least + (length - least) % (size - 4)
        return if (k <= most) k else least
    }

    private fun payload(c: Cell, table: Boolean): ByteArray {
        val (length, a) = varint(c.buf, c.from)
        val from = if (table) varint(c.buf, a).second else a
        if (length > size) room(2 * length)
        val out = ByteArrayOutputStream(length.toInt())
        out.write(c.buf, from, c.to - from - if (c.overflow != 0) 4 else 0)
        var next = c.overflow
        while (out.size() < length) {
            val p = page(next)
            out.write(p, 4, minOf(size - 4, length.toInt() - out.size()))
            next = p.u32(0)
        }
        return out.toByteArray()
    }

    /** The values of a row or of an index's entry; with [only], those at these places and null for the others. */
    private fun record(b: ByteArray, only: Set<Int>? = null): List<Any?> = try {
        var (end, at) = varint(b, 0)
        var data = end.toInt()
        val out = ArrayList<Any?>()
        while (at < end) {
            val (type, next) = varint(b, at); at = next
            fun int(n: Int): Long { var v = b[data].toLong(); for (i in 1 until n) v = (v shl 8) or (b[data + i].toLong() and 0xFF); data += n; return v }
            out += when (type.toInt()) {
                0 -> null
                1, 2, 3, 4 -> int(type.toInt())
                5 -> int(6)
                6 -> int(8)
                7 -> Double.fromBits(int(8))
                8 -> 0L
                9 -> 1L
                10, 11 -> throw Damaged("a value's kind")
                else -> {
                    if (type < 12 || (type - 12) / 2 > b.size - data) throw Damaged("a value's length")
                    val n = ((type - 12) / 2).toInt(); val from = data; data += n
                    if (only != null && out.size !in only) null
                    else if (type % 2 == 1L) String(b, from, n, Charsets.UTF_8) else b.copyOfRange(from, from + n)
                }
            }
        }
        out
    } catch (e: IndexOutOfBoundsException) { throw Damaged("a row is cut") }

    // ------------------------------------------------------------------ b-trees, written

    private fun encode(values: List<Any?>): ByteArray {
        val types = ByteArrayOutputStream(); val data = ByteArrayOutputStream()
        for (v in values) when (v) {
            null -> types.varint(0)
            is Boolean, is Int, is Long -> {
                val n = when (v) { is Boolean -> if (v) 1L else 0L; is Int -> v.toLong(); else -> v as Long }
                val (type, width) = when {
                    (n == 0L || n == 1L) && header.u32(44) >= 4 -> 8 + n.toInt() to 0
                    n in -128..127 -> 1 to 1
                    n in -32768..32767 -> 2 to 2
                    n in -8388608..8388607 -> 3 to 3
                    n in Int.MIN_VALUE..Int.MAX_VALUE -> 4 to 4
                    n in -(1L shl 47) until (1L shl 47) -> 5 to 6
                    else -> 6 to 8
                }
                types.varint(type.toLong())
                for (i in width - 1 downTo 0) data.write((n shr (8 * i)).toInt() and 0xFF)
            }
            is String -> v.toByteArray(Charsets.UTF_8).let { types.varint(it.size * 2L + 13); data.write(it) }
            else -> throw IllegalArgumentException("a value of another kind")
        }
        // The header's length counts itself.
        var length = types.size() + 1
        if (length > 127) length++
        return ByteArrayOutputStream().apply { varint(length.toLong()); write(types.toByteArray()); write(data.toByteArray()) }.toByteArray()
    }

    /** A cell for [payload]: a table's with its [row], an index's without; what does not fit a page goes to overflow pages. */
    private fun cell(payload: ByteArray, row: Long?): Cell {
        val local = local(payload.size, table = row != null)
        val out = ByteArrayOutputStream()
        out.varint(payload.size.toLong()); if (row != null) out.varint(row)
        out.write(payload, 0, local)
        var first = 0
        if (local < payload.size) {
            var at = local; var before = 0
            while (at < payload.size) {
                val n = take(); val p = ByteArray(size)
                val here = minOf(size - 4, payload.size - at)
                payload.copyInto(p, 4, at, at + here); at += here
                pages[n - 1] = p
                if (before == 0) first = n else { pages[before - 1].put32(0, n); point(n, OVERFLOW_NEXT, before) }
                before = n
            }
            out.write(ByteArray(4).also { it.put32(0, first) })
        }
        return Cell(out.toByteArray(), row ?: 0, first)
    }

    /** What stands between two pages of a level: a table's highest number of the left one, an index's own entry. */
    private fun divider(c: Cell, table: Boolean): Cell = if (table) Cell(ByteArrayOutputStream().apply { varint(c.row) }.toByteArray(), c.row, 0) else c

    /** What a cell takes on a page with its pointer: at least four bytes on a leaf, the page before it on the levels above. */
    private fun room(c: Cell, leaf: Boolean = true) = 2 + if (leaf) maxOf(4, c.size) else c.size + 4

    /** Lays the tree at [root] out from [cells], in their order, on the root page and on pages taken for it. */
    private fun write(root: Int, cells: List<Cell>, table: Boolean) {
        // The leaves, each as full as it gets; an index keeps the entry between two leaves on the level above.
        val leaves = ArrayList<MutableList<Cell>>().apply { add(ArrayList()) }
        var between = ArrayList<Cell>(); var used = 0
        for (c in cells) {
            if (used + room(c) > size - 8) {
                leaves += ArrayList<Cell>(); used = 0
                if (!table) { between += c; continue }
                between += divider(leaves[leaves.size - 2].last(), table)
            }
            leaves.last() += c; used += room(c)
        }
        if (leaves.size > 1 && leaves.last().isEmpty()) { leaves.last() += between.removeAt(between.size - 1); between += leaves[leaves.size - 2].removeAt(leaves[leaves.size - 2].size - 1) }
        if (leaves.size == 1) return put(root, if (table) 0x0D else 0x0A, leaves[0], null, 0)
        var children = leaves.map { l -> take().also { put(it, if (table) 0x0D else 0x0A, l, null, 0) } }
        val type = if (table) 0x05 else 0x02
        while (between.sumOf { room(it, false) } > size - 12) {
            val up = ArrayList<Cell>(); val above = ArrayList<Int>()
            var i = 0
            while (true) {
                var j = i; var full = 0
                while (j < between.size && full + room(between[j], false) <= size - 12) { full += room(between[j], false); j++ }
                // The next page of this level needs an entry of its own besides the one that goes up.
                if (j == between.size - 1) j--
                above += take().also { put(it, type, between.subList(i, j), children.subList(i, j), children[j]) }
                if (j == between.size) break
                up += between[j]; i = j + 1
            }
            between = up; children = above
        }
        put(root, type, between, children.subList(0, children.size - 1), children.last())
    }

    /** Page [n] of a tree: a leaf, or (with [left], the page before each entry, and [last]) one of the levels above. */
    private fun put(n: Int, type: Int, cells: List<Cell>, left: List<Int>?, last: Int) {
        val p = ByteArray(size); var end = size; val head = if (left == null) 8 else 12
        cells.forEachIndexed { i, c ->
            end -= room(c, left == null) - 2
            p.put16(head + 2 * i, end)
            if (left != null) { p.put32(end, left[i]); point(left[i], CHILD, n) }
            c.buf.copyInto(p, end + if (left == null) 0 else 4, c.from, c.to)
            if (c.overflow != 0) point(c.overflow, OVERFLOW_FIRST, n)
        }
        check(head + 2 * cells.size <= end) { "a page is too full" }
        p[0] = type.toByte(); p.put16(3, cells.size); p.put16(5, if (end == 65536) 0 else end)
        if (left != null) { p.put32(8, last); point(last, CHILD, n) }
        pages[n - 1] = p
    }

    private fun take(): Int {
        spare.removeFirstOrNull()?.let { return it }
        while (true) {
            pages += ByteArray(size)
            if (pages.size.toLong() * size > MAX) throw TooLarge()
            if (!autoVacuum || pages.size < 2 || mapOf(pages.size) != pages.size) return pages.size
        }
    }

    // The pointer map of a file that shrinks by itself (auto_vacuum, Android's default): each page's kind and its parent.

    private fun mapOf(page: Int): Int = (size / 5 + 1).let { (page - 2) / it * it + 2 }

    private fun point(page: Int, kind: Int, parent: Int) {
        if (!autoVacuum) return
        val map = mapOf(page); val at = 5 * (page - map - 1)
        pages[map - 1][at] = kind.toByte(); pages[map - 1].put32(at + 1, parent)
    }

    companion object {
        /** The largest file read or written: a backup of years is a few dozen megabytes. */
        const val MAX = 256L * 1024 * 1024
        /** What a cell takes in memory while its tree is laid out again: the object and its places in the lists. */
        private const val CELL = 72L

        /**
         * Refuses ([TooLarge]) what would take [bytes] of memory where there is not that much, with a sixth
         * of it left for the rest of the program. Only a check: nothing is kept aside.
         */
        fun room(bytes: Long) {
            val rt = Runtime.getRuntime()
            fun enough() = rt.maxMemory() - rt.totalMemory() + rt.freeMemory() - bytes > maxOf(rt.maxMemory() / 6, 8L * 1024 * 1024)
            if (enough()) return
            // What is no longer used counts as taken until it is collected.
            System.gc()
            if (!enough()) throw TooLarge()
        }

        private const val FREE = 2
        private const val OVERFLOW_FIRST = 3
        private const val OVERFLOW_NEXT = 4
        private const val CHILD = 5
        private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)
        private val NAME = Regex("""^(?:`([^`]+)`|"([^"]+)"|\[([^\]]+)]|(\w+))""")
        private val NAME_ONLY = Regex("""(?:`([^`]+)`|"([^"]+)"|\[([^\]]+)]|(\w+))""")
        private val CONSTRAINT = Regex("""^(?:CONSTRAINT|PRIMARY|UNIQUE|CHECK|FOREIGN)\b""", RegexOption.IGNORE_CASE)

        /** Reads a database file, page by page (never the whole file twice in memory). */
        fun open(from: InputStream): SqliteFile {
            val b = ByteArray(512)
            if (fill(from, b, 0) < 512 || !b.copyOf(16).contentEquals(MAGIC)) throw Damaged("not a database")
            val size = b.u16(16).let { if (it == 1) 65536 else it }
            if (size < 512 || Integer.bitCount(size) != 1) throw Damaged("the page size")
            if (b.u16(18) != 0x0101 && b.u16(18) != 0x0202) throw Unsupported("a newer file format")
            if (b[20].toInt() != 0) throw Unsupported("reserved space on the pages")
            if (b.u32(56) != 1) throw Unsupported("texts not in UTF-8")
            // The count in the header holds only when the last writer kept it (its two change counters agree).
            val count = b.u32(28).takeIf { it > 0 && b.u32(24) == b.u32(92) }
            if (count != null) { if (count.toLong() * size > MAX) throw TooLarge(); room(count.toLong() * (size + 24)) }
            val pages = ArrayList<ByteArray>()
            pages += b.copyOf(size).also { if (fill(from, it, 512) < size) throw Damaged("the file is cut short") }
            while (pages.size != count) {
                // No count to go by: asked again every megabyte or so.
                if (count == null && pages.size % (1024 * 1024 / size) == 0) room(1024L * 1024 + pages.size * 24L)
                val p = ByteArray(size)
                if (fill(from, p, 0) < size) break
                if ((pages.size + 1L) * size > MAX) throw TooLarge()
                pages += p
            }
            if (count != null && count > pages.size) throw Damaged("the file is cut short")
            return SqliteFile(pages)
        }

        /** Fills [b] from [at] on; how far it is filled (InputStream.readNBytes is not on every phone Trackhop runs on). */
        private fun fill(from: InputStream, b: ByteArray, at: Int): Int {
            var n = at
            while (n < b.size) { val got = from.read(b, n, b.size - n); if (got < 0) break; n += got }
            return n
        }

        /** SQLite's own order of values, for columns with no collation of their own: NULL, numbers, texts by their bytes, blobs. */
        private val ORDER = Comparator<List<Any?>> { a, b ->
            for (i in 0 until minOf(a.size, b.size)) { val c = compare(a[i], b[i]); if (c != 0) return@Comparator c }
            a.size - b.size
        }

        private fun kind(v: Any?) = when (v) { null -> 0; is Long, is Double, is Int, is Boolean -> 1; is String -> 2; else -> 3 }
        private fun number(v: Any?): Number = when (v) { is Boolean -> if (v) 1L else 0L; is Int -> v.toLong(); else -> v as Number }

        private fun compare(a: Any?, b: Any?): Int {
            val k = kind(a).compareTo(kind(b)); if (k != 0) return k
            return when (kind(a)) {
                0 -> 0
                1 -> { val x = number(a); val y = number(b); if (x is Long && y is Long) x.compareTo(y) else x.toDouble().compareTo(y.toDouble()) }
                else -> {
                    val x = if (a is String) a.toByteArray(Charsets.UTF_8) else a as ByteArray
                    val y = if (b is String) b.toByteArray(Charsets.UTF_8) else b as ByteArray
                    for (i in 0 until minOf(x.size, y.size)) { val c = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF); if (c != 0) return c }
                    x.size - y.size
                }
            }
        }

        private fun ByteArray.u16(i: Int) = ((this[i].toInt() and 0xFF) shl 8) or (this[i + 1].toInt() and 0xFF)
        private fun ByteArray.u32(i: Int) = (u16(i) shl 16) or u16(i + 2)
        private fun ByteArray.put16(i: Int, v: Int) { this[i] = (v shr 8).toByte(); this[i + 1] = v.toByte() }
        private fun ByteArray.put32(i: Int, v: Int) { put16(i, v ushr 16); put16(i + 2, v and 0xFFFF) }

        /** The number at [i] (seven bits a byte, nine bytes at most) and where the next thing starts. */
        private fun varint(b: ByteArray, i: Int): Pair<Long, Int> {
            var v = 0L
            for (k in 0 until 8) { val x = b[i + k].toInt(); v = (v shl 7) or (x and 0x7F).toLong(); if (x >= 0) return v to i + k + 1 }
            return ((v shl 8) or (b[i + 8].toLong() and 0xFF)) to i + 9
        }

        private fun ByteArrayOutputStream.varint(v: Long) {
            if (v ushr 56 != 0L) { for (k in 0 until 8) write(((v ushr (8 + 7 * (7 - k))).toInt() and 0x7F) or 0x80); write(v.toInt() and 0xFF); return }
            var n = 1; while (v ushr (7 * n) != 0L) n++
            for (k in n - 1 downTo 0) write(((v ushr (7 * k)).toInt() and 0x7F) or if (k > 0) 0x80 else 0)
        }
    }
}
